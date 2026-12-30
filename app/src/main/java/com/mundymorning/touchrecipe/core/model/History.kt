package com.mundymorning.touchrecipe.core.model

import kotlinx.serialization.Serializable

/** Why an earlier version was kept. Stored by name. */
enum class Kept { EDITED, REPLACED, DELETED }

/** What travels with a kept version besides the recipe itself. */
@Serializable
data class KeptExtra(
    /** For a deleted recipe: its places on the meal plan, so bringing it back puts them back too. */
    val meals: List<MealEntry> = emptyList(),
    /** Set only when part of the stored row could not be read: the exact stored text, so nothing is lost. */
    val unreadable: Map<String, String> = emptyMap(),
)

/** An earlier version of a recipe, or a deleted recipe, kept on this phone until the person removes it. */
data class KeptVersion(val id: String, val recipeId: String, val kind: Kept, val at: Long, val title: String, val photo: String?, val recipe: Recipe, val extra: KeptExtra = KeptExtra())

/** A countdown that belongs to one step of the recipe being cooked. */
@Serializable
data class StepTimer(val step: Int, val totalMs: Long, val remainingMs: Long, val endAtMs: Long? = null)

object RecipeCompare {
    /** The recipe without the things that change while it is only being used: ticks, favorite, stars, dates. */
    internal fun bare(r: Recipe) = r.copy(
        ingredients = r.ingredients.map { it.copy(checked = false) }, favorite = false, rating = 0, createdAt = 0, updatedAt = 0, rawSource = null, categoryIds = emptyList(),
    )

    /** True when nothing a person wrote is different, so there is no earlier version worth keeping. */
    fun sameContent(a: Recipe, b: Recipe): Boolean = bare(a) == bare(b)

    /** A short, plain list of what differs, newest first in importance: used to explain a version or a received copy before anything is replaced. */
    fun differences(old: Recipe, new: Recipe): List<String> = differences(old, new, false)

    /** The same for a recipe someone sent, where neither copy is older: [mine] is what is here, [theirs] is what came. */
    fun betweenCopies(mine: Recipe, theirs: Recipe): List<String> = differences(mine, theirs, true)

    private fun differences(old: Recipe, new: Recipe, copies: Boolean): List<String> = buildList {
        fun lines(l: List<String>) = l.map { it.trim() }.filter { it.isNotEmpty() }
        fun changed(name: String, a: List<String>, b: List<String>) {
            val x = lines(a); val y = lines(b)
            if (x == y) return
            val added = y.count { it !in x }; val gone = x.count { it !in y }
            add("$name: " + when {
                added == 0 && gone == 0 -> if (copies) "in another order" else "new order"
                copies -> listOfNotNull("$added only in theirs".takeIf { added > 0 }, "$gone only in yours".takeIf { gone > 0 }).joinToString(", ")
                added > 0 && gone > 0 -> "$added new or changed, $gone taken out"
                added > 0 -> "$added added"
                else -> "$gone taken out"
            })
        }
        if (old.title.trim() != new.title.trim()) add(if (copies) "Title: yours is “${old.title.trim()}”, theirs “${new.title.trim()}”" else "Title: “${old.title.trim()}” is now “${new.title.trim()}”")
        changed("Ingredients", old.ingredients.map { it.text }, new.ingredients.map { it.text })
        changed("Directions", old.directions.map { it.text }, new.directions.map { it.text })
        if (old.servings != new.servings) add(if (copies) "Servings: ${old.servings ?: "not set"} in yours, ${new.servings ?: "not set"} in theirs" else "Servings: ${old.servings ?: "not set"} is now ${new.servings ?: "not set"}")
        if (Triple(old.prepMinutes, old.cookMinutes, old.totalMinutes) != Triple(new.prepMinutes, new.cookMinutes, new.totalMinutes)) add("Times are different")
        if (old.photo != new.photo) add(when { old.photo == null -> if (copies) "Theirs has a photo" else "A photo was added"; new.photo == null -> if (copies) "Only yours has a photo" else "The photo was taken out"; else -> "The photo is different" })
        if (old.notes.trim() != new.notes.trim()) add(if (new.notes.isBlank()) (if (copies) "Only yours has notes" else "The notes were taken out") else if (copies && old.notes.isBlank()) "Theirs has notes" else "The notes are different")
        if (old.description.trim() != new.description.trim()) add("The description is different")
        val f = old.family?.takeIf { !it.isEmpty }; val g = new.family?.takeIf { !it.isEmpty }
        if (f != g) add(when { f == null -> if (copies) "Theirs has a family story" else "A family story was added"; g == null -> if (copies) "Only yours has a family story" else "The family story was taken out"; else -> "The family story is different" })
        if (old.cuisine.orEmpty().trim() != new.cuisine.orEmpty().trim() || old.sourceUrl != new.sourceUrl || old.sourceName != new.sourceName) add("The source or cuisine is different")
    }
}
