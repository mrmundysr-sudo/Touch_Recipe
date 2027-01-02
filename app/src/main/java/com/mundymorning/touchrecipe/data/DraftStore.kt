package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import com.mundymorning.touchrecipe.core.model.HelpNote
import com.mundymorning.touchrecipe.core.model.OriginalSource
import com.mundymorning.touchrecipe.core.model.RecipeOriginal
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Private storage for originals: page snapshots, imported PDFs and recipe photos or scans, exactly as they were given.
 * Nothing here is ever removed automatically. A file goes only when the user deletes the draft or the stored original it belongs to.
 */
class OriginalStore(context: Context) {
    private val dir = File(context.filesDir, "originals").apply { mkdirs() }
    private val links = File(dir, "recipes").apply { mkdirs() }
    private val resolver = context.contentResolver
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    /** Bumped whenever a recipe's stored original changes, so screens showing it refresh. */
    val changes = MutableStateFlow(0)

    fun file(name: String) = File(dir, name)
    fun exists(name: String) = name.isNotBlank() && file(name).isFile

    fun saveBytes(bytes: ByteArray, extension: String, maxBytes: Int = MAX_FILE): String? = runCatching {
        if (bytes.isEmpty() || bytes.size > maxBytes) return null
        val name = newName(extension)
        SafeFiles.write(file(name), bytes); name
    }.getOrNull()

    private fun newName(extension: String) = UUID.randomUUID().toString() + "." + extension.trimStart('.').lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "bin" }

    /** Takes a file from a backup or a shared recipe exactly as it is. An existing original with that name is left alone. */
    fun take(name: String, bytes: ByteArray): String? {
        if (!SafeFiles.isPlainName(name)) return null
        if (!exists(name)) SafeFiles.write(file(name), bytes)
        return name
    }

    /** Takes a page that came with a shared recipe. */
    internal fun adopt(from: File): String = SafeFiles.adopt(from, dir)

    fun saveText(text: String, extension: String): String? = saveBytes(text.take(MAX_TEXT).toByteArray(Charsets.UTF_8), extension)

    /** Copies the document or picture the user chose, unchanged. Returns null when it cannot be read or is too large to keep. */
    fun copyFromUri(uri: Uri, extension: String): String? = runCatching {
        val name = newName(extension)
        resolver.openInputStream(uri)!!.use { input -> SafeFiles.write(file(name)) { out ->
            val buf = ByteArray(64 * 1024); var total = 0L
            while (true) { val n = input.read(buf); if (n < 0) break; total += n; check(total <= MAX_FILE) { "too large to keep" }; out.write(buf, 0, n) }
            check(total > 0) { "empty" }
        } }
        name
    }.getOrNull()

    // ---- originals of saved recipes ----
    fun forRecipe(recipeId: String): RecipeOriginal? = if (!SafeFiles.isPlainId(recipeId)) null else read(File(links, "$recipeId.json"))
    /** A straightened copy that is gone is not named any more. Then the photo is shown, printed and sent as it was taken, and not an empty frame. */
    private fun read(f: File): RecipeOriginal? = runCatching { json.decodeFromString<RecipeOriginal>(f.readText()) }.getOrNull()?.let { o ->
        if (o.source.cleaned.all { it.isBlank() || exists(it) }) o else o.copy(source = o.source.copy(cleaned = o.source.cleaned.map { if (exists(it)) it else "" }))
    }

    /** Keeps an original with a recipe. False when it could not be written (a full phone), so the caller can say so. */
    fun link(recipeId: String, source: OriginalSource, helpNotes: List<HelpNote>): Boolean {
        if (source.isEmpty && helpNotes.isEmpty()) return true
        if (!SafeFiles.isPlainId(recipeId)) return false
        val ok = runCatching { SafeFiles.write(File(links, "$recipeId.json"), json.encodeToString(RecipeOriginal(recipeId, source, helpNotes)).toByteArray()) }.isSuccess
        changes.value++
        return ok
    }

    /** Takes back a link made a moment ago. The files are the caller's business. */
    fun forgetLink(recipeId: String) { if (SafeFiles.isPlainId(recipeId)) { File(links, "$recipeId.json").delete(); changes.value++ } }

    /** Adds pictures to a recipe's original: a card's other side, or a page found later. What is already kept stays first and untouched. */
    fun addPictures(recipeId: String, names: List<String>, now: Long): Boolean {
        if (names.isEmpty()) return true
        val old = forRecipe(recipeId)
        val s = old?.source?.takeIf { !it.isEmpty }
        val source = when {
            s == null -> OriginalSource(com.mundymorning.touchrecipe.core.model.SourceKind.IMAGE, files = names, capturedAt = now)
            s.kind == com.mundymorning.touchrecipe.core.model.SourceKind.IMAGE -> s.copy(files = s.files + names, cleaned = if (s.cleaned.isEmpty()) s.cleaned else s.cleaned + List(s.files.size - s.cleaned.size + names.size) { "" })
            else -> return false
        }
        return link(recipeId, source, old?.helpNotes.orEmpty())
    }

    fun updateHelp(recipeId: String, f: (List<HelpNote>) -> List<HelpNote>) { forRecipe(recipeId)?.let { link(recipeId, it.source, f(it.helpNotes)) } }

    /** Removes the stored original of one recipe (the user asked for it). Files still used by a draft or another recipe are left alone. */
    fun unlink(recipeId: String, drafts: DraftStore? = null) {
        val o = forRecipe(recipeId) ?: return
        File(links, "$recipeId.json").delete()
        deleteUnreferenced(o.source.allFiles, drafts)
        changes.value++
    }

    /**
     * "Remove the stored copy": the pictures and the PDF go for good; the text, the address and the questions stay. Files that something unfinished still needs are left alone.
     * On a phone without room, where this is wanted most, the note about it cannot be written first. Then the files go first and make room for it, and the old note, with the
     * text in it, stays until the new one is there. False when not even that worked.
     */
    fun removeFiles(recipeId: String, drafts: DraftStore? = null): Boolean {
        val o = forRecipe(recipeId) ?: return true; val rest = o.source.copy(files = emptyList(), cleaned = emptyList(), dishPhoto = null)
        fun note() = if (rest.isEmpty && o.helpNotes.isEmpty()) { forgetLink(recipeId); true } else link(recipeId, rest, o.helpNotes)   // of a card that was only a picture nothing is left to keep
        val noted = note(); deleteUnreferenced(o.source.allFiles, drafts, but = recipeId); changes.value++
        return noted || note()
    }

    /** `but`: the recipe that lets go of them, whose own note may still name them. */
    fun deleteUnreferenced(names: List<String>, drafts: DraftStore?, but: String? = null) {
        val used = allLinked().filter { it.recipeId != but }.flatMap { it.source.allFiles }.toSet() + drafts?.all().orEmpty().flatMap { it.source.allFiles }
        names.filter { it !in used }.forEach { file(it).delete() }
    }

    fun allLinked(): List<RecipeOriginal> = links.listFiles()?.mapNotNull(::read).orEmpty()
    fun bytesUsed(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    fun bytesOf(names: List<String>): Long = names.sumOf { file(it).takeIf { f -> f.isFile }?.length() ?: 0L }

    /** Everything kept here, without knowing whose it is: used by backups and by "Delete everything". */
    fun allFiles(): List<File> = dir.listFiles()?.filter { it.isFile }.orEmpty()
    fun eraseAll() { allFiles().forEach { it.delete() }; links.listFiles()?.forEach { it.delete() }; changes.value++ }

    /** A photograph of a handwritten card from a 200-megapixel phone camera can pass 60 MB, and it is exactly what must not be turned away. */
    companion object { const val MAX_FILE = 150 * 1024 * 1024; const val MAX_TEXT = 2_000_000 }
}

/** Unfinished recipes, one small file each, rewritten after every change so nothing is lost to an interruption. */
class DraftStore(context: Context) {
    private val dir = File(context.filesDir, "drafts").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val changes = MutableStateFlow(0)

    /** False when it could not be written, for example because the phone is full: what it was made from must then stay where it is. */
    @Synchronized fun save(d: RescueDraft): Boolean {
        val done = SafeFiles.isPlainId(d.id) && runCatching { SafeFiles.write(File(dir, d.id + ".json"), json.encodeToString(d).toByteArray()) }.isSuccess
        changes.value++; return done
    }
    /** Under its own name, or a new one of the same kind when something else has that already. */
    @Synchronized fun add(d: RescueDraft): Boolean = save(if (SafeFiles.isPlainId(d.id) && !File(dir, d.id + ".json").exists()) d else d.copy(id = (if (d.id.startsWith(Rescue.OPEN)) Rescue.OPEN else "") + com.mundymorning.touchrecipe.core.model.newId()))
    fun get(id: String): RescueDraft? = runCatching { json.decodeFromString<RescueDraft>(File(dir, "$id.json").readText()) }.getOrNull()
    fun all(): List<RescueDraft> = dir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { f -> runCatching { json.decodeFromString<RescueDraft>(f.readText()) }.getOrNull() }.orEmpty().sortedByDescending { it.updatedAt }
    fun count(): Int = dir.listFiles { f -> f.name.endsWith(".json") }?.size ?: 0
    /** Removes the draft record only; the caller decides what happens to its original files. */
    @Synchronized fun delete(id: String) { File(dir, "$id.json").delete(); changes.value++ }
    @Synchronized fun eraseAll() { dir.listFiles()?.forEach { it.delete() }; changes.value++ }
}
