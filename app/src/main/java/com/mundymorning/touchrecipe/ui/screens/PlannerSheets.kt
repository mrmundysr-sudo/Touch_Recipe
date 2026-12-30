package com.mundymorning.touchrecipe.ui.screens

import android.content.Context
import com.mundymorning.touchrecipe.data.MealReminders
import com.mundymorning.touchrecipe.core.planner.ReminderKind
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.provider.Settings
import android.os.Build
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.DayNote
import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.model.WeekMenu
import com.mundymorning.touchrecipe.core.planner.Course
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.core.search.RecipeSearch
import com.mundymorning.touchrecipe.core.search.Sort
import com.mundymorning.touchrecipe.shop.Parse
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random

private fun dayName(d: LocalDate) = "${Planner.dayLabel(d)}, ${Planner.dateLabel(d)}"

/** The shape every planner sheet shares. */
@Composable
private fun SheetColumn(title: String, onDismiss: () -> Unit, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) =
    PaperSheet(title, onDismiss, subtitle) { Column(Modifier.fillMaxWidth().testTag("plan-sheet"), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

@Composable
private fun Action(icon: ImageVector, label: String, tag: String, detail: String? = null, danger: Boolean = false, onClick: () -> Unit) = SheetAction(icon, label, onClick, Modifier.testTag(tag), detail, danger)

/** A small heading over a group of choices. */
@Composable
private fun Group(text: String) = Text(text, Modifier.padding(top = 6.dp).semantics { heading() }, color = paperNow.heading, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Stepper(label: String, value: String, tag: String, onLess: () -> Unit, onMore: () -> Unit) {
    val p = paperNow
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), color = p.heading, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        SealButton(Glyph.Minus, "Fewer", onLess, Modifier.testTag("$tag:less"))
        Text(value, Modifier.widthIn(min = 58.dp).padding(horizontal = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("$tag:value"), style = LiningFigures, color = p.heading, textAlign = TextAlign.Center, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        SealButton(Glyph.Plus, "More", onMore, Modifier.testTag("$tag:more"))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlannerSheets(
    c: AppContainer, nav: NavController, sheet: PlanSheet?, show: (PlanSheet?) -> Unit, week: LocalDate, today: LocalDate, days: List<LocalDate>,
    entries: List<MealEntry>, notes: List<DayNote>, recipeList: List<Recipe>, shop: (Set<LocalDate>?) -> Unit,
) {
    val scope = rememberLastingScope()   // an Undo must still work after the page is left
    val snack = LocalSnack.current
    val context = LocalContext.current
    val recipes = remember(recipeList) { recipeList.associateBy { it.id } }
    val slots by c.prefs.planSlots.collectAsState()
    val household by c.prefs.planServings.collectAsState()
    val sundayStart by c.prefs.sundayStart.collectAsState()
    // Read ahead of time, so the list is there the moment its sheet opens.
    val menus by remember { c.repo.menus() }.collectAsState(initial = emptyList())
    val close = { show(null) }
    fun act(block: suspend () -> Unit) { close(); scope.launch { block() } }
    fun removed(list: List<MealEntry>, message: String) = act { c.repo.removeMeals(list); snack.undoable(message) { c.repo.restoreMeals(list) } }
    fun added(list: List<MealEntry>, message: String) = scope.launch { snack.undoable(message) { c.repo.removeMeals(list) } }
    suspend fun weekText() = Meals.planText(week, c.repo.mealsFor(week, week.plusDays(6)), c.repo.notes(week, week.plusDays(6)).first(), recipes)

    when (sheet) {
        null -> Unit
        is PlanSheet.Add -> AddDishesSheet(c, sheet.date, sheet.slot, recipeList, household, close, onImport = { close(); nav.navigate(Routes.IMPORT) }) { list ->
            act { val done = c.repo.addMeals(list); if (done.isNotEmpty()) added(done, if (done.size == 1) "Added ${Meals.titleOf(done[0], recipes)}" else "Added ${count(done.size, "dish", "dishes")}") }
        }

        is PlanSheet.Dish -> entries.firstOrNull { it.id == sheet.id }?.let { e ->
            val r = recipes[e.recipeId]
            val title = Meals.titleOf(e, recipes)
            val slot = MealSlot.of(e.slot)
            val date = LocalDate.parse(e.date)
            val meal = entries.filter { it.date == e.date && it.slot == e.slot }
            SheetColumn(title, close, "${dayName(date)} · ${slot.label}") {
                if (r != null) {
                    if (r.directions.isNotEmpty() && !e.leftover) BigButton("Start cooking", { close(); nav.navigate(Routes.cook(r.id, e.servings)) }, Modifier.fillMaxWidth().testTag("dish-cook"), icon = Glyph.Pot)
                    PaintedButton("Open recipe", { close(); nav.navigate(Routes.detail(r.id)) }, Modifier.fillMaxWidth().testTag("dish-open"), Tone.PAPER, Glyph.Card, fontSize = 17.sp)
                }
                SwitchRow(Glyph.Check, "Cooked", e.cooked, { v -> scope.launch { c.repo.updateMeal(e.copy(cooked = v)) } }, Modifier.testTag("dish-cooked"))
                if (r != null && !e.leftover) {
                    val now = e.servings ?: r.servings ?: 4
                    Stepper("Servings", "$now", "dish-servings", { scope.launch { c.repo.updateMeal(e.copy(servings = (now - 1).coerceAtLeast(1))) } }, { scope.launch { c.repo.updateMeal(e.copy(servings = (now + 1).coerceAtMost(99))) } })
                }
                Group("Course")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Course.entries.forEach { course -> Choice(course.label, e.course == course.name, { scope.launch { c.repo.updateMeal(e.copy(course = if (e.course == course.name) "" else course.name)) } }, Modifier.testTag("course:${course.name}")) }
                }
                Action(Glyph.Calendar, "Move to another day or meal…", "dish-move") { show(PlanSheet.Place(e, move = true)) }
                Action(Glyph.Copies, "Copy to other days…", "dish-copy") { show(PlanSheet.Place(e, move = false)) }
                if (r != null && !e.leftover) Action(Glyph.Repeat, "Plan the leftovers", "dish-leftovers", "Adds it to lunch on ${Planner.dayLabel(date.plusDays(1))}, without shopping for it again") {
                    act {
                        val done = c.repo.addMeals(listOf(e.copy(date = date.plusDays(1).toString(), slot = MealSlot.LUNCH.name, leftover = true, cooked = false)))
                        added(done, "Leftovers planned for ${Planner.dayLabel(date.plusDays(1))} lunch")
                    }
                }
                if (meal.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaintedButton("Move up", { scope.launch { c.repo.reorderMeal(e, -1) } }, Modifier.weight(1f), Tone.PAPER, Glyph.Up, enabled = meal.first().id != e.id, minHeight = 48.dp, fontSize = 15.5.sp)
                    PaintedButton("Move down", { scope.launch { c.repo.reorderMeal(e, 1) } }, Modifier.weight(1f), Tone.PAPER, Glyph.Down, enabled = meal.last().id != e.id, minHeight = 48.dp, fontSize = 15.5.sp)
                }
                if (r == null) Action(Glyph.Bag, "Add to Grocery List", "dish-shop", "Puts “$title” on the list") {
                    act { c.shoppingList().add(Parse.quick(title), "Added from the meal plan"); snack.say("Added “$title” to your grocery list.") }
                }
                Action(Glyph.Phone, "Add to phone calendar", "dish-calendar", "Opens your calendar app to set a reminder") {
                    close()
                    if (!addToCalendar(context, date, slot, title)) scope.launch { snack.say("No calendar app was found on this phone.") }
                }
                Action(Glyph.Minus, "Remove from plan", "dish-remove", danger = true) { removed(listOf(e), "Removed $title") }
            }
        }

        is PlanSheet.Place -> PlaceSheet(sheet.entry, sheet.move, Meals.titleOf(sheet.entry, recipes), days, close) { dates, slot ->
            val e = sheet.entry
            act {
                if (sheet.move) {
                    c.repo.moveMeal(e, dates.first(), slot)
                    snack.undoable("Moved to ${Planner.dayLabel(dates.first())} ${slot.label.lowercase()}") { c.repo.updateMeal(e) }
                } else {
                    val done = c.repo.addMeals(dates.map { e.copy(date = it.toString(), slot = slot.name, cooked = false) })
                    added(done, "Copied to ${count(done.size, "day")}")
                }
            }
        }

        is PlanSheet.Day -> {
            val date = sheet.date
            val mine = entries.filter { it.date == date.toString() }
            SheetColumn(dayName(date), close) {
                Action(Glyph.Note, if (notes.any { it.date == date.toString() }) "Edit note" else "Add a note", "day-note", "Thaw the chicken, guests at 6…") { show(PlanSheet.Note(date)) }
                Action(Glyph.Plus, "Add a snack", "day-snack") { show(PlanSheet.Add(date, MealSlot.SNACK)) }
                if (mine.isNotEmpty()) {
                    Action(Glyph.Copies, "Copy this day to…", "day-copy") { show(PlanSheet.CopyDay(date)) }
                    Action(Glyph.Minus, "Clear this day", "day-clear", danger = true) { removed(mine, "Cleared ${Planner.dayLabel(date)}") }
                }
            }
        }

        is PlanSheet.CopyDay -> {
            var chosen by remember { mutableStateOf(setOf<LocalDate>()) }
            SheetColumn("Copy ${Planner.dayLabel(sheet.date)} to…", close, "Its meals are added to the days you choose.") {
                DateChips((days + days.map { it.plusWeeks(1) }).filter { it != sheet.date }, chosen) { d -> chosen = if (d in chosen) chosen - d else chosen + d }
                BigButton("Copy", {
                    act {
                        val mine = c.repo.mealsFor(sheet.date, sheet.date)
                        val done = c.repo.addMeals(chosen.sorted().flatMap { d -> mine.map { it.copy(date = d.toString(), cooked = false) } })
                        added(done, "Copied to ${count(chosen.size, "day")}")
                    }
                }, Modifier.fillMaxWidth().testTag("copy-day-go"), enabled = chosen.isNotEmpty())
            }
        }

        is PlanSheet.Note -> {
            var text by remember { mutableStateOf(notes.firstOrNull { it.date == sheet.date.toString() }?.text.orEmpty()) }
            SheetColumn("Note for ${Planner.dayLabel(sheet.date)}", close) {
                PaperField(text, { text = it.take(500) }, "What should the family remember?", example = "Thaw the chicken, guests at 6…", lines = 3, story = true, fieldTag = "note-field")
                BigButton("Save the note", { act { c.repo.setNote(sheet.date, text) } }, Modifier.fillMaxWidth().testTag("note-save"), icon = Glyph.Check)
            }
        }

        PlanSheet.Week -> SheetColumn("The week", close, Planner.rangeLabel(week)) {
            Action(Glyph.ForkKnife, "Plan it for me", "week-autofill", "Suggests recipes for empty meals") { show(PlanSheet.AutoFill) }
            Action(Glyph.Copies, "Copy last week here", "week-copy-last") { act { copyWeek(c, snack, week.minusWeeks(1), week, "Last week has nothing planned.") } }
            if (entries.isNotEmpty()) {
                Action(Glyph.Repeat, "Repeat this week next week", "week-copy-next") { act { copyWeek(c, snack, week, week.plusWeeks(1), "Nothing to copy.") } }
                Action(Glyph.Book, "Save as a menu", "week-save", "Plan it again any week") { show(PlanSheet.SaveMenu) }
            }
            Action(Glyph.Bell, "Meal reminders", "week-reminders", "A notification with what's planned") { show(PlanSheet.Reminders) }
            Action(Glyph.Folder, "Use a saved menu", "week-menus") { show(PlanSheet.Menus) }
            Action(Glyph.Share, "Share meal plan", "week-share") { act { shareText(context, "Meal plan", weekText()) } }
            Action(Glyph.Print, "Print meal plan", "week-print", "For the refrigerator door") { close(); nav.navigate(Routes.pages(Paper.WEEK)) }
            Action(Glyph.Filter, "Planner settings", "week-settings", "Which meals show, household size, first day") { show(PlanSheet.Options) }
            if (entries.isNotEmpty()) Action(Glyph.Minus, "Clear this week", "week-clear", danger = true) { removed(entries, "Cleared the week") }
        }

        PlanSheet.PickWeek -> {
            val first = if (sundayStart) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
            var datePicker by remember { mutableStateOf(false) }
            SheetColumn("Choose a week", close) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SealButton(Glyph.ChevronLeft, "The week before", { c.selectedWeek.value = week.minusWeeks(1) }, Modifier.testTag("week-prev"))
                    Text(Planner.rangeLabel(week), Modifier.weight(1f).padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = paperNow.heading, textAlign = TextAlign.Center, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
                    SealButton(Glyph.Chevron, "The week after", { c.selectedWeek.value = week.plusWeeks(1) }, Modifier.testTag("week-next"))
                }
                Action(Glyph.Undo, "Go to this week", "week-now") { c.selectedWeek.value = Planner.weekStart(today, first); close() }
                Action(Glyph.Calendar, "Pick a date…", "week-date") { datePicker = true }
                BigButton("Done", close, Modifier.fillMaxWidth().testTag("week-done"))
            }
            if (datePicker) {
                val st = rememberDatePickerState(initialSelectedDateMillis = week.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
                DatePickerDialog({ datePicker = false }, confirmButton = { TextButton({
                    st.selectedDateMillis?.let { ms -> c.selectedWeek.value = Planner.weekStart(java.time.Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(), first) }; datePicker = false; close()
                }) { Text("Select") } }, dismissButton = { TextButton({ datePicker = false }) { Text("Cancel") } }) { DatePicker(st) }
            }
        }

        PlanSheet.AutoFill -> AutoFillSheet(c, week, days, entries, recipeList, close) { picks ->
            act {
                val done = c.repo.addMeals(picks.map { MealEntry(it.date.toString(), it.recipe.id, household.takeIf { n -> n > 0 } ?: it.recipe.servings, slot = it.slot.name, course = Meals.courseOf(it.recipe).name) })
                added(done, "Planned ${count(done.size, "meal")}")
            }
        }

        PlanSheet.SaveMenu -> {
            var name by remember { mutableStateOf("") }
            SheetColumn("Save this week as a menu", close, "Using a name you already have replaces that menu.") {
                PaperField(name, { name = it.take(60) }, "Name of the menu", example = "Busy school week", fieldTag = "menu-name")
                BigButton("Save menu", { act { if (c.repo.saveMenu(name, week)) snack.say("Menu saved.") } }, Modifier.fillMaxWidth().testTag("menu-save"), icon = Glyph.Check)
            }
        }

        PlanSheet.Menus -> {
            var confirm by remember { mutableStateOf<WeekMenu?>(null) }
            SheetColumn("Saved menus", close, "A menu is added to the week of ${Planner.rangeLabel(week)}.") {
                if (menus.isEmpty()) Text("No menus yet. Plan a week you like, then choose “Save as a menu”.", color = paperNow.ink, fontSize = 16.sp, lineHeight = 23.sp)
                menus.forEach { menu ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Action(Glyph.Book, menu.name, "menu:${menu.name}", count(menu.items.size, "dish", "dishes")) {
                                act { val done = c.repo.applyMenu(menu, week); if (done.isEmpty()) snack.say("None of those recipes are saved any more.") else added(done, "Added “${menu.name}”") }
                            }
                        }
                        IconButtonBox("Delete menu ${menu.name}", Glyph.Trash, paperNow.error) { confirm = menu }
                    }
                }
            }
            confirm?.let { m -> ConfirmDialog("Delete this menu?", "“${m.name}” will be removed. Weeks already planned stay as they are.", "Delete", destructive = true, onDismiss = { confirm = null }, onConfirm = { confirm = null; scope.launch { c.repo.deleteMenu(m.id) } }) }
        }

        PlanSheet.Shop -> {
            val shoppable = entries.filter { it.recipeId in recipes && !it.leftover }
            val withMeals = days.filter { d -> shoppable.any { it.date == d.toString() } }
            // Days already gone are left unticked, unless that would leave nothing.
            val skipped = remember(week) { c.prefs.skippedDays(week.toString()) }
            var chosen by remember(withMeals) { mutableStateOf(withMeals.filter { !it.isBefore(today) && it.toString() !in skipped }.ifEmpty { withMeals }.toSet()) }
            SheetColumn("Shop for this week", close, "Ingredients are combined on your grocery list. Days you leave out are taken off it.") {
                if (withMeals.isEmpty()) Text("No recipes are planned this week.", color = paperNow.ink, fontSize = 16.sp)
                withMeals.forEach { d ->
                    val names = shoppable.filter { it.date == d.toString() }.joinToString(", ") { Meals.titleOf(it, recipes) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(d in chosen, role = Role.Checkbox) { v -> chosen = if (v) chosen + d else chosen - d }.testTag("shop-day:$d"), verticalAlignment = Alignment.CenterVertically) {
                        PaperCheck(d in chosen)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(dayName(d), color = paperNow.heading, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                            Text(names, color = paperNow.soft, fontSize = 14.5.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (withMeals.isNotEmpty()) BigButton("Add to Grocery List", { close(); shop(chosen) }, Modifier.fillMaxWidth().testTag("shop-go"), enabled = chosen.isNotEmpty(), icon = Glyph.Bag)
                BigButton("Open Grocery List", { close(); com.mundymorning.touchrecipe.shop.openShopping(context) }, Modifier.fillMaxWidth(), primary = false)
            }
        }

        PlanSheet.Reminders -> RemindersSheet(c, close)

        PlanSheet.Options -> SheetColumn("Planner settings", close) {
            Group("Meals shown on every day")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealSlot.entries.forEach { s -> Choice(s.label, s.name in slots, { val next = if (s.name in slots) slots - s.name else slots + s.name; if (next.isNotEmpty()) c.prefs.setPlanSlots(next) }, Modifier.testTag("show:${s.name}")) }
            }
            Text("A meal with something planned is always shown.", color = paperNow.soft, fontSize = 14.5.sp, lineHeight = 19.sp)
            Stepper("Servings for new meals", if (household == 0) "Recipe" else "$household", "household", { c.prefs.setPlanServings(household - 1) }, { c.prefs.setPlanServings(household + 1) })
            SwitchRow(Glyph.Calendar, "Week starts on Sunday", sundayStart, { v -> c.prefs.setSundayStart(v); c.selectedWeek.value = Planner.weekStart(week.plusDays(1), if (v) DayOfWeek.SUNDAY else DayOfWeek.MONDAY) })
            BigButton("Done", close, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateChips(dates: List<LocalDate>, chosen: Set<LocalDate>, onToggle: (LocalDate) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dates.forEach { d -> Choice(d.format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", java.util.Locale.getDefault())), d in chosen, { onToggle(d) }, Modifier.testTag("date:$d")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceSheet(entry: MealEntry, move: Boolean, title: String, days: List<LocalDate>, onDismiss: () -> Unit, onGo: (List<LocalDate>, MealSlot) -> Unit) {
    var chosen by remember { mutableStateOf(if (move) setOf(LocalDate.parse(entry.date)) else emptySet()) }
    var slot by remember { mutableStateOf(MealSlot.of(entry.slot)) }
    SheetColumn(if (move) "Move “$title”" else "Copy “$title”", onDismiss, if (move) "Choose a day and a meal." else "Choose one or more days.") {
        DateChips(days + days.map { it.plusWeeks(1) }, chosen) { d -> chosen = if (move) setOf(d) else if (d in chosen) chosen - d else chosen + d }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MealSlot.entries.forEach { s -> Choice(s.label, slot == s, { slot = s }, Modifier.testTag("slot:${s.name}")) } }
        BigButton(if (move) "Move" else "Copy", { onGo(chosen.sorted(), slot) }, Modifier.fillMaxWidth().testTag("place-go"), enabled = chosen.isNotEmpty())
    }
}

private enum class Pick(val label: String) { ALL("All"), FAVORITES("Favorites"), RECENT("Recent"), MAIN("Mains"), SIDE("Sides"), STARTER("Starters"), DESSERT("Desserts"), DRINK("Drinks") }

/** Choose any number of recipes, or write something in, for one meal. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddDishesSheet(c: AppContainer, date: LocalDate, startSlot: MealSlot, recipes: List<Recipe>, household: Int, onDismiss: () -> Unit, onImport: () -> Unit, onAdd: (List<MealEntry>) -> Unit) {
    var slot by remember { mutableStateOf(startSlot) }
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Pick.ALL) }
    var chosen by remember { mutableStateOf(listOf<String>()) }
    var written by remember { mutableStateOf("") }
    val recent by produceRecent(c, date)
    val list = remember(recipes, q, filter, recent) {
        val found = RecipeSearch.filter(recipes, emptyList(), q, null, false, Sort.TITLE)
        when (filter) {
            Pick.ALL -> found
            Pick.FAVORITES -> found.filter { it.favorite }
            Pick.RECENT -> recent.mapNotNull { id -> found.firstOrNull { it.id == id } }
            else -> found.filter { Meals.courseOf(it).name == filter.name }
        }
    }
    fun entries(extra: String? = null): List<MealEntry> {
        val picked = chosen.mapNotNull { id -> recipes.firstOrNull { it.id == id } }
            .map { MealEntry(date.toString(), it.id, household.takeIf { n -> n > 0 } ?: it.servings, slot = slot.name, course = Meals.courseOf(it).name) }
        return picked + listOfNotNull((extra ?: written).trim().takeIf { it.isNotEmpty() }?.let { MealEntry(date.toString(), slot = slot.name, title = it.take(120)) })
    }
    val p = paperNow
    PaperSheet(if (slot == MealSlot.SNACK) "A snack for ${Planner.dayLabel(date)}" else "${Planner.dayLabel(date)} ${slot.label.lowercase()}", onDismiss, scroll = false) {
        Column(Modifier.fillMaxHeight(0.9f).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyColumn(Modifier.weight(1f).testTag("picker-list")) {
                item {
                    Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChipLine { MealSlot.entries.forEach { s -> Choice(s.label, slot == s, { slot = s }, Modifier.testTag("add-slot:${s.name}")) } }
                        if (recipes.isNotEmpty()) SearchField(q, { q = it }, "Search your recipes", tag = "picker-search")
                        if (recipes.size > 5) ChipLine { Pick.entries.forEach { f -> Choice(f.label, filter == f, { filter = f }, Modifier.testTag("filter:${f.name}")) } }
                    }
                }
                items(list, key = { it.id }) { r ->
                    val on = r.id in chosen
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).ruled(p.line).toggleable(on, role = Role.Checkbox) { v -> chosen = if (v) chosen + r.id else chosen - r.id }.padding(vertical = 8.dp).testTag("pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                        PhotoImage(c.photos, r.photo, Modifier.size(74.dp, 56.dp).clip(RoundedCornerShape(10.dp)), r.title, maxEdge = 240)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(r.title.ifBlank { "Untitled recipe" }, Modifier.weight(1f, fill = false), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (r.favorite) { Spacer(Modifier.width(6.dp)); Ink(Glyph.HeartFull, p.accent, 15.dp, Modifier.semantics { contentDescription = "Favorite" }) }
                            }
                            val meta = metaLine(r); if (meta.isNotEmpty()) Text(meta, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        PaperCheck(on)
                    }
                }
                if (list.isEmpty()) item {
                    Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (recipes.isEmpty()) "You have no saved recipes yet. Write in what you'll cook, or bring in a recipe first." else "No recipes match.", color = p.ink, fontSize = 16.sp, lineHeight = 23.sp)
                        if (recipes.isEmpty()) PaintedButton("Bring in a recipe", onImport, Modifier.fillMaxWidth(), Tone.PAPER, Glyph.Card, fontSize = 17.sp)
                    }
                }
                item {
                    Column(Modifier.padding(top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperField(written, { written = it.take(120) }, if (recipes.isEmpty()) "What will it be?" else "Or write it in", example = "Garlic bread", fieldTag = "written-field")
                        ChipLine { listOf("Leftovers", "Eating out", "Takeout").forEach { quick -> Choice(quick, false, { onAdd(entries(quick)) }, Modifier.testTag("quick:$quick")) } }
                    }
                }
            }
            val count = entries().size
            BigButton(if (count <= 1) "Add to plan" else "Add $count dishes", { onAdd(entries()) }, Modifier.fillMaxWidth().testTag("add-go"), enabled = count > 0, icon = Glyph.Check)
        }
    }
}

/** Recipes planned in the three weeks up to [date], most recent first. */
@Composable
private fun produceRecent(c: AppContainer, date: LocalDate): State<List<String>> {
    val state = remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(date) {
        state.value = c.repo.mealsFor(date.minusWeeks(3), date).sortedByDescending { it.date }.map { it.recipeId }.filter { it.isNotEmpty() }.distinct()
    }
    return state
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoFillSheet(c: AppContainer, week: LocalDate, days: List<LocalDate>, entries: List<MealEntry>, recipes: List<Recipe>, onDismiss: () -> Unit, onAdd: (List<Meals.Suggestion>) -> Unit) {
    var slots by remember { mutableStateOf(setOf(MealSlot.DINNER)) }
    var favorites by remember { mutableStateOf(false) }
    var seed by remember { mutableIntStateOf(Random.nextInt()) }
    var dropped by remember { mutableStateOf(setOf<Pair<LocalDate, MealSlot>>()) }
    val recent by produceRecent(c, week.minusDays(1))
    val today = LocalDate.now()
    val open = days.filter { !it.isBefore(today) }.ifEmpty { days }
    val picks = remember(recipes, entries, slots, favorites, seed, recent) { Meals.suggest(recipes, entries, open, slots, favorites, recent.toSet(), Random(seed)) }
    val kept = picks.filter { (it.date to it.slot) !in dropped }
    SheetColumn("Plan it for me", onDismiss, "Suggestions from your own recipes for meals that are still empty.") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER).forEach { s -> Choice(s.label, s in slots, { slots = if (s in slots) slots - s else slots + s; dropped = emptySet() }, Modifier.testTag("fill:${s.name}")) }
            Choice("Favorites only", favorites, { favorites = !favorites; dropped = emptySet() })
        }
        if (kept.isEmpty()) Text("Nothing to suggest. Those meals may be full, or no recipes fit. Recipes in the Breakfast category are used for breakfast.", color = paperNow.ink, fontSize = 16.sp, lineHeight = 23.sp)
        kept.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().ruled(paperNow.line).padding(vertical = 5.dp).testTag("suggest:${s.date}:${s.slot.name}")) {
                PhotoImage(c.photos, s.recipe.photo, Modifier.size(74.dp, 56.dp).clip(RoundedCornerShape(10.dp)), s.recipe.title, maxEdge = 240)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("${Planner.dayLabel(s.date)} · ${s.slot.label}", color = paperNow.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.recipe.title.ifBlank { "Untitled recipe" }, color = paperNow.heading, fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 21.sp)
                }
                IconButtonBox("Leave ${Planner.dayLabel(s.date)} ${s.slot.label.lowercase()} empty", Glyph.Close, paperNow.soft, iconSize = 20.dp) { dropped = dropped + (s.date to s.slot) }
            }
        }
        PaintedButton("Show me others", { seed = Random.nextInt(); dropped = emptySet() }, Modifier.fillMaxWidth(), Tone.PAPER, Glyph.Repeat, fontSize = 17.sp)
        BigButton(if (kept.isEmpty()) "Add to plan" else "Add ${count(kept.size, "meal")} to plan", { onAdd(kept) }, Modifier.fillMaxWidth().testTag("fill-go"), enabled = kept.isNotEmpty(), icon = Glyph.Check)
    }
}

/** Opens the phone's calendar with the meal filled in; no calendar permission is needed. */
private fun addToCalendar(context: Context, date: LocalDate, slot: MealSlot, title: String): Boolean = try {
    val hour = when (slot) { MealSlot.BREAKFAST -> 8; MealSlot.LUNCH -> 12; MealSlot.SNACK -> 15; MealSlot.DINNER -> 18 }
    val start = date.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    context.startActivity(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, "${if (slot == MealSlot.SNACK) "Snack" else slot.label}: $title")
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: Exception) { false }

/** Which reminders are on and when. Turning the first one on asks Android for permission to notify. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemindersSheet(c: AppContainer, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val times by c.prefs.reminders.collectAsState()
    var allowed by remember { mutableStateOf(MealReminders.canNotify(context)) }
    var picking by remember { mutableStateOf<ReminderKind?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = MealReminders.canNotify(context) }
    // Coming back from Android's settings, check again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) allowed = MealReminders.canNotify(context) }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    fun save(next: Map<ReminderKind, Int>) { c.prefs.setReminders(next); MealReminders.sync(context, next) }
    fun clock(minutes: Int) = android.text.format.DateFormat.getTimeFormat(context).format(
        java.util.Date(LocalDate.now().atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))

    SheetColumn("Meal reminders", onDismiss, "A notification with what you've planned. Nothing is sent for an empty meal or one already cooked.") {
        val p = paperNow
        if (!allowed && times.isNotEmpty()) Column(Modifier.fillMaxWidth().painted(p.butter, seed = 9, strength = 0.35f, pool = 0.03f).padding(14.dp).testTag("reminders-blocked"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Ink(Glyph.Warn, p.error, 22.dp); Text("Notifications are off for Touch Recipe, so reminders can't appear.", Modifier.padding(start = 10.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp) }
            PaintedButton("Open notification settings", { runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } }, Modifier.fillMaxWidth(), Tone.PAPER, minHeight = 48.dp, fontSize = 16.sp)
        }
        ReminderKind.entries.forEach { kind ->
            val on = times[kind]
            Column {
                SwitchRow(Glyph.Bell, kind.label, on != null, { v ->
                    save(if (v) times + (kind to kind.defaultMinutes) else times - kind)
                    if (v && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }, Modifier.testTag("remind:${kind.name}"), kind.detail)
                if (on != null) InkLink("At ${clock(on)}", { picking = kind }, Modifier.padding(start = 52.dp).testTag("remind-time:${kind.name}").semantics { contentDescription = "${kind.label} reminder time, ${clock(on)}. Change" }, Glyph.Clock, size = 17.sp)
            }
        }
        Text("Reminders can arrive a few minutes late when the phone is saving battery.", color = p.soft, fontSize = 14.5.sp, lineHeight = 20.sp)
        BigButton("Done", onDismiss, Modifier.fillMaxWidth())
    }
    picking?.let { kind ->
        val start = times[kind] ?: kind.defaultMinutes
        val state = rememberTimePickerState(start / 60, start % 60, android.text.format.DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("${kind.label} reminder") },
            text = { TimeInput(state) },
            confirmButton = { TextButton({ save(times + (kind to state.hour * 60 + state.minute)); picking = null }, Modifier.testTag("time-ok")) { Text("Set") } },
            dismissButton = { TextButton({ picking = null }) { Text("Cancel") } },
        )
    }
}

/** A choice among several, small enough for a few to stand beside each other. */
@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Chip(label, selected, onClick, modifier, small = true)

/** Choices on one line that can be moved along sideways, out to the edges of the sheet. */
@Composable
private fun ChipLine(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
