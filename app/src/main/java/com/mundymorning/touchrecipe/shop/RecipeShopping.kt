package com.mundymorning.touchrecipe.shop

import android.content.Context
import android.content.Intent
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.data.toModel
import com.mundymorning.touchrecipe.ui.art.Pieces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.mundymorning.touchrecipe.core.grocery.Family
import com.mundymorning.touchrecipe.core.grocery.GroceryEngine
import com.mundymorning.touchrecipe.core.model.GroceryItem
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.quantity.Quantities
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** A planned meal to shop for. */
data class ShopMeal(val date: LocalDate, val recipe: Recipe, val servings: Int?, val slot: MealSlot = MealSlot.DINNER)

/**
 * The bridge between recipes and the shopping list. Every ingredient keeps a note of the recipe it
 * came from, so adding the same recipe twice does nothing, changed servings replace the old amount,
 * and a meal taken off the planner takes its ingredients with it.
 */
object RecipeShopping {
    /** Plan id of ingredients added from a recipe page. */
    const val DIRECT = "recipe"
    private const val WEEK = "week:"
    fun weekPlan(week: LocalDate) = WEEK + week

    data class Result(val added: Int, val alreadyBought: Int, val removed: Int)

    private val trailing = Regex("""\s*\b(to taste|for serving|for garnish|for the pan|for greasing|as needed|optional|plus more|or more)\b.*$""", RegexOption.IGNORE_CASE)
    private val water = Regex("""^((cold|hot|warm|boiling|iced?|lukewarm|tap)\s+)?water$""", RegexOption.IGNORE_CASE)
    private val containers = setOf("can", "jar", "bottle", "bag", "box", "package", "packet", "pkg", "carton")
    private val vague = setOf("pinch", "dash", "handful")

    private data class Amount(val quantity: BigDecimal, val unit: UnitSize, val pack: String, val unmeasured: Boolean)

    private fun amount(q: Double?, unitName: String?, family: Family?, countWord: String, note: String): Amount {
        val none = Amount(BigDecimal.ONE, UnitSize.EACH, "", true)
        if (q == null || q <= 0.0 || countWord in vague) return none
        var value = q
        val unit = if (unitName == null) UnitSize.EACH else when (unitName) {
            "tsp" -> UnitSize.TSP; "tbsp" -> UnitSize.TBSP; "cup" -> UnitSize.CUP
            "fl oz" -> { value *= 2; UnitSize.TBSP }
            "pint" -> { value *= 2; UnitSize.CUP }
            "quart" -> { value *= 4; UnitSize.CUP }
            "gallon" -> { value *= 16; UnitSize.CUP }
            "ml" -> UnitSize.ML; "l" -> UnitSize.L
            "oz" -> UnitSize.OZ; "lb" -> UnitSize.LB
            "g" -> UnitSize.G; "kg" -> UnitSize.KG
            else -> if (family == Family.COUNT) UnitSize.EACH else return none
        }
        val pack = if (unitName != null) "" else if (countWord in containers) listOf(note, countWord).filter { it.isNotBlank() }.joinToString(" ") else countWord
        val rounded = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        if (rounded.signum() <= 0 || rounded > BigDecimal("1000000")) return none
        return Amount(rounded, unit, pack.take(50), false)
    }

    /** Turns recipe lines into shopping contributions. [lines] limits them to the ones picked. */
    fun contributions(recipe: Recipe, servings: Int?, lines: List<Ingredient>?, planId: String, mealId: String, mealName: String): List<MealIngredient> {
        val factor = Quantities.factor(recipe.servings, servings ?: recipe.servings)
        val wanted = lines?.toSet()
        val served = (servings ?: recipe.servings)?.toString() ?: "1"
        val title = recipe.title.ifBlank { "Untitled recipe" }.take(160)
        return recipe.ingredients.withIndex().mapNotNull { (index, ing) ->
            if (ing.header || ing.text.isBlank() || (wanted != null && ing !in wanted)) return@mapNotNull null
            val parsed = GroceryEngine.parse(ing.text)
            val note = Regex("""\(([^)]*)\)""").find(parsed.name)?.groupValues?.get(1)?.trim().orEmpty()
            val name = GroceryEngine.displayName(parsed.name).replace(trailing, "").trim().trim(',', ';', '-').take(120)
            if (Names.key(name).isEmpty() || water.matches(name)) return@mapNotNull null
            val a = amount(parsed.quantity?.times(factor), parsed.unit?.name, parsed.unit?.family, parsed.unitText, note)
            val id = "i$index-" + Integer.toHexString(ing.text.hashCode())
            val origin = MealOrigin(planId, mealId, mealName, recipe.id, recipe.id, title, served, id,
                listOf(title, mealName, served, name, a.quantity.toPlainString(), a.unit.name, a.pack, a.unmeasured).joinToString("|"),
                "", a.pack, a.unmeasured)
            MealIngredient(Input(name, a.quantity, a.unit, ing.text.take(250)), origin)
        }
    }

    private fun Line.open() = !checked && !trashed

    /** Removes contributions matched by [drop] from rows still waiting to be bought. */
    private fun without(state: GroceryState, drop: (Portion) -> Boolean): GroceryState {
        val rows = LinkedHashMap<String, Line>()
        for ((key, row) in state.lines) {
            val keep = if (row.open()) row.portions.filterNot(drop) else row.portions
            if (keep.size == row.portions.size) rows[key] = row
            else if (keep.isNotEmpty()) rows[key] = row.copy(portions = keep)
            // Nothing left: keep the row only if it remembers something worth keeping.
            else if (row.staple || key in state.dates) rows[key] = row.copy(portions = emptyList(), trashed = true)
        }
        return state.copy(lines = rows)
    }

    /** Asking to add something that was deleted or finished on an earlier trip brings its row back. */
    private fun revive(state: GroceryState, input: List<MealIngredient>): GroceryState {
        val ids = input.mapTo(hashSetOf()) { it.id }
        val keys = input.mapTo(hashSetOf()) { it.key }
        return state.copy(lines = state.lines.mapValues { (key, row) ->
            if (!row.trashed) row
            else {
                val keep = row.portions.filterNot { it.id in ids }
                if (key in keys && row.storeId == null && row.productId == null)
                    row.copy(trashed = false, checked = false, portions = emptyList(), previousBought = null, have = emptyMap(), pantryDebit = BigDecimal.ZERO)
                else row.copy(portions = keep)
            }
        })
    }

    private fun apply(core: GroceryCore, label: String, input: List<MealIngredient>, stale: (Portion) -> Boolean): Result {
        val before = core.state
        val old = before.lines.values.filterNot { it.trashed }.flatMap { r -> r.portions.map { it.id to it } }.toMap()
        val bought = before.lines.values.filter { it.checked && !it.trashed }.flatMap { it.portions }.mapTo(hashSetOf()) { it.id }
        val ids = input.mapTo(hashSetOf()) { it.id }
        val removed = before.lines.values.filter { it.open() }.sumOf { r -> r.portions.count { stale(it) && it.id !in ids } }
        core.update(label) { state ->
            var next = without(state) { stale(it) && it.id !in ids }
            next = revive(next, input)
            input.chunked(500).forEach { next = MealImport.apply(next, it) }
            next
        }
        val added = input.count { it.id !in bought && old[it.id]?.mealOrigin?.signature != it.origin.signature }
        return Result(added, input.count { it.id in bought }, removed)
    }

    /** "Add to Grocery List" on a recipe. */
    fun add(core: GroceryCore, recipe: Recipe, servings: Int?, lines: List<Ingredient>? = null): Result {
        // What the week's meal plan already put on the list is not added a second time.
        val planned = core.state.lines.values.filter { !it.trashed }.flatMap { it.portions }
            .mapNotNull { p -> p.mealOrigin?.takeIf { it.planId.startsWith(WEEK) && it.recipeId == recipe.id }?.ingredientId }.toSet()
        val input = contributions(recipe, servings, lines, DIRECT, recipe.id, "Recipe").filterNot { it.origin.ingredientId in planned }
        return apply(core, "Add " + recipe.title.ifBlank { "recipe" }, input) { false }
    }

    /** Makes the list match the meals planned for [week]; changes to the plan replace earlier amounts. */
    fun syncWeek(core: GroceryCore, week: LocalDate, meals: List<ShopMeal>): Result {
        val plan = weekPlan(week)
        // Each planned dish keeps its own amounts, also when the same recipe is on the plan twice.
        val seen = HashMap<String, Int>()
        val input = meals.flatMap { m ->
            val meal = if (m.slot == MealSlot.DINNER) m.date.toString() else "${m.date}.${m.slot.name.lowercase()}"
            val n = seen.merge(meal + "/" + m.recipe.id, 1, Int::plus)!!
            val day = com.mundymorning.touchrecipe.core.planner.Planner.dayLabel(m.date)
            contributions(m.recipe, m.servings, null, plan, if (n == 1) meal else "$meal.$n", if (m.slot == MealSlot.DINNER) day else "$day ${m.slot.label.lowercase()}")
        }
        val recipes = input.mapTo(hashSetOf()) { it.origin.recipeId }
        return apply(core, "Add planned meals", input) { p ->
            val o = p.mealOrigin
            o != null && (o.planId == plan || (o.planId == DIRECT && o.recipeId in recipes))
        }
    }

    /**
     * Moves lists made by earlier Touch Recipe versions (and old backups) into the shopping list.
     * Only items still to buy are carried over, merged by name.
     */
    fun importLegacy(core: GroceryCore, items: List<GroceryItem>): Int {
        val input = items.filterNot { it.checked }.mapNotNull { item ->
            val text = (item.quantityText.substringBefore(" + ") + " " + item.name).trim()
            val parsed = GroceryEngine.parse(text)
            val a = amount(parsed.quantity, parsed.unit?.name, parsed.unit?.family, parsed.unitText, "")
            val name = item.name.trim().take(120)
            if (Names.key(name).isEmpty()) null else Input(name, a.quantity, a.unit, text.take(250))
        }
        val present = core.state.lines.values.filter { !it.trashed && !it.checked }.mapTo(hashSetOf()) { Names.key(it.label) }
        val fresh = input.filterNot { Names.key(it.raw) in present }
        if (fresh.isNotEmpty()) core.add(fresh, "From your earlier list")
        return fresh.size
    }

}

/** Opens the list. The painting above it is read while its window is still on the way, so that it is there together with the first words. */
fun openShopping(context: Context) {
    val c = (context.applicationContext as TouchRecipeApplication).container
    c.scope.launch(Dispatchers.IO) { c.art.read(Pieces.path(SHOP_TOP)) }
    context.startActivity(Intent(context, ShoppingActivity::class.java))
}

/** The planned meals of [week] whose recipes still exist. */
suspend fun AppContainer.plannedMeals(week: LocalDate): List<ShopMeal> = repo.mealsFor(week, week.plusDays(6))
    .filter { it.recipeId.isNotEmpty() && !it.leftover }
    .mapNotNull { m -> repo.getRecipe(m.recipeId)?.let { ShopMeal(LocalDate.parse(m.date), it, m.servings, MealSlot.of(m.slot)) } }

/**
 * Makes the grocery list match [week]'s plan and remembers what it was built from. [days] picks which days
 * to shop for (days left out come off the list); without it, the last choice for this week is kept.
 */
suspend fun AppContainer.shopWeek(week: LocalDate, days: Set<LocalDate>? = null): RecipeShopping.Result {
    migrateEarlierList()
    val planned = plannedMeals(week)
    if (days != null) prefs.setSkippedDays(week.toString(), planned.map { it.date }.filter { it !in days }.map { it.toString() }.toSet())
    val skipped = prefs.skippedDays(week.toString())
    val meals = planned.filter { it.date.toString() !in skipped }
    val entries = repo.mealsFor(week, week.plusDays(6))
    return withContext(Dispatchers.Main.immediate) {
        val result = RecipeShopping.syncWeek(shoppingList(), week, meals)
        prefs.setShoppedPlan(week.toString(), com.mundymorning.touchrecipe.core.planner.Meals.shoppingSignature(entries))
        result
    }
}

/** One process-wide list shared with the shopping screens. */
fun AppContainer.shoppingList(): GroceryCore = GrocerySession.open(context)

/** Carries a weekly list from an earlier Touch Recipe version into the shopping list, once. */
suspend fun AppContainer.migrateEarlierList() {
    if (prefs.shoppingMigrated) return
    val items = db.grocery().all().map { it.toModel() }
    withContext(Dispatchers.Main.immediate) {
        if (items.isNotEmpty()) RecipeShopping.importLegacy(shoppingList(), items)
        prefs.shoppingMigrated = true
    }
}

/** "Delete everything": the list, prices, stores and saved coupons too. */
fun AppContainer.eraseShopping() {
    GrocerySession.erase(context)
    prefs.forgetShopped()
    PlannerSession.reset()
    File(context.filesDir, "coupon-wallet").deleteRecursively()
    context.getSharedPreferences("shopping", Context.MODE_PRIVATE).edit().clear().apply()
}
