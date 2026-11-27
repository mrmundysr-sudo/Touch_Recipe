// Screen-recording import: choose the frames worth reading from the many stills cut out of a recording.
// Each candidate carries a tiny grey fingerprint of the screen (FP_COLS x FP_ROWS, one byte per cell) and a sharpness score from
// the native side. Scrolling moves the picture up the screen, so comparing fingerprints at different vertical shifts tells how far
// the page has moved. A frame is chosen each time the page has moved most of a screen (so the next frame still shares some lines
// with it), taking the sharpest still of that stretch and skipping blurred ones. A jump too big to match is reported as a gap.
// Pure logic: runs in Node for tests and in the app.

export const FP_COLS = 24;
export const FP_ROWS = 96;

export function decodeFp(b64) {
  const bin = typeof atob === 'function' ? atob(b64) : Buffer.from(b64, 'base64').toString('binary');
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/**
 * How far the page moved between two fingerprints. `shift` is in rows (positive: the content of `b` is further down the page).
 * `err` is the mean difference (0-1) at that shift; a large error means the two screens do not match at any shift.
 */
export function estimateShift(a, b, { rows = FP_ROWS, cols = FP_COLS, maxShift = 0.92, margin = 0.06, minRows = 10 } = {}) {
  const top = Math.floor(rows * margin), bottom = rows - top;
  const limit = Math.floor(rows * maxShift);
  let best = { shift: 0, err: Infinity };
  for (let s = -limit; s <= limit; s++) {
    // b[r] should look like a[r + s]
    const lo = Math.max(top, top - s), hi = Math.min(bottom, bottom - s);
    if (hi - lo < minRows) continue;
    let sum = 0;
    for (let r = lo; r < hi; r++) {
      const ia = (r + s) * cols, ib = r * cols;
      for (let c = 0; c < cols; c++) sum += Math.abs(a[ia + c] - b[ib + c]);
    }
    const err = sum / ((hi - lo) * cols * 255);
    if (err < best.err - 1e-9 || (Math.abs(err - best.err) <= 1e-9 && Math.abs(s) < Math.abs(best.shift))) best = { shift: s, err };
  }
  return best;
}

/** The share of a screen the page moved between two fingerprints (0 none, 1 or more: no match, treat as a completely new screen). */
export function movedFraction(a, b, matchErr = 0.12, rows = FP_ROWS) {
  const { shift, err } = estimateShift(a, b, { rows });
  if (err > matchErr) return 1;
  return Math.min(1, Math.abs(shift) / rows);
}

/**
 * @param cands [{ id, t, sharp, fp }] in time order; fp is a Uint8Array or a base64 string
 * @returns [{ ...candidate, moved, gapBefore }] the frames to read, in time order
 */
export function selectFrames(cands, opts = {}) {
  const { maxMove = 0.6, minMove = 0.12, firstWindow = 12, maxFrames = 80, blurRatio = 0.5, matchErr = 0.12, bigJump = 0.9 } = opts;
  const n = cands.length;
  if (!n) return [];
  const fps = cands.map((c) => (typeof c.fp === 'string' ? decodeFp(c.fp) : c.fp));
  const sorted = cands.map((c) => c.sharp).sort((a, b) => a - b);
  const median = sorted[sorted.length >> 1];
  const crisp = (i) => cands[i].sharp >= blurRatio * median;
  const mv = (i, j) => movedFraction(fps[i], fps[j], matchErr);

  // the opening frame: the sharpest still before the page starts to move
  let first = -1;
  for (let k = 0; k < Math.min(firstWindow, n); k++) {
    if (k > 0 && mv(0, k) > 0.1) break;
    if (crisp(k) && (first < 0 || cands[k].sharp > cands[first].sharp)) first = k;
  }
  if (first < 0) first = 0;
  const picks = [{ idx: first, moved: 0, gapBefore: false }];

  const pickFrom = (win) => {
    const maxM = Math.max(...win.map((w) => w.m));
    const eligible = win.filter((w) => w.m >= Math.max(minMove, 0.8 * maxM) && crisp(w.k));
    const pool = eligible.length ? eligible : win.filter((w) => w.m >= minMove);
    if (!pool.length) return null;
    return pool.reduce((best, w) => (!best || cands[w.k].sharp >= cands[best.k].sharp ? w : best), null);
  };

  let ref = first, i = first + 1, win = [];
  while (i < n && picks.length < maxFrames) {
    const m = mv(ref, i);
    if (m > maxMove) {
      const p = win.length ? pickFrom(win) : null;
      if (p) { picks.push({ idx: p.k, moved: p.m, gapBefore: false }); ref = p.k; i = p.k + 1; win = []; continue; }
      // nothing in between: the page jumped further than one screen between two stills
      picks.push({ idx: i, moved: m, gapBefore: m >= bigJump });
      ref = i; i += 1; win = []; continue;
    }
    win.push({ k: i, m }); i += 1;
  }
  if (win.length && picks.length < maxFrames) {
    const p = pickFrom(win);
    if (p) picks.push({ idx: p.k, moved: p.m, gapBefore: false });
  }
  return picks.map((p) => ({ ...cands[p.idx], moved: p.moved, gapBefore: p.gapBefore }));
}
