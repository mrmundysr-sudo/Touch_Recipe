package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.core.image.Pt
import com.mundymorning.touchrecipe.core.image.Quad
import com.mundymorning.touchrecipe.ui.art.Glyph
import com.mundymorning.touchrecipe.ui.art.LightPaper
import com.mundymorning.touchrecipe.ui.art.LocalPaper
import com.mundymorning.touchrecipe.ui.art.PaintedButton
import com.mundymorning.touchrecipe.ui.art.Tone
import com.mundymorning.touchrecipe.ui.art.largeText
import com.mundymorning.touchrecipe.ui.components.Chip
import com.mundymorning.touchrecipe.ui.components.WholeScreen
import com.mundymorning.touchrecipe.ui.components.namedForTests
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlin.math.roundToInt

/** Moves corner [i] of a four-cornered outline. In [rectangle] mode the two neighbouring corners follow, so the outline stays upright. */
fun moveCorner(pts: List<Offset>, i: Int, dx: Float, dy: Float, rectangle: Boolean): List<Offset> {
    val out = pts.toMutableList()
    val p = Offset((pts[i].x + dx).coerceIn(0f, 1f), (pts[i].y + dy).coerceIn(0f, 1f))
    out[i] = p
    if (rectangle) {
        // corners run clockwise from the top-left: each shares its x with one neighbour and its y with the other
        val sameX = intArrayOf(3, 2, 1, 0)[i]; val sameY = intArrayOf(1, 0, 3, 2)[i]
        out[sameX] = Offset(p.x, out[sameX].y); out[sameY] = Offset(out[sameY].x, p.y)
    }
    return out
}

/**
 * The manual crop: the picture with four corner handles. Used to mark a card's corners for straightening (free corners) and
 * to cut the dish photo out of a page (an upright rectangle). The picture shown is never changed; [onApply] receives the outline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CropDialog(
    bmp: Bitmap, initial: Quad, title: String, hint: String, rectangle: Boolean, offerSharpen: Boolean,
    onFindEdges: (() -> Quad?)? = null, onApply: (Quad, Boolean) -> Unit, onDismiss: () -> Unit,
) {
    var pts by remember(bmp) { mutableStateOf(initial.points.map { Offset(it.x, it.y) }) }
    var sharpen by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun set(q: Quad) { pts = q.points.map { Offset(it.x, it.y) } }
    WholeScreen(onDismiss, dark = true) { CompositionLocalProvider(LocalPaper provides LightPaper) {
        Surface(Modifier.namedForTests().fillMaxSize().semantics { paneTitle = title }.testTag("crop-tool"), color = Color(0xFF2A2118)) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // in the largest letters the hint says enough, and the picture needs the room
                if (!largeText) Text(title, Modifier.fillMaxWidth().semantics { heading() }, color = Color(0xFFFFF8EC), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text(note ?: hint, Modifier.fillMaxWidth().padding(top = 3.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("crop-note"), color = Color(0xFFE9D8B7), fontSize = 15.sp, lineHeight = 20.sp)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp)) {
                    val k = minOf(constraints.maxWidth.toFloat() / bmp.width, constraints.maxHeight.toFloat() / bmp.height)
                    val wPx = (bmp.width * k).coerceAtLeast(1f); val hPx = (bmp.height * k).coerceAtLeast(1f)
                    val density = LocalDensity.current
                    val half = with(density) { 24.dp.roundToPx() }
                    Box(Modifier.align(Alignment.Center).size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })) {
                        Image(remember(bmp) { bmp.asImageBitmap() }, "The picture being cropped", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Canvas(Modifier.fillMaxSize()) {
                            for (i in 0 until 4) {
                                val a = pts[i]; val b = pts[(i + 1) % 4]
                                drawLine(Color(0xFFFFD23F), Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), strokeWidth = 3.dp.toPx())
                            }
                        }
                        for (i in 0 until 4) {
                            Box(
                                Modifier.offset { IntOffset((pts[i].x * wPx).roundToInt() - half, (pts[i].y * hPx).roundToInt() - half) }.size(48.dp)
                                    .systemGestureExclusion()   // a corner near the edge of the screen is pulled, and Android does not take that for "back"
                                    .pointerInput(i, rectangle, wPx, hPx) { detectDragGestures { change, drag -> change.consume(); pts = moveCorner(pts, i, drag.x / wPx, drag.y / hPx, rectangle) } }
                                    .semantics {
                                        contentDescription = listOf("Top left", "Top right", "Bottom right", "Bottom left")[i] + " corner"
                                        // dragging is nothing for a screen reader or a switch: the same in small steps
                                        customActions = listOf("left" to Offset(-0.03f, 0f), "right" to Offset(0.03f, 0f), "up" to Offset(0f, -0.03f), "down" to Offset(0f, 0.03f)).map { (way, by) -> CustomAccessibilityAction("Move $way") { pts = moveCorner(pts, i, by.x, by.y, rectangle); true } }
                                    }.testTag("crop-corner:$i"),
                                contentAlignment = Alignment.Center,
                            ) { Box(Modifier.size(24.dp).clip(CircleShape).background(Color(0xFFFFD23F)).border(2.dp, Color.Black, CircleShape)) }
                        }
                    }
                }
                // in one row all this was wider than a phone, and nothing was left of "Use this" at its end
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        PaintedButton("Whole picture", { set(Quad.FULL); note = null }, Modifier.testTag("crop-whole"), Tone.SAGE, minHeight = 48.dp, fontSize = 15.sp, padding = 10.dp)
                        if (onFindEdges != null) PaintedButton("Find edges", {
                            val q = onFindEdges(); if (q != null) set(q)
                            note = if (q != null) "Edges found. Drag a corner if one is off." else "No clear edges were found. Drag the corners to the card yourself."
                        }, Modifier.testTag("crop-find"), Tone.SAGE, minHeight = 48.dp, fontSize = 15.sp, padding = 10.dp)
                        if (offerSharpen) Chip("Sharpen", sharpen, { sharpen = !sharpen }, Modifier.testTag("crop-sharpen"))
                    }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PaintedButton("Cancel", onDismiss, Modifier.weight(1f).fillMaxHeight().testTag("crop-cancel"), Tone.PAPER)
                        PaintedButton("Use this", { onApply(Quad(Pt(pts[0].x, pts[0].y), Pt(pts[1].x, pts[1].y), Pt(pts[2].x, pts[2].y), Pt(pts[3].x, pts[3].y)), sharpen) }, Modifier.weight(1.3f).fillMaxHeight().testTag("crop-apply"), icon = Glyph.Check)
                    }
                }
            }
        }
    } }
}
