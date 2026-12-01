// Live-page word selection: the part that runs inside the in-app browser's web page (Paste Recipe URL, when the page has no recipe
// data). tools/patch_ios.py puts engine/livesel.js (the rules) in front of this file and wraps both in one function, then injects
// the result into the page. It reads the page's own words and where they are (nothing is photographed or read by OCR), draws colour
// over them, and talks to the app through window.webkit.messageHandlers.trLive.
//
// Touch: up and down is the page scrolling (touch-action is pan-y, so the browser keeps vertical drags and we never see them). A mostly
// horizontal drag is a mark: to the right adds the words it touches in the active category, to the left takes them away. With the box
// tool on the page does not scroll and one drag draws one box; letting go ends the tool and shows the category picker for that box.
/* global CATEGORIES, SEQUENCE, categoryOf, cycle, wordsInRect, swipeWords, swipeMode, guessCategory, resolve, assemble */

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
      out.push({ id: `${sid(node)}:${m.index}`, text: m[0], x: r.left + sx, y: r.top + sy, w: r.width, h: r.height, order: order++, blk, head, h1 });
    }
  }
  words = out; byId = new Map(out.map((w) => [w.id, w])); lay++;
}

// ---- the action history (every one is one undo step)
let actions = [], redoStack = [], state = resolve([]), boxSeq = 0, boxMode = false, picker = null, drag = null;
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

// ---- the category picker: a small floating label with arrows; swipe it (or tap an arrow) to change the category, tap the label to accept
const pickerEl = document.createElement('div'); pickerEl.setAttribute('data-tr-live', ''); pickerEl.setAttribute('role', 'group'); pickerEl.setAttribute('aria-label', 'What is the boxed text?');
Object.assign(pickerEl.style, { position: 'fixed', left: '50%', transform: 'translateX(-50%)', bottom: 'calc(14px + env(safe-area-inset-bottom, 0px))', zIndex: '2147483647', display: 'none', alignItems: 'center', gap: '6px', padding: '6px', borderRadius: '30px', background: 'rgba(255,255,255,.96)', boxShadow: '0 2px 14px rgba(0,0,0,.35)', font: '600 17px -apple-system, system-ui, sans-serif', touchAction: 'none', userSelect: 'none', webkitUserSelect: 'none' });
function pill(label, onTap, extra) {
  const b = document.createElement('div'); b.setAttribute('role', 'button'); b.setAttribute('aria-label', label); b.tabIndex = 0;
  Object.assign(b.style, Object.assign({ minWidth: '48px', height: '48px', borderRadius: '24px', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#fff', cursor: 'pointer', boxSizing: 'border-box' }, extra || {}));
  b.addEventListener('click', (e) => { e.stopPropagation(); onTap(); }); return b;
}
const prevBtn = pill('Previous category', () => pickCategory(-1), { background: '#555', fontSize: '22px' }); prevBtn.textContent = '‹';
const nextBtn = pill('Next category', () => pickCategory(1), { background: '#555', fontSize: '22px' }); nextBtn.textContent = '›';
const labelBtn = pill('Accept category', () => hidePicker(), { padding: '0 22px', minWidth: '130px', fontSize: '19px' });
pickerEl.append(prevBtn, labelBtn, nextBtn);
function showPicker(boxId) { picker = { boxId }; pickerEl.style.display = 'flex'; syncPicker(); report(); }
function hidePicker() { if (!picker) return; picker = null; pickerEl.style.display = 'none'; report(); }
function syncPicker() {
  const cat = catOfBox.get(picker.boxId) || state.active, c = categoryOf(cat);
  labelBtn.style.background = c.color; labelBtn.textContent = c.label;
  labelBtn.setAttribute('aria-label', `${c.label}. Tap to accept. Swipe or use the arrows to change.`); pickerEl.setAttribute('aria-live', 'polite');
}
function currentBoxCat() { const a = actions.filter((x) => x.type === 'cat' && x.boxId === picker.boxId).pop(), b = actions.find((x) => x.type === 'box' && x.id === picker.boxId); return a ? a.cat : (b ? b.cat : state.active); }
function pickCategory(dir) {
  if (!picker) return;
  const next = cycle(currentBoxCat(), dir);
  catOfBox.set(picker.boxId, next);
  push({ type: 'cat', boxId: picker.boxId, cat: next });
  say(`${categoryOf(next).label}`);
}
// swipe on the label: left goes to the next category, right to the previous; both loop
(function wirePicker() {
  let p = null;
  pickerEl.addEventListener('pointerdown', (e) => { pickerEl._swallow = false; p = { id: e.pointerId, x: e.clientX, moved: false }; });
  pickerEl.addEventListener('pointermove', (e) => { if (!p || e.pointerId !== p.id || p.moved) return; const dx = e.clientX - p.x; if (Math.abs(dx) >= 28) { p.moved = true; p.suppress = true; pickCategory(dx < 0 ? 1 : -1); } });
  const end = (e) => { if (p && e.pointerId === p.id) { const s = p.suppress; p = null; if (s) pickerEl._swallow = true; } };
  pickerEl.addEventListener('pointerup', end); pickerEl.addEventListener('pointercancel', end);
  pickerEl.addEventListener('click', (e) => { if (pickerEl._swallow) { pickerEl._swallow = false; e.stopPropagation(); e.stopImmediatePropagation(); } }, true);
})();

// ---- touch
const boxRect = (d) => { const a = d.path[0], b = d.path[d.path.length - 1]; return { x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(b.x - a.x), h: Math.abs(b.y - a.y) }; };
const toPage = (e) => ({ x: e.clientX + window.pageXOffset, y: e.clientY + window.pageYOffset });
let raf = 0, autoScroll = 0, timer = 0;
function schedule() { if (!raf) raf = requestAnimationFrame(() => { raf = 0; frame(); }); }
function frame() {
  if (!drag) return;
  if (drag.kind === 'box') {
    const inside = wordsInRect(words, boxRect(drag));
    drag.guess = inside.length ? guessCategory(inside, state.active) : null;
    paint(drag.guess ? { ids: new Set(inside.map((w) => w.id)), cat: drag.guess.id } : null);
  } else if (drag.axis === 'h') {
    const hit = swipeWords(words, drag.path), mode = swipeMode(drag.path);
    paint(mode === 'remove' ? { ids: new Set(), remove: hit.map((w) => w.id) } : { ids: new Set(hit.map((w) => w.id)), cat: state.active });
  }
  drawTrail();
}
function setAction(on) { root.style.touchAction = on ? 'none' : 'pan-y'; }
function setBox(on) {
  boxMode = !!on && words.length > 0; setAction(boxMode);
  if (boxMode) { hidePicker(); say('Drag a box around the words you want.'); }
  report();
}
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
    const guess = guessCategory(inside, state.active), id = `b${++boxSeq}`;
    catOfBox.set(id, guess.id);
    push({ type: 'box', id, ids: inside.map((w) => w.id), cat: guess.id });
    showPicker(id); say(guess.confident ? `${categoryOf(guess.id).label}?` : `${categoryOf(guess.id).label}? Swipe the label to change it.`);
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
const onUp = (e) => { if (drag && e.pointerId === drag.id) { suppressClick = drag.moved >= TAP_PX && drag.axis !== 'v'; endDrag(); } };
let suppressClick = false;
const onCancel = (e) => { if (drag && e.pointerId === drag.id) abortDrag(); };      // the browser took it as a scroll
const onClick = (e) => { if ((suppressClick || boxMode) && !pickerEl.contains(e.target)) { suppressClick = false; e.preventDefault(); e.stopPropagation(); } };
let rescanTimer = 0;
const rescan = () => { clearTimeout(rescanTimer); rescanTimer = setTimeout(() => { scan(); refresh(); }, 250); };

// ---- start
function init() {
  scan();
  root.appendChild(layer); root.appendChild(trail); root.appendChild(pickerEl);
  setAction(false);
  root.style.webkitUserSelect = 'none'; root.style.userSelect = 'none'; root.style.webkitTouchCallout = 'none';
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
function result() {
  const lines = assemble(words, state.cats);
  return { url: location.href, title: document.title || '', lines, count: state.cats.size };
}
window.__trLive = { init, setBox, undo, redo, result, say, get words() { return words; }, get state() { return state; }, get actions() { return actions.slice(); }, get redoCount() { return redoStack.length; },
  get boxMode() { return boxMode; }, get picker() { return picker ? { boxId: picker.boxId, cat: currentBoxCat() } : null; }, get notes() { return notes; }, rescan: () => { scan(); refresh(); }, accept: hidePicker, pickCategory };
init();
