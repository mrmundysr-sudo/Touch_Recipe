package com.mundymorning.touchrecipe.core.importer

/**
 * The lines in which a recipe says how long it takes and how many it is for. "Prep Time: 10 min", "Serves 4-6", "Servings: 36 Prep time: 20 minutes Cook time:
 * 11 minutes" are such lines. "Cooking spray", "Cook the rice for 15 minutes." and "Prepare the pan" only begin with the same words: an ingredient and two
 * steps, and they stay what they are.
 */
object Facts {
    /** [key]: prep, cook, bake, total, other or servings. [more]: the words tell more than the number does ("20 minutes plus overnight marinating"), so they are worth keeping. [rank]: "Serves 4" says it better than "Makes 24 cookies". */
    data class Fact(val key: String, val value: Int, val rank: Int, val text: String, val more: Boolean)

    private val I = RegexOption.IGNORE_CASE
    private val COUNTS = linkedMapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12)
    private val NAMES = COUNTS.keys.joinToString("|")
    private const val ABOUT = """(?:(?:about|approx(?:imately|\.)?|around|roughly|up to|at least|~)\s*)?"""
    private val NUMBER = """$ABOUT(?:[\d¼½¾⅐-⅞]|(?:$NAMES|half)\b|an?\s+(?:dozen|half|hour)\b)"""
    private const val OTHER = """active|inactive|hands[ -]o(?:n|ff)|passive|additional|extra|chill(?:ing)?|cool(?:ing)?|rest(?:ing)?|ris(?:e|ing)|proof(?:ing)?|marinat(?:e|ing)|soak(?:ing)?|freez(?:e|ing)|stand(?:ing)?|set(?:ting)?|roast(?:ing)?|grill(?:ing)?|fry(?:ing)?|simmer(?:ing)?|boil(?:ing)?|brew(?:ing)?"""
    private const val TIMES = """prep(?:aration)?|cook(?:ing)?|total|bak(?:e|ing)|$OTHER"""
    private const val YIELDS = "serv(?:es|ings?)|yields?|makes"
    /** A label is one only in front of a colon or a number: "Serves well with rice" has none. */
    private val LABEL = Regex("""(?:($TIMES)([\s-]+time)?|(time)|(ready in)|($YIELDS))(?=\s*:|\s*[-–—]?\s*$NUMBER)""", I)
    private val LONE = Regex("""^[^\p{L}\p{N}]*(?:(?:(?:$TIMES)[\s-]+)?time|$TIMES|ready in|$YIELDS)\s*[:–—-]?$""", I)
    /** "36Prep time: 20 minutesCook time: 11 minutes": what stood side by side on the page was read without the gap between. */
    private val GLUED = Regex("""([\p{Ll}\d)]|MINS?|MINUTES?|HRS?|HOURS?)(?=(?:(?:P(?:rep(?:aration)?|REP(?:ARATION)?)|C(?:ook(?:ing)?|OOK(?:ING)?)|T(?:otal|OTAL)|B(?:ak(?:e|ing)|AK(?:E|ING))|A(?:ctive|CTIVE|dditional|DDITIONAL)|Inactive|INACTIVE)(?:\s+(?:[Tt]ime|TIME))?|Serv(?:es|ings?)|SERV(?:ES|INGS?)|Yields?|YIELDS?|Makes|MAKES|Ready in|READY IN)\s*(?::|\d))""")

    private val WORD = Regex("""[\p{L}\p{N}'’]+"""); private val SIGN = Regex("""[\p{L}\p{N}]"""); private val LETTER_OR_DIGIT = Regex("""[\p{L}\d]""")
    private fun words(t: String) = WORD.findAll(t).count()
    /** What a count counts when it counts nothing but helpings. */
    private val HELPINGS = Regex("""\b(?:servings?|serves|people|persons?|portions?|guests?|adults|helpings?|or|to|and|more|about|approx(?:imately)?|around|roughly|up to|at least|generously)\b""", I)
    private val SPAN = Regex("""(?:\d+|$NAMES)(?:\s*(?:-|–|—|to|or)\s*(?:\d+|$NAMES))?""", I)
    /** A weight, a volume or a size says nothing about helpings: "500 ml", "9-inch". */
    private val MEASURE = Regex("""^\s*-?\s*(?:g|grams?|kg|ml|l|lit(?:er|re)s?|oz|ounces?|lbs?|pounds?|inch(?:es)?|in|cm|°|%|["”″x×])(?!\p{L})""", I)
    private val FIRST_NAME = Regex("""^[^\p{L}\p{N}]*$ABOUT($NAMES|an?(?=\s+dozen))\b""", I)
    private val DIGITS = Regex("""\d+"""); private val DOZEN = Regex("""^(?:\s*(?:(1/2|½)|(?:-|–|to|or)\s*\d+))?\s*dozen\b""", I)
    private val FROM_NUMBER = Regex("^$NUMBER", I); private val IS_YIELD = Regex("^(?:serv|yield|makes)"); private val LONG_END = Regex("""\p{L}{5,}\.$""")
    private val TRAIL = Regex("""[\s|•·;,/–—-]+$"""); private val COLON = Regex("""^\s*:"""); private val LEAD = Regex("""^\s*[:–—-]?\s*"""); private val LABEL_END = Regex("""\s*[:–—-]?\s*$""")
    private val COOKS = Regex("""\b(?:cups?|tbsp|tsp|tablespoons?|teaspoons?|cloves?|cans?|sticks?|large|medium|small)\b""", I)
    private val ENDS_IN_COLON = Regex(""":\s*$"""); private val SAYS_TIME = Regex("""\btime\b""", I)

    /** How many a yield is for: "4-6 servings" 4, "2 dozen cookies" 24, "one 9-inch pie" 1, "about 500 ml" none. */
    fun servingsIn(text: String?): Int? {
        val s = text.orEmpty(); var n: Int? = null; var after = ""
        val first = FIRST_NAME.find(s)
        if (first != null) { n = COUNTS[first.groupValues[1].lowercase()] ?: 1; after = s.substring(first.value.length) }
        else for (m in DIGITS.findAll(s)) { val rest = s.substring(m.range.last + 1); if (MEASURE.containsMatchIn(rest)) continue; n = m.value.toIntOrNull() ?: 0; after = rest; break }
        var count = n ?: return null
        DOZEN.find(after)?.let { count = if (count > 999) 0 else count * 12 + (if (it.groupValues[1].isNotEmpty()) 6 else 0) }
        return count.takeIf { it in 1..999 }
    }

    /** One label and what stands behind it, or null when that is not a time or a number of helpings. */
    private fun fact(label: String, named: Boolean, colon: Boolean, text: String, value: String): Fact? {
        val v = value.trim(); val l = label.lowercase()
        if (IS_YIELD.containsMatchIn(l)) {
            val n = servingsIn(v) ?: return null; val left = SPAN.replaceFirst(v, " ")
            if (words(left) > (if (colon) 12 else 8) || (!colon && !FROM_NUMBER.containsMatchIn(v))) return null
            return Fact("servings", n, if (l.startsWith("serv")) 2 else 1, text, LETTER_OR_DIGIT.containsMatchIn(HELPINGS.replace(left, " ").replace("(s)", " ")))
        }
        val minutes = Durations.looseMinutes(v) ?: return null; val only = Durations.isOnlyDuration(v)
        // without a colon or the word "time" the words could be the beginning of a step: "Cook 10 minutes, then turn."
        if (if (colon || named) words(v) > (if (named) 18 else 10) else !only || v.none { it.isLetter() } || LONG_END.containsMatchIn(v)) return null
        val key = when { l.startsWith("prep") -> "prep"; l.startsWith("cook") -> "cook"; l.startsWith("bak") -> "bake"; l == "total" || l == "time" || l.startsWith("ready") -> "total"; else -> "other" }
        if ((key == "other" || key == "bake" || l == "time") && !colon && !named) return null
        return Fact(key, minutes, 1, text, key == "other" || !only)
    }

    private class Label(val at: Int, val end: Int, val label: String, val named: Boolean)
    private fun labels(line: String) = LABEL.findAll(line).filter { it.range.first == 0 || !SIGN.containsMatchIn(line[it.range.first - 1].toString()) }
        .map { m -> Label(m.range.first, m.range.last + 1, (m.groups[1] ?: m.groups[3] ?: m.groups[4] ?: m.groups[5])!!.value, m.groups[2] != null) }.toList()

    /** The facts of a line that holds nothing else, or null for every other line. */
    fun factsIn(line: String): List<Fact>? {
        val t = GLUED.replace(line.trim()) { it.groupValues[1] + " " }; val at = labels(t)   // a gap in front of every label
        if (at.isEmpty() || SIGN.containsMatchIn(t.substring(0, at[0].at))) return null
        return at.mapIndexed { i, a ->
            val text = TRAIL.replace(t.substring(a.at, at.getOrNull(i + 1)?.at ?: t.length), ""); val rest = if (a.at + text.length > a.end) t.substring(a.end, a.at + text.length) else ""
            fact(a.label, a.named, COLON.containsMatchIn(rest), text, LEAD.replaceFirst(rest, "")) ?: return null
        }
    }

    /** "Cook Time:" with its value on the line below ("1 hr 15 mins"), the way recipe cards are copied. Returns both as one line, or null. */
    fun factAcross(line: String, below: String?): String? {
        if (below.isNullOrEmpty() || !LONE.containsMatchIn(line)) return null
        val joined = "${LABEL_END.replaceFirst(line, "")}: $below"; val f = factsIn(joined)?.singleOrNull() ?: return null
        return joined.takeIf { if (f.key == "servings") words(below) <= 5 && !COOKS.containsMatchIn(below) else Durations.isOnlyDuration(below) }
    }
    /** Nothing but a label: "Prep", "Cook Time", "Yield:". */
    fun isLabel(line: String) = LONE.containsMatchIn(line)
    /** Only the label of a fact, with nothing behind it. */
    fun loneLabel(line: String) = LONE.containsMatchIn(line) && (ENDS_IN_COLON.containsMatchIn(line) || SAYS_TIME.containsMatchIn(line))
}
