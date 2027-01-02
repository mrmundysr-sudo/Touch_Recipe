package com.mundymorning.touchrecipe.core.rescue

import com.mundymorning.touchrecipe.core.importer.Durations
import com.mundymorning.touchrecipe.core.importer.PageScan
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.serialization.Serializable

/** An unfinished recipe: the fields as they stand, the original, open questions and the undo history. Saved after every change. */
@Serializable
data class RescueDraft(
    val id: String = newId(),
    val recipe: Recipe = Recipe(),
    val source: OriginalSource = OriginalSource(),
    val helpNotes: List<HelpNote> = emptyList(),
    /** What the import check reported; shown until dismissed. */
    val findings: List<String> = emptyList(),
    /** Set when repairing a recipe that is already in the collection: saving updates that recipe. Null for a new import. */
    val recipeId: String? = null,
    /** Other pictures offered by the page, so the cover can be switched. */
    val imageCandidates: List<String> = emptyList(),
    val undo: List<Recipe> = emptyList(),
    val redo: List<Recipe> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val openQuestions: Int get() = helpNotes.count { !it.resolved }
    /** A change to a saved recipe that was begun in the editor and put aside. There, more can be changed than Recipe Rescue shows: the source, the cuisine, the groups, and whom it is from. */
    val fromEditor: Boolean get() = recipeId != null && id.startsWith(Rescue.OPEN)
    /** Opened from a saved recipe and never changed: everything it says is in [saved], too. Its times alone do not tell: an edit that was put aside in the editor looks as untouched, and holds other words. */
    fun holdsNothingNew(saved: Recipe?): Boolean = recipeId != null && updatedAt == createdAt && recipe == saved
}

/** Editing state on screen: the draft plus what is currently selected. */
data class RescueState(val draft: RescueDraft, val selecting: Boolean = false, val selection: Set<String> = emptySet()) {
    val recipe: Recipe get() = draft.recipe
    val canUndo: Boolean get() = draft.undo.isNotEmpty()
    val canRedo: Boolean get() = draft.redo.isNotEmpty()
}

/**
 * Every Recipe Rescue edit as a pure function, so each one can be undone and tested. Nothing here guesses: text is placed
 * only where the user sends it.
 */
object Rescue {
    const val TITLE = "f:title"; const val PHOTO = "f:photo"; const val SERVINGS = "f:servings"; const val TIMES = "f:times"
    const val NOTES = "f:notes"; const val DESCRIPTION = "f:description"; const val INGREDIENTS = "f:ingredients"; const val DIRECTIONS = "f:directions"
    private const val HISTORY = 40
    /** How the name of something begins that was put aside while it was being written or looked over. */
    const val OPEN = "open-"

    /** A recipe that was brought in, as an unfinished one: with what the import check found, and what could not be placed. Its name follows the recipe, so a backup never holds it twice. */
    fun fromImport(d: ImportDraft, photo: String?, now: Long): RescueDraft {
        val src = if (d.source.isEmpty) OriginalSource(if (d.recipe.rawSource.isNullOrBlank()) SourceKind.NONE else SourceKind.TEXT, d.recipe.sourceUrl, emptyList(), d.recipe.rawSource.orEmpty(), now) else d.source
        return RescueDraft(
            // the raw text lives once, in the source, not in every undo step
            id = OPEN + d.recipe.id, recipe = d.recipe.copy(photo = photo ?: d.recipe.photo, rawSource = null), source = src.copy(text = src.text.take(300_000)),
            findings = d.warnings.filter { it.severity != Severity.INFO }.map { it.message } + d.unplaced.map { "Found in the original but not placed: $it" }, imageCandidates = d.imageCandidates, createdAt = now, updatedAt = now,
        )
    }

    private val bullet = Regex("""^[^\p{L}\p{Nd}(\[¼½¾⅓⅔⅛⅜⅝⅞]+""")
    private val stepNum = Regex("""^\s*(?:step\s*)?\d{1,2}\s*[.):]\s+(?=\S)|^\s*step\s*\d{1,2}\s*[.):\-–—]?\s*""", RegexOption.IGNORE_CASE)

    /** Changes the recipe and remembers the previous version for Undo. An edit that changes nothing leaves the history alone. */
    fun edit(s: RescueState, f: (Recipe) -> Recipe): RescueState {
        val next = f(s.recipe)
        if (next == s.recipe) return s
        return s.copy(draft = s.draft.copy(recipe = next, undo = (s.draft.undo + s.recipe).takeLast(HISTORY), redo = emptyList()))
    }

    fun undo(s: RescueState): RescueState {
        val prev = s.draft.undo.lastOrNull() ?: return s
        return s.copy(draft = s.draft.copy(recipe = prev, undo = s.draft.undo.dropLast(1), redo = (s.draft.redo + s.recipe).takeLast(HISTORY)), selection = emptySet())
    }

    fun redo(s: RescueState): RescueState {
        val next = s.draft.redo.lastOrNull() ?: return s
        return s.copy(draft = s.draft.copy(recipe = next, redo = s.draft.redo.dropLast(1), undo = (s.draft.undo + s.recipe).takeLast(HISTORY)), selection = emptySet())
    }

    /** One entry per non-empty line; list marks are removed, amounts and wording are untouched. */
    fun ingredientLines(text: String): List<String> = text.lines().map { bullet.replace(it.trim(), "").trim() }.filter { it.isNotEmpty() }

    /** One step per line or paragraph; a wrapped sentence is joined to the line above it, and "1." / "Step 2" marks are removed. */
    fun stepLines(text: String): List<String> {
        val out = mutableListOf<String>()
        var blankBefore = true
        val careless = text.trim().firstOrNull()?.isLowerCase() == true   // whoever begins the first step in small letters begins every step like that
        for (raw in text.lines()) {
            val t = raw.trim()
            if (t.isEmpty()) { blankBefore = true; continue }
            val marked = stepNum.containsMatchIn(t) || (bullet.containsMatchIn(t) && !t.first().isLetterOrDigit())
            val clean = stepNum.replace(bullet.replace(t, ""), "").trim()
            if (clean.isEmpty()) continue
            val prev = out.lastOrNull()
            if (prev != null && !marked && !blankBefore && prev.last() !in ".!?:;" && clean.first().isLowerCase() && (!careless || prev.last() in ",(" || TextRecipeParser.stuck.containsMatchIn(prev.takeLast(60)))) out[out.lastIndex] = "$prev $clean"
            else out += clean
            blankBefore = false
        }
        return out
    }

    fun addIngredients(s: RescueState, text: String): RescueState {
        val lines = ingredientLines(text); if (lines.isEmpty()) return s
        return edit(s) { r -> r.copy(ingredients = r.ingredients + lines.map { Ingredient(text = it.trimEnd(':'), header = it.endsWith(":") && it.length < 50) }) }
    }

    fun addSteps(s: RescueState, text: String): RescueState {
        val lines = stepLines(text); if (lines.isEmpty()) return s
        return edit(s) { r -> r.copy(directions = r.directions + lines.map { Direction(text = it, timerSeconds = Durations.timerSeconds(it)) }) }
    }

    fun setTitle(s: RescueState, text: String) = edit(s) { it.copy(title = text.lines().firstOrNull { l -> l.isNotBlank() }?.trim().orEmpty().take(200)) }
    fun setDescription(s: RescueState, text: String) = edit(s) { it.copy(description = text.trim()) }
    fun addNotes(s: RescueState, text: String) = edit(s) { r -> r.copy(notes = listOf(r.notes, text.trim()).filter { it.isNotBlank() }.joinToString("\n")) }
    fun setNotes(s: RescueState, text: String) = edit(s) { it.copy(notes = text) }
    /** Reads the first whole number in the text ("Serves 6 to 8" gives 6). Text without a number changes nothing. */
    fun setServings(s: RescueState, text: String): RescueState { val n = Regex("""\d{1,3}""").find(text)?.value?.toIntOrNull()?.takeIf { it in 1..999 } ?: return s; return edit(s) { it.copy(servings = n) } }
    fun clearServings(s: RescueState) = edit(s) { it.copy(servings = null) }
    /** [which] is "prep", "cook" or "total". Accepts "45", "45 min", "1 hr 10 min", "PT1H". Text with no time in it changes nothing. */
    fun setTime(s: RescueState, which: String, text: String): RescueState {
        val t = text.trim()
        val m = (if (t.isEmpty()) null else t.toIntOrNull() ?: Durations.toMinutes(t) ?: Durations.looseMinutes(t))
        if (t.isNotEmpty() && m == null) return s
        return edit(s) { r -> when (which) { "prep" -> r.copy(prepMinutes = m); "cook" -> r.copy(cookMinutes = m); else -> r.copy(totalMinutes = m) } }
    }
    fun setPhoto(s: RescueState, name: String?) = edit(s) { it.copy(photo = name) }

    fun editIngredient(s: RescueState, id: String, text: String) = edit(s) { r -> r.copy(ingredients = r.ingredients.map { if (it.id == id) it.copy(text = text.trim()) else it }) }
    fun editStep(s: RescueState, id: String, text: String) = edit(s) { r -> r.copy(directions = r.directions.map { if (it.id == id) it.copy(text = text.trim(), timerSeconds = if (it.header) null else Durations.timerSeconds(text)) else it }) }
    /** Enter inside a line: the text before the cursor stays, the text after becomes a new line of the same kind right below ([newId]). One edit, so one Undo puts it back. */
    fun splitLine(s: RescueState, id: String, before: String, after: String, newId: String): RescueState {
        val b = before.replace(Regex("""\s*\n\s*"""), " ").trim(); val a = after.replace(Regex("""\s*\n\s*"""), " ").trim()
        return edit(s) { r ->
            val ii = r.ingredients.indexOfFirst { it.id == id }; val di = r.directions.indexOfFirst { it.id == id }
            when {
                ii >= 0 -> { val l = r.ingredients.toMutableList(); l[ii] = l[ii].copy(text = b); l.add(ii + 1, Ingredient(id = newId, text = a)); r.copy(ingredients = l) }
                di >= 0 -> { val l = r.directions.toMutableList(); l[di] = l[di].copy(text = b, timerSeconds = if (l[di].header) null else Durations.timerSeconds(b)); l.add(di + 1, Direction(id = newId, text = a, timerSeconds = Durations.timerSeconds(a))); r.copy(directions = l) }
                else -> r
            }
        }
    }

    /** What a join produced: the new state, the line that now holds the joined text, and where the join is inside it (for the cursor). */
    data class Joined(val state: RescueState, val prevId: String, val caret: Int)

    /** Backspace at the very start of a line: the line (with the text now in its box, [cur]) joins the end of the line above, one space between
     *  (none when the line above is empty or ends in a space or hyphen). One Undo splits it again. Headings never join and the first line has nothing above it. */
    fun joinPrev(s: RescueState, id: String, cur: String): Joined? {
        val c = cur.replace(Regex("""\s*\n\s*"""), " ").trim()
        val r = s.recipe
        val ii = r.ingredients.indexOfFirst { it.id == id }
        if (ii >= 0) {
            if (ii == 0 || r.ingredients[ii].header || r.ingredients[ii - 1].header) return null
            val prev = r.ingredients[ii - 1]; val sep = if (prev.text.isEmpty() || c.isEmpty() || Regex("""[\s-]$""").containsMatchIn(prev.text)) "" else " "
            val next = edit(s) { x -> val l = x.ingredients.toMutableList(); l[ii - 1] = prev.copy(text = prev.text + sep + c); l.removeAt(ii); x.copy(ingredients = l) }
            return Joined(next.copy(selection = next.selection - id), prev.id, prev.text.length + sep.length)
        }
        val di = r.directions.indexOfFirst { it.id == id }
        if (di >= 0) {
            if (di == 0 || r.directions[di].header || r.directions[di - 1].header) return null
            val prev = r.directions[di - 1]; val sep = if (prev.text.isEmpty() || c.isEmpty() || Regex("""[\s-]$""").containsMatchIn(prev.text)) "" else " "
            val joined = prev.text + sep + c
            val next = edit(s) { x -> val l = x.directions.toMutableList(); l[di - 1] = prev.copy(text = joined, timerSeconds = Durations.timerSeconds(joined)); l.removeAt(di); x.copy(directions = l) }
            return Joined(next.copy(selection = next.selection - id), prev.id, prev.text.length + sep.length)
        }
        return null
    }
    fun toggleHeader(s: RescueState, id: String) = edit(s) { r -> r.copy(ingredients = r.ingredients.map { if (it.id == id) it.copy(header = !it.header) else it }, directions = r.directions.map { if (it.id == id) it.copy(header = !it.header, timerSeconds = null) else it }) }
    fun delete(s: RescueState, id: String) = edit(s) { r -> r.copy(ingredients = r.ingredients.filter { it.id != id }, directions = r.directions.filter { it.id != id }) }.let { it.copy(selection = it.selection - id) }
    fun move(s: RescueState, id: String, delta: Int) = edit(s) { r ->
        fun <T> shift(l: List<T>, i: Int): List<T> { val j = i + delta; if (i < 0 || j !in l.indices) return l; val m = l.toMutableList(); m.add(j, m.removeAt(i)); return m }
        r.copy(ingredients = shift(r.ingredients, r.ingredients.indexOfFirst { it.id == id }), directions = shift(r.directions, r.directions.indexOfFirst { it.id == id }))
    }

    // ---- selection ----
    fun startSelecting(s: RescueState) = s.copy(selecting = true)
    fun cancelSelection(s: RescueState) = s.copy(selecting = false, selection = emptySet())
    fun toggle(s: RescueState, id: String) = s.copy(selecting = true, selection = if (id in s.selection) s.selection - id else s.selection + id)
    fun selectAllIngredients(s: RescueState) = s.copy(selecting = true, selection = s.selection + s.recipe.ingredients.map { it.id })
    fun selectAllSteps(s: RescueState) = s.copy(selecting = true, selection = s.selection + s.recipe.directions.map { it.id })

    /** Removes exactly what is selected: lines by id, and whole fields by their field key. Everything else is kept. One Undo restores it. */
    fun removeSelected(s: RescueState): RescueState {
        if (s.selection.isEmpty()) return s
        val sel = s.selection
        return edit(s) { r -> r.copy(
            title = if (TITLE in sel) "" else r.title, photo = if (PHOTO in sel) null else r.photo, servings = if (SERVINGS in sel) null else r.servings,
            prepMinutes = if (TIMES in sel) null else r.prepMinutes, cookMinutes = if (TIMES in sel) null else r.cookMinutes, totalMinutes = if (TIMES in sel) null else r.totalMinutes,
            notes = if (NOTES in sel) "" else r.notes, description = if (DESCRIPTION in sel) "" else r.description,
            ingredients = r.ingredients.filter { it.id !in sel }, directions = r.directions.filter { it.id !in sel },
        ) }.copy(selection = emptySet(), selecting = false)
    }

    /**
     * Puts new text where the selected lines were. Selected ingredients are replaced by ingredient lines, selected steps by steps;
     * when both kinds are selected each new line goes to the list it reads like. Unselected lines keep their place and order.
     */
    fun replaceSelected(s: RescueState, text: String): RescueState {
        val sel = s.selection
        val ingSel = s.recipe.ingredients.any { it.id in sel }; val dirSel = s.recipe.directions.any { it.id in sel }
        if (!ingSel && !dirSel) return s
        val newIng: List<String>; val newDir: List<String>
        when {
            ingSel && !dirSel -> { newIng = ingredientLines(text); newDir = emptyList() }
            dirSel && !ingSel -> { newIng = emptyList(); newDir = stepLines(text) }
            else -> { val all = ingredientLines(text); newIng = all.filter { PageScan.ingredientLike(it) }; newDir = stepLines(all.filter { !PageScan.ingredientLike(it) }.joinToString("\n\n")) }
        }
        return edit(s) { r ->
            fun <T> splice(list: List<T>, isSel: (T) -> Boolean, fresh: List<T>): List<T> {
                val at = list.indexOfFirst(isSel); if (at < 0) return list
                val kept = list.filterNot(isSel); val before = list.take(at).count { !isSel(it) }
                return kept.take(before) + fresh + kept.drop(before)
            }
            r.copy(ingredients = splice(r.ingredients, { it.id in sel }, newIng.map { Ingredient(text = it) }),
                directions = splice(r.directions, { it.id in sel }, newDir.map { Direction(text = it, timerSeconds = Durations.timerSeconds(it)) }))
        }.copy(selection = emptySet(), selecting = false)
    }

    /** Clears the editable fields for a badly damaged import. Fields named in [keep] stay; the original is never touched; one Undo brings it all back. */
    fun startFresh(s: RescueState, keep: Set<String>): RescueState = edit(s) { r -> r.copy(
        title = if (TITLE in keep) r.title else "", photo = if (PHOTO in keep) r.photo else null, servings = if (SERVINGS in keep) r.servings else null,
        prepMinutes = if (TIMES in keep) r.prepMinutes else null, cookMinutes = if (TIMES in keep) r.cookMinutes else null, totalMinutes = if (TIMES in keep) r.totalMinutes else null,
        notes = if (NOTES in keep) r.notes else "", description = if (DESCRIPTION in keep) r.description else "",
        ingredients = if (INGREDIENTS in keep) r.ingredients else emptyList(), directions = if (DIRECTIONS in keep) r.directions else emptyList(),
    ) }.copy(selection = emptySet(), selecting = false)

    /** What Smart Paste would do with a block of text. Nothing is changed until [applySmartPaste] is called with the user's confirmation. */
    class PastePlan(val title: String, val ingredients: List<Ingredient>, val directions: List<Direction>, val servings: Int?, val prep: Int?, val cook: Int?, val total: Int?, val notes: String, val leftover: List<String>) {
        val isEmpty: Boolean get() = title.isBlank() && ingredients.isEmpty() && directions.isEmpty() && servings == null && prep == null && cook == null && total == null && notes.isBlank()
    }

    fun planSmartPaste(text: String): PastePlan {
        val d = TextRecipeParser.parse(text); val r = d.recipe
        val looksLikeList = text.lines().count { it.isNotBlank() }.let { n -> n > 0 && r.ingredients.count { !it.header } + r.directions.count { !it.header } >= n - 1 }
        return PastePlan(if (looksLikeList && r.ingredients.isEmpty() && r.directions.size <= 1) "" else r.title, r.ingredients, r.directions, r.servings, r.prepMinutes, r.cookMinutes, r.totalMinutes, r.notes, d.unplaced)
    }

    /** Adds the planned lines to the lists and fills only fields that are still empty: nothing already in the recipe is overwritten. */
    fun applySmartPaste(s: RescueState, p: PastePlan): RescueState = edit(s) { r -> r.copy(
        title = r.title.ifBlank { p.title }, servings = r.servings ?: p.servings, prepMinutes = r.prepMinutes ?: p.prep, cookMinutes = r.cookMinutes ?: p.cook, totalMinutes = r.totalMinutes ?: p.total,
        ingredients = r.ingredients + p.ingredients.map { it.copy(id = newId(), checked = false) }, directions = r.directions + p.directions.map { it.copy(id = newId()) },
        notes = listOf(r.notes, p.notes).filter { it.isNotBlank() }.joinToString("\n"),
    ) }

    // ---- a recipe that is in the collection already ----
    /** What a saved recipe can be compared with: its original, or at least the text it was read from. */
    fun sourceOf(r: Recipe, kept: RecipeOriginal?, now: Long): OriginalSource = kept?.source?.takeIf { !it.isEmpty }
        ?: OriginalSource(if (r.rawSource.isNullOrBlank()) SourceKind.NONE else SourceKind.TEXT, r.sourceUrl, emptyList(), r.rawSource.orEmpty(), now)

    /** An edit that was put aside in the editor knows nothing of the recipe's original. It gets it here: to compare with, and so that saving does not cut the card off from its recipe. */
    fun withOriginal(d: RescueDraft, kept: RecipeOriginal?, now: Long): RescueDraft =
        if (d.recipeId == null || !d.source.isEmpty) d else d.copy(source = sourceOf(d.recipe, kept, now), helpNotes = d.helpNotes.ifEmpty { kept?.helpNotes.orEmpty() })

    /**
     * The finished work [r], put onto the saved recipe as it is [now]. Work can lie unfinished for weeks, and what came to the recipe meanwhile is not undone by it: the heart and the stars,
     * the story with its photos and memories, the ticks. Only what the page shows is written, and with [all] also what else the editor can change.
     */
    fun onto(now: Recipe, r: Recipe, all: Boolean): Recipe {
        val ticks = now.ingredients.associate { it.id to it.checked }
        val done = now.copy(title = r.title, description = r.description, notes = r.notes, photo = r.photo, servings = r.servings, prepMinutes = r.prepMinutes, cookMinutes = r.cookMinutes, totalMinutes = r.totalMinutes,
            ingredients = r.ingredients.map { it.copy(checked = ticks[it.id] ?: it.checked) }, directions = r.directions, sourceUrl = now.sourceUrl ?: r.sourceUrl, rawSource = r.rawSource ?: now.rawSource)
        return if (!all) done else done.copy(sourceUrl = r.sourceUrl, sourceName = r.sourceName, cuisine = r.cuisine, categoryIds = r.categoryIds,
            family = (now.family ?: FamilyStory()).copy(from = r.family?.from.orEmpty()).takeIf { !it.isEmpty })
    }

    /** The original as it was worked on in [d], with what came to the recipe's own ([kept]) meanwhile: a card or another page that was added, and questions that were answered. */
    fun originalOf(d: RescueDraft, kept: RecipeOriginal?): Pair<OriginalSource, List<HelpNote>> {
        val mine = d.source; val theirs = kept?.source ?: OriginalSource(); val new = theirs.files.filter { it !in mine.files }
        val source = when {
            mine.isEmpty || (new.isNotEmpty() && mine.files.isEmpty()) -> theirs.takeIf { !it.isEmpty } ?: mine
            new.isNotEmpty() && mine.kind == SourceKind.IMAGE && theirs.kind == SourceKind.IMAGE -> {
                val straight = mine.files.indices.map { mine.cleaned.getOrNull(it).orEmpty() } + new.map { theirs.cleaned.getOrNull(theirs.files.indexOf(it)).orEmpty() }
                mine.copy(files = mine.files + new, cleaned = if (straight.all { it.isBlank() }) emptyList() else straight)
            }
            else -> mine
        }
        val answered = kept?.helpNotes.orEmpty().filter { it.resolved }.map { it.id }.toSet()
        return source to d.helpNotes.map { if (it.id in answered) it.copy(resolved = true) else it }
    }

    // ---- questions for the family ----
    fun addHelp(s: RescueState, target: String, text: String, page: Int = 0, x: Float? = null, y: Float? = null): RescueState =
        if (text.isBlank()) s else s.copy(draft = s.draft.copy(helpNotes = s.draft.helpNotes + HelpNote(target = target, text = text.trim(), page = page, x = x, y = y)))
    fun resolveHelp(s: RescueState, id: String, resolved: Boolean = true) = s.copy(draft = s.draft.copy(helpNotes = s.draft.helpNotes.map { if (it.id == id) it.copy(resolved = resolved) else it }))
    fun editHelp(s: RescueState, id: String, text: String) = s.copy(draft = s.draft.copy(helpNotes = s.draft.helpNotes.map { if (it.id == id) it.copy(text = text.trim()) else it }))
    fun deleteHelp(s: RescueState, id: String) = s.copy(draft = s.draft.copy(helpNotes = s.draft.helpNotes.filter { it.id != id }))
    fun helpFor(s: RescueState, target: String) = s.draft.helpNotes.filter { it.target == target && !it.resolved }

    /** What still stands between this draft and a saved recipe. Empty means it can be saved. */
    fun problems(r: Recipe): List<String> = buildList {
        if (r.title.isBlank()) add("Add a title before saving.")
        if (r.ingredients.none { !it.header && it.text.isNotBlank() } && r.directions.none { !it.header && it.text.isNotBlank() }) add("Add at least one ingredient or one direction before saving.")
    }

    /** The recipe as it will be saved: blank lines dropped, text trimmed. */
    fun cleaned(r: Recipe): Recipe = r.copy(title = r.title.trim(), ingredients = r.ingredients.filter { it.text.isNotBlank() }, directions = r.directions.filter { it.text.isNotBlank() })

    /** The readable text of a web page, one line per block, for the Text view of the original. Menus, scripts and forms are left out. */
    fun pageText(html: String, maxLines: Int = 1500): String = runCatching {
        val doc = org.jsoup.Jsoup.parse(html)
        doc.select("script, style, noscript, template, svg, iframe, nav, form, footer, header nav, select, button").remove()
        val out = ArrayList<String>()
        for (el in doc.select("h1, h2, h3, h4, h5, h6, li, p, td, dt, dd, blockquote")) {
            if (el.select("li, p").isNotEmpty() && el.tagName() !in setOf("li", "p")) continue
            if (el.tagName() == "li" && el.select("li").size > 1) continue
            val t = PageScan.text(el)
            if (t.length >= 2 && out.lastOrNull() != t) out += t
            if (out.size >= maxLines) break
        }
        out.joinToString("\n")
    }.getOrDefault("")
}
