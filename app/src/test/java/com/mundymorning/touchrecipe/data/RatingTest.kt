package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.backup.BackupCodec
import com.mundymorning.touchrecipe.core.backup.BackupFile
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.search.RecipeSearch
import com.mundymorning.touchrecipe.core.search.Sort
import com.mundymorning.touchrecipe.ui.sampleRecipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RatingTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun ratingRules() {
        assertEquals(0, normalizeRating(null)); assertEquals(0, normalizeRating(-3)); assertEquals(5, normalizeRating(9)); assertEquals(3, normalizeRating(3))
        assertEquals(4, nextRating(0, 4)); assertEquals(0, nextRating(4, 4)); assertEquals(2, nextRating(4, 2))
        assertEquals("a recipe starts unrated", 0, Recipe().rating)
    }

    @Test fun topRatedSortPutsHighestFirstThenTitle() {
        val rs = listOf(sampleRecipe("a", "Apple").copy(rating = 2), sampleRecipe("b", "Beet").copy(rating = 5), sampleRecipe("c", "Corn"), sampleRecipe("d", "Date").copy(rating = 5))
        val out = RecipeSearch.filter(rs, emptyList(), "", null, false, Sort.TOP_RATED).map { it.id }
        assertEquals(listOf("b", "d", "a", "c"), out)
        assertEquals("Top rated", Sort.TOP_RATED.label)
    }

    @Test fun ratingIsStoredAndSurvivesASave() = runBlocking {
        val db = AppDatabase.inMemory(ctx); val repo = Repository(db)
        val saved = repo.saveRecipe(sampleRecipe("r1"))
        assertEquals(0, repo.getRecipe("r1")!!.rating)
        repo.setRating("r1", 4); assertEquals(4, repo.getRecipe("r1")!!.rating)
        repo.saveRecipe(repo.getRecipe("r1")!!.copy(title = "Renamed")); assertEquals(4, repo.getRecipe("r1")!!.rating)
        repo.setRating("r1", 99); assertEquals(5, repo.getRecipe("r1")!!.rating)
        repo.setRating("r1", 0); assertEquals(0, repo.getRecipe("r1")!!.rating)
        assertNotNull(saved); db.close()
    }

    @Test fun backupsCarryTheRatingAndOldBackupsStillLoad() {
        val file = BackupFile(exportedAt = 1L, recipes = listOf(sampleRecipe("r1").copy(rating = 3)))
        assertEquals(3, BackupCodec.decode(BackupCodec.encode(file)).recipes.single().rating)
        val old = BackupCodec.encode(BackupFile(exportedAt = 1L, recipes = listOf(sampleRecipe("r1")))).replace(Regex(",\\s*\"rating\":\\s*\\d+"), "")
        assertFalse("test must really remove the field", old.contains("\"rating\""))
        assertEquals(0, BackupCodec.decode(old).recipes.single().rating)
        // a rating written by the iOS app (same field name) and an out-of-range one are both read safely
        val ios = BackupCodec.encode(file).replace("\"rating\": 3", "\"rating\": 9")
        assertEquals(9, BackupCodec.decode(ios).recipes.single().rating)   // stored as written; clamped when saved
    }
}
