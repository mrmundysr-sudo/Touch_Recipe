package com.mundymorning.touchrecipe.core.planner

import com.mundymorning.touchrecipe.core.categories.CategoryCatalog
import com.mundymorning.touchrecipe.core.model.DayNote
import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.model.MenuItem
import com.mundymorning.touchrecipe.core.model.Recipe
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

enum class MealSlot(val label: String) {
    BREAKFAST("Breakfast"), LUNCH("Lunch"), DINNER("Dinner"), SNACK("Snacks");
    companion object { fun of(name: String) = entries.firstOrNull { it.name == name } ?: DINNER }
}

enum class Course(val label: String) {
    MAIN("Main"), SIDE("Side"), STARTER("Starter"), DESSERT("Dessert"), DRINK("Drink"), EXTRA("Extra");
    companion object { fun of(name: String) = entries.firstOrNull { it.name == name } }
}

/** Planner rules with no Android or database code, so they can be tested directly. */
object Meals {
    private fun id(name: String) = CategoryCatalog.idFor(name)
    private val sides = setOf(id("Side Dishes"), id("Salad"), id("Bread and Rolls"), id("Sauces, Dressings and Condiments"))
    private val desserts = setOf(id("Desserts"), id("Cakes and Cupcakes"), id("Cookies and Bars"), id("Pies and Tarts"))
    private val breakfast = setOf(id("Breakfast"), id("Brunch"))
    private val mains = setOf(id("Main Dishes"), id("Dinner"), id("Lunch"))

    /** The course a recipe most likely is, from its categories. A recipe marked as a main dish stays a main. */
    fun courseOf(r: Recipe): Course {
        val c = r.categoryIds.toSet()
        return when {
            id("Main Dishes") in c -> Course.MAIN
            c.any { it in desserts } -> Course.DESSERT
            id("Drinks") in c -> Course.DRINK
            c.any { it in sides } -> Course.SIDE
            id("Appetizers") in c -> Course.STARTER
            else -> Course.MAIN
        }
    }

    fun ordered(entries: List<MealEntry>): List<MealEntry> =
        entries.sortedWith(compareBy<MealEntry>({ it.date }, { MealSlot.of(it.slot).ordinal }, { it.position }, { it.id }))

    fun titleOf(e: MealEntry, recipes: Map<String, Recipe>): String =
        if (e.recipeId.isEmpty()) e.title else recipes[e.recipeId]?.title?.ifBlank { "Untitled recipe" } ?: e.title.ifBlank { "Deleted recipe" }

    /** Changes whenever what needs buying for these entries changes. */
    fun shoppingSignature(entries: List<MealEntry>): String = entries.filter { it.recipeId.isNotEmpty() && !it.leftover }
        .map { "${it.date}/${it.slot}/${it.recipeId}/${it.servings ?: 0}" }.sorted().joinToString("|")

    /** The plan of [week] as plain text, for sharing and printing. */
    fun planText(week: LocalDate, entries: List<MealEntry>, notes: List<DayNote>, recipes: Map<String, Recipe>): String = buildString {
        appendLine("Meal plan: ${Planner.rangeLabel(week)}")
        val byDate = ordered(entries).groupBy { it.date }
        val noteBy = notes.associate { it.date to it.text }
        Planner.days(week).forEach { day ->
            appendLine()
            appendLine("${Planner.dayLabel(day)} ${Planner.dateLabel(day)}")
            val meals = byDate[day.toString()].orEmpty()
            if (meals.isEmpty()) appendLine("  —")
            MealSlot.entries.forEach { slot ->
                val dishes = meals.filter { MealSlot.of(it.slot) == slot }
                if (dishes.isNotEmpty()) appendLine("  ${slot.label}: " + dishes.joinToString(", ") { e ->
                    titleOf(e, recipes) + if (e.leftover) " (leftovers)" else e.servings?.let { " ($it servings)" }.orEmpty()
                })
            }
            noteBy[day.toString()]?.takeIf { it.isNotBlank() }?.let { appendLine("  Note: $it") }
        }
    }

    private fun suits(r: Recipe, slot: MealSlot): Boolean {
        val c = r.categoryIds.toSet()
        if (courseOf(r) != Course.MAIN) return false
        return when (slot) {
            MealSlot.BREAKFAST -> c.any { it in breakfast }
            MealSlot.SNACK -> id("Snacks") in c
            else -> c.any { it in mains } || (c.none { it in breakfast } && id("Snacks") !in c)
        }
    }

    data class Suggestion(val date: LocalDate, val slot: MealSlot, val recipe: Recipe)

    /**
     * Picks a main dish for each empty meal. Favorites and well-rated recipes come up more often;
     * recipes in [recentIds] and ones already picked are used only when nothing else fits.
     */
    fun suggest(recipes: List<Recipe>, existing: List<MealEntry>, days: List<LocalDate>, slots: Set<MealSlot>,
                favoritesOnly: Boolean, recentIds: Set<String>, random: Random): List<Suggestion> {
        val filled = existing.map { it.date to MealSlot.of(it.slot) }.toSet()
        // How often each recipe is already on the plan, so repeats are spread out when there are few to choose from.
        val used = existing.groupingBy { it.recipeId }.eachCount().toMutableMap()
        val out = ArrayList<Suggestion>()
        for (day in days) for (slot in MealSlot.entries.filter { it in slots }) {
            if (day.toString() to slot in filled) continue
            val fitting = recipes.filter { suits(it, slot) && (!favoritesOnly || it.favorite) }
            val least = fitting.minOfOrNull { used[it.id] ?: 0 } ?: 0
            val fresh = fitting.filter { (used[it.id] ?: 0) == least }
            val pool = fresh.filter { it.id !in recentIds }.ifEmpty { fresh }
            if (pool.isEmpty()) continue
            val weights = pool.map { 1 + (if (it.favorite) 2 else 0) + (it.rating - 2).coerceAtLeast(0) }
            var pick = random.nextInt(weights.sum())
            val chosen = pool[weights.indexOfFirst { w -> pick -= w; pick < 0 }]
            used.merge(chosen.id, 1, Int::plus)
            out += Suggestion(day, slot, chosen)
        }
        return out
    }

    fun menuItems(week: LocalDate, entries: List<MealEntry>): List<MenuItem> = ordered(entries).mapNotNull { e ->
        val day = ChronoUnit.DAYS.between(week, LocalDate.parse(e.date)).toInt()
        if (day !in 0..6) null else MenuItem(day, e.slot, e.recipeId, e.title, e.course, e.servings)
    }

    /** Whole weeks covering [month]'s first to last day, starting on [first]. */
    fun monthGrid(month: java.time.YearMonth, first: java.time.DayOfWeek): List<LocalDate> {
        val start = Planner.weekStart(month.atDay(1), first)
        val end = Planner.weekStart(month.atEndOfMonth(), first).plusDays(6)
        return generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()
    }
}
