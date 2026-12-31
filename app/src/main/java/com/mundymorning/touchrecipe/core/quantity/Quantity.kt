package com.mundymorning.touchrecipe.core.quantity

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Leading quantity of an ingredient line, e.g. "1 1/2" or "2-3". [high] is non-null for ranges. */
data class LeadingQuantity(val low: Double, val high: Double?, val endIndex: Int)

object Quantities {
    private val vulgar = mapOf(
        '¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅐' to 1 / 7.0, '⅑' to 1 / 9.0, '⅒' to 0.1,
        '⅓' to 1 / 3.0, '⅔' to 2 / 3.0, '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8,
        '⅙' to 1 / 6.0, '⅚' to 5 / 6.0, '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
    )

    // Every one of these is asked with matchAt, "exactly here". They used to begin with \G and be asked with find(text, from): that works on a computer,
    // but on a phone \G only ever means the beginning of the text, so "3-4 lb" lost its second number and "1/2 cup" its fraction as soon as the servings changed.
    private val digits = Regex("""\d+""")
    private val decimals = Regex("""[.,](\d{1,2})(?!\d)""")
    private val slashed = Regex("""\s?[/⁄∕]\s?(\d+)""")                       // web pages and PDFs also use the "fraction slash" ⁄
    private val thenFraction = Regex("""[  -](\d+)\s?[/⁄∕]\s?(\d+)""")
    private val thenGlyph = Regex("""[  ]([¼½¾⅐-⅞])""")
    private val point = Regex("""\.(\d+)""")
    private val until = Regex("""\s*(?:-|–|—|to|or)\s*""", RegexOption.IGNORE_CASE)
    private val gluedUnit = Regex("""(?:g|kg|ml|l|oz|lb|lbs|cl|dl|tsp|tbsp)\b""", RegexOption.IGNORE_CASE)

    /** Parses a single number token at [start]: "2", "1.5", "1,5", "1/2", "1 1/2", "1½", "½". Returns value and end index. */
    private fun number(s: String, start: Int): Pair<Double, Int>? {
        var i = start
        var whole: Double? = null
        val m = digits.matchAt(s, i)
        if (m != null) {
            i = m.range.last + 1
            var v = m.value.toDouble()
            // decimal: 1.5 or european 1,5 (but not 1,500)
            val dec = decimals.matchAt(s, i)
            if (dec != null) { v += ("0." + dec.groupValues[1]).toDouble(); i = dec.range.last + 1; return v to i }
            // plain fraction a/b
            val fr = slashed.matchAt(s, i)
            if (fr != null) {
                val d = fr.groupValues[1].toDouble()
                if (d == 0.0) return null
                return v / d to (fr.range.last + 1)
            }
            // vulgar attached: 1½
            if (i < s.length && vulgar.containsKey(s[i])) return v + vulgar.getValue(s[i]) to i + 1
            whole = v
            // mixed number: "1 1/2" or "1 ½"
            val mixed = thenFraction.matchAt(s, i)
            if (mixed != null) {
                val d = mixed.groupValues[2].toDouble()
                if (d != 0.0) return v + mixed.groupValues[1].toDouble() / d to (mixed.range.last + 1)
            }
            val mv = thenGlyph.matchAt(s, i)
            if (mv != null) return v + vulgar.getValue(mv.groupValues[1][0]) to (mv.range.last + 1)
            return v to i
        }
        if (start < s.length && vulgar.containsKey(s[start])) return vulgar.getValue(s[start]) to start + 1
        if (start < s.length && s[start] == '.' ) {
            val d = point.matchAt(s, start)
            if (d != null) return ("0." + d.groupValues[1]).toDouble() to d.range.last + 1
        }
        return whole?.let { it to i }
    }

    fun parseLeading(line: String): LeadingQuantity? {
        val s = fixMisreadOne(line).trimStart()   // recipes saved before the repair can still say "l cup": that is one cup, and two for twice as many people
        val offset = line.length - s.length
        val first = number(s, 0) ?: return null
        var low = first.first
        var end = first.second
        var high: Double? = null
        val range = until.matchAt(s, end)
        if (range != null) {
            val second = number(s, range.range.last + 1)
            if (second != null && second.first >= low) { high = second.first; end = second.second }
        }
        // a quantity glued to letters ("2x4", "350F") is not an amount we should scale
        if (end < s.length && s[end].isLetter() && s[end] != ' ') {
            val unitGlued = gluedUnit.matchAt(s, end)
            if (unitGlued == null) return null
        }
        return LeadingQuantity(low, high, end + offset)
    }

    fun format(value: Double): String {
        if (value <= 0.0) return "0"
        if (value >= 100) return value.roundToInt().toString()
        val whole = floor(value).toInt()
        val frac = value - whole
        if (frac < 0.02) return whole.toString()
        if (frac > 0.98) return (whole + 1).toString()
        if (value < 10 || exact(frac)) {
            val eighths = frac * 8
            val nearest = eighths.roundToInt()
            if (abs(eighths - nearest) < 0.16) {
                val (n, d) = reduce(nearest, 8)
                return when {
                    n == 0 -> whole.toString()
                    n == d -> (whole + 1).toString()
                    whole == 0 -> "$n/$d"
                    else -> "$whole $n/$d"
                }
            }
            val thirds = frac * 3
            val t = thirds.roundToInt()
            if (abs(thirds - t) < 0.06 && t in 1..2) return if (whole == 0) "$t/3" else "$whole $t/3"
            if (abs(frac * 6 - 1) < 1e-6) return if (whole == 0) "1/6" else "$whole 1/6"
        }
        val r = (value * 10).roundToInt() / 10.0
        return if (r == floor(r)) r.toInt().toString() else r.toString()
    }

    /** A third, a quarter or a half to the last digit: that is what someone measured, however large the number before it. */
    private fun exact(part: Double) = quarters.any { abs(it - part) < 1e-9 }

    private fun reduce(n: Int, d: Int): Pair<Int, Int> {
        var a = n; var b = d
        while (b != 0) { val t = a % b; a = b; b = t }
        return if (a == 0) n to d else n / a to d / a
    }

    /** Scales only the leading amount of [line]; text such as "a pinch" or "to taste" is returned unchanged. */
    fun scale(line: String, factor: Double): String {
        if (factor == 1.0 || factor <= 0.0 || factor.isNaN() || factor.isInfinite()) return line
        val q = parseLeading(line) ?: return line
        val lead = line.substring(0, line.length - line.trimStart().length)
        val rest = line.substring(q.endIndex)
        val low = measured(q.low * factor, rest); val top = q.high?.let { measured(it * factor, rest) }
        val text = if (top != null && format(top) != format(low)) "${format(low)}-${format(top)}" else format(top ?: low)
        return lead + text + adjustUnitNumber(rest, top ?: low)
    }

    private val metric = Regex("""^\s*(g|gr|grams?|ml|milliliters?|millilitres?|kg|kilos?|kilograms?|l|liters?|litres?|dl|cl)\b""", RegexOption.IGNORE_CASE)
    private val spoons = doubleArrayOf(0.0, 1 / 8.0, 1 / 4.0, 1 / 3.0, 3 / 8.0, 1 / 2.0, 5 / 8.0, 2 / 3.0, 3 / 4.0, 7 / 8.0, 1.0)
    private val quarters = doubleArrayOf(0.0, 1 / 4.0, 1 / 3.0, 1 / 2.0, 2 / 3.0, 3 / 4.0, 1.0)
    private val halves = doubleArrayOf(0.0, 1 / 2.0, 1.0)
    /** Once there are a few of these, nobody cuts a third off the last one: 5 cloves of garlic, not 5 1/3. */
    private val takenWhole = Regex("""^\s*(?:(?:small|medium|large|big|whole|fresh|thin|thick)\s+)?(?:cloves?|sprigs?|stalks?|ribs?|slices?|strips?|leaf|leaves|handfuls?|pinch(?:es)?|dash(?:es)?)\b""", RegexOption.IGNORE_CASE)

    /**
     * An amount as a kitchen can measure it: nobody has a cup for 2.9, but everybody has one for 2 7/8. Small metric amounts are whole numbers.
     * What would change by much (3/16 teaspoon has no spoon) stays as it is. Both apps use the same examples: tests/fixtures/scaled.json.
     */
    private fun measured(value: Double, rest: String): Double {
        if (value <= 0.0 || value >= 100) return value
        metric.find(rest)?.let { return if (value >= 10 && it.groupValues[1].lowercase().first() in "gm") value.roundToInt().toDouble() else value }
        if (value >= 3 && takenWhole.containsMatchIn(rest)) value.roundToInt().toDouble().let { if (abs(it - value) <= value * 0.12) return it }
        val whole = floor(value); val part = value - whole
        val near = (if (value < 10) spoons else if (value < 20) quarters else halves).minBy { abs(it - part) }
        return if (abs(near - part) > value * 0.12) value else whole + near
    }

    private val regular = setOf("cup", "tablespoon", "teaspoon", "ounce", "pound", "clove", "can", "slice", "stick", "package", "head", "sprig", "stalk", "jar", "bottle", "piece", "fillet", "bag", "box")

    /** "2 cup" -> "2 cups", "1 cups" -> "1 cup" for the unit word right after the amount; abbreviations (tsp, g) never change. */
    fun adjustUnitNumber(rest: String, amount: Double): String {
        val m = Regex("""^(\s+)([A-Za-z]+)(?=[\s,.;)]|$)""").find(rest) ?: return rest
        val word = m.groupValues[2]
        val lower = word.lowercase()
        val singular = if (lower.endsWith("s") && lower.dropLast(1) in regular) lower.dropLast(1) else lower
        if (singular !in regular) return rest
        val plural = amount > 1.0
        val out = if (plural) singular + "s" else singular
        val cased = if (word.first().isUpperCase()) out.replaceFirstChar { it.uppercase() } else out
        return m.groupValues[1] + cased + rest.substring(m.range.last + 1)
    }

    fun factor(baseServings: Int?, targetServings: Int?): Double =
        if (baseServings == null || baseServings <= 0 || targetServings == null || targetServings <= 0) 1.0
        else targetServings.toDouble() / baseServings

    // ---- tidy amounts: decimals and slash fractions become tight fraction characters (0.33333334326744 cup -> ⅓ cup, 1.75 -> 1¾, 1 1/2 -> 1½) ----
    private val slashGlyph = mapOf("1/2" to "½", "1/3" to "⅓", "2/3" to "⅔", "1/4" to "¼", "3/4" to "¾", "1/5" to "⅕", "2/5" to "⅖", "3/5" to "⅗", "4/5" to "⅘",
        "1/6" to "⅙", "5/6" to "⅚", "1/8" to "⅛", "3/8" to "⅜", "5/8" to "⅝", "7/8" to "⅞")
    private val nice = listOf(1 / 8.0 to "⅛", 1 / 6.0 to "⅙", 1 / 4.0 to "¼", 1 / 3.0 to "⅓", 3 / 8.0 to "⅜", 1 / 2.0 to "½", 5 / 8.0 to "⅝", 2 / 3.0 to "⅔", 3 / 4.0 to "¾", 5 / 6.0 to "⅚", 7 / 8.0 to "⅞")
    private val unitAfter = Regex("""^\s*(?:cups?|c|tbsps?|tbs|tablespoons?|tsps?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|litres?|quarts?|qt|pints?|pt|gallons?|sticks?|cloves?|cans?|packages?|pkgs?|pinch(?:es)?|dash(?:es)?|slices?|pieces?|heads?|sprigs?|stalks?|bunch(?:es)?|jars?|bottles?)(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private const val NEAR = 0.012
    private val mixedSlash = Regex("""(?<![\d.,/])(\d+)(?:\s+|-)(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val plainSlash = Regex("""(?<![\d.,/])(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val spacedGlyph = Regex("""(\d)[ \u00a0\u2009]+([¼½¾⅐-⅞])""")
    private val decimal = Regex("""(?<![\d.,/\u0024])(\d*)\.(\d+)(?![\d/])""")
    private val anyAmountChar = Regex("""[\d¼½¾⅐-⅞]""")

    /** A decimal as whole + fraction character, or null when it is not close to a common fraction. */
    fun decimalToFraction(v: Double): String? {
        if (v.isNaN() || v.isInfinite() || v < 0 || v >= 100) return null
        val w = floor(v).toInt(); val f = v - w
        if (f < NEAR) return w.toString()
        if (f > 1 - NEAR) return (w + 1).toString()
        for ((x, g) in nice) if (abs(f - x) < NEAR) return (if (w > 0) w.toString() else "") + g
        return null
    }

    /** Only amounts are touched: a decimal must start the line, sit in a range or sit before a unit, so temperatures (350.5°), pan sizes (9 x 13),
     *  dates and times are left alone. Running it twice changes nothing more. */
    private val misreadOneUnits = "cups?|tablespoons?|teaspoons?|tbsp|tbs|tsp|pounds?|lbs?|lb|ounces?|oz|cloves?|cans?|sticks?|pinch(?:es)?|dash(?:es)?|large|medium|small|slices?|packages?|pkgs?|quarts?|pints?|gallons?|grams?|kg|ml|liters?|litres?|heads?|bunch(?:es)?|stalks?|sprigs?|whole|egg|eggs"
    // an upright line before a fraction is more often the frame around the ingredients: only "| 1/2 cups" (cups, not cup) says one and a half
    private val misreadOne = Regex("""^(\s*[-–•*·]?\s*)(?:[Il](?=\s+(?:$misreadOneUnits)\b|\s*[¼½¾⅐-⅞]|\s+\d+/\d+|\s?[/⁄]\s?\d|\s?[-–]\s?\d)|[|!](?=\s+(?:$misreadOneUnits)\b|\s*(?:[¼½¾⅐-⅞]|\d+/\d+)\s+(?:cups|tablespoons|teaspoons|pounds|ounces|sticks|cans|quarts|pints)\b))""", RegexOption.IGNORE_CASE)
    private val loneL = Regex("""^(\s*[-–•*·]?\s*)l(?=\s+\p{L})""")   // "l onion": no word is a small l
    private val ten = Regex("""^(\s*[-–•*·]?\s*)[Il|][0O](?=\s)""")            // "l0 oz"; but "l2 oz" can be twelve, or a frame before a two, and stays for the person to see
    /** A printed or scanned "1" is often read as the letter I, l or |. At the start of a line, before a measuring unit or a fraction, that can only be a 1. The line stays as long as it was. */
    fun fixMisreadOne(text: String): String = ten.replace(loneL.replace(misreadOne.replace(text) { m -> m.groupValues[1] + "1" }) { m -> m.groupValues[1] + "1" }) { m -> m.groupValues[1] + "10" }

    private val lostLine = Regex("""^\s*[-–•*·]?\s*([1-9]\s?)?(1[2348]|23|3[48]|58|78)\s+(cups?|c|teaspoons?|tablespoons?|tsps?|tbsps?|tbs|t|lbs?|pounds?|sticks?)\b(?![-'’])\.?""", RegexOption.IGNORE_CASE)
    private val holdsCups = Regex("""\b(?:pans?|tins?|mou?lds?|makers?|processors?|cookers?|trays?|jars?|bundt)\b""", RegexOption.IGNORE_CASE)
    private val heavy = Regex("""\b(?:turkeys?|hams?|briskets?|goose|roasts?|ribs?|shoulders?|legs?|butts?|pigs?|lambs?|salmon|watermelons?|pumpkins?|bags?|sacks?|box|boxes)\b""", RegexOption.IGNORE_CASE)
    private val fat = Regex("""\b(?:butter|margarine|ghee|shortening)\b""", RegexOption.IGNORE_CASE)
    /** "1/2 teaspoon" that lost the line of its fraction reads "12 teaspoon". What such an amount may mean ("½ teaspoon"), or null when it can stand as it is:
     *  "12 cups", "12 tbsp butter", a 14 lb turkey, a 12 cup mold. Nothing is changed; the person is asked (ImportValidator). Both apps use the same examples: tests/fixtures/lostline.json. */
    fun lostLine(text: String): String? {
        val m = lostLine.find(text) ?: return null; val (whole, digits, unit) = m.destructured; val u = unit.lowercase(); val rest = text.substring(m.range.last + 1)
        val fits = when { u[0] == 'c' -> holdsCups; u[0] == 'l' || u[0] == 'p' -> heavy; whole.isEmpty() && (u.startsWith("tb") || unit == "T") -> fat; else -> null }
        if ((whole.isEmpty() && u.endsWith("s") && u != "tbs") || fits?.containsMatchIn(rest) == true) return null
        return whole.trim() + slashGlyph.getValue("${digits[0]}/${digits[1]}") + " " + unit
    }

    private val otherSlash = Regex("""(?<=\d)\s?[⁄∕]\s?(?=\d)""")

    fun tidyAmounts(text: String): String {
        var s = fixMisreadOne(otherSlash.replace(text, "/"))
        if (!anyAmountChar.containsMatchIn(s)) return s
        s = mixedSlash.replace(s) { m -> slashGlyph["${m.groupValues[2]}/${m.groupValues[3]}"]?.let { m.groupValues[1] + it } ?: m.value }
        s = plainSlash.replace(s) { m -> slashGlyph["${m.groupValues[1]}/${m.groupValues[2]}"] ?: m.value }
        s = spacedGlyph.replace(s) { m -> m.groupValues[1] + m.groupValues[2] }
        val cur = s
        s = decimal.replace(cur) { m ->
            val before = cur.substring(0, m.range.first)
            val after = cur.substring(m.range.last + 1)
            val atStart = Regex("""^[\s\-–•*·]*$""").containsMatchIn(before) && !Regex("""^\s*[°%]""").containsMatchIn(after)
            val inRange = Regex("""\d\s*(?:-|–|to)\s*$""").containsMatchIn(before) || Regex("""^\s*(?:-|–|to)\s*\d""").containsMatchIn(after)
            if (!(atStart || inRange || unitAfter.containsMatchIn(after))) m.value
            else decimalToFraction("${m.groupValues[1].ifEmpty { "0" }}.${m.groupValues[2]}".toDoubleOrNull() ?: -1.0) ?: m.value
        }
        return s
    }
}
