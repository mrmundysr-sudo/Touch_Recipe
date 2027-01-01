package com.mundymorning.touchrecipe.ui

import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.ui.components.SecondTap
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** People tap twice. The second tap never presses what the first one has only just brought up, and what is asked for twice happens once. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class TappedTwiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var c: AppContainer

    private fun start(vararg recipes: Recipe) {
        c = testContainer(ctx); runBlocking { recipes.forEach { c.repo.saveRecipe(it) } }
        rule.activity.window.withoutSecondTaps(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub")
    }
    private fun go(id: String, page: String) { rule.tapArt("drawer"); rule.tapArt(id); rule.assertPage(page) }
    private fun open(route: String, page: String) { rule.runOnUiThread { c.pendingRoute.value = route }; rule.assertPage(page) }
    private fun titles() = runBlocking { c.repo.recipes().first().map { it.title }.sorted() }
    private fun settle() { repeat(40) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }; rule.waitForIdle() }
    /** So quickly that the page has not been drawn again yet. */
    private fun SemanticsNodeInteraction.tappedTwice() { performTouchInput { click(); click() }; rule.waitForIdle() }
    private fun atOnce(tag: String) { rule.waitTag(tag); rule.onNodeWithTag(tag).tappedTwice() }

    private var time = 100_000L
    /** One finger on the window [to], [after] milliseconds since it came down last. True when that tap is left out. */
    private fun left(after: Long, x: Float = 100f, to: Int = 1): Boolean {
        time += after
        fun at(what: Int, ms: Long) = MotionEvent.obtain(time, time + ms, what, x, 500f, 0).let { e -> SecondTap.drops(e, to, 60f).also { e.recycle() } }
        val down = at(MotionEvent.ACTION_DOWN, 0); assertEquals("a tap counts as a whole or not at all", down, at(MotionEvent.ACTION_UP, 60)); return down
    }

    @Test fun aQuickSecondTapIsLeftOutWhenSomethingElseLiesUnderTheFinger() {
        left(9000); assertFalse("the same button may be tapped as quickly as one likes", left(120)); assertFalse(left(120))
        left(9000); SecondTap.moved(); assertTrue("another page", left(150)); assertTrue("nor does a third one count", left(250)); assertTrue("nor a fourth", left(250)); assertFalse("after a look at it, one does", left(500)); assertFalse(left(120))
        left(9000); SecondTap.moved(); repeat(3) { assertTrue(left(300)) }; assertFalse("whoever still goes on tapping means it", left(300)); assertFalse(left(120))
        left(9000); assertTrue("a sheet has opened", left(150, to = 2)); assertFalse(left(600, to = 2)); assertTrue("and is closed again", left(150, to = 1))
        left(9000); SecondTap.moved(); assertFalse("aimed at another place", left(150, x = 300f))
        left(9000); SecondTap.moved(); assertFalse("no second tap at all", left(700))
    }

    @Test fun aFingerThatSlidesIsNotTapping() {
        val down = MotionEvent.ACTION_DOWN; val move = MotionEvent.ACTION_MOVE; val up = MotionEvent.ACTION_UP; val got = mutableListOf<Int>()
        val window = android.app.Dialog(rule.activity).window!!; val page = window.callback
        window.callback = object : Window.Callback by page { override fun dispatchTouchEvent(event: MotionEvent): Boolean { got += event.actionMasked; return true } }; window.withoutSecondTaps()
        /** What the page hears of a finger that comes down [after] milliseconds since it did last, and has gone up by [far] when it leaves. */
        fun heard(after: Long, far: Float = 0f): List<Int> {
            time += after; got.clear()
            listOf(down, move, move, up).forEachIndexed { i, what -> val e = MotionEvent.obtain(time, time + i * 20, what, 100f, 500f - far * i / 3, 0); window.callback.dispatchTouchEvent(e); e.recycle() }
            return got.toList()
        }
        assertEquals(listOf(down, move, move, up), heard(9000)); SecondTap.moved(); assertEquals("a second tap", emptyList<Int>(), heard(150))
        assertEquals(listOf(down, move, move, up), heard(9000)); SecondTap.moved(); assertEquals("who scrolls on at once is heard as soon as the finger slides, beginning with where it came down", listOf(down, move, up), heard(150, far = 90f))
        assertEquals(listOf(down, move, move, up), heard(9000, far = 90f)); SecondTap.moved(); assertEquals("the tap that follows a swipe is a first one", listOf(down, move, move, up), heard(150))
    }

    @Test fun whatMovesUpUnderTheFingerIsNotPressed() {
        start(sampleRecipe("a", "Apple Cake"), sampleRecipe("b", "Bean Soup"), sampleRecipe("c", "Corn Bread"))
        runBlocking { listOf("a", "b", "c").forEach { c.repo.deleteRecipe(it) } }; go("backup", "Backup & Export"); rule.onNodeWithTag("open-deleted").performScrollTo(); rule.clickTag("open-deleted"); rule.assertPage("Recently deleted"); rule.waitTag("bring-back")
        val b = rule.onAllNodesWithTag("bring-back").onFirst().fetchSemanticsNode().boundsInRoot; val page = rule.activity.window.decorView
        fun tap(after: Long, back: Int) {
            time += after; rule.runOnUiThread { for ((what, ms) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 50L)) { val e = MotionEvent.obtain(time, time + ms, what, b.center.x, b.center.y, 0); page.dispatchTouchEvent(e); e.recycle() } }
            rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); titles().size == back && rule.onAllNodesWithTag("bring-back").fetchSemanticsNodes().size == 3 - back }; settle(); assertEquals(back, titles().size)
        }
        tap(0, 1); tap(150, 1)   // the next recipe has come up to where this one was
        tap(700, 2)              // somebody who has seen that and wants that one, too
    }

    @Test fun everyWindowOverThePageLeavesSuchTapsOut() {
        fun Window.leavesThemOut() = callback.javaClass.simpleName == "Sieve"
        start(sampleRecipe("a", "Apple Cake")); assertTrue("the page", rule.activity.window.leavesThemOut())
        go("settings", "Settings"); rule.onNodeWithTag("wipe").performScrollTo().performClick(); rule.waitTag("wipe-go"); assertTrue("a sheet", ShadowDialog.getLatestDialog().window!!.leavesThemOut()); rule.sheetBack()
        open("detail/a", "Apple Cake"); rule.clickTag("detail-more"); rule.onNodeWithText("Delete recipe").performScrollTo().performClick(); rule.waitText("Delete this recipe?"); assertTrue("a question", ShadowDialog.getLatestDialog().window!!.leavesThemOut())
    }

    @Test fun whatIsSavedTwiceIsThereOnce() {
        start(); c.importSession.draft.value = ImportDraft(sampleRecipe("n1", "Draft"), ImportMethod.HTML, Confidence.HIGH, emptyList())
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Review and save")
        rule.onNodeWithTag("art:save", useUnmergedTree = true).tappedTwice(); rule.assertPage("Draft"); settle(); assertEquals(listOf("Draft"), titles()); rule.onNodeWithText("You may already have this").assertDoesNotExist()
    }

    @Test fun aBookIsBegunOnceAndAWeekCopiedOnce() {
        start(sampleRecipe("a", "Apple Cake"), sampleRecipe("b", "Bean Soup")); val books = { runBlocking { c.repo.cookbooks().first() } }
        go("print", "Print & Share"); rule.clickTag("cookbooks"); rule.assertPage("Family cookbooks"); rule.onNodeWithTag("book-start").performScrollTo(); rule.clickTag("book-start"); atOnce("book-from:ALL"); rule.waitTag("book-page"); settle(); assertEquals(1, books().size)
        open("detail/a", "Apple Cake"); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-book").performScrollTo(); rule.clickTag("detail-book"); atOnce("put-in-new"); rule.waitTag("book-page"); settle(); assertEquals(2, books().size)

        val week = c.selectedWeek.value; val last = week.minusWeeks(1); val dishes = { runBlocking { c.repo.meals(week, week.plusDays(6)).first() } }
        runBlocking { c.repo.addMeal(last.plusDays(1), c.repo.getRecipe("a")!!, 4); c.repo.addMeal(last.plusDays(3), c.repo.getRecipe("b")!!, 4) }
        open("planner", "Meal Planner"); rule.waitText("Copy last week"); rule.onNodeWithText("Copy last week").performScrollTo().tappedTwice(); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); dishes().isNotEmpty() }
        settle(); assertEquals(listOf("a", "b"), dishes().sortedBy { it.date }.map { it.recipeId })
    }
}
