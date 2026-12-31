package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Files that arrive as "some file": told apart by what is inside. */
class FileKindTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun picturesAndDocumentsAreKnownByTheirFirstBytes() {
        assertEquals("application/pdf", FileKind.of("%PDF-1.7\n%âãÏÓ\n1 0 obj".toByteArray()))
        assertEquals("image/jpeg", FileKind.of(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 16) + "JFIF".toByteArray()))
        assertEquals("image/png", FileKind.of(bytes(0x89) + "PNG\r\n".toByteArray() + bytes(0x1A, 0x0A)))
        assertEquals("image/webp", FileKind.of("RIFF".toByteArray() + bytes(1, 2, 3, 4) + "WEBPVP8 ".toByteArray()))
        assertEquals("image/heic", FileKind.of(bytes(0, 0, 0, 24) + "ftypheic".toByteArray()))
    }

    @Test fun wordsAreReadAsAPageOrAsText() {
        assertEquals("text/html", FileKind.of("\n  <!DOCTYPE html><html><body>Soup</body></html>".toByteArray()))
        assertEquals("text/plain", FileKind.of("Grandma’s Soup\n\n1½ lb potatoes\n2 cups broth\n".toByteArray()))
        val long = "Crème fraîche, jalapeño, 1½ cups. ".repeat(200).toByteArray()
        for (cut in 4090..4096) assertEquals("a letter cut in half at $cut", "text/plain", FileKind.of(long.copyOf(cut)))
    }

    @Test fun ourOwnFilesAndUnreadableOnesHaveNoKind() {
        assertNull("a ZIP is looked into elsewhere", FileKind.of("PK".toByteArray() + bytes(3, 4, 20, 0)))
        assertNull("an old backup is plain JSON", FileKind.of("{\"format\":\"touch-recipe-backup\"}".toByteArray()))
        assertNull(FileKind.of(ByteArray(0)))
        assertNull(FileKind.of(ByteArray(600) { (it * 37 % 251).toByte() }))
        assertNull("a letter in another alphabet's encoding is not text we can read", FileKind.of(ByteArray(300) { 0xE9.toByte() }))
    }
}
