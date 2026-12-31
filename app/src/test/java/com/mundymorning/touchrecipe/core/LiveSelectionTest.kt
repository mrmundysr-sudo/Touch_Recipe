package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.markup.LiveSelection
import com.mundymorning.touchrecipe.core.model.*
import org.junit.Assert.*
import org.junit.Test

class LiveSelectionTest {
    private val json = """{"url":"https://www.example.com/chili","title":"Smoky Chili","count":30,"lines":[
        {"cat":"title","text":"Smoky Weeknight Chili"},{"cat":"time","text":"Prep Time: 15 minutes Cook Time: 45 minutes"},
        {"cat":"ingredients","text":"2 tablespoons olive oil"},{"cat":"ingredients","text":"1 large onion, diced"},
        {"cat":"steps","text":"Heat the oil in a large pot over medium heat and cook the onion until soft."},{"cat":"bogus","text":"ignored"},{"cat":"notes","text":""}]}"""

    @Test fun whatThePageScriptReturnsIsRead() {
        val r = LiveSelection.parse(json)!!
        assertEquals("https://www.example.com/chili", r.url); assertEquals(5, r.lines.size); assertEquals(30, r.count)
        assertNull(LiveSelection.parse(null)); assertNull(LiveSelection.parse("null")); assertNull(LiveSelection.parse("not json"))
    }

    @Test fun theSelectedWordsBecomeADraftWithTheirSourceAndTimes() {
        val d = LiveSelection.toDraft(LiveSelection.parse(json)!!, null, 7L)!!
        assertEquals("Smoky Weeknight Chili", d.recipe.title); assertEquals(15, d.recipe.prepMinutes); assertEquals(45, d.recipe.cookMinutes)
        assertEquals(2, d.recipe.ingredients.count { !it.header }); assertEquals(1, d.recipe.directions.count { !it.header })
        assertEquals("https://www.example.com/chili", d.recipe.sourceUrl); assertEquals("example.com", d.recipe.sourceName)
        assertEquals(SourceKind.WEB, d.source.kind); assertEquals("https://www.example.com/chili", d.source.url)
        assertTrue(d.warnings.any { it.message.contains("words you picked") })
    }

    @Test fun theAutomaticChecksPicturesAreKeptOnlyWhenThePersonStayedOnThatSite() {
        val base = ImportDraft(Recipe(title = "Chili", sourceUrl = "https://example.com/chili"), ImportMethod.HTML, Confidence.LOW, imageCandidates = listOf("https://example.com/p.jpg"))
        assertEquals(listOf("https://example.com/p.jpg"), LiveSelection.toDraft(LiveSelection.parse(json)!!, base, 1L)!!.imageCandidates)
        val other = base.copy(recipe = base.recipe.copy(sourceUrl = "https://elsewhere.org/x"))
        assertTrue(LiveSelection.toDraft(LiveSelection.parse(json)!!, other, 1L)!!.imageCandidates.isEmpty())
    }

    /** Seen on a virtual phone: the card said "Cookbook:Chocolate Chip Cookies" and the note below it that nobody could tell what the recipe is called. */
    @Test fun thePagesTitleStandsInForOneThatWasNotPicked() {
        fun picked(title: String) = LiveSelection.toDraft(LiveSelection.parse("""{"url":"https://www.example.com/chili","title":"$title","count":3,"lines":[{"cat":"ingredients","text":"2 cups beans"}]}""")!!, null, 1L)!!
        picked("Smoky Chili").let { d -> assertEquals("Smoky Chili", d.recipe.title); assertTrue(d.warnings.none { it.field == "title" }); assertTrue("what is really missing is still said", d.warnings.any { it.field == "directions" }) }
        picked("").let { d -> assertEquals("", d.recipe.title); assertEquals(1, d.warnings.count { it.field == "title" }) }
    }

    @Test fun nothingSelectedMakesNoDraft() = assertNull(LiveSelection.toDraft(LiveSelection.parse("""{"url":"https://a.b/","title":"t","count":0,"lines":[]}""")!!, null, 1L))
}
