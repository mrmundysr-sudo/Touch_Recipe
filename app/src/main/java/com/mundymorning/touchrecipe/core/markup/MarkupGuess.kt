package com.mundymorning.touchrecipe.core.markup

import com.mundymorning.touchrecipe.core.importer.PageScan
import com.mundymorning.touchrecipe.core.importer.PictureGuess
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import kotlin.math.abs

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
    private val HEADING = Regex("""^\W*(ingredients?(?:\s+(?:list|needed|required|you(?:.?ll)?\s+need))?|(?:(?:cooking|recipe|baking|preparation|assembly|step[- ]by[- ]step)\s+)?(?:directions?|instructions?|method)|(?:cooking|recipe|preparation)\s+steps|step[- ]by[- ]step|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|(?:(?:recipe|cook|chef|baker|baking|cooking|kitchen|serving|storage|family|my|our|grandma|mom)(?:.?s)?\s+)?(?:notes?|tips?)|variations?|substitutions?|storage|make[- ]ahead|steps?)\W*$""", I)
    private val WRAPPED_END = Regex("""^\p{Ll}.*\.$""")   // "ingredients." is how a wrapped step ends
    // "Prep time 10 min", "Serves 4", "Ready in 20 minutes": time and servings. "Cook the rice for 15 minutes." and "Serve with rice." are steps
    private const val HOW_MANY = """(?:(?:about|approx(?:imately|\.)?|around|up to|at least)\s*)?(?:[\d¼½¾⅐-⅞]|(?:one|two|three|four|five|six|seven|eight|nine|ten|twelve|half)\b|an?\s+(?:dozen|crowd|few)\b)"""
    private val META = Regex("""^\W*(?:(?:active|inactive|hands[- ]on|prep(?:aration)?|cook(?:ing)?|bak(?:e|ing)|total|rest(?:ing)?|chill(?:ing)?|rising|marinating)\s+time\b|ready\s+in\s+$HOW_MANY|(?:serves|servings?|yields?|makes)\s*(?::|$HOW_MANY)|servings?\W*$)""", I)
    // "Frosting Ingredients", "Ingredients for the cake": another list. "Combine dry ingredients" is a step
    private val LIST_HEAD = Regex("""^\W*(?:ingredients for .{2,40}|(?:[\p{L}'’&-]+\s+){1,3}ingredients)\W*$""", I)
    /** How many it is for: also at the end of the steps no part of them. */
    private val SERVES = Regex("""^\W*(?:serves|servings?|yields?|makes)\b""", I)
    private val TIME_LABEL = Regex("""^\W*(?:prep(?:aration)?|cook(?:ing)?|bake|chill|rest|total|time|oven|temp(?:erature)?)\s*:""", I)
    private val TIME_UNIT = Regex("""minutes?|mins?\b|hours?|hrs?\b|[°º]|degrees?|serve|serving|\b(?:prep|cook|bake|total|oven)\b""", I)
    private val TIME_TALK = Regex("""\b(?:prep|cook|bake|total|rest|chill|oven|temperature|temp|time|at|for|about|to|or|and|serves?|servings?|people|minutes?|mins?|hours?|hrs?|h|m|days?|degrees?|fahrenheit|celsius|f|c)\b""")
    private val DIGITS = Regex("""[\d°º]+""")
    /** "Prep 5 min", "350 degrees, 10 minutes": nothing but times, or a label in front of them. Among the steps it is part of a step. */
    fun onlyTimes(t: String): Boolean = TIME_LABEL.containsMatchIn(t) ||
        (t.any { it in '0'..'9' } && TIME_UNIT.containsMatchIn(t) && t.last() !in ".!" && t.lowercase().replace(DIGITS, " ").replace(TIME_TALK, "").none { it.isLetter() })
    private val JUNK = Regex("""(https?://|www\.|\.com\b|(^|\s)#[a-z]|(^|\s)@\w|\bsubscribe\b|\bsponsored\b|\badd to cart\b|\bshop now\b|see more|view all|\d+(\.\d+)?\s?[km]?\s+(likes|views)\b|\b\d+\s?(h|m|d|w|hr|min|mins|hours?|days?|weeks?)\s+ago\b|^\W*(like|reply|send|share|save)\W*$)""", I)
    /** Words of a button or a count that stand in steps too: "follow the directions on the box", "share between four bowls". Only a line with hardly a word more is no step. */
    private val BUTTON = Regex("""\bfollow\b(?!\s+(?:the|these|this|with|by|up)\b)|\bcomments?\b|\bshares?\b""", I)
    private val MEASURED = Regex("""^[^\p{L}\p{N}]*[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞-]*(?:cups?|tbsps?|tablespoons?|tsps?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|cans?|cloves?|sticks?)\b""", I)
    private val NUMBERED = Regex("""^\W*(?:step\s*)?\d{1,2}(?:\s*[.):](?!\d)|\s*-\s+(?!\d)|\s+-(?!\s*\d))\s*\S""", I)   // not "3-4 lb", "1.5 cups" or "2-inch"
    private val HYPHENED = Regex("""^\W*(?:one|two|three|four|five|half)-""", I)   // "Two-Cheese Baked Ziti" is a dish
    private val COUNTED = Regex("""^\W*(?:\d{1,3}|one|two|three|four|five|six|seven)[\s-]+(?:(minutes?|mins?|hours?|ingredients?)|day|pan|pot|skillet|bowl|step|layer|way)\s+(\S+)""", I)
    private val NEW_WORD = Regex("""^\P{L}*(?!(?:or|and|to|until|per|on|in|at|of|for|each|more|longer|total|rest|before|after|a|the)\b)\p{L}""", I)
    private val DOING = Regex("""ing\b""", I); private val CAPITAL = Regex("""^\P{L}*\p{Lu}""")
    /** "20-Minute Chicken", "3 Ingredient Shortbread", "One Pan Salmon": a number that counts no food. */
    private fun countedName(t: String): Boolean {
        val (unit, word) = COUNTED.find(t)?.destructured ?: return false
        return if (unit.isNotEmpty()) NEW_WORD.containsMatchIn(word) && !DOING.containsMatchIn(word) else CAPITAL.containsMatchIn(word)
    }
    private val TWO_LETTERS = Regex("""\p{L}{2}""")
    private val SMALL_WORDS = setOf("with", "from", "and", "the", "of", "in", "on", "for", "to", "a", "an", "or", "de", "la", "al", "&")
    private val WORD_ENDS = Regex("""[\s-]+"""); private val FIRST_NUMBER = Regex("""^\W*\d+"""); private val FIRST_COUNT = Regex("""^\W*\d+[\s-]*""")
    private fun String.hasNumber() = any { it.isDigit() }
    /** "Roast Chicken with Lemon", "One-Pot Lasagna": written the way a dish is named. */
    private fun named(t: String) = PictureGuess.titleLike(t) && (!t.hasNumber() || (countedName(t) && !t.replace(FIRST_NUMBER, "").hasNumber())) &&
        t.replace(FIRST_COUNT, "").split(WORD_ENDS).withIndex().all { (i, w) -> w.isNotEmpty() && (!w[0].isLowerCase() || (i > 0 && w in SMALL_WORDS)) }
    /** A name that is longer than most: "Prosciutto, Apple, and Goat Cheese Salad with Fig Vinaigrette". */
    private fun longName(t: String): Boolean {
        if (t.length !in 41..110 || t.last() in ".:;," || t.replace(FIRST_NUMBER, "").hasNumber()) return false
        val w = t.split(WORD_ENDS).filter { x -> x.any { it.isLetter() } }
        return w.size <= 18 && w.count { !it[0].isLowerCase() } >= w.size * 0.6
    }
    private val VERB_WORDS = listOf("add", "bake", "beat", "blend", "boil", "bring", "broil", "brown", "chill", "chop", "combine", "cook", "cover", "cream(?! (?:cheese|of))", "cut", "drain", "drizzle", "fold", "fry", "garnish", "grate", "grill", "heat", "knead", "let", "marinate", "mash", "melt", "mix", "place", "pour", "preheat", "prep", "put", "reduce", "remove", "rest", "roast", "roll", "saute", "sauté", "season", "serve", "set", "simmer", "slice", "spread", "sprinkle", "stir", "toss", "top", "transfer", "turn", "whisk", "wash", "dice", "mince", "rinse", "spoon", "layer", "repeat", "enjoy", "arrange", "assemble", "brush", "crush", "discard", "dissolve", "divide", "fill", "flip", "form", "grease", "halve", "lay", "lift", "line", "lower", "pat(?! of)", "peel(?! of)", "press", "rub", "scoop", "scrape", "sear", "shape", "shred", "sift", "skim", "soak", "soften", "squeeze", "steam", "strain", "stuff", "trim", "tuck", "warm(?! (?:water|milk))")
    private val VERB_RE = Regex("""^\W*(?:then\s+)?(?:${VERB_WORDS.joinToString("|")})(?!\p{L})""", I)   // no \b: whether it sees the end of "sauté" differs between phones

    private val PLAIN_VERB = Regex("""[a-zé]+""")
    /** Words of a method: what is done, in what, and until when. "In a medium saucepan, heat the broth over low heat until" begins with none of the verbs. */
    private val KITCHEN = Regex("""\b(?:(?:${VERB_WORDS.filter { PLAIN_VERB.matches(it) }.joinToString("|")})(?:s|es|ed|ing)?|bowls?|(?:sauce|frying )?pans?|pots?|skillet|saucepans?|oven|stove|mixer|blender|processor|spatula|sheets?|rack|foil|parchment|refrigerator|refrigerate|fridge|freezer|microwave|wok|colander|sieve|tray|tin|dough|batter|mixture|marinade|minutes?|mins?|hours?|heat|golden|bubbly|tender|crispy|smooth|combined?|aside|overnight|stirring|ingredients?)(?!\p{L})|\d\s?°""", I)
    private val SPACES = Regex("""\s+""")
    private fun count(t: String) = t.split(SPACES).size
    fun isJunk(t: String) = (BUTTON.containsMatchIn(t) && count(t) <= 5) || (JUNK.containsMatchIn(t) && !MEASURED.containsMatchIn(t) && !(count(t) >= 10 && (NUMBERED.containsMatchIn(t) || VERB_RE.containsMatchIn(t))))

    /** "blank" | "junk" | "heading" | "meta" | "step" | "ingredient" | "other" */
    fun lineKind(text: String): String {
        val t = text.trim()
        return when {
            t.isEmpty() -> "blank"
            isJunk(t) -> "junk"
            HEADING.matches(t) && !WRAPPED_END.matches(t) -> "heading"
            t.length < 90 && LIST_HEAD.matches(t) && CAPITAL.containsMatchIn(t) && t.last() != '.' && !VERB_RE.containsMatchIn(t) -> "heading"
            META.containsMatchIn(t) && t.length <= 90 -> "meta"
            NUMBERED.containsMatchIn(t) -> "step"
            onlyTimes(t) -> "meta"
            VERB_RE.containsMatchIn(t) && t.length >= 18 && !named(t) -> "step"
            (TextRecipeParser.looksLikeIngredient(t) || PageScan.ingredientLike(t)) && !countedName(t) && !(HYPHENED.containsMatchIn(t) && named(t)) -> "ingredient"
            else -> "other"
        }
    }

    /** A line for the guess: its place and height as parts of the page, and how tall its letters are. */
    class GLine(val id: String, val text: String, val y: Double, val h: Double, val page: Int = 0, val letters: Double = h)

    /** The usual size of the letters. Letters 1.35 times as large are meant to be seen first, like the name of a recipe. */
    private fun usual(hs: List<Double>): Double = hs.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
    private const val TALL = 1.35; private const val NAME_ROWS = 5
    /** "20-Minute", "30 Minutes": a time without a word about what takes so long. Between rows in large letters it is part of a name. */
    private fun bareTime(t: String) = onlyTimes(t) && !TIME_LABEL.containsMatchIn(t) && !META.containsMatchIn(t)
    /** "5 Cup Salad" at the very top, above "By Rose Miller", a few sentences, "Serves 8" or "Ingredients": a name, not food. Returns its row, or -1. */
    private val RATING = Regex("""\b(?:votes?|ratings?|reviews?|stars?)\b""", RegexOption.IGNORE_CASE)
    /**
     * Lines of the page ("Home / Recipes", "Log in", "March 3, 2024") above another line that can be the name of the recipe. At the very top they are as good as
     * not there, and so is a rating everywhere: "4.8 from 120 votes" is no food.
     */
    private fun pageLines(words: List<String>, kinds: MutableList<String>): Set<Int> {
        val out = HashSet<Int>(); val rows = kinds.indices.filter { kinds[it] != "blank" && kinds[it] != "junk" }
        val page = rows.associateWith { i -> (kinds[i] == "other" || kinds[i] == "ingredient") && TextRecipeParser.ofThePage(words[i]) }
        val top = rows.indexOfFirst { page[it] != true }.let { if (it < 0) rows.size else it }
        val named = rows.getOrNull(top)?.let { kinds[it] == "other" || (kinds[it] == "ingredient" && !MEASURED.containsMatchIn(words[it])) } == true
        var below: String? = null
        for (n in rows.indices.reversed()) {
            val i = rows[n]; val of = page[i] == true; val junk = (of && RATING.containsMatchIn(words[i])) || (n < top && named)
            if (junk || (of && kinds[i] == "other" && below == "other")) out += i else if (!of || kinds[i] != "other") below = kinds[i]
            if (junk) kinds[i] = "junk"
        }
        return out
    }
    private fun numberedName(words: List<String>, kinds: List<String>): Int {
        val there = kinds.indices.asSequence().filter { kinds[it] != "blank" && kinds[it] != "junk" }.take(9).toList(); val first = there.firstOrNull() ?: return -1
        if (kinds[first] != "ingredient" || words[first].length > 110) return -1
        fun between(i: Int) = kinds[i] == "meta" || PictureGuess.byline(words[i]) || PictureGuess.signed(words[i]) || (kinds[i] == "other" && words[i].length >= 25 && SENTENCE_END.containsMatchIn(words[i]))
        val j = (1 until there.size).firstOrNull { !between(there[it]) } ?: return -1; val k = there[j]
        return if ((kinds[k] == "heading" && sectionOf(words[k]) == "ingredients") || (j > 1 && kinds[k] == "ingredient")) first else -1
    }
    /** How tall the letters of a line are: its words say it better than the line, whose box grows when a page was photographed at a slant. */
    fun letterSize(words: List<Double>, line: Double): Double = usual(words).let { if (it > 0) it else line }
    /** Rows of one name: as tall as each other, and one right below the other. */
    private fun alike(a: Double, b: Double) = abs(a - b) <= 0.25 * maxOf(a, b)
    private val SENTENCE_END = Regex("""[.!?]$"""); private val WARNING = Regex("""^\W*(?:don.?t|never|always)\b""", I)
    private val NUTRITION = Regex("""^\W*nutrition(al)?\s+(facts|information|info)\b""", I); private val WHOLE = Regex("""[.!?)]$""")
    private val RECIPE_META = Regex("""^\W*(prep(aration)?( time)?|cook(ing)?( time)?|serves?|servings?|yields?|makes)\b""", I)
    private val RECIPE_KINDS = setOf("heading", "ingredient", "step", "meta")
    /** Short closing steps ("Chill overnight.", "Don't overbake!") and sentences ("Once it is completely cooked, yummy lobster is ready to serve."). */
    private fun closing(t: String) = NOTE_LINE.containsMatchIn(t) || (SENTENCE_END.containsMatchIn(t) && (t.length >= 25 || VERB_RE.containsMatchIn(t) || WARNING.containsMatchIn(t) || t.split(SPACES).size >= 3))

    /** What the guess found: the lines that start kept, and the names of the recipes on the page in their order ("" where a name isn't recognized). */
    class Found(val ids: Set<String>, val names: List<String>)

    /**
     * Which lines are the recipe (the app's guess, kept at the start): the biggest cluster of heading / ingredient / step lines (no more than
     * [gap] lines apart). Its name comes with it, and what is written between the two: a credit, a few sentences about the dish. So do its last
     * words: a short closing step, and what stands under "Notes". Phone furniture is left out; of several recipes the first is the guess, or the one
     * the person asked for ([pick]). [written]: these are the lines of a pasted text, not rows of a picture, so all letters are the same size.
     */
    fun guessRecipe(lines: List<GLine>, gap: Int = 4, written: Boolean = false, pick: Int = 0): Found {
        val words = lines.map { it.text.trim() }
        val kinds = lines.map { if (PictureGuess.isDeviceChrome(it.text, it.y, it.y + it.h)) "junk" else lineKind(it.text) }.toMutableList()
        val page = pageLines(words, kinds)
        fun there(i: Int) = kinds[i] != "blank" && kinds[i] != "junk"
        fun rests(i: Int) = i > 0 && i < lines.size && TextRecipeParser.continues(words[i - 1], words[i])
        // how large the letters are; pasted words have only one size
        val normal = if (written) 0.0 else usual(lines.indices.filter { there(it) }.map { lines[it].letters })
        fun size(i: Int) = if (normal > 0 && lines[i].letters > 0) lines[i].letters / normal else 1.0
        fun large(i: Int) = size(i) >= TALL
        // a few rows in large letters are a name, whatever their words: "3 Ingredient Shortbread". A whole list in large letters is a list
        var row = 0
        while (row < lines.size) {
            var j = row; while (j < lines.size && there(j) && large(j)) j++
            if (j - row in 1..NAME_ROWS) for (k in row until j) if (kinds[k] == "ingredient" || kinds[k] == "step" || (j - row > 1 && bareTime(words[k]))) kinds[k] = "other"
            row = j + 1
        }
        val numbered = numberedName(words, kinds); if (numbered >= 0) kinds[numbered] = "other"
        // the rest of a wrapped step is no ingredient, whatever its words: "Handle it as little as you" and then "can!"
        var cooks = false
        for (i in lines.indices) {
            if (kinds[i] == "ingredient" && cooks && rests(i)) kinds[i] = "step"
            if (kinds[i] == "step") cooks = true else if (kinds[i] == "ingredient" || kinds[i] == "heading") cooks = false
        }
        var lo = 0; var hi = lines.size                                                       // between which lines the recipe is looked for
        fun other(i: Int) = i in lo until hi && kinds[i] == "other"
        fun who(i: Int) = PictureGuess.byline(words[i]) || PictureGuess.signed(words[i])      // "By Rose Miller", "– Grandma Rose"
        fun chapter(i: Int) = TextRecipeParser.CHAPTER.containsMatchIn(words[i])
        fun dish(i: Int) = TextRecipeParser.DISH.containsMatchIn(words[i])
        fun prev(i: Int): Int { var j = i - 1; while (j >= lo) { if (there(j)) return j; j-- }; return -1 }
        fun next(i: Int, n: Int): List<Int> { val out = ArrayList<Int>(); var j = i + 1; while (j < lines.size && out.size < n) { if (there(j)) out.add(j); j++ }; return out }
        /** A line that can be the name of a recipe, by its words or by its letters. A page number has none. */
        fun short(i: Int) = other(i) && i !in page && TWO_LETTERS.containsMatchIn(words[i]) && (PictureGuess.titleLike(words[i]) || (if (written) longName(words[i]) else large(i) && words[i].length <= 60 && words[i].last() !in ".:;"))
        /** The first row of the name that ends in row i: a long name in large letters takes several. */
        fun nameFrom(i: Int): Int {
            fun above(j: Int) = other(j) && large(j) && words[j].length <= 60 && words[j].last() !in ".:;" && !chapter(j) && lines[j].page == lines[j + 1].page && alike(lines[j].letters, lines[j + 1].letters) &&
                lines[j + 1].y > lines[j].y && lines[j + 1].y - lines[j].y < 2.2 * lines[j + 1].h
            var at = i; while (i - at < NAME_ROWS - 1 && large(at) && above(at - 1)) at--
            return at
        }
        /** Words of a text and not of a list: also a row in the middle of a paragraph that begins with a number, "two delicious layers that form while". */
        fun prose(i: Int) = other(i) || (i in lo until hi && there(i) && kinds[i] != "heading" && !NUMBERED.containsMatchIn(words[i]) && (kinds[i] == "step" || rests(i)))
        /** The last row of a paragraph can look like a name: "... decorating these spooky" and then "Halloween". */
        fun tail(i: Int): Boolean { val up = prev(i); return !large(i) && prose(up) && !large(up) && words[up].length >= 25 && words[up].last() !in ".!?:" && !named(words[up]) }
        /** The rest of the line above it: "1 can beans," and then "drained and rinsed", "Total time: 1 hour 10" and then "minutes". */
        fun rest(i: Int): Boolean {
            var up = i - 1; while (up >= 0 && kinds[up] == "junk") up--
            return up >= 0 && kinds[up] != "blank" && !large(i) && (words[i].firstOrNull()?.isLowerCase() == true || TextRecipeParser.continues(words[up], words[i]))
        }
        /**
         * The row the name ends in, when the recipe's first sure line comes after row i; -1 when there is none. Mostly it is row i itself. But between
         * the two there can be a credit and a few sentences, whose last row can look like a name: then it is the line in large letters, or the one above
         * "By Rose Miller", and in a pasted text the first short one.
         */
        fun nameAt(i: Int): Int {
            if (i < 0) return -1
            val plain = short(i) && !who(i) && named(words[i]) && !tail(i); val up = prev(i)
            // a page of a cookbook can say a lot between the two, and some of it sounds like a step: "Let your little monsters do their worst"
            var j = i; var n = 0; var said = 0; var below = -1; var steps = false
            while (!written && prose(j) && n < 24 && said <= 1200) {
                if (large(j) && short(j)) {
                    if (chapter(j) && below >= 0 && !who(below) && (longName(words[below]) || (short(below) && (below == i || named(words[below]))))) return below
                    return if (steps && plain) i else j                                       // the steps of another recipe stand between the two
                }
                if (kinds[j] == "step") steps = true
                said += words[j].length; below = j; j = prev(j); n++
            }
            val way = ArrayList<Int>(); said = 0; j = i
            while ((if (written) other(j) else prose(j)) && way.size < (if (written) 4 else 9) && said <= 500) { way.add(j); said += words[j].length; j = prev(j) }
            if (way.isEmpty()) return -1
            // "Potato Salad", then "Carmen & Bill Biddle"
            val credited = short(up) && (named(words[up]) || dish(up)) && !words[up].hasNumber() && !chapter(up) && PictureGuess.looksLikeCredit(words[i]) && !dish(i)
            val near = if (!short(i)) -1 else if (credited) up else i
            if (near >= 0 && !who(near) && (size(near) >= 1.15 || (named(words[near]) && !tail(near)))) return near
            for (k in way) { val over = prev(k); if (short(over) && !words[over][0].isLowerCase() && (PictureGuess.byline(words[k]) || (PictureGuess.signed(words[k]) && named(words[over])))) return over }
            if (near == i && !who(i) && short(up) && named(words[up]) && !who(up) && !chapter(up) && (dish(up) || !dish(i))) return up   // "Potato Salad", then "a family favorite"
            if (written) way.firstOrNull { short(it) && !who(it) }?.let { return it }
            val top = way.last()
            return if (written && (near < 0 || who(near)) && prev(top) < 0 && !who(top) && words[top].length <= 110 && words[top].last() != '.') top else near   // the very first line of a pasted text
        }
        // Where each recipe on the picture starts. It is noticed by where its list begins: "Serves 8", the heading "Ingredients", or several ingredients; its name stands above
        fun list(j: Int) = kinds[j] == "heading" && sectionOf(words[j]) == "ingredients"
        fun food(j: Int) = kinds[j] == "ingredient"
        /** What comes after "Serves 8": the list of a recipe, first the name of the next one, or (at the end of a recipe) neither. */
        fun after(i: Int): String? {
            for (j in next(i - 1, 24)) {
                if (food(j) || list(j)) return "list"
                if ((kinds[j] == "heading" && sectionOf(words[j]) != null) || NUMBERED.containsMatchIn(words[j])) return null
                if (short(j) && !who(j) && (large(j) || named(words[j]))) next(j, 1).firstOrNull()?.let { k -> if (food(k) || list(k) || kinds[k] == "meta") return "name" }
            }
            return null
        }
        /** Surely a name, not "Cool on a rack". */
        fun firm(i: Int) = large(i) || named(words[i]) || (dish(i) && !VERB_RE.containsMatchIn(words[i]))
        val starts = ArrayList<Int>(); val names = ArrayList<String>(); val from = ArrayList<Int>(); var stepSeen = true; var open = 0   // from: where the list was noticed; open: how many steps it takes to be sure that a list of ingredients is over
        for (i in lines.indices) {
            val up = run { var u = prev(i); while (u >= 0 && (kinds[u] == "meta" || (rests(u) && kinds.getOrNull(prev(u)) == "meta"))) u = prev(u); u }   // "Oven: 425°F" can stand between the name and the list
            val t = words[i]; val then = if (kinds[i] == "meta" && RECIPE_META.containsMatchIn(t)) after(i) else null
            val sure = list(i) || then == "list" || (then == "name" && starts.isEmpty())
            fun several() = 1 + next(i, 12).filter { !rests(it) }.take(3).count { food(it) } >= 3 || (up >= 0 && PictureGuess.looksLikeCredit(words[up]) && !dish(up) && short(prev(up)))
            if (stepSeen && open < 2 && (sure || (open == 0 && food(i) && several()) || (open == 0 && kinds[i] == "heading" && sectionOf(t) == null && next(i, 1).any { food(it) }))) {
                val end = nameAt(up)
                val none = end < 0 || who(end) || rest(end) || NUTRITION.containsMatchIn(words[end]) || (words[end].hasNumber() && !large(end) && !countedName(words[end]) && end != numbered) || ((starts.isNotEmpty() || then == "name") && !firm(end))
                val at = if (none) -1 else nameFrom(end)
                if (at > (starts.lastOrNull() ?: -1)) { starts.add(at); names.add(words.subList(at, end + 1).joinToString(" ")); from.add(i); stepSeen = false }
            }
            when (kinds[i]) {
                "step" -> { stepSeen = true; open = if (NUMBERED.containsMatchIn(t)) 0 else maxOf(0, open - 1) }
                "ingredient" -> open = maxOf(open, 1)
                "heading" -> sectionOf(t)?.let { open = if (it == "ingredients") 2 else 0 }
            }
        }
        // Lines above the first name are the end of an earlier recipe. But with something written over it, a list and steps are a recipe of their own, whose name wasn't recognized
        if (starts.isNotEmpty()) {
            val above = (0 until starts[0]).filter { there(it) }; val a = above.indexOfFirst { food(it) }
            if (a > 0 && above.count { food(it) } >= 2 && above.drop(a).any { kinds[it] == "step" }) { starts.add(0, 0); names.add(0, ""); from.add(0, -1) }
        }
        // a nutrition block belongs to the recipe before it, not to the recipe: it and the amounts under it are left out
        for (i in lines.indices) if (NUTRITION.containsMatchIn(lines[i].text)) {
            val end = starts.firstOrNull { it > i } ?: lines.size
            for (j in i until end) kinds[j] = "junk"
        }
        // with several recipes on the picture the first one is the guess, until the person asks for another
        val nth = pick.coerceIn(0, maxOf(0, starts.size - 1)); if (starts.isNotEmpty()) { lo = starts[nth]; hi = starts.getOrElse(nth + 1) { hi } }
        fun told() = kinds.indices.filter { it in lo until hi && kinds[it] in RECIPE_KINDS }
        var pos = told()
        // pictures of cookbook pages often look like several recipes (side notes, a how-to page): when the first one's lines hold nothing, look at everything
        if (pos.isEmpty() && nth == 0) { lo = 0; hi = lines.size; pos = told() }
        if (pos.isEmpty()) return Found(emptySet(), names)
        // between "Ingredients" and "Directions" a short line is on the list, also when it is only "Basil" or "Garlic". Sentences are not
        fun entry(i: Int) = words[i].length <= 60 && !rests(i) && !(SENTENCE_END.containsMatchIn(words[i]) && words[i].split(SPACES).size >= 6)
        val listed = HashSet<Int>()
        for (i in lo until hi) if (list(i)) {
            var j = i + 1; while (j < hi && j - i <= 60 && !(kinds[j] == "heading" && sectionOf(words[j]) != null)) j++
            if (j < hi && kinds[j] == "heading" && sectionOf(words[j]) == "steps") (i + 1 until j).filterTo(listed) { entry(it) }
        }
        // a long stretch of talk between the list and "Directions" is neither: the steps stand below that heading
        if (written) for (i in lo + 1 until hi) if (kinds[i] == "heading" && sectionOf(words[i]) == "steps") {
            val talk = ArrayList<Int>(); var j = i - 1; while (j >= lo && j !in listed && (kinds[j] == "other" || !there(j))) { if (there(j)) talk.add(j); j-- }
            if (talk.size > gap && j >= lo && (j in listed || kinds[j] == "ingredient")) for (n in talk) kinds[n] = "junk"
        }
        /** Somebody chose the words of a pasted text: a whole sentence below the list is a step, also when it begins with "In a small bowl" or "While the bread is baking". */
        fun sentence(i: Int) = other(i) && words[i].length >= 25 && WHOLE.containsMatchIn(words[i])
        /** "For the glaze", "To serve": a few words over the next step. */
        fun heads(i: Int) = words[i].length <= 50 && !SENTENCE_END.containsMatchIn(words[i]) && next(i, 1).any { it < hi && (kinds[it] == "step" || sentence(it)) }
        /** A row of running text that is about cooking. Between the list and the steps, and among them, it belongs to the method. */
        fun cooking(i: Int) = other(i) && !large(i) && words[i].length >= 20 && KITCHEN.containsMatchIn(words[i]) && !NUTRITION.containsMatchIn(words[i])
        val clusters = ArrayList<MutableList<Int>>().apply { add(mutableListOf(pos[0])) }
        for (p in 1 until pos.size) {
            val c = clusters.last(); val steps = kinds[c.last()] == "step" && kinds[pos[p]] == "step"
            var between = 0; for (i in c.last() + 1 until pos[p]) if (there(i) && i !in listed && !(steps && rests(i)) && !(written && sentence(i)) && !(kinds[pos[p]] == "step" && cooking(i))) between++   // between two steps the rest of a wrapped line is no line of its own
            if (between <= gap) c.add(pos[p]) else clusters.add(mutableListOf(pos[p]))
        }
        val best = clusters.maxByOrNull { it.size }!!
        // pictures of several pages (a recipe over two cookbook pages, the steps on a later one): every real cluster counts, not only the biggest
        val multiPage = lines.map { it.page }.distinct().size > 1
        val chosen = if (multiPage) clusters.filter { it === best || it.size >= maxOf(3.0, best.size / 3.0) }.sortedBy { it.first() } else listOf(best)
        fun far(i: Int, j: Int) = normal > 0 && lines[i].page == lines[j].page && lines[j].y - lines[i].y > 4 * normal   // on a picture, empty paper instead of an empty line

        /** The last row that belongs to the recipe when its last sure line is [end]. */
        fun lastWords(top: Int, end: Int): Int {
            // the rest of a wrapped line, then short closing steps and sentences
            var last = end; var whole = words[end]
            if (kinds[end] != "heading") while (other(last + 1) && rests(last + 1)) { last++; whole += " " + words[last] }
            val step = kinds[end] == "step" || (kinds[end] == "ingredient" && !plainAmount(whole) && (1..3).any { kinds.getOrNull(end - it) == "step" }) ||   // "Pour into a buttered", "4x8-inch pan."
                next(last, 1).any { it < hi && cooking(it) && !far(last, it) }                   // the whole method begins with none of the verbs: "In a large bowl, combine all"
            val goes = if (written) !(kinds[end] == "heading" && sectionOf(words[end]) == "notes") else step
            var j = last + 1; var n = 0
            while (goes && n < (if (written) 80 else 8)) {
                while (kinds.getOrNull(j) == "blank" || (written && kinds.getOrNull(j) == "junk")) j++
                if (!(other(j) || (written && j < hi && kinds[j] == "step")) || far(last, j)) break
                var k = j; var t = words[j]; while (k - j < 5 && other(k + 1) && rests(k + 1)) { k++; t += " " + words[k] }
                if (!closing(t) && !cooking(j) && !(written && (kinds[j] == "step" || heads(j)))) break
                last = k; j = k + 1; if (written || !cooking(j)) n++
            }
            if (step && other(last + 1) && who(last + 1)) last++                                 // "Submitted by Rose Miller"
            // what stands under "Notes" at the end, down to an empty line
            var under = last; while (under > top && !(kinds[under] == "heading" && sectionOf(words[under]) != null)) under--
            if (kinds[under] == "heading" && sectionOf(words[under]) == "notes") {
                var i = last + 1; var said = 0; var count = 0
                if (last == under) while (i < hi && kinds[i] == "blank") i++
                while (count++ < 8 && other(i) && said + words[i].length <= 1000 && !(last != under && (far(last, i) || (!written && lines[last].page != lines[i].page)))) { said += words[i].length; last = i; i++ }
            }
            return last
        }

        val out = LinkedHashSet<String>()
        for ((ci, cl) in chosen.withIndex()) {
            var first = cl.first(); val last = if (cl === best) lastWords(first, cl.last()) else cl.last()
            // the name above, and with it what is written between the two
            if (ci == 0) { if (starts.isNotEmpty() && lo == starts[nth] && first <= from[nth]) first = lo else nameAt(prev(first)).let { if (it >= 0) first = maxOf(lo, nameFrom(it)) } }
            for (i in first..last) if (there(i)) out.add(lines[i].id)
        }
        return Found(out, names)
    }

    private fun sectionOf(t: String): String? = when {
        Regex("""ingredient|what you.?ll need|you will need""", I).containsMatchIn(t) -> "ingredients"
        Regex("""direction|instruction|method|preparation|procedure|steps?\b""", I).containsMatchIn(t) -> "steps"
        Regex("""\b(notes?|tips?|variations?|substitutions?|storage|make[- ]ahead)\b""", I).containsMatchIn(t) -> "notes"
        else -> null
    }

    private val NOTE_LINE = Regex("""^\W*(?:notes?|tips?|variations?|storage|make[- ]ahead)\s*[:–—-]""", I)
    private val SHORT_FORM = Regex("""\b(?:tbsps?|tsps?|oz|lbs?|pkgs?|pt|qt|doz|c|t)\.$""", I)
    /** An amount and nothing that sounds like a sentence. The dot of "2 tbsp." ends no sentence. */
    private fun plainAmount(t: String) = t.last() !in ".!?" || SHORT_FORM.containsMatchIn(t)

    /**
     * A category for each kept line, in reading order. A heading sets the section that follows; the first short line before anything else is the
     * title; lines that read like a step or an ingredient say so, and the rest of a wrapped line stays with its beginning. A line that is none
     * of these stays in the section it is in. Without headings the first sentence after the ingredients begins the steps, and what stands
     * before the ingredients is a note. [sizes]: how tall the lines are on a picture (0 or none for pasted text); a name in large letters can
     * take two or three of them.
     */
    fun catsForLines(texts: List<String>, sizes: List<Double>? = null): List<String> {
        var section: String? = null; var titled = false; var flow: String? = null; var above: Pair<String, String>? = null; var name = -1; var begun = false   // begun: food or a step with words has been seen
        val normal = sizes?.let { usual(it) } ?: 0.0
        fun large(i: Int) = sizes != null && normal > 0 && i < sizes.size && sizes[i] >= TALL * normal
        val words = texts.map { it.trim() }; val kinds = texts.mapTo(ArrayList()) { lineKind(it) }; val page = pageLines(words, kinds); val numbered = numberedName(words, kinds)
        /** Line i with the rest of it: "One hour later they are" and "ready." */
        fun whole(i: Int): String { var t = texts[i].trim(); var j = i + 1; while (j < texts.size && j <= i + 3 && TextRecipeParser.continues(t, texts[j].trim())) { t += " " + texts[j].trim(); j++ }; return t }
        // notes come last; "Notes" above everything else is a button of the page, unless the list and the steps have headings of their own further down
        fun parts(i: Int) = (i + 1 until texts.size).any { kinds[it] == "heading" && sectionOf(texts[it].trim()).let { s -> s == "ingredients" || s == "steps" } }
        fun sort(t: String, k: String, i: Int): String {
            if (section == "notes" && !begun && (k == "ingredient" || k == "step") && !parts(i)) section = null
            val over = above; val cooking = section == "steps" || (section == null && flow == "steps")
            return when {
                section == "notes" -> if (k == "meta" && !onlyTimes(t)) "time" else "notes"
                NOTE_LINE.containsMatchIn(t) -> "notes"
                !titled && section == null && flow == null && i !in page && (i == numbered || (large(i) && (k != "meta" || (bareTime(t) && large(i + 1))) && t.length <= 60) || named(t) || longName(t)) -> { titled = true; "title" }
                k == "step" -> "steps"
                over != null && (over.second == "steps" || over.second == "ingredients") && TextRecipeParser.continues(over.first, t) -> over.second
                k == "other" && (PictureGuess.byline(t) || PictureGuess.signed(t)) -> "notes"
                over != null && over.second == "time" && t.lowercase().replace(TIME_TALK, "").none { it.isLetter() } -> "time"   // "Prep 10 minutes, cook 40" and then "minutes"
                k == "meta" -> if (cooking && onlyTimes(t) && !SERVES.containsMatchIn(t)) "steps" else "time"
                k == "ingredient" && (!cooking || plainAmount(whole(i))) -> "ingredients"
                section != null -> section!!
                flow != null -> if (flow == "ingredients" && (t.last() in ".!?" || t.split(Regex("""\s+""")).size >= 8)) "steps" else flow!!
                !titled && i !in page && ((t.length <= 70 && t.last() !in ".!?") || (i == 0 && t.length <= 110 && t.last() != '.')) -> { titled = true; "title" }
                else -> "notes"
            }
        }
        return texts.mapIndexed { i, text ->
            val t = text.trim(); val k = kinds[i]
            if (name >= 0 && i - name < NAME_ROWS && k != "heading" && (k != "meta" || bareTime(t)) && k != "blank" && large(i) && alike(sizes!![i], sizes[i - 1]) && t.length <= 60) return@mapIndexed "title"   // a name in several rows
            name = -1
            if (k == "heading" || k == "blank") { sectionOf(t)?.let { section = it }; above = null; section ?: flow ?: if (k == "blank") "notes" else "ingredients" }
            else sort(t, k, i).also { cat -> if (cat == "steps" || cat == "ingredients") { flow = cat; if (t.any { it.isLetter() }) begun = true }; above = t to cat; if (cat == "title" && large(i)) name = i }
        }
    }

    // ------------------------------------------------------------------------------------------------ a box
    class GWord(val text: String, val order: Int, val blk: Int, val head: Boolean = false)
    private val DURATION = Regex("""\b\d+(?:[.,]\d+)?\s*(?:-|–|to)?\s*(?:\d+\s*)?(?:min(?:ute)?s?|hrs?|hours?|days?)\b""", I)
    private val TIME_WORDS = Regex("""\b(prep(?:aration)?|cook(?:ing)?|total|bake|baking|chill|rest|ready in|marinate|active|inactive|servings?|serves|yield|makes)\b""", I)
    private val QTY = Regex("""^(?:\d+(?:[./]\d+)?(?:\s+\d/\d)?|[¼½¾⅓⅔⅛]|a|an|one|two|three|half)\b""", I)
    private val UNIT = Regex("""\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|cloves?|pinch|dash|cans?|sticks?|slices?|pieces?|large|medium|small|packages?|bunch|sprigs?)\b""", I)
    private val VERBS2 = Regex("""^(?:\d+[.)]\s*)?(?:preheat|mix|stir|add|bake|heat|combine|place|cook|bring|serve|whisk|pour|cut|chop|season|remove|let|cover|reduce|simmer|drain|spread|fold|beat|top|transfer|set|in a|in the|using|meanwhile|once|when|after|cream|melt|toss|grease|line|sprinkle|brush|slice|dice|mash|knead|roll|boil|fry|saut[eé]|grill|roast|rinse|wash|peel|stir|blend|process|garnish|taste|continue|repeat|divide|arrange|layer|return|allow)(?!\p{L})""", I)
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
