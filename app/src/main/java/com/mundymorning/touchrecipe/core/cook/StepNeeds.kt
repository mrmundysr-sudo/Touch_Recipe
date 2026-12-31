package com.mundymorning.touchrecipe.core.cook

import com.mundymorning.touchrecipe.core.grocery.GroceryEngine
import com.mundymorning.touchrecipe.core.grocery.Units
import com.mundymorning.touchrecipe.core.model.Direction
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.quantity.Quantities

/** An ingredient a step mentions. [alsoIn] are the other step numbers (from 1) that mention it: its amount is then the amount for all of them. */
data class Need(val ingredient: Ingredient, val alsoIn: List<Int> = emptyList()) {
    /** "in all; also step 3", "in all; also steps 1, 3 and 4", "in all; also steps 1, 2, 3 and more". */
    val also: String get() = alsoIn.map { "$it" }.let { l -> if (l.size > 3) l.take(3) + "more" else l }.let { l ->
        if (l.size < 2) "in all; also step ${l.firstOrNull().orEmpty()}" else "in all; also steps ${l.dropLast(1).joinToString(", ")} and ${l.last()}"
    }
}

/**
 * Finds which ingredients a step talks about, so Cook Mode can put them, with their amounts, right beside the step.
 * It only ever points at lines of the recipe; it never guesses an amount for one step out of a shared one.
 */
object StepNeeds {
    /** Words that describe an ingredient but never name it on their own ("add the dry…", "the large…"). */
    private val describing = ("all purpose plain self rising raising kosher sea table iodized unsalted salted white brown black red green yellow purple golden sweet hot cold warm dry dried ground crushed canned whole half " +
        "heavy light low fat free sodium reduced lean virgin extra pure granulated caster powdered superfine flaky italian french greek chinese japanese mexican spanish thai english baby young old firm soft silken " +
        "smoked toasted roasted cooked uncooked frozen thawed instant quick active organic natural unsweetened sweetened semisweet bittersweet good quality favorite favourite your additional more such as like " +
        "in with without for from into each per used needed total weight size inch piece cut left leftover beaten juiced zested quartered halved cubed trimmed rinsed drained seeded pitted cored crumbled torn picked washed skin on bone").split(' ').toSet()
    /** Parts and forms: they name an ingredient only when nothing better in its name does. */
    private val form = setOf("leaf", "clove", "breast", "thigh", "fillet", "powder", "juice", "zest", "extract", "stock", "broth", "sauce", "paste", "seed", "flake", "sprig", "stalk", "stick", "head", "slice", "wedge", "chunk", "chip", "crumb", "mix", "cube", "strip", "rind", "peel", "essence", "puree", "oil", "cream", "cheese", "vinegar", "syrup", "water", "milk", "root", "bulb", "kernel", "bean", "nut", "wine", "bread")

    private fun words(text: String) = GroceryEngine.normalizeKey(text.replace(Regex("[\\-/]"), " ").replace(",", " ")).split(' ').filter { it.length > 1 }

    private class Named(val ing: Ingredient, val all: List<String>) {
        val names = all.filter { it !in describing }
        val strong = names.filter { it !in form }.ifEmpty { names }
    }

    private fun named(list: List<Ingredient>) = list.filter { !it.header }.map { Named(it, words(GroceryEngine.parse(it.text).name.substringBefore(',').replace(Regex("\\([^)]*\\)"), " "))) }.filter { it.names.isNotEmpty() }

    private fun find(step: String, ings: List<Named>): Set<String> {
        val tokens = words(step); if (tokens.isEmpty()) return emptySet()
        val used = BooleanArray(tokens.size); val hit = LinkedHashSet<String>()
        // whole names first, the longest ones before the shorter: "peanut butter" must not also count as "butter"
        for (n in ings.sortedByDescending { it.names.size }) {
            val phrase = n.names; if (phrase.size < 2 && n.strong.size == phrase.size && n.all.size > 1) continue
            for (i in 0..tokens.size - phrase.size) if (phrase.indices.all { !used[i + it] && tokens[i + it] == phrase[it] }) { hit += n.ing.id; if (phrase.size > 1) for (k in phrase.indices) used[i + k] = true }
        }
        for ((i, t) in tokens.withIndex()) {
            if (used[i]) continue
            val can = ings.filter { t in it.strong || (t in it.names && ings.count { o -> t in o.names } == 1) }
            if (can.isEmpty()) continue
            // several ingredients share this word ("brown sugar", "sugar"): the one the step describes best, or all of them when it doesn't say
            fun fit(n: Named) = n.all.count { it in tokens } * 100 + (100 * n.all.count { it in tokens } / n.all.size)
            val seasoning = t == "pepper" && i > 0 && tokens[i - 1] == "salt"
            val pool = if (seasoning) can.filter { n -> n.all.any { it == "black" || it == "white" || it == "peppercorn" } || n.all == listOf("pepper") }.ifEmpty { can } else can
            val best = pool.maxOf { fit(it) }
            pool.filter { fit(it) == best }.forEach { hit += it.ing.id }
        }
        return hit
    }

    private val everything = Regex("""\b(all|remaining|rest of|other|dry|wet)( of)?( the)? (dry |wet )?ingredients\b""", RegexOption.IGNORE_CASE)

    /** For every step (section titles left out), the ingredients it needs, in the order the recipe lists them. */
    fun forSteps(steps: List<Direction>, ingredients: List<Ingredient>): List<List<Need>> {
        val ings = named(ingredients)
        val found = steps.map { find(it.text, ings) }
        return steps.indices.map { s ->
            if (everything.containsMatchIn(steps[s].text)) emptyList()
            else ings.filter { it.ing.id in found[s] }.map { n -> Need(n.ing, found.indices.filter { it != s && n.ing.id in found[it] }.map { it + 1 }) }
        }
    }

    private val size = Regex("""\s*\([^)]{1,24}\)"""); private val unitWord = Regex("""\s*(fl\.?\s?oz\.?|[A-Za-z]+\.?)(?![A-Za-z])""")

    /** Where the amount and its unit end ("1 1/2 cups| flour"), so an amount can be set in bold. 0 when the line has no amount. */
    fun amountEnd(line: String): Int {
        val q = Quantities.parseLeading(line) ?: return 0
        var end = q.endIndex
        size.matchAt(line, end)?.let { end = it.range.last + 1 }
        unitWord.matchAt(line, end)?.let { m -> val u = m.groupValues[1]; if (Units.lookup(u) != null || Units.isCountUnit(u) || u.startsWith("fl", true) && u.contains("oz")) end = m.range.last + 1 }
        return end
    }

    private val measured = Regex("""(\d|[¼½¾⅐-⅞])\s*(cups?|tbsps?|tablespoons?|tsps?|teaspoons?|ounces?|oz|pounds?|lbs?|grams?|g|kg|ml|l|liters?|litres?|quarts?|pints?|cloves?|sticks?|cans?)\b""", RegexOption.IGNORE_CASE)
    /** True when a step names amounts of its own. They are the recipe's words and are never rewritten, so a changed serving count needs a word of warning. */
    fun namesAmounts(step: String) = measured.containsMatchIn(step)
}
