package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.kitchen.Counter
import com.mundymorning.touchrecipe.core.kitchen.CounterFacts
import com.mundymorning.touchrecipe.core.kitchen.CounterNote
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.shop.allHave
import com.mundymorning.touchrecipe.shop.openShopping
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun NavController.goBackOr(route: String) { if (!popBackStack()) navigate(route) }

@Composable
fun SplashScreen(c: AppContainer, onDone: () -> Unit) {
    var skip by remember { mutableStateOf(false) }
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        // The kitchen's picture, its decorations and the first data are read while the opening picture is up, but nobody is kept waiting: a hard 1.6 s ceiling and tap-to-skip.
        c.scope.launch(Dispatchers.IO) { Pieces.loadAll(context); c.art.warm("hub") }
        val minShow = launch { delay(900) }
        runCatching { kotlinx.coroutines.withTimeout(1600) { c.repo.ensureSeeded() } }
        minShow.join()
        withContext(Dispatchers.Main.immediate) { if (!skip) { skip = true; onDone() } }
    }
    ArtScreen("splash", title = "Touch Recipe", safe = 0.06f..0.36f, onTarget = {}, modifier = Modifier.clickable(onClickLabel = "Continue") { if (!skip) { skip = true; onDone() } })
}

private class FridgePicture(val file: String, val caption: String, val recipe: Recipe)

private fun fridgePictures(recipes: List<Recipe>): List<FridgePicture> = recipes.flatMap { r ->
    r.family?.let { f -> f.photos.map { FridgePicture(it.file, it.caption.ifBlank { f.since }, r) } + f.memories.mapNotNull { m -> m.photo?.let { FridgePicture(it, m.date.take(4), r) } } }.orEmpty()
}

/** Home: the kitchen, with what this family's own day adds to it. */
@Composable
fun HubScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope(); val context = LocalContext.current; val dark = paperNow.dark
    var showWelcome by remember { mutableStateOf(!c.prefs.welcomeSeen) }
    var choosing by remember { mutableStateOf(false) }
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose { } }
    val now = remember(visit) { LocalDateTime.ofInstant(Instant.ofEpochMilli(c.clock()), ZoneId.systemDefault()) }
    val today = now.toLocalDate()

    val recipes by remember { c.repo.recipes() }.collectAsState(null)
    val cooking by remember { c.repo.observeActiveCook() }.collectAsState(null)
    val meals by remember(today) { c.repo.meals(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth())) }.collectAsState(emptyList())
    val writing by c.editor.open.collectAsState(); val checking by c.importSession.draft.collectAsState()
    val backup by c.prefs.lastBackup.collectAsState(); val sunday by c.prefs.sundayStart.collectAsState()
    val unsaved by remember(backup.at) { c.repo.recipesChangedSince(backup.at) }.collectAsState(0)
    val hidden by c.prefs.hiddenNotes.collectAsState(); val fridgeOn by c.prefs.fridgePhoto.collectAsState(); val names by c.prefs.kitchenNames.collectAsState()
    val toBuy by produceState(0, visit) { value = withContext(Dispatchers.IO) { runCatching { c.shoppingList().live().count { !it.checked && !it.allHave() } }.getOrDefault(0) } }

    // a recipe left on the stove for days is not being cooked any more
    val active = cooking?.takeIf { c.clock() - it.updatedAt < 14 * 3_600_000L }
    val dish = remember(recipes, meals, today) { Counter.dishOfTheDay(today, recipes.orEmpty(), meals) }
    val print = remember(recipes, today, fridgeOn) {
        if (!fridgeOn) null else fridgePictures(recipes.orEmpty()).let { all -> all.firstOrNull { it.file == c.prefs.fridgePinned } ?: all.getOrNull(Math.floorMod(today.toEpochDay(), maxOf(1, all.size).toLong()).toInt()) }
    }
    val copiedAt = rememberCopiedAddress(c)
    val books by remember { c.repo.cookbooks() }.collectAsState(null).let { l -> remember { derivedStateOf { l.value?.size } } }
    val note = remember(recipes, meals, active, writing, checking, unsaved, hidden, now, copiedAt, books) {
        recipes?.let { all ->
            Counter.choose(CounterFacts(now, all, meals, copiedAt, active?.recipeId, active?.stepIndex ?: 0, writing?.recipe, checking?.recipe, unsaved, dayOf(backup.at), dayOf(all.filter { it.createdAt > 0 }.minOfOrNull { it.createdAt } ?: 0L), Locale.getDefault().country, books) { c.prefs.isHidden(it.key, today) })
        }
    }
    val planned = remember(meals) { meals.mapNotNull { m -> runCatching { LocalDate.parse(m.date) }.getOrNull() }.toSet() }
    val dishImage = rememberPhoto(c.photos, dish?.photo, 700); val printImage = rememberPhoto(c.photos, print?.file, 480)
    val dress = rememberKitchenDress(remember(today, sunday, planned, dishImage, toBuy, printImage, print) {
        KitchenDress(today, sunday, planned, dishImage, toBuy, printImage, print?.caption.orEmpty(), null)
    })

    val go: (String) -> Unit = { id ->
        when (id) {
            "stove" -> scope.launch {
                val on = c.repo.activeCookSession(); val ok = on != null && c.repo.getRecipe(on.recipeId) != null
                withContext(Dispatchers.Main.immediate) { if (ok) nav.navigate(Routes.cook(on!!.recipeId)) else choosing = true }
            }
            "calendar" -> nav.navigate(Routes.PLANNER)
            "new_recipe" -> nav.navigate(Routes.IMPORT)
            "search" -> nav.navigate(Routes.collection(true))
            "grocery" -> openShopping(context)
            "drawer" -> nav.navigate(Routes.DRAWER)
            "rolodex" -> nav.navigate(Routes.collection())
        }
    }
    val openNote: (CounterNote) -> Unit = { n ->
        when (n.kind) {
            CounterNote.Kind.COOKING -> nav.navigate(Routes.cook(n.recipeId!!))
            CounterNote.Kind.COPIED -> { bringInCopied(c, copiedAt); nav.navigate(Routes.IMPORT) }
            CounterNote.Kind.WRITING -> nav.navigate(Routes.review(writing?.editId))
            CounterNote.Kind.CHECKING -> nav.navigate(Routes.review())
            CounterNote.Kind.BACKUP -> nav.navigate(Routes.BACKUP)
            CounterNote.Kind.MEAL -> nav.navigate(n.recipeId?.let { Routes.detail(it) } ?: Routes.PLANNER)
            CounterNote.Kind.MEMORY -> nav.navigate(Routes.family(n.recipeId!!))
            CounterNote.Kind.HOLIDAY -> nav.navigate(n.recipeId?.let { Routes.detail(it) } ?: Routes.collection(true, n.query.orEmpty()))
            CounterNote.Kind.BOOK -> nav.navigate(Routes.COOKBOOKS)
        }
    }

    Box(Modifier.fillMaxSize()) {
        ArtScreen("hub", title = "Kitchen Hub", safe = 0.055f..0.955f, onTarget = go, dress = dress, light = if (dark) DrawScope::eveningKitchen else null, namesStay = names,
            describe = { t ->
                when (t.id) {
                    "rolodex" -> recipes?.let { "${t.label}, ${count(it.size, "recipe")}" }
                    "grocery" -> if (toBuy > 0) "${t.label}, $toBuy to buy" else null
                    "calendar" -> "${t.label}, today is ${spokenDay(today)}"
                    "stove" -> active?.let { a -> recipes?.firstOrNull { it.id == a.recipeId }?.let { "${t.label}, cooking ${it.title}" } }
                    else -> null
                }
            },
            names = {
                NameTag("Cook", 116f, 938f); NameTag("Meal plan", 456f, 474f); NameTag("Add a recipe", 735f, 545f); NameTag("Search", 735f, 706f)
                NameTag("Groceries", 437f, 742f); NameTag("Settings & more", 492f, 852f); NameTag("My recipes", 398f, 1226f)
            },
        ) {
            if (active != null) Steam(faint = dark)
            if (print != null && printImage != null) Box(Modifier.region(NRect(0.776f, 0.455f, 0.202f, 0.116f)).clickable(onClickLabel = "Opens its family page", role = Role.Button) { nav.navigate(Routes.family(print.recipe.id)) }
                .semantics { contentDescription = "Family photo on the fridge${if (print.caption.isNotBlank()) ": ${print.caption}" else ""}, from ${print.recipe.title}" }.testTag("fridge-photo"))
        }
        val reduced = LocalReducedMotion.current
        var last by remember { mutableStateOf<CounterNote?>(null) }; if (note != null) last = note
        AnimatedVisibility(note != null, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 12.dp, end = 12.dp, bottom = 7.dp),
            enter = if (reduced) fadeIn(tween(0)) else fadeIn(tween(260, 150)) + slideInVertically(tween(380, 150)) { it }, exit = fadeOut(tween(if (reduced) 0 else 180))) {
            last?.let { n ->
                val away = when (n.kind) { CounterNote.Kind.COOKING, CounterNote.Kind.WRITING, CounterNote.Kind.CHECKING -> null; CounterNote.Kind.BACKUP -> 14L; CounterNote.Kind.HOLIDAY -> 30L; CounterNote.Kind.BOOK -> 180L; else -> 1L }
                CounterSlip(n, active, { openNote(n) }, if (n.kind == CounterNote.Kind.COPIED) ({ c.prefs.setCopiedSeen(copiedAt ?: 0L) }) else away?.let { d -> { c.prefs.hideNote(n.key, today.plusDays(d)) } })
            }
        }
    }
    LaunchedEffect(Unit) { delay(1200); withContext(Dispatchers.IO) { c.art.warm("import", "drawer") } }   // the pages most people open next
    if (choosing) CookChooser(c, recipes.orEmpty(), meals.filter { it.date == today.toString() && it.slot == MealSlot.DINNER.name }.map { it.recipeId }.toSet(), onDismiss = { choosing = false }, onImport = { choosing = false; nav.navigate(Routes.IMPORT) }, onPick = { choosing = false; nav.navigate(Routes.cook(it)) })
    if (showWelcome) Welcome(onDone = { c.prefs.welcomeSeen = true; showWelcome = false }, onRestore = { c.prefs.welcomeSeen = true; showWelcome = false; nav.navigate(Routes.BACKUP) })
}

private fun dayOf(at: Long): LocalDate? = if (at <= 0L) null else Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

/** The first time: what the things in the kitchen are for, in three lines, and a way in for people who bring their recipes from another phone. */
@Composable
private fun Welcome(onDone: () -> Unit, onRestore: () -> Unit) = Dialog({}, DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
    val p = paperNow
    Column(Modifier.namedForTests().padding(18.dp).widthIn(max = 460.dp).fillMaxWidth().tornPaper(p.card, p.fiber, seed = 3).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtPiece("kitchen_cat", Modifier.width(150.dp))
        Text("Welcome to your kitchen", Modifier.wholeWords().padding(top = 8.dp).semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 31.sp, textAlign = TextAlign.Center)
        BrassRule(Modifier.width(150.dp).padding(top = 8.dp, bottom = 6.dp))
        WelcomeLine(Glyph.Book, "The Rolodex", "holds your recipes.")
        WelcomeLine(Glyph.Note, "The card on the fridge", "brings new ones in. Found one online? Just paste its web address. A photo of an old card or your own writing works too.")
        WelcomeLine(Glyph.PotFull, "The stove", "starts cooking, one step at a time.")
        WelcomeLine(Glyph.Lock, "Only yours.", "Everything stays on this phone. No account, no ads.")
        PaintedButton("Let's cook", onDone, Modifier.fillMaxWidth().padding(top = 14.dp).testTag("welcome-done"))
        InkLink("Bring my recipes from another phone", onRestore, Modifier.testTag("welcome-restore"), Glyph.Phone, size = 15.sp)
    }
}

@Composable
private fun WelcomeLine(icon: ImageVector, what: String, does: String) {
    val p = paperNow
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.65f)), contentAlignment = Alignment.Center) { Ink(icon, p.heading, 23.dp) }
        Text(androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = p.heading)); append(what); pop(); append(" "); append(does)
        }, Modifier.padding(start = 14.dp).weight(1f), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

/** "Stove → Cook Mode or active recipe": with nothing in progress, pick what to cook. Tonight's dishes come first. */
@Composable
fun CookChooser(c: AppContainer, recipes: List<Recipe>, tonight: Set<String>, onDismiss: () -> Unit, onImport: () -> Unit, onPick: (String) -> Unit) =
    PaperSheet("What are we cooking?", onDismiss, if (recipes.isEmpty()) "You don't have any recipes yet. Bring one in first, then come back to the stove." else null, scroll = false) {
        val p = paperNow; var query by remember { mutableStateOf("") }
        if (recipes.isEmpty()) { PaintedButton("Bring in a recipe", onImport, Modifier.fillMaxWidth()); return@PaperSheet }
        val all = remember(recipes, query) {
            recipes.filter { r -> r.directions.any { !it.header } && (query.isBlank() || query.trim().lowercase().split(' ').all { it in r.searchText }) }
                .sortedWith(compareByDescending<Recipe> { it.id in tonight }.thenByDescending { it.favorite }.thenBy { it.title.lowercase() })
        }
        if (recipes.size > 8) SearchField(query, { query = it }, "Title, ingredient, person…", tag = "cook-search")
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("cook-list")) {
            items(all, key = Recipe::id) { r ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Start cooking", role = Role.Button) { onPick(r.id) }.padding(vertical = 6.dp).testTag("cook-pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(62.dp).clip(RoundedCornerShape(10.dp))) { DishPicture(c, r, Modifier.fillMaxSize(), 220) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        if (r.id in tonight) Handwritten("Tonight", size = 18.sp)
                        Text(r.title.ifBlank { "Untitled recipe" }, Modifier.wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(minutesLabel(r.effectiveTotal), count(r.directions.count { !it.header }, "step")).joinToString(" · ")
                        Text(facts, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
                    }
                    Ink(Glyph.Chevron, p.soft, 20.dp)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
            }
            if (all.isEmpty()) item { Text(if (query.isBlank()) "None of your recipes have steps to follow yet." else "Nothing here mentions “${query.trim()}”.", Modifier.padding(vertical = 18.dp), color = p.soft, fontSize = 16.sp) }
        }
    }

@Composable
fun DrawerScreen(c: AppContainer, nav: NavController) {
    fun go(id: String) {
        when (id) {
            "back" -> nav.goBackOr(Routes.HUB)
            "settings" -> nav.navigate(Routes.SETTINGS)
            "categories" -> nav.navigate(Routes.CATEGORIES)
            "backup" -> nav.navigate(Routes.BACKUP)
            "themes" -> nav.navigate(Routes.THEMES)
            "help" -> nav.navigate(Routes.HELP)
            "tools" -> nav.navigate(Routes.TOOLS)
            "print" -> nav.navigate(Routes.PRINT)
        }
    }
    if (!largeText) { ArtScreen("drawer", title = "Kitchen Junk Drawer", safe = 0.013f..0.84f, onTarget = ::go); return }
    // the painted drawer has its words in the picture; people who need large letters get the same things as a list they can read
    PlainPage("Kitchen Junk Drawer", { go("back") }, corner = "vegetables", cornerWidth = 120.dp, backTag = "art:back") {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in LocalArt.current.manifest.page("drawer").targets) DRAWER_WORDS[t.id]?.let { (icon, name, note) -> SheetAction(icon, name, { go(t.id) }, Modifier.testTag("art:${t.id}"), note) }
        }
    }
}

private val DRAWER_WORDS = mapOf(
    "settings" to Triple(Glyph.Filter, "Settings", "Text size, reminders, motion"), "categories" to Triple(Glyph.Rows, "Categories", "Sort your recipes your way"),
    "backup" to Triple(Glyph.Shield, "Backup & Export", "Keep your recipes safe"), "themes" to Triple(Glyph.Picture, "Themes", "The colors of the paper"),
    "help" to Triple(Glyph.Help, "Help", "How everything works"), "tools" to Triple(Glyph.Timer, "Timer & Tools", "Kitchen timer, cups and grams"),
    "print" to Triple(Glyph.Print, "Print & Share", "On paper, or to the family"),
)
