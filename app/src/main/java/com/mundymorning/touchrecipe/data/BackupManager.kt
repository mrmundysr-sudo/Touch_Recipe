package com.mundymorning.touchrecipe.data

import com.mundymorning.touchrecipe.core.planner.Meals
import android.content.Context
import android.net.Uri
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.shop.GrocerySession
import com.mundymorning.touchrecipe.shop.PlannerSession
import com.mundymorning.touchrecipe.shop.RecipeShopping
import com.mundymorning.touchrecipe.shop.Backup as ShoppingBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class RestoreMode { MERGE, REPLACE }
data class RestoreSummary(val recipes: Int, val categories: Int, val meals: Int, val groceries: Int, val photos: Int, val keptList: Boolean = false)

/** Local backup/restore. Files only move when the user picks a destination or source (Storage Access Framework). */
class BackupManager(private val context: Context, private val repo: Repository, private val photos: PhotoStore, private val prefs: Prefs) {
    suspend fun snapshot(): BackupFile = withContext(Dispatchers.IO) {
        val db = repo.db
        BackupFile(
            exportedAt = System.currentTimeMillis(), appVersion = BuildConfig.VERSION_NAME,
            recipes = db.recipes().all().map { it.toModel() }, categories = db.categories().all().map { it.toModel() },
            mealPlan = Meals.ordered(db.meals().all().map { it.toModel() }),
            dayNotes = db.meals().notes().map { it.toModel() },
            menus = db.meals().menus().map { it.toModel() },
            // Only a list not yet moved to the shopping list; that one is saved as shopping.json.
            groceryItems = if (prefs.shoppingMigrated) emptyList() else db.grocery().all().map { it.toModel() },
            preferences = prefs.exportable(),
        )
    }

    suspend fun export(uri: Uri, withPhotos: Boolean = true): Int = withContext(Dispatchers.IO) {
        val file = snapshot()
        var count = 0
        context.contentResolver.openOutputStream(uri, "w")?.use { raw ->
            ZipOutputStream(raw).use { z ->
                z.putNextEntry(ZipEntry("data.json")); z.write(BackupCodec.encode(file).toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry(SHOPPING)); z.write(ByteArrayOutputStream().also { ShoppingBackup.write(context, budget(), it) }.toByteArray()); z.closeEntry()
                if (withPhotos) file.recipes.mapNotNull { it.photo }.distinct().forEach { name ->
                    val f = photos.file(name)
                    if (f.exists()) { z.putNextEntry(ZipEntry("photos/$name")); f.inputStream().use { it.copyTo(z) }; z.closeEntry(); count++ }
                }
            }
        } ?: throw BackupException("The backup file could not be created.")
        file.recipes.size
    }

    suspend fun exportRecipesJson(uri: Uri): Int = withContext(Dispatchers.IO) {
        val file = snapshot().copy(categories = emptyList(), mealPlan = emptyList(), dayNotes = emptyList(), menus = emptyList(), groceryItems = emptyList(), preferences = emptyMap())
        context.contentResolver.openOutputStream(uri, "w")?.use { it.write(BackupCodec.encode(file).toByteArray()) } ?: throw BackupException("The file could not be created.")
        file.recipes.size
    }

    /** Reads and validates the whole backup before touching any existing data. */
    suspend fun restore(uri: Uri, mode: RestoreMode): RestoreSummary = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw BackupException("The backup could not be opened.")
        if (bytes.size > 400 * 1024 * 1024) throw BackupException("This backup is too large.")
        var json: String? = null
        var shopping: String? = null
        val photoData = HashMap<String, ByteArray>()
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { z ->
                var e: ZipEntry? = z.nextEntry
                while (e != null) {
                    val name = e.name
                    if (name == "data.json") json = z.readBytes().toString(Charsets.UTF_8)
                    else if (name == SHOPPING) shopping = z.readBytes().toString(Charsets.UTF_8)
                    else if (name.startsWith("photos/") && !name.contains("..") && name.length > 7) { val out = ByteArrayOutputStream(); z.copyTo(out); photoData[name.removePrefix("photos/")] = out.toByteArray() }
                    e = z.nextEntry
                }
            }
        } else json = bytes.toString(Charsets.UTF_8)
        val file = BackupCodec.decode(json ?: throw BackupException("This archive has no recipe data."))

        val db = repo.db
        if (mode == RestoreMode.REPLACE) { db.recipes().clear(); db.meals().clear(); db.meals().clearNotes(); db.meals().clearMenus(); db.grocery().clear(); db.cook().clear() }
        var photoCount = 0
        for ((name, data) in photoData) {
            val target = photos.file(name)
            if (name.endsWith(".jpg") && !name.contains('/') && !target.exists()) { target.writeBytes(data); photoCount++ }
        }
        if (file.categories.isNotEmpty()) {
            val existing = db.categories().all().associateBy { it.id }
            db.categories().upsertAll(file.categories.map { c -> if (mode == RestoreMode.MERGE && existing[c.id] != null) existing.getValue(c.id).toModel().copy(enabled = existing.getValue(c.id).enabled || c.enabled).toEntity() else c.toEntity() })
        }
        val have = db.recipes().all().associateBy { it.id }
        db.recipes().upsertAll(file.recipes.filter { mode == RestoreMode.REPLACE || have[it.id] == null || have.getValue(it.id).updatedAt < it.updatedAt }.map { it.toEntity() })
        db.meals().upsertAll(file.mealPlan.map { it.toEntity() })
        db.meals().upsertNotes(file.dayNotes.map { it.toEntity() })
        db.meals().upsertMenus(file.menus.map { it.toEntity() })
        val list = restoreShopping(shopping, file, mode)
        if (mode == RestoreMode.REPLACE) { prefs.restore(file.preferences); MealReminders.sync(context, prefs.reminders.value) }
        RestoreSummary(file.recipes.size, file.categories.size, file.mealPlan.size, list.first, photoCount, list.second)
    }

    private fun budget() = context.getSharedPreferences("shopping", Context.MODE_PRIVATE).getLong("budget_cents", 0L)

    /** Returns how many list items came from the backup, and whether the current list was left in place instead. */
    private fun restoreShopping(json: String?, file: BackupFile, mode: RestoreMode): Pair<Int, Boolean> {
        if (json != null) {
            val current = GrocerySession.open(context).state
            // Merging never overwrites a list that is in use.
            if (mode == RestoreMode.MERGE && current.lines.isNotEmpty()) return 0 to true
            val budget = ShoppingBackup.restore(context, json)
            context.getSharedPreferences("shopping", Context.MODE_PRIVATE).edit().putLong("budget_cents", budget).apply()
            GrocerySession.close(); PlannerSession.reset()
            return GrocerySession.open(context).live().size to false
        } else {
            // Backups from earlier versions keep the list inside data.json; it is added to what is there.
            return (if (file.groceryItems.isEmpty()) 0 else RecipeShopping.importLegacy(GrocerySession.open(context), file.groceryItems)) to false
        }
    }

    private companion object { const val SHOPPING = "shopping.json" }
}
