package com.mundymorning.touchrecipe.shop

import androidx.compose.ui.test.*
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.data.ThemeMode
import com.mundymorning.touchrecipe.ui.nothingTorn
import com.mundymorning.touchrecipe.ui.torn
import com.mundymorning.touchrecipe.ui.waitTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the shopping list in the states and sizes that matter, for looking at; build/screens has them. */
abstract class ShopTours(private val tag: String) : ShopBase() {
    private val torn = mutableListOf<String>()
    protected fun picture(name: String) { shot("${tag}_$name"); torn += rule.torn("${tag}_$name") }
    @After fun wordsAreWhole() = nothingTorn(torn)

    /** The owner's own list from the painted page, with the recipes behind part of it. */
    protected fun week() {
        val c = app.container; val day = c.selectedWeek.value
        runBlocking {
            c.repo.saveRecipe(Recipe(id = "tacos", title = "Fish Tacos", servings = 4, ingredients = listOf(Ingredient("a", "2 lb tilapia fillets"), Ingredient("b", "2 avocados"), Ingredient("c", "1 bunch cilantro"), Ingredient("d", "12 corn tortillas"))))
            c.repo.saveRecipe(Recipe(id = "soup", title = "Tomato Basil Soup", servings = 4, ingredients = listOf(Ingredient("a", "2 lb Roma tomatoes"), Ingredient("b", "1 cup fresh basil"), Ingredient("c", "4 cloves garlic"), Ingredient("d", "2 cups heavy cream"))))
            c.repo.addMeal(day.plusDays(1), c.repo.getRecipe("tacos")!!, 4); c.repo.addMeal(day.plusDays(3), c.repo.getRecipe("soup")!!, 4)
            c.shopWeek(day)
        }
        core.add(Parse.quick("6 bananas, romaine lettuce, 2 lbs ground beef, 1.5 lbs chicken breast, a dozen eggs, milk, parmesan cheese, olive oil, 3 lbs pasta, sourdough loaf, dish soap, 1 gallon apple cider, frozen peas, butter, coffee, 2 tbsp Worcestershire sauce"))
        core.staple(setOf("milk", "egg", "coffee")); listOf("romaine lettuce", "dish soap", "butter").forEachIndexed { i, k -> core.strike(k, 1000L + i) }
    }
    protected fun down(name: String) { for (i in 1..3) { rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 300, 600) }; settle(400); picture("${name}_$i") } }

    @Test fun light() { week(); open(); settle(300); picture("light"); down("light") }
    @Test fun emptyAndDone() {
        open(); settle(300); picture("empty")
        core.add(Parse.quick("milk, eggs, bread")); core.strikeAll(core.state.lines.keys, System.currentTimeMillis()); rule.activityRule.scenario!!.recreate(); rule.activityRule.scenario!!.onActivity { rule.activityRule.activity = it }; settle(300); picture("done")
    }
    @Test fun pickingTypingAndSheets() {
        week(); open(); settle(300); hold("milk"); hold("egg"); picture("picked"); tap("shop-unpick")
        to("shop-row:banana"); tap("shop-check:banana"); picture("ticked"); settle(2500)
        rule.onNodeWithTag("shop-entry").performTextInput("mil"); settle(); picture("typing"); rule.onNodeWithTag("shop-entry").performTextClearance()
        to("shop-row:milk"); tap("shop-row:milk"); picture("sheet_item"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-more"); picture("sheet_menu"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-tool:Paste list"); picture("form"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        to("shop-clear"); tap("shop-clear"); picture("confirm"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        hold("milk"); rule.onNodeWithTag("pick:AISLE").performScrollTo(); tap("pick:AISLE"); picture("sheet_aisles"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-unpick"); tap("shop-more"); choose("Order of the aisles"); rule.waitTag("aisle-order"); picture("order")
    }
    @Test fun moneyAndStores() {
        week(); val planner = PlannerSession.open(app); planner.saveStore(ShopStore("s1", "Corner Market", "12 Main Street", "555 0100", "https://example.com"))
        core.assign("milk", "s1", null); core.assign("egg", "s1", null)
        planner.saveManualOffer("banana", PlanOffer("Bananas", cents = 180, basis = PriceBasis.LINE)); app.getSharedPreferences("shopping", 0).edit().putLong("budget_cents", 12000).commit()
        open(); settle(300); picture("money"); for (i in 1..2) { rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 200, 500) }; settle(400) }; to("store:s1"); picture("store")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-xxhdpi")
class ShopShotsTest : ShopTours("shop") {
    @After fun plain() = app.container.prefs.setTheme(ThemeMode.SYSTEM)

    @Test @Config(qualifiers = "w384dp-h832dp-night-xxhdpi") fun dark() { week(); open(); settle(300); picture("dark"); down("dark") }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun small() { week(); open(); settle(300); picture("small"); rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 100, 500) }; settle(300); picture("small_2") }
    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi") fun tablet() { week(); open(); settle(300); picture("tablet") }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun wide() { week(); open(); settle(300); picture("wide") }
    @Test fun otherColours() { week(); for (t in listOf(ThemeMode.GARDEN, ThemeMode.HARVEST, ThemeMode.BERRY)) { app.container.prefs.setTheme(t); open(); settle(300); rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(centerY + 500, centerY, 500) }; settle(300); picture(t.name.lowercase()); rule.activityRule.scenario!!.close() } }
}

/** The same pages in the largest letters Android has. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
class ShopInLargeLettersTest : ShopTours("shop_large")
