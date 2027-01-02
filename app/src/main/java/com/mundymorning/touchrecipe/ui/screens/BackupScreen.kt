package com.mundymorning.touchrecipe.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BackupWork
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Where Android's folder chooser opens. Left to itself it begins at the top of the phone's storage, the one place it does not allow ("Can't use this folder"), and people give up there. */
private val Documents: Uri = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/** Everything that keeps the family's recipes safe, on one page and in plain words. */
@Composable
fun BackupScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val context = LocalContext.current; val lasting = rememberLastingScope()
    val last by c.prefs.lastBackup.collectAsState(); val auto by c.prefs.autoBackup.collectAsState(); val work by c.backupWork.collectAsState()
    // Null while it is being read. What changed since the backup is counted here and not by the database, so from the moment a new backup is made the two never contradict each other.
    val times by remember { c.repo.timesOfChange() }.collectAsState(initial = null)
    val all = times?.size; val changed = times.orEmpty().count { it > last.at }
    val deleted by remember { c.repo.deletedRecipes() }.collectAsState(initial = emptyList())
    val turn by c.backup.safety.changes.collectAsState()
    val copies by produceState(emptyList<SafetyCopy>(), turn) { value = withContext(Dispatchers.IO) { c.backup.safety.all() } }
    var opened by remember { mutableStateOf<OpenedBackup?>(null) }; var bare by remember { mutableStateOf(false) }   // a phone with nothing on it yet has nothing to decide
    var copy by remember { mutableStateOf<SafetyCopy?>(null) }; var going by remember { mutableStateOf<SafetyCopy?>(null) }
    val busy = work.doing != null; val today = remember { LocalDate.now() }
    val here = remember { booleanArrayOf(true) }
    fun open(uri: Uri) = c.busyWith(lasting, "Checking the backup") { val b = c.backup.open(uri); bare = !c.backup.hasAnything(); if (here[0]) opened = b else b.close(); null }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) c.busyWith(lasting, "Saving your backup") { said(c.backup.save(uri, c::copying)) } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) c.busyWith(lasting, "Saving the recipes") { "Saved ${count(c.backup.exportRecipesJson(uri), "recipe")} as a data file, without photos." } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) open(uri) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) c.busyWith(lasting, "Saving the first backup") { if (c.autoBackup.choose(uri)) "From now on, a fresh backup goes to “${c.prefs.autoBackup.value.folderName}” on every day something changes." else null } }
    // a whole backup that was opened from a message or from the Files app
    val arrived by c.pendingBackup.collectAsState()
    LaunchedEffect(arrived, busy) { if (!busy) arrived?.let { u -> c.pendingBackup.value = null; open(u) } }   // it waits its turn while something else is being saved
    DisposableEffect(Unit) { onDispose { here[0] = false; opened?.close(); if (c.backupWork.value.doing == null) c.backupWork.value = BackupWork() } }

    UtilityPage("Backup & Export", { nav.goBackOr(Routes.DRAWER) }) {
        // nothing here yet: then this page is about moving in, and what needs recipes stays away until there are some
        val empty = all == 0
        if (empty) MoveIn(work) { pick.launch(arrayOf("*/*")) }
        else Status(all, changed, last, c.clock(), work, { nav.navigate(Routes.collection()) }) { save.launch("Touch Recipe backup $today.zip") }

        PaperGroup("Every day, by itself") {
            if (!auto.on) {
                Words("Choose a folder once: on this phone, a memory card or a USB stick. On every day something changes, a fresh backup is saved there. The last three are kept.")
                PaintedButton("Choose a folder", { folder.launch(Documents) }, Modifier.fillMaxWidth().testTag("auto-choose"), Tone.GREEN, Glyph.Folder, enabled = !busy)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Seal(if (auto.problem == null) Glyph.Check else Glyph.Warn, auto.problem == null, 42.dp); Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Into “${auto.folderName}”", color = p.heading, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text(auto.problem ?: if (auto.lastAt > 0) "Last one: ${momentInside(auto.lastAt)}" else "The first one comes when there is a recipe to save.", Modifier.testTag("auto-state"), color = if (auto.problem != null) p.error else p.soft, fontSize = 15.sp, lineHeight = 20.sp)
                    }
                }
                FlowLinks {
                    InkLink("Another folder", { folder.launch(Documents) }, Modifier.testTag("auto-choose"), Glyph.Folder)
                    InkLink("Stop", { c.autoBackup.stop() }, Modifier.testTag("auto-stop"), Glyph.Close, hint = "Stops the daily backups. The files already saved stay where they are.")
                }
            }
        }

        if (!empty) PaperGroup("Moving to another phone") {
            Words("Send one file with everything in it: by Quick Share, a message or e-mail. Open it on the other phone, iPhone or Android, and your kitchen moves in.")
            PaintedButton("Send everything", { c.busyWith(lasting, "Packing everything") { sendEverything(context, c.backup.forNewPhone(c::copying)); null } }, Modifier.fillMaxWidth().testTag("send-everything"), Tone.PAPER, Glyph.Phone, enabled = !busy)
        }

        if (!empty) PaperGroup("Bring back a backup") {
            Words("You see what is inside first. Nothing changes until you say so.")
            PaintedButton("Choose a backup file", { pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().testTag("backup-restore"), Tone.PAPER, Glyph.History, enabled = !busy)
        }

        if (copies.isNotEmpty() || deleted.isNotEmpty()) PaperGroup("Second chances", gap = 2.dp) {
            if (deleted.isNotEmpty()) SheetAction(Glyph.Trash, "Recently deleted", { nav.navigate(Routes.DELETED) }, Modifier.testTag("open-deleted"), "${count(deleted.size, "recipe")} waiting there until you remove ${if (deleted.size == 1) "it" else "them"}.")
            copies.forEach { s -> SheetAction(Glyph.Shield, s.reason.label, { copy = s }, Modifier.testTag("safety-copy"), "${momentText(s.at)} · ${count(s.recipes, "recipe")}") }
            if (copies.isNotEmpty()) Text("Touch Recipe makes these copies by itself before anything big happens. They stay on this phone.", Modifier.padding(top = 6.dp), color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
        }

        if (!empty) PaperGroup("Never locked in", note = "A backup is an ordinary ZIP file: your photos as pictures, and the recipes as readable text. Other programs can use it too.") {
            InkLink("Save only the recipes, as a data file (JSON)", { export.launch("Touch Recipe recipes $today.json") }, Modifier.testTag("export-json"), Glyph.Card, size = 16.sp)
        }
    }

    opened?.let { b ->
        RestoreSheet(b, bare, { b.close(); opened = null }) { mode ->
            opened = null
            c.busyWith(lasting, "Bringing everything back") { try { said(c.backup.restore(b, mode)) } finally { withContext(Dispatchers.IO) { b.close() } } }
        }
    }
    copy?.let { s ->
        PaperSheet(s.reason.label, { copy = null }, "${momentText(s.at)} · ${count(s.recipes, "recipe")}") {
            Words("Going back to it makes your recipes, plans and lists what they were then. What you have now is kept as another copy, so you can change your mind.")
            PaintedButton("Go back to this copy", { copy = null; c.busyWith(lasting, "Bringing everything back") { said(c.backup.restore(c.backup.safety.uri(s), RestoreMode.REPLACE)) } }, Modifier.fillMaxWidth().testTag("safety-restore"), Tone.GREEN, Glyph.Undo, enabled = !busy)
            InkLink("Delete this copy", { copy = null; going = s }, Modifier.testTag("safety-delete"), Glyph.Trash, p.error)
        }
    }
    going?.let { s ->
        ConfirmDialog("Delete this copy?", "From ${momentInside(s.at)}, with ${count(s.recipes, "recipe")}. Your recipes stay as they are now, but you can’t go back to this copy any more.", "Delete", destructive = true,
            onDismiss = { going = null }, onConfirm = { going = null; lasting.launch(Dispatchers.IO) { c.backup.safety.delete(s) } })
    }
}

/** A kitchen without recipes yet: how the ones from another phone, or from a backup, get in. */
@Composable
private fun MoveIn(work: BackupWork, onPick: () -> Unit) {
    val p = paperNow
    PaperGroup("Bring your recipes in", Modifier.testTag("move-in"), gap = 12.dp) {
        listOf(
            "On the other phone, open Touch Recipe’s kitchen drawer, then Backup & Export, and tap “Send everything”.",
            "Let the file come to this phone: by Quick Share, a message or e-mail.",
            "Tap it there, or choose it here.",
        ).forEachIndexed { i, line ->
            Row(verticalAlignment = Alignment.CenterVertically) { NumberSeal(i + 1); Words(line, Modifier.padding(start = 13.dp).weight(1f)) }
        }
        if (work.doing == null) PaintedButton("Choose the file", onPick, Modifier.fillMaxWidth().testTag("backup-restore"), icon = Glyph.Phone)
        Progress(work)
        if (work.doing == null) Text("If the other phone says “Back up everything” instead, that file works too, and so does any backup you saved earlier. You see what is inside before anything happens.", color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** What is being done right now, or how it ended. */
@Composable
private fun Progress(work: BackupWork) {
    val p = paperNow
    if (work.doing != null) Column(Modifier.testTag("backup-working").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(work.doing + "…", color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        if (work.part == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.green, trackColor = p.line) else LinearProgressIndicator({ work.part }, Modifier.fillMaxWidth(), color = p.green, trackColor = p.line, drawStopIndicator = {})
        Text("You can leave this page. Please keep the app open until it is done.", color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
    }
    work.said?.let { Text(it, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("backup-message"), color = if (work.failed) p.error else p.heading, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold) }
}

/** The answer to the only question that matters here: are my recipes safe? */
@Composable
private fun Status(all: Int?, changed: Int, last: LastBackup, now: Long, work: BackupWork, onSee: () -> Unit, onSave: () -> Unit) {
    val p = paperNow; val copying = work.doing != null
    val good = last.at > 0 && changed == 0
    val (title, text) = when {
        all == null -> "" to ""
        last.at == 0L -> "Not backed up yet" to "Your ${count(all, "recipe")} ${if (all == 1) "is" else "are"} only on this phone. If it gets lost, so ${if (all == 1) "does" else "do"} ${if (all == 1) "it" else "they"}."
        changed == 0 -> "Everything is backed up" to "Last backup: ${momentInside(last.at)}, with ${count(last.recipes, "recipe")}."
        else -> "${count(changed, "recipe")} changed since your last backup" to "It was made ${daysAgo(last.at, now)}, with ${count(last.recipes, "recipe")}."
    }
    PaperGroup(null, Modifier.testTag("backup-status"), gap = 12.dp) {
        Row(Modifier.onceKnown(all != null), verticalAlignment = Alignment.CenterVertically) {
            Seal(if (good) Glyph.Shield else Glyph.Warn, good); Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.wholeWords().semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 26.sp)
                Text(text, color = p.soft, fontSize = 16.sp, lineHeight = 21.sp)
            }
        }
        if (!copying) PaintedButton("Back up everything now", onSave, Modifier.fillMaxWidth().testTag("backup-export"), icon = Glyph.Shield, enabled = all != null)
        Progress(work)
        if (work.restored && !copying) InkLink("See my recipes", onSee, Modifier.testTag("restore-see"), Glyph.Book)
        if (!copying) Text("You choose where it goes: Google Drive, this phone, a memory card. Every backup is read back and checked.", color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** What is inside a backup, and the one decision there is to make. */
@Composable
private fun RestoreSheet(b: OpenedBackup, empty: Boolean, onDismiss: () -> Unit, onGo: (RestoreMode) -> Unit) {
    val p = paperNow; val v = b.preview; var mode by remember(b) { mutableStateOf(RestoreMode.MERGE) }
    PaperSheet("What’s in this backup", onDismiss) {
        Column(Modifier.testTag("restore-inside"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val more = v.recipes - v.names.size
            if (v.names.isNotEmpty()) Handwritten(v.names.joinToString(", ") + if (more > 0) " and $more more" else "", size = 22.sp, maxLines = 4)
            FactLine(listOfNotNull(count(v.recipes, "recipe"), count(v.photos + v.originals, "picture").takeIf { v.photos + v.originals > 0 }, count(v.cookbooks, "cookbook").takeIf { v.cookbooks > 0 }, count(v.meals, "planned meal").takeIf { v.meals > 0 }), color = p.ink, size = 16.sp)
            if (v.exportedAt > 0) Words("Made ${momentInside(v.exportedAt)}", soft = true)
            if (b.missing > 0) Text("${count(b.missing, "picture")} could not be found in the file.${if (b.unread > 0) "" else " The recipes are complete."}", color = p.error, fontSize = 15.sp, lineHeight = 20.sp)
            if (b.unread > 0) Text(notRead(b.unread), color = p.error, fontSize = 15.sp, lineHeight = 20.sp)
        }
        if (empty) PaintedButton("Bring it all back", { onGo(RestoreMode.REPLACE) }, Modifier.fillMaxWidth().testTag("restore-go"), icon = Glyph.Check)
        else {
            ChoiceCard("Add to what I have", "Brings in what is missing, and newer versions of what is here. Nothing of yours is removed.", mode == RestoreMode.MERGE, { mode = RestoreMode.MERGE }, Modifier.testTag("restore-merge"))
            ChoiceCard("Replace what I have", "Your recipes, plans and lists become exactly those in the backup. A safety copy of today’s is made first.", mode == RestoreMode.REPLACE, { mode = RestoreMode.REPLACE }, Modifier.testTag("restore-replace"))
            PaintedButton(if (mode == RestoreMode.MERGE) "Add ${count(v.recipes, "recipe")}" else "Replace everything", { onGo(mode) }, Modifier.fillMaxWidth().testTag("restore-go"), icon = Glyph.Check)
        }
        InkLink("Not now", onDismiss, Modifier.align(Alignment.CenterHorizontally))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowLinks(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) { content() }

private fun daysAgo(at: Long, now: Long): String = when (val d = (now - at) / 86_400_000L) { 0L -> "today"; 1L -> "yesterday"; in 2L..60L -> "$d days ago"; else -> "on ${momentInside(at)}" }

private fun said(r: BackupReport): String {
    val what = listOfNotNull(count(r.recipes, "recipe"), count(r.photos + r.originals, "picture").takeIf { r.photos + r.originals > 0 }).joinToString(" and ")
    return if (r.checked) "Saved and checked: $what, ${sizeText(r.bytes)}." else "Saved: $what. That place doesn’t let the app read the file back, so it could not be checked."
}

private fun said(s: RestoreSummary): String = listOfNotNull(
    "Done. " + listOfNotNull(count(s.added, "recipe") + " added", "${s.updated} brought up to date".takeIf { s.updated > 0 }, "${s.unchanged} already here".takeIf { s.unchanged > 0 }).joinToString(", ") + ".",
    "Your own shopping list was kept.".takeIf { s.keptList }, "The shopping list in the backup could not be read; yours was left as it is.".takeIf { s.listProblem },
    "${count(s.missingFiles, "picture")} could not be found in the file.".takeIf { s.missingFiles > 0 }, notRead(s.unread).takeIf { s.unread > 0 },
).joinToString(" ")

internal fun notRead(n: Int) = "${count(n, "thing")} in this file could not be read, or only in part. Everything else is here."

fun sizeText(bytes: Long): String = if (bytes < 1_000_000) "${(bytes / 1000).coerceAtLeast(1)} KB" else if (bytes < 10_000_000) "%.1f MB".format(bytes / 1e6) else "${bytes / 1_000_000} MB"

private fun AppContainer.copying(done: Int, of: Int) { if (of > 0) backupWork.value = backupWork.value.let { if (it.doing == null) it else it.copy(part = done.toFloat() / of) } }

/** Runs one thing at a time, tells how far it is, and keeps what came of it until the person has seen it. */
private fun AppContainer.busyWith(scope: CoroutineScope, doing: String, work: suspend () -> String?) {
    if (backupWork.value.doing != null) return
    backupWork.value = BackupWork(doing)
    scope.launch {
        backupWork.value = try { val said = work(); BackupWork(said = said, restored = said?.startsWith("Done.") == true) }
        catch (e: CancellationException) { backupWork.value = BackupWork(); throw e }
        catch (e: Throwable) { BackupWork(said = (e as? BackupException)?.message ?: if (e is OutOfMemoryError) "There was not enough memory for that. Close other apps and try again." else "That didn’t work. Nothing was changed.", failed = true) }
    }
}

private fun sendEverything(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).setType(RecipeShare.MIME).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "My recipes")
        .putExtra(Intent.EXTRA_TEXT, "All my recipes. Open this file with Touch Recipe on the other phone.").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    sendAway(context, send, "Send everything")
}
