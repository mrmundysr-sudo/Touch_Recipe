package com.mundymorning.touchrecipe.print

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Sets recipes and books on paper. The pages are drawn to build/screens/print_*.png; TOUCH_LOOK_PHOTOS puts real food in them. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w384dp-h832dp-xxhdpi")
class TypesetterTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val folder = System.getenv("TOUCH_LOOK_PHOTOS")?.let(::File)
    private val out = File("build/screens").apply { mkdirs() }
    private val room by lazy { File(ctx.cacheDir, "pics").apply { mkdirs() } }

    /** A photo by its name: a real one when there is a folder of them, otherwise a coloured stand-in. */
    private fun pic(name: String): String {
        val f = File(room, "$name.jpg")
        if (!f.exists()) folder?.let { File(it, "$name.jpg") }?.takeIf { it.isFile }?.copyTo(f) ?: f.outputStream().use { o ->
            Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.HSVToColor(floatArrayOf((name.hashCode() and 0xFF) * 1.4f, 0.4f, 0.75f))) }.compress(Bitmap.CompressFormat.JPEG, 85, o)
        }
        return f.name
    }
    private fun ing(vararg s: String) = s.map { Ingredient(text = it.removePrefix("#"), header = it.startsWith("#")) }
    private fun dir(vararg s: String) = s.map { Direction(text = it.removePrefix("#"), header = it.startsWith("#")) }

    private val roast by lazy {
        Recipe(id = "roast", title = "Sunday Pot Roast", photo = pic("roast"), description = "Fall-apart beef, tender vegetables and a rich gravy. The kind of meal that turns an ordinary Sunday into something special.", prepMinutes = 20, cookMinutes = 210, servings = 6,
            ingredients = ing("3-4 lb chuck roast", "2 tbsp olive oil", "1 large onion, cut into chunks", "4 carrots, peeled and cut into large pieces", "3 celery stalks, cut into large pieces", "4 garlic cloves, minced", "2 tbsp tomato paste", "2 cups beef broth", "1 tbsp Worcestershire sauce", "2 sprigs fresh thyme", "Salt and black pepper, to taste", "#For the gravy", "3 tbsp all-purpose flour", "1/2 cup cold water"),
            directions = dir("Pat the roast dry and season with salt. Heat the olive oil in a large Dutch oven and sear the roast on all sides until deeply browned, 4 to 5 minutes per side.", "Add the onion, carrots and celery and cook for 7 minutes. Add the garlic and stir for 30 seconds.", "Stir in the tomato paste, broth, Worcestershire sauce and thyme. Cover and cook in a 300°F oven for 3 hours.", "#The gravy", "Rest the meat for 10 minutes. Whisk the flour and cold water into the juices and simmer until glossy."),
            notes = "Don’t lift the lid. If it looks dry after two hours, add half a cup of broth.",
            family = FamilyStory(from = "Grandma Rose", since = "1962", place = "Dayton, Ohio", occasion = "Sunday dinner", story = "Rose made this every Sunday after church. The whole street could smell it, and somehow there was always an extra plate for whoever happened to stop by.\n\nShe never wrote down the salt. “You’ll know,” she said, and after a few years of Sundays we did.",
                photos = listOf(FamilyPhoto(pic("kitchen1962"), "Rose’s kitchen, 1962"), FamilyPhoto(pic("table"), "Easter at our house")),
                memories = listOf(Memory(date = "2026-11-26", text = "Made it for Thanksgiving. Dad went quiet for a minute, then asked for seconds.", by = "Anna"), Memory(date = "2024-05-12", text = "First Mother’s Day without her. We used her pot.", by = "Ben"))))
    }
    private val soup by lazy { Recipe(id = "soup", title = "Tomato Basil Soup", photo = pic("soup"), prepMinutes = 10, cookMinutes = 25, servings = 4, ingredients = ing("2 lb Roma tomatoes", "1/2 cup fresh basil", "2 cups vegetable broth", "1 clove garlic"), directions = dir("Roast the tomatoes for 20 minutes at 400°F.", "Blend with the basil and the warm broth."), sourceUrl = "https://www.example.com/recipes/tomato-basil-soup") }
    private val pasta by lazy { Recipe(id = "pasta", title = "Creamy Garlic Chicken Pasta", photo = pic("pasta"), description = "Tender chicken, al dente pasta and a rich, creamy garlic sauce with Parmesan.", prepMinutes = 10, cookMinutes = 20, servings = 4, ingredients = ing("2 boneless, skinless chicken breasts", "12 oz penne pasta", "3 tbsp olive oil", "4 cloves garlic, minced", "1 cup heavy cream", "1/2 cup chicken broth", "1 cup freshly grated Parmesan cheese"), directions = dir("Cook the penne in salted water until just tender.", "Season the chicken and cook it in the oil until golden, 6 minutes a side. Rest and slice.", "Soften the garlic, add broth and cream and simmer for 3 minutes. Stir in the cheese.", "Toss with the pasta and the chicken.")) }
    private val cookies by lazy { Recipe(id = "cookies", title = "Molasses Cookies", ingredients = ing("3/4 cup butter", "1 cup sugar", "1/4 cup molasses", "1 egg", "2 cups flour", "2 tsp baking soda"), directions = dir("Cream the butter and sugar. Beat in the molasses and egg.", "Stir in the dry things. Chill for an hour.", "Bake at 375°F for 8 to 10 minutes."), family = FamilyStory(from = "Aunt June", since = "around 1978")) }
    private val feast by lazy { Recipe(id = "feast", title = "Grandmother’s Christmas Eve Fish Stew with Saffron and Fennel", servings = 12, description = "A long evening’s work. ".repeat(24).trim(), ingredients = ing(*(listOf("#For the broth") + (1..14).map { "$it cups of something that takes a while to describe, chopped" } + "#For the fish" + (1..16).map { "$it lb of the freshest fish the market has" }).toTypedArray()), directions = dir(*(1..18).map { "Step number $it is told slowly, because it matters. Stir with a wooden spoon, taste, wait and taste again until the broth is the color of an old violin. ".repeat(2).trim() }.toTypedArray()), notes = "Keeps for three days.") }

    private fun setter(sheet: Sheet, measures: MeasureSystem = MeasureSystem.AS_WRITTEN) = Typesetter(ctx, { File(room, it) }, sheet, measures, "Rose")
    private fun Leaf.save(name: String) = picture((sheet.width * 1.5f).toInt(), 0xFFFFFFFF.toInt()).let { b -> File(out, "print_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun aRecipeOnPaper() {
        val letter = setter(Sheet.LETTER).recipe(roast, cards = listOf(File(room, pic("card"))))
        letter.forEachIndexed { i, l -> l.save("roast_${i + 1}") }
        assertTrue("the roast takes ${letter.size} pages", letter.size in 2..4)
        setter(Sheet.A4, MeasureSystem.METRIC).recipe(pasta, servings = 8).also { assertEquals(1, it.size) }.first().save("pasta_a4")
        setter(Sheet.LETTER).recipe(cookies).also { assertEquals(1, it.size) }.first().save("cookies")
        setter(Sheet.CARD).recipe(soup).also { assertEquals(1, it.size) }.first().save("soup_card")
        setter(Sheet.CARD).recipe(roast).forEachIndexed { i, l -> l.save("roast_card_${i + 1}") }
        setter(Sheet.LETTER).recipe(feast).forEachIndexed { i, l -> l.save("feast_${i + 1}") }
        setter(Sheet.LETTER).recipe(Recipe(title = "", ingredients = emptyList(), directions = emptyList())).also { assertEquals("an empty recipe is still one page", 1, it.size) }
    }

    private fun day(i: Int, meals: List<Pair<String, List<String>>>, note: String = "") = Typesetter.Day(listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")[i], "Dec ${21 + i}", meals, note)

    /** The week hangs on the refrigerator door: everything that was planned stands on it, also when one day is a feast. */
    @Test fun aWeekOnPaper() {
        val feast = listOf("Shrimp cocktail", "Grandma’s Christmas Eve Fish Stew with Saffron and Fennel", "Roast goose", "Red cabbage", "Potato dumplings", "Green beans with almonds", "Cranberry relish", "Dinner rolls", "Stollen", "Gingerbread house", "Eggnog")
        fun usual(i: Int) = day(i, listOf("Breakfast" to listOf("Buttermilk Pancakes").takeIf { i > 4 }.orEmpty(), "Dinner" to listOf(listOf("Sunday Pot Roast", "Beef Tacos", "Tomato Basil Soup", "Creamy Garlic Chicken Pasta", "Leftovers", "Pizza with the neighbors", "One-Pot Lasagna (leftovers)")[i])).filter { it.second.isNotEmpty() }, if (i == 4) "Soccer until six" else "")
        fun check(name: String, days: List<Typesetter.Day>, sheet: Sheet = Sheet.LETTER): Int {
            val leaves = setter(sheet).week("Dec 21 – 27", days); leaves.forEachIndexed { i, l -> l.save("week_${name}_${i + 1}") }; val told = leaves.joinToString(" ") { it.told.joinToString(" ") }.replace(Regex("\\s+"), " ")
            for (d in days) { for (dish in d.meals.flatMap { it.second }) assertTrue("$name: $dish", told.contains(dish)); assertTrue(d.note, told.contains(d.note)) }
            return leaves.size
        }
        assertEquals(1, check("usual", (0..6).map(::usual))); assertEquals(1, check("usual_a4", (0..6).map(::usual), Sheet.A4)); assertEquals(1, check("empty", (0..6).map { day(it, emptyList()) }))
        assertEquals("a feast takes its room from the quiet days", 1, check("feast", (0..6).map { if (it == 4) day(4, listOf("Lunch" to listOf("Soup and bread"), "Dinner" to feast), "Uncle Tony brings the goose") else usual(it) }))
        assertTrue(check("feasts", (0..6).map { day(it, listOf("Breakfast" to feast.take(3), "Lunch" to feast.drop(3).take(5), "Dinner" to feast)) }) > 1); check("endless", listOf(day(0, listOf("Dinner" to (1..90).map { "Dish number $it of a very long day" })))).also { assertTrue("$it pages", it > 1) }
    }

    @Test fun groceriesOnPaper() {
        fun check(name: String, aisles: List<Pair<String, List<Pair<String, String>>>>, sheet: Sheet = Sheet.LETTER): Int {
            val leaves = setter(sheet).groceries("Thursday, December 24, 2026", aisles); leaves.forEachIndexed { i, l -> l.save("groceries_${name}_${i + 1}") }; val told = leaves.flatMap { it.told }
            for ((aisle, things) in aisles) { assertTrue(aisle, aisle in told); for ((what, amount) in things) assertTrue("$name: $what $amount", "$what|$amount" in told) }
            return leaves.size
        }
        val short = listOf("Produce" to listOf("Basil" to "½ cup", "Carrots" to "1 lb", "Garlic" to "8 cloves", "Lemons" to "2"), "Dairy & Eggs" to listOf("Butter" to "1 cup + 2 tbsp", "Eggs" to "6"), "Household" to listOf("Paper towels" to ""))
        val long = listOf("Produce", "Meat & Seafood", "Dairy & Eggs", "Pantry", "Baking", "Spices & Seasonings", "Frozen", "Household").mapIndexed { a, t -> t to (1..12).map { i -> (if (i % 5 == 0) "Extra-virgin olive oil from the good shop" else "Thing number ${a * 12 + i}") + " $i" to listOf("2 lb", "1 cup + 2 tbsp + 1 tsp", "", "3 cans", "½ cup")[i % 5] } }
        assertEquals(1, check("short", short)); check("short_card", short, Sheet.CARD); check("long", long); check("long_card", long, Sheet.CARD)
    }

    @Test fun aBookOnPaper() {
        val book = Cookbook(title = "Rose’s Kitchen", subtitle = "Three generations around one table", dedication = "For everyone who ever stood in this kitchen and asked, “Is it ready yet?”\n\nIt is now.", cover = pic("table"),
            chapters = listOf(CookbookChapter(title = "Sunday dinners", recipeIds = listOf("roast", "pasta", "gone")), CookbookChapter(title = "Soups", intro = "Every winter began with one of these on the back of the stove.", recipeIds = listOf("soup")), CookbookChapter(title = "Baking", recipeIds = listOf("cookies"))))
        val pages = setter(Sheet.LETTER).book(book, listOf(roast, soup, pasta, cookies).associateBy { it.id }) { if (it == "roast") listOf(File(room, pic("card"))) else emptyList() }
        pages.forEachIndexed { i, l -> l.save("book_%02d".format(i + 1)) }
        assertEquals(listOf("Cover", "Dedication", "Contents", "Sunday dinners"), pages.take(4).map { it.name })
        assertTrue(pages.any { it.name == "People" }); assertEquals("Room for your own", pages.last().name)
        assertTrue("a small book needs no index", pages.none { it.name == "Index" })
        // the letters are written by Android itself (see PrintingTest on a device); here the photographs go into a file with empty pages
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx); val empty = File(room, "empty.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { d -> pages.forEach { d.addPage(com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(it.sheet.width, it.sheet.height))) }; d.save(empty) }
        val file = runBlocking { Printing.photographs(ctx, empty, pages, "Rose’s Kitchen", File(out, "print_book.pdf")) }
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { pdf ->
            assertEquals(pages.size, pdf.numberOfPages); assertEquals("Rose’s Kitchen", pdf.documentInformation.title)
            val photos = pdf.pages.sumOf { p -> (p.resources?.xObjectNames ?: emptyList()).count { n -> (p.resources.getXObject(n) as? com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject)?.suffix == "jpg" } }
            assertEquals(pages.sumOf { it.shots.size }, photos)
        }
        println("PDF ${file.length() / 1024} KB for ${pages.size} pages")
    }

    @Test fun amountsAreSetTheWayBooksDo() {
        assertEquals("1½ cups", Print.amounts("1 1/2 cups")); assertEquals("3–4 lb", Print.amounts("3-4 lb")); assertEquals("½-inch pieces", Print.amounts("1/2-inch pieces"))
        assertEquals("1½–2 cups", Print.amounts("1 1/2 - 2 cups")); assertEquals("9/16 inch", Print.amounts("9/16 inch")); assertEquals("5/16", Print.amounts("5/16")); assertEquals("all-purpose", Print.amounts("all-purpose"))
        assertEquals("Lebkuchen Oma’s.pdf", Printing.fileName("Lebkuchen: Oma’s?")); assertEquals("Recipe.pdf", Printing.fileName("***"))
    }
}
