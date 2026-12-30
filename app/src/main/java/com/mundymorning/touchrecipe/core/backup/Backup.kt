package com.mundymorning.touchrecipe.core.backup

import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Documented backup format (see docs/BACKUP_FORMAT.md). A backup is a ZIP archive:
 *   data.json           this structure
 *   shopping.json       the grocery list, prices and coupons
 *   photos/<file>       every picture a recipe, a family story or a cookbook uses
 *   originals/<file>    handwritten cards, scans, PDFs and page copies kept with recipes
 * `data.json` alone is also accepted on import ("recipes only" export).
 *
 * Everything added since version 1 is optional, so files travel both ways between app versions and between Android and iPhone.
 */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long,
    val appVersion: String = "",
    val recipes: List<Recipe> = emptyList(),
    val categories: List<Category> = emptyList(),
    val mealPlan: List<MealEntry> = emptyList(),
    val dayNotes: List<DayNote> = emptyList(),
    val menus: List<WeekMenu> = emptyList(),
    val groceryItems: List<GroceryItem> = emptyList(),
    val preferences: Map<String, String> = emptyMap(),
    val cookbooks: List<Cookbook> = emptyList(),
    /** What each recipe was made from; the files are in originals/. */
    val originals: List<RecipeOriginal> = emptyList(),
    /** Recipes still being repaired. */
    val unfinished: List<RescueDraft> = emptyList(),
    /** How many files belong in this backup, so a copy that was cut short is noticed. Null in older files. */
    val contents: BackupContents? = null,
    /** "share" for recipes someone sends (a `.touchrecipe` file); null for a backup. */
    val kind: String? = null,
    val share: ShareNote? = null,
) {
    val isShare: Boolean get() = kind == SHARE
    companion object { const val FORMAT = "touch-recipe-backup"; const val VERSION = 1; const val SHARE = "share" }
}

/** Who sent the recipes, and the few words that came with them. Both are only what the sender typed. */
@Serializable
data class ShareNote(val from: String = "", val message: String = "")

@Serializable
data class BackupContents(val photos: Int = 0, val originals: Int = 0)

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

object BackupCodec {
    val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    fun decode(text: String): BackupFile {
        val file = try { json.decodeFromString(BackupFile.serializer(), text) } catch (e: Exception) {
            throw BackupException("This file is not a Touch Recipe backup, or it is damaged.")
        }
        return checked(file)
    }

    @OptIn(ExperimentalSerializationApi::class)
    fun write(file: BackupFile, out: OutputStream) = json.encodeToStream(BackupFile.serializer(), file, out)

    /** Reads from a stream, so a library of thousands of recipes is never held in memory twice. */
    @OptIn(ExperimentalSerializationApi::class)
    fun read(input: InputStream): BackupFile = checked(try { json.decodeFromStream(BackupFile.serializer(), input) } catch (e: Exception) {
        throw BackupException("This file is not a Touch Recipe backup, or it is damaged.")
    })

    private fun checked(file: BackupFile): BackupFile {
        if (file.format != BackupFile.FORMAT) throw BackupException("This file is not a Touch Recipe backup.")
        if (file.version > BackupFile.VERSION) throw BackupException("This backup was made by a newer version of Touch Recipe. Please update the app first.")
        return file
    }
}
