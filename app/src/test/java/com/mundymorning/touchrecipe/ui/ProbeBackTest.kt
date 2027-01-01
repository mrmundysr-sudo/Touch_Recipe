package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.data.FetchOutcome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Temporary: which page is there when Back comes while a page is still opening? */
@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class ProbeBackTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var c: AppContainer
    private val pie = "https://example.com/pie?x=1"
    private fun panes() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle), useUnmergedTree = true).fetchSemanticsNodes().map { it.config[SemanticsProperties.PaneTitle] }
    private fun tag(t: String) = rule.onAllNodesWithTag(t, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    private fun after(name: String, auto: Boolean, more: () -> String) {
        println("PROBE $name | Back pressed: ${panes()} ${more()}"); if (auto) rule.mainClock.autoAdvance = true
        repeat(30) { i ->
            if (auto) { Thread.sleep(30); ShadowLooper.idleMainLooper(); rule.waitForIdle() } else repeat(3) { rule.tick(16) }
            if (i < 8 || i % 6 == 5) println("PROBE $name | look ${i + 1}: ${panes()} ${more()}")
        }
    }
    private fun scene(name: String, wait: Long, auto: Boolean) {
        c = testContainer(ctx, fetcher = FakeFetcher().apply { pages[pie] = FetchOutcome.Page(LD_PAGE, pie) }, ocr = FakeOcr(), clock = TestClock())
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe")
        rule.tapArt("url"); rule.waitTag("url-field"); rule.onNodeWithTag("url-field").performTextReplacement(pie); rule.waitForIdle()
        rule.mainClock.autoAdvance = false; rule.onNodeWithTag("url-import").performClick()
        val until = System.currentTimeMillis() + 25_000; var ticks = 0; while ("Review and save" !in panes() && System.currentTimeMillis() < until) { rule.tick(16); ticks++; Thread.sleep(2) }
        var gone = 0L; while (gone < wait) { rule.tick(16); gone += 16 }
        val more = { "slip ${tag("waiting-bar")} title ${tag("title-field")} draft ${c.importSession.draft.value?.recipe?.title} dialogs ${rule.onAllNodes(isDialog()).fetchSemanticsNodes().size} words ${rule.onAllNodes(hasText("Leave without saving?")).fetchSemanticsNodes().size}" }
        println("PROBE $name | $ticks ticks, then $gone ms: ${panes()} ${more()} callbacks ${rule.activity.onBackPressedDispatcher.hasEnabledCallbacks()}")
        back(); after(name, auto, more)
    }
    @Test fun a0() = scene("app, 0 ms, clock runs", 0, true)
    @Test fun a0slow() = scene("app, 0 ms, by hand", 0, false)
    @Test fun a48() = scene("app, 48 ms, clock runs", 48, true)
    @Test fun a112() = scene("app, 112 ms, clock runs", 112, true)
    @Test fun a112slow() = scene("app, 112 ms, by hand", 112, false)
    @Test fun a200() = scene("app, 200 ms, clock runs", 200, true)
    @Test fun a600() = scene("app, 600 ms, clock runs", 600, true)

    private fun plain(name: String, wait: Long, own: Boolean) {
        lateinit var nav: NavHostController
        rule.setContent {
            nav = rememberNavController()
            NavHost(nav, "one", enterTransition = { fadeIn(tween(220)) }, exitTransition = { fadeOut(tween(160)) }, popEnterTransition = { fadeIn(tween(220)) }, popExitTransition = { fadeOut(tween(160)) }) {
                composable("one") { Box(Modifier.fillMaxSize().semantics { paneTitle = "one" }) { Text("one") } }
                composable("two") { Box(Modifier.fillMaxSize().semantics { paneTitle = "two" }) { Text("two") }; if (own) BackHandler { nav.popBackStack() } }
            }
        }
        rule.waitForIdle(); rule.mainClock.autoAdvance = false; rule.runOnUiThread { nav.navigate("two") }
        var ticks = 0; while ("two" !in panes() && ticks < 200) { rule.tick(16); ticks++ }
        var gone = 0L; while (gone < wait) { rule.tick(16); gone += 16 }
        val more = { "at ${nav.currentDestination?.route}, visible ${nav.visibleEntries.value.map { it.destination.route + ":" + it.lifecycle.currentState }}" }
        println("PROBE $name | $ticks ticks, then $gone ms: ${panes()} ${more()}"); back(); after(name, true, more)
    }
    @Test fun p0() = plain("library alone, 0 ms", 0, true)
    @Test fun p0host() = plain("library alone, 0 ms, its own Back", 0, false)
    @Test fun p96() = plain("library alone, 96 ms", 96, true)
}
