package com.mundymorning.touchrecipe

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.data.SafetyReason
import com.mundymorning.touchrecipe.shop.shoppingList
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a phone where version 1.5.1 was used, then updated to this one without losing its data (tools/device/upgrade.sh does that).
 * 1.5.1 wrote a list of everything it kept, with checksums; here every single thing on that list has to be found again.
 */
@RunWith(AndroidJUnit4::class)
class UpgradeCheckTest {
    private val app = ApplicationProvider.getApplicationContext<TouchRecipeApplication>()
    private val c = app.container
    private val file = File(app.filesDir, "upgrade/expected.json")
    private val was by lazy { JSONObject(file.readText()) }
    private val json = Json { ignoreUnknownKeys = true }

    @Before fun onlyAfterAnUpgrade() = assumeTrue("1.5.1 was not on this phone", file.isFile)

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    private fun JSONObject.each(f: (String, Any) -> Unit) = keys().forEach { f(it, get(it)) }
    private fun JSONArray.list(): List<Any> = (0 until length()).map(::get)

    @Test fun everyRecipeIsExactlyAsItWas() = runBlocking<Unit> {
        val now = c.repo.allRecipes().associateBy { it.id }; val then = was.getJSONObject("recipes"); assertEquals(then.length(), now.size)
        then.each { id, r -> val old = json.decodeFromString(Recipe.serializer(), r.toString()); assertEquals("recipe $id", old, now[id]) }
        android.util.Log.i("UPGRADE", "${now.size} recipes compared field by field")
    }

    @Test fun everyPictureIsTheSameByteForByte() {
        var n = 0
        was.getJSONObject("photos").each { name, sum -> assertEquals("photo $name", sum, sha(c.photos.file(name))); n++ }
        was.getJSONObject("originals").each { name, sum -> assertEquals("original $name", sum, sha(c.originals.file(name))); n++ }
        was.getJSONObject("links").each { id, l -> val o = c.originals.forRecipe(id)!!; l as JSONObject; assertEquals(l.getJSONArray("files").list(), o.source.files); assertEquals(l.getJSONArray("notes").list(), o.helpNotes.map { it.text }) }
        was.getJSONObject("drafts").each { id, title -> assertEquals(title, c.drafts.get(id)?.recipe?.title) }
        android.util.Log.i("UPGRADE", "$n pictures and pages compared by checksum")
    }

    @Test fun thePlanTheListTheStoveAndTheSettingsAreStillThere() = runBlocking<Unit> {
        val week = LocalDate.parse(was.getString("week")); val end = week.plusDays(6)
        assertEquals(was.getJSONArray("meals").list().map { it as JSONObject; listOf(it.getString("date"), it.getString("recipe"), it.getString("title"), it.getString("slot"), it.getInt("servings")) }, c.repo.mealsFor(week, end).map { listOf(it.date, it.recipeId, it.title, it.slot, it.servings ?: -1) })
        val notes = c.repo.notes(week, end).first().associate { it.date to it.text }; was.getJSONObject("notes").each { d, t -> assertEquals(t, notes[d]) }
        assertEquals(was.getJSONArray("menus").list(), c.repo.menus().first().map { it.name }); assertTrue(c.repo.categories().first().map { it.name }.containsAll(was.getJSONArray("categories").list().map { it as String }))
        val lines = c.shoppingList().state.lines; assertEquals(was.getJSONArray("groceries").length(), lines.size)
        was.getJSONArray("groceries").list().forEach { g -> g as JSONObject; val l = lines[g.getString("key")] ?: throw AssertionError("grocery ${g.getString("key")} is gone"); assertEquals(g.getString("label"), l.label); assertEquals(g.getBoolean("checked"), l.checked); assertEquals(g.getBoolean("staple"), l.staple); assertEquals(g.getInt("portions"), l.portions.size) }
        val cook = c.repo.activeCookSession()!!; was.getJSONObject("cook").let { assertEquals(it.getString("recipe"), cook.recipeId); assertEquals(it.getInt("step"), cook.stepIndex); assertEquals(it.getJSONArray("done").list(), cook.completed.sorted()); assertEquals(it.getLong("left"), cook.timer.remainingMs) }
        assertEquals(was.getJSONArray("timers").list(), c.prefs.timers.value.map { it.name }); val prefs = c.prefs.exportable(); was.getJSONObject("prefs").each { k, v -> assertEquals("setting $k", v, prefs[k]) }
        android.util.Log.i("UPGRADE", "plan, notes, menu, categories, ${lines.size} groceries, stove, timers and settings compared")
    }

    /** The first start after an update puts a copy of everything aside, before anything else is changed. */
    @Test fun aSafetyCopyWasMade() = runBlocking<Unit> {
        for (i in 1..60) { if (c.backup.safety.all().any { it.reason == SafetyReason.AFTER_UPDATE }) break; Thread.sleep(500) }
        val copy = c.backup.safety.all().firstOrNull { it.reason == SafetyReason.AFTER_UPDATE }; assertNotNull("no safety copy after the update", copy)
        android.util.Log.i("UPGRADE", "safety copy: $copy")
    }
}
