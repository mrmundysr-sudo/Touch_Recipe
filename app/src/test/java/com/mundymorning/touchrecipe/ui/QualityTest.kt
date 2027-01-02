package com.mundymorning.touchrecipe.ui

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.ui.art.ArtManifest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Static checks on the art manifest: every illustrated object is labelled and has a generous touch region. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ManifestTest {
    private val manifest = ArtManifest.parse(File("src/main/assets/art/manifest.json").readText())

    @Test fun everyTargetHasLabelHintAndGenerousTouchRegion() {
        val refWidthDp = 360f; val refHeightDp = refWidthDp / manifest.aspect
        val problems = mutableListOf<String>()
        manifest.pages.values.forEach { p ->
            p.targets.forEach { t ->
                if (t.label.isBlank() || t.hint.isBlank()) problems += "${p.key}/${t.id}: missing label or hint"
                val w = t.hit.w * refWidthDp; val h = t.hit.h * refHeightDp
                if (w < 44f || h < 44f) problems += "${p.key}/${t.id}: touch region ${w.toInt()}x${h.toInt()}dp is below 44dp"
            }
            assertEquals("duplicate target ids on ${p.key}", p.targets.size, p.targets.map { it.id }.toSet().size)
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun hubHasExactlyTheSevenSpecifiedObjects() {
        assertEquals(setOf("stove", "calendar", "new_recipe", "search", "grocery", "drawer", "rolodex"), manifest.page("hub").targets.map { it.id }.toSet())
        assertEquals(setOf("back", "settings", "categories", "backup", "themes", "help", "tools", "print"), manifest.page("drawer").targets.map { it.id }.toSet())
        assertTrue("the drawer itself is decorative, not a target", manifest.page("drawer").targets.none { it.id == "drawer" })
    }

    @Test fun hubObjectsDoNotOverlapEachOther() {
        val hub = manifest.page("hub").targets
        for (a in hub) for (b in hub) if (a.id < b.id) {
            val ox = minOf(a.hit.x + a.hit.w, b.hit.x + b.hit.w) - maxOf(a.hit.x, b.hit.x); val oy = minOf(a.hit.y + a.hit.h, b.hit.y + b.hit.h) - maxOf(a.hit.y, b.hit.y)
            if (ox > 0 && oy > 0) assertTrue("${a.id}/${b.id} overlap too much", ox * oy < 0.25f * minOf(a.hit.w * a.hit.h, b.hit.w * b.hit.h))
        }
    }

    @Test fun orientationIsLockedToPortraitForAnIllustratedLayout() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = ctx.packageManager.getActivityInfo(android.content.ComponentName(ctx, "com.mundymorning.touchrecipe.MainActivity"), 0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, info.screenOrientation)
    }

    @Test fun noStorageLocationOrContactPermissionsAreDeclared() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val perms = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        assertTrue(perms.containsAll(setOf("android.permission.INTERNET", "android.permission.POST_NOTIFICATIONS")))
        // RECORD_AUDIO is declared for optional Cook Mode voice control (DEC-021): it is only requested at runtime, after an explanation, when the person turns voice control on.
        assertTrue(perms.contains("android.permission.RECORD_AUDIO"))
        // CAMERA is for barcode, receipt and coupon scanning (and recipe photos); it is only requested at the moment of use.
        val forbidden = listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA", "ACCESS_FINE_LOCATION", "READ_CONTACTS", "MANAGE_EXTERNAL_STORAGE")
        assertTrue("unexpected permissions: $perms", perms.none { p -> forbidden.any { p.contains(it) } })
    }
}

abstract class ResponsiveBase {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    protected val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    protected fun tour(tag: String) {
        val c = testContainer(ctx)
        val photo = c.photos.saveBytes(jpegBytes())
        runBlocking {
            c.repo.saveRecipe(sampleRecipe("r1", photo = photo, categories = listOf("b_dinner")))
            c.repo.saveRecipe(sampleRecipe("r2", "An extremely long recipe title that goes on and on and on to make sure nothing overflows its card or its page", null).copy(favorite = true, description = "Notes ".repeat(60)))
            val week = c.selectedWeek.value
            c.repo.addMeal(week, c.repo.getRecipe("r1")!!, 4); c.repo.addMeal(week.plusDays(1), c.repo.getRecipe("r2")!!, 12); c.repo.addMeals(listOf(MealEntry(week.toString(), slot = "LUNCH", title = "Soup and bread"))); c.repo.setNote(week, "Grandma is coming at six")
        }
        c.importSession.draft.value = ImportDraft(sampleRecipe("n1", "Draft"), ImportMethod.HTML, Confidence.LOW, listOf(ImportWarning("directions", "Check.")))
        rule.setContent { TouchRecipeRoot(c) }
        rule.assertPage("Kitchen Hub"); rule.shot("${tag}_hub"); inBounds()
        rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitTag("recipe-card:r1"); rule.shot("${tag}_collection"); inBounds()
        rule.openCard("r2"); rule.assertPage("An extremely long recipe title that goes on and on and on to make sure nothing overflows its card or its page"); rule.shot("${tag}_detail_long"); inBounds()
        rule.tapArt("back"); rule.openCard("r1"); rule.assertPage("Spaghetti al Pomodoro"); rule.shot("${tag}_detail"); inBounds()
        rule.tapArt("cook"); rule.waitTag("step-number"); rule.shot("${tag}_cook"); inBounds()
        rule.tapArt("back"); rule.tapArt("back"); rule.backChip(); rule.assertPage("Kitchen Hub")
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.shot("${tag}_import"); inBounds()
        rule.waitTag("waiting-bar"); rule.onNodeWithTag("waiting-bar", useUnmergedTree = true).performClick(); rule.assertPage("Review and save"); rule.shot("${tag}_review"); inBounds()
        rule.tapArt("back"); rule.onNodeWithText("Discard").performClick(); rule.waitTag("message"); rule.shot("${tag}_message"); rule.onNodeWithTag("message").performTouchInput { swipeUp() }; rule.waitForIdle(); rule.onAllNodesWithTag("message").assertCountEquals(0)
        rule.tapArt("back"); rule.tapArt("calendar"); rule.assertPage("Meal Planner"); rule.waitTag("dish:0:DINNER:0"); rule.shot("${tag}_planner"); inBounds()
        rule.onNodeWithTag("add:1:DINNER").performScrollTo(); rule.shot("${tag}_planner_days"); rule.onNodeWithTag("view-month").performScrollTo().performClick(); rule.waitTag("month-grid"); rule.shot("${tag}_planner_month")
        rule.backChip(); rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer"); rule.shot("${tag}_drawer"); inBounds(); nothingUntold(untold); nothingTorn(torn)
    }
    private val untold = ArrayList<String>(); private val torn = ArrayList<String>()
    private val behindTheDrawer = linkedMapOf("settings" to "Settings", "categories" to "Category Management", "backup" to "Backup & Export", "themes" to "Themes", "help" to "Help", "tools" to "Timer & Tools", "print" to "Print & Share")

    /** The seven pages behind the drawer, as they open. */
    protected fun drawerPages(tag: String) {
        val c = testContainer(ctx); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer")
        for ((id, title) in behindTheDrawer) { rule.tapArt(id); rule.assertPage(title); rule.shot("${tag}_$id"); inBounds(); rule.systemBack(); rule.assertPage("Kitchen Junk Drawer") }
        nothingUntold(untold); nothingTorn(torn)
    }

    /** Every painted object answers a finger put on the middle of it, whatever the shape of the screen. */
    protected fun touchEverything() {
        val c = testContainer(ctx); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub")
        fun check(page: String, going: Map<String, String>, back: () -> Unit, here: String) {
            for ((id, title) in going) {
                val box = c.art.manifest.page(page).target(id).box
                val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot; val node = rule.onNodeWithTag("art:$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val hit = c.art.manifest.page(page).target(id).hit
                // where the middle of the object is drawn, worked out from where its touch area lies
                val w = if (node.left > root.left && node.right < root.right) node.width / hit.w else null
                val x = if (w != null) node.left + (box.cx - hit.x) * w else node.center.x
                val h = if (node.top > root.top && node.bottom < root.bottom) node.height / hit.h else null
                val y = if (h != null) node.top + (box.cy - hit.y) * h else node.center.y
                rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(androidx.compose.ui.geometry.Offset(x, y)) }
                rule.assertPage(title); torn += rule.torn(title); back(); rule.assertPage(here)
            }
        }
        check("hub", linkedMapOf("calendar" to "Meal Planner", "new_recipe" to "Import Recipe", "search" to "Recipe Collection", "rolodex" to "Recipe Collection", "drawer" to "Kitchen Junk Drawer"), { rule.systemBack() }, "Kitchen Hub")
        rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer")
        check("drawer", behindTheDrawer, { rule.systemBack() }, "Kitchen Junk Drawer"); nothingTorn(torn)
    }

    /** No illustrated control may be pushed off-screen, and no word broken in the middle. */
    private fun inBounds() {
        val page = rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.PaneTitle)).fetchSemanticsNodes().joinToString { it.config[androidx.compose.ui.semantics.SemanticsProperties.PaneTitle].take(40) }
        untold += rule.untold(page); torn += rule.torn(page)
        val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        rule.onAllNodes(SemanticsMatcher("art target") { true }, useUnmergedTree = true).fetchSemanticsNodes().filter { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("art:") == true }.forEach { n ->
            val b = n.boundsInRoot
            assertTrue("${n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)} escapes the screen: $b vs $root", b.left >= root.left - 1 && b.top >= root.top - 1 && b.right <= root.right + 1 && b.bottom <= root.bottom + 1)
        }
    }
}

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w320dp-h568dp-mdpi")
class SmallScreenTest : ResponsiveBase() { @Test fun tour() = tour("small"); @Test fun touches() = touchEverything() }

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w800dp-h1280dp-xhdpi")
class TabletTest : ResponsiveBase() { @Test fun tour() = tour("tablet"); @Test fun touches() = touchEverything() }

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
class LandscapeTabletTest : ResponsiveBase() { @Test fun touches() = touchEverything() }

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class LargePhoneTest : ResponsiveBase() { @Test fun touches() = touchEverything() }

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w360dp-h800dp-night-xxhdpi")
class DarkModeTest : ResponsiveBase() { @Test fun tour() = tour("dark") }

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi", fontScale = 2.0f)
class LargeFontTest : ResponsiveBase() { @Test fun tour() = tour("font200"); @Test fun drawer() = drawerPages("font200") }
