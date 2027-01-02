package com.mundymorning.touchrecipe.ui.screens

import com.mundymorning.touchrecipe.core.search.SearchWords
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.core.kitchen.StillLife
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Category
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.search.RecipeSearch
import com.mundymorning.touchrecipe.core.search.Sort
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** What someone wants to see of their recipes, and in which order. */
data class Shelving(val query: String = "", val category: String? = null, val favorites: Boolean = false, val family: Boolean = false, val sort: Sort = Sort.RECENT) {
    val narrowed get() = query.isNotBlank() || category != null || favorites || family
}

class CollectionViewModel(private val c: AppContainer, query: String = "") : ViewModel() {
    /** What the page shows of the wish, at once: a search field whose words come back through a flow doubles or drops letters under a fast keyboard. */
    var want by mutableStateOf(Shelving(query = query, sort = runCatching { Sort.valueOf(c.prefs.sortOrder) }.getOrDefault(Sort.RECENT))); private set
    private val wanted = MutableStateFlow(want)
    val all = c.repo.recipes()
    val categories = c.repo.categories()
    val visible = combine(all, categories, wanted) { r, cats, w -> RecipeSearch.filter(r, cats, w.query, w.category, w.favorites, w.sort, w.family) }.flowOn(Dispatchers.Default)
    fun show(w: Shelving) { if (w.sort != want.sort) c.prefs.sortOrder = w.sort.name; want = w; wanted.value = w }
}

fun minutesLabel(m: Int?): String? = m?.let { if (it >= 60) "${it / 60} hr" + (if (it % 60 != 0) " ${it % 60} min" else "") else "$it min" }

fun metaLine(r: Recipe): String = listOfNotNull(
    r.prepMinutes?.let { "${minutesLabel(it)} prep" }, r.cookMinutes?.let { "${minutesLabel(it)} cook" },
    r.servings?.let { "Serves $it" },
).joinToString(" · ")

/** The Rolodex: every recipe as a row to scan, or as whole cards to flip through. */
@Composable
fun CollectionScreen(c: AppContainer, nav: NavController, openSearch: Boolean, query: String = "") {
    val vm = vmOf { CollectionViewModel(c, query) }
    val scope = rememberCoroutineScope()
    val all by vm.all.collectAsState(initial = null)
    val cats by vm.categories.collectAsState(initial = emptyList())
    val visible by vm.visible.collectAsState(initial = null)
    val want = vm.want
    val deleted by remember { c.repo.deletedRecipes() }.collectAsState(initial = emptyList())
    val books by remember { c.repo.cookbooks() }.collectAsState(emptyList())
    var searchOpen by rememberSaveable { mutableStateOf(openSearch) }
    var flipping by rememberSaveable { mutableStateOf(!openSearch && c.prefs.shelf == "CARDS") }
    var filters by remember { mutableStateOf(false) }
    var categoryFor by remember { mutableStateOf<String?>(null) }   // recipe id whose categories are being chosen (long press on a card)
    var front by rememberSaveable { mutableStateOf<String?>(null) }

    val usage = remember(all) { all.orEmpty().flatMap { it.categoryIds }.groupingBy { it }.eachCount() }
    val tabCats = remember(cats, usage, want.category) { cats.filter { it.enabled && ((usage[it.id] ?: 0) > 0 || it.id == want.category) }.sortedByDescending { usage[it.id] ?: 0 } }
    val hasFamily = remember(all) { all.orEmpty().any { it.family?.isEmpty == false } }
    val tabs = buildList {
        add(ShelfTab("All", !want.favorites && !want.family && want.category == null) { vm.show(want.copy(category = null, favorites = false, family = false)) })
        add(ShelfTab("Favorites", want.favorites) { vm.show(want.copy(favorites = !want.favorites, category = null, family = false)) })
        if (hasFamily || want.family) add(ShelfTab("Family", want.family) { vm.show(want.copy(family = !want.family, category = null, favorites = false)) })
        tabCats.forEach { cat -> add(ShelfTab(cat.name, want.category == cat.id) { vm.show(want.copy(category = if (want.category == cat.id) null else cat.id, favorites = false, family = false)) }) }
    }
    val open = { r: Recipe -> nav.navigate(Routes.detail(r.id)) }
    val heart: (Recipe) -> Unit = { r -> scope.launch { c.repo.setFavorite(r.id, !r.favorite) } }
    val back = { nav.goBackOr(Routes.HUB) }
    val add = { nav.navigate(Routes.IMPORT) }
    val search = { searchOpen = !searchOpen; if (searchOpen) flipping = false else if (want.query.isNotEmpty()) vm.show(want.copy(query = "")) }
    val flip = { flipping = !flipping; c.prefs.shelf = if (flipping) "CARDS" else "LIST"; if (flipping && searchOpen && want.query.isEmpty()) searchOpen = false }

    val shelf: @Composable (Modifier, Boolean, Dp) -> Unit = { m, wide, foot ->
        val list = visible
        Column(m) {
            if (searchOpen) SearchField(want.query, { vm.show(vm.want.copy(query = it)) }, "Title, ingredient, person, place…", Modifier.padding(top = 2.dp, bottom = 4.dp), tag = "search-field", focus = want.query.isEmpty())
            if (list != null && !all.isNullOrEmpty()) ShelfHeader(list.size, want, tabCats) { filters = true }
            when {
                all == null || list == null -> Unit   // read in a few milliseconds: an empty shelf must never flash by
                all!!.isEmpty() -> EmptyShelf(Modifier.weight(1f), "Your Rolodex is ready", "Found a recipe online? Paste its web address and it writes itself down, photo and all. A photo of an old card, a PDF or your own words work too.", "Add the first recipe", Glyph.Plus, onAction = add)
                list.isEmpty() -> EmptyShelf(Modifier.weight(1f), "No recipes match", if (want.query.isNotBlank()) "Nothing here mentions “${want.query.trim()}”." else "No recipe is filed here yet.", "Show all recipes", null, below = {
                    // looked for and not found, because it was deleted: then this is the place to say so
                    val gone = remember(deleted, want.query) { val words = SearchWords.of(want.query); if (words.isEmpty()) emptyList() else deleted.filter { SearchWords.allIn(it.recipe.searchText, words) } }
                    if (gone.isNotEmpty()) InkLink(if (gone.size == 1) "“${gone[0].recipe.title.ifBlank { "Untitled recipe" }}” is among the recently deleted" else "${gone.size} recently deleted recipes match", { nav.navigate(Routes.DELETED) }, Modifier.padding(top = 10.dp).testTag("open-deleted"), Glyph.Trash)
                }) { vm.show(Shelving(sort = want.sort)) }
                else -> ShelfList(c, list, cats, want.sort, wide, foot, Modifier.weight(1f), open, heart, { categoryFor = it.id }) {
                    if (!want.narrowed && all!!.size >= 5) InkLink(if (books.isEmpty()) "Make a cookbook from your recipes" else "Your cookbooks", { nav.navigate(Routes.COOKBOOKS) }, Modifier.testTag("open-cookbooks"), Glyph.Book)
                    if (deleted.isNotEmpty() && !want.narrowed) InkLink("Recently deleted (${deleted.size})", { nav.navigate(Routes.DELETED) }, Modifier.testTag("open-deleted"), Glyph.Trash, paperNow.soft)
                }
            }
        }
    }

    val plain = plainShelf
    TourHost("collection") {
        if (plain) PlainCollection(tabs, searchOpen, back, search, add) { shelf(Modifier.fillMaxSize(), true, 24.dp) }
        else RolodexFrame("Recipe Collection") {
            val tabRow = at.box(204f, 126f, 800f, 220f); val toggle = with(LocalDensity.current) { 46.dp.toPx() }
            // the painted tabs carry no names; the real ones are laid over them on a divider card of their own
            Box(Modifier.lie(tabRow).clip(RoundedCornerShape(topStart = 13.dp, topEnd = 12.dp)).background(if (paperNow.dark) Color(0xFF1C241E) else Color(0xFFCDB284)))
            Row(Modifier.lie(Rect(tabRow.left, tabRow.top, tabRow.right - toggle, tabRow.bottom + 2f)).horizontalScroll(rememberScrollState()).padding(start = 5.dp, end = 10.dp).testTag("category-tabs"), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                tabs.forEachIndexed { i, t -> RolodexTab(t.name, t.on, t.pick, Modifier.zIndex(if (t.on) 50f else (30 - i).toFloat())) }
            }
            Box(Modifier.lie(Rect(tabRow.right - toggle, tabRow.top, tabRow.right, tabRow.bottom + 2f)).background(if (paperNow.dark) Color(0xFF1C241E) else Color(0xFFCDB284))) {
                RolodexTab("", false, flip, Modifier.fillMaxWidth().tour(12.dp).testTag("shelf-view"), if (flipping) "Show as a list" else "Flip through the cards", if (flipping) "Shows a list" else "Shows one card at a time") { ink ->
                    Column(Modifier.requiredWidth(46.dp), horizontalAlignment = Alignment.CenterHorizontally) { Ink(if (flipping) Glyph.Rows else Glyph.Copies, ink, 19.dp); Text(if (flipping) "List" else "Cards", Modifier.wholeWords(line = true), color = ink, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
                }
            }
            // the tab on the right lies on top of the ones that slide by beneath it, and throws a little shadow on them
            Box(Modifier.lie(Rect(tabRow.right - toggle - with(LocalDensity.current) { 11.dp.toPx() }, tabRow.top, tabRow.right - toggle, tabRow.bottom)).background(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color(0xFF2B1B0C).copy(alpha = if (paperNow.dark) 0.55f else 0.34f))))
            val list = visible
            if (flipping && !list.isNullOrEmpty()) CardShelf(c, list, front, { front = it }, open, heart)
            else {
                val body = at.box(30f, 226f, 811f, 1650f)
                shelf(Modifier.lie(body).padding(horizontal = 4.dp), false, 10.dp)
            }
            ArtObject("search", at.box(44f, 132f, 204f, 219f), search)
            ArtObject("new_recipe", at.box(274f, 1759f, 558f, 1849f), add)
            BackChip(back, Modifier.offset(9.dp, dp(at.top) + 5.dp))
        }
    }
    categoryFor?.let { rid ->
        val r = all?.firstOrNull { it.id == rid }
        if (r == null) categoryFor = null
        else CategoryPickerSheet(r, cats.filter { it.enabled }, onToggle = { id -> scope.launch { c.repo.toggleCategory(r.id, id) } },
            onManage = { categoryFor = null; nav.navigate(Routes.CATEGORIES) }, onDismiss = { categoryFor = null })
    }
    if (filters) FilterSheet(cats.filter { it.enabled }, want, hasFamily, onDismiss = { filters = false }, onChange = vm::show, onManage = { filters = false; nav.navigate(Routes.CATEGORIES) })
}

private class ShelfTab(val name: String, val on: Boolean, val pick: () -> Unit)

@Composable
private fun ShelfHeader(n: Int, want: Shelving, cats: List<Category>, onFilter: () -> Unit) {
    val p = paperNow
    val what: @Composable (Modifier) -> Unit = { m ->
        Text(
            buildString {
                append(count(n, "recipe"))
                if (want.favorites) append(" · favorites"); if (want.family) append(" · family")
                want.category?.let { id -> cats.firstOrNull { it.id == id }?.let { append(" · ${it.name}") } }
            }, m.semantics { liveRegion = LiveRegionMode.Polite }, color = p.soft, fontSize = 15.sp, lineHeight = 19.sp)
    }
    val order: @Composable () -> Unit = {
        InkLink(if (want.sort == Sort.RECENT) "Sort & filter" else want.sort.label, onFilter, Modifier.testTag("sort-filter"), Glyph.Filter, p.heading, hint = "Opens sorting and filters", size = 15.sp)
    }
    if (largeText) Column(Modifier.fillMaxWidth().padding(start = 4.dp)) { what(Modifier); order() }
    else Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) { what(Modifier.weight(1f)); order() }
}

internal fun count(n: Int, what: String, many: String = what + "s") = "$n ${if (n == 1) what else many}"

/** The rows, and beside a long alphabetical list the letters to jump by. */
@Composable
private fun ShelfList(c: AppContainer, list: List<Recipe>, cats: List<Category>, sort: Sort, wide: Boolean, foot: Dp, modifier: Modifier, onOpen: (Recipe) -> Unit, onHeart: (Recipe) -> Unit, onCategories: (Recipe) -> Unit, end: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val fade = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent(); val h = 16.dp.toPx()
        drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - h, size.height), Offset(0f, size.height - h), androidx.compose.ui.geometry.Size(size.width, h), blendMode = BlendMode.DstIn)
    }
    if (wide) LazyVerticalGrid(GridCells.Adaptive(320.dp), modifier.fillMaxWidth().testTag("recipe-list"), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 4.dp, bottom = foot)) {
        items(list, key = Recipe::id) { r -> RecipeCard(c, r, cats, { onOpen(r) }, { onHeart(r) }, onCategories = { onCategories(r) }) }
        item(span = { GridItemSpan(maxLineSpan) }) { end() }
    } else Row(modifier.fillMaxWidth()) {
        val state = rememberLazyListState()
        LazyColumn(Modifier.weight(1f).fillMaxHeight().then(fade).testTag("recipe-list"), state, verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp, bottom = foot + 14.dp)) {
            items(list, key = Recipe::id) { r -> RecipeCard(c, r, cats, { onOpen(r) }, { onHeart(r) }, onCategories = { onCategories(r) }) }
            item { end() }
        }
        if (sort == Sort.TITLE && list.size >= 30) {
            val letters = remember(list) { list.mapIndexedNotNull { i, r -> letterOf(r) to i }.distinctBy { it.first } }
            LetterRail(letters) { i -> scope.launch { state.scrollToItem(i) } }
        }
    }
}

private fun letterOf(r: Recipe) = r.title.trim().firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it else '#' } ?: '#'

@Composable
private fun LetterRail(letters: List<Pair<Char, Int>>, onJump: (Int) -> Unit) {
    val p = paperNow
    Column(Modifier.width(30.dp).fillMaxHeight().padding(vertical = 6.dp).testTag("letters"), verticalArrangement = Arrangement.SpaceEvenly) {
        letters.forEach { (ch, i) ->
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 14.dp, max = 40.dp).clickable(onClickLabel = "Jumps to $ch", role = Role.Button) { onJump(i) }.semantics { contentDescription = "Recipes beginning with $ch" }, contentAlignment = Alignment.Center) {
                Text("$ch", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 15.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmptyShelf(modifier: Modifier, title: String, text: String, action: String, icon: ImageVectorOrNull, below: @Composable () -> Unit = {}, onAction: () -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cat = ((maxHeight - 290.dp * LocalDensity.current.fontScale) * 1.15f).coerceIn(90.dp, 210.dp)   // on a short phone the picture makes room, so the button is in sight
        Box(Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()).testTag("empty-state"), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { EmptyPage(title, text, action = action, icon = icon, artWidth = cat, onAction = onAction); below() } }
    }
}
private typealias ImageVectorOrNull = androidx.compose.ui.graphics.vector.ImageVector?

/** The same shelf without the painted Rolodex: on tablets, where cards stand side by side, and for people who read in very large letters. */
@Composable
private fun PlainCollection(tabs: List<ShelfTab>, searching: Boolean, onBack: () -> Unit, onSearch: () -> Unit, onAdd: () -> Unit, content: @Composable () -> Unit) {
    PageFrame("Recipe Collection", corner = if (largeText) null else "blossom_corner", maxWidth = 1180.dp, topBar = {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 12.dp, top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                BackChip(onBack)
                Text("Recipe Collection", Modifier.weight(1f).padding(horizontal = 12.dp).wholeWords().semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 31.sp, color = paperNow.heading)
                SealButton(if (searching) Glyph.Close else Glyph.Search, if (searching) "Close search" else "Search recipes", onSearch, Modifier.testTag("art:search"))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp).testTag("category-tabs"), horizontalArrangement = Arrangement.spacedBy(8.dp)) { tabs.forEach { t -> Chip(t.name, t.on, t.pick) } }
        }
    }, bottomBar = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ArtButton("new_recipe", "New Recipe", Modifier.padding(horizontal = 18.dp, vertical = 9.dp).widthIn(max = 460.dp).fillMaxWidth(), primary = true, icon = Glyph.Plus, hint = "Opens Import Recipe", onClick = onAdd) } }) { content() }
}

/** On a tablet, and at very large text, the recipes lie on plain paper instead of standing in the Rolodex. */
internal val plainShelf: Boolean @Composable get() = LocalConfiguration.current.screenWidthDp >= 600 || largeText

/** The dish; or, until there is a photograph, a still life that fits it on coloured paper. */
@Composable
fun DishPicture(c: AppContainer, r: Recipe, modifier: Modifier, maxEdge: Int = 700) = DishPicture(c, r.photo, r.title, r.categoryIds, r.id, modifier, maxEdge)

@Composable
fun DishPicture(c: AppContainer, photo: String?, title: String, categoryIds: List<String>, id: String, modifier: Modifier, maxEdge: Int = 700) = PhotoImage(c.photos, photo, modifier, title, maxEdge) {
    val p = paperNow; val still = remember(title, categoryIds, id) { StillLife.of(title, categoryIds, id) }
    // most of them were painted running off the page, so here they stand in that corner as well; the pot is whole
    val at = when (still) { StillLife.POT -> Alignment.Center; StillLife.LEMON -> Alignment.TopEnd; else -> Alignment.BottomEnd }
    Box(Modifier.fillMaxSize().paper(when (Math.floorMod(id.hashCode(), 4)) { 0 -> p.sage; 1 -> p.apricot; 2 -> p.butter; else -> p.line }), contentAlignment = at) {
        ArtPiece(still.piece, Modifier.fillMaxWidth(if (still == StillLife.POT) 0.72f else 1f).fillMaxHeight(0.9f).wrapContentSize(at), alpha = if (p.dark) 0.85f else 1f)
    }
}

/** One recipe as a file card: the picture, whose recipe it is, how long it takes and for how many. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeCard(c: AppContainer, r: Recipe, cats: List<Category>, onOpen: () -> Unit, onFavorite: () -> Unit, modifier: Modifier = Modifier, onCategories: () -> Unit = {}) {
    val p = paperNow; val names = r.categoryIds.mapNotNull { id -> cats.firstOrNull { it.id == id }?.name }
    val from = r.family?.fromLine(); val large = largeText; val shape = RoundedCornerShape(12.dp)
    val words = "${r.title.ifBlank { "Untitled recipe" }}. ${listOfNotNull(from, metaLine(r).takeIf { it.isNotEmpty() }, r.rating.takeIf { it > 0 }?.let { "$it stars" }).joinToString(". ")}. ${if (names.isNotEmpty()) names.joinToString() else "No categories"}"
    val picture: @Composable (Modifier) -> Unit = { m -> Box(m) { DishPicture(c, r, Modifier.matchParentSize()) } }
    val body: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(start = 12.dp, top = 8.dp, bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
            RecipeName(r.title, 18.5.sp, 22.sp, if (large) 8 else 4)
            if (from != null) Handwritten(from, Modifier.wholeWords(line = !large, least = 0.6f), size = 19.sp, maxLines = if (large) 3 else 1)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                minutesLabel(r.effectiveTotal)?.let { SmallFact(Glyph.Clock, it) }
                r.servings?.let { SmallFact(Glyph.People, "$it") }
                if (r.rating > 0) Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) { StarsMini(r.rating) }
            }
        }
    }
    Box(
        modifier.fillMaxWidth().shadow(2.5.dp, shape, ambientColor = Color(0x773A2A14), spotColor = Color(0x773A2A14)).clip(shape).paper(p.lifted, 0.3f).border(1.dp, p.rule.copy(alpha = if (p.dark) 0.35f else 0.28f), shape)
            .combinedClickable(onClickLabel = "Open recipe", onLongClickLabel = "Choose categories", onLongClick = onCategories, onClick = onOpen).testTag("recipe-card:${r.id}")
            .semantics(mergeDescendants = true) { customActions = listOf(CustomAccessibilityAction("Choose categories") { onCategories(); true }); contentDescription = words },
    ) {
        if (large) Column { picture(Modifier.fillMaxWidth().height(150.dp)); Row { body(Modifier.weight(1f)); HeartButton(r, onFavorite) } }
        else Row(Modifier.height(IntrinsicSize.Min).heightIn(min = 108.dp)) { picture(Modifier.width(110.dp).fillMaxHeight()); body(Modifier.weight(1f).fillMaxHeight()); HeartButton(r, onFavorite) }
    }
}

@Composable
private fun SmallFact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val p = paperNow
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Ink(icon, p.accent, 16.dp); Text(text, color = p.soft, fontSize = 14.5.sp, lineHeight = 19.sp, maxLines = 1, softWrap = false) }
}

@Composable
private fun HeartButton(r: Recipe, onFavorite: () -> Unit, modifier: Modifier = Modifier, drawn: Boolean = true) {
    Box(
        modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClickLabel = if (r.favorite) "Remove from favorites" else "Add to favorites", role = Role.Button, onClick = { SecondTap.moved(); onFavorite() })
            .semantics { contentDescription = if (r.favorite) "Favorite, on" else "Favorite, off"; toggleableState = if (r.favorite) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }
            .testTag("favorite:${r.id}"),
        contentAlignment = Alignment.Center,
    ) { if (drawn) Ink(if (r.favorite) Glyph.HeartFull else Glyph.Heart, paperNow.accent, 24.dp) }
}

/** The cards themselves, set like the owner's own reference card, to flip through one by one. */
@Composable
private fun RolodexScope.CardShelf(c: AppContainer, list: List<Recipe>, front: String?, onFront: (String) -> Unit, onOpen: (Recipe) -> Unit, onHeart: (Recipe) -> Unit) {
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val still = LocalReducedMotion.current; val p = paperNow
    val flip = remember(still) { Flip(scope, haptic, still, list.indexOfFirst { it.id == front }.coerceAtLeast(0)) }
    LaunchedEffect(list.map { it.id }) {   // another tab, another order, a recipe deleted: stay on the same card when it is still there
        flip.count = list.size; flip.index = list.indexOfFirst { it.id == front }.coerceAtLeast(0)
    }
    flip.count = list.size
    val now = list.getOrNull(flip.index) ?: return
    LaunchedEffect(now.id) { onFront(now.id); listOf(flip.next, flip.previous).forEach { i -> list.getOrNull(i)?.photo?.let { warmPhoto(c.photos, it, 1000) } } }
    val touch = at.box(20f, 226f, 821f, 1640f)
    CardStack(flip) { i -> list.getOrNull(i)?.let { r -> CardFace(c, r) } }
    Box(
        Modifier.lie(touch).flips(flip).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Open recipe", role = Role.Button) { onOpen(now) }.testTag("rolodex-card")
            .semantics {
                contentDescription = "${now.title.ifBlank { "Untitled recipe" }}. ${metaLine(now)}. Card ${flip.index + 1} of ${list.size}"
                customActions = listOf(CustomAccessibilityAction("Next card") { flip.go(true); true }, CustomAccessibilityAction("Card before") { flip.go(false); true })
            },
    )
    HeartButton(now, { onHeart(now) }, Modifier.offset(dp(at.w) - 62.dp, dp(at.y(236f))), drawn = false)   // the heart itself is written on the card and turns with it
    Rings()
    if (list.size > 1) {
        val y = dp(at.y(1733f)) - 50.dp
        SealButton(Glyph.ChevronLeft, "Card before", { flip.go(false) }, Modifier.offset(14.dp, y).testTag("card-before"), size = 46.dp)
        SealButton(Glyph.Chevron, "Next card", { flip.go(true) }, Modifier.offset(dp(at.w) - 60.dp, y).testTag("card-next"), size = 46.dp)
    }
    val mid = at.box(276f, 1655f, 558f, 1733f)
    Box(Modifier.lie(mid), contentAlignment = Alignment.Center) { Text("${flip.index + 1} of ${list.size}", Modifier.clearAndSetSemantics { }, color = p.soft, fontSize = 15.sp, style = LiningFigures, fontFamily = StoryFont) }
}

/** The photograph's outline on the card: a corner is cut out for the times and servings, as in the owner's artwork. */
private val PrintShape = GenericShape { s, _ ->
    val r = s.width * 0.045f; val nx = s.width * 0.745f; val ny = s.height * 0.815f; val q = s.width * 0.09f
    moveTo(r, 0f); lineTo(s.width - r, 0f); quadraticTo(s.width, 0f, s.width, r); lineTo(s.width, ny - q * 1.5f)
    cubicTo(s.width, ny - q * 0.2f, nx + q, ny - q * 0.1f, nx + q * 0.45f, ny + q * 0.35f); cubicTo(nx, ny + q * 0.75f, nx, ny + q * 1.1f, nx, ny + q * 1.6f)
    lineTo(nx, s.height - r); quadraticTo(nx, s.height, nx - r, s.height); lineTo(r, s.height); quadraticTo(0f, s.height, 0f, s.height - r); lineTo(0f, r); quadraticTo(0f, 0f, r, 0f); close()
}

@Composable
private fun RolodexScope.CardFace(c: AppContainer, r: Recipe) {
    val p = paperNow; val measures by c.prefs.measures.collectAsState()
    val fade = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent(); val h = 34.dp.toPx()
        drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - h, size.height), Offset(0f, size.height - h), androidx.compose.ui.geometry.Size(size.width, h), blendMode = BlendMode.DstIn)
    }
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        Box(Modifier.lie(at.box(46f, 248f, 505f, 922f)).clip(PrintShape)) { DishPicture(c, r, Modifier.fillMaxSize(), 1000) }
        Box(Modifier.offset(dp(at.w) - 62.dp, dp(at.y(236f))).size(48.dp), contentAlignment = Alignment.Center) { Ink(if (r.favorite) Glyph.HeartFull else Glyph.Heart, p.accent, 24.dp) }
        // in whole lines: a long title leaves the words about the recipe less room, or none
        Column(Modifier.lie(at.box(524f, 330f, 812f, 772f)), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(cardTitle(r.title.ifBlank { "Untitled recipe" }, p.accent), Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 25.sp, color = p.heading, maxLines = 7, overflow = TextOverflow.Ellipsis)
            r.family?.fromLine()?.let { Handwritten(it, size = 20.sp, maxLines = 2) }
            if (r.description.isNotBlank()) Excerpt(r.description.trim(), 20, TextStyle(color = p.soft, fontFamily = StoryFont, fontStyle = FontStyle.Italic, fontSize = 13.sp, lineHeight = 18.sp))
        }
        Row(Modifier.lie(at.box(398f, 786f, 822f, 926f)), horizontalArrangement = Arrangement.SpaceEvenly) {
            val facts = listOfNotNull(r.prepMinutes?.let { Triple(Glyph.Clock, "Prep", minutesLabel(it)!!) }, r.cookMinutes?.let { Triple(Glyph.PotFull, "Cook", minutesLabel(it)!!) },
                r.effectiveTotal?.takeIf { r.prepMinutes == null && r.cookMinutes == null }?.let { Triple(Glyph.Clock, "Time", minutesLabel(it)!!) }, r.servings?.let { Triple(Glyph.People, "Serves", "$it") })
            facts.forEachIndexed { i, (icon, name, value) ->
                if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight(0.8f).background(p.rule.copy(alpha = 0.5f)))
                Column(Modifier.weight(1f).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Ink(icon, p.accent, 18.dp)
                    Text(value, Modifier.wholeWords(line = true), color = p.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false)
                    Text(name, Modifier.wholeWords(line = true), color = p.soft, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
                }
            }
        }
        val split = if (r.ingredients.isEmpty()) 40f else 390f
        if (r.ingredients.isNotEmpty()) Column(Modifier.lie(at.box(46f, 936f, if (r.directions.isEmpty()) 800f else 378f, 1648f))) {
            CardHeading("Ingredients")
            Column(Modifier.weight(1f).fillMaxWidth().then(fade).wrapContentHeight(Alignment.Top, unbounded = true)) {
                r.ingredients.filter { it.text.isNotBlank() }.take(24).forEach { i ->
                    if (i.header) Text(i.text, Modifier.padding(top = 5.dp), color = p.heading, fontWeight = FontWeight.Bold, fontFamily = DisplayFont, fontSize = 14.sp, lineHeight = 18.sp)
                    else Text(boldAmount(shownIngredient(i.text, 1.0, measures)), Modifier.padding(vertical = 2.5.dp), color = p.ink, fontSize = 14.sp, lineHeight = 17.5.sp)
                }
            }
        }
        if (r.directions.isNotEmpty()) Column(Modifier.lie(at.box(split + 18f, 936f, 812f, 1648f))) {
            CardHeading("Directions")
            Column(Modifier.weight(1f).fillMaxWidth().then(fade).wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                r.directions.filter { !it.header && it.text.isNotBlank() }.take(8).forEachIndexed { i, d ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { NumberSeal(i + 1, Modifier.padding(top = 1.dp), 20.dp); Text(stepWords(d.text, p.ink), color = p.ink, fontSize = 13.5.sp, lineHeight = 17.5.sp) }
                }
            }
        }
        if (r.ingredients.isNotEmpty() && r.directions.isNotEmpty()) Box(Modifier.lie(at.box(389f, 950f, 392f, 1630f)).background(p.rule.copy(alpha = 0.45f)))
    }
}

@Composable
private fun CardHeading(text: String) {
    val p = paperNow
    Text(text, Modifier.wholeWords(line = true), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp, color = p.heading, maxLines = 1, softWrap = false)
    BrassRule(Modifier.padding(top = 2.dp, bottom = 5.dp), p.accent)
}

/** "Creamy *Garlic* Chicken Pasta": one word in tomato, as on the owner's cards. The longest word after the first carries it best. */
private fun cardTitle(title: String, accent: Color) = androidx.compose.ui.text.buildAnnotatedString {
    append(title)
    val words = Regex("""[\p{L}\p{N}'’-]+""").findAll(title).toList()
    if (words.size > 1) words.drop(1).filter { it.value.length > 3 }.maxByOrNull { it.value.length }?.let { addStyle(androidx.compose.ui.text.SpanStyle(color = accent), it.range.first, it.range.last + 1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(cats: List<Category>, want: Shelving, hasFamily: Boolean, onDismiss: () -> Unit, onChange: (Shelving) -> Unit, onManage: () -> Unit) = PaperSheet("Sort and filter", onDismiss) {
    val p = paperNow
    @Composable fun head(t: String) = Text(t, Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() }, color = p.soft, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    head("Order")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Sort.entries.forEach { Chip(it.label, want.sort == it, { onChange(want.copy(sort = it)) }) } }
    head("Show")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Favorites only", want.favorites, { onChange(want.copy(favorites = !want.favorites)) })
        if (hasFamily) Chip("Family recipes only", want.family, { onChange(want.copy(family = !want.family)) })
    }
    head("Category")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("All", want.category == null, { onChange(want.copy(category = null)) })
        cats.forEach { Chip(it.name, want.category == it.id, { onChange(want.copy(category = if (want.category == it.id) null else it.id)) }) }
    }
    InkLink("Manage categories", onManage, icon = Glyph.Pencil)
    PaintedButton("Done", onDismiss, Modifier.fillMaxWidth().padding(top = 6.dp))
}

/** Long press on a recipe card: tick the categories (Dinner, Main Dishes, ...) this recipe belongs to. Each tap is saved at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerSheet(recipe: Recipe, cats: List<Category>, onToggle: (String) -> Unit, onManage: () -> Unit, onDismiss: () -> Unit) = PaperSheet("Categories", onDismiss, recipe.title.ifBlank { "Untitled recipe" }) {
    val p = paperNow
    Column(Modifier.testTag("category-picker")) {
        val groups = cats.groupBy { it.group }
        for ((group, list) in groups) {
            if (groups.size > 1 && group.isNotBlank()) Text(group, Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() }, color = p.soft, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { list.forEach { cat -> Chip(cat.name, cat.id in recipe.categoryIds, { onToggle(cat.id) }, Modifier.testTag("pick-cat:${cat.id}")) } }
        }
        InkLink("Manage categories", onManage, icon = Glyph.Pencil)
        PaintedButton("Done", onDismiss, Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}
