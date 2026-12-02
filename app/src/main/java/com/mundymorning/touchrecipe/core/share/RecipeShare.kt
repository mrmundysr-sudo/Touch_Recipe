package com.mundymorning.touchrecipe.core.share

import com.mundymorning.touchrecipe.core.backup.BackupCodec
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.backup.BackupFile
import com.mundymorning.touchrecipe.core.model.*
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * App-to-app sharing, the same `.touchrecipe` file the iPhone app makes: the normal backup file (docs/BACKUP_FORMAT.md) holding only the chosen
 * recipes and their photos, marked `kind: "share"`. Receiving never overwrites on its own.
 */
object RecipeShare {
    const val EXT = "touchrecipe"
    const val MIME = "application/x-touchrecipe"
    const val MAX_BYTES = 400 * 1024 * 1024
    private const val BAD = "This file is not a Touch Recipe share, or it is damaged."

    @Serializable
    private data class ShareJson(
        val format: String = BackupFile.FORMAT, val version: Int = BackupFile.VERSION, val kind: String = "share", val exportedAt: Long, val appVersion: String = "",
        val recipes: List<Recipe> = emptyList(), val categories: List<Category> = emptyList(), val mealPlan: List<MealEntry> = emptyList(),
        val groceryItems: List<GroceryItem> = emptyList(), val preferences: Map<String, String> = emptyMap(),
    )

    class Built(val bytes: ByteArray, val count: Int, val name: String)
    class Parsed(val recipes: List<Recipe>, val photos: Map<String, ByteArray>)

    /** The file for these recipes (in the given order), photos included. [photo] returns a photo's bytes or null. */
    fun build(recipes: List<Recipe>, photo: (String) -> ByteArray?, appVersion: String = "", now: Long = System.currentTimeMillis()): Built {
        if (recipes.isEmpty()) throw BackupException("Choose at least one recipe to send.")
        val json = BackupCodec.json.encodeToString(ShareJson.serializer(), ShareJson(exportedAt = now, appVersion = appVersion, recipes = recipes))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("data.json")); z.write(json.toByteArray()); z.closeEntry()
            for (name in recipes.mapNotNull { it.photo }.distinct()) { val b = photo(name) ?: continue; z.putNextEntry(ZipEntry("photos/$name")); z.write(b); z.closeEntry() }
        }
        val first = (recipes[0].title.ifBlank { "recipe" }).replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).ifEmpty { "recipe" }
        return Built(out.toByteArray(), recipes.size, "${if (recipes.size == 1) first else "${recipes.size}-recipes"}.$EXT")
    }

    /** Reads and validates a whole share file without touching anything. */
    fun parse(bytes: ByteArray?): Parsed {
        if (bytes == null || bytes.isEmpty()) throw BackupException(BAD)
        if (bytes.size > MAX_BYTES) throw BackupException("This file is too large.")
        var json: String? = null; val photos = HashMap<String, ByteArray>()
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            try {
                ZipInputStream(bytes.inputStream()).use { z ->
                    var e: ZipEntry? = z.nextEntry
                    while (e != null) {
                        val n = e.name
                        if (n == "data.json") json = z.readBytes().toString(Charsets.UTF_8)
                        else if (n.startsWith("photos/") && !n.contains("..") && n.length > 7) photos[n.removePrefix("photos/")] = z.readBytes()
                        e = z.nextEntry
                    }
                }
            } catch (e: java.io.IOException) { throw BackupException(BAD) }
        } else json = bytes.toString(Charsets.UTF_8)
        val file = BackupCodec.decode(json ?: throw BackupException(BAD))
        if (file.recipes.isEmpty()) throw BackupException("This file has no recipes in it.")
        return Parsed(file.recipes, photos)
    }

    private fun norm(s: String?) = (s ?: "").lowercase().replace(Regex("\\s+"), " ").trim()
    private fun normUrl(u: String?) = norm(u).replace(Regex("^https?://(www\\.)?"), "").replace(Regex("[#?].*$"), "").trimEnd('/')
    private fun ingCount(r: Recipe) = r.ingredients.count { !it.header }

    /** The recipe already here that this incoming one duplicates, or null: same id, or same title and same source (same ingredient count when there is no source link). */
    fun findDuplicate(incoming: Recipe, existing: List<Recipe>): Recipe? {
        existing.firstOrNull { it.id == incoming.id }?.let { return it }
        val t = norm(incoming.title); if (t.isEmpty()) return null
        val u = normUrl(incoming.sourceUrl)
        return existing.firstOrNull { norm(it.title) == t && (if (u.isNotEmpty()) normUrl(it.sourceUrl) == u else normUrl(it.sourceUrl).isEmpty() && ingCount(it) == ingCount(incoming)) }
    }

    data class Row(val recipe: Recipe, val dup: Recipe?)
    fun classify(incoming: List<Recipe>, existing: List<Recipe>) = incoming.map { Row(it, findDuplicate(it, existing)) }

    enum class Choice { SKIP, COPY, REPLACE }

    /** What the incoming recipe becomes when added as new: new ids, not a favorite, the sender's rating kept, category ids this phone does not have dropped. */
    fun asNew(r: Recipe, photo: String?, choice: Choice, knownCategories: Set<String>) = r.copy(
        id = newId(), createdAt = 0, photo = photo, favorite = false, title = if (choice == Choice.COPY) "${r.title} (shared)" else r.title,
        categoryIds = r.categoryIds.filter { it in knownCategories },
        ingredients = r.ingredients.map { it.copy(id = newId()) }, directions = r.directions.map { it.copy(id = newId()) },
    )

    /** Replacing keeps the receiver's own id, creation date, favorite and rating (the sender's rating only fills in when the receiver has none). */
    fun asReplacement(r: Recipe, dup: Recipe, photo: String?) = r.copy(id = dup.id, createdAt = dup.createdAt, favorite = dup.favorite, rating = if (dup.rating > 0) dup.rating else r.rating, photo = photo,
        categoryIds = dup.categoryIds)
}
