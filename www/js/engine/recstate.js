// Screen-recording import: the review model. The document (frames, lines, words, seams) never changes; everything the person does is
// a list of actions. resolve() replays the list into what is shown and what is kept, so undo and redo are just a shorter or longer
// list. Pure logic: no DOM.
//
// Actions (each one is one undo step):
//   mark ........ a drag to the right (the words it touches take the active category) or to the left (they become plain), on the line it started on
//   box ......... a rectangle drawn with the box tool: every word inside it, on the page it started on, takes the box's category (guessed
//                 when the box is made)
//   cat ......... the person picked another category for a box; the words that box still owns follow (rules: engine/livesel.js)
//   eraseFrame .. every kept word on one page turns plain
//   deleteFrame . a page is removed; the pages either side of it are joined to each other
//   movePage .... a page moves one place up or down (dir -1 / +1); the joins are worked out again for the new neighbours
//   typed ....... text the person typed onto a page (a handwritten page, or a line the readers missed); it replaces any lines named
//                 in `replace` and starts out kept
//   seam ........ the person flipped what the app decided at a page join (see stitch below)
// A mark or box is turned into the ids of the words it touches when it is made (finalize), so a later page delete cannot move it.
//
// A word is kept (it has a category: title, notes, time, ingredients or steps, shown in that category's colour) or plain (the original
// picture). The app's guess starts out kept, already sorted into categories.
//
// The stitch: the recipe is the blue words of each page in page order. Where the end of one page's blue words repeats at the start of
// the next page's (a word, a phrase, a sentence) the repeat is kept once. Where the next page's first blue word sits in the middle of
// its line (the person marked only the new part of a line), the text continues the line above instead of starting a new one.
import { splitWords, levenshtein } from './readmerge.js';
import { findOverlap } from './framejoin.js';
import { resolve as resolveCats } from './livesel.js';
import { catsForLines, letterSize } from './recipeguess.js';

const SEAM_GAP = 26;
const MAX_REPEAT_WORDS = 30;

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

function structuralOf(actions, n = 0) {
  const choices = new Map(), deleted = new Set(), seamModes = new Map(), typed = new Map(), replaced = new Set();
  const order = Array.from({ length: n }, (_, i) => i);
  for (const a of actions) {
    if (a.type === 'movePage') {
      const live = order.filter((fi) => !deleted.has(fi)); const at = live.indexOf(a.fi), to = at + (a.dir < 0 ? -1 : 1);
      if (at >= 0 && to >= 0 && to < live.length) { const i = order.indexOf(live[at]), j = order.indexOf(live[to]); [order[i], order[j]] = [order[j], order[i]]; }
      continue;
    }
    if (a.type === 'typed') {
      if (!typed.has(a.fi)) typed.set(a.fi, []);
      typed.get(a.fi).push(a); for (const id of a.replace || []) replaced.add(id);
      continue;
    }
    if (a.type === 'flag' && (a.choice === 'alt' || (a.choice && a.choice.custom != null))) choices.set(a.lineId, a.choice);
    else if (a.type === 'flag' && a.choice === 'primary') choices.delete(a.lineId);
    else if (a.type === 'deleteFrame') deleted.add(a.fi);
    else if (a.type === 'seam') { if (a.mode === 'auto') seamModes.delete(a.key); else seamModes.set(a.key, a.mode); }
  }
  return { choices, deleted, seamModes, order, typed, replaced };
}

/** How page `a` joins page `b` (original frame numbers). Next-door pages use the seam found when the recording was read; pages that
 *  became neighbours because one between them was deleted are matched on the spot. */
const pairCache = new WeakMap();
function seamBetween(doc, a, b) {
  if (doc.noOverlap) return { from: a, to: b, method: 'none', overlap: null, gap: true }; // separate photos, pdf pages and text pages never overlap
  if (b === a + 1) return doc.seams[a];
  let m = pairCache.get(doc); if (!m) pairCache.set(doc, m = new Map());
  const key = `${a}-${b}`; if (m.has(key)) return m.get(key);
  const ov = findOverlap(doc.frames[a].lines, doc.frames[b].lines);
  const s = ov ? { from: a, to: b, method: 'auto', overlap: { m: ov.m, s: ov.s, trimA: ov.trimA }, gap: false } : { from: a, to: b, method: 'none', overlap: null, gap: true };
  m.set(key, s); return s;
}

const viewCache = new WeakMap();
/** The lines a `typed` action adds to a page: one per row of text, stacked from `y`, each word given a box along the row. */
export function typedLines(t, frame) {
  const rows = String(t.text || '').split(/\n+/).map((r) => r.trim()).filter(Boolean);
  const dy = 0.034, hh = 0.026; const y0 = Math.max(0.01, Math.min(0.97 - rows.length * dy, t.y ?? 0.05));
  return rows.map((text, k) => {
    const box = { x: 0.06, y: y0 + k * dy, w: 0.88, h: hh };
    return { id: `${frame.id}.${t.id}.${k}`, text, conf: 1, box, words: splitWords({ text, box }), source: 'typed', agreed: true, alt: null, flag: null, bubbled: true };
  });
}
/** A pasted page with the words somebody typed onto it below its last row: the page grows, nothing is written over anything. */
function grown(f, typed, fi) {
  if (!f.letters || !typed || !typed.length) return f;
  const step = f.letters * 1.62, room = 0.904 * f.width, gap = 0.25 * f.letters; let of = 1e6 * (fi + 1);
  const rows = typed.flatMap((t) => {
    const mine = [];
    for (const line of String(t.text || '').split(/\n+/).map((r) => r.trim()).filter(Boolean)) {
      let row = [], x = 0; const put = () => { if (row.length) mine.push({ words: row, of }); row = []; x = 0; };
      for (const w of line.split(/\s+/)) { const wide = Math.min(room, f.measure ? f.measure(w) : w.length * 0.5 * f.letters); if (row.length && x + wide > room) put(); row.push({ text: w, x, wide }); x += wide + gap; }
      put(); of += 1;
    }
    return mine.map((r, k) => ({ ...r, id: `${f.id}.${t.id}.${k}` }));
  });
  const height = f.height + rows.length * step, k = f.height / height, moved = (b) => ({ ...b, y: b.y * k, h: b.h * k }), pad = 0.048 * f.width;
  return { ...f, height, pictured: f.height, lines: [...f.lines.map((l) => ({ ...l, box: moved(l.box), words: l.words.map((w) => ({ ...w, box: moved(w.box) })) })), ...rows.map((r, i) => {
    const y = (f.height - pad + i * step) / height, h = (step * 0.8) / height, words = r.words.map((w) => ({ text: w.text, box: { x: (pad + w.x) / f.width, y, w: w.wide / f.width, h } })), end = words[words.length - 1].box;
    return { id: r.id, text: r.words.map((w) => w.text).join(' '), of: r.of, conf: 1, box: { x: pad / f.width, y, w: end.x + end.w - pad / f.width, h }, words, source: 'typed', agreed: true, alt: null, flag: null, bubbled: true };
  })] };
}
export function buildView(doc, structural) {
  const key = JSON.stringify([[...structural.choices.entries()], [...structural.deleted], structural.order, [...structural.typed.entries()], [...structural.replaced]]);
  const hit = viewCache.get(doc); if (hit && hit.key === key) return hit.view;

  const words = new Map(), lines = new Map();
  const order = structural.order && structural.order.length ? structural.order : doc.frames.map((_, i) => i);
  const frames = order.map((fi) => ({ f: grown(doc.frames[fi], structural.typed.get(fi), fi), fi })).filter(({ fi }) => !structural.deleted.has(fi)).map(({ f, fi }) => {
    const base = f.lines.map((l) => ({ l, typed: false }));
    if (!f.letters) for (const t of structural.typed.get(fi) || []) {
      typedLines(t, f).forEach((tl) => {
        let at = base.length; for (let i = 0; i < base.length; i++) if (base[i].l.box.y > tl.box.y) { at = i; break; }
        base.splice(at, 0, { l: tl, typed: true });
      });
    }
    const ls = base.map(({ l, typed }, li) => {
      const cl = applyChoice(l, structural.choices.get(l.id));
      const line = { id: l.id, fi, li, of: l.of ?? null, text: cl.text, box: cl.box, conf: cl.conf, source: cl.source, agreed: cl.agreed, alt: cl.alt, flag: cl.flag ? { ...cl.flag } : null, resolvedBy: l.resolvedBy || null, bubbled: !!l.bubbled, hidden: structural.replaced.has(l.id), typed: typed || l.source === 'typed', words: [] };
      line.words = cl.words.map((w, wi) => ({ id: `${l.id}.${wi}`, text: w.text, box: w.box, lineId: l.id, fi, li, wi, dim: false, anchor: false, link: null }));
      for (const w of line.words) words.set(w.id, w);
      lines.set(line.id, line);
      return line;
    });
    return { fi, id: f.id, uri: f.uri, t: f.t, width: f.width, height: f.height, pictured: f.pictured ?? f.height, letters: f.letters ?? null, lines: ls, cropTop: 0, cropBottom: 1 };
  });

  const seams = [];
  for (let k = 0; k + 1 < frames.length; k++) {
    const A = frames[k], B = frames[k + 1];
    const s = seamBetween(doc, A.fi, B.fi);
    const out = { index: k, key: `${A.fi}-${B.fi}`, from: A.fi, to: B.fi, method: s.method, gap: !!s.gap, anchorA: null, anchorB: null };
    if (s.method === 'auto' && s.overlap) {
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
      const la = (() => { for (let i = A.lines.length - 1; i >= 0; i--) if (!A.lines[i].hidden && A.lines[i].words.length) return A.lines[i]; return null; })();
      if (la) out.anchorA = la.words[la.words.length - 1];
    }
    if (out.anchorA && out.anchorB) { out.anchorA.link = out.anchorB.id; out.anchorB.link = out.anchorA.id; }
    if (out.anchorA && out.anchorB) { out.anchorA.anchor = true; out.anchorB.anchor = true; }
    seams.push(out);
  }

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
    frames.push({ fi: F.fi, top: y, height: h, fullHeight: W * (F.pictured / F.width), cropTop: F.cropTop * full });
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

/** The words inside a box drawn with the box tool: those whose centre is inside it, on the page where the drag started. */
export function boxWords(a, view, lay) {
  const r = a && a.rect; if (!r || !(r.w > 0) || !(r.h > 0)) return [];
  const y0 = a.y0 ?? r.y;
  const fr = lay.frames.find((f) => y0 >= f.top && y0 <= f.top + f.height); if (!fr) return [];
  const ids = [];
  for (const F of view.frames) {
    if (F.fi !== fr.fi) continue;
    for (const l of F.lines) {
      if (l.hidden) continue;
      for (const w of l.words) {
        if (w.dim) continue;
        const p = lay.wordPx.get(w.id); if (!p) continue;
        const cx = p.x + p.w / 2, cy = p.y + p.h / 2;
        if (cx >= r.x && cx <= r.x + r.w && cy >= r.y && cy <= r.y + r.h) ids.push(w.id);
      }
    }
  }
  return ids;
}

/** Turns a mark or box into the ids of the words it touches (against what is on screen now) so it keeps meaning the same words. */
export function finalize(a, res) {
  if (a.ids) return a;
  if (a.type === 'mark') return { ...a, ids: hitWords(a.path, res.view, res.layout) };
  if (a.type === 'box') return { ...a, ids: boxWords(a, res.view, res.layout) };
  return a;
}

// ---------------------------------------------------------------------------------------------------- resolve
/**
 * @param doc      the document from buildDocument + guessRecipe
 * @param actions  see the top of the file; a mark or box may carry `ids` (finalize) or else is worked out from its path/rect
 * @param width    page width in pixels the layout is computed for
 */
export function resolve(doc, actions, width) {
  const structural = structuralOf(actions, doc.frames.length);
  const view = buildView(doc, structural);
  const lay = layoutView(view, width);
  const marks = [];
  const linked = (id) => { const w = view.words.get(id); return w && w.link ? w.link : null; };
  const withLinks = (ids) => { const out = []; for (const id of ids) for (const k of [id, linked(id)]) if (k) out.push(k); return out; };
  // the app's guess is where the person starts: it is already kept, and already sorted into categories. When they ask for another recipe of the
  // page they start from that one: its lines and what was typed since are kept, and what was marked before no longer counts
  const at = actions.map((a) => a.type).lastIndexOf('recipe'), since = actions.slice(at + 1), mine = at < 0 ? null : new Set(actions[at].lines), typed = since.filter((a) => a.type === 'typed').map((a) => `.${a.id}.`);
  const guessed = [];
  for (const F of view.frames) for (const l of F.lines) if (!l.hidden && (mine ? mine.has(l.id) || (l.source === 'typed' && typed.some((id) => l.id.includes(id))) : l.bubbled)) guessed.push(l);
  const whole = wholeLines(guessed);
  const guessCats = catsForLines(whole.map((rows) => rows.map((l) => l.text).join(' ')), whole.map((rows) => (rows[0].of == null ? letterSize(rows[0]) : 0)));
  const initial = new Map();
  whole.forEach((rows, i) => { for (const l of rows) for (const w of l.words) if (!w.dim) for (const k of withLinks([w.id])) initial.set(k, guessCats[i]); });
  // the person's actions, in the shape the category rules read (ids filtered to words that are on screen, join words kept together)
  const steps = [];
  for (const a of since) {
    if (a.type === 'mark' || a.type === 'box') {
      const mode = a.type === 'box' || a.mode !== 'remove' ? 'add' : 'remove';
      const ids = (a.ids || (a.type === 'box' ? boxWords(a, view, lay) : hitWords(a.path, view, lay))).filter((id) => view.words.has(id));
      if (!ids.length) continue;
      steps.push(a.type === 'box' ? { type: 'box', id: a.id, ids: withLinks(ids), cat: a.cat } : { type: 'mark', mode, ids: withLinks(ids), cat: a.cat });
      const path = a.type === 'box' ? [{ x: a.rect.x, y: a.rect.y }, { x: a.rect.x + a.rect.w, y: a.rect.y + a.rect.h }] : a.path;
      marks.push({ ids, mode, kind: a.type === 'box' ? 'box' : 'swipe', t0: a.t0 ?? 0, t1: a.t1 ?? 0, path });
    } else if (a.type === 'cat') {
      steps.push({ type: 'cat', boxId: a.boxId, cat: a.cat });
    } else if (a.type === 'eraseFrame') {
      // this page only: a join word shown on the neighbouring page stays kept there
      steps.push({ type: 'mark', mode: 'remove', ids: [...view.words.values()].filter((w) => w.fi === a.fi).map((w) => w.id) });
    }
  }
  const r = resolveCats(steps, { initial, active: 'ingredients' });
  const state = new Map(); for (const [id, cat] of r.cats) state.set(id, { cat });
  const keptOf = (w) => state.has(w.id);
  let keptWords = 0; for (const w of view.words.values()) if (!w.dim && keptOf(w)) keptWords++;
  const heights = []; for (const F of view.frames) for (const l of F.lines) if (!l.hidden && l.words.length) heights.push(l.box.h);
  heights.sort((x, y) => x - y);
  const res = { view, layout: lay, state, marks, keptWords, kept: keptOf, seamModes: structural.seamModes, deleted: structural.deleted.size, stitches: new Map(),
    active: r.active, chosen: r.chosen, medianH: heights.length ? heights[Math.floor(heights.length / 2)] : 0 };
  res.stitches = stitchAll(res).stitches;
  return res;
}

/** Rows that are one line of a pasted text stand together; every other row stands by itself. */
function wholeLines(rows) {
  const out = [];
  for (const l of rows) { const last = out[out.length - 1]; if (last && l.of != null && last[last.length - 1].of === l.of) last.push(l); else out.push([l]); }
  return out;
}

/** The lines the given words sit on, as [{ text, h }] in reading order (what the category guess for a box reads). */
export function linesOfIds(res, ids) {
  const want = new Set(ids), out = [];
  for (const rows of wholeLines(res.view.frames.flatMap((F) => F.lines.filter((l) => !l.hidden)))) {
    const ws = rows.flatMap((l) => l.words.filter((w) => want.has(w.id))); if (!ws.length) continue;
    out.push({ text: ws.map((w) => w.text).join(' '), h: rows[0].box.h });
  }
  return out;
}

/** What to draw for one word: 'kept' (in its category's colour) or 'plain' (leave the original picture), its category, and whether it is a join word. */
export function wordLook(res, word) {
  const st = !word.dim ? res.state.get(word.id) : null;
  return { kind: st ? 'kept' : 'plain', cat: st ? st.cat : null, anchor: !!word.anchor };
}

// ---------------------------------------------------------------------------------------------------- the stitch
const norm = (s) => String(s || '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '');
/** The same word read twice: equal ignoring case and punctuation; one misread letter is allowed in a word of four or more letters
 *  with no digit in it (an amount must match exactly). */
function sameWord(a, b) {
  if (!a || !b) return false;
  if (a === b) return true;
  if (/\d/.test(a) || /\d/.test(b) || Math.min(a.length, b.length) < 4) return false;
  return levenshtein(a, b) <= 1;
}

/**
 * How one page's blue words join the ones before them. `acc` is everything so far, `T` this page's tokens. Returns how many
 * leading tokens of T are repeats to drop, whether the rest continues the last line, and what to tell the person.
 */
function decideStitch(acc, T, mode) {
  let k = 0;
  for (let n = Math.min(MAX_REPEAT_WORDS, acc.length, T.length); n >= 1; n--) {
    let ok = true;
    for (let i = 0; i < n; i++) if (!sameWord(acc[acc.length - n + i].norm, T[i].norm)) { ok = false; break; }
    if (ok) { k = n; break; }
  }
  const drop = k > 0 && mode !== 'norepeat' ? k : 0;
  // the rest of the line the repeat started on carries on from the line above; a repeat that was a whole line is followed by a new one
  let cont = drop ? drop < T.length && T[drop].ln === T[drop - 1].ln : !!T[0].mid;
  if (mode === 'newline') cont = false; else if (mode === 'continue') cont = true;
  const kind = drop ? 'repeat' : cont ? 'continue' : 'new';
  const next = mode ? 'auto' : kind === 'repeat' ? 'norepeat' : kind === 'continue' ? 'newline' : 'continue';
  return { drop, cont, info: { kind, next, mode: mode || null, words: T.slice(0, drop).map((t) => t.text).slice(0, 6) } };
}

/** The kept words of every page, stitched. Returns the text and, for each join between two pages that both have blue words, what was decided. */
function stitchAll(res) {
  const seen = new Set(); const stitches = new Map();
  let acc = [], skipped = false, prev = null, prevCount = 0;
  for (const F of res.view.frames) {
    let T = [];
    for (const l of F.lines) {
      if (l.hidden) continue;
      let first = true, sawKept = false;
      l.words.forEach((w, wi) => {
        if (w.dim || !res.kept(w)) return;
        sawKept = true;
        if (seen.has(w.id) || (w.link && seen.has(w.link))) return; // a join word is written once
        seen.add(w.id);
        const t = { text: w.text, norm: norm(w.text), id: w.id, ln: l.of != null ? `#${l.of}` : l.id, cat: res.state.get(w.id).cat, mid: first && l.words.slice(0, wi).some((x) => !x.dim), gap: false, cont: false };
        if (first) { t.gap = skipped && acc.length + T.length > 0; skipped = false; first = false; }
        T.push(t);
      });
      if (first && !sawKept && l.words.some((w) => !w.dim)) skipped = true; // a line with words, none of them blue
    }
    const had = T.length; // blue words this page had before its repeats were dropped
    if (prev && prevCount && T.length && !F.letters) { // (a pasted text runs on from page to page: nothing in it is there twice)
      const key = `${prev.fi}-${F.fi}`;
      const d = decideStitch(acc, T, res.seamModes.get(key));
      stitches.set(key, d.info);
      T = T.slice(d.drop);
      if (T.length) { T[0].cont = d.cont; if (d.cont) T[0].gap = false; }
    }
    acc = acc.concat(T); prev = F; prevCount = had;
  }
  return { acc, stitches };
}

// ---------------------------------------------------------------------------------------------------- results
/** The kept text, one line per page line, in reading order, with the stitches applied. */
export function assemble(res) {
  const { acc } = stitchAll(res);
  const out = []; let cur = null, lastLn = null;
  const flush = () => { if (cur) out.push(cur.join(' ')); cur = null; };
  for (const t of acc) {
    if (cur && (t.ln === lastLn || t.cont)) cur.push(t.text);
    else { flush(); if (t.gap && out.length) out.push(''); cur = [t.text]; }
    lastLn = t.ln;
  }
  flush();
  return out.join('\n').replace(/\n{3,}/g, '\n\n').trim();
}

/** The kept words as lines of one category each, in reading order, with the stitches applied: [{ cat, text }]. engine/livesel.js turns them into text. */
export function assembleLines(res) {
  const { acc } = stitchAll(res);
  const out = []; let cur = null, lastLn = null;
  for (const t of acc) {
    if (cur && (t.ln === lastLn || t.cont) && t.cat === cur.cat) cur.words.push(t.text);
    else { cur = { cat: t.cat, words: [t.text] }; out.push(cur); }
    lastLn = t.ln;
  }
  return out.map((l) => ({ cat: l.cat, text: l.words.join(' ') }));
}

/** The person's drags and boxes as JSON (path, bounding box, time, direction), for reuse and for learning where the app's guess differs from theirs. */
export function strokeJson(res) {
  const W = res.layout.width || 1;
  return res.marks.map((s) => {
    const xs = s.path.map((p) => p.x / W), ys = s.path.map((p) => p.y / W);
    const x = Math.min(...xs), y = Math.min(...ys);
    return { kind: s.kind, path: s.path.map((p) => ({ x: +(p.x / W).toFixed(4), y: +(p.y / W).toFixed(4), t: p.t ?? 0 })), bbox: { x: +x.toFixed(4), y: +y.toFixed(4), w: +(Math.max(...xs) - x).toFixed(4), h: +(Math.max(...ys) - y).toFixed(4) }, t0: s.t0, t1: s.t1, mode: s.mode, words: s.ids.length };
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
