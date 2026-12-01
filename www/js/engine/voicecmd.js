// Cook Mode read-aloud helpers that need no device: where the time amounts are in a direction, how to cut a direction into
// displayable pieces for highlighting (the text itself is never changed), and the wake-word command reader.

// ---------- time amounts ("5 minutes", "15-20 minutes", "1 ½ hours", "half an hour") ----------
const AMT = '(?:\\d+(?:[.,]\\d+)?(?:\\s+\\d+\\/\\d+|\\s*[¼½¾⅐-⅞])?|\\d+\\/\\d+|[¼½¾⅐-⅞])';
const UNIT = '(?:seconds?|secs?|minutes?|mins?|hours?|hrs?)';
const TIME_RE = `${AMT}(?:\\s*(?:-|–|—|to|or)\\s*${AMT})?\\s*-?\\s*${UNIT}\\b|\\b(?:half\\s+an?|an?)\\s+(?:hour|minute)\\b`;

/** [{start,end}] of every time amount in a direction (character offsets into the untouched text). */
export function timeSpans(text) {
  const out = [];
  for (const m of String(text ?? '').matchAll(new RegExp(TIME_RE, 'gi'))) out.push({ start: m.index, end: m.index + m[0].length });
  return out;
}

/**
 * Cuts the text into consecutive pieces: { text, time, spoken }. `time` marks a time amount, `spoken` marks the word being read
 * (hl = { start, length } in UTF-16 units, exactly what AVSpeechSynthesizer and Web Speech report). Joining the pieces gives back the text.
 */
export function segments(text, hl = null) {
  const t = String(text ?? '');
  if (!t) return [];
  const spans = timeSpans(t);
  const cuts = new Set([0, t.length]);
  for (const s of spans) { cuts.add(s.start); cuts.add(s.end); }
  let h0 = -1, h1 = -1;
  if (hl && Number.isFinite(hl.start) && hl.length > 0) { h0 = Math.max(0, Math.min(t.length, hl.start)); h1 = Math.max(h0, Math.min(t.length, hl.start + hl.length)); cuts.add(h0); cuts.add(h1); }
  const pts = [...cuts].sort((a, b) => a - b), out = [];
  for (let i = 0; i < pts.length - 1; i++) {
    const a = pts[i], b = pts[i + 1];
    if (b <= a) continue;
    out.push({ text: t.slice(a, b), time: spans.some((s) => a >= s.start && b <= s.end), spoken: h1 > h0 && a >= h0 && b <= h1 });
  }
  return out;
}

// ---------- wake word + commands ----------
export const WAKE_WORD = 'recipe';
export const COMMANDS = [
  { say: ['next', 'step'], cmd: 'next' },
  { say: ['previous', 'step'], cmd: 'previous' },
  { say: ['repeat', 'that'], cmd: 'repeat' },
  { say: ['repeat', 'the', 'step'], cmd: 'repeat' },
  { say: ['stop'], cmd: 'stop' },
];
export const words = (s) => String(s ?? '').toLowerCase().replace(/[’']/g, '').split(/[^a-z0-9]+/).filter(Boolean);

/**
 * Reads the recognizer's running transcript (it grows and is sometimes revised) and returns a command only when "Recipe" was said
 * followed by one of the known phrases. Speech without the wake word is ignored. A wake word that is never followed by a command
 * expires after `windowMs`. Call reset() whenever a new recognition session starts.
 */
export function createCommandParser({ windowMs = 6000 } = {}) {
  let consumed = 0, armedAt = null;
  const prefixOfAny = (rest) => COMMANDS.some((c) => rest.length < c.say.length && rest.every((w, i) => w === c.say[i]));
  const fullMatch = (rest) => COMMANDS.filter((c) => c.say.length <= rest.length && c.say.every((w, i) => w === rest[i])).sort((a, b) => b.say.length - a.say.length)[0] ?? null;
  return {
    reset() { consumed = 0; armedAt = null; },
    /** @returns {string|null} 'next' | 'previous' | 'repeat' | 'stop' */
    feed(transcript, now = Date.now()) {
      const w = words(transcript);
      if (w.length < consumed) consumed = w.length;
      let i = consumed;
      while (i < w.length) {
        if (w[i] !== WAKE_WORD) { armedAt = null; i++; consumed = i; continue; }
        if (armedAt != null && now - armedAt > windowMs) { armedAt = null; i++; consumed = i; continue; }   // waited too long: not a command
        const rest = w.slice(i + 1), hit = fullMatch(rest);
        if (hit) { consumed = i + 1 + hit.say.length; armedAt = null; return hit.cmd; }
        if (prefixOfAny(rest) || rest.length === 0) {                       // "Recipe" (maybe + the start of a phrase): wait for the rest
          if (armedAt == null) armedAt = now;
          consumed = i; return null;
        }
        armedAt = null; i++; consumed = i;                                  // "Recipe" followed by something else: ignore it
      }
      return null;
    },
    /** Drops a wake word that has waited too long (call from a timer while listening). */
    tick(now = Date.now()) { if (armedAt != null && now - armedAt > windowMs) { armedAt = null; consumed += 1; } },
    get armed() { return armedAt != null; },
  };
}
