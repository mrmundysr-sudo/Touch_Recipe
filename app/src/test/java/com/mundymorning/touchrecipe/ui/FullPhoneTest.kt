package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Cookbook
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * A phone without any room. Nothing can be written down there any more, and 1.5.1 ended at the first tap that needs it: a heart, a planned meal, the next step while
 * cooking. Now the app says so and goes on, and what somebody has written in a sheet stays there until it is kept.
 */
@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class FullPhoneTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var c: AppContainer
    private val notKept = "That couldn’t be saved. The phone may be full."

    private fun start(route: String? = "detail/r1", page: String = "Spaghetti al Pomodoro") {
        c = testContainer(ApplicationProvider.getApplicationContext()); runBlocking { c.repo.saveRecipe(sampleRecipe()); c.repo.saveCookbook(Cookbook(id = "book", title = "Our Table")) }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); if (route != null) { rule.runOnUiThread { c.pendingRoute.value = route }; rule.assertPage(page) }
    }
    private fun recipe() = runBlocking { c.repo.getRecipe("r1")!! }
    private fun planned() = runBlocking { c.repo.mealsFor(c.selectedWeek.value, c.selectedWeek.value.plusDays(6)) }
    private fun until(what: () -> Boolean) = rule.waitUntil(20000) { ShadowLooper.idleMainLooper(); what() }
    private fun shows(text: String) = rule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun has(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun press(tag: String) { rule.waitTag(tag); rule.onAllNodesWithTag(tag)[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun field(name: String) = rule.onNode(hasSetTextAction() and hasContentDescription(name))
    private fun reach(tag: String) { rule.waitTag("ingredient-list"); rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag(tag)); rule.waitForIdle(); rule.clickTag(tag) }
    /** The message goes, and a tap at the same place counts again. */
    private fun later() { rule.tick(12_000); until { !shows(notKept) } }
    /** Presses [save] on the full phone, and once more when there is room again. */
    private fun savedOnlyWithRoom(save: () -> Unit, stays: () -> Unit, kept: () -> Boolean) {
        c.full(true); save(); rule.waitTag("not-kept-yet"); stays(); assertFalse("nothing is there yet", kept())
        c.full(false); rule.tick(1200); save(); until { kept() && !has("not-kept-yet") }; rule.waitForIdle()
    }

    @Test fun aTapThatCannotBeWrittenDownIsSaidAndEveryLaterOneCounts() {
        start(); c.full(true)
        repeat(2) { rule.tapArt("favorite"); rule.waitText(notKept); assertFalse(recipe().favorite); rule.assertPage("Spaghetti al Pomodoro"); later() }
        c.full(false); rule.tapArt("favorite"); until { recipe().favorite }; assertFalse(shows(notKept))
    }

    @Test fun thePlannerTakesAMealAsSoonAsThereIsRoom() {
        start("planner", "Meal Planner"); c.full(true); fun plan() { press("add:2:DINNER"); press("pick:r1"); press("add-go") }
        plan(); rule.waitText(notKept); assertTrue(planned().isEmpty()); later()
        c.full(false); plan(); until { planned().size == 1 }
    }

    @Test fun whoCooksIsToldOnceAndCooksOn() {
        start(); c.full(true); rule.tapArt("cook"); rule.waitTag("step-number"); rule.waitText(notKept); later()
        for (n in listOf("2", "3")) { rule.tapArt("next"); until { rule.textOf("step-number") == n }; rule.tick(1500); assertFalse("it is said once", shows(notKept)) }
        assertNull(runBlocking { c.repo.cookSession("r1") })
        c.full(false); rule.tapArt("prev"); until { runBlocking { c.repo.cookSession("r1") }?.stepIndex == 1 }
    }

    /** With room as well: the sheet closes when the memory is kept, so nobody taps "Save" again and has it twice. */
    @Test fun aMemoryStaysInItsSheetUntilItIsKeptOnce() {
        start(); reach("add-memory"); rule.waitTag("memory-save"); field("What happened?").performTextInput("Mia made the gravy")
        savedOnlyWithRoom({ rule.onNodeWithTag("memory-save").performScrollTo(); rule.clickTag("memory-save") }, { field("What happened?").assertTextContains("Mia made the gravy") }) { recipe().family?.memories?.size == 1 }
        rule.waitText("Memory kept with this recipe."); until { !has("memory-save") }; assertEquals("Mia made the gravy", recipe().family!!.memories.single().text)
        reach("add-memory"); rule.waitTag("memory-save"); field("What happened?").assertTextContains("")   // the next one begins with an empty page
    }

    @Test fun aFamilyStoryStaysInItsSheetUntilItIsKept() {
        start(); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-family").performScrollTo(); rule.clickTag("detail-family"); rule.assertPage("Family page")
        rule.onNodeWithTag("family-page").performScrollToNode(hasTestTag("story-write")); rule.clickTag("story-write"); rule.waitTag("story-save"); field("The story").performTextInput("She never measured the flour.")
        savedOnlyWithRoom({ rule.onNodeWithTag("story-save").performScrollTo(); rule.clickTag("story-save") }, { field("The story").assertTextContains("She never measured the flour.") }) { recipe().family?.story == "She never measured the flour." }
        until { !has("story-save") }
    }

    @Test fun editedLinesStayInTheirSheetUntilTheyAreKept() {
        start(); reach("edit-ingredients"); rule.waitTag("editor-rows"); rule.onNode(hasSetTextAction() and hasText("1 lb spaghetti")).performTextReplacement("2 lb rigatoni"); rule.waitForIdle()
        savedOnlyWithRoom({ rule.onNodeWithText("Save").performClick(); rule.waitForIdle() }, { rule.onNode(hasSetTextAction() and hasText("2 lb rigatoni")).assertExists() }) { recipe().ingredients[0].text == "2 lb rigatoni" }
        until { !has("editor-rows") }
    }

    @Test fun aNoteForTheDayStaysInItsSheetUntilItIsKept() {
        start("planner", "Meal Planner"); val day = c.selectedWeek.value; rule.onNodeWithContentDescription("${com.mundymorning.touchrecipe.core.planner.Planner.dayLabel(day)} options").performScrollTo().performSemanticsAction(SemanticsActions.OnClick); press("day-note")
        rule.waitTag("note-field"); rule.onNodeWithTag("note-field").performTextInput("Guests at six")
        savedOnlyWithRoom({ press("note-save") }, { rule.onNodeWithTag("note-field").assertTextContains("Guests at six") }) { runBlocking { c.repo.notes(day, day).first() }.singleOrNull()?.text == "Guests at six" }
        until { !has("note-field") }
    }

    /** A cookbook has no "Save": everything is written down as it is changed. What could not be waits its turn, in the order it was written. */
    @Test fun aCookbookIsWrittenDownAsSoonAsThereIsRoom() {
        start(null); rule.tapArt("drawer"); rule.tapArt("print"); rule.assertPage("Print & Share"); until { rule.onAllNodes(hasTestTag("cookbooks") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }; rule.clickTag("cookbooks"); rule.waitTag("book-title")
        fun book() = runBlocking { c.repo.getCookbook("book")!! }
        c.full(true); rule.onNodeWithTag("book-title").performTextReplacement("Rose’s Table"); rule.waitText(notKept); rule.onNodeWithTag("book-dedication").performScrollTo().performTextInput("For Rose."); rule.waitForIdle(); assertEquals("Our Table", book().title)
        c.full(false); until { book().let { it.title == "Rose’s Table" && it.dedication == "For Rose." } }
    }
}
