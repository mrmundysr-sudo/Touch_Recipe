package com.mundymorning.touchrecipe.ui

import com.mundymorning.touchrecipe.core.planner.Planner
import kotlinx.coroutines.flow.first
import com.mundymorning.touchrecipe.shop.shoppingList
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class FlowsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val fetcher = FakeFetcher()
    private val ocr = FakeOcr()
    private val clock = TestClock()
    private lateinit var c: AppContainer

    private fun recipes() = runBlocking { c.repo.recipes().first() }
    private fun cats() = runBlocking { c.repo.categories().first() }

    /** First timer start explains notifications before asking (privacy: permission at the moment of use). */
    private fun startTimer() {
        rule.clickTag("timer-button")
        rule.waitUntil(20000) { rule.onAllNodesWithText("Timer alerts", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() || rule.textOf("timer-label") == "Pause timer" }
        if (rule.onAllNodesWithText("Timer alerts", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithText("Not now").performClick()
        rule.waitUntil(20000) { rule.textOf("timer-label") == "Pause timer" }
    }

    private fun start(withRecipe: Boolean = true, photo: Boolean = false): AppContainer {
        c = testContainer(ctx, fetcher, ocr, clock)
        if (withRecipe) runBlocking { c.repo.saveRecipe(sampleRecipe("r1", photo = if (photo) c.photos.saveBytes(jpegBytes()) else null, categories = listOf("b_dinner"))) }
        rule.setContent { TouchRecipeRoot(c) }
        rule.assertPage("Kitchen Hub")
        return c
    }

    private fun shoppingOpened() {
        val activity = org.robolectric.Shadows.shadowOf(rule.activity)
        rule.waitUntil(20000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); activity.peekNextStartedActivity()?.component?.className == com.mundymorning.touchrecipe.shop.ShoppingActivity::class.java.name }
        activity.nextStartedActivity
    }

    // ---------- navigation through every illustrated object ----------
    @Test fun hubObjectsOpenTheirPages() {
        start()
        val routes = listOf("calendar" to "Meal Planner", "new_recipe" to "Import Recipe", "search" to "Recipe Collection", "drawer" to "Kitchen Junk Drawer", "rolodex" to "Recipe Collection")
        for ((id, page) in routes) { rule.tapArt(id); rule.assertPage(page); rule.systemBack(); rule.assertPage("Kitchen Hub") }
        rule.tapArt("grocery"); shoppingOpened()
        rule.tapArt("stove"); rule.waitText("What are we cooking?"); rule.waitText("Spaghetti al Pomodoro"); rule.onNodeWithText("Spaghetti al Pomodoro").performClick(); rule.assertPage("Cook Mode: Spaghetti al Pomodoro")
    }

    @Test fun searchObjectOpensSearchField() { start(); rule.tapArt("search"); rule.assertPage("Recipe Collection"); rule.waitTag("search-field") }

    @Test fun drawerObjectsOpenUtilities() {
        start(); rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer")
        for ((id, page) in listOf("settings" to "Settings", "categories" to "Category Management", "backup" to "Backup & Export", "themes" to "Themes", "help" to "Help", "tools" to "Timer & Tools", "print" to "Print & Share")) {
            rule.tapArt(id); rule.assertPage(page); rule.systemBack(); rule.assertPage("Kitchen Junk Drawer")
        }
        rule.tapArt("back"); rule.assertPage("Kitchen Hub")
    }

    @Test fun aHelpQuestionStaysUnderTheFingerThatOpensIt() {
        start(); rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer"); rule.tapArt("help"); rule.assertPage("Help")
        val first = rule.onNodeWithText("Is it on a website?", substring = true); first.assertExists(); val line = rule.onNodeWithText("Never lose a recipe"); line.performScrollTo(); rule.waitForIdle()
        val at = line.fetchSemanticsNode().boundsInRoot.top; line.performClick(); rule.waitText("Deleted recipes wait under Recently deleted", substring = true)
        assertEquals("the question that was tapped has not moved", at, line.fetchSemanticsNode().boundsInRoot.top, 1f); first.assertExists()
        line.performClick(); rule.waitForIdle(); rule.onAllNodesWithText("Deleted recipes wait under Recently deleted", substring = true).assertCountEquals(0); first.assertExists()
    }

    @Test fun everyPageBackControlWorks() {
        start(); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.tapArt("back"); rule.assertPage("Kitchen Hub")
        rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("back"); rule.assertPage("Recipe Collection"); rule.backChip(); rule.assertPage("Kitchen Hub")
    }

    // ---------- first-load illumination ----------
    @Test fun firstLoadIlluminatesEveryObjectOnceAndTapGlows() {
        c = testContainer(ctx, fetcher, ocr, clock)
        rule.mainClock.autoAdvance = false
        rule.setContent { TouchRecipeRoot(c) }
        val hub = listOf("stove", "calendar", "new_recipe", "search", "grocery", "drawer", "rolodex")
        val seen = HashSet<String>()
        repeat(160) {
            rule.tick(50)
            hub.forEach { if (rule.highlighted(it)) seen += it }
        }
        assertEquals("every clickable object should briefly glow", hub.toSet(), seen)
        repeat(40) { rule.mainClock.advanceTimeBy(100) }
        hub.forEach { assertFalse("glow must fade ($it)", rule.highlighted(it)) }
        rule.onNodeWithTag("art:stove", useUnmergedTree = true).performClick()
        rule.mainClock.advanceTimeBy(60)
        assertTrue("tapped object glows", rule.highlighted("stove"))
    }

    @Test fun reducedMotionStillHighlightsButSoftly() {
        c = testContainer(ctx, fetcher, ocr, clock); c.prefs.setMotion(MotionPref.REDUCED)
        rule.mainClock.autoAdvance = false
        rule.setContent { TouchRecipeRoot(c) }
        var simultaneous = false
        repeat(60) { rule.tick(50); if (listOf("stove", "calendar", "rolodex").all { rule.highlighted(it) }) simultaneous = true }
        assertTrue("reduced motion uses one gentle simultaneous fade, no staggered sweep", simultaneous)
    }

    @Test fun glowCanBeSwitchedOff() {
        c = testContainer(ctx, fetcher, ocr, clock); c.prefs.setGlowGuide(false)
        rule.mainClock.autoAdvance = false
        rule.setContent { TouchRecipeRoot(c) }
        repeat(100) { rule.mainClock.advanceTimeBy(50); assertFalse(rule.highlighted("stove")) }
    }

    // ---------- import: URL, paste, share, offline ----------
    @Test fun importUrlThroughReviewToSave() {
        fetcher.pages["https://example.com/carbonara"] = FetchOutcome.Page(LD_PAGE, "https://example.com/carbonara")
        start(false); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.tapArt("url")
        rule.onNodeWithTag("url-field").performTextInput("example.com/carbonara"); rule.onNodeWithTag("url-import").performClick()
        // the page's own recipe data is complete: it opens for review at once
        rule.assertPage("Review and save"); assertTrue("nothing saved before review", recipes().isEmpty())
        rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara")
        rule.tapArt("save"); rule.assertPage("Imported Carbonara")
        val saved = recipes().single()
        assertEquals("https://example.com/carbonara", saved.sourceUrl); assertEquals(3, saved.ingredients.size); assertEquals(2, saved.directions.size); assertEquals(540, saved.directions[0].timerSeconds)
        assertNotNull("raw source preserved for later correction", runBlocking { c.repo.getRecipe(saved.id) }!!.rawSource)
    }

    @Test fun importPastedTextCorrectAndSave() {
        start(false); rule.tapArt("new_recipe"); rule.tapArt("text")
        rule.onNodeWithTag("text-field").performTextInput("Tomato Soup\nIngredients\n2 cups stock\n3 tomatoes\nDirections\n1. Simmer everything for 20 minutes.\n2. Blend until smooth.")
        rule.onNodeWithTag("text-import").performClick(); rule.waitTag("result-continue"); rule.onNodeWithTag("result-continue").performClick()
        rule.assertPage("Review and save")
        rule.onNodeWithTag("title-field").performTextReplacement("Corrected Tomato Soup")
        rule.tapArt("save"); rule.assertPage("Corrected Tomato Soup")
        val r = recipes().single()
        assertEquals(listOf("2 cups stock", "3 tomatoes"), r.ingredients.map { it.text }); assertEquals(2, r.directions.size)
    }

    @Test fun pastedTextOpensOnThePageToPickWordsAndMakeRecipeCarriesThemToTheReview() {
        start(false); c.prefs.setMarkupReview(true)
        rule.tapArt("new_recipe"); rule.tapArt("text")
        rule.onNodeWithTag("text-field").performTextInput("Tomato Soup\nIngredients\n2 cups stock\n3 tomatoes\nDirections\n1. Simmer everything for 20 minutes.\n2. Blend until smooth.")
        rule.onNodeWithTag("text-import").performClick()
        rule.waitTag("markup-pages"); rule.assertPage("Pick the words"); rule.onNodeWithTag("markup-box").assertExists(); rule.onNodeWithTag("markup-undo").assertExists(); rule.onNodeWithTag("markup-more").assertExists()
        rule.onNodeWithTag("markup-box").performClick()   // the box tool turns on and off
        rule.onNodeWithTag("markup-box").performClick()
        rule.onNodeWithTag("markup-more").performClick(); rule.waitTag("markup-make"); rule.onNodeWithTag("markup-make").performClick()
        rule.waitTag("result-continue"); rule.onNodeWithTag("result-continue").performClick()
        rule.assertPage("Review and save")
        rule.tapArt("save"); rule.assertPage("Tomato Soup")
        val r = recipes().single()
        assertEquals(listOf("2 cups stock", "3 tomatoes"), r.ingredients.map { it.text }); assertEquals(2, r.directions.size)
    }

    @Test fun skippingThePickerUsesTheAutomaticReading() {
        start(false); c.prefs.setMarkupReview(true)
        rule.tapArt("new_recipe"); rule.tapArt("text")
        rule.onNodeWithTag("text-field").performTextInput("Tomato Soup\nIngredients\n2 cups stock\n3 tomatoes\nDirections\n1. Simmer everything for 20 minutes.")
        rule.onNodeWithTag("text-import").performClick()
        rule.waitTag("markup-more"); rule.onNodeWithTag("markup-more").performClick(); rule.waitTag("markup-auto"); rule.onNodeWithTag("markup-auto").performClick()
        rule.waitTag("result-continue")
    }

    @Test fun browseOpensTheLinkSheetAndNoBarShowsWithoutADraft() { start(false); rule.tapArt("new_recipe"); rule.onAllNodesWithTag("waiting-bar", useUnmergedTree = true).assertCountEquals(0); rule.tapArt("browse"); rule.waitTag("browser-address"); rule.assertPage("Website") }   // the in-app browser, ready to pick the recipe's words on a page

    @Test fun androidShareStartsImportWithoutSaving() {
        fetcher.pages["https://example.com/carbonara"] = FetchOutcome.Page(LD_PAGE, "https://example.com/carbonara")
        start(false)
        c.pendingShare.value = c.importer.classify("Look at this! https://example.com/carbonara")
        rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara")
        assertNull(c.pendingShare.value)
        assertTrue(recipes().isEmpty())
    }

    @Test fun noNetworkShowsRetryThenRecovers() {
        start(false); rule.tapArt("new_recipe"); rule.tapArt("url")
        rule.onNodeWithTag("url-field").performTextInput("https://offline.example.com/x"); rule.onNodeWithTag("url-import").performClick()
        rule.waitTag("import-error"); rule.onNodeWithText("You seem to be offline").assertExists(); rule.onNodeWithText("Try again").assertExists()
        rule.onNodeWithText("Paste or type the recipe instead").assertExists()
        assertTrue(recipes().isEmpty())
        fetcher.pages["https://offline.example.com/x"] = FetchOutcome.Page(LD_PAGE, "https://offline.example.com/x")
        rule.onNodeWithText("Try again").performClick(); rule.assertPage("Review and save")
    }

    @Test fun blockedSiteOpensInTheInAppBrowserInstead() {
        fetcher.pages["https://blocked.example.com/x"] = FetchOutcome.Blocked(403, com.mundymorning.touchrecipe.data.WebWords.DECLINED)
        start(false); rule.tapArt("new_recipe"); rule.tapArt("url")
        rule.onNodeWithTag("url-field").performTextInput("https://blocked.example.com/x"); rule.onNodeWithTag("url-import").performClick()
        rule.waitTag("browser-address"); rule.onNodeWithTag("browser-done").assertExists()   // a real browser can show what a plain fetch is refused
    }

    /** A letter is missing in the address: it can be looked at and mended, instead of being tried again just as it is. */
    @Test fun anAddressThatLeadsNowhereCanBeMended() {
        fetcher.pages["https://example.com/chil"] = com.mundymorning.touchrecipe.data.WebWords.forStatus(404); fetcher.pages["https://example.com/chili"] = FetchOutcome.Page(LD_PAGE, "https://example.com/chili")
        start(false); rule.tapArt("new_recipe"); rule.tapArt("url")
        rule.onNodeWithTag("url-field").performTextInput("https://example.com/chil"); rule.onNodeWithTag("url-import").performClick()
        rule.waitTag("result-mend"); rule.onNodeWithText("Try again").assertDoesNotExist(); rule.onNodeWithTag("import-error").assertTextEquals(com.mundymorning.touchrecipe.data.WebWords.NO_PAGE); rule.shot("page_address_wrong"); rule.onNodeWithTag("result-mend").performClick()
        rule.waitTag("url-field"); rule.onNodeWithTag("url-field").assertTextContains("https://example.com/chil"); rule.onNodeWithTag("url-field").performTextReplacement("https://example.com/chili"); rule.onNodeWithTag("url-import").performClick(); rule.assertPage("Review and save")
    }

    @Test fun aPageWithoutRecipeDataOpensInTheBrowserToPickItsWords() {
        fetcher.pages["https://example.com/chili"] = FetchOutcome.Page("<html><head><title>Smoky Chili</title></head><body><h1>Smoky Chili</h1><p>Nobody ever wrote it down.</p></body></html>", "https://example.com/chili")
        start(false); rule.tapArt("new_recipe"); rule.tapArt("url")
        rule.onNodeWithTag("url-field").performTextInput("https://example.com/chili"); rule.onNodeWithTag("url-import").performClick()
        rule.waitTag("browser-address"); rule.onNodeWithTag("browser-box").assertExists(); rule.onNodeWithTag("browser-undo").assertExists()
        assertTrue(c.browser.request.value!!.url.contains("example.com/chili"))
    }

    // ---------- review editing ----------
    @Test fun reviewDynamicRowsValidationAndUndo() {
        start(false)
        c.importSession.draft.value = ImportDraft(Recipe(title = "", ingredients = emptyList(), directions = emptyList()), ImportMethod.TEXT, Confidence.LOW, emptyList())
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Review and save")
        rule.onNodeWithTag("ing-rows:row:0").assertExists(); rule.onNodeWithTag("dir-rows:row:0").assertExists()
        rule.onNodeWithTag("ing-rows:row:1").assertDoesNotExist()
        rule.tapArt("save"); rule.waitText("Add a title.")      // validation: clear message, nothing saved
        rule.tapArt("add_ingredient"); rule.onNodeWithTag("ing-rows:row:1").assertExists()
        rule.tapArt("add_direction"); rule.tapArt("add_direction"); rule.onNodeWithTag("dir-rows:row:2").assertExists()
        // type into the first ingredient, delete it through the accessibility action, undo
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("2 cups flour")
        val actions = rule.onNodeWithTag("ing-rows:row:0").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertTrue(actions.any { it.label == "Delete" } && actions.any { it.label == "Move down" })
        rule.runOnIdle { actions.first { it.label == "Delete" }.action() }
        rule.waitText("Removed ingredient 1"); rule.onNodeWithTag("ing-rows:row:1").assertDoesNotExist()
        rule.onNodeWithText("Undo").performClick(); rule.waitForIdle(); rule.onNodeWithTag("ing-rows:row:1").assertExists()
        // reorder through the accessibility action and renumber directions
        val move = rule.onNodeWithTag("ing-rows:row:0").fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move down" }
        rule.runOnIdle { move.action() }; rule.waitForIdle()
        assertEquals("2 cups flour", rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:1"))).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        rule.onNodeWithTag("dir-rows:row:2").assertExists()
    }

    @Test fun keyboardEnterOnLastRowAddsNextRow() {
        start(false); c.importSession.draft.value = ImportDraft(Recipe(title = "T"), ImportMethod.TEXT, Confidence.LOW, emptyList())
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Review and save")
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("1 egg")
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("\n"); rule.waitForIdle()
        rule.onNodeWithTag("ing-rows:row:1").assertExists()
    }

    @Test fun reviewSavesCorrectionsAndCategories() {
        start(false); c.importSession.draft.value = ImportDraft(sampleRecipe("n1", "Draft"), ImportMethod.HTML, Confidence.LOW, listOf(ImportWarning("directions", "Check directions."), ImportWarning("amounts", "Check an amount.")))
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Review and save")
        rule.onNodeWithTag("warn:directions").assertExists(); rule.onNodeWithTag("warn:ingredients").assertExists()   // an amount to look at is marked at the ingredients
        rule.tapArt("add_category"); rule.waitTag("custom-category-field")
        rule.onNodeWithTag("custom-category-field").performTextInput("Grandma Favorites"); rule.onNodeWithTag("custom-category-field").performImeAction()
        rule.waitUntil(20000) { rule.onNodeWithTag("custom-category-field").fetchSemanticsNode().config[SemanticsProperties.EditableText].text.isEmpty() }   // a fresh field is ready after Enter
        rule.waitText("Grandma Favorites")
        rule.onNodeWithTag("custom-category-field").performTextInput("grandma favorites"); rule.onNodeWithTag("custom-category-field").performImeAction()
        rule.waitText("already exists", substring = true)
        rule.onNodeWithText("Done").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Grandma Favorites").assertIsSelected()   // newly created custom category defaults to checked
        rule.tapArt("save"); rule.assertPage("Draft")
        val r = recipes().single { it.title == "Draft" }
        val cats = cats()
        assertTrue(r.categoryIds.any { id -> cats.first { it.id == id }.name == "Grandma Favorites" })
    }

    @Test fun customCategoryLimitIsEnforcedInTheUi() {
        start(false)
        runBlocking { repeat(50) { assertTrue(c.repo.addCustomCategory("Cat $it") is com.mundymorning.touchrecipe.core.categories.CategoryResult.Ok) } }
        c.importSession.draft.value = ImportDraft(Recipe(title = "T"), ImportMethod.TEXT, Confidence.LOW, emptyList())
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.tapArt("add_category"); rule.waitTag("custom-category-field")
        rule.onNodeWithText("Custom categories (50 of 50)").assertExists()
        rule.onNodeWithTag("custom-category-field").performTextInput("One more"); rule.onNodeWithTag("custom-category-field").performImeAction()
        rule.waitText("limit of 50", substring = true)
    }

    // ---------- detail ----------
    @Test fun servingScalingDoesNotCorruptTextAmounts() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("serv_inc"); rule.waitForIdle()
        assertEquals("5", rule.textOf("servings-value"))
        rule.onNodeWithText("1¼ lb spaghetti").assertExists(); rule.onNodeWithText("2½ tbsp olive oil").assertExists()
        rule.onNodeWithText("4 cloves garlic, minced").assertExists()
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasText("salt to taste")); rule.onNodeWithText("salt to taste").assertExists()   // text amounts stay untouched
        rule.onNodeWithTag("ingredient-list").performScrollToIndex(0)
        rule.tapArt("serv_dec"); rule.waitUntil(20000) { rule.textOf("servings-value") == "4" }; rule.tapArt("serv_dec"); rule.waitUntil(20000) { rule.textOf("servings-value") == "3" }
        rule.waitText("¾ lb spaghetti")   // 3 servings
    }

    @Test fun heartAndIngredientChecksPersist() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.waitTag("heart-glyph:off"); rule.tapArt("favorite"); rule.waitTag("heart-glyph:on")
        rule.clickTag("ingredient:i1")
        rule.waitUntil(20000) { rule.onAllNodesWithTag("ingredient:i1").fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.ToggleableState) == androidx.compose.ui.state.ToggleableState.On }
        rule.waitUntil(20000) { runBlocking { c.repo.getRecipe("r1") }!!.let { it.favorite && it.ingredients[0].checked } }   // persisted
    }

    @Test fun addToGroceryListFromDetail() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("grocery"); rule.waitText("Add to Grocery List"); rule.onNodeWithText("Add", useUnmergedTree = true).performClick()
        rule.waitText("to your list", substring = true)
        val items = c.shoppingList().live()
        assertTrue(items.any { it.label.startsWith("Spaghetti", true) }); assertTrue(items.size >= 4)
        assertTrue("every line remembers its recipe", items.all { row -> row.portions.all { it.mealOrigin?.recipeId == "r1" } })
    }

    // ---------- cook mode ----------
    @Test fun cookModeTimerStepsAndPersistence() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("cook"); rule.waitTag("step-number"); assertEquals("1", rule.textOf("step-number")); assertEquals("09:00", rule.textOf("clock-face"))
        startTimer()
        clock.now += 60_000; rule.mainClock.advanceTimeBy(600); rule.waitUntil(20000) { rule.textOf("clock-face") == "08:00" }
        rule.clickTag("timer-button"); rule.waitUntil(20000) { rule.textOf("timer-label") == "Resume timer" }
        clock.now += 120_000; rule.mainClock.advanceTimeBy(600); assertEquals("paused time does not elapse", "08:00", rule.textOf("clock-face"))
        rule.tapArt("next"); rule.waitUntil(20000) { rule.textOf("step-number") == "2" }
        rule.waitTag("other-timer:0")   // a started timer is never silently reset; it stays in sight while another step is on
        rule.onNodeWithTag("step-done").assertDoesNotExist()
        rule.tapArt("prev"); rule.waitUntil(20000) { rule.textOf("step-number") == "1" }; rule.onNodeWithTag("step-done").assertExists()   // completed state generated by code
        rule.tapArt("next"); rule.tapArt("next"); rule.waitUntil(20000) { rule.textOf("step-number") == "3" }
        // leave and come back: state kept
        rule.tapArt("back"); rule.assertPage("Spaghetti al Pomodoro"); rule.tapArt("cook"); rule.waitUntil(20000) { rule.onAllNodesWithTag("step-number").fetchSemanticsNodes().isNotEmpty() && rule.textOf("step-number") == "3" }
        val s = runBlocking { c.repo.cookSession("r1") }!!
        assertEquals(2, s.stepIndex); assertEquals(setOf(0, 1), s.completed)
    }

    @Test fun cookModeListsIngredientsNotStepsAndKeepsChosenServings() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("serv_inc"); rule.tapArt("serv_inc")   // 4 -> 6 servings on the recipe page
        rule.tapArt("cook"); rule.waitTag("cook-ingredients"); rule.waitTag("cook-ing:i1")
        rule.onNodeWithText("1½ lb spaghetti", useUnmergedTree = true).assertExists()   // amounts follow the servings chosen on the recipe
        rule.onNodeWithTag("step-list").assertDoesNotExist()                                // the steps are no longer repeated in the lower panel
        rule.clickTag("cook-ing:i1")
        rule.waitUntil(20000) { runBlocking { c.repo.getRecipe("r1") }!!.ingredients.first { it.id == "i1" }.checked }   // ticks are shared with the recipe page
    }

    @Test fun cookModeWithoutTimerAndFinish() {
        start(false); runBlocking { c.repo.saveRecipe(Recipe(id = "n", title = "No Timer", directions = listOf(Direction("a", "Stir."), Direction("b", "Serve.")))) }
        rule.tapArt("stove"); rule.waitText("No Timer"); rule.onNodeWithText("No Timer").performClick(); rule.waitTag("step-number")
        rule.onNodeWithTag("timer-add").assertExists(); rule.onNodeWithTag("timer-button").assertDoesNotExist(); rule.onNodeWithTag("clock-face").assertDoesNotExist()   // no timer on a step that doesn't need one
        rule.tapArt("next"); rule.waitUntil(20000) { rule.textOf("step-number") == "2" }
        rule.tapArt("next"); rule.waitText("All steps done"); rule.onNodeWithText("Finish").performClick(); rule.assertPage("Kitchen Hub")
        assertTrue(runBlocking { c.repo.cookSession("n") }!!.finished)
    }

    @Test fun timerFinishShowsTimesUp() {
        start(); runBlocking { c.repo.saveRecipe(Recipe(id = "q", title = "Quick", directions = listOf(Direction("a", "Wait 10 seconds.", timerSeconds = 10)))) }
        rule.tapArt("stove"); rule.waitText("Quick"); rule.onNodeWithText("Quick").performClick(); rule.waitTag("step-number")
        startTimer()
        clock.now += 11_000; rule.mainClock.advanceTimeBy(800); rule.waitText("Time’s up!")
    }

    private val bells get() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications.map { it.channelId }
    private val buzzed get() = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.os.Vibrator::class.java)).isVibrating
    private fun quickTimer() {
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        start(); runBlocking { c.repo.saveRecipe(Recipe(id = "q", title = "Quick", directions = listOf(Direction("a", "Wait 10 seconds.", timerSeconds = 10)))) }
        rule.tapArt("stove"); rule.waitText("Quick"); rule.onNodeWithText("Quick").performClick(); rule.waitTag("step-number"); startTimer(); assertEquals(listOf(COUNTING_CHANNEL), bells)
    }
    private fun later(ms: Long) { rule.mainClock.advanceTimeBy(ms); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) }

    /** The cook looks something up in another app meanwhile. The page behind it used to answer the bell, and the notification was gone before anyone could read it. */
    @Test fun aTimerThatEndsBehindAnotherAppRingsWithItsNotificationAndTheNotificationStays() {
        quickTimer(); rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        clock.now += 10_000; TimerAlarm.arrived(ctx, "q#0", clock.now) { {} }; assertEquals(listOf(BELL_CHANNEL), bells)
        later(3_000); assertEquals("it stays until someone looks", listOf(BELL_CHANNEL), bells); assertFalse(buzzed)
        clock.now += 3_000; rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.waitText("Time’s up!"); assertTrue("$bells", bells.isEmpty()); assertFalse("it does not ring a second time", buzzed)
    }

    /** On the page itself the bell rings there, without a notification flashing up on top of it. */
    @Test fun aTimerThatEndsOnItsOwnPageRingsThereAndOnlyThere() {
        quickTimer(); clock.now += 10_000; TimerAlarm.arrived(ctx, "q#0", clock.now) { {} }; assertEquals("left to the page", listOf(COUNTING_CHANNEL), bells)
        rule.mainClock.advanceTimeBy(800); rule.waitText("Time’s up!"); assertTrue(buzzed); later(3_000); assertTrue("$bells", bells.isEmpty())
    }

    // ---------- planner & grocery ----------
    private fun openPlanner() { start(); rule.tapArt("calendar"); rule.assertPage("Meal Planner") }
    private fun planned() = runBlocking { val w = c.selectedWeek.value; c.repo.mealsFor(w, w.plusDays(6)) }
    private fun await(check: () -> Boolean) = rule.waitUntil(20000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); check() }
    /** A sheet closes when its words are written down, a moment after the tap. */
    private fun gone(tag: String) = await { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
    private fun tap(tag: String, scroll: Boolean = false) { rule.waitTag(tag); val n = rule.onAllNodesWithTag(tag)[0]; if (scroll) n.performScrollTo(); n.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle() }

    @Test fun plannerHoldsSeveralDishesInEveryMealAndShopsForThem() {
        start(); runBlocking { c.repo.saveRecipe(sampleRecipe("r2", "Lentil Stew").copy(ingredients = listOf(Ingredient("x", "2 cloves garlic"), Ingredient("y", "1 cup lentils")))) }
        rule.tapArt("calendar"); rule.assertPage("Meal Planner")
        // two recipes and a written side in one dinner, added in one go
        tap("add:0:DINNER", scroll = true)
        tap("pick:r1"); tap("pick:r2")
        rule.onNodeWithTag("written-field").performTextInput("Garlic bread")
        tap("add-go")
        await { planned().size == 3 }
        assertEquals(listOf("DINNER"), planned().map { it.slot }.distinct())
        // breakfast and lunch on the same day
        tap("add:0:BREAKFAST", scroll = true); tap("quick:Leftovers"); await { planned().size == 4 }
        tap("add:0:LUNCH", scroll = true); tap("pick:r1"); tap("add-go"); await { planned().size == 5 }
        assertEquals(listOf("BREAKFAST", "LUNCH", "DINNER"), planned().map { it.slot }.distinct())
        rule.waitTag("dish:0:DINNER:2")
        // the basket: everything planned, combined on the shopping list
        tap("plan-shop"); tap("shop-go", scroll = true); shoppingOpened()
        val rows = c.shoppingList().live()
        assertEquals(rows.map { it.label }.toString(), 1, rows.count { it.label.startsWith("Garlic", true) })
        val garlic = rows.single { it.label.startsWith("Garlic", true) }
        assertEquals("lunch, and both dinners", 3, garlic.portions.size)
    }

    @Test fun plannerDishOptionsChangeMoveCopyAndRemoveWithUndo() {
        openPlanner()
        tap("add:1:DINNER", scroll = true); tap("pick:r1"); tap("add-go"); await { planned().size == 1 }
        val first = planned().single()
        fun options() { rule.onNodeWithContentDescription("Options for Spaghetti al Pomodoro").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitTag("dish-cooked") }
        options()
        tap("dish-servings:more", scroll = true); await { planned().single().servings == 5 }
        tap("dish-cooked", scroll = true); await { planned().single().cooked }
        tap("dish-move", scroll = true); tap("date:${c.selectedWeek.value.plusDays(3)}"); tap("slot:LUNCH"); tap("place-go", scroll = true)
        await { planned().single().let { it.slot == "LUNCH" && it.date != first.date } }
        options()
        tap("dish-leftovers", scroll = true); await { planned().size == 2 && planned().any { it.leftover } }
        rule.onAllNodesWithContentDescription("Options for Spaghetti al Pomodoro")[0].performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        tap("dish-remove", scroll = true); await { planned().size == 1 }
        rule.waitText("Removed", substring = true)   // an earlier message has an Undo of its own
        rule.waitText("Undo"); rule.onNodeWithText("Undo").performClick(); await { planned().size == 2 }
    }

    @Test fun plannerWeeksNotesMenusAndMonth() {
        openPlanner()
        val week = c.selectedWeek.value
        tap("add:2:DINNER", scroll = true); tap("pick:r1"); tap("add-go"); await { planned().size == 1 }
        // a note on the day
        rule.onNodeWithContentDescription("${Planner.dayLabel(week)} options").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); tap("day-note")
        rule.onNodeWithTag("note-field").performTextInput("Guests at six"); tap("note-save"); gone("note-field"); rule.waitText("Guests at six", substring = true)
        // save the week, go to the next one and use the menu there
        rule.onNodeWithContentDescription("Week options").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); tap("week-save", scroll = true)
        rule.onNodeWithTag("menu-name").performTextInput("School week"); tap("menu-save"); gone("menu-name")
        await { runBlocking { c.repo.menus().first().size == 1 } }
        rule.onNodeWithContentDescription("Next week").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); await { c.selectedWeek.value == week.plusWeeks(1) && planned().isEmpty() }
        rule.onNodeWithContentDescription("Week options").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); tap("week-menus", scroll = true); await { rule.onAllNodesWithTag("menu:School week").fetchSemanticsNodes().isNotEmpty() }; tap("menu:School week")
        await { planned().size == 1 }
        // month view shows both weeks and leads back to a day
        tap("view-month", scroll = true); rule.waitTag("month-grid")
        tap("month:${week.plusDays(2)}", scroll = true); await { c.selectedWeek.value == week }
        rule.waitTag("dish:2:DINNER:0")
    }

    @Test fun plannerFillsEmptyDinnersFromSavedRecipes() {
        openPlanner()
        tap("plan-autofill", scroll = true); rule.waitTag("fill-go")
        await { runCatching { rule.onNodeWithTag("fill-go").assertIsEnabled() }.isSuccess }
        tap("fill-go", scroll = true)
        await { planned().isNotEmpty() }
        assertTrue(planned().all { it.slot == "DINNER" && it.recipeId == "r1" })
    }

    @Test fun mealRemindersAreTurnedOnAndTimedFromThePlanner() {
        openPlanner()
        rule.onNodeWithContentDescription("Week options").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        tap("week-reminders", scroll = true)
        tap("remind:DINNER", scroll = true)
        await { c.prefs.reminders.value.keys.map { it.name } == listOf("DINNER") }
        tap("remind-time:DINNER", scroll = true); tap("time-ok")
        tap("remind:DINNER", scroll = true); await { c.prefs.reminders.value.isEmpty() }
    }

    /** Tapping a reminder can start the app cold: the planner opens once the opening screen is done. */
    @Test fun aReminderOpensThePlannerOnItsWeek() {
        c = testContainer(ctx, fetcher, ocr, clock)
        val day = java.time.LocalDate.now().plusWeeks(2)
        c.pendingRoute.value = "planner/$day"
        rule.setContent { TouchRecipeRoot(c) }
        rule.assertPage("Meal Planner")
        assertEquals(Planner.weekStart(day), c.selectedWeek.value)
    }

    @Test fun addFromRecipeThenOpenListShowsTheItems() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.tapArt("grocery"); rule.waitText("Add to Grocery List"); rule.onNodeWithText("Add", useUnmergedTree = true).performClick()
        rule.waitText("to your list", substring = true)
        rule.onNodeWithText("Open list").performClick(); shoppingOpened()
        assertTrue(c.shoppingList().live().size >= 4)
    }

    @Test fun settingsThemesAndCategoryManagement() {
        start(); rule.tapArt("drawer"); rule.tapArt("themes"); rule.assertPage("Themes")
        rule.onNodeWithTag("theme:DARK").performClick(); rule.waitForIdle(); assertEquals(ThemeMode.DARK, c.prefs.theme.value)
        rule.systemBack(); rule.tapArt("categories"); rule.assertPage("Category Management"); rule.waitText("Custom categories (0 of 50)")
        rule.onNodeWithTag("custom-category-field").performTextInput("Potluck Hits"); rule.onNodeWithTag("custom-category-field").performImeAction()
        rule.waitText("Custom categories (1 of 50)")
    }

    @Test fun converterAndToolsRender() {
        start(); rule.tapArt("drawer"); rule.tapArt("tools"); rule.assertPage("Timer & Tools")
        rule.onNodeWithText("Convert").performClick(); rule.waitTag("convert-result"); assertTrue(rule.textOf("convert-result").contains("236") || rule.textOf("convert-result").contains("237"))
        rule.onNodeWithText("Timer").performClick(); rule.waitTag("tool-timer")
        rule.onNodeWithTag("timer-name").performTextInput("Biscuits"); rule.onNodeWithText("5 min").performClick(); rule.onNodeWithText("10 min").performClick(); rule.waitForIdle()
        assertEquals(2, c.prefs.timers.value.size); assertEquals("Biscuits", c.prefs.timers.value[0].name); assertTrue(c.prefs.timers.value.all { it.endAtMs != null })
    }

    // ---------- 2026-11 major update: continuous pages ----------
    @Test fun longRecipeIsOneContinuousPageWithNothingCutOff() {
        start(false)
        val long = Recipe(id = "big", title = "A Sunday Feast With A Deliberately Long Title That Must Be Shown In Full Rather Than Cut Short", servings = 8,
            ingredients = (1..40).map { Ingredient("bi$it", "$it cups ingredient number $it") }, directions = (1..25).map { Direction("bd$it", "Step number $it: stir everything together well and keep going until it is done.") }, notes = "Closing note at the very end.")
        runBlocking { c.repo.saveRecipe(long) }
        rule.tapArt("rolodex"); rule.waitTag("recipe-card:big"); rule.clickTag("recipe-card:big"); rule.assertPage(long.title)
        rule.onNodeWithText(long.title).assertExists()   // the whole title, not an ellipsis
        // every ingredient and every direction is reachable by scrolling the one page; the buttons never leave the screen
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("ingredient:bi40")); rule.onNodeWithText("40 cups ingredient number 40").assertExists()
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("direction:bd25")); rule.onNodeWithText("Step number 25", substring = true).assertExists()
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("detail-notes")); rule.onNodeWithText("Closing note at the very end.").assertExists()
        rule.waitTag("art:cook"); rule.waitTag("art:grocery")
        // Cook Mode: all 25 steps in one scrolling page, any step can be made current, and Next still works
        rule.tapArt("cook"); rule.waitTag("step-number"); assertEquals("1", rule.textOf("step-number"))
        rule.onNodeWithTag("cook-scroll").performScrollToNode(hasTestTag("cook-step:24")); rule.onNodeWithTag("cook-step:24", useUnmergedTree = true).performClick()
        rule.waitUntil(20000) { rule.textOf("step-number") == "25" }
        rule.tapArt("prev"); rule.waitUntil(20000) { rule.textOf("step-number") == "24" }
        rule.waitUntil(20000) { runBlocking { c.repo.cookSession("big") }?.stepIndex == 23 }   // progress is saved as it happens
    }

    // ---------- 2026-11 major update: Recipe Rescue ----------
    private val messy = "Grandma's Biscuits\nServes 8\nIngredients\n2 cups flour\n1 tbsp WRONG LINE\n1/2 cup milk\nDirections\nMix the flour and the milk.\nBake for 15 minutes."

    @Test fun importCanBeSavedForLaterAndResumedFromUnfinishedRecipes() {
        start(false); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe")
        rule.tapArt("text"); rule.onNodeWithTag("text-field").performTextInput(messy); rule.onNodeWithTag("text-import").performClick()
        rule.waitTag("result-later"); rule.onNodeWithTag("result-later").performScrollTo().performClick()
        rule.waitUntil(20000) { c.drafts.count() == 1 }
        assertTrue("nothing is saved to the collection yet", recipes().isEmpty()); assertNull(c.importSession.draft.value)
        val d = c.drafts.all().single()
        assertEquals("Grandma's Biscuits", d.recipe.title); assertEquals(3, d.recipe.ingredients.size); assertEquals(SourceKind.TEXT, d.source.kind)
        assertTrue("the original text is kept with the draft", d.source.text.contains("1 tbsp WRONG LINE"))
        // it is listed, and opening it shows the original beside the recipe
        rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Unfinished Recipes")
        rule.waitTag("unfinished:${d.id}"); rule.onNodeWithTag("unfinished:${d.id}", useUnmergedTree = true).performClick(); rule.assertPage("Recipe Rescue")
        rule.waitTag("orig-lines"); rule.waitTag("rescue-editor"); rule.waitTag("orig-line:0")
    }

    @Test fun rescueRemovesWrongLinesTransfersFromTheOriginalUndoesAndSaves() {
        start(false)
        val draft = runBlocking { c.importer.import(com.mundymorning.touchrecipe.data.ImportInput.Text(messy)) }
        c.importSession.draft.value = draft
        val d = com.mundymorning.touchrecipe.ui.screens.draftFromImport(c)!!
        val wrong = d.recipe.ingredients[1].id
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick()
        rule.waitTag("unfinished:${d.id}"); rule.onNodeWithTag("unfinished:${d.id}", useUnmergedTree = true).performClick(); rule.assertPage("Recipe Rescue")
        // select mode: remove one wrong ingredient, everything else stays
        rule.clickTag("rescue-select"); rule.waitTag("select:$wrong"); rule.onNodeWithTag("select:$wrong", useUnmergedTree = true).performClick()
        rule.clickTag("rescue-remove-selected")
        rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.size == 2 }
        assertEquals(listOf("2 cups flour", "½ cup milk"), c.drafts.get(d.id)!!.recipe.ingredients.map { it.text }); assertEquals(2, c.drafts.get(d.id)!!.recipe.directions.size)
        // undo brings it back, redo removes it again
        rule.clickTag("rescue-undo"); rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.size == 3 }
        rule.clickTag("rescue-redo"); rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.size == 2 }
        // transfer two lines of the original into the ingredients, in order
        val lines = d.source.lines
        val a = lines.indexOf("2 cups flour"); val b = lines.indexOf("1/2 cup milk")
        rule.onNodeWithTag("orig-lines").performScrollToNode(hasTestTag("orig-line:$a")); rule.onNodeWithTag("orig-line:$a", useUnmergedTree = true).performClick()
        rule.onNodeWithTag("orig-lines").performScrollToNode(hasTestTag("orig-line:$b")); rule.onNodeWithTag("orig-line:$b", useUnmergedTree = true).performClick()
        rule.clickTag("transfer:ingredients")
        rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.size == 4 }
        assertEquals(listOf("2 cups flour", "½ cup milk", "2 cups flour", "1/2 cup milk"), c.drafts.get(d.id)!!.recipe.ingredients.map { it.text })
        // save: a new recipe with its original attached, and the draft is gone
        rule.clickTag("rescue-save"); rule.assertPage("Grandma's Biscuits")
        val saved = recipes().single()
        assertEquals(4, saved.ingredients.size); assertEquals(8, saved.servings); assertEquals(0, c.drafts.count())
        val kept = c.originals.forRecipe(saved.id)!!
        assertTrue("the original stays with the saved recipe", kept.source.text.contains("1 tbsp WRONG LINE"))
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("view-original")); rule.onNodeWithTag("view-original").assertExists()
    }

    /** Many compare a line with another app, and Android may close this one meanwhile. What stands in the line by then is kept, and the cursor is where it was. */
    @Test fun aLineBeingWrittenInRecipeRescueIsKeptWhenTheAppIsPutAway() {
        start(false); c.importSession.draft.value = runBlocking { c.importer.import(com.mundymorning.touchrecipe.data.ImportInput.Text(messy)) }; val d = com.mundymorning.touchrecipe.ui.screens.draftFromImport(c)!!
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick()
        rule.waitTag("unfinished:${d.id}"); rule.onNodeWithTag("unfinished:${d.id}", useUnmergedTree = true).performClick(); rule.assertPage("Recipe Rescue")
        fun line(words: String) = rule.onNode(hasSetTextAction() and hasText(words, substring = true))
        fun stored() = com.mundymorning.touchrecipe.data.DraftStore(ctx).get(d.id)!!.recipe.ingredients[0].text
        line("2 cups flour").performTextReplacement("2 cups of rye flour"); rule.waitForIdle(); line("rye flour").performSemanticsAction(SemanticsActions.SetSelection) { it(7, 7, false) }; rule.waitForIdle(); assertEquals("2 cups flour", stored())
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); assertEquals("2 cups of rye flour", stored())
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.waitForIdle(); line("rye flour").assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, androidx.compose.ui.text.TextRange(7)))
        rule.clickTag("rescue-undo"); rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.get(0)?.text == "2 cups flour" }; line("2 cups flour").assertExists()
    }

    @Test fun rescueStartFreshKeepsChosenFieldsAndQuestionsSurviveSaving() {
        start(false)
        c.importSession.draft.value = runBlocking { c.importer.import(com.mundymorning.touchrecipe.data.ImportInput.Text(messy)) }
        val d = com.mundymorning.touchrecipe.ui.screens.draftFromImport(c)!!
        // a question on one ingredient, written the way the editor does it
        c.drafts.save(com.mundymorning.touchrecipe.core.rescue.Rescue.addHelp(com.mundymorning.touchrecipe.core.rescue.RescueState(d), d.recipe.ingredients[2].id, "Ask Mom whether this says 1 cup or 1/2 cup.").draft)
        rule.tapArt("new_recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick()
        rule.waitTag("unfinished:${d.id}"); rule.onNodeWithText("1 question for the family", substring = true).assertExists()
        rule.onNodeWithTag("unfinished:${d.id}", useUnmergedTree = true).performClick(); rule.assertPage("Recipe Rescue")
        rule.onNodeWithTag("rescue-editor").performScrollToNode(hasTestTag("help-flag:${d.recipe.ingredients[2].id}")); rule.waitTag("help-flag:${d.recipe.ingredients[2].id}")
        // Start Fresh, keeping the title
        rule.clickTag("rescue-more"); rule.clickTag("rescue-fresh"); rule.waitTag("fresh-keep:f:title"); rule.onNodeWithTag("fresh-keep:f:title", useUnmergedTree = true).performClick(); rule.clickTag("fresh-confirm")
        rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.isEmpty() == true }
        val cleared = c.drafts.get(d.id)!!
        assertEquals("Grandma's Biscuits", cleared.recipe.title); assertTrue(cleared.recipe.directions.isEmpty()); assertNull(cleared.recipe.servings)
        assertTrue("the original is untouched by Start Fresh", cleared.source.text.contains("2 cups flour")); assertEquals(1, cleared.openQuestions)
        // an empty recipe cannot be saved by accident
        rule.clickTag("rescue-save"); rule.waitText("Add at least one ingredient", substring = true); assertTrue(recipes().isEmpty())
        // undo restores everything, then it saves with the open question attached
        rule.clickTag("rescue-undo"); rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.ingredients?.size == 3 }
        rule.clickTag("rescue-save"); rule.assertPage("Grandma's Biscuits")
        val saved = recipes().single()
        assertEquals(1, c.originals.forRecipe(saved.id)!!.helpNotes.count { !it.resolved })
        rule.waitTag("detail-questions"); rule.onNodeWithText("Ask Mom whether this says 1 cup or 1/2 cup.", substring = true).assertExists()
    }

    /** A card is looked at closely with two fingers or a double tap; both must reach it through everything that lies over it. */
    @Test fun theOriginalPictureCanBeLookedAtClosely() {
        start()
        val page = c.originals.saveBytes(jpegBytes(), "jpg")!!
        assertTrue(c.originals.link("r1", com.mundymorning.touchrecipe.core.model.OriginalSource(SourceKind.IMAGE, files = listOf(page), text = "3 tomatoes"), emptyList()))
        rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("view-original")); rule.clickTag("view-original"); rule.assertPage("Original"); rule.waitTag("orig-image"); rule.waitTag("orig-zoom")
        fun says(state: String) = rule.onNodeWithTag("orig-zoom").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))
        says("Whole picture")
        rule.onNodeWithTag("orig-zoom").performTouchInput { pinch(center - androidx.compose.ui.geometry.Offset(30f, 0f), center - androidx.compose.ui.geometry.Offset(300f, 0f), center + androidx.compose.ui.geometry.Offset(30f, 0f), center + androidx.compose.ui.geometry.Offset(300f, 0f)) }; rule.waitForIdle(); says("Enlarged")
        rule.onNodeWithTag("orig-zoom").performTouchInput { doubleClick(center) }; rule.waitForIdle(); says("Whole picture")
        rule.onNodeWithTag("orig-zoom").performTouchInput { doubleClick(center) }; rule.waitForIdle(); says("Enlarged")
    }

    /** A card that is only a picture, with its words typed beside it, leaves nothing behind when its stored copy is removed. */
    @Test fun aCardWithoutTextCanBeRemoved() {
        start()
        val page = c.originals.saveBytes(jpegBytes(), "jpg")!!
        assertTrue(c.originals.link("r1", com.mundymorning.touchrecipe.core.model.OriginalSource(SourceKind.IMAGE, files = listOf(page)), emptyList()))
        rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("view-original")); rule.clickTag("view-original"); rule.assertPage("Original"); rule.waitTag("orig-image")
        rule.clickTag("original-remove"); rule.waitText("Remove the stored original?"); rule.onNodeWithText("Remove").performClick()
        rule.waitText("No original here"); rule.waitText("The stored copy is removed"); assertFalse(c.originals.exists(page)); assertNull(c.originals.forRecipe("r1"))
    }

    @Test fun whoOnlyLooksAtARecipeInRecipeRescueLeavesNothingUnfinished() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        fun repair() { rule.clickTag("detail-more"); rule.clickTag("detail-rescue"); rule.assertPage("Recipe Rescue"); rule.waitTag("rescue-select"); assertEquals(1, c.drafts.count()) }
        repair(); rule.clickTag("rescue-back"); rule.assertPage("Spaghetti al Pomodoro"); rule.waitUntil(20000) { c.drafts.count() == 0 }
        repair(); rule.clickTag("rescue-later"); rule.assertPage("Spaghetti al Pomodoro"); rule.tick(1500); assertEquals("put aside on purpose", 1, c.drafts.count())
        repair(); rule.clickTag("rescue-back"); rule.assertPage("Spaghetti al Pomodoro"); rule.tick(1500); assertEquals("and it stays there when it is only looked at again", 1, c.drafts.count())
        repair(); rule.clickTag("rescue-select"); rule.clickTag("rescue-all-steps"); rule.clickTag("rescue-remove-selected"); rule.clickTag("rescue-back"); rule.assertPage("Spaghetti al Pomodoro"); rule.tick(1500)
        assertTrue("what was changed is kept", c.drafts.all().single().recipe.directions.isEmpty())
    }

    /** A change that was begun in the editor and put aside looks as untouched as a recipe that is only looked at: its two times are the same. But its words are nowhere else. */
    @Test fun aChangeThatWasPutAsideIsNotTakenForOneThatWasOnlyLookedAt() {
        start(); val page = c.originals.saveBytes(jpegBytes(), "jpg")!!; val card = OriginalSource(SourceKind.IMAGE, files = listOf(page), text = "3 tomatoes"); assertTrue(c.originals.link("r1", card, listOf(HelpNote("h1", "recipe", "Which basil?"))))
        c.editor.save(OpenEdit("r1", sampleRecipe("r1", "Grandma Rose Spaghetti", categories = listOf("b_lunch")), "Grandma Rose", savedAt = clock.now)); assertTrue(c.editor.setAside()); val d = c.drafts.all().single(); assertEquals(d.createdAt, d.updatedAt)
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Unfinished Recipes")
        fun open() { rule.waitTag("unfinished:${d.id}"); rule.onNodeWithTag("unfinished:${d.id}", useUnmergedTree = true).performClick(); rule.assertPage("Recipe Rescue"); rule.waitTag("rescue-select"); rule.waitTag("orig-image") }   // the recipe's own card lies beside it
        open(); rule.clickTag("rescue-back"); rule.assertPage("Unfinished Recipes"); rule.tick(1500); assertEquals("looked at and left: it waits with its words", "Grandma Rose Spaghetti", c.drafts.get(d.id)?.recipe?.title)
        // weeks go by, and the recipe gets a heart, stars and a memory meanwhile
        runBlocking { c.repo.editRecipe("r1") { it.copy(favorite = true, rating = 5, family = FamilyStory(memories = listOf(Memory("m1", "2026-12-25", "Snow outside.")))) } }
        open(); rule.clickTag("rescue-save"); rule.waitText("Update the saved recipe?"); rule.onNodeWithText("Update").performClick(); rule.waitText("Recipe updated"); rule.assertPage("Grandma Rose Spaghetti")
        val r = runBlocking { c.repo.getRecipe("r1") }!!; assertEquals(listOf("b_lunch"), r.categoryIds); assertEquals(true to 5, r.favorite to r.rating); assertEquals("Snow outside.", r.family!!.memories.single().text)
        assertEquals("its card is still its card", card, c.originals.forRecipe("r1")!!.source); assertEquals("Which basil?", c.originals.forRecipe("r1")!!.helpNotes.single().text); assertEquals(0, c.drafts.count())
    }

    /** One tap on "Start over" lies right beside the one that only hides the message. */
    @Test fun startingOverCanBeTakenBackAlsoWhenThePageWasLeft() {
        start(); c.editor.save(OpenEdit("r1", sampleRecipe("r1", "Grandma Rose Spaghetti", categories = listOf("b_dinner")), "Grandma Rose", savedAt = clock.now))
        fun reads(title: String) { rule.waitTag("title-field"); rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); runCatching { rule.onNodeWithTag("title-field").assertTextContains(title) }.isSuccess } }
        rule.runOnUiThread { c.pendingRoute.value = "detail/r1" }; rule.assertPage("Spaghetti al Pomodoro"); rule.clickTag("detail-more"); rule.onNodeWithText("Edit details").performClick(); rule.assertPage("Edit recipe"); reads("Grandma Rose Spaghetti")
        rule.clickTag("start-over"); reads("Spaghetti al Pomodoro"); rule.waitText("Undo"); rule.onNodeWithText("Undo").performClick(); reads("Grandma Rose Spaghetti"); rule.waitUntil(20000) { c.editor.find("r1")?.recipe?.title == "Grandma Rose Spaghetti" }
        rule.tick(1000); rule.clickTag("start-over"); reads("Spaghetti al Pomodoro"); rule.waitText("Undo"); rule.systemBack(); rule.assertPage("Spaghetti al Pomodoro"); rule.onNodeWithText("Undo").performClick(); rule.assertPage("Edit recipe"); reads("Grandma Rose Spaghetti")
    }

    /** A message belongs to what was done, not to the page it was done on: it stays long enough to be read, although that page closes. */
    @Test fun whatIsSaidWhenAPageClosesCanBeRead() {
        start(); fun stays(text: String) { rule.waitText(text); rule.tick(1200); rule.onNodeWithText(text, useUnmergedTree = true).assertExists() }
        rule.runOnUiThread { c.pendingRoute.value = "detail/r1" }; rule.assertPage("Spaghetti al Pomodoro"); rule.clickTag("detail-more"); rule.onNodeWithText("Edit details").performClick(); rule.assertPage("Edit recipe"); rule.waitTag("title-field")
        rule.onNodeWithTag("title-field").performTextReplacement("Spaghetti for Sundays"); rule.tapArt("save"); stays("Saved"); rule.assertPage("Spaghetti for Sundays"); rule.tick(5000)
        rule.clickTag("detail-more"); rule.clickTag("detail-rescue"); rule.assertPage("Recipe Rescue"); rule.clickTag("rescue-later"); stays("Kept in Unfinished recipes"); rule.assertPage("Spaghetti for Sundays"); assertEquals(1, c.drafts.count())
    }

    @Test fun savedRecipeCanBeRepairedAndUpdatesOnlyAfterConfirmation() {
        start(); rule.tapArt("rolodex"); rule.waitTag("recipe-card:r1"); rule.clickTag("recipe-card:r1"); rule.assertPage("Spaghetti al Pomodoro")
        rule.clickTag("detail-more"); rule.clickTag("detail-rescue"); rule.assertPage("Recipe Rescue")
        val d = c.drafts.all().single(); assertEquals("r1", d.recipeId)
        rule.clickTag("rescue-select"); rule.clickTag("rescue-all-steps"); rule.clickTag("rescue-remove-selected")
        rule.waitUntil(20000) { c.drafts.get(d.id)?.recipe?.directions?.isEmpty() == true }
        assertEquals("the saved recipe is not touched while it is being repaired", 3, runBlocking { c.repo.getRecipe("r1") }!!.directions.size)
        rule.clickTag("rescue-save"); rule.waitText("Update the saved recipe?"); rule.onNodeWithText("Update").performClick(); rule.assertPage("Spaghetti al Pomodoro")
        val r = runBlocking { c.repo.getRecipe("r1") }!!
        assertTrue(r.directions.isEmpty()); assertEquals("ingredients, categories and the rest are kept", sampleRecipe("r1").ingredients.size to listOf("b_dinner"), r.ingredients.size to r.categoryIds)
        assertEquals(1, recipes().size); assertEquals(0, c.drafts.count())
    }
}
