package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.mundymorning.touchrecipe.ui.art.LocalArt
import com.mundymorning.touchrecipe.ui.art.NRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Category
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.search.RecipeSearch
import com.mundymorning.touchrecipe.core.search.Sort
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.ArtScreen
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.Palette
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class CollectionViewModel(private val c: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val category = MutableStateFlow<String?>(null)
    val favoritesOnly = MutableStateFlow(false)
    val sort = MutableStateFlow(runCatching { Sort.valueOf(c.prefs.sortOrder) }.getOrDefault(Sort.RECENT))
    val all = c.repo.recipes()
    val categories = c.repo.categories()
    fun setSort(s: Sort) { sort.value = s; c.prefs.sortOrder = s.name }
    val visible = combine(all, categories, query, category, favoritesOnly, sort) { arr -> arr }.let { _ ->
        combine(combine(all, categories) { a, b -> a to b }, combine(query, category, favoritesOnly, sort) { q, cat, f, s -> listOf(q, cat, f, s) }) { (r, cats), f ->
            @Suppress("UNCHECKED_CAST") RecipeSearch.filter(r, cats, f[0] as String, f[1] as String?, f[2] as Boolean, f[3] as Sort)
        }
    }
}

fun minutesLabel(m: Int?): String? = m?.let { if (it >= 60) "${it / 60} hr" + (if (it % 60 != 0) " ${it % 60} min" else "") else "$it min" }

fun metaLine(r: Recipe): String = listOfNotNull(
    r.prepMinutes?.let { "${minutesLabel(it)} prep" }, r.cookMinutes?.let { "${minutesLabel(it)} cook" },
    r.servings?.let { "Serves $it" },
).joinToString(" · ")

private val TabTan = Color(0xFFEED6AC)
private val TabTanSelected = Color(0xFFF6E4C2)
private val TabEdge = Color(0x33503A1E)

@Composable
fun CollectionScreen(c: AppContainer, nav: NavController, openSearch: Boolean) {
    val vm = vmOf { CollectionViewModel(c) }
    val scope = rememberCoroutineScope()
    val all by vm.all.collectAsState(initial = emptyList())
    val cats by vm.categories.collectAsState(initial = emptyList())
    val visible by vm.visible.collectAsState(initial = emptyList())
    val query by vm.query.collectAsState()
    val category by vm.category.collectAsState()
    val favOnly by vm.favoritesOnly.collectAsState()
    val sort by vm.sort.collectAsState()
    var searchOpen by rememberSaveable { mutableStateOf(openSearch) }
    var filters by remember { mutableStateOf(false) }
    var categoryFor by remember { mutableStateOf<String?>(null) }   // recipe id whose categories are being chosen (long press on a card)
    val snack = LocalSnack.current

    // category tabs: the two most-used enabled categories
    val usage = remember(all) { all.flatMap { it.categoryIds }.groupingBy { it }.eachCount() }
    val tabCats = remember(cats, usage) { cats.filter { it.enabled }.sortedByDescending { usage[it.id] ?: 0 }.take(2) }

    ArtScreen("collection", "Recipe Collection", inert = setOf("tab0", "tab1", "tab2", "tab3", "tab4"), onTarget = { id ->
        when (id) {
            "search" -> searchOpen = !searchOpen
            "new_recipe" -> nav.navigate(Routes.IMPORT)
        }
    }) {
        BackChip({ nav.goBackOr(Routes.HUB) }, Modifier.offset(widthDp - 60.dp, dp(14f)))
        // Scrolling tab strip laid over the blank artwork tabs: All, Favorites, every enabled category (most used first), then ⋯ for sort & filter.
        val fullPage = LocalArt.current.manifest.page("collection")
        val tabWindow = remember(fullPage) {
            val full = fullPage
            val first = full.target("tab0").hit; val last = full.target("tab4").hit
            NRect(first.x - 0.009f, 0.0705f, (last.x + last.w) - first.x + 0.0f, 0.048f)
        }
        val tabItems = remember(cats, usage) { cats.filter { it.enabled }.sortedByDescending { usage[it.id] ?: 0 } }
        Box(Modifier.region(tabWindow).clip(RoundedCornerShape(topStart = dp(16f), topEnd = dp(16f))).background(TabTan).testTag("category-tabs")) {
            Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
                @Composable fun Tab(label: String, selected: Boolean, big: Boolean = false, onClick: () -> Unit) {
                    Box(
                        Modifier.fillMaxHeight().widthIn(min = dp(if (big) 64f else 120f)).clickable(onClickLabel = if (label == "⋯") "Open sort and filter" else "Show $label recipes", role = Role.Tab, onClick = onClick)
                            .semantics { this.selected = selected; if (label == "⋯") contentDescription = "Sort and filter" }
                            .background(if (selected) TabTanSelected else TabTan).border(0.5.dp, TabEdge).padding(horizontal = dp(18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, maxLines = 1, softWrap = false, style = androidx.compose.ui.text.TextStyle(fontFamily = DisplayFont, fontSize = sp(if (big) 30f else 19f), fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = Palette.Ink))
                            if (selected) Box(Modifier.padding(top = dp(3f)).height(dp(4f)).width(dp(34f)).background(Palette.Tomato))
                        }
                    }
                }
                Tab("All", category == null && !favOnly) { vm.category.value = null; vm.favoritesOnly.value = false }
                Tab("Favorites", favOnly) { vm.favoritesOnly.value = !favOnly }
                tabItems.forEach { cat -> Tab(cat.name, category == cat.id) { vm.category.value = if (category == cat.id) null else cat.id } }
                Tab("⋯", false, big = true) { filters = true }
            }
        }
        Column(
            Modifier.region("list").clip(RoundedCornerShape(dp(18f))).background(Color(0xFFF4E9D3)).padding(horizontal = dp(14f), vertical = dp(10f)),
        ) {
            val focus = remember { FocusRequester() }
            if (searchOpen) {
                OutlinedTextField(
                    value = query, onValueChange = { vm.query.value = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("search-field"),
                    placeholder = { Text("Search title, ingredient, category, source…") },
                    trailingIcon = { if (query.isNotEmpty()) TextButton({ vm.query.value = "" }) { Text("Clear") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = {}),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Palette.Ink, fontSize = 16.sp),
                )
                LaunchedEffect(searchOpen) { runCatching { focus.requestFocus() } }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildString {
                        append("${visible.size} ${if (visible.size == 1) "recipe" else "recipes"}")
                        if (favOnly) append(" · favorites")
                        category?.let { id -> cats.firstOrNull { it.id == id }?.let { append(" · ${it.name}") } }
                    }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Palette.Ink, style = MaterialTheme.typography.labelLarge)
                TextButton({ filters = true }) { Text("Sort & filter", color = Palette.Forest) }
            }
            when {
                all.isEmpty() -> EmptyState("Your Rolodex is empty", "Bring in your first recipe from a web page, a photo, a PDF or by typing it in.", "Import a recipe") { nav.navigate(Routes.IMPORT) }
                visible.isEmpty() -> EmptyState("No recipes match", "Try a different word, or clear the filters.", "Clear filters") { vm.query.value = ""; vm.category.value = null; vm.favoritesOnly.value = false }
                else -> LazyColumn(Modifier.fillMaxSize().testTag("recipe-list"), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(visible, key = Recipe::id) { r ->
                        RecipeCard(c, r, cats, onOpen = { nav.navigate(Routes.detail(r.id)) }, onFavorite = { scope.launch { c.repo.setFavorite(r.id, !r.favorite) } }, onCategories = { categoryFor = r.id })
                    }
                }
            }
        }
    }
    categoryFor?.let { rid ->
        val r = all.firstOrNull { it.id == rid }
        if (r == null) categoryFor = null
        else CategoryPickerSheet(r, cats.filter { it.enabled }, onToggle = { id -> scope.launch { c.repo.saveRecipe(r.copy(categoryIds = if (id in r.categoryIds) r.categoryIds - id else r.categoryIds + id)) } },
            onManage = { categoryFor = null; nav.navigate(Routes.CATEGORIES) }, onDismiss = { categoryFor = null })
    }
    if (filters) FilterSheet(cats.filter { it.enabled }, category, favOnly, sort, onDismiss = { filters = false },
        onCategory = { vm.category.value = it }, onFavorites = { vm.favoritesOnly.value = it }, onSort = vm::setSort)
}

@Composable
private fun EmptyState(title: String, text: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp).testTag("empty-state"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, fontFamily = DisplayFont, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Palette.Forest, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, color = Palette.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        BigButton(action, onAction)
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun RecipeCard(c: AppContainer, r: Recipe, cats: List<Category>, onOpen: () -> Unit, onFavorite: () -> Unit, onCategories: () -> Unit = {}) {
    val names = r.categoryIds.mapNotNull { id -> cats.firstOrNull { it.id == id }?.name }
    Row(
        Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).heightIn(min = 112.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFBF4E6)).border(1.dp, Palette.Brass.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .combinedClickable(onClickLabel = "Open recipe", onLongClickLabel = "Choose categories", onLongClick = onCategories, onClick = onOpen).testTag("recipe-card:${r.id}")
            .semantics(mergeDescendants = true) { customActions = listOf(CustomAccessibilityAction("Choose categories") { onCategories(); true }); contentDescription = "${r.title.ifBlank { "Untitled recipe" }}. ${metaLine(r)}. ${if (names.isNotEmpty()) names.joinToString() else ""}${if (r.favorite) ". Favorite" else ""}${if (r.rating > 0) ". Rated ${r.rating} of 5" else ""}" },
    ) {
        // matchParentSize: the picture fills the box but never decides its height, so a tall photo cannot stretch the card
        Box(Modifier.width(112.dp).heightIn(min = 112.dp).fillMaxHeight()) { PhotoImage(c.photos, r.photo, Modifier.matchParentSize(), r.title) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(r.title.ifBlank { "Untitled recipe" }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Palette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            StarsMini(r.rating)
            if (names.isNotEmpty()) Text(names.joinToString(" · "), color = Palette.Forest, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = metaLine(r)
            if (meta.isNotEmpty()) Text(meta, color = Palette.Ink.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(52.dp).clickable(onClickLabel = if (r.favorite) "Remove from favorites" else "Add to favorites", role = Role.Button, onClick = onFavorite)
                .semantics { contentDescription = if (r.favorite) "Favorite, on" else "Favorite, off"; toggleableState = if (r.favorite) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }
                .testTag("favorite:${r.id}"),
            contentAlignment = Alignment.Center,
        ) { Text(if (r.favorite) "♥" else "♡", color = Palette.Tomato, fontSize = 28.sp) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(cats: List<Category>, category: String?, favOnly: Boolean, sort: Sort, onDismiss: () -> Unit, onCategory: (String?) -> Unit, onFavorites: (Boolean) -> Unit, onSort: (Sort) -> Unit) {
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text("Sort and filter", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("Sort by", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Sort.values().forEach { Chip(it.label, sort == it, { onSort(it) }) } }
            Spacer(Modifier.height(12.dp))
            Chip("Favorites only", favOnly, { onFavorites(!favOnly) })
            Spacer(Modifier.height(12.dp))
            Text("Category", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All", category == null, { onCategory(null) })
                cats.forEach { Chip(it.name, category == it.id, { onCategory(if (category == it.id) null else it.id) }) }
            }
            Spacer(Modifier.height(16.dp))
            BigButton("Done", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** Long press on a recipe card: tick the categories (Dinner, Main Dishes, ...) this recipe belongs to. Each tap is saved at once. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerSheet(recipe: Recipe, cats: List<Category>, onToggle: (String) -> Unit, onManage: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()).testTag("category-picker")) {
            Text("Categories", style = MaterialTheme.typography.headlineSmall)
            Text(recipe.title.ifBlank { "Untitled recipe" }, color = Palette.Forest, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
            val groups = cats.groupBy { it.group }
            for ((group, list) in groups) {
                if (groups.size > 1 && group.isNotBlank()) Text(group, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { cat -> Chip(cat.name, cat.id in recipe.categoryIds, { onToggle(cat.id) }, Modifier.testTag("pick-cat:${cat.id}")) }
                }
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Manage categories", onManage, Modifier.weight(1f), primary = false)
                BigButton("Done", onDismiss, Modifier.weight(1f))
            }
        }
    }
}
