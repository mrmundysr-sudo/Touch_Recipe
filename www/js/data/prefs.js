// Port of data/Prefs.kt: small, privacy-conscious preference store (local only, included in backups, no identifiers).
import { decodeTimers, encodeTimers } from '../engine/timer.js';
import { SLOTS, decodeReminders, encodeReminders } from '../engine/meals.js';

export const ThemeMode = ['SYSTEM', 'LIGHT', 'DARK', 'GARDEN', 'HARVEST', 'BERRY'];
export const MotionPref = ['SYSTEM', 'REDUCED'];
export const TextSize = { NORMAL: { scale: 1.0, label: 'Normal' }, LARGE: { scale: 1.2, label: 'Large' }, XLARGE: { scale: 1.4, label: 'Extra large' } };

export class MemoryStorage { constructor() { this.m = new Map(); } getItem(k) { return this.m.has(k) ? this.m.get(k) : null; } setItem(k, v) { this.m.set(k, String(v)); } removeItem(k) { this.m.delete(k); } key(i) { return [...this.m.keys()][i] ?? null; } get length() { return this.m.size; } }

export class Prefs {
  constructor(storage = globalThis.localStorage) {
    this.sp = storage ?? new MemoryStorage(); this.subs = new Set();
    this._timers = decodeTimers(this.sp.getItem('kitchen_timers'));
  }
  subscribe(fn) { this.subs.add(fn); return () => this.subs.delete(fn); }
  _emit() { this.subs.forEach((f) => { try { f(); } catch (e) { console.error(e); } }); }
  _str(k, d) { try { return this.sp.getItem(k) ?? d; } catch { return d; } }
  _bool(k, d) { const v = this._str(k, null); return v == null ? d : v === 'true'; }
  _set(k, v) { try { this.sp.setItem(k, String(v)); } catch { /* storage unavailable */ } this._emit(); }

  get theme() { const v = this._str('theme', 'SYSTEM'); return ThemeMode.includes(v) ? v : 'SYSTEM'; }
  setTheme(m) { this._set('theme', m); }
  get textSize() { const v = this._str('text_size', 'LARGE'); return TextSize[v] ? v : 'LARGE'; }
  setTextSize(t) { this._set('text_size', t); }
  get glowGuide() { return this._bool('glow', true); }
  setGlowGuide(v) { this._set('glow', v); }
  get motion() { const v = this._str('motion', 'SYSTEM'); return MotionPref.includes(v) ? v : 'SYSTEM'; }
  setMotion(m) { this._set('motion', m); }
  get keepAwake() { return this._bool('keep_awake', true); }
  setKeepAwake(v) { this._set('keep_awake', v); }
  get sundayStart() { return this._bool('sunday_start', false); }
  setSundayStart(v) { this._set('sunday_start', v); }
  get timerVibrate() { return this._bool('vibrate', true); }
  setTimerVibrate(v) { this._set('vibrate', v); }

  /** Which meals the planner shows. */
  get planSlots() { const v = this._str('plan_slots', 'BREAKFAST,LUNCH,DINNER').split(',').filter((s) => SLOTS.includes(s)); return new Set(v.length ? v : ['DINNER']); }
  setPlanSlots(set) { this._set('plan_slots', SLOTS.filter((s) => set.has(s)).join(',')); }
  /** How many people to plan for; 0 = as each recipe says. */
  get planServings() { return Math.min(Math.max(parseInt(this._str('plan_servings', '0'), 10) || 0, 0), 99); }
  setPlanServings(v) { this._set('plan_servings', Math.min(Math.max(v, 0), 99)); }
  get reminders() { return decodeReminders(this._str('reminders', '')); }
  setReminders(times) { this._set('reminders', encodeReminders(times)); }

  get timers() { return this._timers; }
  saveTimers(list) { this._timers = list; this._set('kitchen_timers', encodeTimers(list)); }

  // one-time amount clean-up (decimals -> fractions on saved recipes): done flag, and the exact originals so Undo can restore them
  get amountTidyDone() { return this._bool('amount_tidy_v1_done', false); }
  set amountTidyDone(v) { this._set('amount_tidy_v1_done', v); }
  get amountTidyUndo() { try { return JSON.parse(this._str('amount_tidy_v1_undo', 'null')); } catch { return null; } }
  set amountTidyUndo(v) { this._set('amount_tidy_v1_undo', v == null ? 'null' : JSON.stringify(v)); }

  // ---- keeping the library safe
  /** The last backup somebody made: { at, recipes }; at = 0 when there is none. */
  get lastBackup() { return { at: Number(this._str('backup_at', '0')) || 0, recipes: Number(this._str('backup_recipes', '0')) || 0 }; }
  recordBackup(at, recipes) { this._set('backup_recipes', recipes); this._set('backup_at', at); }
  forgetBackup() { this.recordBackup(0, 0); }
  get lastVersion() { return this._str('last_version', ''); }
  set lastVersion(v) { this._set('last_version', v); }
  get dailyCopyAt() { return Number(this._str('daily_copy_at', '0')) || 0; }
  set dailyCopyAt(v) { this._set('daily_copy_at', v); }
  get tidiedAt() { return Number(this._str('tidied_at', '0')) || 0; }
  set tidiedAt(v) { this._set('tidied_at', v); }
  /** Pictures nothing used at the last tidy; those still unused at the next one are removed. */
  get idlePhotos() { try { return JSON.parse(this._str('idle_photos', '[]')); } catch { return []; } }
  set idlePhotos(v) { this._set('idle_photos', JSON.stringify(v)); }
  /** The number of the last copied web address that was used or put away, so one address is offered once. */
  get copiedSeen() { return Number(this._str('copied_seen', '-1')); }
  set copiedSeen(v) { this._set('copied_seen', v); }
  // ---- what lies about in the kitchen
  /** Slips that were put away: what they were about, and until which day (ISO). The latest two dozen are remembered. */
  get hiddenNotes() { try { return JSON.parse(this._str('hidden_notes', '{}')); } catch { return {}; } }
  hideNote(key, until) { this._set('hidden_notes', JSON.stringify(Object.fromEntries(Object.entries({ ...this.hiddenNotes, [key]: until }).sort((a, b) => (a[1] < b[1] ? 1 : -1)).slice(0, 24)))); }
  isHidden(key, on) { return (this.hiddenNotes[key] ?? '') > on; }
  /** A family photo on the fridge: another one every day, or the one that was pinned there. */
  get fridgePhoto() { return this._bool('fridge_photo', true); }
  setFridgePhoto(v) { this._set('fridge_photo', v); }
  get fridgePinned() { return this._str('fridge_pinned', ''); }
  set fridgePinned(v) { this._set('fridge_pinned', v || ''); }
  /** Name tags on everything in the kitchen, always. */
  get kitchenNames() { return this._bool('kitchen_names', false); }
  setKitchenNames(v) { this._set('kitchen_names', v); }
  /** How this person signs what they send, if they typed it. */
  get senderName() { return this._str('sender_name', ''); }
  set senderName(v) { this._set('sender_name', String(v ?? '').trim().slice(0, 60)); }

  get welcomeSeen() { return this._bool('welcome_seen', false); }
  set welcomeSeen(v) { this._set('welcome_seen', v); }
  get notifAsked() { return this._bool('notif_asked', false); }
  set notifAsked(v) { this._set('notif_asked', v); }
  // Cook Mode voice control: off until the person turns it on; the explanation is shown once, before iOS asks for permission
  get voiceIntroSeen() { return this._bool('voice_intro_seen', false); }
  set voiceIntroSeen(v) { this._set('voice_intro_seen', v); }
  get ttsVoice() { return this._str('tts_voice', ''); }   // identifier of the iPhone voice chosen for reading; '' = best available
  set ttsVoice(v) { this._set('tts_voice', v || ''); }
  get echoCancel() { return this._bool('echo_cancel', true); }   // experimental: play the voice through the app's own audio engine so the microphone can cancel it
  set echoCancel(v) { this._set('echo_cancel', v); }
  get voiceEnabled() { return this._bool('voice_enabled', false); }
  set voiceEnabled(v) { this._set('voice_enabled', v); }
  get sortOrder() { return this._str('sort', 'RECENT'); }
  set sortOrder(v) { this._set('sort', v); }

  glowPlays(page) { return parseInt(this._str('glow_' + page, '0'), 10) || 0; }
  markGlowPlayed(page) { try { this.sp.setItem('glow_' + page, String(this.glowPlays(page) + 1)); } catch { /* ignore */ } }
  resetGlow() {
    try { const ks = []; for (let i = 0; i < this.sp.length; i++) ks.push(this.sp.key(i)); ks.filter((k) => k && k.startsWith('glow_')).forEach((k) => this.sp.removeItem(k)); } catch { /* ignore */ }
    this.welcomeSeen = false;
  }
  exportable() {
    return { theme: this.theme, text_size: this.textSize, glow: String(this.glowGuide), motion: this.motion, keep_awake: String(this.keepAwake), sunday_start: String(this.sundayStart), vibrate: String(this.timerVibrate),
      reminders: encodeReminders(this.reminders), plan_slots: [...this.planSlots].join(','), plan_servings: String(this.planServings),
      fridge_photo: String(this.fridgePhoto), fridge_pinned: this.fridgePinned, kitchen_names: String(this.kitchenNames) };
  }
  restore(m) {
    if (m.theme && ThemeMode.includes(m.theme)) this.setTheme(m.theme);
    if (m.text_size && TextSize[m.text_size]) this.setTextSize(m.text_size);
    if (m.glow != null) this.setGlowGuide(m.glow === 'true');
    if (m.motion && MotionPref.includes(m.motion)) this.setMotion(m.motion);
    if (m.keep_awake != null) this.setKeepAwake(m.keep_awake === 'true');
    if (m.sunday_start != null) this.setSundayStart(m.sunday_start === 'true');
    if (m.vibrate != null) this.setTimerVibrate(m.vibrate === 'true');
    if (m.reminders != null) this.setReminders(decodeReminders(m.reminders));
    if (m.plan_slots != null) this.setPlanSlots(new Set(m.plan_slots.split(',')));
    if (m.plan_servings != null) this.setPlanServings(parseInt(m.plan_servings, 10) || 0);
    if (m.fridge_photo != null) this.setFridgePhoto(m.fridge_photo === 'true');
    if (m.fridge_pinned != null) this.fridgePinned = m.fridge_pinned;
    if (m.kitchen_names != null) this.setKitchenNames(m.kitchen_names === 'true');
  }
}
