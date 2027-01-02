package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.shop.GrocerySession
import com.mundymorning.touchrecipe.shop.PlannerSession
import com.mundymorning.touchrecipe.shop.RecipeShopping
import com.mundymorning.touchrecipe.shop.Backup as ShoppingBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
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
    /** Things in the file that could not be read, or only in part. */
    val unread: Int = 0,
)

/** What a backup holds. [checked] is true once the finished file has been read back and every part of it is intact. */
data class BackupReport(val recipes: Int, val photos: Int, val originals: Int, val bytes: Long, val checked: Boolean)

/** What is inside a backup, read before anything is changed, so the person can see what they are about to restore. */
data class BackupPreview(val recipes: Int, val cookbooks: Int, val meals: Int, val photos: Int, val originals: Int, val exportedAt: Long, val appVersion: String, val names: List<String>)

/** A backup that was unpacked and found whole, waiting for the person to decide. */
class OpenedBackup internal constructor(internal val parts: Unpacked, /** One of the app's own safety copies, which never leaves this phone. */ internal val own: Boolean = false) {
    val preview: BackupPreview = parts.file.let { f -> BackupPreview(f.recipes.size, f.cookbooks.size, f.mealPlan.size, parts.photos.size, parts.originals.size, f.exportedAt, f.appVersion, f.recipes.sortedByDescending { it.updatedAt }.take(3).map { it.title.ifBlank { "Untitled recipe" } }) }
    val missing: Int = parts.missing
    val unread: Int = parts.file.unread
    fun close() = parts.clear()
}

/**
 * Local backup and restore. Files only move when the person picks a destination or a source (Storage Access Framework).
 * A backup is streamed out and then read back and checked. A restore unpacks and checks the whole file beside the library first;
 * only then is anything changed, in one database transaction, so an interruption leaves either the old library or the new one.
 */
class BackupManager(
    private val context: Context, private val repo: Repository, private val photos: PhotoStore, private val prefs: Prefs,
    private val originals: OriginalStore, private val drafts: DraftStore, private val clock: () -> Long = System::currentTimeMillis,
    /** The recipes being written at this moment. They are not among the unfinished ones yet, and must not be missing from a backup. */
    private val atWork: () -> List<RescueDraft> = { emptyList() },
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
                unfinished = (atWork() + drafts.all()).distinctBy { it.id }.map { it.copy(undo = emptyList(), redo = emptyList()) },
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
        } catch (e: IOException) { discard(uri); throw BackupException(if (outOfSpace(e)) "There isn’t enough free space there for the backup." else "The backup file could not be written.", e)
        } catch (e: SecurityException) { throw BackupException("The backup file could not be written.") }
        val (read, bytes) = verify(uri)
        if (read != null && (read.recipes != report.recipes || read.photos != report.photos || read.originals != report.originals)) { discard(uri); throw BackupException("The saved file did not match your recipes, so it was not kept.") }
        prefs.recordBackup(started, report.recipes)
        report.copy(bytes = bytes, checked = read != null)
    }

    suspend fun export(uri: Uri): Int = save(uri).recipes

    /** Whether there is anything here that somebody could miss. */
    suspend fun hasAnything(): Boolean = withContext(Dispatchers.IO) {
        val plan = repo.db.meals()
        repo.recipeCount() > 0 || repo.db.cookbooks().all().isNotEmpty() || plan.all().isNotEmpty() || plan.notes().isNotEmpty() || plan.menus().isNotEmpty() || drafts.count() > 0 || atWork().isNotEmpty() || GrocerySession.open(context).state.lines.isNotEmpty()
    }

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

    private fun unpack(uri: Uri): Unpacked = Bundles.unpack(context, uri, Bundles.RESTORING, "This backup is damaged or incomplete, so nothing was changed.")

    /** Unpacks and checks a backup beside the library. Nothing is changed until [restore]; close it when done with it. */
    suspend fun open(uri: Uri): OpenedBackup = withContext(Dispatchers.IO) {
        val u = unpack(uri)
        if (u.file.isShare) { u.clear(); throw BackupException("This file holds recipes someone sent you, not a backup. Open it from Print & Share to add them.") }
        OpenedBackup(u, safety.has(uri))
    }

    /** What is in a backup, without restoring it. */
    suspend fun preview(uri: Uri): BackupPreview = open(uri).let { b -> b.preview.also { b.close() } }

    /** True for a whole backup, false for recipes someone sent. Only the beginning of the file is read. */
    suspend fun isBackup(uri: Uri): Boolean = withContext(Dispatchers.IO) { Bundles.words(context, uri)?.isShare == false }

    /** Everything in one file for another phone. It is made in the app's own temporary folder, so it is not counted as a backup. */
    suspend fun forNewPhone(onProgress: (Int, Int) -> Unit = { _, _ -> }): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.filter { it.lastModified() < clock() - 24 * 3_600_000L }?.forEach { it.delete() }
        val out = File(dir, "My-recipes-${java.time.Instant.ofEpochMilli(clock()).atZone(java.time.ZoneId.systemDefault()).toLocalDate()}.${com.mundymorning.touchrecipe.core.share.RecipeShare.EXT}")
        try { writeTo(out.outputStream(), true, onProgress) } catch (e: IOException) { out.delete(); throw BackupException(if (outOfSpace(e)) "There isn’t enough free space on this phone to make the file." else "The file could not be made.", e) }
        verify(Uri.fromFile(out)); out
    }

    /**
     * Brings a backup in. Merging adds what is missing and takes newer versions, keeping what they replace as earlier versions.
     * Replacing first makes a safety copy of everything that is here now. Everything that is a file is written first, the recipes last and in one
     * step: when anything goes wrong before that, what was added is taken away again and the library is as it was, to the last file.
     */
    suspend fun restore(uri: Uri, mode: RestoreMode): RestoreSummary = open(uri).let { b -> try { restore(b, mode) } finally { b.close() } }

    suspend fun restore(opened: OpenedBackup, mode: RestoreMode): RestoreSummary = withContext(Dispatchers.IO) { photos.quiet.withLock { bringIn(opened, mode) } }

    private suspend fun bringIn(opened: OpenedBackup, mode: RestoreMode): RestoreSummary {
        val u = opened.parts; val file = plainIds(u.file); val missing = u.missing; val db = repo.db
        var photoCount = 0; var originalCount = 0; var added = 0; var updated = 0; var same = 0
        val takeAway = ArrayList<() -> Unit>()
        try {
            if (mode == RestoreMode.REPLACE) safety.make(SafetyReason.BEFORE_RESTORE)
            fun move(f: File, to: File) { SafeFiles.moveIn(f, to); takeAway += { if (!to.renameTo(f)) to.delete() } }
            u.photos.forEach { f -> if (!photos.exists(f.name)) { move(f, photos.file(f.name)); photoCount++ } }
            u.originals.forEach { f -> if (!originals.exists(f.name)) { move(f, originals.file(f.name)); originalCount++ } }
            file.originals.forEach { o -> if (SafeFiles.isPlainId(o.recipeId) && originals.forRecipe(o.recipeId) == null) {
                if (!originals.link(o.recipeId, o.source, o.helpNotes)) throw IOException("an original could not be kept"); takeAway += { originals.forgetLink(o.recipeId) }
            } }
            val writing = atWork().mapTo(HashSet()) { it.id }   // still open here: it is not added a second time
            file.unfinished.map { if (SafeFiles.isPlainId(it.id)) it else it.copy(id = newId()) }.forEach { d -> if (d.id !in writing && drafts.get(d.id) == null) {
                if (!drafts.save(d)) throw IOException("an unfinished recipe could not be kept"); takeAway += { drafts.delete(d.id) }
            } }
            inOneStep {
                if (mode == RestoreMode.REPLACE) { db.recipes().clear(); db.cookbooks().clear(); db.meals().clear(); db.meals().clearNotes(); db.meals().clearMenus(); db.grocery().clear(); db.cook().clear() }
                if (file.categories.isNotEmpty()) {
                    val existing = db.categories().all().associateBy { it.id }
                    db.categories().upsertAll(file.categories.map { c -> if (mode == RestoreMode.MERGE && existing[c.id] != null) existing.getValue(c.id).toModel().copy(enabled = existing.getValue(c.id).enabled || c.enabled).toEntity() else c.toEntity() })
                }
                file.recipes.forEach { r -> when (repo.mergeIn(r)) { MergeResult.ADDED -> added++; MergeResult.UPDATED -> updated++; MergeResult.KEPT_MINE -> same++ } }
                // Plans carry no date of their last change, so the file only adds what is not here: today's plan is never put back to an older one.
                val meals = db.meals().all().mapTo(HashSet()) { it.id }; val days = db.meals().notes().mapTo(HashSet()) { it.date }; val menus = db.meals().menus().mapTo(HashSet()) { it.id }
                db.meals().upsertAll(file.mealPlan.filter { it.id !in meals }.map { it.toEntity() })
                db.meals().upsertNotes(file.dayNotes.filter { it.date !in days }.map { it.toEntity() })
                db.meals().upsertMenus(file.menus.filter { it.id !in menus }.map { it.toEntity() })
                file.cookbooks.forEach { b -> val mine = db.cookbooks().get(b.id); if (mine == null || mine.updatedAt < b.updatedAt) db.cookbooks().upsert(b.toEntity()) }
            }
        } catch (e: Exception) {
            takeAway.asReversed().forEach { runCatching(it) }
            if (e is BackupException || e is kotlinx.coroutines.CancellationException) throw e
            throw BackupException(if (outOfSpace(e)) "There isn’t enough free space on this phone for this backup. Your recipes were not changed." else "This backup could not be restored. Your recipes were not changed.", e)
        }
        // the recipes are here now, so nothing below may stop halfway and say that nothing was changed
        if (mode == RestoreMode.REPLACE) file.originals.forEach { o -> originals.forRecipe(o.recipeId)?.let { mine -> if (mine.source != o.source || mine.helpNotes != o.helpNotes) originals.link(o.recipeId, o.source, o.helpNotes) } }
        var listProblem = false
        val list = try { restoreShopping(u.shopping, file, mode) } catch (e: Exception) { listProblem = true; GrocerySession.close(); PlannerSession.reset(); 0 to false }
        if (mode == RestoreMode.REPLACE) {
            runCatching { prefs.restore(file.preferences); MealReminders.sync(context, prefs.reminders.value) }.onFailure { android.util.Log.w("TouchRecipe", "the settings in the backup", it) }
            // what is here now is exactly what is in that file, so nobody needs to be told that it is not backed up
            if (!opened.own && missing == 0 && file.unread == 0 && file.exportedAt > 0) prefs.recordBackup(minOf(file.exportedAt, clock()), file.recipes.size)
        }
        return RestoreSummary(file.recipes.size, file.categories.size, file.mealPlan.size, list.first, photoCount, list.second,
            added, updated, same, originalCount, file.cookbooks.size, missing, listProblem, file.unread)
    }

    /** All of it or nothing. On a full phone SQLite has often undone everything itself, and what is thrown then hides the reason: the first fault is the one that counts. */
    private suspend fun inOneStep(work: suspend () -> Unit) {
        var first: Exception? = null
        try { repo.db.withTransaction { try { work() } catch (e: Exception) { first = e; throw e } } } catch (e: Exception) { throw first ?: e }
    }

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
            while (true) { val e = z.nextEntry ?: break; if (e.name == "data.json") return@use BackupCodec.decode(z.readBytes().decodeToString()).let { f -> (f.recipes.flatMap { it.photoFiles } + f.cookbooks.mapNotNull { it.cover } + f.unfinished.flatMap { it.recipe.photoFiles }).toSet() } }
            emptySet()
        }
    }.getOrDefault(emptySet())

    companion object {
        private const val SHOPPING = Bundles.SHOPPING
        fun outOfSpace(e: Throwable): Boolean = generateSequence(e) { it.cause }.any { it is android.database.sqlite.SQLiteFullException || it.message.orEmpty().let { m -> m.contains("ENOSPC") || m.contains("No space left", true) || m.contains("disk is full", true) || m.contains("EDQUOT") } }
        /** The phone writes nothing down any more, mostly because it is full. What was to be changed is as it was. */
        fun notWritten(e: Throwable): Boolean = outOfSpace(e) || generateSequence(e) { it.cause }.any { it is android.database.sqlite.SQLiteDiskIOException || it is android.database.sqlite.SQLiteReadOnlyDatabaseException || it is android.database.sqlite.SQLiteCantOpenDatabaseException }
    }
}

/** JSON writers and readers may close what they are given; inside a ZIP that would end the whole file. */
internal class NotClosing(private val out: OutputStream) : OutputStream() {
    override fun write(b: Int) = out.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun flush() = out.flush()
    override fun close() = out.flush()
}
internal class NotClosingIn(private val input: InputStream) : InputStream() {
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
