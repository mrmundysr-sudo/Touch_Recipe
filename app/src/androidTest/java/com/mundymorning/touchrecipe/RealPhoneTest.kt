package com.mundymorning.touchrecipe

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.print.*
import com.mundymorning.touchrecipe.ui.components.sendWindow
import com.mundymorning.touchrecipe.ui.screens.hasRecipeScript
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What only a real Android system can answer: the PDF its printing engine writes, the text recognition inside the app, a page in a
 * real browser window, notifications and alarms. Everything here cleans up after itself and leaves the recipes on the phone alone.
 */
@RunWith(AndroidJUnit4::class)
class RealPhoneTest {
    /** A new phone has not allowed notifications yet, and without them there is nothing to see of a timer. */
    @Before fun allowNotifications() { if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS) }
    private val app = ApplicationProvider.getApplicationContext<TouchRecipeApplication>()
    private val c = app.container
    private val room = File(app.cacheDir, "realphone").apply { mkdirs() }
    private val out = File(app.filesDir, "seen").apply { mkdirs() }
    private fun note(s: String) { Log.i("REAL", s) }
    private fun Bitmap.keep(name: String) = File(out, "$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun picture(name: String, colour: Int): String {
        File(room, "$name.jpg").outputStream().use { o ->
            val b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888); val k = Canvas(b); k.drawColor(colour)
            val p = Paint(Paint.ANTI_ALIAS_FLAG); for (i in 0 until 60) { p.color = Color.HSVToColor(floatArrayOf(i * 6f, 0.5f, 0.9f)); k.drawCircle((i * 271 % 1600).toFloat(), (i * 163 % 1200).toFloat(), 40f + i % 7 * 12, p) }
            b.compress(Bitmap.CompressFormat.JPEG, 90, o)
        }
        return "$name.jpg"
    }
    private fun ing(vararg s: String) = s.map { Ingredient(text = it) }
    private fun dir(vararg s: String) = s.map { Direction(text = it) }
    private val roast by lazy {
        Recipe(id = "roast", title = "Sunday Pot Roast", photo = picture("dish", Color.rgb(140, 70, 40)), description = "Fall-apart beef, tender vegetables and a rich gravy.", prepMinutes = 20, cookMinutes = 210, servings = 6,
            ingredients = ing("3-4 lb chuck roast", "2 tbsp olive oil", "1 1/2 cups beef broth", "4 carrots, peeled", "3/4 tsp salt"),
            directions = dir("Season the roast and sear it on all sides, 5 minutes per side.", "Add the vegetables and the broth.", "Cover and cook for 3 hours at 300°F."), notes = "Don’t lift the lid.",
            family = FamilyStory(from = "Grandma Rose", since = "1962", place = "Dayton, Ohio", story = "Rose made this every Sunday after church.", photos = listOf(FamilyPhoto(picture("kitchen", Color.rgb(120, 120, 90)), "Rose’s kitchen, 1962"))))
    }
    private val soup by lazy { Recipe(id = "soup", title = "Crème de Tomates", servings = 4, ingredients = ing("2 lb tomatoes", "1 cup cream"), directions = dir("Simmer 25 minutes and blend.")) }
    private fun setter(s: Sheet) = Typesetter(app, { File(room, it) }, s, MeasureSystem.AS_WRITTEN, "Rose")

    private fun look(pdf: File, name: String, pages: IntRange = 0..99): List<Bitmap> = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r -> (0 until r.pageCount).filter { it in pages }.map { i -> r.openPage(i).use { p -> Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT); b.keep("${name}_${i + 1}") } } } }
    }

    @Test fun printedPagesAreARealPdfWithRealLetters() = runBlocking<Unit> {
        val leaves = setter(Sheet.LETTER).recipe(roast); val began = System.currentTimeMillis()
        val pdf = Printing.write(app, leaves, "Sunday Pot Roast", File(room, "roast.pdf")); val took = System.currentTimeMillis() - began
        val seen = look(pdf, "pdf_roast"); assertEquals(leaves.size, seen.size); assertEquals(612 * 2, seen[0].width); assertEquals(792 * 2, seen[0].height)
        // the photograph really lies in its frame, and the page next to it is white
        val s = leaves[0].shots.first(); val inside = seen[0].getPixel(((s.x + s.w / 2) * 2).toInt(), ((s.y + s.h / 2) * 2).toInt()); assertNotEquals(Color.WHITE, inside); assertEquals(Color.WHITE, seen[0].getPixel(6, 6))
        PDDocument.load(pdf).use { d ->
            val words = PDFTextStripper().getText(d); val fonts = d.pages.flatMap { p -> p.resources.fontNames.map { p.resources.getFont(it) } }.map { "${it.name} (${it.subType})" }.distinct()
            note("roast.pdf: ${pdf.length() / 1024} KB, ${leaves.size} pages, $took ms; fonts: $fonts"); note("words in the file: ${words.replace('\n', ' ').take(400)}")
            val text = words.replace(Regex("\\s+"), " ")
            for (w in listOf("From Grandma Rose, since 1962", "1 Season the roast and sear it", "Don’t lift the lid.", "every Sunday after church", "Rose’s kitchen, 1962", "1½ cups beef broth", "From the kitchen of Rose", "PREP", "COOK", "SERVES")) assertTrue("“$w” can be searched and copied", text.contains(w))
            assertTrue("every letter comes from a real font: $fonts", fonts.none { "Type3" in it } && fonts.size <= 7); assertEquals("Sunday Pot Roast", d.documentInformation.title)
            // the gaps between words are as even as the font makes them, whatever the system does with whole pixels
            val gaps = ArrayList<Float>(); object : PDFTextStripper() {
                override fun processTextPosition(p: com.tom_roush.pdfbox.text.TextPosition) { if (p.unicode == " " && p.font.name.contains("SerifRegular")) gaps += p.widthDirAdj / p.yScale; super.processTextPosition(p) }
            }.getText(d)
            note("gaps between the words of the steps: ${gaps.minOrNull()} to ${gaps.maxOrNull()} of the letter size (${gaps.size})")
            assertTrue("gaps were measured", gaps.size > 10); assertTrue("the gaps are even", gaps.max() - gaps.min() < 0.02f)
        }
    }

    @Test fun aWholeCookbookAndASmallCardAreWritten() = runBlocking<Unit> {
        val book = Cookbook(title = "Rose’s Kitchen", subtitle = "Three generations", dedication = "For everyone who asked, “Is it ready yet?”", cover = picture("cover", Color.rgb(90, 110, 80)), chapters = listOf(CookbookChapter(title = "Sundays", recipeIds = listOf("roast")), CookbookChapter(title = "Soups", recipeIds = listOf("soup"))))
        val pages = setter(Sheet.LETTER).book(book, mapOf("roast" to roast, "soup" to soup)) { emptyList() }; val began = System.currentTimeMillis()
        val pdf = Printing.write(app, pages, "Rose’s Kitchen", File(room, "book.pdf")); note("book.pdf: ${pdf.length() / 1024} KB, ${pages.size} pages, ${System.currentTimeMillis() - began} ms")
        assertEquals(pages.size, look(pdf, "pdf_book").size)
        val card = setter(Sheet.CARD).recipe(soup); look(Printing.write(app, card, "Soup", File(room, "card.pdf")), "pdf_card").first().let { assertEquals(432 * 2, it.width); assertEquals(288 * 2, it.height) }
    }

    /** A card written on a computer and one in a handwriting typeface, both as a photograph would show them. */
    private fun card(name: String, face: Typeface, size: Float): Uri {
        val b = Bitmap.createBitmap(1500, 1100, Bitmap.Config.ARGB_8888); val k = Canvas(b); k.drawColor(Color.rgb(250, 246, 235)); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 30, 40); typeface = face; textSize = size * 1.4f }
        k.drawText("Molasses Cookies", 90f, 130f, p); p.textSize = size
        listOf("3/4 cup butter", "1 cup sugar", "1/4 cup molasses", "2 cups flour", "2 tsp baking soda", "Cream the butter and sugar.", "Stir in the flour and baking soda.", "Bake at 375 degrees for 10 minutes.").forEachIndexed { i, t -> k.drawText(t, 90f, 260f + i * size * 1.75f, p) }
        val f = File(room, "$name.jpg"); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }; b.keep("ocr_$name"); return Uri.fromFile(f)
    }

    @Test fun aPhotographedCardIsReadOnThePhone() = runBlocking<Unit> {
        val began = System.currentTimeMillis(); val d = c.importer.import(ImportInput.Image(card("typed", Typeface.SERIF, 52f)))
        note("typed card in ${System.currentTimeMillis() - began} ms: ${d.recipe.title} | ${d.recipe.ingredients.map { it.text }} | ${d.recipe.directions.map { it.text }}")
        assertEquals("Molasses Cookies", d.recipe.title); assertTrue(d.recipe.ingredients.any { it.text.contains("molasses") }); assertTrue(d.recipe.directions.any { it.text.contains("Bake at 375") }); assertEquals(SourceKind.IMAGE, d.source?.kind)
        val hand = c.importer.import(ImportInput.Image(card("hand", app.resources.getFont(R.font.caveat_semibold), 78f)))
        note("handwriting typeface: ${hand.recipe.title} | ${hand.recipe.ingredients.map { it.text }} | ${hand.recipe.directions.map { it.text }}")
        (d.source!!.files + hand.source!!.files).forEach { c.originals.file(it).delete() }
    }

    @Test fun pdfRecipesAreReadWithAndWithoutLettersInThem() = runBlocking<Unit> {
        val typed = Printing.write(app, setter(Sheet.LETTER).recipe(roast), "Sunday Pot Roast", File(room, "typed.pdf"))
        val a = c.importer.import(ImportInput.Pdf(Uri.fromFile(typed))); note("our own PDF comes back as: ${a.recipe.title} | ${a.recipe.ingredients.map { it.text }} | ${a.recipe.directions.map { it.text }}")
        // what Touch Recipe prints, Touch Recipe can read back: a printed page sent as a PDF is never a dead end
        assertEquals("Sunday Pot Roast", a.recipe.title); assertEquals(listOf("3–4 lb chuck roast", "2 tbsp olive oil", "1½ cups beef broth", "4 carrots, peeled", "¾ tsp salt"), a.recipe.ingredients.map { it.text })
        assertEquals(roast.directions.map { it.text }, a.recipe.directions.map { it.text }); assertEquals(listOf(6, 20, 210), listOf(a.recipe.servings, a.recipe.prepMinutes, a.recipe.cookMinutes))
        assertTrue(a.recipe.notes.contains("Don’t lift the lid.") && a.recipe.notes.contains("every Sunday after church")); assertNotNull("the dish photo is offered as the cover", a.suggestedPhoto)
        val scan = File(room, "scan.pdf"); val b = android.graphics.BitmapFactory.decodeFile(File(room, "typed.jpg").also { if (!it.exists()) card("typed", Typeface.SERIF, 52f) }.path)
        PdfDocument().let { d -> val p = d.startPage(PdfDocument.PageInfo.Builder(750, 550, 1).create()); p.canvas.drawBitmap(b, null, android.graphics.Rect(0, 0, 750, 550), null); d.finishPage(p); scan.outputStream().use(d::writeTo); d.close() }
        val s = c.importer.import(ImportInput.Pdf(Uri.fromFile(scan))); note("scanned PDF: ${s.recipe.title} | ${s.recipe.ingredients.map { it.text }}"); assertTrue(s.recipe.ingredients.any { it.text.contains("molasses") })
        (a.source!!.files + s.source!!.files).forEach { c.originals.file(it).delete() }
    }

    /** The web view stands on no page here, so somebody has to hold it until it has answered: otherwise Android may clear it away while it loads, and no answer ever comes. */
    private var held: WebView? = null

    private fun ask(html: String, script: String): String {
        val got = CountDownLatch(1); var said = ""
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            held = WebView(app).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() { override fun onPageFinished(v: WebView, u: String?) { v.evaluateJavascript(script) { said = it.orEmpty(); got.countDown(); v.destroy() } } }
                loadDataWithBaseURL("https://recipes.example/", html, "text/html", "utf-8", null)
            }
        }
        val answered = got.await(40, TimeUnit.SECONDS); held = null; assertTrue("the page answered", answered); return said
    }

    @Test fun theBrowserKnowsAPageWithARecipe() {
        fun ld(s: String) = "<html><head><script type=\"application/ld+json\">$s</script></head><body>Hi</body></html>"
        val both = """"name":"Soup","recipeIngredient":["1 onion"],"recipeInstructions":[{"@type":"HowToStep","text":"Chop."}]"""
        val yes = listOf(ld("""{"@context":"https://schema.org","@type":"Recipe",$both}"""), ld("""{"@graph":[{"@type":"WebPage"},{"@type" : ["Thing", "Recipe"],$both}]}"""), ld("[\n{\"@type\":\n\"https://schema.org/Recipe\",\"ingredients\": [ \"1 onion\" ],\"recipeInstructions\":\"Chop.\"}]"),
            "<html><body><div itemscope itemtype=\"http://schema.org/Recipe\"><h1 itemprop=\"name\">Soup</h1><p itemprop=\"recipeIngredient\">1 onion</p><p itemprop=\"recipeInstructions\">Chop.</p></div></body></html>")
        // half a recipe is none: its words are picked on the page
        val no = listOf("<html><body>All about recipes</body></html>", ld("""{"@type":"Article","about":"Recipe"}"""), ld("""{"@type":"RecipeCollectionPage",$both}"""), ld("not even json"), ld("""{"@type":"Recipe","name":"Soup"}"""),
            ld("""{"@type":"Recipe","recipeIngredient":["1 onion"],"recipeInstructions":[]}"""), ld("""{"@type":"Recipe","recipeIngredient":[ ],"recipeInstructions":"Chop."}"""), "<html><body itemscope itemtype=\"http://schema.org/Recipe\"><h1 itemprop=\"name\">Soup</h1></body></html>")
        val ask = hasRecipeScript(app); yes.forEachIndexed { i, h -> assertEquals("page $i has one", "\"yes\"", ask(h, ask)) }; no.forEachIndexed { i, h -> assertNotEquals("page $i has none", "\"yes\"", ask(h, ask)) }
    }

    @Test fun aTimerCountsAndRingsByItself() {
        val nm = app.getSystemService(NotificationManager::class.java); val key = "real-test"
        fun shown() = nm.activeNotifications.filter { it.id == key.hashCode() }.map { it.notification.channelId }
        TimerAlarm.schedule(app, key, "Biscuits", System.currentTimeMillis() + 6_000, null)
        try {
            var tries = 0; while (shown() != listOf(COUNTING_CHANNEL) && tries++ < 40) Thread.sleep(100); assertEquals("counting", listOf(COUNTING_CHANNEL), shown())
            val began = System.currentTimeMillis(); while (shown() != listOf(BELL_CHANNEL) && System.currentTimeMillis() - began < 60_000) Thread.sleep(100)
            note("the bell came ${System.currentTimeMillis() - began} ms after the countdown was seen (6000 were set)"); assertEquals("ringing", listOf(BELL_CHANNEL), shown()); assertTrue(TimerAlarm.running(app).none { it.key == key })
        } finally { TimerAlarm.cancel(app, key) }
    }

    /** "Import to Touch Recipe" and "Add to Grocery List" are for what comes from elsewhere. What is sent from the app is not offered to the app itself. */
    @Test fun whatIsSentFromHereIsNotOfferedToTheAppItself() {
        fun left(type: String) = sendWindow(app, Intent(Intent.ACTION_SEND).setType(type), "Send").let { @Suppress("DEPRECATION") it.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS) }.orEmpty().map { (it as ComponentName).className.substringAfterLast('.') }.toSet()
        assertEquals(setOf("ShareImport", "ShareActivity"), left("text/plain"))
        for (type in listOf("application/pdf", RecipeShare.MIME)) assertEquals(type, setOf("ShareImport"), left(type))
    }

    @Test fun aRecipeTravelsThroughTheShareFileAndroidHandsOver() = runBlocking<Unit> {
        val id = "real-share"; c.repo.saveRecipe(roast.copy(id = id, title = "Travelling Roast", photo = c.photos.saveBytes(File(room, picture("dish", Color.RED)).readBytes()), family = roast.family!!.copy(photos = emptyList())))
        try {
            val f = c.sharing.build(listOf(id), story = true); val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", f.file)
            val a = c.sharing.open(uri); note("share file ${f.file.length() / 1024} KB, holds ${a.rows.map { it.recipe.title }}"); assertEquals("Travelling Roast", a.rows.single().recipe.title)
        } finally { c.repo.deleteRecipe(id); c.housekeeping.removeForGood(c.repo.deletedRecipes().first().filter { it.recipeId == id }.map { it.id }) }
    }
}
