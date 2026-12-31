package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.markup.MarkupGuess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's first opinion of what each line of a photo, a PDF or a pasted text is. The same examples as on the iPhone: tests/reviewcats.test.mjs. */
class SortingTest {
    private fun wrapped(t: String, n: Int) = t.split(' ').fold(ArrayList<String>()) { out, w -> val l = out.lastOrNull(); if (l != null && l.length + 1 + w.length <= n) out[out.lastIndex] = "$l $w" else out += w; out }

    private val shared = Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("sorting.json")!!.use { it.readBytes().decodeToString() }).jsonObject
    private val recipes = shared.getValue("recipes").jsonArray.map { it.jsonObject }
    private fun JsonObject.texts(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    @Test fun everyLineOfRecipesInManyStylesGoesWhereItBelongs() {
        assertEquals(24, recipes.size); val wrong = ArrayList<String>()
        for (r in recipes) for (width in listOf(999, 42)) for (heads in listOf(true, false)) {
            fun all(key: String) = r.getValue(key).jsonArray.map { it.jsonPrimitive.content }
            fun of(key: String, cat: String) = all(key).flatMap { t -> wrapped(t, width).map { it to cat } }
            val title = r.getValue("title").jsonPrimitive.content
            val lines = listOf(title to "title") + all("times").map { it to "time" } + (if (heads) listOf("Ingredients" to "ingredients") else emptyList()) + of("ingredients", "ingredients") +
                (if (heads) listOf("Directions" to "steps") else emptyList()) + of("steps", "steps")
            val got = MarkupGuess.catsForLines(lines.map { it.first })
            lines.forEachIndexed { i, (t, want) -> if (got[i] != want) wrong += "$title ($width${if (heads) "" else ", no headings"}): “$t” is $want, not ${got[i]}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** The same recipes on pages of a cookbook (the name in large letters, narrow and wide columns) and as pasted text, with what can stand around them. */
    @Test fun theFirstGuessKeepsTheWholeRecipeAndWhatIsWrittenAroundIt() {
        val wrong = ArrayList<String>(); var pages = 0
        val sizes = listOf(0 to 0) + shared.texts("widths").flatMap { w -> shared.texts("nameWidths").map { w.toInt() to it.toInt() } }
        for (r in recipes) for (around in shared.getValue("around").jsonArray.map { it.jsonObject }) for (heads in listOf(true, false)) for ((width, nameWidth) in sizes) {
            val rows = ArrayList<Pair<String, String>>(); val title = r.getValue("title").jsonPrimitive.content
            fun add(list: List<String>, cat: String, n: Int = 0) = list.forEach { t -> (if (n > 0) wrapped(t, n) else listOf(t)).forEach { rows += it to cat } }
            add(listOf(title), "title", nameWidth); val name = rows.size
            add(around.texts("above"), "notes", width); add(r.texts("times"), "time", width); if (heads) add(listOf("Ingredients"), "ingredients"); add(r.texts("ingredients"), "ingredients", width)
            if (heads) add(listOf("Directions"), "steps"); add(r.texts("steps").mapIndexed { i, t -> if (heads) "${i + 1}. $t" else t }, "steps", width); add(around.texts("below"), "notes", width)
            var y = 0.06; val lines = rows.mapIndexed { i, (text, _) -> val h = if (width > 0 && i < name) 0.026 else 0.014; MarkupGuess.GLine("l$i", text, y, h).also { y += h * 1.45 } }
            val (ids, _) = MarkupGuess.guessRecipe(lines, written = width == 0); pages++
            val kept = lines.filter { it.id in ids }; val cats = MarkupGuess.catsForLines(kept.map { it.text }, kept.map { if (width > 0) it.h else 0.0 })
            val got = kept.indices.associate { kept[it].id to cats[it] }
            rows.forEachIndexed { i, (text, want) -> if (got["l$i"] != want) wrong += "$title ($width/$nameWidth${if (heads) "" else ", no headings"}): “$text” is $want, not ${got["l$i"] ?: "left out"}" }
        }
        assertEquals(3024, pages); assertEquals("${wrong.size} lines", emptyList<String>(), wrong.take(12))
    }

    @Test fun whatLooksLikeATimeAStepNumberOrATitleAndIsNone() {
        val kinds = mapOf(
            "step" to listOf("Cook the rice for 15 minutes.", "Prep the vegetables the night before.", "1. Mix", "2) Fold in the berries", "3 - Bake", "Step 4: Cool on a rack", "Cream butter and sugar until light."),
            "ingredient" to listOf("3-4 lb chuck roast", "1.5 cups milk", "2-inch piece ginger", "3 - 4 carrots", "1 1/2 tsp salt", "½ cup oats"),
            "meta" to listOf("Prep 5 min", "Prep time: 10 minutes", "Cook: 45 min", "Serves 4 to 6", "Servings: 4", "Makes 12 muffins", "Yield: 1 loaf", "Ready in 20 minutes", "350 degrees, 10 minutes", "Oven: 425°F", "Chill time 2 hours"),
            "other" to listOf("Serve cold.", "Makes a fine present for the neighbors", "Total Fat 18g 23%", "Roast Chicken with Lemon", "Two-Cheese Baked Ziti", "Cooking runs in the family"))
        for ((kind, lines) in kinds) for (l in lines) assertEquals(l, kind, MarkupGuess.lineKind(l))
        assertEquals(listOf("steps", "steps", "steps", "notes", "steps"), MarkupGuess.catsForLines(listOf("Directions", "Bake", "20 minutes", "Note: it keeps for a week.", "Cool on a rack.")))
        assertEquals("an empty line is no title, and what is said before the ingredients is a note", listOf("notes", "title", "notes", "notes", "ingredients"),
            MarkupGuess.catsForLines(listOf("", "Tomato Soup", "", "Our rainy day soup since 1980.", "2 cans tomatoes")))
    }
}
