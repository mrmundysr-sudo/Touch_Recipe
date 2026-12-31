package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.markup.*
import com.mundymorning.touchrecipe.core.model.ImportMethod
import org.junit.Assert.*
import org.junit.Test

class MarkupTest {
    private val recipe = """Applesauce Cake
Prep time: 15 minutes
Ingredients
2 cups flour
1 cup sugar
1 cup applesauce
2 eggs
Directions
Mix the flour and sugar in a large bowl until combined.
Stir in the applesauce and eggs and pour into a greased pan.
Bake for 40 minutes at 350 degrees until golden brown.
Thanks for visiting our blog"""

    private fun doc() = MarkupDocs.fromText(recipe)
    private fun kept(res: Resolved) = res.view.frames.flatMap { f -> f.lines.flatMap { it.words } }.filter { res.kept(it.id) }.joinToString(" ") { it.text }
    private val W = 500f

    @Test fun theAppsGuessStartsKeptAndSortedIntoCategories() {
        val res = Markup.resolve(doc(), emptyList(), W)
        val lines = Markup.assembleLines(res)
        assertEquals("title", lines.first().cat); assertEquals("Applesauce Cake", lines.first().text)
        assertTrue(lines.any { it.cat == "time" && it.text.startsWith("Prep time") })
        assertTrue("the Ingredients heading and its four lines", lines.count { it.cat == "ingredients" } >= 4); assertTrue(lines.count { it.cat == "steps" } >= 3)
        assertFalse("the closing remark is not part of the recipe", kept(res).contains("Thanks for visiting"))
    }

    @Test fun textBecomesTheSameTextTheImporterReads() {
        val t = Markup.linesToText(Markup.assembleLines(Markup.resolve(doc(), emptyList(), W)))
        assertTrue(t.startsWith("Applesauce Cake")); assertTrue(t.contains("Ingredients\n2 cups flour")); assertTrue(t.contains("Directions\nMix the flour")); assertFalse(t.contains("Thanks for visiting"))
    }

    private fun lineY(res: Resolved, text: String): Float { val l = res.view.lines.values.first { it.text.startsWith(text) }; val r = res.layout.linePx[l.id]!!; return r.y + r.h / 2 }
    private fun lineX(res: Resolved, text: String): Pair<Float, Float> { val l = res.view.lines.values.first { it.text.startsWith(text) }; val r = res.layout.linePx[l.id]!!; return r.x to r.x + r.w }

    @Test fun swipingRightKeepsTheWordsOnTheLineAndLeftTurnsThemPlain() {
        val base = Markup.resolve(doc(), emptyList(), W)
        val y = lineY(base, "Thanks for visiting"); val (x0, x1) = lineX(base, "Thanks for visiting")
        val right = listOf(Pt(x0 + 2, y), Pt((x0 + x1) / 2, y + 4), Pt(x1 - 2, y + 9))   // the finger drifts a little: still only this line
        val a = Markup.finalize(MAction.Mark(right), base)
        val after = Markup.resolve(doc(), listOf(a), W)
        assertTrue(kept(after).contains("Thanks for visiting our blog")); assertEquals("add", (a as MAction.Mark).mode)
        // undo is just a shorter list
        assertFalse(kept(Markup.resolve(doc(), emptyList(), W)).contains("Thanks for visiting"))
        val yi = lineY(base, "1 cup sugar"); val (i0, i1) = lineX(base, "1 cup sugar")
        val left = Markup.finalize(MAction.Mark(listOf(Pt(i1 - 2, yi), Pt(i0 + 2, yi))), base)
        assertEquals("remove", (left as MAction.Mark).mode)
        val r2 = Markup.resolve(doc(), listOf(left), W); assertFalse(kept(r2).contains("1 cup sugar")); assertTrue(kept(r2).contains("2 cups flour"))
    }

    @Test fun aBoxGivesEveryWordInsideItACategoryAndALaterChoiceChangesIt() {
        val base = Markup.resolve(doc(), emptyList(), W)
        val ly = base.layout.linePx[base.view.lines.values.first { it.text.startsWith("Thanks") }.id]!!
        val rect = PxRect(0f, ly.y - 2, W, ly.h + 4)
        val box = Markup.finalize(MAction.Box("b1", rect, ly.y + 1, "notes"), base) as MAction.Box
        assertEquals(5, box.ids!!.size)
        val r = Markup.resolve(doc(), listOf(box), W); assertEquals("notes", r.cats[box.ids!![0]]); assertEquals("notes", r.active); assertTrue(r.chosen)
        val r2 = Markup.resolve(doc(), listOf(box, MAction.Cat("b1", "steps")), W); assertEquals("steps", r2.cats[box.ids!![0]])
        // the guess a box gets from the lines inside it
        val g = MarkupGuess.guessBoxCategory(Markup.linesOfIds(base, base.view.words.values.filter { it.text == "flour" }.map { it.id }), null, base.medianH.toDouble())
        assertTrue(g.id in Cats.SEQUENCE)
    }

    @Test fun erasingDeletingAndMovingPages() {
        val long = (1..60).joinToString("\n") { "Line number $it of the page text" }
        val d = MarkupDocs.fromText(long)
        assertTrue(d.pages.size >= 2)
        val first = Markup.resolve(d, emptyList(), W)
        assertEquals(d.pages.size, first.view.frames.size)
        val moved = Markup.resolve(d, listOf(MAction.MovePage(0, 1)), W); assertEquals(1, moved.view.frames[0].fi); assertEquals(0, moved.view.frames[1].fi)
        val del = Markup.resolve(d, listOf(MAction.DeleteFrame(0)), W); assertEquals(d.pages.size - 1, del.view.frames.size)
        val res = Markup.resolve(doc(), listOf(MAction.EraseFrame(0)), W); assertEquals(0, res.keptWords)
    }

    private val longLines = """Grandma's Coffee Cake
Prep time: 20 minutes
Ingredients
2 1/2 cups all-purpose flour, spooned into the cup and leveled with the back of a knife
1 cup brown sugar, packed, or half brown and half white if that is what you have in the house
3/4 cup unsalted butter, softened at room temperature for at least one hour before you start
2 eggs
Directions
Cream the butter with both sugars until it is light and fluffy, about 5 minutes. Scrape down the sides of the bowl.
Add the eggs one at a time and beat well after each one.
Bake at 350 degrees for 45 minutes until a toothpick comes out clean."""

    @Test fun aPastedLineThatTakesSeveralRowsComesBackAsTheLineItWasAtEverySizeOfLetters() {
        val came = listOf(28f, 34f, 46f, 60f, 90f).map { size ->
            val d = MarkupDocs.fromText(longLines, letters = size); val res = Markup.resolve(d, emptyList(), W)
            for (p in d.pages) for (l in p.lines) { assertTrue(l.box.x >= 0 && l.box.x + l.box.w <= 1.0001f && l.box.y >= 0 && l.box.y + l.box.h <= 1.0001f); assertTrue(l.words.zipWithNext().all { (a, b) -> a.box.x + a.box.w <= b.box.x + 0.0001f }) }
            Markup.linesToText(Markup.assembleLines(res))
        }
        assertEquals("the answer doesn't depend on the size of the letters", 1, came.distinct().size)
        for (line in longLines.lines()) assertTrue("missing: $line\nin:\n${came[0]}", came[0].lines().contains(line))
        // before, "Bake at 350 degrees for 45 minutes until a toothpick" lost its last three words and "one." became a line of its own
        assertEquals(listOf("2 1/2 cups all-purpose flour", "1 cup brown sugar", "3/4 cup unsalted butter", "2 eggs"), TextRecipeParser.parse(came[0], ImportMethod.TEXT).recipe.ingredients.map { it.text.substringBefore(",") })
    }

    @Test fun aNameWithAFewSentencesBelowItIsTheTitleAndItsIntroduction() {
        fun got(text: String) = Markup.assembleLines(Markup.resolve(MarkupDocs.fromText(text), emptyList(), W)).map { it.cat to it.text }
        val soup = got("Tomato Soup\nThis soup reminds me of rainy days at the lake.\nServes 4\nIngredients\n2 cups stock\n3 tomatoes\nDirections\nSimmer everything for 20 minutes.")
        assertEquals("title" to "Tomato Soup", soup[0]); assertEquals("notes" to "This soup reminds me of rainy days at the lake.", soup[1]); assertEquals("time" to "Serves 4", soup[2])
        // a whole essay above the recipe is not an introduction
        val essay = got("Our Summer at the Lake\n" + (1..9).joinToString("\n") { "On day $it we walked along the shore and talked about what we would cook in the evening." } + "\nServes 4\nIngredients\n2 cups stock\n3 tomatoes")
        assertTrue("$essay", essay.none { it.second.startsWith("On day") || it.second.startsWith("Our Summer") })
    }

    @Test fun anEmptyLineEndsTheNotesAndOfTwoRecipesTheFirstIsColoredAndTheOtherNamed() {
        fun lines(d: MDoc) = Markup.assembleLines(Markup.resolve(d, emptyList(), W)).map { it.text }
        val soup = "Tomato Soup\n\nServes 4\n\n2 cups stock\n3 tomatoes\n\nSimmer everything for 20 minutes.\n\nServe hot.\n\nNotes\nKeeps four days in the fridge."
        val one = MarkupDocs.fromText("$soup\n\nBlue folder on the shelf.")
        assertEquals(soup.lines().filter { it.isNotEmpty() }, lines(one)); assertEquals("Swipe right on a line to keep its words, left to drop them.", MarkupDocs.opening(one))
        val two = MarkupDocs.fromText("$soup\n\nGarlic Bread\nServes 6\nIngredients\n1 loaf bread\n4 cloves garlic\nDirections\nBake at 400 for 10 minutes.")
        assertEquals(listOf("Tomato Soup", "Garlic Bread"), two.recipes); assertEquals(lines(one), lines(two))
        assertEquals("There seem to be 2 recipes here. The first one, “Tomato Soup”, is colored.", MarkupDocs.opening(two)); assertEquals("“Garlic Bread” is colored now.", MarkupDocs.coloredNow(two, 1))
    }

    @Test fun anotherRecipeOfThePageTakesThePlaceOfTheFirstAndUndoBringsItBack() {
        val doc = MarkupDocs.fromText("Tomato Soup\nServes 4\nIngredients\n2 cups stock\n3 tomatoes\nDirections\nSimmer everything for 20 minutes.\n\nGarlic Bread\nServes 6\nIngredients\n1 loaf bread\n4 cloves garlic\nDirections\nBake at 400 for 10 minutes.")
        fun got(vararg a: MAction) = Markup.assembleLines(Markup.resolve(doc, a.toList(), W)).map { "${it.cat}: ${it.text}" }
        fun word(text: String) = Markup.resolve(doc, emptyList(), W).view.words.values.first { it.text == text }.id
        val soup = got(); val other = MAction.Recipe(1, MarkupDocs.linesOf(doc, 1)); val bread = listOf("title: Garlic Bread", "time: Serves 6", "ingredients: Ingredients", "ingredients: 1 loaf bread", "ingredients: 4 cloves garlic", "steps: Directions", "steps: Bake at 400 for 10 minutes.")
        assertEquals("title: Tomato Soup", soup[0]); assertEquals(bread, got(other)); assertEquals("and back again", soup, got(other, MAction.Recipe(0, MarkupDocs.linesOf(doc, 0))))
        // what was marked before belongs to the recipe that is no longer meant; what is marked afterwards counts
        val before = MAction.Mark(emptyList(), "add", "notes", listOf(word("stock"))); val after = MAction.Mark(emptyList(), "remove", ids = listOf(word("loaf")))
        assertEquals(bread, got(before, MAction.Typed(0, "x1", "2 bay leaves", 0.5f), other)); assertEquals(bread.map { if (it.endsWith("loaf bread")) "ingredients: 1 bread" else it }, got(other, after))
        assertTrue(got(other, MAction.Typed(0, "x2", "1 pinch salt", 0.5f)).any { it.endsWith("1 pinch salt") })
    }

    @Test fun aWordLetGoInTheMiddleOfALineDoesNotCutTheLineInTwo() {
        val base = Markup.resolve(doc(), emptyList(), W); val sugar = base.view.lines.values.first { it.text == "1 cup sugar" }
        val r = Markup.resolve(doc(), listOf(MAction.Mark(emptyList(), "remove", ids = listOf(sugar.words[1].id))), W)
        assertTrue(Markup.assembleLines(r).any { it.text == "1 sugar" })
    }

    @Test fun wordsTypedOntoAPastedPageStandBelowItsLastRow() {
        val d = MarkupDocs.fromText(longLines, letters = 80f); val pages = d.pages.size
        val r = Markup.resolve(d, listOf(MAction.Typed(0, "x1", "1 teaspoon cinnamon, or a little more if the children like it\n1 pinch salt", 0.1f), MAction.Typed(0, "x2", "Dust with sugar", 0.1f)), W)
        assertEquals(pages, r.view.frames.size)
        val rows = r.view.frames[0].lines.map { r.layout.linePx[it.id]!! }
        assertTrue("no row lies on another", rows.zipWithNext().all { (a, b) -> a.y + a.h <= b.y }); assertTrue("all of it is on the page", rows.last().let { it.y + it.h } <= r.layout.frames[0].height)
        val text = Markup.assembleLines(r).map { it.text }
        assertTrue("$text", text.contains("1 teaspoon cinnamon, or a little more if the children like it") && text.contains("1 pinch salt") && text.contains("Dust with sugar"))
    }

    @Test fun textTypedOntoAPageIsKeptAndCanReplaceALine() {
        val d = doc(); val base = Markup.resolve(d, emptyList(), W)
        val thanks = base.view.lines.values.first { it.text.startsWith("Thanks") }
        val r = Markup.resolve(d, listOf(MAction.Typed(0, "x1", "Serves 6", 0.9f, listOf(thanks.id))), W)
        assertTrue(kept(r).contains("Serves 6")); assertFalse(r.view.lines.containsKey(thanks.id))
    }

    @Test fun pictureLinesWithWordBoxesKeepTheirWordsAndReadInColumnOrder() {
        fun tl(t: String, x: Float, y: Float) = TextLine(t, x, y, x + t.length * 10f, y + 20f, 0, null, t.split(" ").mapIndexed { i, w -> com.mundymorning.touchrecipe.core.importer.WordBox(w, x + i * 40f, y, x + i * 40f + 35f, y + 20f) })
        val lines = listOf(tl("Lobster Tails", 20f, 20f), tl("Ingredients", 20f, 60f), tl("2 lobster tails", 20f, 90f), tl("1 tbsp butter", 20f, 120f), tl("1 clove garlic", 20f, 150f), tl("Directions", 20f, 200f), tl("Broil the tails for 8 minutes until the meat is opaque.", 20f, 230f))
        val doc = MarkupDocs.fromPages(listOf(MarkupDocs.PageIn("p0", 600, 400, lines)))
        val res = Markup.resolve(doc, emptyList(), 600f)
        assertTrue(res.keptWords > 10); assertEquals(3, res.view.lines.values.first { it.text.startsWith("Lobster") }.words.let { it.size + 1 })
        assertEquals("Lobster Tails", Markup.assembleLines(res).first().text)
    }

    @Test fun whenTheFirstRecipeInAPictureHoldsNothingTheGuessLooksAtEverything() {
        // a cookbook photo: an essay under a title, then (on the next page) a second title and numbered steps
        val text = "SPICY AND GREASY CALAMARI\nWhen fresh squid is available it is often reasonably priced even when already cleaned and ready to cook.\nWhole Squid\nPrep time: 10 minutes\n5. Heat a 10 inch saute pan over medium heat and add the butter, then add the garlic and saute until golden.\n6. When the oil is hot, carefully drop half of the squid into the oil and turn occasionally so they cook evenly.\n7. Add all of the fried squid to the hot pan with the garlic and quickly toss with the chopped parsley.\nSERVES 4 AS AN APPETIZER"
        val res = Markup.resolve(MarkupDocs.fromText(text), emptyList(), W)
        assertTrue("some of the page is picked: ${res.keptWords}", res.keptWords > 10)
        assertTrue(Markup.assembleLines(res).any { it.cat == "steps" })
    }

    @Test fun aRecipeOverSeveralPagesKeepsTheStepsOnALaterPageToo() {
        val filler = (1..30).joinToString("\n") { "A short piece of background writing about squid number $it and nothing more." }
        val text = "Fried Calamari\nIngredients\n1 pound squid\n2 cups flour\n1 teaspoon salt\n3 tablespoons butter\n$filler\nDirections\n5. Heat a large pan over medium heat and add the butter, then add the garlic and saute until golden.\n6. Drop half of the squid into the oil and turn occasionally so that they cook evenly on all sides.\n7. Add all of the fried squid to the hot pan and toss with the parsley."
        val doc = MarkupDocs.fromText(text)
        assertTrue("the text runs over more than one page", doc.pages.size >= 2)
        val kept = Markup.linesToText(Markup.assembleLines(Markup.resolve(doc, emptyList(), W)))
        assertTrue("ingredients on the first page are picked", kept.contains("1 pound squid"))
        assertTrue("steps on a later page are picked too: $kept", kept.contains("Drop half of the squid"))
        assertFalse("the background writing in between is not", kept.contains("background writing about squid number 15"))
    }
}
