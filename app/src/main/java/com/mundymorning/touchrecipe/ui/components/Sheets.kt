package com.mundymorning.touchrecipe.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.core.content.FileProvider
import com.mundymorning.touchrecipe.core.model.EditRow
import com.mundymorning.touchrecipe.core.model.newId
import com.mundymorning.touchrecipe.ui.art.*
import java.io.File

/** Gallery picker (no storage permission needed) and camera capture via the system camera app (no CAMERA permission needed). */
class PhotoPickers(val gallery: () -> Unit, val camera: () -> Unit)

@Composable
fun rememberPhotoPickers(onPicked: (Uri) -> Unit, onError: (String) -> Unit = {}): PhotoPickers {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(onPicked) }
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }   // phones short of memory close the app while the camera is open; the photo still finds its way
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) pending?.let(onPicked) }
    val allowed = rememberCameraPermission(onError)
    return remember {
        PhotoPickers(
            gallery = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            camera = { allowed {
                try {
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val f = File(dir, "capture-${newId().take(8)}.jpg")
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                    pending = uri; take.launch(uri)
                } catch (e: Exception) { onError("The camera couldn’t be opened. You can choose a photo from your gallery instead.") }
            } },
        )
    }
}

/** Pickers for pictures of a recipe: the gallery lets several be chosen at once (the pages of one recipe, in the order chosen), and the camera takes one page at a time. */
@Composable
fun rememberPageImagePickers(onGallery: (List<Uri>) -> Unit, onCamera: (Uri) -> Unit, onError: (String) -> Unit = {}): PhotoPickers {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PAGES)) { if (it.isNotEmpty()) onGallery(it) }
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }   // phones short of memory close the app while the camera is open; the photo still finds its way
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) pending?.let(onCamera) }
    val allowed = rememberCameraPermission(onError)
    return remember {
        PhotoPickers(
            gallery = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            camera = { allowed {
                try {
                    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(dir, "capture-${newId().take(8)}.jpg"))
                    pending = uri; take.launch(uri)
                } catch (e: Exception) { onError("The camera couldn’t be opened. You can choose photos from your gallery instead.") }
            } },
        )
    }
}
const val MAX_PAGES = 10

/** Runs an action once the camera may be used. The app declares CAMERA for barcode scanning, so Android requires it for photos too. */
@Composable
private fun rememberCameraPermission(onError: (String) -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else onError("Camera access is off. You can choose photos from your gallery instead.")
        waiting = null
    }
    return remember {
        { action ->
            if (context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) action()
            else { waiting = action; ask.launch(android.Manifest.permission.CAMERA) }
        }
    }
}

fun shareText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text)
    sendAway(context, send, title)
}

/** Android's window of places something can be sent to. Our own entries ("Import to Touch Recipe", "Add to Grocery List") are left out: what is sent from here is here already. */
fun sendWindow(context: Context, send: Intent, title: String): Intent {
    val own = context.packageManager.queryIntentActivities(Intent(send.action).setType(send.type).setPackage(context.packageName), 0).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    return Intent.createChooser(send, title).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own.toTypedArray())
}

fun sendAway(context: Context, send: Intent, title: String) = context.startActivity(sendWindow(context, send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

fun openLink(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
} catch (e: Exception) { false }

/** Lines as they stand while they are edited: still there after Android closed the app meanwhile, to make room for another one. */
private val linesSaver = listSaver<List<EditRow>, String>({ l -> l.flatMap { listOf(it.id, if (it.header) "header" else "", it.text) } }, { it.chunked(3) { (id, header, text) -> EditRow(id, text, header.isNotEmpty()) } })

/** Full-height editor for ingredient/direction lists: add, edit, delete with undo, reorder, auto-renumber. Closing it with changes asks first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RowsEditorSheet(
    title: String, initial: List<EditRow>, hint: String, numbered: Boolean, allowHeaders: Boolean,
    note: String? = null, /** Closes it. */ onSave: suspend (List<EditRow>) -> Unit, onDismiss: () -> Unit,
) {
    val start = remember { initial.ifEmpty { listOf(EditRow(newId(), "")) } }
    var rows by rememberSaveable(stateSaver = linesSaver) { mutableStateOf(start) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberScope(); val saving = rememberSaving()
    var showErrors by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf<String?>(null) }
    fun add(header: Boolean) { val r = EditRow(newId(), "", header); rows = rows + r; added = r.id }
    val changed by rememberUpdatedState(rows.filter { it.text.isNotBlank() } != start.filter { it.text.isNotBlank() })
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v -> if (v == SheetValue.Hidden && changed) { asking = true; false } else true })
    val p = paperNow
    fun save() {
        val cleaned = rows.filter { it.text.isNotBlank() }
        if (cleaned.size != rows.size && !showErrors) { showErrors = true; scope.launch { snack.showSnackbar("Empty lines are marked. Save again to remove them.") } }
        else saving { onSave(cleaned) }
    }
    PaperSheet(title, { if (changed) asking = true else onDismiss() }, state, note, scroll = false) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
            Box(Modifier.weight(1f)) {
                EditableRows(
                    rows, { rows = it }, onDelete = { row, index ->
                        val before = rows
                        rows = rows.filter { it.id != row.id }
                        scope.launch { snack.undoable("Removed line ${index + 1}") { rows = before } }
                    },
                    Modifier.fillMaxSize(), numbered = numbered, hint = hint, showErrors = showErrors, tag = "editor-rows", onJoined = { before -> scope.launch { snack.undoable("Joined with the line above") { rows = before } } }, focusRow = added, onFocused = { added = null },
                )
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter)) { MessageSlip(it) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaintedButton(if (numbered) "Add step" else "Add line", { add(false) }, Modifier.weight(1f), Tone.SAGE, Glyph.Plus, fontSize = 16.sp, minHeight = 48.dp)
                if (allowHeaders) PaintedButton("Add section", { add(true) }, Modifier.weight(1f), Tone.SAGE, Glyph.Plus, fontSize = 16.sp, minHeight = 48.dp)
            }
            NotKeptYet(saving)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaintedButton("Cancel", { if (changed) asking = true else onDismiss() }, Modifier.weight(1f), Tone.PAPER)
                PaintedButton("Save", { save() }, Modifier.weight(1.4f))
            }
        }
    }
    if (asking) AlertDialog(
        { asking = false }, title = { Text("Save your changes?") }, text = { Text("You changed the ${title.lowercase()} and haven’t saved yet.") },
        confirmButton = { TextButton({ asking = false; val now = rows.filter { it.text.isNotBlank() }; saving { onSave(now) } }) { Text("Save") } },
        dismissButton = { Row { TextButton({ asking = false; onDismiss() }) { Text("Discard") }; TextButton({ asking = false }) { Text("Keep editing") } } },
    )
}
