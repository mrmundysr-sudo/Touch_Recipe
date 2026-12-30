package com.mundymorning.touchrecipe

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.ReminderKind
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.core.timer.CookTimer
import com.mundymorning.touchrecipe.core.timer.NamedTimer
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.shop.Parse
import com.mundymorning.touchrecipe.shop.RecipeShopping
import com.mundymorning.touchrecipe.shop.shoppingList
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A lived-in kitchen in version 1.5.1, written with that version's own code. tools/device/upgrade.sh builds it into a copy of 1.5.1,
 * runs it once, installs the new version over it and lets UpgradeCheckTest compare every item with the list written here.
 */
@RunWith(AndroidJUnit4::class)
class Seed151 {
    private val app = ApplicationProvider.getApplicationContext<TouchRecipeApplication>()
    private val c = app.container
    private var n = 0

    /** Pictures are cut from the app's own artwork, which both versions carry. */
    private fun picture(name: String): ByteArray {
        val (file, box) = when (name) {
            "pot" -> "hub" to Rect(0, 655, 235, 850); "bag" -> "hub" to Rect(285, 490, 600, 752); "herbs" -> "hub" to Rect(60, 430, 260, 600)
            "pasta" -> "hub" to Rect(330, 1420, 500, 1590); "oil" -> "splash" to Rect(0, 640, 841, 1000); else -> "review" to Rect(620, 0, 841, 240)
        }
        val page = app.assets.open("art/$file/clean.webp").use { BitmapFactory.decodeStream(it) }
        val out = Bitmap.createBitmap(1200, 1200 * box.height() / box.width(), Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawBitmap(page, box, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG)); drawPoint((n++ % 1200).toFloat(), 1f, Paint().apply { color = Color.RED }) }
        return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }
    private fun card(vararg lines: String): ByteArray {
        val b = Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.rgb(250, 243, 226)); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(60, 45, 30); textSize = 58f }
        lines.forEachIndexed { i, s -> c.drawText(s, 90f, 130f + i * 88f, p) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }
    private fun ing(vararg s: String) = s.map { Ingredient(text = it.removePrefix("#"), header = it.startsWith("#")) }
    private fun dir(vararg s: Pair<String, Int?>) = s.map { Direction(text = it.first, timerSeconds = it.second) }

    @Test fun fillTheKitchen() = runBlocking {
        c.repo.ensureSeeded(); c.prefs.welcomeSeen = true
        val holiday = c.repo.addCustomCategoryReturningId("Christmas Eve").second!!
        val roast = c.repo.saveRecipe(Recipe(id = "roast", title = "Sunday Pot Roast", description = "Fall-apart beef, tender vegetables and a rich gravy.", notes = "From Grandma Rose. Don’t lift the lid.", photo = c.photos.saveBytes(picture("pot")), prepMinutes = 20, cookMinutes = 180, servings = 6, rating = 5, favorite = true, categoryIds = listOf("b_dinner", holiday),
            ingredients = ing("3-4 lb chuck roast", "2 tbsp olive oil", "1 large onion, cut into chunks", "4 carrots, peeled", "2 cups beef broth", "#For the gravy", "2 tbsp all-purpose flour"),
            directions = dir("Pat the roast dry and season with salt. Sear it on all sides, 4 to 5 minutes per side." to 300, "Add the onion and carrots and cook for 7 minutes." to 420, "Pour in the broth, cover and cook at 300°F for 3 hours." to 10800, "Rest the meat for 10 minutes, then stir the flour into the juices." to 600)))
        val pasta = c.repo.saveRecipe(Recipe(id = "pasta", title = "Spaghetti with Cherry Tomatoes", photo = c.photos.saveBytes(picture("pasta")), sourceUrl = "https://example.com/spaghetti", sourceName = "example.com", prepMinutes = 10, cookMinutes = 20, servings = 4, rating = 4, favorite = true, categoryIds = listOf("b_dinner"),
            ingredients = ing("12 oz spaghetti", "3 tbsp olive oil", "4 cloves garlic, minced", "2 cups cherry tomatoes", "1/2 cup grated Parmesan", "1 handful fresh basil"), directions = dir("Boil the spaghetti for 9 minutes." to 540, "Warm the oil with the garlic, then add the tomatoes." to null, "Toss everything together." to null)))
        val pie = c.repo.saveRecipe(Recipe(id = "pie", title = "Grandma’s Apple Pie", photo = c.photos.saveBytes(picture("lemon")), notes = "“Until it looks right” is about 50 minutes in our oven.", servings = 8, prepMinutes = 40, cookMinutes = 50, rating = 5, categoryIds = listOf("b_desserts", holiday),
            ingredients = ing("6 apples, peeled and sliced", "3/4 cup sugar", "1 tsp cinnamon", "2 pie crusts", "1 tbsp butter"), directions = dir("Fill the crust with the apples, sugar and cinnamon." to null, "Bake for 50 minutes." to 3000)))
        val front = c.originals.saveBytes(card("Apple Pie", "6 apples", "3/4 c. sugar", "1 tsp cinnamon", "2 crusts", "Bake till it looks right"), "jpg")!!; val back = c.originals.saveBytes(card("(back)", "Mama used lard for the crust.", "Christmas 1958"), "jpg")!!
        c.originals.link("pie", OriginalSource(SourceKind.IMAGE, files = listOf(front, back), text = "Apple Pie\n6 apples\n3/4 c. sugar", capturedAt = 1_700_000_000_000L), listOf(HelpNote(id = "h1", target = "source", text = "Was it lard or butter?", page = 1, x = 0.4f, y = 0.3f)))
        c.repo.saveRecipe(Recipe(id = "soup", title = "Tomato Basil Soup", photo = c.photos.saveBytes(picture("oil")), prepMinutes = 10, cookMinutes = 25, servings = 4, rating = 3, categoryIds = listOf("b_dinner"), ingredients = ing("2 lb Roma tomatoes", "1/2 cup fresh basil", "2 cups stock"), directions = dir("Roast the tomatoes for 25 minutes." to 1500, "Blend with the basil and stock." to null)))
        c.repo.saveRecipe(Recipe(id = "bare", title = "Mom’s dressing", ingredients = ing("oil", "vinegar", "a little sugar"), directions = dir("Shake." to null)))   // no photo, no times, nothing else
        val more = listOf("Skillet Cornbread", "Lemon Bars", "Chicken Noodle Soup", "Beef Tacos", "One-Pot Lasagna", "Teriyaki Salmon Bowls", "Buttermilk Pancakes", "Banana Bread", "Shepherd’s Pie", "Greek Salad", "Black Bean Chili", "Peach Cobbler", "Garlic Bread", "Mushroom Risotto", "Roast Chicken", "Potato Salad", "Oatmeal Cookies", "Stuffed Peppers",
            "Clam Chowder", "Pumpkin Bread", "Meatloaf", "Fried Rice", "Baked Ziti", "Cinnamon Rolls", "Split Pea Soup", "Tuna Casserole", "Blueberry Muffins", "Pulled Pork", "Green Bean Casserole", "Chocolate Cake", "Deviled Eggs", "Ratatouille", "Cobb Salad", "Sweet Potato Mash", "Gingerbread", "Rice Pudding")
        val kinds = listOf("bag", "herbs", "oil", "pasta", "pot", "lemon")
        more.forEachIndexed { i, t -> c.repo.saveRecipe(Recipe(id = "m$i", title = t, photo = if (i % 5 == 4) null else c.photos.saveBytes(picture(kinds[i % kinds.size])), prepMinutes = 10 + i % 4 * 5, cookMinutes = 15 + i % 6 * 10, servings = 2 + i % 7, rating = i % 6, categoryIds = listOf(if (i % 3 == 0) "b_desserts" else "b_dinner"), ingredients = ing("1 cup flour", "2 eggs", "1 onion"), directions = dir("Mix." to null, "Bake for 20 minutes." to 1200))) }

        val monday = c.selectedWeek.value
        c.repo.addMeal(monday, roast, 6); c.repo.addMeal(monday.plusDays(1), pasta, 4); c.repo.addMeal(monday.plusDays(2), pie, 8); c.repo.addMeals(listOf(MealEntry(date = monday.plusDays(3).toString(), title = "Leftovers", slot = MealSlot.LUNCH.name)))
        c.repo.setNote(monday, "Nana comes at five"); c.repo.saveMenu("Our usual week", monday)
        val list = c.shoppingList(); list.add(Parse.quick("milk, eggs\n2 lb potatoes\npaper towels")); RecipeShopping.add(list, pasta, 8); list.strike(list.live().first { it.label.contains("egg", true) }.key, System.currentTimeMillis()); list.staple(setOf(list.live().first { it.label.contains("milk", true) }.key))
        c.repo.saveCookSession(Repository.CookSession("roast", 2, setOf(0, 1), CookTimer(10_800_000L, 7_200_000L, null), 2, false))
        c.drafts.save(RescueDraft(id = "d1", recipe = Recipe(id = "dr", title = "Aunt June’s Fudge", ingredients = ing("2 cups sugar", "?? cocoa")), source = OriginalSource(SourceKind.IMAGE, files = listOf(c.originals.saveBytes(card("Fudge", "2 c. sugar"), "jpg")!!)), helpNotes = listOf(HelpNote(id = "h2", target = "x", text = "How much cocoa?")), createdAt = 1L, updatedAt = System.currentTimeMillis()))
        c.prefs.setSundayStart(c.prefs.sundayStart.value); c.prefs.setPlanServings(5); c.prefs.setReminders(mapOf(ReminderKind.entries.first() to 17 * 60)); c.prefs.saveTimers(listOf(NamedTimer(id = "t1", name = "Biscuits", totalMs = 900_000L)))
        write(monday.toString())
    }

    private suspend fun write(week: String) {
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        val json = Json { encodeDefaults = true }; val recipes = c.repo.allRecipes(); val from = java.time.LocalDate.parse(week)
        val o = JSONObject().put("week", week)
            .put("recipes", JSONObject().apply { recipes.forEach { put(it.id, JSONObject(json.encodeToString(Recipe.serializer(), it))) } })
            .put("photos", JSONObject().apply { c.photos.all().forEach { put(it.name, sha(it)) } })
            .put("originals", JSONObject().apply { File(app.filesDir, "originals").listFiles()!!.filter { it.isFile }.forEach { put(it.name, sha(it)) } })
            .put("links", JSONObject().apply { c.originals.allLinked().forEach { l -> put(l.recipeId, JSONObject().put("files", JSONArray(l.source.files)).put("notes", JSONArray(l.helpNotes.map { it.text }))) } })
            .put("drafts", JSONObject().apply { c.drafts.all().forEach { put(it.id, it.recipe.title) } })
            .put("meals", JSONArray(c.repo.mealsFor(from, from.plusDays(6)).map { JSONObject().put("date", it.date).put("recipe", it.recipeId).put("title", it.title).put("slot", it.slot).put("servings", it.servings ?: -1) }))
            .put("notes", JSONObject().apply { c.repo.notes(from, from.plusDays(6)).first().forEach { put(it.date, it.text) } })
            .put("menus", JSONArray(c.repo.menus().first().map { it.name })).put("categories", JSONArray(c.repo.categories().first().filter { !it.builtIn }.map { it.name }))
            .put("groceries", JSONArray(c.shoppingList().state.lines.values.map { JSONObject().put("key", it.key).put("label", it.label).put("checked", it.checked).put("staple", it.staple).put("portions", it.portions.size) }))
            .put("cook", c.repo.activeCookSession()!!.let { JSONObject().put("recipe", it.recipeId).put("step", it.stepIndex).put("done", JSONArray(it.completed.sorted())).put("left", it.timer.remainingMs) })
            .put("timers", JSONArray(c.prefs.timers.value.map { it.name })).put("prefs", JSONObject(c.prefs.exportable()))
        File(app.filesDir, "upgrade").apply { mkdirs() }.resolve("expected.json").writeText(o.toString())
        android.util.Log.i("SEED", "written: ${recipes.size} recipes, ${c.photos.all().size} photos, ${c.shoppingList().live().size} groceries")
    }
}
