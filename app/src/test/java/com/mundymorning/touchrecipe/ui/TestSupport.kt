package com.mundymorning.touchrecipe.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File

class FakeFetcher : PageFetcher {
    val pages = HashMap<String, FetchOutcome>()
    var calls = 0
    override suspend fun fetchPage(url: String): FetchOutcome { calls++; return pages[url] ?: FetchOutcome.Failure("No internet connection, or the address could not be found.", offline = true) }
    val bytes = HashMap<String, ByteArray>()
    override suspend fun fetchBytes(url: String, maxBytes: Int): ByteArray? = bytes[url]
}

class FakeOcr(var text: String = "") : OcrEngine { override suspend fun recognize(bitmap: Bitmap): String = text }

class TestClock(var now: Long = 1_700_000_000_000L) : () -> Long { override fun invoke() = now }

fun testContainer(context: Context, fetcher: FakeFetcher = FakeFetcher(), ocr: FakeOcr = FakeOcr(), clock: TestClock = TestClock(), db: AppDatabase = AppDatabase.inMemory(context)): AppContainer {
    context.getSharedPreferences("touch_recipe_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    // The shopping list is one per process; every test starts with an empty one.
    com.mundymorning.touchrecipe.shop.GrocerySession.erase(context)
    com.mundymorning.touchrecipe.shop.PlannerSession.reset()
    val c = AppContainer(context, db = db, fetcher = fetcher, ocr = ocr, prefs = Prefs(context), clock = clock)
    c.prefs.welcomeSeen = true
    c.prefs.setMarkupReview(false)   // the older flows go straight to the review; the word-picking page has its own tests
    runBlocking { c.repo.ensureSeeded() }
    return c
}

/** A phone without any room: whatever is to be written into these tables is refused, in the words SQLite has for it. Reading goes on. */
fun noRoom(yes: Boolean, tables: List<String>, run: (String) -> Unit) = tables.forEach { t -> listOf("INSERT", "UPDATE", "DELETE").forEach { what ->
    run(if (yes) "CREATE TRIGGER IF NOT EXISTS full_${t}_$what BEFORE $what ON `$t` BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END" else "DROP TRIGGER IF EXISTS full_${t}_$what")
} }
fun AppContainer.full(yes: Boolean) { val d = db.openHelper.writableDatabase; noRoom(yes, listOf("recipes", "recipe_history", "cookbooks", "categories", "meals", "day_notes", "week_menus", "cook_state")) { d.execSQL(it) } }

fun jpegBytes(color: Int = Color.rgb(200, 120, 60)): ByteArray {
    val bmp = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888); bmp.eraseColor(color)
    return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
}

fun sampleRecipe(id: String = "r1", title: String = "Spaghetti al Pomodoro", photo: String? = null, categories: List<String> = emptyList()) = Recipe(
    id = id, title = title, description = "A weeknight classic with sweet tomatoes and basil.", photo = photo, sourceName = "example.com", sourceUrl = "https://example.com/pasta",
    prepMinutes = 10, cookMinutes = 20, totalMinutes = 30, servings = 4, categoryIds = categories, cuisine = "Italian",
    ingredients = listOf(Ingredient("i1", "1 lb spaghetti"), Ingredient("i2", "2 tbsp olive oil"), Ingredient("i3", "3 cloves garlic, minced"), Ingredient("i4", "1 can (14 oz) crushed tomatoes"), Ingredient("i5", "salt to taste")),
    directions = listOf(
        Direction("d1", "Bring a large pot of salted water to a boil and cook the spaghetti for 9 minutes.", timerSeconds = 540),
        Direction("d2", "Warm the oil with the garlic, add tomatoes and simmer for 15 minutes.", timerSeconds = 900),
        Direction("d3", "Toss the pasta with the sauce and serve."),
    ),
)

/** For a test that waited in vain: whether the page is still being kept up to date, and what every thread of ours is doing. */
fun ComposeContentTestRule.whyNothingHappens(): String {
    val alive = androidx.compose.runtime.Recomposer.runningRecomposers.value.joinToString("; ") { r -> "state ${runBlocking { r.state.first() }}, work waiting ${r.hasPendingWork}, changes ${r.changeCount}" }
    val threads = Thread.getAllStackTraces().entries.filter { (_, s) -> s.any { f -> "touchrecipe" in f.className } }.joinToString("\n") { (t, s) -> "${t.name} ${t.state}\n" + s.take(40).joinToString("\n") { "    $it" } }
    return "Clock ${mainClock.currentTime}, pictures being read ${com.mundymorning.touchrecipe.ui.art.ArtLoader.loading.get()}. Page: ${alive.ifEmpty { "nothing keeps it up to date any more" }}. Threads at work:\n$threads"
}

fun ComposeContentTestRule.assertPage(title: String) {
    try {
        waitUntil(25000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        println("ASSERT PAGE '$title' FAILED. Panes: " + onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle), useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.PaneTitle] })
        println(whyNothingHappens())
        println(runCatching { onAllNodes(isRoot(), useUnmergedTree = true).printToString(maxDepth = 12).take(6000) }.getOrElse { "no page to print: $it" })
        throw e
    }
}

/** Taps a control by its art id, scrolling to it first when it is further along the page, as a person would. */
fun ComposeContentTestRule.tapArt(id: String) {
    val list = hasTestTag("ingredient-list")
    waitUntil(25000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); onAllNodesWithTag("art:$id", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() || (id.startsWith("serv_") && onAllNodes(list).fetchSemanticsNodes().isNotEmpty()) }
    if (id.startsWith("serv_") && onAllNodesWithTag("art:$id", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) onNode(list).performScrollToNode(hasTestTag("art:$id"))
    val node = onNodeWithTag("art:$id", useUnmergedTree = true)
    if (onAllNodes(hasTestTag("art:$id") and hasAnyAncestor(hasScrollAction()), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) node.performScrollTo()
    node.performClick(); waitForIdle()
}

/** What lies on the screen: the page, and the sheets and dialogs on top of it, which are windows of their own. */
private fun windows(): List<android.view.View> {
    val global = Class.forName("android.view.WindowManagerGlobal"); val all = global.getMethod("getInstance").invoke(null)
    @Suppress("UNCHECKED_CAST") return (global.getDeclaredField("mViews").apply { isAccessible = true }.get(all) as List<android.view.View>).toList()
}

/** Saves a PNG of the current screen under build/screens so layouts can be reviewed. Words that are broken in the middle or cut off on it are written down beside it. */
fun AndroidComposeTestRule<*, ComponentActivity>.shot(name: String) {
    val dir = File("build/screens").apply { mkdirs() }
    // pictures are read on other threads: give them time to arrive, then let the page settle
    var quiet = 0; val until = System.currentTimeMillis() + 6000
    while (quiet < 3 && System.currentTimeMillis() < until) {
        Thread.sleep(25); org.robolectric.shadows.ShadowLooper.idleMainLooper(); mainClock.advanceTimeBy(48)
        if (com.mundymorning.touchrecipe.ui.art.ArtLoader.loading.get() == 0) quiet++ else quiet = 0
    }
    if (mainClock.autoAdvance) mainClock.advanceTimeBy(2500)
    org.robolectric.shadows.ShadowLooper.idleMainLooper()
    val page = activity.window.decorView
    val bmp = Bitmap.createBitmap(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val views = windows()
    for (v in if (page in views) listOf(page) + (views - page) else listOf(page)) {
        if (!v.isShown && v !== page) continue
        val lp = v.layoutParams as? android.view.WindowManager.LayoutParams
        if (v !== page && lp != null && lp.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawColor(Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
        val at = IntArray(2).also { v.getLocationOnScreen(it) }
        val centred = v !== page && at[0] == 0 && at[1] == 0 && v.width < page.width
        if (v !== page && at[1] == 0 && lp != null && lp.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK == android.view.Gravity.BOTTOM) { canvas.save(); canvas.translate((page.width - v.width) / 2f, (page.height - v.height).toFloat()); v.draw(canvas); canvas.restore(); continue }
        canvas.save(); canvas.translate(if (centred) (page.width - v.width) / 2f else at[0].toFloat(), if (centred) (page.height - v.height) / 2f else at[1].toFloat()); v.draw(canvas); canvas.restore()
    }
    File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    torn(name).distinct().forEach { println("TORN-WORD $it") }; cut(name).distinct().forEach { println("CUT-WORDS $it") }
}

fun fileUri(context: Context, name: String, bytes: ByteArray): Uri {
    val f = File(context.cacheDir, name).apply { writeBytes(bytes) }
    return Uri.fromFile(f)
}

// ---- for the tests that tap at random ----

/** Words that are the computer's own. */
val WRONG = Regex("\\bnull\\b(?! and void)|\\bNaN\\b|Exception\\b|\\bkotlin\\.|Infinity")
fun SemanticsNode.said() = config.getOrNull(SemanticsProperties.TestTag) ?: config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: config.getOrNull(SemanticsProperties.EditableText)?.let { "the field with “${it.text}”" } ?: "something"
fun SemanticsNode.allSaid() = listOfNotNull(config.getOrNull(SemanticsProperties.TestTag), config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "), config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }, children.firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }).joinToString(" ")
fun ComposeContentTestRule.every(what: SemanticsMatcher): List<SemanticsNode> = onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false)
fun ComposeContentTestRule.that(n: SemanticsNode): SemanticsNodeInteraction = onNode(SemanticsMatcher("number ${n.id}") { it.id == n.id })
/** What a finger finds to press in the uppermost window that has anything. */
fun ComposeContentTestRule.pressable(): List<SemanticsNode> = every(hasClickAction() or hasSetTextAction()).filter { SemanticsProperties.Disabled !in it.config && it.size.width > 1 && it.size.height > 1 }.let { l -> l.lastOrNull()?.root?.let { top -> l.filter { it.root === top } }.orEmpty() }

fun ComposeContentTestRule.backChip() { onNodeWithTag("back-chip").performClick(); waitForIdle() }

fun AndroidComposeTestRule<*, ComponentActivity>.systemBack() {
    runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    waitForIdle()
}
/** The phone's back button while a sheet or a dialog lies over the page. */
fun ComposeContentTestRule.sheetBack() {
    runOnIdle { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    waitForIdle()
}
fun ComposeContentTestRule.waitTag(tag: String, ms: Long = 25000) = waitUntil(ms) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
fun ComposeContentTestRule.waitText(text: String, ms: Long = 25000, substring: Boolean = false) {
    try { waitUntil(ms) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
    catch (e: Throwable) { println("WAIT TEXT '$text' FAILED. Trees:\n" + onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().size + " roots"); onAllNodes(isRoot(), useUnmergedTree = true).let { r -> (0 until r.fetchSemanticsNodes().size).forEach { i -> println("ROOT $i: " + r[i].printToString(maxDepth = 12).take(2500)) } }; throw e }
}
fun ComposeContentTestRule.textOf(tag: String): String = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
fun ComposeContentTestRule.highlighted(id: String): Boolean = onAllNodesWithTag("art:$id", useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.StateDescription) == "Highlighted"

const val LD_PAGE = """<html><head><title>Pasta | Site</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Imported Carbonara",
"image":"https://example.com/a.jpg","author":{"@type":"Person","name":"Jo Cook"},"prepTime":"PT10M","cookTime":"PT15M","recipeYield":"2 servings","recipeCategory":"Dinner",
"recipeIngredient":["200 g spaghetti","2 eggs","50 g pecorino"],"recipeInstructions":[{"@type":"HowToStep","text":"Boil the pasta for 9 minutes."},{"@type":"HowToStep","text":"Mix eggs and cheese, toss with pasta."}]}</script></head><body></body></html>"""

/** Finds a recipe in the collection, scrolling to it as a person would, and opens it. */
fun ComposeContentTestRule.openCard(id: String) {
    waitTag("recipe-list"); onNodeWithTag("recipe-list").performScrollToNode(hasTestTag("recipe-card:$id")); waitForIdle(); clickTag("recipe-card:$id")
}

/**
 * What can be pressed on this page, and can be seen, and yet does not exist for a screen reader: nothing, if all is well. Compose leaves out what it takes
 * for covered by something drawn later, and nobody who sees the page would notice.
 */
fun ComposeContentTestRule.untold(page: String): List<String> {
    waitForIdle(); val all = onAllNodes(SemanticsMatcher("anything") { true }, useUnmergedTree = true).fetchSemanticsNodes()
    fun name(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.TestTag) ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text.take(30) } ?: n.config.getOrNull(SemanticsProperties.PaneTitle) ?: "something without a name"
    fun inside(n: SemanticsNode, other: SemanticsNode) = generateSequence(n.parent) { it.parent }.any { it.id == other.id }
    val lost = all.filter { SemanticsActions.OnClick in it.config && it.boundsInRoot.width > 12 && it.boundsInRoot.height > 12 }.filter { n ->
        runOnIdle { (n.root as androidx.compose.ui.platform.ViewRootForTest).view.accessibilityNodeProvider?.createAccessibilityNodeInfo(n.id) } == null
    }
    return lost.map { n -> "$page: ${name(n)} ${n.boundsInRoot}, below " + all.drop(all.indexOfFirst { it.id == n.id } + 1).filter { it.root === n.root && !inside(it, n) && it.touchBoundsInRoot.overlaps(n.touchBoundsInRoot) }.joinToString { "${name(it)} ${it.touchBoundsInRoot}" }.ifEmpty { "nothing" } }
}
fun nothingUntold(found: List<String>) = org.junit.Assert.assertTrue("a screen reader is not told of ${found.size} things that can be pressed:\n" + found.joinToString("\n"), found.isEmpty())

/** A text as it stands on the screen: its words, where its lines end, and whether a part of it is missing. */
private class SetText(val words: String, val ends: List<Int>, val cut: Boolean)

/** Every text on the screen: those of Compose, and those of the grocery list's sheets, which are made of Android's own views. */
private fun ComposeContentTestRule.texts(): List<SetText> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).flatMap { n ->
        ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { found -> runOnIdle { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(found) } }
    }.map { l ->
        val words = l.layoutInput.text.text; val last = l.lineCount - 1
        SetText(words, (0 until last).map { l.getLineEnd(it) }, last >= 0 && (l.multiParagraph.didExceedMaxLines || l.isLineEllipsized(last) || words.endsWith("…") || (0..last).any { l.getLineRight(it) - l.getLineLeft(it) > l.size.width + 2 }))
    } + runOnIdle {
        fun inside(v: android.view.View): List<android.view.View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { inside(v.getChildAt(it)) } else emptyList()
        windows().flatMap(::inside).filterIsInstance<android.widget.TextView>().filter { it.isShown }.mapNotNull { v ->
            v.layout?.let { l -> SetText(l.text.toString(), (0 until l.lineCount - 1).map { l.getLineEnd(it) }, (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) }
        }
    }

/** Words that are broken in the middle because the place they stand in is too narrow for them. Web addresses may be broken anywhere. */
fun ComposeContentTestRule.torn(page: String): List<String> = texts().filter { "://" !in it.words }.flatMap { x ->
    x.ends.filter { it in 1 until x.words.length && x.words[it - 1].isLetterOrDigit() && x.words[it].isLetterOrDigit() }.map { "$page: ${x.words.substring(0, it).takeLast(20)}|${x.words.substring(it).take(20)}" }
}

/** Texts that do not fit into their place, so that a part of them is missing, and those that were shortened with dots for that reason. */
fun ComposeContentTestRule.cut(page: String): List<String> = texts().filter { it.cut }.map { "$page: ${it.words.take(60)}" }
fun nothingTorn(found: List<String>) = org.junit.Assert.assertTrue("${found.distinct().size} words are torn apart:\n" + found.distinct().joinToString("\n"), found.isEmpty())

/** Moves the clock by hand and lets pictures that are being read on other threads arrive in between. */
fun ComposeContentTestRule.tick(ms: Long) {
    val until = System.currentTimeMillis() + 3000
    mainClock.advanceTimeBy(ms); org.robolectric.shadows.ShadowLooper.idleMainLooper()
    while (com.mundymorning.touchrecipe.ui.art.ArtLoader.loading.get() > 0 && System.currentTimeMillis() < until) { Thread.sleep(3); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
}

/** Clicks a node that must be present in the *merged* semantics tree (waits out page-transition overlap). */
fun ComposeContentTestRule.clickTag(tag: String, ms: Long = 25000) {
    waitUntil(ms) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag(tag).performClick(); waitForIdle()
}
