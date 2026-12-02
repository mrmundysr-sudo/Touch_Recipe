// Screen-recording import: merge the two text reads of one frame (the picture as it is, and a CLAHE contrast-enhanced copy).
// Both reads are made for every frame. Lines are matched by where they sit on the page (CLAHE changes pixel values but does not
// move anything), the higher-confidence read wins per line, and any disagreement about a quantity, fraction or unit is flagged
// so the person is asked to check it, whatever the scores say. Pure logic: no DOM, no native calls.
//
// A read is { lines: [{ text, conf, box:{x,y,w,h}, words:[{ text, box }] }] } with boxes normalised 0-1, origin top-left.

const FRACTIONS = { '¼': '1/4', '½': '1/2', '¾': '3/4', '⅓': '1/3', '⅔': '2/3', '⅕': '1/5', '⅛': '1/8', '⅜': '3/8', '⅝': '5/8', '⅞': '7/8' };
const FRACTION_RE = /[¼½¾⅓⅔⅕⅛⅜⅝⅞]/g;
const UNITS = {
  cup: 'cup', cups: 'cup', tbsp: 'tbsp', tbs: 'tbsp', tablespoon: 'tbsp', tablespoons: 'tbsp', tsp: 'tsp', teaspoon: 'tsp', teaspoons: 'tsp',
  oz: 'oz', ounce: 'oz', ounces: 'oz', lb: 'lb', lbs: 'lb', pound: 'lb', pounds: 'lb', g: 'g', gram: 'g', grams: 'g', kg: 'kg',
  ml: 'ml', l: 'l', liter: 'l', litre: 'l', pinch: 'pinch', clove: 'clove', cloves: 'clove', stick: 'stick', sticks: 'stick', can: 'can', cans: 'can',
};

/** Spaces vulgar fractions out ("1½" becomes "1 1/2") so they compare with typed fractions. */
export const spellFractions = (t) => String(t || '').replace(FRACTION_RE, (m) => ` ${FRACTIONS[m]} `);

/** The numbers and units a line states, as a sorted token list. Two reads that differ here disagree about an amount. */
export function quantityTokens(text) {
  const t = spellFractions(text).replace(/(\d),(\d)/g, '$1.$2');
  const out = [];
  for (const m of t.matchAll(/\d+(?:\.\d+)?(?:\/\d+)?|[A-Za-z]+/g)) {
    const w = m[0];
    if (/^\d/.test(w)) out.push(w);
    else { const u = UNITS[w.toLowerCase()]; if (u) out.push(u); }
  }
  return out.sort();
}
export const quantitySignature = (text) => quantityTokens(text).join(' ');
export const hasQuantity = (text) => /\d|[¼½¾⅓⅔⅕⅛⅜⅝⅞]/.test(String(text || ''));

/** Lower-case letters and digits only: the form two reads of one line are compared in. */
export const normalizeText = (text) => spellFractions(text).toLowerCase().replace(/[^a-z0-9À-ɏ]+/g, ' ').replace(/\s+/g, ' ').trim();

const area = (b) => Math.max(0, b.w) * Math.max(0, b.h);
function overlapRatio(a, b) {
  const x1 = Math.max(a.x, b.x), y1 = Math.max(a.y, b.y), x2 = Math.min(a.x + a.w, b.x + b.w), y2 = Math.min(a.y + a.h, b.y + b.h);
  const inter = Math.max(0, x2 - x1) * Math.max(0, y2 - y1);
  const m = Math.min(area(a), area(b));
  return m > 0 ? inter / m : 0;
}
const confOf = (l) => (typeof l.conf === 'number' && !Number.isNaN(l.conf) ? l.conf : 0.5);
function sideScore(lines) {
  let n = 0, s = 0;
  for (const l of lines) { const c = Math.max(1, (l.text || '').length); n += c; s += confOf(l) * c; }
  return n ? s / n : 0;
}
const sideText = (lines) => lines.map((l) => l.text).join(' ').trim();
const byPosition = (a, b) => (a.box.y - b.box.y) || (a.box.x - b.box.x);

function tidyLine(l) {
  const words = (l.words && l.words.length ? l.words : splitWords(l)).map((w) => ({ text: w.text, box: { ...w.box } }));
  return { text: l.text, conf: confOf(l), box: { ...l.box }, words };
}
/** Words laid out evenly by character count, for a line whose reader gave no word boxes. */
export function splitWords(line) {
  const toks = String(line.text || '').split(/\s+/).filter(Boolean);
  const total = toks.reduce((n, t) => n + t.length, 0) + Math.max(0, toks.length - 1);
  let x = line.box.x;
  return toks.map((t) => { const w = line.box.w * (t.length / Math.max(1, total)); const box = { x, y: line.box.y, w, h: line.box.h }; x += line.box.w * ((t.length + 1) / Math.max(1, total)); return { text: t, box }; });
}

/** Which words of `text` state a number or unit that the other read does not have. */
function disagreeingWords(words, otherText) {
  const have = quantityTokens(otherText); const idx = [];
  for (let i = 0; i < words.length; i++) {
    const toks = quantityTokens(words[i].text);
    if (!toks.length) continue;
    let missing = false;
    for (const t of toks) { const k = have.indexOf(t); if (k < 0) missing = true; else have.splice(k, 1); }
    if (missing) idx.push(i);
  }
  return idx;
}

/**
 * @param raw   the read of the frame as it is
 * @param clahe the read of the enhanced copy
 * @returns {{ lines: Array, stats: object }}
 */
export function mergeReads(raw, clahe) {
  const R = (raw && raw.lines || []).map((l) => ({ ...tidyLine(l), side: 'raw' }));
  const C = (clahe && clahe.lines || []).map((l) => ({ ...tidyLine(l), side: 'clahe' }));
  const nodes = [...R, ...C];
  const parent = nodes.map((_, i) => i);
  const find = (i) => { while (parent[i] !== i) { parent[i] = parent[parent[i]]; i = parent[i]; } return i; };
  for (let i = 0; i < R.length; i++) for (let j = 0; j < C.length; j++) if (overlapRatio(R[i].box, C[j].box) >= 0.5) parent[find(i)] = find(R.length + j);
  const groups = new Map();
  nodes.forEach((n, i) => { const k = find(i); if (!groups.has(k)) groups.set(k, { raw: [], clahe: [] }); groups.get(k)[n.side].push(n); });

  const stats = { lines: 0, agreed: 0, pickedRaw: 0, pickedClahe: 0, onlyRaw: 0, onlyClahe: 0, numberFlags: 0, lowConfidence: 0, rawRead: R.length, claheRead: C.length };
  const out = [];
  for (const g of groups.values()) {
    g.raw.sort(byPosition); g.clahe.sort(byPosition);
    const rawText = sideText(g.raw), claheText = sideText(g.clahe);
    if (g.raw.length && g.clahe.length) {
      const same = normalizeText(rawText) === normalizeText(claheText);
      const rs = sideScore(g.raw), cs = sideScore(g.clahe);
      const winner = same || rs >= cs - 0.02 ? 'raw' : 'clahe';
      const win = winner === 'raw' ? g.raw : g.clahe, lose = winner === 'raw' ? g.clahe : g.raw;
      const numbersDiffer = !same && quantitySignature(rawText) !== quantitySignature(claheText);
      const loseJoined = sideText(lose);
      const single = win.length === 1 && lose.length === 1;
      for (const l of win) {
        const line = { text: l.text, conf: l.conf, box: l.box, words: l.words, source: same ? 'both' : winner, agreed: same, alt: null, flag: null };
        if (!same) line.alt = { source: winner === 'raw' ? 'clahe' : 'raw', text: single ? lose[0].text : loseJoined, conf: single ? lose[0].conf : sideScore(lose), line: single ? { text: lose[0].text, conf: lose[0].conf, box: lose[0].box, words: lose[0].words } : null };
        out.push(line);
      }
      if (same) stats.agreed += win.length; else if (winner === 'raw') stats.pickedRaw += win.length; else stats.pickedClahe += win.length;
      if (numbersDiffer) {
        // every line of the winning side that states a quantity is circled; the person decides
        const flagged = win.filter((l) => hasQuantity(l.text) || quantityTokens(l.text).length);
        const targets = flagged.length ? flagged : [win[0]];
        for (const l of targets) {
          const line = out.find((o) => o.box === l.box);
          let idx = disagreeingWords(l.words, loseJoined); if (!idx.length) idx = l.words.map((w, i) => (hasQuantity(w.text) ? i : -1)).filter((i) => i >= 0); if (!idx.length) idx = [0];
          line.flag = { type: 'number', wordIdx: idx, rawText, claheText, rawConf: rs, claheConf: cs, chosen: winner };
          stats.numberFlags++;
        }
      }
    } else {
      const only = g.raw.length ? g.raw : g.clahe; const src = g.raw.length ? 'raw' : 'clahe';
      for (const l of only) {
        const line = { text: l.text, conf: l.conf, box: l.box, words: l.words, source: src, agreed: false, alt: null, flag: null };
        if (hasQuantity(l.text) && l.conf < 0.45) { line.flag = { type: 'lowconf', wordIdx: l.words.map((w, i) => (hasQuantity(w.text) ? i : -1)).filter((i) => i >= 0), rawText: l.text, claheText: '', rawConf: l.conf, claheConf: 0, chosen: src }; stats.lowConfidence++; }
        out.push(line);
      }
      if (src === 'raw') stats.onlyRaw += only.length; else stats.onlyClahe += only.length;
    }
  }
  out.sort(byPosition);
  stats.lines = out.length;
  return { lines: out, stats };
}

// ---------------------------------------------------------------------------------------------------- vote across reads
const textKey = (t) => String(t || '').replace(/\s+/g, ' ').trim();
const similarity = (a, b) => { const x = normalizeText(a), y = normalizeText(b); const m = Math.max(x.length, y.length) || 1; return 1 - levenshtein(x, y) / m; };
/** The line of `read` that sits where `box` sits and says nearly the same, or null. */
function matchIn(read, box, text) {
  let best = null;
  for (const l of read.lines) { if (overlapRatio(box, l.box) < 0.5) continue; const sim = similarity(text, l.text); if (sim >= 0.5 && (!best || sim > best.sim)) best = { line: l, sim }; }
  return best ? best.line : null;
}
/** Most common text wins; on a tie the longer wins, because the damage seen from Apple's reader is letters lost at the ends of a line. */
function winnerOf(cands) {
  const by = new Map();
  for (const c of cands) { const k = textKey(c.line.text); if (!by.has(k)) by.set(k, { text: k, n: 0, line: c.line }); by.get(k).n++; }
  return [...by.values()].sort((a, b) => (b.n - a.n) || (b.text.length - a.text.length))[0];
}

/**
 * Apple's reader is unstable from one view of a picture to the next: the same line can come back with a leading quantity or its last letter missing
 * on one view and complete on another, and it reports full confidence either way. So the picture is read several ways (as it is, contrast-enhanced,
 * padded, enlarged and padded) and every line takes the text most of the reads agree on. A line only some reads found is added when at least two did.
 * `lines` are the merged lines of the first two reads; `reads` are all the reads ({ lines } with boxes in the same 0-1 picture coordinates).
 */
export function voteLines(lines, reads) {
  const stats = { reads: reads.length, replaced: 0, added: 0 };
  if (reads.length < 3) return { lines, stats };
  const out = lines.map((L) => {
    const cands = [];
    for (const r of reads) { const m = matchIn(r, L.box, L.text); if (m) cands.push({ line: m }); }
    if (cands.length < 3) return L;
    const w = winnerOf(cands), mine = cands.filter((c) => textKey(c.line.text) === textKey(L.text)).length;
    if (textKey(w.text) === textKey(L.text) || w.n < 2 || w.n < mine || (w.n === mine && w.text.length <= textKey(L.text).length)) return L;
    stats.replaced++;
    return { ...L, text: w.line.text, conf: w.line.conf, words: w.line.words, source: 'vote', agreed: false, alt: { source: L.source, text: L.text, conf: L.conf, line: null }, flag: w.n >= 3 ? null : L.flag };
  });
  // lines no merged line covers, found independently by at least two reads
  const clusters = [];
  reads.forEach((r, ri) => { for (const l of r.lines) {
    if (out.some((L) => overlapRatio(L.box, l.box) >= 0.5)) continue;
    const c = clusters.find((k) => overlapRatio(k.box, l.box) >= 0.5 && !k.reads.has(ri));
    if (c) { c.reads.add(ri); c.cands.push({ line: l }); } else clusters.push({ box: l.box, reads: new Set([ri]), cands: [{ line: l }] });
  } });
  for (const c of clusters) {
    if (c.reads.size < 2) continue;
    const w = winnerOf(c.cands);
    out.push({ text: w.line.text, conf: w.line.conf, box: w.line.box, words: w.line.words, source: 'vote', agreed: false, alt: null, flag: null });
    stats.added++;
  }
  out.sort(byPosition);
  return { lines: out, stats };
}

/** Scores a merged (or single) set of lines against typed truth lines: character error rate, and how many quantities came out right. */
export function levenshtein(a, b) {
  const m = a.length, n = b.length; if (!m) return n; if (!n) return m;
  let prev = Array.from({ length: n + 1 }, (_, j) => j);
  for (let i = 1; i <= m; i++) { const cur = [i]; for (let j = 1; j <= n; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1)); prev = cur; }
  return prev[n];
}
