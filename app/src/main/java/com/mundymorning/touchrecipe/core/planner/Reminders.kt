package com.mundymorning.touchrecipe.core.planner

import com.mundymorning.touchrecipe.core.model.DayNote
import com.mundymorning.touchrecipe.core.model.MealEntry
import com.mundymorning.touchrecipe.core.model.Recipe
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The reminders a person can switch on. [TOMORROW] is the evening before, for thawing and prep. */
enum class ReminderKind(val label: String, val detail: String, val defaultMinutes: Int, val slot: MealSlot?) {
    BREAKFAST("Breakfast", "What’s for breakfast today", 7 * 60 + 30, MealSlot.BREAKFAST),
    LUNCH("Lunch", "What’s for lunch today", 11 * 60 + 30, MealSlot.LUNCH),
    DINNER("Dinner", "What’s for dinner, in time to start cooking", 16 * 60 + 30, MealSlot.DINNER),
    SNACK("Snacks", "Planned snacks", 15 * 60, MealSlot.SNACK),
    TOMORROW("Tomorrow’s meals", "The evening before, for thawing and prep", 20 * 60, null),
}

object Reminders {
    /** When a reminder set for [minutes] after midnight next goes off, strictly after [now]. */
    fun next(now: LocalDateTime, minutes: Int): LocalDateTime {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun encode(times: Map<ReminderKind, Int>): String = times.entries.sortedBy { it.key.ordinal }.joinToString(",") { "${it.key.name}=${it.value}" }

    fun decode(text: String?): Map<ReminderKind, Int> = text.orEmpty().split(",").mapNotNull { part ->
        val kind = ReminderKind.entries.firstOrNull { it.name == part.substringBefore('=') }
        val minutes = part.substringAfter('=', "").toIntOrNull()
        if (kind != null && minutes != null && minutes in 0 until 24 * 60) kind to minutes else null
    }.toMap()

    data class Message(val title: String, val text: String)

    /** The day a reminder due on [date] talks about. */
    fun about(kind: ReminderKind, date: LocalDate): LocalDate = if (kind == ReminderKind.TOMORROW) date.plusDays(1) else date

    /**
     * What to say, from the dishes and note of the day the reminder is [about]. Null when there is
     * nothing worth interrupting someone for: nothing planned, or all of it already cooked.
     */
    fun message(kind: ReminderKind, entries: List<MealEntry>, note: DayNote?, recipes: Map<String, Recipe>): Message? {
        val waiting = Meals.ordered(entries).filter { !it.cooked && (kind.slot == null || MealSlot.of(it.slot) == kind.slot) }
        if (waiting.isEmpty()) return null
        fun names(list: List<MealEntry>) = list.joinToString(", ") { Meals.titleOf(it, recipes) + if (it.leftover) " (leftovers)" else "" }
        val dishes = if (kind.slot != null) names(waiting) else
            MealSlot.entries.mapNotNull { s -> waiting.filter { MealSlot.of(it.slot) == s }.takeIf { it.isNotEmpty() }?.let { "${s.label}: ${names(it)}" } }.joinToString("\n")
        val title = when (kind) {
            ReminderKind.TOMORROW -> "Tomorrow’s meals"
            ReminderKind.SNACK -> "Snack time"
            else -> "${kind.label} today"
        }
        return Message(title, dishes + note?.text?.takeIf { it.isNotBlank() }?.let { "\nNote: $it" }.orEmpty())
    }
}
