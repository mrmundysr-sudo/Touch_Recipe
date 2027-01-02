package com.mundymorning.touchrecipe.data

import android.content.Context
import com.mundymorning.touchrecipe.core.model.ImportDraft
import com.mundymorning.touchrecipe.core.model.OriginalSource
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A recipe as it stands in the editor. [editId] is the recipe being changed, or null for a new one. */
@Serializable
data class OpenEdit(
    val editId: String? = null, val recipe: Recipe = Recipe(), val sourceText: String = "",
    /** For a new import: the original it was read from, so it is still attached when the recipe is saved. */
    val source: OriginalSource = OriginalSource(), val imageCandidates: List<String> = emptyList(), val savedAt: Long = 0L,
) {
    /** Whether this is the recipe that was brought in as [d], being looked over. */
    fun isOf(d: ImportDraft?): Boolean = d != null && editId == null && recipe.id == d.recipe.id
    fun asUnfinished() = RescueDraft(id = Rescue.OPEN + recipe.id, recipe = recipe, source = source, recipeId = editId, imageCandidates = imageCandidates, createdAt = savedAt, updatedAt = savedAt)
    val isEmpty: Boolean get() = recipe.title.isBlank() && recipe.ingredients.all { it.text.isBlank() } && recipe.directions.all { it.text.isBlank() } && recipe.notes.isBlank() && recipe.description.isBlank() && recipe.photo == null && source.isEmpty && recipe.family == null
}

/**
 * Writes the open editor to the phone as the person types, so a phone call, a flat battery or Android closing the app never costs
 * them a recipe. There is one open edit; starting another moves the first to Unfinished recipes rather than dropping it.
 */
class EditorStore(context: Context, private val drafts: DraftStore) {
    private val file = File(File(context.filesDir, "editor"), "open.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _open = MutableStateFlow(runCatching { json.decodeFromString(OpenEdit.serializer(), file.readText()) }.getOrNull())
    /** What was being written when the app last stopped, until it is saved, discarded or continued. */
    val open: StateFlow<OpenEdit?> = _open.asStateFlow()

    /** False when it could not be written: the phone is full, or another recipe that is still open could not be put aside. */
    @Synchronized fun save(e: OpenEdit): Boolean {
        if (e.isEmpty) return true
        val was = _open.value
        if (was != null && (was.editId != e.editId || was.recipe.id != e.recipe.id) && !setAside()) return false   // never written over another recipe
        if (runCatching { SafeFiles.write(file, json.encodeToString(OpenEdit.serializer(), e).toByteArray()) }.isFailure) return false
        _open.value = e; return true
    }

    /** The saved edit for this recipe (null for a new recipe), or null when there is none. */
    fun find(editId: String?): OpenEdit? = _open.value?.takeIf { it.editId == editId }

    /** Saved or discarded: there is nothing to come back to. */
    @Synchronized fun clear() { file.delete(); _open.value = null }

    /** Another recipe is about to be edited: the first one is kept with the unfinished recipes. False when it could not be stored there; then it stays open. */
    @Synchronized fun setAside(): Boolean {
        val e = _open.value ?: return true
        if (!e.isEmpty && !drafts.add(e.asUnfinished())) return false
        clear(); return true
    }
}
