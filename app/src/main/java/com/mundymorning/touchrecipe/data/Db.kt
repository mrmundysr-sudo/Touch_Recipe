package com.mundymorning.touchrecipe.data

import android.content.Context
import androidx.room.*
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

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
)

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
)

fun Recipe.toEntity() = RecipeEntity(
    id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings,
    dbJson.encodeToString(ListSerializer(Ingredient.serializer()), ingredients),
    dbJson.encodeToString(ListSerializer(Direction.serializer()), directions),
    dbJson.encodeToString(ListSerializer(String.serializer()), categoryIds),
    favorite, rawSource, createdAt, updatedAt, searchText, normalizeRating(rating),
)

fun RecipeEntity.toModel() = Recipe(
    id, title, description, notes, photo, sourceUrl, sourceName, cuisine, prepMinutes, cookMinutes, totalMinutes, servings,
    runCatching { dbJson.decodeFromString(ListSerializer(Ingredient.serializer()), ingredientsJson) }.getOrDefault(emptyList()),
    runCatching { dbJson.decodeFromString(ListSerializer(Direction.serializer()), directionsJson) }.getOrDefault(emptyList()),
    runCatching { dbJson.decodeFromString(ListSerializer(String.serializer()), categoryIdsJson) }.getOrDefault(emptyList()),
    favorite, rawSource, createdAt, updatedAt, rating = normalizeRating(rating),
)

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

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipes ORDER BY updatedAt DESC") fun observeAll(): Flow<List<RecipeEntity>>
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
    entities = [RecipeEntity::class, CategoryEntity::class, MealEntity::class, GroceryEntity::class, AisleEntity::class, CookStateEntity::class, DayNoteEntity::class, MenuEntity::class],
    version = 3, exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recipes(): RecipeDao
    abstract fun categories(): CategoryDao
    abstract fun meals(): MealDao
    abstract fun grocery(): GroceryDao
    abstract fun cook(): CookDao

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
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "touch_recipe.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
