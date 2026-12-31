package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.markup.MarkupGuess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's first opinion of what each line of a photo, a PDF or a pasted text is. The same examples as on the iPhone: tests/reviewcats.test.mjs. */
class SortingTest {
    private fun wrapped(t: String, n: Int) = t.split(' ').fold(ArrayList<String>()) { out, w -> val l = out.lastOrNull(); if (l != null && l.length + 1 + w.length <= n) out[out.lastIndex] = "$l $w" else out += w; out }

    @Test fun everyLineOfRecipesInManyStylesGoesWhereItBelongs() {
        val recipes = Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("sorting.json")!!.use { it.readBytes().decodeToString() }).jsonObject.getValue("recipes").jsonArray.map { it.jsonObject }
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
