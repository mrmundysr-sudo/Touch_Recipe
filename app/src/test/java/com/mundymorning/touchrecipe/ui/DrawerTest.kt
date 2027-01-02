package com.mundymorning.touchrecipe.ui

import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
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
import com.mundymorning.touchrecipe.ui.screens.readAmount
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileNotFoundException

/** A folder in another app, as Android's folder picker hands it over. [full] makes every write fail like a full memory card. */
class FakeFolder : DocumentsProvider() {
    companion object { const val AUTHORITY = "test.folder"; lateinit var dir: File; var gone = false
        val tree: Uri get() = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root") }
    override fun onCreate() = true
    private fun file(id: String) = if (id == "root") dir else File(dir, id)
    private fun row(c: MatrixCursor, id: String) { c.newRow().apply { add(Document.COLUMN_DOCUMENT_ID, id); add(Document.COLUMN_DISPLAY_NAME, if (id == "root") "Family backups" else id); add(Document.COLUMN_MIME_TYPE, if (id == "root") Document.MIME_TYPE_DIR else "application/zip") } }
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(arrayOf("root_id"))
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor = MatrixCursor(projection ?: columns).also { row(it, documentId) }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor = MatrixCursor(columns).also { c -> dir.listFiles()?.forEach { row(c, it.name) } }
    override fun isChildDocument(parentDocumentId: String, documentId: String) = true
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        if (gone) throw FileNotFoundException("no such folder")
        var name = displayName; var i = 1; while (File(dir, name).exists()) name = displayName.replace(".zip", " (${i++}).zip")   // as Android does it
        File(dir, name).writeBytes(ByteArray(0)); return name
    }
    override fun deleteDocument(documentId: String) { file(documentId).delete() }
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor = ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class DrawerTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var c: AppContainer

    private fun start(clock: TestClock = TestClock(), vararg recipes: Recipe = arrayOf(sampleRecipe(), sampleRecipe("r2", "Lemon Cake"))) {
        c = testContainer(ctx, clock = clock); runBlocking { recipes.forEach { c.repo.saveRecipe(it) } }
        rule.setContent { TouchRecipeRoot(c) }; rule.assertPage("Kitchen Hub")
    }
    private fun go(id: String, page: String) { rule.tapArt("drawer"); rule.tapArt(id); rule.assertPage(page) }
    private fun titles() = runBlocking { c.repo.allRecipes().map { it.title }.sorted() }
    private fun provider() {
        FakeFolder.dir = File(ctx.cacheDir, "their-folder").apply { deleteRecursively(); mkdirs() }; FakeFolder.gone = false
        Robolectric.buildContentProvider(FakeFolder::class.java).create(ProviderInfo().apply { authority = FakeFolder.AUTHORITY; exported = true; grantUriPermissions = true; readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = android.Manifest.permission.MANAGE_DOCUMENTS })
    }

    @Test fun aWholeBackupFromAnotherPhoneOpensOnTheBackupPageAndMovesIn() {
        start(); val file = runBlocking { c.shoppingList().add(com.mundymorning.touchrecipe.shop.Parse.quick("12 eggs")); c.prefs.setTheme(ThemeMode.GARDEN); c.backup.forNewPhone() }
        assertTrue(file.name.endsWith(".touchrecipe")); assertEquals("a file for another phone is not a backup of this one", 0L, c.prefs.lastBackup.value.at)
        runBlocking { c.housekeeping.let { h -> rule.runOnUiThread { } ; h } ; c.repo.clearEverything() }
        rule.runOnUiThread { c.shoppingList().let { l -> l.live().toList() }; c.prefs.setTheme(ThemeMode.LIGHT) }
        val copy = File(ctx.cacheDir, "received.touchrecipe"); file.copyTo(copy, true)
        rule.runOnUiThread { c.pendingRecipeFile.value = Uri.fromFile(copy) }
        rule.assertPage("Backup & Export"); rule.waitTag("restore-inside"); assertEquals("looking changes nothing", emptyList<String>(), titles())
        rule.clickTag("restore-merge"); rule.clickTag("restore-go"); rule.waitText("Done. 2 recipes added.", substring = true)
        assertEquals(listOf("Lemon Cake", "Spaghetti al Pomodoro"), titles())
        rule.clickTag("restore-see"); rule.assertPage("Recipe Collection")
    }

    @Test fun aNewPhoneIsToldHowTheRecipesMoveInAndIsNotWarnedAboutThemAfterwards() {
        val clock = TestClock(); val old = testContainer(ctx, clock = clock); val file = File(ctx.cacheDir, "from-the-old-phone.touchrecipe")
        runBlocking { repeat(9) { old.repo.saveRecipe(sampleRecipe("o$it", "Old Friend $it")) }; clock.now += 86_400_000L; old.backup.save(Uri.fromFile(file)); old.db.close() }
        clock.now += 3 * 86_400_000L; start(clock, *emptyArray()); go("backup", "Backup & Export")
        rule.waitTag("move-in"); rule.waitText("Send everything", substring = true); rule.waitText("Back up everything", substring = true)   // what the button is called in 1.5.1, where most families come from
        rule.onNodeWithTag("backup-restore").assertIsEnabled()
        for (later in listOf("backup-export", "send-everything", "export-json")) rule.onAllNodesWithTag(later).assertCountEquals(0)   // nothing that needs recipes, greyed out or not
        rule.runOnUiThread { c.pendingBackup.value = Uri.fromFile(file) }; rule.waitTag("restore-go"); rule.clickTag("restore-go"); rule.waitText("Done. 9 recipes added.", substring = true)
        assertEquals("the file they came from is their backup", 9, c.prefs.lastBackup.value.recipes); assertEquals(clock.now - 3 * 86_400_000L, c.prefs.lastBackup.value.at)
        rule.waitText("Everything is backed up"); rule.systemBack(); rule.systemBack(); rule.assertPage("Kitchen Hub"); rule.onAllNodesWithText("not in a backup", substring = true).assertCountEquals(0)
    }

    @Test fun recipesSomeoneSentStillGoToTheirOwnPage() {
        start(); val f = runBlocking { c.sharing.build(listOf("r1"), note = ShareNote("Mom", "Try this")) }.file
        rule.runOnUiThread { c.pendingRecipeFile.value = Uri.fromFile(f) }; rule.waitTag("receive-list")
    }

    @Test fun aFileWithoutANameIsLookedInto() {
        val mail = Uri.parse("content://mail/attachments/12"); val some = "application/octet-stream"
        fun ours(uri: Uri, type: String?, opened: Boolean) = com.mundymorning.touchrecipe.isRecipeShare(ctx.contentResolver, uri, type, opened)
        assertTrue("tapped in an email", ours(mail, some, true)); assertFalse("shared to the importer", ours(mail, some, false)); assertFalse(ours(mail, "application/pdf", true))
        assertTrue(ours(Uri.parse("content://files/download/soup.touchrecipe"), some, false)); assertTrue(ours(mail, "application/x-touchrecipe", false))
        start(); val f = File(ctx.cacheDir, "12")
        f.writeBytes(ByteArray(900) { (it * 37 % 251).toByte() }); rule.runOnUiThread { c.pendingRecipeFile.value = Uri.fromFile(f) }
        rule.waitTag("receive-problem"); assertTrue(rule.textOf("receive-problem"), rule.textOf("receive-problem").startsWith("This is not a Touch Recipe file")); rule.clickTag("receive-ok")
        f.writeText(LD_PAGE); rule.runOnUiThread { c.pendingRecipeFile.value = Uri.fromFile(f) }   // a saved web page: a recipe to read, not a parcel of ours
        rule.assertPage("Review and save"); rule.waitText("Imported Carbonara"); assertEquals("nothing is kept before it was looked over", 2, titles().size)
    }

    @Test fun lookingForADeletedRecipeSaysWhereItIs() {
        start(); runBlocking { c.repo.deleteRecipe("r2") }; rule.tapArt("search"); rule.waitTag("search-field")
        rule.onNodeWithTag("search-field").performTextInput("lemon"); rule.waitText("“Lemon Cake” is among the recently deleted")
        rule.clickTag("open-deleted"); rule.assertPage("Recently deleted"); rule.waitTag("deleted:r2"); assertEquals(listOf("Spaghetti al Pomodoro"), titles())
    }

    @Test fun theKitchenOpensWithWhatItNeedsToKnow() {
        val clock = TestClock(); val k = testContainer(ctx, clock = clock); val today = java.time.Instant.ofEpochMilli(clock.now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        runBlocking {
            k.repo.saveRecipe(sampleRecipe()); k.repo.saveRecipe(sampleRecipe("r2", "Lemon Cake")); k.repo.addMeals(listOf(MealEntry("$today", "r2", slot = "DINNER", id = "m1")))
            k.shoppingList().add(com.mundymorning.touchrecipe.shop.Parse.quick("12 eggs, milk"))
        }
        val now = runBlocking { com.mundymorning.touchrecipe.ui.screens.KitchenNow.look(k) }
        assertEquals(today, now.today); assertEquals(setOf("r1", "r2"), now.recipes.map { it.id }.toSet()); assertEquals(listOf("r2"), now.meals.map { it.recipeId }); assertEquals(2, now.toBuy); assertNull(now.cooking)
        assertTrue(now.isFresh(today)); assertFalse("never yesterday's kitchen", now.isFresh(today.plusDays(1)))
        c = k; rule.setContent { TouchRecipeRoot(k) }; rule.assertPage("Kitchen Hub"); rule.waitText("Lemon Cake", substring = true); assertNull("used once, then the kitchen looks for itself", k.kitchen)
        runBlocking { k.repo.deleteRecipe("r2") }; rule.waitUntil(20000) { rule.onAllNodesWithText("Lemon Cake", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun replacingAsksFirstAndASafetyCopyBringsMineBack() {
        start(); val other = File(ctx.cacheDir, "other.zip")
        runBlocking { val b = testContainer(ctx, clock = TestClock(5)); b.repo.saveRecipe(sampleRecipe("x", "Somebody’s Soup")); b.backup.save(Uri.fromFile(other)); b.db.close() }
        go("backup", "Backup & Export"); rule.runOnUiThread { c.pendingBackup.value = Uri.fromFile(other) }
        rule.waitTag("restore-replace"); rule.clickTag("restore-replace"); rule.clickTag("restore-go"); rule.waitText("Done.", substring = true)
        assertEquals(listOf("Somebody’s Soup"), titles())
        rule.waitTag("safety-copy"); rule.onNodeWithTag("safety-copy").performScrollTo().performClick(); rule.waitForIdle(); rule.clickTag("safety-restore")
        rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); titles().size == 2 }
        assertEquals(listOf("Lemon Cake", "Spaghetti al Pomodoro"), titles())
        assertEquals("what was replaced the second time is kept as well", 2, c.backup.safety.all().size)
    }

    /** Its button is right below "Go back to this copy", and whoever is here has often lost something already. */
    @Test fun aSafetyCopyIsOnlyDeletedWhenThatIsMeant() {
        start(); runBlocking { c.backup.safety.make(SafetyReason.AFTER_UPDATE) }; go("backup", "Backup & Export")
        fun ask() { rule.waitTag("safety-copy"); rule.onNodeWithTag("safety-copy").performScrollTo().performClick(); rule.waitForIdle(); rule.clickTag("safety-delete"); rule.waitText("Delete this copy?"); rule.tick(1000) }
        ask(); rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle(); rule.tick(1000); assertEquals(1, c.backup.safety.all().size)
        ask(); rule.onNodeWithText("Delete").performClick(); rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); c.backup.safety.all().isEmpty() }
    }

    @Test fun aBackupOpenedWhileSomethingIsBeingSavedWaitsItsTurn() {
        start(); val file = File(ctx.cacheDir, "mine.zip"); runBlocking { c.backup.save(Uri.fromFile(file)) }; go("backup", "Backup & Export")
        c.backupWork.value = com.mundymorning.touchrecipe.BackupWork("Saving your backup"); rule.runOnUiThread { c.pendingBackup.value = Uri.fromFile(file) }; rule.waitForIdle()
        rule.onAllNodesWithTag("restore-inside").assertCountEquals(0); c.backupWork.value = com.mundymorning.touchrecipe.BackupWork(); rule.waitTag("restore-inside")
    }

    @Test fun aDamagedBackupIsExplainedAndChangesNothing() {
        start(); go("backup", "Backup & Export"); val bad = File(ctx.cacheDir, "bad.zip").apply { writeText("PK not really") }
        rule.runOnUiThread { c.pendingBackup.value = Uri.fromFile(bad) }; rule.waitTag("backup-message")
        assertTrue(rule.textOf("backup-message"), rule.textOf("backup-message").length > 20); assertEquals(2, titles().size); assertTrue(c.backupWork.value.failed)
    }

    @Test fun deletingEverythingKeepsAWayBackUnlessToldOtherwise() {
        start(); go("settings", "Settings"); rule.onNodeWithTag("wipe").performScrollTo().performClick(); rule.waitForIdle()
        rule.clickTag("wipe-go"); rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); titles().isEmpty() }
        rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); c.backup.safety.all().size == 1 }
        assertEquals(SafetyReason.BEFORE_DELETE_ALL, c.backup.safety.all().single().reason)
        runBlocking { c.repo.saveRecipe(sampleRecipe("r9", "New start")) }
        rule.onNodeWithTag("wipe").performScrollTo().performClick(); rule.waitForIdle(); rule.clickTag("wipe-keep"); rule.onNodeWithText("Delete everything for good").assertExists(); rule.clickTag("wipe-go")
        rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); titles().isEmpty() && c.backup.safety.all().isEmpty() }
    }

    /** Both stores ask for it inside the app, and it has to be readable without the internet. */
    @Test fun thePrivacyPolicyIsPartOfTheApp() {
        start(); go("settings", "Settings"); rule.onNodeWithTag("open-privacy").performScrollTo().performClick(); rule.assertPage("Privacy policy")
        rule.waitText("Your recipes are yours."); for (t in listOf("When the internet is used", "Microphone", "Deleting", "Changes and questions")) rule.onNodeWithText(t).performScrollTo().assertIsDisplayed()
        rule.systemBack(); rule.assertPage("Settings")
    }

    @Test fun everyLicenseCanBeRead() {
        start(); go("settings", "Settings"); rule.onNodeWithTag("open-about").performScrollTo().performClick(); rule.assertPage("About")
        val listed = ctx.assets.open("licenses/index.json").bufferedReader().readText().let { Regex("\"file\": \"([^\"]+)\"").findAll(it).map { m -> m.groupValues[1] }.toList() }
        assertTrue(listed.size >= 10); listed.toSet().forEach { f -> assertTrue(f, ctx.assets.open("licenses/$f").readBytes().size > 900) }
        rule.waitTag("notice:Caveat-OFL.txt"); rule.onAllNodesWithTag("notice:Caveat-OFL.txt")[0].performScrollTo().performClick(); rule.assertPage("License"); rule.waitText("The Caveat Project Authors", substring = true)
    }

    @Test fun amountsAreReadTheWayPeopleWriteThem() {
        assertEquals(1.5, readAmount("1 1/2")!!, 1e-9); assertEquals(0.75, readAmount("¾")!!, 1e-9); assertEquals(1.5, readAmount("1,5")!!, 1e-9); assertEquals(2.0, readAmount(" 2 ")!!, 1e-9)
        assertNull(readAmount("")); assertNull(readAmount("a few")); assertNull(readAmount("2 eggs"))
        start(); go("tools", "Timer & Tools"); rule.onNodeWithText("Convert").performClick(); rule.waitTag("convert-result"); rule.clickTag("turn:INGREDIENT")
        rule.onNodeWithTag("convert-amount").performScrollTo().performTextReplacement("2 1/2"); rule.waitForIdle(); assertEquals("300 g", rule.textOf("convert-result"))   // flour
        rule.clickTag("turn:OVEN"); assertEquals("177°C", rule.textOf("convert-result"))
    }

    @Test fun aTimerCanBeGivenMoreTimeAndStartedAgain() {
        val clock = TestClock(); start(clock); go("tools", "Timer & Tools"); rule.onNodeWithText("5 min").performScrollTo().performClick(); rule.waitForIdle()
        val end = c.prefs.timers.value.single().endAtMs!!; rule.onNodeWithContentDescription("One minute more", substring = true).performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(end + 60_000, c.prefs.timers.value.single().endAtMs); assertEquals(360_000L, c.prefs.timers.value.single().totalMs)
        clock.now = end + 61_000; rule.waitUntil(20000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); c.prefs.timers.value.single().endAtMs == null }
        rule.waitText("Time’s up!"); rule.onNodeWithContentDescription("One minute more", substring = true).performScrollTo().performClick(); rule.waitForIdle()
        assertEquals("one that rang starts again with the extra minute", clock.now + 60_000, c.prefs.timers.value.single().endAtMs)
    }

    // ---- a folder for daily backups ----

    @Test fun theDailyBackupKeepsThreeAndNeverMoreThanOneADay() = runBlocking {
        provider(); val clock = TestClock(); c = testContainer(ctx, clock = clock); c.repo.saveRecipe(sampleRecipe())
        assertTrue(c.autoBackup.choose(FakeFolder.tree)); val s = c.prefs.autoBackup.value
        assertTrue(s.on); assertEquals("Family backups", s.folderName); assertNull(s.problem); assertNull(s.writing); assertEquals(1, FakeFolder.dir.listFiles()!!.size)
        clock.now += 60_000; c.repo.editRecipe("r1") { it.copy(notes = "changed") }; assertFalse("not twice on one day", c.autoBackup.run())
        clock.now += 86_400_000; assertTrue(c.autoBackup.run()); clock.now += 86_400_000; assertFalse("nothing changed since", c.autoBackup.run())
        repeat(4) { i -> clock.now += 86_400_000; c.repo.editRecipe("r1") { it.copy(notes = "again $i") }; assertTrue(c.autoBackup.run()) }
        assertEquals("the last three are kept", 3, FakeFolder.dir.listFiles()!!.size); assertEquals(3, c.prefs.autoBackup.value.files.size)
        // the newest one really holds the newest words
        val newest = Uri.parse(c.prefs.autoBackup.value.files.first().uri); val b = testContainer(ctx); b.backup.restore(newest, RestoreMode.MERGE); assertEquals("again 3", b.repo.getRecipe("r1")!!.notes); b.db.close()
    }

    @Test fun aFolderThatIsGoneIsSaidAndTheOldBackupsStay() = runBlocking {
        provider(); val clock = TestClock(); c = testContainer(ctx, clock = clock); c.repo.saveRecipe(sampleRecipe()); assertTrue(c.autoBackup.choose(FakeFolder.tree))
        FakeFolder.gone = true; clock.now += 2 * 86_400_000; c.repo.editRecipe("r1") { it.copy(notes = "x") }; assertFalse(c.autoBackup.run())
        val s = c.prefs.autoBackup.value; assertNotNull(s.problem); assertEquals(1, s.files.size); assertEquals(1, FakeFolder.dir.listFiles()!!.size); assertTrue("it stays on, to try again", s.on)
        FakeFolder.gone = false; assertTrue("tried again at the next start, whatever the day", c.autoBackup.run()); assertNull(c.prefs.autoBackup.value.problem)
        c.autoBackup.stop(); assertFalse(c.prefs.autoBackup.value.on); assertEquals("stopping removes nothing", 2, FakeFolder.dir.listFiles()!!.size)
    }

    @Test fun aBackupCutShortByThePhoneIsClearedAwayTheNextTime() = runBlocking {
        provider(); val clock = TestClock(); c = testContainer(ctx, clock = clock); c.repo.saveRecipe(sampleRecipe()); assertTrue(c.autoBackup.choose(FakeFolder.tree))
        val half = File(FakeFolder.dir, "half.zip").apply { writeText("PK") }; val mine = File(FakeFolder.dir, "tax papers.pdf").apply { writeText("not ours") }
        c.prefs.setAutoBackup(c.prefs.autoBackup.value.copy(writing = DocumentsContract.buildDocumentUriUsingTree(FakeFolder.tree, "half.zip").toString()))
        clock.now += 2 * 86_400_000; c.repo.editRecipe("r1") { it.copy(notes = "y") }; assertTrue(c.autoBackup.run())
        assertFalse(half.exists()); assertTrue("nothing else in the folder is touched", mine.exists()); assertNull(c.prefs.autoBackup.value.writing)
    }
}
