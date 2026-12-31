package com.mundymorning.touchrecipe.data

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * What Android's own backup takes when the person has it turned on, and what moves when they set up a new phone.
 *
 * A cloud backup holds at most 25 MB for each app, and an app that offers more gets nothing saved at all. So the words always go
 * first: the recipes, plans, lists and settings. Pictures follow, smallest first, for as long as there is room. A direct
 * phone-to-phone transfer has no such limit and takes everything. Android only offers this to the person's own Google account
 * or new phone; Touch Recipe never sees it.
 */
class FamilyBackupAgent : BackupAgent() {
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        val direct = Build.VERSION.SDK_INT >= 28 && data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0
        val (words, pictures) = plan(filesDir, getDatabasePath("x").parentFile!!, File(applicationInfo.dataDir, "shared_prefs"))
        words.filter { it.name.endsWith(".db") }.forEach(::settle)
        var room = if (direct || data.quota <= 0) Long.MAX_VALUE else data.quota - RESERVE
        folders(filesDir).forEach { fullBackupFile(it, data); room -= HEADER }
        words.filter { it.isFile }.forEach { fullBackupFile(it, data); room -= cost(it) }
        for (f in pictures) { if (cost(f) > room) break; fullBackupFile(f, data); room -= cost(f) }
    }

    /** Folds the write-ahead file into the database, so the one file that is saved holds the latest change. */
    private fun settle(db: File) { runCatching { SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READWRITE).use { d -> d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } } } }

    companion object {
        /** Room for the archive's own bookkeeping. */
        const val RESERVE = 1024L * 1024
        /** A file's size in the archive: whole 512-byte blocks and a header. */
        fun cost(f: File): Long = f.length() + HEADER
        private const val HEADER = 2048L
        private val kept = listOf("photos", "originals", "drafts", "editor", "coupon-wallet")

        /**
         * The folders themselves, from the outside in. On the new phone Android puts a file back only when it lies in a folder that is already there
         * (its rules in res/xml name folders, and a folder it cannot find counts as the name of a file). Without these, every picture would be dropped in silence.
         */
        fun folders(files: File): List<File> = kept.flatMap { File(files, it).walkTopDown().filter(File::isDirectory).toList() }

        /** What to save: everything written down first, then pictures from the smallest up, so as many as possible fit. */
        fun plan(files: File, databases: File, prefs: File): Pair<List<File>, List<File>> {
            fun inside(name: String) = File(files, name).walkTopDown().filter { it.isFile }.toList()
            val db = listOf("touch_recipe.db", "grocery.db").flatMap { n -> listOf(File(databases, n), File(databases, "$n-wal")) }.filter { it.isFile }
            val settings = listOf("touch_recipe_prefs.xml", "shopping.xml").map { File(prefs, it) }.filter { it.isFile }
            val records = inside("originals/recipes") + inside("drafts") + inside("editor") + inside("coupon-wallet").filter { it.name == "index.json" }
            val pictures = (inside("photos") + File(files, "originals").listFiles().orEmpty().filter { it.isFile } + inside("coupon-wallet").filter { it.name != "index.json" }).filterNot { it.name.endsWith(".part") }.sortedBy { it.length() }
            return (db + settings + records) to pictures
        }
    }
}
