package com.mundymorning.touchrecipe.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the planner and its sheets with a full week, saved under build/screens for layout review. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class PlannerShotsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun tap(tag: String, scroll: Boolean = false) {
        rule.waitTag(tag); val n = rule.onAllNodesWithTag(tag)[0]; if (scroll) n.performScrollTo()
        n.performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
    }

    private fun sheetShot(name: String) {
        rule.mainClock.advanceTimeBy(2000); rule.waitForIdle()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        // Sheets live in their own window, which the activity's screenshot doesn't include.
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val image = android.graphics.Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(image))
        java.io.File("build/screens").mkdirs()
        java.io.File("build/screens/$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tour(prefix: String, mode: ThemeMode) {
        val c = testContainer(ApplicationProvider.getApplicationContext<Context>())
        c.prefs.setTheme(mode); c.prefs.setGlowGuide(false)
        val photo = c.photos.saveBytes(jpegBytes())
        val week = c.selectedWeek.value
        runBlocking {
            val pasta = c.repo.saveRecipe(sampleRecipe("r1", photo = photo))
            val stew = c.repo.saveRecipe(sampleRecipe("r2", "Slow-Simmered Lentil and Root Vegetable Stew"))
            c.repo.addMeals(listOf(MealEntry(week.toString(), slot = "BREAKFAST", title = "Yogurt and berries")))
            c.repo.addMeal(week, pasta, 4, MealSlot.DINNER); c.repo.addMeal(week, stew, 6, MealSlot.LUNCH)
            c.repo.addMeals(listOf(MealEntry(week.toString(), title = "Garlic bread", course = "SIDE"), MealEntry(week.toString(), title = "Lemon tart", course = "DESSERT")))
            c.repo.addMeal(week.plusDays(2), stew, 4)
            c.repo.setNote(week, "Grandma is coming at six")
        }
        rule.setContent { TouchRecipeRoot(c) }
        rule.tapArt("calendar"); rule.assertPage("Meal Planner")
        rule.waitTag("dish:2:DINNER:0"); Thread.sleep(600); rule.waitForIdle()
        rule.shot("${prefix}_week")
        rule.onNodeWithTag("note:0").performScrollTo(); rule.shot("${prefix}_day")
        tap("add:1:DINNER", scroll = true); tap("pick:r1"); sheetShot("${prefix}_add")
        tap("add-go"); rule.waitTag("dish:1:DINNER:0")
        tap("view-month", scroll = true); rule.waitTag("month-grid"); rule.onNodeWithTag("month-grid").performScrollTo(); rule.shot("${prefix}_month")
        tap("view-week", scroll = true)
        rule.onAllNodesWithContentDescription("Options for Garlic bread")[0].performScrollTo().performClick(); rule.waitTag("dish-cooked"); sheetShot("${prefix}_dish")
    }

    private fun open(): Unit {
        val c = testContainer(ApplicationProvider.getApplicationContext<Context>())
        c.prefs.setGlowGuide(false)
        runBlocking { c.repo.addMeal(c.selectedWeek.value.plusDays(6), c.repo.saveRecipe(sampleRecipe("r1")), 4) }
        rule.setContent { TouchRecipeRoot(c) }
        rule.tapArt("calendar"); rule.assertPage("Meal Planner"); rule.waitTag("dish:6:DINNER:0")
    }
    private fun weekMenu() { rule.onNodeWithContentDescription("Week options").performScrollTo().performClick(); rule.waitTag("week-autofill") }

    @Test fun menuSheet() { open(); weekMenu(); sheetShot("plan_menu") }
    @Test fun shopSheet() { open(); tap("plan-shop"); rule.waitTag("shop-go"); sheetShot("plan_shop") }
    @Test fun fillSheet() { open(); weekMenu(); tap("week-autofill", scroll = true); rule.waitTag("fill-go"); sheetShot("plan_fill") }
    @Test fun remindersSheet() { open(); weekMenu(); tap("week-reminders", scroll = true); rule.waitTag("remind:DINNER"); tap("remind:DINNER", scroll = true); rule.waitTag("remind-time:DINNER"); sheetShot("plan_reminders") }

    @Test fun light() = tour("plan_light", ThemeMode.LIGHT)
    @Test fun dark() = tour("plan_dark", ThemeMode.DARK)
}

