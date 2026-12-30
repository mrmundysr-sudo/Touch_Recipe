package com.mundymorning.touchrecipe.core.share

import com.mundymorning.touchrecipe.core.model.*
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Sending recipes from one Touch Recipe to another, on Android and iPhone alike: a `.touchrecipe` file is the ordinary backup file
 * (docs/BACKUP_FORMAT.md) holding only the chosen recipes, marked `kind: "share"`. Receiving never overwrites on its own.
 */
object RecipeShare {
    const val EXT = "touchrecipe"
    const val MIME = "application/x-touchrecipe"

    fun fileName(recipes: List<Recipe>, book: Cookbook? = null): String {
        val name = (book?.title?.ifBlank { null } ?: recipes.singleOrNull()?.title.orEmpty()).replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).trimEnd('-')
        return (if (book == null && recipes.size > 1) "${recipes.size}-recipes" else name.ifEmpty { "recipe" }) + ".$EXT"
    }

    /** What leaves the phone: without [story], the recipe goes alone and the family's story, photos and memories stay home. The sender's heart and ticks never go. */
    fun outgoing(r: Recipe, story: Boolean): Recipe = r.copy(favorite = false, family = r.family.takeIf { story }, ingredients = r.ingredients.map { it.copy(checked = false) })

    private fun norm(s: String?) = (s ?: "").lowercase().replace(Regex("\\s+"), " ").trim()
    private fun normUrl(u: String?) = norm(u).replace(Regex("^https?://(www\\.)?"), "").replace(Regex("[#?].*$"), "").trimEnd('/')
    private fun ingCount(r: Recipe) = r.ingredients.count { !it.header }

    /** The recipe already here that this incoming one duplicates, or null: same id, or same title and same source (same ingredient count when there is no source link). */
    fun findDuplicate(incoming: Recipe, existing: List<Recipe>): Recipe? {
        existing.firstOrNull { it.id == incoming.id }?.let { return it }
        val t = norm(incoming.title); if (t.isEmpty()) return null
        val u = normUrl(incoming.sourceUrl)
        return existing.firstOrNull { norm(it.title) == t && (if (u.isNotEmpty()) normUrl(it.sourceUrl) == u else normUrl(it.sourceUrl).isEmpty() && ingCount(it) == ingCount(incoming)) }
    }

    /** NEW: nothing like it here. SAME: already here, word for word. CHANGED: the same recipe, with differences. ALIKE: another recipe with the same name and source. */
    enum class State { NEW, SAME, CHANGED, ALIKE }
    enum class Choice { ADD, SKIP, COPY, REPLACE }

    data class Row(val recipe: Recipe, val mine: Recipe?, val state: State, val suggested: Choice, val differences: List<String> = emptyList())

    /** The words of a recipe, whatever its lines are called inside: two phones that imported the same page have the same words. */
    private fun words(r: Recipe) = listOf(r.title, r.description, r.notes, r.servings, r.prepMinutes, r.cookMinutes, r.totalMinutes, r.ingredients.map { it.text.trim() to it.header }, r.directions.map { it.text.trim() to it.header })

    /**
     * [untouched] says whether my copy is still exactly as it was once received. Only then is taking the sender's newer version suggested;
     * if I have changed mine, or never received it, keeping mine is.
     */
    fun classify(incoming: List<Recipe>, existing: List<Recipe>, untouched: (Recipe) -> Boolean = { false }): List<Row> = incoming.map { r ->
        val mine = findDuplicate(r, existing)
        when {
            mine == null -> Row(r, null, State.NEW, Choice.ADD)
            // a story sent without its photos, or a photo I took myself, is no reason to call it changed
            RecipeCompare.sameContent(arriving(r, mine), mine) || (mine.id != r.id && r.family == null && words(r) == words(mine)) -> Row(r, mine, State.SAME, Choice.SKIP)
            mine.id == r.id -> Row(r, mine, State.CHANGED, if (untouched(mine)) Choice.REPLACE else Choice.SKIP, RecipeCompare.betweenCopies(mine, arriving(r, mine)))
            else -> Row(r, mine, State.ALIKE, Choice.SKIP, RecipeCompare.betweenCopies(mine, arriving(r, mine)))
        }
    }

    /** Added under the sender's own id, so that when they send it again later, it is recognised instead of doubled. */
    fun asNew(r: Recipe, knownCategories: Set<String>) = r.copy(createdAt = 0, favorite = false, categoryIds = r.categoryIds.filter { it in knownCategories })

    /** Kept beside mine, as a recipe of its own. */
    fun asCopy(r: Recipe, knownCategories: Set<String>, from: String = "") = r.copy(
        id = newId(), createdAt = 0, favorite = false, title = r.title + if (from.isBlank()) " (shared)" else " (from ${from.trim()})", categoryIds = r.categoryIds.filter { it in knownCategories },
        ingredients = r.ingredients.map { it.copy(id = newId()) }, directions = r.directions.map { it.copy(id = newId()) },
    )

    /** What mine would become: their words, with everything that is mine alone (heart, stars, categories, my own memories and photos) kept. */
    fun arriving(r: Recipe, mine: Recipe): Recipe {
        val steps = mine.directions.filter { it.image != null }.associate { it.text.trim() to it.image }
        return r.copy(
            id = mine.id, createdAt = mine.createdAt, favorite = mine.favorite, rating = if (mine.rating > 0) mine.rating else r.rating, categoryIds = mine.categoryIds, photo = r.photo ?: mine.photo,
            rawSource = r.rawSource ?: mine.rawSource, variationOf = r.variationOf ?: mine.variationOf, variationOfTitle = r.variationOfTitle ?: mine.variationOfTitle,
            directions = r.directions.map { d -> if (d.image == null) d.copy(image = steps[d.text.trim()]) else d }, family = together(r.family, mine.family),
        )
    }

    /** Their story, and what only I have of it: nobody's memory of a dish is lost because someone else wrote theirs down. */
    fun together(theirs: FamilyStory?, mine: FamilyStory?): FamilyStory? {
        if (theirs == null || theirs.isEmpty) return mine; if (mine == null || mine.isEmpty) return theirs
        val known = theirs.photos.map { it.file }.toSet(); val told = theirs.memories.map { it.id }.toSet()
        return theirs.copy(
            from = theirs.from.ifBlank { mine.from }, since = theirs.since.ifBlank { mine.since }, place = theirs.place.ifBlank { mine.place }, occasion = theirs.occasion.ifBlank { mine.occasion }, story = theirs.story.ifBlank { mine.story },
            photos = theirs.photos + mine.photos.filter { it.file !in known }, memories = theirs.memories + mine.memories.filter { it.id !in told },
        )
    }

    private val plain = Json { encodeDefaults = false }
    /** A short mark of what a recipe says, to tell later whether it was changed since it arrived. */
    fun mark(r: Recipe): String = MessageDigest.getInstance("SHA-256").digest(plain.encodeToString(Recipe.serializer(), RecipeCompare.bare(r)).toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
}
