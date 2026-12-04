package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.markup.*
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
