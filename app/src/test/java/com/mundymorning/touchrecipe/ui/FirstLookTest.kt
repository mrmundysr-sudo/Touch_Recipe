package com.mundymorning.touchrecipe.ui

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.book.BookMaker
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.data.AppDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * What a page says before all of it has been read. Recipes, plan, notes and cookbooks come from the database side by side and in any order; here one of
 * them is made to come last, on purpose. Until then a page may be silent, but it may not say what is not so: "Deleted recipe" for a dish that is there,
 * "Everything is backed up" before anybody has counted. On a phone such words stood there only for a moment, and were found in pictures of tests that had passed.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class FirstLookTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val clock = TestClock(); private lateinit var c: AppContainer; private lateinit var today: LocalDate

    /** The table that takes its time, and the tables that have been read since it was chosen. */
    @Volatile private var late: String? = null
    private val read: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private fun database(): AppDatabase = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().setQueryCallback(RoomDatabase.QueryCallback { sql, _ ->
        val table = sql.substringAfter("FROM ", "").substringBefore(' '); val until = System.currentTimeMillis() + 20_000
        while (table == late && Looper.myLooper() != Looper.getMainLooper() && System.currentTimeMillis() < until) Thread.sleep(2)
        read += table
    }) { it.run() }.build()

    /** While [look] looks, the [table] has not been read yet and everything in [others] has. */
    private fun before(table: String, vararg others: String, open: () -> Unit, look: () -> Unit) {
        read.clear(); late = table
        try { open(); rule.waitUntil(20_000) { ShadowLooper.idleMainLooper(); read.containsAll(others.toList()) }; settle(); look() } finally { late = null }
    }
    /** Time for what was read to reach the page. */
    private fun settle() = repeat(30) { Thread.sleep(10); ShadowLooper.idleMainLooper(); rule.waitForIdle() }

    /** As a screen reader finds it: what only keeps a place, unseen, is not among it. */
    private fun saying(words: String) = rule.onAllNodes(hasText(words, substring = true, ignoreCase = true) or hasContentDescription(words, substring = true, ignoreCase = true)).fetchSemanticsNodes().size
    private fun nobodySays(vararg words: String) = words.forEach { assertEquals("“$it” before $late has been read", 0, saying(it)) }
    private fun press(tag: String) { rule.waitTag(tag); rule.onAllNodesWithTag(tag)[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun drawer(id: String, page: String) { rule.tapArt("drawer"); rule.tapArt(id); rule.assertPage(page) }
    private fun home() { while (rule.onAllNodes(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.PaneTitle, "Kitchen Hub")).fetchSemanticsNodes().isEmpty()) rule.systemBack(); rule.assertPage("Kitchen Hub") }

    /** Dinner today and yesterday, a note for later in the week, one recipe for a holiday that is near, and a cookbook. */
    private fun start() {
        c = testContainer(ctx, clock = clock, db = database()); today = Instant.ofEpochMilli(clock.now).atZone(ZoneId.systemDefault()).toLocalDate()
        c.selectedWeek.value = Planner.weekStart(today)
        runBlocking {
            val pasta = c.repo.saveRecipe(sampleRecipe()); val cake = c.repo.saveRecipe(sampleRecipe("r2", "Lemon Cake")); c.repo.saveRecipe(sampleRecipe("r3", "Thanksgiving Stuffing"))
            c.repo.addMeal(today, pasta, 4); c.repo.addMeal(today.minusDays(1), cake, 4); c.repo.setNote(today.plusDays(2), "Grandma is coming at six")
            c.repo.saveCookbook(BookMaker.draft(listOf(pasta, cake), "The Rose Family Table"))
        }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.waitTag("counter-note"); settle()
    }

    @Test fun theMealPlanIsSilentUntilItKnowsItsDishes() {
        start(); val at = ChronoUnit.DAYS.between(c.selectedWeek.value, today)
        for ((table, others) in listOf("recipes" to arrayOf("meals", "day_notes"), "meals" to arrayOf("recipes", "day_notes"), "day_notes" to arrayOf("recipes", "meals"))) {
            before(table, *others, open = { rule.tapArt("calendar"); rule.assertPage("Meal Planner") }) {
                nobodySays("Deleted recipe", "Nothing planned", "What’s for", "Grocery List"); rule.onAllNodesWithTag("plan-shop").assertCountEquals(0)
                if (table != "day_notes") { press("view-month"); rule.waitTag("month-grid"); settle(); nobodySays("Deleted recipe", "nothing planned"); press("view-week") }
            }
            rule.waitTag("dish:$at:DINNER:0"); rule.waitText("Add to Grocery List · 2 recipes"); rule.waitText("What’s for dinner?"); rule.waitText("Grandma is coming at six")
            assertTrue("yesterday, folded", saying("Lemon Cake") > 0); assertEquals(0, saying("Deleted recipe"))
            press("view-month"); rule.waitText("2 days planned this month"); press("view-week"); home()
        }
    }

    /** What lies on the counter is chosen from the whole day. Chosen from a part of it, Thanksgiving would stand there for a moment and then make room for tonight's dinner. */
    @Test fun theKitchenChoosesItsNoteWhenItKnowsTheDay() {
        start()
        for ((table, others) in listOf("meals" to arrayOf("recipes", "cook_state"), "cook_state" to arrayOf("recipes", "meals"), "recipes" to arrayOf("meals", "cook_state"))) {
            rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer")
            before(table, *others, open = { home() }) { rule.onAllNodesWithTag("counter-note").assertCountEquals(0) }
            rule.waitTag("counter-note"); settle(); assertTrue(saying("Spaghetti al Pomodoro") > 0); assertEquals(0, saying("Thanksgiving"))
        }
    }

    @Test fun printAndShareKnowsRecipesAndBooksBeforeItSpeaks() {
        start()
        before("recipes", "cookbooks", open = { drawer("print", "Print & Share") }) { nobodySays("Save a recipe first") }
        rule.waitTag("print-pick:r1"); assertEquals(0, saying("Save a recipe first")); home()
        before("cookbooks", "recipes", open = { drawer("print", "Print & Share") }) { nobodySays("Make a cookbook"); rule.onAllNodesWithTag("cookbooks").assertCountEquals(0) }
        rule.waitText("Open your cookbook"); rule.onNodeWithTag("cookbooks").assertIsEnabled()
    }

    @Test fun theBackupPageCountsBeforeItPromises() {
        start(); c.prefs.recordBackup(clock.now, 3); clock.now += 60_000; runBlocking { c.repo.saveRecipe(sampleRecipe("r2", "Lemon Cake with Icing")) }
        before("recipes", open = { drawer("backup", "Backup & Export") }) {
            nobodySays("Everything is backed up", "Not backed up yet", "since your last backup"); rule.onNodeWithTag("backup-export").assertIsNotEnabled()
        }
        rule.waitText("1 recipe changed since your last backup")
        // from the moment a new backup is made the page says so, without asking the database again
        clock.now += 60_000
        before("recipes", open = { rule.runOnUiThread { c.prefs.recordBackup(clock.now, 3) } }) { nobodySays("since your last backup"); assertEquals(1, saying("Everything is backed up")) }
    }
}
