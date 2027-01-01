package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.DayNote
import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.planner.Course
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.shop.openShopping
import com.mundymorning.touchrecipe.shop.shopWeek
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.HandFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is open over the planner. */
sealed interface PlanSheet {
    data class Add(val date: LocalDate, val slot: MealSlot) : PlanSheet
    data class Dish(val id: String) : PlanSheet
    data class Place(val entry: MealEntry, val move: Boolean) : PlanSheet
    data class CopyDay(val date: LocalDate) : PlanSheet
    data class Day(val date: LocalDate) : PlanSheet
    data class Note(val date: LocalDate) : PlanSheet
    data object Week : PlanSheet
    data object PickWeek : PlanSheet
    data object AutoFill : PlanSheet
    data object SaveMenu : PlanSheet
    data object Menus : PlanSheet
    data object Shop : PlanSheet
    data object Options : PlanSheet
    data object Reminders : PlanSheet
}

/** Today, also for someone who leaves the app open overnight. */
@Composable
internal fun rememberToday(c: AppContainer): LocalDate {
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose { } }
    return remember(visit) { LocalDateTime.ofInstant(Instant.ofEpochMilli(c.clock()), ZoneId.systemDefault()).toLocalDate() }
}

@Composable
fun PlannerScreen(c: AppContainer, nav: NavController) {
    val week by c.selectedWeek.collectAsState()
    val days = remember(week) { Planner.days(week) }
    // Tagged with the week they were asked for, so last week's dishes are never mistaken for this one's while it loads.
    val loaded by remember(week) { val of = week; c.repo.meals(of, of.plusDays(6)).map { of to it } }.collectAsState(initial = null)
    val written by remember(week) { val of = week; c.repo.notes(of, of.plusDays(6)).map { of to it } }.collectAsState(initial = null)
    val recipeList by remember { c.repo.recipes() }.collectAsState(initial = null)
    // Dishes, notes and recipes are read side by side. Until all three are here nothing is said about any day: a full week would read "Nothing planned" or "Deleted recipe" for a moment.
    val ready = loaded?.first == week && written?.first == week && recipeList != null
    val entries = loaded?.takeIf { ready }?.second.orEmpty()
    val notes = written?.takeIf { ready }?.second.orEmpty()
    val recipes = remember(recipeList) { recipeList.orEmpty().associateBy { it.id } }
    val slots by c.prefs.planSlots.collectAsState()
    val scope = rememberLastingScope(); val once = rememberOnce(scope); val snack = LocalSnack.current; val context = LocalContext.current
    var sheet by remember { mutableStateOf<PlanSheet?>(null) }
    var month by remember { mutableStateOf<YearMonth?>(null) }
    var shopped by remember(week) { mutableStateOf(c.prefs.shoppedPlan(week.toString())) }
    var showDay by remember { mutableStateOf<LocalDate?>(null) }
    // days that are over lie folded, so today is always near the top; a touch opens them again
    var unfolded by remember(week) { mutableStateOf(setOfNotNull(showDay)) }
    val today = rememberToday(c)
    val sundayStart by c.prefs.sundayStart.collectAsState()
    val firstDay = if (sundayStart) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
    val places = remember(week) { days.associateWith { BringIntoViewRequester() } }
    LaunchedEffect(showDay, month, week) {
        val d = showDay ?: return@LaunchedEffect
        if (month == null && d in places) { SecondTap.moved(); unfolded = unfolded + d; withFrameNanos { }; withFrameNanos { }; places.getValue(d).bringIntoView(); showDay = null }
    }

    MovesWith(listOf(entries.size, unfolded, month == null))

    fun shop(chosen: Set<LocalDate>? = null) {
        scope.launch {
            try {
                c.shopWeek(week, chosen)
                shopped = c.prefs.shoppedPlan(week.toString())
                withContext(Dispatchers.Main.immediate) { openShopping(context) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { snack.say("The grocery list couldn’t be updated. Your plan is unchanged.") }
        }
    }
    val thisWeek = Planner.weekStart(today, firstDay); val m = month; val large = largeText
    val step: (Long) -> Unit = { n -> if (m == null) c.selectedWeek.value = week.plusWeeks(n) else month = m.plusMonths(n) }

    val scroll = rememberScrollState()
    TourHost("planner") {
        Column(Modifier.fillMaxSize().kitchenTable().semantics { paneTitle = "Meal Planner" }) {
          Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("planner-list"), horizontalAlignment = Alignment.CenterHorizontally) {
                PlannerTop(
                    if (m == null) Planner.rangeLabel(week) else m.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())), m != null, dateHere = !large, says = catSays(week, today, days, entries, recipes, ready),
                    onBack = { nav.goBackOr(Routes.HUB) }, onWeek = { sheet = PlanSheet.PickWeek }, onGrocery = { sheet = PlanSheet.Shop }, onStep = step,
                    onView = { month = if (m == null) YearMonth.from(if (today in days) today else week.plusDays(3)) else null }, onOptions = { sheet = PlanSheet.Week },
                )
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    if (large) RangeRow(if (m == null) Planner.rangeLabel(week) else m.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())), m != null, step) { sheet = PlanSheet.PickWeek }
                    if (if (m == null) week != thisWeek else m != YearMonth.from(today)) {
                        PaintedButton(if (m == null) "Back to this week" else "Back to this month", { if (m == null) { c.selectedWeek.value = thisWeek; showDay = today } else month = YearMonth.from(today) }, Modifier.align(Alignment.CenterHorizontally).testTag("plan-today"), Tone.PAPER, Glyph.Undo, minHeight = 46.dp, fontSize = 15.5.sp)
                    }
                    if (m != null) {
                        MonthSheet(c, m, firstDay, week, today, recipes.takeIf { recipeList != null }) { day -> showDay = day; month = null; c.selectedWeek.value = Planner.weekStart(day, firstDay) }
                    } else {
                        if (ready && entries.isEmpty()) StartWithIdeas(recipes.isNotEmpty(), { sheet = PlanSheet.AutoFill }) { once { val added = c.repo.copyWeek(week.minusWeeks(1), week); scope.launch { tellCopied(c, snack, added, "Last week has nothing planned.") } } }
                        days.forEachIndexed { i, date ->
                            val mine = entries.filter { it.date == date.toString() }; val note = notes.firstOrNull { it.date == date.toString() }
                            val place = Modifier.bringIntoViewRequester(places.getValue(date))
                            fun folded(d: LocalDate) = d.isBefore(today) && d !in unfolded && today in days
                            if (folded(date)) FoldedDay(i, date, mine, note, recipes, ready, place.closeTo(i > 0 && folded(date.minusDays(1)))) { unfolded = unfolded + date }
                            else DayPaper(
                                c, i, date, date == today, mine, note, recipes, slots, ready, place,
                                onAdd = { sheet = PlanSheet.Add(date, it) },
                                onDish = { e -> if (e.recipeId in recipes && !e.leftover) nav.navigate(Routes.detail(e.recipeId)) else sheet = PlanSheet.Dish(e.id) },
                                onOptions = { sheet = PlanSheet.Dish(it.id) }, onDayMenu = { sheet = PlanSheet.Day(date) }, onNote = { sheet = PlanSheet.Note(date) },
                            )
                        }
                    }
                }
                TableEnd()
            }
            // once the painting has gone by, the days pass under the phone's clock
            ClockVeil(if (paperNow.dark) Color(0xFF34271B) else Color(0xFFD0A978)) { ((scroll.value - 60.dp.toPx()) / 60.dp.toPx()).coerceIn(0f, 1f) }
          }
            // ---- the plan becomes the shopping list ----
            val signature = Meals.shoppingSignature(entries)
            val kinds = entries.filter { it.recipeId in recipes && !it.leftover }.distinctBy { it.recipeId }.size
            PinnedBar {
                val stale = ready && shopped != null && shopped != signature
                val label = when {
                    stale -> "Plan changed · Update Grocery List"
                    shopped != null && kinds > 0 -> "Grocery List is up to date · Open"
                    kinds > 0 -> "Add to Grocery List · ${count(kinds, "recipe")}"
                    else -> "Open Grocery List"
                }
                BigButton(label, {
                    when { stale -> shop(); shopped != null || kinds == 0 -> openShopping(context); else -> sheet = PlanSheet.Shop }
                }, Modifier.padding(horizontal = 16.dp, vertical = 9.dp).widthIn(max = 640.dp).fillMaxWidth().onceKnown(ready).testTag("plan-shop"), enabled = ready, primary = stale || (shopped == null && kinds > 0), icon = Glyph.Bag)
            }
        }
    }

    PlannerSheets(c, nav, sheet, { sheet = it }, week, today, days, entries, notes, recipeList.orEmpty(), shop = ::shop)
}

/** Adds another week's plan to this one, with undo. */
internal suspend fun copyWeek(c: AppContainer, snack: SnackbarHostState, from: LocalDate, to: LocalDate, nothing: String) = tellCopied(c, snack, c.repo.copyWeek(from, to), nothing)
private suspend fun tellCopied(c: AppContainer, snack: SnackbarHostState, added: List<MealEntry>, nothing: String) {
    if (added.isEmpty()) snack.say(nothing) else snack.undoable("Copied ${count(added.size, "dish", "dishes")}") { c.repo.removeMeals(added) }
}

/** What the cat has written on the calendar it keeps. */
private fun catSays(week: LocalDate, today: LocalDate, days: List<LocalDate>, entries: List<MealEntry>, recipes: Map<String, Recipe>, ready: Boolean): String {
    if (!ready) return ""
    val tonight = entries.filter { it.date == today.toString() && MealSlot.of(it.slot) == MealSlot.DINNER }
    val dinners = entries.filter { MealSlot.of(it.slot) == MealSlot.DINNER }.distinctBy { it.date }.size
    return when {
        entries.isEmpty() -> "Let’s cook something good this week!"
        tonight.isNotEmpty() && tonight.all { it.cooked } -> "Mmm! What’s left for me?"
        tonight.isNotEmpty() -> "Tonight: ${Meals.titleOf(tonight.firstOrNull { it.recipeId.isNotEmpty() } ?: tonight.first(), recipes)}"
        dinners == days.size -> "Every dinner planned. Purrfect!"
        today in days -> "What’s for dinner tonight?"
        week.isAfter(today) -> if (dinners == 0) "No dinners planned yet" else "${count(dinners, "dinner")} planned so far"
        else -> "That was a good week!"
    }
}

/** The table everything lies on: light wood by day, dark by lamplight. */
@Composable
private fun Modifier.kitchenTable(): Modifier {
    val dark = paperNow.dark
    val side = if (dark) Color(0xFF241A12) else Color(0xFFAF7C49)
    return paper(if (dark) Color(0xFF34271B) else Color(0xFFC79E6B), grain = 0.75f)
        .drawBehind { drawRect(Brush.horizontalGradient(listOf(side.copy(alpha = 0f), side.copy(alpha = 0.75f)))) }
}

/** The kitchen above the week: its date and what the cat wrote are set by code, the calendar and the basket can be touched. */
@Composable
private fun PlannerTop(range: String, monthly: Boolean, dateHere: Boolean, says: String, onBack: () -> Unit, onWeek: () -> Unit, onGrocery: () -> Unit, onStep: (Long) -> Unit, onView: () -> Unit, onOptions: () -> Unit) {
    val scene = rememberPiece(SCENE); val around = if (scene != null) LocalArt.current.blurred(Pieces.path(SCENE)) else null
    val dark = paperNow.dark; val density = LocalDensity.current; val ink = Color(0xFF17392B)
    val inset = with(density) { WindowInsets.systemBars.union(WindowInsets.displayCutout).getTop(density).toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val wide = minOf(maxWidth, 640.dp); val unit = wide / 841f
        val extra = (inset + 58.dp - unit * 224f).coerceAtLeast(0.dp)   // the painted title always starts below the round buttons
        Canvas(Modifier.fillMaxWidth().height(unit * SCENE_HEIGHT + extra).drawWithContent {
            drawContent()
            if (dark) lampLight()
        }.background(Color(0xFFE9D3AE))) {
            val x = (size.width - wide.toPx()) / 2; val y = extra.toPx()
            if (around != null && (x > 1f || y > 1f)) drawImage(around, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
            if (scene != null) melting(x, wide.toPx()) { drawnOut(scene, 0.012f, x.toInt(), y, wide.toPx().toInt() + 1); drawImage(scene, dstOffset = IntOffset(x.toInt(), y.toInt()), dstSize = IntSize(wide.toPx().toInt() + 1, (unit * SCENE_HEIGHT).toPx().toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
        }
        // the painted table runs on into the one the week lies on
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(22.dp).background(Brush.verticalGradient(listOf(Color.Transparent, if (dark) Color(0xE62F2319) else Color(0xE6BF9461)))))
        Box(Modifier.padding(top = extra).size(wide, unit * SCENE_HEIGHT)) {
            fun area(l: Int, t: Int, r: Int, b: Int) = Modifier.offset(unit * l.toFloat(), unit * t.toFloat()).size(unit * (r - l).toFloat(), unit * (b - t).toFloat())
            // lettering sized with the painting, not with the text size: it belongs to the picture (the page repeats it where text is large)
            fun size(px: Float) = with(density) { (unit * px).toSp() }
            Box(area(272, 500, 510, 648).tour().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Choose a week", role = Role.Button, onClick = onWeek).semantics { contentDescription = "Cat calendar: choose a week" }.testTag("plan-calendar"))
            if (says.isNotEmpty()) Box(area(286, 527, 484, 622).rotate(-7f).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                FitText(says, TextStyle(fontFamily = HandFont, fontWeight = FontWeight.SemiBold, fontSize = size(33f), lineHeight = size(33f), color = if (dark) Color(0xFF1B2C22) else Color(0xFF23422F)), maxLines = 3, minScale = 0.62f, textAlign = TextAlign.Center)
            }
            Box(area(530, 280, 841, 635).tour().clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Shop this week", role = Role.Button, onClick = onGrocery).semantics { contentDescription = "Grocery basket: shop this week" }.testTag("plan-basket"))
            if (dateHere) {
                val y = unit * 343f - 24.dp
                IconButtonBox(if (monthly) "Previous month" else "Previous week", Glyph.ChevronLeft, ink, modifier = Modifier.offset((unit * 80f - 24.dp).coerceAtLeast(2.dp), y).tour(24.dp)) { onStep(-1) }
                IconButtonBox(if (monthly) "Next month" else "Next week", Glyph.Chevron, ink, modifier = Modifier.offset(unit * 466f - 24.dp, y).tour(24.dp)) { onStep(1) }
                Box(Modifier.offset(unit * 80f + 24.dp, y).size(unit * 386f - 48.dp, 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Choose a week", role = Role.Button, onClick = onWeek), contentAlignment = Alignment.Center) {
                    Text(range.uppercase(Locale.getDefault()), Modifier.wholeWords(line = true).semantics { contentDescription = range; liveRegion = LiveRegionMode.Polite }.testTag("range-label"), maxLines = 1, softWrap = false,
                        style = TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = size(36f), letterSpacing = size(3f), color = ink))
                }
            }
        }
        Row(Modifier.width(wide).padding(top = inset + 6.dp, start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BackChip(onBack); Spacer(Modifier.weight(1f))
            PaintedButton(if (monthly) "Week" else "Month", onView, Modifier.testTag(if (monthly) "view-week" else "view-month"), Tone.PAPER, if (monthly) Glyph.Rows else Glyph.Calendar, minHeight = 46.dp, fontSize = 15.5.sp, description = if (monthly) "Show the week" else "Show the month", maxLines = 1)
            Spacer(Modifier.width(9.dp))
            SealButton(Glyph.MoreVertical, "Week options", onOptions)
        }
    }
}
private const val SCENE = "planner_top"
private const val SCENE_HEIGHT = 655f

/** The week and its arrows in the person's own text size, for large text. */
@Composable
private fun RangeRow(range: String, monthly: Boolean, onStep: (Long) -> Unit, onWeek: () -> Unit) {
    val p = paperNow
    Row(Modifier.fillMaxWidth().tornPaper(p.lifted, p.fiber, seed = 3), verticalAlignment = Alignment.CenterVertically) {
        IconButtonBox(if (monthly) "Previous month" else "Previous week", Glyph.ChevronLeft, p.heading, size = 56.dp, iconSize = 30.dp) { onStep(-1) }
        Text(range.split(" – ").joinToString(" – ") { it.replace(' ', '\u00A0') }, Modifier.weight(1f).clickable(onClickLabel = "Choose a week", role = Role.Button, onClick = onWeek).padding(vertical = 12.dp).wholeWords().semantics { liveRegion = LiveRegionMode.Polite }.testTag("range-label"),
            color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
        IconButtonBox(if (monthly) "Next month" else "Next week", Glyph.Chevron, p.heading, size = 56.dp, iconSize = 30.dp) { onStep(1) }
    }
}

/** The near edge of the table, where the page ends. */
@Composable
private fun TableEnd() {
    val image = rememberPiece("table_end"); val dark = paperNow.dark
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        val one = minOf(maxWidth, 640.dp)
        Canvas(Modifier.fillMaxWidth().height(one * (190f / 841f)).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
            val w = one.toPx(); var x = (size.width - w) / 2; var flip = false
            while (x > 0) { x -= w; flip = !flip }
            // a wide table repeats the picture, every other one mirrored, so towel meets towel and bowl meets bowl
            while (x < size.width && image != null) {
                val at = x; val turned = flip
                drawContext.canvas.save()
                if (turned) { drawContext.transform.translate(at * 2 + w, 0f); drawContext.transform.scale(-1f, 1f, Offset.Zero) }
                drawImage(image, dstOffset = IntOffset(at.toInt(), 0), dstSize = IntSize(w.toInt() + 1, size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
                drawContext.canvas.restore()
                x += w; flip = !flip
            }
            if (dark) drawRect(Color(0xFFA9998A), blendMode = androidx.compose.ui.graphics.BlendMode.Modulate)
        }
    }
}

/** An empty week: two ways to fill it in one go. */
@Composable
private fun StartWithIdeas(hasRecipes: Boolean, onIdeas: () -> Unit, onCopy: () -> Unit) {
    val p = paperNow
    Column(Modifier.fillMaxWidth().tornPaper(p.lifted, p.fiber, seed = 77).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("A week with nothing planned", Modifier.wholeWords().semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 25.sp)
        Text(if (hasRecipes) "Touch a day to choose its dinner, or let your own recipes fill the week." else "Touch a day to write in what you’ll cook. Once you have recipes, they can fill the week for you.", color = p.soft, fontSize = 16.sp, lineHeight = 22.sp)
        PaintedButton("Plan it for me", onIdeas, Modifier.fillMaxWidth().testTag("plan-autofill"), Tone.GREEN, Glyph.ForkKnife, fontSize = 17.sp)
        InkLink("Copy last week", onCopy, Modifier.align(Alignment.CenterHorizontally), Glyph.Copies)
    }
}

private val herbs = listOf("day_sage", "day_garlic", "day_olive", "day_parsley", "day_basil", "day_cilantro", "day_rosemary")
private fun short(d: LocalDate, pattern: String) = d.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())).uppercase(Locale.getDefault())

/** A day that is over: one line that says what there was, and opens when it is touched. */
@Composable
private fun FoldedDay(index: Int, date: LocalDate, entries: List<MealEntry>, note: DayNote?, recipes: Map<String, Recipe>, ready: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val p = paperNow; val names = entries.map { Meals.titleOf(it, recipes) }; val said = names.joinToString(", ").ifEmpty { note?.text ?: if (ready) "Nothing planned" else "" }
    Row(
        modifier.fillMaxWidth().alpha(0.92f).tornPaper(p.page, p.fiber, seed = 91 + index * 7, amp = 1.8.dp, lift = 1.5.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Open ${Planner.dayLabel(date)}", role = Role.Button, onClick = onOpen)
            .heightIn(min = 48.dp).padding(start = 14.dp, end = 12.dp, top = 6.dp, bottom = 6.dp).semantics(mergeDescendants = true) { contentDescription = spokenDay(date) + (if (ready) ": $said" else "") + if (entries.isNotEmpty() && entries.all { it.cooked }) ", cooked" else "" }.testTag("day-fold:$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(short(date, "EEE"), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, softWrap = false)
        Text(said, Modifier.weight(1f).padding(horizontal = 12.dp), color = p.soft, fontSize = 15.sp, lineHeight = 19.sp, maxLines = if (largeText) 3 else 1, overflow = TextOverflow.Ellipsis)
        if (entries.isNotEmpty() && entries.all { it.cooked }) { Ink(Glyph.Check, p.heading, 18.dp); Spacer(Modifier.width(6.dp)) }
        Ink(Glyph.ChevronDown, p.soft, 18.dp)
    }
}

/** Lies nearer to the strip above it than the cards lie to each other. */
private fun Modifier.closeTo(above: Boolean) = if (!above) this else layout { m, c -> val r = m.measure(c); val up = 5.dp.roundToPx(); layout(r.width, r.height - up) { r.place(0, -up) } }

/** One day of the week on its own torn card. */
@Composable
private fun DayPaper(
    c: AppContainer, index: Int, date: LocalDate, isToday: Boolean, entries: List<MealEntry>, note: DayNote?, recipes: Map<String, Recipe>, slots: Set<String>, ready: Boolean,
    modifier: Modifier, onAdd: (MealSlot) -> Unit, onDish: (MealEntry) -> Unit, onOptions: (MealEntry) -> Unit, onDayMenu: () -> Unit, onNote: () -> Unit,
) {
    val p = paperNow; val large = largeText; val still = LocalReducedMotion.current; val name = Planner.dayLabel(date)
    val shown = MealSlot.entries.filter { s -> s.name in slots || entries.any { MealSlot.of(it.slot) == s } }
    val asked = if (entries.isEmpty()) (MealSlot.DINNER.takeIf { it.name in slots } ?: shown.firstOrNull { it != MealSlot.SNACK } ?: shown.firstOrNull()) else null
    val meals = MealSlot.entries.mapNotNull { s -> entries.filter { MealSlot.of(it.slot) == s }.takeIf { it.isNotEmpty() }?.let { s to it } }
    Column(modifier.fillMaxWidth().then(if (still) Modifier else Modifier.animateContentSize()).tornPaper(if (isToday) p.lifted else p.card, p.fiber, seed = 31 + index * 17, lift = if (isToday) 6.dp else 3.dp).testTag("day-card:$index").padding(top = 11.dp)) {
        val label: @Composable (Modifier) -> Unit = { mod ->
            val touch = mod.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "$name options", role = Role.Button, onClick = onDayMenu).semantics(mergeDescendants = true) { heading(); contentDescription = spokenDay(date) + if (isToday) ", today" else "" }.testTag("day-date:$index")
            if (large) Row(touch.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$name, ${Planner.dateLabel(date)}", Modifier.weight(1f, fill = false).wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp)
                if (isToday) Handwritten("today", Modifier.padding(start = 10.dp).rotate(-5f), 21.sp)
            } else Column(touch, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(short(date, "EEE"), Modifier.wholeWords(line = true), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 23.sp, maxLines = 1, softWrap = false)
                Text(short(date, "MMM d"), Modifier.wholeWords(line = true), color = p.heading, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                if (isToday) Handwritten("today", Modifier.padding(top = 5.dp).rotate(-6f), 23.sp) else ArtPiece(herbs[date.dayOfWeek.value - 1], Modifier.padding(top = 5.dp).width(36.dp), alpha = if (p.dark) 0.95f else 0.9f)
            }
        }
        if (large) label(Modifier.fillMaxWidth())
        Row(Modifier.padding(start = 10.dp, end = 4.dp)) {
            if (!large) { label(Modifier.width(61.dp)); Spacer(Modifier.width(9.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (!ready) Spacer(Modifier.height(DISH_H))   // as high as the question or the dish that comes here, so nothing below it moves
                else if (asked != null) Row(
                    Modifier.fillMaxWidth().tour().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Add", role = Role.Button) { onAdd(asked) }.semantics(mergeDescendants = true) { contentDescription = "Add to $name ${asked.label.lowercase()}" }.testTag("add:$index:${asked.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(DISH_W, DISH_H).drawBehind { drawRoundRect(p.rule.copy(alpha = 0.9f), Offset(1.5.dp.toPx(), 1.5.dp.toPx()), Size(size.width - 3.dp.toPx(), size.height - 3.dp.toPx()), CornerRadius(11.dp.toPx()), style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))) }, contentAlignment = Alignment.Center) { Ink(Glyph.Plus, p.accent, 26.dp) }
                    Handwritten(if (asked == MealSlot.SNACK) "A little something?" else "What’s for ${asked.label.lowercase()}?", Modifier.weight(1f).padding(horizontal = 12.dp), 25.sp, p.heading)
                }
                meals.forEach { (slot, dishes) ->
                    if (meals.size > 1 || slot != MealSlot.DINNER) Text(slot.label.uppercase(Locale.getDefault()), Modifier.padding(start = 1.dp).semantics { contentDescription = slot.label }, color = p.accent, fontSize = 12.5.sp, lineHeight = 15.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
                    dishes.forEachIndexed { n, e -> DishRow(c, e, recipes, n == 0 && (slot == MealSlot.DINNER || meals.size == 1), Modifier.testTag("dish:$index:${slot.name}:$n"), { onDish(e) }, { onOptions(e) }) }
                }
            }
        }
        if (note != null) Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp).painted(p.butter, seed = index + 5, corner = 10.dp, strength = 0.35f, pool = 0.03f).clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = "Edit the note", role = Role.Button, onClick = onNote).padding(horizontal = 12.dp, vertical = 8.dp).semantics(mergeDescendants = true) { }.testTag("note:$index"),
            verticalAlignment = Alignment.CenterVertically,
        ) { Ink(Glyph.Note, p.heading, 20.dp); Spacer(Modifier.width(10.dp)); Handwritten(note.text, Modifier.weight(1f), 21.sp, p.heading) }
        val more = shown.filter { it != asked }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                more.forEach { s -> InkLink(s.label, { onAdd(s) }, Modifier.semantics { contentDescription = "Add to $name ${s.label.lowercase()}" }.testTag("add:$index:${s.name}"), Glyph.Plus, p.soft, size = 14.5.sp) }
            }
            IconButtonBox("$name options", Glyph.More, p.soft) { onDayMenu() }
        }
    }
}
private val DISH_W = 98.dp
private val DISH_H = 74.dp

/** A dish on a day. The first of the main meal shows its picture large; sides and small meals take less room; a written one is a line of handwriting. */
@Composable
private fun DishRow(c: AppContainer, e: MealEntry, recipes: Map<String, Recipe>, main: Boolean, modifier: Modifier, onClick: () -> Unit, onOptions: () -> Unit) {
    val p = paperNow; val r = recipes[e.recipeId]; val title = Meals.titleOf(e, recipes)
    val minutes = if (!e.leftover) minutesLabel(r?.effectiveTotal) else null
    val servings = if (!e.leftover && r != null) e.servings ?: r.servings else null
    val course = Course.of(e.course)?.takeIf { it != Course.MAIN }?.label
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (r != null && !e.leftover) "Open recipe" else "Options", onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = if (r != null && main) Alignment.Top else Alignment.CenterVertically) {
            if (r != null) Box(Modifier.size(if (main) DISH_W else 74.dp, if (main) DISH_H else 56.dp)) {
                DishPicture(c, r, Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)).alpha(if (e.cooked) 0.5f else 1f), 420)
                if (e.cooked) Box(Modifier.align(Alignment.Center).size(34.dp).clip(CircleShape).background(p.green), contentAlignment = Alignment.Center) { Ink(Glyph.Check, p.onGreen, 22.dp) }
            } else Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { Ink(if (e.cooked) Glyph.Check else Glyph.Quill, if (e.cooked) p.heading else p.rule, 20.dp) }
            Column(Modifier.weight(1f).padding(start = if (r != null) 10.dp else 6.dp, end = if (main) 25.dp else 34.dp)) {
                if (r != null) RecipeName(title, if (main) 17.sp else 16.sp, if (main) 20.sp else 19.sp, if (largeText) 8 else 4, Modifier.wholeWords(), FontWeight.SemiBold)
                else Handwritten(title, Modifier.padding(top = 2.dp), 23.sp, p.heading, maxLines = 4)
                FlowRow(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (e.cooked) Bit(null, "Cooked"); if (e.leftover) Bit(null, "Leftovers"); if (course != null) Bit(null, course)
                    if (minutes != null) Bit(Glyph.Clock, minutes); if (servings != null) Bit(Glyph.People, "$servings", "serves $servings")
                }
            }
        }
        IconButtonBox("Options for $title", Glyph.MoreVertical, p.heading, iconSize = 22.dp, modifier = Modifier.align(if (r != null && main) Alignment.TopEnd else Alignment.CenterEnd).offset(x = 6.dp, y = if (r != null && main) (-9).dp else 0.dp)) { onOptions() }
    }
}

@Composable
private fun Bit(icon: ImageVector?, text: String, spoken: String = text) {
    val p = paperNow
    Row(Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Ink(icon, p.soft, 15.dp); Spacer(Modifier.width(4.dp)) }
        Text(text, color = p.soft, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
    }
}

/** The month as one sheet of a wall calendar, with a picture of what is planned on every day. */
@Composable
private fun MonthSheet(c: AppContainer, month: YearMonth, first: DayOfWeek, week: LocalDate, today: LocalDate, library: Map<String, Recipe>?, onDay: (LocalDate) -> Unit) {
    val p = paperNow; val large = largeText; val grid = remember(month, first) { Meals.monthGrid(month, first) }
    // Tagged with its days, like the week. Until the dishes and the recipes ([library]) are here, no day is called empty.
    val loaded by remember(grid) { c.repo.meals(grid.first(), grid.last()).map { grid to it } }.collectAsState(initial = null)
    val ready = library != null && loaded?.first == grid; val recipes = library.orEmpty()
    val entries = loaded?.takeIf { ready }?.second.orEmpty()
    val byDate = remember(entries) { entries.groupBy { it.date } }
    val planned = entries.filter { YearMonth.from(LocalDate.parse(it.date)) == month }.map { it.date }.distinct().size
    Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = 12).padding(horizontal = 9.dp, vertical = 12.dp).testTag("month-grid"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            grid.take(7).forEach { Text(short(it, if (large) "EEEEE" else "EEE"), Modifier.weight(1f).wholeWords(line = true), color = p.accent, textAlign = TextAlign.Center, fontSize = 12.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
        }
        grid.chunked(7).forEach { row ->
            Row(Modifier.fillMaxWidth().then(if (Planner.weekStart(row.first(), first) == week) Modifier.clip(RoundedCornerShape(10.dp)).background(p.sage.copy(alpha = 0.6f)) else Modifier), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { d ->
                    val meals = byDate[d.toString()].orEmpty(); val inMonth = YearMonth.from(d) == month
                    val lead = meals.sortedBy { if (MealSlot.of(it.slot) == MealSlot.DINNER) 0 else 1 }.let { l -> l.firstOrNull { recipes[it.recipeId]?.photo != null } ?: l.firstOrNull() }
                    val names = meals.joinToString(", ") { Meals.titleOf(it, recipes) }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).clickable(role = Role.Button, onClickLabel = "Open this day") { onDay(d) }.alpha(if (inMonth) 1f else 0.45f).padding(vertical = 3.dp)
                            .semantics(mergeDescendants = true) { contentDescription = spokenDay(d) + (if (d == today) ", today" else "") + if (ready) ": " + names.ifEmpty { "nothing planned" } else "" }.testTag("month:$d"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.then(if (d == today) Modifier.clip(CircleShape).background(p.button) else Modifier).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                            Text("${d.dayOfMonth}", Modifier.wholeWords(line = true), style = LiningFigures, color = if (d == today) p.onButton else p.heading, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 1, softWrap = false)
                        }
                        Box(Modifier.padding(top = 2.dp, start = 1.dp, end = 1.dp).fillMaxWidth().height(37.dp)) {
                            val picture = recipes[lead?.recipeId]?.photo
                            if (picture != null) PhotoImage(c.photos, picture, Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp)), "", maxEdge = 160, description = "", scale = ContentScale.Crop)
                            else if (lead != null) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp)).background(p.apricot), contentAlignment = Alignment.Center) { Ink(if (lead.recipeId.isEmpty()) Glyph.Quill else Glyph.ForkKnife, p.heading, 18.dp) }
                            if (meals.size > 1) Text("${meals.size}", Modifier.align(Alignment.BottomEnd).padding(2.dp).clip(RoundedCornerShape(6.dp)).background(p.lifted.copy(alpha = 0.92f)).padding(horizontal = 4.dp), style = LiningFigures, color = p.heading, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        Handwritten(if (!ready) "" else if (planned == 0) "Nothing planned yet. Touch a day to begin." else "${count(planned, "day")} planned this month", Modifier.fillMaxWidth().padding(top = 4.dp), 23.sp, align = TextAlign.Center)
    }
}
