package com.mundymorning.touchrecipe.core.speech

/**
 * What the voice should SAY for a direction, without changing what is SHOWN. The recipe text keeps "1½-inch", "2 tbsp" and "350°F"; the voice is
 * given "1 and a half-inch", "2 tablespoons" and "350 degrees Fahrenheit". Word positions the voice reports are mapped back to the shown text so the
 * highlight still lands on the right word. (Same rules as the iPhone app's engine/speakable.js.)
 */
class Spoken(val text: String, val changed: Boolean, private val segs: List<Seg>) {
    class Seg(val os: Int, val oe: Int, val ss: Int, val se: Int)
    data class Range(val start: Int, val length: Int)

    private fun toSrc(i: Int, forEnd: Boolean): Int {
        var delta = 0
        for (g in segs) {
            if (i >= g.se) { delta += (g.se - g.ss) - (g.oe - g.os); continue }
            if (i > g.ss || (forEnd && i >= g.ss + 1)) return if (forEnd) g.oe else g.os   // inside a replaced piece: the whole original piece
            if (i == g.ss) return g.os
            break
        }
        return i - delta
    }

    /** Maps (start, length) in the spoken text to the words they came from in the shown text. */
    fun toOriginal(start: Int, length: Int): Range {
        if (segs.isEmpty()) return Range(start, length)
        val a = toSrc(start, false); val b = toSrc(start + maxOf(1, length), true)
        return Range(a, maxOf(1, b - a))
    }
}

object Speakable {
    private val GLYPH = mapOf(
        '½' to ("half" to "a half"), '¼' to ("one quarter" to "a quarter"), '¾' to ("three quarters" to "three quarters"), '⅓' to ("one third" to "a third"),
        '⅔' to ("two thirds" to "two thirds"), '⅛' to ("one eighth" to "an eighth"), '⅜' to ("three eighths" to "three eighths"),
        '⅝' to ("five eighths" to "five eighths"), '⅞' to ("seven eighths" to "seven eighths"),
    )
    private val SLASH = mapOf("1/2" to '½', "1/4" to '¼', "3/4" to '¾', "1/3" to '⅓', "2/3" to '⅔', "1/8" to '⅛', "3/8" to '⅜', "5/8" to '⅝', "7/8" to '⅞')
    private const val UNITS_WORD = "(?:cups?|tablespoons?|teaspoons?|tbsp|tsp|pounds?|lbs?|ounces?|oz|sticks?|cans?|inch(?:es)?|minutes?|hours?)"
    private const val NUM = "\\d+(?:\\.\\d+)?"
    private const val GL = "[½¼¾⅓⅔⅛⅜⅝⅞]"
    private const val FR = "1/2|1/4|3/4|1/3|2/3|1/8|3/8|5/8|7/8"
    private val ABBR = listOf(
        Regex("^tbsps?\\.?$", RegexOption.IGNORE_CASE) to "tablespoon", Regex("^tbs\\.?$", RegexOption.IGNORE_CASE) to "tablespoon",
        Regex("^tsps?\\.?$", RegexOption.IGNORE_CASE) to "teaspoon", Regex("^oz\\.?$", RegexOption.IGNORE_CASE) to "ounce",
        Regex("^lbs?\\.?$", RegexOption.IGNORE_CASE) to "pound", Regex("^mins?\\.?$", RegexOption.IGNORE_CASE) to "minute",
        Regex("^hrs?\\.?$", RegexOption.IGNORE_CASE) to "hour", Regex("^secs?\\.?$", RegexOption.IGNORE_CASE) to "second",
        Regex("^pkgs?\\.?$", RegexOption.IGNORE_CASE) to "package", Regex("^qts?\\.?$", RegexOption.IGNORE_CASE) to "quart",
        Regex("^pts?\\.?$", RegexOption.IGNORE_CASE) to "pint", Regex("^gal\\.?$", RegexOption.IGNORE_CASE) to "gallon",
        Regex("^doz\\.?$", RegexOption.IGNORE_CASE) to "dozen", Regex("^ml$", RegexOption.IGNORE_CASE) to "milliliter",
        Regex("^kg$", RegexOption.IGNORE_CASE) to "kilogram", Regex("^g$", RegexOption.IGNORE_CASE) to "gram",
    )

    private fun fraction(g: Char, unit: String?): String {
        val (plain, _) = GLYPH.getValue(g)
        return if (unit != null) (when (g) { '½' -> "half a"; '¼' -> "a quarter"; '⅓' -> "a third"; '⅛' -> "an eighth"; else -> "$plain of a" }) + unit else plain
    }

    private class Rule(val re: Regex, val say: (MatchResult) -> String?)
    private val I = RegexOption.IGNORE_CASE
    private val RULES = listOf(
        // whole number + fraction glyph or slash fraction ("1½", "1 1/2", "1-1/2")
        Rule(Regex("(\\d+)\\s?-?\\s?($GL)")) { m -> "${m.groupValues[1]} and ${GLYPH.getValue(m.groupValues[2][0]).second}" },
        Rule(Regex("(\\d+)[\\s-]+($FR)(?!\\d)")) { m -> "${m.groupValues[1]} and ${GLYPH.getValue(SLASH.getValue(m.groupValues[2])).second}" },
        // a fraction on its own before a unit ("½ cup" -> "half a cup") or not ("¾ of it")
        Rule(Regex("($GL)(\\s+$UNITS_WORD\\b)?", I)) { m -> fraction(m.groupValues[1][0], m.groups[2]?.value) },
        Rule(Regex("(?<![\\d/])($FR)(\\s+$UNITS_WORD\\b)?(?![\\d/])", I)) { m -> fraction(SLASH.getValue(m.groupValues[1]), m.groups[2]?.value) },
        // temperatures and degrees
        Rule(Regex("($NUM)\\s?°\\s?F\\b")) { m -> "${m.groupValues[1]} degrees Fahrenheit" },
        Rule(Regex("($NUM)\\s?°\\s?C\\b")) { m -> "${m.groupValues[1]} degrees Celsius" },
        Rule(Regex("($NUM)\\s?°")) { m -> "${m.groupValues[1]} degrees" },
        // ranges and sizes
        Rule(Regex("($NUM)\\s?[-–]\\s?(?=$NUM\\s*(?:minutes?|mins?|hours?|hrs?|seconds?|secs?|cups?|tablespoons?|teaspoons?|tbsp|tsp|pounds?|lbs?|ounces?|oz|inch|degrees|°|%|servings?|pieces?)\\b)", I)) { m -> "${m.groupValues[1]} to " },
        Rule(Regex("($NUM)\\s?[x×]\\s?(?=$NUM\\b)", I)) { m -> "${m.groupValues[1]} by " },
        // percent and ampersand
        Rule(Regex("(\\d)\\s?%")) { m -> "${m.groupValues[1]} percent" },
        Rule(Regex("\\s&\\s")) { " and " },
        Rule(Regex("\\betc\\.", I)) { "et cetera" },
        // abbreviations after a number: "2 tbsp", "15 min", "250g"
        Rule(Regex("($NUM)\\s?(tbsps?|tbs|tsps?|oz|lbs?|mins?|hrs?|secs?|pkgs?|qts?|pts?|gal|doz|ml|kg|g)(?![A-Za-z])", I)) { m ->
            val n = m.groupValues[1]; val a = m.groupValues[2]; val w = ABBR.first { it.first.matches(a) }.second
            val one = n.toDoubleOrNull() == 1.0
            "$n $w${if (one || w == "dozen") "" else "s"}"
        },
    )

    private class Hit(val s: Int, val e: Int, val to: String)

    fun of(original: String): Spoken {
        val src = original
        val hits = ArrayList<Hit>()
        for (r in RULES) for (m in r.re.findAll(src)) { val to = r.say(m); if (to != null && to != m.value) hits.add(Hit(m.range.first, m.range.last + 1, to)) }
        hits.sortWith(compareBy<Hit> { it.s }.thenByDescending { it.e })
        val used = ArrayList<Hit>(); var end = -1
        for (h in hits) if (h.s >= end) { used.add(h); end = h.e }
        val out = StringBuilder(); var pos = 0; val segs = ArrayList<Spoken.Seg>()
        for (h in used) { out.append(src, pos, h.s); val ss = out.length; out.append(h.to); segs.add(Spoken.Seg(h.s, h.e, ss, out.length)); pos = h.e }
        out.append(src, pos, src.length)
        return Spoken(out.toString(), out.toString() != src, segs)
    }

    // ------------------------------------------------------------------------------------------------ hearing itself
    private fun norm(w: String) = w.lowercase().replace(Regex("[^a-z0-9]+"), "")
    private fun wordsOf(t: String) = t.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /**
     * While the phone is reading a direction its own voice reaches the microphone. Any run of at least [minRun] heard words that is also a run of
     * words in the direction being read is the phone's own voice, not the person. Returns the heard words without those runs, and how many were dropped.
     */
    fun stripEcho(heard: List<String>, spoken: String, minRun: Int = 3): Pair<List<String>, Int> {
        val sp = wordsOf(spoken); if (sp.size < minRun) return heard to 0
        val tokens = heard.map { norm(it) }
        val drop = BooleanArray(heard.size)
        var i = 0
        while (i < tokens.size) {
            if (tokens[i].isEmpty()) { i++; continue }
            var jumped = false
            for (j in sp.indices) {
                if (tokens[i] != sp[j]) continue
                var k = 0; while (i + k < tokens.size && j + k < sp.size && tokens[i + k] == sp[j + k]) k++
                if (k >= minRun) { for (q in 0 until k) drop[i + q] = true; i += k; jumped = true; break }
            }
            if (!jumped) i++
        }
        val kept = heard.filterIndexed { idx, _ -> !drop[idx] }
        return kept to (heard.size - kept.size)
    }
}
