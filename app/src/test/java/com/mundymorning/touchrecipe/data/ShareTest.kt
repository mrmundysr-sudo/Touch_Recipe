package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import com.mundymorning.touchrecipe.ui.sampleRecipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShareTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val jpeg = byteArrayOf(1, 2, 3, 4, 5)

    @Test fun aShareFileRoundTripsRecipesAndPhotosAndIsMarkedAsAShare() {
        val r = sampleRecipe("a", "Pasta", photo = "p1.jpg").copy(rating = 4)
        val built = RecipeShare.build(listOf(r), { if (it == "p1.jpg") jpeg else null }, "1.2.0", 5L)
        assertEquals("Pasta.touchrecipe", built.name); assertEquals(1, built.count)
        val p = RecipeShare.parse(built.bytes)
        assertEquals("Pasta", p.recipes.single().title); assertEquals(4, p.recipes.single().rating); assertArrayEquals(jpeg, p.photos["p1.jpg"])
        val json = java.util.zip.ZipInputStream(built.bytes.inputStream()).let { z -> z.nextEntry; z.readBytes().toString(Charsets.UTF_8) }
        assertTrue(json.contains("\"kind\": \"share\"")); assertTrue(json.contains("touch-recipe-backup"))
        assertEquals("3-recipes.touchrecipe", RecipeShare.build(listOf(r, r, r), { null }).name)
    }

    @Test fun aFileFromTheIphoneAppIsRead() {
        val ios = """{"format":"touch-recipe-backup","version":1,"kind":"share","exportedAt":1,"appVersion":"1","recipes":[{"id":"x","title":"Lobster","rating":5,"ingredients":[{"id":"i","text":"2 tails"}],"directions":[{"id":"d","text":"Bake."}],"categoryIds":["b_dinner"],"favorite":false,"createdAt":1,"updatedAt":1}],"categories":[],"mealPlan":[],"groceryItems":[],"preferences":{}}"""
        val p = RecipeShare.parse(ios.toByteArray())
        assertEquals("Lobster", p.recipes.single().title); assertEquals(5, p.recipes.single().rating)
    }

    @Test fun badFilesAreRefusedWithAMessage() {
        for (b in listOf(null, ByteArray(0), "not json".toByteArray(), "PKxx garbage".toByteArray())) assertThrows(BackupException::class.java) { RecipeShare.parse(b) }
        assertThrows(BackupException::class.java) { RecipeShare.build(emptyList(), { null }) }
    }

    @Test fun duplicatesAreFoundByIdOrByTitleAndSource() {
        val have = listOf(sampleRecipe("a", "Spaghetti"), sampleRecipe("b", "Soup").copy(sourceUrl = "https://www.x.com/soup?utm=1"))
        assertNotNull(RecipeShare.findDuplicate(sampleRecipe("a", "Renamed"), have))
        assertNotNull(RecipeShare.findDuplicate(sampleRecipe("zz", " soup ").copy(sourceUrl = "http://x.com/soup/"), have))
        assertNull(RecipeShare.findDuplicate(sampleRecipe("zz", "Soup").copy(sourceUrl = "https://other.com/soup"), have))
        assertNull(RecipeShare.findDuplicate(sampleRecipe("zz", "Brand new"), have))
    }

    @Test fun addingNeverOverwritesAndEachChoiceDoesWhatItSays() = runBlocking {
        val db = AppDatabase.inMemory(ctx); val repo = Repository(db); val photos = PhotoStore(ctx); repo.ensureSeeded()
        repo.saveRecipe(sampleRecipe("mine", "Pasta").copy(rating = 2, favorite = true, notes = "mine"))
        val incoming = listOf(sampleRecipe("mine", "Pasta", photo = "sh1.jpg").copy(rating = 5, notes = "theirs", categoryIds = listOf("b_dinner", "custom_gone")), sampleRecipe("n", "Fresh"))
        val parsed = RecipeShare.Parsed(incoming, mapOf("sh1.jpg" to jpeg))
        // default: the duplicate is skipped, the new one is added
        var r = ShareImporter.apply(repo, photos, parsed, emptyMap())
        assertEquals(1, r.added); assertEquals(1, r.skipped); assertEquals("mine", repo.getRecipe("mine")!!.notes)
        // keep both
        r = ShareImporter.apply(repo, photos, parsed, mapOf("mine" to Choice.COPY))
        assertEquals(1, r.added); assertEquals(1, r.copied); assertEquals(1, r.skipped)   // "Fresh" is already here from the first add
        val copy = repo.allRecipes().single { it.title == "Pasta (shared)" }
        assertEquals(5, copy.rating); assertFalse(copy.favorite); assertNotEquals("mine", copy.id); assertEquals(listOf("b_dinner"), copy.categoryIds); assertTrue(photos.exists(copy.photo))
        assertNotEquals(incoming[0].ingredients[0].id, copy.ingredients[0].id)
        // replace keeps my favorite, my rating and my id
        r = ShareImporter.apply(repo, photos, parsed, mapOf("mine" to Choice.REPLACE))
        val mine = repo.getRecipe("mine")!!; assertEquals("theirs", mine.notes); assertEquals(2, mine.rating); assertTrue(mine.favorite); assertEquals(1, r.replaced)
        r.undo(); assertEquals("mine", repo.getRecipe("mine")!!.notes)
        db.close()
    }
}
