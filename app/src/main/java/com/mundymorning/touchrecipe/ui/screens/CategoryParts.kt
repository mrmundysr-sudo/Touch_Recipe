package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.categories.*
import com.mundymorning.touchrecipe.core.model.Category
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import kotlinx.coroutines.launch

/**
 * Every category there is, and a line to write a new one. On the review page ([selected] given) a tap puts the recipe in a category
 * or takes it out; on Category Management it decides which categories are offered at all.
 */
@Composable
fun CategoryCatalogContent(c: AppContainer, selected: Set<String>?, onSelect: ((String, Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val p = paperNow; val scope = rememberCoroutineScope()
    val cats by remember { c.repo.categories() }.collectAsState(initial = emptyList())
    val customs = cats.filter { !it.builtIn }
    var name by remember { mutableStateOf("") }; var error by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Category?>(null) }; var deleting by remember { mutableStateOf<Category?>(null) }; var deleteCount by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }

    fun commit() {
        scope.launch {
            val (res, id) = c.repo.addCustomCategoryReturningId(name)
            when (res) {
                is CategoryResult.Ok -> { onSelect?.invoke(id!!, true); name = ""; error = null; runCatching { focus.requestFocus() } }   // an empty line, ready for the next one
                is CategoryResult.Rejected -> error = res.reason
            }
        }
    }
    fun tap(cat: Category) {
        if (selected == null) { scope.launch { c.repo.setCategoryEnabled(cat.id, !cat.enabled) }; return }
        val now = cat.id !in selected
        if (now && !cat.enabled) scope.launch { c.repo.setCategoryEnabled(cat.id, true) }
        onSelect?.invoke(cat.id, now)
    }
    fun on(cat: Category) = if (selected != null) cat.id in selected else cat.enabled

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PaperGroup("Your own", gap = 10.dp) {
            OutlinedTextField(
                name, { name = it; error = null }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "New category" }.testTag("custom-category-field"), singleLine = true, isError = error != null,
                placeholder = { Text("Sunday at Grandma’s", color = p.soft.copy(alpha = 0.8f), fontSize = 17.sp) }, supportingText = { Text(error ?: "Write a name and press Enter.", fontSize = 14.sp) },
                trailingIcon = { IconButtonBox("Add this category", Glyph.Plus, if (name.isBlank()) p.soft else p.accent) { commit() } }, shape = RoundedCornerShape(12.dp), textStyle = TextStyle(fontFamily = BodyFont, fontSize = 17.sp, color = p.ink),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.lifted, unfocusedContainerColor = p.lifted, errorContainerColor = p.lifted, focusedBorderColor = p.accent, unfocusedBorderColor = p.rule.copy(alpha = 0.55f), cursorColor = p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Words), keyboardActions = KeyboardActions(onDone = { commit() }),
            )
            customs.forEach { cat ->
                Row(Modifier.fillMaxWidth().testTag("custom:${cat.name}"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Chip(cat.name, on(cat), { tap(cat) }, icon = if (on(cat)) Glyph.Check else null) }
                    IconButtonBox("Rename ${cat.name}", Glyph.Pencil, p.heading, iconSize = 21.dp) { renaming = cat }
                    IconButtonBox("Delete ${cat.name}", Glyph.Trash, p.soft, iconSize = 21.dp) { scope.launch { deleteCount = c.repo.recipesUsingCategory(cat.id); deleting = cat } }
                }
            }
            Text("Custom categories (${customs.size} of $MAX_CUSTOM_CATEGORIES)", color = p.soft, fontSize = 14.sp)
        }
        CategoryCatalog.groups.forEach { (group, names) ->
            PaperGroup(group) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    names.forEach { n -> cats.firstOrNull { it.id == CategoryCatalog.idFor(n) }?.let { cat -> Chip(cat.name, on(cat), { tap(cat) }, Modifier.testTag("category:${cat.id}"), if (on(cat)) Glyph.Check else null, small = true) } }
                }
            }
        }
        if (selected == null) Text("A category you turn off is only hidden. Your recipes stay in it, and it comes back as it was.", Modifier.padding(horizontal = 4.dp), color = p.soft, fontSize = 15.sp, lineHeight = 20.sp)
    }
    renaming?.let { cat ->
        var v by remember(cat.id) { mutableStateOf(cat.name) }; var err by remember(cat.id) { mutableStateOf<String?>(null) }
        fun save() { scope.launch { when (val r = c.repo.renameCategory(cat.id, v)) { is CategoryResult.Ok -> renaming = null; is CategoryResult.Rejected -> err = r.reason } } }
        PaperSheet("Rename category", { renaming = null }) { PaperField(v, { v = it; err = null }, "Name", error = err, fieldTag = "category-rename", onDone = ::save); PaintedButton("Save", ::save, Modifier.fillMaxWidth(), icon = Glyph.Check) }
    }
    deleting?.let { cat ->
        ConfirmDialog("Delete “${cat.name}”?", if (deleteCount == 0) "No recipes use it." else "It will be removed from ${count(deleteCount, "recipe")}. The recipes themselves are kept.", "Delete", destructive = true,
            onDismiss = { deleting = null }, onConfirm = { scope.launch { c.repo.deleteCustomCategory(cat.id); if (selected?.contains(cat.id) == true) onSelect?.invoke(cat.id, false); deleting = null } })
    }
}

/** The same choice while a recipe is being written. */
@Composable
fun AddCategorySheet(c: AppContainer, selected: Set<String>, onSelect: (String, Boolean) -> Unit, onDismiss: () -> Unit) = PaperSheet("Which categories?", onDismiss, scroll = false) {
    Box(Modifier.fillMaxHeight(0.86f)) {
        Column(Modifier.fillMaxSize()) {
            CategoryCatalogContent(c, selected, onSelect, Modifier.weight(1f).verticalScroll(rememberScrollState()))
            PaintedButton("Done", onDismiss, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("categories-done"), icon = Glyph.Check)
        }
    }
}
