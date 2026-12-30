package com.mundymorning.touchrecipe.core.backup

import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

    /**
     * One odd value, from another version of the app or an editor, must not cost a family all their recipes: what does not fit is left out, as small a
     * piece as can be, and what it belongs to is counted. The iPhone app does the same (www/js/data/shape.js); both are tested with tests/fixtures/backup/odd.json.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private fun piecewise(text: String): BackupFile {
        val all = try { json.parseToJsonElement(text) as JsonObject } catch (e: Exception) { throw BackupException(NOT_OURS, e) }
        if ((all["format"] as? JsonPrimitive)?.content != BackupFile.FORMAT) throw BackupException(NOT_OURS)
        val file = BackupFile.serializer().descriptor; var unread = 0
        val kept = all.mapNotNull { (name, v) ->
            val kind = file.getElementIndex(name).takeIf { it >= 0 && v !is JsonNull }?.let(file::getElementDescriptor) ?: return@mapNotNull null
            val good = when {
                kind.kind != StructureKind.LIST -> fitting(kind, v) {}
                v !is JsonArray -> { unread++; null }
                else -> JsonArray(v.mapNotNull { one ->
                    var odd = false; val x = fitting(kind.getElementDescriptor(0), one) { odd = true }
                    if (odd || x == null) unread++
                    x?.takeIf { !odd || (it as? JsonObject)?.keys != setOf("id") }
                })
            }
            good?.let { name to it }
        }.toMap()
        return checked(try { json.decodeFromJsonElement(BackupFile.serializer(), JsonObject(mapOf("exportedAt" to JsonPrimitive(0L)) + kept)) } catch (e: Exception) { throw BackupException(NOT_OURS, e) }).copy(unread = unread)
    }

    /** As much of [e] as can be read as a value of [kind], or null when nothing of it is worth keeping. [odd] is told each time something stays out. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun fitting(kind: SerialDescriptor, e: JsonElement, odd: () -> Unit): JsonElement? = when (kind.kind) {
        StructureKind.CLASS -> (e as? JsonObject)?.let { o ->
            val good = LinkedHashMap<String, JsonElement>()
            for ((name, v) in o) {
                val at = kind.getElementIndex(name); if (at < 0 || v is JsonNull) continue
                val x = fitting(kind.getElementDescriptor(at), v, odd); if (x == null) odd() else good[name] = x
            }
            JsonObject(good).takeIf { (0 until kind.elementsCount).all { i -> kind.isElementOptional(i) || kind.getElementName(i) in good } }
        }
        StructureKind.LIST -> (e as? JsonArray)?.let { l -> JsonArray(l.mapNotNull { v -> fitting(kind.getElementDescriptor(0), v, odd).also { if (it == null) odd() } }) }
        StructureKind.MAP -> (e as? JsonObject)?.let { o -> JsonObject(o.filterValues { fitting(kind.getElementDescriptor(1), it, odd) != null }) }
        PrimitiveKind.STRING, SerialKind.ENUM -> e.takeIf { it is JsonPrimitive && it.isString }
        PrimitiveKind.BOOLEAN -> e.takeIf { runCatching { json.decodeFromJsonElement(Boolean.serializer(), it) }.isSuccess }
        PrimitiveKind.INT -> e.takeIf { runCatching { json.decodeFromJsonElement(Int.serializer(), it) }.isSuccess }
        PrimitiveKind.LONG -> e.takeIf { runCatching { json.decodeFromJsonElement(Long.serializer(), it) }.isSuccess }
        else -> e.takeIf { runCatching { json.decodeFromJsonElement(Double.serializer(), it) }.isSuccess }
    }

    private fun checked(file: BackupFile): BackupFile {
        if (file.format != BackupFile.FORMAT) throw BackupException("This file is not a Touch Recipe backup.")
        if (file.version > BackupFile.VERSION) throw BackupException("This backup was made by a newer version of Touch Recipe. Please update the app first.")
        return file
    }
}
