// Cook Mode read-aloud helpers that need no device: where the time amounts are in a direction, how to cut a direction into
// displayable pieces for highlighting (the text itself is never changed), and the wake-word command reader.

// ---------- time amounts ("5 minutes", "15-20 minutes", "1 ½ hours", "half an hour") ----------
const AMT = '(?:\\d+(?:[.,]\\d+)?(?:\\s+\\d+\\/\\d+|\\s*[¼½¾⅐-⅞])?|\\d+\\/\\d+|[¼½¾⅐-⅞])';
const UNIT = '(?:seconds?|secs?|minutes?|mins?|hours?|hrs?)';
const TIME_RE = `${AMT}(?:\\s*(?:-|–|—|to|or)\\s*${AMT})?\\s*-?\\s*${UNIT}\\b|\\b(?:half\\s+an?|an?)\\s+(?:hour|minute)\\b`;

/**
 * [{start,end,keep}] of every time amount in a direction (character offsets into the untouched text). A number stays on one line with its "minutes";
 * only "15 to 20 minutes" may end after "to": what comes after that begins at `keep`.
 */
export function timeSpans(text) {
  const out = [];
  for (const m of String(text ?? '').matchAll(new RegExp(TIME_RE, 'gi'))) out.push({ start: m.index, end: m.index + m[0].length, keep: m.index + (/^.*\s(?:to|or|-|–|—)\s/i.exec(m[0])?.[0].length ?? 0) });
  return out;
}

/**
 * Cuts the text into consecutive pieces: { text, time, keep, spoken }. `time` marks a time amount (`keep`: on one line), `spoken` marks the word being read
 * (hl = { start, length } in UTF-16 units, exactly what AVSpeechSynthesizer and Web Speech report). Joining the pieces gives back the text.
 */
export function segments(text, hl = null) {
  const t = String(text ?? '');
  if (!t) return [];
  const spans = timeSpans(t);
  const cuts = new Set([0, t.length]);
  for (const s of spans) { cuts.add(s.start); if (s.keep > s.start) { cuts.add(s.keep - 1); cuts.add(s.keep); } cuts.add(s.end); }
  let h0 = -1, h1 = -1;
  if (hl && Number.isFinite(hl.start) && hl.length > 0) { h0 = Math.max(0, Math.min(t.length, hl.start)); h1 = Math.max(h0, Math.min(t.length, hl.start + hl.length)); cuts.add(h0); cuts.add(h1); }
  const pts = [...cuts].sort((a, b) => a - b), out = [];
  for (let i = 0; i < pts.length - 1; i++) {
    const a = pts[i], b = pts[i + 1];
    if (b <= a) continue;
    out.push({ text: t.slice(a, b), time: spans.some((s) => a >= s.start && b <= s.end), keep: spans.some((s) => (a >= s.keep && b <= s.end) || (a >= s.start && b < s.keep)), spoken: h1 > h0 && a >= h0 && b <= h1 });
  }
  return out;
}

// ---------- wake word + commands ----------
export const WAKE_WORD = 'recipe';
// Each command is a phrase; every word may be heard a few ways (recognizers write "steps", "recipes", ...).
const ALIASES = {
  next: ['next', 'nex'], step: ['step', 'steps', 'stepp', 'stap'], previous: ['previous', 'previews', 'preview', 'prior'],
  repeat: ['repeat', 'repeated', 'repeats', 'repeating'], that: ['that', 'it'], the: ['the', 'this'], stop: ['stop', 'stopped', 'stops'],
};
export const COMMANDS = [
  { say: ['next', 'step'], cmd: 'next', label: 'Next step' },
  { say: ['previous', 'step'], cmd: 'previous', label: 'Previous step' },
  { say: ['repeat', 'that'], cmd: 'repeat', label: 'Repeat' },
  { say: ['repeat', 'the', 'step'], cmd: 'repeat', label: 'Repeat' },
  { say: ['stop'], cmd: 'stop', label: 'Stop' },
];
export const commandLabel = (cmd) => COMMANDS.find((c) => c.cmd === cmd)?.label ?? cmd;
export const words = (s) => String(s ?? '').toLowerCase().replace(/[’']/g, '').split(/[^a-z0-9]+/).filter(Boolean);
const lev = (a, b) => { const d = Array.from({ length: a.length + 1 }, (_, i) => [i, ...Array(b.length).fill(0)]); for (let j = 1; j <= b.length; j++) d[0][j] = j; for (let i = 1; i <= a.length; i++) for (let j = 1; j <= b.length; j++) d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1)); return d[a.length][b.length]; };
/** "Recipe", plus the ways speech recognition commonly writes it: recipes, receipe, recipie, resipe, receipt. */
export const isWake = (w) => w === WAKE_WORD || w === 'receipt' || (w.length >= 5 && w.length <= 8 && lev(w, WAKE_WORD) <= 1);
const same = (heard, want) => heard === want || (ALIASES[want] ?? []).includes(heard);
const matchWords = (rest, c) => c.say.length <= rest.length && c.say.every((w, k) => same(rest[k], w));
const isPrefix = (rest, c) => rest.length < c.say.length && rest.every((w, k) => same(w, c.say[k]));

/**
 * Reads the recognizer's running transcript and finds "Recipe" followed by a command.
 *  - A command is never returned unless the wake word came first.
 *  - Each spoken command fires once. What has been handled is remembered by *position*: the audio time of the last command word when
 *    the recognizer supplies word timings (segments: [{t, ts}]), else the word number. Audio time does not move when the recognizer
 *    drops words from the front of a long transcript or rewrites earlier words, which a word count does.
 *  - "Recipe" heard alone (or with the start of a phrase) is *armed*: the next words, even in a new recognition session after a
 *    pause, complete it. An armed wake word that gets no command expires after `windowMs`.
 *  - newSession() is called when native starts a fresh recognition request; an armed wake word survives it.
 * feed() returns { command, event, heard }: event is 'command' | 'armed' | 'rejected' | null (only on a change, so feedback is shown once).
 */
export function createCommandParser({ windowMs = 8000 } = {}) {
  let base = [], floorPos = -Infinity, armedAt = null, armKey = null, rejectedKey = null, last = [], armIdx = null;
  const out = (command, event, heard = '') => ({ command, event, heard });
  const tokensOf = (transcript, segs) => {
    if (Array.isArray(segs) && segs.length) { const t = []; for (const sg of segs) for (const w of words(sg.t)) t.push({ w, pos: Number(sg.ts) || 0 }); if (t.length) return t; }
    return words(transcript).map((w, i) => ({ w, pos: i }));
  };
  const keyOf = (tok) => String(Math.round(tok.pos * 2));
  const text = (toks) => toks.map((t) => t.w).join(' ');
  return {
    reset() { base = []; floorPos = -Infinity; armedAt = null; armKey = null; rejectedKey = null; last = []; armIdx = null; },
    /** A new recognition request started: keep an armed "Recipe" (and anything said after it), forget everything else. */
    newSession() {
      base = armIdx != null && armedAt != null ? last.slice(armIdx).map((t, k) => ({ w: t.w, pos: -1000 + k })) : [];   // positions before the new request's own
      floorPos = -Infinity; armIdx = base.length ? 0 : null; rejectedKey = null; last = base.slice();
      if (base.length) armKey = keyOf(base[0]); else { armedAt = null; armKey = null; }   // same arm: its timer keeps running and it is not announced twice
    },
    feed(transcript, now = Date.now(), segs = null) {
      const w = base.concat(tokensOf(transcript, segs));
      last = w;
      if (!(segs && segs.length) && Number.isFinite(floorPos) && floorPos > w.length - 1) floorPos = w.length - 1;   // word-number positions only: a shorter transcript pulls the marker back
      let pending = null, rejected = null;
      for (let i = 0; i < w.length; i++) {
        if (w[i].pos <= floorPos || !isWake(w[i].w)) continue;
        const rest = w.slice(i + 1).map((t) => t.w);
        if (armedAt != null && armKey === keyOf(w[i]) && now - armedAt > windowMs) { floorPos = w[i].pos; armedAt = null; armKey = null; armIdx = null; continue; }   // this "Recipe" waited too long
        const hit = COMMANDS.filter((c) => matchWords(rest, c)).sort((a, b) => b.say.length - a.say.length)[0];
        if (hit) { const endTok = w[i + hit.say.length]; floorPos = endTok.pos; armedAt = null; armKey = null; armIdx = null; rejectedKey = null; return out(hit.cmd, 'command', text(w.slice(i, i + 1 + hit.say.length))); }
        if (rest.length === 0 || COMMANDS.some((c) => isPrefix(rest, c))) { if (pending == null) pending = i; }
        else if (rejected == null) rejected = { i, key: rest[0] };
        // anything else after "Recipe": not for us; keep looking for a later wake word
      }
      if (pending != null) {
        const key = keyOf(w[pending]);
        armIdx = pending;
        if (armKey !== key) { armKey = key; armedAt = now; rejectedKey = null; return out(null, 'armed', text(w.slice(pending))); }
        if (now - armedAt > windowMs) { floorPos = w[pending].pos; armedAt = null; armKey = null; armIdx = null; }
        return out(null, null, text(w.slice(pending)));
      }
      armedAt = null; armKey = null; armIdx = null;
      if (rejected && rejected.key !== rejectedKey) { rejectedKey = rejected.key; return out(null, 'rejected', 'recipe ' + rejected.key); }
      return out(null, null, '');
    },
    /** Drops a wake word that has waited too long. Returns true when it just expired (so the screen can say so). */
    tick(now = Date.now()) {
      if (armedAt != null && now - armedAt > windowMs) { if (armIdx != null && last[armIdx]) floorPos = last[armIdx].pos; armedAt = null; armKey = null; armIdx = null; return true; }
      return false;
    },
    get armed() { return armedAt != null; },
    /** Number of words in the transcript being read (so the screen can restart recognition before it gets long). */
    get size() { return last.length; },
  };
}
