package com.mundymorning.touchrecipe

import android.app.Application
import android.content.Context
import com.mundymorning.touchrecipe.core.model.ImportDraft
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.ui.art.ArtLoader
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Holds an import between "We found a recipe" and Save. It is not a recipe until the user saves it, but it is written down here,
 * so an import nobody looked over yet is still waiting when the phone closed the app in between.
 */
class ImportSession(private val file: File) {
    @Serializable private class Kept(val draft: ImportDraft, val photo: String? = null)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val before = runCatching { if (file.isFile) json.decodeFromString(Kept.serializer(), file.readText()) else null }.getOrNull()
    val draft = MutableStateFlow(before?.draft)
    @Volatile var photoFile: String? = before?.photo
    fun clear() { draft.value = null; photoFile = null }
    /** Runs as long as the app does. */
    suspend fun keep(): Nothing = draft.collect { d -> runCatching { if (d == null) file.delete() else SafeFiles.write(file, json.encodeToString(Kept.serializer(), Kept(d, photoFile)).toByteArray()) } }
}

/** An import waiting for the word-by-word review (Pick the words): the automatic reading, until the person makes the recipe or skips. */
class MarkupHolder { val request = MutableStateFlow<ImportDraft?>(null) }

/** A page waiting to be opened in the in-app browser to pick the recipe's words on it. [html] is a saved page opened from a file; [base] is what the automatic check found. */
class BrowserRequest(val url: String, val html: String? = null, val base: ImportDraft? = null, /** The person asked for this very page: as soon as it shows a complete recipe, bring it in. */ val readIt: Boolean = false)
class BrowserHolder { val request = MutableStateFlow<BrowserRequest?>(null) }

/** What the Backup page is doing ([doing], [part] of it done), and what came of the last thing it did. */
data class BackupWork(val doing: String? = null, val part: Float? = null, val said: String? = null, val failed: Boolean = false, val restored: Boolean = false)

/** Whether this phone has a way to the internet at all. When that can't be told, it counts as yes. */
private fun connected(context: Context): Boolean = runCatching {
    val net = context.getSystemService(android.net.ConnectivityManager::class.java)
    net.activeNetwork?.let(net::getNetworkCapabilities)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}.getOrDefault(true)

/** Manual dependency graph; every collaborator can be replaced in tests. */
class AppContainer(
    val context: Context,
    val db: AppDatabase = AppDatabase.create(context),
    val fetcher: PageFetcher = HttpPageFetcher { connected(context) },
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
    val backup = BackupManager(context, repo, photos, prefs, originals, drafts, clock) { atWork() }
    val autoBackup = AutoBackup(context, backup, repo, prefs, clock)
    /** Sending recipes to another phone and receiving them, as files. */
    val sharing = Sharing(context, repo, photos, originals, drafts, clock)
    val importSession = ImportSession(File(File(context.filesDir, "editor"), "import.json"))
    /** The recipe being written right now, saved as the person types. */
    val editor = EditorStore(context, drafts)
    /** What is being written or waits to be looked over at this moment, as a backup keeps it. */
    private fun atWork(): List<RescueDraft> {
        val open = editor.open.value?.takeIf { !it.isEmpty }; val arrived = importSession.draft.value?.takeIf { open?.isOf(it) != true }
        return listOfNotNull(open?.asUnfinished(), arrived?.let { Rescue.fromImport(it, importSession.photoFile, clock()) })
    }
    /** Stories and memories being typed in a sheet, kept until they are saved. */
    val unsaved = Unsaved(context)
    val housekeeping = Housekeeping(this)
    /** Something could not be written down, because the phone is full. What was to be changed is as it was, and the page that is open says so. */
    val notKept = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Minds the work that pages begin, so that a full phone does not end the app in the middle of cooking. Every other fault goes its usual way. */
    val minder = CoroutineExceptionHandler { _, e -> if (BackupManager.notWritten(e)) notKept.tryEmit(Unit) else throw e }
    /** Work that must outlive the screen that started it (a backup, tidying up). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + minder)
    init { scope.launch(Dispatchers.IO) { importSession.keep() } }
    /** What the kitchen will show, read while the opening picture is up. The kitchen takes it once; after that it asks the database itself. */
    @Volatile internal var kitchen: com.mundymorning.touchrecipe.ui.screens.KitchenNow? = null
    /** The week shown by both the Meal Planner and the Grocery List. */
    val selectedWeek = MutableStateFlow(com.mundymorning.touchrecipe.core.planner.Planner.weekStart(java.time.LocalDate.now(), if (prefs.sundayStart.value) java.time.DayOfWeek.SUNDAY else java.time.DayOfWeek.MONDAY))
    /** A web address copied a moment ago, to offer it for the import. */
    val copied by lazy { CopiedLink(context, clock) }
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
    /** A whole backup opened from another app (sent from the old phone): the Backup page shows what is inside. */
    val pendingBackup = MutableStateFlow<android.net.Uri?>(null)
    /** A backup being made or brought back. It goes on when the person leaves the page, and its result waits for them. */
    val backupWork = MutableStateFlow(BackupWork())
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

    /** Never called on a phone; test environments end an app this way, and what it still meant to do in the background must end with it. */
    override fun onTerminate() { container.scope.cancel(); super.onTerminate() }

    override fun onCreate() {
        super.onCreate()
        com.mundymorning.touchrecipe.ui.StartClock.mark("app")
        // Alarms can be lost (force stop, some phones' battery savers): opening the app puts them back.
        val times = com.mundymorning.touchrecipe.data.Prefs(this).reminders.value
        if (times.isNotEmpty()) com.mundymorning.touchrecipe.data.MealReminders.sync(this, times)
        // Tidying up and automatic backups wait until the person is already in the kitchen.
        container.scope.launch { kotlinx.coroutines.delay(12_000); container.housekeeping.upkeep() }
        com.mundymorning.touchrecipe.ui.StartClock.mark("app ready")
    }
}
