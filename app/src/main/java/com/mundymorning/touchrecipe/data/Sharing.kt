package com.mundymorning.touchrecipe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

/** What a selection would weigh, and which of the family's things are in it. */
data class ShareWeight(val bytes: Long = 0, val pictures: Int = 0, val stories: Int = 0, val cards: Int = 0)

class ShareFile(val file: File, val recipes: Int, val pictures: Int)

/** Recipes someone sent, unpacked beside the library. Nothing is added until [Sharing.add]. */
class Arrival internal constructor(internal val parts: Unpacked, val rows: List<RecipeShare.Row>) {
    val from: String = parts.file.share?.from.orEmpty().trim().take(60)
    val message: String = parts.file.share?.message.orEmpty().trim().take(600)
    val book: Cookbook? = parts.file.cookbooks.firstOrNull()
    /** Pictures that did not come through. */
    val missing: Int = parts.missing
    val unread: Int = parts.file.unread
    fun picture(name: String?): File? = name?.let { parts.photo(it) }
    fun hasCard(recipeId: String) = parts.file.originals.any { it.recipeId == recipeId && !it.source.isEmpty }
    fun close() = parts.clear()
}

/** [cardsLost]: recipes that are here without their original card, because the phone had no room to keep it. */
class ShareResult internal constructor(val added: Int, val copied: Int, val replaced: Int, val skipped: Int, val ids: List<String>, val cardsLost: Int = 0, private val back: suspend () -> Unit) {
    suspend fun undo() = back()
}

/**
 * Sending and receiving recipes as files. Nothing goes through a server of ours: the person picks the app that carries the file, and the
 * other phone opens it. A file is streamed in both directions, so a whole family's cookbook with its photographs fits.
 */
class Sharing(private val context: Context, private val repo: Repository, private val photos: PhotoStore, private val originals: OriginalStore, private val drafts: DraftStore, private val clock: () -> Long = System::currentTimeMillis) {
    /** For each recipe that was received: a mark of what it said then, so an update can tell whether it was changed here since. */
    private val received = context.getSharedPreferences("touch_recipe_received", Context.MODE_PRIVATE)
    private val outbox = File(context.cacheDir, "exports")

    /** Only photographed cards are sent as originals. A copy of somebody's web page is no family treasure, and not ours to pass on. */
    private fun cardOf(id: String): RecipeOriginal? = originals.forRecipe(id)?.takeIf { it.source.kind == SourceKind.IMAGE && it.source.files.any(originals::exists) }

    /** The photographed pages of a recipe's original, straightened where that was done. */
    fun cards(id: String): List<File> = cardOf(id)?.source?.let { s -> s.files.indices.mapNotNull(s::best).map(originals::file).filter { it.isFile } }.orEmpty()

    suspend fun weigh(ids: Collection<String>, story: Boolean): ShareWeight = withContext(Dispatchers.IO) {
        val l = ids.mapNotNull { repo.getRecipe(it) }; val cards = l.mapNotNull { cardOf(it.id) }
        val p = l.flatMap { RecipeShare.outgoing(it, story).photoFiles }.distinct().map(photos::file).filter { it.isFile }
        val o = if (story) cards.flatMap { it.source.allFiles }.distinct().map(originals::file).filter { it.isFile } else emptyList()
        ShareWeight((p + o).sumOf { it.length() }, p.size + o.size, l.count { it.family?.isEmpty == false }, cards.size)
    }

    /** Makes the file. [smaller] redraws big photographs at a size that is still sharp on a screen and in print, for sending by e-mail. */
    suspend fun build(ids: List<String>, story: Boolean = true, note: ShareNote = ShareNote(), smaller: Boolean = false, book: Cookbook? = null, onProgress: (Int, Int) -> Unit = { _, _ -> }): ShareFile = withContext(Dispatchers.IO) {
        val recipes = ids.distinct().mapNotNull { repo.getRecipe(it) }.map { RecipeShare.outgoing(it, story) }
        if (recipes.isEmpty()) throw BackupException("Choose at least one recipe to send.")
        val cards = if (story) recipes.mapNotNull { r -> cardOf(r.id)?.copy(helpNotes = emptyList()) } else emptyList()
        val pics = (recipes.flatMap { it.photoFiles } + listOfNotNull(book?.cover)).distinct().map(photos::file).filter { it.isFile }
        val pages = cards.flatMap { it.source.allFiles }.distinct().map(originals::file).filter { it.isFile }
        val file = BackupFile(exportedAt = clock(), appVersion = BuildConfig.VERSION_NAME, kind = BackupFile.SHARE, share = note, recipes = recipes, originals = cards, cookbooks = listOfNotNull(book), contents = BackupContents(pics.size, pages.size))
        outbox.mkdirs(); outbox.listFiles()?.filter { it.lastModified() < clock() - 24 * 3_600_000L }?.forEach { it.delete() }   // yesterday's; one sent a moment ago may still be on its way
        val out = File(outbox, RecipeShare.fileName(recipes, book)); val total = pics.size + pages.size
        try {
            ZipOutputStream(out.outputStream().buffered(64 * 1024)).use { z ->
                z.putNextEntry(ZipEntry("data.json")); BackupCodec.write(file, NotClosing(z)); z.closeEntry()
                z.setLevel(Deflater.NO_COMPRESSION)
                (pics.map { "photos/" to it } + pages.map { "originals/" to it }).forEachIndexed { i, (folder, f) ->
                    onProgress(i, total); z.putNextEntry(ZipEntry(folder + f.name))
                    val small = if (smaller) shrunk(f) else null
                    if (small != null) z.write(small) else f.inputStream().use { it.copyTo(z, 64 * 1024) }
                    z.closeEntry()
                }
            }
        } catch (e: IOException) { out.delete(); throw BackupException(if (BackupManager.outOfSpace(e)) "There isn’t enough free space on this phone to make the file." else "The file could not be made.", e) }
        onProgress(total, total)
        ShareFile(out, recipes.size, total)
    }

    private fun shrunk(f: File): ByteArray? = runCatching {
        if (f.length() < 350_000) return null
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, b)
        val edge = max(b.outWidth, b.outHeight); if (edge <= 0) return null
        var sample = 1; while (edge / (sample * 2) >= SMALL_EDGE) sample *= 2
        val full = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val s = (SMALL_EDGE.toFloat() / max(full.width, full.height)).coerceAtMost(1f); val turn = runCatching { ExifInterface(f).rotationDegrees }.getOrDefault(0)
        val small = Bitmap.createBitmap(full, 0, 0, full.width, full.height, Matrix().apply { postScale(s, s); postRotate(turn.toFloat()) }, true)
        ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray().takeIf { it.size < f.length() }
    }.getOrNull()

    /** Unpacks and checks a received file. Close the [Arrival] when done with it. */
    suspend fun open(uri: Uri): Arrival = withContext(Dispatchers.IO) {
        val u = Bundles.unpack(context, uri, FOLDER, "This file is damaged, or it did not arrive complete. Ask for it to be sent again. Nothing was changed.")
        if (u.file.recipes.isEmpty()) { u.clear(); throw BackupException("This file has no recipes in it.") }
        Arrival(u, RecipeShare.classify(u.file.recipes.distinctBy { it.id }, repo.allRecipes()) { received.getString(it.id, null) == RecipeShare.mark(it) })
    }

    /**
     * Adds what was chosen (recipe id to choice; nothing given means the suggestion). All of it or, if it is interrupted, none of it.
     * A recipe that is replaced stays among its earlier versions.
     */
    suspend fun add(a: Arrival, choices: Map<String, Choice> = emptyMap()): ShareResult = withContext(Dispatchers.IO) { photos.quiet.withLock { take(a, choices) } }

    private suspend fun take(a: Arrival, choices: Map<String, Choice>): ShareResult {
        val db = repo.db; val known = db.categories().all().map { it.id }.toSet()
        val todo = a.rows.map { it to (choices[it.recipe.id] ?: it.suggested).let { c -> if (it.state == RecipeShare.State.NEW && c != Choice.SKIP) Choice.ADD else if (it.state != RecipeShare.State.NEW && c == Choice.ADD) Choice.SKIP else c } }
        val wanted = todo.filter { it.second != Choice.SKIP }.map { it.first.recipe }
        // pictures first: they only ever add files, so stopping here changes nothing anyone can see
        val names = HashMap<String, String>(); val here = a.parts.photos.associateBy { it.name }
        (wanted.flatMap { it.photoFiles } + listOfNotNull(a.book?.cover)).distinct().forEach { n -> here[n]?.let { names[n] = photos.adopt(it) } }
        val cards = a.parts.file.originals.filter { o -> wanted.any { it.id == o.recipeId } }; val sheets = a.parts.originals.associateBy { it.name }; val pages = HashMap<String, String>()
        cards.flatMap { it.source.allFiles }.distinct().forEach { n -> sheets[n]?.let { pages[n] = originals.adopt(it) } }
        fun pic(n: String): String? = names[n] ?: n.takeIf { photos.exists(it) }

        val added = ArrayList<String>(); val replaced = ArrayList<Recipe>(); var copied = 0; val became = HashMap<String, String>(); val saved = ArrayList<Recipe>(); var bookBefore: Cookbook? = null
        db.withTransaction {
            for ((row, wish) in todo) {
                val r = row.recipe.withPhotos(::pic)
                // the same recipe may have come in by another way since this file was opened: then it stands beside it, never in its place
                val choice = if (wish == Choice.ADD && repo.getRecipe(r.id) != null) Choice.COPY else wish
                val out = when (choice) {
                    Choice.SKIP -> { row.mine?.let { became[row.recipe.id] = it.id }; null }
                    Choice.REPLACE -> repo.getRecipe(row.mine!!.id)?.let { mine -> replaced += mine; repo.saveRecipe(RecipeShare.arriving(r, mine), Kept.REPLACED) }
                    Choice.COPY -> repo.saveRecipe(RecipeShare.asCopy(r, known, a.from)).also { added += it.id; copied++ }
                    Choice.ADD -> repo.saveRecipe(RecipeShare.asNew(r, known).let { if (SafeFiles.isPlainId(it.id)) it else it.copy(id = newId()) }).also { added += it.id }
                }
                if (out != null) { became[row.recipe.id] = out.id; saved += out }
            }
            a.book?.let { b -> bookBefore = repo.getCookbook(b.id); repo.saveCookbook(join(bookBefore, b.copy(cover = b.cover?.let(::pic)), became)) }
        }
        // the recipes are here by now: a card that finds no room is said, and stops nothing
        val (linked, cardless) = cards.mapNotNull { o -> became[o.recipeId]?.takeIf { id -> originals.forRecipe(id)?.source?.isEmpty != false }?.let { it to originals.link(it, o.source.renamed(pages), emptyList()) } }
            .partition { it.second }.let { (yes, no) -> yes.map { it.first } to no.size }
        received.edit().apply { saved.forEach { putString(it.id, RecipeShare.mark(it)) } }.apply()
        return ShareResult(added.size, copied, replaced.size, todo.size - wanted.size, became.values.toList(), cardless) {
            withContext(Dispatchers.IO) {
                repo.takeBack(added); replaced.forEach { repo.restoreRecipe(it) }; linked.forEach { originals.unlink(it, drafts) }
                a.book?.let { b -> bookBefore?.let { repo.saveCookbook(it) } ?: repo.deleteCookbook(b.id) }
                received.edit().apply { added.forEach { remove(it) } }.apply()
            }
        }
    }

    /** A cookbook that is here already keeps its own title and order; recipes it does not have yet join the chapter they came in. */
    private fun join(mine: Cookbook?, theirs: Cookbook, became: Map<String, String>): Cookbook {
        val chapters = theirs.chapters.map { c -> c.copy(recipeIds = c.recipeIds.mapNotNull { became[it] }) }
        if (mine == null) return theirs.copy(chapters = chapters)
        val have = mine.chapters.flatMap { it.recipeIds }.toSet(); val out = mine.chapters.toMutableList()
        for (c in chapters) {
            val fresh = c.recipeIds.filter { it !in have }; if (fresh.isEmpty()) continue
            val i = out.indexOfFirst { it.title.equals(c.title, true) }
            if (i >= 0) out[i] = out[i].copy(recipeIds = out[i].recipeIds + fresh) else out += c.copy(recipeIds = fresh)
        }
        return mine.copy(chapters = out)
    }

    companion object { const val FOLDER = "receiving"; private const val SMALL_EDGE = 1600 }
}

/** The recipe with every picture under the name it has here. A picture that did not come along is left out. */
internal fun Recipe.withPhotos(name: (String) -> String?): Recipe = copy(
    photo = photo?.let(name), directions = directions.map { d -> if (d.image == null) d else d.copy(image = name(d.image)) },
    family = family?.let { f -> f.copy(photos = f.photos.mapNotNull { p -> name(p.file)?.let { p.copy(file = it) } }, memories = f.memories.map { m -> if (m.photo == null) m else m.copy(photo = name(m.photo)) }) },
)

private fun OriginalSource.renamed(names: Map<String, String>) = copy(files = files.map { names[it] ?: it }, cleaned = cleaned.map { names[it] ?: it }, dishPhoto = dishPhoto?.let { names[it] ?: it })
