package com.mundymorning.touchrecipe.data

import android.content.Context
import com.mundymorning.touchrecipe.core.model.HelpNote
import com.mundymorning.touchrecipe.core.model.OriginalSource
import com.mundymorning.touchrecipe.core.model.Recipe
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

    @Synchronized fun save(e: OpenEdit) {
        if (e.isEmpty) return
        if (runCatching { SafeFiles.write(file, json.encodeToString(OpenEdit.serializer(), e).toByteArray()) }.isSuccess) _open.value = e
    }

    /** The saved edit for this recipe (null for a new recipe), or null when there is none. */
    fun find(editId: String?): OpenEdit? = _open.value?.takeIf { it.editId == editId }

    /** Saved or discarded: there is nothing to come back to. */
    @Synchronized fun clear() { file.delete(); _open.value = null }

    /** Another recipe is about to be edited: keep the first one with the unfinished recipes. */
    fun setAside() {
        val e = _open.value ?: return
        if (!e.isEmpty) drafts.save(RescueDraft(recipe = e.recipe, source = e.source, recipeId = e.editId, imageCandidates = e.imageCandidates, helpNotes = emptyList<HelpNote>(), createdAt = e.savedAt, updatedAt = e.savedAt))
        clear()
    }
}
