package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.categories.*
import com.mundymorning.touchrecipe.core.grocery.*
import com.mundymorning.touchrecipe.core.model.*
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

    /** Another version of the app, or a hand, may have written a value this one can't read. The other recipes, and the rest of the same recipe, must still arrive. */
    @Test fun oneUnreadableThingDoesNotCostTheRest() {
        val f = BackupCodec.decode("""{"format":"touch-recipe-backup","version":1,"exportedAt":"long ago","recipes":[
            {"id":"a","title":"Whole","ingredients":[{"text":"1 egg"}]}, 7, null, {"id":"n"},
            {"id":"b","title":"Part","servings":"many","notes":"Mum's","ingredients":[{"text":"flour"},{"text":["what"]},"milk",{"text":"sugar"}],"directions":[{"text":"Stir"}]}],
            "categories":"none","mealPlan":[{"date":"2026-12-24","recipeId":"a"},{"recipeId":"a"}],"preferences":{"theme":"DARK","odd":{"x":1}},"contents":7,
            "unfinished":[{"id":"u","recipe":{"title":"Half done","rating":[]},"findings":[{"field":"title","message":"Check it"}],"createdAt":5}],"later":{"any":"thing"}}""")
        assertEquals(listOf("Whole", "", "Part"), f.recipes.map { it.title }); val b = f.recipes.last()
        assertEquals(listOf("flour", "sugar"), b.ingredients.map { it.text }); assertEquals("Mum's", b.notes); assertEquals("Stir", b.directions.single().text); assertNull(b.servings)
        assertEquals("2026-12-24", f.mealPlan.single().date); assertEquals(mapOf("theme" to "DARK"), f.preferences); assertNull(f.contents)
        val u = f.unfinished.single(); assertEquals("Half done", u.recipe.title); assertEquals(5L, u.createdAt); assertTrue(u.findings.isEmpty())
        assertEquals("two recipes left out, one in part, the categories, one meal, and one unfinished recipe with its fields", 7, f.unread)
        assertEquals(0, BackupCodec.decode(BackupCodec.encode(f)).unread)
    }
}
