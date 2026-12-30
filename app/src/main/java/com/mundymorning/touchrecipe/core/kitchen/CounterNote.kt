package com.mundymorning.touchrecipe.core.kitchen

import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.model.Memory
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * The slip of paper on the kitchen counter: the one thing most worth knowing when the app is opened. There is at most
 * one, it can be put away, and most days it simply says what is for dinner.
 */
data class CounterNote(
    val kind: Kind,
    /** What it is about; putting a slip away hides this one, not the next. */
    val key: String,
    /** A few handwritten words: "Tonight". */
    val lead: String,
    val title: String,
    val detail: String = "",
    val recipeId: String? = null,
    val query: String? = null,
) {
    enum class Kind { COOKING, COPIED, WRITING, CHECKING, BACKUP, MEAL, MEMORY, HOLIDAY, BOOK }
}

/** Everything the slip is chosen from. */
data class CounterFacts(
    val now: LocalDateTime,
    val recipes: List<Recipe> = emptyList(),
    /** Today's plan. */
    val meals: List<MealEntry> = emptyList(),
    /** When a web address was copied, if that was just now. */
    val copiedAt: Long? = null,
    val cookingId: String? = null,
    val cookingStep: Int = 0,
    /** The recipe being written, when there is one that was not saved. */
    val writing: Recipe? = null,
    /** An imported recipe that still waits to be looked over. */
    val checking: Recipe? = null,
    /** Recipes changed since the last backup, and the day of that backup (null: never). */
    val unsaved: Int = 0,
    val backedUp: LocalDate? = null,
    val firstRecipe: LocalDate? = null,
    val country: String = "US",
    /** Family cookbooks begun; null while nobody has looked. */
    val books: Int? = null,
    val hidden: (CounterNote) -> Boolean = { false },
)

object Counter {
    fun choose(f: CounterFacts): CounterNote? = sequence {
        cooking(f)?.let { yield(it) }
        f.copiedAt?.let { yield(CounterNote(CounterNote.Kind.COPIED, "copied:$it", "You copied a web address", "Bring in its recipe?", "")) }
        f.writing?.let { yield(CounterNote(CounterNote.Kind.WRITING, "writing:${it.id}", "Not saved yet", it.title.ifBlank { "A recipe without a name" }, "Carry on writing")) }
        f.checking?.let { yield(CounterNote(CounterNote.Kind.CHECKING, "checking:${it.id}", "Just brought in", it.title.ifBlank { "A new recipe" }, "Look it over and save it")) }
        backup(f)?.let { yield(it) }
        meal(f)?.let { yield(it) }
        memory(f)?.let { yield(it) }
        holiday(f)?.let { yield(it) }
        book(f)?.let { yield(it) }
    }.firstOrNull { !f.hidden(it) }

    private fun cooking(f: CounterFacts): CounterNote? {
        val r = f.recipes.firstOrNull { it.id == f.cookingId } ?: return null
        val steps = r.directions.count { !it.header }
        return CounterNote(CounterNote.Kind.COOKING, "cooking:${r.id}", "On the stove", r.title.ifBlank { "Untitled recipe" }, if (steps > 0) "Step ${(f.cookingStep + 1).coerceIn(1, steps)} of $steps" else "", r.id)
    }

    /** Only once there is something to lose, and only while it is not in any backup. */
    private fun backup(f: CounterFacts): CounterNote? {
        val since = f.backedUp ?: f.firstRecipe ?: return null
        val days = ChronoUnit.DAYS.between(since, f.now.toLocalDate())
        val due = if (f.backedUp == null) f.unsaved >= 8 && days >= 2 else f.unsaved >= 8 && days >= 14 || f.unsaved >= 1 && days >= 60
        if (!due) return null
        return CounterNote(CounterNote.Kind.BACKUP, "backup", "Keep them safe", if (f.unsaved == 1) "1 recipe is not in a backup" else "${f.unsaved} recipes are not in a backup", "Make a copy now")
    }

    /** The next meal of today that is planned and not cooked yet. */
    private fun meal(f: CounterFacts): CounterNote? {
        val today = f.now.toLocalDate().toString(); val hour = f.now.hour
        val from = when { hour < 10 -> MealSlot.BREAKFAST; hour < 14 -> MealSlot.LUNCH; else -> MealSlot.DINNER }
        val byId = f.recipes.associateBy { it.id }
        val open = Meals.ordered(f.meals.filter { it.date == today && !it.cooked && (it.recipeId.isEmpty() || it.recipeId in byId) })
        val slot = MealSlot.entries.filter { it >= from && it != MealSlot.SNACK }.firstOrNull { s -> open.any { it.slot == s.name } } ?: return null
        val dishes = open.filter { it.slot == slot.name }; val first = dishes.first(); val r = byId[first.recipeId]
        val more = when (dishes.size) { 1 -> null; 2 -> "with ${Meals.titleOf(dishes[1], byId)}"; else -> "and ${dishes.size - 1} more" }
        val time = r?.effectiveTotal?.takeIf { it > 0 }?.let { "takes ${duration(it)}" }
        val lead = when (slot) { MealSlot.BREAKFAST -> "For breakfast"; MealSlot.LUNCH -> "For lunch"; else -> "Tonight" }
        return CounterNote(CounterNote.Kind.MEAL, "meal:$today:${slot.name}", lead, Meals.titleOf(first, byId), listOfNotNull(more, time).joinToString(", ").replaceFirstChar { it.uppercase() }, r?.id)
    }

    /** "Three years ago today": something written down on this day of an earlier year. */
    private fun memory(f: CounterFacts): CounterNote? {
        val today = f.now.toLocalDate()
        val found = f.recipes.flatMap { r -> r.family?.memories.orEmpty().mapNotNull { m -> dayOf(m)?.takeIf { sameDay(it, today) && it.year < today.year }?.let { Triple(r, m, it) } } }
        val (r, m, day) = found.maxByOrNull { it.third } ?: return null
        val years = today.year - day.year
        return CounterNote(CounterNote.Kind.MEMORY, "memory:${m.id}:$today", if (years == 1) "A year ago today" else "$years years ago today", r.title.ifBlank { "Untitled recipe" }, m.text.trim().lineSequence().firstOrNull().orEmpty(), r.id)
    }

    private fun dayOf(m: Memory) = runCatching { LocalDate.parse(m.date) }.getOrNull()
    private fun sameDay(a: LocalDate, b: LocalDate) = a.month == b.month && (a.dayOfMonth == b.dayOfMonth || a.dayOfMonth == 29 && a.monthValue == 2 && b.dayOfMonth == 28 && !b.isLeapYear)

    /** A holiday within ten days that the family's own recipes speak of. */
    private fun holiday(f: CounterFacts): CounterNote? {
        val today = f.now.toLocalDate()
        for ((h, day) in Holiday.soon(today, 10, f.country)) {
            val mine = holidayRecipes(h, f.recipes); if (mine.isEmpty()) continue
            val days = ChronoUnit.DAYS.between(today, day).toInt()
            val name = h.label.replaceFirstChar { it.uppercase() }
            val lead = when (days) { 0 -> "$name is today"; 1 -> "$name is tomorrow"; else -> "$name is in $days days" }
            val one = mine.singleOrNull()
            return CounterNote(CounterNote.Kind.HOLIDAY, "holiday:${h.name}:${day.year}", lead, one?.title?.ifBlank { "Untitled recipe" } ?: "${mine.size} family recipes for it", if (one != null) one.family?.occasion.orEmpty() else mine.take(2).joinToString(" · ") { it.title }, one?.id, if (one == null) h.searchWord else null)
        }
        return null
    }

    /** Once there are enough recipes for one, and again in the weeks before Mother's Day. Only while there is no book yet. */
    private fun book(f: CounterFacts): CounterNote? {
        if (f.books != 0 || f.recipes.size < 12) return null
        val today = f.now.toLocalDate(); val hers = Holiday.soon(today, 35, f.country).firstOrNull { it.first == Holiday.MOTHER }?.second
        val days = hers?.let { ChronoUnit.DAYS.between(today, it).toInt() } ?: 0
        if (days >= 7) return CounterNote(CounterNote.Kind.BOOK, "book:mother:${hers!!.year}", "Mother’s Day is in $days days", "A cookbook from the family?", "Made from the recipes you have")
        return CounterNote(CounterNote.Kind.BOOK, "book", "You have ${f.recipes.size} recipes", "That’s a cookbook", "See how yours would look")
    }

    fun holidayRecipes(h: Holiday, recipes: List<Recipe>) = recipes.filter { r -> h.isIn(r.family?.occasion.orEmpty()) || h.isIn(r.title) || h.isIn(r.family?.story.orEmpty()) }

    fun duration(minutes: Int): String = if (minutes >= 60) "${minutes / 60} hr" + (if (minutes % 60 != 0) " ${minutes % 60} min" else "") else "$minutes min"

    /** The dish whose picture is on the Rolodex's front card today: what is planned, or else another of the family's dishes every day. */
    fun dishOfTheDay(today: LocalDate, recipes: List<Recipe>, meals: List<MealEntry>): Recipe? {
        val shown = recipes.filter { it.photo != null }.ifEmpty { return null }.sortedBy { it.id }
        meals.filter { it.date == today.toString() && it.slot == MealSlot.DINNER.name }.firstNotNullOfOrNull { m -> shown.firstOrNull { it.id == m.recipeId } }?.let { return it }
        val loved = shown.filter { it.favorite || it.rating >= 4 || it.family != null }.ifEmpty { shown }
        return loved[Math.floorMod(today.toEpochDay(), loved.size.toLong()).toInt()]
    }
}
