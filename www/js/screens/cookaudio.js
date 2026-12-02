// Cook Mode read-aloud + optional voice control. Owns the speech/voice state; cook.js draws it and supplies the step navigation.
// Nothing here runs until the person taps Play or the microphone, and the microphone is only ever on while this screen is alive,
// the app is in the foreground and the toggle is on. What the recognizer heard is shown on screen as feedback and kept in memory only.
import { dialog } from '../ui/widgets.js';
import { h } from '../ui/dom.js';
import { createReader, createVoice } from '../data/speech.js';
import { createCommandParser, commandLabel } from '../engine/voicecmd.js';
import { speakable, stripEcho } from '../engine/speakable.js';

export const VOICE_INTRO = 'Voice control lets you say ‘Recipe’ to give cooking commands such as ‘next step’ or ‘repeat that.’ Touch Recipe listens only while Cook Mode is open and voice control is enabled. You can turn it off at any time.';
const NETWORK_NOTE = 'If on-device recognition is not available on this iPhone, Apple may send what you say to Apple’s speech service to be recognised; the screen shows when that is happening.';
const SAMPLE = 'Soften the onions for five minutes, then set them aside to cool.';

/**
 * @param prefs     voiceIntroSeen / voiceEnabled / ttsVoice
 * @param stepText  () => the displayed text of the current step (read exactly as shown)
 * @param actions   { next(), previous() } the screen's own navigation; each returns 'moved' | 'same' | 'finish' and calls stepChanged() itself when it moved
 * @param onChange  () => redraw the controls;  @param onRange () => repaint just the step text;  @param onDiag () => repaint just the voice feedback line
 */
export function createCookAudio({ prefs, stepText, actions, onChange, onRange, onDiag = () => {}, reader = createReader({ getVoice: () => prefs.ttsVoice }), voice = createVoice(), doc = globalThis.document, now = () => Date.now(), setTimer = setTimeout, clearTimer = clearTimeout }) {
  const parser = createCommandParser();
  const s = { reading: false, speech: 'idle', range: null, voiceOn: false, listening: false, onDevice: null, message: null, alive: true, wantResume: false,
    // voice feedback (memory only): what was heard, what the app is doing with it, input level, the last recognizer problem
    heard: '', status: null, statusKind: 'idle', level: 0, note: null, session: null, words: 0, restarts: 0, commands: 0, echo: null, headphones: false, spoken: null, echoRemoved: 0 };
  let lastCmdAt = 0, lastLevelAt = 0, stallTries = 0, restarting = false, lastResetAt = 0, lastSpeechAt = 0, lastText = '', speechEndedAt = 0;   // lastLevelAt: 0 until the microphone reports a level
  const COOLDOWN_MS = 1000, MAX_WORDS = 40, STALL_MS = 3500, QUIET_MS = 1000;
  // recognition is swapped for a fresh request every 10 s while quiet (no gap: the new request is already hearing before the old one closes);
  // if someone keeps talking, or the phone keeps reading aloud, it waits for a quiet moment but never longer than twice the interval
  const periodic = () => globalThis.__TR_PERIODIC_MS || 10000;
  const change = () => { if (s.alive) onChange(); };
  let tickTimer = null, statusTimer = null;

  const setStatus = (text, kind, ms = 0) => {
    s.status = text; s.statusKind = kind; clearTimer(statusTimer);
    if (ms) statusTimer = setTimer(() => { if (s.alive) { s.status = s.voiceOn && parser.armed ? 'Heard “Recipe” — say a command…' : null; s.statusKind = parser.armed ? 'armed' : 'idle'; onDiag(); } }, ms);
    onDiag();
  };

  const offReader = reader.on((e) => {
    if (!s.alive) return;
    if (e.type === 'state') { s.speech = e.state; if (e.state === 'idle') { s.range = null; speechEndedAt = now(); } change(); }
    else if (e.type === 'range') { s.range = s.spoken ? s.spoken.toOriginal(e.start, e.length) : { start: e.start, length: e.length }; onRange(); }   // the voice reports positions in what it says; the highlight is drawn on what is shown
  });

  async function read() {
    s.reading = true; s.range = null; s.message = null;
    if (!reader.supported) { s.reading = false; s.message = 'Reading aloud is not available on this device.'; return change(); }
    // the voice is given the text cleaned for speaking (1/2 cup -> half a cup, 350°F -> 350 degrees Fahrenheit); the screen keeps the text as written
    s.spoken = speakable(stepText());
    const ok = await reader.speak(s.spoken.text);
    if (!ok && s.alive) { s.message = 'Could not read this step aloud.'; change(); }
  }
  const api = {
    get state() { return s; },
    get supported() { return reader.supported; },
    get voiceSupported() { return voice.supported; },
    get canChooseVoice() { return reader.native; },
    /** The word range to highlight, or null; the whole step is highlighted while speaking when the voice reports no words. */
    get wordRange() { return s.speech === 'speaking' || s.speech === 'paused' ? s.range : null; },
    get stepHighlighted() { return s.speech !== 'idle'; },
    playPause() {
      if (s.speech === 'speaking') return reader.pause();
      if (s.speech === 'paused') return reader.resume();
      return read();
    },
    repeat() { return read(); },
    /** Stop speaking and stop reading steps on navigation until Play/Repeat or a voice command starts it again. */
    async stop() { s.reading = false; await reader.stop(); },
    /** The screen moved to another step: silence the old one, read the new one if reading is on. */
    stepChanged() { reader.stop().then(() => { if (s.alive && s.reading) read(); }); },

    // ----- voice choice -----
    async chooseVoice() {
      const info = await reader.voices(); const pv = await reader.personal();
      if (!s.alive) return;
      if (!info.voices.length) return dialog({ title: 'Reading voice', text: 'No other voices are available to choose on this device.', confirm: 'OK', noCancel: true });
      let chooser = null;
      let picked = prefs.ttsVoice || '';
      const QUALITY = { standard: 'Standard', enhanced: 'Enhanced', premium: 'Premium', personal: 'Your Personal Voice' };
      const rows = [{ id: '', name: 'Automatic', detail: 'Best voice installed on this iPhone' }, ...info.voices.map((v) => ({ id: v.id, name: v.name, detail: `${QUALITY[v.quality] || 'Standard'} · ${v.language}` }))];
      const list = h('div', { role: 'radiogroup', 'aria-label': 'Reading voice', 'data-testid': 'voice-list', style: 'display:flex;flex-direction:column;gap:6px;max-height:48vh;overflow:auto' });
      const draw = () => list.replaceChildren(...rows.map((r) => h('div', { class: 'tr-voice-row' },
        h('button', { type: 'button', class: `tr-voice-pick${picked === r.id ? ' on' : ''}`, role: 'radio', 'aria-checked': String(picked === r.id), 'data-testid': `voice-pick:${r.id || 'auto'}`, onclick: () => { picked = r.id; draw(); } },
          h('strong', null, r.name), h('span', null, r.detail)),
        h('button', { type: 'button', class: 'text-btn', 'aria-label': `Preview ${r.name}`, 'data-testid': `voice-preview:${r.id || 'auto'}`, onclick: async () => { await reader.stop(); reader.preview(SAMPLE, r.id || info.best); } }, 'Preview'))));
      draw();
      let echo = prefs.echoCancel; const echoBtn = h('button', { type: 'button', class: 'tr-voice-pick', role: 'switch', 'data-testid': 'echo-toggle', onclick: () => { echo = !echo; drawEcho(); } });
      const drawEcho = () => { echoBtn.className = `tr-voice-pick${echo ? ' on' : ''}`; echoBtn.setAttribute('aria-checked', String(echo)); echoBtn.replaceChildren(h('strong', null, `Cancel echo while listening (experimental): ${echo ? 'on' : 'off'}`), h('span', null, 'Plays the voice through the app so the microphone can ignore it. The voice may sound a little processed. Only applies while voice control is on.')); };
      drawEcho();
      // Personal Voice (iOS 17): a voice made in Settings > Accessibility > Personal Voice; iOS asks permission before an app can use it
      const havePersonal = info.voices.some((v) => v.quality === 'personal');
      const personalBlock = pv === 'notDetermined'
        ? h('button', { type: 'button', class: 'text-btn tr-voice-btn', 'data-testid': 'personal-use', onclick: () => dialog({ title: 'Personal Voice', text: 'Personal Voice lets Touch Recipe read recipes in a voice you made in iPhone Settings. iOS will ask for your permission. The voice stays on this iPhone.', confirm: 'Continue', cancel: 'Not now', onConfirm: async () => { if (chooser) chooser.close(); await reader.requestPersonal(); api.chooseVoice(); } }) }, 'Use my Personal Voice…')
        : pv === 'denied' ? h('p', { class: 'tr-voice-hint' }, 'Personal Voice access is off for Touch Recipe. You can allow it in Settings > Touch Recipe.')
        : pv === 'authorized' && !havePersonal ? h('p', { class: 'tr-voice-hint' }, 'No Personal Voice found yet. Create one in Settings > Accessibility > Personal Voice.') : null;
      const content = h('div', null, list, personalBlock, echoBtn, !info.hasEnhanced ? h('p', { class: 'tr-voice-hint' }, 'For a more natural voice, download an Enhanced or Premium voice in Settings > Accessibility > Spoken Content > Voices. It will appear here. Available voices differ between iPhones.') : null);
      chooser = dialog({ title: 'Reading voice', content, confirm: 'Use this voice', cancel: 'Cancel', onConfirm: () => { reader.stop(); prefs.ttsVoice = picked; const changed = echo !== prefs.echoCancel; prefs.echoCancel = echo; change(); if (changed && s.voiceOn) { voice.stop().then(() => startVoice(true, echo)); } }, onCancel: () => { reader.stop(); } });
    },

    // ----- voice control -----
    async toggleVoice() {
      if (s.voiceOn) return disableVoice();
      s.message = null;
      if (!voice.supported) return info('Voice control needs the Touch Recipe app on iPhone.');
      const st = await voice.status();
      if (!st.available) return info('Speech recognition is not available on this device right now. You can still use every button on this screen.');
      s.onDevice = st.onDevice;
      if (st.permission === 'denied') return denied();
      if (st.permission === 'granted') return startVoice();
      if (prefs.voiceIntroSeen) return askPermission();
      dialog({ title: 'Voice control', text: VOICE_INTRO + `\n${NETWORK_NOTE}`, confirm: 'Continue', cancel: 'Not now',
        onConfirm: () => { prefs.voiceIntroSeen = true; askPermission(); }, onCancel: () => { /* stays off */ } });
    },
    /** On entering Cook Mode: if the person left voice control on, quietly turn it back on (never prompts). */
    async resumeIfEnabled() {
      if (!prefs.voiceEnabled || !voice.supported) return;
      const st = await voice.status();
      if (!s.alive) return;
      if (st.available && st.permission === 'granted') await startVoice(true); else prefs.voiceEnabled = false;
    },
    dismissMessage() { s.message = null; change(); },
    /** Leaving Cook Mode: silence everything and release the microphone. */
    destroy() {
      if (!s.alive) return;
      s.alive = false; s.voiceOn = false; s.listening = false;
      clearInterval(tickTimer); clearTimer(statusTimer); doc?.removeEventListener?.('visibilitychange', onVisibility);
      offReader(); offVoice();
      reader.stop().finally(() => reader.dispose?.());
      voice.stop().finally(() => voice.dispose?.());
    },
  };

  function info(text) { dialog({ title: 'Voice control', text, confirm: 'OK', noCancel: true }); }
  function denied() {
    dialog({ title: 'Voice control is blocked', text: 'Touch Recipe needs access to the microphone and to speech recognition for voice control. You can allow both in Settings > Touch Recipe. The buttons on this screen keep working.', confirm: 'Open Settings', cancel: 'Not now', onConfirm: () => { voice.openSettings().catch(() => {}); } });
  }
  async function askPermission() {
    let r; try { r = await voice.request(); } catch (e) { return info(e.message || 'Permission could not be requested.'); }
    if (!s.alive) return;
    if (r?.permission === 'granted') return startVoice();
    if (r?.permission === 'denied') return denied();
    change();
  }
  async function startVoice(quiet = false, retry = false) {
    try {
      parser.reset(); s.heard = ''; s.note = null; s.session = null; const r = await voice.start({ echoCancel: prefs.echoCancel, retryEcho: !!retry });
      if (!s.alive) { voice.stop(); return; }
      s.voiceOn = true; s.listening = true; s.onDevice = r?.onDevice ?? s.onDevice; s.echo = r?.echoCancel ?? null; s.headphones = !!r?.headphones; prefs.voiceEnabled = true; s.message = null;
      if (r?.echoCrashed && prefs.echoCancel) { prefs.echoCancel = false; s.note = 'Echo cancellation was switched off after the app stopped during it. You can try it again under Voice.'; }
      s.status = null; s.statusKind = 'idle';
      lastLevelAt = 0; stallTries = 0; lastCmdAt = 0; lastResetAt = now(); lastSpeechAt = 0; lastText = ''; s.words = 0; s.restarts = 0; s.commands = 0;
      clearInterval(tickTimer); tickTimer = setInterval(watch, 500);
      doc?.addEventListener?.('visibilitychange', onVisibility);
      change();
    } catch (e) {
      s.voiceOn = false; s.listening = false; prefs.voiceEnabled = false; change();
      if (!quiet) info(e?.message || 'Voice control could not start.');
    }
  }
  async function disableVoice() {
    s.voiceOn = false; s.listening = false; prefs.voiceEnabled = false; s.wantResume = false; s.heard = ''; s.status = null; s.note = null;
    clearInterval(tickTimer); doc?.removeEventListener?.('visibilitychange', onVisibility);
    await voice.stop(); change();
  }
  // App sent to the background: the native side already stops the microphone; do the same here and come back when visible.
  function onVisibility() {
    if (!s.alive || !s.voiceOn) return;
    if (doc.visibilityState === 'hidden') { s.listening = false; s.wantResume = true; voice.stop(); change(); }
    else if (s.wantResume) { s.wantResume = false; parser.reset(); voice.start().then((r) => { if (s.alive && s.voiceOn) { s.listening = true; s.onDevice = r?.onDevice ?? s.onDevice; change(); } }).catch(() => { disableVoice(); s.message = 'Voice control turned off because the microphone could not restart.'; change(); }); }
  }
  const offVoice = voice.on((e) => {
    if (!s.alive) return;
    if (e.type === 'listening') {
      if (e.listening) { s.listening = true; s.message = null; if (e.onDevice != null) s.onDevice = e.onDevice; if (e.echoCancel != null) s.echo = e.echoCancel; if (e.headphones != null) s.headphones = !!e.headphones; }   // NOT reset here: an armed "Recipe" survives a recognition restart
      else {
        s.listening = false;
        if (e.reason === 'error') { s.voiceOn = false; prefs.voiceEnabled = false; s.message = e.message || 'Voice control stopped because speech recognition failed. Tap the microphone to try again.'; }
        else if (e.reason === 'background') s.wantResume = s.voiceOn;
        else if (e.reason === 'interrupted') s.message = 'Voice control paused (another app or call is using the microphone). It resumes automatically when that ends.';
      }
      change();
    } else if (e.type === 'transcript' && s.voiceOn) {
      if (e.session !== s.session) { s.session = e.session; parser.newSession(); }
      // while the phone is reading, its own voice reaches the microphone: runs of the words it is saying are not the person
      let text = e.text, segs = e.segments;
      if (s.spoken && (s.speech !== 'idle' || now() - speechEndedAt < 2500)) {
        const toks = Array.isArray(segs) && segs.length ? segs : text.trim().split(/\s+/).filter(Boolean).map((t) => ({ t }));
        const r0 = stripEcho(toks, s.spoken.text);
        if (r0.removed) { s.echoRemoved += r0.removed; if (Array.isArray(segs) && segs.length) segs = r0.kept; text = r0.kept.map((x) => x.t).join(' '); }
      }
      if (text !== lastText) { lastText = text; lastSpeechAt = now(); }
      const words = text.trim().split(/\s+/).filter(Boolean);
      s.heard = words.length ? words.slice(-9).join(' ') : (e.text.trim() ? '(the phone’s own voice)' : '');
      const r = parser.feed(text, now(), segs);
      s.words = parser.size;
      if (r.event === 'command') {
        if (now() - lastCmdAt < COOLDOWN_MS) setStatus('Ignored a repeat command', 'warn', 1500);   // one spoken command can never run twice in a row
        else { lastCmdAt = now(); s.commands++; setStatus(`✓ ${commandLabel(r.command)}`, 'ok', 2500); command(r.command); recycle('command'); }
      }
      else if (r.event === 'armed') setStatus('Heard “Recipe” — say a command…', 'armed');
      else if (r.event === 'rejected') setStatus(`Didn’t understand “${r.heard}” — try “Recipe, next step”`, 'warn', 3500);
      else { if (parser.size > MAX_WORDS) recycle('long'); onDiag(); }   // a long transcript is restarted (never while "Recipe" is waiting for its command)
    } else if (e.type === 'level') { s.level = e.level; lastLevelAt = now(); stallTries = 0; if (e.level > 0.25) lastSpeechAt = now(); onDiag(); }
    else if (e.type === 'note') { if (!e.benign) { s.note = `Recognizer: ${e.message || e.domain} (${e.code})`; onDiag(); } }
  });
  /** Starts a new recognition request (empty transcript). Never while a wake word is waiting for its command, unless forced. */
  async function recycle(why, force = false) {
    if (restarting || !s.alive || !s.voiceOn || !s.listening) return;
    if (parser.armed && !force) return;
    restarting = true;
    try { const ok = await voice.restart(); if (ok) { s.restarts++; s.words = 0; lastResetAt = now(); lastText = ''; if (why === 'stalled') { s.note = 'Microphone stalled; recognition was restarted.'; lastLevelAt = stallTries < 3 ? now() : 0; stallTries++; } } } finally { restarting = false; }
    onDiag();
  }
  // every half second: expire an unanswered "Recipe", and restart recognition if the microphone stopped delivering audio
  function watch() {
    if (parser.tick(now())) setStatus('“Recipe” timed out — say it again', 'warn', 3000);
    if (s.listening && lastLevelAt && now() - lastLevelAt > STALL_MS) { lastLevelAt = now(); recycle('stalled', true); return; }
    if (s.listening && !parser.armed && !restarting) {
      const since = now() - lastResetAt;
      if (since >= periodic() && (now() - lastSpeechAt >= QUIET_MS || since >= 2 * periodic())) recycle('periodic');
    }   // audio levels arrive 4 times a second; silence here means the engine stopped
  }
  function command(cmd) {
    if (cmd === 'stop') return api.stop();
    if (cmd === 'repeat') return read();
    s.reading = true;                                 // a voice command always reads the step it lands on
    const r = cmd === 'next' ? actions.next() : actions.previous();   // 'moved' (the screen reads it), 'same' (already first step) or 'finish' (last step: the finish prompt)
    if (r === 'same') read();
  }
  return api;
}
