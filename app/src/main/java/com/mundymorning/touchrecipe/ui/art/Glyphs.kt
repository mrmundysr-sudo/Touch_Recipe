package com.mundymorning.touchrecipe.ui.art

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's own icons, drawn as if inked with one pen. Drawn shapes never depend on which symbols a phone's font has,
 * and unlike letters they keep their size and stay centred when someone turns the text size up.
 */
object Glyph {
    private fun ink(name: String, line: String = "", fill: String = "", width: Float = 1.8f): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (fill.isNotEmpty()) addPath(addPathNodes(fill), fill = SolidColor(Color.Black))
            if (line.isNotEmpty()) addPath(addPathNodes(line), stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()
    }
    private fun dot(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"
    private fun ring(x: Float, y: Float, r: Float) = dot(x, y, r)
    private const val HEART = "M12 20.2C6.2 16.1 3.2 12.9 3.2 9.1C3.2 6.4 5.2 4.5 7.7 4.5C9.4 4.5 11 5.4 12 6.9C13 5.4 14.6 4.5 16.3 4.5C18.8 4.5 20.8 6.4 20.8 9.1C20.8 12.9 17.8 16.1 12 20.2Z"
    private const val STAR = "M12 3.4L14.6 8.9L20.6 9.7L16.2 13.9L17.3 19.9L12 17L6.7 19.9L7.8 13.9L3.4 9.7L9.4 8.9Z"

    val Back by ink("Back", "M19 12.1C14.5 11.8 9.6 11.9 5.2 12 M11 5.8L5 12L11.2 18.3")
    val Forward by ink("Forward", "M5 12.1C9.5 11.8 14.4 11.9 18.8 12 M13 5.8L19 12L12.8 18.3")
    val Up by ink("Up", "M12 19V5.4 M6 11L12 5L18 11.2")
    val Down by ink("Down", "M12 5V18.6 M6 13L12 19L18 12.8")
    val Chevron by ink("Chevron", "M9.4 5.4L16 12L9.4 18.6")
    val ChevronLeft by ink("ChevronLeft", "M14.6 5.4L8 12L14.6 18.6")
    val ChevronDown by ink("ChevronDown", "M5.4 9.4L12 16L18.6 9.4")
    val ChevronUp by ink("ChevronUp", "M5.4 14.6L12 8L18.6 14.6")
    val Rows by ink("Rows", "M8.6 6.2H20 M8.6 12H20 M8.6 17.8H20 M4.2 6.2H4.4 M4.2 12H4.4 M4.2 17.8H4.4", width = 2f)
    val Close by ink("Close", "M6.2 6.2L17.8 17.8M17.8 6.2L6.2 17.8")
    val More by ink("More", fill = dot(5.2f, 12f, 1.7f) + dot(12f, 12f, 1.7f) + dot(18.8f, 12f, 1.7f))
    val MoreVertical by ink("MoreVertical", fill = dot(12f, 5.2f, 1.7f) + dot(12f, 12f, 1.7f) + dot(12f, 18.8f, 1.7f))
    val Heart by ink("Heart", HEART)
    val HeartFull by ink("HeartFull", HEART, HEART)
    val Star by ink("Star", STAR, width = 1.5f)
    val StarFull by ink("StarFull", STAR, STAR, width = 1.5f)
    val Plus by ink("Plus", "M12 5.2V18.8M5.2 12H18.8", width = 2.1f)
    val Minus by ink("Minus", "M5.2 12H18.8", width = 2.1f)
    val Check by ink("Check", "M4.8 12.8L9.8 17.8C12 13.6 15.2 9.6 19.6 6.2", width = 2.3f)
    val Pencil by ink("Pencil", "M4.4 19.6L5.6 15.2L15.8 5C16.6 4.2 17.9 4.2 18.7 5L19 5.3C19.8 6.1 19.8 7.4 19 8.2L8.8 18.4L4.4 19.6Z M14 6.8L17.2 10")
    val Grip by ink("Grip", fill = dot(9f, 6f, 1.5f) + dot(15f, 6f, 1.5f) + dot(9f, 12f, 1.5f) + dot(15f, 12f, 1.5f) + dot(9f, 18f, 1.5f) + dot(15f, 18f, 1.5f))
    val Camera by ink("Camera", "M4 8.4C4 7.4 4.7 6.7 5.6 6.7H8L9.4 4.7H14.6L16 6.7H18.4C19.3 6.7 20 7.4 20 8.4V17.3C20 18.3 19.3 19 18.4 19H5.6C4.7 19 4 18.3 4 17.3Z" + ring(12f, 12.7f, 3.5f))
    val Picture by ink("Picture", "M4.4 5.2H19.6V18.8H4.4Z M4.6 16L9.2 11.2L13 15.2L15.4 12.8L19.4 16.8" + ring(15.6f, 8.7f, 1.1f))
    val Timer by ink("Timer", ring(12f, 13.6f, 6.8f) + "M12 10V13.6L14.4 15.2 M9.9 3.4H14.1 M12 3.4V6.6 M17.8 6.8L19.2 8.2")
    val Clock by ink("Clock", ring(12f, 12f, 8.2f) + "M12 7.4V12L15.2 14")
    val Pot by ink("Pot", "M5 11H19V16.4C19 18.2 17.7 19.6 16 19.6H8C6.3 19.6 5 18.2 5 16.4Z M3.8 11H20.2 M6.2 10.8C6.6 8.6 9 7.4 12 7.4C15 7.4 17.4 8.6 17.8 10.8 M12 7.2V5.6 M10.6 5.4H13.4 M2.6 13.6H4.8 M19.2 13.6H21.4")
    val PotFull by ink("PotFull", "M3.8 11H20.2 M2.6 13.6H4.8 M19.2 13.6H21.4 M10.6 5.4H13.4 M12 5.6V7.4", "M5 12H19V16.4C19 18.2 17.7 19.6 16 19.6H8C6.3 19.6 5 18.2 5 16.4Z M6.2 10.2C6.6 8.2 9 7 12 7C15 7 17.4 8.2 17.8 10.2Z")
    val ForkKnife by ink("ForkKnife", "M7.2 11V20.4 M4.6 3.8V8.4C4.6 10 5.7 11 7.2 11C8.7 11 9.8 10 9.8 8.4V3.8 M7.2 3.8V8 M16.4 20.4V13.4C14.8 13.2 14.2 11.6 14.2 9.4C14.2 6.6 15.2 4.4 16.6 3.8V13.4")
    val People by ink("People", ring(9f, 8f, 3.2f) + "M3.4 19.4C3.4 16 5.8 13.8 9 13.8C12.2 13.8 14.6 16 14.6 19.4 M15.6 5.2C17.2 5.4 18.4 6.6 18.4 8.2C18.4 9.8 17.2 10.9 15.8 11.1 M17 14.1C19.2 14.6 20.6 16.6 20.6 19.4")
    val Leaf by ink("Leaf", "M5 19.6C4.4 11.4 9.6 5 19.6 4.4C20 13.8 14.4 19 7.2 17.4 M5 19.6C7.4 14.4 11 10.8 15 8.8")
    val Globe by ink("Globe", ring(12f, 12f, 8.2f) + "M4 12H20 M12 3.8C9.6 6 8.5 8.8 8.5 12C8.5 15.2 9.6 18 12 20.2 M12 3.8C14.4 6 15.5 8.8 15.5 12C15.5 15.2 14.4 18 12 20.2")
    val Speaker by ink("Speaker", "M4.4 9.6H7.6L12 5.8V18.2L7.6 14.4H4.4Z M15 9.2C16.4 10.8 16.4 13.2 15 14.8 M17.6 6.6C20.4 9.6 20.4 14.4 17.6 17.4")
    val Mic by ink("Mic", "M12 3.8C10.5 3.8 9.3 5 9.3 6.5V11.4C9.3 12.9 10.5 14.1 12 14.1C13.5 14.1 14.7 12.9 14.7 11.4V6.5C14.7 5 13.5 3.8 12 3.8Z M6.2 11.2C6.2 14.6 8.8 17 12 17C15.2 17 17.8 14.6 17.8 11.2 M12 17V20.2 M9 20.2H15")
    val Repeat by ink("Repeat", "M5.2 12.4C5 8.4 8 5.4 12 5.4C14.8 5.4 17 6.8 18.6 9 M18.9 4.8V9.2H14.5 M18.8 11.6C19 15.6 16 18.6 12 18.6C9.2 18.6 7 17.2 5.4 15 M5.1 19.2V14.8H9.5")
    val Play by ink("Play", "M8 5.4L18.4 12L8 18.6Z", "M8 5.4L18.4 12L8 18.6Z")
    val Pause by ink("Pause", "M8.4 5.8V18.2 M15.6 5.8V18.2", width = 3.2f)
    val Bag by ink("Bag", "M5.6 8.6H18.4L19.4 19.8H4.6Z M8.8 11V7.6C8.8 5.4 10.2 4 12 4C13.8 4 15.2 5.4 15.2 7.6V11")
    val Share by ink("Share", "M12 14.6V4 M7.8 7.8L12 3.6L16.2 7.8 M7 11.4H5V20H19V11.4H17")
    val Print by ink("Print", "M7.4 8.6V4H16.6V8.6 M7.4 16.8H5.4C4.6 16.8 4 16.2 4 15.4V10C4 9.2 4.6 8.6 5.4 8.6H18.6C19.4 8.6 20 9.2 20 10V15.4C20 16.2 19.4 16.8 18.6 16.8H16.6 M7.4 13.4H16.6V20.2H7.4Z")
    val Trash by ink("Trash", "M4.8 7.2H19.2 M9.4 7V4.6H14.6V7 M6.4 7.4L7.3 19.8H16.7L17.6 7.4 M10.2 11V16.2 M13.8 11V16.2")
    val History by ink("History", "M4.6 10.2C5.4 6.6 8.4 4.2 12 4.2C16.4 4.2 19.8 7.6 19.8 12C19.8 16.4 16.4 19.8 12 19.8C8.8 19.8 6.2 18 4.9 15.4 M4.2 5.6L4.6 10.4L9.2 9.8 M12 8V12.4L15 14.2")
    val Search by ink("Search", ring(10.6f, 10.6f, 6.2f) + "M15.4 15.4L20.2 20.2")
    val Filter by ink("Filter", "M4.4 7H19.6 M7.2 12H16.8 M10 17H14")
    val Calendar by ink("Calendar", "M4.8 6.2H19.2V19.8H4.8Z M4.8 10.4H19.2 M8.6 4V7.8 M15.4 4V7.8")
    val Quill by ink("Quill", "M4.8 20.2C6.6 13 11.2 6.4 19.8 3.8C20 9.6 17 14.6 9.6 15.8 M9 12.6L13.8 12.2")
    val Book by ink("Book", "M12 6.6C10.2 5.2 7.6 4.8 4.2 5V18.4C7.6 18.2 10.2 18.6 12 20C13.8 18.6 16.4 18.2 19.8 18.4V5C16.4 4.8 13.8 5.2 12 6.6Z M12 6.6V20")
    val Card by ink("Card", "M3.8 6H20.2V18.2H3.8Z M6.6 9.4H14 M6.6 12.4H17.4 M6.6 15.2H12.6")
    val Lock by ink("Lock", "M6.2 10.8H17.8V19.8H6.2Z M8.6 10.6V8C8.6 5.8 10 4.2 12 4.2C14 4.2 15.4 5.8 15.4 8V10.6 M12 14.2V16.4")
    val Unlock by ink("Unlock", "M6.2 10.8H17.8V19.8H6.2Z M8.6 10.6V7.6C8.6 5.4 10 4 12 4C13.6 4 14.8 5 15.2 6.4 M12 14.2V16.4")
    val Shield by ink("Shield", "M12 3.6L18.8 6V11.4C18.8 15.6 16.2 18.8 12 20.4C7.8 18.8 5.2 15.6 5.2 11.4V6Z M9 12L11.2 14.2L15.2 9.6")
    val Folder by ink("Folder", "M3.8 6.2H9.6L11.4 8.4H20.2V18.8H3.8Z")
    val Copies by ink("Copies", "M8.4 8H19.4V20H8.4Z M5 16V4.4H15.6")
    val Note by ink("Note", "M6 4.2H14.8L18.4 7.8V19.8H6Z M9 9.6H13 M9 12.8H15.4 M9 16H15.4")
    val Bell by ink("Bell", "M6.2 16.6C7.6 15.2 7.6 13.6 7.6 11C7.6 8 9.4 5.8 12 5.8C14.6 5.8 16.4 8 16.4 11C16.4 13.6 16.4 15.2 17.8 16.6Z M12 5.6V4 M10.2 19.2C10.6 20 11.2 20.4 12 20.4C12.8 20.4 13.4 20 13.8 19.2")
    val Help by ink("Help", ring(12f, 12f, 8.2f) + "M9.4 9.8C9.4 8.2 10.5 7.2 12 7.2C13.5 7.2 14.6 8.2 14.6 9.6C14.6 11.6 12 11.8 12 13.8 M12 16.7V16.8")
    val Info by ink("Info", ring(12f, 12f, 8.2f) + "M12 11V16.4 M12 7.7V7.8")
    val Warn by ink("Warn", "M12 4.4L20.4 19.2H3.6Z M12 10V14.2 M12 16.6V16.7")
    val Scale by ink("Scale", "M5 19.4H19 M12 19.2V16 M5.4 11.4C5.4 14.2 8.2 16 12 16C15.8 16 18.6 14.2 18.6 11.4Z M7.6 11.2C7.6 8.4 9.4 6.4 12 6.4C14.6 6.4 16.4 8.4 16.4 11.2 M12 11.2L13.8 8.8")
    val Eye by ink("Eye", "M3.4 12C5.4 8.4 8.4 6.4 12 6.4C15.6 6.4 18.6 8.4 20.6 12C18.6 15.6 15.6 17.6 12 17.6C8.4 17.6 5.4 15.6 3.4 12Z" + ring(12f, 12f, 2.6f))
    val Undo by ink("Undo", "M8.6 5.2L4.6 9.2L8.6 13.2 M4.8 9.2H14C17.2 9.2 19.4 11.2 19.4 14C19.4 16.8 17.2 18.8 14 18.8H9.4")
    val Link by ink("Link", "M10 13.8C8.6 12.4 8.6 10.4 10 9L13.2 5.8C14.6 4.4 16.8 4.4 18.2 5.8C19.6 7.2 19.6 9.4 18.2 10.8L16.6 12.4 M14 10.2C15.4 11.6 15.4 13.6 14 15L10.8 18.2C9.4 19.6 7.2 19.6 5.8 18.2C4.4 16.8 4.4 14.6 5.8 13.2L7.4 11.6")
    val Pin by ink("Pin", "M12 20.6C8.2 16.4 6 13 6 10C6 6.4 8.6 4 12 4C15.4 4 18 6.4 18 10C18 13 15.8 16.4 12 20.6Z" + ring(12f, 10f, 2.2f))
    val Gift by ink("Gift", "M4.4 9H19.6V12.4H4.4Z M5.6 12.4H18.4V20H5.6Z M12 9V20 M12 8.8C9.6 8.8 7.6 8 7.6 6.2C7.6 4.8 8.6 4 9.6 4C11.2 4 12 6 12 8.8C12 6 12.8 4 14.4 4C15.4 4 16.4 4.8 16.4 6.2C16.4 8 14.4 8.8 12 8.8")
    val Phone by ink("Phone", "M7.4 3.6H16.6V20.4H7.4Z M10.8 17.6H13.2")
    val Scan by ink("Scan", "M4 8V5.4C4 4.6 4.6 4 5.4 4H8 M16 4H18.6C19.4 4 20 4.6 20 5.4V8 M20 16V18.6C20 19.4 19.4 20 18.6 20H16 M8 20H5.4C4.6 20 4 19.4 4 18.6V16 M8 8.4V15.6 M10.8 8.4V15.6 M13.2 8.4V15.6 M16 8.4V15.6")
    val Receipt by ink("Receipt", "M6 3.8L8 5.2L10 3.8L12 5.2L14 3.8L16 5.2L18 3.8V20.2L16 18.8L14 20.2L12 18.8L10 20.2L8 18.8L6 20.2Z M9 9H15 M9 12H15 M9 15H12.6")
    val Shop by ink("Shop", "M5.4 11V19.6H18.6V11 M4 8.6L5.6 4.4H18.4L20 8.6C20 10 19 11 17.6 11C16.2 11 15.2 10 15 9C14.6 10.2 13.4 11 12 11C10.6 11 9.4 10.2 9 9C8.8 10 7.8 11 6.4 11C5 11 4 10 4 8.6Z M10 19.4V14.4H14V19.4")
    val Ticket by ink("Ticket", "M3.8 7.2H20.2V10C19 10.2 18.2 11 18.2 12C18.2 13 19 13.8 20.2 14V16.8H3.8V14C5 13.8 5.8 13 5.8 12C5.8 11 5 10.2 3.8 10Z M13.8 8.4V9.2 M13.8 11.6V12.4 M13.8 14.8V15.6")
    val Clipboard by ink("Clipboard", "M8.6 5.4H6.2V20.2H17.8V5.4H15.4 M8.8 4H15.2V7H8.8Z M9 11H15 M9 14H15 M9 17H12.8")
    val Torch by ink("Torch", "M9 3.8H15V7L13.8 9.4V20.2H10.2V9.4L9 7Z M9 7H15 M12 12.4V14")
    val Basket by ink("Basket", "M4.4 10.4H19.6L18.2 18.2C18 19.2 17.4 19.8 16.4 19.8H7.6C6.6 19.8 6 19.2 5.8 18.2Z M7.2 10.2C7.2 6.4 9 4.2 12 4.2C15 4.2 16.8 6.4 16.8 10.2 M9.4 13.2L9.7 16.8 M12 13.2V16.8 M14.6 13.2L14.3 16.8")
    val Signpost by ink("Signpost", "M11 3.8V6.8 M11 13.2V20.2 M8.4 20.2H13.6 M5.4 6.8H15.8L19 10L15.8 13.2H5.4Z")
    val Home by ink("Home", "M4 12L12 5L20 12 M6.2 10.4V19.4H17.8V10.4 M10.4 19.2V14.6H13.6V19.2")
    val Coin by ink("Coin", ring(12f, 12f, 8.2f) + "M14.6 9.2C14 8.2 13.2 7.8 12 7.8C10.4 7.8 9.4 8.6 9.4 9.8C9.4 12.6 14.8 11.2 14.8 14.2C14.8 15.4 13.6 16.2 12 16.2C10.6 16.2 9.6 15.6 9.2 14.6 M12 6.2V7.6 M12 16.4V17.8")
}

@Composable
fun Ink(icon: ImageVector, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) = Icon(icon, contentDescription = null, modifier = modifier.size(size), tint = tint)
