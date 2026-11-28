// Screen-recording import: the review model. The document (frames, lines, words, seams) never changes; everything the person does is
// a list of actions (a drag to the right, a drag to the left, a join word picked by hand). resolve() replays the list into what is
// shown and what is kept, so undo and redo are just a shorter or longer list. Pure logic: no DOM.
//
// Two states only:
//   blue (kept) ...... the words that become the recipe. The app's guess starts out blue; a drag to the right turns the words it
//                      touches blue; a drag to the left turns the words it touches plain.
//   plain ............ the original picture, not part of the recipe.
// A drag only ever touches the line it started on. The join word where two pages meet is found by the app and is kept or dropped
// like any other word; it is underlined (never a different colour) so the stitch can be seen.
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

/** 'add' for a drag to the right (or a dead-straight drag), 'remove' for a drag to the left. */
export function swipeMode(path) {
  if (!path || path.length < 2) return 'add';
  return path[path.length - 1].x - path[0].x >= 0 ? 'add' : 'remove';
}

/**
 * Which words does a drag touch? Only the line it started on counts, however far the finger drifts up or down. On that line every
 * word between the first and the last one the finger passed over is touched (a quick swipe must not skip any). The finger may start
 * or end a little outside the line's ends; it then reaches the first or last word.
 */
export function hitWords(path, view, lay) {
  if (!path || !path.length) return [];
  const start = path[0];
  let pick = null, bestDy = Infinity;
  for (const F of view.frames) for (const l of F.lines) {
    if (l.hidden || !l.words.some((w) => !w.dim)) continue;
    const r = lay.linePx.get(l.id); if (!r) continue;
    const dy = Math.abs(start.y - (r.y + r.h / 2));
    if (dy <= Math.max(10, r.h * 0.75) && dy < bestDy) { bestDy = dy; pick = l; }
  }
  if (!pick) return [];
  const words = pick.words.map((w, wi) => ({ w, wi, r: lay.wordPx.get(w.id) })).filter((o) => !o.w.dim && o.r);
  if (!words.length) return [];
  const first = words[0].r, last = words[words.length - 1].r;
  const SLACK = 16;
  let lo = Infinity, hi = -Infinity;
  for (let i = 0; i < path.length; i++) {
    const p = path[i], q = path[i + 1] || p;
    const n = Math.max(1, Math.ceil(Math.hypot(q.x - p.x, q.y - p.y) / 3));
    for (let k = 0; k < n; k++) {
      const x = p.x + (q.x - p.x) * (k / n);
      if (x < first.x - SLACK || x > last.x + last.w + SLACK) continue;
      let idx = -1, bestD = Infinity;
      for (let j = 0; j < words.length; j++) { const r = words[j].r; const d = x < r.x ? r.x - x : x > r.x + r.w ? x - r.x - r.w : 0; if (d < bestD) { bestD = d; idx = j; } }
      if (idx < 0) continue;
      lo = Math.min(lo, idx); hi = Math.max(hi, idx);
    }
  }
  if (lo === Infinity) return [];
  const ids = [];
  for (let j = lo; j <= hi; j++) ids.push(words[j].w.id);
  return ids;
}

// ---------------------------------------------------------------------------------------------------- resolve
/**
 * @param doc      the document from buildDocument + guessRecipe
 * @param actions  [{type:'mark', mode:'add'|'remove', path, t0, t1} | {type:'anchor', seam, lineIdx, wordIdx}
 *                  | {type:'flag', ...} (only the structural choice of a line's reading; the review screen does not use it)]
 * @param width    page width in pixels the layout is computed for
 */
export function resolve(doc, actions, width) {
  const view = buildView(doc, structuralOf(actions));
  const lay = layoutView(view, width);
  const state = new Map(); // wordId -> { color: 'blue' }
  const marks = [];
  const linked = (id) => { const w = view.words.get(id); return w && w.link ? w.link : null; };
  const keep = (id) => { for (const k of [id, linked(id)]) if (k) state.set(k, { color: 'blue' }); };
  const drop = (id) => { for (const k of [id, linked(id)]) if (k) state.delete(k); };
  // the app's guess is where the person starts: it is already kept
  for (const l of view.lines.values()) if (l.bubbled && !l.hidden) for (const w of l.words) if (!w.dim) keep(w.id);
  for (const a of actions) {
    if (a.type !== 'mark') continue;
    const mode = a.mode === 'remove' ? 'remove' : 'add';
    const ids = hitWords(a.path, view, lay);
    if (!ids.length) continue;
    for (const id of ids) (mode === 'add' ? keep : drop)(id);
    marks.push({ ids, mode, t0: a.t0 ?? 0, t1: a.t1 ?? 0, path: a.path });
  }
  const keptOf = (w) => state.has(w.id);
  const gaps = view.seams.filter((s) => s.method === 'none' && !s.manual && s.gap !== false);
  let keptWords = 0; for (const w of view.words.values()) if (!w.dim && keptOf(w)) keptWords++;
  return { view, layout: lay, state, marks, gaps, keptWords, kept: keptOf, structural: structuralOf(actions) };
}

/** What to draw for one word: 'kept' (blue) or 'plain' (leave the original picture), and whether it is a join word. */
export function wordLook(res, word) {
  return { kind: !word.dim && res.state.has(word.id) ? 'kept' : 'plain', anchor: !!word.anchor };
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

/** The person's drags as JSON (path, bounding box, time, direction), for reuse and for learning where the app's guess differs from theirs. */
export function strokeJson(res) {
  const W = res.layout.width || 1;
  return res.marks.map((s) => {
    const xs = s.path.map((p) => p.x / W), ys = s.path.map((p) => p.y / W);
    const x = Math.min(...xs), y = Math.min(...ys);
    return { path: s.path.map((p) => ({ x: +(p.x / W).toFixed(4), y: +(p.y / W).toFixed(4), t: p.t ?? 0 })), bbox: { x: +x.toFixed(4), y: +y.toFixed(4), w: +(Math.max(...xs) - x).toFixed(4), h: +(Math.max(...ys) - y).toFixed(4) }, t0: s.t0, t1: s.t1, mode: s.mode, words: s.ids.length };
  });
}

/** How the person's choices differ from the app's guess: lines added (guess missed), lines cut (guess was wrong), lines agreed. */
export function signals(res) {
  const sig = { agreed: 0, added: 0, cut: 0 };
  for (const l of res.view.lines.values()) {
    if (l.hidden || !l.words.length) continue;
    const kept = l.words.some((w) => !w.dim && res.kept(w));
    if (l.bubbled && kept) sig.agreed++; else if (!l.bubbled && kept) sig.added++; else if (l.bubbled) sig.cut++;
  }
  return sig;
}
