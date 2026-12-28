package com.mundymorning.touchrecipe.data

import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import java.time.temporal.ChronoUnit
import com.mundymorning.touchrecipe.core.categories.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.timer.CookTimer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalDate

class Repository(val db: AppDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }

    // ---- recipes ----
    fun recipes(): Flow<List<Recipe>> = db.recipes().observeAll().map { l -> l.map { it.toModel() } }
    fun recipe(id: String): Flow<Recipe?> = db.recipes().observe(id).map { it?.toModel() }
    suspend fun getRecipe(id: String): Recipe? = db.recipes().get(id)?.toModel()
    suspend fun recipeCount() = db.recipes().count()
    suspend fun allRecipes(): List<Recipe> = db.recipes().all().map { it.toModel() }.sortedByDescending { it.updatedAt }

    suspend fun saveRecipe(r: Recipe): Recipe {
        val now = clock()
        val existing = db.recipes().get(r.id)
        val saved = r.copy(createdAt = existing?.createdAt ?: r.createdAt.takeIf { it > 0 } ?: now, updatedAt = now)
        db.recipes().upsert(saved.toEntity())
        return saved
    }

    private var removedMeals: Pair<String, List<MealEntry>>? = null

    suspend fun deleteRecipe(id: String): Recipe? {
        val r = getRecipe(id)
        removedMeals = id to db.meals().forRecipe(id).map { it.toModel() }
        db.recipes().delete(id); db.meals().deleteForRecipe(id); db.cook().delete(id)
        return r
    }

    /** Restores a recipe removed by [deleteRecipe] (undo), with its places on the meal plan. */
    suspend fun restoreRecipe(r: Recipe) {
        db.recipes().upsert(r.toEntity())
        removedMeals?.takeIf { it.first == r.id }?.let { restoreMeals(it.second); removedMeals = null }
    }

    suspend fun setFavorite(id: String, fav: Boolean) = db.recipes().setFavorite(id, fav)
    suspend fun setRating(id: String, rating: Int) = db.recipes().setRating(id, normalizeRating(rating))

    suspend fun updateIngredients(id: String, f: (List<Ingredient>) -> List<Ingredient>) {
        val r = getRecipe(id) ?: return
        db.recipes().upsert(r.copy(ingredients = f(r.ingredients)).toEntity())   // keeps updatedAt: checking boxes isn't an edit
    }

    // ---- categories ----
    fun categories(): Flow<List<Category>> = db.categories().observeAll().map { l -> l.map { it.toModel() } }
    suspend fun ensureSeeded() { if (db.categories().count() == 0) db.categories().upsertAll(CategoryCatalog.seed().map { it.toEntity() }) }

    suspend fun addCustomCategory(name: String): CategoryResult {
        val all = db.categories().all().map { it.toModel() }
        val v = CategoryRules.validateNew(name, all)
        if (v is CategoryResult.Ok) {
            val order = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1
            db.categories().upsert(CategoryEntity("c_" + newId().take(8), v.name, "Custom", false, true, order))
        }
        return v
    }

    /** Creates the category and returns its id (for attaching to the recipe being edited). */
    suspend fun addCustomCategoryReturningId(name: String): Pair<CategoryResult, String?> {
        val all = db.categories().all().map { it.toModel() }
        val v = CategoryRules.validateNew(name, all)
        if (v !is CategoryResult.Ok) return v to null
        val id = "c_" + newId().take(8)
        val order = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1
        db.categories().upsert(CategoryEntity(id, v.name, "Custom", false, true, order))
        return v to id
    }

    suspend fun setCategoryEnabled(id: String, enabled: Boolean) {
        val c = db.categories().all().firstOrNull { it.id == id } ?: return
        db.categories().upsert(c.copy(enabled = enabled))
    }

    suspend fun renameCategory(id: String, name: String): CategoryResult {
        val all = db.categories().all()
        val c = all.firstOrNull { it.id == id } ?: return CategoryResult.Rejected("Category not found.")
        if (c.builtIn) return CategoryResult.Rejected("Built-in categories can't be renamed. Turn them off instead.")
        val v = CategoryRules.validateRename(id, name, all.map { it.toModel() })
        if (v is CategoryResult.Ok) db.categories().upsert(c.copy(name = v.name))
        return v
    }

    /** Deleting a custom category removes it from every recipe that used it (recipes themselves are kept). */
    suspend fun deleteCustomCategory(id: String): Int {
        val c = db.categories().all().firstOrNull { it.id == id } ?: return 0
        if (c.builtIn) return 0
        var affected = 0
        db.recipes().all().forEach { e ->
            val m = e.toModel()
            if (id in m.categoryIds) { affected++; db.recipes().upsert(m.copy(categoryIds = m.categoryIds - id).toEntity()) }
        }
        db.categories().delete(id)
        return affected
    }

    suspend fun recipesUsingCategory(id: String): Int = db.recipes().all().count { id in it.toModel().categoryIds }

    // ---- meal plan ----
    // ---- meal plan ----
    fun meals(from: LocalDate, to: LocalDate): Flow<List<MealEntry>> = db.meals().observeRange(from.toString(), to.toString()).map { l -> Meals.ordered(l.map { it.toModel() }) }
    suspend fun mealsFor(from: LocalDate, to: LocalDate) = Meals.ordered(db.meals().range(from.toString(), to.toString()).map { it.toModel() })

    /** Adds dishes at the end of their meal, each with a new id. Returns what was added, for undo. */
    suspend fun addMeals(entries: List<MealEntry>): List<MealEntry> {
        if (entries.isEmpty()) return emptyList()
        val last = HashMap<Pair<String, String>, Int>()
        db.meals().range(entries.minOf { it.date }, entries.maxOf { it.date }).forEach { last.merge(it.date to it.slot, it.position, ::maxOf) }
        val added = entries.map { e ->
            val key = e.date to e.slot
            val position = (last[key] ?: -1) + 1
            last[key] = position
            e.copy(id = newId(), position = position)
        }
        db.meals().upsertAll(added.map { it.toEntity() })
        return added
    }

    suspend fun addMeal(date: LocalDate, recipe: Recipe, servings: Int?, slot: MealSlot = MealSlot.DINNER): MealEntry =
        addMeals(listOf(MealEntry(date.toString(), recipe.id, servings, slot = slot.name, course = Meals.courseOf(recipe).name))).single()

    suspend fun updateMeal(e: MealEntry) = db.meals().upsertAll(listOf(e.toEntity()))
    suspend fun removeMeals(entries: List<MealEntry>) { entries.chunked(500).forEach { c -> db.meals().delete(c.map { it.id }) } }
    suspend fun restoreMeals(entries: List<MealEntry>) = db.meals().upsertAll(entries.map { it.toEntity() })

    suspend fun moveMeal(e: MealEntry, date: LocalDate, slot: MealSlot) {
        val last = db.meals().range(date.toString(), date.toString()).filter { it.slot == slot.name && it.id != e.id }.maxOfOrNull { it.position } ?: -1
        updateMeal(e.copy(date = date.toString(), slot = slot.name, position = last + 1))
    }

    /** Moves a dish one place up or down within its meal. */
    suspend fun reorderMeal(e: MealEntry, by: Int) {
        val meal = db.meals().range(e.date, e.date).filter { it.slot == e.slot }.map { it.toModel() }.sortedWith(compareBy({ it.position }, { it.id })).toMutableList()
        val from = meal.indexOfFirst { it.id == e.id }
        val to = from + by
        if (from < 0 || to !in meal.indices) return
        meal.add(to, meal.removeAt(from))
        db.meals().upsertAll(meal.mapIndexed { i, m -> m.copy(position = i).toEntity() })
    }

    /** Has this recipe on today's plan: cooking it ticks it off. */
    suspend fun markCooked(recipeId: String, date: LocalDate) {
        val found = db.meals().range(date.toString(), date.toString()).firstOrNull { it.recipeId == recipeId && !it.cooked && !it.leftover } ?: return
        db.meals().upsertAll(listOf(found.copy(cooked = true)))
    }

    fun notes(from: LocalDate, to: LocalDate): Flow<List<DayNote>> = db.meals().observeNotes(from.toString(), to.toString()).map { l -> l.map { it.toModel() } }
    suspend fun setNote(date: LocalDate, text: String) {
        if (text.isBlank()) db.meals().deleteNote(date.toString()) else db.meals().upsertNotes(listOf(DayNoteEntity(date.toString(), text.trim().take(500))))
    }

    fun menus(): Flow<List<WeekMenu>> = db.meals().observeMenus().map { l -> l.map { it.toModel() } }
    suspend fun saveMenu(name: String, week: LocalDate): Boolean {
        val items = Meals.menuItems(week, mealsFor(week, week.plusDays(6)))
        if (items.isEmpty()) return false
        val clean = name.trim().take(60).ifEmpty { "My menu" }
        // Saving under a name already used replaces that menu.
        val id = db.meals().menus().firstOrNull { it.name.equals(clean, ignoreCase = true) }?.id ?: newId()
        db.meals().upsertMenus(listOf(WeekMenu(id, clean, items, clock()).toEntity()))
        return true
    }
    suspend fun deleteMenu(id: String) = db.meals().deleteMenu(id)

    /** Adds a saved menu to [week]. Dishes whose recipe has been deleted are left out. */
    suspend fun applyMenu(menu: WeekMenu, week: LocalDate): List<MealEntry> {
        val have = db.recipes().all().mapTo(hashSetOf()) { it.id }
        return addMeals(menu.items.filter { it.recipeId.isEmpty() || it.recipeId in have }.map {
            MealEntry(week.plusDays(it.day.toLong()).toString(), it.recipeId, it.servings, slot = it.slot, title = it.title, course = it.course)
        })
    }

    /** Adds a copy of one week's dishes to another week, on the same weekdays. */
    suspend fun copyWeek(from: LocalDate, to: LocalDate): List<MealEntry> =
        addMeals(mealsFor(from, from.plusDays(6)).map { it.copy(date = LocalDate.parse(it.date).plusDays(ChronoUnit.DAYS.between(from, to)).toString(), cooked = false) })

    data class CookSession(val recipeId: String, val stepIndex: Int, val completed: Set<Int>, val timer: CookTimer, val timerStep: Int, val finished: Boolean)
    private fun CookStateEntity.toSession() = CookSession(recipeId, stepIndex,
        runCatching { json.decodeFromString(ListSerializer(Int.serializer()), completedJson).toSet() }.getOrDefault(emptySet()),
        CookTimer(totalMs, remainingMs, endAtMs), timerStep, finished)

    suspend fun cookSession(recipeId: String): CookSession? = db.cook().get(recipeId)?.toSession()
    suspend fun activeCookSession(): CookSession? = db.cook().active()?.toSession()
    fun observeActiveCook(): Flow<CookSession?> = db.cook().observeActive().map { it?.toSession() }
    suspend fun saveCookSession(s: CookSession) = db.cook().upsert(CookStateEntity(s.recipeId, s.stepIndex,
        json.encodeToString(ListSerializer(Int.serializer()), s.completed.sorted()), s.timer.totalMs, s.timer.remainingMs, s.timer.endAtMs, s.timerStep, clock(), s.finished))
    suspend fun clearCookSession(recipeId: String) = db.cook().delete(recipeId)
}
