package com.mundymorning.touchrecipe.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.cook.StepNeeds
import com.mundymorning.touchrecipe.core.model.Direction
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.model.StepTimer
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.speech.*
import com.mundymorning.touchrecipe.core.timer.CookTimer
import com.mundymorning.touchrecipe.core.units.Measures
import com.mundymorning.touchrecipe.data.AndroidSpeechIn
import com.mundymorning.touchrecipe.data.AndroidSpeechOut
import com.mundymorning.touchrecipe.data.BackupManager
import com.mundymorning.touchrecipe.data.KitchenBell
import com.mundymorning.touchrecipe.data.Repository.CookSession
import com.mundymorning.touchrecipe.data.TimerAlarm
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class CookUi(
    val recipe: Recipe, val steps: List<Direction>, val index: Int, val completed: Set<Int>,
    /** The timers that were started or changed, by step. A step without one here uses the time its own words name. */
    val timers: Map<Int, CookTimer>, val finished: Boolean, val servings: Int? = null,
) {
    val step: Direction get() = steps[index.coerceIn(0, steps.lastIndex)]
    fun timerOf(i: Int): CookTimer = timers[i] ?: CookTimer().withDuration(steps.getOrNull(i)?.timerSeconds)
    val timer: CookTimer get() = timerOf(index)
    /** Other steps whose timer is counting or was stopped part-way: the rice, while the sauce simmers. */
    val alsoTiming: List<Int> get() = timers.filter { (i, t) -> i != index && t.busy }.keys.sorted()
}

private val CookTimer.busy: Boolean get() = running || (configured && remainingMs in 1 until totalMs)

class CookViewModel(private val c: AppContainer, val id: String, private val asked: Int? = null) : ViewModel() {
    private val _ui = MutableStateFlow<CookUi?>(null)
    val ui: StateFlow<CookUi?> = _ui
    val missing = MutableStateFlow(false)
    private val now get() = c.clock()

    init {
        viewModelScope.launch {
            val r = c.repo.getRecipe(id)
            val steps = r?.directions?.filter { !it.header }.orEmpty()
            if (r == null || steps.isEmpty()) { missing.value = true; return@launch }
            val s = c.repo.cookSession(id)
            _ui.value = if (s != null && !s.finished) CookUi(r, steps, s.stepIndex.coerceIn(0, steps.lastIndex), s.completed.filter { it < steps.size }.toSet(), timersOf(s, steps.size), false, asked ?: s.servings).also { if (it.servings != s.servings) persist(it) }
            else CookUi(r, steps, 0, emptySet(), emptyMap(), false, asked).also { persist(it) }
        }
    }

    private fun timersOf(s: CookSession, steps: Int): Map<Int, CookTimer> =
        if (s.others.isNotEmpty()) s.others.filter { it.step in 0 until steps }.associate { it.step to CookTimer(it.totalMs, it.remainingMs, it.endAtMs) }
        else if (s.timer.configured && s.timerStep in 0 until steps) mapOf(s.timerStep to s.timer) else emptyMap()

    private var told = false
    /** Where one is, for coming back after the phone closed the app. On a full phone that is not possible: it is said once, and the cooking goes on. */
    private fun persist(u: CookUi) { viewModelScope.launch(c.minder) {
        try { c.repo.saveCookSession(CookSession(id, u.index, u.completed, u.timer, u.index, u.finished, u.servings, u.timers.map { (i, t) -> StepTimer(i, t.totalMs, t.remainingMs, t.endAtMs) })); told = false }
        catch (e: Exception) { if (!told || !BackupManager.notWritten(e)) { told = true; throw e } }
    } }
    private fun update(f: (CookUi) -> CookUi) { val u = _ui.value ?: return; val n = f(u); if (n != u) { _ui.value = n; persist(n) } }
    private fun CookUi.with(step: Int, t: CookTimer) = copy(timers = timers + (step to t))

    /** Moves on. Every step keeps its own timer, so moving never resets one that is counting. True after the last step. */
    fun next(): Boolean {
        val u = _ui.value ?: return false
        if (u.index >= u.steps.lastIndex) { update { it.copy(completed = it.completed + it.index) }; return true }
        update { x -> x.copy(index = x.index + 1, completed = x.completed + x.index) }
        return false
    }
    fun prev() = update { x -> if (x.index == 0) x else x.copy(index = x.index - 1) }
    fun jump(i: Int) = update { x -> x.copy(index = i.coerceIn(0, x.steps.lastIndex)) }
    fun startPause(step: Int): CookTimer? {
        var out: CookTimer? = null
        update { x -> val t = x.timerOf(step).pressed(now); out = t; x.with(step, t) }
        return out
    }
    fun reset(step: Int) = update { it.with(step, it.timerOf(step).reset()) }
    fun setDuration(step: Int, seconds: Int?) = update { it.with(step, CookTimer().withDuration(seconds)) }
    fun timerFinished(step: Int) = update { it.with(step, it.timerOf(step).copy(remainingMs = 0, endAtMs = null)) }
    fun more(step: Int, seconds: Int): CookTimer { val t = CookTimer(seconds * 1000L, seconds * 1000L).start(now); update { it.with(step, t) }; return t }
    fun finish() {
        val u = _ui.value ?: return; _ui.value = u.copy(finished = true, timers = emptyMap())
        // outlives this screen, which closes at the same moment
        c.scope.launch { c.repo.saveCookSession(CookSession(id, u.index, u.completed, CookTimer(), u.index, true)); c.repo.markCooked(id, java.time.LocalDate.now()) }
    }
}

/** Each step's timer has its own alarm. */
private fun alarmKey(id: String, step: Int? = null) = "$id#${step ?: ""}"   // without a step: the beginning of all of them

@Composable
fun CookScreen(c: AppContainer, nav: NavController, id: String, askedServings: Int? = null) {
    val vm = vmOf("cook-$id") { CookViewModel(c, id, askedServings) }
    val ui by vm.ui.collectAsState()
    val liveRecipe by remember { c.repo.recipe(id) }.collectAsState(initial = null)   // live, so ticking an ingredient here and on the recipe stay in step
    val missing by vm.missing.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val keepAwake by c.prefs.keepAwake.collectAsState()
    val vibrate by c.prefs.timerVibrate.collectAsState()
    val volumeSteps by c.prefs.volumeSteps.collectAsState()
    val measures by c.prefs.measures.collectAsState()
    val snack = LocalSnack.current
    val scope = rememberScope()
    var editTimer by remember { mutableStateOf<Int?>(null) }
    var finishSheet by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf(false) }
    var notifExplain by remember { mutableStateOf<Int?>(null) }
    var rang by remember { mutableStateOf(emptyList<Int>()) }
    var voiceIntro by remember { mutableStateOf(false) }
    var micBlocked by remember { mutableStateOf(false) }
    var chooser by remember { mutableStateOf<List<VoiceInfo>?>(null) }
    var comforts by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var audioTick by remember { mutableIntStateOf(0) }
    // short messages sit beside the timers: at the top of the page they would cover the words someone is cooking from
    var note by remember { mutableStateOf<CookNote?>(null) }
    LaunchedEffect(note) { if (note != null) { kotlinx.coroutines.delay(10_000); note = null } }
    val u = ui
    val stepWords = u?.step?.text?.let { Measures.step(it, measures) }.orEmpty()
    val stepTextNow by rememberUpdatedState(stepWords)
    val vmNow by rememberUpdatedState(vm)
    val audio = remember(id) {
        CookAudio(
            prefs = object : AudioPrefs {
                override var ttsVoice: String get() = c.prefs.ttsVoice; set(v) { c.prefs.ttsVoice = v }
                override var voiceEnabled: Boolean get() = c.prefs.voiceEnabled; set(v) { c.prefs.voiceEnabled = v }
                override var voiceIntroSeen: Boolean get() = c.prefs.voiceIntroSeen; set(v) { c.prefs.voiceIntroSeen = v }
            },
            stepText = { stepTextNow },
            next = { if (vmNow.next()) { finishSheet = true; "finish" } else "moved" },
            previous = { if ((vmNow.ui.value?.index ?: 0) == 0) "same" else { vmNow.prev(); "moved" } },
            makeOut = { AndroidSpeechOut(context) }, inAvailable = { AndroidSpeechIn.available(context) }, makeIn = { AndroidSpeechIn(context) },
            headphones = { AndroidSpeechIn.hasHeadphones(context) },
        )
    }
    audio.onChange = { audioTick++ }
    val au = run { audioTick; audio.state }   // reading audioTick makes the screen redraw whenever the audio state changes
    fun micGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) audio.startVoice() else micBlocked = true }
    DisposableEffect(audio) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) { audio.background(); KitchenBell.stop() } else if (e == androidx.lifecycle.Lifecycle.Event.ON_START) audio.foreground() }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs); audio.destroy(); KitchenBell.stop() }
    }
    LaunchedEffect(audio) { audio.resumeIfEnabled(micGranted()); while (true) { kotlinx.coroutines.delay(500); audio.tick() } }
    fun toggleVoice() {
        if (audio.state.voiceOn) { audio.disableVoice(); return }
        if (!audio.voiceSupported) { audio.startVoice(); return }   // shows the "not available" message
        if (micGranted()) { audio.startVoice(); return }
        if (!c.prefs.voiceIntroSeen) voiceIntro = true else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    var touched by remember { mutableLongStateOf(0L) }
    fun used() { val now = android.os.SystemClock.elapsedRealtime(); if (now - touched > 20_000) touched = now }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { used(); onPauseOrDispose { } }
    AwakeWhileUsed(keepAwake, touched, u?.index, au.commands, au.speech)
    fun advance() { if (vm.next()) finishSheet = true }
    // the volume buttons turn the steps, for anyone with dough on their fingers; while a step is read aloud they change the volume as usual
    DisposableEffect(volumeSteps, au.speech == "speaking") {
        c.volumeKeys = if (volumeSteps && au.speech != "speaking") ({ up -> if (up) vm.prev() else advance() }) else null
        onDispose { c.volumeKeys = null }
    }

    // live countdowns: only the small parts that show the time read this, so nothing else is redrawn
    val clock = remember { mutableLongStateOf(c.clock()) }
    val counting = u?.timers?.values?.any { it.running } == true
    fun title(step: Int) = "${u?.recipe?.title.orEmpty()}: step ${step + 1}"
    fun setAlarm(step: Int, t: CookTimer?) { if (t?.endAtMs != null) TimerAlarm.schedule(context, alarmKey(id, step), title(step), t.endAtMs, "cook/$id") else TimerAlarm.cancel(context, alarmKey(id, step)) }
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(counting) {
        if (counting) TimerAlarm.whileSeen(life, alarmKey(id)) {
            clock.longValue = c.clock()
            val done = vm.ui.value?.timers.orEmpty().filter { (_, t) -> t.running && t.remaining(clock.longValue) == 0L }.keys
            if (done.isNotEmpty()) {
                // one that ended while the app was away has already rung through its notification
                val silent = done.map { vm.timerFinished(it); TimerAlarm.rangHere(context, alarmKey(id, it)) }.any { it }
                rang = (rang + done).distinct()
                if (silent) { KitchenBell.ring(context); if (vibrate) buzz(context) }
            }
        }
        clock.longValue = c.clock()
    }

    fun startNow(step: Int) {
        setAlarm(step, vm.startPause(step))
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> notifExplain?.let { startNow(it) }; notifExplain = null }
    var asking by remember { mutableStateOf(false) }
    fun pressTimer(step: Int) {
        SecondTap.moved()   // "Start" says "Pause" now, and the other way round
        val t = vm.ui.value?.timerOf(step) ?: return
        KitchenBell.stop()
        if (!t.configured) { editTimer = step; return }
        if (t.running) { setAlarm(step, vm.startPause(step)); return }
        if (t.remainingMs == 0L) vm.reset(step)
        // explain notifications at the moment they matter (first timer start), then ask
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !c.prefs.notifAsked) { notifExplain = step; asking = true; return }
        startNow(step)
    }

    if (missing) {
        PageFrame("Cook Mode", topBar = { Row(Modifier.fillMaxWidth().padding(8.dp)) { ArtButton("back", "Back", round = true, icon = Glyph.Back, onClick = { nav.goBackOr(Routes.HUB) }) } }) {
            EmptyPage("Nothing to cook yet", "This recipe has no directions. Add some in the recipe, then Cook Mode can guide you step by step.", Modifier.align(Alignment.Center), "pot_lid")
        }
        return
    }
    if (u == null) { PageFrame("Cook Mode", topBar = {}) {}; return }

    // the recipe's ingredients, amounts scaled to the servings chosen on the recipe page
    val ingredients = liveRecipe?.ingredients ?: u.recipe.ingredients
    val factor = Quantities.factor(u.recipe.servings, u.servings)
    val needs = remember(u.steps, u.recipe.ingredients) { StepNeeds.forSteps(u.steps, u.recipe.ingredients) }
    val listState = rememberLazyListState()
    // rows ahead of the first step: the recipe heading, Ingredients heading, the ingredient rows (or one "none" row), Directions heading
    val firstStepRow = 2 + maxOf(ingredients.size, 1) + 1
    var shownIndex by remember { mutableIntStateOf(-1) }
    val screen = LocalConfiguration.current
    val compact = screen.screenHeightDp < 700   // small phones: tighter controls so the step keeps its room
    val lastListTouch = remember { mutableLongStateOf(0L) }
    LaunchedEffect(u.index) {
        if (shownIndex != u.index && (shownIndex != -1 || u.index > 0)) {
            if (shownIndex != -1) audio.stepChanged()
            // the list brings the new step into view, unless the person has just been scrolling it themselves
            if (System.currentTimeMillis() - lastListTouch.longValue > 4000) runCatching { listState.animateScrollToItem(firstStepRow + u.index) }
        }
        shownIndex = u.index
    }
    fun jumpTo(i: Int) {
        val from = u.index; if (i == from) return
        SecondTap.moved(); vm.jump(i)
        if (kotlin.math.abs(i - from) > 1) note = CookNote("Moved to step ${i + 1}.", "Undo") { vm.jump(from) }   // a wet sleeve on the list is one tap to put right
    }

    val top: @Composable (Modifier, Boolean) -> Unit = { m, beside ->
        // on a short phone, as with large letters, the timer stands in the row for reading aloud, so that the step itself has room
        val lean = largeText || (compact && !beside)
        Column(m) {
            // the step and the read-aloud row share what is left; the timer and Previous / Next are measured first, so they can never be pushed out of this half
            Column(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxWidth().testTag("step-paper").padding(vertical = 3.dp).tornPaper(paperNow.card, paperNow.fiber, seed = 5 + u.index % 4, lift = 2.dp).padding(horizontal = if (LocalConfiguration.current.screenWidthDp >= 600) 22.dp else 4.dp, vertical = 3.dp)) {
                    StepTextArea(stepWords, au.range, au.speech != "idle" && !au.rangeSupported, Modifier.weight(1f).fillMaxWidth())
                    if (factor != 1.0 && StepNeeds.namesAmounts(u.step.text)) Text(if (largeText) "Written for ${u.recipe.servings}, not ${u.servings}" else "Amounts in these words are for ${u.recipe.servings}. The list below is for ${u.servings}.", Modifier.padding(horizontal = 12.dp).padding(bottom = 5.dp).testTag("amounts-note"), color = paperNow.accent, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                CookAudioBar(au, onPlayPause = { SecondTap.moved(); audio.playPause() }, onRepeat = { audio.repeat() }, onVoices = { chooser = audio.voices() }, onToggleVoice = { SecondTap.moved(); toggleVoice() }, onDismiss = { audio.dismissMessage() }, compact = compact,
                    lead = if (!lean) null else { { TimerInRow(u, { clock.longValue }, { pressTimer(it) }, { editTimer = it }) } })
            }
            if (!largeText) note?.let { n -> NoteRow(n) { note = null } }
            if (beside) OtherTimers(u, { clock.longValue }) { jumpTo(it) }
            if (!lean) TimerRow(u, { clock.longValue }, compact, onPress = { pressTimer(it) }, onChange = { editTimer = it })
            val last = u.index >= u.steps.lastIndex; MovesWith(last)   // where "Next step" was, it says "Finish cooking" now
            if (largeText) Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                // one line, so the step above keeps its room: an arrow back, and the words for going on
                ArtButton("prev", "", Modifier.width(76.dp).fillMaxHeight(), description = "Previous step", hint = "Returns to the prior direction", enabled = u.index > 0, icon = Glyph.Back, onClick = { vm.prev() })
                ArtButton("next", if (last) "Finish" else "Next step", Modifier.weight(1f).fillMaxHeight(), tone = Tone.GREEN, description = if (last) "Finish cooking" else "Next step", hint = "Completes this step and moves on", fontSize = 16.sp, onClick = { advance() })
            }
            else Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ArtButton("prev", "Previous", Modifier.weight(1f).fillMaxHeight(), description = "Previous step", hint = "Returns to the prior direction", enabled = u.index > 0, icon = Glyph.Back, minHeight = if (compact) 48.dp else 54.dp, fontSize = 16.sp, onClick = { vm.prev() })
                ArtButton("next", if (last) "Finish cooking" else "Next step", Modifier.weight(1.25f).fillMaxHeight(), tone = Tone.GREEN, hint = "Completes this step and moves on", trailing = if (last) Glyph.Check else Glyph.Forward, minHeight = if (compact) 48.dp else 54.dp, onClick = { advance() })
            }
        }
    }
    val bottom: @Composable (Modifier, Boolean) -> Unit = { m, beside -> Column(m) {
        // what else is on the stove stands at the head of this half: above, it would take a line or two from the step, just when there is the most to do
        if (!beside && u.alsoTiming.isNotEmpty()) {
            OtherTimers(u, { clock.longValue }, Modifier.padding(top = 3.dp, bottom = 6.dp)) { jumpTo(it) }
            HorizontalDivider(color = paperNow.rule.copy(alpha = 0.6f))
        }
        if (largeText) note?.let { n -> NoteRow(n) { note = null } }     // in large letters a message is several lines high: it stands here, not in the way of the step
        // the entire recipe, in one list that scrolls freely: nobody is forced to advance one step at a time
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("cook-scroll")
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); lastListTouch.longValue = System.currentTimeMillis() } } },
            state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "recipe-head") {
                Column(Modifier.padding(top = 10.dp)) {
                    Text(u.recipe.title.ifBlank { "Recipe" }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, color = paperNow.heading, modifier = Modifier.wholeWords().semantics { heading() })
                    val facts = listOfNotNull(u.recipe.prepMinutes?.let { "Prep ${minutesLabel(it)}" }, u.recipe.cookMinutes?.let { "Cook ${minutesLabel(it)}" }, u.recipe.effectiveTotal?.let { "Total ${minutesLabel(it)}" }, (u.servings ?: u.recipe.servings)?.let { "Serves $it" })
                    if (facts.isNotEmpty()) FactLine(facts, weight = FontWeight.SemiBold)
                }
            }
            item(key = "ing-head") { SectionHeading("Ingredients", Modifier.testTag("cook-ingredients"), 22.sp) }
            if (ingredients.isEmpty()) item(key = "ing-empty") { Text("This recipe has no ingredients listed.", color = paperNow.soft, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp)) }
            itemsIndexed(ingredients, key = { _, i -> "ing:" + i.id }) { _, ing ->
                IngredientRow(ing, shownIngredient(ing.text, if (ing.header) 1.0 else factor, measures), { scope.launch { c.repo.updateIngredients(id) { l -> l.map { if (it.id == ing.id) it.copy(checked = !ing.checked) else it } } } }, tag = "cook-ing:${ing.id}", fontSize = 18.sp)
            }
            item(key = "steps-head") { SectionHeading("Directions", Modifier.padding(top = 10.dp), 22.sp) }
            itemsIndexed(u.steps, key = { _, d -> "step:" + d.id }) { i, d ->
                val current = i == u.index; val done = i in u.completed; val p = paperNow
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).then(if (current) Modifier.tornPaper(p.butter, p.fiber, seed = 9 + i % 5, lift = 2.dp) else Modifier).clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Make step ${i + 1} the current step", role = Role.Button) { jumpTo(i) }
                        .semantics { if (current) stateDescription = "Current step"; if (done) contentDescription = "Step ${i + 1}, done" }
                        .testTag("cook-step:$i").padding(horizontal = if (current) 13.dp else 6.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    NumberSeal(i + 1, done = done && !current)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        val need = needs.getOrNull(i).orEmpty()
                        if (current && need.isNotEmpty()) {
                            Text("For this step you need", Modifier.testTag("step-needs"), color = p.heading, fontFamily = DisplayFont, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            need.forEach { n ->
                                val live = ingredients.firstOrNull { it.id == n.ingredient.id } ?: n.ingredient
                                Row(Modifier.padding(top = 3.dp)) {
                                    Text("•", color = p.accent, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.width(8.dp))
                                    // a shared amount is never split by guesswork: it says where the rest goes
                                    Text(boldAmount(shownIngredient(live.text, factor, measures) + if (n.alsoIn.isEmpty()) "" else " (${n.also})"), color = p.ink, fontSize = 18.sp, lineHeight = 24.sp)
                                }
                            }
                            BrassRule(Modifier.padding(vertical = 8.dp))
                        } else if (current) Text("Current step", color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(stepWords(Measures.step(d.text, measures), p.accent), color = p.ink, fontSize = 18.sp, lineHeight = 26.sp)
                        val img = d.image
                        if (img != null && c.photos.exists(img)) PhotoImage(c.photos, img, Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(top = 8.dp).clip(RoundedCornerShape(10.dp)), description = "Photo for step ${i + 1}", maxEdge = 1000)
                    }
                }
            }
            if (u.recipe.notes.isNotBlank()) {
                item(key = "notes-head") { SectionHeading("Notes", Modifier.padding(top = 10.dp), 22.sp) }
                item(key = "notes") { Text(u.recipe.notes, color = paperNow.ink, fontFamily = StoryFont, fontSize = 18.sp, lineHeight = 26.sp) }
            }
            item(key = "end") { ArtPiece("pot_lid", Modifier.padding(top = 18.dp).fillMaxWidth()) }
        }
    } }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); used() } } }) {
        PageFrame("Cook Mode: ${u.recipe.title}", corner = "blossom_corner".takeIf { !largeText }, cornerWidth = if (compact) 110.dp else 138.dp, maxWidth = 1200.dp, topBar = {
            CookTopBar(u, compact, onBack = { nav.goBackOr(Routes.detail(id)) }, onLock = { locked = true }, onMore = { comforts = true })
        }) {
            // two equal halves under the title bar: the step being read on top, the whole recipe below; each scrolls on its own. On a tablet lying down they sit side by side.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (maxWidth > maxHeight && maxWidth >= 600.dp) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    top(Modifier.weight(1f).fillMaxHeight(), true); Box(Modifier.width(1.dp).fillMaxHeight().background(paperNow.rule.copy(alpha = 0.6f))); bottom(Modifier.weight(1f).fillMaxHeight(), true)
                } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    top(Modifier.weight(1f).widthIn(max = PAGE).fillMaxWidth(), false); HorizontalDivider(color = paperNow.rule, thickness = 1.5.dp); bottom(Modifier.weight(1f).widthIn(max = PAGE).fillMaxWidth(), false)
                }
            }
        }
        if (locked) SplashLock { locked = false }
    }
    BackHandler(locked) { scope.launch { snack.say("The screen is locked. Press and hold the lock to open it.") } }

    chooser?.let { vs ->
        VoiceChooserDialog(vs, c.prefs.ttsVoice, onPreview = { audio.preview(it) }, onUse = { audio.chooseVoice(it); chooser = null }, onDismiss = { audio.stop(); chooser = null })
    }
    if (voiceIntro) AlertDialog(onDismissRequest = { voiceIntro = false }, title = { Text("Voice control") },
        text = { Text(CookAudio.VOICE_INTRO + "\n\n" + CookAudio.NETWORK_NOTE) },
        confirmButton = { TextButton({ voiceIntro = false; c.prefs.voiceIntroSeen = true; micPermission.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Continue") } },
        dismissButton = { TextButton({ voiceIntro = false }) { Text("Not now") } })
    if (micBlocked) AlertDialog(onDismissRequest = { micBlocked = false }, title = { Text("Voice control is blocked") },
        text = { Text("Touch Recipe needs the microphone for voice control. You can allow it in the phone’s Settings > Apps > Touch Recipe > Permissions. The buttons on this screen keep working.") },
        confirmButton = { TextButton({ micBlocked = false; runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) } }) { Text("Open Settings") } },
        dismissButton = { TextButton({ micBlocked = false }) { Text("Not now") } })
    editTimer?.let { step ->
        TimerDurationDialog(u.timerOf(step).totalMs / 1000, onSet = { vm.setDuration(step, it); TimerAlarm.cancel(context, alarmKey(id, step)); editTimer = null }, onReset = { vm.reset(step); TimerAlarm.cancel(context, alarmKey(id, step)); editTimer = null }, onDismiss = { editTimer = null })
    }
    rang.lastOrNull()?.let { step ->
        fun quiet() { KitchenBell.stop(); rang = rang - step }
        AlertDialog(onDismissRequest = { quiet() }, icon = { ArtPiece("brass_clock", Modifier.width(120.dp)) }, title = { Text("Time’s up!") }, text = { Text("The timer for step ${step + 1} has finished.\n\n“${u.steps.getOrNull(step)?.text.orEmpty().let { if (it.length > 110) it.take(107).trimEnd() + "…" else it }}”") },
            confirmButton = { TextButton({ quiet(); vm.reset(step) }, Modifier.testTag("timer-ok")) { Text("OK") } },
            dismissButton = { TextButton({ quiet(); setAlarm(step, vm.more(step, 60)) }, Modifier.testTag("timer-more")) { Text("1 more minute") } })
    }
    // a tap beside it does not answer it: the second of two quick taps on the timer would have closed it again, and nothing had started
    if (asking) AlertDialog(onDismissRequest = { asking = false; notifExplain = null }, properties = DialogProperties(dismissOnClickOutside = false), title = { Text("Timer alerts") },
        text = { Text("Touch Recipe can ring when a timer finishes, even if the screen is off or you switch apps. Android will ask for permission to show notifications. You can also keep going without it; the timer still rings while this screen is open.") },
        confirmButton = { TextButton({ asking = false; c.prefs.notifAsked = true; permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Continue") } },
        dismissButton = { TextButton({ asking = false; c.prefs.notifAsked = true; notifExplain?.let { startNow(it) }; notifExplain = null }) { Text("Not now") } })
    if (comforts) CookComforts(c, au.voiceOn, onVoice = { toggleVoice() }, onVoices = { comforts = false; chooser = audio.voices() }, onLock = { comforts = false; locked = true }, onDismiss = { comforts = false })
    fun leave() { u.steps.indices.forEach { TimerAlarm.cancel(context, alarmKey(id, it)) }; vm.finish(); nav.goBackOr(Routes.detail(id)) }
    if (finishSheet) PaperSheet("All steps done", { finishSheet = false }, "Nice cooking! How was it?") {
        StarRating(liveRecipe?.rating ?: u.recipe.rating, { n -> scope.launch { c.repo.setRating(id, n) } }, Modifier.align(Alignment.CenterHorizontally))
        PaintedButton("Keep a memory of today", { finishSheet = false; memory = true }, Modifier.fillMaxWidth().testTag("cook-memory"), Tone.APRICOT, Glyph.Camera)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton("Keep reviewing", { finishSheet = false }, Modifier.weight(1f), Tone.PAPER, fontSize = 16.sp)
            PaintedButton("Finish", { finishSheet = false; leave() }, Modifier.weight(1f).testTag("cook-finish"))
        }
    }
    if (memory) MemorySheet(c, null, { memory = false; finishSheet = true }) { m -> c.repo.editRecipe(id) { it.withMemory(m) }; memory = false; leave() }
}

@Composable
private fun CookTopBar(u: CookUi, compact: Boolean, onBack: () -> Unit, onLock: () -> Unit, onMore: () -> Unit) {
    val p = paperNow; val progress = u.completed.size.toFloat() / u.steps.size
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = if (compact) 2.dp else 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtButton("back", "Back", round = true, icon = Glyph.Back, hint = "Returns to the recipe; progress is kept", onClick = onBack)   // progress and timers are saved continuously
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                val large = largeText                        // the recipe's name opens the lower half; large letters leave no room to say it twice
                if (!compact && !large) Excerpt(u.recipe.title.ifBlank { "Recipe" }, 1, TextStyle(fontFamily = BodyFont, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 18.sp, color = p.soft))
                Row(if (large) Modifier.semantics(mergeDescendants = true) { contentDescription = "Step ${u.index + 1} of ${u.steps.size}" } else Modifier, verticalAlignment = Alignment.CenterVertically) {
                    val s = if (compact || large) 18.sp else 21.sp
                    if (!large) Text("Step ", fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = s, color = p.heading)
                    Text("${u.index + 1}", style = LiningFigures, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = s * 1.2f, color = p.accent, modifier = Modifier.testTag("step-number"))
                    Text(" of ${u.steps.size}", style = LiningFigures, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = s, color = p.heading, maxLines = 1)
                    if (u.index in u.completed) Row(Modifier.padding(start = 9.dp).semantics(mergeDescendants = true) { contentDescription = "Done" }.testTag("step-done"), verticalAlignment = Alignment.CenterVertically) { Ink(Glyph.Check, p.heading, 19.dp) }
                }
            }
            SealButton(Glyph.Lock, "Lock the screen against splashes", onLock, Modifier.testTag("cook-lock"))
            Spacer(Modifier.width(8.dp))
            SealButton(Glyph.More, "Cook Mode settings", onMore, Modifier.testTag("cook-more"))
        }
        Box(Modifier.fillMaxWidth().padding(top = if (compact) 3.dp else 6.dp).height(if (compact) 4.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(p.rule.copy(alpha = 0.28f)).semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f); contentDescription = "${u.completed.size} of ${u.steps.size} steps completed" }.testTag("cook-progress")) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).clip(RoundedCornerShape(3.dp)).background(p.accent))
        }
    }
}

/** One short message with one thing to do about it. */
private class CookNote(val text: String, val action: String, val run: () -> Unit)

@Composable
private fun NoteRow(n: CookNote, onDone: () -> Unit) {
    val p = paperNow; val slip = Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(p.apricot).semantics { liveRegion = LiveRegionMode.Polite }.testTag("cook-note").padding(start = 12.dp)
    if (largeText) Column(slip) {
        Text(n.text, Modifier.padding(top = 8.dp, end = 12.dp), color = p.ink, fontSize = 15.sp, lineHeight = 19.sp)
        Row(verticalAlignment = Alignment.CenterVertically) { InkLink(n.action, { onDone(); n.run() }, Modifier.testTag("cook-note-action")); Spacer(Modifier.weight(1f)); IconButtonBox("Close this message", Glyph.Close, p.heading, iconSize = 24.dp) { onDone() } }
    }
    else Row(slip, verticalAlignment = Alignment.CenterVertically) {
        Text(n.text, Modifier.weight(1f).padding(vertical = 6.dp), color = p.ink, fontSize = 15.sp, lineHeight = 20.sp)
        InkLink(n.action, { onDone(); n.run() }, Modifier.testTag("cook-note-action"))
        IconButtonBox("Close this message", Glyph.Close, p.heading, iconSize = 18.dp) { onDone() }
    }
}

/** Timers of other steps that are still counting. */
@Composable
private fun OtherTimers(u: CookUi, now: () -> Long, modifier: Modifier = Modifier, onOpenStep: (Int) -> Unit) {
    val p = paperNow
    if (u.alsoTiming.isNotEmpty()) Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        u.alsoTiming.forEach { i ->
            val o = u.timerOf(i); val left = CookTimer.format(o.remaining(now()))
            Row(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(p.apricot).clickable(onClickLabel = "Go to step ${i + 1}", role = Role.Button) { onOpenStep(i) }.semantics(mergeDescendants = true) { contentDescription = "Step ${i + 1} timer, $left left${if (o.running) "" else ", paused"}" }.testTag("other-timer:$i").padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Ink(if (o.running) Glyph.Timer else Glyph.Pause, p.accent, 20.dp); Spacer(Modifier.width(7.dp))
                Text("Step ${i + 1}  ", color = p.ink, fontSize = 16.sp); Text(left, color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun whatItDoes(t: CookTimer) = when { t.running -> "Pause timer"; t.remainingMs == 0L -> "Restart timer"; t.remainingMs in 1 until t.totalMs -> "Resume timer"; else -> "Start timer" }
private fun shownTime(t: CookTimer, now: Long) = CookTimer.format(t.remaining(now).takeIf { t.running || t.remainingMs > 0 } ?: t.totalMs)

/** For large text and short phones: the time that is left and one round button, in the same row as reading aloud. The figures are as large as the row allows. */
@Composable
private fun RowScope.TimerInRow(u: CookUi, now: () -> Long, onPress: (Int) -> Unit, onChange: (Int) -> Unit) {
    val p = paperNow; val t = u.timer
    if (!t.configured) { SealButton(Glyph.Timer, "Add a timer", { onChange(u.index) }, Modifier.testTag("timer-add"), tint = p.accent); Spacer(Modifier.weight(1f)); return }
    val shown = shownTime(t, now())
    BoxWithConstraints(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Change the timer", role = Role.Button) { onChange(u.index) }.testTag("timer-change"), contentAlignment = Alignment.CenterStart) {
        val size = with(LocalDensity.current) { minOf(maxWidth / (shown.length * 0.56f), 38.dp).toSp() }
        Text(shown, Modifier.semantics { contentDescription = "Time left $shown" }.testTag("clock-face"), fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size, color = if (t.running) p.accent else p.heading, maxLines = 1, softWrap = false)
    }
    SealButton(if (t.running) Glyph.Pause else Glyph.Play, whatItDoes(t), { onPress(u.index) }, Modifier.testTag("timer-button"), tint = p.accent)
}

/** This step's timer beside the brass clock. */
@Composable
private fun TimerRow(u: CookUi, now: () -> Long, compact: Boolean, onPress: (Int) -> Unit, onChange: (Int) -> Unit) {
    val p = paperNow; val t = u.timer
    if (!t.configured) { InkLink("Add a timer", { onChange(u.index) }, Modifier.testTag("timer-add"), Glyph.Timer); return }
    val remaining = t.remaining(now()); val label = whatItDoes(t); val shown = shownTime(t, now())
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        BrassClock(if (t.totalMs == 0L) 0f else (remaining.toFloat() / t.totalMs), Modifier.width(if (compact) 70.dp else 88.dp))
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Change the timer", role = Role.Button) { onChange(u.index) }.testTag("timer-change").padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown, Modifier.semantics { contentDescription = "Time left $shown" }.testTag("clock-face"), fontFamily = BodyFont, fontWeight = FontWeight.Bold, fontSize = if (compact) 22.sp else 26.sp, color = if (t.running) p.accent else p.heading, maxLines = 1, softWrap = false)
            Ink(Glyph.Pencil, p.soft, 17.dp, Modifier.padding(start = 5.dp))
        }
        PaintedButton(label, { onPress(u.index) }, Modifier.weight(1f).padding(start = 3.dp).testTag("timer-button"), icon = if (t.running) Glyph.Pause else Glyph.Timer, minHeight = 48.dp, fontSize = 16.sp, maxLines = 2, labelModifier = Modifier.testTag("timer-label"))
    }
}

@Suppress("DEPRECATION")
private fun buzz(context: Context) {
    runCatching {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 600), -1))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimerDurationDialog(currentSeconds: Long, onSet: (Int?) -> Unit, onReset: () -> Unit, onDismiss: () -> Unit) {
    var minutes by remember { mutableStateOf((currentSeconds / 60).takeIf { it > 0 }?.toString() ?: "") }
    var seconds by remember { mutableStateOf((currentSeconds % 60).takeIf { it > 0 }?.toString() ?: "") }
    val number = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
    PaperSheet("Step timer", onDismiss, "How long should this step take?") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(1, 3, 5, 10, 15, 20, 30, 45, 60).forEach { m -> Chip("$m min", minutes == "$m" && seconds.isEmpty(), { minutes = "$m"; seconds = "" }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaperField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, "Minutes", Modifier.weight(1f), keyboard = number, fieldTag = "timer-minutes")
            PaperField(seconds, { seconds = it.filter(Char::isDigit).take(2) }, "Seconds", Modifier.weight(1f), keyboard = number, fieldTag = "timer-seconds")
        }
        if (currentSeconds > 0) Row { InkLink("Start again from ${CookTimer.format(currentSeconds * 1000)}", onReset, icon = Glyph.Repeat); Spacer(Modifier.weight(1f)); InkLink("No timer", { onSet(null) }, icon = Glyph.Close, color = paperNow.soft) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton("Cancel", onDismiss, Modifier.weight(1f), Tone.PAPER)
            PaintedButton("Set", { val total = (minutes.toIntOrNull() ?: 0) * 60 + (seconds.toIntOrNull() ?: 0); onSet(total.takeIf { it > 0 }) }, Modifier.weight(1.4f).testTag("timer-set"))
        }
    }
}
