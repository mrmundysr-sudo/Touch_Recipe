package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Kept
import com.mundymorning.touchrecipe.core.model.KeptVersion
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.model.RecipeCompare
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "Today, 3:41 PM" or "December 24, 2026, 3:41 PM". */
fun momentText(at: Long): String {
    val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return dayText(t.toLocalDate().toString()) + ", " + t.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))
}

/** A page with a back button, its name in the magazine's lettering, and a list. */
@Composable
fun PlainPage(title: String, onBack: () -> Unit, corner: String? = "sage_sprig", cornerWidth: androidx.compose.ui.unit.Dp = 96.dp, bottomBar: (@Composable () -> Unit)? = null, backTag: String = "page-back", content: @Composable BoxScope.() -> Unit) =
    PageFrame(title, corner = corner, cornerWidth = cornerWidth, topBar = {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 18.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SealButton(Glyph.Back, "Back", onBack, Modifier.testTag(backTag)); Spacer(Modifier.width(13.dp))
            Text(title, Modifier.weight(1f).padding(end = if (corner != null) (cornerWidth - 34.dp).coerceIn(0.dp, 62.dp) else 0.dp).wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 29.sp, color = paperNow.heading)
        }
    }, bottomBar = bottomBar, content = content)

/** When there is nothing to show: the kitchen cat, one sentence, and at most one thing to do. */
@Composable
fun EmptyPage(title: String, text: String, modifier: Modifier = Modifier, art: String = "kitchen_cat", action: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onAction: () -> Unit = {}) {
    val p = paperNow
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ArtPiece(art, Modifier.width(210.dp))
        Text(title, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, color = p.heading, textAlign = TextAlign.Center)
        Text(text, color = p.soft, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
        if (action != null) PaintedButton(action, onAction, Modifier.padding(top = 6.dp), icon = icon)
    }
}

/** Every earlier version of one recipe. Going back to one keeps today's as another, so nothing here can lose anything. */
@Composable
fun VersionsScreen(c: AppContainer, nav: NavController, id: String) {
    val p = paperNow; val scope = rememberCoroutineScope(); val snack = LocalSnack.current
    val versions by remember(id) { c.repo.versions(id) }.collectAsState(initial = null)
    val now by remember(id) { c.repo.recipe(id) }.collectAsState(initial = null)
    var open by remember { mutableStateOf<KeptVersion?>(null) }
    PlainPage("Earlier versions", { nav.goBackOr(Routes.detail(id)) }) {
        val list = versions ?: return@PlainPage; val current = now ?: return@PlainPage
        if (list.isEmpty()) EmptyPage("Nothing has changed yet", "When this recipe is changed, the way it was is kept here.", Modifier.align(Alignment.Center))
        else LazyColumn(Modifier.fillMaxSize().testTag("versions"), contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("“${current.title}” as it was before each change, newest first. The last ${com.mundymorning.touchrecipe.data.Repository.KEEP_VERSIONS} are kept.", color = p.soft, fontSize = 16.sp, lineHeight = 22.sp) }
            itemsIndexed(list, key = { _, v -> v.id }) { i, v ->
                val next = if (i == 0) current else list[i - 1].recipe
                Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = v.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Shows this version", role = Role.Button) { open = v }.padding(16.dp).testTag("version:$i")) {
                    Text((if (v.kind == Kept.REPLACED) "Replaced " else "Changed ") + momentText(v.at).replaceFirstChar { it.lowercase() }.replaceFirst("today", "today").replaceFirst("yesterday", "yesterday"), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.heading)
                    RecipeCompare.differences(v.recipe, next).ifEmpty { listOf("Small changes") }.take(5).forEach { Text("· $it", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp) }
                    Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text("See how it was", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp); Ink(Glyph.Chevron, p.accent, 17.dp) }
                }
            }
        }
    }
    open?.let { v ->
        PaperSheet(v.recipe.title.ifBlank { "Untitled recipe" }, { open = null }, "As it was before the change ${momentText(v.at).replaceFirstChar { it.lowercase() }}") {
            PaintedButton("Go back to this version", {
                open = null
                scope.launch { val before = now; c.repo.returnTo(v.id); snack.undoable("This version is the recipe again") { before?.let { c.repo.saveRecipe(it) } } }
            }, Modifier.fillMaxWidth().testTag("version-restore"), icon = Glyph.History)
            Text("Today’s version is kept here too.", color = p.soft, fontSize = 15.sp)
            RecipeGlance(v.recipe, c)
        }
    }
}

/** A recipe to look at, not to change: used for earlier versions, deleted recipes and recipes someone has sent. */
@Composable
fun RecipeGlance(r: Recipe, c: AppContainer? = null) {
    val p = paperNow; var n = 0
    if (r.photo != null && c != null && c.photos.exists(r.photo)) PhotoImage(c.photos, r.photo, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), r.title, 1000, "Photo of ${r.title}")
    r.family?.byLine()?.takeIf { it.isNotEmpty() }?.let { Handwritten(it, size = 23.sp) }
    if (r.description.isNotBlank()) Text(r.description, fontFamily = StoryFont, fontSize = 16.sp, lineHeight = 23.sp, color = p.ink)
    metaLine(r).takeIf { it.isNotEmpty() }?.let { Text(it, color = p.soft, fontSize = 15.sp) }
    if (r.ingredients.isNotEmpty()) SectionHeading("Ingredients", size = 20.sp)
    r.ingredients.forEach { if (it.header) Text(it.text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 17.sp) else Text(boldAmount(it.text), Modifier.fillMaxWidth().ruled(p.line).padding(vertical = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp) }
    if (r.directions.isNotEmpty()) SectionHeading("Directions", size = 20.sp)
    r.directions.forEach { d -> if (d.header) Text(d.text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 17.sp) else Row(Modifier.padding(vertical = 4.dp)) { NumberSeal(++n, size = 27.dp); Spacer(Modifier.width(10.dp)); Text(d.text, color = p.ink, fontSize = 16.sp, lineHeight = 23.sp) } }
    if (r.notes.isNotBlank()) { SectionHeading("Notes", size = 20.sp); Text(r.notes, fontFamily = StoryFont, fontSize = 16.sp, lineHeight = 23.sp, color = p.ink) }
    r.family?.story?.takeIf { it.isNotBlank() }?.let { SectionHeading("The story behind it", size = 20.sp); Text(it, fontFamily = StoryFont, fontSize = 16.sp, lineHeight = 24.sp, color = p.ink) }
}

/** Deleted recipes wait here until someone removes them on purpose. They never disappear by themselves. */
@Composable
fun DeletedScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val scope = rememberCoroutineScope(); val snack = LocalSnack.current
    val list by remember { c.repo.deletedRecipes() }.collectAsState(initial = null)
    var open by remember { mutableStateOf<KeptVersion?>(null) }
    var forget by remember { mutableStateOf<List<KeptVersion>?>(null) }
    fun back(k: KeptVersion) = scope.launch {
        val r = c.repo.bringBack(k.id)
        if (r != null) { val a = snack.also { it.currentSnackbarData?.dismiss() }.showSnackbar("“${r.title}” is back in your collection.", "Open", true); if (a == androidx.compose.material3.SnackbarResult.ActionPerformed) nav.navigate(Routes.detail(r.id)) }
    }
    PlainPage("Recently deleted", { nav.goBackOr(Routes.DRAWER) }) {
        val l = list ?: return@PlainPage
        if (l.isEmpty()) EmptyPage("Nothing here", "A recipe you delete waits here, with its story and photos, until you remove it for good.", Modifier.align(Alignment.Center))
        else LazyColumn(Modifier.fillMaxSize().testTag("deleted-list"), contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("These stay until you remove them. Nothing is deleted by itself.", color = p.soft, fontSize = 16.sp, lineHeight = 22.sp) }
            items(l, key = { it.id }) { k ->
                Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = k.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).padding(14.dp).testTag("deleted:${k.recipeId}")) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Shows this recipe", role = Role.Button) { open = k }, verticalAlignment = Alignment.CenterVertically) {
                        PhotoImage(c.photos, k.photo, Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)), k.title, 300)
                        Spacer(Modifier.width(13.dp))
                        Column(Modifier.weight(1f)) {
                            Text(k.title.ifBlank { "Untitled recipe" }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp, color = p.heading)
                            Text("Deleted ${momentText(k.at).replaceFirstChar { it.lowercase() }}", color = p.soft, fontSize = 14.sp)
                        }
                    }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PaintedButton("Bring back", { back(k) }, Modifier.weight(1f).testTag("bring-back"), Tone.GREEN, Glyph.Undo, fontSize = 16.sp, minHeight = 48.dp)
                        PaintedButton("Remove for good", { forget = listOf(k) }, Modifier.weight(1f).testTag("remove-for-good"), Tone.PAPER, fontSize = 16.sp, minHeight = 48.dp)
                    }
                }
            }
            if (l.size > 1) item { InkLink("Remove all ${l.size} for good", { forget = l }, icon = Glyph.Trash, color = p.error) }
        }
    }
    open?.let { k -> PaperSheet(k.title.ifBlank { "Untitled recipe" }, { open = null }) { PaintedButton("Bring back", { open = null; back(k) }, Modifier.fillMaxWidth(), Tone.GREEN, Glyph.Undo); RecipeGlance(k.recipe, c) } }
    forget?.let { l ->
        ConfirmDialog(if (l.size == 1) "Remove “${l[0].title}” for good?" else "Remove ${l.size} recipes for good?", "The recipe, its story, its photos and the original card are deleted from this phone. This can’t be undone.".let { if (l.size == 1) it else it.replace("The recipe, its story, its photos and the original card are", "The recipes, their stories, their photos and the original cards are") },
            "Remove for good", destructive = true, onDismiss = { forget = null }, onConfirm = { forget = null; scope.launch { withContext(Dispatchers.IO) { c.housekeeping.removeForGood(l.map { it.id }) }; snack.say(if (l.size == 1) "Removed for good." else "${l.size} recipes removed for good.") } })
    }
}
