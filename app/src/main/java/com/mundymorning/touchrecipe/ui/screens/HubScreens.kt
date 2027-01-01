package com.mundymorning.touchrecipe.ui.screens

import com.mundymorning.touchrecipe.core.search.SearchWords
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
import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.data.Repository
import com.mundymorning.touchrecipe.shop.allHave
import com.mundymorning.touchrecipe.shop.openShopping
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.StartClock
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

fun NavController.goBackOr(route: String) { if (!popBackStack()) navigate(route) }

@Composable
fun SplashScreen(c: AppContainer, onDone: () -> Unit) {
    var skip by remember { mutableStateOf(false) }
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        StartClock.mark("splash")
        // The kitchen's picture and all that will lie in it are read while the opening picture is up, but nobody is kept waiting: a hard 1.6 s ceiling and tap-to-skip.
        // The first time the picture says hello; after that it stays only as long as people do not notice it as a wait.
        val minShow = launch { delay(if (c.prefs.welcomeSeen) 600 else 900) }
        val ready = c.scope.launch(Dispatchers.IO) { launch { c.art.warm("hub"); StartClock.mark("hub read") }; launch { runCatching { c.repo.ensureSeeded(); c.kitchen = KitchenNow.look(c) }; StartClock.mark("kitchen known") } }
        withTimeoutOrNull(1600) { ready.join() }
        c.scope.launch(Dispatchers.IO) { Pieces.loadAll(context); StartClock.mark("pieces read") }
        minShow.join()
        withContext(Dispatchers.Main.immediate) { if (!skip) { skip = true; StartClock.mark("splash over"); onDone() } }
    }
    ArtScreen("splash", title = "Touch Recipe", safe = 0.06f..0.36f, onTarget = {}, modifier = Modifier.clickable(onClickLabel = "Continue") { if (!skip) { skip = true; onDone() } })
}

private class FridgePicture(val file: String, val caption: String, val recipe: Recipe)

private fun fridgePictures(recipes: List<Recipe>): List<FridgePicture> = recipes.flatMap { r ->
    r.family?.let { f -> f.photos.map { FridgePicture(it.file, it.caption.ifBlank { f.since }, r) } + f.memories.mapNotNull { m -> m.photo?.let { FridgePicture(it, m.date.take(4), r) } } }.orEmpty()
}

private fun fridgePrint(c: AppContainer, recipes: List<Recipe>, today: LocalDate): FridgePicture? =
    fridgePictures(recipes).let { all -> all.firstOrNull { it.file == c.prefs.fridgePinned } ?: all.getOrNull(Math.floorMod(today.toEpochDay(), maxOf(1, all.size).toLong()).toInt()) }

/**
 * All that the kitchen shows of this family's day, so the page opens complete: the dish on the Rolodex, the planned days, the photograph
 * on the fridge, the tag on the bag. Without it the kitchen would open empty and fill up piece by piece, and be painted anew for each.
 */
internal class KitchenNow(val today: LocalDate, val recipes: List<Recipe>, val cooking: Repository.CookSession?, val meals: List<MealEntry>, val toBuy: Int, val books: Int) {
    private val at = android.os.SystemClock.elapsedRealtime()
    /** Only for the opening it was read for: a minute later the family may have cooked, shopped or deleted something. */
    fun isFresh(day: LocalDate) = today == day && android.os.SystemClock.elapsedRealtime() - at < 4000
    companion object {
        suspend fun look(c: AppContainer): KitchenNow = withContext(Dispatchers.IO) {
            val today = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.clock()), ZoneId.systemDefault()).toLocalDate()
            val all = c.repo.recipes().first(); val meals = c.repo.mealsFor(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth()))
            Counter.dishOfTheDay(today, all, meals)?.photo?.let { warmPhoto(c.photos, it, DISH_EDGE) }
            if (c.prefs.fridgePhoto.value) fridgePrint(c, all, today)?.let { warmPhoto(c.photos, it.file, PRINT_EDGE) }
            KitchenNow(today, all, c.repo.activeCookSession(), meals, stillToBuy(c), c.repo.cookbooks().first().size)
        }
        fun stillToBuy(c: AppContainer): Int = runCatching { c.shoppingList().live().count { !it.checked && !it.allHave() } }.getOrDefault(0)
        const val DISH_EDGE = 700
        const val PRINT_EDGE = 480
    }
}

/** What lies on the stove, once somebody has looked: [session] is null when nothing does. */
private data class Stove(val session: Repository.CookSession?)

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
    val first = remember { StartClock.mark("hub"); c.kitchen.also { c.kitchen = null }?.takeIf { it.isFresh(today) } }

    // All of these are null while they are being read, side by side. The dish and the note are chosen from all of them, or not yet: chosen from a part, they would change a moment later.
    val recipes by remember { c.repo.recipes() }.collectAsState(first?.recipes)
    val stove by remember { c.repo.observeActiveCook().map { Stove(it) } }.collectAsState(first?.let { Stove(it.cooking) })
    val meals by remember(today) { c.repo.meals(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth())) }.collectAsState(first?.meals)
    val writing by c.editor.open.collectAsState(); val checking by c.importSession.draft.collectAsState()
    val backup by c.prefs.lastBackup.collectAsState(); val sunday by c.prefs.sundayStart.collectAsState()
    val unsaved = remember(recipes, backup.at) { recipes.orEmpty().count { it.updatedAt > backup.at } }
    val hidden by c.prefs.hiddenNotes.collectAsState(); val fridgeOn by c.prefs.fridgePhoto.collectAsState(); val names by c.prefs.kitchenNames.collectAsState()
    val toBuy by produceState(first?.toBuy ?: 0, visit) { value = withContext(Dispatchers.IO) { KitchenNow.stillToBuy(c) } }

    // a recipe left on the stove for days is not being cooked any more
    val active = stove?.session?.takeIf { c.clock() - it.updatedAt < 14 * 3_600_000L }
    val dish = remember(recipes, meals, today) { val all = recipes; val plan = meals; if (all == null || plan == null) null else Counter.dishOfTheDay(today, all, plan) }
    val print = remember(recipes, today, fridgeOn) { if (!fridgeOn) null else fridgePrint(c, recipes.orEmpty(), today) }
    val copiedAt = rememberCopiedAddress(c)
    val books by remember { c.repo.cookbooks().map { it.size } }.collectAsState(first?.books)
    val note = remember(recipes, meals, stove, active, writing, checking, unsaved, hidden, now, copiedAt, books) {
        val all = recipes; val plan = meals
        if (all == null || plan == null || stove == null) null
        else Counter.choose(CounterFacts(now, all, plan, copiedAt, active?.recipeId, active?.stepIndex ?: 0, writing?.recipe, checking?.recipe, unsaved, dayOf(backup.at), dayOf(all.filter { it.createdAt > 0 }.minOfOrNull { it.createdAt } ?: 0L), Locale.getDefault().country, books) { c.prefs.isHidden(it.key, today) })
    }
    val planned = remember(meals) { meals.orEmpty().mapNotNull { m -> runCatching { LocalDate.parse(m.date) }.getOrNull() }.toSet() }
    val dishImage = rememberPhoto(c.photos, dish?.photo, KitchenNow.DISH_EDGE); val printImage = rememberPhoto(c.photos, print?.file, KitchenNow.PRINT_EDGE)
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
                NameTag("Cook", 116f, 938f); NameTag("Meal plan", 456f, 293f); NameTag("Add a recipe", 735f, 545f); NameTag("Search", 735f, 706f)
                NameTag("Groceries", 437f, 764f); NameTag("Settings & more", 492f, 852f); NameTag("My recipes", 398f, 1226f)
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
    recipes?.takeIf { choosing }?.let { all -> CookChooser(c, all, meals.orEmpty().filter { it.date == today.toString() && it.slot == MealSlot.DINNER.name }.map { it.recipeId }.toSet(), onDismiss = { choosing = false }, onImport = { choosing = false; nav.navigate(Routes.IMPORT) }, onPick = { choosing = false; nav.navigate(Routes.cook(it)) }) }
    if (showWelcome) Welcome(onDone = { c.prefs.welcomeSeen = true; showWelcome = false }, onRestore = { c.prefs.welcomeSeen = true; showWelcome = false; nav.navigate(Routes.BACKUP) })
}

private fun dayOf(at: Long): LocalDate? = if (at <= 0L) null else Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

/** The first time: what the things in the kitchen are for, in three lines, and a way in for people who bring their recipes from another phone. */
@Composable
private fun Welcome(onDone: () -> Unit, onRestore: () -> Unit) = Dialog({}, DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
    NotTappedTwice(); val p = paperNow; val words = rememberScrollState()
    Column(Modifier.namedForTests().padding(18.dp).widthIn(max = 460.dp).fillMaxWidth().tornPaper(p.card, p.fiber, seed = 3).padding(start = 22.dp, end = 22.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      // in large letters the words are longer than the screen: they scroll, and the two ways on stay in sight below them
      Column(Modifier.weight(1f, fill = false).verticalScroll(words).padding(top = 20.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtPiece("kitchen_cat", Modifier.width(if (largeText) 104.dp else 150.dp))
        Text("Welcome to your kitchen", Modifier.wholeWords().padding(top = 8.dp).semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 31.sp, textAlign = TextAlign.Center)
        BrassRule(Modifier.width(150.dp).padding(top = 8.dp, bottom = 6.dp))
        WelcomeLine(Glyph.Book, "The Rolodex", "holds your recipes.")
        WelcomeLine(Glyph.Note, "The card on the fridge", "brings new ones in. Found one online? Just paste its web address. A photo of an old card or your own writing works too.")
        WelcomeLine(Glyph.PotFull, "The stove", "starts cooking, one step at a time.")
        WelcomeLine(Glyph.Lock, "Only yours.", "Everything stays on this phone. No account, no ads.")
      }
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(p.rule.copy(alpha = if (words.canScrollForward) 0.7f else 0f)))
        PaintedButton("Let’s cook", onDone, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("welcome-done"))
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
    PaperSheet("What are we cooking?", onDismiss, if (recipes.isEmpty()) "You don’t have any recipes yet. Bring one in first, then come back to the stove." else null, scroll = false) {
        val p = paperNow; var query by remember { mutableStateOf("") }
        if (recipes.isEmpty()) { PaintedButton("Bring in a recipe", onImport, Modifier.fillMaxWidth()); return@PaperSheet }
        val all = remember(recipes, query) {
            val words = SearchWords.of(query)
            recipes.filter { r -> r.directions.any { !it.header } && SearchWords.allIn(r.searchText, words) }
                .sortedWith(compareByDescending<Recipe> { it.id in tonight }.thenByDescending { it.favorite }.thenBy { it.title.lowercase() })
        }
        if (recipes.size > 8) SearchField(query, { query = it }, "Title, ingredient, person…", tag = "cook-search")
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("cook-list")) {
            items(all, key = Recipe::id) { r ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Start cooking", role = Role.Button) { onPick(r.id) }.padding(vertical = 6.dp).testTag("cook-pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(62.dp).clip(RoundedCornerShape(10.dp))) { DishPicture(c, r, Modifier.fillMaxSize(), 220) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        if (r.id in tonight) Handwritten("Tonight", size = 18.sp)
                        RecipeName(r.title, 18.sp, 22.sp, 3, Modifier.wholeWords())
                        FactLine(listOfNotNull(minutesLabel(r.effectiveTotal), count(r.directions.count { !it.header }, "step")), size = 14.sp)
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
