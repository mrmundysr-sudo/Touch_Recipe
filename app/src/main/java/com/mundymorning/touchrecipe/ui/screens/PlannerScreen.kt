package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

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

@Composable
fun PlannerScreen(c: AppContainer, nav: NavController) {
    val week by c.selectedWeek.collectAsState()
    val days = remember(week) { Planner.days(week) }
    // Tagged with its week, so last week's dishes are never mistaken for this one's while it loads.
    val loaded by remember(week) { c.repo.meals(week, week.plusDays(6)).map { week to it } }.collectAsState(initial = null)
    val ready = loaded?.first == week
    val entries = loaded?.takeIf { it.first == week }?.second.orEmpty()
    val notes by remember(week) { c.repo.notes(week, week.plusDays(6)) }.collectAsState(initial = emptyList())
    val recipeList by remember { c.repo.recipes() }.collectAsState(initial = emptyList())
    val recipes = remember(recipeList) { recipeList.associateBy { it.id } }
    val slots by c.prefs.planSlots.collectAsState()
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<PlanSheet?>(null) }
    var month by remember { mutableStateOf<YearMonth?>(null) }
    var shopped by remember(week) { mutableStateOf(c.prefs.shoppedPlan(week.toString())) }
    var showDay by remember { mutableStateOf<LocalDate?>(null) }
    val today = LocalDate.now()
    val sundayStart by c.prefs.sundayStart.collectAsState()
    val firstDay = if (sundayStart) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
    val places = remember(week) { days.associateWith { BringIntoViewRequester() } }
    LaunchedEffect(showDay, month, week) {
        val d = showDay ?: return@LaunchedEffect
        if (month == null && d in places) { withFrameNanos { }; places.getValue(d).bringIntoView(); showDay = null }
    }

    fun shop(chosen: Set<LocalDate>? = null) {
        scope.launch {
            try {
                c.shopWeek(week, chosen)
                shopped = c.prefs.shoppedPlan(week.toString())
                withContext(Dispatchers.Main.immediate) { openShopping(context) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { snack.say("The grocery list couldn't be updated. Your plan is unchanged.") }
        }
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).semantics { paneTitle = "Meal Planner" }.statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("planner-list")) {
            PlannerHeader(week, onBack = { nav.goBackOr(Routes.HUB) }, onWeek = { sheet = PlanSheet.PickWeek }, onGrocery = { sheet = PlanSheet.Shop })
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // ---- which week or month ----
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val m = month
                    IconButtonBox(if (m == null) "Previous week" else "Previous month", com.mundymorning.touchrecipe.ui.art.Glyph.ChevronLeft, MaterialTheme.colorScheme.primary) { if (m == null) c.selectedWeek.value = week.minusWeeks(1) else month = m.minusMonths(1) }
                    FitText(
                        if (m == null) Planner.rangeLabel(week) else m.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                        MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                        Modifier.weight(1f).clickable(onClickLabel = "Choose a week", role = Role.Button) { sheet = PlanSheet.PickWeek }.padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("range-label"),
                        textAlign = TextAlign.Center, minScale = 0.65f,
                    )
                    IconButtonBox(if (m == null) "Next week" else "Next month", com.mundymorning.touchrecipe.ui.art.Glyph.Chevron, MaterialTheme.colorScheme.primary) { if (m == null) c.selectedWeek.value = week.plusWeeks(1) else month = m.plusMonths(1) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlanChip("Week", month == null, { month = null }, Modifier.testTag("view-week"))
                    PlanChip("Month", month != null, { month = YearMonth.from(if (today in days) today else week.plusDays(3)) }, Modifier.testTag("view-month"))
                    Spacer(Modifier.weight(1f))
                    TextButton({ month = null; c.selectedWeek.value = Planner.weekStart(today, firstDay); showDay = today }, Modifier.testTag("plan-today")) { Text("Today") }
                    IconButtonBox("Week options", com.mundymorning.touchrecipe.ui.art.Glyph.MoreVertical, MaterialTheme.colorScheme.primary) { sheet = PlanSheet.Week }
                }

                val m = month
                if (m != null) {
                    MonthView(c, m, firstDay, week) { day -> month = null; c.selectedWeek.value = Planner.weekStart(day, firstDay); showDay = day }
                } else {
                    DayStrip(days, entries, today) { showDay = it }
                    if (ready && entries.isEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Nothing planned this week", style = MaterialTheme.typography.titleLarge)
                                Text("Tap “＋ Add” on any meal, or start with a few suggestions.", style = MaterialTheme.typography.bodyMedium)
                                BigButton("Plan it for me", { sheet = PlanSheet.AutoFill }, Modifier.fillMaxWidth().testTag("plan-autofill"))
                                BigButton("Copy last week", { scope.launch { copyWeek(c, snack, week.minusWeeks(1), week, "Last week has nothing planned.") } }, Modifier.fillMaxWidth(), primary = false)
                            }
                        }
                    }
                    days.forEachIndexed { i, date ->
                        DayCard(
                            c, i, date, date == today, entries.filter { it.date == date.toString() }, notes.firstOrNull { it.date == date.toString() }, recipes, slots,
                            Modifier.bringIntoViewRequester(places.getValue(date)),
                            onAdd = { sheet = PlanSheet.Add(date, it) },
                            onDish = { e -> if (e.recipeId in recipes && !e.leftover) nav.navigate(Routes.detail(e.recipeId)) else sheet = PlanSheet.Dish(e.id) },
                            onOptions = { sheet = PlanSheet.Dish(it.id) },
                            onDayMenu = { sheet = PlanSheet.Day(date) },
                            onNote = { sheet = PlanSheet.Note(date) },
                        )
                    }
                }
            }
        }
        // ---- the plan becomes the shopping list ----
        val signature = Meals.shoppingSignature(entries)
        val count = entries.filter { it.recipeId in recipes && !it.leftover }.distinctBy { it.recipeId }.size
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                val stale = ready && shopped != null && shopped != signature
                val label = when {
                    stale -> "Plan changed · Update Grocery List"
                    shopped != null && count > 0 -> "Grocery List is up to date · Open"
                    count > 0 -> "Add to Grocery List · $count ${if (count == 1) "recipe" else "recipes"}"
                    else -> "Open Grocery List"
                }
                BigButton(label, {
                    when { stale -> shop(); shopped != null || count == 0 -> openShopping(context); else -> sheet = PlanSheet.Shop }
                }, Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag("plan-shop"), primary = stale || (shopped == null && count > 0))
            }
        }
    }

    }

    PlannerSheets(c, nav, sheet, { sheet = it }, week, days, entries, notes, recipeList, shop = ::shop)
}

/** Adds another week's plan to this one, with undo. */
internal suspend fun copyWeek(c: AppContainer, snack: SnackbarHostState, from: LocalDate, to: LocalDate, nothing: String) {
    val added = c.repo.copyWeek(from, to)
    if (added.isEmpty()) snack.say(nothing) else snack.undoable("Copied ${added.size} ${if (added.size == 1) "dish" else "dishes"}") { c.repo.removeMeals(added) }
}

/** The painted calendar-and-basket scene at the top of the planner; its calendar and basket stay tappable. */
@Composable
private fun PlannerHeader(week: LocalDate, onBack: () -> Unit, onWeek: () -> Unit, onGrocery: () -> Unit) {
    val context = LocalContext.current
    var art by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) {
        art = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("art/planner/clean.webp").use { BitmapFactory.decodeStream(it) }.let { Bitmap.createBitmap(it, 0, 0, 841, HEADER_HEIGHT) } }.getOrNull()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(841f / HEADER_HEIGHT).background(Palette.CreamDeep)) {
        val unit = maxWidth / 841f
        fun area(l: Int, t: Int, r: Int, b: Int) = Modifier.offset(unit * l.toFloat(), unit * t.toFloat()).size(unit * (r - l).toFloat(), unit * (b - t).toFloat())
        art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (MaterialTheme.colorScheme.background.luminance() < 0.4f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
        // The painted box under the title holds the week.
        Box(area(133, 194, 407, 253).clickable(onClickLabel = "Choose a week", role = Role.Button, onClick = onWeek), contentAlignment = Alignment.Center) {
            // Sized with the painting, not the text-size setting: it has to stay inside the painted box.
            val size = with(LocalDensity.current) { (unit * 28f).toSp() }
            // Fill the box so the dash painted into the artwork doesn't show through the dates.
            Box(Modifier.fillMaxSize().padding(horizontal = unit * 6f, vertical = unit * 6f).background(Color(0xFFF7EDD7), RoundedCornerShape(unit * 8f)))
            FitText(Planner.rangeLabel(week), TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = size, color = Palette.Ink), textAlign = TextAlign.Center, modifier = Modifier.testTag("week-label"))
        }
        Box(area(262, 376, 514, 520).clickable(onClickLabel = "Choose a week", role = Role.Button, onClick = onWeek).semantics { contentDescription = "Cat calendar: choose a week" }.testTag("plan-calendar"))
        Box(area(530, 150, 841, 505).clickable(onClickLabel = "Shop this week", role = Role.Button, onClick = onGrocery).semantics { contentDescription = "Grocery basket: shop this week" }.testTag("plan-basket"))
        BackChip(onBack, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}
private const val HEADER_HEIGHT = 525

@Composable
private fun DayStrip(days: List<LocalDate>, entries: List<MealEntry>, today: LocalDate, onPick: (LocalDate) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        days.forEachIndexed { i, d ->
            val n = entries.count { it.date == d.toString() }
            val now = d == today
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                    .clickable(role = Role.Button, onClickLabel = "Show ${Planner.dayLabel(d)}") { onPick(d) }
                    .padding(vertical = 6.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "${Planner.dayLabel(d)} ${Planner.dateLabel(d)}, $n planned" }
                    .testTag("strip:$i"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val ink = if (now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                Text(d.format(DateTimeFormatter.ofPattern("EEEEE")), fontSize = 12.sp, color = ink, maxLines = 1)
                Text("${d.dayOfMonth}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (n > 0) (if (now) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.secondary) else Color.Transparent))
            }
        }
    }
}

@Composable
private fun DayCard(
    c: AppContainer, index: Int, date: LocalDate, isToday: Boolean, entries: List<MealEntry>, note: DayNote?, recipes: Map<String, Recipe>, slots: Set<String>,
    modifier: Modifier, onAdd: (MealSlot) -> Unit, onDish: (MealEntry) -> Unit, onOptions: (MealEntry) -> Unit, onDayMenu: () -> Unit, onNote: () -> Unit,
) {
    Card(
        modifier.fillMaxWidth().testTag("day-card:$index"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (isToday) 2.dp else 1.dp, if (isToday) MaterialTheme.colorScheme.secondary else Palette.Brass.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                    Text(if (isToday) "Today · ${Planner.dayLabel(date)}" else Planner.dayLabel(date), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val time = entries.filter { !it.cooked && !it.leftover }.sumOf { recipes[it.recipeId]?.effectiveTotal ?: 0 }
                    Text(
                        listOfNotNull(Planner.dateLabel(date), minutesLabel(time.takeIf { it > 0 })?.let { "$it of cooking" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("day-date:$index"),
                    )
                }
                IconButtonBox("${Planner.dayLabel(date)} options", com.mundymorning.touchrecipe.ui.art.Glyph.MoreVertical, MaterialTheme.colorScheme.primary) { onDayMenu() }
            }
            MealSlot.entries.forEach { slot ->
                val dishes = entries.filter { MealSlot.of(it.slot) == slot }
                if (dishes.isEmpty() && slot.name !in slots) return@forEach
                HorizontalDivider(Modifier.padding(end = 6.dp), color = Palette.Brass.copy(alpha = 0.3f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(slot.label.uppercase(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ onAdd(slot) }, Modifier.heightIn(min = 44.dp).semantics { contentDescription = "Add to ${Planner.dayLabel(date)} ${slot.label.lowercase()}" }.testTag("add:$index:${slot.name}")) { Text("＋ Add") }
                }
                dishes.forEachIndexed { n, e -> DishRow(c, e, recipes, Modifier.testTag("dish:$index:${slot.name}:$n"), { onDish(e) }, { onOptions(e) }) }
            }
            if (note != null) {
                Text(
                    "✎ " + note.text,
                    Modifier.fillMaxWidth().padding(top = 6.dp, end = 6.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClickLabel = "Edit note", role = Role.Button, onClick = onNote).padding(10.dp).testTag("note:$index"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun DishRow(c: AppContainer, e: MealEntry, recipes: Map<String, Recipe>, modifier: Modifier, onClick: () -> Unit, onOptions: () -> Unit) {
    val r = recipes[e.recipeId]
    val title = Meals.titleOf(e, recipes)
    val facts = listOfNotNull(
        if (e.cooked) "✓ Cooked" else null,
        if (e.leftover) "Leftovers" else null,
        Course.of(e.course)?.takeIf { it != Course.MAIN }?.label,
        if (!e.leftover) minutesLabel(r?.effectiveTotal) else null,
        if (!e.leftover && r != null) (e.servings ?: r.servings)?.let { "serves $it" } else null,
    ).joinToString(" · ")
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (r != null && !e.leftover) "Open recipe" else "Options", onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val picture = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).alpha(if (e.cooked) 0.55f else 1f)
        if (r != null) PhotoImage(c.photos, r.photo, picture, r.title, maxEdge = 200)
        else Box(picture.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Text("✎", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(title, fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (e.cooked) TextDecoration.LineThrough else null, color = MaterialTheme.colorScheme.onSurface)
            if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButtonBox("Options for $title", com.mundymorning.touchrecipe.ui.art.Glyph.More, MaterialTheme.colorScheme.primary) { onOptions() }
    }
}

@Composable
private fun MonthView(c: AppContainer, month: YearMonth, first: DayOfWeek, week: LocalDate, onDay: (LocalDate) -> Unit) {
    val grid = remember(month, first) { Meals.monthGrid(month, first) }
    val entries by remember(grid) { c.repo.meals(grid.first(), grid.last()) }.collectAsState(initial = emptyList())
    val byDate = entries.groupBy { it.date }
    val today = LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("month-grid")) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            grid.take(7).forEach { Text(it.format(DateTimeFormatter.ofPattern("EEE")), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
        }
        grid.chunked(7).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { d ->
                    val meals = byDate[d.toString()].orEmpty()
                    val inMonth = YearMonth.from(d) == month
                    Column(
                        Modifier.weight(1f).heightIn(min = 62.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (Planner.weekStart(d, first) == week) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                            .border(if (d == today) 2.dp else 0.dp, if (d == today) MaterialTheme.colorScheme.secondary else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { onDay(d) }.alpha(if (inMonth) 1f else 0.4f).padding(vertical = 4.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "${Planner.dayLabel(d)} ${Planner.dateLabel(d)}, ${meals.size} planned" }
                            .testTag("month:$d"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("${d.dayOfMonth}", fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                        // one dot for each meal of the day that has something planned
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 3.dp)) {
                            MealSlot.entries.filter { s -> meals.any { MealSlot.of(it.slot) == s } }.forEach { Box(Modifier.size(7.dp).clip(CircleShape).background(slotColor(it))) }
                        }
                        if (meals.isNotEmpty()) Text("${meals.size}", fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            MealSlot.entries.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(CircleShape).background(slotColor(s))); Text(" ${s.label}", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

private fun slotColor(s: MealSlot) = when (s) {
    MealSlot.BREAKFAST -> Color(0xFFE0A11B); MealSlot.LUNCH -> Color(0xFF3F8F5F); MealSlot.DINNER -> Palette.Tomato; MealSlot.SNACK -> Color(0xFF7A5AA6)
}
