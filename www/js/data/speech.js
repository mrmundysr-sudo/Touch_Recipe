// Read-aloud and voice control bridge for Cook Mode (iOS). The native plugin `TouchRecipeSpeech` (tools/patch_ios.py) wraps Apple's
// AVSpeechSynthesizer (text-to-speech, on device) and SFSpeechRecognizer (speech recognition). In a plain browser the reader falls back to
// the Web Speech API when it exists; voice control needs the native app and is reported as unavailable otherwise.
import { plugin } from './native.js';
const NAME = 'TouchRecipeSpeech';

function listen(p, event, fn, removers) {
  try { const r = p.addListener(event, fn); Promise.resolve(r).then((h) => h && removers.push(() => h.remove?.())).catch(() => {}); } catch { /* ignore */ }
}

/**
 * Text-to-speech. Events: { type:'state', state:'idle'|'speaking'|'paused' } and { type:'range', start, length } (the word being spoken,
 * in UTF-16 units of the exact string passed to speak()). `rangeSupported` flips to true once a word range really arrives, so the screen can
 * fall back to highlighting the whole step when the voice does not report words.
 */
export function createReader({ p = plugin(NAME), synth = globalThis.speechSynthesis, Utter = globalThis.SpeechSynthesisUtterance, getVoice = () => '' } = {}) {
  const subs = new Set(), removers = [];
  let token = 0, state = 'idle', ranged = false;
  const emit = (e) => subs.forEach((f) => { try { f(e); } catch (err) { console.error(err); } });
  const set = (s) => { if (state !== s) { state = s; emit({ type: 'state', state: s }); } };
  if (p) {
    listen(p, 'speechState', (e) => { if (e?.id !== token) return; set(e.state === 'speaking' || e.state === 'paused' ? e.state : 'idle'); }, removers);
    listen(p, 'speechRange', (e) => { if (e?.id !== token) return; ranged = true; emit({ type: 'range', start: e.location, length: e.length }); }, removers);
  }
  const webOk = !!(synth && Utter);
  return {
    supported: !!p || webOk,
    native: !!p,
    get state() { return state; },
    get rangeSupported() { return ranged; },
    on(fn) { subs.add(fn); return () => subs.delete(fn); },
    /** The voices on this iPhone that suit reading a recipe: { voices:[{id,name,language,quality}], best, hasEnhanced }. */
    async voices() { try { return p?.listVoices ? await p.listVoices() : { voices: [], best: '', hasEnhanced: false }; } catch { return { voices: [], best: '', hasEnhanced: false }; } },
    /** Personal Voice (iOS 17): 'unsupported' | 'notDetermined' | 'authorized' | 'denied'. */
    async personal() { try { return p?.personalVoiceStatus ? ((await p.personalVoiceStatus()).status || 'unsupported') : 'unsupported'; } catch { return 'unsupported'; } },
    async requestPersonal() { try { return p?.requestPersonalVoice ? ((await p.requestPersonalVoice()).status || 'unsupported') : 'unsupported'; } catch { return 'unsupported'; } },
    /** Plays a short sample in a voice without touching the step highlight (id -1 is ignored by the event listeners). */
    async preview(text, voice) { try { if (p) { await p.speak({ text, id: -1, voice: voice || '' }); } } catch { /* ignore */ } },
    async speak(text) {
      const my = ++token; ranged = false;
      const t = String(text ?? '');
      if (!t.trim()) { set('idle'); return false; }
      set('speaking');
      try {
        if (p) { await p.speak({ text: t, id: my, voice: getVoice() || '' }); return true; }
        if (!webOk) { set('idle'); return false; }
        synth.cancel();
        const u = new Utter(t);
        u.onboundary = (e) => { if (my !== token || e.name === 'sentence') return; ranged = true; const len = e.charLength || (/^\S+/.exec(t.slice(e.charIndex))?.[0].length ?? 0); emit({ type: 'range', start: e.charIndex, length: len }); };
        u.onend = u.onerror = () => { if (my === token) set('idle'); };
        synth.speak(u); return true;
      } catch { if (my === token) set('idle'); return false; }
    },
    async pause() { try { if (p) await p.pauseSpeaking(); else synth?.pause(); set('paused'); } catch { /* ignore */ } },
    async resume() { try { if (p) await p.resumeSpeaking(); else synth?.resume(); set('speaking'); } catch { /* ignore */ } },
    async stop() { token++; try { if (p) await p.stopSpeaking(); else synth?.cancel(); } catch { /* ignore */ } set('idle'); },
    dispose() { removers.forEach((r) => r()); removers.length = 0; subs.clear(); },
  };
}

/**
 * Voice control (wake word + commands). Events: { type:'listening', listening, reason?, onDevice?, message? },
 * { type:'transcript', text, session, final } and { type:'error', message }.
 * permission is 'granted' | 'prompt' | 'denied'; available is false when this device cannot recognise speech right now.
 */
export function createVoice({ p = plugin(NAME) } = {}) {
  const subs = new Set(), removers = [];
  const emit = (e) => subs.forEach((f) => { try { f(e); } catch (err) { console.error(err); } });
  if (p) {
    listen(p, 'listenState', (e) => emit({ type: 'listening', listening: !!e?.listening, reason: e?.reason, onDevice: e?.onDevice, echoCancel: e?.echoCancel, headphones: e?.headphones, message: e?.message }), removers);
    listen(p, 'transcript', (e) => emit({ type: 'transcript', text: String(e?.text ?? ''), session: e?.session, final: !!e?.final, segments: Array.isArray(e?.segments) ? e.segments : null }), removers);
    listen(p, 'inputLevel', (e) => emit({ type: 'level', level: Number(e?.level) || 0 }), removers);
    listen(p, 'recognizerNote', (e) => emit({ type: 'note', code: e?.code, domain: e?.domain, message: e?.message, benign: !!e?.benign, onDevice: !!e?.onDevice }), removers);
  }
  const call = async (m, arg) => { if (!p?.[m]) throw new Error('Voice control needs the Touch Recipe app on iPhone.'); return arg === undefined ? p[m]() : p[m](arg); };
  return {
    supported: !!p,
    on(fn) { subs.add(fn); return () => subs.delete(fn); },
    async status() { if (!p?.voiceStatus) return { available: false, permission: 'unsupported', onDevice: false }; try { return await p.voiceStatus(); } catch { return { available: false, permission: 'unsupported', onDevice: false }; } },
    request() { return call('requestVoicePermissions'); },
    /** opts: { echoCancel, retryEcho } */
    start(opts = {}) { return call('startListening', opts); },
    async stop() { try { await p?.stopListening?.(); } catch { /* ignore */ } },
    /** A fresh recognition request right now (new transcript). Resolves false if it could not. */
    async restart() { try { if (!p?.restartListening) return false; await p.restartListening(); return true; } catch { return false; } },
    openSettings() { return call('openSettings'); },
    dispose() { removers.forEach((r) => r()); removers.length = 0; subs.clear(); },
  };
}
