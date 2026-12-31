package com.mundymorning.touchrecipe.data

import com.mundymorning.touchrecipe.core.planner.MealSlot
import com.mundymorning.touchrecipe.core.planner.Meals
import java.time.temporal.ChronoUnit
import com.mundymorning.touchrecipe.core.categories.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.timer.CookTimer
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * Turns stored rows into recipes, and hands back the same objects for rows that have not changed. Ticking one ingredient makes the
 * database send the whole list again; without this every recipe in a large collection would be read from JSON each time.
 */
internal class RecipeReader {
    private var last: Map<String, Pair<RecipeEntity, Recipe>> = emptyMap()
    @Synchronized fun read(rows: List<RecipeEntity>): List<Recipe> {
        val next = HashMap<String, Pair<RecipeEntity, Recipe>>(rows.size * 2)
        val out = rows.map { e -> (last[e.id]?.takeIf { it.first == e } ?: (e to e.toModel())).also { next[e.id] = it }.second }
        last = next
        return out
    }
}

enum class MergeResult { ADDED, UPDATED, KEPT_MINE }

class Repository(val db: AppDatabase, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val reader = RecipeReader()

    // ---- recipes ----
    /** Every recipe, newest first, without the raw imported text. Read away from the main thread. */
    fun recipes(): Flow<List<Recipe>> = db.recipes().observeAll().map(reader::read).flowOn(Dispatchers.Default)
    fun recipe(id: String): Flow<Recipe?> = db.recipes().observe(id).map { it?.toModel() }
    suspend fun getRecipe(id: String): Recipe? = db.recipes().get(id)?.toModel()
    suspend fun recipeCount() = db.recipes().count()
    fun howMany(): Flow<Int> = db.recipes().observeCount()
    /** How many recipes were added or changed after a moment in time: what a backup made then would be missing. */
    fun recipesChangedSince(at: Long): Flow<Int> = db.recipes().observeChangedSince(at)
    suspend fun changedSince(at: Long): Int = db.recipes().countChangedSince(at) + db.cookbooks().countChangedSince(at)
    suspend fun allRecipes(): List<Recipe> = db.recipes().all().map { it.toModel() }.sortedByDescending { it.updatedAt }
    fun variationsOf(id: String): Flow<List<RecipeName>> = db.recipes().observeVariations(id)
    fun nameOf(id: String): Flow<RecipeName?> = db.recipes().observeName(id)

    /**
     * Saves a recipe. What was stored before is kept as an earlier version whenever something a person wrote is different,
     * so no save can lose words: see [versions]. The database either has the whole change or none of it.
     */
    suspend fun saveRecipe(r: Recipe, why: Kept = Kept.EDITED): Recipe = db.withTransaction { write(r, why) }

    /** Changes the stored recipe as it is right now, never an older copy held by a screen. Null when it no longer exists. */
    suspend fun editRecipe(id: String, why: Kept = Kept.EDITED, f: (Recipe) -> Recipe): Recipe? = db.withTransaction {
        db.recipes().get(id)?.let { write(f(it.toModel()).copy(id = id), why) }
    }

    private suspend fun write(r: Recipe, why: Kept): Recipe {
        val now = clock()
        val existing = db.recipes().get(r.id)
        val saved = r.copy(createdAt = existing?.createdAt ?: r.createdAt.takeIf { it > 0 } ?: now, updatedAt = now,
            // the text a recipe was imported from is only ever added, never taken away by an edit
            rawSource = r.rawSource ?: existing?.rawSource)
        if (existing != null) keepIfChanged(existing, saved, why, now)
        db.recipes().upsert(saved.toEntity())
        return saved
    }

    private suspend fun keepIfChanged(existing: RecipeEntity, next: Recipe, why: Kept, now: Long) {
        val old = existing.toModel()
        val intact = existing.isIntact()
        if (intact && RecipeCompare.sameContent(old, next)) return
        db.history().insert(kept(old.copy(rawSource = old.rawSource?.takeIf { it != next.rawSource }), why, now, KeptExtra(unreadable = if (intact) emptyMap() else existing.storedText())))
        db.history().beyond(existing.id, KEEP_VERSIONS).takeIf { it.isNotEmpty() }?.let { db.history().delete(it) }
    }

    private fun RecipeEntity.storedText() = mapOf("ingredients" to ingredientsJson, "directions" to directionsJson, "categories" to categoryIdsJson, "family" to familyJson.orEmpty())
    private fun kept(r: Recipe, kind: Kept, at: Long, extra: KeptExtra) =
        HistoryEntity(newId(), r.id, kind.name, at, r.title, r.photo, json.encodeToString(Recipe.serializer(), r), json.encodeToString(KeptExtra.serializer(), extra))

    private fun HistoryEntity.toModel(): KeptVersion? {
        val r = runCatching { json.decodeFromString(Recipe.serializer(), body) }.getOrNull() ?: return null
        return KeptVersion(id, recipeId, runCatching { Kept.valueOf(kind) }.getOrDefault(Kept.EDITED), at, title, photo, r,
            runCatching { json.decodeFromString(KeptExtra.serializer(), extra) }.getOrDefault(KeptExtra()))
    }

    /** Moves a recipe to Recently deleted, with its places on the meal plan. It stays there until the person removes it for good. */
    suspend fun deleteRecipe(id: String): Recipe? = db.withTransaction {
        val e = db.recipes().get(id) ?: return@withTransaction null
        val r = e.toModel()
        val meals = db.meals().forRecipe(id).map { it.toModel() }
        db.history().deletedRow(id)?.let { db.history().delete(listOf(it.id)) }   // one place per recipe: the newest deletion holds everything
        db.history().insert(kept(r, Kept.DELETED, clock(), KeptExtra(meals, if (e.isIntact()) emptyMap() else e.storedText())))
        db.recipes().delete(id); db.meals().deleteForRecipe(id); db.cook().delete(id)
        r
    }

    /** Undoes a delete, or puts back exactly the version given (the undo of a replace). */
    /** Undoes an addition made a moment ago. Unlike deleting, it leaves nothing in Recently deleted. */
    suspend fun takeBack(ids: List<String>) { ids.chunked(500).forEach { l -> db.withTransaction { l.forEach { db.recipes().delete(it) } } } }

    suspend fun restoreRecipe(r: Recipe) { db.withTransaction {
        val gone = db.history().deletedRow(r.id)
        db.recipes().upsert(r.toEntity())
        gone?.toModel()?.let { restoreMeals(it.extra.meals) }
        // the kept copy has done its job once it is the current version again
        val spent = listOfNotNull(gone?.id) + db.history().versions(r.id).mapNotNull { it.toModel() }.filter { RecipeCompare.sameContent(it.recipe, r) }.map { it.id }
        if (spent.isNotEmpty()) db.history().delete(spent)
    } }

    /** Recently deleted recipes, newest first. */
    fun deletedRecipes(): Flow<List<KeptVersion>> = db.history().observeDeleted().map { l -> l.mapNotNull { it.toModel() } }.flowOn(Dispatchers.Default)

    /** Brings a deleted recipe back. If a recipe with the same id is in the collection again, this one comes back beside it, never over it. */
    suspend fun bringBack(keptId: String): Recipe? = db.withTransaction {
        val k = db.history().get(keptId)?.toModel() ?: return@withTransaction null
        val taken = db.recipes().get(k.recipeId) != null
        val r = if (taken) k.recipe.copy(id = newId(), title = k.recipe.title + " (brought back)") else k.recipe.copy(id = k.recipeId)
        db.recipes().upsert(r.toEntity())
        restoreMeals(k.extra.meals.map { if (taken) it.copy(id = newId(), recipeId = r.id) else it })
        db.history().delete(listOf(keptId))
        r
    }

    /** Removes deleted recipes for good, with their earlier versions. The caller tidies the photos and originals afterwards. */
    suspend fun forgetDeleted(keptIds: List<String>): List<KeptVersion> = db.withTransaction {
        keptIds.mapNotNull { db.history().get(it)?.toModel() }.onEach { k ->
            db.history().delete(listOf(k.id))
            if (db.recipes().get(k.recipeId) == null) db.history().deleteForRecipe(k.recipeId)
        }
    }

    /** Earlier versions of a recipe, newest first. */
    fun versions(recipeId: String): Flow<List<KeptVersion>> = db.history().observeVersions(recipeId).map { l -> l.mapNotNull { it.toModel() } }.flowOn(Dispatchers.Default)

    /** Makes an earlier version the current one. What is there now becomes an earlier version, so this can always be undone the same way. */
    suspend fun returnTo(keptId: String): Recipe? = db.withTransaction {
        val k = db.history().get(keptId)?.toModel() ?: return@withTransaction null
        val now = db.recipes().get(k.recipeId)?.toModel() ?: return@withTransaction null
        write(k.recipe.copy(id = now.id, favorite = now.favorite, rating = now.rating, categoryIds = now.categoryIds), Kept.EDITED).also { db.history().delete(listOf(keptId)) }
    }

    suspend fun setFavorite(id: String, fav: Boolean) = db.recipes().setFavorite(id, fav)
    suspend fun setRating(id: String, rating: Int) = db.recipes().setRating(id, normalizeRating(rating))

    /** Ticks while cooking or shopping. Keeps updatedAt: checking boxes isn't an edit. Each change starts from what is stored, so quick taps never undo each other. */
    suspend fun updateIngredients(id: String, f: (List<Ingredient>) -> List<Ingredient>) { db.withTransaction {
        val e = db.recipes().get(id) ?: return@withTransaction
        val r = e.toModel(); val next = r.copy(ingredients = f(r.ingredients))
        keepIfChanged(e, next, Kept.EDITED, clock())
        db.recipes().upsert(next.toEntity())
    } }

    /** Puts a recipe in a category or takes it out, starting from what is stored so quick taps never undo each other. */
    suspend fun toggleCategory(recipeId: String, categoryId: String) { db.withTransaction {
        val r = db.recipes().get(recipeId)?.toModel() ?: return@withTransaction
        db.recipes().upsert(r.copy(categoryIds = if (categoryId in r.categoryIds) r.categoryIds - categoryId else r.categoryIds + categoryId).toEntity())
    } }

    // ---- cookbooks ----
    fun cookbooks(): Flow<List<Cookbook>> = db.cookbooks().observeAll().map { l -> l.map { it.toModel() } }
    fun cookbook(id: String): Flow<Cookbook?> = db.cookbooks().observe(id).map { it?.toModel() }
    suspend fun getCookbook(id: String): Cookbook? = db.cookbooks().get(id)?.toModel()
    suspend fun saveCookbook(b: Cookbook): Cookbook {
        val now = clock()
        return b.copy(createdAt = b.createdAt.takeIf { it > 0 } ?: now, updatedAt = now).also { db.cookbooks().upsert(it.toEntity()) }
    }
    suspend fun editCookbook(id: String, f: (Cookbook) -> Cookbook): Cookbook? = db.withTransaction { getCookbook(id)?.let { saveCookbook(f(it).copy(id = id)) } }
    suspend fun deleteCookbook(id: String): Cookbook? = db.withTransaction { getCookbook(id)?.also { db.cookbooks().delete(id) } }

    /**
     * Takes in a recipe from a backup, inside the caller's transaction. A newer version replaces the one here and the replaced one is
     * kept as an earlier version; an older or equal one changes nothing. A file made by an app that does not know family stories
     * never takes a story away.
     */
    internal suspend fun mergeIn(r: Recipe): MergeResult {
        val e = db.recipes().get(r.id)
        if (e == null) { db.recipes().upsert(r.toEntity()); return MergeResult.ADDED }
        if (e.updatedAt >= r.updatedAt) return MergeResult.KEPT_MINE
        val next = keepingWhatOnlyIHave(r, e.toModel())
        keepIfChanged(e, next, Kept.REPLACED, clock())
        db.recipes().upsert(next.toEntity())
        return MergeResult.UPDATED
    }

    /** Every photo-store file named by a recipe, an earlier version, a deleted recipe or a cookbook. */
    suspend fun photoNames(): Set<String> {
        val out = HashSet<String>()
        db.recipes().all().forEach { out += it.toModel().photoFiles }
        db.history().bodies().forEach { b -> runCatching { json.decodeFromString(Recipe.serializer(), b) }.getOrNull()?.let { out += it.photoFiles } }
        db.cookbooks().all().forEach { b -> b.toModel().cover?.let { out += it } }
        return out
    }

    /** Empties everything a person made here. Used by "Delete everything" and by a restore that replaces, inside its transaction. */
    suspend fun clearEverything() { db.withTransaction {
        db.recipes().clear(); db.history().clear(); db.cookbooks().clear()
        db.meals().clear(); db.meals().clearNotes(); db.meals().clearMenus()
        db.grocery().clear(); db.cook().clear()
    } }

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
        if (c.builtIn) return CategoryResult.Rejected("Built-in categories can’t be renamed. Turn them off instead.")
        val v = CategoryRules.validateRename(id, name, all.map { it.toModel() })
        if (v is CategoryResult.Ok) db.categories().upsert(c.copy(name = v.name))
        return v
    }

    /** Deleting a custom category removes it from every recipe that used it (recipes themselves are kept). */
    suspend fun deleteCustomCategory(id: String): Int = db.withTransaction {
        val c = db.categories().all().firstOrNull { it.id == id } ?: return@withTransaction 0
        if (c.builtIn) return@withTransaction 0
        var affected = 0
        db.recipes().all().forEach { e ->
            val m = e.toModel()
            if (id in m.categoryIds) { affected++; db.recipes().upsert(m.copy(categoryIds = m.categoryIds - id).toEntity()) }
        }
        db.categories().delete(id)
        affected
    }

    suspend fun recipesUsingCategory(id: String): Int = db.recipes().listed().count { id in it.toModel().categoryIds }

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
        val have = db.recipes().ids().toHashSet()
        return addMeals(menu.items.filter { it.recipeId.isEmpty() || it.recipeId in have }.map {
            MealEntry(week.plusDays(it.day.toLong()).toString(), it.recipeId, it.servings, slot = it.slot, title = it.title, course = it.course)
        })
    }

    /** Adds a copy of one week's dishes to another week, on the same weekdays. */
    suspend fun copyWeek(from: LocalDate, to: LocalDate): List<MealEntry> =
        addMeals(mealsFor(from, from.plusDays(6)).map { it.copy(date = LocalDate.parse(it.date).plusDays(ChronoUnit.DAYS.between(from, to)).toString(), cooked = false) })

    /** [timer] belongs to step [timerStep]; [others] are the timers of other steps, still counting or waiting to be dismissed. */
    data class CookSession(val recipeId: String, val stepIndex: Int, val completed: Set<Int>, val timer: CookTimer, val timerStep: Int, val finished: Boolean,
        val servings: Int? = null, val others: List<StepTimer> = emptyList(), val updatedAt: Long = 0L)
    private fun CookStateEntity.toSession() = CookSession(recipeId, stepIndex,
        runCatching { json.decodeFromString(ListSerializer(Int.serializer()), completedJson).toSet() }.getOrDefault(emptySet()),
        CookTimer(totalMs, remainingMs, endAtMs), timerStep, finished, servings,
        if (timersJson.isBlank()) emptyList() else runCatching { json.decodeFromString(ListSerializer(StepTimer.serializer()), timersJson) }.getOrDefault(emptyList()), updatedAt)

    suspend fun cookSession(recipeId: String): CookSession? = db.cook().get(recipeId)?.toSession()
    suspend fun activeCookSession(): CookSession? = db.cook().active()?.toSession()
    fun observeActiveCook(): Flow<CookSession?> = db.cook().observeActive().map { it?.toSession() }
    suspend fun saveCookSession(s: CookSession) = db.cook().upsert(CookStateEntity(s.recipeId, s.stepIndex,
        json.encodeToString(ListSerializer(Int.serializer()), s.completed.sorted()), s.timer.totalMs, s.timer.remainingMs, s.timer.endAtMs, s.timerStep, clock(), s.finished,
        s.servings, if (s.others.isEmpty()) "" else json.encodeToString(ListSerializer(StepTimer.serializer()), s.others)))
    suspend fun clearCookSession(recipeId: String) = db.cook().delete(recipeId)

    companion object {
        /** An incoming version fills in, but never empties, what an older app or a shorter file does not carry. */
        fun keepingWhatOnlyIHave(incoming: Recipe, mine: Recipe): Recipe {
            val images = mine.directions.filter { it.image != null }.associateBy { it.id }
            return incoming.copy(family = incoming.family?.takeIf { !it.isEmpty } ?: mine.family, variationOf = incoming.variationOf ?: mine.variationOf, variationOfTitle = incoming.variationOfTitle ?: mine.variationOfTitle,
                rawSource = incoming.rawSource ?: mine.rawSource, directions = incoming.directions.map { d -> if (d.image == null && images[d.id] != null) d.copy(image = images.getValue(d.id).image) else d })
        }

        /** Earlier versions kept for each recipe. Enough for years of small changes; the text of a version is a few kilobytes. */
        const val KEEP_VERSIONS = 30
    }
}
