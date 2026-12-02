// A conservative spelling repair for words the picture reader got wrong. The phone's own dictionary says which words are not words and offers guesses;
// a guess is accepted ONLY when it is exactly what an OCR slip looks like: one letter swapped for a look-alike (r/i, o/e, c/e, u/v, ...), one letter lost
// at either end ("peppe" -> "pepper"), or two letters that merge into one ("rn" -> "m"). When several guesses qualify, the one that also appears elsewhere on the
// same page wins; if that does not settle it, the word is left alone. Real words are never touched (so a clipped real word like "butte" is left to the vote).
// Nothing leaves the phone: the check is the system dictionary.

const SWAPS = ['ri', 'il', 'oe', 'oa', 'ce', 'nh', 'uv', 'yv', 'ft', 'lt', 'eo', 'ec', 'ao', 'li', 'ir', 'hn', 'vu', 'vy', 'tf', 'tl', 'mn', 'nm', 'ij', 'ji', 'gq', 'qg', 'sz', 'zs', 'bh', 'hb'];
const SWAP = new Set(SWAPS);
const MERGES = [['rn', 'm'], ['cl', 'd'], ['vv', 'w'], ['ii', 'u'], ['li', 'h']];

/** True when `good` is `bad` with one OCR-type slip. Both lower case. */
export function ocrSlip(bad, good) {
  if (bad === good) return false;
  if (good.length === bad.length + 1 && (good.startsWith(bad) || good.endsWith(bad))) return true;                      // a letter lost at the end or the start
  if (good.length === bad.length) {
    let k = -1;
    for (let i = 0; i < bad.length; i++) if (bad[i] !== good[i]) { if (k >= 0) return false; k = i; }
    return k >= 0 && SWAP.has(bad[k] + good[k]);
  }
  for (const [two, one] of MERGES) { if (bad.includes(two) && bad.replace(two, one) === good) return true; if (good.includes(two) && good.replace(two, one) === bad) return true; }
  return false;
}

const matchCase = (orig, fix) => (orig === orig.toUpperCase() && orig.length > 1 ? fix.toUpperCase() : orig[0] === orig[0].toUpperCase() ? fix[0].toUpperCase() + fix.slice(1) : fix);
const core = (token) => /^([^A-Za-z]*)([A-Za-z]{4,})([^A-Za-z]*)$/.exec(token);

/**
 * @param lines    merged lines { text, words:[{text,box}] }
 * @param check    async (words[]) => [{ bad: boolean, guesses: string[] }] (the phone's dictionary)
 * @param pageWords lower-case words seen anywhere on the page, from every read (used to break ties)
 * @returns { lines, fixes: [{ from, to }] }
 */
export async function spellFixLines(lines, check, pageWords = new Set()) {
  const cores = new Set();
  for (const l of lines) for (const w of l.words || []) { const m = core(w.text); if (m && !/[A-Z].*[a-z].*[A-Z]/.test(m[2])) cores.add(m[2]); }
  const list = [...cores];
  if (!list.length) return { lines, fixes: [] };
  const res = await check(list);
  const fix = new Map();
  list.forEach((w, i) => {
    const r = res && res[i]; if (!r || !r.bad || !Array.isArray(r.guesses)) return;
    const low = w.toLowerCase();
    const ok = [...new Set(r.guesses.map((g) => String(g).toLowerCase()).filter((g) => /^[a-z]+$/.test(g) && ocrSlip(low, g)))];
    const onPage = ok.filter((g) => pageWords.has(g));
    const pick = onPage.length === 1 ? onPage[0] : (!onPage.length && ok.length === 1 ? ok[0] : null);
    if (pick) fix.set(w, pick);
  });
  if (!fix.size) return { lines, fixes: [] };
  const fixes = [];
  const out = lines.map((l) => {
    let changed = false;
    const words = (l.words || []).map((w) => { const m = core(w.text); const to = m && fix.get(m[2]); if (!to) return w; changed = true; const nt = m[1] + matchCase(m[2], to) + m[3]; fixes.push({ from: w.text, to: nt }); return { ...w, text: nt }; });
    if (!changed) return l;
    return { ...l, words, text: words.map((w) => w.text).join(' '), alt: l.alt || { source: l.source, text: l.text, conf: l.conf, line: null }, spelled: true };
  });
  return { lines: out, fixes };
}

/** Lower-case words of every read, for tie-breaking. */
export function pageWordSet(reads) {
  const s = new Set();
  for (const r of reads) for (const l of r.lines || []) for (const w of l.words || []) { const m = core(w.text); if (m) s.add(m[2].toLowerCase()); }
  return s;
}
