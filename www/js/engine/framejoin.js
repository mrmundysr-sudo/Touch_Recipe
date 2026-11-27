// Screen-recording import: join the read frames into one document with seams.
// Consecutive frames share some lines (the person scrolled slowly). The overlap is found by matching the bottom lines of one frame
// to the top lines of the next, tolerating a misread character or two. The join word (the last word of the last shared line) is the
// stitch anchor: it shows green at the bottom of one frame and at the top of the next. Where nothing matches, the seam is marked
// as a possible gap and the person can pick the join word by hand. Lines seen in two frames also vote on disputed quantities.
// Pure logic: no DOM.
import { normalizeText, quantitySignature, levenshtein } from './readmerge.js';

/** 0-1 similarity of two lines after normalising case, punctuation and spacing. */
export function similarity(a, b) {
  const x = normalizeText(a), y = normalizeText(b);
  if (!x && !y) return 1;
  const m = Math.max(x.length, y.length);
  return m ? 1 - levenshtein(x, y) / m : 1;
}
const lineSim = (a, b) => {
  const x = normalizeText(a), y = normalizeText(b);
  // very short lines ("2", "Step 1") must match exactly: a single wrong character is a different line
  if (Math.min(x.length, y.length) < 5) return x === y ? 1 : 0;
  return similarity(a, b);
};

/**
 * Finds how the end of frame A's lines lines up with the start of frame B's lines.
 * Returns { m, s, trimA } or null. A's last m lines (not counting `trimA` cut-off lines at its very end) match B's lines s..s+m-1;
 * `s` skips lines at the top of B that A never had (a header that stays put while the page scrolls).
 */
export function findOverlap(aLines, bLines, { maxLines = 14, maxSkipB = 4, minSim = 0.8, minChars = 10 } = {}) {
  const A = aLines.map((l) => l.text), B = bLines.map((l) => l.text);
  for (let m = Math.min(maxLines, A.length); m >= 1; m--) {
    for (const trimA of [0, 1]) {
      const aEnd = A.length - trimA; if (aEnd < m) continue;
      for (let s = 0; s <= maxSkipB; s++) {
        if (s + m > B.length) break;
        let ok = true, chars = 0, soft = 0;
        for (let i = 0; i < m; i++) {
          const x = A[aEnd - m + i], y = B[s + i];
          if (lineSim(x, y) < minSim) { ok = false; break; }
          // lines alike except for an amount are probably different lines ("1 cup flour", "2 cups flour"): at most one such pair, and only in a longer overlap
          if (quantitySignature(x) !== quantitySignature(y)) soft++;
          chars += normalizeText(y).length;
        }
        if (!ok || chars < minChars || soft > 1 || (soft === 1 && m < 2)) continue;
        if (m === 1) {
          // one shared line is enough only when it is long and not repeated nearby (two "1 cup flour" lines must not be confused)
          const line = normalizeText(B[s]);
          if (line.length < 14) continue;
          const near = [...A.slice(Math.max(0, aEnd - 8), aEnd - 1), ...B.slice(0, 8).filter((_, k) => k !== s)];
          if (near.some((t) => normalizeText(t) === line)) continue;
        }
        return { m, s, trimA, aEnd };
      }
    }
  }
  return null;
}

const swapVersion = (line) => {
  if (!line.alt || !line.alt.line) return;
  const old = { source: line.source, text: line.text, conf: line.conf, line: { text: line.text, conf: line.conf, box: line.box, words: line.words } };
  const a = line.alt.line;
  line.text = a.text; line.conf = a.conf; line.box = a.box; line.words = a.words;
  line.source = line.alt.source; line.agreed = false; line.alt = old;
};

/**
 * Two frames both saw this line. Every reading of it (each frame's chosen read and each frame's other read) casts one vote for its
 * quantities. When one answer has at least two votes and more than any other, both frames use it and the circle is dropped.
 */
export function voteOnLine(la, lb) {
  const cands = [];
  for (const l of [la, lb]) { cands.push(quantitySignature(l.text)); if (l.alt) cands.push(quantitySignature(l.alt.text)); }
  const counts = new Map(); for (const c of cands) counts.set(c, (counts.get(c) || 0) + 1);
  const ranked = [...counts.entries()].sort((x, y) => y[1] - x[1]);
  if (!ranked.length || ranked[0][1] < 2 || (ranked[1] && ranked[1][1] === ranked[0][1])) return false;
  const winner = ranked[0][0];
  let changed = false;
  for (const l of [la, lb]) {
    if (quantitySignature(l.text) !== winner && l.alt && quantitySignature(l.alt.text) === winner) swapVersion(l);
    if (quantitySignature(l.text) === winner && l.flag && l.flag.type === 'number') { l.flag = null; l.resolvedBy = 'neighbors'; changed = true; }
  }
  return changed;
}

/**
 * @param frames [{ id, t, uri, width, height, lines, gapBefore? }] in scroll order; lines come from mergeReads
 * @returns the document: { frames, seams }. Seam i joins frame i to frame i+1.
 */
export function buildDocument(frames) {
  const fs = frames.map((f, fi) => ({
    ...f, id: f.id || `f${fi}`, t: f.t ?? 0, uri: f.uri ?? null, width: f.width, height: f.height, gapBefore: !!f.gapBefore,
    lines: f.lines.map((l, li) => ({ ...l, words: l.words.map((w) => ({ text: w.text, box: { ...w.box } })), id: `${f.id || `f${fi}`}.${li}` })),
  }));
  const seams = [];
  for (let i = 0; i + 1 < fs.length; i++) {
    const A = fs[i], B = fs[i + 1];
    const ov = findOverlap(A.lines, B.lines);
    if (!ov) { seams.push({ from: i, to: i + 1, method: 'none', overlap: null, gap: true }); continue; }
    for (let k = 0; k < ov.m; k++) voteOnLine(A.lines[ov.aEnd - ov.m + k], B.lines[ov.s + k]);
    seams.push({ from: i, to: i + 1, method: 'auto', overlap: { m: ov.m, s: ov.s, trimA: ov.trimA }, gap: !!B.gapBefore });
  }
  return { frames: fs, seams };
}
