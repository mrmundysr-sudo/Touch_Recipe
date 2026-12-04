package com.mundymorning.touchrecipe.core.importer

import kotlin.math.roundToInt

object Durations {
    private val durationWords = Regex("""\b(prep(aration)?|cook(ing)?|total|ready in|active|inactive|bake|baking|chill(ing)?|rest(ing)?|time|takes?|about|approx(imately)?|only|just|and|or|to)\b""", RegexOption.IGNORE_CASE)
    private val durationAmounts = Regex("""(?:\bPT?[0-9WDHMS.,]+\b|(?:\d+(?:[.,]\d+)?\s*[¼½¾⅓⅔⅛]?|[¼½¾⅓⅔⅛])\s*(?:hours?|hrs?|h|minutes?|mins?|m|days?|d|seconds?|secs?|s)\b\.?|\d+\s*/\s*\d+|[¼½¾⅓⅔⅛]|\d+)""", RegexOption.IGNORE_CASE)
    /** A "description" that is only a time ("20 Mins", "Total Time: 1 hr 5 mins", "PT20M"): the Prep / Cook / Total tiles already show times, so it is not a description. */
    fun isOnlyDuration(text: String?): Boolean {
        val s = text?.trim().orEmpty(); if (s.isEmpty()) return false
        if (s.none { it.isDigit() }) return false
        return !durationAmounts.replace(durationWords.replace(s, " "), " ").any { it.isLetterOrDigit() }
    }
    /** [text] unless it is only a duration. */
    fun descriptionOrBlank(text: String?): String = text?.takeUnless { isOnlyDuration(it) }.orEmpty()

    /** ISO-8601 ("PT1H30M", "P0DT0H20M") or loose text ("1 hr 15 min", "45 minutes") to whole minutes. */
    fun toMinutes(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val iso = Regex("""^P(?:(\d+(?:[.,]\d+)?)W)?(?:(\d+(?:[.,]\d+)?)D)?(?:T(?:(\d+(?:[.,]\d+)?)H)?(?:(\d+(?:[.,]\d+)?)M)?(?:(\d+(?:[.,]\d+)?)S)?)?$""", RegexOption.IGNORE_CASE).find(s)
        if (iso != null && s.length > 1) {
            fun g(i: Int) = iso.groupValues[i].replace(',', '.').toDoubleOrNull() ?: 0.0
            val minutes = g(1) * 7 * 24 * 60 + g(2) * 24 * 60 + g(3) * 60 + g(4) + g(5) / 60
            return if (minutes > 0) minutes.roundToInt().coerceAtLeast(1) else null
        }
        return looseMinutes(s)
    }

    fun looseMinutes(s: String): Int? {
        var total = 0.0
        var found = false
        Regex("""(\d+(?:[.,]\d+)?)\s*(days?|d|hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b""", RegexOption.IGNORE_CASE).findAll(s).forEach {
            val v = it.groupValues[1].replace(',', '.').toDouble()
            val u = it.groupValues[2].lowercase()
            total += when {
                u.startsWith("d") -> v * 1440
                u.startsWith("h") -> v * 60
                u.startsWith("m") -> v
                else -> v / 60
            }
            found = true
        }
        if (!found) {
            val plain = Regex("""^\d+$""").find(s.trim())
            if (plain != null) return plain.value.toInt()
            return null
        }
        return if (total > 0) total.roundToInt().coerceAtLeast(1) else null
    }

    private val glyph = mapOf('¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅐' to 1 / 7.0, '⅑' to 1 / 9.0, '⅒' to 0.1, '⅓' to 1 / 3.0, '⅔' to 2 / 3.0, '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8,
        '⅙' to 1 / 6.0, '⅚' to 5 / 6.0, '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875)
    /** One amount: "10", "1.5", "1 1/2", "1½", "1/2" or "½". */
    private const val AMT = """(\d+(?:[.,]\d+)?(?:\s+\d+/\d+|\s*[¼½¾⅐-⅞])?|\d+/\d+|[¼½¾⅐-⅞])"""
    private val timerRe = Regex("$AMT(?:\\s*(?:-|–|to|or)\\s*$AMT)?\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\\b", RegexOption.IGNORE_CASE)

    private fun amount(t: String): Double {
        val s = t.trim()
        Regex("""^(\d+(?:[.,]\d+)?)\s+(\d+)/(\d+)$""").find(s)?.let { return it.groupValues[1].replace(',', '.').toDouble() + it.groupValues[2].toDouble() / it.groupValues[3].toDouble() }
        Regex("""^(\d+)/(\d+)$""").find(s)?.let { return it.groupValues[1].toDouble() / it.groupValues[2].toDouble() }
        Regex("""^(\d+(?:[.,]\d+)?)\s*([¼½¾⅐-⅞])$""").find(s)?.let { return it.groupValues[1].replace(',', '.').toDouble() + (glyph[it.groupValues[2][0]] ?: 0.0) }
        if (s.length == 1 && glyph.containsKey(s[0])) return glyph.getValue(s[0])
        return s.replace(',', '.').toDouble()
    }

    /** Finds a countdown worth offering in Cook Mode, e.g. "simmer for 10-15 minutes" -> 600 s (lower bound). Fractions count: "1 1/2 hours", "1½ hours". */
    fun timerSeconds(direction: String): Int? {
        val m = timerRe.find(direction) ?: return null
        val v = amount(m.groupValues[1])
        val u = m.groupValues[3].lowercase()
        val seconds = when {
            u.startsWith("h") -> v * 3600
            u.startsWith("m") -> v * 60
            else -> v
        }
        val r = seconds.roundToInt()
        return if (r in 5..(24 * 3600)) r else null
    }
}
