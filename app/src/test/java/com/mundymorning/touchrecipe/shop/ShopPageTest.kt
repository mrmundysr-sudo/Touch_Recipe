package com.mundymorning.touchrecipe.shop

import android.app.AlertDialog
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.data.TextSize
import com.mundymorning.touchrecipe.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

/** Opens the real shopping list when a test asks for it, after the test has put something on it. */
class ShopDoor : ExternalResource() {
    var scenario: ActivityScenario<ShoppingActivity>? = null
    lateinit var activity: ComponentActivity
    fun open() { scenario = ActivityScenario.launch(ShoppingActivity::class.java); scenario!!.onActivity { activity = it } }
    override fun after() { scenario?.close() }
}

abstract class ShopBase {
    @get:Rule val rule = AndroidComposeTestRule<ShopDoor, ComponentActivity>(ShopDoor()) { it.activity }
    protected val app get() = RuntimeEnvironment.getApplication() as TouchRecipeApplication
    protected val core get() = GrocerySession.open(app)

    @Before fun fresh() { GrocerySession.close(); PlannerSession.reset(); app.getSharedPreferences("shopping", 0).edit().clear().commit() }

    protected fun fill() {
        core.add(Parse.quick("6 bananas, 2 avocados, spinach, sourdough bread, 2 lbs chicken thighs, milk, a dozen eggs, butter, pasta, olive oil, paper towels, coffee"))
        core.staple(setOf("milk", "egg", "coffee")); core.strike("butter", System.currentTimeMillis())
    }
    protected fun open() { rule.activityRule.open(); rule.waitTag("shop-list"); settle() }
    protected fun settle(ms: Long = 0) { ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS); rule.waitForIdle() }
    protected fun to(tag: String) { rule.onNodeWithTag("shop-list").performScrollToNode(hasTestTag(tag)); rule.waitForIdle() }
    protected fun tap(tag: String) { rule.onNodeWithTag(tag).performClick(); settle() }
    protected fun hold(key: String) { to("shop-row:$key"); rule.onNodeWithTag("shop-row:$key").performTouchInput { longClick() }; settle() }
    protected fun has(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    protected fun line(key: String) = core.state.lines.getValue(key)
    protected fun views(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(views(v.getChildAt(i))) }
    protected fun sheet(): View = ShadowDialog.getLatestDialog().window!!.decorView
    protected fun choose(text: String) { var v: View? = views(sheet()).filterIsInstance<TextView>().first { it.text.toString() == text }; while (v != null && !v.hasOnClickListeners()) v = v.parent as? View; v!!.performClick(); settle() }
    protected fun shot(name: String) = rule.shot(name)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-xxhdpi")
class ShopPageTest : ShopBase() {
    /** A window that has just opened counts as one with an open keyboard until Android has told it more: the page began without its painting and its tools, and then jumped. */
    @Test fun thePageIsWholeFromItsFirstMoment() {
        fill(); rule.mainClock.autoAdvance = false; rule.activityRule.open()   // the clock stands still, so this is what the window begins with
        assertTrue("its name", has("shop-title")); assertTrue("its tools", has("shop-tool:Scan")); assertTrue("the place to write", has("shop-entry"))
        rule.mainClock.autoAdvance = true; settle(); assertTrue(has("shop-title") && has("shop-tool:Scan"))
    }

    @Test fun whatIsTypedGoesOnTheListAndCanBeTakenBack() {
        fill(); open()
        rule.onNodeWithTag("shop-entry").performTextInput("tortillas, salsa"); tap("shop-add-now")
        assertTrue(core.live().map { it.key }.containsAll(listOf("tortilla", "salsa")))
        assertEquals("the field is empty for the next one", "", rule.onNodeWithTag("shop-entry").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
        rule.onNodeWithContentDescription("Undo Add / merge").performClick(); settle()
        assertTrue(core.live().none { it.key == "salsa" })
    }

    @Test fun whatIsTickedWaitsAMomentAndThenGoesIntoTheCart() {
        fill(); open()
        fun above(a: String, b: String) = rule.onNodeWithTag(a).fetchSemanticsNode().positionInRoot.y < rule.onNodeWithTag(b).fetchSemanticsNode().positionInRoot.y
        rule.onNodeWithTag("shop-list").performTouchInput { swipeUp(centerY + 200, centerY) }; settle()
        to("shop-row:banana"); tap("shop-check:banana")
        assertTrue("saved at once", line("banana").checked)
        rule.onNodeWithTag("shop-check:banana").assertIsOn()
        assertTrue("still in its place under Produce", above("shop-row:avocado", "shop-row:banana") && above("shop-row:banana", "shop-row:spinach"))
        settle(3000)
        assertTrue("then it leaves the aisle", rule.onAllNodesWithTag("shop-row:banana").fetchSemanticsNodes().none { it.positionInRoot.y < rule.onNodeWithTag("shop-row:spinach").fetchSemanticsNode().positionInRoot.y })
        to("shop-row:banana"); rule.onNodeWithText("In the cart · 2").assertExists()
        tap("shop-check:banana"); assertFalse("a second tap takes it out again", line("banana").checked)
        to("shop-row:banana"); rule.onNodeWithTag("shop-check:banana").assertIsOff()
    }

    @Test fun theItemSheetChangesTheAmountAndDeletes() {
        fill(); open(); to("shop-row:milk"); tap("shop-row:milk")
        views(sheet()).first { it.contentDescription == "One more" }.performClick()
        assertEquals("2 each", line("milk").quantities().display())
        choose("Delete"); assertTrue(line("milk").trashed)
    }

    /** Nothing can be written down on a full phone. The form stays open with the new name in it, and the list as it was. */
    @Test fun aNewNameStaysInItsFormUntilItIsKept() {
        fill(); open(); to("shop-row:milk"); tap("shop-row:milk"); choose("Rename…"); val form = ShadowDialog.getLatestDialog() as AlertDialog
        val field = views(sheet()).filterIsInstance<EditText>().single(); field.setText("oat milk"); fun save() { form.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle() }
        SQLiteDatabase.openDatabase(app.getDatabasePath("grocery.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            fun full(yes: Boolean) = noRoom(yes, listOf("item", "receipt", "meta", "planner")) { db.execSQL(it) }
            full(true); save(); assertTrue("still open", form.isShowing); assertEquals("oat milk", field.text.toString()); assertEquals("Couldn’t save the change. The phone may be full.", ShadowToast.getTextOfLatestToast()); assertEquals("milk", line("milk").label)
            full(false); save(); assertFalse(form.isShowing); assertTrue(core.live().any { it.label == "oat milk" })
        }
    }

    @Test fun severalLinesCanBePickedAndSharedWithoutThem() {
        fill(); open(); hold("milk")
        rule.onNodeWithText("1 picked").assertIsDisplayed()
        rule.onNodeWithTag("pick:TRASH").performScrollTo(); tap("pick:TRASH")
        assertTrue(line("milk").trashed); assertFalse("nothing is picked any more", has("shop-picked"))
        tap("shop-share")
        val chooser = shadowOf(app).nextStartedActivity
        @Suppress("DEPRECATION") val text = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.contains("Bananas (6)") && !text.contains("Butter"))
    }

    @Test fun aSwipePicksALineAndSwipingTheBoxTicksIt() {
        fill(); open(); to("shop-row:banana")
        rule.onNodeWithTag("shop-row:banana").performTouchInput { swipeRight(left + 40, left + 420, 200) }; settle()
        rule.onNodeWithText("1 picked").assertIsDisplayed()
        rule.onNodeWithTag("shop-row:banana").performTouchInput { swipeLeft(left + 420, left + 40, 200) }; settle()
        assertFalse(has("shop-picked"))
        rule.onNodeWithTag("shop-check:banana").performTouchInput { swipe(center, center + Offset(320f, 0f), 200) }; settle()
        assertTrue(line("banana").checked)
    }

    @Test fun aDragDownTheLeftEdgePicksEveryLineItPasses() {
        fill(); open(); to("shop-row:spinach")
        val list = rule.onNodeWithTag("shop-list"); val top = list.fetchSemanticsNode().positionInRoot.y
        val a = rule.onNodeWithTag("shop-row:avocado").fetchSemanticsNode().boundsInRoot; val b = rule.onNodeWithTag("shop-row:spinach").fetchSemanticsNode().boundsInRoot
        list.performTouchInput { swipe(Offset(36f, a.center.y - top), Offset(60f, b.center.y - top), 400) }; settle()
        rule.onNodeWithText("3 picked").assertIsDisplayed()
        tap("pick:CHECK"); assertTrue(listOf("avocado", "banana", "spinach").all { line(it).checked })
    }

    @Test fun whatIsPickedAndHalfTypedSurvivesTheScreenBeingBuiltAgain() {
        fill(); open(); hold("milk")
        rule.activityRule.scenario!!.recreate(); rule.activityRule.scenario!!.onActivity { rule.activityRule.activity = it }; settle()
        rule.onNodeWithText("1 picked").assertExists(); tap("shop-unpick")
        rule.onNodeWithTag("shop-entry").performTextInput("half typed"); settle()
        rule.activityRule.scenario!!.recreate(); rule.activityRule.scenario!!.onActivity { rule.activityRule.activity = it }; settle()
        assertEquals("half typed", rule.onNodeWithTag("shop-entry").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    /** Android 16 no longer asks an app made for it through onBackPressed: every page has to answer the back swipe itself. */
    @Test fun backUnpicksLinesFirstAndThenLeaves() {
        fill(); open(); hold("milk"); assertTrue(has("shop-picked"))
        rule.systemBack(); settle(); assertFalse("nothing is picked any more", has("shop-picked")); assertFalse("still on the list", rule.activity.isFinishing)
        rule.systemBack(); assertTrue(rule.activity.isFinishing)
        for (c in listOf(ShoppingActivity::class.java, ImportActivity::class.java, CouponActivity::class.java, ScanActivity::class.java, ShareActivity::class.java))
            assertTrue(c.simpleName, c.declaredMethods.none { it.name == "onBackPressed" })
    }

    /** "Clear checked" stands beside the cart's sign where both have room, and below it, as wide as the card, on a narrow phone. Its words never break over two lines and never go under the sign. */
    private fun clearCheckedHasRoom() {
        fill(); open(); to("shop-clear"); val button = rule.onNodeWithTag("shop-clear").fetchSemanticsNode().boundsInRoot; val sign = rule.onNodeWithContentDescription("In the cart, 1 item").fetchSemanticsNode().boundsInRoot
        val dp = app.resources.displayMetrics.density; val beside = button.left >= sign.right && button.center.y in sign.top..sign.bottom; val below = button.top >= sign.bottom && button.width >= 250 * dp
        assertTrue("$button and $sign", beside || below); assertTrue("${button.height / dp} dp high", button.height <= 56 * dp)
        val words = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); rule.onNodeWithText("Clear checked", useUnmergedTree = true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(words); assertEquals(1, words[0].lineCount); assertFalse("cut off", words[0].isLineEllipsized(0))
    }
    @Test @Config(qualifiers = "w360dp-h800dp-xxhdpi") fun clearCheckedHasRoomOnANarrowPhone() = clearCheckedHasRoom()
    @Test @Config(qualifiers = "w384dp-h832dp-xxhdpi") fun clearCheckedHasRoomOnAWidePhone() = clearCheckedHasRoom()
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.5f) fun clearCheckedHasRoomOnASmallPhoneWithLargeText() = clearCheckedHasRoom()

    @Test fun clearingTheCartAsksFirstAndCanBeUndone() {
        fill(); open(); to("shop-clear"); tap("shop-clear")
        val d = ShadowDialog.getLatestDialog() as AlertDialog; assertFalse(line("butter").trashed)
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); settle()
        assertTrue(line("butter").trashed); assertFalse(has("shop-clear")); rule.waitText("Trip finished")
        rule.onNodeWithText("Undo").performClick(); settle(); assertFalse(line("butter").trashed)
    }

    @Test fun theLineUnderTheTitleKeepsUpWithThePlan() {
        val c = app.container; val week = c.selectedWeek.value
        runBlocking { c.repo.saveRecipe(Recipe(id = "soup", title = "Tomato Soup", servings = 4, ingredients = listOf(Ingredient("a", "6 tomatoes"), Ingredient("b", "1 onion")))); c.repo.addMeal(week.plusDays(1), c.repo.getRecipe("soup")!!, 4) }
        open(); fun week(label: String) = rule.waitUntil(10000) { settle(50); rule.onAllNodes(hasTestTag("shop-week") and hasContentDescription(label, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // an empty list offers the week's meals itself, once, in the middle of the page
        rule.waitTag("shop-add-week"); rule.onNodeWithTag("shop-week").assertDoesNotExist(); tap("shop-add-week"); week("on the list"); assertTrue(core.live().any { it.key == "tomato" })
        to("shop-row:tomato"); rule.onAllNodesWithText("For Tomato Soup", useUnmergedTree = true).onFirst().assertExists()
        // taking the meals back makes the week one that still waits to be shopped for
        tap("shop-undo"); assertTrue(core.live().none { it.key == "tomato" }); rule.waitTag("shop-add-week")
        // with something of one's own on the list the offer moves under the title
        rule.onNodeWithTag("shop-entry").performTextInput("milk"); tap("shop-add-now"); week("Add this week’s 1 planned meal")
        tap("shop-week"); week("on the list")
        runBlocking { c.repo.addMeal(week.plusDays(2), c.repo.getRecipe("soup")!!, 8) }
        rule.activityRule.scenario!!.moveToState(Lifecycle.State.STARTED); rule.activityRule.scenario!!.moveToState(Lifecycle.State.RESUMED)
        week("The plan changed")
    }

    /** A list left in the old weekly grocery table shows up the first time the new list is opened. */
    @Test fun anEarlierWeeklyListMovesOver() {
        app.container.prefs.shoppingMigrated = false
        runBlocking { app.container.db.grocery().upsert(com.mundymorning.touchrecipe.data.GroceryEntity("old", "2026-12-21", "Old flour", "2 cups", "pantry", false, 0, "", false, false, "[]")) }
        open(); rule.waitUntil(10000) { settle(20); core.live().any { it.label == "Old flour" } }
        settle(100); rule.onNodeWithTag("shop-list").performScrollToNode(hasText("Old flour")); rule.onNodeWithText("Old flour", useUnmergedTree = true).assertExists()
    }

    @Test fun theAislesCanBePutInTheOrderOfTheStore() {
        fill(); core.add(Parse.quick("cough drops")); core.move(setOf("cough drop"), "Pharmacy"); open()
        fun shown() = core.aisles().filter { a -> core.live().any { it.aisle == a && !it.checked } }
        val before = shown(); assertEquals("Pharmacy", before.last { it != "Dairy" })
        tap("shop-more"); choose("Order of the aisles"); rule.waitTag("aisle-order")
        repeat(core.aisles().indexOf("Pharmacy")) { rule.onNodeWithTag("aisle-up:Pharmacy").performScrollTo(); tap("aisle-up:Pharmacy") }
        assertEquals("Pharmacy", shown().first()); rule.onNodeWithTag("aisle-up:Pharmacy").assertIsNotEnabled()
        GrocerySession.close(); assertEquals("kept", "Pharmacy", core.aisles().first())
    }

    @Test fun amountsReadTheWayPeopleSayThem() {
        fun said(text: String, label: String = Parse.item(text)!!.raw): String { val i = Parse.item(text)!!; val s = ShopPages.say(label, i.original, listOf(Total(i.quantity, i.unit))); return listOf(s.name, s.amount, s.size).filter { it.isNotEmpty() }.joinToString("|") }
        assertEquals("garlic|4 cloves", said("4 garlic", "garlic · clove")); assertEquals("cilantro|1 bunch", said("cilantro", "cilantro · bunch"))
        assertEquals("crushed tomatoes|2 cans|14 oz", said("2 crushed tomatoes", "crushed tomatoes · 14 oz can"))
        assertEquals("milk|1 gallon", said("1 gallon milk")); assertEquals("rice|1 bag", said("bag of rice")); assertEquals("spinach|2 bunches", said("2 bunches of spinach"))
        assertEquals("heavy cream|2 cups", said("2 cups heavy cream")); assertEquals("flour|½ cup", said("1/2 cup flour")); assertEquals("chicken|1½ lb", said("1.5 lbs chicken"))
        fun cups(v: String) = ShopPages.figure(java.math.BigDecimal(v), UnitSize.CUP)
        assertEquals(listOf("½", "1¼", "⅔", "⅓", "2¾", "3", "0.46"), listOf("0.5", "1.25", "0.66666667", "0.333", "2.75", "3", "0.46").map(::cups)); assertEquals("1.5", ShopPages.figure(java.math.BigDecimal("1.5"), UnitSize.KG))
        assertEquals("a tool is not a tin of openers", "can opener", said("can opener")); assertEquals("bananas|6", said("6 bananas")); assertEquals("milk", said("milk"))
    }

    @Test fun theListFollowsTheTextSizeChosenInTheApp() {
        app.container.prefs.setTextSize(TextSize.XLARGE)
        try { fill(); open(); assertEquals(1.4f, rule.activity.resources.configuration.fontScale, 0.01f) } finally { app.container.prefs.setTextSize(TextSize.LARGE) }
    }
}
