(function(){
"use strict";
if (window.__trLive) return;
// Live-page word selection (Paste Recipe URL, when the page has no recipe data): the pure rules. No DOM in this file, so it runs under
// node --test. tools/swift/livepage.js (the script injected into the in-app browser's web page) is built from this file plus the
// page-side code (tools/patch_ios.py and tools/e2e-livepage.cjs both do that), so the app and the tests share one set of rules.
//
// Everything the person does is a list of actions; resolve() replays the list, so undo and redo are just a shorter or longer list
// (the same idea as engine/recstate.js, the blue-word review). Actions, each one undo step:
//   box ... a rectangle: every word inside takes the box's category (guessed when the box is made)
//   cat ... the person picked another category for the latest box: the words that box still owns change colour
//   mark .. a horizontal swipe: to the right adds the words it touches in the active category, to the left removes them
// A word is identified by an id the page keeps stable (text node + offset), so a category stays with its word when the page scrolls.

const CATEGORIES = [{ id: 'item', label: 'Grocery selection', color: '#2464AD' }];
/** The order the picker loops through, and the order used when a guess is not confident. */
const SEQUENCE = CATEGORIES.map((c) => c.id);
const categoryOf = (id) => CATEGORIES.find((c) => c.id === id) || CATEGORIES[0];
/** The next (dir = 1) or previous (dir = -1) category, looping at both ends. */
const cycle = (id, dir = 1) => { const i = Math.max(0, SEQUENCE.indexOf(id)); return SEQUENCE[(i + (dir < 0 ? -1 : 1) + SEQUENCE.length) % SEQUENCE.length]; };

// ---------------------------------------------------------------------------------------------------- geometry
// A word: { id, text, x, y, w, h, order, blk, head }  (page coordinates; order = reading order; blk = its block of text; head = in a heading)
const centre = (w) => ({ x: w.x + w.w / 2, y: w.y + w.h / 2 });

/** The words whose middle lies inside the rectangle { x, y, w, h }. */
function wordsInRect(words, r) {
  const out = [];
  for (const w of words) { const c = centre(w); if (c.x >= r.x && c.x <= r.x + r.w && c.y >= r.y && c.y <= r.y + r.h) out.push(w); }
  return out;
}

/**
 * The words a horizontal swipe touches. Like the blue-word review, a swipe only touches the line it started on: the words on that line
 * whose middle lies between where the finger started and where it is now. path = [{ x, y }] in page coordinates.
 */
function swipeWords(words, path) {
  if (!path || path.length < 2) return [];
  const a = path[0], b = path[path.length - 1];
  let best = null, bestD = Infinity;
  for (const w of words) {
    const dy = a.y < w.y ? w.y - a.y : a.y > w.y + w.h ? a.y - (w.y + w.h) : 0;
    const dx = a.x < w.x ? w.x - a.x : a.x > w.x + w.w ? a.x - (w.x + w.w) : 0;
    const d = dy * 3 + dx; if (dy <= w.h * 0.6 && dx < 60 && d < bestD) { best = w; bestD = d; }
  }
  if (!best) return [];
  const cy = centre(best).y, lo = Math.min(a.x, b.x), hi = Math.max(a.x, b.x);
  return words.filter((w) => { const c = centre(w); return Math.abs(c.y - cy) <= best.h * 0.55 && c.x >= lo - 1 && c.x <= hi + 1; });
}
const swipeMode = (path) => (path && path.length > 1 && path[path.length - 1].x < path[0].x ? 'remove' : 'add');

// ---------------------------------------------------------------------------------------------------- the guess
const DURATION = /\b\d+(?:[.,]\d+)?\s*(?:-|–|to)?\s*(?:\d+\s*)?(?:min(?:ute)?s?|hrs?|hours?|days?)\b/i;
const TIME_WORDS = /\b(prep(?:aration)?|cook(?:ing)?|total|bake|baking|chill|rest|ready in|marinate|active|inactive|servings?|serves|yield|makes)\b/i;
const QTY = /^(?:\d+(?:[./]\d+)?(?:\s+\d\/\d)?|[¼½¾⅓⅔⅛]|a|an|one|two|three|half)\b/i;
const UNIT = /\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|cloves?|pinch|dash|cans?|sticks?|slices?|pieces?|large|medium|small|packages?|bunch|sprigs?)\b/i;
const VERBS = /^(?:\d+[.)]\s*)?(?:preheat|mix|stir|add|bake|heat|combine|place|cook|bring|serve|whisk|pour|cut|chop|season|remove|let|cover|reduce|simmer|drain|spread|fold|beat|top|transfer|set|in a|in the|using|meanwhile|once|when|after|cream|melt|toss|grease|line|sprinkle|brush|slice|dice|mash|knead|roll|boil|fry|saut[eé]|grill|roast|rinse|wash|peel|stir|blend|process|garnish|taste|continue|repeat|divide|arrange|layer|return|allow)\b/i;
const NOTE = /^(?:notes?|tips?|chef'?s? notes?|storage|storing|make[- ]ahead|variations?|substitut\w+|recipe notes?|nutrition)\b/i;

/** The words of each block (reading order), as strings. */
function blocksOf(words) {
  const by = new Map();
  for (const w of [...words].sort((p, q) => p.order - q.order)) { if (!by.has(w.blk)) by.set(w.blk, []); by.get(w.blk).push(w.text); }
  return [...by.values()].map((a) => a.join(' ').trim()).filter(Boolean);
}

/**
 * The best guess at what the words in a box are. Returns { id, confident, scores }. When no category stands out, `id` is the next one in
 * the default sequence after `previous` (Title first), and confident is false.
 */
function guessCategory(words, previous = null) {
  const sc = { title: 0, notes: 0, time: 0, ingredients: 0, steps: 0 };
  const blocks = blocksOf(words), n = Math.max(1, blocks.length), text = blocks.join(' ');
  const count = words.length;
  if (count) {
    const heads = words.filter((w) => w.head).length / count;
    if (heads >= 0.6 && count <= 14 && !/\d/.test(text)) sc.title += 3;
    if (heads >= 0.6 && count <= 14 && words.some((w) => w.h1)) sc.title += 1;
    const dur = blocks.filter((b) => DURATION.test(b)).length, tw = blocks.filter((b) => TIME_WORDS.test(b)).length;
    if (count <= 30 && dur && tw) sc.time += 3 + (dur === n ? 1 : 0); else if (count <= 20 && dur) sc.time += 2;
    const ing = blocks.filter((b) => QTY.test(b) && UNIT.test(b)).length / n, qty = blocks.filter((b) => QTY.test(b)).length / n;
    if (ing >= 0.5) sc.ingredients += 4; else if (ing >= 0.3 || (qty >= 0.6 && n >= 3)) sc.ingredients += 2;
    if (/^ingredients?\b/i.test(text)) sc.ingredients += 2;
    const verbs = blocks.filter((b) => VERBS.test(b)).length / n, long = blocks.filter((b) => b.split(/\s+/).length >= 8).length / n;
    if (verbs >= 0.5 && long >= 0.5) sc.steps += 4; else if (verbs >= 0.5 || (long >= 0.7 && n >= 2)) sc.steps += 2;
    if (/^(?:instructions?|directions?|method|steps?|preparation)\b/i.test(text)) sc.steps += 2;
    if (blocks.filter((b) => /^\d+[.)]\s/.test(b)).length >= 2) sc.steps += 2;
    if (blocks.some((b) => NOTE.test(b))) sc.notes += 4;
  }
  const ranked = Object.entries(sc).sort((a, b) => b[1] - a[1]);
  const [top, second] = ranked;
  if (top[1] >= 3 && top[1] - second[1] >= 2) return { id: top[0], confident: true, scores: sc };
  return { id: previous ? cycle(previous, 1) : SEQUENCE[0], confident: false, scores: sc };
}

// ---------------------------------------------------------------------------------------------------- the action list
/**
 * Replays the actions. Returns { cats: Map(wordId -> categoryId), active, lastBox, chosen }.
 * The newest box wins: a word inside two boxes belongs to the one made later; words outside it keep what they had. Picking another
 * category for a box only changes the words that box still owns (a newer box, or a swipe, may have taken some).
 * `initial` (wordId -> categoryId) is where the person starts (the app's own guess in the review screens); `active` is the category a
 * swipe uses before any box or choice was made. `chosen` says whether the person has made a box or picked a category yet.
 */
function resolve(actions, { initial = null, active: startActive = SEQUENCE[0] } = {}) {
  const cats = new Map(initial || []), owner = new Map(), boxCat = new Map();
  let active = startActive, lastBox = null, chosen = false;
  actions.forEach((a, i) => {
    if (a.type === 'box') {
      const cat = a.cat || active; chosen = true;
      boxCat.set(a.id, cat); lastBox = a.id; active = cat;
      for (const id of a.ids) { cats.set(id, cat); owner.set(id, a.id); }
    } else if (a.type === 'cat') {
      if (!boxCat.has(a.boxId)) return;
      chosen = true;
      boxCat.set(a.boxId, a.cat);
      if (a.boxId === lastBox) active = a.cat;
      for (const [id, o] of owner) if (o === a.boxId) cats.set(id, a.cat);
    } else if (a.type === 'mark') {
      if (a.mode === 'remove') { for (const id of a.ids) { cats.delete(id); owner.delete(id); } }
      else { const cat = a.cat || active; for (const id of a.ids) { cats.set(id, cat); owner.set(id, `m${i}`); } }
    }
  });
  return { cats, active, lastBox, chosen };
}

// ---------------------------------------------------------------------------------------------------- the result
/** The selected words as lines of one category each, in reading order: [{ cat, text }]. A line is one block of the page (a list item, a paragraph). */
function assemble(words, cats) {
  const lines = [];
  let cur = null;
  for (const w of [...words].sort((a, b) => a.order - b.order)) {
    const cat = cats.get(w.id); if (!cat) { continue; }
    if (cur && cur.blk === w.blk && cur.cat === cat) cur.words.push(w.text);
    else { cur = { cat, blk: w.blk, words: [w.text] }; lines.push(cur); }
  }
  return lines.map((l) => ({ cat: l.cat, text: l.words.join(' ').replace(/\s+/g, ' ').trim() })).filter((l) => l.text);
}

/** A line that is only a section heading ("Ingredients"): the text below puts its own headings in, so a selected one is not repeated. */
const HEADING_ONLY = /^\W*(ingredients?|directions?|instructions?|method|steps?|preparation|notes?|tips?)\W*$/i;
/** Times printed on one line ("Prep Time: 5 minutes Bake Time: 60 minutes") are cut before each label, one per line, so each is read on its own. */
const TIME_SPLIT = /\s+(?=(?:prep(?:aration)?|cook(?:ing)?|bake|baking|total|cool(?:ing)?|chill(?:ing)?|rest(?:ing)?|marinat(?:e|ing)|active|yield|serves|makes)\b)/i;

/**
 * The plain text the importer reads (the same text the blue-word review used to hand over): the title, the times, then Ingredients,
 * Directions and Notes under headings the parser knows. Order within each part is the page's order.
 */
function linesToText(lines) {
  const of = (c) => lines.filter((l) => l.cat === c).flatMap((l) => (c === 'time' ? l.text.split(TIME_SPLIT) : [l.text]))
    .map((t) => t.trim()).filter((t) => t && !(c !== 'title' && c !== 'time' && HEADING_ONLY.test(t)));
  const out = [];
  const title = of('title'); if (title.length) out.push(title.join(' '));
  const time = of('time'); if (time.length) out.push(time.join('\n'));
  const ing = of('ingredients'); if (ing.length) out.push(['Ingredients', ...ing].join('\n'));
  const steps = of('steps'); if (steps.length) out.push(['Directions', ...steps].join('\n'));
  const notes = of('notes'); if (notes.length) out.push(['Notes', ...notes].join('\n'));
  return out.join('\n\n');
}

// The floating category picker: a small label in the category's colour with an arrow either side. Swipe the label (left = next, right =
// previous) or tap an arrow to change the category; both loop. Tap the label to accept. Plain DOM and no imports, so the same code runs in
// the app's review screen and inside the in-app browser's page (tools/livebundle.* joins it into the injected script).
// categoryOf(id) -> { id, label, color }; the caller owns the list of categories and what changing one means (onStep).

/**
 * @param o.categoryOf  looks a category up by id
 * @param o.onStep      (dir) => void, dir is 1 (next) or -1 (previous)
 * @param o.onAccept    () => void, the label was tapped
 * @param o.label       the spoken name of the whole control
 * @returns { el, show(catId), set(catId), hide(), visible }
 */
function createPicker({ categoryOf, onStep, onAccept, label = 'What is the boxed text?' }) {
  const el = document.createElement('div'); el.setAttribute('data-tr-live', ''); el.setAttribute('role', 'group'); el.setAttribute('aria-label', label); el.setAttribute('aria-live', 'polite');
  Object.assign(el.style, { position: 'fixed', left: '50%', transform: 'translateX(-50%)', bottom: 'calc(14px + env(safe-area-inset-bottom, 0px))', zIndex: '2147483647', display: 'none', alignItems: 'center', gap: '6px', padding: '6px', borderRadius: '30px', background: 'rgba(255,255,255,.96)', boxShadow: '0 2px 14px rgba(0,0,0,.35)', font: '600 17px -apple-system, system-ui, sans-serif', touchAction: 'none', userSelect: 'none', webkitUserSelect: 'none' });
  const pill = (name, onTap, extra) => {
    const b = document.createElement('div'); b.setAttribute('role', 'button'); b.setAttribute('aria-label', name); b.tabIndex = 0;
    Object.assign(b.style, Object.assign({ minWidth: '48px', height: '48px', borderRadius: '24px', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#fff', cursor: 'pointer', boxSizing: 'border-box' }, extra || {}));
    b.addEventListener('click', (e) => { e.stopPropagation(); onTap(); }); return b;
  };
  const prev = pill('Previous category', () => onStep(-1), { background: '#555', fontSize: '22px' }); prev.textContent = '‹';
  const next = pill('Next category', () => onStep(1), { background: '#555', fontSize: '22px' }); next.textContent = '›';
  const lab = pill('Accept category', () => onAccept(), { padding: '0 22px', minWidth: '130px', fontSize: '19px' });
  el.append(prev, lab, next);
  let visible = false;
  const set = (id) => { const c = categoryOf(id); lab.style.background = c.color; lab.textContent = c.label; lab.setAttribute('aria-label', `${c.label}. Tap to accept. Swipe or use the arrows to change.`); };
  // a sideways swipe on the label steps once; the click that follows it is swallowed (a press clears a stale flag first)
  let p = null;
  el.addEventListener('pointerdown', (e) => { el._swallow = false; p = { id: e.pointerId, x: e.clientX, moved: false }; });
  el.addEventListener('pointermove', (e) => { if (!p || e.pointerId !== p.id || p.moved) return; const dx = e.clientX - p.x; if (Math.abs(dx) >= 28) { p.moved = true; p.suppress = true; onStep(dx < 0 ? 1 : -1); } });
  const end = (e) => { if (p && e.pointerId === p.id) { const s = p.suppress; p = null; if (s) el._swallow = true; } };
  el.addEventListener('pointerup', end); el.addEventListener('pointercancel', end);
  el.addEventListener('click', (e) => { if (el._swallow) { el._swallow = false; e.stopPropagation(); e.stopImmediatePropagation(); } }, true);
  return { el, set, show(id) { set(id); el.style.display = 'flex'; visible = true; }, hide() { el.style.display = 'none'; visible = false; }, get visible() { return visible; } };
}

// Live-page word selection: the part that runs inside the in-app browser's web page (Paste Recipe URL, when the page has no recipe
// data). tools/patch_ios.py puts engine/livesel.js (the rules) in front of this file and wraps both in one function, then injects
// the result into the page. It reads the page's own words and where they are (nothing is photographed or read by OCR), draws colour
// over them, and talks to the app through window.webkit.messageHandlers.trLive.
//
// Touch: up and down is the page scrolling (touch-action is pan-y, so the browser keeps vertical drags and we never see them). A mostly
// horizontal drag is a mark: to the right adds the words it touches in the active category, to the left takes them away. With the box
// tool on the page does not scroll and one drag draws one box; letting go ends the tool and shows the category picker for that box.
/* global CATEGORIES, SEQUENCE, categoryOf, cycle, wordsInRect, swipeWords, swipeMode, guessCategory, resolve, assemble, createPicker */

const AXIS_PX = 10, AXIS_RATIO = 1.4, TAP_PX = 8, MIN_MARK_PX = 14, MIN_BOX_PX = 12, EDGE_PX = 70;
const SKIP = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEXTAREA', 'SELECT', 'OPTION', 'BUTTON', 'SVG', 'IFRAME', 'CANVAS', 'HEAD', 'TITLE']);
const root = document.documentElement;
const post = (m) => { try { window.webkit.messageHandlers.trLive.postMessage(m); } catch (e) { /* not inside the app (tests) */ } };
const notes = [];                       // everything said to the app, for tests
const say = (text) => { notes.push(text); post({ type: 'say', text }); };

// ---- the page's words
let words = [], byId = new Map(), lay = 0;
const serials = new WeakMap(); let serial = 0;
const sid = (n) => { let s = serials.get(n); if (!s) { s = ++serial; serials.set(n, s); } return s; };
const styleCache = new Map();
function lookOf(el) {
  let o = styleCache.get(el); if (o) return o;
  const cs = getComputedStyle(el);
  const parent = el.parentElement ? lookOf(el.parentElement) : { hidden: false, fixed: false };
  o = { hidden: parent.hidden || cs.display === 'none' || cs.visibility === 'hidden' || cs.visibility === 'collapse' || parseFloat(cs.opacity) === 0,
    fixed: parent.fixed || cs.position === 'fixed' || cs.position === 'sticky', inline: /^inline/.test(cs.display) || cs.display === 'contents', cs };
  styleCache.set(el, o); return o;
}
function blockOf(el) { let e = el; while (e && e.parentElement && lookOf(e).inline) e = e.parentElement; return e; }

function scan() {
  styleCache.clear();
  const out = [], sx = window.pageXOffset, sy = window.pageYOffset, range = document.createRange();
  const walker = document.createTreeWalker(document.body || root, NodeFilter.SHOW_TEXT, {
    acceptNode: (n) => { const p = n.parentElement; if (!p || SKIP.has(p.tagName.toUpperCase()) || p.closest('[data-tr-live]') || !n.nodeValue.trim()) return NodeFilter.FILTER_REJECT; return NodeFilter.FILTER_ACCEPT; } });
  let order = 0, node;
  while ((node = walker.nextNode())) {
    const el = node.parentElement, look = lookOf(el);
    if (look.hidden || look.fixed) continue;               // hidden text, and headers or banners that stay on the screen while the page scrolls
    const blk = sid(blockOf(el)), head = !!el.closest('h1,h2,h3,h4,[role=heading]'), h1 = !!el.closest('h1');
    const re = /\S+/g; let m; const text = node.nodeValue;
    while ((m = re.exec(text))) {
      range.setStart(node, m.index); range.setEnd(node, m.index + m[0].length);
      const r = range.getClientRects()[0]; if (!r || r.width < 1 || r.height < 1) continue;
      out.push({ el, id: `${sid(node)}:${m.index}`, text: m[0], x: r.left + sx, y: r.top + sy, w: r.width, h: r.height, order: order++, blk, head, h1 });
    }
  }
  words = out; byId = new Map(out.map((w) => [w.id, w])); lay++;
}

// ---- the action history (every one is one undo step)
let actions = [], redoStack = [], state = resolve([]), boxSeq = 0, boxMode = false, mode = "browse", picker = null, drag = null;
const catOfBox = new Map();
function push(a) { actions.push(a); redoStack = []; refresh(); }
function undo() { if (!actions.length) return; redoStack.push(actions.pop()); closePickerIfGone(); refresh(); }
function redo() { if (!redoStack.length) return; actions.push(redoStack.pop()); refresh(); }
function closePickerIfGone() { if (picker && !actions.some((a) => a.type === 'box' && a.id === picker.boxId)) hidePicker(); }
function refresh() {
  state = resolve(actions); paint(); if (picker) syncPicker(); report();
}
function report() { post({ type: 'state', canUndo: actions.length > 0, canRedo: redoStack.length > 0, boxMode, selected: state.cats.size, picker: !!picker }); }

// ---- drawing: one layer in page coordinates, so it scrolls with the page and stays on the words
const layer = document.createElement('div'); layer.setAttribute('data-tr-live', '');
Object.assign(layer.style, { position: 'absolute', left: '0px', top: '0px', width: '0px', height: '0px', zIndex: '2147483646', pointerEvents: 'none', overflow: 'visible' });
const trail = document.createElement('div'); trail.setAttribute('data-tr-live', '');
Object.assign(trail.style, { position: 'absolute', left: '0px', top: '0px', width: '0px', height: '0px', zIndex: '2147483647', pointerEvents: 'none', overflow: 'visible' });
const rgba = (hex, a) => { const n = parseInt(hex.slice(1), 16); return `rgba(${n >> 16},${(n >> 8) & 255},${n & 255},${a})`; };
function runs(list) {                       // contiguous words on one line become one rectangle
  const sorted = [...list].sort((a, b) => a.order - b.order), out = [];
  let cur = null;
  for (const w of sorted) {
    if (cur && Math.abs((cur.y + cur.h / 2) - (w.y + w.h / 2)) < Math.min(cur.h, w.h) * 0.5 && w.x - (cur.x + cur.w) < Math.max(cur.h, w.h) * 0.9 && w.x >= cur.x) { const r = Math.max(cur.x + cur.w, w.x + w.w), t = Math.min(cur.y, w.y), b = Math.max(cur.y + cur.h, w.y + w.h); cur.w = r - cur.x; cur.y = t; cur.h = b - t; }
    else { cur = { x: w.x, y: w.y, w: w.w, h: w.h }; out.push(cur); }
  }
  return out;
}
function paint(preview) {                  // preview: { ids: Set, cat } shown while a drag is still going
  layer.textContent = '';
  const by = new Map();
  const add = (w, cat) => { if (!by.has(cat)) by.set(cat, []); by.get(cat).push(w); };
  const shown = preview ? new Map(state.cats) : state.cats;
  if (preview) for (const id of preview.ids) shown.set(id, preview.cat);
  if (preview && preview.remove) for (const id of preview.remove) shown.delete(id);
  for (const [id, cat] of shown) { const w = byId.get(id); if (w) add(w, cat); }
  for (const [cat, list] of by) {
    const c = categoryOf(cat);
    for (const r of runs(list)) {
      const d = document.createElement('div');
      Object.assign(d.style, { position: 'absolute', left: `${r.x - 2}px`, top: `${r.y - 1}px`, width: `${r.w + 4}px`, height: `${r.h + 2}px`, background: rgba(c.color, 0.34), borderRadius: '4px', boxShadow: `inset 0 -2px 0 ${rgba(c.color, 0.95)}` });
      layer.appendChild(d);
    }
  }
}
function drawTrail() {
  trail.textContent = '';
  if (!drag) return;
  const d = document.createElement('div');
  if (drag.kind === 'box') {
    const r = boxRect(drag), c = categoryOf(drag.guess ? drag.guess.id : SEQUENCE[0]);
    Object.assign(d.style, { position: 'absolute', left: `${r.x}px`, top: `${r.y}px`, width: `${r.w}px`, height: `${r.h}px`, border: `2.5px dashed ${c.color}`, background: rgba(c.color, 0.08), borderRadius: '6px', boxSizing: 'border-box' });
  } else if (drag.axis === 'h') {
    const a = drag.path[0], b = drag.path[drag.path.length - 1], remove = b.x < a.x;
    Object.assign(d.style, { position: 'absolute', left: `${Math.min(a.x, b.x)}px`, top: `${a.y - 5}px`, width: `${Math.abs(b.x - a.x)}px`, height: '10px', borderRadius: '5px', background: remove ? 'rgba(255,255,255,.9)' : rgba(categoryOf(state.active).color, 0.6), border: remove ? '2px dotted #444' : '0' });
  }
  trail.appendChild(d);
}

// ---- the category picker (engine/catpicker.js): a small floating label with arrows; swipe it (or tap an arrow) to change the category, tap the label to accept
const pickerUi = createPicker({ categoryOf, onStep: (dir) => pickCategory(dir), onAccept: () => hidePicker() });
const pickerEl = pickerUi.el;
function showPicker(boxId) { picker = { boxId }; pickerUi.show(catOfBox.get(boxId) || state.active); report(); }
function hidePicker() { if (!picker) return; picker = null; pickerUi.hide(); report(); }
function syncPicker() { pickerUi.set(catOfBox.get(picker.boxId) || state.active); }
function currentBoxCat() { const a = actions.filter((x) => x.type === 'cat' && x.boxId === picker.boxId).pop(), b = actions.find((x) => x.type === 'box' && x.id === picker.boxId); return a ? a.cat : (b ? b.cat : state.active); }
function pickCategory(dir) {
  if (!picker) return;
  const next = cycle(currentBoxCat(), dir);
  catOfBox.set(picker.boxId, next);
  push({ type: 'cat', boxId: picker.boxId, cat: next });
  say(`${categoryOf(next).label}`);
}

// ---- touch
const boxRect = (d) => { const a = d.path[0], b = d.path[d.path.length - 1]; return { x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(b.x - a.x), h: Math.abs(b.y - a.y) }; };
const toPage = (e) => ({ x: e.clientX + window.pageXOffset, y: e.clientY + window.pageYOffset });
let raf = 0, autoScroll = 0, timer = 0;
function schedule() { if (!raf) raf = requestAnimationFrame(() => { raf = 0; frame(); }); }
function frame() {
  if (!drag) return;
  if (drag.kind === 'box') {
    const inside = wordsInRect(words, boxRect(drag));
    drag.guess = inside.length ? {id:'item'} : null;
    paint(drag.guess ? { ids: new Set(inside.map((w) => w.id)), cat: drag.guess.id } : null);
  } else if (drag.axis === 'h') {
    const hit = swipeWords(words, drag.path), mode = swipeMode(drag.path);
    paint(mode === 'remove' ? { ids: new Set(), remove: hit.map((w) => w.id) } : { ids: new Set(hit.map((w) => w.id)), cat: state.active });
  }
  drawTrail();
}
const styleKeys = ['touch-action','-webkit-user-select','user-select','-webkit-touch-callout'];
let savedStyles = null;
let virtualCapture = false;
function setStyle(next) {
  if (next === 'browse') {
    if (savedStyles) for (const k of styleKeys) {
      if (savedStyles[k][0]) root.style.setProperty(k, savedStyles[k][0], savedStyles[k][1]);
      else root.style.removeProperty(k);
    }
    savedStyles = null;
    return;
  }
  if (!savedStyles) savedStyles = Object.fromEntries(styleKeys.map(k => [k,[root.style.getPropertyValue(k),root.style.getPropertyPriority(k)]]));
  root.style.setProperty('touch-action', next === 'box' ? 'none' : 'pan-y');
  for (const k of styleKeys.slice(1)) root.style.setProperty(k, 'none');
}
function setMode(next, virtual = virtualCapture) {
  if (!['browse','box','mark'].includes(next)) next = 'browse';
  virtualCapture = !!virtual;
  abortDrag();
  hidePicker();
  if (next !== 'browse') {
    scan();
    if (!words.length) next = 'browse';
  }
  mode = next; boxMode = mode === 'box';
  setStyle(mode);
  if (boxMode) say('Drag a box around the words you want.');
  refresh();
  return mode;
}
function setBox(on) { return setMode(on ? 'box' : 'browse'); }
function abortDrag() { drag = null; stopAuto(); trail.textContent = ''; paint(); }
function stopAuto() { if (timer) { clearInterval(timer); timer = 0; } }
function startAuto() {                       // dragging a box near the top or bottom of the screen scrolls the page
  stopAuto();
  timer = setInterval(() => {
    if (!drag || drag.kind !== 'box') return stopAuto();
    const h = window.innerHeight; let dy = 0;
    if (drag.cy < EDGE_PX) dy = -Math.ceil((EDGE_PX - drag.cy) / 5); else if (drag.cy > h - EDGE_PX) dy = Math.ceil((drag.cy - (h - EDGE_PX)) / 5);
    if (!dy) return;
    const before = window.pageYOffset; window.scrollBy(0, dy);
    if (window.pageYOffset !== before) { drag.path[1] = { x: drag.cx + window.pageXOffset, y: drag.cy + window.pageYOffset }; schedule(); }
  }, 16);
}
function endDrag() {
  const d = drag; drag = null; stopAuto(); trail.textContent = ''; if (!d) return;
  if (d.kind === 'box') {
    const r = boxRect(d);
    if (r.w < MIN_BOX_PX || r.h < MIN_BOX_PX) { paint(); return; }            // a tap: the tool stays on
    const inside = wordsInRect(words, r);
    setBox(false);                                                               // one box, then back to normal
    if (!inside.length) { paint(); say('No words in that box.'); return; }
    const guess = {id:'item'}, id = `b${++boxSeq}`;
    catOfBox.set(id, guess.id);
    push({ type: 'box', id, ids: inside.map((w) => w.id), cat: guess.id });
    say('Text selected. Review to choose the grocery aisle.');
    return;
  }
  if (d.moved < TAP_PX) { paint(); return; }
  const first = d.path[0], last = d.path[d.path.length - 1];
  if (d.axis !== 'h' || Math.abs(last.x - first.x) < MIN_MARK_PX) { paint(); return; }
  const hit = swipeWords(words, d.path).map((w) => w.id), mode = swipeMode(d.path);
  if (!hit.length) { paint(); return; }
  if (mode === 'remove' ? !hit.some((id) => state.cats.has(id)) : hit.every((id) => state.cats.get(id) === state.active)) { paint(); return; }   // nothing would change
  hidePicker();
  push({ type: 'mark', mode, ids: hit, cat: state.active });
}
function onDown(e) {
  swallowUntil = 0; // a new pointer is never the click generated by the previous box
  if (mode === 'browse') return;
  if (mode === 'mark' && e.target?.closest?.('a,button,input,select,textarea,summary,label,[role=button],[role=link],[role=tab],[role=menuitem],[contenteditable]')) return;
  if (e.pointerType === 'mouse' && e.button !== 0) return;
  if (pickerEl.contains(e.target)) return;
  if (drag) { abortDrag(); return; }                                          // a second finger is not a mark
  if (e.pointerType === 'mouse') { try { root.setPointerCapture(e.pointerId); } catch (x) { /* ignore */ } }
  const p = toPage(e);
  drag = { id: e.pointerId, type: e.pointerType, kind: boxMode ? 'box' : 'swipe', path: boxMode ? [p, p] : [p], x0: e.clientX, y0: e.clientY, cx: e.clientX, cy: e.clientY, moved: 0, axis: boxMode ? 'box' : null };
  if (boxMode) { e.preventDefault(); startAuto(); schedule(); }
}
function onMove(e) {
  if (!drag || e.pointerId !== drag.id) return;
  const dx = e.clientX - drag.x0, dy = e.clientY - drag.y0; drag.cx = e.clientX; drag.cy = e.clientY;
  drag.moved = Math.max(drag.moved, Math.hypot(dx, dy));
  if (drag.kind === 'box') { e.preventDefault(); drag.path[1] = toPage(e); schedule(); return; }
  if (!drag.axis && drag.moved >= AXIS_PX) drag.axis = Math.abs(dx) >= AXIS_RATIO * Math.abs(dy) ? 'h' : 'v';
  if (drag.axis === 'v') { if (drag.type === 'mouse') window.scrollBy(0, -(e.movementY || 0)); return; }
  if (drag.axis === 'h') { e.preventDefault(); drag.path.push(toPage(e)); schedule(); }
}
let swallowUntil = 0;
const onUp = (e) => {
  if (!drag || e.pointerId !== drag.id) return;
  if (drag.kind === 'box' || (drag.moved >= TAP_PX && drag.axis === 'h')) swallowUntil = performance.now()+400;
  endDrag();
};
const onCancel = (e) => { if (drag && e.pointerId===drag.id) { if (boxMode) setMode('browse'); else abortDrag(); } };
const onClick = (e) => {
  if (e.detail === 0 || pickerEl.contains(e.target)) return;
  if (mode === 'box' || (swallowUntil && performance.now() < swallowUntil)) {
    swallowUntil = 0; e.preventDefault(); e.stopImmediatePropagation();
  }
};
let rescanTimer = 0;
const rescan = () => {
  if (mode === 'browse') return;
  clearTimeout(rescanTimer);
  rescanTimer = setTimeout(() => { if (mode !== 'browse' && !drag) { scan(); refresh(); } },250);
};

// ---- start
function init() {
  root.appendChild(layer); root.appendChild(trail); root.appendChild(pickerEl);
  document.addEventListener('pointerdown', onDown, { capture: true, passive: false });
  document.addEventListener('pointermove', onMove, { capture: true, passive: false });
  document.addEventListener('pointerup', onUp, true); document.addEventListener('pointercancel', onCancel, true);
  document.addEventListener('click', onClick, true);
  window.addEventListener('resize', rescan);
  window.addEventListener('load', rescan);
  try { new MutationObserver((ms) => { if (ms.some((m) => !m.target.closest || !m.target.closest('[data-tr-live]'))) rescan(); }).observe(document.body, { childList: true, subtree: true, characterData: true }); } catch (x) { /* optional */ }
  try { new ResizeObserver(rescan).observe(document.body); } catch (x) { /* optional */ }
  report();
}
// Context belongs only to explicitly selected words. Retailers often split cents
// into superscripts, and keep the human-readable value in a nearby aria-label.
function selectedPriceHints() {
  const hints = new Set();
  const priced = /\$\s*\d|(?:^|\s)\d+\.\d{2}\s*(?:USD|dollars)/i;
  for (const w of words) {
    if (!state.cats.has(w.id) || !/\$|^\d/.test(w.text)) continue;
    let el = w.el;
    for (let i=0; el && i<4; i++,el=el.parentElement) {
      const label = (el.getAttribute('aria-label') || el.getAttribute('content') || '').trim();
      if (label.length && label.length<105 && priced.test(label)) {hints.add(label); break;}
      const raw = (el.innerText || '').trim();
      if (raw.length>90 || el.getBoundingClientRect().height>130) break;
      if (priced.test(raw) && /\$\s*\d+(?:\.\d{2}|\s+\d{2}\b)/.test(raw)) {hints.add(raw); break;}
    }
    if (hints.size>=8) break;
  }
  return [...hints];
}
function result() {
  const lines = assemble(words, state.cats);
  return { url: location.href, title: document.title || '', lines, priceHints: selectedPriceHints(), count: state.cats.size };
}
window.__trLive = { init, setBox, setMode, undo, redo, result, say, get mode() { return mode; }, get words() { return words; }, get state() { return state; }, get actions() { return actions.slice(); }, get redoCount() { return redoStack.length; },
  get boxMode() { return boxMode; }, get picker() { return picker ? { boxId: picker.boxId, cat: currentBoxCat() } : null; }, get notes() { return notes; }, rescan: () => { scan(); refresh(); }, accept: hidePicker, pickCategory };
init();

})();
