package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Making a family cookbook, changing it, looking at its pages, and the promise that recipes are never touched by it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class CookbookFlowsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun start(): AppContainer {
        val c = testContainer(ctx)
        runBlocking {
            fun r(id: String, title: String, cat: String, family: FamilyStory? = null) = Recipe(id = id, title = title, categoryIds = listOf(cat), family = family, photo = c.photos.saveBytes(jpegBytes()), servings = 4, ingredients = listOf(Ingredient(text = "1 1/2 cups flour")), directions = listOf(Direction(text = "Bake it.")))
            c.repo.saveRecipe(r("roast", "Sunday Roast", "b_dinner", FamilyStory(from = "Grandma Rose", since = "1962", story = "Every Sunday."))); c.repo.saveRecipe(r("stew", "Beef Stew", "b_soup_and_stew")); c.repo.saveRecipe(r("waffles", "Waffles", "b_breakfast"))
            c.repo.saveRecipe(r("tart", "Lemon Tart", "b_desserts")); c.repo.saveRecipe(r("fudge", "Fudge", "b_desserts", FamilyStory(from = "Aunt June"))); c.repo.saveRecipe(r("tacos", "Tacos", "b_dinner")); c.repo.saveRecipe(r("tea", "Iced Tea", "b_drinks"))
        }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); return c
    }
    private fun AppContainer.go(route: String, page: String) { rule.runOnUiThread { pendingRoute.value = route }; rule.assertPage(page) }
    private fun book(c: AppContainer) = runBlocking { c.repo.cookbooks().first().single() }
    private fun scrollTo(list: String, tag: String) { rule.onNodeWithTag(list).performScrollToNode(hasTestTag(tag)); rule.waitForIdle() }

    @Test fun aCookbookFromTheRecipesAtHand() {
        val c = start(); rule.tapArt("drawer"); rule.tapArt("print"); rule.assertPage("Print & Share"); rule.clickTag("cookbooks"); rule.assertPage("Family cookbooks"); rule.waitTag("book-empty"); rule.shot("cookbook_empty")
        rule.onNodeWithTag("book-start").performScrollTo(); rule.clickTag("book-start"); rule.waitTag("book-from:ALL"); rule.clickTag("book-from:ALL"); rule.waitTag("book-page")
        val made = book(c); assertEquals(7, made.recipeIds.size); assertEquals(listOf("Breakfast", "Soups and stews", "Main dishes", "Cakes, cookies and sweets", "Drinks"), made.chapters.map { it.title })
        rule.onNodeWithTag("book-title").performTextReplacement("Rose’s Table"); rule.onNodeWithTag("book-dedication").performScrollTo().performTextInput("For Rose."); rule.waitForIdle()
        rule.waitUntil(5000) { book(c).let { it.title == "Rose’s Table" && it.dedication == "For Rose." } }

        // a chapter gets another name, its recipes another order, and one recipe leaves the book but not the collection
        scrollTo("book-page", "book-chapter:2"); rule.clickTag("book-chapter:2"); rule.waitTag("chapter-title"); rule.onNodeWithTag("chapter-title").performTextReplacement("Sundays"); rule.clickTag("chapter-order"); rule.waitTag("order")
        val before = book(c).chapters[2].recipeIds; rule.clickTag("order-down:0"); rule.waitUntil(5000) { book(c).chapters[2].let { it.title == "Sundays" && it.recipeIds == before.reversed() } }; rule.sheetBack()
        scrollTo("book-page", "book-row:tacos"); rule.clickTag("book-row:tacos"); rule.waitTag("inbook-out"); rule.clickTag("inbook-out"); rule.waitUntil(5000) { "tacos" !in book(c).recipeIds }
        assertNotNull(runBlocking { c.repo.getRecipe("tacos") }); rule.waitText("Undo"); rule.onNodeWithText("Undo").performClick(); rule.waitUntil(5000) { "tacos" in book(c).recipeIds }
        assertEquals("Undo brings back the place it had", before.reversed(), book(c).chapters[2].recipeIds)

        rule.clickTag("book-pages"); rule.assertPage("On paper"); rule.waitTag("page:0"); rule.onNodeWithTag("pages-print").assertIsEnabled(); rule.shot("cookbook_pages")
        rule.clickTag("page:0"); rule.waitTag("page-close"); rule.clickTag("page-close"); rule.systemBack(); rule.waitTag("book-page")

        // removing the book never removes a recipe, and can be taken back
        scrollTo("book-page", "book-remove"); rule.clickTag("book-remove"); rule.onNodeWithText("Remove").performClick(); rule.assertPage("Family cookbooks"); rule.waitUntil(5000) { runBlocking { c.repo.cookbooks().first().isEmpty() } }
        assertEquals(7, runBlocking { c.repo.recipeCount() }); rule.waitText("Undo"); rule.onNodeWithText("Undo").performClick(); rule.waitUntil(5000) { runBlocking { c.repo.cookbooks().first().singleOrNull()?.title == "Rose’s Table" } }
        rule.waitTag("book:${made.id}")
    }

    @Test fun aRecipeGoesIntoABookAndOntoPaper() {
        val c = start(); c.go("detail/fudge", "Fudge"); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-book").performScrollTo(); rule.clickTag("detail-book"); rule.waitTag("put-in-new"); rule.clickTag("put-in-new"); rule.waitTag("book-page")
        assertEquals(listOf("fudge"), book(c).recipeIds); c.go("detail/tart", "Lemon Tart"); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-book").performScrollTo(); rule.clickTag("detail-book")
        rule.waitTag("put-in:${book(c).id}"); rule.clickTag("put-in:${book(c).id}"); rule.waitUntil(5000) { book(c).recipeIds == listOf("fudge", "tart") }; rule.sheetBack()

        c.go("detail/roast", "Sunday Roast"); rule.clickTag("detail-more"); rule.onNodeWithTag("detail-print").performScrollTo(); rule.clickTag("detail-print"); rule.assertPage("On paper"); rule.waitTag("page:0"); rule.onNodeWithTag("pages-whole").assertExists()
        rule.clickTag("paper:Recipe card"); rule.waitUntil(5000) { rule.onAllNodesWithTag("page:0").fetchSemanticsNodes().isNotEmpty() }; assertEquals("Recipe card, 4 × 6 in", c.prefs.paper); rule.shot("cookbook_card")
        rule.clickTag("pages-sign"); rule.waitTag("pages-name"); rule.onNodeWithTag("pages-name").performTextInput("Rose"); rule.clickTag("pages-name-done"); rule.waitText("From the kitchen of Rose"); assertEquals("Rose", c.prefs.senderName)
    }

    @Test fun theWeekAndTheGroceriesOnPaper() {
        val c = start(); runBlocking { c.repo.addMeal(c.selectedWeek.value.plusDays(1), c.repo.getRecipe("roast")!!, 6); c.repo.addMeal(c.selectedWeek.value.plusDays(1), c.repo.getRecipe("tart")!!, 6); c.repo.setNote(c.selectedWeek.value.plusDays(1), "Nana comes at five") }
        rule.tapArt("drawer"); rule.tapArt("print"); rule.onNodeWithTag("print:grocery list").performScrollTo(); rule.clickTag("print:grocery list"); rule.assertPage("On paper"); rule.waitText("Nothing to buy"); rule.onNodeWithTag("pages-print").assertIsNotEnabled(); rule.systemBack()
        rule.onNodeWithTag("print:meal plan").performScrollTo(); rule.clickTag("print:meal plan"); rule.assertPage("On paper"); rule.waitTag("page:0"); rule.onNodeWithTag("pages-print").assertIsEnabled()
    }
}
