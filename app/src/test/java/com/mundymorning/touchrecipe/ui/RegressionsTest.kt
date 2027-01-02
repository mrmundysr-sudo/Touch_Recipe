package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.ui.screens.DetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Bugs found in 1.5.1 while reading the code. Each of these failed before its fix. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class RegressionsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var c: AppContainer

    private fun start(r: Recipe = sampleRecipe()) {
        c = testContainer(ctx)
        runBlocking { c.repo.saveRecipe(r) }
        rule.setContent { TouchRecipeRoot(c) }
        rule.assertPage("Kitchen Hub")
    }
    private fun settle() { repeat(20) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(25) } }

    @Test fun ingredientsEditedOnTheRecipePageAreKept() {
        c = testContainer(ctx); runBlocking { c.repo.saveRecipe(sampleRecipe()) }
        val vm = DetailViewModel(c, "r1"); settle()
        runBlocking { vm.saveIngredients(listOf(EditRow("i1", "2 lb rigatoni"), EditRow("new", "1 onion"))) }; settle()
        assertEquals(listOf("2 lb rigatoni", "1 onion"), runBlocking { c.repo.getRecipe("r1") }!!.ingredients.map { it.text })
    }

    @Test fun editingStepsOnTheRecipePageKeepsTheirPictures() {
        val photo: String
        c = testContainer(ctx); photo = c.photos.saveBytes(jpegBytes())!!
        runBlocking { c.repo.saveRecipe(sampleRecipe().let { r -> r.copy(directions = r.directions.mapIndexed { i, d -> if (i == 0) d.copy(image = photo) else d }) }) }
        val vm = DetailViewModel(c, "r1"); settle()
        runBlocking { vm.saveDirections(listOf(EditRow("d1", "Boil the pasta."), EditRow("d2", "Warm the oil."))) }; settle()
        val d = runBlocking { c.repo.getRecipe("r1") }!!.directions
        assertEquals("Boil the pasta.", d[0].text); assertEquals(photo, d[0].image)
    }

    @Test fun returningToTheStoveKeepsTheServingsYouChose() {
        start()
        rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        repeat(4) { rule.tapArt("serv_inc") }
        rule.tapArt("cook"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro")
        rule.waitText("2 lb spaghetti")
        rule.tapArt("back"); rule.assertPage("Spaghetti al Pomodoro"); rule.tapArt("back"); rule.assertPage("Recipe Collection"); rule.backChip(); rule.assertPage("Kitchen Hub")
        rule.tapArt("stove"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro")
        rule.waitText("2 lb spaghetti")
    }

    /** Two taps on "+" right after a recipe opened could be written over by the recipe's own number a moment later. */
    @Test fun servingsChosenWhileTheRecipeIsStillOpeningAreKept() {
        start()
        val vm = com.mundymorning.touchrecipe.ui.screens.DetailViewModel(c, "r1"); vm.step(+1); vm.step(+1)
        rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); vm.loaded.value }
        repeat(20) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        assertEquals(6, vm.servings.value)
    }

    /** The recipe page opened while its pot is on the stove shows the amounts being cooked, and carrying on keeps them. */
    @Test fun theRecipePageKnowsHowManyTheStoveIsCookingFor() {
        start()
        rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        repeat(4) { rule.tapArt("serv_inc") }
        rule.tapArt("cook"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro"); rule.waitText("2 lb spaghetti")
        rule.tapArt("back"); rule.assertPage("Spaghetti al Pomodoro"); rule.tapArt("back"); rule.assertPage("Recipe Collection")
        rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); rule.onAllNodes(androidx.compose.ui.test.hasTestTag("servings-value") and androidx.compose.ui.test.hasText("8"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.tapArt("cook"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro"); rule.waitText("2 lb spaghetti")
    }

    /** The message stands on the page people land on. It used to belong to the page they had just left, and its Undo with it. */
    @Test fun aDeletedRecipeCanBeTakenBackFromWhereverYouAre() {
        start(); rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.clickTag("detail-more"); rule.onNodeWithText("Delete recipe").performScrollTo().performClick(); rule.onNodeWithText("Delete").performClick(); rule.assertPage("Recipe Collection")
        rule.waitText("Undo"); assertNull(runBlocking { c.repo.getRecipe("r1") }); rule.backChip(); rule.assertPage("Kitchen Hub"); rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5000) { runBlocking { c.repo.getRecipe("r1") } != null }
    }

    @Test fun aDiscardedEditCanBeTakenBack() {
        start(); rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.clickTag("detail-more"); rule.onNodeWithText("Edit details").performClick(); rule.assertPage("Edit recipe")
        rule.onNodeWithTag("title-field").performTextReplacement("Nonna’s Spaghetti"); rule.waitForIdle(); rule.tapArt("back"); rule.onNodeWithText("Discard").performClick(); rule.assertPage("Spaghetti al Pomodoro")
        rule.waitText("Undo"); rule.onNodeWithText("Undo").performClick(); rule.assertPage("Edit recipe"); rule.waitUntil(5000) { rule.onAllNodes(hasText("Nonna’s Spaghetti") and hasTestTag("title-field")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aFamilyPhotoGoesOnTheFridgeAndComesDownAgain() {
        c = testContainer(ctx); val photo = c.photos.saveBytes(jpegBytes())!!
        runBlocking { c.repo.saveRecipe(sampleRecipe().copy(family = FamilyStory(from = "Nonna", photos = listOf(FamilyPhoto(photo, "The old kitchen"))))) }; c.prefs.setFridgePhoto(false)
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.onAllNodesWithTag("fridge-photo").assertCountEquals(0)
        rule.runOnUiThread { c.pendingRoute.value = "detail/r1" }; rule.assertPage("Spaghetti al Pomodoro"); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-family").performScrollTo(); rule.clickTag("detail-family"); rule.waitTag("family-page")
        rule.onNodeWithTag("family-page").performScrollToNode(hasContentDescription("The old kitchen", substring = true)); rule.onNode(hasContentDescription("The old kitchen", substring = true) and hasClickAction()).performClick(); rule.waitTag("photo-fridge"); rule.clickTag("photo-fridge")
        assertEquals(photo, c.prefs.fridgePinned); assertTrue(c.prefs.fridgePhoto.value); rule.clickTag("viewer-close"); rule.systemBack(); rule.assertPage("Spaghetti al Pomodoro"); rule.systemBack(); rule.assertPage("Kitchen Hub"); rule.waitTag("fridge-photo")
    }
}
