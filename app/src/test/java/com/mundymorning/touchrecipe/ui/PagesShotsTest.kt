package com.mundymorning.touchrecipe.ui

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.backup.ShareNote
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.shop.shoppingList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Walks through every page with a family's library in it and draws each one to build/screens, so that a change to the look can be seen
 * before it is on a phone. Set TOUCH_LOOK_PHOTOS to a folder of pictures for real food; without it plain colours stand in.
 */
abstract class PagesBase(private val tag: String) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    protected val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val folder = System.getenv("TOUCH_LOOK_PHOTOS")?.let(::File)
    private var hue = 0
    private fun AppContainer.pic(name: String): String = photos.saveBytes(folder?.let { File(it, "$name.jpg") }?.takeIf { it.isFile }?.readBytes() ?: jpegBytes(android.graphics.Color.HSVToColor(floatArrayOf((hue++ * 47f) % 360, 0.45f, 0.7f))))!!

    private fun AppContainer.fill() = runBlocking {
        fun ing(vararg s: String) = s.mapIndexed { i, t -> Ingredient("i$i", t.removePrefix("#"), header = t.startsWith("#")) }
        fun dir(vararg s: Pair<String, Int?>) = s.mapIndexed { i, (t, sec) -> Direction("d$i", t, sec) }
        repo.saveRecipe(Recipe(id = "tacos", title = "Beef Tacos", photo = pic("tacos"), prepMinutes = 10, cookMinutes = 10, servings = 6, categoryIds = listOf("b_dinner"), ingredients = ing("1 lb ground beef", "12 corn tortillas"), directions = dir("Brown the beef." to null)))
        repo.saveRecipe(Recipe(id = "soup", title = "Tomato Basil Soup", photo = pic("soup"), prepMinutes = 10, cookMinutes = 25, servings = 4, categoryIds = listOf("b_dinner"), rating = 4, ingredients = ing("2 lb Roma tomatoes", "1/2 cup fresh basil"), directions = dir("Roast the tomatoes for 25 minutes." to 1500)))
        repo.saveRecipe(Recipe(id = "salmon", title = "Teriyaki Salmon Bowls", photo = pic("salmon"), prepMinutes = 15, cookMinutes = 15, servings = 4, categoryIds = listOf("b_dinner"), ingredients = ing("4 salmon fillets"), directions = dir("Bake for 12 minutes." to 720)))
        repo.saveRecipe(Recipe(id = "lasagna", title = "One-Pot Lasagna", photo = pic("lasagna"), prepMinutes = 10, cookMinutes = 30, servings = 6, categoryIds = listOf("b_dinner"), favorite = true, family = FamilyStory(from = "Uncle Tony"), ingredients = ing("1 lb Italian sausage"), directions = dir("Simmer for 20 minutes." to 1200)))
        repo.saveRecipe(Recipe(id = "pasta", title = "Creamy Garlic Chicken Pasta", photo = pic("pasta"), description = "Tender chicken, al dente pasta and a rich, creamy garlic sauce with Parmesan.", prepMinutes = 10, cookMinutes = 20, servings = 4, categoryIds = listOf("b_dinner"), rating = 5, favorite = true,
            ingredients = ing("2 boneless, skinless chicken breasts", "12 oz penne pasta", "3 tbsp olive oil", "4 cloves garlic, minced", "1 cup heavy cream", "1/2 cup chicken broth", "1 cup freshly grated Parmesan cheese"), directions = dir("Cook the penne in salted water until al dente." to null, "Season the chicken and sear it in the olive oil for 6 minutes." to 360, "Add the garlic, cream and broth and simmer for 4 minutes." to 240)))
        val card = originals.saveBytes(folder?.let { File(it, "card.jpg") }?.takeIf { it.isFile }?.readBytes() ?: jpegBytes(), "jpg")!!
        repo.saveRecipe(Recipe(id = "roast", title = "Sunday Pot Roast", photo = pic("roast"), description = "Fall-apart beef, tender vegetables and a rich gravy. The kind of meal that turns an ordinary Sunday into something special.", prepMinutes = 20, cookMinutes = 180, totalMinutes = 200, servings = 6, rating = 5, favorite = true, categoryIds = listOf("b_dinner"),
            ingredients = ing("3-4 lb chuck roast", "2 tbsp olive oil", "1 large onion, cut into chunks", "4 carrots, peeled and cut into large pieces", "3 celery stalks, cut into large pieces", "4 garlic cloves, minced", "2 tbsp tomato paste", "2 cups beef broth", "1 tbsp Worcestershire sauce", "2 tsp fresh thyme", "1 tsp salt, plus more to taste", "#For the gravy", "2 tbsp all-purpose flour"),
            directions = dir("Pat the roast dry and season with salt. Heat the olive oil in a large Dutch oven and sear the roast on all sides until deeply browned, 4 to 5 minutes per side." to 300, "Add the onion, carrots and celery and cook for 7 minutes. Add the garlic and cook for 1 minute more." to 420,
                "Stir in the tomato paste, broth, Worcestershire sauce and thyme. Cover and cook in a 300°F oven for 3 hours." to 10800, "Rest the meat for 10 minutes. Whisk the flour into the juices for the gravy." to 600),
            notes = "Don’t lift the lid. If it looks dry after two hours, add half a cup of broth.",
            family = FamilyStory(from = "Grandma Rose", since = "1962", place = "Dayton, Ohio", occasion = "Sunday dinner", story = "Rose made this every Sunday after church. The whole street could smell it, and somehow there was always an extra plate for whoever knocked.",
                photos = listOf(FamilyPhoto(pic("kitchen1962"), "Rose’s kitchen, 1962"), FamilyPhoto(pic("table"), "Easter at our house")), memories = listOf(Memory("m2", "2026-11-26", "Made it for Thanksgiving. Dad went quiet for a minute, then asked for seconds.", null, "Mom"), Memory("m1", "2024-04-01", "First time I got the gravy right.", null, "Jo")))))
        originals.link("roast", OriginalSource(SourceKind.IMAGE, files = listOf(card), capturedAt = 1_700_000_000_000L), emptyList())
    }

    private fun start(): AppContainer { val c = testContainer(ctx); c.fill(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); return c }
    private val torn = mutableListOf<String>()
    private fun shot(name: String) { rule.shot("${tag}_$name"); torn += rule.torn("${tag}_$name") }
    @After fun wordsAreWhole() = nothingTorn(torn)
    private fun AppContainer.go(route: String, page: String) { rule.runOnUiThread { pendingRoute.value = route }; rule.assertPage(page) }
    private fun list(tag: String, to: SemanticsMatcher) { rule.waitTag(tag); rule.onNodeWithTag(tag).performScrollToNode(to); rule.waitForIdle() }
    /** Presses something, after moving the page to it as a person would: in large letters it may lie further down. */
    private fun reach(tag: String) { rule.waitTag(tag); if (rule.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithTag(tag).performScrollTo(); rule.clickTag(tag) }
    /** At very large text the recipes lie on plain paper, which has no cards to flip through. */
    private val cards get() = rule.onAllNodesWithTag("shelf-view").fetchSemanticsNodes().isNotEmpty()

    @Test fun homePages() {
        val now = java.time.LocalDateTime.of(2026, 12, 17, 15, 40); val today = now.toLocalDate()
        val c = testContainer(ctx, clock = TestClock(now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())); c.fill(); c.prefs.welcomeSeen = false
        runBlocking {
            c.repo.addMeal(today, c.repo.getRecipe("roast")!!, 6)
            for (d in listOf(1, 5, 9, 14, 20, 26)) c.repo.addMeal(today.withDayOfMonth(d), c.repo.getRecipe("soup")!!, 4)
            com.mundymorning.touchrecipe.shop.RecipeShopping.add(c.shoppingList(), c.repo.getRecipe("roast")!!, 6, null)
        }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.waitText("Let’s cook"); shot("welcome")
        rule.onNodeWithText("Let’s cook").performClick(); rule.waitTag("counter-note"); shot("home")
        rule.mainClock.autoAdvance = false; rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.55f, height * 0.60f)) }
        repeat(40) { rule.mainClock.advanceTimeBy(32); org.robolectric.shadows.ShadowLooper.idleMainLooper() }; shot("home_names"); rule.mainClock.autoAdvance = true; rule.mainClock.advanceTimeBy(8000)
        rule.tapArt("stove"); rule.waitText("What are we cooking?"); rule.waitTag("cook-pick:roast"); shot("home_stove"); rule.clickTag("cook-pick:roast"); rule.waitTag("step-number"); rule.tapArt("next"); rule.systemBack()
        rule.assertPage("Kitchen Hub"); rule.waitText("On the stove"); shot("home_cooking")
    }

    @Test fun recipePages() {
        start(); shot("hub")
        rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitTag("recipe-list"); shot("collection")
        rule.openCard("roast"); rule.assertPage("Sunday Pot Roast"); shot("recipe_1")
        list("ingredient-list", hasTestTag("ingredient:i8")); shot("recipe_2")
        list("ingredient-list", hasTestTag("detail-notes")); shot("recipe_3")
        list("ingredient-list", hasTestTag("family-line")); rule.clickTag("family-line"); rule.waitTag("family-page"); shot("family_1")
        list("family-page", hasTestTag("memory-add")); shot("family_2")
        rule.clickTag("memory-add"); rule.waitTag("memory-text"); shot("family_memory")
    }

    /** A kitchen whose recipes were written by hand: no photograph anywhere, and every page still has something to look at. */
    @Test fun barePages() {
        val c = testContainer(ctx); val month = java.time.LocalDate.of(2023, 11, 14)
        runBlocking {
            for ((id, title) in listOf("a" to "Grandma Rose’s Sunday Pot Roast", "b" to "Banana Bread", "c" to "Buttermilk Pancakes", "d" to "Spaghetti al Pomodoro", "e" to "Garden Salad", "f" to "Key Lime Pie", "g" to "Meatloaf", "h" to "Skillet Cornbread", "i" to "Aunt Clara’s Secret"))
                c.repo.saveRecipe(sampleRecipe().copy(id = id, title = title, photo = null, categoryIds = if (id == "i") listOf("b_cookies_and_bars") else emptyList(), family = if (id == "a") FamilyStory(from = "Grandma Rose") else null))
            c.repo.addMeals(listOf(MealEntry("$month", "c", slot = "BREAKFAST", id = "m1"), MealEntry("$month", "a", slot = "DINNER", id = "m2"), MealEntry("${month.plusDays(1)}", "e", slot = "DINNER", id = "m3")))
        }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); shot("bare_home"); rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitText("9 recipes"); shot("bare_list")
        rule.onNodeWithTag("recipe-list").performTouchInput { swipeUp() }; rule.waitForIdle(); shot("bare_list_2"); if (cards) { rule.clickTag("shelf-view"); rule.waitTag("rolodex-card"); shot("bare_card") }
        c.go("detail/c", "Buttermilk Pancakes"); shot("bare_recipe"); rule.systemBack(); rule.systemBack(); rule.tapArt("calendar"); rule.assertPage("Meal Planner"); shot("bare_plan")
    }

    @Test fun cookingPages() {
        val c = start(); c.go("detail/roast", "Sunday Pot Roast"); rule.tapArt("cook"); rule.waitTag("step-number"); shot("cook_1")
        rule.clickTag("timer-button"); rule.waitForIdle(); if (rule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) { rule.onNodeWithText("Not now").performClick(); rule.waitForIdle() }
        rule.tapArt("next"); shot("cook_2")
        rule.clickTag("cook-more"); shot("cook_comforts")
    }

    @Test fun sharingPages() {
        val c = start(); rule.tapArt("drawer"); rule.tapArt("print"); rule.assertPage("Print & Share"); shot("print")
        reach("send-recipes"); for (id in listOf("roast", "lasagna")) { list("send-list", hasTestTag("send-row:$id")); rule.clickTag("send-row:$id") }; shot("send_1")
        rule.clickTag("send-next"); rule.waitTag("send-from"); rule.onNodeWithTag("send-from").performScrollTo().performTextInput("Mom"); rule.onNodeWithTag("send-words").performScrollTo().performTextInput("Rose’s roast, the way she wrote it down. Make it for your crew!"); shot("send_2")
        val f = runBlocking { c.sharing.build(listOf("roast", "lasagna", "soup"), note = ShareNote("Mom", "Rose’s roast, the way she wrote it down. Make it for your crew!")) }.file
        runBlocking { c.repo.deleteRecipe("roast"); c.repo.editRecipe("lasagna") { it.copy(notes = "I use ricotta.", servings = 8) } }
        rule.runOnUiThread { c.pendingRecipeFile.value = Uri.fromFile(f) }; rule.waitTag("receive-list"); shot("receive")
    }

    @Test fun shelfPages() {
        val c = start(); rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitTag("recipe-list")
        rule.clickTag("sort-filter"); shot("shelf_filter"); rule.onNodeWithText("Done").performScrollTo().performClick(); rule.waitForIdle()
        if (cards) flipping()
        rule.tapArt("search"); rule.waitTag("search-field"); rule.onNodeWithTag("search-field").performTextInput("rose"); rule.waitForIdle(); shot("shelf_search")
        rule.onNodeWithTag("search-field").performTextInput("zzz"); rule.waitForIdle(); shot("shelf_nothing"); assert(c.prefs.shelf == "LIST" || c.prefs.shelf == "CARDS")
    }

    private fun flipping() {
        rule.clickTag("shelf-view"); rule.waitTag("rolodex-card"); rule.clickTag("card-next"); rule.waitForIdle(); shot("shelf_card")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("rolodex-card").performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, 60f)); repeat(6) { moveBy(androidx.compose.ui.geometry.Offset(0f, height * 0.055f)) } }
        repeat(6) { rule.mainClock.advanceTimeBy(32); org.robolectric.shadows.ShadowLooper.idleMainLooper() }; shot("shelf_turning")
        rule.onNodeWithTag("rolodex-card").performTouchInput { up() }; rule.mainClock.autoAdvance = true; rule.waitForIdle(); shot("shelf_turned")
    }

    @Test fun kitchenPages() {
        val c = start(); rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); shot("import"); rule.tapArt("back")
        rule.assertPage("Kitchen Hub"); rule.tapArt("calendar"); rule.assertPage("Meal Planner"); shot("planner"); rule.systemBack()
        rule.assertPage("Kitchen Hub"); rule.tapArt("drawer"); rule.assertPage("Kitchen Junk Drawer"); shot("drawer")
        for ((id, page) in listOf("settings" to "Settings", "categories" to "Category Management", "backup" to "Backup & Export", "themes" to "Themes", "help" to "Help", "tools" to "Timer & Tools")) {
            rule.tapArt(id); rule.assertPage(page); shot(id); rule.systemBack(); rule.assertPage("Kitchen Junk Drawer")
        }
        runBlocking { c.repo.deleteRecipe("tacos") }
    }

    private fun down(page: String, times: Int = 1) { repeat(times) { rule.onNodeWithTag("utility:$page").performTouchInput { swipeUp(bottom * 0.94f, bottom * 0.2f, 700) }; rule.waitForIdle() } }

    @Test fun drawerPages() {
        val now = java.time.LocalDateTime.of(2026, 12, 17, 15, 40); val clock = TestClock(now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        val c = testContainer(ctx, clock = clock); c.fill(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("drawer")
        fun open(id: String, page: String) { rule.tapArt(id); rule.assertPage(page) }; fun back() { rule.systemBack(); rule.assertPage("Kitchen Junk Drawer") }
        open("settings", "Settings"); shot("set_1"); down("Settings"); shot("set_2"); down("Settings"); shot("set_3"); down("Settings", 2); shot("set_4")
        reach("wipe"); shot("set_wipe"); rule.sheetBack(); rule.onNodeWithTag("open-privacy").performScrollTo().performClick(); rule.assertPage("Privacy policy"); rule.waitText("Your recipes are yours."); shot("privacy"); down("Privacy policy", 3); shot("privacy_end"); rule.systemBack(); rule.assertPage("Settings"); rule.onNodeWithTag("open-about").performScrollTo(); rule.clickTag("open-about"); rule.assertPage("About"); rule.waitTag("notice:jsoup-MIT.txt"); shot("about"); rule.onNodeWithTag("notice:google-libraries.txt").performScrollTo().performClick(); rule.assertPage("License"); rule.waitText("Google", substring = true); shot("license")
        rule.systemBack(); rule.assertPage("About"); rule.systemBack(); rule.assertPage("Settings"); back()
        val file = File(ctx.cacheDir, "look.zip"); runBlocking { c.backup.save(Uri.fromFile(file)); c.repo.deleteRecipe("tacos"); c.backup.safety.make(SafetyReason.AFTER_UPDATE) }
        clock.now += 3 * 86_400_000L; runBlocking { c.repo.editRecipe("soup") { it.copy(notes = "More basil.") }; c.repo.editRecipe("salmon") { it.copy(notes = "Less sugar.") } }
        c.prefs.setAutoBackup(AutoBackupState("content://x/tree/y", "Family backups", listOf(AutoBackupFile("a", "b", clock.now - 3_600_000L))))
        open("backup", "Backup & Export"); rule.waitText("changed since", substring = true); shot("backup_1"); down("Backup & Export", 2); shot("backup_2")
        rule.runOnUiThread { c.pendingBackup.value = Uri.fromFile(file) }; try { rule.waitTag("restore-merge") } catch (e: Throwable) { throw AssertionError("working: ${c.backupWork.value}, inside: ${rule.onAllNodesWithTag("restore-inside", true).fetchSemanticsNodes().size}, waiting: ${c.pendingBackup.value}", e) }; shot("backup_inside"); reach("restore-go"); rule.waitText("Done.", substring = true); shot("backup_done"); back()
        open("categories", "Category Management"); rule.onNodeWithTag("custom-category-field").performTextInput("Sunday at Rose’s"); rule.onNodeWithTag("custom-category-field").performImeAction(); rule.waitText("Custom categories (1 of 50)"); shot("cat"); back()
        open("themes", "Themes"); shot("themes_1"); back()
        open("help", "Help"); rule.onNodeWithText("Never lose a recipe").performScrollTo().performClick(); rule.waitForIdle(); shot("help_1"); back()
        open("tools", "Timer & Tools"); rule.onNodeWithTag("timer-name").performTextInput("Biscuits"); rule.onNodeWithText("15 min").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("5 min").performScrollTo().performClick(); clock.now += 200_000; rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
        rule.onNodeWithTag("utility:Timer & Tools").performTouchInput { swipeDown() }; rule.waitForIdle(); shot("tools_timers")
        rule.onNodeWithText("Convert").performScrollTo().performClick(); rule.waitTag("convert-result"); shot("tools_convert"); reach("turn:INGREDIENT"); shot("tools_grams"); rule.onNodeWithText("Measures").performScrollTo().performClick(); rule.waitForIdle(); shot("tools_measures"); back()
        open("print", "Print & Share"); shot("print_1"); rule.onNodeWithTag("print-pick:roast").performScrollTo(); rule.waitForIdle(); shot("print_2"); rule.clickTag("print-pick:roast"); rule.assertPage("On paper"); rule.waitTag("page:0"); shot("print_3"); rule.systemBack(); rule.assertPage("Print & Share"); back()
    }

    @Test fun paperPages() {
        val c = testContainer(ctx, clock = TestClock(java.time.LocalDateTime.of(2026, 12, 17, 15, 40).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())); c.fill()
        runBlocking {
            c.repo.saveRecipe(Recipe(id = "pie", title = "Grandma Rose’s Apple Pie", categoryIds = listOf("b_desserts"), family = FamilyStory(from = "Grandma Rose", since = "1938"), servings = 8, ingredients = listOf(Ingredient(text = "6 apples")), directions = listOf(Direction(text = "Bake."))))
            c.repo.saveRecipe(Recipe(id = "pancakes", title = "Buttermilk Pancakes", categoryIds = listOf("b_breakfast"), servings = 4, ingredients = listOf(Ingredient(text = "2 cups flour")), directions = listOf(Direction(text = "Fry."))))
            val monday = c.selectedWeek.value; listOf("roast", "tacos", "soup", "pasta").forEachIndexed { i, id -> c.repo.addMeal(monday.plusDays(i.toLong()), c.repo.getRecipe(id)!!, 4) }; c.repo.setNote(monday.plusDays(1), "Soccer until six")
        }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("rolodex"); rule.assertPage("Recipe Collection"); rule.waitTag("recipe-list"); list("recipe-list", hasTestTag("open-cookbooks")); shot("book_link"); rule.clickTag("open-cookbooks"); rule.assertPage("Family cookbooks"); rule.waitTag("book-empty"); shot("book_empty")
        rule.onNodeWithTag("book-start").performScrollTo(); rule.clickTag("book-start"); rule.waitTag("book-from:ALL"); shot("book_start"); rule.clickTag("book-from:ALL"); rule.waitTag("book-page"); shot("book_1")
        rule.onNodeWithTag("book-dedication").performTextInput("For everyone who ever stood in this kitchen and asked, “Is it ready yet?”"); list("book-page", hasTestTag("book-chapter:2")); shot("book_2"); list("book-page", hasTestTag("book-remove")); shot("book_3")
        list("book-page", hasTestTag("book-chapter:1")); rule.clickTag("book-chapter:1"); rule.waitTag("chapter-title"); shot("book_chapter"); rule.clickTag("chapter-order"); rule.waitTag("order"); shot("book_order"); rule.sheetBack()
        list("book-page", hasTestTag("book-row:roast")); rule.clickTag("book-row:roast"); rule.waitTag("inbook-out"); shot("book_row"); rule.sheetBack(); list("book-page", hasTestTag("book-picture")); rule.clickTag("book-picture"); rule.waitTag("cover-pick:0"); shot("book_cover"); rule.sheetBack()
        rule.clickTag("book-pages"); rule.assertPage("On paper"); rule.waitTag("page:0"); shot("book_pages"); rule.onNodeWithTag("pages").performScrollToIndex(7); shot("book_pages_2"); rule.clickTag("page:6"); rule.waitTag("page-close"); shot("book_page_big"); rule.clickTag("page-close"); rule.systemBack(); rule.waitTag("book-page")
        rule.clickTag("book-send"); rule.assertPage("Send the cookbook"); shot("book_send"); rule.systemBack(); rule.waitTag("book-page"); rule.systemBack(); rule.assertPage("Family cookbooks"); shot("book_shelf")
        c.go("detail/roast", "Sunday Pot Roast"); rule.clickTag("detail-more"); rule.waitTag("detail-print"); shot("detail_menu"); rule.onNodeWithTag("detail-book").performScrollTo(); rule.clickTag("detail-book"); rule.waitTag("put-in-new"); shot("book_put"); rule.sheetBack()
    }

    @Test fun arrivingPages() {
        val c = testContainer(ctx, ocr = FakeOcr("")); c.fill(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); c.go("import", "Import Recipe")
        for (id in listOf("url", "text", "scan", "share")) { rule.tapArt(id); rule.waitForIdle(); shot("import_$id"); rule.sheetBack() }
        rule.tapArt("scan"); rule.clickTag("scan-hand"); shot("import_card"); rule.sheetBack()
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Image(android.net.Uri.fromFile(c.originals.file(c.originals.forRecipe("roast")!!.source.files[0]))) }
        rule.waitTag("result-keep-card"); shot("import_failed"); rule.clickTag("result-keep-card"); rule.assertPage("Review and save"); rule.waitTag("original-peek"); shot("import_typing")
        rule.onNodeWithTag("title-field").performTextInput("Rose’s Biscuits"); rule.systemBack(); rule.clickTag("keep-for-later"); rule.assertPage("Import Recipe"); rule.waitTag("waiting-bar"); shot("import_waiting")
        rule.runOnUiThread { c.pendingShare.value = ImportInput.Text("Summer Peach Cobbler\nServes 8\nIngredients\n6 ripe peaches, sliced\n1 cup sugar\n1 cup flour\n1/2 cup butter\nDirections\n1. Heat the oven to 350°F.\n2. Melt the butter in the dish. Stir the batter and pour it in.\n3. Add the peaches and bake for 45 minutes.") }
        rule.waitTag("result-continue"); shot("import_found")
    }

    @Test fun addressPages() {
        val clock = TestClock(java.time.LocalDateTime.of(2026, 12, 17, 15, 40).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java); cm.setPrimaryClip(android.content.ClipData(android.content.ClipDescription("", arrayOf("x-chrome/link")), android.content.ClipData.Item("https://example.com/pie")))
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(cm.primaryClipDescription!!, "setTimestamp", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Long::class.javaPrimitiveType, clock.now))
        val c = testContainer(ctx, clock = clock); c.fill(); rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.waitText("Bring in its recipe?"); shot("home_copied")
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.waitText("Bring in its recipe?"); shot("import_copied")
        rule.runOnUiThread { c.browser.request.value = com.mundymorning.touchrecipe.BrowserRequest("https://example.com/pie", "<html><body>Pie</body></html>") }; rule.waitTag("browser-address"); shot("browser")
    }
    @Test fun browserBars() {
        val asks = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { com.mundymorning.touchrecipe.ui.theme.TouchRecipeTheme(if (tag == "night") ThemeMode.DARK else ThemeMode.LIGHT, false, false) { androidx.compose.foundation.layout.Column {
            for ((whole, reading, n) in listOf(Triple(true, false, 0), Triple(false, true, 0), Triple(false, false, 0), Triple(false, false, 12))) com.mundymorning.touchrecipe.ui.art.PinnedBar { com.mundymorning.touchrecipe.ui.screens.BrowserBar(whole, reading, n, n > 0, false, n > 0, {}, {}, {}, {}, {}) }
            for (byItself in listOf(true, false)) com.mundymorning.touchrecipe.ui.art.PinnedBar { com.mundymorning.touchrecipe.ui.screens.CheckingBar(byItself) }
            if (asks.value) com.mundymorning.touchrecipe.ui.screens.LosingWords(12, {}, {})
        } } }
        rule.waitForIdle(); shot("browser_bars"); asks.value = true; rule.waitForIdle(); shot("browser_leave")
    }

    /** A week in the middle of being cooked: seen on its Wednesday. */
    @Test fun planningPages() {
        val monday = java.time.LocalDate.of(2026, 12, 14)
        val c = testContainer(ctx, clock = TestClock(monday.plusDays(2).atTime(15, 40).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())); c.fill(); c.selectedWeek.value = monday
        runBlocking {
            fun r(id: String) = runBlocking { c.repo.getRecipe(id)!! }
            c.repo.addMeals(listOf(MealEntry(monday.toString(), "soup", 4, cooked = true), MealEntry(monday.plusDays(1).toString(), "tacos", 6, cooked = true),
                MealEntry(monday.plusDays(2).toString(), slot = "BREAKFAST", title = "Yogurt and berries"), MealEntry(monday.plusDays(2).toString(), "soup", slot = "LUNCH", leftover = true),
                MealEntry(monday.plusDays(2).toString(), "roast", 6), MealEntry(monday.plusDays(2).toString(), title = "Garlic bread", course = "SIDE")))
            c.repo.addMeal(monday.plusDays(3), r("pasta"), 4); c.repo.addMeal(monday.plusDays(5), r("salmon"), 4)
            c.repo.setNote(monday.plusDays(2), "Grandma is coming at six")
            for ((d, id) in listOf(-9 to "roast", -7 to "lasagna", -4 to "soup", -2 to "tacos", 10 to "roast", 11 to "pasta", 14 to "salmon")) c.repo.addMeal(monday.plusDays(d.toLong()), r(id), 4)
        }
        fun press(tag: String) { rule.waitTag(tag); rule.onAllNodesWithTag(tag)[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitForIdle() }
        fun show(tag: String) { rule.onNodeWithTag(tag).performScrollTo(); rule.waitForIdle() }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); rule.tapArt("calendar"); rule.assertPage("Meal Planner"); rule.waitTag("dish:2:DINNER:0"); shot("plan")
        show("day-card:4"); shot("plan_days"); show("add:6:LUNCH"); rule.onNodeWithTag("planner-list").performTouchInput { swipeUp() }; shot("plan_end")
        press("add:4:DINNER"); rule.waitTag("pick:pasta"); press("pick:pasta"); shot("plan_add"); rule.sheetBack()
        rule.onNodeWithContentDescription("Options for Sunday Pot Roast").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitTag("dish-cooked"); shot("plan_dish"); rule.sheetBack()
        fun week() { rule.onNodeWithContentDescription("Week options").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); rule.waitTag("week-autofill") }
        week(); shot("plan_week"); press("week-autofill"); rule.waitTag("fill-go"); shot("plan_fill"); rule.sheetBack()
        week(); press("week-reminders"); press("remind:DINNER"); rule.waitTag("remind-time:DINNER"); shot("plan_remind"); rule.sheetBack()
        week(); press("week-settings"); shot("plan_settings"); rule.sheetBack()
        press("plan-shop"); rule.waitTag("shop-go"); shot("plan_shop"); rule.sheetBack()
        press("plan-calendar"); rule.waitTag("week-done"); shot("plan_pick"); rule.sheetBack()
        press("view-month"); rule.waitTag("month-grid"); shot("plan_month"); press("view-week")
        c.selectedWeek.value = monday.plusWeeks(3); rule.waitTag("plan-autofill"); shot("plan_empty")
    }

    @Test fun rescuePages() = rescue("")
    protected fun rescue(size: String) {
        val c = start(); val card = c.originals.forRecipe("roast")!!.source.files.single(); val text = "Rose's Lemon Bars\n1 cup flour\n1/2 cup butter\n1/4 cup powdered sugar\n2 eggs\n1 c. sugar\nJuice of 2 lemons\nPress the crust into a pan and bake 20 min.\nPour the lemon mix over it and bake 25 min more."
        val r = Recipe(id = "bars", title = "Rose’s Lemon Bars", servings = 12, ingredients = listOf(Ingredient("a", "For the crust", header = true), Ingredient("b", "1 cup flour"), Ingredient("c", "1/2 cup butter"), Ingredient("d", "1/4 cup powdered sugar"), Ingredient("e", "For the lemon layer", header = true), Ingredient("f", "2 eggs"), Ingredient("g", "1 c. sugar")), directions = listOf(Direction("s1", "Press the crust into a pan and bake 20 min.", 1200), Direction("s2", "Pour the lemon mix over it and bake 25 min more.", 1500)))
        c.drafts.save(com.mundymorning.touchrecipe.core.rescue.RescueDraft(id = "one", recipe = r, source = OriginalSource(SourceKind.IMAGE, files = listOf(card), text = text), helpNotes = listOf(HelpNote("q1", "g", "Is this one cup of sugar, or two?"), HelpNote("q2", "source", "What does this word say?", page = 0, x = 0.62f, y = 0.4f)), findings = listOf("The oven temperature could not be read.", "Found in the original but not placed: Juice of 2 lemons"), createdAt = c.clock(), updatedAt = c.clock()))
        c.drafts.save(com.mundymorning.touchrecipe.core.rescue.RescueDraft(id = "two", recipe = Recipe(id = "web", title = "Skillet Cornbread", ingredients = listOf(Ingredient("a", "1 cup cornmeal"))), source = OriginalSource(SourceKind.WEB, "https://example.com/cornbread", text = "Skillet Cornbread"), createdAt = c.clock(), updatedAt = c.clock() - 86_400_000L))
        c.editor.save(com.mundymorning.touchrecipe.data.OpenEdit("tacos", runBlocking { c.repo.getRecipe("tacos")!! }.copy(title = "Beef Street Tacos"), savedAt = c.clock()))
        rule.tapArt("new_recipe"); rule.assertPage("Import Recipe"); rule.clickTag("waiting-bar"); rule.assertPage("Unfinished Recipes"); shot("${size}unfinished")
        rule.clickTag("unfinished:one"); rule.assertPage("Recipe Rescue"); rule.waitTag("orig-image"); rule.tick(400); shot("${size}rescue_picture")
        rule.clickTag("orig-tools"); shot("${size}rescue_tools"); rule.sheetBack()
        rule.clickTag("orig-tab-text"); shot("${size}rescue_words"); list("orig-lines", hasTestTag("orig-line:2")); rule.clickTag("orig-line:2"); rule.clickTag("orig-line:3"); shot("${size}rescue_text"); rule.clickTag("orig-line:2"); rule.clickTag("orig-line:3")
        list("rescue-editor", hasTestTag("rescue-questions")); shot("${size}rescue_questions"); list("rescue-editor", hasTestTag("row-menu:b")); rule.clickTag("row-menu:b"); shot("${size}rescue_line"); rule.sheetBack()
        list("rescue-editor", hasTestTag("rescue-select")); rule.clickTag("rescue-select"); rule.waitTag("select:b"); rule.clickTag("select:b"); shot("${size}rescue_select"); rule.clickTag("rescue-cancel-selection")
        rule.clickTag("rescue-more"); rule.waitTag("rescue-fresh"); shot("${size}rescue_menu"); rule.clickTag("rescue-fresh"); shot("${size}rescue_fresh"); rule.sheetBack()
        rule.clickTag("rescue-later"); rule.assertPage("Unfinished Recipes"); c.go("detail/roast", "Sunday Pot Roast"); list("ingredient-list", hasTestTag("view-original")); rule.clickTag("view-original"); rule.waitTag("orig-image"); rule.tick(400); shot("${size}original")
    }

    @Test fun pickingPages() = picking("")
    protected fun picking(size: String) {
        val c = start(); c.prefs.setMarkupReview(true); rule.tapArt("new_recipe"); rule.tapArt("text")
        rule.onNodeWithTag("text-field").performTextInput("Tomato Soup\nThis soup reminds me of rainy days at the lake.\nServes 4\nIngredients\n2 cups stock\n3 tomatoes\n1 tbsp butter\nDirections\n1. Simmer everything for 20 minutes.\n2. Blend until smooth.\nShare this page with a friend!")
        rule.onNodeWithTag("text-import").performScrollTo(); rule.clickTag("text-import"); rule.waitTag("markup-pages"); shot("${size}pick")
        rule.clickTag("markup-box"); rule.onNodeWithTag("markup-pages").performTouchInput { down(androidx.compose.ui.geometry.Offset(width * 0.05f, height * 0.02f)); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(width * 0.1f, height * 0.025f)) }; up() }; rule.waitForIdle(); rule.waitTag("markup-picker"); shot("${size}pick_box")
        rule.clickTag("markup-more"); shot("${size}pick_more")
    }

    /** The pages a family uses most, on a tablet that stands upright against the wall and on one that lies wide on the counter. */
    private fun onATablet(size: String) {
        val monday = java.time.LocalDate.of(2026, 12, 14); val c = testContainer(ctx, clock = TestClock(monday.plusDays(2).atTime(15, 40).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())); c.fill(); c.selectedWeek.value = monday; c.prefs.welcomeSeen = true
        runBlocking { for ((d, id) in listOf(0 to "soup", 1 to "tacos", 2 to "roast", 3 to "pasta", 5 to "salmon")) c.repo.addMeal(monday.plusDays(d.toLong()), c.repo.getRecipe(id)!!, 4) }
        fun open(id: String, page: String) { rule.tapArt(id); rule.assertPage(page) }; fun back(to: String) { rule.systemBack(); rule.assertPage(to) }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub"); shot("${size}_hub"); open("rolodex", "Recipe Collection"); rule.waitTag("recipe-list"); shot("${size}_collection"); back("Kitchen Hub")
        c.go("detail/roast", "Sunday Pot Roast"); shot("${size}_recipe"); list("ingredient-list", hasTestTag("detail-notes")); shot("${size}_steps"); list("ingredient-list", hasTestTag("family-line")); rule.clickTag("family-line"); rule.waitTag("family-page"); shot("${size}_family"); back("Sunday Pot Roast")
        rule.tapArt("cook"); rule.waitTag("step-number"); shot("${size}_cook"); back("Sunday Pot Roast"); rule.clickTag("detail-more"); shot("${size}_menu"); rule.onNodeWithText("Edit details").performClick(); rule.assertPage("Edit recipe"); shot("${size}_review"); back("Sunday Pot Roast"); back("Kitchen Hub")
        open("calendar", "Meal Planner"); shot("${size}_plan"); back("Kitchen Hub"); open("new_recipe", "Import Recipe"); shot("${size}_import"); back("Kitchen Hub"); open("drawer", "Kitchen Junk Drawer"); shot("${size}_drawer")
        open("settings", "Settings"); shot("${size}_settings"); back("Kitchen Junk Drawer"); open("backup", "Backup & Export"); shot("${size}_backup"); back("Kitchen Junk Drawer"); open("tools", "Timer & Tools"); shot("${size}_tools"); back("Kitchen Junk Drawer"); open("print", "Print & Share"); shot("${size}_print"); rule.clickTag("cookbooks"); rule.assertPage("Family cookbooks"); shot("${size}_books")
    }
    @Test @Config(qualifiers = "+w1280dp-h800dp-land-xhdpi") fun widePages() = onATablet("wide")
    @Test @Config(qualifiers = "+w800dp-h1280dp-xhdpi") fun uprightPages() = onATablet("upright")

    @Test fun writingPages() {
        val c = start(); c.go("detail/roast", "Sunday Pot Roast"); rule.clickTag("detail-more"); shot("recipe_menu")
    }
}

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class PagesShotsTest : PagesBase("page") {
    // The pages with the most on them must work where there is little room, and look right where there is a lot of it.
    @Test @Config(qualifiers = "+w320dp-h568dp-xhdpi") fun rescueOnASmallPhone() = rescue("small_")
    @Test @Config(qualifiers = "+w360dp-h800dp-xhdpi", fontScale = 2f) fun rescueInLargeLetters() = rescue("large_")
    @Test @Config(qualifiers = "+w800dp-h1280dp-xhdpi") fun rescueOnATablet() = rescue("upright_")
    @Test @Config(qualifiers = "+w1280dp-h800dp-land-xhdpi") fun rescueOnAWideTablet() = rescue("wide_")
    @Test @Config(qualifiers = "+w320dp-h568dp-xhdpi") fun pickingOnASmallPhone() = picking("small_")
    @Test @Config(qualifiers = "+w360dp-h800dp-xhdpi", fontScale = 2f) fun pickingInLargeLetters() = picking("large_")
    @Test @Config(qualifiers = "+w800dp-h1280dp-xhdpi") fun pickingOnATablet() = picking("upright_")
}

@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w384dp-h832dp-night-xxhdpi")
class PagesDarkShotsTest : PagesBase("night")

/** Every page in the largest letters Android has: what grandparents see. */
@RunWith(AndroidJUnit4::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
class PagesInLargeLettersTest : PagesBase("large")
