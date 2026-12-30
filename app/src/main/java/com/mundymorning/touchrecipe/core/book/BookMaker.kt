package com.mundymorning.touchrecipe.core.book

import com.mundymorning.touchrecipe.core.categories.CategoryCatalog
import com.mundymorning.touchrecipe.core.model.Cookbook
import com.mundymorning.touchrecipe.core.model.CookbookChapter
import com.mundymorning.touchrecipe.core.model.Recipe

/**
 * Puts a cookbook together from a library: which recipes, in which chapters, under which title. It is a first draft, made so that
 * nobody has to start with an empty book; everything in it can be changed. No Android here, so it can be tested directly.
 */
object BookMaker {
    enum class From(val label: String) { FAMILY("Our family recipes"), HEARTS("Our favorites"), ALL("Every recipe") }

    private class Kind(val title: String, categories: String, words: String) {
        val ids = categories.split('|').map(CategoryCatalog::idFor).toSet(); val says = Regex("(?i)\\b(?:$words)(?:s|es)?\\b")
    }
    /** In the order of the chapters. */
    private val kinds = listOf(
        Kind("Breakfast", "Breakfast|Brunch", "pancake|waffle|omelet|omelette|granola|oatmeal|porridge|french toast|frittata"),
        Kind("Starters and snacks", "Appetizers|Snacks", "dip|bruschetta|nacho|deviled egg|hummus|guacamole"),
        Kind("Soups and stews", "Soup and Stew", "soup|stew|chili|chowder|bisque|gumbo|broth"),
        Kind("Salads and sides", "Salad|Side Dishes", "salad|slaw|coleslaw|mashed potato|green bean|stuffing"),
        Kind("Main dishes", "Main Dishes|Dinner|Lunch", "pot pie|shepherd’?'?s pie|cottage pie|meat ?loaf|(?:fish|crab|salmon|potato|corn|rice) cake"),
        Kind("Breads", "Bread and Rolls", "bread|dinner roll|biscuit|focaccia|bagel|muffin"),
        Kind("Cakes, cookies and sweets", "Desserts|Cakes and Cupcakes|Cookies and Bars|Pies and Tarts", "cake|cookie|brownie|pie|tart|pudding|cobbler|fudge|cheesecake|cupcake|ice cream|truffle|strudel"),
        Kind("Drinks", "Drinks", "lemonade|smoothie|punch|cocktail|cocoa|hot chocolate|iced tea|eggnog"),
        Kind("Sauces and preserves", "Sauces, Dressings and Condiments|Preserves and Pickles", "sauce|gravy|dressing|jam|jelly|pickle|relish|chutney|marinade"),
    )
    private val main = kinds.first { it.title == "Main dishes" }
    /** The most telling category first: a soup that is also a dinner stands with the soups. */
    private val telling = listOf("Drinks", "Sauces and preserves", "Breads", "Soups and stews", "Cakes, cookies and sweets", "Breakfast", "Salads and sides", "Starters and snacks", "Main dishes").map { t -> kinds.first { it.title == t } }

    /** The chapter a recipe belongs to: by its categories, or by its name when it has none that say. */
    fun chapterOf(r: Recipe): String = (telling.firstOrNull { k -> r.categoryIds.any { it in k.ids } } ?: main.takeIf { it.says.containsMatchIn(r.title) } ?: telling.firstOrNull { it.says.containsMatchIn(r.title) } ?: main).title

    fun pick(from: From, recipes: List<Recipe>): List<Recipe> = when (from) {
        From.FAMILY -> recipes.filter { it.family?.isEmpty == false }; From.HEARTS -> recipes.filter { it.favorite || it.rating >= 5 }; From.ALL -> recipes
    }

    fun titleFor(from: From, kitchen: String): String {
        val name = kitchen.trim()
        return when {
            name.isEmpty() -> when (from) { From.FAMILY -> "Our Family Recipes"; From.HEARTS -> "Our Favorite Recipes"; From.ALL -> "Our Family Cookbook" }
            name.endsWith("kitchen", true) || name.endsWith("family", true) -> "$name Cookbook"
            else -> "$name’s Kitchen"
        }
    }

    /** A book of [chosen], ready to look at. A handful of recipes needs no chapters. */
    fun draft(chosen: List<Recipe>, title: String): Cookbook {
        val sorted = chosen.distinctBy { it.id }.sortedBy { it.title.trim().lowercase() }; val by = sorted.groupBy(::chapterOf)
        val chapters = if (sorted.size < 7 || by.size < 2) listOf(CookbookChapter(recipeIds = sorted.map { it.id })) else kinds.mapNotNull { k -> by[k.title]?.let { l -> CookbookChapter(title = k.title, recipeIds = l.map { it.id }) } }
        return Cookbook(title = title, subtitle = years(sorted), cover = cover(sorted), chapters = chapters)
    }

    /** "Recipes since 1938", when the family's own notes say how far back they go. */
    private fun years(recipes: List<Recipe>): String {
        val old = recipes.mapNotNull { r -> Regex("\\b(1[89]\\d\\d|20\\d\\d)\\b").find(r.family?.since.orEmpty())?.value?.toInt() }.minOrNull() ?: return ""
        return "Recipes since $old"
    }

    /** The picture people would choose: a dish they love, or one with a story. */
    private fun cover(recipes: List<Recipe>): String? = recipes.filter { it.photo != null }.maxByOrNull { (if (it.favorite) 3 else 0) + it.rating + (if (it.family?.isEmpty == false) 2 else 0) }?.photo

    /** Adds recipes where they fit: beside others of their kind, or in a chapter of their own. What is in the book already stays where it is. */
    fun add(book: Cookbook, recipes: List<Recipe>, library: Map<String, Recipe>): Cookbook = recipes.filter { it.id !in book.recipeIds }.sortedBy { it.title.lowercase() }.fold(book) { b, r ->
        val kind = chapterOf(r); val only = b.chapters.singleOrNull()
        val at = when {
            b.chapters.isEmpty() -> null
            only != null && only.title.isBlank() -> only
            else -> b.chapters.firstOrNull { it.title.equals(kind, true) } ?: b.chapters.map { ch -> ch to ch.recipeIds.count { id -> library[id]?.let(::chapterOf) == kind } }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        }
        if (at == null) b.copy(chapters = b.chapters + CookbookChapter(title = if (b.chapters.isEmpty()) "" else kind, recipeIds = listOf(r.id)))
        else b.copy(chapters = b.chapters.map { if (it.id == at.id) it.copy(recipeIds = it.recipeIds + r.id) else it })
    }

    fun without(book: Cookbook, recipeId: String) = book.copy(chapters = book.chapters.map { it.copy(recipeIds = it.recipeIds - recipeId) })
    fun intoChapter(book: Cookbook, recipeId: String, chapterId: String) = without(book, recipeId).let { b -> b.copy(chapters = b.chapters.map { if (it.id == chapterId) it.copy(recipeIds = it.recipeIds + recipeId) else it }) }
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> = if (from !in list.indices || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }
}
