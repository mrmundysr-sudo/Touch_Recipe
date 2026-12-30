package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.shop.GrocerySession
import com.mundymorning.touchrecipe.shop.PlannerSession
import com.mundymorning.touchrecipe.shop.RecipeShopping
import com.mundymorning.touchrecipe.shop.Backup as ShoppingBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class RestoreMode { MERGE, REPLACE }

data class RestoreSummary(
    val recipes: Int, val categories: Int, val meals: Int, val groceries: Int, val photos: Int, val keptList: Boolean = false,
    /** Of [recipes]: new here, replaced by a newer version, and already here. */
    val added: Int = 0, val updated: Int = 0, val unchanged: Int = 0,
    val originals: Int = 0, val cookbooks: Int = 0,
    /** Pictures the backup should have held but did not (a file that was cut short). */
    val missingFiles: Int = 0,
    /** The shopping list inside could not be read; the list on the phone was left as it was. */
    val listProblem: Boolean = false,
)

/** What a backup holds. [checked] is true once the finished file has been read back and every part of it is intact. */
data class BackupReport(val recipes: Int, val photos: Int, val originals: Int, val bytes: Long, val checked: Boolean)

/** What is inside a backup, read before anything is changed, so the person can see what they are about to restore. */
data class BackupPreview(val recipes: Int, val cookbooks: Int, val meals: Int, val photos: Int, val originals: Int, val exportedAt: Long, val appVersion: String, val names: List<String>)

/**
 * Local backup and restore. Files only move when the person picks a destination or a source (Storage Access Framework).
 * A backup is streamed out and then read back and checked. A restore unpacks and checks the whole file beside the library first;
 * only then is anything changed, in one database transaction, so an interruption leaves either the old library or the new one.
 */
class BackupManager(
    private val context: Context, private val repo: Repository, private val photos: PhotoStore, private val prefs: Prefs,
    private val originals: OriginalStore, private val drafts: DraftStore, private val clock: () -> Long = System::currentTimeMillis,
) {
    val safety = SafetyCopies(context, this, clock)

    suspend fun snapshot(): BackupFile = withContext(Dispatchers.IO) {
        val db = repo.db
        db.withTransaction {
            val recipes = db.recipes().all().map { it.toModel() }
            val here = recipes.mapTo(HashSet()) { it.id }
            BackupFile(
                exportedAt = clock(), appVersion = BuildConfig.VERSION_NAME,
                recipes = recipes, categories = db.categories().all().map { it.toModel() },
                mealPlan = Meals.ordered(db.meals().all().map { it.toModel() }),
                dayNotes = db.meals().notes().map { it.toModel() },
                menus = db.meals().menus().map { it.toModel() },
                // Only a list not yet moved to the shopping list; that one is saved as shopping.json.
                groceryItems = if (prefs.shoppingMigrated) emptyList() else db.grocery().all().map { it.toModel() },
                preferences = prefs.exportable(),
                cookbooks = db.cookbooks().all().map { it.toModel() },
                originals = originals.allLinked().filter { it.recipeId in here },
                unfinished = drafts.all().map { it.copy(undo = emptyList(), redo = emptyList()) },
            )
        }
    }

    private fun photoFilesOf(f: BackupFile): List<File> =
        (f.recipes.flatMap { it.photoFiles } + f.cookbooks.mapNotNull { it.cover } + f.unfinished.flatMap { it.recipe.photoFiles }).distinct().map { photos.file(it) }.filter { it.isFile }
    private fun originalFilesOf(f: BackupFile): List<File> =
        (f.originals.flatMap { it.source.allFiles } + f.unfinished.flatMap { it.source.allFiles }).distinct().map { originals.file(it) }.filter { it.isFile }

    /** Writes one backup. [files] false leaves the pictures out (a safety copy, whose pictures stay in the photo store). */
    internal suspend fun writeTo(out: OutputStream, files: Boolean, onProgress: (Int, Int) -> Unit = { _, _ -> }): BackupReport {
        val snap = snapshot()
        val pics = if (files) photoFilesOf(snap) else emptyList(); val origs = if (files) originalFilesOf(snap) else emptyList()
        val total = pics.size + origs.size
        ZipOutputStream(out.buffered(64 * 1024)).use { z ->
            z.putNextEntry(ZipEntry("data.json")); BackupCodec.write(snap.copy(contents = if (files) BackupContents(pics.size, origs.size) else null), NotClosing(z)); z.closeEntry()
            z.putNextEntry(ZipEntry(SHOPPING)); ShoppingBackup.write(context, budget(), NotClosing(z)); z.closeEntry()
            z.setLevel(Deflater.NO_COMPRESSION)   // photos and PDFs are compressed already
            (pics.map { "photos/" to it } + origs.map { "originals/" to it }).forEachIndexed { i, (folder, f) ->
                onProgress(i, total)
                z.putNextEntry(ZipEntry(folder + f.name)); f.inputStream().use { it.copyTo(z, 64 * 1024) }; z.closeEntry()
            }
        }
        onProgress(total, total)
        return BackupReport(snap.recipes.size, pics.size, origs.size, 0L, false)
    }

    /** Saves everything to the chosen place, then reads the finished file back. Throws, and removes the unfinished file, when it could not be written. */
    suspend fun save(uri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): BackupReport = withContext(Dispatchers.IO) {
        val started = clock()
        val report = try {
            writeTo(context.contentResolver.openOutputStream(uri, "w") ?: throw BackupException("The backup file could not be created."), true, onProgress)
        } catch (e: BackupException) { discard(uri); throw e
        } catch (e: IOException) { discard(uri); throw BackupException(if (outOfSpace(e)) "There isn't enough free space there for the backup." else "The backup file could not be written.", e)
        } catch (e: SecurityException) { throw BackupException("The backup file could not be written.") }
        val (read, bytes) = verify(uri)
        if (read != null && (read.recipes != report.recipes || read.photos != report.photos || read.originals != report.originals)) { discard(uri); throw BackupException("The saved file did not match your recipes, so it was not kept.") }
        prefs.recordBackup(started, report.recipes)
        report.copy(bytes = bytes, checked = read != null)
    }

    suspend fun export(uri: Uri): Int = save(uri).recipes

    /** Reads a finished backup from beginning to end; every part carries a checksum that is tested on the way. Null when the place it was saved to does not let it be read back. */
    private fun verify(uri: Uri): Pair<BackupReport?, Long> {
        val input = try { context.contentResolver.openInputStream(uri) } catch (e: Exception) { null } ?: return null to 0L
        val counting = Counting(input)
        return try {
            var recipes = -1; var p = 0; var o = 0
            ZipInputStream(BufferedInputStream(counting, 64 * 1024)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    when {
                        e.name == "data.json" -> recipes = BackupCodec.read(NotClosingIn(z)).recipes.size
                        e.name.startsWith("photos/") -> p++
                        e.name.startsWith("originals/") -> o++
                    }
                    val sink = ByteArray(64 * 1024); while (z.read(sink) >= 0) { /* the checksum is tested at the end of each part */ }
                }
            }
            if (recipes < 0) throw BackupException("The saved file could not be read back.")
            BackupReport(recipes, p, o, counting.count, true) to counting.count
        } catch (e: BackupException) { throw e
        } catch (e: IOException) { discard(uri); throw BackupException("The saved file was damaged on the way, so it was not kept. Please try another place.") }
    }

    private fun discard(uri: Uri) { runCatching { if (uri.scheme == "file") uri.path?.let { File(it).delete() } else DocumentsContract.deleteDocument(context.contentResolver, uri) } }

    suspend fun exportRecipesJson(uri: Uri): Int = withContext(Dispatchers.IO) {
        val file = snapshot().copy(categories = emptyList(), mealPlan = emptyList(), dayNotes = emptyList(), menus = emptyList(), groceryItems = emptyList(), preferences = emptyMap(),
            cookbooks = emptyList(), originals = emptyList(), unfinished = emptyList())
        context.contentResolver.openOutputStream(uri, "w")?.use { BackupCodec.write(file, it) } ?: throw BackupException("The file could not be created.")
        file.recipes.size
    }

    // ---- restore ----

    private class Unpacked(val file: BackupFile, val dir: File) {
        val photos: List<File> get() = File(dir, "photos").listFiles()?.filter { it.isFile }.orEmpty()
        val originals: List<File> get() = File(dir, "originals").listFiles()?.filter { it.isFile }.orEmpty()
        val shopping: File? get() = File(dir, SHOPPING).takeIf { it.isFile }
        val missing: Int get() = file.contents?.let { (it.photos - photos.size).coerceAtLeast(0) + (it.originals - originals.size).coerceAtLeast(0) } ?: 0
    }

    private fun open(uri: Uri): InputStream = try { (if (uri.scheme == "file") File(uri.path!!).inputStream() else context.contentResolver.openInputStream(uri)) } catch (e: Exception) { null } ?: throw BackupException("The backup could not be opened.")

    /** Unpacks and checks a whole backup in a folder of its own. Nothing in the library is touched. */
    private fun unpack(uri: Uri): Unpacked {
        val dir = File(context.filesDir, "restoring").apply { deleteRecursively(); mkdirs() }
        try {
            BufferedInputStream(open(uri), 64 * 1024).use { b ->
                b.mark(8); val zipped = b.read() == 'P'.code && b.read() == 'K'.code; b.reset()
                if (!zipped) return Unpacked(BackupCodec.read(b), dir)
                var data: BackupFile? = null; var parts = 0; var total = 0L
                fun keep(z: InputStream, to: File, limit: Long) {
                    to.parentFile?.mkdirs()
                    FileOutputStream(to).use { out ->
                        val buf = ByteArray(64 * 1024); var size = 0L
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            size += n; total += n
                            if (size > limit || total > MAX_TOTAL) throw BackupException("This backup is too large.")
                            out.write(buf, 0, n)
                        }
                    }
                }
                ZipInputStream(b).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (++parts > MAX_PARTS) throw BackupException("This backup is too large.")
                        val name = e.name.substringAfter('/', "")
                        when {
                            e.isDirectory -> Unit
                            e.name == "data.json" -> { val f = File(dir, "data.json"); keep(z, f, MAX_DATA); data = f.inputStream().buffered().use { BackupCodec.read(it) } }
                            e.name == SHOPPING -> keep(z, File(dir, SHOPPING), MAX_DATA)
                            // names from outside are only ever used when they are plain file names
                            e.name.startsWith("photos/") && SafeFiles.isPlainName(name) -> keep(z, File(dir, "photos/$name"), PhotoStore.MAX_BYTES)
                            e.name.startsWith("originals/") && SafeFiles.isPlainName(name) -> keep(z, File(dir, "originals/$name"), OriginalStore.MAX_FILE.toLong())
                        }
                    }
                }
                return Unpacked(data ?: throw BackupException("This archive has no recipe data."), dir)
            }
        } catch (e: BackupException) { dir.deleteRecursively(); throw e
        } catch (e: IOException) {
            dir.deleteRecursively()
            throw BackupException(if (outOfSpace(e)) "There isn't enough free space on this phone to open the backup. Nothing was changed." else "This backup is damaged or incomplete, so nothing was changed.", e)
        }
    }

    /** What is in a backup, without restoring it. */
    suspend fun preview(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        val u = unpack(uri)
        try {
            BackupPreview(u.file.recipes.size, u.file.cookbooks.size, u.file.mealPlan.size, u.photos.size, u.originals.size, u.file.exportedAt, u.file.appVersion, u.file.recipes.take(3).map { it.title.ifBlank { "Untitled recipe" } })
        } finally { u.dir.deleteRecursively() }
    }

    /**
     * Brings a backup in. Merging adds what is missing and takes newer versions, keeping what they replace as earlier versions.
     * Replacing first makes a safety copy of everything that is here now.
     */
    suspend fun restore(uri: Uri, mode: RestoreMode): RestoreSummary = withContext(Dispatchers.IO) {
        val u = unpack(uri)
        try {
            if (mode == RestoreMode.REPLACE) safety.make(SafetyReason.BEFORE_RESTORE)
            val missing = u.missing
            // pictures first: they only ever add files under names nothing else uses, so stopping here changes nothing the person can see
            var photoCount = 0; var originalCount = 0
            u.photos.forEach { f -> if (!photos.exists(f.name)) { moveIn(f, photos.file(f.name)); photoCount++ } }
            u.originals.forEach { f -> if (!originals.exists(f.name)) { moveIn(f, originals.file(f.name)); originalCount++ } }
            val file = plainIds(u.file)
            var added = 0; var updated = 0; var same = 0
            val db = repo.db
            db.withTransaction {
                if (mode == RestoreMode.REPLACE) { db.recipes().clear(); db.cookbooks().clear(); db.meals().clear(); db.meals().clearNotes(); db.meals().clearMenus(); db.grocery().clear(); db.cook().clear() }
                if (file.categories.isNotEmpty()) {
                    val existing = db.categories().all().associateBy { it.id }
                    db.categories().upsertAll(file.categories.map { c -> if (mode == RestoreMode.MERGE && existing[c.id] != null) existing.getValue(c.id).toModel().copy(enabled = existing.getValue(c.id).enabled || c.enabled).toEntity() else c.toEntity() })
                }
                file.recipes.forEach { r -> when (repo.mergeIn(r)) { MergeResult.ADDED -> added++; MergeResult.UPDATED -> updated++; MergeResult.KEPT_MINE -> same++ } }
                db.meals().upsertAll(file.mealPlan.map { it.toEntity() })
                db.meals().upsertNotes(file.dayNotes.map { it.toEntity() })
                db.meals().upsertMenus(file.menus.map { it.toEntity() })
                file.cookbooks.forEach { b -> val mine = db.cookbooks().get(b.id); if (mine == null || mine.updatedAt < b.updatedAt) db.cookbooks().upsert(b.toEntity()) }
            }
            file.originals.forEach { o -> if (originals.forRecipe(o.recipeId) == null) originals.link(o.recipeId, o.source, o.helpNotes) }
            file.unfinished.forEach { d -> if (drafts.get(d.id) == null) drafts.save(d) }
            var listProblem = false
            val list = try { restoreShopping(u.shopping, file, mode) } catch (e: Exception) { listProblem = true; GrocerySession.close(); PlannerSession.reset(); 0 to false }
            if (mode == RestoreMode.REPLACE) { prefs.restore(file.preferences); MealReminders.sync(context, prefs.reminders.value) }
            RestoreSummary(file.recipes.size, file.categories.size, file.mealPlan.size, list.first, photoCount, list.second,
                added, updated, same, originalCount, file.cookbooks.size, missing, listProblem)
        } catch (e: IOException) {
            throw BackupException(if (outOfSpace(e)) "There isn't enough free space on this phone for this backup. Your recipes were not changed." else "This backup could not be restored. Your recipes were not changed.", e)
        } finally { u.dir.deleteRecursively() }
    }

    private fun moveIn(from: File, to: File) { to.parentFile?.mkdirs(); if (!from.renameTo(to)) SafeFiles.write(to) { out -> from.inputStream().use { it.copyTo(out) } } }

    /** Ids become file names, so one that is not plain gets a new id everywhere it is used. The app never makes such ids itself. */
    private fun plainIds(f: BackupFile): BackupFile {
        val fresh = f.recipes.filter { !SafeFiles.isPlainId(it.id) }.associate { it.id to newId() }
        if (fresh.isEmpty()) return f
        fun of(id: String) = fresh[id] ?: id
        return f.copy(recipes = f.recipes.map { it.copy(id = of(it.id), variationOf = it.variationOf?.let(::of)) }, mealPlan = f.mealPlan.map { it.copy(recipeId = of(it.recipeId)) },
            originals = f.originals.map { it.copy(recipeId = of(it.recipeId)) }, cookbooks = f.cookbooks.map { b -> b.copy(chapters = b.chapters.map { c -> c.copy(recipeIds = c.recipeIds.map(::of)) }) })
    }

    private fun budget() = context.getSharedPreferences("shopping", Context.MODE_PRIVATE).getLong("budget_cents", 0L)

    /** Returns how many list items came from the backup, and whether the current list was left in place instead. */
    private fun restoreShopping(from: File?, file: BackupFile, mode: RestoreMode): Pair<Int, Boolean> {
        if (from != null) {
            val current = GrocerySession.open(context).state
            // Merging never overwrites a list that is in use.
            if (mode == RestoreMode.MERGE && current.lines.isNotEmpty()) return 0 to true
            val budget = ShoppingBackup.restore(context, from.readText())
            context.getSharedPreferences("shopping", Context.MODE_PRIVATE).edit().putLong("budget_cents", budget).apply()
            GrocerySession.close(); PlannerSession.reset()
            return GrocerySession.open(context).live().size to false
        } else {
            // Backups from earlier versions keep the list inside data.json; it is added to what is there.
            return (if (file.groceryItems.isEmpty()) 0 else RecipeShopping.importLegacy(GrocerySession.open(context), file.groceryItems)) to false
        }
    }

    /** The picture names a safety copy still needs. */
    internal fun photosNeededBy(copy: File): Set<String> = runCatching {
        ZipInputStream(copy.inputStream().buffered()).use { z ->
            while (true) { val e = z.nextEntry ?: break; if (e.name == "data.json") return@use BackupCodec.read(NotClosingIn(z)).let { f -> (f.recipes.flatMap { it.photoFiles } + f.cookbooks.mapNotNull { it.cover } + f.unfinished.flatMap { it.recipe.photoFiles }).toSet() } }
            emptySet()
        }
    }.getOrDefault(emptySet())

    companion object {
        private const val SHOPPING = "shopping.json"
        private const val MAX_DATA = 512L * 1024 * 1024
        private const val MAX_TOTAL = 12L * 1024 * 1024 * 1024
        private const val MAX_PARTS = 200_000
        fun outOfSpace(e: Throwable): Boolean = generateSequence(e) { it.cause }.any { it.message.orEmpty().let { m -> m.contains("ENOSPC") || m.contains("No space left", true) || m.contains("EDQUOT") } }
    }
}

/** JSON writers and readers may close what they are given; inside a ZIP that would end the whole file. */
internal class NotClosing(private val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() = out.flush()
}
private class NotClosingIn(private val input: InputStream) : InputStream() {
    override fun read(): Int = input.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len)
    override fun close() = Unit
}
private class Counting(private val input: InputStream) : InputStream() {
    var count = 0L; private set
    override fun read(): Int = input.read().also { if (it >= 0) count++ }
    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) count += it }
    override fun close() = input.close()
}
