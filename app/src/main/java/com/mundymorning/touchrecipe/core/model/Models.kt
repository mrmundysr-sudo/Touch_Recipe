package com.mundymorning.touchrecipe.core.model

import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.search.SearchWords
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** One ingredient line. [text] is the user-visible line ("1 1/2 cups flour"); [header] marks a section title. */
@Serializable
data class Ingredient(
    val id: String = newId(),
    val text: String,
    val header: Boolean = false,
    val checked: Boolean = false,
)

@Serializable
data class Direction(
    val id: String = newId(),
    val text: String,
    val timerSeconds: Int? = null,
    /** Section title ("For the sauce"); not numbered and skipped by Cook Mode. */
    val header: Boolean = false,
    /** Optional step photo (file name in the photo store) shown in Cook Mode when present. */
    val image: String? = null,
)

/** A family photo kept with a recipe: a file in the photo store, and what it shows. */
@Serializable
data class FamilyPhoto(val file: String, val caption: String = "")

/** Something worth remembering about a time this was made. [date] is an ISO day ("2026-12-24") or "" when nobody remembers. */
@Serializable
data class Memory(val id: String = newId(), val date: String = "", val text: String = "", val photo: String? = null, val by: String = "")

/**
 * What makes a recipe the family's own. Every part is optional and free text, because families remember in their own words
 * ("around 1952", "every Christmas Eve"). An ordinary recipe has none of this and never asks for it.
 */
@Serializable
data class FamilyStory(
    /** Who the recipe came from: "Grandma Rose". */
    val from: String = "",
    val since: String = "",
    val place: String = "",
    val occasion: String = "",
    val story: String = "",
    val photos: List<FamilyPhoto> = emptyList(),
    val memories: List<Memory> = emptyList(),
) {
    val isEmpty: Boolean get() = from.isBlank() && since.isBlank() && place.isBlank() && occasion.isBlank() && story.isBlank() && photos.isEmpty() && memories.isEmpty()
    val photoFiles: List<String> get() = photos.map { it.file } + memories.mapNotNull { it.photo }
    val searchText: String get() = listOf(from, since, place, occasion, story).plus(photos.map { it.caption }).plus(memories.map { it.text + " " + it.by }).filter { it.isNotBlank() }.joinToString(" ")
}

@Serializable
data class Recipe(
    val id: String = newId(),
    val title: String = "",
    val description: String = "",
    val notes: String = "",
    /** File name inside the private photo store (never a public path). */
    val photo: String? = null,
    val sourceUrl: String? = null,
    val sourceName: String? = null,
    val cuisine: String? = null,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val totalMinutes: Int? = null,
    val servings: Int? = null,
    val ingredients: List<Ingredient> = emptyList(),
    val directions: List<Direction> = emptyList(),
    val categoryIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    /** Raw imported text / structured data kept so extraction mistakes can be corrected later. */
    val rawSource: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Star rating 1..5; 0 = not rated (the default). Optional in backups, so older backups and apps that lack it still load. */
    val rating: Int = 0,
    /** Who it came from, its story, family photos and memories. Null for an ordinary recipe. Optional in backups, like [rating]. */
    val family: FamilyStory? = null,
    /** The recipe this one is a version of ("Anna's gluten-free one"). The title is kept too, so it still reads well when that recipe is not on this phone. */
    val variationOf: String? = null,
    val variationOfTitle: String? = null,
) {
    /** Every file in the photo store this recipe needs. Anything that copies, backs up or tidies photos must use this. */
    val photoFiles: List<String> get() = (listOfNotNull(photo) + directions.mapNotNull { it.image } + family?.photoFiles.orEmpty()).distinct()
    val effectiveTotal: Int? get() = totalMinutes ?: if (prepMinutes != null || cookMinutes != null) (prepMinutes ?: 0) + (cookMinutes ?: 0) else null
    /** Everything a search looks at, already [SearchWords.plain]. Worked out once, the first time someone searches. */
    val searchText: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        SearchWords.plain(buildString {
            append(title).append('\n').append(description).append('\n').append(notes).append('\n')
            append(sourceUrl.orEmpty()).append('\n').append(sourceName.orEmpty()).append('\n').append(cuisine.orEmpty()).append('\n')
            ingredients.forEach { append(it.text).append('\n') }
            family?.let { append(it.searchText).append('\n') }
        })
    }
}

/** Where an imported recipe came from. */
@Serializable enum class SourceKind { WEB, PDF, IMAGE, TEXT, NONE }

/**
 * The original a recipe was made from, kept so it can be compared and repaired later.
 * [files] are names in the app's private originals store (a page snapshot, the PDF, the photos); [text] is the text read from it.
 */
@Serializable
data class OriginalSource(
    val kind: SourceKind = SourceKind.NONE, val url: String? = null, val files: List<String> = emptyList(), val text: String = "", val capturedAt: Long = 0L,
    /** For photographs: the straightened, cropped page made from each original (same order as [files], "" where there is none). The original is never replaced. */
    val cleaned: List<String> = emptyList(),
    /** The picture of the finished dish cut out of the page, kept as its own file in the originals store. */
    val dishPhoto: String? = null,
) {
    /** The file to read or show for page [i]: the cleaned page when there is one, otherwise the original. */
    fun best(i: Int): String? = cleaned.getOrNull(i)?.takeIf { it.isNotBlank() } ?: files.getOrNull(i)
    val allFiles: List<String> get() = files + cleaned.filter { it.isNotBlank() } + listOfNotNull(dishPhoto)
    val isEmpty: Boolean get() = kind == SourceKind.NONE || (url == null && files.isEmpty() && text.isBlank())
    val lines: List<String> get() = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

/** "Ask Mom whether this says 1 cup or 1/2 cup": a question attached to a line, a field or a spot on the original, kept until resolved. */
@Serializable
data class HelpNote(val id: String = newId(), val target: String, val text: String, val resolved: Boolean = false, val page: Int = 0, val x: Float? = null, val y: Float? = null)

/** The original kept with a saved recipe, and the questions still open on it. */
@Serializable
data class RecipeOriginal(val recipeId: String, val source: OriginalSource = OriginalSource(), val helpNotes: List<HelpNote> = emptyList())

enum class Confidence { HIGH, MEDIUM, LOW }
enum class ImportMethod { JSON_LD, MICRODATA, HTML, TEXT, OCR, SOCIAL_CAPTION, MANUAL }
enum class Severity { INFO, WARNING, ERROR }

@Serializable
data class ImportWarning(val field: String, val message: String, val severity: Severity = Severity.WARNING)

/** Result of any import path. Never saved directly: it always goes through Import Review. */
@Serializable
data class ImportDraft(
    val recipe: Recipe,
    val method: ImportMethod,
    val confidence: Confidence,
    val warnings: List<ImportWarning> = emptyList(),
    val imageCandidates: List<String> = emptyList(),
    /** Source text that looked like recipe content but could not be placed with confidence. Shown at review and kept with the recipe; never dropped. */
    val unplaced: List<String> = emptyList(),
    /** The original this draft was read from (page snapshot, PDF, photos, text). */
    val source: OriginalSource = OriginalSource(),
    /** A cover picture already cut out of the source itself (a PDF's own picture, or the dish photo on a scanned page): a name in the photo store. */
    val suggestedPhoto: String? = null,
) {
    fun hasWarning(field: String) = warnings.any { it.field == field }
    /** With the amounts written as the app writes them (0.33333334 cup -> ⅓ cup, 1 1/2 -> 1½). New imports only: saved recipes are never touched. */
    fun withTidyAmounts() = copy(recipe = recipe.copy(ingredients = recipe.ingredients.map { if (it.header) it else it.copy(text = Quantities.tidyAmounts(it.text)) }))
}

@Serializable
data class Category(
    val id: String,
    val name: String,
    val group: String,
    val builtIn: Boolean,
    val enabled: Boolean,
    val sortOrder: Int,
)

/**
 * One dish on the meal plan. A day has a breakfast, lunch, dinner and snacks, each holding any number of dishes.
 * A dish is a saved recipe ([recipeId]) or something written in ([title], with [recipeId] empty).
 * Every field after [servings] is optional, so plans from older backups (one recipe per day) still load, as dinners.
 */
@Serializable
data class MealEntry(
    val date: String,
    val recipeId: String = "",
    val servings: Int? = null,
    val id: String = "",
    /** A MealSlot name. */
    val slot: String = "DINNER",
    val title: String = "",
    /** A Course name; "" for a written entry with no course. */
    val course: String = "",
    val position: Int = 0,
    val cooked: Boolean = false,
    /** Eating something already cooked: shown on the plan, never shopped for. */
    val leftover: Boolean = false,
) {
    /** Entries from older files have no id; the same entry always gets the same one, so merging never doubles it. */
    fun withId(): MealEntry = if (id.isNotBlank()) this else copy(id = "d-$date-$slot-$recipeId")
}

@Serializable
data class DayNote(val date: String, val text: String)

/** One dish of a saved menu, [day] days after the start of its week. */
@Serializable
data class MenuItem(val day: Int, val slot: String, val recipeId: String = "", val title: String = "", val course: String = "", val servings: Int? = null)

/** A week saved by name, to plan again. */
@Serializable
data class WeekMenu(val id: String = newId(), val name: String, val items: List<MenuItem> = emptyList(), val createdAt: Long = 0L)

/** One chapter of a cookbook: its recipes in the order they are read. */
@Serializable
data class CookbookChapter(val id: String = newId(), val title: String = "", val intro: String = "", val recipeIds: List<String> = emptyList())

/**
 * A family cookbook: chosen recipes in a chosen order, with a cover and a dedication. It only points at recipes, so deleting a
 * cookbook never touches them, and a recipe that was deleted simply leaves its place until it is brought back.
 */
@Serializable
data class Cookbook(
    val id: String = newId(),
    val title: String = "",
    val subtitle: String = "",
    val dedication: String = "",
    /** File name in the photo store. */
    val cover: String? = null,
    val chapters: List<CookbookChapter> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Shows the photographed original card after its recipe. */
    val cards: Boolean = true,
    /** The name of the paper it is laid out for; "" is the usual one where the person lives. */
    val paper: String = "",
) {
    val recipeIds: List<String> get() = chapters.flatMap { it.recipeIds }.distinct()
}

@Serializable
data class SourceRef(val recipeId: String, val title: String)

/** A grocery line. [generated] items come from the meal plan; [edited] ones are protected from regeneration. */
@Serializable
data class GroceryItem(
    val id: String = newId(),
    val weekStart: String,
    val name: String,
    val quantityText: String = "",
    val aisle: String,
    val checked: Boolean = false,
    val sortIndex: Int = 0,
    val key: String = "",
    val generated: Boolean = false,
    val edited: Boolean = false,
    val sources: List<SourceRef> = emptyList(),
)

/** Keeps a star rating to a whole number 0..5 (0 = no rating). */
fun normalizeRating(v: Int?): Int = (v ?: 0).coerceIn(0, 5)

/** Tapping star [tapped] sets that rating; tapping the star that is already the rating clears it. */
fun nextRating(current: Int, tapped: Int): Int = if (tapped == current) 0 else normalizeRating(tapped)
