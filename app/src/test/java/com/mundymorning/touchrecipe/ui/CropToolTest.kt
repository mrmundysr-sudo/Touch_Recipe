package com.mundymorning.touchrecipe.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.image.Quad
import com.mundymorning.touchrecipe.core.image.Region
import com.mundymorning.touchrecipe.ui.screens.CropDialog
import com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Straightening a photographed card by hand. All the buttons used to stand in one row that was wider than a phone: nothing was left of "Use this" at its end. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h720dp-xhdpi")
class CropToolTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun straighten(name: String) {
        val screen = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics; val dp = screen.density; var used: Pair<Quad, Boolean>? = null; var closed = 0
        val card = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(236, 220, 190)) }
        rule.setContent { TouchRecipeTheme { CropDialog(card, Region(0.1f, 0.1f, 0.9f, 0.9f).toQuad(), "Straighten and crop", "Drag the four corners onto the corners of the card or page. The photo as you took it is kept unchanged.", rectangle = false, offerSharpen = true, onFindEdges = { null }, onApply = { q, sharp -> used = q to sharp }, onDismiss = { closed++ }) } }
        rule.waitTag("crop-apply"); rule.shot("crop_$name"); nothingUntold(rule.untold("Straightening a card, $name"))
        fun box(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        for (tag in listOf("crop-whole", "crop-find", "crop-sharpen", "crop-cancel", "crop-apply")) box(tag).let { assertTrue("$tag $it on ${screen.widthPixels}", it.width >= 64 * dp && it.height >= 44 * dp && it.left >= 0 && it.right <= screen.widthPixels && it.bottom <= screen.heightPixels) }
        val picture = rule.onNodeWithContentDescription("The picture being cropped").fetchSemanticsNode().boundsInRoot; assertTrue("the picture is ${picture.height / dp} dp high", picture.height >= 170 * dp)
        rule.onNodeWithTag("crop-find").performClick(); rule.waitText("No clear edges were found. Drag the corners to the card yourself.")
        rule.onNodeWithTag("crop-whole").performClick(); rule.onNodeWithTag("crop-sharpen").performClick().assertIsSelected()
        // one corner without dragging, as a screen reader offers it, and one pulled with a finger
        val ways = rule.onNodeWithTag("crop-corner:0").fetchSemanticsNode().config[SemanticsActions.CustomActions]; assertEquals(listOf("Move left", "Move right", "Move up", "Move down"), ways.map { it.label })
        rule.runOnIdle { ways[1].action(); ways[3].action() }; rule.onNodeWithTag("crop-corner:2").performTouchInput { swipe(center, center - Offset(60 * dp, 80 * dp)) }; rule.waitForIdle()
        rule.onNodeWithTag("crop-apply").performClick(); rule.waitForIdle(); val (q, sharp) = used ?: error("“Use this” did nothing")
        assertTrue(sharp); assertEquals(0.03f, q.tl.x, 0.001f); assertEquals(0.03f, q.tl.y, 0.001f); assertEquals(1f, q.tr.x, 0f); assertTrue("$q", q.br.x < 0.95f && q.br.y < 0.95f); assertEquals(0, closed)
        rule.onNodeWithTag("crop-cancel").performClick(); rule.waitForIdle(); assertEquals(1, closed)
    }

    @Test fun everyButtonHasItsRoomOnANarrowPhone() = straighten("narrow")
    @Test @Config(fontScale = 2.0f) fun everyButtonHasItsRoomInTheLargestLetters() = straighten("largest")
}
