package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.core.model.GroceryItem
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecipeShoppingTest {
    private val week = LocalDate.of(2026, 12, 28)
    private fun recipe(id: String, title: String, vararg lines: String, servings: Int = 4) =
        Recipe(id = id, title = title, servings = servings, ingredients = lines.mapIndexed { i, t -> Ingredient("$id$i", t) })
    private val soup = recipe("s", "Soup", "2 cups chicken broth", "1 (14 oz) can diced tomatoes", "3 cloves garlic, minced", "salt to taste", "1 cup water", "500 ml milk", "1 kg potatoes")
    private fun GroceryCore.row(name: String) = live().single { it.label.lowercase().startsWith(name) }
    private fun GroceryCore.amount(name: String) = row(name).quantities().display()

    @Test fun amountsUnitsAndAislesComeAcross() {
        val c = GroceryCore()
        val r = RecipeShopping.add(c, soup, null)
        assertEquals("water is not shopped for", 6, r.added)
        assertEquals("2 cup", c.amount("chicken broth")); assertEquals("Pantry", c.row("chicken broth").aisle)
        assertTrue(c.row("diced tomatoes").label, c.row("diced tomatoes").label.contains("14 oz can"))
        assertEquals("3 each", c.amount("garlic")); assertEquals("Produce", c.row("garlic").aisle)
        assertEquals("500 ml", c.amount("milk")); assertEquals("1 kg", c.amount("potatoes"))
        assertEquals("For recipes shown on rows", "Soup", c.row("salt").portions.single().mealOrigin!!.recipeName)
    }

    @Test fun addingTwiceDoesNotDoubleAndServingsReplaceTheAmount() {
        val c = GroceryCore()
        RecipeShopping.add(c, soup, null)
        assertEquals(0, RecipeShopping.add(c, soup, null).added)
        assertEquals("2 cup", c.amount("chicken broth"))
        RecipeShopping.add(c, soup, 8)
        assertEquals("4 cup", c.amount("chicken broth"))
        assertTrue(c.undo()); assertEquals("2 cup", c.amount("chicken broth"))
    }

    @Test fun manualAndRecipeAmountsMerge() {
        val c = GroceryCore()
        c.add(Parse.quick("1 cup chicken broth, salt"))
        RecipeShopping.add(c, soup, null)
        assertEquals("3 cup", c.amount("chicken broth"))
        assertEquals(1, c.live().count { it.label.equals("salt", true) })
    }

    @Test fun boughtItemsStayBoughtAndCanBeAddedAgainAfterTheTrip() {
        val c = GroceryCore()
        RecipeShopping.add(c, soup, null)
        c.strike(c.row("garlic").key, 5)
        val again = RecipeShopping.add(c, soup, null)
        assertEquals(1, again.alreadyBought); assertTrue(c.row("garlic").checked)
        c.startNextTrip()
        assertEquals(1, RecipeShopping.add(c, soup, null).added)
        assertEquals("3 each", c.amount("garlic")); assertFalse(c.row("garlic").checked)
        assertEquals("one row, not a duplicate", 1, c.state.lines.values.count { it.label.startsWith("garlic", true) })
    }

    @Test fun garlicTypedByHandJoinsTheGarlicOfARecipe() {
        val dish = recipe("d", "Dish", "3 cloves garlic, minced", "1 stick unsalted butter")
        for (typedFirst in listOf(true, false)) {
            val c = GroceryCore()
            val type = { c.add(listOf(Parse.item("2 cloves garlic")!!, Parse.item("2 sticks of unsalted butter")!!)); Unit }; val cook = { RecipeShopping.add(c, dish, null); Unit }
            if (typedFirst) { type(); cook() } else { cook(); type() }
            assertEquals(setOf("garlic: 5 cloves", "unsalted butter: 3 sticks"), c.live().map { l -> ShopPages.say(l.label, l.portions.first().original, l.quantities().groups).let { it.name + ": " + it.amount } }.toSet())
        }
        assertEquals(listOf("head and shoulders shampoo", "stick blenders", "bunches", "clove", "lettuce · head"),
            listOf("1 head and shoulders shampoo", "2 stick blenders", "3 bunches", "1 clove", "2 heads lettuce").map { Parse.item(it)!!.raw })
    }

    @Test fun theWeekFollowsTheMealPlan() {
        val c = GroceryCore()
        val stew = recipe("t", "Stew", "2 cloves garlic", "1 lb beef")
        RecipeShopping.add(c, soup, null)   // added by hand first; planning it must not double it
        RecipeShopping.syncWeek(c, week, listOf(ShopMeal(week, soup, null), ShopMeal(week.plusDays(1), stew, null)))
        assertEquals("5 each", c.amount("garlic")); assertEquals("2 cup", c.amount("chicken broth"))
        assertEquals("adding a planned recipe by hand is already covered", 0, RecipeShopping.add(c, stew, null).added)
        val removed = RecipeShopping.syncWeek(c, week, listOf(ShopMeal(week.plusDays(1), stew, 8)))
        assertTrue(removed.removed > 0)
        assertEquals("4 each", c.amount("garlic")); assertEquals("2 lb", c.amount("beef"))
        assertTrue(c.live().none { it.label.startsWith("chicken", true) })
    }

    @Test fun planningTheSameRecipeTwiceCountsBothMeals() {
        val c = GroceryCore()
        RecipeShopping.syncWeek(c, week, listOf(ShopMeal(week, soup, null), ShopMeal(week.plusDays(3), soup, null)))
        assertEquals("4 cup", c.amount("chicken broth"))
    }

    @Test fun earlierWeeklyListsCarryOver() {
        val c = GroceryCore()
        val n = RecipeShopping.importLegacy(c, listOf(
            GroceryItem(weekStart = "2026-12-21", name = "Flour", quantityText = "2 cups", aisle = "pantry"),
            GroceryItem(weekStart = "2026-12-28", name = "Eggs", quantityText = "12", aisle = "dairy"),
            GroceryItem(weekStart = "2026-12-28", name = "Bought already", aisle = "pantry", checked = true)))
        assertEquals(2, n); assertEquals("2 cup", c.amount("flour")); assertEquals("12 each", c.amount("eggs"))
        assertEquals(0, RecipeShopping.importLegacy(c, listOf(GroceryItem(weekStart = "x", name = "Flour", aisle = "pantry"))))
    }

    @Test fun amountFreeLinesSurviveSaving() {
        val origin = RecipeShopping.contributions(soup, null, null, RecipeShopping.DIRECT, "s", "Recipe").first { it.input.raw == "salt" }.origin
        assertTrue(origin.unmeasured)
        assertEquals(origin, MealImport.readOrigin(MealImport.originJson(origin)))
    }
}
