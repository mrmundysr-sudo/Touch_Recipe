package com.mundymorning.touchrecipe.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.mundymorning.touchrecipe.core.backup.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

data class LastBackup(val at: Long, val recipes: Int)

@Serializable data class AutoBackupFile(val uri: String, val name: String, val at: Long)

/** Automatic backups into a folder the person chose once. [problem] is set when the last attempt failed, and is shown until one succeeds. */
@Serializable
data class AutoBackupState(val folder: String? = null, val folderName: String = "", val files: List<AutoBackupFile> = emptyList(), val writing: String? = null, val problem: String? = null) {
    val on: Boolean get() = folder != null
    val lastAt: Long get() = files.maxOfOrNull { it.at } ?: 0L
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(t: String?): AutoBackupState = if (t.isNullOrBlank()) AutoBackupState() else runCatching { json.decodeFromString(serializer(), t) }.getOrDefault(AutoBackupState())
        fun encode(s: AutoBackupState): String = json.encodeToString(serializer(), s)
    }
}

/**
 * Keeps a few recent backups in a folder outside the app, so the recipes survive the app being removed. The folder is chosen by the
 * person (a folder on the phone, a memory card, or one another app keeps in step with the cloud). There is no server and no account.
 * Only files made here are ever replaced or removed, and a new backup is finished and checked before an old one goes.
 */
class AutoBackup(private val context: Context, private val backup: BackupManager, private val repo: Repository, private val prefs: Prefs, private val clock: () -> Long) {
    private val lock = Mutex()
    private val resolver get() = context.contentResolver

    /** Called with the folder from Android's folder picker. */
    suspend fun choose(tree: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { resolver.takePersistableUriPermission(tree, flags) }
        prefs.setAutoBackup(AutoBackupState(folder = tree.toString(), folderName = nameOf(tree)))
        return run(force = true)
    }

    /** Stops the automatic backups. The files already saved stay where they are. */
    fun stop() {
        prefs.autoBackup.value.folder?.let { f -> runCatching { resolver.releasePersistableUriPermission(Uri.parse(f), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
        prefs.setAutoBackup(AutoBackupState())
    }

    /** Saves a backup when one is due: something changed since the last one, and that was not today. */
    suspend fun run(force: Boolean = false): Boolean = lock.withLock { withContext(Dispatchers.IO) {
        val s = prefs.autoBackup.value
        val folder = s.folder?.let(Uri::parse) ?: return@withContext false
        val now = clock()
        if (!force) {
            if (now - s.lastAt < EVERY_MS && s.problem == null) return@withContext false
            if (repo.recipeCount() == 0 || (s.lastAt > 0 && s.problem == null && repo.changedSince(s.lastAt) == 0)) return@withContext false
        }
        // a backup that was cut short by the phone last time is not a backup: clear it away first
        s.writing?.let { w -> runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(w)) } }
        var made: Uri? = null
        try {
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val name = "Touch Recipe backup ${Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()}.zip"
            made = DocumentsContract.createDocument(resolver, parent, "application/zip", name) ?: throw BackupException("The folder can’t be used any more.")
            prefs.setAutoBackup(s.copy(writing = made.toString()))
            backup.save(made)
            val files = (listOf(AutoBackupFile(made.toString(), name, now)) + s.files).sortedByDescending { it.at }
            files.drop(KEEP).forEach { f -> runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(f.uri)) } }
            prefs.setAutoBackup(s.copy(files = files.take(KEEP), writing = null, problem = null))
            true
        } catch (e: Exception) {
            made?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            prefs.setAutoBackup(s.copy(writing = null, problem = (e as? BackupException)?.message ?: "The folder “${s.folderName}” can’t be used any more. Choose it again, or pick another."))
            false
        }
    } }

    private fun nameOf(tree: Uri): String = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null as android.os.Bundle?, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/').orEmpty().ifEmpty { "your folder" }

    companion object { const val KEEP = 3; const val EVERY_MS = 20L * 3600 * 1000 }
}
