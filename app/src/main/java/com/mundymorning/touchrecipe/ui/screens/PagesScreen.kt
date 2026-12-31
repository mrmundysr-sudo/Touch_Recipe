package com.mundymorning.touchrecipe.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.FamilyStory
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.print.Leaf
import com.mundymorning.touchrecipe.print.Printing
import com.mundymorning.touchrecipe.print.Sheet
import com.mundymorning.touchrecipe.print.Typesetter
import com.mundymorning.touchrecipe.shop.ShopPages
import com.mundymorning.touchrecipe.shop.allHave
import com.mundymorning.touchrecipe.shop.migrateEarlierList
import com.mundymorning.touchrecipe.shop.needed
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What can be put on paper. */
enum class Paper { RECIPE, BOOK, WEEK, GROCERIES }

/** A page as it comes out of the printer, at whatever size it is given. It is drawn when it comes into view and forgotten when it leaves. */
@Composable
fun PagePicture(leaf: Leaf, name: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    BoxWithConstraints(modifier.aspectRatio(leaf.sheet.width / leaf.sheet.height).shadow(5.dp, ambientColor = Color(0x773A2A14), spotColor = Color(0x773A2A14)).background(Color.White)
        .then(if (onClick != null) Modifier.clickable(onClickLabel = "Look closer", role = Role.Button, onClick = onClick) else Modifier).semantics { contentDescription = name }) {
        val w = constraints.maxWidth.coerceIn(1, 1600)
        val picture by produceState<ImageBitmap?>(null, leaf, w) { value = withContext(Dispatchers.Default) { leaf.picture(w, WHITE).asImageBitmap() } }
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}
private const val WHITE = 0xFFFFFFFF.toInt()

internal fun setter(context: Context, c: AppContainer, sheet: Sheet, kitchen: String = c.prefs.senderName) = Typesetter(context.applicationContext, c.photos::file, sheet, c.prefs.measures.value, kitchen)

/** Finished pages, one under the other, to look at, print, share or keep as a PDF. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PagesScreen(c: AppContainer, nav: NavController, what: Paper, id: String, servings: Int?) {
    val p = paperNow; val context = LocalContext.current; val snack = LocalSnack.current; val scope = rememberCoroutineScope(); val lasting = rememberLastingScope()
    var sheet by remember { mutableStateOf(Sheet.named(c.prefs.paper).let { s -> if (s.small && what != Paper.RECIPE && what != Paper.GROCERIES) Sheet.usual() else s }) }
    var whole by rememberSaveable { mutableStateOf(true) }; var kitchen by rememberSaveable { mutableStateOf(c.prefs.senderName) }; var signing by remember { mutableStateOf(false) }
    val recipe by remember(id) { c.repo.recipe(id) }.collectAsState(null); val book by remember(id) { c.repo.cookbook(id) }.collectAsState(null); val measures by c.prefs.measures.collectAsState()
    val week by c.selectedWeek.collectAsState()
    val title = when (what) { Paper.RECIPE -> recipe?.title?.ifBlank { "Untitled recipe" }; Paper.BOOK -> book?.title?.ifBlank { "Our Family Cookbook" }; Paper.WEEK -> Planner.rangeLabel(week); Paper.GROCERIES -> "Grocery list" }.orEmpty()

    suspend fun make(on: Sheet): List<Leaf> = withContext(Dispatchers.Default) {
        val set = setter(context, c, on, kitchen)
        when (what) {
            Paper.RECIPE -> c.repo.getRecipe(id)?.let { r -> set.recipe(if (whole) r else r.copy(family = r.family?.let { FamilyStory(from = it.from, since = it.since) }), servings, if (whole) c.sharing.cards(id) else emptyList()) }.orEmpty()
            Paper.BOOK -> c.repo.getCookbook(id)?.let { b -> val all = c.repo.recipes().first().associateBy { it.id }; set.book(b, all) { r -> if (all[r]?.family?.isEmpty == false) c.sharing.cards(r) else emptyList() } }.orEmpty()
            Paper.WEEK -> {
                val all = c.repo.recipes().first().associateBy { it.id }; val last = week.plusDays(6); val meals = Meals.ordered(c.repo.mealsFor(week, last)).groupBy { it.date }; val notes = c.repo.notes(week, last).first().associate { it.date to it.text }
                set.week(Planner.rangeLabel(week), Planner.days(week).map { d -> Typesetter.Day(Planner.dayLabel(d), Planner.dateLabel(d), meals[d.toString()].orEmpty().groupBy { MealSlot.of(it.slot) }.toSortedMap().map { (slot, l) -> slot.label to l.map { e -> Meals.titleOf(e, all) + if (e.leftover) " (leftovers)" else "" } }, notes[d.toString()].orEmpty()) })
            }
            Paper.GROCERIES -> {
                c.migrateEarlierList(); val open = withContext(Dispatchers.IO) { c.shoppingList().live() }.filter { !it.trashed && !it.checked && !it.allHave() }
                if (open.isEmpty()) emptyList() else set.groceries(LocalDate.now().format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL)), open.groupBy { it.aisle }.map { (aisle, l) -> com.mundymorning.touchrecipe.shop.Aisles.title(aisle) to l.map { val s = ShopPages.say(it.label, it.portions.firstOrNull()?.original, it.needed()); s.name.replaceFirstChar { ch -> ch.uppercase() } to s.amount } })
            }
        }
    }
    val leaves by produceState<List<Leaf>?>(null, sheet, whole, kitchen, measures, recipe, book, week) { value = null; value = runCatching { make(sheet) }.getOrElse { if (it is CancellationException) throw it; emptyList() } }
    var busy by remember { mutableStateOf<String?>(null) }; var close by remember { mutableStateOf<Leaf?>(null) }

    fun file(then: suspend (File) -> Unit) {
        val pages = leaves ?: return; if (busy != null) return; busy = "Making the pages…"
        scope.launch {
            try { then(Printing.write(context, pages, title, File(File(context.cacheDir, "exports"), Printing.fileName(title))) { i, n -> busy = "Making page $i of $n…" }) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { scope.launch { snack.say("The file could not be made. There may not be enough room on the phone.") } }
            finally { busy = null }
        }
    }
    val keep = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { to: Uri? ->
        if (to != null) file { f -> withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(to, "w")!!.use { out -> f.inputStream().use { it.copyTo(out) } } }; scope.launch { snack.say("Saved as a PDF.") } }
    }
    val ready = !leaves.isNullOrEmpty() && busy == null
    val place = rememberLazyGridState()
    PlainPage("On paper", { nav.goBackOr(Routes.PRINT) }, corner = "rosemary", cornerWidth = 60.dp, scrolled = { if (place.firstVisibleItemIndex > 0) 10_000 else place.firstVisibleItemScrollOffset }, bottomBar = {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            busy?.let { Text(it, Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("pages-busy"), color = p.soft, fontSize = 15.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SealButton(Glyph.Folder, "Save as a PDF file", { keep.launch(Printing.fileName(title)) }, Modifier.testTag("pages-save"), size = 52.dp, enabled = ready)
                PaintedButton("Share", { file { f -> sharePdf(context, f, title) } }, Modifier.weight(1f).testTag("pages-share"), Tone.PAPER, Glyph.Share, enabled = ready, description = "Share as a PDF")
                PaintedButton("Print", { runCatching { Printing.print(context, title, sheet, lasting, ::make) }.onFailure { scope.launch { snack.say("This phone has no print service. You can share or save the pages instead.") } } }, Modifier.weight(1.2f).testTag("pages-print"), icon = Glyph.Print, enabled = ready)
            }
        }
    }) {
        LazyVerticalGrid(GridCells.Adaptive(300.dp), Modifier.fillMaxSize().testTag("pages"), place, contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Sheet.home.filter { !it.small || what == Paper.RECIPE || what == Paper.GROCERIES }.forEach { s -> Chip(if (s.small) "4 × 6 card" else s.label, sheet == s, { sheet = s; c.prefs.paper = s.label }, Modifier.testTag("paper:${s.label.substringBefore(',')}")) }
                    }
                    if (what == Paper.RECIPE && !sheet.small && (recipe?.family?.let { it.copy(from = "", since = "").isEmpty == false } == true || c.sharing.cards(id).isNotEmpty()))
                        SwitchRow(Glyph.Quill, "With its story, photos and original", whole, { whole = it }, Modifier.testTag("pages-whole"))
                    if (what == Paper.RECIPE) InkLink(if (kitchen.isBlank()) "Sign it: from the kitchen of…" else "From the kitchen of $kitchen", { signing = true }, Modifier.testTag("pages-sign"), Glyph.Pencil)
                    leaves?.size?.takeIf { it > 1 }?.let { Text("$it pages", color = p.soft, fontSize = 15.sp) }
                }
            }
            val all = leaves
            if (all == null) item(span = { GridItemSpan(maxLineSpan) }) { Text("Setting the pages…", Modifier.padding(vertical = 30.dp), color = p.soft, fontSize = 17.sp) }
            else if (all.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyPage(if (what == Paper.GROCERIES) "Nothing to buy" else "Nothing to print", if (what == Paper.GROCERIES) "Your grocery list is empty, or everything on it is in the cart." else "There is nothing here to put on paper yet.") }
            else itemsIndexed(all) { i, leaf -> PagePicture(leaf, "Page ${i + 1} of ${all.size}, ${leaf.name}", Modifier.fillMaxWidth().testTag("page:$i")) { close = leaf } }
        }
    }
    close?.let { leaf ->
        Dialog({ close = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.namedForTests().fillMaxSize().background(p.page)) {
                val big by produceState<Bitmap?>(null, leaf) { value = withContext(Dispatchers.Default) { leaf.picture(if (leaf.sheet.small) 1500 else 1900, WHITE) } }
                big?.let { ZoomableImage(it, emptyList(), Modifier.fillMaxSize(), null, leaf.name) }
                SealButton(Glyph.Close, "Close", { close = null }, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).testTag("page-close"))
            }
        }
    }
    if (signing) PaperSheet("From the kitchen of…", { signing = false }, "It stands at the foot of every recipe you print.") {
        PaperField(kitchen, { kitchen = it.take(60) }, "Your name, or the family’s", example = "Grandma Rose", fieldTag = "pages-name")
        PaintedButton("Done", { c.prefs.senderName = kitchen; signing = false }, Modifier.fillMaxWidth().testTag("pages-name-done"))
    }
}

private fun sharePdf(context: Context, f: File, title: String) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
