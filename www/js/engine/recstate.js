// Screen-recording import: the review model. The document (frames, lines, words, seams) never changes; everything the person does is
// a list of actions (strokes, accept-all, tap a line, answer a circle, pick a join word). resolve() replays the list into what is
// shown and what is kept, so undo and redo are just a shorter or longer list. Pure logic: no DOM.
//
// Colours (the status language):
//   black bubble + white text ........ the app's guess, nothing reviewed yet
//   black bubble + blue text ......... app and person agree (the first run of a swipe)
//   blue bubble + white text ......... the person added what the app missed
//   yellow ........................... the continuation after a pause, green ... the word the person restarted on (the stitch word)
//   struck-through white on black .... guessed by the app, left out by the person: cut
// A word that is in a swipe is kept; a word that is not is not. Seam join words are always green.
import { splitWords } from './readmerge.js';

const SEAM_GAP = 26;

// ---------------------------------------------------------------------------------------------------- the view
function applyChoice(line, choice) {
  if (!choice) return { ...line };
  if (choice === 'alt' && line.alt && line.alt.line) {
    const a = line.alt.line;
    return { ...line, text: a.text, conf: a.conf, box: a.box, words: a.words, source: line.alt.source, agreed: false, flag: line.flag ? { ...line.flag, resolved: true } : null };
  }
  const text = typeof choice === 'object' ? choice.custom : (line.alt ? line.alt.text : line.text);
  return { ...line, text, words: splitWords({ text, box: line.box }), flag: line.flag ? { ...line.flag, resolved: true } : null };
}

function structuralOf(actions) {
  const choices = new Map(), anchors = new Map();
  for (const a of actions) {
    if (a.type === 'flag' && (a.choice === 'alt' || (a.choice && a.choice.custom != null))) choices.set(a.lineId, a.choice);
    else if (a.type === 'flag' && a.choice === 'primary') choices.delete(a.lineId);
    else if (a.type === 'anchor') { if (a.lineIdx == null) anchors.delete(a.seam); else anchors.set(a.seam, { lineIdx: a.lineIdx, wordIdx: a.wordIdx }); }
  }
  return { choices, anchors };
}

const viewCache = new WeakMap();
export function buildView(doc, structural) {
  const key = JSON.stringify([[...structural.choices.entries()], [...structural.anchors.entries()]]);
  const hit = viewCache.get(doc); if (hit && hit.key === key) return hit.view;

  const words = new Map(), lines = new Map();
  const frames = doc.frames.map((f, fi) => {
    const ls = f.lines.map((l, li) => {
      const cl = applyChoice(l, structural.choices.get(l.id));
      const line = { id: l.id, fi, li, text: cl.text, box: cl.box, conf: cl.conf, source: cl.source, agreed: cl.agreed, alt: cl.alt, flag: cl.flag ? { ...cl.flag } : null, resolvedBy: l.resolvedBy || null, bubbled: !!l.bubbled, hidden: false, words: [] };
      line.words = cl.words.map((w, wi) => ({ id: `${l.id}.${wi}`, text: w.text, box: w.box, lineId: l.id, fi, li, wi, dim: false, anchor: false, link: null }));
      for (const w of line.words) words.set(w.id, w);
      lines.set(line.id, line);
      return line;
    });
    return { fi, id: f.id, uri: f.uri, t: f.t, width: f.width, height: f.height, lines: ls, cropTop: 0, cropBottom: 1 };
  });

  const seams = doc.seams.map((s, si) => {
    const A = frames[s.from], B = frames[s.to];
    const out = { index: si, from: s.from, to: s.to, method: s.method, gap: !!s.gap, anchorA: null, anchorB: null, manual: false };
    const manual = structural.anchors.get(si);
    const lastVisible = (F) => { for (let i = F.lines.length - 1; i >= 0; i--) if (!F.lines[i].hidden && F.lines[i].words.length) return F.lines[i]; return null; };
    if (manual && B.lines[manual.lineIdx] && B.lines[manual.lineIdx].words[manual.wordIdx]) {
      for (let i = 0; i < manual.lineIdx; i++) B.lines[i].hidden = true;
      const ln = B.lines[manual.lineIdx]; ln.words.forEach((w, wi) => { if (wi < manual.wordIdx) w.dim = true; });
      out.anchorB = ln.words[manual.wordIdx]; out.manual = true; out.gap = false;
      const la = lastVisible(A); if (la) out.anchorA = la.words[la.words.length - 1];
    } else if (s.method === 'auto' && s.overlap) {
      const ov = s.overlap; const aEnd = A.lines.length - ov.trimA;
      for (let i = aEnd; i < A.lines.length; i++) A.lines[i].hidden = true;
      const lineB = B.lines[ov.s + ov.m - 1];
      for (let i = 0; i < ov.s + ov.m - 1; i++) B.lines[i].hidden = true;
      const lineA = A.lines[aEnd - 1];
      if (lineA && lineB && lineA.words.length && lineB.words.length) {
        out.anchorA = lineA.words[lineA.words.length - 1]; out.anchorB = lineB.words[lineB.words.length - 1];
        lineB.words.forEach((w) => { if (w !== out.anchorB) w.dim = true; });
      }
    } else {
      const la = lastVisible(A); if (la) out.anchorA = la.words[la.words.length - 1];
    }
    if (out.anchorA && out.anchorB) { out.anchorA.link = out.anchorB.id; out.anchorB.link = out.anchorA.id; }
    if (out.anchorA) out.anchorA.anchor = true; if (out.anchorB) out.anchorB.anchor = true;
    return out;
  });

  for (const F of frames) {
    const vis = F.lines.filter((l) => !l.hidden && l.words.length);
    const anyTop = F.lines.length && F.lines[0].hidden, anyBottom = F.lines.length && F.lines[F.lines.length - 1].hidden;
    if (vis.length && anyTop) { const f = vis[0]; F.cropTop = Math.max(0, f.box.y - 0.35 * f.box.h); }
    if (vis.length && anyBottom) { const l = vis[vis.length - 1]; F.cropBottom = Math.min(1, l.box.y + l.box.h * 1.35); }
  }
  const view = { frames, words, lines, seams };
  viewCache.set(doc, { key, view });
  return view;
}

// ---------------------------------------------------------------------------------------------------- layout and touch
/** Stacks the frames top to bottom at a given width. Word and line rectangles come out in page pixels. */
export function layoutView(view, W) {
  const wordPx = new Map(), linePx = new Map(), frames = [];
  let y = 0;
  for (const F of view.frames) {
    const full = W * (F.height / F.width);
    const h = Math.max(1, (F.cropBottom - F.cropTop) * full);
    frames.push({ fi: F.fi, top: y, height: h, fullHeight: full, cropTop: F.cropTop * full });
    const rect = (b) => ({ x: b.x * W, y: y + (b.y - F.cropTop) * full, w: b.w * W, h: b.h * full });
    for (const l of F.lines) { if (l.hidden) continue; linePx.set(l.id, rect(l.box)); for (const w of l.words) wordPx.set(w.id, rect(w.box)); }
    y += h + SEAM_GAP;
  }
  return { width: W, frames, wordPx, linePx, height: Math.max(0, y - SEAM_GAP) };
}

/**
 * Which words does a finger path touch? Along one line, every word between the first and last touched (a quick swipe must not skip any).
 * A mostly vertical stroke across several lines takes those lines whole: one swipe down a column keeps a whole list.
 * `held` (the finger rested before moving) widens the band from a thin one to the full text height.
 */
export function hitWords(path, view, lay, { held = false } = {}) {
  if (!path || !path.length) return [];
  const pts = [];
  for (let i = 0; i < path.length; i++) {
    const p = path[i], q = path[i + 1] || p;
    const n = Math.max(1, Math.ceil(Math.hypot(q.x - p.x, q.y - p.y) / 3));
    for (let k = 0; k < n; k++) pts.push({ x: p.x + (q.x - p.x) * (k / n), y: p.y + (q.y - p.y) * (k / n) });
  }
  pts.push(path[path.length - 1]);
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  for (const p of path) { minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x); minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y); }
  const band = held ? 0.56 : 0.34;
  const touched = new Map(); // lineId -> {lo, hi}
  const order = [];
  for (const F of view.frames) for (const l of F.lines) { if (l.hidden || !l.words.length) continue; const r = lay.linePx.get(l.id); if (r) order.push({ l, r }); }
  for (const p of pts) {
    // the nearest line whose band holds the finger takes the point
    let pick = null, bestDy = Infinity;
    for (const o of order) {
      const cy = o.r.y + o.r.h / 2, half = Math.max(5, o.r.h * band), dy = Math.abs(p.y - cy);
      if (dy > half || p.x < o.r.x - 8 || p.x > o.r.x + o.r.w + 8) continue;
      if (dy < bestDy) { bestDy = dy; pick = o; }
    }
    if (!pick) continue;
    const l = pick.l; let idx = -1, bestD = Infinity;
    l.words.forEach((w, wi) => { if (w.dim) return; const wr = lay.wordPx.get(w.id); if (!wr) return; const d = p.x < wr.x ? wr.x - p.x : p.x > wr.x + wr.w ? p.x - wr.x - wr.w : 0; if (d < bestD) { bestD = d; idx = wi; } });
    if (idx < 0 || bestD > 10) continue;
    const t = touched.get(l.id); if (!t) touched.set(l.id, { lo: idx, hi: idx }); else { t.lo = Math.min(t.lo, idx); t.hi = Math.max(t.hi, idx); }
  }
  const vertical = (maxY - minY) >= 2.2 * Math.max(1, maxX - minX) && touched.size >= 2;
  const ids = [];
  for (const { l } of order) {
    const t = touched.get(l.id); if (!t) continue;
    const lo = vertical ? 0 : t.lo, hi = vertical ? l.words.length - 1 : t.hi;
    for (let i = lo; i <= hi; i++) if (!l.words[i].dim) ids.push(l.words[i].id);
  }
  return ids;
}

// ---------------------------------------------------------------------------------------------------- resolve
/**
 * @param doc      the document from buildDocument + guessRecipe
 * @param actions  [{type:'stroke', path, held, t0, t1} | {type:'acceptAll'} | {type:'keepLine'|'cutLine', lineId}
 *                  | {type:'flag', lineId, choice:'confirm'|'alt'|'primary'|{custom}} | {type:'anchor', seam, lineIdx, wordIdx}]
 * @param width    page width in pixels the layout is computed for
 */
export function resolve(doc, actions, width) {
  const view = buildView(doc, structuralOf(actions));
  const lay = layoutView(view, width);
  const state = new Map(); // wordId -> { color: 'blue'|'yellow'|'green' }
  const strokes = [];
  let prevEnd = null, reviewing = false;
  const linked = (id) => { const w = view.words.get(id); return w && w.link ? w.link : null; };
  const paint = (id, color) => {
    for (const k of [id, linked(id)]) {
      if (!k) continue;
      const cur = state.get(k);
      if (!cur || color === 'green') state.set(k, { color });
    }
  };
  const lineWords = (lineId) => (view.lines.get(lineId) || { words: [] }).words.filter((w) => !w.dim);
  const resolvedFlags = new Set();
  for (const a of actions) {
    if (a.type === 'stroke') {
      const ids = hitWords(a.path, view, lay, { held: a.held });
      reviewing = true;
      if (!ids.length) continue;
      const restart = prevEnd != null && (ids[0] === prevEnd || linked(ids[0]) === prevEnd);
      ids.forEach((id, i) => paint(id, restart ? (i === 0 ? 'green' : 'yellow') : 'blue'));
      prevEnd = ids[ids.length - 1];
      strokes.push({ ids, restart, endWordId: prevEnd, t0: a.t0 ?? 0, t1: a.t1 ?? 0, path: a.path });
    } else if (a.type === 'acceptAll') {
      reviewing = true;
      for (const l of view.lines.values()) if (l.bubbled && !l.hidden) for (const w of l.words) if (!w.dim) paint(w.id, 'blue');
    } else if (a.type === 'keepLine') {
      reviewing = true; for (const w of lineWords(a.lineId)) paint(w.id, 'blue');
    } else if (a.type === 'cutLine') {
      reviewing = true; for (const w of lineWords(a.lineId)) { state.delete(w.id); const k = linked(w.id); if (k) state.delete(k); }
    } else if (a.type === 'flag') resolvedFlags.add(a.lineId);
  }
  const keptOf = (w) => state.has(w.id);
  const flags = [];
  for (const F of view.frames) for (const l of F.lines) {
    if (!l.flag || l.hidden) continue;
    const kept = l.words.some((w) => !w.dim && keptOf(w));
    flags.push({ lineId: l.id, fi: l.fi, type: l.flag.type, wordIdx: l.flag.wordIdx || [], line: l, open: !resolvedFlags.has(l.id) && !l.flag.resolved, kept, relevant: !reviewing || kept });
  }
  const openFlags = flags.filter((f) => f.open && f.relevant && (f.kept || !reviewing));
  const blocking = flags.filter((f) => f.open && f.kept);
  const gaps = view.seams.filter((s) => s.method === 'none' && !s.manual && s.gap !== false);
  let keptWords = 0; for (const w of view.words.values()) if (!w.dim && keptOf(w)) keptWords++;
  return { view, layout: lay, state, strokes, reviewing, flags, openFlags, blocking, gaps, keptWords, kept: keptOf, structural: structuralOf(actions) };
}

/** What to draw for one word: 'plain' (leave the original picture), 'guess', 'agreed', 'added', 'cut'; plus its colour and join state. */
export function wordLook(res, word, line, { provisional = false } = {}) {
  const st = res.state.get(word.id);
  const kept = !!st;
  const reviewing = res.reviewing || provisional;
  let kind;
  if (word.dim) kind = line.bubbled ? 'dim' : 'plain';
  else if (kept) kind = line.bubbled ? 'agreed' : 'added';
  else if (line.bubbled) kind = reviewing ? 'cut' : 'guess';
  else kind = 'plain';
  return { kind, color: st ? st.color : (word.anchor ? 'green' : null), anchor: word.anchor };
}

// ---------------------------------------------------------------------------------------------------- results
/** The kept text, one line per page line, in reading order. A word that two frames both show (a join word) is written once. */
export function assemble(res) {
  const out = []; let skipped = false; const seen = new Set();
  for (const F of res.view.frames) for (const l of F.lines) {
    if (l.hidden) continue;
    const keep = [];
    for (const w of l.words) {
      if (w.dim || !res.kept(w)) continue;
      if (seen.has(w.id) || (w.link && seen.has(w.link))) continue;
      seen.add(w.id); keep.push(w.text);
    }
    if (keep.length) { if (skipped && out.length) out.push(''); skipped = false; out.push(keep.join(' ')); } else if (l.words.some((w) => !w.dim)) skipped = true;
  }
  return out.join('\n').replace(/\n{3,}/g, '\n\n').trim();
}

/** The person's strokes as JSON (path, bounding box, time), for reuse and for learning where the app's guess differs from theirs. */
export function strokeJson(res) {
  const W = res.layout.width || 1;
  return res.strokes.map((s) => {
    const xs = s.path.map((p) => p.x / W), ys = s.path.map((p) => p.y / W);
    const x = Math.min(...xs), y = Math.min(...ys);
    return { path: s.path.map((p) => ({ x: +(p.x / W).toFixed(4), y: +(p.y / W).toFixed(4), t: p.t ?? 0 })), bbox: { x: +x.toFixed(4), y: +y.toFixed(4), w: +(Math.max(...xs) - x).toFixed(4), h: +(Math.max(...ys) - y).toFixed(4) }, t0: s.t0, t1: s.t1, restart: s.restart, words: s.ids.length };
  });
}

/** How the person's choices differ from the app's guess: lines added (guess missed), lines cut (guess was wrong), lines agreed. */
export function signals(res) {
  const sig = { agreed: 0, added: 0, cut: 0 };
  for (const l of res.view.lines.values()) {
    if (l.hidden || !l.words.length) continue;
    const kept = l.words.some((w) => !w.dim && res.kept(w));
    if (l.bubbled && kept) sig.agreed++; else if (!l.bubbled && kept) sig.added++; else if (l.bubbled && res.reviewing) sig.cut++;
  }
  return sig;
}
