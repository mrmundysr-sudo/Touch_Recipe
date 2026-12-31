package com.mundymorning.touchrecipe.core.search

import com.mundymorning.touchrecipe.core.model.Category
import com.mundymorning.touchrecipe.core.model.Recipe

enum class Sort(val label: String) {
    RECENT("Recently added"), TITLE("Title A–Z"), QUICKEST("Quickest first"), FAVORITES("Favorites first"), OLDEST("Oldest first"), TOP_RATED("Top rated")
}

object RecipeSearch {
    /** Every word must match somewhere in: title, ingredients, categories, source, cuisine, description or notes. */
    fun filter(recipes: List<Recipe>, categories: List<Category>, query: String, categoryId: String?, favoritesOnly: Boolean, sort: Sort, familyOnly: Boolean = false): List<Recipe> {
        val names = categories.associate { it.id to SearchWords.plain(it.name) }; val words = SearchWords.of(query)
        val filtered = recipes.filter { r ->
            (!favoritesOnly || r.favorite) && (!familyOnly || r.family?.isEmpty == false) && (categoryId == null || categoryId in r.categoryIds) &&
                (words.isEmpty() || SearchWords.allIn(if (r.categoryIds.isEmpty() || names.isEmpty()) r.searchText else r.searchText + r.categoryIds.mapNotNull { names[it] }.joinToString("\n"), words))
        }
        return when (sort) {
            Sort.RECENT -> filtered.sortedByDescending { it.createdAt }
            Sort.OLDEST -> filtered.sortedBy { it.createdAt }
            Sort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            Sort.QUICKEST -> filtered.sortedWith(compareBy<Recipe> { it.effectiveTotal ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
            Sort.TOP_RATED -> filtered.sortedWith(compareByDescending<Recipe> { it.rating }.thenBy { it.title.lowercase() })
            Sort.FAVORITES -> filtered.sortedWith(compareByDescending<Recipe> { it.favorite }.thenBy { it.title.lowercase() })
        }
    }
}
