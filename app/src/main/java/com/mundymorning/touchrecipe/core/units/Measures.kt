package com.mundymorning.touchrecipe.core.units

import com.mundymorning.touchrecipe.core.grocery.Family
import com.mundymorning.touchrecipe.core.grocery.Units
import com.mundymorning.touchrecipe.core.quantity.Quantities
import kotlin.math.roundToInt

/** How amounts are shown. The recipe itself always keeps the words it was written in. */
enum class MeasureSystem(val label: String) { AS_WRITTEN("As written"), METRIC("Metric"), US("US cups") }

/**
 * Shows an ingredient line or a step in the measures someone cooks with. Only the display changes, never the recipe.
 * Cups of a dry ingredient become grams only for the few whose weight is well established; anything else stays a
 * volume (ml), because a guessed weight would spoil a cake.
 */
object Measures {
    /** Grams in one US cup. */
    private val gramsPerCup = listOf(
        "powdered sugar" to 120, "confectioners sugar" to 120, "icing sugar" to 120, "brown sugar" to 213, "almond flour" to 96, "whole wheat flour" to 113, "bread flour" to 120, "cake flour" to 120, "flour" to 120,
        "sugar" to 200, "butter" to 227, "cocoa powder" to 85, "cocoa" to 85, "rolled oats" to 90, "oats" to 90, "honey" to 340, "chocolate chips" to 170, "rice" to 185, "cornstarch" to 113, "grated parmesan" to 100,
    )
    /** The same weights by name, for the converter. */
    val weights: List<Pair<String, Int>> = listOf("Flour" to 120, "Whole wheat flour" to 113, "Almond flour" to 96, "Sugar" to 200, "Brown sugar, packed" to 213, "Powdered sugar" to 120, "Butter" to 227, "Honey" to 340,
        "Rolled oats" to 90, "Rice" to 185, "Cocoa powder" to 85, "Chocolate chips" to 170, "Cornstarch" to 113, "Grated Parmesan" to 100)
    private const val ML_PER_CUP = 236.588
    private val spoons = setOf("tsp", "tbsp")

    private fun tidy(v: Double) = when { v < 10 -> maxOf(1, v.roundToInt()); v < 100 -> (v / 5).roundToInt() * 5; v < 1000 -> (v / 10).roundToInt() * 10; else -> (v / 50).roundToInt() * 50 }
    private fun metric(v: Double, small: String, big: String) = if (v >= 1000) Quantities.format((v / 50).roundToInt() * 50 / 1000.0).let { if ('/' in it) "%.2f".format(java.util.Locale.US, (v / 50).roundToInt() * 50 / 1000.0).trimEnd('0').trimEnd('.') else it } + " $big" else "${tidy(v)} $small"

    /** Quarter pounds where they are honest (within 3%), ounces otherwise: 450 g is a pound, 500 g is not. */
    private fun pounds(oz: Double): String {
        val quarter = (oz / 4).roundToInt() * 4.0
        if (oz >= 15 && kotlin.math.abs(quarter - oz) <= oz * 0.03) return "${Quantities.format(quarter / 16)} lb"
        val step = if (oz < 1) 8 else if (oz < 10) 4 else 2
        return "${Quantities.format(maxOf(0.125, (oz * step).roundToInt() / step.toDouble()))} oz"
    }

    /** Asked with matchAt, right behind the number; Quantities says why. */
    private val unitWord = Regex("""\s*(fl\.?\s?oz\.?|fluid ounces?|[A-Za-z]+\.?)(?![A-Za-z])""")

    fun line(text: String, to: MeasureSystem): String {
        if (to == MeasureSystem.AS_WRITTEN) return text
        val q = Quantities.parseLeading(text) ?: return text
        val m = unitWord.matchAt(text, q.endIndex) ?: return text
        val token = m.groupValues[1]
        val unit = (if (token.startsWith("fl", true)) Units.byCanonical("fl oz") else Units.lookup(token)) ?: return text
        val rest = text.substring(m.range.last + 1)
        val base = text.substring(0, text.length - text.trimStart().length)
        fun show(f: (Double) -> String) = base + (if (q.high != null) "${f(q.low).substringBeforeLast(' ').takeIf { f(q.low).substringAfterLast(' ') == f(q.high).substringAfterLast(' ') } ?: f(q.low)}-${f(q.high)}" else f(q.low)) + rest
        val kind = when (unit.family) { Family.US_VOLUME, Family.METRIC_VOLUME -> Kind.VOLUME; Family.US_WEIGHT, Family.METRIC_WEIGHT -> Kind.WEIGHT; Family.COUNT -> return text }
        val name = unit.name
        return when {
            to == MeasureSystem.METRIC && unit.family == Family.US_WEIGHT -> show { metric(Convert.convert(Kind.WEIGHT, it, name, "g"), "g", "kg") }
            to == MeasureSystem.METRIC && unit.family == Family.US_VOLUME && name !in spoons -> {
                val low = rest.lowercase().replace("’", "").replace("'", "").replace("-", " ")
                val grams = gramsPerCup.firstOrNull { Regex("\\b${it.first}\\b").containsMatchIn(low.substringBefore(',')) && !Regex("\\b(milk|syrup|peanut|almond|nut|apple|sauce)\\b(?! flour)").containsMatchIn(low.substringBefore(',')) }?.second
                show { v -> val cups = Convert.convert(Kind.VOLUME, v, name, "cup"); if (grams != null) metric(cups * grams, "g", "kg") else metric(cups * ML_PER_CUP, "ml", "l") }
            }
            to == MeasureSystem.US && unit.family == Family.METRIC_WEIGHT -> show { pounds(Convert.convert(Kind.WEIGHT, it, name, "oz")) }
            to == MeasureSystem.US && unit.family == Family.METRIC_VOLUME -> show {
                val tsp = Convert.convert(Kind.VOLUME, it, name, "tsp")
                when { tsp < 2.9 -> "${Quantities.format(maxOf(0.25, (tsp * 4).roundToInt() / 4.0))} tsp"; tsp < 11.5 -> "${Quantities.format((tsp / 3 * 2).roundToInt() / 2.0)} tbsp"
                    else -> { val cups = tsp / 48; val c = listOf(0.25, 1 / 3.0, 0.5, 2 / 3.0, 0.75, 1.0).minBy { x -> kotlin.math.abs(x - cups) }.takeIf { cups <= 1.05 } ?: ((cups * 4).roundToInt() / 4.0); "${Quantities.format(c)} ${if (c > 1) "cups" else "cup"}" } }
            }
            else -> { check(kind != Kind.TEMPERATURE); text }
        }
    }

    private val fahrenheit = Regex("""(\d{2,3})(?:\s*(?:-|–|to)\s*(\d{2,3}))?\s*(?:°\s*F\b|degrees\s+(?:F\b|Fahrenheit)|°(?!\s*[CF])|\s?F\b(?![a-z]))""")
    private val celsius = Regex("""(\d{2,3})(?:\s*(?:-|–|to)\s*(\d{2,3}))?\s*(?:°\s*C\b|degrees\s+(?:C\b|Celsius))""")

    /** Adds the oven temperature someone's own oven shows. The recipe's own number stays, so nothing is ever hidden by a conversion. */
    fun step(text: String, to: MeasureSystem): String {
        if (to == MeasureSystem.AS_WRITTEN) return text
        val hasF = fahrenheit.containsMatchIn(text); val hasC = celsius.containsMatchIn(text)
        if (hasF == hasC) return text   // both already there, or neither
        fun five(v: Double) = (v / 5).roundToInt() * 5
        return if (to == MeasureSystem.METRIC && hasF) fahrenheit.replace(text) { m -> m.value + " (" + listOfNotNull(m.groupValues[1], m.groupValues[2].ifEmpty { null }).joinToString("-") { "${five((it.toDouble() - 32) * 5 / 9)}" } + " °C)" }
        else if (to == MeasureSystem.US && hasC) celsius.replace(text) { m -> m.value + " (" + listOfNotNull(m.groupValues[1], m.groupValues[2].ifEmpty { null }).joinToString("-") { "${five(it.toDouble() * 9 / 5 + 32)}" } + " °F)" }
        else text
    }
}
