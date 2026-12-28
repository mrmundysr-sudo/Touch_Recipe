package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.*
import com.mundymorning.touchrecipe.shop.plannedMeals
import com.mundymorning.touchrecipe.shop.shopWeek
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.sampleRecipe
import com.mundymorning.touchrecipe.ui.testContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PlannerDataTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val monday = LocalDate.of(2026, 11, 2)
    private fun container() = testContainer(ctx)

    @Test fun aPlanFromTheOneRecipePerDayVersionBecomesDinners() = runBlocking {
        val name = "upgrade.db"
        ctx.deleteDatabase(name)
        // The database exactly as version 2 created it.
        val schema = org.json.JSONObject(java.io.File("schemas/com.mundymorning.touchrecipe.data.AppDatabase/2.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val t = tables.getJSONObject(i)
                val table = t.getString("tableName")
                db.execSQL(t.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = t.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO meal_plan (date, recipeId, servings) VALUES ('2026-11-02','r1',6), ('2026-11-03','r2',NULL)")
            db.version = 2
        }
        val db = androidx.room.Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).allowMainThreadQueries().build()
        val plan = Meals.ordered(db.meals().all().map { it.toModel() })
        assertEquals(listOf("r1", "r2"), plan.map { it.recipeId })
        assertEquals(listOf("DINNER", "DINNER"), plan.map { it.slot })
        assertEquals(6, plan[0].servings); assertNull(plan[1].servings)
        db.close()
    }

    @Test fun manyDishesKeepTheirOrderAndUndoRestoresThem() = runBlocking {
        val c = container()
        val r = c.repo.saveRecipe(sampleRecipe("r1"))
        c.repo.addMeal(monday, r, 4)
        c.repo.addMeals(listOf(MealEntry(monday.toString(), title = "Green salad"), MealEntry(monday.toString(), title = "Ice cream")))
        fun titles() = runBlocking { c.repo.mealsFor(monday, monday).map { Meals.titleOf(it, mapOf("r1" to r)) } }
        assertEquals(listOf("Spaghetti al Pomodoro", "Green salad", "Ice cream"), titles())
        c.repo.reorderMeal(c.repo.mealsFor(monday, monday).last(), -1)
        assertEquals(listOf("Spaghetti al Pomodoro", "Ice cream", "Green salad"), titles())
        val all = c.repo.mealsFor(monday, monday)
        c.repo.removeMeals(all); assertTrue(titles().isEmpty())
        c.repo.restoreMeals(all); assertEquals(3, titles().size)
        // deleting a recipe takes it off the plan, and undo puts it back
        val gone = c.repo.deleteRecipe("r1")!!
        assertEquals(2, titles().size)
        c.repo.restoreRecipe(gone); assertEquals(3, titles().size)
    }

    @Test fun cookingTicksTodaysDishOff() = runBlocking {
        val c = container()
        val r = c.repo.saveRecipe(sampleRecipe("r1"))
        c.repo.addMeal(monday, r, 4, MealSlot.LUNCH); c.repo.addMeal(monday, r, 4)
        c.repo.markCooked("r1", monday)
        assertEquals(1, c.repo.mealsFor(monday, monday).count { it.cooked })
    }

    @Test fun menusAndWeekCopiesLandOnTheSameWeekdays() = runBlocking {
        val c = container()
        val r = c.repo.saveRecipe(sampleRecipe("r1"))
        c.repo.addMeal(monday.plusDays(2), r, 4)
        c.repo.addMeals(listOf(MealEntry(monday.plusDays(6).toString(), slot = "BREAKFAST", title = "Pancakes")))
        assertTrue(c.repo.saveMenu("Usual", monday))
        assertTrue(c.repo.saveMenu("usual", monday))   // the same name again replaces it
        val menu = c.repo.menus().first().single()
        val next = monday.plusWeeks(1)
        assertEquals(2, c.repo.applyMenu(menu, next).size)
        assertEquals(listOf(next.plusDays(2).toString(), next.plusDays(6).toString()), c.repo.mealsFor(next, next.plusDays(6)).map { it.date })
        assertEquals(2, c.repo.copyWeek(next, monday.plusWeeks(3)).size)
        c.repo.deleteRecipe("r1")
        assertEquals("dishes of deleted recipes are left out", 1, c.repo.applyMenu(menu, monday.plusWeeks(5)).size)
    }

    @Test fun suggestionsFillOnlyEmptyMealsWithSuitableRecipes() {
        fun recipe(id: String, category: String) = sampleRecipe(id, id, categories = listOf(com.mundymorning.touchrecipe.core.categories.CategoryCatalog.idFor(category)))
        val recipes = listOf(recipe("stew", "Dinner"), recipe("pie", "Desserts"), recipe("oats", "Breakfast"), recipe("curry", "Main Dishes"))
        val days = Planner.days(monday).take(3)
        val existing = listOf(MealEntry(monday.toString(), "stew", id = "x"))
        val got = Meals.suggest(recipes, existing, days, setOf(MealSlot.BREAKFAST, MealSlot.DINNER), false, emptySet(), Random(1))
        assertFalse(got.any { it.date == monday && it.slot == MealSlot.DINNER })
        assertTrue(got.filter { it.slot == MealSlot.BREAKFAST }.all { it.recipe.id == "oats" })
        assertTrue(got.filter { it.slot == MealSlot.DINNER }.none { it.recipe.id in setOf("pie", "oats") })
        assertEquals("the recipe not yet planned comes first", "curry", got.first { it.slot == MealSlot.DINNER }.recipe.id)
    }

    @Test fun shoppingFollowsThePlanIncludingRepeatsAndSkipsLeftovers() = runBlocking {
        val c = container()
        val r = c.repo.saveRecipe(sampleRecipe("r1"))
        val lunch = c.repo.addMeal(monday, r, 4, MealSlot.LUNCH)
        c.repo.addMeal(monday, r, 4); c.repo.addMeal(monday, r, 4)
        c.repo.addMeals(listOf(lunch.copy(date = monday.plusDays(1).toString(), leftover = true)))
        assertEquals(3, c.plannedMeals(monday).size)
        c.shopWeek(monday)
        fun oil() = c.shoppingList().live().singleOrNull { it.label.contains("oil", true) }?.portions?.size ?: 0
        assertEquals(3, oil())
        c.shopWeek(monday); assertEquals("shopping twice doesn't double anything", 3, oil())
        c.repo.removeMeals(c.repo.mealsFor(monday, monday).drop(1)); c.shopWeek(monday); assertEquals(1, oil())
        c.shopWeek(monday, emptySet()); assertEquals(0, oil())
        // a day left out stays out when the list is brought up to date
        c.repo.addMeal(monday.plusDays(2), r, 4); c.shopWeek(monday); assertEquals("only the newly planned day", 1, oil())
        c.shopWeek(monday, setOf(monday, monday.plusDays(2))); assertEquals(2, oil())
    }

    @Test fun backupKeepsDishesNotesAndMenusAndReadsOldPlans() = runBlocking {
        val c = container()
        val r = c.repo.saveRecipe(sampleRecipe("r1"))
        c.repo.addMeal(monday, r, 4, MealSlot.BREAKFAST); c.repo.addMeals(listOf(MealEntry(monday.toString(), title = "Garlic bread")))
        c.repo.setNote(monday, "Guests"); c.repo.saveMenu("Usual", monday)
        val out = java.io.File(ctx.cacheDir, "plan.zip"); val uri = android.net.Uri.fromFile(out)
        org.robolectric.Shadows.shadowOf(ctx.contentResolver).registerOutputStream(uri, out.outputStream())
        c.backup.export(uri)
        val bytes = out.readBytes()
        val other = testContainer(ctx)
        fun from(b: ByteArray) = android.net.Uri.parse("content://t/${b.size}").also { org.robolectric.Shadows.shadowOf(ctx.contentResolver).registerInputStreamSupplier(it) { b.inputStream() } }
        other.backup.restore(from(bytes), RestoreMode.REPLACE)
        assertEquals(2, other.repo.mealsFor(monday, monday).size)
        assertEquals("Guests", other.repo.notes(monday, monday).first().single().text)
        assertEquals("Usual", other.repo.menus().first().single().name)
        // a version 1.3 backup: one recipe per day and no ids. Merging it twice adds it once.
        val old = """{"format":"touch-recipe-backup","version":1,"exportedAt":1,"recipes":[],"mealPlan":[{"date":"2026-11-05","recipeId":"r1","servings":2}]}""".toByteArray()
        other.backup.restore(from(old), RestoreMode.MERGE); other.backup.restore(from(old), RestoreMode.MERGE)
        val added = other.repo.mealsFor(monday.plusDays(3), monday.plusDays(3)).single()
        assertEquals("DINNER", added.slot)
    }
}
