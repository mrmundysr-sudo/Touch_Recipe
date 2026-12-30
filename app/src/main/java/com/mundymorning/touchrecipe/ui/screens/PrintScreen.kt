package com.mundymorning.touchrecipe.ui.screens

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.planner.Meals
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.shop.Suggest
import com.mundymorning.touchrecipe.shop.migrateEarlierList
import com.mundymorning.touchrecipe.shop.shoppingList
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun PrintShareScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val context = LocalContext.current; val scope = rememberCoroutineScope()
    val recipes by remember { c.repo.recipes() }.collectAsState(initial = emptyList()); val week by c.selectedWeek.collectAsState()
    var find by remember { mutableStateOf("") }; var open by remember { mutableStateOf<Recipe?>(null) }
    val openShared = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) c.pendingRecipeFile.value = u }
    suspend fun planText(): String = Meals.planText(week, c.repo.mealsFor(week, week.plusDays(6)), c.repo.notes(week, week.plusDays(6)).first(), recipes.associateBy { it.id })
    suspend fun groceryText(): String { c.migrateEarlierList(); return Suggest.shareText(c.shoppingList().live()) }
    UtilityPage("Print & Share", { nav.goBackOr(Routes.DRAWER) }, corner = "rosemary", cornerWidth = 60.dp) {
        PaperGroup("To the family") {
            Words("Send recipes exactly as they are, with their photos and stories, to anyone who has Touch Recipe on an iPhone or an Android phone. They choose what to keep.")
            PaintedButton("Send recipes", { nav.navigate(Routes.send()) }, Modifier.fillMaxWidth().testTag("send-recipes"), Tone.GREEN, Glyph.Gift)
            PaintedButton("Open recipes someone sent", { openShared.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().testTag("open-shared"), Tone.PAPER, Glyph.Folder)
        }
        PaperGroup("The week’s meals", note = Planner.rangeLabel(week)) {
            PrintOrShare("meal plan", { scope.launch { printText(context, "Meal plan", planText()) } }) { scope.launch { shareText(context, "Meal plan", planText()) } }
        }
        PaperGroup("The grocery list") {
            PrintOrShare("grocery list", { scope.launch { printText(context, "Grocery list", groceryText()) } }) { scope.launch { shareText(context, "Grocery list", groceryText()) } }
        }
        PaperGroup("A recipe on paper", gap = 4.dp) {
            if (recipes.isEmpty()) Words("Save a recipe first. Then you can print it here, or send it as text.", soft = true)
            if (recipes.size > 8) SearchField(find, { find = it }, "Which recipe?", Modifier.padding(bottom = 6.dp), "print-find")
            val list = recipes.filter { find.isBlank() || find.trim().lowercase().split(' ').all { w -> w in it.searchText } }.sortedBy { it.title.lowercase() }
            list.take(if (find.isBlank() && recipes.size > 8) 6 else 40).forEachIndexed { i, r ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Prints or shares this recipe", role = Role.Button) { open = r }.padding(vertical = 7.dp).testTag("print-pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                    PhotoImage(c.photos, r.photo, Modifier.size(50.dp).clip(RoundedCornerShape(9.dp)), r.title, 220)
                    Text(r.title.ifBlank { "Untitled recipe" }, Modifier.weight(1f).padding(horizontal = 13.dp), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp, maxLines = 2)
                    Ink(Glyph.Print, p.soft, 22.dp)
                }
            }
            if (find.isNotBlank() && list.isEmpty()) Words("No recipe with “${find.trim()}”.", soft = true)
        }
    }
    open?.let { r ->
        PaperSheet(r.title.ifBlank { "Untitled recipe" }, { open = null }) {
            SheetAction(Glyph.Print, "Print", { open = null; printText(context, r.title, RecipeText.format(r, null)) }, Modifier.testTag("print-recipe"), "On paper, or as a PDF file.")
            SheetAction(Glyph.Share, "Share as text", { open = null; shareText(context, r.title, RecipeText.format(r, null)) }, Modifier.testTag("print-share-text"), "For a message or e-mail to someone without Touch Recipe.")
            SheetAction(Glyph.Gift, "Send to another Touch Recipe", { open = null; nav.navigate(Routes.send(r.id)) }, note = "With its photos and its story.")
        }
    }
}

@Composable
private fun PrintOrShare(what: String, onPrint: () -> Unit, onShare: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    PaintedButton("Print", onPrint, Modifier.weight(1f).testTag("print:$what"), Tone.PAPER, Glyph.Print, description = "Print the $what", minHeight = 50.dp, fontSize = 17.sp)
    PaintedButton("Share", onShare, Modifier.weight(1f).testTag("share:$what"), Tone.PAPER, Glyph.Share, description = "Share the $what", minHeight = 50.dp, fontSize = 17.sp)
}

/** Prints plain text through Android's print service, which can also save a PDF. */
fun printText(context: Context, title: String, text: String) {
    val html = "<html><head><meta charset='utf-8'><style>body{font-family:serif;font-size:14pt;line-height:1.4;margin:24px}h1{font-size:22pt}pre{font-family:serif;white-space:pre-wrap}</style></head><body><h1>" +
        android.text.Html.escapeHtml(title) + "</h1><pre>" + android.text.Html.escapeHtml(text) + "</pre></body></html>"
    val web = WebView(context)
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) { (context.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(title, view.createPrintDocumentAdapter(title), PrintAttributes.Builder().build()) }
    }
    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
}
