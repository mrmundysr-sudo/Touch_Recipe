package com.mundymorning.touchrecipe.data

import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.model.newId
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ShareResult(val added: Int, val copied: Int, val replaced: Int, val skipped: Int, private val addedIds: List<String>, private val replacedOld: List<Recipe>, private val repo: Repository) {
    suspend fun undo() { addedIds.forEach { repo.deleteRecipe(it) }; replacedOld.forEach { repo.restoreRecipe(it) } }
}

object ShareImporter {
    suspend fun build(repo: Repository, photos: PhotoStore, ids: List<String>, appVersion: String): RecipeShare.Built = withContext(Dispatchers.IO) {
        val all = repo.allRecipes().associateBy { it.id }
        RecipeShare.build(ids.mapNotNull { all[it] }, { n -> photos.file(n).takeIf { it.exists() }?.readBytes() }, appVersion)
    }

    /** A duplicate defaults to skip when no choice is given; a recipe that is not a duplicate is always added. */
    suspend fun apply(repo: Repository, photos: PhotoStore, parsed: RecipeShare.Parsed, choices: Map<String, Choice>): ShareResult = withContext(Dispatchers.IO) {
        val existing = repo.allRecipes()
        val known = repo.db.categories().all().map { it.id }.toSet()
        val addedIds = ArrayList<String>(); val replaced = ArrayList<Recipe>(); var copied = 0; var skipped = 0
        fun putPhoto(name: String?): String? {
            if (name == null) return null
            val bytes = parsed.photos[name] ?: return if (photos.exists(name)) name else null
            val safe = name.endsWith(".jpg") && !name.contains('/') && !name.contains("..")
            val out = if (safe && !photos.exists(name)) name else "${newId()}.jpg"
            photos.file(out).writeBytes(bytes); return out
        }
        for ((recipe, dup) in RecipeShare.classify(parsed.recipes, existing)) {
            val choice = if (dup != null) choices[recipe.id] ?: Choice.SKIP else null
            if (dup != null && choice == Choice.SKIP) { skipped++; continue }
            if (dup != null && choice == Choice.REPLACE) { replaced.add(dup); repo.saveRecipe(RecipeShare.asReplacement(recipe, dup, putPhoto(recipe.photo))) }
            else { val saved = repo.saveRecipe(RecipeShare.asNew(recipe, putPhoto(recipe.photo), choice ?: Choice.SKIP, known)); addedIds.add(saved.id); if (choice == Choice.COPY) copied++ }
        }
        ShareResult(addedIds.size, copied, replaced.size, skipped, addedIds, replaced, repo)
    }
}
