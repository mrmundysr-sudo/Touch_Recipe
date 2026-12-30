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
import com.mundymorning.touchrecipe.ui.components.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random

private fun dayName(d: LocalDate) = "${Planner.dayLabel(d)}, ${Planner.dateLabel(d)}"

/** A scrolling bottom sheet with a title, the shape every planner sheet shares. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetColumn(title: String, onDismiss: () -> Unit, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).testTag("plan-sheet"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun Action(label: String, tag: String, detail: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp).testTag(tag), verticalArrangement = Arrangement.Center) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Stepper(label: String, value: String, tag: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onLess, Modifier.size(48.dp).semantics { contentDescription = "Fewer" }.testTag("$tag:less"), contentPadding = PaddingValues(0.dp)) { Text("−", fontSize = 22.sp) }
        Text(value, Modifier.widthIn(min = 56.dp).testTag("$tag:value"), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onMore, Modifier.size(48.dp).semantics { contentDescription = "More" }.testTag("$tag:more"), contentPadding = PaddingValues(0.dp)) { Text("+", fontSize = 22.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlannerSheets(
    c: AppContainer, nav: NavController, sheet: PlanSheet?, show: (PlanSheet?) -> Unit, week: LocalDate, days: List<LocalDate>,
    entries: List<MealEntry>, notes: List<DayNote>, recipeList: List<Recipe>, shop: (Set<LocalDate>?) -> Unit,
) {
    val scope = rememberCoroutineScope()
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
            act { val done = c.repo.addMeals(list); if (done.isNotEmpty()) added(done, if (done.size == 1) "Added ${Meals.titleOf(done[0], recipes)}" else "Added ${done.size} dishes") }
        }

        is PlanSheet.Dish -> entries.firstOrNull { it.id == sheet.id }?.let { e ->
            val r = recipes[e.recipeId]
            val title = Meals.titleOf(e, recipes)
            val slot = MealSlot.of(e.slot)
            val date = LocalDate.parse(e.date)
            val meal = entries.filter { it.date == e.date && it.slot == e.slot }
            SheetColumn(title, close, "${dayName(date)} · ${slot.label}") {
                if (r != null) {
                    BigButton("Open recipe", { close(); nav.navigate(Routes.detail(r.id)) }, Modifier.fillMaxWidth().testTag("dish-open"))
                    if (r.directions.isNotEmpty() && !e.leftover) BigButton("Start cooking", { close(); nav.navigate(Routes.cook(r.id, e.servings)) }, Modifier.fillMaxWidth(), primary = false)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(e.cooked, role = Role.Switch) { v -> scope.launch { c.repo.updateMeal(e.copy(cooked = v)) } }.testTag("dish-cooked"), verticalAlignment = Alignment.CenterVertically) {
                    Text("Cooked", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(e.cooked, null)
                }
                if (r != null && !e.leftover) {
                    val now = e.servings ?: r.servings ?: 4
                    Stepper("Servings", "$now", "dish-servings", { scope.launch { c.repo.updateMeal(e.copy(servings = (now - 1).coerceAtLeast(1))) } }, { scope.launch { c.repo.updateMeal(e.copy(servings = (now + 1).coerceAtMost(99))) } })
                }
                Text("Course", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Course.entries.forEach { course -> PlanChip(course.label, e.course == course.name, { scope.launch { c.repo.updateMeal(e.copy(course = if (e.course == course.name) "" else course.name)) } }, Modifier.testTag("course:${course.name}")) }
                }
                HorizontalDivider()
                Action("Move to another day or meal…", "dish-move") { show(PlanSheet.Place(e, move = true)) }
                Action("Copy to other days…", "dish-copy") { show(PlanSheet.Place(e, move = false)) }
                if (r != null && !e.leftover) Action("Plan the leftovers", "dish-leftovers", "Adds it to lunch on ${Planner.dayLabel(date.plusDays(1))}, without shopping for it again") {
                    act {
                        val done = c.repo.addMeals(listOf(e.copy(date = date.plusDays(1).toString(), slot = MealSlot.LUNCH.name, leftover = true, cooked = false)))
                        added(done, "Leftovers planned for ${Planner.dayLabel(date.plusDays(1))} lunch")
                    }
                }
                if (meal.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ scope.launch { c.repo.reorderMeal(e, -1) } }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = meal.first().id != e.id) { Text("↑ Move up") }
                    OutlinedButton({ scope.launch { c.repo.reorderMeal(e, 1) } }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = meal.last().id != e.id) { Text("↓ Move down") }
                }
                if (r == null) Action("Add to Grocery List", "dish-shop", "Puts “$title” on the list") {
                    act { c.shoppingList().add(Parse.quick(title), "Added from the meal plan"); snack.say("Added “$title” to your grocery list.") }
                }
                Action("Add to phone calendar", "dish-calendar", "Opens your calendar app to set a reminder") {
                    close()
                    if (!addToCalendar(context, date, slot, title)) scope.launch { snack.say("No calendar app was found on this phone.") }
                }
                Action("Remove from plan", "dish-remove", danger = true) { removed(listOf(e), "Removed $title") }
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
                    added(done, "Copied to ${done.size} ${if (done.size == 1) "day" else "days"}")
                }
            }
        }

        is PlanSheet.Day -> {
            val date = sheet.date
            val mine = entries.filter { it.date == date.toString() }
            SheetColumn(dayName(date), close) {
                Action(if (notes.any { it.date == date.toString() }) "Edit note" else "Add a note", "day-note", "Thaw the chicken, guests at 6…") { show(PlanSheet.Note(date)) }
                Action("Add a snack", "day-snack") { show(PlanSheet.Add(date, MealSlot.SNACK)) }
                if (mine.isNotEmpty()) {
                    Action("Copy this day to…", "day-copy") { show(PlanSheet.CopyDay(date)) }
                    Action("Clear this day", "day-clear", danger = true) { removed(mine, "Cleared ${Planner.dayLabel(date)}") }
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
                        added(done, "Copied to ${chosen.size} ${if (chosen.size == 1) "day" else "days"}")
                    }
                }, Modifier.fillMaxWidth().testTag("copy-day-go"), enabled = chosen.isNotEmpty())
            }
        }

        is PlanSheet.Note -> {
            var text by remember { mutableStateOf(notes.firstOrNull { it.date == sheet.date.toString() }?.text.orEmpty()) }
            SheetColumn("Note for ${Planner.dayLabel(sheet.date)}", close) {
                OutlinedTextField(text, { text = it.take(500) }, Modifier.fillMaxWidth().testTag("note-field"), minLines = 3, placeholder = { Text("Thaw the chicken, guests at 6…") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                BigButton("Save", { act { c.repo.setNote(sheet.date, text) } }, Modifier.fillMaxWidth().testTag("note-save"))
            }
        }

        PlanSheet.Week -> SheetColumn("This week", close, Planner.rangeLabel(week)) {
            Action("Plan it for me", "week-autofill", "Suggests recipes for empty meals") { show(PlanSheet.AutoFill) }
            Action("Copy last week here", "week-copy-last") { act { copyWeek(c, snack, week.minusWeeks(1), week, "Last week has nothing planned.") } }
            if (entries.isNotEmpty()) {
                Action("Repeat this week next week", "week-copy-next") { act { copyWeek(c, snack, week, week.plusWeeks(1), "Nothing to copy.") } }
                Action("Save as a menu", "week-save", "Plan it again any week") { show(PlanSheet.SaveMenu) }
            }
            Action("Meal reminders", "week-reminders", "A notification with what's planned") { show(PlanSheet.Reminders) }
            Action("Use a saved menu", "week-menus") { show(PlanSheet.Menus) }
            Action("Share meal plan", "week-share") { act { shareText(context, "Meal plan", weekText()) } }
            Action("Print meal plan", "week-print") { act { printText(context, "Meal plan", weekText()) } }
            Action("Planner settings", "week-settings", "Which meals show, household size, first day") { show(PlanSheet.Options) }
            if (entries.isNotEmpty()) Action("Clear this week", "week-clear", danger = true) { removed(entries, "Cleared the week") }
        }

        PlanSheet.PickWeek -> {
            val first = if (sundayStart) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
            var datePicker by remember { mutableStateOf(false) }
            SheetColumn("Choose a week", close) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ c.selectedWeek.value = week.minusWeeks(1) }, Modifier.heightIn(min = 48.dp).testTag("week-prev")) { Text("‹ Previous") }
                    Text(Planner.rangeLabel(week), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    OutlinedButton({ c.selectedWeek.value = week.plusWeeks(1) }, Modifier.heightIn(min = 48.dp).testTag("week-next")) { Text("Next ›") }
                }
                BigButton("This week", { c.selectedWeek.value = Planner.weekStart(LocalDate.now(), first); close() }, Modifier.fillMaxWidth(), primary = false)
                BigButton("Pick a date…", { datePicker = true }, Modifier.fillMaxWidth(), primary = false)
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
                added(done, "Planned ${done.size} ${if (done.size == 1) "meal" else "meals"}")
            }
        }

        PlanSheet.SaveMenu -> {
            var name by remember { mutableStateOf("") }
            SheetColumn("Save this week as a menu", close, "Using a name you already have replaces that menu.") {
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth().testTag("menu-name"), singleLine = true, placeholder = { Text("Busy school week") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                BigButton("Save menu", { act { if (c.repo.saveMenu(name, week)) snack.say("Menu saved.") } }, Modifier.fillMaxWidth().testTag("menu-save"))
            }
        }

        PlanSheet.Menus -> {
            var confirm by remember { mutableStateOf<WeekMenu?>(null) }
            SheetColumn("Saved menus", close, "A menu is added to the week of ${Planner.rangeLabel(week)}.") {
                if (menus.isEmpty()) Text("No menus yet. Plan a week you like, then choose “Save as a menu”.")
                menus.forEach { menu ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Action(menu.name, "menu:${menu.name}", "${menu.items.size} ${if (menu.items.size == 1) "dish" else "dishes"}") {
                                act { val done = c.repo.applyMenu(menu, week); if (done.isEmpty()) snack.say("None of those recipes are saved any more.") else added(done, "Added “${menu.name}”") }
                            }
                        }
                        IconButtonBox("Delete menu ${menu.name}", com.mundymorning.touchrecipe.ui.art.Glyph.Minus, MaterialTheme.colorScheme.error) { confirm = menu }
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
            var chosen by remember(withMeals) { mutableStateOf(withMeals.filter { !it.isBefore(LocalDate.now()) && it.toString() !in skipped }.ifEmpty { withMeals }.toSet()) }
            SheetColumn("Shop for this week", close, "Ingredients are combined on your grocery list. Days you leave out are taken off it.") {
                if (withMeals.isEmpty()) Text("No recipes are planned this week.")
                withMeals.forEach { d ->
                    val names = shoppable.filter { it.date == d.toString() }.joinToString(", ") { Meals.titleOf(it, recipes) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(d in chosen, role = Role.Checkbox) { v -> chosen = if (v) chosen + d else chosen - d }.testTag("shop-day:$d"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(d in chosen, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(dayName(d), style = MaterialTheme.typography.titleMedium)
                            Text(names, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (withMeals.isNotEmpty()) BigButton("Add to Grocery List", { close(); shop(chosen) }, Modifier.fillMaxWidth().testTag("shop-go"), enabled = chosen.isNotEmpty())
                BigButton("Open Grocery List", { close(); com.mundymorning.touchrecipe.shop.openShopping(context) }, Modifier.fillMaxWidth(), primary = false)
            }
        }

        PlanSheet.Reminders -> RemindersSheet(c, close)

        PlanSheet.Options -> SheetColumn("Planner settings", close) {
            Text("Meals shown on every day", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealSlot.entries.forEach { s -> PlanChip(s.label, s.name in slots, { val next = if (s.name in slots) slots - s.name else slots + s.name; if (next.isNotEmpty()) c.prefs.setPlanSlots(next) }, Modifier.testTag("show:${s.name}")) }
            }
            Text("A meal with something planned is always shown.", style = MaterialTheme.typography.bodySmall)
            Stepper("Servings for new meals", if (household == 0) "Recipe" else "$household", "household", { c.prefs.setPlanServings(household - 1) }, { c.prefs.setPlanServings(household + 1) })
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(sundayStart, role = Role.Switch) { v -> c.prefs.setSundayStart(v); c.selectedWeek.value = Planner.weekStart(week.plusDays(1), if (v) DayOfWeek.SUNDAY else DayOfWeek.MONDAY) }, verticalAlignment = Alignment.CenterVertically) {
                Text("Week starts on Sunday", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Switch(sundayStart, null)
            }
            BigButton("Done", close, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateChips(dates: List<LocalDate>, chosen: Set<LocalDate>, onToggle: (LocalDate) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        dates.forEach { d -> PlanChip("${Planner.dayLabel(d).take(3)} ${Planner.dateLabel(d)}", d in chosen, { onToggle(d) }, Modifier.testTag("date:$d")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceSheet(entry: MealEntry, move: Boolean, title: String, days: List<LocalDate>, onDismiss: () -> Unit, onGo: (List<LocalDate>, MealSlot) -> Unit) {
    var chosen by remember { mutableStateOf(if (move) setOf(LocalDate.parse(entry.date)) else emptySet()) }
    var slot by remember { mutableStateOf(MealSlot.of(entry.slot)) }
    SheetColumn(if (move) "Move “$title”" else "Copy “$title”", onDismiss, if (move) "Choose a day and a meal." else "Choose one or more days.") {
        DateChips(days + days.map { it.plusWeeks(1) }, chosen) { d -> chosen = if (move) setOf(d) else if (d in chosen) chosen - d else chosen + d }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MealSlot.entries.forEach { s -> PlanChip(s.label, slot == s, { slot = s }, Modifier.testTag("slot:${s.name}")) } }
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
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxHeight(0.94f).padding(horizontal = 20.dp).imePadding()) {
            Text("Add to ${Planner.dayLabel(date)} ${slot.label.lowercase()}", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealSlot.entries.forEach { s -> PlanChip(s.label, slot == s, { slot = s }, Modifier.testTag("add-slot:${s.name}")) }
            }
            LazyColumn(Modifier.weight(1f).testTag("picker-list")) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("picker-search"), singleLine = true, placeholder = { Text("Search your recipes") })
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pick.entries.forEach { p -> PlanChip(p.label, filter == p, { filter = p }, Modifier.testTag("filter:${p.name}")) }
                        }
                        OutlinedTextField(
                            written, { written = it.take(120) }, Modifier.fillMaxWidth().testTag("written-field"), singleLine = true,
                            placeholder = { Text("Or write it in: garlic bread…") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Leftovers", "Eating out", "Takeout").forEach { quick -> AssistChip({ onAdd(entries(quick)) }, { Text(quick) }, Modifier.testTag("quick:$quick")) }
                        }
                    }
                }
                items(list, key = { it.id }) { r ->
                    val on = r.id in chosen
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(on, role = Role.Checkbox) { v -> chosen = if (v) chosen + r.id else chosen - r.id }.padding(vertical = 6.dp).testTag("pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                        PhotoImage(c.photos, r.photo, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), r.title, maxEdge = 200)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text((if (r.favorite) "★ " else "") + r.title.ifBlank { "Untitled recipe" }, style = MaterialTheme.typography.titleMedium)
                            val meta = metaLine(r); if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Checkbox(on, null)
                    }
                    HorizontalDivider()
                }
                if (list.isEmpty()) item {
                    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (recipes.isEmpty()) "No saved recipes yet. Import one, or write the dish in above." else "No recipes match.")
                        if (recipes.isEmpty()) BigButton("Import a recipe", onImport, Modifier.fillMaxWidth())
                    }
                }
            }
            val count = entries().size
            BigButton(if (count <= 1) "Add to plan" else "Add $count dishes", { onAdd(entries()) }, Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("add-go"), enabled = count > 0)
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
            listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER).forEach { s -> PlanChip(s.label, s in slots, { slots = if (s in slots) slots - s else slots + s; dropped = emptySet() }, Modifier.testTag("fill:${s.name}")) }
            PlanChip("Favorites only", favorites, { favorites = !favorites; dropped = emptySet() })
        }
        if (kept.isEmpty()) Text("Nothing to suggest. Those meals may be full, or no recipes fit. Recipes in the Breakfast category are used for breakfast.")
        kept.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("suggest:${s.date}:${s.slot.name}")) {
                Column(Modifier.weight(1f)) {
                    Text("${Planner.dayLabel(s.date)} · ${s.slot.label}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.recipe.title.ifBlank { "Untitled recipe" }, style = MaterialTheme.typography.titleMedium)
                }
                IconButtonBox("Leave ${Planner.dayLabel(s.date)} ${s.slot.label.lowercase()} empty", com.mundymorning.touchrecipe.ui.art.Glyph.Minus, MaterialTheme.colorScheme.error) { dropped = dropped + (s.date to s.slot) }
            }
        }
        BigButton("Shuffle", { seed = Random.nextInt(); dropped = emptySet() }, Modifier.fillMaxWidth(), primary = false)
        BigButton("Add ${kept.size} to plan", { onAdd(kept) }, Modifier.fillMaxWidth().testTag("fill-go"), enabled = kept.isNotEmpty())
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
        if (!allowed && times.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(12.dp).testTag("reminders-blocked"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Notifications are off for Touch Recipe, so reminders can't appear.", color = MaterialTheme.colorScheme.onErrorContainer)
                OutlinedButton({
                    val settings = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
                    runCatching { context.startActivity(settings) }
                }) { Text("Open notification settings") }
            }
        }
        ReminderKind.entries.forEach { kind ->
            val on = times[kind]
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on != null, role = Role.Switch) { v ->
                    save(if (v) times + (kind to kind.defaultMinutes) else times - kind)
                    if (v && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }.testTag("remind:${kind.name}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(kind.label, style = MaterialTheme.typography.titleMedium)
                        Text(kind.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(on != null, null)
                }
                if (on != null) OutlinedButton({ picking = kind }, Modifier.heightIn(min = 48.dp).testTag("remind-time:${kind.name}").semantics { contentDescription = "${kind.label} reminder time, ${clock(on)}. Change" }) { Text("At ${clock(on)}") }
            }
        }
        Text("Reminders can arrive a few minutes late when the phone is saving battery.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** A choice chip that follows the theme (the shared chip is drawn for the always-light painted paper). */
@Composable
internal fun PlanChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected, onClick, label = { Text(if (selected) "✓ $label" else label, maxLines = 1) },
        modifier = modifier.heightIn(min = 40.dp).semantics { this.selected = selected },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary),
    )
}
