package com.mundymorning.touchrecipe.core.importer

/**
 * First-guess helpers for recipes read from pictures (same rules as the iPhone app): ignore the phone's own screen furniture in a
 * screenshot, notice a credit line under the title, and notice when one picture holds more than one recipe.
 */
object PictureGuess {
    private val I = RegexOption.IGNORE_CASE
    private const val TOP_BAND = 0.10
    private const val BOTTOM_BAND = 0.88
    private val chromeAnywhere = listOf(
        Regex("""^\W*\d[\d,]*\s+of\s+[\d,]+\W*$""", I), Regex("""^\W*page\s+\d+\s*\(\d+\s*/\s*\d+\)\W*$""", I), Regex("""^\W*pdf\s+reader\W*$""", I), Regex("""^\W*chrome://""", I),
    )
    private val chromeInBand = listOf(
        Regex("""^\W*\d{1,2}:\d{2}(\s?[ap]\.?m\.?)?\W*$""", I), Regex("""^\W*\d{1,3}\s?%?\W*$"""), Regex("""^\W*(lte|5g|4g|3g|wi-?fi|battery|no service)\W*$""", I),
        Regex("""^\W*(share|favorite|flag|download|print|search|menu|back|close|done|bookmark|more|reader|pdf)\W*$""", I),
        Regex("""\b(internet archive|archive\.org|google play|app store|safari|chrome)\b""", I),
    )

    /** True for a line that belongs to the phone's own screen (status bar, app bars, page counters). [top]/[bottom] are the line's place as fractions of the page height. */
    fun isDeviceChrome(text: String, top: Double? = null, bottom: Double? = null): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (chromeAnywhere.any { it.containsMatchIn(t) }) return true
        val inBand = top != null && bottom != null && (top < TOP_BAND || bottom > BOTTOM_BAND)
        return inBand && chromeInBand.any { it.containsMatchIn(t) }
    }

    /** Removes screen furniture from OCR lines. Positions are in the page's own units; the page height is taken from its lowest line when [pageHeights] has no entry. */
    fun dropChrome(lines: List<TextLine>, pageHeights: Map<Int, Float> = emptyMap()): List<TextLine> {
        val extent = lines.groupBy { it.page }.mapValues { (p, ls) -> pageHeights[p] ?: ls.maxOf { it.bottom } }
        return lines.filter { l -> val h = extent[l.page] ?: 0f; !(h > 0f && isDeviceChrome(l.text, (l.top / h).toDouble(), (l.bottom / h).toDouble())) }
    }

    private val creditLead = Regex("""^\W*(recipe\s+)?(by|from|courtesy of|submitted by|contributed by|adapted from|source)\b[:\s]""", I)
    private val cap = Regex("""^[A-Z][A-Za-z'’.-]*$""")
    private val nameJoin = Regex("""^(&|and|de|van|von|la|le)$""", I)

    /** A short title-like line: a few words, no sentence ending. */
    fun titleLike(t: String): Boolean { val s = t.trim(); return s.length in 3..60 && !Regex("""[.!?:;,]$""").containsMatchIn(s) && s.split(Regex("""\s+""")).size <= 8 }

    private val creditIn = Regex("""\b(?:recipe (?:from|by|courtesy of)|(?:submitted|contributed|shared|sent in) by|courtesy of|adapted from)\s+(\S)""", I)
    /** "By Rose Miller", "Recipe from Aunt May", "Olive Jacobson--recipe from Alfhild Peterson": a credit that says so. */
    fun byline(t: String): Boolean {
        val s = t.trim(); if (creditLead.containsMatchIn(s) && looksLikeCredit(s)) return true
        return s.length in 1..60 && s.none { it.isDigit() } && s.last() !in ".!?" && creditIn.find(s)?.let { it.groupValues[1][0].isUpperCase() } == true
    }
    private val dash = Regex("""^[–—~-]\s*(?=\p{Lu})""")
    /** "– Grandma Rose": who wrote the words above. */
    fun signed(t: String): Boolean = dash.containsMatchIn(t.trim()) && looksLikeCredit(dash.replace(t.trim(), "By "))

    /** A line under a recipe's title that credits a person ("Carmen & Bill Biddle", "by Anna Lee", "Recipe from Aunt May"). It ends up in Notes. */
    fun looksLikeCredit(t: String): Boolean {
        val s = t.trim()
        if (s.isEmpty() || s.length > 60 || s.any { it.isDigit() } || Regex("""[.!?]$""").containsMatchIn(s)) return false
        if (creditLead.containsMatchIn(s)) return true
        val w = s.split(Regex("""\s+"""))
        return w.size in 2..6 && w.all { cap.matches(it) || nameJoin.matches(it) }
    }

    private val nutrition = Regex("""^\W*nutrition(al)?\s+(facts|information|info)\b""", I)
    private val recipeMeta = Regex("""^\W*(prep(aration)?( time)?|cook(ing)?( time)?|serves?|servings?|yields?|makes)\b""", I)

    /**
     * Where each recipe on the picture starts: a title-like line followed by its details (times, a credit and then ingredients, an Ingredients
     * heading, or a run of ingredients). [kind] says what a line is: "ingredient" | "step" | "heading" | "meta" | "other" | "blank".
     * Returns the indexes into [lines]. One recipe gives one entry (or none).
     */
    fun recipeStarts(lines: List<String>, kind: (String) -> String): List<Int> = recipeStartsFromKinds(lines, lines.map { kind(it) })

    /** Same, with each line's kind already worked out (so a phone-furniture line can be marked "junk" by its place on the page). */
    fun recipeStartsFromKinds(lines: List<String>, kinds: List<String>): List<Int> {
        fun next(i: Int, n: Int): List<Int> { val out = ArrayList<Int>(); var j = i + 1; while (j < lines.size && out.size < n) { if (kinds[j] != "blank" && kinds[j] != "junk") out.add(j); j++ }; return out }
        val starts = ArrayList<Int>(); var stepSeen = true
        for (i in lines.indices) {
            if (kinds[i] == "step") stepSeen = true
            if (kinds[i] != "other" || !titleLike(lines[i]) || lines[i].any { it.isDigit() } || nutrition.containsMatchIn(lines[i]) || !stepSeen) continue
            val n = next(i, 4); if (n.isEmpty()) continue
            val k = n.map { kinds[it] }
            val credit = looksLikeCredit(lines[n[0]])
            val ok = (k[0] == "meta" && recipeMeta.containsMatchIn(lines[n[0]])) || (k[0] == "heading" && Regex("ingredient", I).containsMatchIn(lines[n[0]])) ||
                (credit && k.size > 1 && (k[1] == "ingredient" || k[1] == "heading" || k[1] == "meta")) || k.count { it == "ingredient" } >= 3
            if (ok) { starts.add(i); stepSeen = false }
        }
        return starts
    }
}
