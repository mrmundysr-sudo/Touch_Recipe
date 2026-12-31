package com.mundymorning.touchrecipe.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.backup.BackupCodec
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.backup.ShareNote
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import com.mundymorning.touchrecipe.core.share.RecipeShare.State
import com.mundymorning.touchrecipe.ui.jpegBytes
import com.mundymorning.touchrecipe.ui.sampleRecipe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Recipes travelling between two phones as files: nothing is lost, nothing is doubled, nothing of the receiver's changes without being asked. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
open class ShareTest {
    private val base: Context get() = ApplicationProvider.getApplicationContext()

    /** A phone of its own: separate files, settings and database. */
    private inner class Phone(private val name: String) : ContextWrapper(base) {
        var now = 1_700_000_000_000L
        private val root = File(base.cacheDir, "phone-$name").apply { deleteRecursively(); mkdirs() }
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(n: String?, mode: Int): SharedPreferences = base.getSharedPreferences("$name-$n", mode)
        val db = AppDatabase.inMemory(base); val repo = Repository(db) { now }; val photos = PhotoStore(this); val originals = OriginalStore(this); val drafts = DraftStore(this)
        val sharing = Sharing(this, repo, photos, originals, drafts) { now }
        init { listOf("touch_recipe_received").forEach { getSharedPreferences(it, 0).edit().clear().commit() }; runBlocking { repo.ensureSeeded() }; phones += this }
        fun photo(seed: Int): String = photos.saveBytes(jpegBytes(0xFF000000.toInt() or (seed * 7919)))!!
        fun recipe(id: String) = runBlocking { repo.getRecipe(id) }
        fun save(r: Recipe) = runBlocking { now += 1000; repo.saveRecipe(r) }
        fun all() = runBlocking { repo.allRecipes() }
        fun parcel(vararg ids: String, story: Boolean = true, note: ShareNote = ShareNote(), smaller: Boolean = false, book: Cookbook? = null) = runBlocking { sharing.build(ids.toList(), story, note, smaller, book) }.file
        fun open(f: File) = runBlocking { sharing.open(Uri.fromFile(f)) }
        fun add(a: Arrival, choices: Map<String, Choice> = emptyMap()) = runBlocking { now += 1000; sharing.add(a, choices) }.also { a.close() }
    }
    private val phones = ArrayList<Phone>()
    @After fun close() { phones.forEach { it.db.close() } }

    private fun Phone.familyRecipe(): Recipe {
        val card = originals.saveBytes(jpegBytes(0xFF885522.toInt()), "jpg")!!
        val r = save(sampleRecipe("pie", "Grandma’s Apple Pie", photo = photo(1)).copy(rating = 5, favorite = true, notes = "Use tart apples.", family = FamilyStory(
            from = "Grandma Rose", since = "1962", story = "She baked it for every birthday.", photos = listOf(FamilyPhoto(photo(2), "Rose in her kitchen")),
            memories = listOf(Memory("m1", "2024-11-28", "Everyone had seconds.", photo(3), "Mom"))),
            directions = listOf(Direction("d1", "Peel the apples.", image = photo(4)), Direction("d2", "Bake 45 minutes.", 2700))))
        originals.link(r.id, OriginalSource(SourceKind.IMAGE, files = listOf(card)), listOf(HelpNote(id = "h", target = "ingredient:i1", text = "Is this a cup?")))
        return r
    }

    @Test fun aCardThatFindsNoRoomIsSaidAndTheRecipeStillArrives() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe(); val f = mom.parcel("pie")
        java.io.File(me.filesDir.walkTopDown().first { it.isDirectory && it.name == "recipes" }, "pie.json/in-the-way").mkdirs()
        val r = me.add(me.open(f)); assertEquals(1, r.added); assertEquals(1, r.cardsLost); assertNotNull(me.recipe("pie"))
        val other = Phone("other"); assertEquals(0, other.add(other.open(f)).cardsLost); assertTrue(other.originals.exists(other.originals.forRecipe("pie")!!.source.files.single()))
    }

    @Test fun aRecipeArrivesWithItsStoryItsPhotosAndTheHandwrittenCard() {
        val mom = Phone("mom"); val me = Phone("me"); val sent = mom.familyRecipe()
        val f = mom.parcel("pie", note = ShareNote("Mom", "Dad’s favorite."))
        assertEquals("Grandma-s-Apple-Pie.touchrecipe", f.name)
        val a = me.open(f)
        assertEquals("Mom", a.from); assertEquals("Dad’s favorite.", a.message); assertEquals(0, a.missing); assertTrue(a.hasCard("pie")); assertEquals(State.NEW, a.rows.single().state)
        assertTrue("opening a file adds nothing", me.all().isEmpty())
        val r = me.add(a); assertEquals(1, r.added)
        val got = me.recipe("pie")!!
        assertEquals(sent.title, got.title); assertEquals(sent.family, got.family); assertEquals(sent.notes, got.notes); assertEquals(5, got.rating); assertFalse("the sender's heart stays with the sender", got.favorite)
        assertEquals(4, got.photoFiles.size); got.photoFiles.forEach { assertArrayEquals(mom.photos.file(it).readBytes(), me.photos.file(it).readBytes()) }
        val card = me.originals.forRecipe("pie")!!; assertTrue(me.originals.exists(card.source.files.single())); assertTrue("questions about my reading are not sent along", card.helpNotes.isEmpty())
        // taking it back leaves nothing behind, not even in Recently deleted
        runBlocking { r.undo() }; assertTrue(me.all().isEmpty()); assertTrue(runBlocking { me.db.history().deleted() }.isEmpty())
    }

    @Test fun withoutTheStoryOnlyTheRecipeGoes() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe()
        val weight = runBlocking { mom.sharing.weigh(listOf("pie"), true) }; assertEquals(5, weight.pictures); assertEquals(1, weight.stories); assertEquals(1, weight.cards)
        assertEquals(2, runBlocking { mom.sharing.weigh(listOf("pie"), false) }.pictures)
        val a = me.open(mom.parcel("pie", story = false)); assertFalse(a.hasCard("pie")); me.add(a)
        assertNull(me.recipe("pie")!!.family); assertNull(me.originals.forRecipe("pie")); assertEquals(2, me.recipe("pie")!!.photoFiles.size)
    }

    @Test fun theFileStaysReadableByEarlierVersionsAndTheIphoneApp() {
        val mom = Phone("mom"); mom.familyRecipe(); val f = mom.parcel("pie")
        val names = ArrayList<String>(); var json = ""
        ZipInputStream(f.inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; names += e.name; if (e.name == "data.json") json = z.readBytes().toString(Charsets.UTF_8) } }
        assertEquals("the recipe comes first", "data.json", names.first()); assertTrue(names.any { it == "photos/${mom.recipe("pie")!!.photo}" })
        assertTrue(json.contains("\"kind\": \"share\"")); assertTrue(json.contains("\"format\": \"touch-recipe-backup\"")); assertTrue(json.contains("\"version\": 1"))
        assertFalse("the sender's own settings and plans never travel", json.contains("\"preferences\": {\n        \""))
    }

    @Test fun aFileFromTheIphoneAppIsRead() {
        val ios = """{"format":"touch-recipe-backup","version":1,"kind":"share","exportedAt":1,"appVersion":"1","recipes":[{"id":"x","title":"Lobster","rating":5,"ingredients":[{"id":"i","text":"2 tails"}],"directions":[{"id":"d","text":"Bake."}],"categoryIds":["b_dinner"],"favorite":false,"createdAt":1,"updatedAt":1}],"categories":[],"mealPlan":[],"dayNotes":[],"menus":[],"groceryItems":[],"preferences":{}}"""
        val me = Phone("me"); val a = me.open(File(me.cacheDir, "x.touchrecipe").apply { writeText(ios) }); me.add(a)
        assertEquals("Lobster", me.recipe("x")!!.title); assertEquals(5, me.recipe("x")!!.rating); assertEquals(listOf("b_dinner"), me.recipe("x")!!.categoryIds)
    }

    @Test fun badAndHalfArrivedFilesAreRefusedAndChangeNothing() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe(); me.save(sampleRecipe("a", "Mine"))
        val whole = mom.parcel("pie").readBytes()
        val bad = listOf(ByteArray(0), "not json".toByteArray(), "PKxx garbage".toByteArray(), whole.copyOf(whole.size / 2), whole.copyOf(400))
        for ((i, b) in bad.withIndex()) {
            val e = assertThrows("file $i", BackupException::class.java) { me.open(File(me.cacheDir, "bad$i.touchrecipe").apply { writeBytes(b) }) }
            assertFalse(e.message.isNullOrBlank())
        }
        assertThrows(BackupException::class.java) { mom.parcel() }
        assertEquals(listOf("Mine"), me.all().map { it.title }); assertTrue(me.photos.all().isEmpty()); assertFalse("nothing half unpacked is left lying about", File(me.filesDir, Sharing.FOLDER).exists())
    }

    @Test fun picturesThatWentMissingAreCountedAndTheRecipeStillArrives() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe()
        val out = ByteArrayOutputStream()
        ZipInputStream(mom.parcel("pie").inputStream()).use { z -> ZipOutputStream(out).use { o -> var dropped = false; while (true) { val e = z.nextEntry ?: break; val b = z.readBytes(); if (!dropped && e.name.startsWith("photos/")) { dropped = true; continue }; o.putNextEntry(ZipEntry(e.name)); o.write(b); o.closeEntry() } } }
        val a = me.open(File(me.cacheDir, "m.touchrecipe").apply { writeBytes(out.toByteArray()) }); assertEquals(1, a.missing)
        me.add(a); assertEquals("Grandma’s Apple Pie", me.recipe("pie")!!.title); assertTrue(me.recipe("pie")!!.photoFiles.all(me.photos::exists))
    }

    @Test fun duplicatesAreFoundByIdOrByTitleAndSource() {
        val have = listOf(sampleRecipe("a", "Spaghetti"), sampleRecipe("b", "Soup").copy(sourceUrl = "https://www.x.com/soup?utm=1"))
        assertNotNull(RecipeShare.findDuplicate(sampleRecipe("a", "Renamed"), have))
        assertNotNull(RecipeShare.findDuplicate(sampleRecipe("zz", " soup ").copy(sourceUrl = "http://x.com/soup/"), have))
        assertNull(RecipeShare.findDuplicate(sampleRecipe("zz", "Soup").copy(sourceUrl = "https://other.com/soup"), have))
        assertNull(RecipeShare.findDuplicate(sampleRecipe("zz", "Brand new"), have))
    }

    @Test fun addingNeverOverwritesAndEachChoiceDoesWhatItSays() {
        val her = Phone("her"); val me = Phone("me")
        me.save(sampleRecipe("mine", "Pasta").copy(rating = 2, favorite = true, notes = "mine", categoryIds = listOf("b_lunch"), family = FamilyStory(from = "Aunt Jo", memories = listOf(Memory("mm", "", "My own memory")))))
        her.save(sampleRecipe("mine", "Pasta", photo = her.photo(9)).copy(rating = 5, notes = "theirs", categoryIds = listOf("b_dinner", "custom_gone"), family = FamilyStory(from = "Great-aunt Jo", story = "From Naples."))); her.save(sampleRecipe("n", "Fresh"))
        // default: the one I have is skipped, the new one is added
        var r = me.add(me.open(her.parcel("mine", "n")))
        assertEquals(1, r.added); assertEquals(1, r.skipped); assertEquals("mine", me.recipe("mine")!!.notes)
        // the same file again adds nothing twice
        val again = me.open(her.parcel("mine", "n")); assertEquals(listOf(State.CHANGED, State.SAME), again.rows.map { it.state }); assertTrue(again.rows[0].differences.contains("The notes are different"))
        // keep both
        r = me.add(again, mapOf("mine" to Choice.COPY)); assertEquals(1, r.added); assertEquals(1, r.copied); assertEquals(1, r.skipped)
        val copy = me.all().single { it.title == "Pasta (shared)" }
        assertEquals(5, copy.rating); assertFalse(copy.favorite); assertNotEquals("mine", copy.id); assertEquals(listOf("b_dinner"), copy.categoryIds); assertTrue(me.photos.exists(copy.photo))
        assertNotEquals(her.recipe("mine")!!.ingredients[0].id, copy.ingredients[0].id)
        // replace: their words, with my heart, stars, categories and memories, and my version kept
        r = me.add(me.open(her.parcel("mine")), mapOf("mine" to Choice.REPLACE)); assertEquals(1, r.replaced)
        val now = me.recipe("mine")!!; assertEquals("theirs", now.notes); assertEquals(2, now.rating); assertTrue(now.favorite); assertEquals(listOf("b_lunch"), now.categoryIds)
        assertEquals("Great-aunt Jo", now.family!!.from); assertEquals(listOf("My own memory"), now.family!!.memories.map { it.text })
        assertEquals("mine", runBlocking { me.repo.versions("mine").first() }.first().recipe.notes)
        runBlocking { r.undo() }; assertEquals("mine", me.recipe("mine")!!.notes); assertEquals("Aunt Jo", me.recipe("mine")!!.family!!.from)
    }

    @Test fun aLaterVersionUpdatesARecipeILeftAloneButNeverOneIChanged() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe(); mom.save(sampleRecipe("soup", "Soup"))
        me.add(me.open(mom.parcel("pie", "soup")))
        // using a recipe is not changing it
        runBlocking { me.repo.setFavorite("pie", true); me.repo.setRating("pie", 3); me.repo.updateIngredients("pie") { l -> l.map { it.copy(checked = true) } } }
        me.save(me.recipe("soup")!!.copy(notes = "I add lemon."))
        mom.save(mom.recipe("pie")!!.copy(notes = "Use tart apples and a little clove.")); mom.save(mom.recipe("soup")!!.copy(notes = "More salt."))
        val a = me.open(mom.parcel("pie", "soup"))
        assertEquals(listOf(Choice.REPLACE, Choice.SKIP), a.rows.map { it.suggested }); assertEquals(listOf(State.CHANGED, State.CHANGED), a.rows.map { it.state })
        val r = me.add(a); assertEquals(1, r.replaced); assertEquals(1, r.skipped)
        assertEquals("Use tart apples and a little clove.", me.recipe("pie")!!.notes); assertEquals(3, me.recipe("pie")!!.rating); assertTrue(me.recipe("pie")!!.favorite)
        assertEquals("I add lemon.", me.recipe("soup")!!.notes); assertEquals(2, me.all().size)
    }

    @Test fun mySharedRecipeComingBackIsRecognised() {
        val mom = Phone("mom"); val me = Phone("me"); mom.familyRecipe()
        me.add(me.open(mom.parcel("pie", story = false)))
        val a = mom.open(me.parcel("pie")); assertEquals("my story is not thrown away because it was not sent back", State.SAME, a.rows.single().state); a.close()
        me.save(me.recipe("pie")!!.copy(notes = "Pears work too."))
        val b = mom.open(me.parcel("pie")); assertEquals(Choice.SKIP, b.rows.single().suggested); mom.add(b, mapOf("pie" to Choice.REPLACE))
        val r = mom.recipe("pie")!!; assertEquals("Pears work too.", r.notes); assertEquals("Grandma Rose", r.family!!.from); assertEquals(1, r.family!!.memories.size); assertNotNull(r.directions[0].image)
    }

    @Test fun aPictureNameThatIsTakenGetsANewNameAndStrangeNamesAreIgnored() {
        val mom = Phone("mom"); val me = Phone("me"); val name = mom.photo(5); mom.save(sampleRecipe("a", "A", photo = name))
        me.photos.file(name).writeBytes(jpegBytes(0xFF112233.toInt())); val before = me.photos.file(name).readBytes()
        me.add(me.open(mom.parcel("a")))
        assertArrayEquals("a picture of mine is never overwritten", before, me.photos.file(name).readBytes()); assertNotEquals(name, me.recipe("a")!!.photo); assertArrayEquals(mom.photos.file(name).readBytes(), me.photos.file(me.recipe("a")!!.photo!!).readBytes())
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> z.putNextEntry(ZipEntry("data.json")); z.write(BackupCodec.encode(com.mundymorning.touchrecipe.core.backup.BackupFile(exportedAt = 1, kind = "share", recipes = listOf(sampleRecipe("../../evil", "Evil", photo = "../../evil.jpg")))).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("photos/../../evil.jpg")); z.write(byteArrayOf(1)); z.closeEntry() }
        me.add(me.open(File(me.cacheDir, "evil.touchrecipe").apply { writeBytes(out.toByteArray()) }))
        val evil = me.all().single { it.title == "Evil" }; assertFalse(evil.id.contains("/")); assertNull(evil.photo); assertFalse(File(me.filesDir.parentFile, "evil.jpg").exists())
    }

    @Test fun aWholeCookbookArrivesInItsChaptersAndGrowsWhenItIsSentAgain() {
        val mom = Phone("mom"); val me = Phone("me"); listOf("a", "b", "c").forEach { mom.save(sampleRecipe(it, "Recipe $it").copy(sourceUrl = null)) }
        val cover = mom.photo(8); val book = Cookbook(id = "book", title = "The Rose Family Table", dedication = "For everyone who ever licked the spoon.", cover = cover, chapters = listOf(CookbookChapter("c1", "Sundays", recipeIds = listOf("a", "b"))))
        me.add(me.open(mom.parcel("a", "b", book = book)))
        val got = runBlocking { me.repo.getCookbook("book") }!!; assertEquals("The Rose Family Table", got.title); assertEquals(listOf("a", "b"), got.chapters.single().recipeIds); assertTrue(me.photos.exists(got.cover))
        runBlocking { me.repo.saveCookbook(got.copy(title = "Our Table")) }
        me.add(me.open(mom.parcel("a", "b", "c", book = book.copy(chapters = listOf(CookbookChapter("c1", "Sundays", recipeIds = listOf("a", "c", "b")))))))
        val more = runBlocking { me.repo.getCookbook("book") }!!; assertEquals("my own title stays", "Our Table", more.title); assertEquals(listOf("a", "b", "c"), more.chapters.single().recipeIds)
    }
}
