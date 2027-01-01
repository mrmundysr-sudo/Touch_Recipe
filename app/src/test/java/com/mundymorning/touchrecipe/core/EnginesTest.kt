package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.categories.*
import com.mundymorning.touchrecipe.core.grocery.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.search.*
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.core.timer.CookTimer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class EnginesTest {
    private fun recipe(id: String, servings: Int?, vararg lines: String) =
        Recipe(id = id, title = "R$id", servings = servings, ingredients = lines.map { Ingredient(text = it) })

    @Test fun categoryRules() {
        val seed = CategoryCatalog.seed()
        assertEquals(CategoryCatalog.starter.size, seed.count { it.enabled })
        assertTrue(CategoryRules.validateNew("  ", seed) is CategoryResult.Rejected)
        assertTrue(CategoryRules.validateNew("dinner", seed) is CategoryResult.Rejected)
        assertEquals(CategoryResult.Ok("Grandma's  Pies".replace("  ", " ")), CategoryRules.validateNew("  Grandma's   Pies ", seed))
        var cats = seed
        repeat(MAX_CUSTOM_CATEGORIES) { i ->
            val r = CategoryRules.validateNew("Custom $i", cats)
            assertTrue(r is CategoryResult.Ok)
            cats = cats + Category("c_$i", (r as CategoryResult.Ok).name, "Custom", false, true, 1000 + i)
        }
        val over = CategoryRules.validateNew("One too many", cats)
        assertTrue(over is CategoryResult.Rejected && over.reason.contains("50"))
        assertTrue(CategoryRules.validateNew("custom 3", cats) is CategoryResult.Rejected)
        assertTrue(CategoryRules.validateRename("c_1", "Custom 2", cats) is CategoryResult.Rejected)
        assertTrue(CategoryRules.validateRename("c_1", "Custom 1", cats) is CategoryResult.Ok)
    }

    /** Many people tap twice. The second tap used to pause what the first one had just started, and the cook waited for a bell that never rang. */
    @Test fun theSecondOfTwoQuickTapsDoesNotPauseTheTimerThatHasJustStarted() {
        val on = CookTimer().withDuration(60).pressed(1_000)
        assertTrue(on.running); listOf(1_000L, 1_120L, 1_599L).forEach { assertEquals(on, on.pressed(it)) }
        val held = on.pressed(1_600); assertFalse(held.running); assertEquals(59_400, held.remaining(900_000))
        val again = held.pressed(50_000); assertEquals("going on is a start, too", again, again.pressed(50_200)); assertFalse(again.pressed(51_000).running)
        val more = on.plus(60_000, 31_000); assertEquals(90_000, more.remaining(31_000)); assertFalse("a minute more is not a start", more.pressed(31_100).running); assertEquals(89_900, more.pressed(31_100).remaining(0))
        assertEquals("one that rang starts again from the beginning", 60_000, on.pressed(70_000).pressed(80_000).remaining(80_000))
    }

    @Test fun timerSurvivesPauseAndRestart() {
        var t = CookTimer().withDuration(60)
        assertTrue(t.configured && !t.running)
        t = t.start(1_000)
        assertEquals(30_000, t.remaining(31_000))
        t = t.pause(31_000)
        assertEquals(30_000, t.remaining(500_000)) // paused time does not elapse
        t = t.start(500_000)
        assertEquals(10_000, t.remaining(520_000))
        assertTrue(t.finished(560_001))
        assertEquals(0, t.remaining(900_000))
        t = t.reset()
        assertEquals(60_000, t.remaining(0)); assertFalse(t.running)
        assertEquals("01:05", CookTimer.format(65_000)); assertEquals("1:01:05", CookTimer.format(3_665_000))
        assertFalse(CookTimer().withDuration(null).configured)
        assertFalse(CookTimer().start(0).running) // no timer: start is a no-op
    }

    @Test fun planner() {
        val ws = Planner.weekStart(LocalDate.of(2026, 10, 30))
        assertEquals(LocalDate.of(2026, 10, 26), ws)
        assertEquals(7, Planner.days(ws).size)
        assertEquals(LocalDate.of(2026, 11, 1), Planner.days(ws).last())
        assertEquals(LocalDate.of(2026, 10, 25), Planner.weekStart(LocalDate.of(2026, 10, 30), java.time.DayOfWeek.SUNDAY))
    }

    @Test fun backupRoundTripAndValidation() {
        val file = BackupFile(exportedAt = 5, recipes = listOf(Recipe(id = "a", title = "T", ingredients = listOf(Ingredient(text = "1 egg")), directions = listOf(Direction(text = "Go", timerSeconds = 30)))),
            categories = CategoryCatalog.seed().take(2), mealPlan = listOf(MealEntry("2026-10-30", "a", 4)),
            groceryItems = listOf(GroceryItem(weekStart = "2026-10-26", name = "Egg", aisle = "dairy")), preferences = mapOf("theme" to "dark"))
        val back = BackupCodec.decode(BackupCodec.encode(file))
        assertEquals(file, back)
        assertThrows(BackupException::class.java) { BackupCodec.decode("not json") }
        for (other in listOf("[1, 2]", "{}", """{"recipes":[{"title":"Not ours"}]}""")) assertThrows(other, BackupException::class.java) { BackupCodec.decode(other) }
        assertThrows(BackupException::class.java) { BackupCodec.decode("""{"format":"other","version":1,"exportedAt":1}""") }
        assertThrows(BackupException::class.java) { BackupCodec.decode("""{"format":"touch-recipe-backup","version":99,"exportedAt":1}""") }
    }

    /** Another version of the app, or a hand, may have written a value this one can't read. The other recipes, and the rest of the same recipe, must still arrive. The iPhone app reads the same file in tests/safekeeping.test.mjs. */
    /** tests/fixtures/search.json is read by both apps (the iPhone app in tests/engine.test.mjs). */
    @Test fun aSearchDoesNotCareAboutAccentsApostrophesOrOneAndMany() {
        val all = kotlinx.serialization.json.Json.parseToJsonElement(shared("search.json").readBytes().toString(Charsets.UTF_8)) as kotlinx.serialization.json.JsonArray
        fun kotlinx.serialization.json.JsonElement.at(k: String) = ((this as kotlinx.serialization.json.JsonObject)[k] as kotlinx.serialization.json.JsonPrimitive).content
        assertTrue(all.size > 25); assertEquals(emptyList<kotlinx.serialization.json.JsonElement>(), all.filter { SearchWords.allIn(SearchWords.plain(it.at("text")), SearchWords.of(it.at("query"))) != it.at("finds").toBoolean() })
        val r = listOf(Recipe(id = "a", title = "Grandma’s Crème Brûlée", categoryIds = listOf("c")), Recipe(id = "b", title = "Toast")); val cats = listOf(Category("c", "Puddings & Sweets", "Meals", true, true, 0))
        for (q in listOf("grandmas creme", "Grandma's", "pudding brulee", "sweets & puddings", "")) assertEquals(q, if (q.isEmpty()) 2 else 1, RecipeSearch.filter(r, cats, q, null, false, Sort.TITLE).size)
    }

    /** Files both apps are tested with; as resources, so that these tests also run on a phone. */
    private fun shared(name: String) = javaClass.classLoader!!.getResourceAsStream(name)!!

    @Test fun oneUnreadableThingDoesNotCostTheRest() {
        val f = BackupCodec.decode(shared("backup/odd.json").readBytes().toString(Charsets.UTF_8))
        assertEquals(listOf("Whole", "", "Part", "Numbers as words"), f.recipes.map { it.title }); val b = f.recipes[2]
        assertEquals("a line keeps its words when only its tick is odd", listOf("flour", "sugar"), b.ingredients.map { it.text }); assertFalse(b.ingredients[0].checked)
        assertEquals("Mum's", b.notes); assertEquals("Stir", b.directions.single().text); assertNull(b.directions.single().timerSeconds); assertNull(b.servings)
        assertEquals("Grandma Rose", b.family!!.from); assertEquals("", b.family!!.story); assertEquals("rose.jpg", b.family!!.photos.single().file); assertEquals("Ben ate nine", b.family!!.memories.single().text)
        assertEquals(6, f.recipes[3].servings); assertEquals(1_700_000_000_000, f.recipes[3].createdAt)
        assertEquals("2026-12-24", f.mealPlan.single().date); assertEquals(mapOf("theme" to "DARK"), f.preferences); assertNull(f.contents); assertEquals(listOf("a", "b"), f.cookbooks.single().chapters.single().recipeIds)
        val u = f.unfinished.single(); assertEquals("Half done", u.recipe.title); assertEquals(5L, u.createdAt); assertTrue(u.findings.isEmpty())
        assertEquals("three recipes left out and one in part, the categories, one meal, one unfinished recipe and one cookbook in part", 8, f.unread)
        assertEquals(0, BackupCodec.decode(BackupCodec.encode(f)).unread)
    }

    /** Written by the iPhone app's own code (tests/safekeeping.test.mjs). It has to be read strictly, with nothing left out. */
    @Test fun aBackupFromAnIphone() {
        val f = shared("backup/iphone.json").use(BackupCodec::read)
        assertEquals(setOf("Molasses Cookies", "Tomato Soup"), f.recipes.map { it.title }.toSet()); val rose = f.recipes.first { it.id == "rose" }; assertEquals(5, rose.rating); assertTrue(rose.favorite)
        assertEquals("Ben ate nine.", rose.family!!.memories.single().text); assertEquals("step.jpg", rose.directions.single().image); assertEquals("rose", f.recipes.first { it.id == "soup" }.variationOf)
        assertEquals("The Rose Table", f.cookbooks.single().title); assertEquals("Church at five", f.dayNotes.single().text); assertEquals(12, f.mealPlan.single().servings); assertEquals(SourceKind.IMAGE, f.originals.single().source.kind)
        assertEquals(setOf("Half a card", "Tomato Soup"), f.unfinished.map { it.recipe.title }.toSet()); assertEquals("being written", f.unfinished.first { it.id == "open-soup" }.recipe.notes); assertEquals(5, f.contents!!.photos)
    }
}
