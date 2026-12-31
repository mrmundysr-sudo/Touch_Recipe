package com.mundymorning.touchrecipe.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.math.max

/** Recipe and family photos live in the app's private storage, scaled down to keep the library fast and small. */
class PhotoStore(private val context: Context) {
    private val dir = File(context.filesDir, "photos").apply { mkdirs() }
    fun file(name: String) = File(dir, name)
    fun exists(name: String?) = name != null && file(name).isFile

    /** Reads any picture the phone can open. The picture goes through a file, never through memory whole, so a 200-megapixel photo works too. */
    fun saveFromUri(uri: Uri): String? = runCatching { context.contentResolver.openInputStream(uri)?.use { saveStream(it) } }.getOrNull()

    fun saveBytes(bytes: ByteArray): String? = saveStream(bytes.inputStream())

    private fun saveStream(input: InputStream): String? {
        val temp = File.createTempFile("photo", ".in", context.cacheDir)
        return try {
            temp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var total = 0L
                while (true) { val n = input.read(buf); if (n < 0) break; total += n; if (total > MAX_BYTES) return null; out.write(buf, 0, n) }
            }
            saveFile(temp)
        } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null } finally { temp.delete() }
    }

    private fun saveFile(source: File): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE * 2) sample *= 2
        var bmp = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = runCatching { ExifInterface(source).rotationDegrees }.getOrDefault(0)
        val scale = MAX_EDGE.toFloat() / max(bmp.width, bmp.height)
        if (scale < 1f || rotation != 0) {
            val m = android.graphics.Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rotation != 0) postRotate(rotation.toFloat()) }
            val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (turned !== bmp) bmp.recycle()
            bmp = turned
        }
        val name = UUID.randomUUID().toString() + ".jpg"
        SafeFiles.write(file(name)) { bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        bmp.recycle()
        return name
    }

    /** Takes a file from a backup or a shared recipe exactly as it is. An existing photo with that name is left alone. */
    fun take(name: String, bytes: ByteArray): String? {
        if (!SafeFiles.isPlainName(name)) return null
        if (!exists(name)) SafeFiles.write(file(name), bytes)
        return name
    }

    /** Takes a picture that came with a shared recipe. */
    internal fun adopt(from: File): String = SafeFiles.adopt(from, dir)

    fun delete(name: String?) { if (name != null) file(name).delete() }

    /** Held while pictures arrive that no recipe names yet, and while unused ones are taken away, so that the two never meet. */
    val quiet = kotlinx.coroutines.sync.Mutex()

    /** Removes photo files nothing refers to any more. Only files older than a week, so a recipe being edited or undone is safe. */
    fun sweep(referenced: Set<String>, now: Long = System.currentTimeMillis()): Int {
        SafeFiles.clearParts(dir)
        return dir.listFiles()?.filter { it.isFile && it.name !in referenced && it.lastModified() < now - GRACE_MS }?.count { it.delete() } ?: 0
    }

    fun all(): List<File> = dir.listFiles()?.filter { it.isFile }.orEmpty()
    fun bytesUsed(): Long = all().sumOf { it.length() }

    companion object {
        /** Large enough to print about 17 cm (7 in) wide at book quality, small enough for hundreds of recipes. */
        const val MAX_EDGE = 2048
        const val QUALITY = 86
        const val MAX_BYTES = 200L * 1024 * 1024
        const val GRACE_MS = 7L * 24 * 3600 * 1000
    }
}
