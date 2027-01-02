package com.mundymorning.touchrecipe.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.book.BookMaker
import com.mundymorning.touchrecipe.core.model.Cookbook
import com.mundymorning.touchrecipe.core.model.CookbookChapter
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.data.BackupManager
import com.mundymorning.touchrecipe.print.Leaf
import com.mundymorning.touchrecipe.print.Sheet
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The front of a book, set from its own words and picture. */
@Composable
private fun rememberFront(c: AppContainer, book: Cookbook): Leaf? {
    val context = LocalContext.current
    return produceState<Leaf?>(null, book.title, book.subtitle, book.cover) { value = withContext(Dispatchers.Default) { runCatching { setter(context, c, Sheet.LETTER).front(book) }.getOrNull() } }.value
}
private fun about(b: Cookbook, by: Map<String, Recipe>): String { val n = b.recipeIds.count { it in by }; val ch = b.chapters.count { it.title.isNotBlank() }; return count(n, "recipe") + if (ch > 1) ", $ch chapters" else "" }
private fun Recipe.named() = title.trim().ifEmpty { "Untitled recipe" }

/** The shelf of cookbooks. While it is empty it shows what a book of one's own recipes would look like. */
@Composable
fun CookbooksScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val once = rememberOnce()
    val books by remember { c.repo.cookbooks() }.collectAsState(null); val recipes by remember { c.repo.recipes() }.collectAsState(null)
    var starting by remember { mutableStateOf(false) }; var choosing by remember { mutableStateOf(false) }; var chosen by remember { mutableStateOf(setOf<String>()) }
    fun begin(picked: List<Recipe>, title: String) = once { val b = c.repo.saveCookbook(BookMaker.draft(picked, title)); withContext(Dispatchers.Main.immediate) { starting = false; choosing = false; chosen = emptySet(); nav.navigate(Routes.cookbook(b.id)) } }
    val all = recipes.orEmpty()
    BackHandler(choosing) { choosing = false }
    if (choosing) { ChooseRecipes(c, all, chosen, { chosen = it }, { choosing = false }, "Choose recipes", "They stay in your collection as well.", "Make the book") { begin(all.filter { it.id in chosen }, BookMaker.titleFor(BookMaker.From.ALL, c.prefs.senderName)) }; return }
    val place = rememberLazyListState()
    PlainPage("Family cookbooks", { nav.goBackOr(Routes.PRINT) }, corner = "lemon_corner", cornerWidth = 104.dp, scrolled = place::moved, bottomBar = if (books.isNullOrEmpty()) null else ({
        Box(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) { PaintedButton("Start another cookbook", { starting = true }, Modifier.fillMaxWidth().testTag("book-start"), icon = Glyph.Plus) }
    })) {
        val shelf = books ?: return@PlainPage; val library = recipes ?: return@PlainPage; val by = remember(library) { library.associateBy { it.id } }
        if (library.isEmpty() && shelf.isEmpty()) { EmptyPage("A cookbook of your own", "Save a few recipes first. Then they can become a book, with a cover, chapters and a dedication.", Modifier.align(Alignment.Center), action = "Bring in a recipe", icon = Glyph.Plus) { nav.navigate(Routes.IMPORT) }; return@PlainPage }
        if (shelf.isEmpty()) {
            val sample = remember(library) { BookMaker.draft(library, BookMaker.titleFor(BookMaker.From.ALL, c.prefs.senderName)) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp).testTag("book-empty"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rememberFront(c, sample)?.let { PagePicture(it, "The cover of a cookbook called ${sample.title}", Modifier.padding(top = 10.dp, bottom = 12.dp).fillMaxWidth(0.6f).widthIn(max = 280.dp).rotate(-1.6f)) }
                Text("You already have a cookbook", Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, color = p.heading, textAlign = TextAlign.Center)
                Text("${count(library.size, "recipe")}, a cover, chapters and a dedication. Print it at home, save it as a PDF, or send the whole book to the family.", color = p.soft, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
                PaintedButton("Start a cookbook", { starting = true }, Modifier.padding(top = 6.dp, bottom = 24.dp).testTag("book-start"), icon = Glyph.Book)
            }
        } else LazyColumn(Modifier.fillMaxSize().testTag("book-shelf"), place, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(shelf, key = { it.id }) { b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Opens this cookbook", role = Role.Button) { nav.navigate(Routes.cookbook(b.id)) }.padding(6.dp).testTag("book:${b.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(104.dp).aspectRatio(612f / 792f)) { rememberFront(c, b)?.let { PagePicture(it, "Its cover", Modifier.fillMaxWidth()) } }
                    Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(b.title.ifBlank { "Our Family Cookbook" }, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 26.sp, color = p.heading)
                        if (b.subtitle.isNotBlank()) Handwritten(b.subtitle, size = 20.sp, maxLines = 2)
                        Text(about(b, by), color = p.soft, fontSize = 15.sp)
                    }
                }
            }
        }
    }
    if (starting) PaperSheet("What goes in it?", { starting = false }, "This makes a first draft with a cover and chapters. You can change everything.") {
        BookMaker.From.entries.forEach { f ->
            val picked = remember(all, f) { BookMaker.pick(f, all) }
            if (picked.isNotEmpty() && (f == BookMaker.From.ALL || picked.size < all.size)) SheetAction(when (f) { BookMaker.From.FAMILY -> Glyph.People; BookMaker.From.HEARTS -> Glyph.Heart; BookMaker.From.ALL -> Glyph.Book }, f.label, { begin(picked, BookMaker.titleFor(f, c.prefs.senderName)) }, Modifier.testTag("book-from:${f.name}"),
                count(picked.size, "recipe") + when (f) { BookMaker.From.FAMILY -> " with a name or a story"; BookMaker.From.HEARTS -> " with a heart or five stars"; BookMaker.From.ALL -> "" })
        }
        SheetAction(Glyph.Check, "I’ll choose them", { starting = false; choosing = true }, Modifier.testTag("book-choose"))
    }
}

/** Saves what is written in the order it was written, also when the page is left in the middle of it. On a full phone it says so, and waits until there is room again. */
private class BookPen(c: AppContainer, id: String, scope: CoroutineScope) {
    private val todo = Channel<(Cookbook) -> Cookbook>(Channel.UNLIMITED)
    init { scope.launch { for (change in todo) { var told = false; while (!kept(c, id, change)) { if (!told) { told = true; c.notKept.tryEmit(Unit) }; delay(2000) } } } }
    private suspend fun kept(c: AppContainer, id: String, change: (Cookbook) -> Cookbook): Boolean = try { c.repo.editCookbook(id, change); true } catch (e: Exception) { if (!BackupManager.notWritten(e)) throw e; false }
    fun write(change: (Cookbook) -> Cookbook) { todo.trySend(change) }
    fun done() { todo.close() }
}
private class Found(val book: Cookbook?)
private sealed interface BookSheet { data class Chapter(val id: String) : BookSheet; data class InBook(val chapter: String, val recipe: String) : BookSheet; data class Order(val chapter: String?) : BookSheet; data object Picture : BookSheet; data object Remove : BookSheet }

/** One cookbook: its cover, its dedication, its chapters. Everything is saved as it is changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CookbookScreen(c: AppContainer, nav: NavController, id: String) {
    val p = paperNow; val snack = LocalSnack.current; val lasting = rememberLastingScope()
    val found by remember(id) { c.repo.cookbook(id).map { Found(it) } }.collectAsState(null); val recipes by remember { c.repo.recipes() }.collectAsState(null)
    val pen = remember(id) { BookPen(c, id, lasting) }; DisposableEffect(pen) { onDispose { pen.done() } }
    var sheet by remember { mutableStateOf<BookSheet?>(null) }
    /** Recipes are being chosen for this chapter; "" lets each find its own. */
    var adding by remember { mutableStateOf<String?>(null) }; var chosen by remember { mutableStateOf(setOf<String>()) }
    val pickers = rememberPhotoPickers({ uri: Uri -> lasting.launch { val n = withContext(Dispatchers.IO) { c.photos.saveFromUri(uri) }; if (n != null) pen.write { it.copy(cover = n) } else snack.say("That photo couldn’t be opened.") } }, { lasting.launch { snack.say(it) } })
    val library = recipes; val state = found
    if (library == null || state == null) { PlainPage("Cookbook", { nav.goBackOr(Routes.COOKBOOKS) }) { }; return }
    val book = state.book ?: run { PlainPage("Cookbook", { nav.goBackOr(Routes.COOKBOOKS) }) { EmptyPage("This cookbook isn’t here any more", "Your recipes are still in your collection.", Modifier.align(Alignment.Center)) }; return }
    val by = remember(library) { library.associateBy { it.id } }

    BackHandler(adding != null) { adding = null }
    adding?.let { to ->
        ChooseRecipes(c, library.filter { it.id !in book.recipeIds }, chosen, { chosen = it }, { adding = null }, "Add recipes", "These are not in the book yet.", "Add") {
            val picked = library.filter { it.id in chosen }.sortedBy { it.title.lowercase() }; chosen = emptySet(); adding = null
            pen.write { b -> if (to.isEmpty()) BookMaker.add(b, picked, by) else b.copy(chapters = b.chapters.map { ch -> if (ch.id == to) ch.copy(recipeIds = (ch.recipeIds + picked.map { it.id }).distinct()) else ch }) }
        }
        return
    }

    var title by remember(id) { mutableStateOf(book.title) }; var subtitle by remember(id) { mutableStateOf(book.subtitle) }; var words by remember(id) { mutableStateOf(book.dedication) }
    val place = rememberLazyListState()
    PlainPage(book.title.ifBlank { "Our Family Cookbook" }, { nav.goBackOr(Routes.COOKBOOKS) }, corner = "lemon_corner", cornerWidth = 104.dp, scrolled = place::moved, bottomBar = {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SealButton(Glyph.Gift, "Send the book to the family", { nav.navigate(Routes.sendBook(id)) }, Modifier.testTag("book-send"), size = 52.dp, enabled = book.recipeIds.any { it in by })
            PaintedButton("Look at the pages", { nav.navigate(Routes.pages(Paper.BOOK, id)) }, Modifier.weight(1f).testTag("book-pages"), icon = Glyph.Book)
        }
    }) {
        LazyColumn(Modifier.fillMaxSize().testTag("book-page"), place, contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(if (largeText) 96.dp else 124.dp).padding(vertical = 6.dp).aspectRatio(612f / 792f)) { rememberFront(c, book)?.let { PagePicture(it, "The cover", Modifier.fillMaxWidth()) { nav.navigate(Routes.pages(Paper.BOOK, id)) } } }
                        Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(about(book, by), color = p.soft, fontSize = 16.sp, lineHeight = 21.sp)
                            InkLink("Change the picture", { sheet = BookSheet.Picture }, Modifier.testTag("book-picture"), Glyph.Picture)
                            InkLink("Add recipes", { adding = "" }, Modifier.testTag("book-add"), Glyph.Plus)
                        }
                    }
                    PaperField(title, { v -> title = v.take(80); pen.write { it.copy(title = title) } }, "Title", example = "Our Family Cookbook", fieldTag = "book-title")
                    PaperField(subtitle, { v -> subtitle = v.take(120); pen.write { it.copy(subtitle = subtitle) } }, "Under the title (if you like)", example = "Three generations around one table", fieldTag = "book-subtitle")
                    PaperField(words, { v -> words = v.take(1200); pen.write { it.copy(dedication = words) } }, "Dedication (if you like)", example = "For everyone who ever stood in this kitchen and asked, “Is it ready yet?”", lines = 3, story = true, fieldTag = "book-dedication")
                }
            }
            book.chapters.forEachIndexed { n, ch ->
                item(key = "chapter:${ch.id}") {
                    SectionHeading(ch.title.ifBlank { if (book.chapters.size == 1) "Recipes" else "A chapter without a name" }, Modifier.padding(top = 22.dp), size = 21.sp) {
                        SealButton(Glyph.More, "Change the chapter ${ch.title.ifBlank { "${n + 1}" }}", { sheet = BookSheet.Chapter(ch.id) }, Modifier.testTag("book-chapter:$n"), size = 44.dp)
                    }
                    if (ch.intro.isNotBlank()) Text(ch.intro, Modifier.padding(bottom = 6.dp), color = p.soft, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 3)
                    if (ch.recipeIds.none { it in by }) Text("Nothing in this chapter yet.", Modifier.padding(vertical = 8.dp), color = p.soft, fontSize = 16.sp)
                }
                items(ch.recipeIds.distinct().mapNotNull(by::get), key = { "${ch.id}:${it.id}" }) { r ->
                    Row(Modifier.fillMaxWidth().ruled(p.line).heightIn(min = 62.dp).clickable(onClickLabel = "Moves it or takes it out", role = Role.Button) { sheet = BookSheet.InBook(ch.id, r.id) }.padding(vertical = 6.dp).testTag("book-row:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                        DishPicture(c, r, Modifier.size(50.dp).clip(RoundedCornerShape(9.dp)), 220)
                        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                            Text(r.named(), Modifier.wholeWords(), color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 21.sp)
                            r.family?.fromLine()?.let { Handwritten(it, Modifier.wholeWords(line = true, least = 0.6f), size = 19.sp, maxLines = 1) }
                        }
                        Ink(Glyph.MoreVertical, p.soft, 20.dp)
                    }
                }
            }
            item {
                Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        InkLink("Add a chapter", { val fresh = CookbookChapter(); pen.write { it.copy(chapters = it.chapters + fresh) }; sheet = BookSheet.Chapter(fresh.id) }, Modifier.testTag("book-new-chapter"), Glyph.Plus)
                        if (book.chapters.size > 1) InkLink("Order of the chapters", { sheet = BookSheet.Order(null) }, Modifier.testTag("book-order"), Glyph.Rows)
                    }
                    SwitchRow(Glyph.Card, "Show the original cards", book.cards, { on -> pen.write { it.copy(cards = on) } }, Modifier.testTag("book-cards"), "After a family recipe, the card it was photographed from")
                    InkLink("Remove this cookbook", { sheet = BookSheet.Remove }, Modifier.testTag("book-remove"), Glyph.Trash, p.error)
                }
            }
        }
    }

    val shut = { sheet = null }
    when (val s = sheet) {
        null -> Unit
        is BookSheet.Chapter -> book.chapters.firstOrNull { it.id == s.id }?.let { ch ->
            var name by remember(ch.id) { mutableStateOf(ch.title) }; var intro by remember(ch.id) { mutableStateOf(ch.intro) }
            fun change(f: (CookbookChapter) -> CookbookChapter) = pen.write { b -> b.copy(chapters = b.chapters.map { if (it.id == ch.id) f(it) else it }) }
            PaperSheet("This chapter", shut) {
                PaperField(name, { v -> name = v.take(60); change { it.copy(title = name) } }, "Its name", example = "Sunday dinners", fieldTag = "chapter-title")
                PaperField(intro, { v -> intro = v.take(600); change { it.copy(intro = intro) } }, "A few words to open it (if you like)", example = "Every winter began with one of these on the back of the stove.", lines = 2, story = true, fieldTag = "chapter-intro")
                SheetAction(Glyph.Plus, "Add recipes here", { shut(); adding = ch.id }, Modifier.testTag("chapter-add"))
                if (ch.recipeIds.size > 1) SheetAction(Glyph.Rows, "Order of the recipes", { sheet = BookSheet.Order(ch.id) }, Modifier.testTag("chapter-order"))
                if (book.chapters.size > 1) SheetAction(Glyph.Trash, "Remove this chapter", { shut(); val before = book; pen.write { b -> b.copy(chapters = b.chapters.filter { it.id != ch.id }) }; lasting.launch { snack.undoable("Removed the chapter. Its recipes are still in your collection.") { c.repo.saveCookbook(before) } } }, Modifier.testTag("chapter-remove"), danger = true)
                PaintedButton("Done", shut, Modifier.fillMaxWidth().testTag("chapter-done"))
            }
        }
        is BookSheet.InBook -> by[s.recipe]?.let { r ->
            PaperSheet(r.named(), shut) {
                SheetAction(Glyph.Book, "Open the recipe", { shut(); nav.navigate(Routes.detail(r.id)) })
                if ((book.chapters.firstOrNull { it.id == s.chapter }?.recipeIds?.size ?: 0) > 1) SheetAction(Glyph.Rows, "Change its place", { sheet = BookSheet.Order(s.chapter) }, Modifier.testTag("inbook-order"))
                book.chapters.filter { it.id != s.chapter }.forEach { ch -> SheetAction(Glyph.Forward, "Move to “${ch.title.ifBlank { "the chapter without a name" }}”", { shut(); pen.write { BookMaker.intoChapter(it, r.id, ch.id) } }, Modifier.testTag("inbook-to:${ch.title}")) }
                SheetAction(Glyph.Minus, "Take it out of the book", { shut(); val before = book; pen.write { BookMaker.without(it, r.id) }; lasting.launch { snack.undoable("Taken out. It is still in your collection.") { c.repo.saveCookbook(before) } } }, Modifier.testTag("inbook-out"), danger = true)
            }
        }
        is BookSheet.Order -> {
            val ch = s.chapter?.let { id -> book.chapters.firstOrNull { it.id == id } }
            if (ch != null) OrderSheet("Order of the recipes", ch.recipeIds.distinct().mapNotNull(by::get).map { it.id to it.named() }, shut, sort = { pen.write { b -> b.copy(chapters = b.chapters.map { x -> if (x.id == ch.id) x.copy(recipeIds = x.recipeIds.sortedBy { by[it]?.title?.lowercase().orEmpty() }) else x }) } }) { ids ->
                // recipes that are deleted for now keep their place at the end, so they come back with the recipe
                pen.write { b -> b.copy(chapters = b.chapters.map { x -> if (x.id == ch.id) x.copy(recipeIds = ids + x.recipeIds.filter { it !in ids }) else x }) }
            } else OrderSheet("Order of the chapters", book.chapters.map { it.id to it.title.ifBlank { "A chapter without a name" } }, shut) { ids -> pen.write { b -> b.copy(chapters = b.chapters.sortedBy { ids.indexOf(it.id) }) } }
        }
        BookSheet.Picture -> PaperSheet("The picture on the cover", shut) {
            val own = remember(book, library) { book.recipeIds.mapNotNull(by::get).flatMap { r -> listOfNotNull(r.photo) + r.family?.photos.orEmpty().map { it.file } }.filter(c.photos::exists).distinct().take(24) }
            if (own.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                own.forEachIndexed { i, f -> PhotoImage(c.photos, f, Modifier.size(76.dp).clip(RoundedCornerShape(9.dp)).clickable(onClickLabel = "Puts it on the cover", role = Role.Button) { shut(); pen.write { it.copy(cover = f) } }.testTag("cover-pick:$i"), "", 260, "Picture ${i + 1}") }
            }
            SheetAction(Glyph.Picture, "Another photo from your gallery", { shut(); pickers.gallery() })
            SheetAction(Glyph.Camera, "Take a photo", { shut(); pickers.camera() })
            if (book.cover != null) SheetAction(Glyph.Leaf, "No photo, just the painted vegetables", { shut(); pen.write { it.copy(cover = null) } }, Modifier.testTag("cover-none"))
        }
        BookSheet.Remove -> ConfirmDialog("Remove this cookbook?", "The cover, the dedication and the chapters go. All your recipes stay in your collection.", "Remove", {
            shut(); lasting.launch { val was = c.repo.deleteCookbook(id); withContext(Dispatchers.Main.immediate) { nav.goBackOr(Routes.COOKBOOKS) }; if (was != null) snack.undoable("Removed “${was.title.ifBlank { "the cookbook" }}”") { c.repo.saveCookbook(was) } }
        }, shut, destructive = true)
    }
}

/** Things in an order, each with an arrow up and an arrow down. */
@Composable
fun OrderSheet(title: String, things: List<Pair<String, String>>, onDismiss: () -> Unit, sort: (() -> Unit)? = null, onOrder: (List<String>) -> Unit) = PaperSheet(title, onDismiss) {
    val p = paperNow; val ids = things.map { it.first }; MovesWith(ids)
    Column(Modifier.fillMaxWidth().testTag("order")) {
        things.forEachIndexed { i, (id, name) ->
            Row(Modifier.fillMaxWidth().ruled(p.line).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f).padding(end = 12.dp).semantics { contentDescription = "$name, place ${i + 1} of ${things.size}" }.wholeWords(), color = p.ink, fontSize = 17.sp, lineHeight = 21.sp)
                SealButton(Glyph.Up, "Move $name up", { onOrder(BookMaker.moved(ids, i, i - 1)) }, Modifier.testTag("order-up:$i"), enabled = i > 0, size = 46.dp); Spacer(Modifier.width(6.dp))
                SealButton(Glyph.Down, "Move $name down", { onOrder(BookMaker.moved(ids, i, i + 1)) }, Modifier.testTag("order-down:$i"), enabled = i < things.lastIndex, size = 46.dp)
            }
        }
    }
    if (sort != null) InkLink("Sort by name", sort, Modifier.testTag("order-sort"), Glyph.Rows)
    PaintedButton("Done", onDismiss, Modifier.fillMaxWidth())
}

/** From a recipe: put it in a book. */
@Composable
fun PutInBookSheet(c: AppContainer, r: Recipe, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val scope = rememberScope(); val once = rememberOnce(); val books by remember { c.repo.cookbooks() }.collectAsState(null)
    val shelf = books.orEmpty()
    PaperSheet("Put it in a cookbook", onDismiss, r.named()) {
        shelf.forEach { b ->
            val inside = r.id in b.recipeIds
            SheetAction(if (inside) Glyph.Check else Glyph.Book, b.title.ifBlank { "Our Family Cookbook" }, { if (inside) { onDismiss(); onOpen(b.id) } else scope.launch { val by = c.repo.recipes().first().associateBy { it.id }; c.repo.editCookbook(b.id) { BookMaker.add(it, listOf(r), by) } } }, Modifier.testTag("put-in:${b.id}"), if (inside) "It is in this book. Tap to open it." else count(b.recipeIds.size, "recipe"))
        }
        SheetAction(Glyph.Plus, "Start a new cookbook with it", { once { val b = c.repo.saveCookbook(BookMaker.draft(listOf(r), BookMaker.titleFor(BookMaker.From.ALL, c.prefs.senderName))); withContext(Dispatchers.Main.immediate) { onDismiss(); onOpen(b.id) } } }, Modifier.testTag("put-in-new"))
    }
}
