package com.mundymorning.touchrecipe.data

import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.shop.eraseShopping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Knows which files are still needed. Removing files is always the last step, and only ever of files nothing refers to. */
class Housekeeping(private val c: AppContainer) {

    /** Every picture used by a recipe, an earlier version, a deleted recipe, a cookbook, an unfinished recipe, the open editor or a safety copy. */
    suspend fun photosInUse(): Set<String> = withContext(Dispatchers.IO) {
        val out = HashSet(c.repo.photoNames())
        c.drafts.all().forEach { d -> out += d.recipe.photoFiles; (d.undo + d.redo).forEach { out += it.photoFiles } }
        c.editor.open.value?.let { out += it.recipe.photoFiles }
        c.importSession.photoFile?.let { out += it }; c.importSession.draft.value?.let { d -> out += d.recipe.photoFiles; d.suggestedPhoto?.let { out += it } }
        out += c.backup.safety.photosNeeded()
        out
    }

    /** After the app has started, quietly: a safety copy after an update, a weekly tidy of leftover pictures, and a due automatic backup. */
    suspend fun upkeep() = withContext(Dispatchers.IO) {
        val before = c.prefs.lastVersion
        if (before != BuildConfig.VERSION_NAME) {
            // an existing library has just met a new version of the app: keep it as it is now. If that does not work, the next start tries again
            runCatching { c.backup.safety.make(SafetyReason.AFTER_UPDATE) }.onSuccess { c.prefs.lastVersion = BuildConfig.VERSION_NAME }.onFailure { android.util.Log.w("TouchRecipe", "the copy after the update", it) }
        }
        runCatching { Bundles.tidy(c.context) }
        if (c.clock() - c.prefs.tidiedAt > WEEK_MS) {
            runCatching { c.photos.quiet.withLock { c.photos.sweep(photosInUse(), c.clock()) } }
            c.prefs.tidiedAt = c.clock()
        }
        runCatching { c.autoBackup.run() }
        Unit
    }

    /** "Remove for good" in Recently deleted: the recipes, their earlier versions, their pictures and their originals. */
    suspend fun removeForGood(keptIds: List<String>) = withContext(Dispatchers.IO) {
        c.photos.quiet.withLock {
            val gone = c.repo.forgetDeleted(keptIds); val used = photosInUse()
            gone.flatMap { it.recipe.photoFiles }.distinct().filter { it !in used }.forEach { c.photos.delete(it) }
            gone.forEach { k -> if (c.repo.getRecipe(k.recipeId) == null) c.originals.unlink(k.recipeId, c.drafts) }
        }
    }

    /**
     * "Delete everything". With [keepCopy] a safety copy is made first, and the pictures it needs stay with it; so do the copies that are there already.
     * When it cannot be made, nothing is deleted. Without it, nothing the person made is left on the phone.
     */
    suspend fun eraseEverything(keepCopy: Boolean) = withContext(Dispatchers.IO) { c.photos.quiet.withLock { erase(keepCopy) } }

    private suspend fun erase(keepCopy: Boolean): SafetyCopy? {
        val copy = if (!keepCopy) null else try { c.backup.safety.make(SafetyReason.BEFORE_DELETE_ALL) } catch (e: CancellationException) { throw e } catch (e: Exception) {
            throw BackupException("Nothing was deleted, because the safety copy could not be made. " + if (BackupManager.outOfSpace(e)) "There isn’t enough free space on this phone." else "Please try again.", e)
        }
        TimerAlarm.cancelAll(c.context)
        c.repo.clearEverything()
        c.db.categories().clear(); c.repo.ensureSeeded()
        withContext(Dispatchers.Main.immediate) { c.eraseShopping(); forgetVisits() }
        c.prefs.saveTimers(emptyList())
        c.editor.clear(); c.unsaved.eraseAll(); c.importSession.clear(); c.drafts.eraseAll()
        if (!keepCopy) { c.backup.safety.eraseAll(); c.originals.eraseAll(); c.photos.all().forEach { it.delete() } }
        c.context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        c.prefs.recordBackup(0L, 0)
        return copy
    }

    /** Websites opened inside the app leave cookies and stored pages behind, as they do in any browser. A phone without a web view has none. */
    private fun forgetVisits() = runCatching { android.webkit.CookieManager.getInstance().run { removeAllCookies(null); flush() }; android.webkit.WebStorage.getInstance().deleteAllData() }

    private companion object { const val WEEK_MS = 7L * 24 * 3600 * 1000 }
}
