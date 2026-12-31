package com.mundymorning.touchrecipe.core.markup

import com.mundymorning.touchrecipe.core.importer.PageScan
import com.mundymorning.touchrecipe.core.importer.PictureGuess
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser

/** The five categories a word can be given in the word-by-word review, each in its own colour (same as the iPhone app). */
object Cats {
    data class Cat(val id: String, val label: String, val color: Long)
    val ALL = listOf(
        Cat("title", "Title", 0xFF1E7B46), Cat("notes", "Notes", 0xFF7A4FB5), Cat("time", "Time & servings", 0xFF1F6FB8),
        Cat("ingredients", "Ingredients", 0xFFC24E1B), Cat("steps", "Steps", 0xFF8A6A00),
    )
    val SEQUENCE = ALL.map { it.id }
    fun of(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]
    /** The next (dir = 1) or previous (dir = -1) category, looping at both ends. */
    fun cycle(id: String, dir: Int = 1): String { val i = maxOf(0, SEQUENCE.indexOf(id)); return SEQUENCE[(i + (if (dir < 0) -1 else 1) + SEQUENCE.size) % SEQUENCE.size] }
}

/** The app's own first opinion of what is what: which lines are the recipe, and which category each line is. Pure logic. */
object MarkupGuess {
    private val I = RegexOption.IGNORE_CASE
    private val HEADING = Regex("""^\W*(ingredients?|directions?|instructions?|method|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|notes?|tips?|steps?)\W*$""", I)
    private val META = Regex("""^\W*(prep(aration)?( time)?|cook(ing)?( time)?|total( time)?|serves?|servings?|yields?|makes|oven|temperature)\b""", I)
    private val JUNK = Regex("""(https?://|www\.|\.com\b|#\w|(^|\s)@\w|\bfollow\b|\bsubscribe\b|\bsponsored\b|\badd to cart\b|\bshop now\b|see more|view all|\bcomments?\b|\bshares?\b|\d+(\.\d+)?\s?[km]?\s+(likes|views)\b|\b\d+\s?(h|m|d|w|hr|min|mins|hours?|days?|weeks?)\s+ago\b|^\W*(like|reply|send|share|save)\W*$)""", I)
    private val NUMBERED = Regex("""^\W*(step\s*)?\d{1,2}\s*[.):-]\s*\S""", I)
    private val VERB_WORDS = listOf("add", "bake", "beat", "blend", "boil", "bring", "broil", "brown", "chill", "chop", "combine", "cook", "cover", "cream", "cut", "drain", "drizzle", "fold", "fry", "garnish", "grate", "grill", "heat", "knead", "let", "marinate", "mash", "melt", "mix", "place", "pour", "preheat", "put", "reduce", "remove", "rest", "roast", "roll", "saute", "sauté", "season", "serve", "set", "simmer", "slice", "spread", "sprinkle", "stir", "toss", "top", "transfer", "turn", "whisk", "wash", "dice", "mince", "rinse", "spoon", "layer", "repeat", "enjoy")
    private val VERB_RE = Regex("""^\W*(?:then\s+)?(?:${VERB_WORDS.joinToString("|")})\b""", I)

    /** "blank" | "junk" | "heading" | "meta" | "step" | "ingredient" | "other" */
    fun lineKind(text: String): String {
        val t = text.trim()
        return when {
            t.isEmpty() -> "blank"
            JUNK.containsMatchIn(t) -> "junk"
            HEADING.matches(t) -> "heading"
            META.containsMatchIn(t) -> "meta"
            NUMBERED.containsMatchIn(t) || (VERB_RE.containsMatchIn(t) && t.length >= 18) -> "step"
            TextRecipeParser.looksLikeIngredient(t) || PageScan.ingredientLike(t) -> "ingredient"
            else -> "other"
        }
    }

    class GLine(val id: String, val text: String, val y: Double, val h: Double, val page: Int = 0)

    /**
     * Which lines are the recipe (the app's guess, kept at the start): the biggest cluster of heading / ingredient / step lines (no more than
     * [gap] lines apart), a title just above it and a credit line under that title. Phone furniture is left out; with several recipes on the
     * picture the first is the guess. [written]: these are the lines of a pasted text, not rows of a picture, so a name with a few sentences
     * below it is a title and its introduction. Returns the ids of the lines to start kept, in reading order, plus how many recipes were seen.
     */
    fun guessRecipe(lines: List<GLine>, gap: Int = 4, written: Boolean = false): Pair<Set<String>, Int> {
        val kinds = lines.map { if (PictureGuess.isDeviceChrome(it.text, it.y, it.y + it.h)) "junk" else lineKind(it.text) }.toMutableList()
        val starts = PictureGuess.recipeStartsFromKinds(lines.map { it.text }, kinds)
        for (i in lines.indices) if (Regex("""^\W*nutrition(al)?\s+(facts|information|info)\b""", I).containsMatchIn(lines[i].text)) {
            val end = starts.firstOrNull { it > i } ?: lines.size
            for (j in i until end) kinds[j] = "junk"
        }
        var lo = if (starts.isNotEmpty()) starts[0] else 0
        var hi = if (starts.size >= 2) starts[1] else lines.size
        val recipeKinds = setOf("heading", "ingredient", "step", "meta")
        var pos = kinds.indices.filter { it in lo until hi && kinds[it] in recipeKinds }
        val recipes = maxOf(1, starts.size)
        // pictures of cookbook pages often look like several recipes (side notes, a how-to page): when the first one's lines hold nothing, look at everything
        if (pos.isEmpty()) { lo = 0; hi = lines.size; pos = kinds.indices.filter { kinds[it] in recipeKinds } }
        if (pos.isEmpty()) return emptySet<String>() to recipes
        val clusters = ArrayList<MutableList<Int>>().apply { add(mutableListOf(pos[0])) }
        for (p in 1 until pos.size) {
            val c = clusters.last()
            var between = 0; for (i in c.last() + 1 until pos[p]) if (kinds[i] != "junk" && kinds[i] != "blank") between++
            if (between <= gap) c.add(pos[p]) else clusters.add(mutableListOf(pos[p]))
        }
        val best = clusters.maxByOrNull { it.size }!!
        // pictures of several pages (a recipe over two cookbook pages, the steps on a later one): every real cluster counts, not only the biggest
        val multiPage = lines.map { it.page }.distinct().size > 1
        val chosen = if (multiPage) clusters.filter { it === best || it.size >= maxOf(3, best.size / 3) }.sortedBy { it.first() } else listOf(best)
        val out = LinkedHashSet<String>()
        for ((ci, cl) in chosen.withIndex()) {
            var first = cl.first(); var last = cl.last()
            if (kinds[last] == "step") { var j = last + 1; while (j < hi && j <= last + 2 && kinds[j] == "other") { val t = lines[j].text.trim(); if (t.length >= 25 && Regex("""[.!?]$""").containsMatchIn(t)) last = j else break; j++ } }
            if (ci == 0) {
                fun prev(i: Int): Int { var j = i - 1; while (j >= lo) { if (kinds[j] != "blank" && kinds[j] != "junk") return j; j-- }; return -1 }
                val a1 = prev(first)
                if (a1 >= 0 && kinds[a1] == "other" && PictureGuess.titleLike(lines[a1].text)) {
                    val a2 = prev(a1)
                    first = if (a2 >= 0 && kinds[a2] == "other" && PictureGuess.titleLike(lines[a2].text) && PictureGuess.looksLikeCredit(lines[a1].text)) a2 else a1
                } else if (written && a1 >= 0) {
                    // "Tomato Soup", then "This soup reminds me of rainy days at the lake.", then "Serves 4": the way families pass recipes on
                    var j = a1; var said = 0; var told = 0
                    while (j >= 0 && kinds[j] == "other" && !PictureGuess.titleLike(lines[j].text) && told < 3 && said + lines[j].text.length <= 500) { said += lines[j].text.length; told++; j = prev(j) }
                    if (j >= 0 && kinds[j] == "other" && PictureGuess.titleLike(lines[j].text)) first = j
                }
            }
            for (i in first..last) if (kinds[i] != "junk" && kinds[i] != "blank") out.add(lines[i].id)
        }
        return out to recipes
    }

    private fun sectionOf(t: String): String? = when {
        Regex("""ingredient|what you.?ll need|you will need""", I).containsMatchIn(t) -> "ingredients"
        Regex("""direction|instruction|method|preparation|procedure|steps?\b""", I).containsMatchIn(t) -> "steps"
        Regex("""\b(notes?|tips?)\b""", I).containsMatchIn(t) -> "notes"
        else -> null
    }

    /** A category for each kept line, in reading order. A heading sets the section that follows; the first short line before any section is the title. */
    fun catsForLines(texts: List<String>): List<String> {
        var section: String? = null; var titled = false
        return texts.map { text ->
            val k = lineKind(text); val t = text.trim()
            when {
                k == "heading" -> { sectionOf(t)?.let { section = it }; section ?: "ingredients" }
                k == "meta" -> "time"
                k == "step" -> if (section == "notes") "notes" else "steps"
                k == "ingredient" -> if (section == "notes") "notes" else "ingredients"
                !titled && section == null && t.length <= 70 && !Regex("""[.!?]$""").containsMatchIn(t) -> { titled = true; "title" }
                else -> section ?: "notes"
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ a box
    class GWord(val text: String, val order: Int, val blk: Int, val head: Boolean = false)
    private val DURATION = Regex("""\b\d+(?:[.,]\d+)?\s*(?:-|–|to)?\s*(?:\d+\s*)?(?:min(?:ute)?s?|hrs?|hours?|days?)\b""", I)
    private val TIME_WORDS = Regex("""\b(prep(?:aration)?|cook(?:ing)?|total|bake|baking|chill|rest|ready in|marinate|active|inactive|servings?|serves|yield|makes)\b""", I)
    private val QTY = Regex("""^(?:\d+(?:[./]\d+)?(?:\s+\d/\d)?|[¼½¾⅓⅔⅛]|a|an|one|two|three|half)\b""", I)
    private val UNIT = Regex("""\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|cloves?|pinch|dash|cans?|sticks?|slices?|pieces?|large|medium|small|packages?|bunch|sprigs?)\b""", I)
    private val VERBS2 = Regex("""^(?:\d+[.)]\s*)?(?:preheat|mix|stir|add|bake|heat|combine|place|cook|bring|serve|whisk|pour|cut|chop|season|remove|let|cover|reduce|simmer|drain|spread|fold|beat|top|transfer|set|in a|in the|using|meanwhile|once|when|after|cream|melt|toss|grease|line|sprinkle|brush|slice|dice|mash|knead|roll|boil|fry|saut[eé]|grill|roast|rinse|wash|peel|stir|blend|process|garnish|taste|continue|repeat|divide|arrange|layer|return|allow)\b""", I)
    private val NOTE = Regex("""^(?:notes?|tips?|chef'?s? notes?|storage|storing|make[- ]ahead|variations?|substitut\w+|recipe notes?|nutrition)\b""", I)

    class Guess(val id: String, val confident: Boolean)
    /** The best guess at what the words in a box are; when nothing stands out, the next category in the default sequence after [previous] (Title first). */
    fun guessCategory(words: List<GWord>, previous: String? = null): Guess {
        val sc = mutableMapOf("title" to 0, "notes" to 0, "time" to 0, "ingredients" to 0, "steps" to 0)
        fun add(k: String, v: Int) { sc[k] = sc.getValue(k) + v }
        val blocks = words.sortedBy { it.order }.groupBy { it.blk }.values.map { it.joinToString(" ") { w -> w.text }.trim() }.filter { it.isNotEmpty() }
        val n = maxOf(1, blocks.size); val text = blocks.joinToString(" "); val count = words.size
        if (count > 0) {
            val heads = words.count { it.head }.toDouble() / count
            if (heads >= 0.6 && count <= 14 && !text.any { it.isDigit() }) add("title", 3)
            val dur = blocks.count { DURATION.containsMatchIn(it) }; val tw = blocks.count { TIME_WORDS.containsMatchIn(it) }
            if (count <= 30 && dur > 0 && tw > 0) add("time", 3 + if (dur == n) 1 else 0) else if (count <= 20 && dur > 0) add("time", 2)
            val ing = blocks.count { QTY.containsMatchIn(it) && UNIT.containsMatchIn(it) }.toDouble() / n; val qty = blocks.count { QTY.containsMatchIn(it) }.toDouble() / n
            if (ing >= 0.5) add("ingredients", 4) else if (ing >= 0.3 || (qty >= 0.6 && n >= 3)) add("ingredients", 2)
            if (Regex("""^ingredients?\b""", I).containsMatchIn(text)) add("ingredients", 2)
            val verbs = blocks.count { VERBS2.containsMatchIn(it) }.toDouble() / n; val long = blocks.count { it.split(Regex("""\s+""")).size >= 8 }.toDouble() / n
            if (verbs >= 0.5 && long >= 0.5) add("steps", 4) else if (verbs >= 0.5 || (long >= 0.7 && n >= 2)) add("steps", 2)
            if (Regex("""^(?:instructions?|directions?|method|steps?|preparation)\b""", I).containsMatchIn(text)) add("steps", 2)
            if (blocks.count { Regex("""^\d+[.)]\s""").containsMatchIn(it) } >= 2) add("steps", 2)
            if (blocks.any { NOTE.containsMatchIn(it) }) add("notes", 4)
        }
        val ranked = sc.entries.sortedByDescending { it.value }
        val top = ranked[0]; val second = ranked[1]
        if (top.value >= 3 && top.value - second.value >= 2) return Guess(top.key, true)
        return Guess(if (previous != null) Cats.cycle(previous, 1) else Cats.SEQUENCE[0], false)
    }

    class BLine(val text: String, val h: Double)
    /** The best guess at what a box of lines is; a heading-sized short block is the title (medianH = the document's usual line height). */
    fun guessBoxCategory(lines: List<BLine>, previous: String? = null, medianH: Double = 0.0): Guess {
        val n = lines.size
        if (n == 0) return guessCategory(emptyList(), previous)
        val texts = lines.map { it.text.trim() }; val kinds = texts.map { lineKind(it) }
        fun frac(k: String) = kinds.count { it == k }.toDouble() / n
        val wordCount = texts.joinToString(" ").split(Regex("""\s+""")).count { it.isNotEmpty() }
        if (medianH > 0 && n <= 3 && wordCount <= 14 && lines.all { it.h >= medianH * 1.35 }) return Guess("title", true)
        if (frac("meta") >= 0.5) return Guess("time", true)
        val first = texts[0]
        if (kinds[0] == "heading" && sectionOf(first) != null) return Guess(sectionOf(first)!!, true)
        if (Regex("""^(notes?|tips?|chef'?s? notes?|storage|variations?|substitut\w+)\b""", I).containsMatchIn(first)) return Guess("notes", true)
        if (frac("ingredient") >= 0.5) return Guess("ingredients", true)
        if (frac("step") > 0 && frac("ingredient") == 0.0 && (frac("step") + frac("other")) >= 0.8 && wordCount.toDouble() / n >= 5) return Guess("steps", true)
        if (frac("step") >= 0.4) return Guess("steps", true)
        val gw = texts.flatMapIndexed { i, t -> t.split(Regex("""\s+""")).filter { it.isNotEmpty() }.map { GWord(it, i, i) } }
        return guessCategory(gw, previous)
    }
}
