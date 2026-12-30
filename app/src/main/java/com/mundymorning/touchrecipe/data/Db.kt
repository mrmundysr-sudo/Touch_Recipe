package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.room.*
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

private val dbJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Entity(tableName = "recipes", indices = [Index("favorite"), Index("updatedAt")])
data class RecipeEntity(
    @PrimaryKey val id: String,
    val title: String, val description: String, val notes: String, val photo: String?,
    val sourceUrl: String?, val sourceName: String?, val cuisine: String?,
    val prepMinutes: Int?, val cookMinutes: Int?, val totalMinutes: Int?, val servings: Int?,
    val ingredientsJson: String, val directionsJson: String, val categoryIdsJson: String,
    val favorite: Boolean, val rawSource: String?, val createdAt: Long, val updatedAt: Long,
    val searchText: String,
    @ColumnInfo(defaultValue = "0") val rating: Int = 0,
    /** FamilyStory as JSON; null for an ordinary recipe. */
    val familyJson: String? = null,
    val variationOf: String? = null, val variationOfTitle: String? = null,
)

/** An earlier version of a recipe, or a deleted one. [body] is the whole recipe as JSON; [extra] is a KeptExtra. Nothing here is removed on a timer. */
@Entity(tableName = "recipe_history", indices = [Index("recipeId"), Index("kind", "at")])
data class HistoryEntity(
    @PrimaryKey val id: String, val recipeId: String, val kind: String, val at: Long,
    val title: String, val photo: String?, val body: String, val extra: String,
)

/** A family cookbook. The chapters, dedication and cover are JSON, so a later print edition can add to them without another migration. */
@Entity(tableName = "cookbooks")
data class CookbookEntity(@PrimaryKey val id: String, val title: String, val body: String, val createdAt: Long, val updatedAt: Long)

@Entity(tableName = "categories")
data class CategoryEntity(@PrimaryKey val id: String, val name: String, val groupName: String, val builtIn: Boolean, val enabled: Boolean, val sortOrder: Int)

@Entity(tableName = "meals", indices = [Index("date"), Index("recipeId")])
data class MealEntity(
    @PrimaryKey val id: String, val date: String, val slot: String, val position: Int, val recipeId: String,
    val title: String, val course: String, val servings: Int?, val cooked: Boolean, val leftover: Boolean,
)

@Entity(tableName = "day_notes")
data class DayNoteEntity(@PrimaryKey val date: String, val text: String)

@Entity(tableName = "week_menus")
data class MenuEntity(@PrimaryKey val id: String, val name: String, val itemsJson: String, val createdAt: Long)

@Entity(tableName = "grocery_items", indices = [Index("weekStart")])
data class GroceryEntity(
    @PrimaryKey val id: String, val weekStart: String, val name: String, val quantityText: String, val aisle: String,
    val checked: Boolean, val sortIndex: Int, val key: String, val generated: Boolean, val edited: Boolean, val sourcesJson: String,
)

@Entity(tableName = "grocery_aisles")
data class AisleEntity(@PrimaryKey val name: String, val sortOrder: Int)

/** Persisted Cook Mode progress and timer so leaving the screen or process death never loses state. */
@Entity(tableName = "cook_state")
data class CookStateEntity(
    @PrimaryKey val recipeId: String, val stepIndex: Int, val completedJson: String,
    val totalMs: Long, val remainingMs: Long, val endAtMs: Long?, val timerStep: Int, val updatedAt: Long, val finished: Boolean,
    /** The servings chosen for this cooking, so coming back shows the same amounts. */
    val servings: Int? = null,
    /** Timers of the other steps (List<StepTimer>), so the rice can count down while the sauce simmers. */
    @ColumnInfo(defaultValue = "") val timersJson: String = "",
)

fun Recipe.toEntity() = RecipeEntity(
    id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings,
    dbJson.encodeToString(ListSerializer(Ingredient.serializer()), ingredients),
    dbJson.encodeToString(ListSerializer(Direction.serializer()), directions),
    dbJson.encodeToString(ListSerializer(String.serializer()), categoryIds),
    favorite, rawSource, createdAt, updatedAt, searchText, normalizeRating(rating),
    family?.takeIf { !it.isEmpty }?.let { dbJson.encodeToString(FamilyStory.serializer(), it) }, variationOf, variationOfTitle,
)

/** Reads a stored list. If part of it cannot be read, the lines that can be are still returned: one bad line never empties a recipe. */
private fun <T> readList(item: KSerializer<T>, text: String): List<T> =
    runCatching { dbJson.decodeFromString(ListSerializer(item), text) }.getOrElse {
        runCatching { dbJson.parseToJsonElement(text).jsonArray.mapNotNull { e -> runCatching { dbJson.decodeFromJsonElement(item, e) }.getOrNull() } }.getOrDefault(emptyList())
    }

private fun <T> readable(item: KSerializer<T>, text: String) = runCatching { dbJson.decodeFromString(ListSerializer(item), text) }.isSuccess

/** False when some of this row could not be read (see [readList]); its stored text is then kept in the history before anything overwrites it. */
fun RecipeEntity.isIntact(): Boolean = readable(Ingredient.serializer(), ingredientsJson) && readable(Direction.serializer(), directionsJson) && readable(String.serializer(), categoryIdsJson) &&
    (familyJson?.let { t -> runCatching { dbJson.decodeFromString(FamilyStory.serializer(), t) }.isSuccess } ?: true)

fun RecipeEntity.toModel() = Recipe(
    id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings,
    readList(Ingredient.serializer(), ingredientsJson), readList(Direction.serializer(), directionsJson), readList(String.serializer(), categoryIdsJson),
    favorite, rawSource, createdAt, updatedAt, rating = normalizeRating(rating),
    family = familyJson?.let { t -> runCatching { dbJson.decodeFromString(FamilyStory.serializer(), t) }.getOrNull() }, variationOf = variationOf, variationOfTitle = variationOfTitle,
)

fun CookbookEntity.toModel(): Cookbook = (runCatching { dbJson.decodeFromString(Cookbook.serializer(), body) }.getOrNull() ?: Cookbook()).copy(id = id, title = title, createdAt = createdAt, updatedAt = updatedAt)
fun Cookbook.toEntity() = CookbookEntity(id, title, dbJson.encodeToString(Cookbook.serializer(), this), createdAt, updatedAt)

fun CategoryEntity.toModel() = Category(id, name, groupName, builtIn, enabled, sortOrder)
fun Category.toEntity() = CategoryEntity(id, name, group, builtIn, enabled, sortOrder)
fun MealEntity.toModel() = MealEntry(date, recipeId, servings, id, slot, title, course, position, cooked, leftover)
fun MealEntry.toEntity() = withId().let { MealEntity(it.id, it.date, it.slot, it.position, it.recipeId, it.title, it.course, it.servings, it.cooked, it.leftover) }
fun DayNoteEntity.toModel() = DayNote(date, text)
fun DayNote.toEntity() = DayNoteEntity(date, text)
fun MenuEntity.toModel() = WeekMenu(id, name, runCatching { dbJson.decodeFromString(ListSerializer(MenuItem.serializer()), itemsJson) }.getOrDefault(emptyList()), createdAt)
fun WeekMenu.toEntity() = MenuEntity(id, name, dbJson.encodeToString(ListSerializer(MenuItem.serializer()), items), createdAt)
fun GroceryEntity.toModel() = GroceryItem(id, weekStart, name, quantityText, aisle, checked, sortIndex, key, generated, edited,
    runCatching { dbJson.decodeFromString(ListSerializer(SourceRef.serializer()), sourcesJson) }.getOrDefault(emptyList()))
fun GroceryItem.toEntity() = GroceryEntity(id, weekStart, name, quantityText, aisle, checked, sortIndex, key, generated, edited,
    dbJson.encodeToString(ListSerializer(SourceRef.serializer()), sources))

/** Every column of a recipe except the raw imported text (up to 60 KB each), which no list shows. */
private const val LISTED = "id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings, ingredientsJson, directionsJson, categoryIdsJson, favorite, NULL AS rawSource, createdAt, updatedAt, searchText, rating, familyJson, variationOf, variationOfTitle"

@Dao
interface RecipeDao {
    /** For lists: `rawSource` is left out. [Repository.saveRecipe] keeps the stored one when a recipe comes back without it. */
    @Query("SELECT $LISTED FROM recipes ORDER BY updatedAt DESC, id") fun observeAll(): Flow<List<RecipeEntity>>
    @Query("SELECT $LISTED FROM recipes ORDER BY updatedAt DESC, id") suspend fun listed(): List<RecipeEntity>
    @Query("SELECT id FROM recipes") suspend fun ids(): List<String>
    @Query("SELECT id, title FROM recipes WHERE variationOf = :id ORDER BY title COLLATE NOCASE") fun observeVariations(id: String): Flow<List<RecipeName>>
    @Query("SELECT id, title FROM recipes WHERE id = :id") fun observeName(id: String): Flow<RecipeName?>
    @Query("SELECT COUNT(*) FROM recipes") fun observeCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM recipes WHERE updatedAt > :since") fun observeChangedSince(since: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM recipes WHERE updatedAt > :since") suspend fun countChangedSince(since: Long): Int
    @Query("SELECT * FROM recipes WHERE id = :id") fun observe(id: String): Flow<RecipeEntity?>
    @Query("SELECT * FROM recipes WHERE id = :id") suspend fun get(id: String): RecipeEntity?
    @Query("SELECT * FROM recipes") suspend fun all(): List<RecipeEntity>
    @Query("SELECT COUNT(*) FROM recipes") suspend fun count(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: RecipeEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(e: List<RecipeEntity>)
    @Query("DELETE FROM recipes WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM recipes") suspend fun clear()
    @Query("UPDATE recipes SET favorite = :fav WHERE id = :id") suspend fun setFavorite(id: String, fav: Boolean)
    @Query("UPDATE recipes SET rating = :rating WHERE id = :id") suspend fun setRating(id: String, rating: Int)
}

data class RecipeName(val id: String, val title: String)

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(e: HistoryEntity)
    @Query("SELECT * FROM recipe_history WHERE id = :id") suspend fun get(id: String): HistoryEntity?
    @Query("SELECT * FROM recipe_history WHERE kind = 'DELETED' ORDER BY at DESC, id") fun observeDeleted(): Flow<List<HistoryEntity>>
    @Query("SELECT * FROM recipe_history WHERE kind = 'DELETED' ORDER BY at DESC, id") suspend fun deleted(): List<HistoryEntity>
    @Query("SELECT * FROM recipe_history WHERE recipeId = :recipeId AND kind = 'DELETED' ORDER BY at DESC LIMIT 1") suspend fun deletedRow(recipeId: String): HistoryEntity?
    @Query("SELECT * FROM recipe_history WHERE recipeId = :recipeId AND kind != 'DELETED' ORDER BY at DESC, id") fun observeVersions(recipeId: String): Flow<List<HistoryEntity>>
    @Query("SELECT * FROM recipe_history WHERE recipeId = :recipeId AND kind != 'DELETED' ORDER BY at DESC, id") suspend fun versions(recipeId: String): List<HistoryEntity>
    @Query("SELECT id FROM recipe_history WHERE recipeId = :recipeId AND kind != 'DELETED' ORDER BY at DESC, id LIMIT -1 OFFSET :keep") suspend fun beyond(recipeId: String, keep: Int): List<String>
    @Query("SELECT body FROM recipe_history") suspend fun bodies(): List<String>
    @Query("DELETE FROM recipe_history WHERE id IN (:ids)") suspend fun delete(ids: List<String>)
    @Query("DELETE FROM recipe_history WHERE recipeId = :recipeId") suspend fun deleteForRecipe(recipeId: String)
    @Query("DELETE FROM recipe_history") suspend fun clear()
}

@Dao
interface CookbookDao {
    @Query("SELECT * FROM cookbooks ORDER BY title COLLATE NOCASE, id") fun observeAll(): Flow<List<CookbookEntity>>
    @Query("SELECT * FROM cookbooks WHERE id = :id") fun observe(id: String): Flow<CookbookEntity?>
    @Query("SELECT * FROM cookbooks WHERE id = :id") suspend fun get(id: String): CookbookEntity?
    @Query("SELECT * FROM cookbooks") suspend fun all(): List<CookbookEntity>
    @Query("SELECT COUNT(*) FROM cookbooks WHERE updatedAt > :since") suspend fun countChangedSince(since: Long): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: CookbookEntity)
    @Query("DELETE FROM cookbooks WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM cookbooks") suspend fun clear()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY builtIn DESC, sortOrder, name") fun observeAll(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories") suspend fun all(): List<CategoryEntity>
    @Query("SELECT COUNT(*) FROM categories") suspend fun count(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: CategoryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(e: List<CategoryEntity>)
    @Query("DELETE FROM categories WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM categories") suspend fun clear()
}

@Dao
interface MealDao {
    @Query("SELECT * FROM meals WHERE date >= :from AND date <= :to ORDER BY date, position, id") fun observeRange(from: String, to: String): Flow<List<MealEntity>>
    @Query("SELECT * FROM meals WHERE date >= :from AND date <= :to ORDER BY date, position, id") suspend fun range(from: String, to: String): List<MealEntity>
    @Query("SELECT * FROM meals") suspend fun all(): List<MealEntity>
    @Query("SELECT * FROM meals WHERE id = :id") suspend fun get(id: String): MealEntity?
    @Query("SELECT * FROM meals WHERE recipeId = :recipeId") suspend fun forRecipe(recipeId: String): List<MealEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(e: List<MealEntity>)
    @Query("DELETE FROM meals WHERE id IN (:ids)") suspend fun delete(ids: List<String>)
    @Query("DELETE FROM meals WHERE recipeId = :recipeId") suspend fun deleteForRecipe(recipeId: String)
    @Query("DELETE FROM meals") suspend fun clear()

    @Query("SELECT * FROM day_notes WHERE date >= :from AND date <= :to") fun observeNotes(from: String, to: String): Flow<List<DayNoteEntity>>
    @Query("SELECT * FROM day_notes") suspend fun notes(): List<DayNoteEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertNotes(e: List<DayNoteEntity>)
    @Query("DELETE FROM day_notes WHERE date = :date") suspend fun deleteNote(date: String)
    @Query("DELETE FROM day_notes") suspend fun clearNotes()

    @Query("SELECT * FROM week_menus ORDER BY name COLLATE NOCASE") fun observeMenus(): Flow<List<MenuEntity>>
    @Query("SELECT * FROM week_menus") suspend fun menus(): List<MenuEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMenus(e: List<MenuEntity>)
    @Query("DELETE FROM week_menus WHERE id = :id") suspend fun deleteMenu(id: String)
    @Query("DELETE FROM week_menus") suspend fun clearMenus()
}

@Dao
interface GroceryDao {
    @Query("SELECT * FROM grocery_items WHERE weekStart = :week ORDER BY sortIndex, name") fun observeWeek(week: String): Flow<List<GroceryEntity>>
    @Query("SELECT * FROM grocery_items WHERE weekStart = :week ORDER BY sortIndex, name") suspend fun week(week: String): List<GroceryEntity>
    @Query("SELECT * FROM grocery_items") suspend fun all(): List<GroceryEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: GroceryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(e: List<GroceryEntity>)
    @Query("DELETE FROM grocery_items WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM grocery_items WHERE weekStart = :week") suspend fun clearWeek(week: String)
    @Query("DELETE FROM grocery_items WHERE weekStart = :week AND checked = 1") suspend fun clearChecked(week: String)
    @Query("DELETE FROM grocery_items") suspend fun clear()
    @Query("SELECT * FROM grocery_aisles ORDER BY sortOrder, name") fun observeAisles(): Flow<List<AisleEntity>>
    @Query("SELECT * FROM grocery_aisles ORDER BY sortOrder, name") suspend fun aisles(): List<AisleEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAisle(e: AisleEntity)
    @Query("DELETE FROM grocery_aisles WHERE name = :name") suspend fun deleteAisle(name: String)
}

@Dao
interface CookDao {
    @Query("SELECT * FROM cook_state WHERE recipeId = :id") suspend fun get(id: String): CookStateEntity?
    @Query("SELECT * FROM cook_state WHERE finished = 0 ORDER BY updatedAt DESC LIMIT 1") suspend fun active(): CookStateEntity?
    @Query("SELECT * FROM cook_state WHERE finished = 0 ORDER BY updatedAt DESC LIMIT 1") fun observeActive(): Flow<CookStateEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: CookStateEntity)
    @Query("DELETE FROM cook_state WHERE recipeId = :id") suspend fun delete(id: String)
    @Query("DELETE FROM cook_state") suspend fun clear()
}

@Database(
    entities = [RecipeEntity::class, CategoryEntity::class, MealEntity::class, GroceryEntity::class, AisleEntity::class, CookStateEntity::class, DayNoteEntity::class, MenuEntity::class,
        HistoryEntity::class, CookbookEntity::class],
    version = 4, exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recipes(): RecipeDao
    abstract fun categories(): CategoryDao
    abstract fun meals(): MealDao
    abstract fun grocery(): GroceryDao
    abstract fun cook(): CookDao
    abstract fun history(): HistoryDao
    abstract fun cookbooks(): CookbookDao

    companion object {
        /** v2: star rating on recipes (0 = not rated). Existing recipes keep everything and start unrated. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE recipes ADD COLUMN rating INTEGER NOT NULL DEFAULT 0") }
        }
        /** v3: any number of dishes in each meal of a day, day notes and saved menus. Planned recipes become that day's dinner. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `meals` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `slot` TEXT NOT NULL, `position` INTEGER NOT NULL, `recipeId` TEXT NOT NULL, `title` TEXT NOT NULL, `course` TEXT NOT NULL, `servings` INTEGER, `cooked` INTEGER NOT NULL, `leftover` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meals_date` ON `meals` (`date`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meals_recipeId` ON `meals` (`recipeId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `day_notes` (`date` TEXT NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`date`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `week_menus` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("INSERT INTO meals (id, date, slot, position, recipeId, title, course, servings, cooked, leftover) SELECT 'd-' || date || '-DINNER-' || recipeId, date, 'DINNER', 0, recipeId, '', 'MAIN', servings, 0, 0 FROM meal_plan")
                db.execSQL("DROP TABLE meal_plan")
            }
        }
        /** v4: family stories, variations, earlier versions and deleted recipes, cookbooks, and what Cook Mode needs to come back exactly. Only adds; no row is rewritten. */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recipes ADD COLUMN familyJson TEXT")
                db.execSQL("ALTER TABLE recipes ADD COLUMN variationOf TEXT")
                db.execSQL("ALTER TABLE recipes ADD COLUMN variationOfTitle TEXT")
                db.execSQL("ALTER TABLE cook_state ADD COLUMN servings INTEGER")
                db.execSQL("ALTER TABLE cook_state ADD COLUMN timersJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `recipe_history` (`id` TEXT NOT NULL, `recipeId` TEXT NOT NULL, `kind` TEXT NOT NULL, `at` INTEGER NOT NULL, `title` TEXT NOT NULL, `photo` TEXT, `body` TEXT NOT NULL, `extra` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recipe_history_recipeId` ON `recipe_history` (`recipeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recipe_history_kind_at` ON `recipe_history` (`kind`, `at`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `cookbooks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }
        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
        const val FILE = "touch_recipe.db"
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, FILE).addMigrations(*MIGRATIONS).build()
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
