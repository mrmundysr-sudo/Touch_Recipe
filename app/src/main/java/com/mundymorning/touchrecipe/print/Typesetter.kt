package com.mundymorning.touchrecipe.print

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import com.mundymorning.touchrecipe.core.speech.VoiceCommands
import com.mundymorning.touchrecipe.core.model.Cookbook
import com.mundymorning.touchrecipe.core.model.Memory
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.core.units.Measures
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.max
import kotlin.math.min

/**
 * Sets recipes and whole cookbooks on paper. Everything is laid out here on the phone and drawn as real letters, so it prints
 * sharply and nothing leaves the phone. [photo] finds a picture by its name; one that is missing simply leaves no gap.
 */
class Typesetter(context: Context, private val photo: (String) -> File, val sheet: Sheet, private val measures: MeasureSystem = MeasureSystem.AS_WRITTEN, private val kitchen: String = "") {
    private val faces = Faces(context); private val pictures = Pictures(context)
    private val x = sheet.side; private val wide = sheet.width - 2 * sheet.side; private val floor = sheet.height - sheet.foot

    private fun find(name: String?): File? = name?.let(photo)?.takeIf { it.isFile && pictures.size(it) != null }
    private fun leaf(p: Page) = Leaf(sheet, p.name, p.marks, p.shots, pictures, p.told)

    // ---- one recipe ------------------------------------------------------------------------------

    /** One recipe, with its story, its photographs and its original card. The letters are as large as they can be without taking another page: it will be read from across the counter. */
    fun recipe(r: Recipe, servings: Int? = null, cards: List<File> = emptyList()): List<Leaf> {
        val base = if (sheet.small) 0.8f else 1f; val plain = Setting(r, servings, base); val few = plain.pages(cards)
        val pages = listOf(1.3f, 1.2f, 1.1f).firstNotNullOfOrNull { s -> val larger = Setting(r, servings, base * s); larger.pages(cards).takeIf { it.size <= few.size && larger.core <= plain.core } } ?: few
        val from = if (kitchen.isBlank()) "" else "From the kitchen of ${kitchen.trim()}"; val low = sheet.height - (if (sheet.small) 14f else 27f)
        return pages.mapIndexed { i, p ->
            p.at(0f, low) { c ->
                if (from.isNotEmpty()) faces.hand(if (sheet.small) 12.5f else 15f).centred(c, from, sheet.width / 2, 0f)
                if (pages.size > 1) faces.sans(if (sheet.small) 7.5f else 8.5f, Print.SOFT).right(c, "${i + 1} of ${pages.size}", sheet.width - x, 0f)
            }
            leaf(p)
        }
    }

    /**
     * One recipe at one size of letters ([k]). In a book it stands under its [chapter]; [hero] is the height of the dish's photograph
     * across the page (0: beside the name), and what stays free at the end becomes lines to write on.
     */
    private inner class Setting(private val r: Recipe, private val servings: Int?, private val k: Float, private val chapter: String? = null, private val hero: Float = 0f) {
        private val title = r.title.ifBlank { "Untitled recipe" }; private val pages = ArrayList<Page>(); private val family = r.family
        /** Room left at the foot of the first page, and how high the name and the words with it are. */
        var room = 0f; private set
        var words = 0f; private set
        /** How many pages the recipe itself takes, without its story. */
        var core = 1; private set
        val beside get() = if (dish != null) wide * 0.41f * 0.78f else 0f
        val dish = find(r.photo).takeIf { !sheet.small }

        private fun more(): Pair<Page, Float> { val p = Page(sheet, title); pages += p; return p to running(p) }

        fun pages(cards: List<File>): List<Page> {
            var page = Page(sheet, title).also { pages += it }; var y = sheet.top; val across = dish != null && hero > 0
            fun next(at: Float): Float { if (pages.size == 1) room = floor - at; val (p, s) = more(); page = p; return s }

            // the head: its name, whom it came from, and the dish beside or above it
            val pw = if (dish != null && !across) wide * 0.41f else 0f; val herb = if (sheet.small) 26f else 46f
            val beside = if (across) wide else if (dish != null) wide - pw - 24 else wide - herb - 14
            if (across) { page.shots += Shot(dish!!, x, y, wide, hero); y += hero + 17 }
            else if (!chapter.isNullOrBlank()) { page.at(x, y) { c -> faces.caps(7.6f, Print.ACCENT).write(c, chapter.uppercase(), 0f, 8f) }; y += 17 }
            val head = ArrayDeque<Part>(); val from = listOfNotNull(family?.from?.trim()?.takeIf { it.isNotEmpty() }?.let { "From $it" }, family?.since?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.first().isDigit()) "since $it" else it }).joinToString(", ").replaceFirstChar { it.uppercase() }
            head += listOf(33f, 29f, 25f, 21f).map { it * (if (k > 1) 1f + (k - 1) * 0.4f else k) }.map { s -> Words(title, faces.display(s), beside, s * 1.13f, whole = true) }.let { all -> all.firstOrNull { it.lines <= (if (across) 2 else 3) } ?: all.last() }
            if (from.isNotEmpty()) head += Words(from, faces.hand(18 * k, Print.ACCENT), beside, 20 * k, 6 * k)
            val about = r.description.trim(); val brief = about.length <= 420
            if (about.isNotEmpty() && brief && !sheet.small) head += Words(about, faces.italic(10.8f * k, Print.PENCIL), beside, 15.2f * k, 8 * k)
            if (dish != null && !across) page.album(dish, x + wide - pw, sheet.top, pw, pw * 0.78f)
            if (dish == null) page.at(x + wide - herb, sheet.top - 4) { c -> pictures.piece(c, if (sheet.small) "sage_sprig" else "rosemary", herb) }
            val start = y; y = page.pour(head, x, y, floor, false); words = y - start
            if (!across && dish != null) y = max(y, sheet.top + pw * 0.78f)
            if (dish == null) y = max(y, sheet.top + (if (sheet.small) 20 else 52))
            y = facts(page, y + 13 * k)

            // two columns: what it takes, and what to do
            var both = r.ingredients.isNotEmpty() && r.directions.isNotEmpty() && wide > 330; val gap = 26f * min(k, 1.1f); val lw = if (both) wide * (if (sheet.small) 0.36f else 0.335f) else wide; val rw = if (both) wide - lw - gap else wide
            val left = ArrayDeque(needs(lw)); val right = ArrayDeque(steps(rw))
            // short notes stand under the ingredients, the way cookbooks have them; long ones get the width of the page later
            val beneath = both && r.notes.length <= 420; if (beneath) left += notes(lw)
            while (true) {
                val at = y; val first = pages.size == 1
                val a = page.pour(left, x, at, floor, !first); val b = if (both) page.pour(right, x + lw + gap, at, floor, !first) else page.pour(right, x, if (a > at && right.isNotEmpty()) a + 18 * k else a, floor, !first && a == at)
                y = max(a, b)
                if (both && b > at) { val to = y; page.at(x + lw + gap / 2, 0f) { c -> c.drawLine(0f, at + 3, 0f, to - 2, Print.line(0.5f, Print.HAIR)) } }
                if (left.isEmpty() && right.isEmpty()) break
                y = next(y)
                // when the ingredients are all told, the directions get the whole page
                if (both && left.isEmpty()) { both = false; val rest = right.map { it.across(wide) }; right.clear(); right += rest }
            }

            core = pages.size

            // everything that makes it the family's own, over the whole width
            fun place(parts: ArrayDeque<Part>, width: Float = wide) {
                y += 18 * k
                while (true) { y = page.pour(parts, x, y, floor, pages.size > 1 && y < sheet.top + 50 * k); if (parts.isEmpty()) return; y = next(y) }
            }
            val rest = ArrayDeque<Part>()
            if (about.isNotEmpty() && !brief && !sheet.small) about.split(Regex("\\n+")).filter { it.isNotBlank() }.forEach { rest += Words(it.trim(), faces.italic(10.8f * k, Print.PENCIL), wide, 15.2f * k, 6f) }
            if (!beneath) rest += notes(wide)
            if (rest.isNotEmpty()) place(rest)
            if (family != null && !sheet.small) {
                val album = family.photos.filter { find(it.file) != null }
                val telling = family.story.isNotBlank() || family.place.isNotBlank() || family.occasion.isNotBlank()
                if (telling) {
                    val aside = album.firstOrNull(); val aw = if (aside != null) 162f else 0f; val ah = aside?.let { pictures.fit(find(it.file)!!, aw - 10, 180f)?.second }?.plus(10) ?: 0f
                    val caption = aside?.caption?.trim().orEmpty().takeIf { it.isNotEmpty() }?.let { Words(it, faces.hand(14f), aw, 15.5f, align = Layout.Alignment.ALIGN_CENTER) }
                    val block = ah + (caption?.height ?: 0f) + 8
                    if (y + 40 + max(96f, block) > floor) y = next(y) else { y += 22; ornament(page, y); y += 16 }
                    val sw = if (aside != null) wide - aw - 24 else wide; val at = y; val tale = ArrayDeque<Part>()
                    tale += Words("The story behind it", faces.display(17f * k), sw, 21f * k, keep = true)
                    listOf(family.place, family.occasion).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("  ·  ").takeIf { it.isNotEmpty() }?.let { tale += Words(it, faces.sans(9f * k, Print.BRASS, heavy = true), sw, 12f * k, 4f, keep = family.story.isNotBlank()) }
                    family.story.trim().split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { i, t -> tale += Words(t, faces.serif(11.2f * k), sw, 16.4f * k, if (i == 0) 8f else 7f) }
                    if (aside != null) { page.album(find(aside.file)!!, x + wide - aw, at + 3, aw, ah); caption?.let { page.at(x + wide - aw, at + ah + 9, it) } }
                    y = page.pour(tale, x, y, floor, false)
                    if (tale.isEmpty()) y = max(y, at + block)
                    else while (tale.isNotEmpty()) { y = next(y); val on = tale.map { it.across(wide) }; tale.clear(); tale += on; y = page.pour(tale, x, y, floor, true) }
                }
                val said = family.memories.filter { it.text.isNotBlank() }.sortedBy { it.date }
                if (said.isNotEmpty()) {
                    val parts = ArrayDeque<Part>(); parts += Words("Remembered", faces.display(15f * k), wide, 19f * k, keep = true)
                    said.forEach { m ->
                        val by = signed(m); parts += Words("“${m.text.trim().trim('“', '”', '"')}”", faces.hand(16f * k), wide - 30, 18f * k, 7f, keep = by.isNotEmpty())
                        if (by.isNotEmpty()) parts += Words(by, faces.italic(9.4f * k), wide - 30, 13f * k, 1f, indent = 7f)
                    }
                    place(parts)
                }
                val others = if (telling) album.drop(1) else album
                val shots = others.map { it.file to it.caption } + family.memories.mapNotNull { m -> m.photo?.takeIf { p -> find(p) != null && others.none { it.file == p } }?.let { it to m.text } }
                shots.chunked(if (shots.size == 4) 2 else 3).forEach { row ->
                    val w = if (row.size == 1 && shots.size == 1) 200f else if (row.size == 2) 190f else (wide - 36) / 3; val h = w * 0.78f; val tall = h + 24
                    if (y + 18 + tall > floor) y = next(y) else y += 18
                    val at = y; val lead = (wide - (row.size * w + (row.size - 1) * 18)) / 2
                    row.forEachIndexed { i, (file, says) -> val px = x + lead + i * (w + 18); page.album(find(file)!!, px, at, w, h); if (says.isNotBlank()) page.at(px, at) { c -> faces.hand(13f).run { centred(c, cut(says, w), w / 2, h + 15) } } }
                    y += tall
                }
            }
            // where it was found is told once, small, at the very end
            val source = listOfNotNull(r.sourceUrl?.takeIf { it.isNotBlank() }?.removePrefix("https://")?.removePrefix("http://")?.removePrefix("www.")?.trimEnd('/'), r.sourceName?.takeIf { it.isNotBlank() }).firstOrNull()
            if (source != null) { if (y + 26 * k > floor) y = next(y) - 12 * k; val at = y + 14 * k; y = at + 11 * k; page.at(x, at) { c -> faces.italic(8.8f * k).run { write(c, cut("Source: $source", wide), 0f, 8 * k) } } }
            if (pages.size == 1) room = floor - y
            if (chapter != null) lines(page, y)
            if (!sheet.small) originals(cards.filter { it.isFile })
            return pages
        }

        private fun signed(m: Memory): String {
            val day = runCatching { LocalDate.parse(m.date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) }.getOrNull()
            return listOfNotNull(m.by.trim().takeIf { it.isNotEmpty() }, day).joinToString(", ")
        }

        /** How many it serves and how long it takes, between two fine rules. */
        private fun facts(page: Page, top: Float): Float {
            val say = listOfNotNull((servings ?: r.servings)?.let { "Serves" to "$it" }, r.prepMinutes?.let { "Prep" to time(it) }, r.cookMinutes?.let { "Cook" to time(it) }, r.effectiveTotal?.takeIf { it != r.prepMinutes && it != r.cookMinutes }?.let { "In all" to time(it) })
            if (say.isEmpty()) { page.at(x, top) { c -> c.drawLine(0f, 0f, wide, 0f, Print.line(0.7f, Print.BRASS)) }; return top + 15 * k }
            val h = if (sheet.small) 17f else 34f * k
            page.at(x, top) { c ->
                val rule = Print.line(0.7f, Print.BRASS); c.drawLine(0f, 0f, wide, 0f, rule); c.drawLine(0f, h, wide, h, rule); val cell = wide / say.size
                say.forEachIndexed { i, (label, value) ->
                    val mid = cell * i + cell / 2
                    if (sheet.small) faces.serif(9f, heavy = true).centred(c, "$label $value", mid, 11.6f) else { faces.caps(7 * k, Print.SOFT).centred(c, label.uppercase(), mid, 13 * k); faces.serif(12.5f * k, heavy = true).centred(c, value, mid, 27 * k) }
                    if (i > 0) c.drawLine(cell * i, 6f, cell * i, h - 6, Print.line(0.5f, Print.HAIR))
                }
            }
            return top + h + 17 * k
        }
        private fun time(m: Int) = if (m >= 60) "${m / 60} hr" + (if (m % 60 != 0) " ${m % 60} min" else "") else "$m min"
        private fun heading(text: String, width: Float) = Words(text, faces.display(15.5f * k), width, 20 * k, keep = true)

        private fun needs(width: Float): List<Part> {
            if (r.ingredients.isEmpty()) return emptyList()
            val factor = Quantities.factor(r.servings, servings); val list = faces.sans(10.4f * k); val out = ArrayList<Part>(); out += heading("Ingredients", width)
            r.ingredients.forEachIndexed { i, it ->
                if (it.header) out += Words(it.text.trimEnd(':').uppercase(), faces.caps(7.8f * k), width, 11.5f * k, 9 * k, keep = true)
                else out += Words(Print.ingredient(Print.amounts(Measures.line(Quantities.scale(it.text, factor), measures)), 9 * k, list), list, width, 13.4f * k, if (i == 0 || r.ingredients[i - 1].header) 5 * k else 3.6f * k)
            }
            return out
        }

        private fun steps(width: Float): List<Part> {
            if (r.directions.isEmpty()) return emptyList()
            val out = ArrayList<Part>(); out += heading("Directions", width); var n = 0; val indent = 23 * k
            r.directions.forEach { d ->
                if (d.header) { out += Words(d.text.trimEnd(':'), faces.display(12.4f * k, Print.ACCENT), width, 16 * k, 11 * k, keep = true); return@forEach }
                n++; val number = "$n"
                d.text.trim().split(Regex("\\n+")).filter { it.isNotBlank() }.forEachIndexed { i, t ->
                    out += Words(VoiceCommands.together(Print.amounts(Measures.step(t.trim(), measures))), faces.serif(10.8f * k), width, 15.6f * k, if (i == 0) 8 * k else 4 * k, indent, mark = if (i == 0) ({ c -> faces.display(14f * k, Print.ACCENT).write(c, number, 0f, 11.8f * k) }) else null)
                }
                find(d.image)?.takeIf { !sheet.small }?.let { f ->
                    val w = min(width - indent, 170f); val h = w * 0.7f
                    out += Thing(h, 7f, photo = { px, py -> Shot(f, px + indent + 4, py + 4, w - 8, h - 8) }) { c -> c.save(); c.translate(indent, 0f); Print.frame(c, w, h); c.restore() }
                }
            }
            return out
        }

        private fun notes(width: Float): List<Part> {
            val text = r.notes.trim(); if (text.isEmpty()) return emptyList()
            return listOf<Part>(Words("Notes", faces.display(12.6f * k), width, 17 * k, 20 * k, keep = true)) + text.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }.map { Words(Print.amounts(it), faces.italic(9.8f * k, Print.PENCIL), width, 13.4f * k, 4 * k) }
        }

        /** The name again, small, at the top of a page the recipe runs on to. */
        private fun running(page: Page): Float {
            page.at(x, sheet.top - 8 * k) { c ->
                val pen = faces.display(11 * k); val name = pen.cut(title, wide - 70); pen.write(c, name, 0f, 9 * k)
                faces.italic(9.4f * k).write(c, "continued", pen.width(name) + 7, 9 * k); c.drawLine(0f, 16 * k, wide, 16 * k, Print.line(0.6f, Print.BRASS))
            }
            return sheet.top + 26 * k
        }

        /** In a book, a page with room to spare has lines for what the family finds out while cooking. */
        private fun lines(page: Page, y: Float) {
            val n = min(6, ((floor - y - 58) / 24).toInt()); if (n < 3) return; val top = floor - (n - 1) * 24
            page.at(x, 0f) { c -> faces.hand(15f, Print.BRASS).write(c, "Our own notes", 0f, top - 27); for (i in 0 until n) c.drawLine(0f, top + i * 24, wide, top + i * 24, Print.line(0.5f, Print.HAIR)) }
        }

        private fun ornament(page: Page, y: Float) = page.at(x, y) { c ->
            val rule = Print.line(0.6f, Print.BRASS); c.drawLine(0f, 0f, wide / 2 - 22, 0f, rule); c.drawLine(wide / 2 + 22, 0f, wide, 0f, rule)
            c.save(); c.translate(wide / 2 - 15, -9f); pictures.piece(c, "sprig", 30f); c.restore()
        }

        /** The handwritten original, as large as the page allows. */
        private fun originals(cards: List<File>) {
            var page: Page? = null; var y = 0f; val from = family?.from.orEmpty().trim()
            cards.forEach { f ->
                val (w, h) = pictures.fit(f, wide, floor - sheet.top - 58) ?: return@forEach
                if (page == null || y + h > floor) {
                    page = Page(sheet, title).also { pages += it }; y = sheet.top + 52
                    page!!.at(sheet.width / 2, sheet.top) { c -> faces.display(17f).centred(c, "The original", 0f, 14f); faces.hand(16f).run { centred(c, cut(if (from.isEmpty()) title else "$title, from $from", wide), 0f, 34f) } }
                }
                page!!.at(x + (wide - w) / 2, y) { c -> c.drawRect(0f, 0f, w, h, Print.line(1f, Print.HAIR)) }; page!!.shots += Shot(f, x + (wide - w) / 2, y, w, h); y += h + 16
            }
        }
    }

    /** A recipe in a book. Its photograph goes across the page when there is room for that, and beside the name when there is not. */
    private fun inBook(r: Recipe, chapter: String, cards: List<File>): List<Page> {
        val plain = Setting(r, null, 1f, chapter); val pages = plain.pages(cards); if (plain.dish == null) return pages
        val high = listOf(312f, 280f, 250f, 220f, 190f).firstOrNull { it + 17 + plain.words - max(plain.beside, plain.words + 17) <= plain.room } ?: return pages
        return Setting(r, null, 1f, chapter, high).pages(cards).takeIf { it.size <= pages.size } ?: pages
    }

    // ---- a cookbook ------------------------------------------------------------------------------

    /** A whole cookbook: cover, dedication, contents, its chapters, the people in it, and an index. [cards] finds the pages of a recipe's original. */
    fun book(book: Cookbook, recipes: Map<String, Recipe>, cards: (String) -> List<File> = { emptyList() }): List<Leaf> {
        val chapters = book.chapters.map { ch -> ch to ch.recipeIds.distinct().mapNotNull(recipes::get) }.filter { it.second.isNotEmpty() || it.first.intro.isNotBlank() }
        val name = book.title.ifBlank { "Our Family Cookbook" }
        val body = ArrayList<Page>(); val place = HashMap<String, Int>(); val opens = HashMap<String, Int>(); val said = HashMap<Page, String>()
        chapters.forEachIndexed { i, (ch, list) ->
            if (chapters.size > 1 || ch.intro.isNotBlank()) { opens[ch.id] = body.size; body += opener(ch.title.ifBlank { "Recipes" }, ch.intro, list, i) }
            list.forEach { r -> place.putIfAbsent(r.id, body.size); inBook(r, ch.title, if (book.cards) cards(r.id) else emptyList()).forEach { p -> said[p] = ch.title; body += p } }
        }
        val all = chapters.flatMap { it.second }.distinctBy { it.id }
        val front = ArrayList<Page>().apply { add(cover(book, name)); if (book.dedication.isNotBlank()) add(dedication(book.dedication)) }
        // the contents know their own length before they know the numbers, so they are set twice
        val offset = front.size + contents(chapters.map { it.first.title to it.second }, { 0 }).size
        val number = { r: Recipe -> offset + (place[r.id] ?: 0) + 1 }
        val end = people(all, number) + index(all, number) + listOf(room())
        val pages = front + contents(chapters.map { it.first.title to it.second }, number) + body + end
        return pages.mapIndexed { i, p ->
            if (p.number) p.at(0f, sheet.height - 36) { c ->
                faces.display(10.5f).centred(c, "${i + 1}", sheet.width / 2, 9f)
                val small = faces.caps(6.6f, Print.SOFT); small.write(c, small.cut(name.uppercase(), wide * 0.42f), x, 8f)
                said[p]?.takeIf { it.isNotBlank() }?.let { t -> small.right(c, small.cut(t.uppercase(), wide * 0.36f), sheet.width - x, 8f) }
            }
            leaf(p)
        }
    }

    /** Just the front of the book, for a shelf of them. */
    fun front(book: Cookbook): Leaf = leaf(cover(book, book.title.ifBlank { "Our Family Cookbook" }))

    private fun cover(book: Cookbook, name: String) = Page(sheet, "Cover", number = false).also { page ->
        val mid = sheet.width / 2; val art = find(book.cover); val w = if (art != null) wide * 0.86f else sheet.width * 0.36f; val h = if (art != null) w * 0.72f else pictures.high("aisle_produce", w); val centre = Layout.Alignment.ALIGN_CENTER
        val title = listOf(46f, 40f, 34f, 28f).map { Words(name, faces.display(it), wide * 0.92f, it * 1.12f, align = centre, whole = true) }.let { a -> a.firstOrNull { it.lines <= 2 } ?: a.last() }
        val under = book.subtitle.trim().takeIf { it.isNotEmpty() }?.let { Words(it, faces.italic(16f, Print.PENCIL), wide * 0.8f, 21f, align = centre) }
        var y = max(48f, (sheet.height - (h + 30 + title.height + 10 + 34 + (under?.height ?: 0f))) * 0.45f)
        page.at(0f, 0f) { c ->
            val m = 24f; c.drawRoundRect(m, m, sheet.width - m, sheet.height - m, 9f, 9f, Print.fill(0xFFFCF7EC.toInt())); c.drawRoundRect(m, m, sheet.width - m, sheet.height - m, 9f, 9f, Print.line(1.4f, Print.GREEN))
            c.drawRoundRect(m + 5, m + 5, sheet.width - m - 5, sheet.height - m - 5, 6f, 6f, Print.line(0.6f, Print.BRASS))
        }
        if (art != null) page.album(art, mid - w / 2, y, w, h, 9f) else page.at(mid - w / 2, y) { c -> pictures.piece(c, "aisle_produce", w) }
        y += h + 30; page.at(x + wide * 0.04f, y, title); y += title.height + 10
        page.at(mid - 38, y) { c -> pictures.piece(c, "laurel", 76f) }; y += 34
        under?.let { page.at(x + wide * 0.1f, y, it) }
    }

    private fun dedication(text: String) = Page(sheet, "Dedication", number = false).also { page ->
        val words = ArrayDeque<Part>(); text.trim().split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { i, t -> words += Words(t, faces.italic(15.5f, Print.INK), wide * 0.68f, 23f, if (i == 0) 0f else 10f, align = Layout.Alignment.ALIGN_CENTER) }
        val high = words.sumOf { (it.height + it.before).toDouble() }.toFloat(); val top = max(sheet.top + 60, sheet.height * 0.42f - high / 2)
        page.at(sheet.width / 2 - 20, top - 46) { c -> pictures.piece(c, "brand_sprig", 40f) }
        val end = page.pour(words, x + wide * 0.16f, top, floor, true)
        page.at(sheet.width / 2 - 30, end + 22) { c -> c.drawLine(0f, 0f, 60f, 0f, Print.line(0.8f, Print.BRASS)) }
    }

    private fun opener(title: String, intro: String, list: List<Recipe>, turn: Int) = Page(sheet, title, number = false).also { page ->
        val picture = OPENERS.firstOrNull { (words, _) -> words.containsMatchIn(title) }?.second ?: TURNS[turn % TURNS.size]
        val pw = if (picture == "rosemary" || picture == "thyme") 96f else 150f; val high = pictures.high(picture, pw); var y = sheet.height * 0.2f
        page.at(sheet.width / 2 - pw / 2, y) { c -> pictures.piece(c, picture, pw) }; y += high + 26
        val parts = ArrayDeque<Part>(); val w = wide * 0.76f; val mid = Layout.Alignment.ALIGN_CENTER
        parts += Words(title, faces.display(36f), w, 41f, align = mid, whole = true)
        parts += Thing(10f, 12f) { c -> c.drawLine(w / 2 - 34, 5f, w / 2 + 34, 5f, Print.line(0.9f, Print.BRASS)) }
        if (intro.isNotBlank()) intro.trim().split(Regex("\\n+")).filter { it.isNotBlank() }.forEach { parts += Words(it.trim(), faces.italic(12.5f, Print.PENCIL), w, 18.5f, 8f, align = mid) }
        else list.take(16).forEachIndexed { i, r -> parts += Words(r.title, faces.italic(12.2f, Print.PENCIL), w, 16f, if (i == 0) 8f else 3f, align = mid) }
        page.pour(parts, x + wide * 0.12f, y, floor, true)
    }

    private fun contents(chapters: List<Pair<String, List<Recipe>>>, number: (Recipe) -> Int): List<Page> {
        val parts = ArrayDeque<Part>(); val many = chapters.size > 1
        parts += Words("Contents", faces.display(30f), wide, 38f, keep = true)
        chapters.forEach { (title, list) ->
            if (many && title.isNotBlank()) parts += Words(title, faces.display(14.5f, Print.ACCENT), wide, 19f, 16f, keep = true)
            list.forEachIndexed { i, r -> parts += row(r.title.ifBlank { "Untitled recipe" }, r.family?.from?.trim().orEmpty().let { if (it.isEmpty()) "" else "from $it" }, number(r), wide, if (i == 0) 5f else 3.4f) }
        }
        return column(parts, "Contents")
    }

    /** A name, dots, and the page it is on. */
    private fun row(text: String, aside: String, page: Int, width: Float, before: Float) = Thing(14.5f, before) { c ->
        val pen = faces.serif(11.2f); val small = faces.italic(9.6f); val no = "$page"; val end = width - pen.width(no)
        val name = pen.cut(text, end - 26); pen.write(c, name, 0f, 11f); var at = pen.width(name)
        if (aside.isNotEmpty() && at + 40 < end) { val s = small.cut(aside, end - at - 34); small.write(c, s, at + 7, 11f); at += 7 + small.width(s) }
        c.drawLine(at + 7, 10.4f, end - 6, 10.4f, Print.line(0.9f, Print.BRASS).apply { pathEffect = DashPathEffect(floatArrayOf(0.1f, 4f), 0f) }); pen.write(c, no, end, 11f)
    }

    /** Whose recipes these are: every name in the book with what came from them. */
    private fun people(all: List<Recipe>, number: (Recipe) -> Int): List<Page> {
        val by = all.filter { !it.family?.from.isNullOrBlank() }.groupBy { it.family!!.from.trim().lowercase() }.values.sortedWith(compareByDescending<List<Recipe>> { it.size }.thenBy { it.first().family!!.from.lowercase() })
        if (by.isEmpty()) return emptyList()
        val parts = ArrayDeque<Part>(); parts += Words("The people in this book", faces.display(26f), wide, 34f, keep = true)
        by.forEach { list ->
            parts += Words(list.first().family!!.from.trim(), faces.hand(21f, Print.ACCENT), wide, 24f, 16f, keep = true)
            list.forEachIndexed { i, r -> parts += row(r.title, r.family!!.since.trim(), number(r), wide, if (i == 0) 2f else 3.4f) }
        }
        return column(parts, "People")
    }

    /** Every recipe by name, in two columns; a small book finds its way with the contents alone. */
    private fun index(all: List<Recipe>, number: (Recipe) -> Int): List<Page> {
        if (all.size < 13) return emptyList()
        val gap = 30f; val w = (wide - gap) / 2; val parts = ArrayDeque<Part>(); var letter = ' '
        all.sortedBy { it.title.lowercase() }.forEach { r ->
            val first = r.title.trim().firstOrNull()?.uppercaseChar() ?: '#'
            if (first != letter) { letter = first; parts += Words("$first", faces.display(14f, Print.ACCENT), w, 18f, 9f, keep = true) }
            parts += row(r.title, "", number(r), w, 2.6f)
        }
        val out = ArrayList<Page>()
        while (parts.isNotEmpty()) {
            val page = Page(sheet, "Index").also { out += it }; val top = if (out.size == 1) { page.at(x, sheet.top, Words("Index", faces.display(26f), wide, 34f)); sheet.top + 46 } else sheet.top
            page.pour(parts, x, top, floor, true); page.pour(parts, x + w + gap, top, floor, true)
        }
        return out
    }

    /** The last page is left for the family: what someone adds by hand belongs to the book as well. */
    private fun room() = Page(sheet, "Room for your own", number = false).also { page ->
        page.at(x, sheet.top, Words("Room for your own", faces.display(24f), wide, 30f))
        page.at(sheet.width / 2, sheet.height - 27) { c -> faces.italic(9f).centred(c, "Set at the kitchen table with Touch Recipe", 0f, 0f) }
        page.at(x + wide - 46, sheet.top - 6) { c -> pictures.piece(c, "thyme", 46f) }
        page.at(x, 0f) { c -> var y = sheet.top + 92; while (y < floor) { c.drawLine(0f, y, wide, y, Print.line(0.5f, Print.HAIR)); y += 25f } }
    }

    private fun column(parts: ArrayDeque<Part>, name: String): List<Page> {
        val out = ArrayList<Page>()
        while (parts.isNotEmpty()) { val page = Page(sheet, name).also { out += it }; page.pour(parts, x, sheet.top, floor, true) }
        return out
    }

    // ---- for the refrigerator door ---------------------------------------------------------------

    /**
     * A week of meals: a day to a row, its meals side by side, and its note. A feast takes the room it needs, first from the quiet days, then on a second
     * page: nothing that was planned is left off the paper.
     */
    fun week(title: String, days: List<Day>): List<Leaf> {
        val usual = listOf("Breakfast", "Lunch", "Dinner", "Snacks"); val told = days.flatMap { it.meals }.map { it.first }.distinct(); val mids = (usual.filter { it in told } + told.filter { it !in usual }).ifEmpty { listOf("Dinner") }
        val dw = 74f; val cw = (wide - dw) / mids.size; val names = 18f; val out = ArrayList<Page>()
        fun rows(size: Float) = days.map { day -> Row(day, mids.mapIndexed { i, m ->
            val dishes = day.meals.filter { it.first == m }.flatMap { it.second }.map { Words(it, faces.serif(size, heavy = true), cw - 12, size * 1.21f, 3f) }
            ArrayDeque<Part>(if (i == mids.lastIndex && day.note.isNotBlank()) dishes + Words(day.note.trim(), faces.hand(13f), cw - 12, 14f, 4f) else dishes)
        }) }
        val first = sheet.top + 66; val room = floor - first - names; val todo = ArrayDeque(rows(11.2f).takeIf { l -> l.sumOf { it.needs.toDouble() } <= room } ?: rows(10f))
        while (todo.isNotEmpty()) {
            val page = Page(sheet, title); val top = if (out.isEmpty()) first else sheet.top; val free = floor - top - names; val here = ArrayList<Row>()
            if (out.isEmpty()) {
                page.at(x, sheet.top, Words("On the table", faces.display(30f), wide - 60, 36f)); page.at(x, sheet.top + 38) { c -> faces.hand(17f, Print.ACCENT).write(c, title, 0f, 12f) }
                page.at(x + wide - 46, sheet.top - 6) { c -> pictures.piece(c, "rosemary", 46f) }
            }
            page.at(x, top) { c -> mids.forEachIndexed { i, m -> faces.caps(7f, Print.SOFT).write(c, m.uppercase(), dw + i * cw + 6, 9f) } }
            while (todo.isNotEmpty() && (here.isEmpty() || here.sumOf { it.needs.toDouble() } + todo.first().needs <= free)) here += todo.removeFirst()
            // every day gets the same height; one that needs more takes it from the others
            var even = free / days.size.coerceAtLeast(here.size); if (todo.isEmpty()) repeat(here.size) { val more = here.filter { it.needs > even }; if (more.size < here.size) even = (free - more.sumOf { it.needs.toDouble() }.toFloat()) / (here.size - more.size) }
            if (out.isNotEmpty()) even = even.coerceAtMost(free / days.size.coerceAtLeast(1)); var y = top + names
            for (r in here) {
                val high = maxOf(r.needs, if (todo.isEmpty()) even else 0f).coerceAtMost(floor - y); val at = y
                page.at(x, at) { c ->
                    c.drawLine(0f, 0f, wide, 0f, Print.line(0.7f, Print.BRASS)); faces.display(15f).write(c, r.day.name, 0f, 20f); faces.italic(10f).write(c, r.day.date, 0f, 34f)
                    for (i in mids.indices) c.drawLine(dw + i * cw, 7f, dw + i * cw, high - 6, Print.line(0.5f, Print.HAIR))
                }
                r.cells.forEachIndexed { i, cell -> page.pour(cell, x + dw + i * cw + 6, at + 8, at + high - 3, high >= free) }; y += high
                if (r.cells.any { it.isNotEmpty() }) todo.addFirst(Row(r.day, r.cells))          // a day longer than a whole page goes on where it stopped
            }
            out += page
        }
        return out.map(::leaf)
    }
    private class Row(val day: Day, val cells: List<ArrayDeque<Part>>) { val needs get() = maxOf(46f, cells.maxOf { c -> c.withIndex().sumOf { (i, p) -> ((if (i == 0) 0f else p.before) + p.height).toDouble() }.toFloat() } + 12f) }
    class Day(val name: String, val date: String, val meals: List<Pair<String, List<String>>>, val note: String = "")

    /** Things to buy, by the aisles of the store, with a box to tick for each. */
    fun groceries(title: String, aisles: List<Pair<String, List<Pair<String, String>>>>): List<Leaf> {
        val many = aisles.sumOf { it.second.size + 2 }; val columns = if (sheet.small || many <= 26) (if (sheet.small) 2 else 1).coerceAtMost(if (many > 8) 2 else 1) else if (many <= 60) 2 else 3
        val gap = 24f; val w = (wide - gap * (columns - 1)) / columns; val k = if (sheet.small) 0.85f else if (columns == 1) 1.3f else 1.05f; val parts = ArrayDeque<Part>()
        aisles.forEach { (aisle, things) ->
            parts += Words(aisle, faces.display(13.5f * k), w, 18f * k, 12f * k, keep = true)
            things.forEach { (name, amount) ->
                // an amount that has no room beside the name stands below it: "2 cups + 3 tbsp" is never cut short
                val soft = faces.sans(9.6f * k, Print.SOFT); val beside = soft.width(amount) <= 62 * k; val text = Words(name, faces.sans(11f * k), w - 20 * k - (if (beside) soft.width(amount) + 8 * k else 0f), 14f * k); val below = if (beside) null else Words(amount, soft, w - 20 * k, 12f * k)
                parts += Thing(max(text.height, 14 * k) + (below?.height ?: 0f), 4.6f * k, says = "$name|$amount") { c ->
                    c.drawRoundRect(0f, 2 * k, 10 * k, 12 * k, 2f, 2f, Print.line(0.9f, Print.PENCIL)); c.save(); c.translate(18 * k, 0f); text.draw(c); if (below != null) { c.translate(0f, text.height); below.draw(c) }; c.restore()
                    if (beside) soft.right(c, amount, w, 11 * k)
                }
            }
        }
        val out = ArrayList<Page>()
        do {
            val page = Page(sheet, title).also { out += it }; var top = sheet.top
            if (out.size == 1) { page.at(x, top, Words("Groceries", faces.display(28f * (if (sheet.small) 0.7f else 1f)), wide, 34f)); page.at(x, top + (if (sheet.small) 24 else 36)) { c -> faces.hand(if (sheet.small) 13f else 16f, Print.ACCENT).write(c, title, 0f, 12f) }; page.at(x + wide - 40, top - 4) { c -> pictures.piece(c, "grocery_bag", 40f) }; top += if (sheet.small) 46 else 62 }
            for (i in 0 until columns) page.pour(parts, x + i * (w + gap), top, floor, true)
        } while (parts.isNotEmpty())
        return out.map(::leaf)
    }

    private companion object {
        val OPENERS = listOf(
            Regex("(?i)soup|stew|dinner|main|supper|chili|roast|slow") to "dutch_oven", Regex("(?i)salad|side|vegetable|appetizer|starter|vegan|vegetarian") to "aisle_produce",
            Regex("(?i)breakfast|brunch|egg|bak|dessert|cake|cookie|sweet|pie") to "aisle_dairy", Regex("(?i)sauce|spice|pantry|preserve|jam|pasta") to "aisle_pantry",
        )
        val TURNS = listOf("grocery_bag", "rosemary", "aisle_pantry", "thyme", "dutch_oven", "aisle_produce", "aisle_dairy")
    }
}
