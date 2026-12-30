package com.mundymorning.touchrecipe.ui.screens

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
    val recipes by remember { c.repo.recipes() }.collectAsState(initial = emptyList()); val books by remember { c.repo.cookbooks() }.collectAsState(initial = emptyList()); val week by c.selectedWeek.collectAsState()
    var find by remember { mutableStateOf("") }
    val openShared = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) c.pendingRecipeFile.value = u }
    UtilityPage("Print & Share", { nav.goBackOr(Routes.DRAWER) }, corner = "rosemary", cornerWidth = 60.dp) {
        PaperGroup("A family cookbook") {
            Words("Your recipes as a real book: a cover, a dedication, chapters, and the stories and photographs that go with them.")
            PaintedButton(when (books.size) { 0 -> "Make a cookbook"; 1 -> "Open your cookbook"; else -> "Your ${books.size} cookbooks" }, { nav.navigate(books.singleOrNull()?.let { Routes.cookbook(it.id) } ?: Routes.COOKBOOKS) }, Modifier.fillMaxWidth().testTag("cookbooks"), icon = Glyph.Book)
            if (books.size == 1) InkLink("All cookbooks", { nav.navigate(Routes.COOKBOOKS) }, Modifier.testTag("cookbooks-all"))
        }
        PaperGroup("To the family") {
            Words("Send recipes exactly as they are, with their photos and stories, to anyone who has Touch Recipe on an iPhone or an Android phone. They choose what to keep.")
            PaintedButton("Send recipes", { nav.navigate(Routes.send()) }, Modifier.fillMaxWidth().testTag("send-recipes"), Tone.GREEN, Glyph.Gift)
            PaintedButton("Open recipes someone sent", { openShared.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().testTag("open-shared"), Tone.PAPER, Glyph.Folder)
        }
        PaperGroup("A recipe on paper", note = "On letter paper, A4 or a card for the recipe box.", gap = 4.dp) {
            if (recipes.isEmpty()) Words("Save a recipe first. Then you can print it here, or keep it as a PDF.", soft = true)
            if (recipes.size > 8) SearchField(find, { find = it }, "Which recipe?", Modifier.padding(bottom = 6.dp), "print-find")
            val list = recipes.filter { find.isBlank() || find.trim().lowercase().split(' ').all { w -> w in it.searchText } }.sortedBy { it.title.lowercase() }
            list.take(if (find.isBlank() && recipes.size > 8) 6 else 40).forEachIndexed { i, r ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Shows it on paper", role = Role.Button) { nav.navigate(Routes.pages(Paper.RECIPE, r.id)) }.padding(vertical = 7.dp).testTag("print-pick:${r.id}"), verticalAlignment = Alignment.CenterVertically) {
                    PhotoImage(c.photos, r.photo, Modifier.size(50.dp).clip(RoundedCornerShape(9.dp)), r.title, 220)
                    Text(r.title.ifBlank { "Untitled recipe" }, Modifier.weight(1f).padding(horizontal = 13.dp), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp, maxLines = 2)
                    Ink(Glyph.Print, p.soft, 22.dp)
                }
            }
            if (find.isNotBlank() && list.isEmpty()) Words("No recipe with “${find.trim()}”.", soft = true)
        }
        PaperGroup("The week’s meals", note = Planner.rangeLabel(week)) {
            PrintOrShare("meal plan", { nav.navigate(Routes.pages(Paper.WEEK)) }) { scope.launch { shareText(context, "Meal plan", Meals.planText(week, c.repo.mealsFor(week, week.plusDays(6)), c.repo.notes(week, week.plusDays(6)).first(), recipes.associateBy { it.id })) } }
        }
        PaperGroup("The grocery list") {
            PrintOrShare("grocery list", { nav.navigate(Routes.pages(Paper.GROCERIES)) }) { scope.launch { c.migrateEarlierList(); shareText(context, "Grocery list", Suggest.shareText(c.shoppingList().live())) } }
        }
    }
}

@Composable
private fun PrintOrShare(what: String, onPrint: () -> Unit, onShare: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    PaintedButton("Print", onPrint, Modifier.weight(1f).testTag("print:$what"), Tone.PAPER, Glyph.Print, description = "Print the $what", minHeight = 50.dp, fontSize = 17.sp)
    PaintedButton("Share", onShare, Modifier.weight(1f).testTag("share:$what"), Tone.PAPER, Glyph.Share, description = "Share the $what", minHeight = 50.dp, fontSize = 17.sp)
}
