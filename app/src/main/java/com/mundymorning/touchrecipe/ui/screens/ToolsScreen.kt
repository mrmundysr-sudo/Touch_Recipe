package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.timer.CookTimer
import com.mundymorning.touchrecipe.core.timer.NamedTimer
import com.mundymorning.touchrecipe.core.timer.NamedTimers
import com.mundymorning.touchrecipe.core.units.Convert
import com.mundymorning.touchrecipe.core.units.Kind
import com.mundymorning.touchrecipe.core.units.Measures
import com.mundymorning.touchrecipe.data.KitchenBell
import com.mundymorning.touchrecipe.data.TimerAlarm
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont

@Composable
fun ToolsScreen(c: AppContainer, nav: NavController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    UtilityPage("Timer & Tools", { nav.goBackOr(Routes.DRAWER) }, corner = "thyme", cornerWidth = 54.dp) {
        FlowRow(Modifier.padding(end = 40.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Timer", "Convert", "Measures").forEachIndexed { i, t -> Chip(t, tab == i, { tab = i }, small = true) } }
        when (tab) { 0 -> KitchenTimers(c); 1 -> Converter(); else -> GoodToKnow() }
    }
}

// ---- Timers ----

@Composable
private fun KitchenTimers(c: AppContainer) {
    val p = paperNow; val timers by c.prefs.timers.collectAsState(); val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(c.clock()) }
    var name by rememberSaveable { mutableStateOf("") }; var mins by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<NamedTimer?>(null) }; MovesWith(timers.size)
    val anyRunning = timers.any { it.endAtMs != null }
    // keep the clock ticking while anything runs; a timer whose end passed while the app was closed settles here
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(anyRunning) {
        if (anyRunning) TimerAlarm.whileSeen(life, "kt-") {
            now = c.clock(); val (settled, finished) = NamedTimers.settle(c.prefs.timers.value, now)
            if (finished.isNotEmpty()) { c.prefs.saveTimers(settled); if (finished.map { TimerAlarm.rangHere(ctx, "kt-" + it.id) }.any { it }) KitchenBell.ring(ctx) }
        }
        now = c.clock()
    }
    fun start(minutes: Int) {
        val list = NamedTimers.add(timers, name, minutes, c.clock()); if (list.size == timers.size) return
        c.prefs.saveTimers(list); list.last().let { t -> t.endAtMs?.let { TimerAlarm.schedule(ctx, "kt-" + t.id, t.name, it, "tools") } }
        name = ""; mins = ""; now = c.clock()
    }
    fun change(t: NamedTimer, to: CookTimer) {
        c.prefs.saveTimers(timers.map { if (it.id == t.id) it.with(to) else it }); now = c.clock()
        val end = to.endAtMs; if (end != null) TimerAlarm.schedule(ctx, "kt-" + t.id, t.name, end, "tools") else TimerAlarm.cancel(ctx, "kt-" + t.id)
    }
    Column(Modifier.fillMaxWidth().testTag("tool-timer"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        timers.forEach { t ->
            TimerCard(t, now, { renaming = t }, { change(t, it) }, { c.clock() }) { c.prefs.saveTimers(timers.filter { it.id != t.id }); TimerAlarm.cancel(ctx, "kt-" + t.id) }
        }
        PaperGroup(if (timers.isEmpty()) "Set a timer" else "Another timer", gap = 12.dp) {
            if (timers.size >= NamedTimers.MAX) Words("That’s the most timers at once (${NamedTimers.MAX}). Remove one to add another.")
            else {
                PaperField(name, { name = it.take(40) }, "What for?", example = "Biscuits", fieldTag = "timer-name")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { listOf(1, 3, 5, 10, 15, 20, 30, 45, 60).forEach { m -> Chip("$m min", false, { start(m) }) } }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PaperField(mins, { mins = it.filter(Char::isDigit).take(3) }, "Or your own minutes", Modifier.weight(1f), example = "25", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), fieldTag = "timer-mins", onDone = { mins.toIntOrNull()?.let(::start) })
                    PaintedButton("Start", { mins.toIntOrNull()?.let(::start) }, Modifier.testTag("timer-start"), Tone.GREEN, Glyph.Play, enabled = (mins.toIntOrNull() ?: 0) > 0, minHeight = 56.dp)
                }
            }
            Text("Every timer keeps running when you leave this page or close the app, and rings when it ends.", color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
    renaming?.let { t ->
        var text by remember(t.id) { mutableStateOf(t.name) }
        fun done() { if (text.isNotBlank()) c.prefs.saveTimers(c.prefs.timers.value.map { if (it.id == t.id) it.copy(name = text.trim()) else it }); renaming = null }
        PaperSheet("What is this timer for?", { renaming = null }) { PaperField(text, { text = it.take(40) }, "Name", fieldTag = "timer-rename", onDone = ::done); PaintedButton("Save", ::done, Modifier.fillMaxWidth(), icon = Glyph.Check) }
    }
}

@Composable
private fun TimerCard(t: NamedTimer, now: Long, onName: () -> Unit, onChange: (CookTimer) -> Unit, clock: () -> Long, onRemove: () -> Unit) {
    val p = paperNow; val timer = t.timer; val left = timer.remaining(now); val done = timer.configured && !timer.running && t.remainingMs == 0L
    Column(Modifier.fillMaxWidth().tornPaper(if (done) p.butter else p.card, p.fiber, seed = t.id.hashCode() and 0xff).padding(horizontal = 14.dp, vertical = 12.dp).testTag("timer:${t.id}"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!largeText) { BrassClock(if (t.totalMs == 0L) 0f else left.toFloat() / t.totalMs, Modifier.width(118.dp)); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Changes the name", role = Role.Button, onClick = onName).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.name, Modifier.weight(1f, false).wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp, maxLines = 2)
                    Ink(Glyph.Pencil, p.soft, 16.dp, Modifier.padding(start = 6.dp))
                }
                Text(if (done) "Time’s up!" else CookTimer.format(left), Modifier.wholeWords(true).semantics { contentDescription = if (done) "${t.name}: time’s up" else "${t.name}: ${CookTimer.format(left)} left" },
                    color = if (done) p.accent else p.ink, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, style = TextStyle(fontFamily = BodyFont, fontFeatureSettings = "tnum, lnum"))
            }
        }
        @Composable fun RowScope.words() {
            PaintedButton(if (timer.running) "Pause" else if (done) "Again" else "Start", { SecondTap.moved(); onChange(timer.pressed(clock())) }, Modifier.weight(1f), Tone.GREEN, if (timer.running) Glyph.Pause else Glyph.Play, fontSize = 16.sp, minHeight = 48.dp)
            PaintedButton("+1 min", { onChange(timer.plus(60_000L, clock())) }, Modifier.weight(1f), Tone.PAPER, description = "One minute more for ${t.name}", fontSize = 16.sp, minHeight = 48.dp)
        }
        @Composable fun seals() {
            if (!done && left != t.totalMs) SealButton(Glyph.Repeat, "Start ${t.name} over", { onChange(timer.reset().let { if (timer.running) it.start(clock()) else it }) })
            SealButton(Glyph.Close, "Remove ${t.name}", onRemove, tint = p.soft)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { words(); if (!largeText) seals() }
        if (largeText) Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(9.dp)) { seals() }   // the words need the whole line
    }
}

// ---- Converter ----

private enum class Turn(val label: String) { VOLUME("Cups and spoons"), WEIGHT("Weight"), OVEN("Oven"), INGREDIENT("Cups to grams") }

@Composable
private fun Converter() {
    val p = paperNow
    var turn by rememberSaveable { mutableStateOf(Turn.VOLUME) }; var amount by rememberSaveable { mutableStateOf("1") }
    var from by rememberSaveable { mutableStateOf("cup") }; var to by rememberSaveable { mutableStateOf("ml") }; var food by rememberSaveable { mutableIntStateOf(0) }
    val kind = when (turn) { Turn.VOLUME -> Kind.VOLUME; Turn.WEIGHT -> Kind.WEIGHT; Turn.OVEN -> Kind.TEMPERATURE; Turn.INGREDIENT -> null }
    val units = if (kind != null) Convert.units(kind) else listOf("cup", "tbsp", "tsp", "g", "oz")
    fun choose(t: Turn) {
        turn = t
        when (t) { Turn.VOLUME -> { from = "cup"; to = "ml"; amount = "1" }; Turn.WEIGHT -> { from = "oz"; to = "g"; amount = "8" }; Turn.OVEN -> { from = "°F"; to = "°C"; amount = "350" }; Turn.INGREDIENT -> { from = "cup"; to = "g"; amount = "1" } }
    }
    val v = readAmount(amount)
    fun result(): String? {
        if (v == null) return null
        if (kind != null) return Convert.format(kind, Convert.convert(kind, v, from, to), to)
        val g = Measures.weights[food].second.toDouble()   // grams in a cup
        val grams = if (from in Convert.weightUnits) Convert.convert(Kind.WEIGHT, v, from, "g") else Convert.convert(Kind.VOLUME, v, from, "cup") * g
        return if (to in Convert.weightUnits) (if (to == "g") "${Math.round(grams)} g" else Convert.format(Kind.WEIGHT, Convert.convert(Kind.WEIGHT, grams, "g", to), to)) else Convert.format(Kind.VOLUME, Convert.convert(Kind.VOLUME, grams / g, "cup", to), to)
    }
    PaperGroup(null, gap = 12.dp) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Turn.entries.forEach { t -> Chip(t.label, turn == t, { choose(t) }, Modifier.testTag("turn:${t.name}"), small = true) } }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.55f)).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            val r = result()
            Text(if (r == null) "Type an amount, like 2 or 1 1/2" else "${amount.trim()} $from" + (if (kind == null) " of ${Measures.weights[food].first.lowercase()}" else "") + " =", color = p.soft, fontSize = 17.sp, lineHeight = 22.sp)
            if (r != null) Text(r, Modifier.wholeWords().testTag("convert-result"), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, style = LiningFigures)
        }
        PaperField(amount, { amount = it.take(12) }, "Amount", example = "1 1/2", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None), fieldTag = "convert-amount")
        if (kind == null) { Label("Of what?"); Units(Measures.weights.map { it.first }, Measures.weights[food].first) { n -> food = Measures.weights.indexOfFirst { it.first == n } } }
        Row(verticalAlignment = Alignment.CenterVertically) { Label("From", Modifier.weight(1f)); InkLink("Swap", { val f = from; from = to; to = f }, Modifier.testTag("convert-swap"), Glyph.Repeat) }
        Units(units, from) { from = it }
        Label("To"); Units(units, to) { to = it }
    }
}

/** "2", "1.5", "1,5", "1/2" or "1 ½", the way people write amounts. */
internal fun readAmount(t: String): Double? = t.trim().replace(',', '.').let { s -> s.toDoubleOrNull() ?: Quantities.parseLeading(s)?.takeIf { it.high == null && s.substring(it.endIndex).isBlank() }?.low }

@Composable private fun Label(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = paperNow.heading, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
@Composable private fun Units(units: List<String>, on: String, onPick: (String) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { units.forEach { Chip(if (it == "l") "liter" else it, on == it, { onPick(it) }, small = true) } }

// ---- Good to know ----

@Composable
private fun GoodToKnow() {
    PaperGroup("Cups, spoons and sticks", gap = 0.dp) { Table(Convert.equivalents.filter { '=' in it }.map { it.substringBefore('=').trim() to it.substringAfter('=').trim().replace(" = ", ", ") }) }
    PaperGroup("What a cup weighs", note = "Fill the cup loosely and level it. For baking, a scale is more accurate.", gap = 0.dp) { Table(Measures.weights.map { it.first to "${it.second} g" }) }
    PaperGroup("Oven", gap = 0.dp) { Table(Convert.ovenTemps.map { it.substringBefore(':') to it.substringAfter(':').trim() }) }
}

@Composable
private fun Table(rows: List<Pair<String, String>>) {
    val p = paperNow
    rows.forEachIndexed { i, (a, b) ->
        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(a, Modifier.weight(if (largeText) 1.1f else 0.9f).wholeWords(), color = p.heading, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold); Text(b, Modifier.weight(if (largeText) 0.9f else 1.1f).wholeWords(), color = p.ink, fontSize = 16.sp, lineHeight = 21.sp)
        }
    }
}
