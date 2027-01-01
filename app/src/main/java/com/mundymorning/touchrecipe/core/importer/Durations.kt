package com.mundymorning.touchrecipe.core.importer

import kotlin.math.roundToInt

object Durations {
    private val glyph = mapOf('¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅐' to 1 / 7.0, '⅑' to 1 / 9.0, '⅒' to 0.1, '⅓' to 1 / 3.0, '⅔' to 2 / 3.0, '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8,
        '⅙' to 1 / 6.0, '⅚' to 5 / 6.0, '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875)
    /** The amounts people write before "hours" and "minutes": "1 1/2", "1-1/2", "1½", "3/4", "½", "1:30", "1.5", "90". */
    private const val AMT = """(\d+:[0-5]\d|\d+(?:(?:\s+|-)\d+[/⁄]\d+|\s*[¼½¾⅐-⅞])|\d+[/⁄]\d+|[¼½¾⅐-⅞]|\d+(?:[.,]\d+)?)"""
    private val clock = Regex("""^(\d+):(\d\d)$"""); private val mixed = Regex("""^(\d+)(?:\s+|-)(\d+)[/⁄](\d+)$""")
    private val fraction = Regex("""^(\d+)[/⁄](\d+)$"""); private val withGlyph = Regex("""^(\d+)\s*([¼½¾⅐-⅞])$""")

    /** "3/4" is a fraction, "11/2" is "1 1/2" whose gap got lost on the way, and "10/15" a choice, of which the longer one counts. */
    private fun over(a: String, b: String): Double {
        val d = b.toDouble(); val last = a.last().digitToInt()
        return if (d in 2.0..4.0 && last > 0 && last < d) (if (a.length > 1) a.dropLast(1).toDouble() else 0.0) + last / d else maxOf(a.toDouble(), d)
    }
    private fun amount(t: String): Double {
        val s = t.trim()
        clock.find(s)?.destructured?.let { (h, m) -> return h.toDouble() + m.toDouble() / 60 }
        mixed.find(s)?.destructured?.let { (w, n, d) -> return w.toDouble() + (if (d.toDouble() > 0) n.toDouble() / d.toDouble() else 0.0) }
        fraction.find(s)?.destructured?.let { (n, d) -> return over(n, d) }
        withGlyph.find(s)?.destructured?.let { (w, g) -> return w.toDouble() + glyph.getValue(g[0]) }
        return glyph[s.singleOrNull()] ?: s.replace(',', '.').toDouble()
    }

    private val durationWords = Regex("""\b(prep(aration)?|cook(ing)?|total|ready in|active|inactive|bake|baking|chill(ing)?|rest(ing)?|time|takes?|about|approx(imately)?|only|just|and|or|to|hours?|hrs?|minutes?|mins?)\b""", RegexOption.IGNORE_CASE)
    private val durationAmounts = Regex("\\bPT?[0-9WDHMS.,]+\\b|$AMT\\s*(?:hours?|hrs?|h|minutes?|mins?|m|days?|d|seconds?|secs?|s)(?!\\p{L})\\.?|\\d+\\s*/\\s*\\d+|[¼½¾⅐-⅞]|\\d+", RegexOption.IGNORE_CASE)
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

    private val time = Regex("$AMT\\s*(days?|d|hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val lateMinutes = Regex("""^\.?\s*([0-5]?\d)\s*(?=$|[(),;|])""")   // "1 hr 30"
    private val choice = Regex("""\bor\b|\s/\s""", RegexOption.IGNORE_CASE); private val range = Regex("""^\.?\s*(?:to|-|–|—)\s*$""", RegexOption.IGNORE_CASE)
    private val plainNumber = Regex("""^\d{1,6}$""")
    private class Span(var minutes: Double, val choice: Boolean)
    /**
     * How many minutes a text means: "1 1/2 hours" 90, "1 hr 15 min" 75, "1h30" 90. Of a range or a choice the longer one counts ("45 min to 1 hour" 60,
     * "3 hours on high or 6 hours on low" 360); everything else in the text is added up ("1 hour plus 2 hours chilling" 180).
     */
    fun looseMinutes(s: String): Int? {
        val sums = ArrayList<Span>(); var end = 0
        for (m in time.findAll(s)) {
            val v = amount(m.groupValues[1]); val u = m.groupValues[2].lowercase(); val between = s.substring(minOf(end, m.range.first), m.range.first)
            var minutes = if (u.startsWith("d")) v * 1440 else if (u.startsWith("h")) v * 60 else if (u.startsWith("m")) v else v / 60
            end = m.range.last + 1
            if (u.startsWith("h")) lateMinutes.find(s.substring(end))?.let { minutes += it.groupValues[1].toDouble(); end += it.value.length }
            val either = choice.containsMatchIn(between)
            if (sums.isEmpty() || either || range.containsMatchIn(between)) sums.add(Span(minutes, either)) else sums.last().minutes += minutes
        }
        if (sums.isEmpty()) return plainNumber.find(s.trim())?.value?.toInt()
        val total = sums.fold(0.0) { a, b -> if (b.choice || b.minutes >= a) maxOf(a, b.minutes) else a + b.minutes }
        return if (total > 0) total.roundToInt().coerceAtLeast(1) else null
    }

    private val timerRe = Regex("$AMT(?:\\s*(?:-|–|to|or)\\s*$AMT)?\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\\b", RegexOption.IGNORE_CASE)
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
