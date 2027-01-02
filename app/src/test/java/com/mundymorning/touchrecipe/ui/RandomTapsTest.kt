package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.data.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

/**
 * Random taps, typing, scrolling and going back through the whole Android app, as when a child has got hold of the phone. Now and then Android closes the app in
 * the middle of it. Nothing may throw an error and no page may be empty. Whenever the app was closed, and once more after it has tidied up as if days had passed,
 * everything has to be as it was: every recipe is there or under Recently deleted, where its words have changed an earlier version has the old ones, what was being
 * written is still there, and no picture is missing. The same number does nearly the same each time, and what was done last stands below each finding.
 * tools/random.cjs asks the iPhone's pages the same. On virtual phones tools/device/random_taps.py taps far more often, but blindly, and seldom changes a recipe.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class RandomTapsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val clock = TestClock(System.currentTimeMillis())
    private val db by lazy { AppDatabase.inMemory(ctx) }
    private val shown = mutableStateOf<AppContainer?>(null)
    private lateinit var c: AppContainer
    private lateinit var r: Random
    private var seed = 0
    private var at: String? = null
    private val did = ArrayList<String>(); private val found = LinkedHashMap<String, String>(); private val pages = LinkedHashMap<String, Int>()
    private var closings = 0; private var compared = 0; private var missed = 0

    private fun note(what: String) { if (what !in found) { found[what] = did.takeLast(12).joinToString(" > "); println("RANDOM-TAPS round $seed FOUND $what :: after ${found[what]}"); runCatching { rule.shot("random_${seed}_${found.size}") } } }
    private fun settle(ms: Long = 30) { rule.waitForIdle(); Thread.sleep(ms); ShadowLooper.idleMainLooper(); rule.waitForIdle() }

    // ---- the family's things ----

    private fun fill(c: AppContainer) = runBlocking {
        fun pic(hue: Float) = c.photos.saveBytes(jpegBytes(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.7f))))!!
        c.repo.saveRecipe(sampleRecipe("pasta", photo = pic(20f), categories = listOf("b_dinner")))
        c.repo.saveRecipe(sampleRecipe("roast", "Sunday Pot Roast", pic(60f)).copy(favorite = true, rating = 5, notes = "Don’t lift the lid.",
            family = FamilyStory(from = "Grandma Rose", since = "1962", place = "Dayton, Ohio", story = "Rose made this every Sunday after church.", photos = listOf(FamilyPhoto(pic(100f), "Rose’s kitchen, 1962")), memories = listOf(Memory("m1", "2024-04-01", "First time I got the crust right.", pic(140f), "Dad")))))
        c.repo.saveRecipe(sampleRecipe("bread", "Banana Bread").copy(ingredients = listOf(Ingredient("h", "For the batter", header = true), Ingredient("a", "3 ripe bananas"), Ingredient("b", "1 1/2 cups flour"), Ingredient("d", "1 tsp baking soda"))))
        c.repo.saveRecipe(sampleRecipe("soup", "Tomato Basil Soup", pic(180f)).copy(directions = listOf(Direction("s1", "Roast the tomatoes for 25 minutes.", timerSeconds = 1500, image = pic(220f)), Direction("s2", "Blend with the basil."))))
        c.repo.saveRecipe(sampleRecipe("pie", "Key Lime Pie").copy(directions = emptyList())); c.repo.saveRecipe(sampleRecipe("bare", "Aunt Clara’s Secret").copy(ingredients = emptyList(), directions = emptyList(), description = ""))
        val today = LocalDate.now(); c.repo.addMeal(today, c.repo.getRecipe("roast")!!, 6); c.repo.addMeal(today.plusDays(1), c.repo.getRecipe("soup")!!, 2); c.repo.setNote(today, "Thaw the meat")
        c.repo.saveCookbook(Cookbook(id = "book", title = "The Rose Family", chapters = listOf(CookbookChapter("c1", "Sundays", recipeIds = listOf("roast", "pie")))))
        c.repo.deleteRecipe("pie"); c.drafts.add(RescueDraft(id = "u1", recipe = sampleRecipe("half", "Half a recipe").copy(directions = emptyList()), createdAt = clock.now, updatedAt = clock.now))
    }

    /** Everything the app holds, piece by piece. */
    private fun holds(): Map<String, Any?> = runBlocking {
        c.repo.allRecipes().associate { "the recipe ${it.id}" to (it as Any?) } + c.drafts.all().associate { "the unfinished recipe ${it.id}" to it.copy(undo = emptyList(), redo = emptyList()) } +
            mapOf("what is deleted" to c.repo.deletedRecipes().first().map { it.recipeId }.toSet(), "the cookbooks" to c.repo.cookbooks().first(), "the meals" to c.repo.mealsFor(LocalDate.now().minusDays(60), LocalDate.now().plusDays(400)),
                "the categories" to c.repo.categories().first(), "the open recipe" to c.editor.open.value, "what was brought in" to c.importSession.draft.value, "the timers" to c.prefs.timers.value.map { it.id to it.name })
    }
    private fun differ(a: Map<String, Any?>, b: Map<String, Any?>, whenIt: String) = (a.keys + b.keys).forEach { k ->
        val x = a[k].toString(); val y = b[k].toString(); if (x != y) { val i = x.zip(y).takeWhile { (p, q) -> p == q }.size; note("$whenIt $k is different: …${x.substring((i - 50).coerceAtLeast(0), (i + 90).coerceAtMost(x.length))} → …${y.substring((i - 50).coerceAtLeast(0), (i + 90).coerceAtMost(y.length))}") }
    }
    /** What a family had at the beginning: is it there, or at least kept? */
    private fun judge(first: List<Recipe>, whenIt: String): Int = runBlocking {
        val gone = c.repo.deletedRecipes().first(); var changed = 0
        for (old in first) {
            val now = c.repo.getRecipe(old.id); if (now != null && RecipeCompare.sameContent(now, old)) continue
            changed++; val kept = gone.filter { it.recipeId == old.id }
            if (now == null && kept.isEmpty()) note("$whenIt “${old.title}” is gone") else if ((c.repo.versions(old.id).first() + kept).none { RecipeCompare.sameContent(it.recipe, old) }) note("$whenIt the words of “${old.title}” have changed, and no earlier version has the old ones")
        }
        for (x in c.repo.allRecipes() + gone.map { it.recipe } + c.drafts.all().map { it.recipe } + listOfNotNull(c.editor.open.value?.recipe)) x.photoFiles.filterNot(c.photos::exists).forEach { note("$whenIt a picture of “${x.title}” is missing: $it") }
        changed
    }

    // ---- what a finger can do ----

    private fun SemanticsNode.said() = config.getOrNull(SemanticsProperties.TestTag) ?: config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: config.getOrNull(SemanticsProperties.EditableText)?.let { "the field with “${it.text}”" } ?: "something"
    private fun SemanticsNode.allSaid() = listOfNotNull(config.getOrNull(SemanticsProperties.TestTag), config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "), config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }, children.firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }).joinToString(" ")
    private fun all(what: SemanticsMatcher) = rule.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false)
    /** The uppermost window that has anything to press. */
    private fun pressable(): List<SemanticsNode> = all(hasClickAction() or hasSetTextAction()).filter { SemanticsProperties.Disabled !in it.config && it.size.width > 1 && it.size.height > 1 }.let { l -> l.lastOrNull()?.root?.let { top -> l.filter { it.root === top } }.orEmpty() }.filterNot { NEVER.containsMatchIn(it.allSaid()) }
    private fun panes() = all(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).map { it.config[SemanticsProperties.PaneTitle] }
    private fun layered() = all(isRoot()).size > 1

    private fun on(n: SemanticsNode, what: SemanticsNodeInteraction.() -> Unit) { rule.onNode(SemanticsMatcher("number ${n.id}") { it.id == n.id }).what() }
    private fun press(words: String): Boolean { val n = pressable().firstOrNull { words in it.allSaid() } ?: return false; did += "press $words"; on(n) { performClick() }; settle(60); return true }
    private fun tap(among: (SemanticsNode) -> Boolean = { true }) {
        val l = pressable().filter(among); if (l.isEmpty()) return back()
        val fields = l.filter { SemanticsActions.SetText in it.config }; val ends = l.filter { ENDS.containsMatchIn(it.allSaid()) }; val k = r.nextInt(100)
        val n = when { fields.isNotEmpty() && k < (if (at == null) 30 else 50) -> fields.random(r); ends.isNotEmpty() && k > (if (at == null) 79 else 93) -> ends.random(r); else -> l.random(r) }; val twice = r.nextInt(100) < 12
        did += (if (twice) "two taps on " else "tap ") + n.said().take(44); runCatching { on(n) { performScrollTo() } }
        on(n) { performTouchInput { if (twice) { click(); advanceEventTime(90); click() } else click() } }
        if (SemanticsActions.SetText in n.config) { val words = if (r.nextInt(3) > 0) "word${did.size}x$seed" else TYPED.random(r); did += "type “${words.take(24)}”"; if (r.nextInt(4) == 0) on(n) { performTextReplacement(words) } else on(n) { performTextInput(words) }; if (r.nextInt(5) == 0) on(n) { performImeAction() } }
    }
    /** Not in the kitchen: there it would leave the app. */
    private fun back() { if (layered()) { did += "back from the sheet"; runCatching { rule.sheetBack() } } else if ("Kitchen Hub" !in panes()) { did += "back"; rule.systemBack() } }
    private fun scroll() { val l = all(hasScrollAction()); if (l.isEmpty()) return; did += "scroll"; on(l.random(r)) { performTouchInput { if (r.nextInt(3) == 0) swipeDown() else swipeUp() } } }
    /** Straight to a page, as a reminder or the grocery list does; often on to the editor, where most can be lost. */
    private fun go(ids: List<String>) {
        val id = ids.random(r); val to = if (at != null) "detail/$id" else listOf("detail/$id", "detail/$id", "detail/$id", "detail/$id", "cook/$id", "planner", "import", "collection", "tools").random(r); did += "go $to"
        rule.runOnUiThread { c.pendingRoute.value = to }; settle(60); val on = at ?: listOf(EDITOR, RESCUE, "").random(r)
        if (to.startsWith("detail") && on.isNotEmpty() && press("detail-more")) press(on)
    }

    /** What stands in the fields of the editor or of Recipe Rescue. */
    private fun written(): List<String> = if (layered() || all(hasTestTag("title-field") or hasTestTag("rescue-save")).isEmpty()) emptyList() else
        all(hasSetTextAction()).mapNotNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text?.replace("\u200B", "")?.trim() }.filter { w -> w.count(Char::isLetter) >= 3 }
    /** The letters alone: amounts may be written more nicely than they were typed. */
    private fun String.letters() = filter(Char::isLetter)
    /** Android closes the app, whatever it is doing: it is put away first, as on a real phone, and what the old pages do after that no longer counts. */
    private fun close() {
        did += "Android closes the app"; closings++; val files = ctx.filesDir; val aside = File(files.parentFile, "aside"); val words = written(); compared += words.size
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); Thread.sleep(150); ShadowLooper.idleMainLooper()
        val before = holds(); before.toString().letters().let { held -> words.filterNot { it.letters() in held }.forEach { note("what is being written is not kept: ${it.take(90)}") } }; aside.deleteRecursively(); files.copyRecursively(aside, overwrite = true); c.scope.cancel()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.runOnUiThread { shown.value = null }; settle(60); files.listFiles()?.forEach { it.deleteRecursively() }; aside.copyRecursively(files, overwrite = true)
        open(); differ(before, holds(), "after Android closed the app")
    }
    private fun open() { c = AppContainer(ctx, db = db, fetcher = FakeFetcher().apply { pages["https://example.com/soup"] = FetchOutcome.Page(LD_PAGE, "https://example.com/soup") }, ocr = FakeOcr("2 cups flour\n1 egg"), prefs = Prefs(ctx), clock = clock); rule.runOnUiThread { shown.value = c }; rule.assertPage("Kitchen Hub") }

    private fun look() {
        var now = panes(); for (i in 1..60) { if (now.isNotEmpty()) break; settle(50); now = panes() }
        if (rule.activity.isFinishing) { note("the app has left the screen by itself"); throw IllegalStateException("gone") }
        if (now.isEmpty()) note("an empty page") else now.last().let { pages[it] = (pages[it] ?: 0) + 1 }
        all(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }.firstOrNull { WRONG.containsMatchIn(it) }?.let { note("words on ${now.lastOrNull()}: ${it.take(120)}") }
    }

    @Test fun everywhere() = round(1)
    @Test fun inTheEditor() = round(2, at = EDITOR)
    @Test fun inRecipeRescue() = round(3, at = RESCUE)
    @Test fun everywhere11() = round(11); @Test fun everywhere12() = round(12)
    @Test fun inTheEditor13() = round(13, at = EDITOR); @Test fun inTheEditor14() = round(14, at = EDITOR)
    @Test fun inRecipeRescue15() = round(15, at = RESCUE); @Test fun inRecipeRescue16() = round(16, at = RESCUE)

    private fun round(seed: Int, steps: Int = 300, at: String? = null) {
        this.seed = seed; this.at = at; r = Random(seed); val died = java.util.Collections.synchronizedList(ArrayList<Throwable>()); val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> died += e }        // on a phone the app would be gone
        try {
            testContainer(ctx, db = db).apply { prefs.setMarkupReview(true); scope.cancel() }; rule.setContent { shown.value?.let { key(it) { TouchRecipeRoot(it) } } }; open(); fill(c); val first = runBlocking { c.repo.allRecipes() }; val ids = first.map { it.id }
            for (n in 1..steps) {
                val k = r.nextInt(100); val began = System.currentTimeMillis()
                try { when { k < 9 || (at != null && k < 30 && written().isEmpty()) -> go(ids); k < 17 -> back(); k < 23 -> scroll(); k < (if (at == null) 25 else 29) -> close(); else -> tap() }; rule.mainClock.advanceTimeBy(r.nextLong(20, 700)); settle(); look() }
                catch (e: AssertionError) { missed++; if (missed > steps / 3) throw AssertionError("too many things were gone before the finger came: ${did.takeLast(6)}", e) }
                clock.now += if (r.nextInt(60) == 0) 900_000 else 700
                died.firstOrNull()?.let { throw it }; if (System.currentTimeMillis() - began > 20_000) note("one step took ${System.currentTimeMillis() - began} ms")
            }
            var changed = judge(first, "at the end"); repeat(3) { clock.now += 3L * 24 * 3600 * 1000; runBlocking { c.housekeeping.upkeep() } }; close(); changed = maxOf(changed, judge(first, "after the restart"))
            println("RANDOM-TAPS round $seed: $steps steps, closed $closings times ($compared entries compared), ${holds().size} things held, $changed of ${first.size} recipes changed or deleted, ${c.drafts.count()} unfinished, $missed times nothing there; pages: " + pages.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" })
        } catch (e: Throwable) {
            val own = generateSequence(e) { it.cause }.last(); note("error: $own at " + own.stackTrace.filter { "touchrecipe" in it.className }.take(5).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }); throw AssertionError(told(), e)
        } finally { Thread.setDefaultUncaughtExceptionHandler(usual) }
        assertTrue(told(), found.isEmpty())
    }
    private fun told() = "round $seed found ${found.size}:\n" + found.entries.joinToString("\n") { "${it.key}\n    after ${it.value}" }

    private companion object {
        /** Whoever says so twice means it, and nothing could be compared afterwards. */
        val NEVER = Regex("wipe|for good|forever|delete everything|erase", RegexOption.IGNORE_CASE)
        val ENDS = Regex("save|done|-go\\b|delete|remove|bring|restore|version|undo|keep|discard|start over|use this", RegexOption.IGNORE_CASE)
        const val EDITOR = "Edit details"; const val RESCUE = "detail-rescue"     // what opens them in the menu of a recipe
        val WRONG = Regex("\\bnull\\b(?! and void)|\\bNaN\\b|Exception\\b|\\bkotlin\\.|Infinity")
        val TYPED = listOf("2 cups flour", "Grandma’s Kuchen", "1/2", "0", "-3", "99999", " ", "🍋 lemon", "https://example.com/soup", "Worcestershire sauce", "<b>x</b>", "1 1/2 hours", "12:30", "a".repeat(140), "1 egg\n2 cups milk")
    }
}
