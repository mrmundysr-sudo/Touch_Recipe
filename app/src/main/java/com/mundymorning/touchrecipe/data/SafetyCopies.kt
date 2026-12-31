package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class SafetyReason(val label: String) {
    BEFORE_RESTORE("Before a backup replaced your recipes"),
    BEFORE_DELETE_ALL("Before everything was deleted"),
    AFTER_UPDATE("When the app was updated"),
}

class SafetyCopy(val file: File, val at: Long, val reason: SafetyReason, val recipes: Int)

/**
 * Copies of the whole library made by the app itself just before something big happens, so one tap can bring it back.
 * They stay on this phone and hold the words, plans and lists; the pictures stay in the photo store, which keeps every
 * picture a safety copy still needs. That makes each copy small enough to always be made.
 */
class SafetyCopies(context: Context, private val backup: BackupManager, private val clock: () -> Long) {
    private val dir = File(context.filesDir, "safety")
    val changes = MutableStateFlow(0)

    /** Null when there is nothing to protect yet. Throws when the copy cannot be kept: what was to follow must then not happen. */
    suspend fun make(reason: SafetyReason): SafetyCopy? = withContext(Dispatchers.IO) {
        if (!backup.hasAnything()) return@withContext null
        dir.mkdirs(); SafeFiles.clearParts(dir)
        val temp = File(dir, "new.zip")
        var recipes = 0
        SafeFiles.write(temp) { out -> recipes = kotlinx.coroutines.runBlocking { backup.writeTo(NotClosing(out), files = false) }.recipes }
        val done = File(dir, "${clock()}-${reason.name}-$recipes.zip")
        if (!temp.renameTo(done)) { temp.delete(); throw IOException("the safety copy could not be put in its place") }
        all().drop(KEEP).forEach { it.file.delete() }
        changes.value++
        parse(done)
    }

    fun all(): List<SafetyCopy> = dir.listFiles()?.mapNotNull(::parse)?.sortedByDescending { it.at }.orEmpty()
    fun uri(c: SafetyCopy): Uri = Uri.fromFile(c.file)
    /** Whether this is one of these copies, not a file the person keeps somewhere. */
    fun has(uri: Uri): Boolean = uri.scheme == "file" && uri.path?.let { File(it).parentFile } == dir
    fun delete(c: SafetyCopy) { c.file.delete(); changes.value++ }
    fun eraseAll() { dir.listFiles()?.forEach { it.delete() }; changes.value++ }
    fun photosNeeded(): Set<String> = all().flatMapTo(HashSet()) { backup.photosNeededBy(it.file) }

    private fun parse(f: File): SafetyCopy? {
        val m = Regex("^(\\d+)-([A-Z_]+)-(\\d+)\\.zip$").find(f.name) ?: return null
        val reason = runCatching { SafetyReason.valueOf(m.groupValues[2]) }.getOrNull() ?: return null
        return SafetyCopy(f, m.groupValues[1].toLong(), reason, m.groupValues[3].toInt())
    }

    companion object { const val KEEP = 5 }
}
