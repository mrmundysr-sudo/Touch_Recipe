package com.mundymorning.touchrecipe.data

import android.content.Context
import android.content.SharedPreferences
import com.mundymorning.touchrecipe.core.planner.ReminderKind
import com.mundymorning.touchrecipe.core.planner.Reminders
import com.mundymorning.touchrecipe.core.timer.NamedTimer
import com.mundymorning.touchrecipe.core.timer.NamedTimers
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK, GARDEN, HARVEST, BERRY }
enum class MotionPref { SYSTEM, REDUCED }
/** App-wide text size multiplier (on top of Android's own font size setting). */
enum class TextSize(val scale: Float, val label: String) { NORMAL(1.0f, "Normal"), LARGE(1.2f, "Large"), XLARGE(1.4f, "Extra large") }

/** Small, privacy-conscious preference store (local only, included in backups, no identifiers). */
class Prefs(private val sp: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("touch_recipe_prefs", Context.MODE_PRIVATE))

    private val _theme = MutableStateFlow(runCatching { ThemeMode.valueOf(sp.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM))
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()
    /** Set once a list from an earlier version has been moved into the shopping list. */
    var shoppingMigrated: Boolean
        get() = sp.getBoolean("shopping_migrated", false)
        set(v) { sp.edit().putBoolean("shopping_migrated", v).apply() }

    fun setTheme(m: ThemeMode) { sp.edit().putString("theme", m.name).apply(); _theme.value = m }

    private val _textSize = MutableStateFlow(runCatching { TextSize.valueOf(sp.getString("text_size", "LARGE")!!) }.getOrDefault(TextSize.LARGE))
    val textSize: StateFlow<TextSize> = _textSize.asStateFlow()
    fun setTextSize(t: TextSize) { sp.edit().putString("text_size", t.name).apply(); _textSize.value = t }

    private val _glow = MutableStateFlow(sp.getBoolean("glow", true))
    val glowGuide: StateFlow<Boolean> = _glow.asStateFlow()
    fun setGlowGuide(v: Boolean) { sp.edit().putBoolean("glow", v).apply(); _glow.value = v }

    private val _motion = MutableStateFlow(runCatching { MotionPref.valueOf(sp.getString("motion", "SYSTEM")!!) }.getOrDefault(MotionPref.SYSTEM))
    val motion: StateFlow<MotionPref> = _motion.asStateFlow()
    fun setMotion(m: MotionPref) { sp.edit().putString("motion", m.name).apply(); _motion.value = m }

    /** The measures ingredients are shown in. The recipes themselves keep the words they were written in. */
    private val _measures = MutableStateFlow(runCatching { MeasureSystem.valueOf(sp.getString("measures", "AS_WRITTEN")!!) }.getOrDefault(MeasureSystem.AS_WRITTEN))
    val measures: StateFlow<MeasureSystem> = _measures.asStateFlow()
    fun setMeasures(v: MeasureSystem) { sp.edit().putString("measures", v.name).apply(); _measures.value = v }

    private val _keepAwake = MutableStateFlow(sp.getBoolean("keep_awake", true))
    val keepAwake: StateFlow<Boolean> = _keepAwake.asStateFlow()
    fun setKeepAwake(v: Boolean) { sp.edit().putBoolean("keep_awake", v).apply(); _keepAwake.value = v }

    /** Cook Mode: the volume buttons turn the steps. */
    private val _volumeSteps = MutableStateFlow(sp.getBoolean("volume_steps", false))
    val volumeSteps: StateFlow<Boolean> = _volumeSteps.asStateFlow()
    fun setVolumeSteps(v: Boolean) { sp.edit().putBoolean("volume_steps", v).apply(); _volumeSteps.value = v }

    private val _sundayStart = MutableStateFlow(sp.getBoolean("sunday_start", false))
    val sundayStart: StateFlow<Boolean> = _sundayStart.asStateFlow()
    fun setSundayStart(v: Boolean) { sp.edit().putBoolean("sunday_start", v).apply(); _sundayStart.value = v }

    private val _vibrate = MutableStateFlow(sp.getBoolean("vibrate", true))
    val timerVibrate: StateFlow<Boolean> = _vibrate.asStateFlow()
    fun setTimerVibrate(v: Boolean) { sp.edit().putBoolean("vibrate", v).apply(); _vibrate.value = v }

    /** Meal Planner: which meals each day shows (planned dishes are always shown), and the household size. */
    private val _planSlots = MutableStateFlow(sp.getString("plan_slots", "BREAKFAST,LUNCH,DINNER")!!.split(",").filter { it.isNotBlank() }.toSet())
    val planSlots: StateFlow<Set<String>> = _planSlots.asStateFlow()
    fun setPlanSlots(v: Set<String>) { sp.edit().putString("plan_slots", v.joinToString(",")).apply(); _planSlots.value = v }

    /** Servings used for newly planned recipes; 0 keeps each recipe's own. */
    private val _planServings = MutableStateFlow(sp.getInt("plan_servings", 0))
    val planServings: StateFlow<Int> = _planServings.asStateFlow()
    fun setPlanServings(v: Int) { sp.edit().putInt("plan_servings", v.coerceIn(0, 99)).apply(); _planServings.value = v.coerceIn(0, 99) }

    /** Meal reminders that are on, with the time of day (minutes after midnight) of each. */
    private val _reminders = MutableStateFlow(Reminders.decode(sp.getString("reminders", null)))
    val reminders: StateFlow<Map<ReminderKind, Int>> = _reminders.asStateFlow()
    fun setReminders(v: Map<ReminderKind, Int>) { sp.edit().putString("reminders", Reminders.encode(v)).apply(); _reminders.value = v }

    /** What the grocery list was last built from for a week, so the planner can say when it is out of date. */
    fun shoppedPlan(week: String): String? = sp.getString("shopped_$week", null)
    fun setShoppedPlan(week: String, signature: String?) { sp.edit().apply { if (signature == null) remove("shopped_$week") else putString("shopped_$week", signature) }.apply() }
    /** Days of a week the person chose not to shop for; updating the list keeps leaving them out. */
    fun skippedDays(week: String): Set<String> = sp.getString("skipped_$week", "")!!.split(",").filter { it.isNotBlank() }.toSet()
    fun setSkippedDays(week: String, days: Set<String>) { sp.edit().apply { if (days.isEmpty()) remove("skipped_$week") else putString("skipped_$week", days.joinToString(",")) }.apply() }
    fun forgetShopped() { val e = sp.edit(); sp.all.keys.filter { it.startsWith("shopped_") || it.startsWith("skipped_") }.forEach { e.remove(it) }; e.apply() }

    /** The Timer & Tools stopwatches: persisted so they keep running (by wall-clock end time) when the app is closed. */
    private val _timers = MutableStateFlow(NamedTimers.decode(sp.getString("kitchen_timers", null)))
    val timers: StateFlow<List<NamedTimer>> = _timers.asStateFlow()
    fun saveTimers(list: List<NamedTimer>) { sp.edit().putString("kitchen_timers", NamedTimers.encode(list)).apply(); _timers.value = list }

    var welcomeSeen: Boolean get() = sp.getBoolean("welcome_seen", false); set(v) { sp.edit().putBoolean("welcome_seen", v).apply() }
    var notifAsked: Boolean get() = sp.getBoolean("notif_asked", false); set(v) { sp.edit().putBoolean("notif_asked", v).apply() }
    /** The one-time hint that Android may ring timers late was shown. */
    var exactAsked: Boolean get() = sp.getBoolean("exact_asked", false); set(v) { sp.edit().putBoolean("exact_asked", v).apply() }
    /** Cook Mode read-aloud / voice control (this phone only; not part of backups). */
    var ttsVoice: String get() = sp.getString("tts_voice", "")!!; set(v) { sp.edit().putString("tts_voice", v).apply() }
    var voiceEnabled: Boolean get() = sp.getBoolean("voice_enabled", false); set(v) { sp.edit().putBoolean("voice_enabled", v).apply() }
    var voiceIntroSeen: Boolean get() = sp.getBoolean("voice_intro_seen", false); set(v) { sp.edit().putBoolean("voice_intro_seen", v).apply() }
    /** After a picture, PDF or pasted text is read, pick the recipe's words on the page (swipe and box) before the review. */
    private val _markup = MutableStateFlow(sp.getBoolean("markup_review", true))
    val markupReview: StateFlow<Boolean> = _markup.asStateFlow()
    fun setMarkupReview(v: Boolean) { sp.edit().putBoolean("markup_review", v).apply(); _markup.value = v }
    /** The copied web address that was already used or put away, by the moment it was copied. */
    private val _copiedSeen = MutableStateFlow(sp.getLong("copied_seen", 0L))
    val copiedSeen: StateFlow<Long> = _copiedSeen.asStateFlow()
    fun setCopiedSeen(at: Long) { sp.edit().putLong("copied_seen", at).apply(); _copiedSeen.value = at }
    /** The slip on the kitchen counter: what was put away, and until which day. */
    private val _hiddenNotes = MutableStateFlow(sp.getString("hidden_notes", "")!!.lines().mapNotNull { l -> l.substringAfterLast('|').toLongOrNull()?.let { l.substringBeforeLast('|') to it } }.toMap())
    val hiddenNotes: StateFlow<Map<String, Long>> = _hiddenNotes.asStateFlow()
    fun hideNote(key: String, until: java.time.LocalDate) {
        val kept = (_hiddenNotes.value + (key.replace('\n', ' ') to until.toEpochDay())).entries.sortedByDescending { it.value }.take(24).associate { it.key to it.value }
        sp.edit().putString("hidden_notes", kept.entries.joinToString("\n") { "${it.key}|${it.value}" }).apply(); _hiddenNotes.value = kept
    }
    fun isHidden(key: String, on: java.time.LocalDate) = (_hiddenNotes.value[key] ?: Long.MIN_VALUE) > on.toEpochDay()

    /** A family photo on the fridge: another one every day, or the one that was pinned there. */
    private val _fridge = MutableStateFlow(sp.getBoolean("fridge_photo", true))
    val fridgePhoto: StateFlow<Boolean> = _fridge.asStateFlow()
    fun setFridgePhoto(v: Boolean) { sp.edit().putBoolean("fridge_photo", v).apply(); _fridge.value = v }
    var fridgePinned: String get() = sp.getString("fridge_pinned", "")!!; set(v) { sp.edit().putString("fridge_pinned", v).apply() }

    /** Name tags on the things in the kitchen, all the time instead of only when someone looks lost. */
    private val _names = MutableStateFlow(sp.getBoolean("kitchen_names", false))
    val kitchenNames: StateFlow<Boolean> = _names.asStateFlow()
    fun setKitchenNames(v: Boolean) { sp.edit().putBoolean("kitchen_names", v).apply(); _names.value = v }

    /** How the person signs the recipes they send ("Mom"). */
    /** The paper chosen last for printing; "" is the usual one where the person lives. */
    var paper: String get() = sp.getString("paper", "")!!; set(v) { sp.edit().putString("paper", v).apply() }
    var senderName: String get() = sp.getString("sender_name", "")!!; set(v) { sp.edit().putString("sender_name", v.trim().take(60)).apply() }
    /** How the Rolodex was last looked at: "LIST", or "CARDS" to flip through it. */
    var shelf: String get() = sp.getString("shelf", "LIST")!!; set(v) { sp.edit().putString("shelf", v).apply() }
    var sortOrder: String get() = sp.getString("sort", "RECENT")!!; set(v) { sp.edit().putString("sort", v).apply() }

    /** How many times a page's first-load illumination has played. */
    fun glowPlays(page: String): Int = sp.getInt("glow_$page", 0)
    fun markGlowPlayed(page: String) { sp.edit().putInt("glow_$page", glowPlays(page) + 1).apply() }
    fun resetGlow() { val e = sp.edit(); sp.all.keys.filter { it.startsWith("glow_") }.forEach { e.remove(it) }; e.apply(); welcomeSeen = false }

    /** When this phone last saved a full backup file, and how many recipes it held. Belongs to this phone, so it is not part of a backup. */
    private val _backup = MutableStateFlow(LastBackup(sp.getLong("backup_at", 0L), sp.getInt("backup_recipes", 0)))
    val lastBackup: StateFlow<LastBackup> = _backup.asStateFlow()
    fun recordBackup(at: Long, recipes: Int) { sp.edit().putLong("backup_at", at).putInt("backup_recipes", recipes).apply(); _backup.value = LastBackup(at, recipes) }

    /** The folder chosen for automatic backups, and the files the app made there. Belongs to this phone. */
    private val _auto = MutableStateFlow(AutoBackupState.decode(sp.getString("auto_backup", null)))
    val autoBackup: StateFlow<AutoBackupState> = _auto.asStateFlow()
    fun setAutoBackup(v: AutoBackupState) { sp.edit().putString("auto_backup", AutoBackupState.encode(v)).commit(); _auto.value = v }

    /** The app version that last ran here, to notice an update. */
    var lastVersion: String get() = sp.getString("last_version", "")!!; set(v) { sp.edit().putString("last_version", v).apply() }
    var tidiedAt: Long get() = sp.getLong("tidied_at", 0L); set(v) { sp.edit().putLong("tidied_at", v).apply() }

    fun exportable(): Map<String, String> = mapOf(
        "theme" to _theme.value.name, "text_size" to _textSize.value.name, "glow" to _glow.value.toString(), "motion" to _motion.value.name,
        "keep_awake" to _keepAwake.value.toString(), "sunday_start" to _sundayStart.value.toString(), "vibrate" to _vibrate.value.toString(),
        "reminders" to Reminders.encode(_reminders.value), "plan_slots" to _planSlots.value.joinToString(","), "plan_servings" to _planServings.value.toString(),
        "measures" to _measures.value.name, "volume_steps" to _volumeSteps.value.toString(), "fridge_photo" to _fridge.value.toString(), "fridge_pinned" to fridgePinned, "kitchen_names" to _names.value.toString(),
    )

    fun restore(map: Map<String, String>) {
        map["theme"]?.let { runCatching { setTheme(ThemeMode.valueOf(it)) } }
        map["text_size"]?.let { runCatching { setTextSize(TextSize.valueOf(it)) } }
        map["glow"]?.let { setGlowGuide(it.toBoolean()) }
        map["motion"]?.let { runCatching { setMotion(MotionPref.valueOf(it)) } }
        map["keep_awake"]?.let { setKeepAwake(it.toBoolean()) }
        map["sunday_start"]?.let { setSundayStart(it.toBoolean()) }
        map["reminders"]?.let { setReminders(Reminders.decode(it)) }
        map["plan_slots"]?.let { v -> setPlanSlots(v.split(",").filter { it.isNotBlank() }.toSet()) }
        map["plan_servings"]?.toIntOrNull()?.let { setPlanServings(it) }
        map["measures"]?.let { runCatching { setMeasures(MeasureSystem.valueOf(it)) } }
        map["volume_steps"]?.let { setVolumeSteps(it.toBoolean()) }
        map["vibrate"]?.let { setTimerVibrate(it.toBoolean()) }
        map["fridge_photo"]?.let { setFridgePhoto(it.toBoolean()) }
        map["fridge_pinned"]?.let { fridgePinned = it }
        map["kitchen_names"]?.let { setKitchenNames(it.toBoolean()) }
    }
}
