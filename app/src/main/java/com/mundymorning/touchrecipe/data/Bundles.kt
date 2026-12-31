package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import com.mundymorning.touchrecipe.core.backup.BackupCodec
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.backup.BackupFile
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A backup or a shared file, unpacked and checked in a folder of its own. Nothing in the library has been touched. */
internal class Unpacked(val file: BackupFile, private val dir: File) {
    val photos: List<File> get() = File(dir, "photos").listFiles()?.filter { it.isFile }.orEmpty()
    val originals: List<File> get() = File(dir, "originals").listFiles()?.filter { it.isFile }.orEmpty()
    val shopping: File? get() = File(dir, Bundles.SHOPPING).takeIf { it.isFile }
    fun photo(name: String): File? = File(dir, "photos/$name").takeIf { SafeFiles.isPlainName(name) && it.isFile }
    /** Pictures that should have been inside and are not. */
    val missing: Int get() = file.contents?.let { (it.photos - photos.size).coerceAtLeast(0) + (it.originals - originals.size).coerceAtLeast(0) } ?: 0
    fun clear() = Bundles.close(dir)
}

internal object Bundles {
    const val SHOPPING = "shopping.json"
    private const val MAX_DATA = 512L * 1024 * 1024
    private const val MAX_TOTAL = 12L * 1024 * 1024 * 1024
    private const val MAX_PARTS = 200_000

    /** The folders somebody has open at this moment. Whatever else lies beside them was left behind by an app that was closed in the middle. */
    private val open = java.util.Collections.synchronizedSet(HashSet<File>())
    fun tidy(context: Context) = listOf(RESTORING, Sharing.FOLDER).forEach { place -> File(context.filesDir, place).listFiles()?.filter { it !in open }?.forEach { it.deleteRecursively() } }
    fun close(dir: File) { dir.deleteRecursively(); open -= dir; dir.parentFile?.delete() }   // the place itself only goes when nothing else is open
    const val RESTORING = "restoring"

    private fun open(context: Context, uri: Uri): InputStream = try { if (uri.scheme == "file") File(uri.path!!).inputStream() else context.contentResolver.openInputStream(uri) } catch (e: Exception) { null } ?: throw BackupException("The file could not be opened.")

    /** Reads only the words at the beginning of a file, to tell what kind it is. Null when they cannot be read. */
    fun words(context: Context, uri: Uri): BackupFile? = runCatching {
        BackupCodec.readWhatIsThere {
            val b = BufferedInputStream(open(context, uri), 64 * 1024)
            b.mark(8); val zipped = b.read() == 'P'.code && b.read() == 'K'.code; b.reset()
            if (!zipped) b else ZipInputStream(b).also { z -> while (true) { val e = z.nextEntry ?: throw BackupException("This file has no recipes in it."); if (e.name == "data.json") break } }
        }
    }.getOrNull()

    /** Streams the whole file into a new folder inside [folder], one part at a time, whatever its size. [broken] is said when it was cut short or damaged. */
    fun unpack(context: Context, uri: Uri, folder: String, broken: String): Unpacked {
        tidy(context)
        val dir = File(File(context.filesDir, folder), java.util.UUID.randomUUID().toString()).also { open += it; it.mkdirs() }
        try {
            BufferedInputStream(open(context, uri), 64 * 1024).use { b ->
                b.mark(8); val zipped = b.read() == 'P'.code && b.read() == 'K'.code; b.reset()
                var data: BackupFile? = null; var parts = 0; var total = 0L
                fun keep(z: InputStream, to: File, limit: Long) {
                    to.parentFile?.mkdirs()
                    FileOutputStream(to).use { out ->
                        val buf = ByteArray(64 * 1024); var size = 0L
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            size += n; total += n
                            if (size > limit || total > MAX_TOTAL) throw BackupException("This file is too large.")
                            out.write(buf, 0, n)
                        }
                    }
                }
                fun words(z: InputStream): BackupFile { val f = File(dir, "data.json"); keep(z, f, MAX_DATA); return BackupCodec.readWhatIsThere { f.inputStream().buffered() } }
                if (!zipped) return Unpacked(words(b), dir)
                ZipInputStream(b).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (++parts > MAX_PARTS) throw BackupException("This file is too large.")
                        val name = e.name.substringAfter('/', "")
                        when {
                            e.isDirectory -> Unit
                            e.name == "data.json" -> data = words(z)
                            e.name == SHOPPING -> keep(z, File(dir, SHOPPING), MAX_DATA)
                            // names from outside are only ever used when they are plain file names
                            e.name.startsWith("photos/") && SafeFiles.isPlainName(name) -> keep(z, File(dir, "photos/$name"), PhotoStore.MAX_BYTES)
                            e.name.startsWith("originals/") && SafeFiles.isPlainName(name) -> keep(z, File(dir, "originals/$name"), OriginalStore.MAX_FILE.toLong())
                        }
                    }
                }
                return Unpacked(data ?: throw BackupException("This file has no recipes in it."), dir)
            }
        } catch (e: BackupException) { close(dir); throw e
        } catch (e: IOException) {
            close(dir)
            throw BackupException(if (BackupManager.outOfSpace(e)) "There isn’t enough free space on this phone to open the file. Nothing was changed." else broken, e)
        }
    }
}
