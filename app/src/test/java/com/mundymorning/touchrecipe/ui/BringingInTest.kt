package com.mundymorning.touchrecipe.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.CopiedLink
import com.mundymorning.touchrecipe.data.FetchOutcome
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.ui.screens.isWhole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Every way a recipe can come in that does not depend on somebody else's web page. */
@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class BringingInTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val ocr = FakeOcr()
    private lateinit var c: AppContainer
    private fun start() { c = testContainer(ctx, ocr = ocr); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe") }
    private fun recipes() = runBlocking { c.repo.recipes().first() }

    @Test fun aRecipeCanBeWrittenByHandFromABlankCard() {
        start(); rule.tapArt("text"); rule.clickTag("write-blank"); rule.assertPage("New recipe")
        rule.onNodeWithTag("title-field").performTextInput("Porch Lemonade")
        rule.onNodeWithTag("review-scroll").performScrollToNode(hasTestTag("ing-rows:row:0")); rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("6 lemons")
        rule.tapArt("save"); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); recipes().isNotEmpty() }
        assertEquals("Porch Lemonade" to listOf("6 lemons"), recipes().single().let { it.title to it.ingredients.map { i -> i.text } })
        assertNull("nothing may be left waiting after saving", c.editor.open.value)
    }

    @Test fun whatIsStillOpenIsOfferedOnTheImportPage() {
        start(); rule.tapArt("text"); rule.clickTag("write-blank"); rule.assertPage("New recipe")
        rule.onNodeWithTag("title-field").performTextInput("Half a Pie")
        rule.systemBack(); rule.clickTag("keep-for-later")
        rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); rule.waitText("Half a Pie")
        rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick()
        rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); rule.onAllNodesWithText("Half a Pie", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("nothing may be saved by itself", recipes().isEmpty())
    }

    @Test fun carryingOnWithACardOpensThatCardEvenWhileAnImportWaits() {
        start(); rule.tapArt("text"); rule.clickTag("write-blank"); rule.assertPage("New recipe"); rule.onNodeWithTag("title-field").performTextInput("Half a Pie"); rule.systemBack(); rule.clickTag("keep-for-later"); rule.assertPage("Import Recipe")
        rule.runOnUiThread { c.importSession.draft.value = ImportDraft(Recipe(title = "Porch Lemonade", ingredients = listOf(Ingredient(text = "6 lemons"))), ImportMethod.JSON_LD, Confidence.HIGH) }
        rule.waitText("Porch Lemonade"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.waitTag("unfinished-waiting"); rule.clickTag("unfinished-open")
        rule.waitTag("title-field"); rule.onNodeWithTag("title-field").assertTextContains("Half a Pie")
        assertEquals("the import waits in the list", listOf("Porch Lemonade"), c.drafts.all().map { it.recipe.title }); assertNull(c.importSession.draft.value)
    }

    @Test fun aCardNobodyCanReadIsKeptAndTypedInWhileItStaysInView() {
        start(); ocr.text = ""
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Image(fileUri(ctx, "card.jpg", jpegBytes())) }
        rule.waitTag("result-keep-card"); rule.waitText("We couldn’t import that"); rule.clickTag("result-keep-card")
        rule.assertPage("Review and save"); rule.waitTag("original-peek")
        rule.onNodeWithTag("review-scroll").performScrollToNode(hasTestTag("title-field")); rule.onNodeWithTag("title-field").performTextInput("Rose's Biscuits")
        rule.onNodeWithTag("review-scroll").performScrollToNode(hasTestTag("ing-rows:row:0")); rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("2 cups flour")
        rule.tapArt("save"); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); recipes().isNotEmpty() }
        val r = recipes().single(); val o = c.originals.forRecipe(r.id)
        assertEquals("Rose's Biscuits", r.title); assertNotNull("the card itself must stay with the recipe", o)
        assertEquals(SourceKind.IMAGE, o!!.source.kind); assertTrue(o.source.files.isNotEmpty() && o.source.files.all { c.originals.exists(it) })
    }

    // ---- the web address comes first ----

    private val pie = "https://example.com/pie?x=1"
    private val clock = TestClock()
    /** Copies text the way a phone does: [mime] says what it is, and the phone writes down when. */
    private fun copy(text: String, mime: String = "x-chrome/link", at: Long = clock.now) {
        val clip = ClipData(ClipDescription("url", arrayOf(mime, "text/plain")), ClipData.Item(text))
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        ReflectionHelpers.callInstanceMethod<Unit>(ctx.getSystemService(ClipboardManager::class.java).primaryClipDescription!!, "setTimestamp", ReflectionHelpers.ClassParameter.from(Long::class.javaPrimitiveType, at))
    }
    private fun kitchen() { c = testContainer(ctx, fetcher = FakeFetcher().apply { pages[pie] = FetchOutcome.Page(LD_PAGE, pie) }, ocr = ocr, clock = clock) }

    @Test fun whatWasCopiedIsPastedAndBroughtInWithOneTouch() {
        kitchen(); copy("Look at this! $pie so good", "text/html"); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe")
        rule.tapArt("url"); rule.waitTag("url-field"); rule.onNodeWithText("Paste and bring it in").performClick()
        rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara"); assertTrue("nothing is saved by itself", recipes().isEmpty())
    }

    /** An unsaved recipe is never left without a question, not even in the fifth of a second in which its page is still opening. */
    @Test fun whoGoesBackAtOnceIsAskedAndLosesNothing() {
        kitchen(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe")
        fun there(page: String) = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, page)).fetchSemanticsNodes().size
        rule.tapArt("url"); rule.waitTag("url-field"); rule.onNodeWithTag("url-field").performTextReplacement(pie); rule.waitForIdle()
        rule.mainClock.autoAdvance = false; rule.onNodeWithTag("url-import").performClick()
        val until = System.currentTimeMillis() + 25_000; while (there("Review and save") == 0 && System.currentTimeMillis() < until) { rule.tick(16); Thread.sleep(2) }
        assertEquals("the review page is only just opening, over the import page", listOf(1, 1), listOf(there("Review and save"), there("Import Recipe")))
        rule.systemBack(); rule.mainClock.autoAdvance = true
        rule.waitText("Leave without saving?"); rule.clickTag("keep-for-later"); rule.assertPage("Import Recipe")
        rule.waitTag("waiting-bar"); rule.waitText("Still being written"); rule.waitText("Imported Carbonara"); assertTrue("nothing is saved by itself", recipes().isEmpty())
    }

    @Test fun withNothingToPasteTheSheetSaysWhatToDo() {
        start(); rule.tapArt("url"); rule.waitTag("url-field"); rule.clickTag("url-import"); rule.waitText("Nothing is copied yet. Copy the address in your browser first.")
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "two cups of flour"))
        rule.clickTag("url-import"); rule.waitText("What you copied is not a web address."); assertTrue(c.importSession.draft.value == null)
        rule.onNodeWithTag("url-field").performTextReplacement("example.com/pie"); rule.waitForIdle(); rule.onNodeWithText("Bring in the recipe").assertExists()
    }

    @Test fun aCopiedAddressIsOfferedOnTheCounterAndOnlyOnce() {
        kitchen(); copy(pie); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.waitText("You copied a web address"); rule.waitText("Bring in its recipe?")
        rule.clickTag("counter-note"); rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara")
        rule.tapArt("save"); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); recipes().isNotEmpty() }
        assertEquals("the page stays with the recipe", pie, recipes().single().sourceUrl); assertNotNull(c.copied.since()); assertEquals("used once is enough", c.copied.since(), c.prefs.copiedSeen.value)
        rule.assertPage("Imported Carbonara"); rule.runOnUiThread { c.pendingRoute.value = "import" }; rule.assertPage("Import Recipe"); rule.waitForIdle(); rule.onAllNodesWithText("You copied a web address", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun onlyAWebAddressCopiedJustNowIsOffered() {
        kitchen()
        copy(pie, at = clock.now - 31 * 60_000); assertNull("half an hour ago is not now", c.copied.since())
        copy("two cups of flour", "text/html"); assertNull(c.copied.since())
        copy(pie, at = clock.now - 60_000); assertEquals(clock.now - 60_000, c.copied.since())
        assertEquals(pie, CopiedLink.addressIn("Look ($pie), it is good")); assertNull(CopiedLink.addressIn("example")); assertNull(CopiedLink.addressIn("http://"))
        assertTrue(CopiedLink.isJustAnAddress("Look at this! $pie")); assertFalse(CopiedLink.isJustAnAddress("Pie\n2 cups flour\n1 cup butter\nBake it well for an hour at 350 degrees and let it cool\n$pie"))
    }

    @Test fun anAddressPastedAsTextIsOpenedAsAPage() {
        kitchen(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe")
        rule.tapArt("text"); rule.waitTag("text-field"); rule.waitTag("use-address"); rule.onNodeWithTag("text-field").performTextInput(pie); rule.clickTag("text-import"); rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara")
    }

    @Test fun anImportNobodyLookedOverIsKeptWhenAnotherOneStarts() {
        kitchen(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub")
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Text("Porch Lemonade\nIngredients\n6 lemons\n1 cup sugar\nDirections\n1. Squeeze the lemons.\n2. Stir in the sugar.") }; rule.waitTag("result-continue"); rule.waitText("Porch Lemonade")
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Url(pie) }; val said = "“Porch Lemonade” is kept under Unfinished recipes"; rule.waitText(said); rule.tick(1200); rule.onNodeWithText(said, useUnmergedTree = true).assertExists(); rule.assertPage("Review and save")
        assertEquals(listOf("Porch Lemonade"), c.drafts.all().map { it.recipe.title }); assertEquals("Imported Carbonara", c.importSession.draft.value!!.recipe.title)
    }

    @Test fun thePageReadASecondTimeReplacesItsFirstReading() {
        kitchen(); val vm = com.mundymorning.touchrecipe.ui.screens.ImportViewModel(c); var turn = 0
        fun read() { val now = ++turn; vm.start(ImportInput.Url(pie)); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); vm.ui.value is com.mundymorning.touchrecipe.ui.screens.ImportUi.Done && c.importSession.draft.value != null }; assertTrue("$now", c.drafts.all().isEmpty()) }
        read(); read(); vm.start(ImportInput.Text("Porch Lemonade\nIngredients\n6 lemons\nDirections\n1. Squeeze the lemons."))
        rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); c.importSession.draft.value?.recipe?.title == "Porch Lemonade" }; assertEquals(listOf("Imported Carbonara"), c.drafts.all().map { it.recipe.title }); assertEquals("Imported Carbonara", vm.movedAside.value)
    }

    @Test fun anImportSurvivesTheAppBeingClosedBeforeItIsLookedOver() {
        kitchen(); val card = runBlocking { c.importer.import(ImportInput.Text("Porch Lemonade\nIngredients\n6 lemons\nDirections\n1. Squeeze the lemons.")) }
        c.importSession.photoFile = "kept.jpg"; c.importSession.draft.value = card
        val file = java.io.File(ctx.filesDir, "editor/import.json"); rule.waitUntil(5000) { file.isFile && file.length() > 100 }
        val again = testContainer(ctx, clock = clock); assertEquals("Porch Lemonade", again.importSession.draft.value!!.recipe.title); assertEquals("kept.jpg", again.importSession.photoFile); assertEquals(card, again.importSession.draft.value)
        assertTrue("its picture is not tidied away", runBlocking { "kept.jpg" in again.housekeeping.photosInUse() })
        again.importSession.clear(); rule.waitUntil(5000) { !file.exists() }; assertNull(testContainer(ctx, clock = clock).importSession.draft.value)
    }

    @Test fun aPageOpenInTheBrowserIsReadWithoutFetchingItAgain() {
        val f = FakeFetcher(); c = testContainer(ctx, fetcher = f, clock = clock)
        val d = runBlocking { c.importer.fromPage(pie, LD_PAGE) }; assertTrue(d.isWhole()); assertEquals(0, f.calls); assertEquals(pie, d.source.url)
        assertEquals("the page is kept as the original", LD_PAGE, c.originals.file(d.source.files.single()).readText())
        assertFalse(runBlocking { c.importer.fromPage(pie, "<html><body><h1>Pie</h1></body></html>") }.isWhole())
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.runOnUiThread { c.pendingShare.value = ImportInput.Page(pie, LD_PAGE) }; rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Imported Carbonara"); assertEquals(0, f.calls)
    }

    // ---- whatever was begun is kept ----

    private fun share(words: String) = rule.runOnUiThread { c.pendingShare.value = ImportInput.Text(words) }
    private val lemonade = "Porch Lemonade\nIngredients\n6 lemons\n1 cup sugar\nDirections\n1. Squeeze the lemons.\n2. Stir in the sugar."
    private val rice = "Fried Rice\nIngredients\n1 cup rice\n2 eggs\nDirections\n1. Cook the rice.\n2. Fry it with the eggs."
    private fun waitFor(what: () -> Boolean) = rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); what() }

    /** While the words of one recipe are being picked, another one is shared from elsewhere: the first waits as it was picked, and the page of the second one opens. */
    @Test fun whatIsBeingPickedIsKeptWhenSomethingElseIsShared() {
        kitchen(); c.prefs.setMarkupReview(true); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); share(lemonade); rule.waitTag("markup-pages")
        assertEquals("what was read is kept from the first moment", "Porch Lemonade", c.importSession.draft.value!!.recipe.title)
        rule.clickTag("markup-more"); rule.clickTag("markup-type"); rule.onNodeWithTag("markup-type-field").performTextInput("1 sprig of mint"); rule.onNodeWithText("Add").performClick(); rule.waitForIdle()
        share(rice); rule.waitText("“Porch Lemonade” is kept under Unfinished recipes"); waitFor { c.markup.request.value?.recipe?.title == "Fried Rice" }; rule.waitTag("markup-pages")
        val kept = c.drafts.all().single().recipe; assertEquals("Porch Lemonade", kept.title); assertTrue("with the line added by hand: $kept", "mint" in kept.toString())
        rule.clickTag("markup-more"); rule.clickTag("markup-make"); rule.clickTag("result-continue"); rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Fried Rice"); rule.tapArt("save"); rule.assertPage("Fried Rice")
        assertEquals(listOf("Fried Rice"), recipes().map { it.title }); assertEquals(1, c.drafts.count()); assertNull(c.importSession.draft.value)
    }

    /** The same when that page lies under another one: it does not come back on top by itself, and nothing of it is dropped. */
    @Test fun aPageOfWordsThatWasLeftOpenIsNotInTheWay() {
        kitchen(); c.prefs.setMarkupReview(true); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); share(lemonade); rule.waitTag("markup-pages")
        rule.runOnUiThread { c.pendingRoute.value = "planner" }; rule.assertPage("Meal Planner"); share(rice); waitFor { c.markup.request.value?.recipe?.title == "Fried Rice" }; rule.waitTag("markup-pages")
        assertEquals(listOf("Porch Lemonade"), c.drafts.all().map { it.recipe.title }); assertEquals("Fried Rice", c.importSession.draft.value!!.recipe.title)
    }

    /** Somebody looks around in the app's browser, finds the recipe elsewhere and shares it: that is what opens, and the browser does not come back. */
    @Test fun theBrowserMakesRoomForWhatIsShared() {
        kitchen(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.tapArt("browse"); rule.waitTag("browser-address"); rule.assertPage("Website")
        share(rice); rule.waitTag("result-continue"); rule.waitForIdle(); assertNull(c.browser.request.value); rule.onAllNodesWithTag("browser-address", useUnmergedTree = true).assertCountEquals(0)
        rule.clickTag("result-continue"); rule.assertPage("Review and save"); rule.onNodeWithTag("title-field").assertTextContains("Fried Rice"); assertEquals(0, c.drafts.count())
    }

    @Test fun whoLeavesThePageOfWordsOnPurposeLeavesNothingWaiting() {
        kitchen(); c.prefs.setMarkupReview(true); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); share(lemonade); rule.waitTag("markup-pages")
        rule.clickTag("markup-back"); rule.waitText("Leave without making a recipe?"); rule.onNodeWithText("Leave").performClick(); rule.assertPage("Import Recipe"); rule.tick(1000)
        assertNull(c.importSession.draft.value); assertNull(c.markup.request.value); assertEquals(0, c.drafts.count()); rule.onAllNodesWithTag("waiting-bar", useUnmergedTree = true).assertCountEquals(0); rule.onAllNodesWithTag("import-result", useUnmergedTree = true).assertCountEquals(0)
    }

    private class Camera : ActivityResultRegistryOwner {
        private var asked = -1
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) { asked = requestCode }
        }
        fun takesAPhoto() { assertTrue("the camera was opened", asked >= 0); assertTrue(activityResultRegistry.dispatchResult(asked, true)); asked = -1 }
    }

    /** Phones short of memory close the app while the camera is open. The photo, the page before it, and that it is a handwritten card are still known when it comes back. */
    @Test fun aPhotoIsNotLostWhenAndroidClosesTheAppWhileTheCameraIsOpen() {
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.CAMERA)
        val camera = Camera(); val app = StateRestorationTester(rule); c = testContainer(ctx, ocr = ocr); app.setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides camera) { TouchRecipeRoot(c) } }
        rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.tapArt("scan"); rule.clickTag("scan-hand"); rule.clickTag("scan-camera")
        app.emulateSavedInstanceStateRestore(); rule.assertPage("Import Recipe"); rule.runOnUiThread { camera.takesAPhoto() }; rule.waitText("Got the card")
        rule.clickTag("camera-add"); app.emulateSavedInstanceStateRestore(); rule.assertPage("Import Recipe"); rule.runOnUiThread { camera.takesAPhoto() }; rule.waitText("2 pages taken"); rule.onNodeWithText("Start typing").assertExists()
    }

    @Test fun whatWasTypedToBeSortedIsStillThereAfterAndroidClosedTheApp() {
        val app = StateRestorationTester(rule); c = testContainer(ctx, ocr = ocr); app.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.tapArt("text"); rule.waitTag("text-field")
        rule.onNodeWithTag("text-field").performTextInput("Grandma's long recipe\n2 cups flour"); rule.waitForIdle(); app.emulateSavedInstanceStateRestore(); rule.waitTag("text-field")
        rule.onNodeWithTag("text-field").assert(hasText("Grandma's long recipe", substring = true)); rule.clickTag("text-import"); rule.waitTag("result-continue"); rule.waitForIdle(); rule.onAllNodesWithTag("text-field").assertCountEquals(0)
    }

    @Test fun pastedTextIsNotDroppedByAnAccidentalSwipe() {
        start(); rule.tapArt("text"); rule.waitTag("text-field")
        rule.onNodeWithTag("text-field").performTextInput("Grandma's long recipe that took a while to type into this field")
        rule.sheetBack(); rule.waitText("Close without keeping this text?")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("text-field").assert(hasText("Grandma's long recipe", substring = true))
    }
}
