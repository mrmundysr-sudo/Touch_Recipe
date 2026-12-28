package com.mundymorning.touchrecipe.data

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

    suspend fun deleteRecipe(id: String): Recipe? {
        val r = getRecipe(id)
        db.recipes().delete(id); db.meals().deleteForRecipe(id); db.cook().delete(id)
        return r
    }

    /** Restores a recipe removed by [deleteRecipe] (undo). Meal-plan entries are not restored. */
    suspend fun restoreRecipe(r: Recipe) { db.recipes().upsert(r.toEntity()) }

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
    fun meals(from: LocalDate, to: LocalDate): Flow<List<MealEntry>> = db.meals().observeRange(from.toString(), to.toString()).map { l -> l.map { it.toModel() } }
    suspend fun mealsFor(from: LocalDate, to: LocalDate) = db.meals().range(from.toString(), to.toString()).map { it.toModel() }
    suspend fun assignMeal(date: LocalDate, recipeId: String, servings: Int?) = db.meals().upsert(MealEntry(date.toString(), recipeId, servings).toEntity())
    suspend fun removeMeal(date: LocalDate) = db.meals().delete(date.toString())

    // ---- cook mode ----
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
