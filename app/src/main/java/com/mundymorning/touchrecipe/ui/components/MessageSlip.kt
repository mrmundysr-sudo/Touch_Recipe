package com.mundymorning.touchrecipe.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.ui.art.*
import kotlin.math.abs

/**
 * A short message on a slip of green paper. A flick in any direction takes it away. Its words stop growing at one and a half
 * times their size, so at the largest text a message never lies over half the page while it can still be read.
 */
@Composable
fun MessageSlip(data: SnackbarData, modifier: Modifier = Modifier) {
    val p = paperNow; val d = LocalDensity.current; val say = data.visuals
    var x by remember(data) { mutableFloatStateOf(0f) }; var y by remember(data) { mutableFloatStateOf(0f) }
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.5f))) {
        Row(
            modifier.padding(horizontal = 14.dp).widthIn(max = 520.dp).graphicsLayer { translationX = x; translationY = y; alpha = 1f - (maxOf(abs(x), abs(y)) / (260.dp.toPx())).coerceIn(0f, 0.8f) }
                .pointerInput(data) { val far = 56.dp.toPx(); detectDragGestures(onDragEnd = { if (abs(x) > far || abs(y) > far / 2) data.dismiss() else { x = 0f; y = 0f } }, onDragCancel = { x = 0f; y = 0f }) { change, by -> change.consume(); x += by.x; y += by.y } }
                .painted(p.green, seed = 5, corner = 12.dp, lift = 5.dp).heightIn(min = 52.dp).padding(start = 18.dp, end = 4.dp).testTag("message"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(say.message, Modifier.weight(1f, fill = false).padding(vertical = 10.dp).padding(end = if (say.actionLabel == null && !say.withDismissAction) 14.dp else 6.dp), color = p.onGreen, fontSize = 16.sp, lineHeight = 21.sp)
            say.actionLabel?.let { InkLink(it, { data.performAction() }, icon = if (it == "Undo") Glyph.Undo else null, color = if (p.dark) p.onGreen else LightPaper.butter, size = 17.sp) }
            if (say.withDismissAction) IconButtonBox("Dismiss", Glyph.Close, p.onGreen, iconSize = 18.dp) { data.dismiss() }
        }
    }
}
