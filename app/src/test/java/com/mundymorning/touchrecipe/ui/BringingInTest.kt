package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.ImportInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    @Test fun aCardNobodyCanReadIsKeptAndTypedInWhileItStaysInView() {
        start(); ocr.text = ""
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Image(fileUri(ctx, "card.jpg", jpegBytes())) }
        rule.waitTag("result-keep-card"); rule.waitText("We couldn't import that"); rule.clickTag("result-keep-card")
        rule.assertPage("Review and save"); rule.waitTag("original-peek")
        rule.onNodeWithTag("review-scroll").performScrollToNode(hasTestTag("title-field")); rule.onNodeWithTag("title-field").performTextInput("Rose's Biscuits")
        rule.onNodeWithTag("review-scroll").performScrollToNode(hasTestTag("ing-rows:row:0")); rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ing-rows:row:0"))).performTextInput("2 cups flour")
        rule.tapArt("save"); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); recipes().isNotEmpty() }
        val r = recipes().single(); val o = c.originals.forRecipe(r.id)
        assertEquals("Rose's Biscuits", r.title); assertNotNull("the card itself must stay with the recipe", o)
        assertEquals(SourceKind.IMAGE, o!!.source.kind); assertTrue(o.source.files.isNotEmpty() && o.source.files.all { c.originals.exists(it) })
    }

    @Test fun aWebAddressIsFoundInsideCopiedWords() {
        start(); (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("", "Look at this! https://example.com/pie?x=1 so good"))
        rule.tapArt("url"); rule.waitTag("url-field"); rule.onNodeWithText("Paste").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("url-field").assert(hasText("https://example.com/pie?x=1"))
    }

    @Test fun pastedTextIsNotDroppedByAnAccidentalSwipe() {
        start(); rule.tapArt("text"); rule.waitTag("text-field")
        rule.onNodeWithTag("text-field").performTextInput("Grandma's long recipe that took a while to type into this field")
        rule.sheetBack(); rule.waitText("Close without keeping this text?")
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("text-field").assert(hasText("Grandma's long recipe", substring = true))
    }
}
