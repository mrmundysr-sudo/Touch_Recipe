package com.mundymorning.touchrecipe.core.kitchen

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The days families cook the same dishes for, year after year. A recipe belongs to one when its own words say so
 * ("Christmas Eve at Grandma's"), so there is nothing to fill in and no list to keep.
 */
enum class Holiday(val label: String, private val words: List<String>) {
    NEW_YEAR("New Year's Day", listOf("new year")),
    VALENTINE("Valentine's Day", listOf("valentine")),
    ST_PATRICK("St. Patrick's Day", listOf("patrick's", "patricks", "patrick’s")),
    EASTER("Easter", listOf("easter")),
    PASSOVER("Passover", listOf("passover", "pesach", "seder")),
    EID("Eid", listOf("eid", "ramadan")),
    MOTHER("Mother's Day", listOf("mother's day", "mothers day", "mother’s day", "mothering sunday")),
    FATHER("Father's Day", listOf("father's day", "fathers day", "father’s day")),
    FOURTH("the Fourth of July", listOf("fourth of july", "4th of july", "independence day", "july 4")),
    ROSH_HASHANAH("Rosh Hashanah", listOf("rosh hashanah", "jewish new year")),
    HALLOWEEN("Halloween", listOf("halloween")),
    THANKSGIVING("Thanksgiving", listOf("thanksgiving")),
    HANUKKAH("Hanukkah", listOf("hanukkah", "chanukah", "hanukah")),
    CHRISTMAS("Christmas", listOf("christmas", "xmas", "x-mas", "noel", "noël", "navidad"));

    /** The word a search for these recipes uses. */
    val searchWord: String get() = words.first()

    fun isIn(text: String): Boolean {
        val t = text.lowercase()
        return words.any { w ->
            var i = t.indexOf(w)
            while (i >= 0) {
                val before = t.getOrNull(i - 1); val after = t.getOrNull(i + w.length)
                if (before?.isLetter() != true && (after?.isLetter() != true || w.length > 4)) return@any true
                i = t.indexOf(w, i + 1)
            }
            false
        }
    }

    /** The day it falls on in [year]. Holidays of the Jewish calendar begin the evening before; this gives the first evening of Hanukkah and Passover, when the meal is. */
    fun on(year: Int, country: String = "US"): LocalDate? = when (this) {
        NEW_YEAR -> LocalDate.of(year, 1, 1)
        VALENTINE -> LocalDate.of(year, 2, 14)
        ST_PATRICK -> LocalDate.of(year, 3, 17)
        EASTER -> easter(year)
        PASSOVER -> tishri(year + 3761).minusDays(164)
        EID -> (0..1).firstNotNullOfOrNull { i ->
            // 1 Shawwal, by the Umm al-Qura calendar; the moon may move it by a day
            runCatching {
                val h = HijrahDate.from(LocalDate.of(year, 1, 1)).get(ChronoField.YEAR) + i
                LocalDate.from(HijrahDate.of(h, 10, 1)).takeIf { it.year == year }
            }.getOrNull()
        }
        MOTHER -> if (country == "GB" || country == "IE") easter(year).minusDays(21) else LocalDate.of(year, 5, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.SUNDAY))
        FATHER -> LocalDate.of(year, 6, 1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.SUNDAY))
        FOURTH -> LocalDate.of(year, 7, 4)
        ROSH_HASHANAH -> tishri(year + 3761)
        HALLOWEEN -> LocalDate.of(year, 10, 31)
        THANKSGIVING -> if (country == "CA") LocalDate.of(year, 10, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.MONDAY)) else LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(4, DayOfWeek.THURSDAY))
        HANUKKAH -> {
            val start = tishri(year + 3761); val length = ChronoUnit.DAYS.between(start, tishri(year + 3762))
            start.plusDays(if (length % 10 == 5L) 83 else 82)   // the evening before 25 Kislev; the month before it has 30 days in a "complete" year
        }
        CHRISTMAS -> LocalDate.of(year, 12, 25)
    }

    companion object {
        /** The holidays of the next [days] days, soonest first, each with its date. */
        fun soon(today: LocalDate, days: Int, country: String = "US"): List<Pair<Holiday, LocalDate>> = entries.mapNotNull { h ->
            listOfNotNull(h.on(today.year, country), h.on(today.year + 1, country)).firstOrNull { !it.isBefore(today) && ChronoUnit.DAYS.between(today, it) <= days }?.let { h to it }
        }.sortedBy { it.second }

        /** Easter Sunday of the Western churches (the anonymous Gregorian computus). */
        fun easter(y: Int): LocalDate {
            val a = y % 19; val b = y / 100; val c = y % 100; val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
            val h = (19 * a + b - d - g + 15) % 30; val i = c / 4; val k = c % 4; val l = (32 + 2 * e + 2 * i - h - k) % 7; val m = (a + 11 * h + 22 * l) / 451
            val n = h + l - 7 * m + 114
            return LocalDate.of(y, n / 31, n % 31 + 1)
        }

        private fun days(year: Int): Long {
            val months = (235L * year - 234) / 19; val parts = 12084 + 13753 * months; val day = 29 * months + parts / 25920
            return if (3 * (day + 1) % 7 < 3) day + 1 else day
        }

        /** The first day of a Hebrew year (Rosh Hashanah), after Reingold and Dershowitz. */
        fun tishri(year: Int): LocalDate {
            val before = days(year - 1); val here = days(year); val after = days(year + 1)
            val late = if (after - here == 356L) 2 else if (here - before == 382L) 1 else 0
            return LocalDate.ofEpochDay(here + late - 1373427L - 719163L)
        }
    }
}
