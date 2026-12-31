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

    fun moveIn(from: File, to: File) { to.parentFile?.mkdirs(); if (!from.renameTo(to)) write(to) { out -> from.inputStream().use { it.copyTo(out) } } }

    fun same(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        a.inputStream().buffered(64 * 1024).use { x -> b.inputStream().buffered(64 * 1024).use { y -> while (true) { val n = x.read(); if (n != y.read()) return false; if (n < 0) return true } } }
    }

    /** Takes a file from outside into [dir] under its own name, or under a new one when that name already means another picture. Returns the name it has now. */
    fun adopt(from: File, dir: File): String {
        val to = File(dir, from.name)
        if (!to.exists()) { moveIn(from, to); return to.name }
        if (same(from, to)) return to.name
        return File(dir, "${java.util.UUID.randomUUID()}.${from.extension}").also { moveIn(from, it) }.name
    }

    /** Leftovers of a write that was interrupted. They were never in use. One that is younger than an hour may still be growing. */
    fun clearParts(dir: File) { dir.listFiles { f -> f.name.endsWith(PART) && f.lastModified() < System.currentTimeMillis() - 3_600_000L }?.forEach { it.delete() } }

    private val fileName = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,80}\\.[A-Za-z0-9]{1,8}$")
    private val idText = Regex("^[A-Za-z0-9_-]{1,80}$")
    /** A plain file name the app could have made itself. Names inside files that other people send are never trusted further than this. */
    fun isPlainName(name: String?): Boolean = name != null && fileName.matches(name)
    /** An id that is also used as a file name. */
    fun isPlainId(id: String?): Boolean = id != null && idText.matches(id)

    private const val PART = ".part"
}
