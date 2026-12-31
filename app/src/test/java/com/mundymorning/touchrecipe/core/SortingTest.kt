package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.markup.MarkupGuess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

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

    /** The rows of a page: what is written, what it is, and how large the letters are. */
    private inner class Page {
        val rows = ArrayList<Triple<String, String, Double>>()
        fun add(list: List<String>, cat: String, n: Int = 0, size: Double = 1.0) = list.forEach { t -> (if (n > 0) wrapped(t, n) else listOf(t)).forEach { rows += Triple(it, cat, size) } }

        /** What the first guess gets wrong; [width] 0 is a pasted text, [names] are the recipes on the page, and [pick] is the one asked for. */
        fun misread(width: Int, names: List<String>, pick: Int = 0): List<String> {
            var y = 0.06; val lines = rows.mapIndexed { i, (text, _, size) -> val h = 0.008 * size; MarkupGuess.GLine("l$i", text, y, h).also { y += h * 1.45 } }
            val found = MarkupGuess.guessRecipe(lines, written = width == 0, pick = pick); val kept = lines.filter { it.id in found.ids }
            val cats = MarkupGuess.catsForLines(kept.map { it.text }, kept.map { if (width > 0) it.h else 0.0 }); val got = kept.indices.associate { kept[it].id to cats[it] }
            val wrong = rows.mapIndexedNotNull { i, (text, want) -> val cat = got["l$i"] ?: "left out"; if (cat == want) null else "“$text” is $want, not $cat" }
            return if (found.names == names) wrong else wrong + "the recipes are $names, not ${found.names}"
        }
    }

    /** The same recipes on pages of a cookbook (the name in large letters, narrow and wide columns) and as pasted text, with what can stand around them. */
    @Test fun theFirstGuessKeepsTheWholeRecipeAndWhatIsWrittenAroundIt() {
        val wrong = ArrayList<String>(); var pages = 0; val arounds = shared.getValue("around").jsonArray.map { it.jsonObject }
        fun page(title: String, r: JsonObject, around: JsonObject, heads: Boolean, width: Int, nameWidth: Int) {
            val p = Page(); p.add(listOf(title), "title", nameWidth, if (width > 0) 1.8 else 1.0)
            p.add(around.texts("above"), "notes", width); p.add(r.texts("times"), "time", width); if (heads) p.add(listOf("Ingredients"), "ingredients"); p.add(r.texts("ingredients"), "ingredients", width)
            if (heads) p.add(listOf("Directions"), "steps"); p.add(r.texts("steps").mapIndexed { i, t -> if (heads) "${i + 1}. $t" else t }, "steps", width); p.add(around.texts("below"), "notes", width)
            pages++; p.misread(width, listOf(title)).forEach { wrong += "$title ($width/$nameWidth${if (heads) "" else ", no headings"}): $it" }
        }
        val sizes = listOf(0 to 0) + shared.texts("widths").flatMap { w -> shared.texts("nameWidths").map { w.toInt() to it.toInt() } }
        for (r in recipes) for (around in arounds) for (heads in listOf(true, false)) for ((w, n) in sizes) page(r.getValue("title").jsonPrimitive.content, r, around, heads, w, n)
        assertEquals(3024, pages); assertEquals("${wrong.size} lines", emptyList<String>(), wrong.take(12))
        // names of other kinds, some of which read like food, a time or a step
        shared.texts("names").forEachIndexed { i, name -> for (around in listOf(0, 1, 4)) for (heads in listOf(true, false)) for ((w, n) in listOf(0 to 0, 36 to 16, 64 to 30)) page(name, recipes[i % recipes.size], arounds[around], heads, w, n) }
        assertEquals(3024 + 26 * 18, pages); assertEquals("${wrong.size} lines", emptyList<String>(), wrong.take(12))
    }

    /** Pages of a cookbook that hold more than the recipe: nothing of it is lost, and nothing else comes in: no chapter, no page number, no other recipe. That one can be asked for. */
    @Test fun whatElseStandsOnThePageStaysOutAndTheNextRecipeIsKnownByItsNameAndCanBeAskedFor() {
        val wrong = ArrayList<String>(); var pages = 0; val introduction = shared.getValue("around").jsonArray[4].jsonObject.texts("above")
        fun JsonObject.title() = getValue("title").jsonPrimitive.content
        recipes.forEachIndexed { i, r -> for (p in shared.getValue("pages").jsonArray.map { it.jsonObject }) for (about in listOf(emptyList(), introduction)) for (heads in listOf(true, false)) for (width in listOf(36, 64)) {
            val page = Page(); val next = recipes[(i + 1) % recipes.size].takeIf { "next" in p }; val size = p.getValue("name").jsonPrimitive.double; val nameWidth = if (size > 1) (width / size).roundToInt() else 0; val end = if ("end" in p) p.texts("end") else emptyList()
            for (a in p.getValue("above").jsonArray.map { it.jsonArray }) page.add(listOf(a[0].jsonPrimitive.content), "left out", width, a[1].jsonPrimitive.double)
            fun list(of: List<String>) { if (heads) page.add(listOf("Ingredients"), "ingredients"); page.add(of, "ingredients", width) }
            fun steps(of: List<String>) { if (heads) page.add(listOf("Directions"), "steps"); page.add(of, "steps", width) }
            page.add(listOf(r.title()), "title", nameWidth, size); page.add(about, "notes", width); if (end.isEmpty()) page.add(r.texts("times"), "time", width); list(r.texts("ingredients")); steps(r.texts("steps")); page.add(end, "time", width)
            p["second"]?.jsonObject?.let { page.add(listOf(it.getValue("head").jsonPrimitive.content), "ingredients"); page.add(it.texts("ingredients"), "ingredients", width); steps(it.texts("steps")) }
            val theirs = Page(); val names = listOfNotNull(r.title(), next?.title()); fun out(of: Page) = of.rows.map { it.copy(second = "left out") }
            next?.let { theirs.add(listOf(it.title()), "title", nameWidth, size); theirs.add(it.texts("times"), "time", width); if (heads) theirs.add(listOf("Ingredients"), "ingredients"); theirs.add(it.texts("ingredients"), "ingredients", width); if (heads) theirs.add(listOf("Directions"), "steps"); theirs.add(it.texts("steps"), "steps", width) }
            fun say(x: String) { wrong += "${r.title()}, ${p.getValue("what").jsonPrimitive.content} ($width${if (heads) "" else ", no headings"}${if (about.isEmpty()) "" else ", with an introduction"}): $x" }
            val asked = Page().also { it.rows += out(page) + theirs.rows }; page.rows += out(theirs); pages++; page.misread(width, names).forEach(::say); if (next != null) asked.misread(width, names, 1).forEach { say("asked for the next: $it") }
        } }
        assertEquals(1920, pages); assertEquals("${wrong.size} lines", emptyList<String>(), wrong.take(12))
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
