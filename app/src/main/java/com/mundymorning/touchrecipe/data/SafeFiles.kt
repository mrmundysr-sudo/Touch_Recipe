package com.mundymorning.touchrecipe.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/** Writes files so that they are either completely there or not there at all, even if the phone loses power halfway through. */
object SafeFiles {
    fun write(target: File, bytes: ByteArray) = write(target) { it.write(bytes) }

    fun write(target: File, fill: (OutputStream) -> Unit) {
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + PART)
        try {
            FileOutputStream(part).use { out -> fill(out); out.flush(); out.fd.sync() }
            if (!part.renameTo(target)) throw IOException("could not put ${target.name} in place")
        } finally { part.delete() }
    }

    /** Leftovers of a write that was interrupted. They were never in use. */
    fun clearParts(dir: File) { dir.listFiles { f -> f.name.endsWith(PART) }?.forEach { it.delete() } }

    private val fileName = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,80}\\.[A-Za-z0-9]{1,8}$")
    private val idText = Regex("^[A-Za-z0-9_-]{1,80}$")
    /** A plain file name the app could have made itself. Names inside files that other people send are never trusted further than this. */
    fun isPlainName(name: String?): Boolean = name != null && fileName.matches(name)
    /** An id that is also used as a file name. */
    fun isPlainId(id: String?): Boolean = id != null && idText.matches(id)

    private const val PART = ".part"
}
