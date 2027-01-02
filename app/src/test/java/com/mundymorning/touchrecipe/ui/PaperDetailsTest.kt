package com.mundymorning.touchrecipe.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.ui.art.ArtPlace
import com.mundymorning.touchrecipe.ui.art.BARE_TOP
import com.mundymorning.touchrecipe.ui.screens.momentInside
import com.mundymorning.touchrecipe.ui.screens.momentText
import com.mundymorning.touchrecipe.ui.art.Excerpt
import com.mundymorning.touchrecipe.ui.art.FactLine
import com.mundymorning.touchrecipe.ui.art.Handwritten
import com.mundymorning.touchrecipe.ui.art.beginnings
import com.mundymorning.touchrecipe.ui.art.drawArtPage
import com.mundymorning.touchrecipe.ui.art.shorter
import com.mundymorning.touchrecipe.ui.art.wholeWords
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Small things about the pages that were wrong once and are easily broken again: seen on a phone, so checked here. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class PaperDetailsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var c: AppContainer
    private val clock = TestClock()
    private fun start(r: Recipe = sampleRecipe()) { c = testContainer(ctx, clock = clock); runBlocking { c.repo.saveRecipe(r) }; rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub") }
    private fun open() { rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.openCard("r1"); rule.assertPage("Spaghetti al Pomodoro") }
    private fun boundsOf(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** A word wider than its place is drawn smaller. Nothing that people write gets too small to read that way: a web address as a name goes on in the next line, and a long line ends earlier. */
    @Test fun wordsAreDrawnSmallerButNeverTiny() {
        val from = "From my grandmother Rose, who had it from her neighbor in Ohio and cooked it every Sunday"
        rule.setContent { com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme { Column(Modifier.width(150.dp)) {
            androidx.compose.material3.Text("Worcestershire", Modifier.wholeWords().testTag("word"), fontSize = 36.sp, lineHeight = 44.sp)
            androidx.compose.material3.Text("www." + "grandmasfavoriterecipes".repeat(6), Modifier.wholeWords().testTag("endless"), fontSize = 28.sp, lineHeight = 34.sp)
            Handwritten("From Uncle Tony", Modifier.testTag("plain"), size = 20.sp, maxLines = 1)
            Handwritten("From Uncle Tony", Modifier.wholeWords(line = true, least = 0.6f).testTag("short"), size = 20.sp, maxLines = 1)
            Handwritten(from, Modifier.wholeWords(line = true, least = 0.6f).testTag("long"), size = 20.sp, maxLines = 1)
        } } }
        fun high(tag: String) = boundsOf(tag).also { assertTrue("$tag stays in its place: $it", it.width <= rule.density.run { 151.dp.toPx() }) }.height / rule.density.density
        assertTrue("one line, drawn smaller: ${high("word")}", high("word") in 26f..39f)
        assertTrue("several lines in their own size: ${high("endless")}", high("endless") > 4 * 33f)
        assertEquals("what fits keeps its size", high("plain"), high("short"), 0.1f)
        assertEquals("one line, not smaller than that", high("plain") * 0.6f, high("long"), 0.7f); rule.onNodeWithTag("long", useUnmergedTree = true).assertTextEquals(from)   // a screen reader still reads all of it
    }

    /** A row ends between two facts, never inside one; the next row starts at the edge, and the dot between the two is gone. */
    @Test fun factsStayInOnePiece() {
        val facts = listOf("Prep 20 min", "Cook 3 hr 20 min", "Total 3 hr 40 min", "Serves 6"); var wide by mutableStateOf(1000)
        rule.setContent { com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(wide.dp)) { FactLine(facts, androidx.compose.ui.Modifier.testTag("facts")) } } }
        fun rows(): List<List<String>> { rule.waitForIdle(); return facts.map { it to rule.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }.groupBy { it.second.top }.toSortedMap().values.map { row -> assertEquals("a row starts at the edge", 0f, row.minOf { it.second.left }, 1f); row.map { it.first } } }
        assertEquals("one row when there is room", listOf(facts), rows())
        wide = 300; val two = rows(); assertEquals(facts, two.flatten()); assertTrue("$two", two.size == 2 && two.all { it.isNotEmpty() })
        wide = 90; assertEquals("one below the other when it is narrow", facts.size, rows().size)
    }

    /** On the slip of paper in the kitchen there is one row beside the handwriting: whole facts, or nothing. */
    @Test fun oneRowHoldsWholeFactsOnly() {
        val facts = listOf("1:02:05 left", "Step 3 of 7"); var wide by mutableStateOf(400)
        rule.setContent { com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(wide.dp)) { FactLine(facts, androidx.compose.ui.Modifier.testTag("facts"), rows = 1) } } }
        fun seen() = facts.filter { rule.waitForIdle(); rule.onNodeWithText(it, useUnmergedTree = true).isDisplayed() }
        assertEquals(facts, seen()); wide = 130; assertEquals(facts.take(1), seen()); wide = 40; assertEquals(emptyList<String>(), seen())
    }

    @Test fun aPrintedTitleIsSetInLinesOfAboutTheSameLength() {
        val faces = com.mundymorning.touchrecipe.print.Faces(ctx)
        for ((title, wide) in listOf("The Rose Family Table" to 330f, "Sunday Pot Roast" to 250f, "Grandma Rose’s Molasses Cookies" to 520f, "Our Family Cookbook" to 300f)) {
            val words = com.mundymorning.touchrecipe.print.Words(title, faces.display(46f), wide, 52f, align = android.text.Layout.Alignment.ALIGN_CENTER, whole = true); val l = words.layout
            assertTrue("$title takes ${words.lines} lines", words.lines in 2..3)
            val lines = (0 until l.lineCount).map { title.substring(l.getLineStart(it), l.getLineVisibleEnd(it)) }; val long = (0 until l.lineCount).map { l.getLineMax(it) }
            assertEquals("no word is broken", title, lines.joinToString(" ") { it.trim() })
            // no other way of breaking it in as many lines has a shorter longest line
            val w = title.split(' '); fun wide(a: Int, b: Int) = faces.display(46f).paint.measureText(w.subList(a, b).joinToString(" "))
            val best = if (l.lineCount == 2) (1 until w.size).minOf { maxOf(wide(0, it), wide(it, w.size)) } else (1 until w.size - 1).minOf { a -> (a + 1 until w.size).minOf { b -> maxOf(wide(0, a), wide(a, b), wide(b, w.size)) } }
            assertTrue("$lines: ${long.max()} instead of $best", long.max() <= best + 32f)
        }
    }

    /** A recipe forgotten on the counter must not empty the battery overnight. */
    @Test fun theScreenMaySleepAnHourAfterTheLastUse() {
        var on by mutableStateOf(true); var touched by mutableIntStateOf(0); lateinit var view: android.view.View
        rule.setContent { view = androidx.compose.ui.platform.LocalView.current; com.mundymorning.touchrecipe.ui.screens.AwakeWhileUsed(on, touched) }
        val hour = com.mundymorning.touchrecipe.ui.screens.AWAKE_MS
        fun after(ms: Long, want: Boolean, why: String) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle(); assertEquals(why, want, view.keepScreenOn) }
        after(0, true, "on while cooking"); after(hour - 5_000, true, "still on after 59 minutes")
        touched++; after(hour - 5_000, true, "a touch starts the hour again"); after(6_000, false, "left alone for an hour")
        touched++; after(100, true, "and on again with the next touch"); on = false; after(100, false, "switched off in the settings")
    }

    /** "Deleted today, 3:41 PM", but never "Deleted december 24". */
    @Test fun aMomentReadsRightInsideASentence() {
        fun at(d: java.time.LocalDate) = d.atTime(9, 5).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = java.time.LocalDate.now()
        assertTrue(momentInside(at(java.time.LocalDate.of(2024, 12, 24))).startsWith("December\u00A024, 2024, 9:05")); assertTrue(momentInside(at(now)).startsWith("today, 9:05"))
        assertTrue(momentInside(at(now.minusDays(1))).startsWith("yesterday, 9:05")); assertTrue(momentText(at(now)).startsWith("Today, 9:05"))
    }

    @Test fun aPreviewEndsAfterAWholeWordAndIsStillReadOutInFull() {
        assertEquals(listOf("Brown the beef, then the…", "Brown the beef, then…", "Brown the beef…", "Brown the…", "Brown…"), shorter("Brown the beef, then the oni").toList()); assertEquals("no full stop before the dots", "Never lift the lid…", shorter("Never lift the lid. When").first()); assertTrue(shorter("Antidisestablishmentarianism").toList().isEmpty())
        assertEquals("a line that ends with a word keeps it", listOf("Spaghetti al…", "Spaghetti…"), beginnings("Spaghetti al Pomodoro", 12).toList()); assertEquals("a cut word goes", listOf("Spaghetti al…", "Spaghetti…"), beginnings("Spaghetti al Pomodoro", 17).toList())
        val words = "Brown the beef well on every side, then lift it out and let the onions take on the colour that is left in the pot."
        rule.setContent { Column { Excerpt(words, 2, TextStyle(fontSize = 16.sp, lineHeight = 20.sp), Modifier.width(220.dp).testTag("two")); Excerpt("Short.", 2, TextStyle(fontSize = 16.sp, lineHeight = 20.sp), Modifier.testTag("one"))
            for (h in listOf(65, 12)) Column(Modifier.height(h.dp).width(220.dp)) { Excerpt(words, 9, TextStyle(fontSize = 16.sp, lineHeight = 20.sp), Modifier.testTag("in$h")) } } }
        val line = 20 * ctx.resources.displayMetrics.density; assertEquals("as many whole lines as there is room for", 3, Math.round(boundsOf("in65").height / line)); assertEquals("no half lines", 0f, boundsOf("in12").height)
        assertEquals(words, rule.onNodeWithTag("two").fetchSemanticsNode().config[SemanticsProperties.Text].single().text)
        rule.onNodeWithTag("two").assertHeightIsAtLeast(38.dp); assertTrue(boundsOf("two").height <= 44 * ctx.resources.displayMetrics.density); assertTrue(boundsOf("one").height <= 24 * ctx.resources.displayMetrics.density)
    }

    /** "You copied a web address" and "Still being written" are offers. They may never cover one of the ways a recipe can come in. */
    private fun theSlipIsClear() {
        start(); rule.runOnUiThread { c.importSession.draft.value = ImportDraft(Recipe(title = "Porch Lemonade with a Name That Goes On", ingredients = listOf(Ingredient(text = "6 lemons"))), ImportMethod.JSON_LD, Confidence.HIGH) }
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); val slip = boundsOf("waiting-bar"); val page = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("the slip is cut off: $slip in $page", slip.top >= page.top && slip.bottom <= page.bottom)
        for (way in listOf("back", "url", "text", "scan", "file", "share", "browse")) { val b = boundsOf("art:$way"); assertFalse("the slip ($slip) lies on $way ($b)", slip.overlaps(b)) }
        rule.tapArt("text"); rule.waitTag("write-blank")
    }
    @Test fun theSlipLeavesEveryWayInFree() = theSlipIsClear()
    @Test @Config(qualifiers = "w320dp-h568dp-mdpi") fun theSlipLeavesEveryWayInFreeOnASmallPhone() = theSlipIsClear()
    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi") fun theSlipLeavesEveryWayInFreeOnATablet() = theSlipIsClear()

    /** On a wide tablet the recipe lies open like a cookbook: what is needed stays in view while the steps move. */
    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi") fun onAWideTabletTheIngredientsStayBesideTheSteps() {
        start(); runBlocking { c.repo.editRecipe("r1") { r -> r.copy(directions = (1..20).map { Direction("w$it", "Step number $it goes on for a while, so that this page has to move to show it.") }) } }
        open(); rule.waitTag("ingredient-page"); rule.onNodeWithTag("ingredient:i1").assertIsDisplayed(); rule.onNodeWithTag("direction:w1").assertExists()
        rule.shot("wide_recipe"); rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("direction:w20")); rule.onNodeWithTag("direction:w20").assertIsDisplayed(); rule.onNodeWithTag("ingredient:i1").assertIsDisplayed()
        rule.shot("wide_recipe_steps"); val was = rule.textOf("servings-value"); rule.tapArt("serv_inc"); assertNotEquals(was, rule.textOf("servings-value"))
        rule.onNodeWithTag("ingredient:i1").performClick(); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); runBlocking { c.repo.getRecipe("r1") }!!.ingredients[0].checked }
    }

    @Test fun anEditSheetThatIsSwipedAwayAsksBeforeAnythingIsLost() {
        start(); open(); rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("edit-ingredients")); rule.clickTag("edit-ingredients"); rule.waitTag("editor-rows")
        val row = hasSetTextAction() and hasText("1 lb spaghetti"); rule.onNode(row).performTextReplacement("2 lb rigatoni"); rule.waitForIdle()
        rule.sheetBack(); rule.waitText("Save your changes?"); rule.onNodeWithText("Keep editing").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction() and hasText("2 lb rigatoni")).assertExists()
        rule.onAllNodesWithText("Ingredients", useUnmergedTree = true).onLast().performTouchInput { swipeDown(startY = 0f, endY = 1800f, durationMillis = 120) }; rule.waitText("Save your changes?")
        rule.onAllNodesWithText("Save").onLast().performClick(); rule.waitForIdle()
        rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); runBlocking { c.repo.getRecipe("r1") }!!.ingredients[0].text == "2 lb rigatoni" }; assertEquals(5, runBlocking { c.repo.getRecipe("r1") }!!.ingredients.size)
    }

    /** Many compare the lines with a page in their browser, and a browser can take all the memory of a small phone. */
    @Test fun linesBeingEditedAreStillThereAfterAndroidClosedTheApp() {
        c = testContainer(ctx, clock = clock); runBlocking { c.repo.saveRecipe(sampleRecipe()) }; val app = androidx.compose.ui.test.junit4.StateRestorationTester(rule); app.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub")
        open(); rule.onNodeWithTag("ingredient-list").performScrollToNode(hasTestTag("edit-ingredients")); rule.clickTag("edit-ingredients"); rule.waitTag("editor-rows")
        rule.onNode(hasSetTextAction() and hasText("1 lb spaghetti")).performTextReplacement("2 lb rigatoni"); rule.waitForIdle(); app.emulateSavedInstanceStateRestore(); rule.waitTag("editor-rows")
        rule.onNode(hasSetTextAction() and hasText("2 lb rigatoni")).assertExists(); assertEquals("nothing is saved by itself", "1 lb spaghetti", runBlocking { c.repo.getRecipe("r1") }!!.ingredients[0].text)
        rule.onAllNodesWithText("Save").onLast().performClick(); rule.waitUntil(10000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); runBlocking { c.repo.getRecipe("r1") }!!.ingredients[0].text == "2 lb rigatoni" }; assertEquals(5, runBlocking { c.repo.getRecipe("r1") }!!.ingredients.size)
    }

    @Test fun theTimerFollowsTheTimeWrittenInAStep() {
        val r = sampleRecipe().let { it.copy(directions = it.directions.mapIndexed { i, d -> if (i == 1) d.copy(timerSeconds = 777, image = "sauce.jpg") else d }) }
        fun edited(f: (EditRow) -> EditRow) = r.withDirectionRows(r.directionRows().map(f)).directions
        assertEquals("nothing was changed", r.directions, edited { it })
        edited { if (it.id == "d1") it.copy(text = "Boil the spaghetti for 12 minutes.") else it }.let { assertEquals(720, it[0].timerSeconds); assertEquals("a time set by hand stays while the words do", 777, it[1].timerSeconds) }
        edited { if (it.id == "d2") it.copy(text = "Warm the oil and stir everything in.") else it }.let { assertNull("no time in the step any more, so no timer", it[1].timerSeconds); assertEquals("sauce.jpg", it[1].image) }
        assertNull("a section title has no timer", edited { if (it.id == "d1") it.copy(header = true) else it }[0].timerSeconds)
    }

    /** With Android's largest letters the buttons used to push the step itself off the page, the one thing a cook has to read. Another pot on the stove must not take its room either. */
    private fun theStepHasRoom(name: String, least: Int) {
        start(); open(); rule.tapArt("cook"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro"); rule.waitTag("step-text"); val dp = ctx.resources.displayMetrics.density
        fun room() = boundsOf("step-paper").height / dp
        assertTrue("the first step has ${room()} dp", room() >= least); assertEquals("09:00", rule.textOf("clock-face")); val row = listOf("timer-change", "timer-button", "audio-play", "audio-repeat", "voice-toggle").map(::boundsOf)
        assertTrue("$row", row.zipWithNext().all { (a, b) -> a.right <= b.left + 1 } && row.last().right <= ctx.resources.displayMetrics.widthPixels); rule.shot("page_cook_$name")
        rule.clickTag("timer-button"); rule.waitText("Timer alerts"); rule.onNodeWithText("Not now").performClick(); rule.waitForIdle(); rule.onNodeWithTag("timer-button").assertContentDescriptionEquals("Pause timer"); clock.now += 1000; rule.onNodeWithTag("timer-button").performClick()
        repeat(2) { rule.tapArt("next") }; rule.waitTag("timer-add"); rule.shot("page_cook_${name}_last"); rule.onNodeWithTag("art:next").assertContentDescriptionEquals("Finish cooking"); assertTrue("the last step has ${room()} dp", room() >= least); assertTrue("its words are there", boundsOf("step-text").height > 30 * dp)
        rule.tapArt("prev"); rule.waitTag("clock-face"); assertEquals("15:00", rule.textOf("clock-face")); assertTrue("beside a timer of its own and another pot the step has ${room()} dp", room() >= least)
        val pot = boundsOf("other-timer:0"); val list = boundsOf("cook-scroll"); assertTrue("the other pot ($pot) stands between the buttons (${boundsOf("art:next")}) and the list ($list)", pot.height >= 44 * dp && pot.top >= boundsOf("art:next").bottom && pot.bottom <= list.top && list.height > 90 * dp)
        rule.onNodeWithTag("other-timer:0").assertIsDisplayed().assertContentDescriptionEquals("Step 1 timer, 08:59 left, paused"); rule.shot("page_cook_${name}_pots"); nothingUntold(rule.untold("Cooking beside another pot, $name"))
        rule.tapArt("next"); rule.tapArt("next"); rule.waitText("All steps done")
    }
    @Test @Config(fontScale = 2.0f) fun atTheLargestTextTheStepBeingCookedKeepsItsRoom() = theStepHasRoom("largest", 170)
    @Test @Config(fontScale = 1.3f) fun atLargeTextTheStepBeingCookedKeepsItsRoom() = theStepHasRoom("large", 170)
    @Test @Config(fontScale = 2.0f, qualifiers = "w320dp-h568dp-xhdpi") fun onASmallPhoneWithTheLargestTextTheStepCanBeRead() = theStepHasRoom("largest_small", 90)

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onASmallPhoneTheStepBeingCookedKeepsItsRoom() = theStepHasRoom("small", 78)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun onAShortPhoneTheStepBeingCookedKeepsItsRoom() = theStepHasRoom("short", 115)

    /** Many phones are 360 dp wide, narrower than the one these pages were drawn on: nothing may drop to a second line there. */
    @Test @Config(qualifiers = "w360dp-h800dp-xxhdpi") fun onANarrowPhoneButtonsAndMealsStayOnOneLine() {
        start(); val dp = ctx.resources.displayMetrics.density; open(); rule.tapArt("cook"); rule.assertPage("Cook Mode: Spaghetti al Pomodoro"); rule.waitTag("timer-button")
        assertTrue("the timer's button is ${boundsOf("timer-button").height / dp} dp high", boundsOf("timer-button").height <= 56 * dp); rule.onNodeWithText("Start timer").assertIsDisplayed()
        rule.tapArt("back"); rule.tapArt("back"); rule.backChip(); rule.assertPage("Kitchen Hub"); rule.runOnIdle { runBlocking<Unit> { c.repo.addMeals(listOf(MealEntry(c.selectedWeek.value.plusDays(1).toString(), slot = MealSlot.LUNCH.name, title = "Soup and bread"))) } }
        rule.tapArt("calendar"); rule.assertPage("Meal Planner"); rule.waitTag("add:1:DINNER"); rule.onNodeWithTag("planner-list").performScrollToNode(hasTestTag("add:1:DINNER")); rule.waitForIdle()
        assertEquals("breakfast, lunch and dinner side by side", 1, listOf("BREAKFAST", "LUNCH", "DINNER").map { boundsOf("add:1:$it").top.toInt() }.distinct().size); rule.shot("page_planner_360")
    }

    /** Websites tell a long story before the recipe: its beginning is shown, and the times, the servings and the ingredients stay close. What a family wrote in a few lines is never folded. */
    @Test fun aLongIntroductionIsFoldedAndOpensWithATap() {
        val tale = "The first time I made this was on a rainy Tuesday. ".repeat(14).trim(); start(sampleRecipe().copy(description = tale)); open(); rule.waitTag("introduction-more"); val folded = boundsOf("introduction").height
        rule.shot("page_introduction"); rule.onNodeWithText("Read more", useUnmergedTree = true).assertIsDisplayed(); rule.clickTag("introduction-more"); rule.onNodeWithTag("introduction-more").assertDoesNotExist(); assertTrue("$folded, then ${boundsOf("introduction").height}", boundsOf("introduction").height > folded * 1.8f)
    }
    @Test fun aShortIntroductionIsShownWhole() {
        start(sampleRecipe().copy(description = "Our Sunday dinner since I can remember. Grandpa grated the cheese and nobody was allowed to help him. It tastes best on the second day.")); open(); rule.waitTag("introduction"); rule.onNodeWithTag("introduction-more").assertDoesNotExist()
    }

    @Test fun theMenuOfARecipeBeginsWithFourTilesSideBySide() {
        start(); open(); rule.clickTag("detail-more"); val tiles = listOf("detail-plan", "detail-send", "detail-print").map { rule.waitTag(it); boundsOf(it) }
        assertEquals(1, tiles.map { it.top.toInt() }.distinct().size); assertTrue(tiles.zipWithNext().all { (a, b) -> a.right <= b.left }); assertTrue(tiles.all { it.width >= 60 * ctx.resources.displayMetrics.density })
    }
    @Test @Config(fontScale = 1.6f) fun atLargeTextTheTilesBecomeAList() {
        start(); open(); rule.clickTag("detail-more"); val rows = listOf("detail-plan", "detail-send", "detail-print").map { rule.waitTag(it); boundsOf(it) }
        assertTrue(rows.zipWithNext().all { (a, b) -> a.bottom <= b.top + 1 }); assertEquals(1, rows.map { it.left.toInt() }.distinct().size)
    }

    /** The rows of a painting that are drawn out behind the clock hold no lettering and not even the tip of a leaf: in the shipped pictures, not in an invented one. */
    @Test fun theRowsBehindTheClockAreBackgroundInEveryPainting() {
        for (page in listOf("splash", "hub", "drawer", "import")) {
            val b = ctx.assets.open("art/$page/clean.webp").use { android.graphics.BitmapFactory.decodeStream(it) }; val px = IntArray(b.width)
            for (y in 0..(b.height * BARE_TOP).toInt()) {   // and one row more, because a picture is drawn smoothly
                b.getPixels(px, 0, b.width, 0, y, b.width, 1); val light = px.map { ((it shr 16 and 255) + (it shr 8 and 255) + (it and 255)) / 3 }
                light.forEachIndexed { x, l -> val near = light.subList(maxOf(0, x - 20), minOf(light.size, x + 21)).sorted(); assertTrue("something painted in $page, row $y, column $x", near[near.size / 2] - l < 120) }
            }
        }
    }

    /** On a phone with a tall edge at the top a painted page begins lower. What lies above it goes on as background: a logo or a button must never show a second time, upside down. */
    @Test fun aboveAPaintedPageNothingShowsTwice() {
        val picture = android.graphics.Bitmap.createBitmap(100, 1870, android.graphics.Bitmap.Config.ARGB_8888); val drawn = android.graphics.Canvas(picture)
        drawn.drawColor(0xFF2E7D32.toInt()); drawn.drawRect(0f, 24f, 100f, 90f, android.graphics.Paint().apply { color = 0xFFD32F2F.toInt() })          // background, and lettering that begins 24 rows down
        val img = picture.asImageBitmap()
        val out = androidx.compose.ui.graphics.ImageBitmap(100, 400); val scope = androidx.compose.ui.graphics.drawscope.CanvasDrawScope()
        scope.draw(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(out), androidx.compose.ui.geometry.Size(100f, 400f)) {
            drawArtPage(img, null, ArtPlace(0f, 120f, 100f, 1870f))
        }
        val seen = IntArray(400); out.readPixels(seen, 50, 0, 1, 400)
        for (y in 0 until 140) assertEquals("row $y is background", 0xFF2E7D32.toInt(), seen[y]); assertEquals("and the lettering is where it belongs", 0xFFD32F2F.toInt(), seen[160])
    }
}
