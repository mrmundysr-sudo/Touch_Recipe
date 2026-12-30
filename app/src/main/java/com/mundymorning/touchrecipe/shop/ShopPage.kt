package com.mundymorning.touchrecipe.shop

import androidx.compose.runtime.Immutable
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.data.Prefs
import com.mundymorning.touchrecipe.data.Repository
import java.math.BigDecimal
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/**
 * What the shopping list shows. It is worked out from the saved list every time that changes and never the other way
 * round, so nothing on the screen can be lost with the screen.
 */
@Immutable
internal data class ShopPage(
    val stores: List<StoreBlock> = emptyList(),
    /** Newest first. */
    val cart: List<ShopRow> = emptyList(),
    val toGet: Int = 0, val inCart: Int = 0, val atHome: Int = 0,
    val money: List<String> = emptyList(), val overBudget: Boolean = false,
    /** What Undo would take back. */
    val undo: String? = null,
    /** Nothing at all is on the list, not even something at home. */
    val blank: Boolean = true,
    val staples: Int = 0, val selected: Int = 0,
)

@Immutable internal data class StoreBlock(val id: String?, val name: String?, val address: String?, val aisles: List<AisleBlock>)
@Immutable internal data class AisleBlock(val aisle: String, val rows: List<ShopRow>)

internal enum class NoteTone { SOFT, RECIPE, PRICE, WARN }
@Immutable internal data class RowNote(val text: String, val tone: NoteTone)

@Immutable
internal data class ShopRow(
    val key: String, val name: String,
    /** How much to buy; empty when it is simply one of them. */
    val amount: String,
    val notes: List<RowNote>, val staple: Boolean, val checked: Boolean, val atHome: Boolean, val selected: Boolean,
    /** The whole line as a screen reader says it. */
    val spoken: String,
)

/** The meals planned for the week the planner is open on, and whether they have been put on the list. */
@Immutable
internal data class WeekPlan(val range: String, /** The same days in few letters. */ val days: String, val meals: Int, val shopped: Boolean, val changed: Boolean)

internal object ShopPages {
    fun date(t: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))

    private val containers = setOf("bag", "box", "can", "jar", "bottle", "carton", "package", "packet", "pack", "tub", "container", "case", "roll", "tube", "loaf", "stick", "slice", "piece", "dozen", "basket", "block")
    private val measures = setOf("gallon", "quart", "pint", "bunch", "head", "clove", "stalk", "sprig", "carton")

    private fun many(word: String) = when {
        word.endsWith("loaf") || word.endsWith("half") || word.endsWith("leaf") -> word.dropLast(1) + "ves"
        listOf("ch", "sh", "s", "x").any(word::endsWith) -> word + "es"
        word.endsWith("y") && word.length > 1 && word[word.length - 2] !in "aeiou" -> word.dropLast(1) + "ies"
        else -> word + "s"
    }
    private val parts = listOf(1 / 8.0 to "⅛", 1 / 4.0 to "¼", 1 / 3.0 to "⅓", 3 / 8.0 to "⅜", 1 / 2.0 to "½", 5 / 8.0 to "⅝", 2 / 3.0 to "⅔", 3 / 4.0 to "¾", 7 / 8.0 to "⅞")
    /** "½", "1½", "6". Grams and litres stay in figures, and so does whatever is no everyday fraction. */
    internal fun figure(n: BigDecimal, unit: UnitSize = UnitSize.EACH): String {
        val v = n.toDouble(); val whole = kotlin.math.floor(v)
        val part = if (unit.basis == Basis.GRAM || unit.basis == Basis.METRIC) null else parts.find { kotlin.math.abs(v - whole - it.first) < 0.004 }
        return if (part == null) n.pretty() else (if (whole > 0) whole.toLong().toString() else "") + part.second
    }
    /** Several amounts, or one, without the word "each" that nobody says. */
    internal fun amounts(totals: List<Total>) = totals.joinToString(" + ", transform = ::one).replace(Regex(" each\\b"), "")
    private fun one(t: Total) = figure(t.amount, t.unit) + " " + if (t.amount > BigDecimal.ONE && (t.unit == UnitSize.CUP || t.unit == UnitSize.PACK)) many(t.unit.label) else t.unit.label

    /** What a line is called and how much of it, the way one would say it: "Garlic", "4 cloves", not "Garlic · clove", "4 each". */
    internal class Said(val name: String, val amount: String, val size: String)
    internal fun say(label: String, original: String?, totals: List<Total>): Said {
        val only = totals.singleOrNull()?.takeIf { it.unit == UnitSize.EACH } ?: return Said(label, totals.joinToString(" + ", transform = ::one), "")
        fun counted(name: String, word: String, size: String = "") = Said(name, figure(only.amount) + " " + if (only.amount > BigDecimal.ONE) many(word) else word, size)
        // From a recipe: the word that counts it follows the name, a can or a jar with its size.
        val at = label.lastIndexOf(" · ")
        if (at > 0) { val pack = label.substring(at + 3).trim(); val word = pack.substringAfterLast(' '); if (word.isNotEmpty() && word.all(Char::isLetter)) return counted(label.substring(0, at), word, pack.substringBeforeLast(' ', "")) }
        // Written by hand: "1 gallon milk", "bag of rice".
        val first = Names.key(label.substringBefore(' ')); val rest = label.substringAfter(' ', "")
        if (rest.startsWith("of ") && (first in containers || first in measures)) return counted(rest.removePrefix("of "), first)
        if (rest.isNotEmpty() && first in measures && original?.trim()?.firstOrNull()?.isDigit() == true) return counted(rest, first)
        return Said(label, if (only.amount.compareTo(BigDecimal.ONE) == 0) "" else figure(only.amount), "")
    }

    fun row(r: Line, core: GroceryCore, price: LinePrice?, products: List<Product>, selected: Boolean): ShopRow {
        val q = r.quantities(); val partly = r.have.isNotEmpty() && !r.allHave()
        val said = say(r.label, r.portions.firstOrNull()?.original, if (partly) r.needed() else q.groups); val name = said.name.replaceFirstChar { it.uppercase() }
        val notes = ArrayList<RowNote>(4)
        if (said.size.isNotEmpty()) notes += RowNote(said.size, NoteTone.SOFT)
        if (partly) notes += RowNote("Have " + amounts(r.atHome()) + " of " + amounts(q.groups), NoteTone.SOFT)
        if (q.incompatible) notes += RowNote("Units need review", NoteTone.WARN) else if (q.override) notes += RowNote("Mixed units", NoteTone.WARN)
        val recipes = r.portions.mapNotNull { it.mealOrigin?.recipeName }.distinct()
        if (recipes.isNotEmpty()) notes += RowNote("For " + recipes.take(2).joinToString(", ") + (if (recipes.size > 2) " +${recipes.size - 2} more" else ""), NoteTone.RECIPE)
        products.find { it.id == r.productId }?.let { p -> notes += RowNote(listOfNotNull(p.name, p.brand, p.size).distinct().joinToString(" · "), NoteTone.SOFT) }
        // Only show prices that exist: an unpriced list shouldn't shout "unknown" on every row.
        if (!r.checked && price != null && price.components.isNotEmpty()) {
            val first = price.components.first()
            val src = first.source + (first.at?.let { " · " + date(it) } ?: "") + (if (first.fromOtherStore) " (different/unknown branch)" else "")
            val oz = PlannerRules.unitPrice(first, UnitSize.OZ); val lb = PlannerRules.unitPrice(first, UnitSize.LB)
            val unit = if (oz != null && lb != null) " · " + Smart.money(oz) + "/oz · " + Smart.money(lb) + "/lb"
            else first.sourceUnit?.let { u -> PlannerRules.unitPrice(first, u)?.let { " · " + Smart.money(it) + "/" + u.label } }.orEmpty()
            notes += RowNote("~" + Smart.money(price.cents) + (if (!price.priced) " (partial)" else "") + " · " + src + unit, NoteTone.PRICE)
        }
        val spoken = listOf(if (said.amount.isEmpty()) name else "$name, ${said.amount}", if (r.staple) "Staple" else "", if (r.allHave()) "At home already" else "", notes.joinToString(". ") { it.text })
        return ShopRow(r.key, name, said.amount, notes, r.staple, r.checked, r.allHave(), selected, spoken.filter { it.isNotEmpty() }.joinToString(". "))
    }

    /**
     * [settling] are things ticked off a moment ago: they keep their place, ticked, until the shopper pauses, so the list never moves
     * under a finger that is about to tick the next one.
     */
    fun page(
        core: GroceryCore, stores: List<ShopStore>, products: List<Product>, prices: Map<String, LinePrice>, selected: Set<String>, settling: Set<String>, showHave: Boolean,
        spent: Long, budget: Long,
    ): ShopPage {
        val all = core.live()
        val shown = if (showHave) all else all.filterNot { it.allHave() && !it.checked }
        fun row(r: Line) = row(r, core, prices[r.key], products, r.key in selected)
        val here = shown.filter { !it.checked || it.key in settling }
        // The saved order puts what is ticked last; something still settling stays between its neighbours.
        val order = here.map { it.aisle }.distinct().sortedWith(compareBy<String> { core.state.aisleRank[it] ?: Long.MAX_VALUE }
            .thenBy { Names.standardAisles.indexOf(it).let { i -> if (i < 0) Names.standardAisles.size else i } }.thenBy { it })
        val blocks = here.groupBy { it.storeId }.entries.sortedWith(compareBy<Map.Entry<String?, List<Line>>> { it.key != null }.thenBy { e -> stores.find { it.id == e.key }?.name.orEmpty() }).map { (id, lines) ->
            val store = stores.find { it.id == id }
            val home = lines.filter { it.allHave() && !it.checked }
            val buy = (lines - home.toSet()).groupBy { it.aisle }
            StoreBlock(id, store?.name, store?.address, order.mapNotNull { a -> buy[a]?.let { AisleBlock(a, it.map(::row).sortedBy { r -> r.name.lowercase() }) } } +
                (if (home.isEmpty()) emptyList() else listOf(AisleBlock(Aisles.AT_HOME, home.map(::row)))))
        }
        val totals = PlannerRules.totals(all, prices)
        val over = budget > 0L && maxOf(totals.cost, spent) > budget
        val money = listOfNotNull(
            if (totals.priced > 0 || totals.cost > 0) "Est. " + Smart.money(totals.remainingCost) + " left (${totals.remainingPriced} of ${totals.remainingLines} priced)" else null,
            if (spent > 0) "Spent " + Smart.money(spent) else null,
            if (budget > 0) (if (over) "Over budget " else "Budget ") + Smart.money(budget) else null,
        )
        return ShopPage(
            blocks, shown.filter { it.checked && it.key !in settling }.sortedByDescending { core.state.dates[it.key] ?: 0L }.map(::row),
            all.count { !it.checked && !it.allHave() }, all.count { it.checked }, all.count { !it.checked && it.allHave() },
            money, over, core.latest, all.isEmpty(), Suggest.missingStaples(core.state).size, selected.size,
        )
    }

    suspend fun week(repo: Repository, prefs: Prefs, week: LocalDate): WeekPlan {
        val entries = repo.mealsFor(week, week.plusDays(6)); val signature = Meals.shoppingSignature(entries); val before = prefs.shoppedPlan(week.toString())
        val day = java.time.format.DateTimeFormatter.ofPattern("MMM d")
        return WeekPlan(Planner.rangeLabel(week), week.format(day) + " – " + week.plusDays(6).format(day), entries.count { it.recipeId.isNotEmpty() && !it.leftover }, before == signature, before != null && before != signature)
    }
}
