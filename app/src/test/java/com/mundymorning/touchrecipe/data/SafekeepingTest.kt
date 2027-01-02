package com.mundymorning.touchrecipe.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.backup.BackupCodec
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.backup.BackupFile
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.core.timer.CookTimer
import com.mundymorning.touchrecipe.shop.Parse
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.*
import com.mundymorning.touchrecipe.ui.screens.ImportUi
import com.mundymorning.touchrecipe.ui.screens.ImportViewModel
import com.mundymorning.touchrecipe.ui.screens.NO_ROOM
import com.mundymorning.touchrecipe.ui.screens.RescueViewModel
import com.mundymorning.touchrecipe.ui.screens.ReviewViewModel
import com.mundymorning.touchrecipe.ui.screens.makeRoom
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What a family writes down must not be lost: upgrades, edits, deletes, backups, interruptions and damaged files. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
open class SafekeepingTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun blocking(block: suspend () -> Unit) { runBlocking { block() } }
    /** For work that visits the main thread: keeps that thread running while the work is done elsewhere. */
    private fun pumped(block: suspend () -> Unit) {
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).async { block() }
        val end = System.currentTimeMillis() + 60_000
        while (!job.isCompleted && System.currentTimeMillis() < end) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        assertTrue("finished in time", job.isCompleted); runBlocking { job.await() }
    }
    private val day = LocalDate.of(2026, 11, 2)

    private fun heirloom(id: String = "h1", photo: String? = null, dish: String? = null) = sampleRecipe(id, "Nonna's Sunday Gravy", photo).copy(
        family = FamilyStory(from = "Nonna Rosa", since = "1950s", place = "Bari", occasion = "Sundays", story = "She stirred it with the same wooden spoon for forty years.",
            photos = listOfNotNull(dish?.let { FamilyPhoto(it, "Nonna in her kitchen") }), memories = listOf(Memory(date = "2024-12-25", text = "Christmas at the lake", by = "Maria"))))

    // ---- upgrades ----

    /** Builds the database file exactly as the given version of the app created it. */
    private fun oldDatabase(name: String, version: Int, fill: (android.database.sqlite.SQLiteDatabase) -> Unit) {
        ctx.deleteDatabase(name)
        val schema = org.json.JSONObject(File("schemas/com.mundymorning.touchrecipe.data.AppDatabase/$version.json").readText()).getJSONObject("database")
        ctx.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val t = tables.getJSONObject(i); val table = t.getString("tableName")
                db.execSQL(t.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = t.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            fill(db); db.version = version
        }
    }

    private fun upgraded(name: String) = androidx.room.Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*AppDatabase.MIGRATIONS).allowMainThreadQueries().build()

    @Test fun everyEarlierVersionUpgradesWithEveryWordIntact() = blocking {
        for (version in 1..3) {
            val name = "from$version.db"
            oldDatabase(name, version) { db ->
                val rating = if (version >= 2) ", rating" else ""; val five = if (version >= 2) ", 5" else ""
                for (i in 1..40) db.execSQL("INSERT INTO recipes (id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings, ingredientsJson, directionsJson, categoryIdsJson, favorite, rawSource, createdAt, updatedAt, searchText$rating) " +
                    "VALUES (?, ?, 'Crème brûlée “à la” maman', 'Ask Aunt Jo — she''d know', 'p$i.jpg', 'https://x.test/$i', 'x.test', 'French', 10, 20, NULL, 4, ?, ?, '[\"b_dinner\"]', 1, 'raw $i', $i, ${i * 10}, 's'$five)",
                    arrayOf<Any>("r$i", "Recipe $i", "[{\"id\":\"a\",\"text\":\"1½ cups flour\",\"checked\":true},{\"id\":\"b\",\"text\":\"Sauce\",\"header\":true}]", "[{\"id\":\"c\",\"text\":\"Bake 20 minutes\",\"timerSeconds\":1200,\"image\":\"s$i.jpg\"}]"))
                if (version < 3) db.execSQL("INSERT INTO meal_plan (date, recipeId, servings) VALUES ('2026-11-02','r1',6)")
                else db.execSQL("INSERT INTO meals (id, date, slot, position, recipeId, title, course, servings, cooked, leftover) VALUES ('m1','2026-11-02','DINNER',0,'r1','','MAIN',6,0,0)")
                db.execSQL("INSERT INTO cook_state (recipeId, stepIndex, completedJson, totalMs, remainingMs, endAtMs, timerStep, updatedAt, finished) VALUES ('r2', 1, '[0]', 60000, 30000, 99, 1, 7, 0)")
            }
            val db = upgraded(name); val repo = Repository(db)
            assertEquals("from $version", 40, repo.recipeCount())
            val r = repo.getRecipe("r7")!!
            assertEquals("Recipe 7", r.title); assertEquals("Crème brûlée “à la” maman", r.description); assertEquals("Ask Aunt Jo — she'd know", r.notes)
            assertEquals(listOf("1½ cups flour", "Sauce"), r.ingredients.map { it.text }); assertTrue(r.ingredients[0].checked && r.ingredients[1].header)
            assertEquals(1200, r.directions.single().timerSeconds); assertEquals("s7.jpg", r.directions.single().image)
            assertEquals("raw 7", r.rawSource); assertTrue(r.favorite); assertEquals(70L, r.updatedAt); assertEquals(if (version >= 2) 5 else 0, r.rating)
            assertNull("an ordinary recipe has no family part", r.family)
            assertEquals(6, repo.mealsFor(day, day).single().servings)
            val s = repo.cookSession("r2")!!; assertEquals(1, s.stepIndex); assertEquals(99L, s.timer.endAtMs); assertNull(s.servings); assertTrue(s.others.isEmpty())
            // and the upgraded file takes the new things
            repo.saveRecipe(r.copy(family = FamilyStory(from = "Maman"))); assertEquals("Maman", repo.getRecipe("r7")!!.family!!.from)
            db.close(); ctx.deleteDatabase(name)
        }
    }

    // ---- editing ----

    @Test fun anEditKeepsWhatWasThereAndCanBeReturnedTo() = blocking {
        val clock = TestClock(); val c = testContainer(ctx, clock = clock)
        c.repo.saveRecipe(heirloom())
        clock.now += 1000
        c.repo.editRecipe("h1") { it.copy(title = "Gravy", ingredients = it.ingredients.dropLast(1), family = null) }
        val before = c.repo.versions("h1").first().single()
        assertEquals("Nonna's Sunday Gravy", before.recipe.title); assertEquals(5, before.recipe.ingredients.size); assertEquals("Nonna Rosa", before.recipe.family!!.from)
        c.repo.setFavorite("h1", true)
        val back = c.repo.returnTo(before.id)!!
        assertEquals("Nonna Rosa", back.family!!.from); assertTrue("what is not part of the writing stays as it is now", back.favorite)
        assertEquals("the version just left can be returned to as well", "Gravy", c.repo.versions("h1").first().single().recipe.title)
    }

    @Test fun ticksHeartsAndIdenticalSavesAreNotVersions() = blocking {
        val c = testContainer(ctx); val r = c.repo.saveRecipe(sampleRecipe())
        c.repo.updateIngredients("r1") { l -> l.map { it.copy(checked = true) } }
        c.repo.setFavorite("r1", true); c.repo.setRating("r1", 4); c.repo.toggleCategory("r1", "b_dinner"); c.repo.saveRecipe(r)
        assertTrue(c.repo.versions("r1").first().isEmpty())
    }

    @Test fun onlyTheNewestVersionsAreKeptSoHistoryCannotGrowForever() = blocking {
        val clock = TestClock(); val c = testContainer(ctx, clock = clock); c.repo.saveRecipe(sampleRecipe())
        repeat(45) { i -> clock.now += 10; c.repo.editRecipe("r1") { it.copy(notes = "note $i") } }
        val v = c.repo.versions("r1").first()
        assertEquals(30, v.size); assertEquals("note 43", v.first().recipe.notes)
    }

    @Test fun manyQuickTapsAllCount() = blocking {
        val c = testContainer(ctx); c.repo.saveRecipe(sampleRecipe().copy(ingredients = (1..20).map { Ingredient("i$it", "$it cups flour") }))
        kotlinx.coroutines.coroutineScope { (1..20).map { n -> async(kotlinx.coroutines.Dispatchers.Default) { c.repo.updateIngredients("r1") { l -> l.map { if (it.id == "i$n") it.copy(checked = true) else it } } } }.awaitAll() }
        assertEquals(20, c.repo.getRecipe("r1")!!.ingredients.count { it.checked })
    }

    @Test fun oneDamagedLineNeverEmptiesARecipe() = blocking {
        val c = testContainer(ctx); c.repo.saveRecipe(sampleRecipe())
        val row = c.db.recipes().get("r1")!!
        c.db.recipes().upsert(row.copy(ingredientsJson = "[{\"id\":\"i1\",\"text\":\"1 lb spaghetti\"},{\"id\":\"i2\"},{\"id\":\"i3\",\"text\":\"3 cloves garlic\"}]"))
        assertEquals(listOf("1 lb spaghetti", "3 cloves garlic"), c.repo.getRecipe("r1")!!.ingredients.map { it.text })
        c.repo.editRecipe("r1") { it.copy(notes = "x") }
        assertTrue("the text that could not be read is kept, not written over", c.repo.versions("r1").first().single().extra.unreadable.getValue("ingredients").contains("\"i2\""))
    }

    // ---- deleting ----

    @Test fun aDeletedRecipeWaitsWithItsPlansUntilItIsWanted() = blocking {
        val c = testContainer(ctx); val r = c.repo.saveRecipe(heirloom()); c.repo.addMeal(day, r, 6)
        c.repo.deleteRecipe("h1")
        assertNull(c.repo.getRecipe("h1")); assertTrue(c.repo.mealsFor(day, day).isEmpty())
        val kept = c.repo.deletedRecipes().first().single()
        val back = c.repo.bringBack(kept.id)!!
        assertEquals(r.copy(updatedAt = back.updatedAt), back); assertEquals(6, c.repo.mealsFor(day, day).single().servings)
        assertTrue(c.repo.deletedRecipes().first().isEmpty())
    }

    @Test fun bringingBackNeverCoversARecipeThatTookItsPlace() = blocking {
        val c = testContainer(ctx); c.repo.saveRecipe(heirloom()); c.repo.deleteRecipe("h1")
        c.repo.saveRecipe(sampleRecipe("h1", "Something else"))
        val back = c.repo.bringBack(c.repo.deletedRecipes().first().single().id)!!
        assertNotEquals("h1", back.id); assertEquals("Something else", c.repo.getRecipe("h1")!!.title); assertEquals(2, c.repo.recipeCount())
    }

    @Test fun removingForGoodTakesOnlyThatRecipesPictures() = blocking {
        val c = testContainer(ctx)
        val shared = c.photos.saveBytes(jpegBytes())!!; val own = c.photos.saveBytes(jpegBytes())!!; val card = c.originals.saveBytes(jpegBytes(), "jpg")!!
        c.repo.saveRecipe(heirloom("h1", shared, own)); c.repo.saveRecipe(sampleRecipe("r2", "Other", shared))
        c.originals.link("h1", OriginalSource(SourceKind.IMAGE, files = listOf(card), capturedAt = 1), emptyList())
        c.repo.deleteRecipe("h1")
        c.photos.sweep(c.housekeeping.photosInUse(), System.currentTimeMillis() + 30L * 24 * 3600 * 1000)
        assertTrue("pictures wait with a deleted recipe", c.photos.exists(own)); assertTrue(c.originals.exists(card))
        c.housekeeping.removeForGood(c.repo.deletedRecipes().first().map { it.id })
        assertFalse(c.photos.exists(own)); assertFalse(c.originals.exists(card)); assertTrue("still on another recipe", c.photos.exists(shared))
    }

    @Test fun tidyingNeverRemovesAPictureSomethingStillNeeds() = blocking {
        val c = testContainer(ctx); fun pic() = c.photos.saveBytes(jpegBytes())!!
        val cover = pic(); val step = pic(); val family = pic(); val memory = pic(); val old = pic(); val book = pic(); val draft = pic(); val undo = pic(); val editing = pic(); val orphan = pic()
        c.repo.saveRecipe(sampleRecipe("r1", photo = old))
        c.repo.editRecipe("r1") { it.copy(photo = cover, directions = it.directions.mapIndexed { i, d -> if (i == 0) d.copy(image = step) else d }, family = FamilyStory(from = "Dad", photos = listOf(FamilyPhoto(family)), memories = listOf(Memory(text = "x", photo = memory)))) }
        c.repo.saveCookbook(Cookbook(title = "Ours", cover = book))
        c.drafts.save(RescueDraft(recipe = Recipe(title = "d", photo = draft), undo = listOf(Recipe(photo = undo))))
        c.editor.save(OpenEdit(recipe = Recipe(title = "typing", photo = editing)))
        c.photos.sweep(c.housekeeping.photosInUse(), System.currentTimeMillis() + 30L * 24 * 3600 * 1000)
        listOf(cover, step, family, memory, old, book, draft, undo, editing).forEachIndexed { i, n -> assertTrue("picture $i", c.photos.exists(n)) }
        assertFalse("used by nothing", c.photos.exists(orphan))
    }

    // ---- backup ----

    private class Full(val c: AppContainer, val cover: String, val family: String, val step: String, val card: String, val draftId: String)

    private suspend fun full(clock: TestClock = TestClock()): Full {
        val c = testContainer(ctx, clock = clock); c.drafts.eraseAll(); c.originals.eraseAll(); c.photos.all().forEach { it.delete() }
        val cover = c.photos.saveBytes(jpegBytes())!!; val family = c.photos.saveBytes(jpegBytes())!!; val step = c.photos.saveBytes(jpegBytes())!!; val card = c.originals.saveBytes(jpegBytes(), "jpg")!!
        c.repo.saveRecipe(heirloom("h1", cover, family).let { r -> r.copy(directions = r.directions.mapIndexed { i, d -> if (i == 1) d.copy(image = step) else d }) })
        c.repo.saveRecipe(sampleRecipe("r2", "Second").copy(variationOf = "h1", variationOfTitle = "Nonna's Sunday Gravy"))
        c.originals.link("h1", OriginalSource(SourceKind.IMAGE, files = listOf(card), text = "2 lbs tomatoes", capturedAt = 5), listOf(HelpNote(target = "source", text = "Is this a 1 or a 7?")))
        c.repo.saveCookbook(Cookbook(id = "b1", title = "Our Family Table", dedication = "For Nonna", cover = cover, chapters = listOf(CookbookChapter(title = "Sundays", recipeIds = listOf("h1", "r2")))))
        val draft = RescueDraft(recipe = Recipe(title = "Half-read card"), createdAt = 1, updatedAt = 1); c.drafts.save(draft)
        c.repo.addMeals(listOf(MealEntry(day.toString(), "h1", 6))); c.shoppingList().add(Parse.quick("12 eggs"))
        return Full(c, cover, family, step, card, draft.id)
    }

    private fun newPhone(clock: TestClock = TestClock()): AppContainer {
        listOf("photos", "originals", "drafts", "safety", "editor").forEach { File(ctx.filesDir, it).deleteRecursively() }
        return testContainer(ctx, clock = clock)
    }

    @Test fun aBackupCarriesEverythingToANewPhone() = blocking {
        val f = full(); val zip = File(ctx.cacheDir, "all.zip"); val uri = Uri.fromFile(zip)
        val report = f.c.backup.save(uri)
        assertTrue("the finished file was read back", report.checked); assertEquals(2, report.recipes); assertEquals(3, report.photos); assertEquals(1, report.originals); assertEquals(zip.length(), report.bytes)
        val card = f.c.originals.file(f.card).readBytes()
        val b = newPhone(); assertFalse(b.photos.exists(f.cover))
        val preview = b.backup.preview(uri); assertEquals(2, preview.recipes); assertEquals(0, b.repo.recipeCount())
        val sum = b.backup.restore(uri, RestoreMode.MERGE)
        assertEquals(2, sum.added); assertEquals(0, sum.updated); assertEquals(0, sum.missingFiles); assertFalse(sum.listProblem)
        val r = b.repo.getRecipe("h1")!!
        assertEquals("Nonna Rosa", r.family!!.from); assertEquals("Christmas at the lake", r.family!!.memories.single().text)
        listOf(f.cover, f.family, f.step).forEach { assertTrue(b.photos.exists(it)) }
        assertArrayEquals("the handwritten card comes back exactly as it was photographed", card, b.originals.file(f.card).readBytes())
        assertEquals("Is this a 1 or a 7?", b.originals.forRecipe("h1")!!.helpNotes.single().text)
        assertEquals("h1", b.repo.getRecipe("r2")!!.variationOf); assertEquals("For Nonna", b.repo.getCookbook("b1")!!.dedication)
        assertEquals("Half-read card", b.drafts.get(f.draftId)!!.recipe.title); assertEquals(6, b.repo.mealsFor(day, day).single().servings); assertEquals(1, b.shoppingList().live().size)
        assertFalse(File(ctx.filesDir, "restoring").exists())
    }

    private fun shared(name: String): File { val bytes = SafekeepingTest::class.java.classLoader!!.getResourceAsStream("backup/$name")!!.use { it.readBytes() }; return File(ctx.cacheDir, name).apply { writeBytes(bytes) } }

    /** tests/fixtures/backup/(android|iphone)-1.5.1.zip were written by the untouched apps of version 1.5.1. This is how a family moves over, so every value is compared with the file itself. */
    @Test fun whatVersion151SavedArrivesWhole() = blocking {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        for ((name, count) in listOf("android-1.5.1.zip" to 4, "iphone-1.5.1.zip" to 5)) for (mode in RestoreMode.entries) {
            ctx.getSharedPreferences("shopping", 0).edit().clear().commit(); com.mundymorning.touchrecipe.shop.GrocerySession.erase(ctx); File(ctx.filesDir, "coupon-wallet").deleteRecursively()
            val zip = shared(name)
            val inside = ZipFile(zip).use { z -> z.entries().asSequence().associate { e -> e.name to z.getInputStream(e).use { it.readBytes() } } }
            val said = json.parseToJsonElement(inside.getValue("data.json").decodeToString()).jsonObject; val recipes = said.getValue("recipes").jsonArray.map { it.jsonObject }
            val b = newPhone(); val seen = b.backup.preview(Uri.fromFile(zip)); assertEquals(count, seen.recipes)
            val sum = b.backup.restore(Uri.fromFile(zip), mode)
            assertEquals("$name $mode", count, sum.added); assertEquals(0, sum.missingFiles); assertEquals(0, sum.unread); assertFalse(sum.listProblem)
            assertEquals(count, b.repo.recipeCount())
            for (r in recipes) {
                val now = json.encodeToJsonElement(Recipe.serializer(), b.repo.getRecipe(r.getValue("id").jsonPrimitive.content)!!).jsonObject
                // a list's lines have learned new things since: what was there must still say the same
                for ((k, v) in r) if (v is JsonArray && v.firstOrNull() is JsonObject) { assertEquals(k, v.size, now.getValue(k).jsonArray.size); v.forEachIndexed { i, o -> o.jsonObject.forEach { (f, x) -> assertEquals("$k $i $f", x, now.getValue(k).jsonArray[i].jsonObject[f]) } } }
                else if (k == "rating" && v is kotlinx.serialization.json.JsonNull) assertEquals("no stars", "0", now.getValue(k).jsonPrimitive.content)
                else assertEquals("$name ${r["title"]} $k", v, now[k])
            }
            val pictures = inside.filterKeys { it.startsWith("photos/") }; assertEquals(2, pictures.size); pictures.forEach { (n, bytes) -> assertArrayEquals(bytes, b.photos.file(n.removePrefix("photos/")).readBytes()) }
            val monday = LocalDate.parse("2026-12-28"); val meals = b.repo.mealsFor(monday, monday.plusDays(6))
            assertEquals(listOf("roast" to 6, "pasta" to 4, "" to null), meals.map { it.recipeId to it.servings }); assertEquals("Leftovers", meals.last().title); assertEquals("LUNCH", meals.last().slot)
            assertEquals("Nana comes at five", b.repo.notes(monday, monday).first().single().text); assertEquals("Our usual week", b.repo.menus().first().single().name)
            val eve = b.repo.categories().first().single { it.name == "Christmas Eve" }; assertTrue(eve.enabled && eve.id in b.repo.getRecipe("roast")!!.categoryIds)
            if (mode == RestoreMode.REPLACE) { assertEquals(5, b.prefs.planServings.value); assertEquals(listOf(17 * 60), b.prefs.reminders.value.values.toList()) }   // "Add to what I have" leaves my settings alone
            val list = b.shoppingList().state.lines.values; assertEquals(7, list.size); assertTrue(list.single { it.label.contains("egg", true) }.checked); assertTrue(list.single { it.label.contains("milk", true) }.staple)
            assertEquals(12000L, ctx.getSharedPreferences("shopping", 0).getLong("budget_cents", 0))
            val wallet = com.mundymorning.touchrecipe.shop.CouponStore(ctx); val coupon = wallet.read().single { it.title == "Coffee \$1 off" }; assertEquals("2027-01-15", coupon.expires)
            val picture = json.parseToJsonElement(inside.getValue("shopping.json").decodeToString()).jsonObject.getValue("coupons").jsonArray.single().jsonObject.getValue("image").jsonPrimitive.content
            assertArrayEquals(android.util.Base64.decode(picture, 0), wallet.image(coupon).readBytes())
        }
        // the small file with the recipes only
        val b = newPhone(); assertEquals(4, b.backup.restore(Uri.fromFile(shared("android-1.5.1-recipes.json")), RestoreMode.MERGE).added); assertEquals("From Grandma Rose. Don’t lift the lid.", b.repo.getRecipe("roast")!!.notes)
    }

    @Test fun addingAnOlderBackupLeavesTheNotesMealsAndMenusOfTodayAlone() = blocking {
        val c = full().c; val meal = c.repo.mealsFor(day, day).single(); c.repo.setNote(day, "Nana comes at five"); c.repo.setNote(day.plusDays(1), "Soccer"); c.repo.saveMenu("Our usual week", day); val menu = c.repo.menus().first().single()
        val old = Uri.fromFile(File(ctx.cacheDir, "older.zip")); c.backup.save(old)
        c.repo.setNote(day, "Nana comes at six, bring flowers"); c.repo.setNote(day.plusDays(1), ""); c.db.meals().upsertAll(listOf(meal.copy(date = day.plusDays(2).toString(), servings = 12, cooked = true).toEntity())); c.db.meals().upsertMenus(listOf(menu.copy(name = "Our summer week").toEntity()))
        c.backup.restore(old, RestoreMode.MERGE)
        assertEquals("Nana comes at six, bring flowers", c.repo.notes(day, day).first().single().text); assertEquals("what is missing comes back", "Soccer", c.repo.notes(day.plusDays(1), day.plusDays(1)).first().single().text)
        val now = c.repo.mealsFor(day, day.plusDays(6)).single(); assertEquals(day.plusDays(2).toString(), now.date); assertEquals(12, now.servings); assertTrue(now.cooked); assertEquals("Our summer week", c.repo.menus().first().single().name)
        // replacing means exactly what is in the file
        c.backup.restore(old, RestoreMode.REPLACE); assertEquals("Nana comes at five", c.repo.notes(day, day).first().single().text); assertEquals(meal, c.repo.mealsFor(day, day).single()); assertEquals("Our usual week", c.repo.menus().first().single().name)
    }

    @Test fun mergingKeepsNewerEditsAndRemembersWhatItReplaces() = blocking {
        val clock = TestClock(); val f = full(clock); val uri = Uri.fromFile(File(ctx.cacheDir, "merge.zip")); f.c.backup.save(uri)
        clock.now += 1000
        f.c.repo.editRecipe("h1") { it.copy(title = "Edited after the backup") }
        var sum = f.c.backup.restore(uri, RestoreMode.MERGE)
        assertEquals("the newer edit on the phone stays", "Edited after the backup", f.c.repo.getRecipe("h1")!!.title); assertEquals(2, sum.unchanged); assertEquals(0, sum.updated)
        // the other way round: the file is newer
        val newer = Uri.fromFile(File(ctx.cacheDir, "newer.zip")); f.c.backup.save(newer)
        val old = newPhone(TestClock(clock.now - 500)); old.repo.saveRecipe(heirloom().copy(title = "Older words here", notes = "Only on this phone"))
        sum = old.backup.restore(newer, RestoreMode.MERGE)
        assertEquals("Edited after the backup", old.repo.getRecipe("h1")!!.title); assertEquals(1, sum.updated); assertEquals(1, sum.added)
        val kept = old.repo.versions("h1").first().single()
        assertEquals(Kept.REPLACED, kept.kind); assertEquals("Only on this phone", kept.recipe.notes)
    }

    @Test fun aFileFromAnAppWithoutStoriesNeverTakesAStoryAway() = blocking {
        val c = newPhone(TestClock(1000)); c.repo.saveRecipe(heirloom())
        val plain = File(ctx.cacheDir, "old-app.json").apply { writeText(BackupCodec.encode(BackupFile(exportedAt = 1, recipes = listOf(sampleRecipe("h1", "New title").copy(updatedAt = 5000))))) }
        c.backup.restore(Uri.fromFile(plain), RestoreMode.MERGE)
        assertEquals("New title", c.repo.getRecipe("h1")!!.title); assertEquals("Nonna Rosa", c.repo.getRecipe("h1")!!.family!!.from)
    }

    @Test fun replacingMakesASafetyCopyThatBringsEverythingBack() = blocking {
        val f = full(); val other = File(ctx.cacheDir, "one.json").apply { writeText(BackupCodec.encode(BackupFile(exportedAt = 1, recipes = listOf(sampleRecipe("x", "The only one"))))) }
        f.c.backup.restore(Uri.fromFile(other), RestoreMode.REPLACE)
        assertEquals(listOf("The only one"), f.c.repo.recipes().first().map { it.title })
        val copy = f.c.backup.safety.all().single(); assertEquals(SafetyReason.BEFORE_RESTORE, copy.reason); assertEquals(2, copy.recipes)
        f.c.photos.sweep(f.c.housekeeping.photosInUse(), System.currentTimeMillis() + 30L * 24 * 3600 * 1000)
        assertTrue("a safety copy keeps its pictures from being tidied away", f.c.photos.exists(f.family))
        f.c.backup.restore(f.c.backup.safety.uri(copy), RestoreMode.MERGE)
        assertEquals("Nonna Rosa", f.c.repo.getRecipe("h1")!!.family!!.from); assertEquals(3, f.c.repo.recipeCount())
    }

    @Test fun aDamagedOrShortBackupChangesNothing() = blocking {
        val f = full(); val good = File(ctx.cacheDir, "good.zip"); f.c.backup.save(Uri.fromFile(good)); val bytes = good.readBytes()
        val c = newPhone(); c.repo.saveRecipe(sampleRecipe("mine", "Mine"))
        fun check(name: String, content: ByteArray) = runBlocking {
            val bad = File(ctx.cacheDir, name).apply { writeBytes(content) }
            for (mode in RestoreMode.entries) try { c.backup.restore(Uri.fromFile(bad), mode); fail("$name $mode was accepted") } catch (e: BackupException) { assertTrue(e.message!!.isNotBlank()) }
            assertEquals(name, listOf("Mine"), c.repo.recipes().first().map { it.title }); assertFalse(File(ctx.filesDir, "restoring").exists())
        }
        check("cut-in-data.zip", bytes.copyOf(200))
        check("cut-in-photos.zip", bytes.copyOf(bytes.size * 2 / 3))
        check("flipped.zip", bytes.copyOf().also { b -> val at = b.size * 6 / 10; for (i in at until at + 40) b[i] = (b[i].toInt() xor 0x55).toByte() })
        check("empty.zip", ByteArray(0)); check("text.zip", "hello".toByteArray())
        check("newer.json", """{"format":"touch-recipe-backup","version":99,"recipes":[]}""".toByteArray())
        assertEquals("no safety copy is needed when nothing was replaced", 0, c.backup.safety.all().size)
    }

    /** Everything a person could notice: every file the app keeps, and every word. */
    private suspend fun everything(c: AppContainer) = listOf("photos", "originals", "drafts").flatMap { d -> File(ctx.filesDir, d).walkTopDown().filter { it.isFile }.map { "$d/${it.name} ${it.length()}" } }.sorted() to
        c.backup.snapshot().let { b -> listOf(b.recipes, b.categories, b.mealPlan, b.cookbooks, b.originals, b.unfinished) }

    /** A trigger stands in for whatever can go wrong in the middle of writing. The meals are written after the recipes, so half of the work is done by then. */
    @Test fun aRestoreThatBreaksOffHalfWayChangesNothing() = blocking {
        val f = full(); val uri = Uri.fromFile(File(ctx.cacheDir, "whole.zip")); f.c.backup.save(uri)
        for (mode in RestoreMode.entries) {
            val c = newPhone(); val mine = c.photos.saveBytes(jpegBytes())!!
            c.repo.saveRecipe(sampleRecipe("mine", "Mine", mine)); c.repo.saveCookbook(Cookbook(id = "own", title = "Our own book")); c.repo.addMeals(listOf(MealEntry(day.toString(), "mine", 2))); c.drafts.save(RescueDraft(recipe = Recipe(title = "Mine too"), createdAt = 1, updatedAt = 1))
            val before = everything(c); val db = c.db.openHelper.writableDatabase
            db.execSQL("CREATE TRIGGER broken BEFORE INSERT ON meals BEGIN SELECT RAISE(ABORT, 'broken off'); END")
            try { c.backup.restore(uri, mode); fail("$mode went through") } catch (e: BackupException) { assertTrue(e.message!!, e.message!!.contains("were not changed")) }
            assertEquals("$mode: not one word and not one file is different", before, everything(c))
            db.execSQL("DROP TRIGGER broken")
            val sum = c.backup.restore(uri, mode); assertEquals("the same file works afterwards", 2, sum.added); assertEquals(0, sum.missingFiles); assertTrue(c.photos.exists(f.family)); assertNotNull(c.originals.forRecipe("h1")); assertNotNull(c.drafts.get(f.draftId))
        }
    }

    @Test fun aPhoneThatIsFullIsSaidSoAndNothingIsChanged() = blocking {
        val big = newPhone(); big.db.recipes().upsertAll((1..300).map { sampleRecipe("b$it", "Recipe $it").copy(notes = "word ".repeat(400)).toEntity() }); val uri = Uri.fromFile(File(ctx.cacheDir, "big.zip")); big.backup.save(uri)
        val c = newPhone(); c.repo.saveRecipe(sampleRecipe("mine", "Mine")); val before = everything(c); val db = c.db.openHelper.writableDatabase
        fun ask(q: String): Long { db.beginTransaction(); try { return db.query(q).use { it.moveToFirst(); it.getLong(0) } } finally { db.endTransaction() } }
        ask("PRAGMA max_page_count = ${ask("PRAGMA page_count") + 20}")
        for (mode in RestoreMode.entries) try { c.backup.restore(uri, mode); fail("$mode went through") } catch (e: BackupException) { assertTrue(e.message!!, e.message!!.contains("enough free space") && e.message!!.contains("were not changed")) }
        assertEquals(before, everything(c))
    }

    /** The first tidy is due twelve seconds after the very first start: just when somebody has chosen the file with all the family's recipes. */
    @Test fun theCleanUpAfterAStartNeverTouchesAFileSomebodyHasOpen() = blocking {
        val f = full(); val zip = File(ctx.cacheDir, "moving.zip"); val uri = Uri.fromFile(zip); f.c.backup.save(uri); val send = f.c.sharing.build(listOf("h1"))
        val b = newPhone(); val left = File(ctx.filesDir, "restoring/left-by-a-closed-app/photos/old.jpg").apply { parentFile!!.mkdirs(); writeBytes(jpegBytes()) }
        val opened = b.backup.open(uri); val second = b.backup.open(uri); val arrival = b.sharing.open(Uri.fromFile(send.file))
        b.prefs.tidiedAt = 0; b.housekeeping.upkeep()
        assertFalse("what a closed app left behind is gone", left.exists()); second.close()
        val sum = b.backup.restore(opened, RestoreMode.MERGE); opened.close()
        assertEquals(2, sum.added); assertEquals(0, sum.missingFiles); listOf(f.cover, f.family, f.step).forEach { assertTrue("a picture arrived", b.photos.exists(it)) }; assertTrue(b.originals.exists(f.card))
        val r = b.sharing.add(arrival, mapOf("h1" to com.mundymorning.touchrecipe.core.share.RecipeShare.Choice.COPY)); arrival.close(); assertEquals(1, r.copied); assertEquals(3, b.repo.getRecipe(r.ids.single())!!.photoFiles.count(b.photos::exists))
        assertFalse("nothing stays behind", File(ctx.filesDir, "restoring").exists() || File(ctx.filesDir, "receiving").exists())
    }

    @Test fun aPictureBeingWrittenIsNotSweptAway() {
        val dir = File(ctx.filesDir, "photos").apply { mkdirs() }; val fresh = File(dir, "a.jpg.part").apply { writeBytes(ByteArray(9)) }; val old = File(dir, "b.jpg.part").apply { writeBytes(ByteArray(9)); setLastModified(System.currentTimeMillis() - 26 * 3_600_000L) }
        testContainer(ctx).photos.sweep(emptySet()); assertTrue(fresh.exists()); assertFalse(old.exists())
    }

    /** "Replace" means what is in the file, for the photographed card as well. */
    @Test fun replacingAlsoBringsBackTheCardThatWasThereThen() = blocking {
        val f = full(); val uri = Uri.fromFile(File(ctx.cacheDir, "card.zip")); f.c.backup.save(uri); val other = f.c.originals.saveBytes(jpegBytes(), "jpg")!!
        f.c.originals.link("h1", OriginalSource(SourceKind.IMAGE, files = listOf(other), text = "another card", capturedAt = 9), emptyList())
        f.c.backup.restore(uri, RestoreMode.MERGE); assertEquals("adding keeps mine", listOf(other), f.c.originals.forRecipe("h1")!!.source.files)
        f.c.backup.restore(uri, RestoreMode.REPLACE); assertEquals(listOf(f.card), f.c.originals.forRecipe("h1")!!.source.files)
        f.c.backup.restore(f.c.backup.safety.uri(f.c.backup.safety.all().first()), RestoreMode.REPLACE); assertEquals("and the safety copy brings the other one back", listOf(other), f.c.originals.forRecipe("h1")!!.source.files); assertTrue(f.c.originals.exists(other))
    }

    @Test fun namesInsideABackupCannotReachOutsideTheApp() = blocking {
        val c = newPhone(); val evil = File(ctx.cacheDir, "evil.zip")
        ZipOutputStream(evil.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("data.json")); z.write(BackupCodec.encode(BackupFile(exportedAt = 1, recipes = listOf(sampleRecipe("../../escape", "Odd id")))).toByteArray()); z.closeEntry()
            for (n in listOf("photos/../../out.jpg", "photos/..", "originals/../recipes/x.json", "photos/a/b.jpg", "photos/ok.jpg")) { z.putNextEntry(ZipEntry(n)); z.write(jpegBytes()); z.closeEntry() }
        }
        c.backup.restore(Uri.fromFile(evil), RestoreMode.MERGE)
        assertTrue(c.photos.exists("ok.jpg")); assertEquals(1, c.photos.all().size); assertFalse(File(ctx.filesDir, "out.jpg").exists()); assertFalse(File(ctx.filesDir.parentFile, "out.jpg").exists())
        val r = c.repo.recipes().first().single(); assertEquals("Odd id", r.title); assertTrue(SafeFiles.isPlainId(r.id))
    }

    @Test fun aBackupThatCannotBeWrittenIsReportedAndRemoved() = blocking {
        val f = full(); val dir = File(ctx.cacheDir, "nowhere").apply { deleteRecursively() }
        try { f.c.backup.save(Uri.fromFile(File(dir, "x.zip"))); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("could not be")) }
        assertEquals("a failed backup is not recorded as one", 0L, f.c.prefs.lastBackup.value.at)
        f.c.backup.save(Uri.fromFile(File(ctx.cacheDir, "y.zip"))); assertEquals(2, f.c.prefs.lastBackup.value.recipes)
    }

    @Test fun aShoppingListOrAMealPlanIsWorthASafetyCopyToo() = pumped {
        val c = newPhone(); assertNull("nothing to protect yet", c.backup.safety.make(SafetyReason.BEFORE_DELETE_ALL))
        c.shoppingList().add(Parse.quick("2 gallons milk")); val copy = c.housekeeping.eraseEverything(keepCopy = true); assertNotNull(copy); assertEquals(0, copy!!.recipes); assertTrue(c.shoppingList().live().isEmpty())
        c.backup.restore(c.backup.safety.uri(copy), RestoreMode.MERGE); assertEquals(1, c.shoppingList().live().size)
    }

    @Test fun deletingEverythingMeansEverythingUnlessASafetyCopyIsWanted() = pumped {
        val f = full(); f.c.repo.addCustomCategoryReturningId("Ours")
        val copy = f.c.housekeeping.eraseEverything(keepCopy = true)!!
        assertEquals(0, f.c.repo.recipeCount()); assertTrue(f.c.drafts.all().isEmpty()); assertTrue(f.c.repo.categories().first().all { it.builtIn }); assertTrue(f.c.shoppingList().live().isEmpty())
        f.c.backup.restore(f.c.backup.safety.uri(copy), RestoreMode.MERGE)
        assertEquals("Nonna Rosa", f.c.repo.getRecipe("h1")!!.family!!.from); assertTrue(f.c.photos.exists(f.family)); assertNotNull(f.c.originals.forRecipe("h1"))
        val cookies = android.webkit.CookieManager.getInstance(); cookies.setCookie("https://recipes.example", "visited=yes"); assertTrue(cookies.hasCookies())   // a website opened in the app
        assertNull(f.c.housekeeping.eraseEverything(keepCopy = false)); assertFalse(cookies.hasCookies())
        assertEquals(0, f.c.photos.all().size); assertEquals(0, f.c.originals.allFiles().size); assertTrue(f.c.backup.safety.all().isEmpty()); assertTrue(f.c.repo.deletedRecipes().first().isEmpty())
    }

    /** Emptying an app that is empty already has nothing to copy, and must not take the one copy that still holds the recipes. */
    @Test fun deletingEverythingTwiceKeepsTheFirstSafetyCopy() = pumped {
        val f = full(); val copy = f.c.housekeeping.eraseEverything(keepCopy = true)!!
        assertNull("nothing new to keep", f.c.housekeeping.eraseEverything(keepCopy = true)); assertEquals(1, f.c.backup.safety.all().size)
        f.c.backup.restore(f.c.backup.safety.uri(copy), RestoreMode.MERGE); assertEquals(2, f.c.repo.recipeCount())
        listOf(f.cover, f.family, f.step).forEach { assertTrue("the pictures are there", f.c.photos.exists(it)) }; assertTrue(f.c.originals.exists(f.card)); assertEquals("Half-read card", f.c.drafts.get(f.draftId)!!.recipe.title)
    }

    /** What was promised first is a copy. Where none can be made, everything stays, and the person is told why. */
    @Test fun withoutASafetyCopyNothingIsDeletedOrReplaced() = pumped {
        val f = full(); val uri = Uri.fromFile(File(ctx.cacheDir, "some.zip")); f.c.backup.save(uri); f.c.repo.saveRecipe(sampleRecipe("r3", "Third")); val before = everything(f.c); val dir = File(ctx.filesDir, "safety")
        val inTheWay = listOf<() -> Unit>({ dir.deleteRecursively(); dir.writeText("no folder can be made") }, { dir.delete(); SafetyReason.entries.forEach { File(dir, "${f.c.clock()}-${it.name}-3.zip/x").mkdirs() } })
        for ((n, block) in inTheWay.withIndex()) {
            block()
            try { f.c.housekeeping.eraseEverything(keepCopy = true); fail("$n: deleted") } catch (e: BackupException) { assertTrue(e.message!!, e.message!!.startsWith("Nothing was deleted")) }
            try { f.c.backup.restore(uri, RestoreMode.REPLACE); fail("$n: replaced") } catch (e: BackupException) { assertTrue(e.message!!, e.message!!.contains("were not changed")) }
            assertEquals("$n", before, everything(f.c))
        }
        dir.deleteRecursively(); assertNotNull(f.c.housekeeping.eraseEverything(keepCopy = true))
    }

    @Test fun aNoteForTheWeekIsWorthASafetyCopyToo() = blocking {
        val c = newPhone(); assertFalse(c.backup.hasAnything()); c.repo.setNote(day, "Church at five"); assertTrue(c.backup.hasAnything())
    }

    /** The list may be opened by another page in the very moment everything is being deleted: nobody may be left holding the old list, or a file that is gone. */
    @Test fun theShoppingListIsReallyGoneEvenWhenSomeoneOpensItMeanwhile() {
        val session = com.mundymorning.touchrecipe.shop.GrocerySession; session.erase(ctx)
        try {
            repeat(40) { n ->
                session.open(ctx).add(Parse.quick("milk, eggs, flour")); val go = java.util.concurrent.CountDownLatch(1)
                val readers = List(2) { kotlin.concurrent.thread { go.await(); repeat(30) { session.open(ctx).live() } } }
                go.countDown(); session.erase(ctx); readers.forEach { it.join() }
                assertEquals("round $n", 0, session.open(ctx).live().size)
                session.open(ctx).add(Parse.quick("tea")); session.close(); assertEquals("round $n: written to a file that exists", 1, session.open(ctx).live().size)
                session.erase(ctx)
            }
        } finally { session.erase(ctx) }
    }

    @Test fun theFirstStartAfterAnUpdateKeepsACopyAndTriesAgainWhenItCannot() = blocking {
        val c = full().c; val dir = File(ctx.filesDir, "safety"); dir.deleteRecursively(); c.prefs.lastVersion = ""
        dir.writeText("something is in the way")   // the copy cannot be written
        c.housekeeping.upkeep(); assertEquals("not ticked off", "", c.prefs.lastVersion)
        dir.delete(); c.housekeeping.upkeep()
        assertEquals(listOf(SafetyReason.AFTER_UPDATE), c.backup.safety.all().map { it.reason }); assertTrue(c.prefs.lastVersion.isNotEmpty())
        c.housekeeping.upkeep(); assertEquals("once is enough", 1, c.backup.safety.all().size)
    }

    @Test fun safetyCopiesStaySmallAndFew() = blocking {
        val clock = TestClock(); val f = full(clock)
        repeat(8) { clock.now += 1000; assertNotNull(f.c.backup.safety.make(SafetyReason.AFTER_UPDATE)) }
        assertEquals(SafetyCopies.KEEP, f.c.backup.safety.all().size)
        ZipFile(f.c.backup.safety.all().first().file).use { z -> assertEquals(setOf("data.json", "shopping.json"), z.entries().toList().map { it.name }.toSet()) }
        val empty = newPhone(); assertNull("nothing to protect yet", empty.backup.safety.make(SafetyReason.AFTER_UPDATE))
    }

    // ---- interruptions ----

    @Test fun aFileIsEitherTheOldOneOrTheNewOneNeverHalf() {
        val f = File(ctx.filesDir, "half/test.json"); SafeFiles.write(f, "old and whole".toByteArray())
        try { SafeFiles.write(f) { out -> out.write("new but".toByteArray()); throw java.io.IOException("No space left on device") }; fail() } catch (e: java.io.IOException) { }
        assertEquals("old and whole", f.readText()); assertEquals(1, f.parentFile!!.listFiles()!!.size)
    }

    @Test fun typingSurvivesTheAppBeingClosed() {
        val c = testContainer(ctx); c.editor.clear()
        c.editor.save(OpenEdit(recipe = Recipe(title = "Half typed", ingredients = listOf(Ingredient("a", "2 cups"))), sourceText = "Mum"))
        val again = EditorStore(ctx, DraftStore(ctx)); assertEquals("Half typed", again.find(null)!!.recipe.title); assertNull(again.find("other"))
        again.setAside(); assertNull(again.open.value); assertEquals("Half typed", DraftStore(ctx).all().first().recipe.title)
        c.editor.clear(); c.drafts.eraseAll()
    }

    private fun lemonade(title: String = "Porch Lemonade") = ImportDraft(Recipe(title = title, ingredients = listOf(Ingredient(text = "6 lemons")), directions = listOf(Direction(text = "Squeeze them.")), sourceUrl = "https://example.com/lemonade"),
        ImportMethod.JSON_LD, Confidence.MEDIUM, listOf(ImportWarning("servings", "Servings were not on the page.")), listOf("https://example.com/a.jpg"), source = OriginalSource(SourceKind.WEB, "https://example.com/lemonade", text = "6 lemons"))

    /** Android may close the app at any moment, also while someone corrects what an import got wrong. */
    @Test fun whatWasCorrectedInAnImportIsStillThereAfterTheAppWasClosed() = pumped {
        val c = newPhone(); c.importSession.photoFile = "cover.jpg"; c.importSession.draft.value = lemonade()
        val file = File(ctx.filesDir, "editor/import.json"); while (!file.isFile) kotlinx.coroutines.delay(10)
        suspend fun review(at: AppContainer) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { com.mundymorning.touchrecipe.ui.screens.ReviewViewModel(at, null) }.also { it.ready.first { r -> r } }
        val vm = review(c); assertEquals("cover.jpg", vm.state.value.photo); vm.edit { it.copy(title = "Aunt May's Lemonade", servings = "6") }; vm.flush()
        val again = testContainer(ctx); assertEquals("Porch Lemonade", again.importSession.draft.value!!.recipe.title); val back = review(again)
        assertTrue(back.state.value.restored); assertEquals("Aunt May's Lemonade", back.state.value.title); assertEquals("6", back.state.value.servings); assertEquals("cover.jpg", back.state.value.photo)
        assertEquals("what to check is still said", "Servings were not on the page.", back.state.value.warnings.single().message); assertEquals("https://example.com/lemonade", back.source.url)
        assertEquals("it is not listed a second time", 0, again.drafts.count())
        // starting over brings back what the page said
        back.startOver().join(); assertEquals("Porch Lemonade", back.state.value.title); assertFalse(back.state.value.restored)
        // another import begins meanwhile: the corrected one is what is kept
        back.edit { it.copy(title = "Corrected") }; back.flush(); again.importSession.draft.value = lemonade("Something else"); val next = review(again)
        assertEquals("Something else", next.state.value.title); assertEquals(listOf("Corrected"), again.drafts.all().map { it.recipe.title })
    }

    @Test fun aBackupHoldsWhatIsBeingWrittenAtThatMoment() = blocking {
        val c = newPhone(); c.repo.saveRecipe(sampleRecipe("r1", "Soup")); val pic = c.photos.saveBytes(jpegBytes())!!
        c.editor.save(OpenEdit("r1", sampleRecipe("r1", "Soup, better"), "Mum")); c.importSession.photoFile = pic; c.importSession.draft.value = lemonade()
        val uri = Uri.fromFile(File(ctx.cacheDir, "writing.zip")); assertEquals("the picture of the import goes along", 1, c.backup.save(uri).photos)
        c.backup.restore(uri, RestoreMode.MERGE); assertEquals("still open here, so not added again", 0, c.drafts.count())
        c.editor.setAside(); c.backup.restore(uri, RestoreMode.MERGE); assertEquals("nor after it was put aside", listOf("Soup, better"), c.drafts.all().map { it.recipe.title })
        val b = newPhone(); b.importSession.clear(); b.backup.restore(uri, RestoreMode.MERGE); b.backup.restore(uri, RestoreMode.MERGE)
        assertEquals(setOf("Soup, better", "Porch Lemonade"), b.drafts.all().map { it.recipe.title }.toSet()); assertEquals(2, b.drafts.count()); assertEquals("r1", b.drafts.all().single { it.recipe.title == "Soup, better" }.recipeId)
        assertEquals("Soup", b.repo.getRecipe("r1")!!.title); assertTrue(b.photos.exists(pic))
        // while an import is being looked over it is one recipe, as corrected
        val d = lemonade(); b.importSession.draft.value = d; b.editor.save(OpenEdit(recipe = d.recipe.copy(title = "Corrected"))); assertEquals(listOf("Corrected"), b.backup.snapshot().unfinished.filter { it.id !in b.drafts.all().map { x -> x.id } }.map { it.recipe.title })
    }

    /** The whole way through a file: what could not be read is said, and the rest of the family's recipes are there. */
    @Test fun aBackupWithOneOddValueIsStillRestored() = blocking {
        val a = newPhone(); a.repo.saveRecipe(sampleRecipe("r1", "Soup")); a.repo.saveRecipe(sampleRecipe("r2", "Bread")); a.importSession.draft.value = lemonade()
        val text = BackupCodec.encode(a.backup.snapshot()).replaceFirst("\"Bread\"", "{\"en\": \"Bread\"}").replaceFirst(Regex("\"findings\": \\[[^\\]]*]"), "\"findings\": [{\"field\": \"title\", \"message\": \"Check it\"}]")
        assertTrue(text.contains("\"en\"") && text.contains("Check it"))
        val f = File(ctx.cacheDir, "odd.zip"); java.util.zip.ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(java.util.zip.ZipEntry("data.json")); z.write(text.toByteArray()); z.closeEntry() }
        val b = newPhone(); b.importSession.clear(); assertTrue("it is known for a backup", b.backup.isBackup(Uri.fromFile(f)))
        val s = b.backup.restore(Uri.fromFile(f), RestoreMode.REPLACE); assertEquals(2, s.unread); assertEquals(2, b.repo.recipeCount())
        assertEquals("Soup", b.repo.getRecipe("r1")!!.title); assertEquals(sampleRecipe().ingredients.map { it.text }, b.repo.getRecipe("r2")!!.ingredients.map { it.text }); assertEquals("Porch Lemonade", b.drafts.all().single().recipe.title)
        assertEquals("not counted as a copy of everything", 0L, b.prefs.lastBackup.value.at)
    }

    /** A full phone: nothing begun may vanish because the place it was to be moved to could not be written. */
    @Test fun whatCannotBePutAsideStaysWhereItIs() {
        val c = newPhone(); val dir = File(ctx.filesDir, "drafts"); dir.deleteRecursively(); dir.writeText("in the way")
        try {
            c.editor.save(OpenEdit(recipe = Recipe(id = "a", title = "Half typed"))); assertFalse(c.editor.setAside()); assertEquals("Half typed", c.editor.open.value!!.recipe.title)
            c.editor.save(OpenEdit(recipe = Recipe(id = "b", title = "Another one"))); assertEquals("never written over", "Half typed", EditorStore(ctx, c.drafts).open.value!!.recipe.title)
            c.importSession.draft.value = lemonade(); assertNull(com.mundymorning.touchrecipe.ui.screens.draftFromImport(c)); assertEquals("Porch Lemonade", c.importSession.draft.value!!.recipe.title)
        } finally { dir.delete(); dir.mkdirs() }
    }

    private suspend fun <T> onMain(work: suspend () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { work() }

    /** The same on the pages: no recipe takes the place of one that could not be put aside, nothing is called kept that is not, and the person hears why. */
    @Test fun onAFullPhoneNothingIsReplacedAndItIsSaid() = pumped {
        val c = newPhone(); c.repo.saveRecipe(sampleRecipe("r1", "Soup")); c.importSession.draft.value = lemonade(); val dir = File(ctx.filesDir, "drafts"); dir.deleteRecursively(); dir.writeText("in the way")
        lateinit var page: ReviewViewModel
        try {
            assertFalse(onMain { c.makeRoom(null) { fail("$it is not kept anywhere") } }); assertEquals("Porch Lemonade", c.importSession.draft.value!!.recipe.title)
            val vm = onMain { ImportViewModel(c).also { it.start(ImportInput.Text("Fried Rice\nIngredients\n1 cup rice\nDirections\n1. Fry it.")) } }
            assertEquals(NO_ROOM, (vm.ui.first { it is ImportUi.Failed } as ImportUi.Failed).message); assertEquals("Porch Lemonade", c.importSession.draft.value!!.recipe.title)
            // one recipe is open in the editor and cannot be put aside; another one is changed
            c.editor.save(OpenEdit("r9", sampleRecipe("r9", "Half changed"), "Mum")); page = onMain { ReviewViewModel(c, "r1") }; page.ready.first { it }
            assertTrue("${page.trouble.value}", page.trouble.value.orEmpty().startsWith("The recipe you were writing before could not be put aside"))
            assertFalse(onMain { page.edit { it.copy(title = "Better Soup") }; page.flush() }); assertTrue("${page.trouble.value}", page.trouble.value.orEmpty().startsWith("What you write can’t be kept"))
            assertFalse("so it is not called kept", onMain { page.keepForLater() }); assertEquals("Better Soup", page.state.value.title); assertEquals("Half changed", c.editor.open.value!!.recipe.title)
        } finally { dir.delete(); dir.mkdirs() }
        assertTrue("with room again it is kept", onMain { page.keepForLater() }); assertEquals("Better Soup", c.editor.find("r1")!!.recipe.title); assertEquals("Porch Lemonade", c.importSession.draft.value!!.recipe.title); assertEquals(listOf("Half changed"), c.drafts.all().map { it.recipe.title })
    }

    /** "Undo" brings a discarded recipe back while another one is being written. That one waits with the unfinished recipes, once, and its page does not push the first away again when it is closed. */
    @Test fun undoWhileAnotherRecipeIsWrittenKeepsBoth() = pumped {
        val c = newPhone(); suspend fun page() = onMain { ReviewViewModel(c, null) }.also { it.ready.first { r -> r } }
        val first = page(); onMain { first.edit { it.copy(title = "Apple Cake") } }; val was = onMain { first.discard() }; assertNull(c.editor.open.value)
        val second = page(); assertTrue(onMain { second.edit { it.copy(title = "Pear Tart") }; second.flush() }); assertEquals("Pear Tart", c.editor.open.value!!.recipe.title)
        assertTrue(c.editor.setAside() && c.editor.save(was)); val again = page(); assertEquals("Apple Cake", again.state.value.title); assertTrue(again.state.value.restored)
        assertTrue(onMain { second.flush() }); assertEquals("Apple Cake", c.editor.open.value!!.recipe.title); assertEquals(listOf("Pear Tart"), c.drafts.all().map { it.recipe.title }); assertNull(second.trouble.value)
        // what was typed there in the very last moment is kept as well, and nothing is written over
        assertTrue(onMain { second.edit { it.copy(title = "Pear Tart with Almonds") }; second.flush() }); assertEquals("Pear Tart with Almonds", c.editor.open.value!!.recipe.title); assertEquals(setOf("Pear Tart", "Apple Cake"), c.drafts.all().map { it.recipe.title }.toSet())
        // "Keep for later" means it, even when its unfinished recipe was thrown away meanwhile
        c.editor.clear(); assertTrue(onMain { second.keepForLater() }); assertEquals("Pear Tart with Almonds", c.editor.open.value!!.recipe.title)
    }

    /** The app's own browser hands over picked words the same way. The picture of the recipe that waited goes with that one and not to the next. */
    @Test fun anImportThatWaitsMakesRoomWithItsPicture() = pumped {
        val c = newPhone(); c.importSession.photoFile = "cover.jpg"; c.importSession.draft.value = lemonade(); val moved = ArrayList<String>()
        assertTrue(onMain { c.makeRoom("https://example.com/cookies") { moved += it } }); assertEquals(listOf("Porch Lemonade"), moved); assertNull(c.importSession.draft.value); assertNull(c.importSession.photoFile)
        assertEquals("cover.jpg", c.drafts.all().single().recipe.photo); c.importSession.draft.value = lemonade("Read once more")
        assertTrue("the same page read once more replaces it", onMain { c.makeRoom("https://example.com/lemonade/") { moved += it } }); assertNull(c.importSession.draft.value); assertEquals(1, moved.size); assertEquals(1, c.drafts.count())
    }

    /** Recipe Rescue works on a copy. Until it is saved, the recipe shows the card as it did, and the photo itself is never touched. */
    @Test fun aCardStraightenedOnceMoreIsReplacedOnlyWhenThatIsSaved() = pumped {
        val c = newPhone(); c.repo.saveRecipe(sampleRecipe("r1", "Soup")); fun page(tone: Int) = c.originals.saveBytes(jpegBytes(tone), "jpg")!!
        val photo = page(0xFF202020.toInt()); val first = page(0xFF303030.toInt()); assertTrue(c.originals.link("r1", OriginalSource(SourceKind.IMAGE, files = listOf(photo), cleaned = listOf(first), text = "2 onions"), emptyList()))
        val saved = c.repo.getRecipe("r1")!!; c.drafts.save(RescueDraft(id = "d1", recipe = saved, recipeId = "r1", source = c.originals.forRecipe("r1")!!.source, createdAt = 1, updatedAt = 1))
        val vm = onMain { RescueViewModel(c, "d1") }; suspend fun straighten(tone: Int) = page(tone).also { new -> onMain { vm.changeSource(vm.state.value!!.draft.source.copy(cleaned = listOf(new))) } }
        val second = straighten(0xFF404040.toInt()); val third = straighten(0xFF505050.toInt()); while (c.originals.exists(second)) kotlinx.coroutines.delay(10)   // a copy nobody shows is let go
        assertTrue("the recipe still shows this one", c.originals.exists(first)); assertEquals(listOf(first), c.originals.forRecipe("r1")!!.source.cleaned); assertEquals(listOf(third), c.drafts.get("d1")!!.source.cleaned)
        onMain { vm.saveRecipe({ fail("not saved") }) { } }; while (c.originals.exists(first)) kotlinx.coroutines.delay(10)
        assertEquals(listOf(third), c.originals.forRecipe("r1")!!.source.cleaned); assertTrue(c.originals.exists(photo) && c.originals.exists(third)); assertEquals(0, c.drafts.count())
        // 1.5.1 let go of such a copy at once. Where that left a name without a picture, the photo is shown as it was taken, and a backup does not name what it cannot hold
        c.originals.file(third).delete(); val now = c.originals.forRecipe("r1")!!.source; assertEquals(listOf(""), now.cleaned); assertEquals(photo, now.best(0)); assertEquals(listOf(photo), c.originals.allLinked().single().source.allFiles)
    }

    /** A card that was kept as a picture and typed by hand has no text of its own. Its photo goes too when it is taken away, and so does a scan on a phone without room, where that is wanted most. */
    @Test fun aStoredOriginalIsReallyRemoved() = blocking {
        val c = newPhone()
        fun page(tone: Int) = c.originals.saveBytes(jpegBytes(tone), "jpg")!!
        val card = page(0xFF202020.toInt())
        assertTrue(c.originals.link("card", OriginalSource(SourceKind.IMAGE, files = listOf(card)), emptyList())); assertTrue(c.originals.removeFiles("card", c.drafts)); assertFalse(c.originals.exists(card)); assertNull(c.originals.forRecipe("card"))
        val files = listOf(page(0xFF303030.toInt()), page(0xFF404040.toInt())); val asked = HelpNote(target = "recipe", text = "How hot?")
        assertTrue(c.originals.link("scan", OriginalSource(SourceKind.IMAGE, files = files.take(1), cleaned = files.drop(1), text = "2 onions"), listOf(asked)))
        val inTheWay = File(ctx.filesDir, "originals/recipes/scan.json.part").apply { mkdirs(); File(this, "x").writeText("x") }   // nothing new can be written
        try { assertFalse(c.originals.removeFiles("scan", c.drafts)) } finally { inTheWay.deleteRecursively() }
        assertTrue("the files make room first", files.none { c.originals.exists(it) }); assertEquals("and the old note stays until there is a new one", "2 onions", c.originals.forRecipe("scan")!!.source.text)
        assertTrue(c.originals.removeFiles("scan", c.drafts)); val rest = c.originals.forRecipe("scan")!!; assertEquals("2 onions", rest.source.text); assertEquals(emptyList<String>(), rest.source.allFiles); assertEquals(listOf(asked), rest.helpNotes)
    }

    /** A backup that was made while a recipe was unfinished brings that back later, although it has become a recipe meanwhile. Saved once more, it stands beside the finished one, with its heart and stars. */
    @Test fun anUnfinishedRecipeThatComesBackInABackupDoesNotReplaceTheFinishedOne() = pumped {
        val c = newPhone(); val zip = File(ctx.cacheDir, "begun.zip")
        c.drafts.save(RescueDraft(id = "d1", recipe = sampleRecipe("r1", "Soup"), source = OriginalSource(SourceKind.TEXT, text = "2 onions"), createdAt = 1, updatedAt = 1)); c.backup.save(Uri.fromFile(zip))
        suspend fun finish(): String { val id = kotlinx.coroutines.CompletableDeferred<String>(); onMain { val vm = RescueViewModel(c, "d1"); repeat(2) { vm.saveRecipe({ id.completeExceptionally(AssertionError("not saved")) }) { id.complete(it) } } }; return id.await() }
        assertEquals("r1", finish()); assertEquals(0, c.drafts.count()); assertEquals("tapped twice, it is there once", 1, c.repo.recipeCount()); c.repo.editRecipe("r1") { it.copy(favorite = true, rating = 5) }
        c.backup.restore(Uri.fromFile(zip), RestoreMode.MERGE); assertEquals("the unfinished one is back", 1, c.drafts.count()); val second = finish()
        assertNotEquals("r1", second); assertEquals(2, c.repo.recipeCount()); assertTrue(c.repo.getRecipe("r1")!!.let { it.favorite && it.rating == 5 }); assertFalse(c.repo.getRecipe(second)!!.favorite)
        assertEquals(listOf("2 onions", "2 onions"), listOf("r1", second).map { c.originals.forRecipe(it)!!.source.text }); assertEquals(0, c.drafts.count())
    }

    @Test fun cookingRemembersServingsAndEveryTimer() = blocking {
        val c = testContainer(ctx); c.repo.saveRecipe(sampleRecipe())
        c.repo.saveCookSession(Repository.CookSession("r1", 1, setOf(0), CookTimer(600_000, 500_000, 123L), 1, false, servings = 10, others = listOf(StepTimer(0, 60_000, 30_000, 99L))))
        val s = c.repo.cookSession("r1")!!; assertEquals(10, s.servings); assertEquals(99L, s.others.single().endAtMs)
    }

    // ---- Android's own backup ----

    @Test fun theWordsAreSavedBeforeAnyPictures() = blocking {
        val f = full(); val db = File(ctx.dataDir, "databases").apply { mkdirs() }; File(db, "touch_recipe.db").writeText("db"); File(db, "touch_recipe.db-wal").writeText("wal")
        val (words, pictures) = FamilyBackupAgent.plan(ctx.filesDir, db, File(ctx.dataDir, "shared_prefs"))
        assertTrue(words.map { it.name }.containsAll(listOf("touch_recipe.db", "touch_recipe.db-wal", "h1.json", f.draftId + ".json")))
        assertEquals(setOf(f.cover, f.family, f.step, f.card), pictures.map { it.name }.toSet())
        assertEquals(pictures.map { it.length() }.sorted(), pictures.map { it.length() })
        assertTrue(words.none { it in pictures })
    }

    /** What BackupAgent.isFileEligibleForRestore does: a rule that names a folder only lets its files in once that folder is there. Seen on a virtual phone, where no picture came back. */
    @Test fun androidPutsEveryFileBackOnANewPhone() = blocking {
        full(); val rules = Regex("""domain="file" path="([^"]+)"""").findAll(File("src/main/res/xml/backup_rules.xml").readText()).map { it.groupValues[1] }.toList(); assertTrue("$rules", rules.size >= 5)
        val phone = File(ctx.cacheDir, "new-phone").apply { deleteRecursively(); mkdirs() }; val db = File(ctx.dataDir, "databases")
        val (words, pictures) = FamilyBackupAgent.plan(ctx.filesDir, db, File(ctx.dataDir, "shared_prefs")); val sent = FamilyBackupAgent.folders(ctx.filesDir) + (words + pictures).filter { it.startsWith(ctx.filesDir) }
        fun allowed(to: File) = rules.any { r -> val named = File(phone, r); if (named.isDirectory) (if (to.isDirectory) to == named else to.toPath().startsWith(named.toPath())) else to == named }
        val lost = sent.filter { f -> val to = File(phone, f.relativeTo(ctx.filesDir).path); if (!allowed(to)) true else { if (f.isDirectory) to.mkdirs() else { to.parentFile!!.mkdirs(); f.copyTo(to) }; false } }
        assertEquals("left behind", emptyList<String>(), lost.map { it.name }); assertTrue(pictures.size >= 4 && pictures.all { File(phone, it.relativeTo(ctx.filesDir).path).length() == it.length() })
    }

    // ---- a large family library ----

    @Test fun thousandsOfRecipesSaveAndComeBack() = blocking {
        val c = newPhone(); val n = 2500
        c.db.recipes().upsertAll((1..n).map { sampleRecipe("r$it", "Recipe $it").copy(rawSource = "x".repeat(2000), createdAt = 1, updatedAt = it.toLong()).toEntity() })
        val zip = File(ctx.cacheDir, "big.zip"); assertEquals(n, c.backup.save(Uri.fromFile(zip)).recipes)
        val b = newPhone(); assertEquals(n, b.backup.restore(Uri.fromFile(zip), RestoreMode.MERGE).added)
        assertEquals(n, b.repo.recipes().first().size); assertEquals("Recipe 77", b.repo.getRecipe("r77")!!.title)
    }

    @Test fun aHugePhotoIsKeptWithoutFillingMemory() = blocking {
        val c = testContainer(ctx); val big = File(ctx.cacheDir, "big.bin")
        RandomAccessFile(big, "rw").use { it.setLength(90L * 1024 * 1024) }
        val name = c.originals.copyFromUri(Uri.fromFile(big), "jpg"); assertNotNull("a 90 MB original is kept", name); assertEquals(big.length(), c.originals.file(name!!).length())
        c.originals.file(name).delete(); big.delete(); Unit
    }
}
