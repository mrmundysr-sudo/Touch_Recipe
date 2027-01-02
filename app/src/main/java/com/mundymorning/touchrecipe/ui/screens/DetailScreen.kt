package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.ui.layout.onSizeChanged
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.shop.openShopping
import com.mundymorning.touchrecipe.shop.RecipeShopping
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.components.toggleable
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.CalmLines
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.EvenLines
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class DetailViewModel(private val c: AppContainer, val id: String) : ViewModel() {
    val recipe: StateFlow<Recipe?> = c.repo.recipe(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** What was chosen on this page, or what the pot already on the stove is for. Null means: as the recipe says. */
    val servings = MutableStateFlow<Int?>(null)
    val loaded = MutableStateFlow(false)
    init { viewModelScope.launch {
        c.repo.recipe(id).first(); loaded.value = true
        // someone in the middle of cooking for eight must not find amounts for four here; a choice made in the meantime wins
        c.repo.cookSession(id)?.takeIf { !it.finished }?.servings?.let { servings.compareAndSet(null, it) }
    } }

    fun step(delta: Int) { servings.value = ((servings.value ?: recipe.value?.servings ?: 4) + delta).coerceIn(1, 99) }
    fun toggleIngredient(i: Ingredient) = viewModelScope.launch(c.minder) { c.repo.updateIngredients(id) { l -> l.map { if (it.id == i.id) it.copy(checked = !it.checked) else it } } }
    // every change starts from what is stored, never from the copy on screen, so two quick changes can't undo each other
    suspend fun saveIngredients(rows: List<EditRow>) { c.repo.editRecipe(id) { it.withIngredientRows(rows) } }
    suspend fun saveDirections(rows: List<EditRow>) { c.repo.editRecipe(id) { it.withDirectionRows(rows) } }
    fun setRating(n: Int) = viewModelScope.launch(c.minder) { recipe.value?.let { c.repo.setRating(it.id, n) } }
    fun toggleFavorite() = viewModelScope.launch(c.minder) { recipe.value?.let { c.repo.setFavorite(it.id, !it.favorite) } }
    fun setPhoto(name: String?) = viewModelScope.launch(c.minder) { c.repo.editRecipe(id) { it.copy(photo = name) } }
}

private typealias Durations = com.mundymorning.touchrecipe.core.importer.Durations

@Composable
fun DetailScreen(c: AppContainer, nav: NavController, id: String) {
    val vm = vmOf("detail-$id") { DetailViewModel(c, id) }
    val recipe by vm.recipe.collectAsState()
    val servings by vm.servings.collectAsState()
    val loaded by vm.loaded.collectAsState()
    val measures by c.prefs.measures.collectAsState()
    val cats by remember { c.repo.categories() }.collectAsState(initial = emptyList())
    val scope = rememberScope(); val lasting = rememberLastingScope()   // the second also outlives the page, for Undo after a delete
    val context = LocalContext.current
    val snack = LocalSnack.current
    val p = paperNow
    // lines being edited stay open when Android closes the app meanwhile: many compare them with a page in their browser. Every other sheet is opened again quickly
    var sheet by rememberSaveable(stateSaver = Saver<DetailSheet?, String>({ it?.takeIf { s -> s == DetailSheet.INGREDIENTS || s == DetailSheet.DIRECTIONS }?.name }, { DetailSheet.valueOf(it) })) { mutableStateOf<DetailSheet?>(null) }
    val pickers = rememberPhotoPickers({ uri -> scope.launch { c.photos.saveFromUri(uri)?.let { vm.setPhoto(it) } ?: snack.showSnackbar("That photo couldn’t be used.") } }, { scope.launch { snack.showSnackbar(it) } })

    val r = recipe
    if (r == null) {
        // not found (deleted) or still loading
        PageFrame("Recipe", topBar = { Row(Modifier.fillMaxWidth().padding(8.dp)) { ArtButton("back", "Back", round = true, icon = Glyph.Back, onClick = { nav.goBackOr(Routes.collection()) }) } }) {
            if (loaded) Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ArtPiece("kitchen_cat", Modifier.width(220.dp))
                Text("This recipe is no longer in your collection.", Modifier.padding(top = 14.dp), color = p.ink, textAlign = TextAlign.Center, fontSize = 18.sp)
                InkLink("Look in Recently deleted", { nav.navigate(Routes.DELETED) }, icon = Glyph.History)
            }
        }
        return
    }
    val factor = Quantities.factor(r.servings, servings)
    val listState = rememberLazyListState()
    val originalsTick by c.originals.changes.collectAsState()
    val original by produceState<RecipeOriginal?>(null, r.id, originalsTick) { value = withContext(Dispatchers.IO) { c.originals.forRecipe(r.id) } }
    val openQuestions = original?.helpNotes.orEmpty().filter { !it.resolved }
    val session by produceState<com.mundymorning.touchrecipe.data.Repository.CookSession?>(null, r.id) { value = c.repo.cookSession(r.id)?.takeIf { !it.finished && (it.stepIndex > 0 || it.completed.isNotEmpty()) } }
    val versions by remember(r.id) { c.repo.versions(r.id) }.collectAsState(initial = emptyList())
    val relatives by remember(r.id, r.variationOf) { c.repo.variationsOf(r.variationOf ?: r.id) }.collectAsState(initial = emptyList())
    val parent by remember(r.variationOf) { r.variationOf?.let { c.repo.nameOf(it) } ?: flowOf(null) }.collectAsState(initial = null)
    fun openRescue() {
        // one unfinished repair per recipe: reopen it rather than start a second copy
        val existing = c.drafts.all().firstOrNull { it.recipeId == r.id }; val now = c.clock()
        val draft = existing ?: RescueDraft(recipe = r, recipeId = r.id, helpNotes = original?.helpNotes.orEmpty(),
            source = Rescue.sourceOf(r, original, now), createdAt = now, updatedAt = now).also { if (!c.drafts.save(it)) { scope.launch { snack.say("Recipe Rescue can’t be opened right now. The phone may be full.") }; return } }
        nav.navigate(Routes.rescue(draft.id))
    }
    val bodyStyle = TextStyle(fontFamily = BodyFont, fontSize = 17.sp, lineHeight = 25.sp, color = p.ink)
    val numbers = remember(r.directions) { var n = 0; r.directions.map { if (it.header) 0 else ++n } }
    val family = r.family?.takeIf { !it.isEmpty }
    val story = family?.takeIf { it.story.isNotBlank() || it.photos.isNotEmpty() || it.place.isNotBlank() || it.occasion.isNotBlank() }
    val card = original?.source?.takeIf { it.kind == SourceKind.IMAGE && it.files.isNotEmpty() }
    val hasPhoto = r.photo != null
    // the buttons get their own strip of paper the moment the page reaches them, and the strip gets the recipe's name once the title itself has gone
    var bar by remember { mutableIntStateOf(0) }; var titleHeight by remember { mutableIntStateOf(0) }
    fun gone(key: String, height: (Int) -> Int = { it }) = listState.layoutInfo.let { l -> l.totalItemsCount > 0 && l.visibleItemsInfo.firstOrNull { it.key == key }.let { if (it == null) listState.firstVisibleItemIndex > 0 else it.offset + height(it.size) < bar } }
    // on a wide screen the recipe lies open like a cookbook: the ingredients stay in view on the left while the steps move on the right
    val screen = LocalConfiguration.current; val spread = screen.screenWidthDp >= if (largeText) 1100 else 840; val leftState = rememberLazyListState()
    val past by remember { derivedStateOf { gone("photo") } }; val untitled by remember { derivedStateOf { gone("photo") && gone("title") { titleHeight } } }

    Box(Modifier.fillMaxSize().paper(p.page).semantics { paneTitle = r.title.ifBlank { "Recipe" } }) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            val dish: LazyListScope.() -> Unit = {
                item(key = "photo") {
                    if (hasPhoto) Hero(c, r, listState, if (spread) (screen.screenHeightDp * 0.38f).dp else 420.dp) { sheet = DetailSheet.PHOTO }
                    else Box(Modifier.fillMaxWidth().heightIn(min = 118.dp)) {
                        ArtPiece("lemon_corner", Modifier.align(Alignment.TopEnd).width(130.dp)); ClockVeil()   // its sprig ends where the title begins
                        Row(
                            Modifier.align(Alignment.TopCenter).widthIn(max = PAGE).fillMaxWidth().statusBarsPadding().padding(start = 18.dp, top = 66.dp, end = 170.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Adds a photo", role = Role.Button) { sheet = DetailSheet.PHOTO }.testTag("detail-photo").padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Ink(Glyph.Camera, p.accent, 24.dp); Spacer(Modifier.width(9.dp)); Text("Add a photo", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
                    }
                }
                item(key = "title") { Page {
                    // the whole title is always shown; a long one simply takes more lines
                    val size = if (r.title.length > 60 || largeText) 24.sp else if (r.title.length > 32) 28.sp else 32.sp
                    Text(r.title.ifBlank { "Untitled recipe" }, Modifier.onSizeChanged { titleHeight = it.height }.wholeWords().semantics { heading() }, style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.12f, color = p.heading, lineBreak = EvenLines))
                    family?.byLineOnPage?.takeIf { it.isNotEmpty() }?.let { line ->
                        Handwritten(line, Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Opens the family page", role = Role.Button) { nav.navigate(Routes.family(r.id)) }.padding(vertical = 5.dp).testTag("family-line"), 25.sp)
                    }
                    if (r.variationOf != null) InkLink("A version of ${parent?.title ?: r.variationOfTitle ?: "another recipe"}", { parent?.let { nav.navigate(Routes.detail(it.id)) } ?: scope.launch { snack.say("That recipe isn’t on this phone.") } }, icon = Glyph.Copies, color = p.soft)
                    if (r.description.isNotBlank()) Introduction(r.description.trim(), Modifier.padding(top = 8.dp))
                    val names = r.categoryIds.mapNotNull { id -> cats.firstOrNull { it.id == id }?.name }
                    if (names.isNotEmpty()) FactLine(names, Modifier.padding(top = 7.dp), weight = FontWeight.SemiBold)
                    StarRating(r.rating, { vm.setRating(it) }, Modifier.padding(top = 2.dp).offset(x = (-11).dp))
                    val known = listOf(Fact(Glyph.Timer, "Prep time", minutesLabel(r.prepMinutes), p.accent), Fact(Glyph.PotFull, "Cook time", minutesLabel(r.cookMinutes), p.heading), Fact(Glyph.Clock, "Total time", minutesLabel(r.effectiveTotal), p.accent), Fact(Glyph.ForkKnife, "Serves", r.servings?.toString(), p.heading)).filter { it.value != null }
                    if (known.isNotEmpty()) FactStrip(known, Modifier.padding(top = 4.dp))
                } }
                if (openQuestions.isNotEmpty()) item(key = "questions") { Page(12.dp) {
                    Column(Modifier.fillMaxWidth().tornPaper(p.butter, p.fiber, seed = 31).padding(16.dp).testTag("detail-questions")) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Ink(Glyph.Help, p.heading, 22.dp); Spacer(Modifier.width(8.dp)); Text("Still to check (${openQuestions.size})", fontWeight = FontWeight.Bold, color = p.heading, fontSize = 18.sp) }
                        openQuestions.forEach { q ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(false, role = Role.Checkbox, onValueChange = { c.originals.updateHelp(r.id) { l -> l.map { if (it.id == q.id) it.copy(resolved = true) else it } } }), verticalAlignment = Alignment.CenterVertically) {
                                PaperCheck(false, size = 24.dp); Spacer(Modifier.width(10.dp)); Text(q.text, style = bodyStyle.copy(fontSize = 16.sp))
                            }
                        }
                        Text("Tick a question when it has been answered.", fontSize = 14.sp, color = p.soft)
                    }
                } }
                if (story != null) item(key = "story") { Page(16.dp) { StoryCard(c, story) { nav.navigate(Routes.family(r.id)) } } }
            }
            val needed: LazyListScope.() -> Unit = {
                item(key = "ing-head") { Page(16.dp) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Servings", Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, color = p.heading)
                            Text(if (r.servings != null && factor != 1.0) "The recipe makes ${r.servings}" else "Adjust for your table", color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
                        }
                        ServingStepper((servings ?: r.servings)?.toString() ?: "–", { vm.step(-1) }, { vm.step(1) }, Modifier.padding(start = 8.dp))
                    }
                    SectionHeading("Ingredients", Modifier.padding(top = 12.dp)) { InkLink("Edit", { sheet = DetailSheet.INGREDIENTS }, Modifier.testTag("edit-ingredients"), Glyph.Pencil) }
                    if (measures != MeasureSystem.AS_WRITTEN) InkLink("Shown in ${if (measures == MeasureSystem.METRIC) "metric" else "US"} measures", { sheet = DetailSheet.MEASURES }, icon = Glyph.Scale, color = p.soft, size = 14.sp)
                    if (r.ingredients.isEmpty()) Text("No ingredients yet. Tap Edit to add some.", color = p.soft, style = bodyStyle)
                    // the vegetables lie beside the first few lines, as on the owner's page; those lines leave room for them
                    val beside = if (r.ingredients.size >= 5 && !largeText) 4 else 0
                    if (beside > 0) Box(Modifier.fillMaxWidth()) {
                        // they run off the edge of a phone; on a tablet, where the page ends in the middle of the screen, a still life that is whole takes their place
                        if (screen.screenWidthDp.dp <= PAGE) ArtPiece("vegetables", Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = 2.dp).width(118.dp))
                        else ArtPiece("grocery_bag", Modifier.align(Alignment.TopEnd).padding(top = 6.dp).width(124.dp))
                        Column(Modifier.fillMaxWidth().padding(end = 104.dp)) { r.ingredients.take(beside).forEach { ing -> key(ing.id) { IngredientRow(ing, shownIngredient(ing.text, if (ing.header) 1.0 else factor, measures), { vm.toggleIngredient(ing) }) } } }
                    } else r.ingredients.take(4).forEach { ing -> key(ing.id) { IngredientRow(ing, shownIngredient(ing.text, if (ing.header) 1.0 else factor, measures), { vm.toggleIngredient(ing) }) } }
                } }
                itemsIndexed(r.ingredients.drop(4), key = { _, i -> "ing:" + i.id }) { _, ing -> Page { IngredientRow(ing, shownIngredient(ing.text, if (ing.header) 1.0 else factor, measures), { vm.toggleIngredient(ing) }) } }
            }
            val work: LazyListScope.() -> Unit = {
                item(key = "dir-head") { Page(18.dp) {
                    SectionHeading("Directions") { InkLink("Edit", { sheet = DetailSheet.DIRECTIONS }, Modifier.testTag("edit-directions"), Glyph.Pencil) }
                    if (r.directions.isEmpty()) Text("No directions yet. Tap Edit to add some.", color = p.soft, style = bodyStyle)
                } }
                itemsIndexed(r.directions, key = { _, d -> "dir:" + d.id }) { i, d -> Page { StepRow(d, numbers.getOrElse(i) { 0 }, c.photos, measures = measures) } }
                if (r.notes.isNotBlank()) item(key = "notes") { Page(18.dp) {
                    Column(Modifier.fillMaxWidth().tornPaper(p.butter, p.fiber, seed = 17).padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Ink(Glyph.Quill, p.heading, 23.dp); Spacer(Modifier.width(8.dp)); Text("Notes", Modifier.semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = p.heading) }
                        Text(r.notes, Modifier.padding(top = 5.dp).testTag("detail-notes"), style = TextStyle(fontFamily = StoryFont, fontSize = 17.sp, lineHeight = 25.sp, color = p.ink, lineBreak = CalmLines))
                    }
                } }
                item(key = "family") { Page(18.dp) { FamilyFoot(c, r, family, onAdd = { sheet = DetailSheet.MEMORY }, onOpen = { nav.navigate(Routes.family(r.id)) }) } }
                if (original != null && !original!!.source.isEmpty) item(key = "original") { Page(18.dp) {
                    val src = original!!.source
                    SectionHeading(if (card != null) "The original card" else "The original")
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (card != null) CardThumb(c, card, Modifier.width(112.dp).padding(end = 16.dp, top = 4.dp, bottom = 6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(when (src.kind) { SourceKind.IMAGE -> "The original photo or scan is kept with this recipe."; SourceKind.PDF -> "The original PDF is kept with this recipe."; SourceKind.WEB -> "A copy of the original page is kept with this recipe."; else -> "The original text is kept with this recipe." }, style = bodyStyle.copy(fontSize = 16.sp))
                            InkLink("View the original", { nav.navigate(Routes.original(r.id)) }, Modifier.testTag("view-original"), if (card != null) Glyph.Card else Glyph.Note)
                        }
                    }
                } }
                val others = relatives.filter { it.id != r.id }
                if (others.isNotEmpty()) item(key = "versions") { Page(18.dp) {
                    SectionHeading("Other versions")
                    others.forEach { v -> InkLink(v.title.ifBlank { "Untitled recipe" }, { nav.navigate(Routes.detail(v.id)) }, icon = Glyph.Copies) }
                } }
                item(key = "end") { Page(14.dp) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        val src = r.sourceName ?: r.sourceUrl
                        Box(Modifier.weight(1f)) {
                            if (src != null) Handwritten("Source: ${src.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')}", Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = r.sourceUrl != null, onClickLabel = "Open the original page") { r.sourceUrl?.let { u -> if (!openLink(context, u)) scope.launch { snack.showSnackbar("No app could open that link.") } } }.padding(vertical = 8.dp), 20.sp, p.heading)
                        }
                        ArtPiece("rosemary", Modifier.width(84.dp))
                    }
                } }
            }
            if (spread) Row(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.width((screen.screenWidthDp * 0.4f).dp.coerceIn(340.dp, 480.dp)).fillMaxHeight().testTag("ingredient-page"), leftState, contentPadding = PaddingValues(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    item(key = "top") { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.systemBars.union(WindowInsets.displayCutout))); Spacer(Modifier.height(54.dp)) }
                    needed()
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight().spine(p.dark).testTag("ingredient-list"), listState, contentPadding = PaddingValues(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) { dish(); work() }
            } else LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("ingredient-list"), listState, contentPadding = PaddingValues(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) { dish(); needed(); work() }   // one continuous page, exactly as long as this recipe needs
            PinnedBar {
                Row(Modifier.widthIn(max = PAGE).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    ActionCard("cook", if (session != null) "Keep cooking" else "Cook Mode", "dutch_oven", p.sage, Modifier.weight(1f).fillMaxHeight(), seed = 3, note = session?.let { "Step ${it.stepIndex + 1}" }, hint = "Step by step cooking",
                        onClick = { if (r.directions.none { !it.header }) scope.launch { snack.showSnackbar("Add directions first, then Cook Mode can guide you.") } else nav.navigate(Routes.cook(r.id, servings ?: r.servings.takeIf { session == null })) })
                    ActionCard("grocery", "Add to Grocery List", "grocery_bag", p.apricot, Modifier.weight(1.07f).fillMaxHeight(), seed = 9, hint = "Adds ingredients to the grocery list",
                        onClick = { if (r.ingredients.none { !it.header }) scope.launch { snack.showSnackbar("This recipe has no ingredients yet.") } else sheet = DetailSheet.GROCERY })
                }
            }
        }
        // the controls stay put; once the photo has scrolled away they stand on their own strip of paper with the recipe's name
        val movedLeft by remember { derivedStateOf { leftState.moved() > 0 } }
        val strip by androidx.compose.animation.core.animateFloatAsState(if (past || (spread && movedLeft)) 1f else 0f, androidx.compose.animation.core.tween(120), label = "strip")
        val name by androidx.compose.animation.core.animateFloatAsState(if (untitled) 1f else 0f, androidx.compose.animation.core.tween(180), label = "name")
        Box(Modifier.fillMaxWidth().onSizeChanged { bar = it.height }) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = strip }.shadow(4.dp).paper(p.card))
            Row(Modifier.widthIn(max = if (spread) Dp.Infinity else PAGE).fillMaxWidth().align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtButton("back", "Back", round = true, icon = Glyph.Back, hint = "Returns to the Recipe Collection", onClick = { nav.goBackOr(Routes.collection()) })
                RecipeName(r.title, 17.sp, 21.sp, 1, Modifier.weight(1f).padding(horizontal = 12.dp).graphicsLayer { alpha = name }.clearAndSetSemantics { })
                SealButton(Glyph.More, "More options", { sheet = DetailSheet.MENU }, Modifier.testTag("detail-more"))
                Spacer(Modifier.width(9.dp))
                ArtButton("favorite", "Favorite", round = true, icon = if (r.favorite) Glyph.HeartFull else Glyph.Heart, tint = p.accent, hint = "Toggles favorite", iconModifier = Modifier.testTag("heart-glyph:${if (r.favorite) "on" else "off"}"), onClick = { SecondTap.moved(); vm.toggleFavorite() })
            }
        }
    }

    // ---- sheets & dialogs ----
    val close = { sheet = null }
    when (sheet) {
        DetailSheet.INGREDIENTS -> RowsEditorSheet("Ingredients", r.ingredientRows(), "e.g. 1 1/2 cups flour", false, true,
            note = if (factor != 1.0) "You are editing the original amounts (for ${r.servings} servings)." else null, onSave = { vm.saveIngredients(it); close() }, onDismiss = close)
        DetailSheet.DIRECTIONS -> RowsEditorSheet("Directions", r.directionRows(), "Describe this step", true, true, onSave = { vm.saveDirections(it); close() }, onDismiss = close)
        DetailSheet.PHOTO -> PaperSheet("Recipe photo", close) {
            SheetAction(Glyph.Picture, "Choose from gallery", { close(); pickers.gallery() })
            SheetAction(Glyph.Camera, "Take a photo", { close(); pickers.camera() })
            if (r.photo != null) SheetAction(Glyph.Trash, "Remove photo", { val was = r.photo; close(); vm.setPhoto(null); lasting.launch { snack.undoable("Photo removed") { c.repo.editRecipe(r.id) { it.copy(photo = was) } } } })
        }
        DetailSheet.MENU -> PaperSheet(r.title.ifBlank { "Recipe" }, close) {
            // what is done most often lies side by side at the top; with very large letters it joins the list
            SheetTiles(listOf(
                SheetTile(Glyph.Pencil, "Edit details", note = "Title, times, servings, categories and notes") { close(); nav.navigate(Routes.review(r.id)) },
                SheetTile(Glyph.Calendar, "Plan for a day", "detail-plan") { sheet = DetailSheet.PLAN },
                SheetTile(Glyph.Gift, "Send to family", "detail-send", "The whole recipe, ready to open in Touch Recipe") { close(); nav.navigate(Routes.send(r.id)) },
                SheetTile(Glyph.Print, "Print or PDF", "detail-print", "On letter paper, A4 or a recipe card") { close(); nav.navigate(Routes.pages(Paper.RECIPE, r.id, servings)) },
            ))
            SheetAction(Glyph.People, if (family == null) "Add the family story" else "Family story", { close(); nav.navigate(Routes.family(r.id)) }, Modifier.testTag("detail-family"), note = "Who it came from, old photos, memories")
            SheetAction(Glyph.Book, "Put it in a cookbook", { sheet = DetailSheet.BOOK }, Modifier.testTag("detail-book"))
            SheetAction(Glyph.Share, "Share as text", { close(); shareText(context, r.title, RecipeText.format(r, servings)) })
            SheetAction(Glyph.Copies, "Make my own version", { close(); scope.launch { val v = c.repo.saveRecipe(r.asVariation(c.clock())); withContext(Dispatchers.Main.immediate) { nav.navigate(Routes.review(v.id)) } } }, Modifier.testTag("detail-variation"), note = "Change a copy; this one stays as it is")
            SheetAction(Glyph.Scale, "Measures: ${measures.label.lowercase().replace("us", "US")}", { sheet = DetailSheet.MEASURES }, note = "Show grams and milliliters, or cups")
            SheetAction(Glyph.Eye, "Repair with Recipe Rescue", { close(); openRescue() }, Modifier.testTag("detail-rescue"), note = "Compare with the original, line by line")
            if (versions.isNotEmpty()) SheetAction(Glyph.History, "Earlier versions (${versions.size})", { close(); nav.navigate(Routes.versions(r.id)) }, Modifier.testTag("detail-versions"), note = "Every change is kept and can be undone")
            SheetAction(Glyph.Trash, "Delete recipe", { sheet = DetailSheet.DELETE }, danger = true)
        }
        DetailSheet.MEASURES -> PaperSheet("Measures", close, subtitle = "This changes how amounts are shown on this phone, never the recipe itself. Spoons stay spoons, and a few dry goods such as flour and sugar are shown by weight.") {
            MeasureSystem.entries.forEach { m -> Chip(m.label, measures == m, { c.prefs.setMeasures(m); close() }, Modifier.fillMaxWidth().testTag("measure:${m.name}")) }
        }
        DetailSheet.DELETE -> ConfirmDialog("Delete this recipe?", "“${r.title}” moves to Recently deleted, with its story, photos and original. You can bring it back whenever you like.", "Delete", destructive = true, onDismiss = close, onConfirm = {
            close()
            lasting.launch {
                val removed = c.repo.deleteRecipe(r.id)
                withContext(Dispatchers.Main.immediate) { nav.goBackOr(Routes.collection()) }
                if (removed != null) snack.undoable("Deleted “${removed.title}”") { c.repo.restoreRecipe(removed) }
            }
        })
        DetailSheet.GROCERY -> GroceryAddSheet(r, servings, c, onDismiss = close, onOpenList = { close(); openShopping(context) })
        DetailSheet.BOOK -> PutInBookSheet(c, r, close) { nav.navigate(Routes.cookbook(it)) }
        DetailSheet.PLAN -> DayPickerSheet("Add “${r.title}” to which day?", onDismiss = close, onPick = { date, slot ->
            close()
            scope.launch { c.repo.addMeal(date, r, c.prefs.planServings.value.takeIf { it > 0 } ?: servings ?: r.servings, slot); snack.showSnackbar("Planned for ${Planner.dayLabel(date)} ${slot.label.lowercase()}, ${Planner.dateLabel(date)}.") }
        })
        DetailSheet.MEMORY -> MemorySheet(c, null, close) { m -> c.repo.editRecipe(r.id) { it.withMemory(m) }; close(); lasting.launch { snack.say("Memory kept with this recipe.") } }
        null -> {}
    }
}

private enum class DetailSheet { INGREDIENTS, DIRECTIONS, PHOTO, MENU, MEASURES, DELETE, GROCERY, PLAN, MEMORY, BOOK }

/** A comfortable reading width on tablets and unfolded phones. */
internal val PAGE = 640.dp

@Composable
private fun Page(top: androidx.compose.ui.unit.Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.widthIn(max = PAGE).fillMaxWidth().padding(horizontal = 18.dp).padding(top = top), content = content)

/** Where the two pages of an open cookbook meet: each of them bends away into a soft shadow. */
private fun Modifier.spine(dark: Boolean) = drawWithContent {
    drawContent(); val shade = Color(0xFF3A2A14).copy(alpha = if (dark) 0.5f else 0.16f); val w = 22.dp.toPx()
    drawRect(Brush.horizontalGradient(listOf(shade, Color.Transparent), 0f, w), size = Size(w, size.height)); drawRect(Brush.horizontalGradient(listOf(Color.Transparent, shade), -w, 0f), Offset(-w, 0f), Size(w, size.height))
}

/** The dish, edge to edge, torn along the bottom like a picture from a magazine; it drifts a little as the page moves. */
@Composable
private fun Hero(c: AppContainer, r: Recipe, list: androidx.compose.foundation.lazy.LazyListState, tallest: Dp, onClick: () -> Unit) {
    val p = paperNow; val still = com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val h = (maxWidth * 0.82f).coerceAtMost(tallest).coerceAtLeast(230.dp)
        Box(Modifier.fillMaxWidth().height(h).tornBottom(p.page, p.fiber, seed = r.title.length + 3).clip(androidx.compose.ui.graphics.RectangleShape).clickable(onClickLabel = "Shows, replaces or removes the photo", role = Role.Button, onClick = onClick).testTag("detail-photo")) {
            PhotoImage(c.photos, r.photo, Modifier.fillMaxSize().graphicsLayer { if (!still && list.firstVisibleItemIndex == 0) translationY = list.firstVisibleItemScrollOffset * 0.35f }, r.title, maxEdge = 1600, description = "Photo of ${r.title}")
            Box(Modifier.fillMaxWidth().height(76.dp).graphicsLayer { if (list.firstVisibleItemIndex == 0) translationY = list.firstVisibleItemScrollOffset.toFloat() }.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf((if (p.dark) Color.Black else Color(0xFFFFF8EC)).copy(alpha = 0.62f), Color.Transparent))))
        }
    }
}

/** What is said about the dish. Websites like to tell a long story first: then its beginning is enough, so the recipe itself stays in sight. */
@Composable
private fun Introduction(text: String, modifier: Modifier) {
    val style = TextStyle(fontFamily = StoryFont, fontSize = 17.sp, lineHeight = 25.sp, color = paperNow.ink, lineBreak = CalmLines); val measurer = rememberTextMeasurer(2); val density = LocalDensity.current; var whole by rememberSaveable(text) { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val long = remember(text, constraints.maxWidth, density) { measurer.measure(text, style, maxLines = 8, constraints = Constraints(maxWidth = constraints.maxWidth)).lineCount > 7 }
        Column {
            if (long && !whole) Excerpt(text, 5, style, Modifier.testTag("introduction")) else Text(text, Modifier.testTag("introduction"), style = style)
            if (long && !whole) InkLink("Read more", { whole = true }, Modifier.offset(x = (-6).dp).testTag("introduction-more"))
        }
    }
}

/** The first lines of the story and a family photo, on their own piece of paper. */
@Composable
private fun StoryCard(c: AppContainer, f: FamilyStory, onOpen: () -> Unit) {
    val p = paperNow
    Row(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = 41).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Opens the family page", role = Role.Button, onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp).testTag("story-card"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("The story behind it", fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp, color = p.heading)
            if (f.story.isNotBlank()) Excerpt(f.story.trim(), 5, TextStyle(fontFamily = StoryFont, fontSize = 16.sp, lineHeight = 23.sp, color = p.ink, lineBreak = CalmLines), Modifier.padding(top = 5.dp))
            val facts = listOf(f.occasion, f.place).filter { it.isNotBlank() }
            if (facts.isNotEmpty()) FactLine(facts, Modifier.padding(top = 5.dp), p.accent, 21.sp, rows = 2, hand = true)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (f.story.length > 180) "Read the story" else "Open", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp); Ink(Glyph.Chevron, p.accent, 17.dp) }
        }
        if (f.photos.isNotEmpty()) PhotoPrint(c.photos, f.photos[0].file, Modifier.padding(start = 14.dp).width(if (largeText) 92.dp else 122.dp), 2.6f, ratio = 0.95f, description = f.photos[0].caption.ifBlank { "Family photo" })
    }
}

/** What the family remembers about this dish, or, for an ordinary recipe, one quiet line saying that it can be kept here. */
@Composable
private fun FamilyFoot(c: AppContainer, r: Recipe, f: FamilyStory?, onAdd: () -> Unit, onOpen: () -> Unit) {
    val p = paperNow; val memories = f?.memories.orEmpty()
    if (memories.isEmpty()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Add a memory", role = Role.Button, onClick = onAdd).padding(vertical = 8.dp).testTag("add-memory"), verticalAlignment = Alignment.CenterVertically) {
            Ink(Glyph.HeartFull, p.accent, 24.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Made this one?", fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.heading)
                Text("Keep a photo or a few words about the day.", color = p.soft, fontSize = 15.sp, lineHeight = 20.sp)
            }
            Ink(Glyph.Plus, p.accent, 24.dp)
        }
        return
    }
    SectionHeading("Memories") { InkLink("Add", onAdd, Modifier.testTag("add-memory"), Glyph.Plus) }
    memories.sortedByDescending { it.date }.take(2).forEach { MemoryRow(c, it) }
    if (memories.size > 2) InkLink("See all ${memories.size} memories", onOpen, icon = Glyph.Book)
}

/** A second recipe that starts as this one. Lines get their own ids, so ticking one never touches the other. */
fun Recipe.asVariation(now: Long) = copy(
    id = newId(), title = "${title.trim()} (my version)", variationOf = variationOf ?: id, variationOfTitle = if (variationOf == null) title else variationOfTitle, favorite = false, rating = 0, createdAt = now, updatedAt = now,
    ingredients = ingredients.map { it.copy(id = newId(), checked = false) }, directions = directions.map { it.copy(id = newId()) }, family = family?.copy(memories = emptyList())?.takeIf { !it.isEmpty },
)
fun Recipe.withMemory(m: Memory) = copy(family = (family ?: FamilyStory()).let { f -> f.copy(memories = f.memories.filter { it.id != m.id } + m) })

object RecipeText {
    fun format(r: Recipe, servings: Int?): String {
        val f = Quantities.factor(r.servings, servings)
        return buildString {
            appendLine(r.title); r.family?.byLine()?.takeIf { it.isNotEmpty() }?.let { appendLine(it) }; if (r.description.isNotBlank()) appendLine(r.description)
            val meta = metaLine(r); if (meta.isNotEmpty()) appendLine(meta)
            appendLine(); appendLine("Ingredients")
            r.ingredients.forEach { appendLine(if (it.header) "\n${it.text}:" else "• " + Quantities.tidyAmounts(Quantities.scale(it.text, f))) }
            appendLine(); appendLine("Directions")
            var n = 0; r.directions.forEach { if (it.header) appendLine("\n${it.text}:") else appendLine("${++n}. ${it.text}") }
            if (r.notes.isNotBlank()) { appendLine(); appendLine("Notes: ${r.notes}") }
            r.family?.story?.takeIf { it.isNotBlank() }?.let { appendLine(); appendLine("The story behind it"); appendLine(it.trim()) }
            r.sourceUrl?.let { appendLine(); appendLine("Source: $it") }
        }.trim()
    }
}

@Composable
fun GroceryAddSheet(r: Recipe, servings: Int?, c: AppContainer, onDismiss: () -> Unit, onOpenList: () -> Unit) {
    val checked = r.ingredients.filter { it.checked && !it.header }
    var onlyChecked by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    PaperSheet("Add to Grocery List", onDismiss) {
            (servings ?: r.servings)?.let { Text("Amounts for $it ${if (it == 1) "serving" else "servings"}", style = MaterialTheme.typography.bodyMedium) }
            Chip("All ${r.ingredients.count { !it.header }} ingredients", !onlyChecked, { onlyChecked = false }, Modifier.fillMaxWidth())
            Chip("Only the ${checked.size} I ticked", onlyChecked, { if (checked.isNotEmpty()) onlyChecked = true }, Modifier.fillMaxWidth())
            if (checked.isEmpty()) Text("Tick ingredients in the recipe first to add just those.", style = MaterialTheme.typography.bodySmall)
            result?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("grocery-result"), style = MaterialTheme.typography.titleSmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Add", {
                    result = try {
                        val added = RecipeShopping.add(c.shoppingList(), r, servings ?: r.servings, if (onlyChecked) checked else null)
                        fun items(n: Int) = "$n ${if (n == 1) "ingredient" else "ingredients"}"
                        listOfNotNull(
                            if (added.added > 0) "Added ${items(added.added)} to your list." else "Everything is already on the list.",
                            if (added.alreadyBought > 0) "${items(added.alreadyBought)} already in the cart." else null,
                        ).joinToString(" ")
                    } catch (e: Exception) { "Couldn’t save to the list. Nothing was changed." }
                }, Modifier.weight(1f), icon = Glyph.Plus)
                BigButton("Open list", onOpenList, Modifier.weight(1f), primary = false)
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayPickerSheet(title: String, onDismiss: () -> Unit, onPick: (LocalDate, MealSlot) -> Unit) {
    val today = LocalDate.now()
    var slot by remember { mutableStateOf(MealSlot.DINNER) }
    PaperSheet(title, onDismiss) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MealSlot.entries.forEach { s -> Chip(s.label, slot == s, { slot = s }, Modifier.testTag("day-slot:${s.name}")) } }
            Spacer(Modifier.height(8.dp))
            (0..13).forEach { i ->
                val d = today.plusDays(i.toLong())
                Text("${if (i == 0) "Today" else Planner.dayLabel(d)}, ${Planner.dateLabel(d)}", Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onPick(d, slot) }.padding(vertical = 14.dp).testTag("plan-day:$i"), style = MaterialTheme.typography.titleMedium)
                HorizontalDivider()
            }
    }
}
