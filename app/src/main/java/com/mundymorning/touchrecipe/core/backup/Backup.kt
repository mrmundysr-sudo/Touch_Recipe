package com.mundymorning.touchrecipe.core.backup

import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
    /** How many things in the file could not be read, or only in part. Everything else is here. */
    @Transient val unread: Int = 0,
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

    private const val NOT_OURS = "This file is not a Touch Recipe backup, or it is damaged."

    fun decode(text: String): BackupFile = try { json.decodeFromString(BackupFile.serializer(), text) } catch (e: Exception) { null }?.let(::checked) ?: piecewise(text)

    @OptIn(ExperimentalSerializationApi::class)
    fun write(file: BackupFile, out: OutputStream) = json.encodeToStream(BackupFile.serializer(), file, out)

    /** Reads from a stream, so a library of thousands of recipes is never held in memory twice. Everything in it has to be right: this is also how a finished backup is checked. */
    @OptIn(ExperimentalSerializationApi::class)
    fun read(input: InputStream): BackupFile = checked(try { json.decodeFromStream(BackupFile.serializer(), input) } catch (e: Exception) { throw BackupException(NOT_OURS, e) })

    /** As [read], for a file from outside: when something in it can't be read, the rest still is. [open] may be asked twice. */
    fun readWhatIsThere(open: () -> InputStream): BackupFile = try { open().use(::read) } catch (e: BackupException) { if (e.cause == null) throw e; piecewise(open().use { it.readBytes().decodeToString() }) }

    private val LISTS: Map<String, KSerializer<*>> = mapOf("recipes" to Recipe.serializer(), "categories" to Category.serializer(), "mealPlan" to MealEntry.serializer(), "dayNotes" to DayNote.serializer(), "menus" to WeekMenu.serializer(),
        "groceryItems" to GroceryItem.serializer(), "cookbooks" to Cookbook.serializer(), "originals" to RecipeOriginal.serializer(), "unfinished" to RescueDraft.serializer())

    /** One wrong value, from another version of the app or an editor, must not cost a family all their recipes: each thing is read by itself, and what has to stay out is counted. */
    private fun piecewise(text: String): BackupFile {
        val all = try { json.parseToJsonElement(text) as JsonObject } catch (e: Exception) { throw BackupException(NOT_OURS, e) }
        if ((all["format"] as? JsonPrimitive)?.content != BackupFile.FORMAT) throw BackupException(NOT_OURS)
        val undated = mapOf("exportedAt" to JsonPrimitive(0L)); var unread = 0
        fun fits(s: KSerializer<*>, e: JsonElement) = runCatching { json.decodeFromJsonElement(s, e) }.isSuccess
        fun mended(s: KSerializer<*>, e: JsonElement): JsonElement? {
            if (fits(s, e)) return e
            unread++
            fun alone(k: String, v: JsonElement) = fits(s, JsonObject(mapOf(k to v)))
            val good = JsonObject((e as? JsonObject ?: return null).mapNotNull { (k, v) -> when {
                alone(k, v) -> k to v
                v is JsonArray -> JsonArray(v.filter { alone(k, JsonArray(listOf(it))) }).takeIf { alone(k, it) }?.let { k to it }   // the other ingredients, the other photos
                k == "recipe" && v is JsonObject -> mended(Recipe.serializer(), v)?.let { k to it }
                else -> null
            } }.toMap())
            return good.takeIf { it.keys.any { k -> k != "id" } && fits(s, it) }
        }
        val kept = all.mapNotNull { (k, v) ->
            val one = LISTS[k]
            when {
                one != null -> if (v is JsonArray) k to JsonArray(v.mapNotNull { mended(one, it) }) else { unread++; null }
                k == "preferences" -> (v as? JsonObject)?.let { o -> k to JsonObject(o.filterValues { it is JsonPrimitive && it.isString }) }
                k == "contents" || k == "share" -> (k to v).takeIf { fits(if (k == "share") ShareNote.serializer() else BackupContents.serializer(), v) }
                else -> (k to v).takeIf { fits(BackupFile.serializer(), JsonObject(undated + it)) }
            }
        }.toMap()
        return checked(try { json.decodeFromJsonElement(BackupFile.serializer(), JsonObject(undated + kept)) } catch (e: Exception) { throw BackupException(NOT_OURS, e) }).copy(unread = unread)
    }

    private fun checked(file: BackupFile): BackupFile {
        if (file.format != BackupFile.FORMAT) throw BackupException("This file is not a Touch Recipe backup.")
        if (file.version > BackupFile.VERSION) throw BackupException("This backup was made by a newer version of Touch Recipe. Please update the app first.")
        return file
    }
}
