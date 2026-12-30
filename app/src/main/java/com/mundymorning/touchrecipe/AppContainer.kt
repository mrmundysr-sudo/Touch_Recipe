package com.mundymorning.touchrecipe

import android.app.Application
import android.content.Context
import com.mundymorning.touchrecipe.core.model.ImportDraft
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.ui.art.ArtLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Holds an import between "Continue to Review" and Save. Nothing here is persisted until the user saves. */
class ImportSession {
    val draft = MutableStateFlow<ImportDraft?>(null)
    var photoFile: String? = null
    fun clear() { draft.value = null; photoFile = null }
}

/** An import waiting for the word-by-word review (Pick the words): the automatic reading, until the person makes the recipe or skips. */
class MarkupHolder { val request = MutableStateFlow<ImportDraft?>(null) }

/** A page waiting to be opened in the in-app browser to pick the recipe's words on it. [html] is a saved page opened from a file; [base] is what the automatic check found. */
class BrowserRequest(val url: String, val html: String? = null, val base: ImportDraft? = null)
class BrowserHolder { val request = MutableStateFlow<BrowserRequest?>(null) }

/** Manual dependency graph; every collaborator can be replaced in tests. */
class AppContainer(
    val context: Context,
    val db: AppDatabase = AppDatabase.create(context),
    val fetcher: PageFetcher = HttpPageFetcher(),
    val ocr: OcrEngine = MlKitOcr(),
    val prefs: Prefs = Prefs(context),
    val clock: () -> Long = System::currentTimeMillis,
) {
    val repo = Repository(db, clock)
    val photos = PhotoStore(context)
    val art = ArtLoader(context)
    /** Originals (page snapshots, PDFs, scans) and unfinished recipes: plain files, no database change. */
    val originals = OriginalStore(context)
    val drafts = DraftStore(context)
    val importer = ImportService(context, fetcher, ocr, photos, originals)
    val backup = BackupManager(context, repo, photos, prefs, originals, drafts, clock)
    val autoBackup = AutoBackup(context, backup, repo, prefs, clock)
    /** Sending recipes to another phone and receiving them, as files. */
    val sharing = Sharing(context, repo, photos, originals, drafts, clock)
    val importSession = ImportSession()
    /** The recipe being written right now, saved as the person types. */
    val editor = EditorStore(context, drafts)
    /** Stories and memories being typed in a sheet, kept until they are saved. */
    val unsaved = Unsaved(context)
    val housekeeping = Housekeeping(this)
    /** Work that must outlive the screen that started it (a backup, tidying up). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The week shown by both the Meal Planner and the Grocery List. */
    val selectedWeek = MutableStateFlow(com.mundymorning.touchrecipe.core.planner.Planner.weekStart(java.time.LocalDate.now(), if (prefs.sundayStart.value) java.time.DayOfWeek.SUNDAY else java.time.DayOfWeek.MONDAY))
    /** Content handed over by the Android share sheet, consumed by the Import screen. */
    val pendingShare = MutableStateFlow<ImportInput?>(null)
    /** A screen asked for by the shopping list, e.g. "planner" or "detail/<id>". */
    val pendingRoute = MutableStateFlow<String?>(null)
    /** True while the shopping list is what the person last had open, so the app icon returns to it. */
    var shoppingOpen = false
    /** Set by Cook Mode while the volume buttons turn the steps: called with true for volume up. */
    var volumeKeys: ((Boolean) -> Unit)? = null
    val markup = MarkupHolder()
    val browser = BrowserHolder()
    /** A `.touchrecipe` file opened from another app (or picked in Print & Share): shown on a page of its own before anything is added. */
    val pendingRecipeFile = MutableStateFlow<android.net.Uri?>(null)
    /** The file once it is unpacked, while the person decides what to add. */
    val arrival = MutableStateFlow<Arrival?>(null)
}

class TouchRecipeApplication : Application() {
    val container by lazy { AppContainer(this) }

    /** Pictures are kept in memory only while there is room; they are read again when a page needs them. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION") val tight = level >= TRIM_MEMORY_BACKGROUND || level in TRIM_MEMORY_RUNNING_LOW until TRIM_MEMORY_UI_HIDDEN
        if (tight) { container.art.trim(); com.mundymorning.touchrecipe.ui.components.forgetPictures() }
    }

    override fun onCreate() {
        super.onCreate()
        // Alarms can be lost (force stop, some phones' battery savers): opening the app puts them back.
        val times = com.mundymorning.touchrecipe.data.Prefs(this).reminders.value
        if (times.isNotEmpty()) com.mundymorning.touchrecipe.data.MealReminders.sync(this, times)
        // Tidying up and automatic backups wait until the person is already in the kitchen.
        container.scope.launch { kotlinx.coroutines.delay(12_000); container.housekeeping.upkeep() }
    }
}
