package com.mundymorning.touchrecipe.shop

import androidx.compose.ui.test.*
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.data.ThemeMode
import com.mundymorning.touchrecipe.ui.TestClock
import com.mundymorning.touchrecipe.ui.waitTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the shopping list in the states and sizes that matter, for looking at; build/screens has them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-xxhdpi")
class ShopShotsTest : ShopBase() {
    @After fun plain() = app.container.prefs.setTheme(ThemeMode.SYSTEM)

    /** The owner's own list from the painted page, with the recipes behind part of it. */
    private fun week() {
        val c = app.container; val day = c.selectedWeek.value
        runBlocking {
            c.repo.saveRecipe(Recipe(id = "tacos", title = "Fish Tacos", servings = 4, ingredients = listOf(Ingredient("a", "2 lb tilapia fillets"), Ingredient("b", "2 avocados"), Ingredient("c", "1 bunch cilantro"), Ingredient("d", "12 corn tortillas"))))
            c.repo.saveRecipe(Recipe(id = "soup", title = "Tomato Basil Soup", servings = 4, ingredients = listOf(Ingredient("a", "2 lb Roma tomatoes"), Ingredient("b", "1 cup fresh basil"), Ingredient("c", "4 cloves garlic"), Ingredient("d", "2 cups heavy cream"))))
            c.repo.addMeal(day.plusDays(1), c.repo.getRecipe("tacos")!!, 4); c.repo.addMeal(day.plusDays(3), c.repo.getRecipe("soup")!!, 4)
            c.shopWeek(day)
        }
        core.add(Parse.quick("6 bananas, romaine lettuce, 2 lbs ground beef, 1.5 lbs chicken breast, a dozen eggs, milk, parmesan cheese, olive oil, 3 lbs pasta, sourdough loaf, dish soap, 1 gallon apple cider, frozen peas, butter, coffee"))
        core.staple(setOf("milk", "egg", "coffee")); listOf("romaine lettuce", "dish soap", "butter").forEachIndexed { i, k -> core.strike(k, 1000L + i) }
    }
    private fun down(name: String) { for (i in 1..3) { rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 300, 600) }; settle(400); shot("${name}_$i") } }

    @Test fun light() { week(); open(); settle(300); shot("shop_light"); down("shop_light") }
    @Test @Config(qualifiers = "w384dp-h832dp-night-xxhdpi") fun dark() { week(); open(); settle(300); shot("shop_dark"); down("shop_dark") }
    @Test fun emptyAndDone() {
        open(); settle(300); shot("shop_empty")
        core.add(Parse.quick("milk, eggs, bread")); core.strikeAll(core.state.lines.keys, System.currentTimeMillis()); rule.activityRule.scenario!!.recreate(); rule.activityRule.scenario!!.onActivity { rule.activityRule.activity = it }; settle(300); shot("shop_done")
    }
    @Test fun pickingTypingAndSheets() {
        week(); open(); settle(300); hold("milk"); hold("egg"); shot("shop_picked"); tap("shop-unpick")
        to("shop-row:banana"); tap("shop-check:banana"); shot("shop_ticked"); settle(2500)
        rule.onNodeWithTag("shop-entry").performTextInput("mil"); settle(); shot("shop_typing"); rule.onNodeWithTag("shop-entry").performTextClearance()
        to("shop-row:milk"); tap("shop-row:milk"); shot("shop_sheet_item"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-more"); shot("shop_sheet_menu"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-tool:Paste list"); shot("shop_form"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        to("shop-clear"); tap("shop-clear"); shot("shop_confirm"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        hold("milk"); rule.onNodeWithTag("pick:AISLE").performScrollTo(); tap("pick:AISLE"); shot("shop_sheet_aisles"); org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); settle()
        tap("shop-unpick"); tap("shop-more"); choose("Order of the aisles"); rule.waitTag("aisle-order"); shot("shop_order")
    }
    @Test fun moneyAndStores() {
        week(); val planner = PlannerSession.open(app); planner.saveStore(ShopStore("s1", "Corner Market", "12 Main Street", "555 0100", "https://example.com"))
        core.assign("milk", "s1", null); core.assign("egg", "s1", null)
        planner.saveManualOffer("banana", PlanOffer("Bananas", cents = 180, basis = PriceBasis.LINE)); app.getSharedPreferences("shopping", 0).edit().putLong("budget_cents", 12000).commit()
        open(); settle(300); shot("shop_money"); for (i in 1..2) { rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 200, 500) }; settle(400) }; to("store:s1"); shot("shop_store")
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun small() { week(); open(); settle(300); shot("shop_small"); rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 100, 500) }; settle(300); shot("shop_small_2") }
    @Test @Config(qualifiers = "w384dp-h832dp-xxhdpi", fontScale = 2f) fun hugeText() { week(); open(); settle(300); shot("shop_huge"); rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(bottom - 40, top + 300, 500) }; settle(300); shot("shop_huge_2") }
    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi") fun tablet() { week(); open(); settle(300); shot("shop_tablet") }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun wide() { week(); open(); settle(300); shot("shop_wide") }
    @Test fun otherColours() { week(); for (t in listOf(ThemeMode.GARDEN, ThemeMode.HARVEST, ThemeMode.BERRY)) { app.container.prefs.setTheme(t); open(); settle(300); rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(centerY + 500, centerY, 500) }; settle(300); shot("shop_${t.name.lowercase()}"); rule.activityRule.scenario!!.close() } }
}
