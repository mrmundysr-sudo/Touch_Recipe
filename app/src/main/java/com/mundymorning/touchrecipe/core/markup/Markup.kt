package com.mundymorning.touchrecipe.core.markup

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The word-by-word review model (the iPhone app's engine/recstate.js, for pictures, PDFs and typed text). The document never changes; everything
 * the person does is a list of actions, and [Markup.resolve] replays the list into what is shown and what is kept, so undo and redo are just a
 * shorter or longer list. Pure logic: no Android classes.
 */
data class NBox(val x: Float, val y: Float, val w: Float, val h: Float)          // fractions of the page (0..1)
data class MWord(val id: String, val text: String, val box: NBox)
/** One row of words on a page. [of] says which line of a pasted text the row belongs to (a long line takes several rows); -1 on a picture, where every row stands for itself. */
data class MLine(val id: String, val text: String, val box: NBox, val words: List<MWord>, val bubbled: Boolean = false, val of: Int = -1)
/** How the letters of a typed or pasted page are set: [size] in thousandths of the page's width, and how wide a word is at a size of 1. */
class Lettering(val size: Float, val measure: (String) -> Float)
/** One page: a picture (a photo or a rendered PDF page) or a laid-out text page. [width]/[height] are its pixel size (only their ratio matters). */
data class MPage(val id: String, val width: Int, val height: Int, val lines: List<MLine>, val letters: Lettering? = null) { val isText get() = letters != null }
/** [recipes]: the names of the recipes the app saw on these pages, when it was asked for its first guess ("" for one whose name it doesn't know). */
data class MDoc(val pages: List<MPage>, val recipes: List<String> = emptyList())

data class Pt(val x: Float, val y: Float)
data class PxRect(val x: Float, val y: Float, val w: Float, val h: Float)

sealed interface MAction {
    /** A drag to the right (the words it touches take the active category) or to the left (they become plain), on the line it started on. */
    data class Mark(val path: List<Pt>, val mode: String = "add", val cat: String? = null, val ids: List<String>? = null) : MAction
    /** A rectangle drawn with the box tool: every word inside it, on the page it started on, takes the box's category. */
    data class Box(val id: String, val rect: PxRect, val y0: Float, val cat: String, val ids: List<String>? = null) : MAction
    /** The person picked another category for a box; the words that box still owns follow. */
    data class Cat(val boxId: String, val cat: String) : MAction
    data class EraseFrame(val fi: Int) : MAction
    /** Of several recipes on the pages the [nth] instead of the first: its [lines] are where the person starts from now, and what was marked before no longer counts. */
    data class Recipe(val nth: Int, val lines: Set<String>) : MAction
    data class DeleteFrame(val fi: Int) : MAction
    data class MovePage(val fi: Int, val dir: Int) : MAction
    /** Text typed onto a page; it starts out kept, and replaces any lines named in [replace]. */
    data class Typed(val fi: Int, val id: String, val text: String, val y: Float, val replace: List<String> = emptyList()) : MAction
}

class VWord(val id: String, val text: String, val box: NBox, val lineId: String, val fi: Int)
class VLine(val id: String, val fi: Int, val text: String, val box: NBox, val words: List<VWord>, val bubbled: Boolean, val of: Int = -1)
class VFrame(val fi: Int, val page: MPage, val lines: List<VLine>)
class View(val frames: List<VFrame>, val words: Map<String, VWord>, val lines: Map<String, VLine>)
class FrameLayout(val fi: Int, val top: Float, val height: Float)
class Layout(val width: Float, val frames: List<FrameLayout>, val wordPx: Map<String, PxRect>, val linePx: Map<String, PxRect>, val height: Float)
class Resolved(val view: View, val layout: Layout, val cats: Map<String, String>, val active: String, val chosen: Boolean, val keptWords: Int, val medianH: Float, val marks: List<MAction>) {
    fun kept(id: String) = cats.containsKey(id)
}
class CatLine(val cat: String, val text: String)

object Markup {
    const val SEAM_GAP = 26f

    // ------------------------------------------------------------------------------------------------ the view
    private class Structural(val deleted: Set<Int>, val order: List<Int>, val typed: Map<Int, List<MAction.Typed>>, val replaced: Set<String>)

    private fun structural(actions: List<MAction>, n: Int): Structural {
        val deleted = HashSet<Int>(); val order = (0 until n).toMutableList(); val typed = HashMap<Int, MutableList<MAction.Typed>>(); val replaced = HashSet<String>()
        for (a in actions) when (a) {
            is MAction.MovePage -> {
                val live = order.filter { it !in deleted }; val at = live.indexOf(a.fi); val to = at + if (a.dir < 0) -1 else 1
                if (at >= 0 && to >= 0 && to < live.size) { val i = order.indexOf(live[at]); val j = order.indexOf(live[to]); val t = order[i]; order[i] = order[j]; order[j] = t }
            }
            is MAction.Typed -> { typed.getOrPut(a.fi) { mutableListOf() }.add(a); replaced.addAll(a.replace) }
            is MAction.DeleteFrame -> deleted.add(a.fi)
            else -> {}
        }
        return Structural(deleted, order, typed, replaced)
    }

    /** The words of a row of text, each given a box along the row in proportion to its length. */
    fun splitWords(lineId: String, text: String, box: NBox): List<MWord> {
        val parts = Regex("""\S+""").findAll(text).toList(); if (parts.isEmpty()) return emptyList()
        val total = max(1, text.trim().length).toFloat(); val start = text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        return parts.mapIndexed { i, m -> MWord("$lineId.$i", m.value, NBox(box.x + box.w * ((m.range.first - start).coerceAtLeast(0) / total), box.y, box.w * (m.value.length / total), box.h)) }
    }

    fun typedLines(t: MAction.Typed, page: MPage): List<MLine> {
        val rows = t.text.split(Regex("""\n+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val dy = 0.034f; val hh = 0.026f; val y0 = (t.y).coerceIn(0.01f, max(0.01f, 0.97f - rows.size * dy))
        return rows.mapIndexed { k, text -> val box = NBox(0.06f, y0 + k * dy, 0.88f, hh); val id = "${page.id}.${t.id}.$k"; MLine(id, text, box, splitWords(id, text, box), bubbled = true) }
    }

    private fun buildView(doc: MDoc, s: Structural): View {
        val words = HashMap<String, VWord>(); val lines = LinkedHashMap<String, VLine>()
        val frames = s.order.filter { it !in s.deleted }.map { fi ->
            val added = s.typed[fi].orEmpty()
            // on a pasted page the typed words follow the last row and the page grows; on a picture they are laid over it
            val page = doc.pages[fi].let { if (it.isText && added.isNotEmpty()) MarkupDocs.grown(it, added, fi) else it }
            val base = page.lines.toMutableList()
            if (!page.isText) for (t in added) for (tl in typedLines(t, page)) { var at = base.size; for (i in base.indices) if (base[i].box.y > tl.box.y) { at = i; break }; base.add(at, tl) }
            val ls = base.filter { it.id !in s.replaced }.map { l ->
                val vl = VLine(l.id, fi, l.text, l.box, l.words.map { w -> VWord(w.id, w.text, w.box, l.id, fi).also { words[it.id] = it } }, l.bubbled, l.of)
                lines[vl.id] = vl; vl
            }
            VFrame(fi, page, ls)
        }
        return View(frames, words, lines)
    }

    // ------------------------------------------------------------------------------------------------ layout and touch
    /** Stacks the pages top to bottom at a given width. Word and line rectangles come out in layout pixels. */
    fun layout(view: View, w: Float): Layout {
        val wordPx = HashMap<String, PxRect>(); val linePx = HashMap<String, PxRect>(); val frames = ArrayList<FrameLayout>(); var y = 0f
        for (f in view.frames) {
            val h = max(1f, w * (f.page.height.toFloat() / max(1, f.page.width)))
            frames.add(FrameLayout(f.fi, y, h))
            fun rect(b: NBox) = PxRect(b.x * w, y + b.y * h, b.w * w, b.h * h)
            for (l in f.lines) { linePx[l.id] = rect(l.box); for (wd in l.words) wordPx[wd.id] = rect(wd.box) }
            y += h + SEAM_GAP
        }
        return Layout(w, frames, wordPx, linePx, max(0f, y - SEAM_GAP))
    }

    /** 'add' for a drag to the right (or a dead-straight drag), 'remove' for a drag to the left. */
    fun swipeMode(path: List<Pt>): String = if (path.size < 2 || path.last().x - path.first().x >= 0) "add" else "remove"

    /**
     * Which words does a drag touch? Only the line it started on counts, however far the finger drifts up or down. On that line every word
     * between the first and the last one the finger passed over is touched (a quick swipe must not skip any).
     */
    fun hitWords(path: List<Pt>, view: View, lay: Layout): List<String> {
        if (path.isEmpty()) return emptyList()
        val start = path[0]
        var pick: VLine? = null; var bestDy = Float.MAX_VALUE
        for (f in view.frames) for (l in f.lines) {
            if (l.words.isEmpty()) continue
            val r = lay.linePx[l.id] ?: continue
            val dy = abs(start.y - (r.y + r.h / 2))
            if (dy <= max(10f, r.h * 0.75f) && dy < bestDy) { bestDy = dy; pick = l }
        }
        val line = pick ?: return emptyList()
        val words = line.words.mapNotNull { w -> lay.wordPx[w.id]?.let { w to it } }
        if (words.isEmpty()) return emptyList()
        val first = words.first().second; val last = words.last().second; val slack = 16f
        var lo = Int.MAX_VALUE; var hi = Int.MIN_VALUE
        for (i in path.indices) {
            val p = path[i]; val q = path.getOrElse(i + 1) { p }
            val n = max(1, ceil(hypot(q.x - p.x, q.y - p.y) / 3f).toInt())
            for (k in 0 until n) {
                val x = p.x + (q.x - p.x) * (k.toFloat() / n)
                if (x < first.x - slack || x > last.x + last.w + slack) continue
                var idx = -1; var bestD = Float.MAX_VALUE
                for (j in words.indices) { val r = words[j].second; val d = if (x < r.x) r.x - x else if (x > r.x + r.w) x - r.x - r.w else 0f; if (d < bestD) { bestD = d; idx = j } }
                if (idx < 0) continue
                lo = min(lo, idx); hi = max(hi, idx)
            }
        }
        if (lo == Int.MAX_VALUE) return emptyList()
        return (lo..hi).map { words[it].first.id }
    }

    /** The words inside a box drawn with the box tool: those whose centre is inside it, on the page where the drag started. */
    fun boxWords(a: MAction.Box, view: View, lay: Layout): List<String> {
        val r = a.rect; if (!(r.w > 0f) || !(r.h > 0f)) return emptyList()
        val fr = lay.frames.firstOrNull { a.y0 >= it.top && a.y0 <= it.top + it.height } ?: return emptyList()
        val out = ArrayList<String>()
        for (f in view.frames) if (f.fi == fr.fi) for (l in f.lines) for (w in l.words) {
            val p = lay.wordPx[w.id] ?: continue; val cx = p.x + p.w / 2; val cy = p.y + p.h / 2
            if (cx >= r.x && cx <= r.x + r.w && cy >= r.y && cy <= r.y + r.h) out.add(w.id)
        }
        return out
    }

    /** Turns a mark or box into the ids of the words it touches (against what is on screen now) so it keeps meaning the same words. */
    fun finalize(a: MAction, res: Resolved): MAction = when {
        a is MAction.Mark && a.ids == null -> a.copy(ids = hitWords(a.path, res.view, res.layout), mode = if (a.mode == "remove") "remove" else swipeMode(a.path))
        a is MAction.Box && a.ids == null -> a.copy(ids = boxWords(a, res.view, res.layout))
        else -> a
    }

    // ------------------------------------------------------------------------------------------------ the categories
    /** Replays the box / category / mark actions (the newest box wins; a later category choice changes only the words its box still owns). */
    class CatState(val cats: Map<String, String>, val active: String, val chosen: Boolean)
    fun resolveCats(steps: List<MAction>, initial: Map<String, String>, startActive: String = "ingredients"): CatState {
        val cats = LinkedHashMap(initial); val owner = HashMap<String, String>(); val boxCat = HashMap<String, String>()
        var active = startActive; var lastBox: String? = null; var chosen = false
        steps.forEachIndexed { i, a ->
            when (a) {
                is MAction.Box -> { val cat = a.cat.ifEmpty { active }; chosen = true; boxCat[a.id] = cat; lastBox = a.id; active = cat; for (id in a.ids.orEmpty()) { cats[id] = cat; owner[id] = a.id } }
                is MAction.Cat -> if (boxCat.containsKey(a.boxId)) {
                    chosen = true; boxCat[a.boxId] = a.cat; if (a.boxId == lastBox) active = a.cat
                    for ((id, o) in owner) if (o == a.boxId) cats[id] = a.cat
                }
                is MAction.Mark -> if (a.mode == "remove") { for (id in a.ids.orEmpty()) { cats.remove(id); owner.remove(id) } }
                    else { val cat = a.cat ?: active; for (id in a.ids.orEmpty()) { cats[id] = cat; owner[id] = "m$i" } }
                else -> {}
            }
        }
        return CatState(cats, active, chosen)
    }

    // ------------------------------------------------------------------------------------------------ resolve
    fun resolve(doc: MDoc, actions: List<MAction>, width: Float): Resolved {
        val s = structural(actions, doc.pages.size)
        val view = buildView(doc, s)
        val lay = layout(view, width)
        // the app's guess is where the person starts: it is already kept, and already sorted into categories. When they ask for another recipe of the
        // page they start from that one: its lines and what was typed since are kept, and what was marked before no longer counts
        val at = actions.indexOfLast { it is MAction.Recipe }; val since = actions.drop(at + 1)
        val mine = (actions.getOrNull(at) as? MAction.Recipe)?.lines; val typed = since.filterIsInstance<MAction.Typed>().map { ".${it.id}." }
        val guessed = wholeLines(view.frames.flatMap { f -> f.lines.filter { l -> if (mine == null) l.bubbled else l.id in mine || typed.any { it in l.id } } })
        val guessCats = MarkupGuess.catsForLines(guessed.map { rows -> rows.joinToString(" ") { it.text } }, guessed.map { rows -> rows[0].let { l -> if (l.of < 0) MarkupGuess.letterSize(l.words.map { it.box.h.toDouble() }, l.box.h.toDouble()) else 0.0 } })
        val initial = LinkedHashMap<String, String>()
        guessed.forEachIndexed { i, rows -> for (l in rows) for (w in l.words) initial[w.id] = guessCats[i] }
        val steps = ArrayList<MAction>()
        for (a in since) when (a) {
            is MAction.Mark -> { val ids = (a.ids ?: hitWords(a.path, view, lay)).filter { view.words.containsKey(it) }; if (ids.isNotEmpty()) steps.add(a.copy(ids = ids, mode = if (a.mode == "remove") "remove" else "add")) }
            is MAction.Box -> { val ids = (a.ids ?: boxWords(a, view, lay)).filter { view.words.containsKey(it) }; if (ids.isNotEmpty()) steps.add(a.copy(ids = ids)) }
            is MAction.Cat -> steps.add(a)
            is MAction.EraseFrame -> steps.add(MAction.Mark(emptyList(), "remove", ids = view.words.values.filter { it.fi == a.fi }.map { it.id }))
            is MAction.Typed -> {}
            else -> {}
        }
        val r = resolveCats(steps, initial)
        val heights = view.frames.flatMap { f -> f.lines.filter { it.words.isNotEmpty() }.map { it.box.h } }.sorted()
        val kept = view.words.values.count { r.cats.containsKey(it.id) }
        return Resolved(view, lay, r.cats, r.active, r.chosen, kept, if (heights.isEmpty()) 0f else heights[heights.size / 2], steps)
    }

    /** Rows that are one line of a pasted text stand together; every other row stands by itself. */
    private fun wholeLines(rows: List<VLine>): List<List<VLine>> {
        val out = ArrayList<MutableList<VLine>>()
        for (l in rows) { val last = out.lastOrNull(); if (last != null && l.of >= 0 && last.last().of == l.of) last.add(l) else out.add(mutableListOf(l)) }
        return out
    }

    /** The lines the given words sit on, as (text, line height) in reading order: what the category guess for a box reads. */
    fun linesOfIds(res: Resolved, ids: Collection<String>): List<MarkupGuess.BLine> {
        val want = ids.toSet(); val out = ArrayList<MarkupGuess.BLine>()
        for (rows in wholeLines(res.view.frames.flatMap { it.lines })) { val ws = rows.flatMap { it.words }.filter { it.id in want }; if (ws.isNotEmpty()) out.add(MarkupGuess.BLine(ws.joinToString(" ") { it.text }, rows[0].box.h.toDouble())) }
        return out
    }

    // ------------------------------------------------------------------------------------------------ the result
    /**
     * The kept words as lines of one category each, in reading order (pages in the order shown). A pasted line that took several rows
     * comes back as the one line it was, and a word let go in the middle of a line doesn't cut the line in two.
     */
    fun assembleLines(res: Resolved): List<CatLine> {
        val out = ArrayList<CatLine>()
        for (rows in wholeLines(res.view.frames.flatMap { it.lines })) {
            var cat: String? = null; val cur = ArrayList<String>()
            fun flush() { cat?.let { if (cur.isNotEmpty()) out.add(CatLine(it, cur.joinToString(" "))) }; cur.clear() }
            for (l in rows) for (w in l.words) { val c = res.cats[w.id] ?: continue; if (c != cat) { flush(); cat = c }; cur.add(w.text) }
            flush()
        }
        return out
    }

    private val HEADING_ONLY = Regex("""^\W*(ingredients?|directions?|instructions?|method|steps?|preparation|notes?|tips?)\W*$""", RegexOption.IGNORE_CASE)
    /**
     * Times printed on one line ("Prep Time: 5 minutes Bake Time: 60 minutes") are cut before each label, one per line, so each is read on its own. A label
     * is one only in front of a colon, the word "time" or a number: "20 minutes plus chilling" is one time.
     */
    private val TIME_SPLIT = Regex("""\s+(?=(?:prep(?:aration)?|cook(?:ing)?|bake|baking|total|cool(?:ing)?|chill(?:ing)?|rest(?:ing)?|marinat(?:e|ing)|active|inactive|additional|yields?|serves|servings?|makes)(?:\s+time\b|\s*:)|(?:prep|cook|total|yields?|serves|makes)\s+\d)""", RegexOption.IGNORE_CASE)

    /** The plain text the importer reads: the title, the times, then Ingredients, Directions and Notes under headings the parser knows. */
    fun linesToText(lines: List<CatLine>): String {
        fun of(c: String) = lines.filter { it.cat == c }.flatMap { l -> if (c == "time") l.text.split(TIME_SPLIT) else listOf(l.text) }
            .map { it.trim() }.filter { t -> t.isNotEmpty() && !(c != "title" && c != "time" && HEADING_ONLY.matches(t)) }
        val out = ArrayList<String>()
        of("title").takeIf { it.isNotEmpty() }?.let { out.add(it.joinToString(" ")) }
        of("time").takeIf { it.isNotEmpty() }?.let { out.add(it.joinToString("\n")) }
        of("ingredients").takeIf { it.isNotEmpty() }?.let { out.add((listOf("Ingredients") + it).joinToString("\n")) }
        of("steps").takeIf { it.isNotEmpty() }?.let { out.add((listOf("Directions") + it).joinToString("\n")) }
        of("notes").takeIf { it.isNotEmpty() }?.let { out.add((listOf("Notes") + it).joinToString("\n")) }
        return out.joinToString("\n\n")
    }
}
