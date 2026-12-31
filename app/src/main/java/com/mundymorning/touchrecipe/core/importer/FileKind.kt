package com.mundymorning.touchrecipe.core.importer

/**
 * What a file is, told from its first bytes. Mail programs and Android's own Files app often hand a file over as "some file", without a name or a kind;
 * a recipe sent as a PDF or a photo should then still be read instead of being refused.
 */
object FileKind {
    /** How much of a file is needed to tell. */
    const val HEAD = 4096

    /** The kind, as a media type; null for a Touch Recipe file (a ZIP or JSON, which are looked into elsewhere) and for anything that can't be read as a recipe. */
    fun of(head: ByteArray): String? {
        fun at(i: Int, s: String) = head.size >= i + s.length && s.indices.all { head[i + it] == s[it].code.toByte() }
        return when {
            head.isEmpty() || at(0, "PK") -> null
            at(0, "%PDF") -> "application/pdf"
            head.size > 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "image/jpeg"
            head[0] == 0x89.toByte() && at(1, "PNG") -> "image/png"
            at(0, "GIF8") -> "image/gif"
            at(0, "RIFF") && at(8, "WEBP") -> "image/webp"
            at(4, "ftyp") && listOf("heic", "heix", "hevc", "mif1", "msf1", "avif").any { at(8, it) } -> "image/heic"
            else -> words(head)
        }
    }

    /** Only something that really is text; the last letter may be cut in half, so the very end does not count. */
    private fun words(head: ByteArray): String? {
        if (head.any { it in 0..8 || it in 14..26 }) return null
        val text = head.decodeToString().removePrefix("\uFEFF"); val odd = text.dropLast(1).count { it == '\uFFFD' }
        if (odd > text.length / 200) return null
        val start = text.trimStart()
        return when { start.isEmpty() || start[0] == '{' || start[0] == '[' -> null; start[0] == '<' -> "text/html"; else -> "text/plain" }
    }
}
