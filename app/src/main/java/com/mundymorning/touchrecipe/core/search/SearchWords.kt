package com.mundymorning.touchrecipe.core.search

import java.text.Normalizer

/**
 * What a search compares. Nobody types accents, and a phone's keyboard writes ’ where a website has ':
 * "grandmas creme brulee" has to find "Grandma’s Crème Brûlée". The iPhone app has the same rules (www/js/engine/searchwords.js),
 * and tests/fixtures/search.json is asked of both.
 */
object SearchWords {
    /** Small letters without accents, vowel points or apostrophes. */
    fun plain(text: String): String {
        val low = text.lowercase()
        if (low.all { it.code < 128 && it != '\'' && it != '`' }) return low
        val b = StringBuilder(low.length)
        for (c in Normalizer.normalize(low, Normalizer.Form.NFD)) when (c) {
            '\'', '`', '’', '‘', 'ʼ', '´', '′', in '\u0300'..'\u036f', in '\u0591'..'\u05c7', in '\u064b'..'\u065f' -> Unit
            'œ' -> b.append("oe"); 'æ' -> b.append("ae"); 'ß' -> b.append("ss"); 'ø' -> b.append('o'); 'ł' -> b.append('l'); 'đ' -> b.append('d'); 'ı' -> b.append('i')
            '\u00a0', '\u2009', '\u202f' -> b.append(' '); '‐', '‑', '–', '—' -> b.append('-')
            else -> b.append(c)
        }
        return b.toString()
    }

    /** What was asked for, word by word. "Mac & cheese," asks for two words, not for a sign and a comma. */
    fun of(query: String): List<String> {
        val all = plain(query).split(spaces).filter { it.isNotEmpty() }
        return all.map { w -> w.trim { !it.isLetterOrDigit() } }.filter { it.isNotEmpty() && it != "and" }.ifEmpty { all }
    }

    /** Every word has to be somewhere in [text], which is [plain] already. "Berries" also finds a berry, and "berry" the berries. */
    fun allIn(text: String, words: List<String>): Boolean = words.all { inside(text, it) }

    private val spaces = Regex("""\s+""")

    private fun inside(text: String, word: String): Boolean {
        if (word in text) return true
        val n = word.length
        if (n > 3 && word[n - 1] == 'y' && word[n - 2] !in "aeiou" && word.dropLast(1) + "ies" in text) return true
        if (n < 4 || word[n - 1] != 's' || word[n - 2] == 's') return false
        // one of many, but only as a word of its own: "peas" is a pea, never a peach
        return whole(text, word.dropLast(1)) || (word[n - 2] == 'e' && whole(text, word.dropLast(2))) || (word.endsWith("ies") && whole(text, word.dropLast(3) + "y"))
    }

    private fun whole(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            if (text.getOrNull(i - 1)?.isLetter() != true && text.getOrNull(i + word.length)?.isLetter() != true) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }
}
