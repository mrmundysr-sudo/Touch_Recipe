package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.planner.Planner
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.data.*
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Composable
fun SettingsScreen(c: AppContainer, nav: NavController) {
    val scope = rememberLastingScope(); val snack = LocalSnack.current; val context = LocalContext.current
    val size by c.prefs.textSize.collectAsState(); val theme by c.prefs.theme.collectAsState(); val motion by c.prefs.motion.collectAsState(); val names by c.prefs.kitchenNames.collectAsState()
    val glow by c.prefs.glowGuide.collectAsState(); val fridge by c.prefs.fridgePhoto.collectAsState(); val awake by c.prefs.keepAwake.collectAsState(); val volume by c.prefs.volumeSteps.collectAsState()
    val buzz by c.prefs.timerVibrate.collectAsState(); val measures by c.prefs.measures.collectAsState(); val sunday by c.prefs.sundayStart.collectAsState(); val pick by c.prefs.markupReview.collectAsState()
    var onTime by remember { mutableStateOf(TimerAlarm.canRingOnTime(context)) }
    LifecycleResumeEffect(Unit) { onTime = TimerAlarm.canRingOnTime(context); onPauseOrDispose { } }
    var wipe by remember { mutableStateOf(false) }
    UtilityPage("Settings", { nav.goBackOr(Routes.DRAWER) }) {
        PaperGroup("Easy on the eyes") {
            Text("Text size", Modifier.semantics { heading() }, color = paperNow.heading, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(9.dp)) { TextSize.entries.forEach { t -> SizeChoice(t, size, Modifier.weight(1f).testTag("text-size:${t.name}")) { c.prefs.setTextSize(t) } } }
            Text("This comes on top of the text size you chose for the whole phone.", color = paperNow.soft, fontSize = 14.sp, lineHeight = 19.sp)
            SheetAction(Glyph.Eye, "Colors", { nav.navigate(Routes.THEMES) }, Modifier.testTag("open-themes"), themeName(theme))
            SwitchRow(Glyph.Leaf, "Less motion", motion == MotionPref.REDUCED, { c.prefs.setMotion(if (it) MotionPref.REDUCED else MotionPref.SYSTEM) }, note = "Pages change quietly and nothing sways. Android’s own setting for this always counts too.")
        }
        PaperGroup("Around the kitchen") {
            SwitchRow(Glyph.Note, "Name tags on everything", names, { c.prefs.setKitchenNames(it) }, Modifier.testTag("kitchen-names"), "Shows what each thing in the kitchen opens.")
            SwitchRow(Glyph.Picture, "A family photo on the fridge", fridge, { c.prefs.setFridgePhoto(it) }, Modifier.testTag("fridge-photo"), "Another one every day, from the photos you keep with your recipes.")
            SwitchRow(Glyph.Star, "Light up what can be touched", glow, { c.prefs.setGlowGuide(it) }, note = "The first times you open a page.")
            InkLink("Show the first-time tips again", { c.prefs.resetGlow(); scope.launch { snack.say("The tips will show again the next time you open each page.") } }, Modifier.testTag("replay-tips"), Glyph.Repeat)
        }
        PaperGroup("While you cook") {
            SwitchRow(Glyph.Eye, "Keep the screen on", awake, { c.prefs.setKeepAwake(it) }, note = "Until it’s left alone for an hour")
            SwitchRow(Glyph.Speaker, "Volume buttons turn the steps", volume, { c.prefs.setVolumeSteps(it) }, note = "Down for the next step, up for the one before.")
            SwitchRow(Glyph.Bell, "Vibrate when a timer ends", buzz, { c.prefs.setTimerVibrate(it) })
            if (!onTime) SheetAction(Glyph.Timer, "If a timer ever rings late", { TimerAlarm.askToRingOnTime(context) }, Modifier.testTag("ring-on-time"), "Timers ring on time by themselves. Should this phone ever hold one back to save its battery, turn on “Alarms & reminders” for Touch Recipe.")
            Text("Show amounts", Modifier.padding(top = 4.dp).semantics { heading() }, color = paperNow.heading, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MeasureSystem.entries.forEach { m -> Chip(m.label, measures == m, { c.prefs.setMeasures(m) }, Modifier.testTag("measures:${m.name}")) }
            }
            Text("Only the way they are shown. Your recipes keep the words they were written in.", color = paperNow.soft, fontSize = 14.sp, lineHeight = 19.sp)
        }
        PaperGroup("Planning and bringing in") {
            SwitchRow(Glyph.Calendar, "The week starts on Sunday", sunday, { c.prefs.setSundayStart(it); c.selectedWeek.value = Planner.weekStart(c.selectedWeek.value, if (it) java.time.DayOfWeek.SUNDAY else java.time.DayOfWeek.MONDAY) }, Modifier.testTag("sunday-start"))
            SwitchRow(Glyph.Pencil, "Pick the words yourself", pick, { c.prefs.setMarkupReview(it) }, Modifier.testTag("pick-words"), "After a picture, PDF or pasted text is read, you mark what belongs to the recipe. Turned off, you go straight to the review.")
        }
        PaperGroup("Only yours") {
            Words("Your recipes, photos, plans and lists are kept on this phone. There is no account, there are no ads, and nobody counts what you do. Photos are read on the phone itself. The internet is used only when you bring in a web page or look at a store’s website.")
            Words("If backup is turned on in Android’s settings, Android keeps a private copy in your Google account.", soft = true)
            SheetAction(Glyph.Lock, "Privacy policy", { nav.navigate(Routes.PRIVACY) }, Modifier.testTag("open-privacy"), "What is kept, and when the internet is used")
            SheetAction(Glyph.Shield, "Backup & Export", { nav.navigate(Routes.BACKUP) }, Modifier.testTag("open-backup"))
        }
        PaperGroup("About") {
            SheetAction(Glyph.Info, "Touch Recipe ${BuildConfig.VERSION_NAME}", { nav.navigate(Routes.ABOUT) }, Modifier.testTag("open-about"), "Mundy Morning Studios, open-source notices")
            SheetAction(Glyph.Trash, "Delete everything", { wipe = true }, Modifier.testTag("wipe"), "Empties the app, as if it were new.", danger = true)
        }
    }
    if (wipe) WipeSheet(c, { wipe = false }) { keep ->
        wipe = false
        scope.launch {
            snack.say(try { if (c.housekeeping.eraseEverything(keep) != null) "Everything is deleted. A safety copy waits under Backup & Export." else "Everything is deleted." } catch (e: CancellationException) { throw e } catch (e: Exception) {
                android.util.Log.w("TouchRecipe", "delete everything", e); (e as? BackupException)?.message ?: "Not everything could be deleted. Please try again."
            })
        }
    }
}

/** The word "Aa" as large as it will be. */
@Composable
private fun SizeChoice(t: TextSize, now: TextSize, modifier: Modifier, onPick: () -> Unit) {
    val p = paperNow; val on = t == now
    Column(modifier.fillMaxHeight().heightIn(min = 82.dp).clip(RoundedCornerShape(14.dp)).background(if (on) p.green else p.lifted).border(1.2.dp, if (on) p.green else p.rule.copy(alpha = 0.7f), RoundedCornerShape(14.dp)).selectable(on, role = Role.RadioButton, onClick = onPick).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        Text("Aa", Modifier.clearAndSetSemantics { }, color = if (on) p.onGreen else p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = (22 * t.scale / now.scale).sp)
        Text(t.label, Modifier.wholeWords(), color = if (on) p.onGreen else p.ink, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Deleting everything keeps a way back unless the person says no to it. */
@Composable
private fun WipeSheet(c: AppContainer, onDismiss: () -> Unit, onDelete: (Boolean) -> Unit) = PaperSheet("Delete everything?", onDismiss) {
    var keep by remember { mutableStateOf(true) }; val howMany by remember { c.repo.howMany() }.collectAsState(initial = 0)
    Words("This removes ${if (howMany > 0) "your ${count(howMany, "recipe")}" else "all recipes"}, with their photos and stories, the meal plans, the shopping list with its prices and coupons, and your cooking progress.")
    SwitchRow(Glyph.Shield, "Keep a safety copy on this phone", keep, { keep = it }, Modifier.testTag("wipe-keep"), if (keep) "You can bring everything back from Backup & Export." else "Nothing you made will be left on this phone. This can’t be undone.")
    PaintedButton(if (keep) "Delete everything" else "Delete everything for good", { onDelete(keep) }, Modifier.fillMaxWidth().testTag("wipe-go"), icon = Glyph.Trash)
    InkLink("Keep my recipes", onDismiss, Modifier.align(Alignment.CenterHorizontally))
}

// ---- Themes ----

private class Look(val mode: ThemeMode, val title: String, val detail: String)
private val LOOKS = listOf(
    Look(ThemeMode.SYSTEM, "Like my phone", "Light by day, dark when Android turns dark."),
    Look(ThemeMode.LIGHT, "Kitchen Light", "Warm cream and forest green."),
    Look(ThemeMode.DARK, "Forest Night", "Easy on the eyes in a dim kitchen."),
    Look(ThemeMode.GARDEN, "Garden Sage", "Fresh herb greens."),
    Look(ThemeMode.HARVEST, "Harvest Amber", "Toasted, like a baked crust."),
    Look(ThemeMode.BERRY, "Berry Night", "Dark plum and apricot."),
)
private fun themeName(m: ThemeMode) = LOOKS.first { it.mode == m }.title

@Composable
fun ThemesScreen(c: AppContainer, nav: NavController) {
    val theme by c.prefs.theme.collectAsState()
    UtilityPage("Themes", { nav.goBackOr(Routes.DRAWER) }) {
        Words("Choose the paper your recipes are written on. In the dark ones it is evening in the kitchen, too.", Modifier.padding(end = 44.dp), soft = true)
        val wide = !largeText
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LOOKS.chunked(if (wide) 2 else 1).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(14.dp)) { pair.forEach { l -> LookCard(l, theme == l.mode, Modifier.weight(1f).fillMaxHeight().testTag("theme:${l.mode.name}")) { c.prefs.setTheme(l.mode) } } }
            }
        }
    }
}

@Composable
private fun LookCard(l: Look, on: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val p = paperNow
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(p.card).border(if (on) 3.dp else 1.dp, if (on) p.accent else p.rule.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).selectable(on, role = Role.RadioButton, onClick = onPick).padding(10.dp)) {
        Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(10.dp)).clearAndSetSemantics { }) {
            LittlePage(paperFor(l.mode, false))
            if (l.mode == ThemeMode.SYSTEM) Box(Modifier.fillMaxSize().clip(GenericShape { s, _ -> moveTo(s.width * 0.62f, 0f); lineTo(s.width, 0f); lineTo(s.width, s.height); lineTo(s.width * 0.38f, s.height); close() })) { LittlePage(paperFor(ThemeMode.DARK, true)) }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(l.title, Modifier.weight(1f).wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp)
            if (on) Ink(Glyph.Check, p.accent, 22.dp)
        }
        Text(l.detail, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
    }
}

/** A recipe page, small enough to compare. */
@Composable
private fun LittlePage(q: PaperColors) = CompositionLocalProvider(LocalPaper provides q) {
    val k = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Box(Modifier.fillMaxSize().paper(q.page)) {
        Column(Modifier.padding(start = 12.dp, top = 9.dp)) {
            Text("Apple Pie", color = q.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = (17 / k).sp)
            Handwritten("from Grandma", size = (15 / k).sp, color = q.accent)
            listOf(86, 104, 70).forEach { w -> Box(Modifier.padding(top = 5.dp).size(w.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(q.ink.copy(alpha = 0.45f))) }
            Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { Box(Modifier.size(52.dp, 15.dp).clip(RoundedCornerShape(5.dp)).background(q.button)); Box(Modifier.size(34.dp, 15.dp).clip(RoundedCornerShape(5.dp)).background(q.green)) }
        }
        ArtPiece("brand_sprig", Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 7.dp).width(50.dp))
    }
}

// ---- Categories ----

@Composable
fun CategoriesScreen(c: AppContainer, nav: NavController) = UtilityPage("Category Management", { nav.goBackOr(Routes.DRAWER) }) {
    Words("Choose the categories you want to sort your recipes into, and add your own.", Modifier.padding(end = 44.dp), soft = true)
    CategoryCatalogContent(c, null, null)
}

// ---- About ----

@Serializable private class Notice(val name: String, val use: String = "", val license: String, val file: String)
private val noticeJson = Json { ignoreUnknownKeys = true }

@Composable
fun AboutScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val context = LocalContext.current
    val list by produceState(emptyList<Notice>()) { value = withContext(Dispatchers.IO) { runCatching { noticeJson.decodeFromString<List<Notice>>(context.assets.open("licenses/index.json").use { it.readBytes().decodeToString() }) }.getOrDefault(emptyList()) } }
    UtilityPage("About", { nav.goBackOr(Routes.SETTINGS) }) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ArtPiece("brand_sprig", Modifier.width(86.dp))
            Text("Touch Recipe", Modifier.wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp)
            Handwritten("for the recipes that make a family", size = 23.sp, align = TextAlign.Center)
            Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nMundy Morning Studios", Modifier.padding(top = 6.dp), color = p.soft, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        }
        SheetAction(Glyph.Lock, "Privacy policy", { nav.navigate(Routes.PRIVACY) }, note = "What is kept, and when the internet is used")
        PaperGroup("Open-source notices", note = "Touch Recipe is built with the work of many generous people. Tap a line to read its license.", gap = 2.dp) {
            list.forEach { n ->
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Reads the license", role = Role.Button) { nav.navigate(Routes.notice(n.file)) }.padding(vertical = 7.dp).testTag("notice:${n.file}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(n.name, Modifier.wholeWords(), color = p.heading, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); listOf(n.use, n.license).filter { it.isNotBlank() }.forEach { Text(it, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp) } }
                    Ink(Glyph.Chevron, p.soft, 18.dp)
                }
            }
        }
    }
}

// ---- Privacy ----

@Serializable private class PrivacyPart(val icon: String, val title: String, val text: List<String>)
@Serializable private class PrivacyText(val title: String, val of: String, val date: String, val lead: String, val short: String, val sections: List<PrivacyPart>)
private val privacyIcons = mapOf("Home" to Glyph.Home, "Globe" to Glyph.Globe, "Camera" to Glyph.Camera, "Mic" to Glyph.Mic, "Copies" to Glyph.Copies, "Shield" to Glyph.Shield, "Lock" to Glyph.Lock, "Trash" to Glyph.Trash, "People" to Glyph.People, "Quill" to Glyph.Quill)

/** The privacy policy. Both apps and the page for the website (docs/store/privacy-policy.html) are made from one text, and it is part of the app so it can be read without the internet. */
@Composable
fun PrivacyScreen(nav: NavController) {
    val p = paperNow; val context = LocalContext.current
    val text by produceState<PrivacyText?>(null) { value = withContext(Dispatchers.IO) { noticeJson.decodeFromString<PrivacyText>(context.assets.open("privacy.json").use { it.readBytes().decodeToString() }) } }
    UtilityPage("Privacy policy", { nav.goBackOr(Routes.SETTINGS) }) {
        val t = text ?: return@UtilityPage
        Column(Modifier.padding(end = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Handwritten(t.lead, size = 27.sp); Words(t.short) }
        Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = 41).padding(horizontal = 16.dp, vertical = 8.dp)) {
            t.sections.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(color = p.line)
                Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Ink(privacyIcons[s.icon] ?: Glyph.Info, p.accent, 24.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(s.title, Modifier.wholeWords().semantics { heading() }, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
                        s.text.forEach { Words(it) }
                    }
                }
            }
        }
        Words("${t.of}. ${t.date}.", soft = true)
    }
}

/** One license, as its authors wrote it. The longest has 35,000 lines, so only what is on the screen is laid out. */
@Composable
fun NoticeScreen(nav: NavController, file: String) {
    val p = paperNow; val context = LocalContext.current
    val parts by produceState<List<String>?>(null) {
        value = withContext(Dispatchers.IO) {
            if (!SafeFiles.isPlainName(file)) emptyList() else runCatching { context.assets.open("licenses/$file").bufferedReader().useLines { l -> flowing(l).chunked(12).map { it.joinToString("\n\n") } } }.getOrDefault(emptyList())
        }
    }
    PlainPage("License", { nav.goBackOr(Routes.ABOUT) }, corner = null) {
        LazyColumn(Modifier.fillMaxSize().testTag("notice-text"), contentPadding = PaddingValues(bottom = 28.dp)) {
            items(parts.orEmpty()) { t -> SelectionContainer { Text(t, Modifier.padding(bottom = 12.dp), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp) } }
        }
    }
}

/** License texts are broken into lines for a typewriter. For a phone, the lines of a paragraph are joined again; not a word is changed. */
internal fun flowing(lines: Sequence<String>): List<String> {
    val out = ArrayList<String>(); val cur = StringBuilder()
    fun end() { if (cur.isNotBlank()) out += cur.toString(); cur.clear() }
    for (raw in lines) {
        val l = raw.trim()
        when {
            l.isEmpty() -> end()
            l.length > 6 && l.all { it == l[0] } -> { end(); if (out.lastOrNull() != "———") out += "———" }
            else -> { if (cur.isNotEmpty()) cur.append(if (cur.substring(cur.lastIndexOf('\n') + 1).length > 45 && !Regex("""^([-*•]|\(?[0-9a-z]{1,3}[.)])\s.*""").matches(l)) ' ' else '\n'); cur.append(l) }
        }
    }
    end(); return out
}

// ---- Help ----

private class Topic(val icon: ImageVector, val title: String, val text: String)
private val TOPICS = listOf(
    Topic(Glyph.Note, "Bring a recipe in", "Is it on a website? Copy its web address, tap the card on the fridge and paste it. That is the easiest way, and the photo comes along. Or tap Share in your browser and choose “Import to Touch Recipe”.\n\nFor a cookbook or an old recipe card take a photo, for a PDF choose the file, or start with a blank card and write. You always see the recipe before it is saved."),
    Topic(Glyph.Camera, "Keep an old handwritten card", "Take a photo of it on the import page. If the writing can be read, the recipe is filled in for you. If not, you type while the card stays in view. Either way the picture of the card stays with the recipe."),
    Topic(Glyph.Pencil, "Put right what was read wrong", "On the review page every line can be changed. A mark shows where the reading was unsure. Enter starts a new line, Backspace joins two. “Undo” brings a removed line back."),
    Topic(Glyph.Heart, "Family stories, photos and memories", "Open a recipe and tap the line with the quill. Write who it comes from and what you remember. After cooking, add a memory: the date, a few words, a photo. One of the photos can hang on the fridge."),
    Topic(Glyph.Pot, "Cook step by step", "Open a recipe and tap Cook, or tap the stove. Tap Next with a knuckle, turn the steps with the volume buttons, or say “Recipe, next step”. Several timers can run at once. If you leave, the steaming pot on the stove brings you back to your step."),
    Topic(Glyph.Calendar, "Plan the week", "Tap the calendar with the cat. Every day has breakfast, lunch and dinner, with as many dishes as you like. Days that are over lie folded; tap one to open it. The button at the bottom puts what you need on the grocery list."),
    Topic(Glyph.Bag, "Shop", "Tap the bag on the counter. Type, speak or scan what you need, or add it from a recipe. Tap the circle when it is in your cart. Set a budget, photograph a receipt to remember prices, and keep coupons in the wallet."),
    Topic(Glyph.Gift, "Send recipes to the family", "Open a recipe and choose Send, or choose several in the drawer under Print & Share. The other phone needs Touch Recipe too, iPhone or Android. The story and the original card go along if you want them to."),
    Topic(Glyph.Shield, "Never lose a recipe", "In the drawer under Backup, save everything to Google Drive, or choose a folder for daily backups. Deleted recipes wait under Recently deleted, and every recipe keeps its earlier versions."),
    Topic(Glyph.Globe, "When a website can’t be read", "Some sites don’t let apps read them, or ask you to sign in. Open the page in your browser, copy the recipe, and paste it on the import page."),
    Topic(Glyph.Info, "Where can I tap?", "Tap anywhere on the kitchen wall: name tags appear on everything you can open. In Settings you can keep them on."),
    Topic(Glyph.Repeat, "Moving from Touch Grocery", "In Touch Grocery choose the menu, then Back up to a file. Here, open the grocery list, choose the menu, then Restore from a backup."),
)

@Composable
fun HelpScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val snack = LocalSnack.current; val scope = rememberLastingScope(); val still = LocalReducedMotion.current
    var open by rememberSaveable { mutableStateOf(listOf(0)) }; MovesWith(open)   // a question opens and closes its own answer only: if the one above closed with it, the line just tapped would slide away from under the finger
    UtilityPage("Help", { nav.goBackOr(Routes.DRAWER) }) {
        PaperGroup(null, gap = 0.dp) {
            TOPICS.forEachIndexed { i, t ->
                val on = i in open
                Column(Modifier.fillMaxWidth().testTag("help:$i")) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (on) "Closes the answer" else "Opens the answer", role = Role.Button) { open = if (on) open - i else open + i }.semantics { stateDescription = if (on) "Open" else "Closed" }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.65f)), contentAlignment = Alignment.Center) { Ink(t.icon, p.heading, 22.dp) }
                        Text(t.title, Modifier.weight(1f).padding(horizontal = 14.dp).wholeWords(), color = p.heading, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                        Ink(Glyph.ChevronDown, p.soft, 20.dp, Modifier.rotate(if (on) 180f else 0f))
                    }
                    if (still) { if (on) Answer(t.text) } else AnimatedVisibility(on) { Answer(t.text) }
                    if (i < TOPICS.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
                }
            }
        }
        InkLink("Show the first-time tips again", { c.prefs.resetGlow(); scope.launch { snack.say("The tips will show again the next time you open each page.") } }, icon = Glyph.Repeat)
    }
}

@Composable private fun Answer(text: String) = Words(text, Modifier.padding(start = 54.dp, bottom = 14.dp, end = 4.dp))
