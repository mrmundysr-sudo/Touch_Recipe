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
export function createReader({ p = plugin(NAME), synth = globalThis.speechSynthesis, Utter = globalThis.SpeechSynthesisUtterance } = {}) {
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
    async speak(text) {
      const my = ++token; ranged = false;
      const t = String(text ?? '');
      if (!t.trim()) { set('idle'); return false; }
      set('speaking');
      try {
        if (p) { await p.speak({ text: t, id: my }); return true; }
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
    listen(p, 'listenState', (e) => emit({ type: 'listening', listening: !!e?.listening, reason: e?.reason, onDevice: e?.onDevice, message: e?.message }), removers);
    listen(p, 'transcript', (e) => emit({ type: 'transcript', text: String(e?.text ?? ''), session: e?.session, final: !!e?.final }), removers);
  }
  const call = async (m, arg) => { if (!p?.[m]) throw new Error('Voice control needs the Touch Recipe app on iPhone.'); return arg === undefined ? p[m]() : p[m](arg); };
  return {
    supported: !!p,
    on(fn) { subs.add(fn); return () => subs.delete(fn); },
    async status() { if (!p?.voiceStatus) return { available: false, permission: 'unsupported', onDevice: false }; try { return await p.voiceStatus(); } catch { return { available: false, permission: 'unsupported', onDevice: false }; } },
    request() { return call('requestVoicePermissions'); },
    start() { return call('startListening'); },
    async stop() { try { await p?.stopListening?.(); } catch { /* ignore */ } },
    openSettings() { return call('openSettings'); },
    dispose() { removers.forEach((r) => r()); removers.length = 0; subs.clear(); },
  };
}
