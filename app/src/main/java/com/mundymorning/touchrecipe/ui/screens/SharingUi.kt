package com.mundymorning.touchrecipe.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import com.mundymorning.touchrecipe.data.ShareImporter
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun msgOf(e: Throwable) = if (e is BackupException) (e.message ?: "That didn't work. Nothing was changed.") else "That didn't work. Nothing was changed."

/** "Send to another Touch Recipe user": a checklist, then one file through Android's share sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendRecipesSheet(c: AppContainer, recipes: List<Recipe>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val sorted = remember(recipes) { recipes.sortedBy { it.title.lowercase() } }
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Send to another Touch Recipe user", style = MaterialTheme.typography.headlineSmall)
            Text("Choose one or more recipes. They arrive exactly as they are here, with their photos, and your own recipes are not changed.", Modifier.padding(vertical = 6.dp))
            Row {
                TextButton({ chosen = sorted.map { it.id }.toSet() }, Modifier.testTag("send-all")) { Text("Select all") }
                TextButton({ chosen = emptySet() }) { Text("Select none") }
            }
            Column(Modifier.weight(1f, fill = false).heightIn(max = 380.dp).verticalScroll(rememberScrollState()).testTag("send-list")) {
                for (r in sorted) {
                    val on = r.id in chosen
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Checkbox) { chosen = if (on) chosen - r.id else chosen + r.id }.testTag("send-row:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, null)
                        Text(r.title.trim().ifEmpty { "Untitled recipe" }, Modifier.padding(start = 8.dp))
                    }
                }
            }
            status?.let { Text(it, color = Palette.Tomato, modifier = Modifier.padding(top = 6.dp).testTag("send-status")) }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Cancel", onDismiss, Modifier.weight(1f), primary = false)
                BigButton(if (chosen.isEmpty()) "Choose recipes to send" else "Send ${chosen.size} recipe${if (chosen.size == 1) "" else "s"}", {
                    busy = true; status = null
                    scope.launch {
                        try {
                            val built = ShareImporter.build(c.repo, c.photos, sorted.filter { it.id in chosen }.map { it.id }, BuildConfig.VERSION_NAME)
                            val uri = withContext(Dispatchers.IO) {
                                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                dir.listFiles()?.filter { it.name.endsWith(".${RecipeShare.EXT}") }?.forEach { it.delete() }
                                val f = File(dir, built.name).apply { writeBytes(built.bytes) }
                                FileProvider.getUriForFile(context, context.packageName + ".files", f)
                            }
                            val send = Intent(Intent.ACTION_SEND).setType(RecipeShare.MIME).putExtra(Intent.EXTRA_STREAM, uri)
                                .putExtra(Intent.EXTRA_SUBJECT, if (built.count == 1) "A recipe from Touch Recipe" else "${built.count} recipes from Touch Recipe")
                                .putExtra(Intent.EXTRA_TEXT, "Open this file with Touch Recipe to add the recipe${if (built.count == 1) "" else "s"}.")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(Intent.createChooser(send, "Send recipes").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            onDismiss()
                        } catch (e: Exception) { status = msgOf(e) }
                        busy = false
                    }
                }, Modifier.weight(2f).testTag("send-go"), enabled = chosen.isNotEmpty() && !busy)
            }
        }
    }
}

/** Opens a received file: preview, ask about every duplicate, then add. Nothing is saved until the person taps Add. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReceiveShareHost(c: AppContainer) {
    val uri by c.pendingRecipeFile.collectAsState()
    val snack = LocalSnack.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<RecipeShare.Parsed?>(null) }
    var existing by remember { mutableStateOf<List<Recipe>>(emptyList()) }
    val choice = remember { mutableStateMapOf<String, Choice>() }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        val u = uri ?: return@LaunchedEffect
        // the marker is cleared only when reading has finished: clearing it first would restart (and cancel) this very effect
        try {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(u)?.use { it.readBytes() } }
            parsed = withContext(Dispatchers.IO) { RecipeShare.parse(bytes) }
            existing = c.repo.allRecipes(); choice.clear()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { snack.showSnackbar(msgOf(e)) }
        finally { if (c.pendingRecipeFile.value == u) c.pendingRecipeFile.value = null }
    }
    val p = parsed ?: return
    val rows = remember(p, existing) { RecipeShare.classify(p.recipes, existing) }
    val dups = rows.filter { it.dup != null }
    val close = { parsed = null }
    ModalBottomSheet(close) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Add ${rows.size} shared recipe${if (rows.size == 1) "" else "s"}?", style = MaterialTheme.typography.headlineSmall)
            Text("${rows.size - dups.size} new${if (dups.isNotEmpty()) ", ${dups.size} already here" else ""}. Nothing is changed until you tap Add.", Modifier.padding(vertical = 6.dp).testTag("receive-summary"))
            val opts = listOf(Choice.SKIP to "Skip", Choice.COPY to "Keep both", Choice.REPLACE to "Replace mine")
            if (dups.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("For all the duplicates:", Modifier.align(Alignment.CenterVertically))
                opts.forEach { (k, l) -> TextButton({ dups.forEach { choice[it.recipe.id] = k } }) { Text(l) } }
            }
            Column(Modifier.weight(1f, fill = false).heightIn(max = 400.dp).verticalScroll(rememberScrollState()).testTag("receive-list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((r, dup) in rows) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.CreamDeep.copy(alpha = 0.6f)).padding(12.dp).testTag(if (dup != null) "receive-dup" else "receive-new")) {
                        Text(r.title.ifBlank { "Untitled recipe" }, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(if (dup != null) "You already have this recipe" else "New to you", fontSize = 14.sp, color = Palette.Forest)
                        if (dup != null) FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            opts.forEach { (k, l) -> Chip(l, (choice[r.id] ?: Choice.SKIP) == k, { choice[r.id] = k }) }
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Not now", close, Modifier.weight(1f), primary = false)
                BigButton("Add", {
                    adding = true
                    scope.launch {
                        try {
                            val r = ShareImporter.apply(c.repo, c.photos, p, choice.toMap())
                            parsed = null
                            val bits = listOfNotNull((r.added - r.copied).takeIf { it > 0 }?.let { "$it added" }, r.copied.takeIf { it > 0 }?.let { "$it kept as copies" }, r.replaced.takeIf { it > 0 }?.let { "$it replaced" }, r.skipped.takeIf { it > 0 }?.let { "$it skipped" })
                            if (r.added > 0 || r.replaced > 0) snack.undoable(bits.joinToString(", ")) { r.undo() } else snack.showSnackbar(bits.joinToString(", ").ifEmpty { "Nothing was added" })
                        } catch (e: Exception) { adding = false; snack.showSnackbar(msgOf(e)) }
                        adding = false
                    }
                }, Modifier.weight(2f).testTag("receive-add"), enabled = !adding)
            }
        }
    }
}
