package com.mundymorning.touchrecipe.shop

import android.app.Dialog
import android.database.sqlite.SQLiteDatabase
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.math.BigDecimal
import kotlin.random.Random

/**
 * Random taps on the grocery list, as RandomTapsTest does it with the recipes: lines are ticked, swiped, picked, renamed, split and thrown away, and stores, prices, home counts and the
 * budget get odd numbers. Now and then Android closes the app in the middle of it. Nothing may throw an error, the page always shows the list, none of the computer's own words
 * may stand on it, and after every restart the list and what was being typed have to be the same. On a full phone nothing may change at all.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xxhdpi")
class RandomGroceriesTest : ShopBase() {
    private lateinit var r: Random
    private var seed = 0; private var closings = 0; private var missed = 0
    private val did = ArrayList<String>(); private val found = LinkedHashMap<String, String>(); private val places = LinkedHashMap<String, Int>()

    private fun note(what: String) { if (what !in found) { found[what] = did.takeLast(12).joinToString(" > "); println("RANDOM-TAPS groceries $seed FOUND $what :: after ${found[what]}"); runCatching { shot("random_groceries_${seed}_${found.size}") } } }

    /** Everything on the list: names, amounts, aisles, prices, home counts. 12 and 12.0 are the same. */
    private fun holds() = core.state.placed().toString().replace(Regex("""-?\d+(\.\d+)?(E[+-]?\d+)?""")) { BigDecimal(it.value).stripTrailingZeros().toPlainString() }
    private fun typed() = rule.every(hasTestTag("shop-entry")).firstOrNull()?.config?.getOrNull(SemanticsProperties.EditableText)?.text
    private fun differ(a: String, b: String, whenIt: String) { if (a != b) { val i = a.zip(b).takeWhile { (p, q) -> p == q }.size; note("$whenIt the list is different: …${a.drop((i - 60).coerceAtLeast(0)).take(160)} → …${b.drop((i - 60).coerceAtLeast(0)).take(160)}") } }

    // ---- what a finger can do ----

    /** The sheet or the form of Android views that lies on top. The sheet with the aisles' order is one of Compose's. */
    private fun form(): Dialog? = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }?.takeIf { it !is ComponentDialog }
    private fun words(v: View) = views(v).filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotBlank() }
    private fun name(v: View) = (v.contentDescription?.toString() ?: words(v).firstOrNull() ?: v.javaClass.simpleName).take(44)

    private fun tapOn(d: Dialog) {
        val l = views(d.window!!.decorView).filter { it.isShown && it.isEnabled && (it.hasOnClickListeners() || it is CompoundButton || it is EditText || it is Spinner) }.toList()
        if (l.isEmpty() || r.nextInt(100) < 12) { did += "back"; @Suppress("DEPRECATION") d.onBackPressed(); return }
        val fields = l.filter { it is EditText && !it.hasOnClickListeners() }; val v = if (fields.isNotEmpty() && r.nextInt(100) < 50) fields.random(r) else l.random(r)
        when {
            v is Spinner -> { if (v.count > 0) { val n = r.nextInt(v.count); did += "choose number $n in ${name(v)}"; v.setSelection(n) } }
            v is EditText && !v.hasOnClickListeners() -> {
                // the keyboard for numbers has no letters
                val t = TYPED.random(r).let { w -> if (v.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER) w.filter { it in "0123456789." } else w }
                did += "type “${t.take(24)}” into ${name(v)}"; v.setText(t)
            }
            else -> { did += "tap ${name(v)}"; v.performClick() }
        }
    }
    private fun tapOnPage() {
        val l = rule.pressable(); if (l.isEmpty()) return; val rows = l.filter { it.said().startsWith("shop-row:") }; val entry = l.firstOrNull { it.said() == "shop-entry" }; val k = r.nextInt(100)
        when {
            entry != null && k < 20 -> { val t = ENTRIES.random(r); did += "type “${t.take(30)}”"; rule.that(entry).performTextReplacement(t); rule.waitForIdle(); if (r.nextInt(3) > 0) { did += "add"; rule.onNodeWithTag("shop-add-now").performClick() } }
            rows.isNotEmpty() && k < 32 -> { val n = rows.random(r); did += "swipe ${n.said()}"; rule.that(n).performTouchInput { if (r.nextInt(3) > 0) swipeRight(left + 40, left + 420, 200) else swipeLeft(left + 420, left + 40, 200) } }
            rows.isNotEmpty() && k < 40 -> { val n = rows.random(r); did += "hold ${n.said()}"; rule.that(n).performTouchInput { longClick() } }
            k < 48 -> rule.every(hasScrollAction()).randomOrNull(r)?.let { n -> did += "scroll"; rule.that(n).performTouchInput { if (r.nextInt(3) == 0) swipeDown() else swipeUp() } }
            else -> { val n = l.random(r); val twice = r.nextInt(100) < 12; did += (if (twice) "two taps on " else "tap ") + n.said().take(44); rule.that(n).performTouchInput { if (twice) { click(); advanceEventTime(90); click() } else click() } }
        }
    }
    /** Android closes the app, whatever it is doing. What a form held that was not saved yet is gone then, as on every phone. */
    private fun close() {
        did += "Android closes the app"; closings++; val before = holds(); val words = typed(); val door = rule.activityRule
        door.scenario!!.moveToState(Lifecycle.State.CREATED); ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }; GrocerySession.close(); PlannerSession.reset()
        door.scenario!!.recreate(); door.scenario!!.moveToState(Lifecycle.State.RESUMED); door.scenario!!.onActivity { door.activity = it }; rule.waitTag("shop-list"); settle(); differ(before, holds(), "after Android closed the app"); if (words != null && typed() != null && typed() != words) note("what was being typed is not kept: “$words” → “${typed()}”")
    }
    private fun look() {
        if (rule.activity.isFinishing) { did += "the list is opened again"; rule.activityRule.scenario!!.close(); open() }
        val d = form(); val seen = if (d != null) words(d.window!!.decorView).toList() else rule.every(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }
        (if (d != null) seen.firstOrNull()?.takeUnless { w -> core.live().any { it.label.equals(w, true) } } ?: "one item" else if (rule.every(isRoot()).size > 1) "the order of the aisles" else "the list").take(30).let { places[it] = (places[it] ?: 0) + 1 }
        seen.firstOrNull { WRONG.containsMatchIn(it) }?.let { note("words on the page: ${it.take(120)}") }; if (d == null && !has("shop-list")) note("an empty page")
        core.live().firstOrNull { l -> l.label.isBlank() || l.quantities().groups.any { it.amount.signum() < 0 } }?.let { note("a line without a name, or with less than nothing: $it") }
    }

    @Test fun onTheList() = round(1)
    @Test fun onTheListAgain() = round(2)
    @Test fun onAFullPhone() = round(3, full = true)
    @Test fun onTheList11() = round(11); @Test fun onTheList12() = round(12); @Test fun onTheList13() = round(13)

    private fun round(seed: Int, steps: Int = 300, full: Boolean = false) {
        this.seed = seed; r = Random(seed); val died = java.util.Collections.synchronizedList(ArrayList<Throwable>()); val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> died += e }        // on a phone the app would be gone
        fun room(yes: Boolean) = SQLiteDatabase.openDatabase(app.getDatabasePath("grocery.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db -> noRoom(!yes, listOf("item", "receipt", "meta", "planner")) { db.execSQL(it) } }
        try {
            val c = app.container; runBlocking { c.repo.saveRecipe(Recipe(id = "soup", title = "Tomato Soup", servings = 4, ingredients = listOf(Ingredient("a", "6 tomatoes"), Ingredient("b", "1 onion")))); c.repo.addMeal(c.selectedWeek.value.plusDays(1), c.repo.getRecipe("soup")!!, 4) }
            fill(); open(); val first = holds(); if (full) room(false)
            for (n in 1..steps) {
                val began = System.currentTimeMillis()
                try { val d = form(); when { r.nextInt(100) < 4 -> close(); d != null -> tapOn(d); rule.every(isRoot()).size > 1 && r.nextInt(6) == 0 -> { did += "back from the sheet"; rule.sheetBack() }; else -> tapOnPage() }; settle(r.nextLong(20, 900)); look() }
                catch (e: AssertionError) { missed++; if (missed > steps / 3) throw AssertionError("too many things were gone before the finger came: ${did.takeLast(6)}", e) }
                died.firstOrNull()?.let { throw it }; if (System.currentTimeMillis() - began > 20_000) note("one step took ${System.currentTimeMillis() - began} ms")
            }
            if (full) { differ(first, holds(), "although nothing could be written"); room(true) }; close()
            println("RANDOM-TAPS groceries $seed: $steps steps, closed $closings times, ${core.live().size} lines on the list and ${core.state.lines.size} in all, $missed times nothing there; places: " + places.entries.sortedByDescending { it.value }.take(24).joinToString { "${it.key} ${it.value}" })
        } catch (e: Throwable) {
            val own = generateSequence(e) { it.cause }.last(); note("error: $own at " + own.stackTrace.filter { "touchrecipe" in it.className }.take(5).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }); throw AssertionError(told(), e)
        } finally { Thread.setDefaultUncaughtExceptionHandler(usual) }
        assertTrue(told(), found.isEmpty())
    }
    private fun told() = "round $seed found ${found.size}:\n" + found.entries.joinToString("\n") { "${it.key}\n    after ${it.value}" }

    private companion object {
        val ENTRIES = listOf("milk", "2 lbs chicken, 3 eggs", "½ cup sugar", "1 1/2 cups flour", "1 (14 oz) can tomatoes", "0 apples", "-1 bread", "999999999999 lemons", "🍋", "a".repeat(140), "  ", ",,,", "1/0 cup salt", "flour, 2 cups", "milk, milk, MILK", "Grandma’s Kuchen", "3 x 200 g rice", "½", "10 10 10", "12 eggs; butter")
        val TYPED = listOf("oat milk", "3", "0", "-2", "2.5", "1/2", "999999999999", "", " ", "🍋", "12.345678901234567890", "0.000000001", "https://example.com", "example.com", "555 0100", "Aisle 4", "MILK", "b".repeat(300), "2 cups flour\n\n3 eggs", "1..2")
    }
}
