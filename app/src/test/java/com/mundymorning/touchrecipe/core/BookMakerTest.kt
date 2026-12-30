package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.book.BookMaker
import com.mundymorning.touchrecipe.core.categories.CategoryCatalog
import com.mundymorning.touchrecipe.core.kitchen.Counter
import com.mundymorning.touchrecipe.core.kitchen.CounterFacts
import com.mundymorning.touchrecipe.core.kitchen.CounterNote
import com.mundymorning.touchrecipe.core.model.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class BookMakerTest {
    private fun r(title: String, vararg cats: String, family: FamilyStory? = null, favorite: Boolean = false) = Recipe(id = title, title = title, categoryIds = cats.map(CategoryCatalog::idFor), family = family, favorite = favorite, photo = if (favorite) "$title.jpg" else null)

    @Test fun aRecipeFindsItsChapter() {
        val by = listOf(
            r("Sunday Pot Roast", "Dinner") to "Main dishes", r("Leek Soup", "Dinner", "Soup and Stew") to "Soups and stews", r("Apple Pie", "Desserts") to "Cakes, cookies and sweets",
            r("Chicken Pot Pie") to "Main dishes", r("Grandma’s Pumpkin Pie") to "Cakes, cookies and sweets", r("Meatloaf") to "Main dishes", r("Crab Cakes") to "Main dishes", r("Banana Bread") to "Breads",
            r("Buttermilk Pancakes") to "Breakfast", r("Potato Salad") to "Salads and sides", r("Beef Chili") to "Soups and stews", r("Strawberry Jam") to "Sauces and preserves", r("Something Else") to "Main dishes",
            r("Mulled Cider", "Drinks") to "Drinks", r("Shepherd's Pie") to "Main dishes",
        )
        by.forEach { (recipe, chapter) -> assertEquals(recipe.title, chapter, BookMaker.chapterOf(recipe)) }
    }

    @Test fun aDraftHasEveryRecipeOnceInAGoodOrder() {
        val all = listOf(r("Waffles", "Breakfast"), r("Tomato Soup", "Soup and Stew"), r("Roast", "Dinner", favorite = true), r("Meatballs", "Dinner", family = FamilyStory(from = "Nonna", since = "around 1938")), r("Lemon Tart", "Desserts"), r("Fudge"), r("Iced Tea", "Drinks"), r("Rye Bread"))
        val b = BookMaker.draft(all, "Ours")
        assertEquals(listOf("Breakfast", "Soups and stews", "Main dishes", "Breads", "Cakes, cookies and sweets", "Drinks"), b.chapters.map { it.title })
        assertEquals(all.map { it.id }.sorted(), b.recipeIds.sorted()); assertEquals(listOf("Meatballs", "Roast"), b.chapters[2].recipeIds); assertEquals("Recipes since 1938", b.subtitle); assertEquals("Roast.jpg", b.cover)
        assertEquals("a handful needs no chapters", listOf(""), BookMaker.draft(all.take(4), "Few").chapters.map { it.title })
        assertEquals(listOf("Meatballs"), BookMaker.pick(BookMaker.From.FAMILY, all).map { it.id }); assertEquals(listOf("Roast"), BookMaker.pick(BookMaker.From.HEARTS, all).map { it.id })
    }

    @Test fun addingKeepsWhatIsThere() {
        val all = listOf(r("Waffles", "Breakfast"), r("Tomato Soup", "Soup and Stew"), r("Roast", "Dinner"), r("Stew", "Dinner"), r("Tart", "Desserts"), r("Fudge"), r("Rye Bread")).associateBy { it.id }; val b = BookMaker.draft(all.values.toList(), "Ours")
        val mine = b.copy(chapters = b.chapters.map { if (it.title == "Cakes, cookies and sweets") it.copy(title = "Aunt June’s table") else it })
        val more = BookMaker.add(mine, listOf(r("Brownies", "Desserts"), r("Punch", "Drinks"), all.getValue("Roast")), all)
        assertEquals("beside others of its kind, whatever the chapter is called", listOf("Fudge", "Tart", "Brownies"), more.chapters.first { it.title == "Aunt June’s table" }.recipeIds)
        assertEquals("a kind that is new gets a chapter", listOf("Punch"), more.chapters.last().recipeIds); assertEquals("Drinks", more.chapters.last().title); assertEquals(1, more.recipeIds.count { it == "Roast" }); assertEquals(9, more.recipeIds.size)
        val out = BookMaker.without(more, "Roast"); assertFalse("Roast" in out.recipeIds)
        val moved = BookMaker.intoChapter(more, "Punch", more.chapters.first().id); assertTrue("Punch" in moved.chapters.first().recipeIds); assertEquals(1, moved.recipeIds.count { it == "Punch" })
        assertEquals(listOf("b", "a", "c"), BookMaker.moved(listOf("a", "b", "c"), 0, 1)); assertEquals(listOf("a", "b"), BookMaker.moved(listOf("a", "b"), 1, 2))
    }

    @Test fun titlesReadWell() {
        assertEquals("Our Family Cookbook", BookMaker.titleFor(BookMaker.From.ALL, " ")); assertEquals("Rose’s Kitchen", BookMaker.titleFor(BookMaker.From.ALL, "Rose")); assertEquals("The Miller Family Cookbook", BookMaker.titleFor(BookMaker.From.FAMILY, "The Miller Family"))
        assertEquals("Our Favorite Recipes", BookMaker.titleFor(BookMaker.From.HEARTS, ""))
    }

    @Test fun theCounterMentionsABookOnlyWhenThereIsOneToMake() {
        val lots = (1..12).map { Recipe(id = "$it", title = "Dish $it") }
        fun note(books: Int?, recipes: List<Recipe> = lots, day: LocalDate = LocalDate.of(2027, 2, 2)) = Counter.choose(CounterFacts(day.atTime(16, 0), recipes, books = books))
        assertEquals(CounterNote.Kind.BOOK, note(0)?.kind); assertNull("there is a book already", note(1)); assertNull("not known yet", note(null)); assertNull("too few", note(0, lots.take(11)))
        assertEquals("Mother’s Day is in 23 days", note(0, day = LocalDate.of(2027, 4, 16))?.lead)
    }
}
