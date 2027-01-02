package com.mundymorning.touchrecipe.shop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.MessageSlip
import com.mundymorning.touchrecipe.ui.components.PaperSheet
import com.mundymorning.touchrecipe.ui.components.namedForTests
import com.mundymorning.touchrecipe.ui.components.toggleable
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Everything a tap on the shopping list can ask for. The page only draws; the activity keeps the list. */
internal interface ShopActions {
    fun back(); fun undo(); fun share(); fun menu(); fun money(); fun week(); fun planner(); fun recipes()
    fun open(key: String); fun check(key: String); fun select(keys: Set<String>, on: Boolean); fun clearSelection()
    fun apply(action: String)
    fun add(); fun suggestion(name: String); fun voice(); fun scan(); fun receipt(); fun stores(); fun coupons(); fun paste()
    fun clearChecked(); fun staples(); fun directions(store: String); fun call(store: String); fun website(store: String)
}

/** What can be done with several things at once, in the order of the buttons. */
internal enum class ShopAction(val label: String, val icon: ImageVector) {
    CHECK("Check off", Glyph.Check), AISLE("Move aisle", Glyph.Signpost), STAPLE("Mark staple", Glyph.StarFull), HAVE("Have at home", Glyph.Home),
    NEED("Need again", Glyph.Undo), BOUGHT("Last bought", Glyph.History), UNSTAPLE("Not a staple", Glyph.Star), TRASH("Delete", Glyph.Trash),
}

/** The list lies on a brown paper bag. */
private fun kraft(p: PaperColors): Color = when {
    p.dark -> lerp(Color(0xFF1C130B), p.page, 0.28f)
    p.page == LightPaper.page -> Color(0xFFBF9C75)
    else -> lerp(Color(0xFFBF9C75), p.sage, 0.45f)
}

/** The aisle's colour as ink: on dark paper it needs more light to be read. */
private fun AisleLook.ink(p: PaperColors) = if (p.dark) lerp(dark, Color(0xFFF7EBD3), 0.52f) else light

private const val ROW = "row:"
private val SIDE = 8.dp        // how far the cards stay from the edge of the screen
private val EDGE = 28.dp       // the strip on the left where a drag picks several lines
private val NAME = 66.dp       // where the names begin, measured from the card

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShopScreen(
    page: ShopPage, plan: WeekPlan?, draft: TextFieldValue, onDraft: (TextFieldValue) -> Unit, suggest: (String) -> List<String>, fresh: Set<String>, snack: SnackbarHostState, act: ShopActions,
    list: LazyListState = rememberLazyListState(),
) {
    val p = paperNow; val density = LocalDensity.current; var writing by remember { mutableStateOf(false) }
    // A window that has just opened counts as one with an open keyboard until Android has said otherwise, so the keyboard alone does not decide: the page began without its painting and its tools, and then jumped.
    val typing = writing && WindowInsets.isImeVisible
    val wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    val passed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > with(density) { 92.dp.toPx() } } }
    var box by remember { mutableStateOf<Rect?>(null) }
    // What was just added is brought into view: it went to its own aisle, which may be far from where the list was open.
    LaunchedEffect(fresh) {
        val key = fresh.firstOrNull() ?: return@LaunchedEffect
        val index = page.indexOf(key, typing) ?: return@LaunchedEffect
        val seen = list.layoutInfo.visibleItemsInfo.filter { it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset - with(density) { 24.dp.roundToPx() } }
        if (seen.none { it.key == ROW + key }) list.animateScrollToItem((index - 1).coerceAtLeast(0), -with(density) { 96.dp.roundToPx() })
    }
    Box(Modifier.namedForTests().fillMaxSize().paper(kraft(p), if (p.dark) 0.35f else 0.62f).semantics { paneTitle = "Grocery list" }) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.fillMaxSize().edgeSelect(list, { box = it }) { act.select(it, true) }.testTag("shop-list")
                        .drawWithContent { drawContent(); box?.let { r -> drawRect(p.green.copy(alpha = 0.18f), r.topLeft, r.size); drawRect(if (p.dark) p.sage else p.green, r.topLeft, r.size, style = Stroke(2.dp.toPx())) } },
                    list, horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(bottom = 18.dp),
                ) {
                    if (!typing) item("head", "head") { ShopHeader(page, plan, act) } else item("head", "space") { Spacer(Modifier.statusBarsPadding().height(64.dp)) }
                    if (page.money.isNotEmpty()) item("money", "strip") { MoneyStrip(page, wide, act) }
                    page.stores.forEach { store ->
                        if (page.stores.size > 1 || store.id != null) item("store:${store.id}", "store") { StoreHead(store, wide.testTag("store:${store.id}"), act) }
                        store.aisles.forEach { aisle ->
                            val look = Aisles.look(aisle.aisle); val at = "${store.id}/${aisle.aisle}"
                            item("aisle:$at", "aisle") { AisleHead(look, aisle.rows.size, moving().then(wide)) }
                            itemsIndexed(aisle.rows, { _, r -> ROW + r.key }, { _, _ -> "row" }) { i, r -> ShopLine(r, look, i == aisle.rows.lastIndex, r.key in fresh, act, moving().then(wide)) }
                            item("foot:$at", "foot") { CardFoot(moving().then(wide)) }
                        }
                    }
                    if (page.stores.isEmpty()) item("empty", "empty") { NothingToGet(page, plan, act, wide) }
                    if (page.cart.isNotEmpty()) {
                        item("cart", "aisle") { CartHead(page, moving().then(wide), act) }
                        itemsIndexed(page.cart, { _, r -> ROW + r.key }, { _, _ -> "row" }) { i, r -> ShopLine(r, Aisles.cart, i == page.cart.lastIndex, false, act, moving().then(wide)) }
                        item("foot:cart", "foot") { CardFoot(moving().then(wide), cart = true) }
                    }
                    if (page.stores.isNotEmpty()) item("hint", "hint") {
                        Text("Swipe a name to pick it, or drag down the left edge to pick several.", wide.padding(horizontal = 30.dp, vertical = 10.dp), color = if (p.dark) p.soft else Color(0xFF4A3420), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
                    }
                }
                ShopBar(page, passed || typing, act)
                SnackbarHost(snack, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 62.dp)) { MessageSlip(it) }
            }
            ShopDock(page, draft, onDraft, suggest, typing, writing, { writing = it }, act)
        }
    }
}

/** Where a line stands in the lazy list above, counted the way the list itself is built. */
private fun ShopPage.indexOf(key: String, @Suppress("UNUSED_PARAMETER") typing: Boolean): Int? {
    var i = 1 + (if (money.isNotEmpty()) 1 else 0)
    for (s in stores) {
        if (stores.size > 1 || s.id != null) i++
        for (a in s.aisles) { i++; val at = a.rows.indexOfFirst { it.key == key }; if (at >= 0) return i + at; i += a.rows.size + 1 }
    }
    return null
}

@Composable
private fun LazyItemScope.moving(): Modifier = if (LocalReducedMotion.current) Modifier else Modifier.animateItem(tween(180), tween(260), tween(180))

/** A drag that starts on the left edge draws a box and picks every line it touches; a plain tap there goes through to what lies under it. */
private fun Modifier.edgeSelect(list: LazyListState, onBox: (Rect?) -> Unit, onPicked: (Set<String>) -> Unit) = pointerInput(list) {
    fun rows(from: Float, to: Float) = list.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith(ROW) == true && it.offset < to && it.offset + it.size > from }.map { (it.key as String).removePrefix(ROW) }
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val left = max(0f, (size.width - 640.dp.toPx()) / 2)
        if (down.position.x - left !in 0f..EDGE.toPx() || rows(down.position.y, down.position.y + 1).isEmpty()) return@awaitEachGesture
        var drag = false; var to = down.position
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            if (!drag && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                if (abs(change.position.y - down.position.y) < abs(change.position.x - down.position.x)) return@awaitEachGesture
                drag = true
            }
            if (drag) { change.consume(); to = change.position; onBox(Rect(min(down.position.x, to.x), min(down.position.y, to.y), max(down.position.x, to.x), max(down.position.y, to.y))) }
        }
        onBox(null)
        if (drag && abs(to.y - down.position.y) >= 14.dp.toPx()) onPicked(rows(min(down.position.y, to.y), max(down.position.y, to.y)).toSet())
    }
}

// ---- The top of the page --------------------------------------------------------------------

@Composable
private fun ShopHeader(page: ShopPage, plan: WeekPlan?, act: ShopActions) {
    val p = paperNow; val density = LocalDensity.current; val art = rememberPiece(SHOP_TOP); val table = kraft(p)
    val screen = LocalConfiguration.current; val low = screen.screenHeightDp < 700; val broad = screen.screenWidthDp >= 600
    val title = if (p.dark) Color(0xFFF8EBD2) else Color(0xFF0F3324); val evening = Color(0xFF6B6C62); val wall = Color(0xFFF3E4CF).let { if (p.dark) Color(it.red * evening.red, it.green * evening.green, it.blue * evening.blue) else it }
    // On a phone the words keep to the light wall beside the basket, as they do in the painting.
    val words = Modifier.width(if (broad) 300.dp else (screen.screenWidthDp * BASKET).dp - 22.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = if (broad) 250.dp else 0.dp)) {
        Canvas(Modifier.matchParentSize().clipToBounds()) {
            drawRect(wall)   // the words stand on their wall from the first moment, also while the picture is still being read
            if (art != null) painting(art, broad, wall, if (p.dark) ColorFilter.tint(evening, BlendMode.Multiply) else null)
            // The far edge of the table goes over into the paper the list lies on.
            val edge = 34.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(table.copy(alpha = 0f), table), size.height - edge, size.height), Offset(0f, size.height - edge), Size(size.width, edge))
        }
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().align(Alignment.BottomCenter).statusBarsPadding().padding(start = 18.dp, top = 56.dp, bottom = 11.dp)) {
            val size = with(density) { (if (broad) 52.dp else (screen.screenWidthDp * (if (low) 0.104f else 0.112f)).dp).toSp() }
            Text(
                "Grocery\nList", Modifier.wholeWords(line = true).then(if (broad) Modifier else Modifier.lightBehind(wall)).semantics { heading(); contentDescription = "Grocery list" }.testTag("shop-title"),
                style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 0.9f, color = title),
            )
            Spacer(Modifier.height(6.dp))
            Column(words) {
                Text(
                    page.summary(broad).uppercase(), Modifier.wholeWords(line = true).semantics { contentDescription = page.summary() }.testTag("shop-count"),
                    color = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.2.sp, maxLines = 1, softWrap = false,
                )
                CartLine(page, title, Modifier.padding(top = 5.dp, bottom = 3.dp))
            }
            // an empty list offers the week's meals itself, in the middle of the page
            if (page.toGet > 0 || plan == null || plan.meals == 0 || plan.shopped) WeekLine(plan, title, wall, act, if (broad) words else Modifier.width((screen.screenWidthDp * 0.4f).dp - 18.dp))
        }
    }
}

/** The basket on its table. On a wide screen the picture keeps its size at the right, and the plain wall and table run on to the left of it. */
private fun DrawScope.painting(art: ImageBitmap, broad: Boolean, wall: Color, tint: ColorFilter?) {
    val scale = if (broad) size.height * 1.04f / art.height else size.width / art.width * 1.06f; val h = art.height * scale
    val top = size.height - h; val left = size.width - art.width * scale; val soft = 46.dp.toPx()
    if (left > 0) {
        val from = left + PLAIN * art.width * scale; val strip = (0.12f * art.width).toInt()
        drawImage(art, IntOffset((PLAIN * art.width).toInt(), 0), IntSize(strip, art.height), IntOffset(0, top.toInt()), IntSize(from.toInt() + (strip * scale).toInt(), h.toInt() + 1), colorFilter = tint, filterQuality = FilterQuality.High)
        val at = ((PLAIN + 0.12f) * art.width).toInt()
        drawImage(art, IntOffset(at, 0), IntSize(art.width - at, art.height), IntOffset((left + at * scale).toInt(), top.toInt()), IntSize(((art.width - at) * scale).toInt() + 1, h.toInt() + 1), colorFilter = tint, filterQuality = FilterQuality.High)
    } else drawImage(art, dstOffset = IntOffset(left.toInt(), top.toInt()), dstSize = IntSize((art.width * scale).toInt() + 1, h.toInt() + 1), colorFilter = tint, filterQuality = FilterQuality.High)
    // The picture ends below the clock and the signal bars: up there the room is only light.
    if (top > 0) drawRect(Brush.verticalGradient(0f to wall, 0.25f to wall.copy(alpha = 0.82f), 1f to wall.copy(alpha = 0f), startY = top - 1, endY = top + soft), Offset(0f, top - 1), Size(size.width, soft + 1))
}

/** A breath of the wall's light behind the end of "Grocery", where the painted basil stands. */
private fun Modifier.lightBehind(wall: Color) = drawBehind {
    val middle = Offset(size.width * 0.78f, size.height * 0.27f); val reach = size.width * 0.46f
    scale(1f, 0.62f, middle) { drawCircle(Brush.radialGradient(0f to wall.copy(alpha = 0.78f), 0.55f to wall.copy(alpha = 0.62f), 1f to wall.copy(alpha = 0f), center = middle, radius = reach), reach, middle) }
}

/** The picture above the list. */
internal const val SHOP_TOP = "grocery_top"
/** Where the basket begins in the picture, as a part of a phone's width. */
private const val BASKET = 0.475f
/** Where, in the picture, there is nothing but wall and table. */
private const val PLAIN = 0.13f

internal fun ShopPage.summary(whole: Boolean = true) = when {
    blank -> "Nothing yet"
    toGet == 0 && inCart > 0 -> "All in the cart"
    toGet == 0 && atHome > 0 -> "All at home"
    else -> listOfNotNull("$toGet to get", if (inCart > 0 && whole) "$inCart in the cart" else null).joinToString(" · ")
}

/** The thin rule of the painting, which darkens as the cart fills. */
@Composable
private fun CartLine(page: ShopPage, color: Color, modifier: Modifier = Modifier) {
    val all = page.toGet + page.inCart; val done by animateFloatAsState(if (all == 0) 0f else page.inCart / all.toFloat(), if (LocalReducedMotion.current) snap() else tween(420), label = "cart")
    Spacer(modifier.fillMaxWidth().height(4.dp).drawBehind {
        val y = size.height / 2
        drawLine(color.copy(alpha = 0.32f), Offset(0f, y), Offset(size.width, y), 1.2.dp.toPx(), StrokeCap.Round)
        if (done > 0f) drawLine(color, Offset(0f, y), Offset(size.width * done, y), 3.dp.toPx(), StrokeCap.Round)
    }.clearAndSetSemantics { })
}

/** Under the title: whether the week's planned meals are on the list, and one tap to put them there. */
@Composable
private fun WeekLine(plan: WeekPlan?, color: Color, light: Color, act: ShopActions, modifier: Modifier) {
    val on = plan != null && plan.shopped && plan.meals > 0
    if (plan == null || on) Row(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(8.dp)).then(if (plan == null) Modifier else Modifier.clickable(role = Role.Button, onClick = act::week))
            .semantics(mergeDescendants = true) { if (plan != null) contentDescription = "This week’s ${plan.meals} planned ${if (plan.meals == 1) "meal is" else "meals are"} on the list. ${plan.range}" }.testTag("shop-week"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (plan != null) { Ink(Glyph.Check, color, 13.dp); Text(plan.days.uppercase(), Modifier.wholeWords(line = true), color = color, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false, style = TextStyle(shadow = Shadow(light, blurRadius = with(LocalDensity.current) { 7.dp.toPx() }))) }
    } else {
        val (label, whole) = when {
            plan.meals == 0 -> "Plan meals" to "Plan this week’s meals"
            plan.changed -> "Update meals" to "The plan changed. Bring the list up to date"
            else -> "Add ${plan.meals} ${if (plan.meals == 1) "meal" else "meals"}" to "Add this week’s ${plan.meals} planned ${if (plan.meals == 1) "meal" else "meals"}"
        }
        Box(modifier.padding(vertical = 3.dp)) { PaintedButton(label, if (plan.meals == 0) act::planner else act::week, Modifier.testTag("shop-week"), Tone.PAPER, if (plan.changed) Glyph.Repeat else Glyph.Calendar, description = whole, minHeight = 46.dp, fontSize = 15.sp, padding = 10.dp, maxLines = 1, labelModifier = Modifier.wholeWords(line = true)) }
    }
}

/** The four controls that never leave: back, undo, share and more. Once the picture has gone the bar turns to paper and says how far the trip is. */
@Composable
private fun ShopBar(page: ShopPage, passed: Boolean, act: ShopActions) {
    val p = paperNow; val a by animateFloatAsState(if (passed) 1f else 0f, if (LocalReducedMotion.current) snap() else tween(160), label = "bar")
    Box(
        Modifier.fillMaxWidth().drawBehind {
            if (a > 0f) { drawRect(p.page.copy(alpha = a)); for (i in 1..4) drawRect(Color(0xFF3A2A14).copy(alpha = 0.05f * a), Offset(0f, size.height), Size(size.width, i * 1.4.dp.toPx())); drawLine(p.rule.copy(alpha = 0.6f * a), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        }.statusBarsPadding(), contentAlignment = Alignment.TopCenter,
    ) {
        Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SealButton(Glyph.Back, "Back to Touch Recipe", act::back, Modifier.testTag("shop-back"), size = 46.dp)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp).graphicsLayer { alpha = a }.then(if (passed) Modifier else Modifier.clearAndSetSemantics { })) {
                Text(if (page.blank) "Grocery List" else page.summary(LocalConfiguration.current.screenWidthDp >= 350), Modifier.wholeWords(line = true), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, softWrap = false, style = LiningFigures)
                CartLine(page, if (p.dark) p.heading else p.green, Modifier.padding(top = 3.dp))
            }
            SealButton(Glyph.Undo, page.undo?.let { "Undo $it" } ?: "Nothing to undo", act::undo, Modifier.testTag("shop-undo"), size = 46.dp, enabled = page.undo != null)
            SealButton(Glyph.Share, "Share list", act::share, Modifier.testTag("shop-share"), size = 46.dp)
            SealButton(Glyph.MoreVertical, "More options", act::menu, Modifier.testTag("shop-more"), size = 46.dp)
        }
    }
}

// ---- Cards ----------------------------------------------------------------------------------

/**
 * A slice of a paper card that runs on over many rows of the list, so that a long aisle costs no more than what can be
 * seen of it. Head and foot have the soft worn corners; in between the sides simply go on.
 */
private fun Modifier.card(color: Color, seed: Int, head: Boolean = false, foot: Boolean = false): Modifier = composed {
    val tile = rememberPiece(Pieces.GRAIN); val dark = paperNow.dark
    drawWithCache {
        val more = 40.dp.toPx(); val over = if (head) 0f else more
        val shape = TornShape(seed, 0.9.dp, 15.dp).path(Size(size.width, size.height + over + (if (foot) 0f else more)), this).apply { translate(Offset(0f, -over)) }
        val grain = tile?.let { ShaderBrush(ImageShader(it, TileMode.Mirror, TileMode.Mirror)) }
        val shadow = Color(0xFF2E1C08); val reach = 6.dp.toPx()
        onDrawBehind {
            clipRect(-reach, if (head) -reach else 0f, size.width + reach, if (foot) size.height + reach else size.height) {
                for (i in 1..3) translate(top = i * 1.1.dp.toPx()) { drawPath(shape, shadow.copy(alpha = if (dark) 0.12f else 0.07f), style = Stroke(i * 1.5.dp.toPx())) }
                drawPath(shape, color)
                if (grain != null) drawPath(shape, grain, alpha = 0.42f, blendMode = BlendMode.Overlay)
            }
        }
    }
}

@Composable
private fun AisleHead(look: AisleLook, count: Int, modifier: Modifier) {
    val p = paperNow; val ink = look.ink(p); val big = LocalDensity.current.fontScale > 1.5f
    val scene = look.art.startsWith("aisle_") || look.art == "lemon_corner"; val small = if (LocalConfiguration.current.screenWidthDp < 350) 0.8f else 1f
    Box(modifier.padding(horizontal = SIDE).card(p.card, look.sign.ordinal, head = true).semantics(mergeDescendants = true) { heading(); contentDescription = "${look.title}, $count ${if (count == 1) "item" else "items"}" }.testTag("aisle:${look.title}")) {
        if (!big) Box(Modifier.align(if (look.art == "lemon_corner") Alignment.TopEnd else Alignment.BottomEnd).padding(end = if (scene) 0.dp else 12.dp, bottom = if (scene) 0.dp else 5.dp)) {
            when {
                look.art == "aisle_bakery" -> ArtPiece(look.art, Modifier.padding(top = 7.dp).width(112.dp * small))
                look.art == "lemon_corner" -> ArtPiece(look.art, Modifier.width(82.dp * small).clip(RoundedCornerShape(topEnd = 15.dp)))
                scene -> ArtPiece(look.art, Modifier.padding(top = 5.dp, end = if (look.art == "aisle_meat") 0.dp else 5.dp).width(100.dp * small))
                look.art == "kitchen_cat" -> ArtPiece(look.art, Modifier.padding(top = 4.dp).width(78.dp))
                look.art == "grocery_bag" || look.art == "dutch_oven" -> ArtPiece(look.art, Modifier.padding(top = 6.dp).width(if (look.art == "dutch_oven") 74.dp else 62.dp))
                else -> ArtPiece(look.art, Modifier.padding(top = 8.dp).width(58.dp), alpha = if (p.dark) 0.8f else 1f)
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = if (look.motto != null && !big) 80.dp else 66.dp).padding(start = 11.dp, top = 8.dp, bottom = 9.dp, end = if (big) 14.dp else if (scene) 104.dp * small else 88.dp), verticalAlignment = Alignment.CenterVertically) {
            AisleSign(look, 46.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(look.title, Modifier.wholeWords(line = true), color = ink, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 27.sp, maxLines = 1, softWrap = false)
                if (look.motto != null && !big) Text("${look.motto.first}\n${look.motto.second}".uppercase(), Modifier.padding(top = 2.dp).wholeWords(line = true), color = ink.copy(alpha = 0.88f), fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = NAME, end = 10.dp).height(1.2.dp).background(ink.copy(alpha = 0.72f)))
    }
}

@Composable
private fun CardFoot(modifier: Modifier, cart: Boolean = false) {
    val p = paperNow
    Spacer(modifier.padding(start = SIDE, end = SIDE, bottom = 11.dp).height(11.dp).card(if (cart) p.cartPaper() else p.card, 3, foot = true))
}

private fun PaperColors.cartPaper() = lerp(card, sage, if (dark) 0.6f else 0.55f)

/** What is in the cart, and the way to be done with it: beside each other where there is room for all the words, otherwise below. */
@Composable
private fun CartHead(page: ShopPage, modifier: Modifier, act: ShopActions) {
    val p = paperNow; val look = Aisles.cart
    Layout({
        Row(Modifier.semantics(mergeDescendants = true) { heading(); contentDescription = "In the cart, ${page.inCart} ${if (page.inCart == 1) "item" else "items"}" }, verticalAlignment = Alignment.CenterVertically) {
            AisleSign(look, 42.dp)
            Spacer(Modifier.width(11.dp))
            Text("In the cart · ${page.inCart}", color = look.ink(p), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, style = LiningFigures)
        }
        if (page.stores.isNotEmpty()) PaintedButton("Clear checked", act::clearChecked, Modifier.testTag("shop-clear"), icon = Glyph.Trash, minHeight = 46.dp, fontSize = 15.sp, padding = 11.dp, hint = "Finish this trip", maxLines = 1)
    }, modifier.padding(horizontal = SIDE).card(p.cartPaper(), 5, head = true).drawBehind { drawLine(p.rule.copy(alpha = 0.6f), Offset(NAME.toPx(), size.height), Offset(size.width - 10.dp.toPx(), size.height), 1.2.dp.toPx()) }.padding(start = 11.dp, top = 9.dp, end = 10.dp, bottom = 9.dp)) { all, c ->
        val free = c.copy(minWidth = 0, minHeight = 0); val head = all[0].measure(free); val gap = 9.dp.roundToPx()
        val need = if (all.size > 1) all[1].maxIntrinsicWidth(Constraints.Infinity) - 31.dp.roundToPx() else 0; val room = c.maxWidth - head.width - gap          // the words can do without the little picture
        val beside = all.size > 1 && need * 0.9f <= room
        val clear = all.getOrNull(1)?.measure(if (beside) free.copy(maxWidth = room) else free.copy(minWidth = c.maxWidth))
        if (clear == null || beside) { val high = maxOf(head.height, clear?.height ?: 0); layout(c.maxWidth, high) { head.placeRelative(0, (high - head.height) / 2); clear?.placeRelative(c.maxWidth - clear.width, (high - clear.height) / 2) } }
        else layout(c.maxWidth, head.height + gap + clear.height) { head.placeRelative(0, 0); clear.placeRelative(0, head.height + gap) }
    }
}

/** What is planned, spent and allowed. Only there when a price or a budget has been written down. */
@Composable
private fun MoneyStrip(page: ShopPage, modifier: Modifier, act: ShopActions) {
    val p = paperNow; val ink = if (page.overBudget) p.error else p.ink
    Row(
        modifier.padding(horizontal = SIDE).padding(bottom = 11.dp).painted(p.lifted, seed = 23, corner = 13.dp, lift = 1.dp, strength = 0.4f, pool = 0.03f).clip(RoundedCornerShape(13.dp)).clickable(onClickLabel = "Budget and spending", role = Role.Button, onClick = act::money)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp).testTag("shop-money"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Ink(if (page.overBudget) Glyph.Warn else Glyph.Coin, if (page.overBudget) p.error else p.rule, 22.dp)
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) { page.money.forEach { Text(it, color = ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, style = LiningFigures) } }
        Ink(Glyph.Chevron, p.soft, 16.dp)
    }
}

@Composable
private fun StoreHead(store: StoreBlock, modifier: Modifier, act: ShopActions) {
    val p = paperNow; val ink = if (p.dark) p.ink else Color(0xFF33210F)
    Column(modifier.padding(horizontal = SIDE + 6.dp).padding(top = 4.dp, bottom = 9.dp)) {
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            RoundSign(Sign.SHOP, if (p.dark) p.green else Color(0xFF17392B), 40.dp)
            Column(Modifier.padding(start = 11.dp)) {
                Text(store.name ?: "Any store", Modifier.wholeWords(), color = ink, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 25.sp)
                if (store.address != null) Text(store.address, color = ink.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 18.sp)
            }
        }
        if (store.id != null && store.name != null) Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaintedButton("Directions", { act.directions(store.id) }, tone = Tone.PAPER, icon = Glyph.Pin, minHeight = 46.dp, fontSize = 15.sp, padding = 12.dp)
            PaintedButton("Call", { act.call(store.id) }, tone = Tone.PAPER, icon = Glyph.Phone, minHeight = 46.dp, fontSize = 15.sp, padding = 12.dp)
            PaintedButton("Website", { act.website(store.id) }, tone = Tone.PAPER, icon = Glyph.Globe, minHeight = 46.dp, fontSize = 15.sp, padding = 12.dp)
        }
    }
}

// ---- One line -------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShopLine(r: ShopRow, look: AisleLook, last: Boolean, fresh: Boolean, act: ShopActions, modifier: Modifier) {
    val p = paperNow; val still = LocalReducedMotion.current; val touch = LocalHapticFeedback.current; val scope = rememberCoroutineScope(); val cart = look === Aisles.cart
    val dim = r.checked || r.atHome; val ink = if (dim) p.soft else p.ink
    val x = remember { Animatable(0f) }; val far = with(LocalDensity.current) { 56.dp.toPx() }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(fresh) { if (fresh) { glow.snapTo(1f); glow.animateTo(0f, tween(if (still) 2200 else 1900, 500, LinearEasing)) } }
    val struck by animateFloatAsState(if (r.checked) 1f else 0f, if (still) snap() else tween(260, 90), label = "strike")
    fun swipe(go: (Float) -> Unit) = Modifier.composed {
        draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d * 0.5f).coerceIn(-far, far)) } }, Orientation.Horizontal, onDragStopped = {
            val dx = x.value; if (abs(dx) >= far * 0.36f) go(dx)
            scope.launch { if (still) x.snapTo(0f) else x.animateTo(0f, tween(140)) }
        })
    }
    Row(
        modifier.padding(horizontal = SIDE).card(if (cart) p.cartPaper() else p.card, look.sign.ordinal + 7)
            .drawBehind {
                val side = 1.dp.toPx(); val body = Size(size.width - side * 2, size.height)
                if (glow.value > 0f) drawRect(p.butter.copy(alpha = 0.95f * glow.value), Offset(side, 0f), body)
                if (r.selected) { drawRect(p.sage, Offset(side, 0f), body); drawRect(if (p.dark) p.heading else p.green, Offset(side, 0f), Size(4.dp.toPx(), size.height)) }
                for (i in 0..2) drawCircle(p.soft.copy(alpha = if (r.selected) 0.9f else 0.42f), 1.2.dp.toPx(), Offset(11.dp.toPx(), size.height / 2 + (i - 1) * 5.dp.toPx()))
                if (!last) drawLine(p.line, Offset(NAME.toPx(), size.height), Offset(size.width - 13.dp.toPx(), size.height), 1.dp.toPx())
            }.graphicsLayer { translationX = x.value }.heightIn(min = 52.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.padding(start = 14.dp).width(50.dp).fillMaxHeight().then(swipe { act.check(r.key) })
                .toggleable(r.checked, role = Role.Checkbox) { act.check(r.key) }
                .semantics { contentDescription = if (r.checked) "Uncheck ${r.name}" else "Check off ${r.name}" }.testTag("shop-check:${r.key}"),
            contentAlignment = Alignment.Center,
        ) {
            if (r.atHome && !r.checked) Ink(Glyph.Home, look.ink(p), 25.dp) else PaperCheck(r.checked, size = 26.dp)
        }
        Row(
            Modifier.weight(1f).fillMaxHeight().then(swipe { dx -> touch.performHapticFeedback(HapticFeedbackType.LongPress); act.select(setOf(r.key), dx > 0) })
                .combinedClickable(onClickLabel = "Details", onLongClickLabel = if (r.selected) "Leave out" else "Pick", onLongClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); act.select(setOf(r.key), !r.selected) }) { act.open(r.key) }
                .semantics(mergeDescendants = true) { contentDescription = r.spoken; selected = r.selected }.testTag("shop-row:${r.key}").padding(start = 2.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val beside = r.amount.length <= 13
            Column(Modifier.weight(1f)) {
                var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
                Text(
                    r.name, Modifier.wholeWords().drawWithContent {
                        drawContent()
                        val l = lines ?: return@drawWithContent
                        // struck out with one pull of the pen, line after line
                        var left = struck * (0 until l.lineCount).sumOf { (l.getLineRight(it) - l.getLineLeft(it)).toDouble() }.toFloat()
                        for (i in 0 until l.lineCount) { if (left <= 0f) break; val from = l.getLineLeft(i); val w = l.getLineRight(i) - from; val y = l.getLineTop(i) + (l.getLineBottom(i) - l.getLineTop(i)) * 0.56f; drawLine(p.soft, Offset(from, y), Offset(from + min(w, left), y - 1.2.dp.toPx()), 1.7.dp.toPx(), StrokeCap.Round); left -= w }
                    }, onTextLayout = { lines = it }, color = ink, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                )
                if (!beside) Text(r.amount, color = p.soft, fontSize = 15.sp, lineHeight = 19.sp, style = LiningFigures)
                r.notes.forEach { n ->
                    Text(n.text, Modifier.padding(top = 1.dp), fontSize = 13.sp, lineHeight = 17.sp, color = when (n.tone) { NoteTone.SOFT -> p.soft; NoteTone.WARN -> if (p.dark) Color(0xFFE8B56A) else Color(0xFF80500F); else -> if (p.dark) Color(0xFFA9CDB5) else p.green })
                }
            }
            if (r.staple) Ink(Glyph.StarFull, p.rule.copy(alpha = if (dim) 0.5f else 0.9f), 13.dp, Modifier.padding(start = 0.dp))
            if (beside && r.amount.isNotEmpty()) Text(r.amount, Modifier.padding(start = 8.dp), color = ink, fontSize = 16.5.sp, lineHeight = 21.sp, textAlign = TextAlign.End, style = LiningFigures)
        }
    }
}

// ---- Nothing left to get --------------------------------------------------------------------

@Composable
private fun NothingToGet(page: ShopPage, plan: WeekPlan?, act: ShopActions, modifier: Modifier) {
    val p = paperNow; val done = page.inCart > 0; val meals = plan?.takeIf { it.meals > 0 && !it.shopped }?.meals ?: 0
    Column(modifier.padding(horizontal = SIDE).padding(bottom = 11.dp).tornPaper(p.card, p.fiber, seed = 31, amp = 1.6.dp, corner = 16.dp).padding(horizontal = 22.dp, vertical = 20.dp).testTag("shop-empty"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ArtPiece(if (done) "grocery_bag" else "kitchen_cat", Modifier.width(if (done) 108.dp else 128.dp))
        Text(if (done) "That’s everything" else if (page.blank) "Your list is empty" else "Nothing to shop for", Modifier.semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, textAlign = TextAlign.Center)
        Text(
            if (done) "All ${page.inCart} ${if (page.inCart == 1) "thing is" else "things are"} in the cart. Clear them when you’re home." else if (page.blank) "Add ingredients from a recipe, or type, speak, scan or paste your own." else "What is still on the list is at home already.",
            color = p.soft, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
        )
        if (done) PaintedButton("Clear checked", act::clearChecked, Modifier.fillMaxWidth().testTag("shop-clear"), icon = Glyph.Trash)
        if (meals > 0) PaintedButton("Add this week’s $meals ${if (meals == 1) "meal" else "meals"}", act::week, Modifier.fillMaxWidth().testTag("shop-add-week"), if (done) Tone.SAGE else Tone.MAIN, Glyph.Calendar)
        if (page.staples > 0) PaintedButton("Add my ${page.staples} ${if (page.staples == 1) "staple" else "staples"}", act::staples, Modifier.fillMaxWidth().testTag("shop-add-staples"), if (done || meals > 0) Tone.SAGE else Tone.MAIN, Glyph.StarFull)
        if (page.blank) {
            PaintedButton("Choose a recipe", act::recipes, Modifier.fillMaxWidth(), Tone.SAGE, Glyph.Book)
            PaintedButton("Paste a list", act::paste, Modifier.fillMaxWidth(), Tone.PAPER, Glyph.Clipboard)
        }
    }
}

// ---- The bottom of the page -----------------------------------------------------------------

@Composable
private fun ShopDock(page: ShopPage, draft: TextFieldValue, onDraft: (TextFieldValue) -> Unit, suggest: (String) -> List<String>, typing: Boolean, focus: Boolean, onFocus: (Boolean) -> Unit, act: ShopActions) {
    val p = paperNow; val field = remember { FocusRequester() }; val leave = LocalFocusManager.current
    // Closing the keyboard ends the typing, as it does everywhere else on a phone.
    var was by remember { mutableStateOf(false) }
    LaunchedEffect(typing) { if (was && !typing) leave.clearFocus(); was = typing }
    // Picking a line is the end of writing one: the choices for it take the place of the field.
    LaunchedEffect(page.selected > 0) { if (page.selected > 0) leave.clearFocus() }
    PinnedBar {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            val found = if (focus) remember(draft.text, page) { suggest(draft.text) } else emptyList()
            AnimatedVisibility(found.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    found.forEach { name -> PaintedButton(name, { act.suggestion(name) }, Modifier.testTag("suggest:$name"), Tone.SAGE, minHeight = 44.dp, fontSize = 15.sp, padding = 13.dp, hint = "Add $name", maxLines = 1) }
                }
            }
            if (page.selected == 0 || focus) AddCard(draft, onDraft, focus, onFocus, field, act)
            if (page.selected > 0 && !focus) PickedBar(page.selected, act)
            else if (!typing) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 4.dp)) {
                Tool(Glyph.Scan, "Scan", act::scan); Tool(Glyph.Receipt, "Receipt", act::receipt); Tool(Glyph.Shop, "Stores", act::stores); Tool(Glyph.Ticket, "Coupons", act::coupons); Tool(Glyph.Clipboard, "Paste list", act::paste)
            } else Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RowScope.Tool(icon: ImageVector, label: String, go: () -> Unit) {
    val p = paperNow; val size = with(LocalDensity.current) { min(11.5.sp.toPx(), 14.dp.toPx()).toSp() }
    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = go).heightIn(min = 52.dp).padding(horizontal = 2.dp, vertical = 5.dp).testTag("shop-tool:$label"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Ink(icon, p.heading, 23.dp)
        Text(label, Modifier.padding(top = 2.dp).wholeWords(line = true), color = p.soft, fontSize = size, lineHeight = size * 1.2f, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** The owner's stitched "Add Item" card, as the place to write. */
@Composable
private fun AddCard(draft: TextFieldValue, onDraft: (TextFieldValue) -> Unit, focus: Boolean, onFocus: (Boolean) -> Unit, field: FocusRequester, act: ShopActions) {
    val p = paperNow; val leave = LocalFocusManager.current; val paper = if (p.dark) p.lifted else lerp(Color(0xFFF3F1DA), p.lifted, 0.4f); val stitch = if (p.dark) lerp(p.sage, p.heading, 0.42f) else p.green.copy(alpha = 0.62f)
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 5.dp).tornPaper(paper, p.fiber, seed = 17, amp = 1.3.dp, corner = 13.dp, lift = 1.2.dp)
            .drawBehind { val i = 5.dp.toPx(); drawRoundRect(stitch, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(9.dp.toPx()), Stroke(1.3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx())))) }
            .heightIn(min = 58.dp).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Add", role = Role.Button) { if (draft.text.isBlank()) field.requestFocus() else act.add() }.semantics { contentDescription = "Add" }.testTag("shop-add"),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(38.dp).painted(p.green, seed = 9, corner = 19.dp, strength = 0.4f, pool = 0.05f), contentAlignment = Alignment.Center) { Ink(Glyph.Plus, p.onGreen, 22.dp) } }
        BasicTextField(
            draft, onDraft, Modifier.weight(1f).padding(horizontal = 6.dp).focusRequester(field).onFocusChanged { onFocus(it.isFocused) }.testTag("shop-entry").semantics { contentDescription = "Add groceries" },
            textStyle = TextStyle(fontFamily = BodyFont, fontSize = 17.sp, color = p.ink), singleLine = true, cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (draft.text.isBlank()) leave.clearFocus() else act.add() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (draft.text.isEmpty()) {
                        if (focus) Text("milk, eggs, 2 lbs chicken", color = p.soft, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else Text("Add an item", Modifier.wholeWords(line = true), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, softWrap = false)
                    }
                    inner()
                }
            },
        )
        if (draft.text.isBlank()) {
            if (!focus && LocalDensity.current.fontScale <= 1.5f) ArtPiece("leaf", Modifier.width(48.dp), alpha = if (p.dark) 0.8f else 1f)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Say what you need", role = Role.Button, onClick = act::voice).semantics { contentDescription = "Voice" }.testTag("shop-voice"), contentAlignment = Alignment.Center) { Ink(Glyph.Mic, p.heading, 25.dp) }
        } else PaintedButton("Add", act::add, Modifier.testTag("shop-add-now"), Tone.GREEN, minHeight = 46.dp, fontSize = 16.sp, padding = 15.dp)
    }
}

/** The order in which the aisles follow each other, for a store that has them another way round. */
@Composable
internal fun AisleOrder(aisles: List<String>, close: () -> Unit, move: (String, Int) -> Unit, usual: () -> Unit) = PaperSheet("Order of the aisles", close, "Put them the way your store has them. The list follows.") {
    val p = paperNow
    Column(Modifier.fillMaxWidth().testTag("aisle-order")) {
        aisles.forEachIndexed { i, name ->
            val look = Aisles.look(name)
            Row(Modifier.fillMaxWidth().drawBehind { if (i > 0) drawLine(p.line, Offset(52.dp.toPx(), 0f), Offset(size.width, 0f), 1.dp.toPx()) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AisleSign(look, 38.dp)
                Text(look.title, Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = "${look.title}, place ${i + 1} of ${aisles.size}" }.wholeWords(), color = p.ink, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                SealButton(Glyph.Up, "Move ${look.title} up", { move(name, -1) }, Modifier.testTag("aisle-up:$name"), enabled = i > 0, size = 46.dp)
                Spacer(Modifier.width(6.dp))
                SealButton(Glyph.Down, "Move ${look.title} down", { move(name, 1) }, Modifier.testTag("aisle-down:$name"), enabled = i < aisles.lastIndex, size = 46.dp)
            }
        }
    }
    InkLink("Back to the usual order", usual, Modifier.testTag("aisle-usual"), Glyph.Undo)
}

/** What can be done with the picked lines, every choice in sight. */
@Composable
private fun PickedBar(count: Int, act: ShopActions) {
    val p = paperNow
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp).testTag("shop-picked")) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$count picked", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, style = LiningFigures)
            InkLink("Done", act::clearSelection, Modifier.testTag("shop-unpick"), Glyph.Close, p.heading, "Clear selection")
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShopAction.entries.forEach { a -> PaintedButton(a.label, { act.apply(a.name) }, Modifier.testTag("pick:${a.name}"), if (a == ShopAction.CHECK) Tone.GREEN else Tone.PAPER, a.icon, minHeight = 50.dp, fontSize = 15.5.sp, padding = 12.dp, maxLines = 1) }
        }
    }
}
