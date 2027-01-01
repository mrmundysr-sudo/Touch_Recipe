// Screen-recording import: the review screen and its entry sheet.
// The recording becomes one continuous scroll of the stills with a clear cut between pages. The app's first pass turns the lines it
// thinks are the recipe, already sorted into categories (white text on that category's colour); the finger fine-tunes it (see engine/recstate.js for the rules).
// Up and down scrolls the page. A drag to the right keeps the words it touches in the active category; a drag to the left turns them plain. A drag
// only touches the line it started on. The box tool gives every word inside one rectangle a category (and switches itself off again). The eraser
// and the page delete act on the page that is most in view; the other pages are dimmed. Only coloured text becomes the recipe. Where two
// pages meet, repeated words are kept once and a line the person marked only the end of carries on from the page above.
// Words are sorted by what they are (title, notes, time, ingredients, steps), each category in its own colour: the box tool draws one box,
// a floating picker shows the app's guess for it (swipe it to change, tap to accept), and later swipes add words in the latest category.
// The same screen serves every import (photos, PDFs, links, pasted text, handwriting): params.build makes the pages, params.finishDraft
// turns the kept words into a draft. A page can be moved up or down, and text can be typed onto a page (for handwriting).
// Nothing leaves the device.
import { NO_ROOM } from '../data/atwork.js';
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { bigButton, textButton, sheet, confirmDialog, say as sayAbove, iconBtn, backChip } from '../ui/widgets.js';
import { RecordingNative, processRecording, RecordingCancelled, RecordingFailure, evaluationBundle } from '../data/recording.js';
import { readingReport } from '../engine/readreport.js';
import { resolve, finalize, wordLook, assembleLines, linesOfIds, strokeJson, signals, swipeMode } from '../engine/recstate.js';
import { categoryOf, cycle, linesToText } from '../engine/livesel.js';
import { linesOfRecipe } from '../data/pages.js';
import { createPicker } from '../engine/catpicker.js';
import { guessBoxCategory } from '../engine/recipeguess.js';
import { newId } from '../engine/models.js';
import { shareText } from '../ui/shared.js';
import { glyph } from '../ui/parts.js';

const TAP_PX = 8;          // less than this and it was a tap
const AXIS_PX = 10;        // how far the finger goes before it is called horizontal or vertical
const AXIS_RATIO = 1;      // horizontal wins when |dx| >= AXIS_RATIO * |dy|; raise it to make marking stricter
const MIN_MARK_PX = 14;    // a swipe shorter than this across is ignored
const MIN_BOX_PX = 12;     // a box smaller than this (either way) is a tap, not a box

const icon = (paths) => h('span', { class: 'rec-ic', 'aria-hidden': 'true', html: `<svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${paths}</svg>` });
const ICON_BOX = '<rect x="4" y="5" width="16" height="14" rx="2" stroke-dasharray="3.2 3"/><path d="M4 9V7a2 2 0 0 1 2-2h2"/>';
const ICON_ERASE = '<path d="M5.5 15.5l9-9a2 2 0 0 1 2.8 0l1.2 1.2a2 2 0 0 1 0 2.8L12 18.5H8z"/><path d="M12 18.5h8"/><path d="M9.5 12.5l4 4"/>';
const ICON_PAGE = '<path d="M7 3.5h7l4 4v13H7z"/><path d="M14 3.5v4h4"/><path d="M9.8 12.2l5 5M14.8 12.2l-5 5"/>';

// ------------------------------------------------------------------------------------------------------------ entry
/** Called from Import: how to record, then the system video picker. */
export function recordingEntrySheet(ctx, nav, { native = new RecordingNative() } = {}) {
  if (!native.available) { say('Screen recording import works in the iPhone app.'); return; }
  sheet({ label: 'Import a screen recording', content: (close) => {
    const steps = h('ol', { class: 'rec-steps' },
      h('li', null, 'Open the recipe post and expand the whole recipe.'),
      h('li', null, 'Swipe down from the top-right corner and tap the record button (a circle inside a circle). You can leave it in Control Center for next time.'),
      h('li', null, 'Scroll slowly and pause every few lines. Leave a line or two from the previous view still showing.'),
      h('li', null, 'Stop the recording, come back here and choose it.'));
    const go = async () => {
      close(false);
      try { const path = await native.pickVideo(); if (path) nav.go(Routes.RECORDING, { videoPath: path }); } catch { say("That recording couldn’t be opened."); }
    };
    return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Import a screen recording'),
      h('p', { class: 'sheet-note' }, 'Record the recipe as you scroll it. Touch Recipe turns the recording into one recipe. It all happens on this phone.'),
      steps, h('p', { class: 'sheet-note' }, "Keep the original recording in Photos if you’d like to refer to it later."),
      bigButton('Choose a recording', go, { testid: 'rec-choose' }), textButton('Not now', () => close()));
  } });
}

// ------------------------------------------------------------------------------------------------------------ screen
/** Reading and picking start at the first line of a page, so what this page has to say stands at the lower edge. */
const say = (message, more) => sayAbove(message, { low: true, ...more });

export function recordingScreen(params, ctx, nav) {
  const native = params.native || new RecordingNative();
  let alive = true, cancelled = false, finished = false;
  let model = params.preloaded || null;          // { doc, frames, temp }
  let actions = [], redo = [], W = 320, res = null, shown = null;
  let boxMode = false;                            // the box tool is on: no scrolling, one drag draws one box
  let boxSeq = 0, pickerBox = null;               // the box whose category picker is showing
  const wordEls = new Map();                      // wordId -> { el, span, word, line, wr }
  const lineEls = new Map();                      // lineId -> { line, fr, lf, lr, runs, sig }
  const frameEls = [];                            // [{ fi, el }] in page order
  let lastCls = new Map();
  let reveal = null;                              // a page that just moved or got typed text: scroll it into view after the redraw

  // ---- frame
  const backBtn = backChip(() => leave());
  const boxBtn = iconBtn('Box tool', icon(ICON_BOX), () => setBox(!boxMode), 'rec-tool'); boxBtn.dataset.testid = 'rec-box'; boxBtn.setAttribute('aria-pressed', 'false');
  const eraseBtn = iconBtn('Erase everything selected on this page', icon(ICON_ERASE), () => eraseTarget(), 'rec-tool'); eraseBtn.dataset.testid = 'rec-erase';
  const pageBtn = iconBtn('Delete this page', icon(ICON_PAGE), () => deleteTarget(), 'rec-tool'); pageBtn.dataset.testid = 'rec-delpage';
  const undoBtn = iconBtn('Undo', glyph('Undo', 22), () => undo()); const redoBtn = iconBtn('Redo', h('span', { style: 'transform:scaleX(-1);display:inline-flex' }, glyph('Undo', 22)), () => redoIt());
  undoBtn.dataset.testid = 'rec-undo'; redoBtn.dataset.testid = 'rec-redo';
  const moreBtn = iconBtn('More', glyph('More', 22), () => moreSheet()); moreBtn.dataset.testid = 'rec-more';
  const head = h('div', { class: 'rec-head' }, backBtn, boxBtn, eraseBtn, pageBtn, h('span', { class: 'rec-spacer' }), undoBtn, redoBtn, moreBtn);
  const pageUp = h('button', { type: 'button', 'aria-label': 'Move this page up', 'data-testid': 'rec-page-up', onclick: () => movePage(-1) }, '▲');
  const pageDn = h('button', { type: 'button', 'aria-label': 'Move this page down', 'data-testid': 'rec-page-down', onclick: () => movePage(1) }, '▼');
  const pageNo = h('span', { 'data-testid': 'rec-page-no', 'aria-live': 'polite' }, '');
  const pager = h('div', { class: 'rec-pager', 'data-testid': 'rec-pager' }, pageUp, pageNo, pageDn); pager.style.display = 'none';
  const docEl = h('div', { class: 'rec-doc', 'data-testid': 'rec-doc' });
  const trail = h('canvas', { class: 'rec-trail' });
  const scrollEl = h('div', { class: 'rec-scroll', 'data-testid': 'rec-scroll' }, docEl);
  const thumb = h('i'); const scrub = h('div', { class: 'rec-scrub', 'aria-hidden': 'true' }, thumb);
  // the check only shows once the last page is on screen: it accepts everything that is kept and makes the recipe
  const check = h('button', { type: 'button', class: 'rec-check', 'aria-label': 'Accept and make my recipe', 'data-testid': 'rec-check', onclick: () => onDone() }, '✓');
  const bar = h('div', { class: 'rec-bar', 'data-testid': 'rec-bar' }, check, h('span', { class: 'rec-cap' }, 'Accept and make my recipe'));
  bar.style.display = 'none';
  const busy = h('div', { class: 'rec-busy', 'data-testid': 'rec-busy' });
  const picker = createPicker({ categoryOf, onStep: (dir) => stepCategory(dir), onAccept: () => hidePicker() });
  picker.el.style.bottom = 'calc(104px + env(safe-area-inset-bottom, 0px))'; picker.el.dataset.testid = 'rec-picker';   // above the check
  const el = h('div', { class: 'rec', role: 'main', 'aria-label': params.build ? 'Review your import' : 'Screen recording', 'data-testid': 'rec' }, head, scrollEl, trail, scrub, pager, bar, picker.el, busy);

  // ---- computing and drawing
  const compute = (extra = null) => resolve(model.doc, extra ? [...actions, extra] : actions, W);

  function renderDoc() {
    wordEls.clear(); lineEls.clear(); frameEls.length = 0; lastCls = new Map();
    const lay = res.layout;
    mount(docEl); docEl.style.width = `${W}px`; docEl.style.height = `${lay.height}px`;
    res.view.frames.forEach((F, idx) => {
      const lf = lay.frames[idx];
      const fr = h('div', { class: 'rec-frame', style: { top: `${lf.top}px`, height: `${lf.height}px`, width: `${W}px` }, 'data-testid': `rec-frame-${idx}`, 'data-fi': String(F.fi), role: 'img', 'aria-label': params.build ? `Page ${idx + 1}` : `Page ${idx + 1} of the recording` });
      fr.append(h('img', { src: F.uri, alt: '', draggable: 'false', style: { top: `${-lf.cropTop}px`, width: `${W}px`, height: `${lf.fullHeight}px` } }));
      frameEls.push({ fi: F.fi, el: fr });
      for (const l of F.lines) {
        if (l.hidden) continue;
        const lr = lay.linePx.get(l.id); if (!lr) continue;
        lineEls.set(l.id, { line: l, fr, lf, lr, runs: [], sig: null });
        for (const w of l.words) {
          const wr = lay.wordPx.get(w.id); if (!wr) continue;
          const span = h('span', null, w.text); span.style.fontSize = `${Math.max(8, wr.h * (F.letters ? 0.77 : 0.8))}px`;
          const we = h('div', { class: 'rec-w', 'data-w': w.id, style: { left: `${wr.x}px`, top: `${wr.y - lf.top}px`, width: `${wr.w}px`, height: `${wr.h}px` } }, span);
          fr.append(we); wordEls.set(w.id, { el: we, span, word: w, line: l, wr });
        }
      }
      if (!F.lines.some((l) => !l.hidden && l.words.length)) fr.append(h('button', { type: 'button', class: 'rec-empty', 'data-testid': `rec-type-${idx}`, onclick: () => typeSheet(F.fi, 'replace') }, 'No text found. Tap to type this page'));
      docEl.append(fr);
      if (idx < res.view.frames.length - 1) docEl.append(seamChip(res.view.seams[idx], idx, lf.top + lf.height));
    });
    // fit each word's text to its box (the readers measured the box; the font is ours)
    const natural = [...wordEls.values()].map((o) => o.span.offsetWidth);
    [...wordEls.values()].forEach((o, i) => { const n = natural[i] || 1; o.span.style.transform = `scaleX(${Math.max(0.45, Math.min(1.8, o.wr.w / n)).toFixed(3)})`; });
    paint(res); applyTarget();
  }
  /** The cut between two pages. When both pages have kept words it says how they were joined, and a tap flips that. */
  function seamChip(s, idx, top) {
    const info = res.stitches.get(s.key);
    const say_ = info ? (info.kind === 'repeat' ? 'repeated text kept once' : info.kind === 'continue' ? 'line continues' : 'new line') : null;
    const label = say_ ? `Page ${idx + 2} · ${say_}` : `Page ${idx + 2}`;
    let chip;
    if (info) {
      const hint = info.mode ? 'Tap to go back to automatic' : info.kind === 'repeat' ? 'Tap to keep the repeated text' : info.kind === 'continue' ? 'Tap to start a new line' : 'Tap to continue the line';
      chip = h('button', { type: 'button', class: info.mode ? 'chosen' : '', 'data-testid': `rec-seam-${idx}`, 'data-kind': info.kind, 'aria-label': `${label}. ${hint}`, onclick: () => push({ type: 'seam', key: s.key, mode: info.next }) }, label);
    } else chip = h('span', { class: 'chip', 'data-testid': `rec-seam-${idx}` }, label);
    return h('div', { class: 'rec-seam', style: { top: `${top}px` } }, chip);
  }
  /** One bubble behind each unbroken run of kept words of one category on a line, so the kept part of a line reads as one piece. */
  function paintRuns(r) {
    for (const L of lineEls.values()) {
      const cats = L.line.words.map((w) => (!w.dim && wordEls.has(w.id) && r.kept(w)) ? r.state.get(w.id).cat : '');
      const sig = cats.join(',');
      if (sig === L.sig) continue;
      L.sig = sig; for (const e of L.runs) e.remove(); L.runs = [];
      let i = 0;
      while (i < cats.length) {
        if (!cats[i]) { i++; continue; }
        let j = i; while (j + 1 < cats.length && cats[j + 1] === cats[i]) j++;
        const a = wordEls.get(L.line.words[i].id).wr, b = wordEls.get(L.line.words[j].id).wr;
        const run = h('div', { class: 'rec-run', 'data-cat': cats[i], style: { left: `${a.x - 4}px`, top: `${L.lr.y - L.lf.top - 3}px`, width: `${b.x + b.w - a.x + 8}px`, height: `${L.lr.h + 6}px`, background: categoryOf(cats[i]).color } });
        L.fr.append(run); L.runs.push(run); i = j + 1;
      }
    }
  }
  function paint(r) {
    shown = r;
    for (const [id, o] of wordEls) {
      const look = wordLook(r, o.word);
      const cls = `rec-w k-${look.kind}${look.cat ? ` c-${look.cat}` : ''}${look.anchor ? ' anchor' : ''}${o.line.typed ? ' typed' : ''}`;
      if (lastCls.get(id) !== cls) { o.el.className = cls; lastCls.set(id, cls); }
    }
    paintRuns(r);
    updateBar(r);
  }
  /** The page most in view: the one with the most of its height inside the visible area (the nearer to the middle wins a tie). */
  function targetFrame() {
    if (!res || !res.layout.frames.length) return null;
    const top = scrollEl.scrollTop, bot = top + scrollEl.clientHeight, mid = (top + bot) / 2, base = docEl.offsetTop;
    let best = null, bestVis = -1, bestDist = Infinity;
    for (const lf of res.layout.frames) {
      const a = base + lf.top, b = a + lf.height;
      const vis = Math.max(0, Math.min(b, bot) - Math.max(a, top)), dist = Math.abs((a + b) / 2 - mid);
      if (vis > bestVis + 0.5 || (Math.abs(vis - bestVis) <= 0.5 && dist < bestDist)) { best = lf; bestVis = vis; bestDist = dist; }
    }
    return best;
  }
  /** Every page but the target is slightly dimmed, so it is clear which page the eraser and the page delete will act on. */
  function applyTarget() {
    const t = targetFrame(); const many = frameEls.length > 1;
    for (const f of frameEls) {
      const isT = !!t && f.fi === t.fi;
      f.el.classList.toggle('dim', many && !isT); f.el.dataset.target = isT ? 'true' : 'false';
    }
    const n = frameEls.findIndex((f) => t && f.fi === t.fi);
    pager.style.display = many && n >= 0 ? '' : 'none';
    if (n >= 0) { pageNo.textContent = `Page ${n + 1} of ${frameEls.length}`; pageUp.disabled = n === 0; pageDn.disabled = n === frameEls.length - 1; }
  }
  function lastStillShown() {
    if (!res || !res.layout.frames.length) return false;
    const lf = res.layout.frames[res.layout.frames.length - 1];
    return scrollEl.scrollTop + scrollEl.clientHeight >= docEl.offsetTop + lf.top + lf.height - 4; // the end of the last page is on screen
  }
  function updateBar(r) {
    undoBtn.disabled = actions.length === 0; redoBtn.disabled = redo.length === 0;
    bar.style.display = lastStillShown() ? '' : 'none';
    const none = r.keptWords === 0;
    check.setAttribute('aria-disabled', String(none)); check.classList.toggle('off', none);
  }
  function setThumb() {
    const sh = scrollEl.scrollHeight, ch = scrollEl.clientHeight; if (sh <= ch) { thumb.style.display = 'none'; return; }
    thumb.style.display = ''; const hgt = Math.max(36, (ch / sh) * ch); thumb.style.height = `${hgt}px`; thumb.style.top = `${(scrollEl.scrollTop / (sh - ch)) * (ch - hgt)}px`;
  }
  const onScroll = () => { setThumb(); applyTarget(); if (shown) updateBar(shown); };
  const rerender = () => {
    res = compute(); renderDoc(); setThumb();
    if (reveal != null) { const lf = res.layout.frames.find((x) => x.fi === reveal); reveal = null; if (lf) { scrollEl.scrollTop = Math.max(0, docEl.offsetTop + lf.top - 4); applyTarget(); } }
  };

  // ---- actions: every one is a single undo step
  function push(a) { actions.push(a); redo = []; rerender(); }
  function undo() { if (!actions.length) return; const a = actions.pop(); redo.push(a); rerender(); syncPicker(); if (a.type === 'recipe') showRecipe(); }
  function redoIt() { if (!redo.length) return; const a = redo.pop(); actions.push(a); rerender(); syncPicker(); if (a.type === 'recipe') showRecipe(); }
  function onDone() {
    if (!res || res.keptWords === 0) { say('Nothing is selected yet. Drag to the right along the recipe words, or use the box tool.'); return; }
    finish();
  }
  // ---- the category picker: it belongs to the latest box; a swipe on it (or an arrow) is one step each (a `cat` action); tapping the label accepts
  const boxCatNow = (id) => { let c = null; for (const a of actions) { if (a.type === 'box' && a.id === id) c = a.cat; else if (a.type === 'cat' && a.boxId === id) c = a.cat; } return c; };
  function showPicker(id) { pickerBox = id; picker.show(boxCatNow(id)); }
  function hidePicker() { pickerBox = null; picker.hide(); }
  function syncPicker() { if (!pickerBox) return; const c = boxCatNow(pickerBox); if (!c) hidePicker(); else picker.set(c); }   // after undo or redo
  function stepCategory(dir) {
    if (!pickerBox) return;
    const next = cycle(boxCatNow(pickerBox), dir);
    push({ type: 'cat', boxId: pickerBox, cat: next }); picker.set(next); say(categoryOf(next).label, { ms: 1500 });
  }
  /** A mark or box as it is being drawn, with the category it would take (the app's guess until the person has chosen one). */
  function previewOf(d) {
    const m = markOf(d);
    if (m.mode === 'remove') return m;
    const f = finalize(m, res); if (!f.ids.length) return f;
    const cat = d.kind === 'box' || !res.chosen ? guessBoxCategory(linesOfIds(res, f.ids), d.kind === 'box' && res.chosen ? res.active : null, { medianH: res.medianH }).id : res.active;
    return { ...f, cat };
  }
  function setBox(on) {
    boxMode = !!on && !!model;
    if (drag) abortDrag();
    if (boxMode) hidePicker();
    el.classList.toggle('boxing', boxMode); boxBtn.classList.toggle('on', boxMode); boxBtn.setAttribute('aria-pressed', String(boxMode));
    if (boxMode) say('Draw a box around the words you want.', { ms: 3500 });
  }
  function eraseTarget() {
    const lf = targetFrame(); if (!lf) return;
    const any = [...res.view.words.values()].some((w) => w.fi === lf.fi && !w.dim && res.state.has(w.id));
    if (boxMode) setBox(false);
    if (!any) { say('Nothing is selected on this page.'); return; }
    push({ type: 'eraseFrame', fi: lf.fi });
  }
  function movePage(dir) {
    const lf = targetFrame(); if (!lf) return;
    const at = res.view.frames.findIndex((F) => F.fi === lf.fi), to = at + dir;
    if (at < 0 || to < 0 || to >= res.view.frames.length) return;
    if (boxMode) setBox(false);
    reveal = lf.fi; push({ type: 'movePage', fi: lf.fi, dir });
  }
  /** Type text onto a page. mode 'add' puts it below what is there; 'replace' swaps the page's own text for what is typed (handwriting). */
  function typeSheet(fi, mode = 'add') {
    const F = res.view.frames.find((x) => x.fi === fi); if (!F) return;
    const vis = F.lines.filter((l) => !l.hidden && l.words.length);
    const initial = mode === 'replace' ? vis.map((l) => l.text).join('\n') : '';
    sheet({ label: mode === 'replace' ? 'Type this page' : 'Type text onto this page', tall: true, content: (close) => {
      const f = h('textarea', { class: 'field', 'data-testid': 'rec-type-field', 'aria-label': 'Text for this page', placeholder: 'One line per row', style: 'min-height:200px;max-height:320px' }); f.value = initial;
      const go = () => {
        const text = f.value.trim(); close(false); if (!text) return;
        const last = vis[vis.length - 1], first = vis[0];
        const y = mode === 'replace' ? (first ? first.box.y : 0.05) : (last ? last.box.y + last.box.h + 0.012 : 0.05);
        reveal = fi; push({ type: 'typed', id: `t${newId()}`, fi, y, text, replace: mode === 'replace' ? vis.map((l) => l.id) : [] });
      };
      return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, mode === 'replace' ? 'Type this page' : 'Type text onto this page'),
        h('p', { class: 'sheet-note' }, mode === 'replace' ? "Type what this page says. It replaces the text the app found on this page, and it starts out selected." : 'Typed text goes below the words on this page and starts out selected.'), f,
        h('div', { class: 'sheet-row' }, bigButton('Cancel', () => close(), { primary: false }), bigButton('Done', go, { testid: 'rec-type-done' })));
    } });
  }
  function deleteTarget() {
    const lf = targetFrame(); if (!lf) return;
    if (boxMode) setBox(false);
    if (res.view.frames.length <= 1) { say("That’s the only page."); return; }
    const n = res.view.frames.findIndex((F) => F.fi === lf.fi) + 1;
    push({ type: 'deleteFrame', fi: lf.fi }); say(`Page ${n} deleted. Undo brings it back.`, { ms: 4000 });
  }

  // ---- touch
  // Up and down is the page scrolling (the browser does it: touch-action is pan-y, so a vertical drag never reaches us). A mostly
  // horizontal drag is a mark: to the right keeps the words it touches (in the active category), to the left turns them plain. With the box tool on the
  // page does not scroll at all and one drag draws one box.
  let drag = null, raf = 0;
  const toDoc = (cx, cy) => { const r = docEl.getBoundingClientRect(); return { x: cx - r.left, y: cy - r.top }; };
  const boxRect = (d) => { const a = d.path[0], b = d.path[d.path.length - 1]; return { x: Math.min(a.x, b.x), y: Math.min(a.y, b.y), w: Math.abs(b.x - a.x), h: Math.abs(b.y - a.y) }; };
  const markOf = (d) => (d.kind === 'box' ? { type: 'box', rect: boxRect(d), y0: d.path[0].y } : { type: 'mark', mode: swipeMode(d.path), path: d.path });
  function schedule() { if (!raf) raf = requestAnimationFrame(frame); }
  function frame() {
    raf = 0; if (!alive || !drag) return;
    if (drag.kind !== 'box' && drag.axis !== 'h') return;
    paint(compute(previewOf(drag))); drawTrail();
  }
  function drawTrail() {
    const dpr = window.devicePixelRatio || 1; const hr = el.getBoundingClientRect();
    if (trail.width !== Math.round(hr.width * dpr)) { trail.width = Math.round(hr.width * dpr); trail.height = Math.round(hr.height * dpr); }
    const g = trail.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, hr.width, hr.height);
    if (!drag) return;
    const d = docEl.getBoundingClientRect(); const ox = d.left - hr.left, oy = d.top - hr.top;
    if (drag.kind === 'box') {
      const r = boxRect(drag);
      g.fillStyle = 'rgba(124, 196, 255, .16)'; g.strokeStyle = 'rgba(124, 196, 255, .95)'; g.lineWidth = 2.5; g.setLineDash([8, 6]);
      g.fillRect(r.x + ox, r.y + oy, r.w, r.h); g.strokeRect(r.x + ox, r.y + oy, r.w, r.h); return;
    }
    const removing = swipeMode(drag.path) === 'remove';
    g.lineCap = 'round'; g.lineJoin = 'round'; g.lineWidth = 12;
    g.strokeStyle = removing ? 'rgba(255, 255, 255, .85)' : 'rgba(124, 196, 255, .55)'; g.setLineDash(removing ? [2, 14] : []);
    g.beginPath(); drag.path.forEach((p, i) => { const x = p.x + ox, y = p.y + oy; if (i) g.lineTo(x, y); else g.moveTo(x, y); }); g.stroke();
  }
  function clearTrail() { const g = trail.getContext('2d'); g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, trail.width, trail.height); }
  function abortDrag() { drag = null; clearTrail(); if (shown !== res && res) paint(res); }
  function endDrag() {
    const d = drag; drag = null; clearTrail(); if (!d) return;
    if (d.kind === 'box') {
      const r = boxRect(d);
      if (r.w < MIN_BOX_PX || r.h < MIN_BOX_PX) { paint(res); return; }   // a tap: the tool stays on
      const a = finalize({ ...markOf(d), t0: d.t0, t1: Date.now() }, res);
      setBox(false);                                                       // one box, then back to normal
      if (!a.ids.length) { paint(res); say('No words in that box.'); return; }
      const g = guessBoxCategory(linesOfIds(res, a.ids), res.chosen ? res.active : null, { medianH: res.medianH });
      const id = `b${++boxSeq}`;
      push({ ...a, id, cat: g.id }); showPicker(id);                       // the guess is shown first; swipe the label to change it
      say(g.confident ? `${categoryOf(g.id).label}?` : `${categoryOf(g.id).label}? Swipe the label to change it.`, { ms: 3500 });
      return;
    }
    if (d.moved < TAP_PX) { paint(res); return; }
    const first = d.path[0], last = d.path[d.path.length - 1];
    if (d.axis !== 'h' || Math.abs(last.x - first.x) < MIN_MARK_PX) { paint(res); return; }
    const a0 = finalize({ ...markOf(d), t0: d.t0, t1: Date.now() }, res);
    if (!a0.ids.length) { paint(res); return; }                            // it touched nothing
    const a = a0.mode === 'remove' ? a0 : { ...a0, cat: res.chosen ? res.active : guessBoxCategory(linesOfIds(res, a0.ids), null, { medianH: res.medianH }).id };
    const probe = resolve(model.doc, [...actions, a], W);
    const changed = a.mode === 'remove' ? a.ids.some((id) => res.state.has(id)) : a.ids.some((id) => (res.state.get(id) || {}).cat !== (probe.state.get(id) || {}).cat);
    if (!changed) { paint(res); return; }                                  // nothing would change
    hidePicker(); push(a);
  }

  scrollEl.addEventListener('pointerdown', (e) => {
    if (!model || (e.target.closest && e.target.closest('button'))) return;
    if (drag) { abortDrag(); return; } // a second finger is not a mark
    if (e.pointerType === 'mouse') { try { scrollEl.setPointerCapture(e.pointerId); } catch { /* not capturable */ } }
    const p = toDoc(e.clientX, e.clientY);
    drag = { id: e.pointerId, type: e.pointerType, kind: boxMode ? 'box' : 'swipe', path: [{ ...p, t: 0 }], startAt: performance.now(), t0: Date.now(), x0: e.clientX, y0: e.clientY, lastY: e.clientY, moved: 0, axis: boxMode ? 'box' : null };
  });
  scrollEl.addEventListener('pointermove', (e) => {
    if (!drag || e.pointerId !== drag.id) return;
    const dx = e.clientX - drag.x0, dy = e.clientY - drag.y0;
    drag.moved = Math.max(drag.moved, Math.hypot(dx, dy));
    if (drag.kind === 'box') {
      const p = toDoc(e.clientX, e.clientY);
      drag.path = [drag.path[0], { ...p, t: Math.round(performance.now() - drag.startAt) }]; schedule(); return;
    }
    if (!drag.axis && drag.moved >= AXIS_PX) drag.axis = Math.abs(dx) >= AXIS_RATIO * Math.abs(dy) ? 'h' : 'v';
    if (drag.axis === 'v') {
      // a finger never gets here (the browser has already taken a vertical drag as scrolling); a mouse or pen scrolls by hand
      if (drag.type !== 'touch') scrollEl.scrollTop -= e.clientY - drag.lastY;
      drag.lastY = e.clientY; return;
    }
    drag.lastY = e.clientY;
    const p = toDoc(e.clientX, e.clientY); const last = drag.path[drag.path.length - 1];
    if (Math.hypot(p.x - last.x, p.y - last.y) < 2) return;
    drag.path.push({ ...p, t: Math.round(performance.now() - drag.startAt) });
    if (drag.axis === 'h') schedule();
  });
  const up = (e) => { if (drag && e.pointerId === drag.id) endDrag(); };
  scrollEl.addEventListener('pointerup', up);
  scrollEl.addEventListener('pointercancel', (e) => { if (drag && e.pointerId === drag.id) abortDrag(); }); // the browser took it as a scroll
  scrollEl.addEventListener('scroll', onScroll, { passive: true });
  // the strip on the right edge scrolls with one finger (it sits in the margin, clear of the words); it is off while the box tool is on
  scrub.addEventListener('pointerdown', (e) => { scrub.setPointerCapture(e.pointerId); scrub._on = true; scrubTo(e); });
  scrub.addEventListener('pointermove', (e) => { if (scrub._on) scrubTo(e); });
  scrub.addEventListener('pointerup', () => { scrub._on = false; }); scrub.addEventListener('pointercancel', () => { scrub._on = false; });
  function scrubTo(e) { if (boxMode) return; const r = scrub.getBoundingClientRect(); const f = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)); scrollEl.scrollTop = f * (scrollEl.scrollHeight - scrollEl.clientHeight); }

  // ---- several recipes on one page: the first is colored, and the others are one tap away
  const recipes = () => (model && model.stats && model.stats.guess && model.stats.guess.starts) || [];
  const colored = () => (actions.filter((a) => a.type === 'recipe').pop() || { nth: 0 }).nth;
  const sayRecipe = (message) => say(message, { ms: 15000, below: true, action: recipes().length > 2 ? 'Use the next one' : 'Use the other one', onAction: otherRecipe });
  /** Which recipe is colored now, brought into view: after choosing another one, and after undoing or redoing that. */
  function showRecipe() {
    const { title } = recipes()[colored()], tops = [...res.view.lines.values()].filter((l) => l.words.some(res.kept)).map((l) => res.layout.linePx.get(l.id).y);
    if (tops.length) scrollEl.scrollTop = Math.max(0, docEl.offsetTop + Math.min(...tops) - 60);
    sayRecipe(`${title ? `“${title}”` : 'The one at the top'} is colored now.`);
  }
  function otherRecipe() {
    const nth = (colored() + 1) % recipes().length;
    setBox(false); hidePicker(); push({ type: 'recipe', nth, lines: linesOfRecipe(model.doc, nth) }); showRecipe();
  }

  // ---- menus, leaving, finishing
  function moreSheet() {
    sheet({ label: 'More', content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'More'),
      h('p', { class: 'sheet-note' }, 'Drag to the right along words to add them to the recipe. Drag to the left to take them out. Scroll up and down as usual. The box tool draws one box; then choose what it holds (Title, Notes, Time, Ingredients or Steps) by swiping the label, and tap it to accept. Words you add afterwards take the category you chose last. The eraser clears the page most in view, and the page icon deletes it. Only colored words become the recipe.'),
      recipes().length > 1 ? bigButton(recipes().length > 2 ? 'Use the next recipe on the page' : 'Use the other recipe on the page', () => { close(false); otherRecipe(); }, { primary: false, testid: 'rec-more-other' }) : null,
      model ? bigButton('Type text onto this page', () => { close(false); const lf = targetFrame(); if (lf) typeSheet(lf.fi, 'add'); }, { primary: false, testid: 'rec-more-type' }) : null,
      model ? bigButton("Retype this page’s text", () => { close(false); const lf = targetFrame(); if (lf) typeSheet(lf.fi, 'replace'); }, { primary: false, testid: 'rec-more-retype' }) : null,
      model && model.frames[0] && model.frames[0].reads ? bigButton('Share a reading report (for testing)', async () => { close(false); const ok = await shareText('Touch Recipe reading report', readingReport(model.frames, { label: 'picture' })); if (!ok) say('Sharing is not available here.'); }, { primary: false, testid: 'rec-more-report' }) : null,
      model && model.frames[0] && model.frames[0].reads ? bigButton('Share the raw reads (for testing)', async () => { close(false); const ok = await shareText('Touch Recipe reads', JSON.stringify(evaluationBundle(model.frames, null))); if (!ok) say('Sharing is not available here.'); }, { primary: false }) : null,
      textButton('Close', () => close())) });
  }
  const cleanup = async () => { if (!model || !model.temp) return; const t = model.temp; model.temp = null; await native.cleanup([...(t.files || []), t.video, t.dir].filter(Boolean)); };
  function leave() {
    const out = async () => { cancelled = true; await cleanup(); if (params.videoPath && !model) await native.cleanup([params.videoPath]); nav.backOr(Routes.IMPORT); };
    if (actions.length) confirmDialog('Leave without making a recipe?', 'Your changes to this recording will be lost.', 'Leave', out, true); else out();
  }
  async function finish() {
    if (finished) return; finished = true;
    const lines = assembleLines(res), text = linesToText(lines);
    if (!text.trim()) { finished = false; say('Nothing is selected yet.'); return; }
    busyShow('Making your recipe…', { cancel: false });
    try {
      const sig = signals(res);
      const markup = { strokes: strokeJson(res), signals: sig, categories: [...new Set(lines.map((l) => l.cat))], pages: res.view.frames.length, deletedPages: res.deleted, stats: model.stats || null };
      let draft;
      if (params.finishDraft) draft = await params.finishDraft(text, { res, model, markup, onStatus: busyMsg });
      else {
        draft = ctx.importer.ocrDraft(text, { picked: true });
        // the pictures from the recording are not kept: the recipe is the text the person approved
        draft = ctx.importer.withSource(draft, { kind: 'IMAGE', files: [], cleaned: [], text, dishPhoto: null, recording: markup });
      }
      const notes = [];
      const frames = res.view.frames; const byFi = new Map(frames.map((F) => [F.fi, F]));
      res.view.seams.forEach((s, i) => {
        if (s.method !== 'none' || model.doc.noOverlap) return; // separate photos and pages are not expected to overlap
        if (res.stitches.get(s.key) && res.stitches.get(s.key).kind === 'repeat') return; // the person's repeated words show where the pages meet
        const side = (F) => F.lines.some((l) => l.words.some((w) => !w.dim && res.kept(w)));
        if (side(byFi.get(s.from)) && side(byFi.get(s.to))) notes.push({ id: newId(), target: 'f:notes', text: `Some text may be missing between page ${i + 1} and page ${i + 2} of the recording.`, resolved: false, page: i + 1, x: null, y: null });
      });
      draft = await ctx.importer.withPhotoCandidates(draft, busyMsg);
      const got = await ctx.importSession.receive({ ...draft, helpNotes: notes }, ctx.photos);
      if (!got) throw new Error(NO_ROOM);
      await cleanup();
      nav.go(Routes.RESCUE, {}, { replace: true }); if (got.moved) sayAbove(`“${got.moved}” is kept under Unfinished recipes.`);
    } catch (e) {
      console.error('Recording finish failed', e); finished = false; busyHide(); say((e && e.userMessage) || (e && e.message) || "That didn’t work. Nothing was lost; try again.");
    }
  }

  // ---- busy / failure card
  function busyShow(msg, { cancel = true } = {}) {
    mount(busy, h('div', { class: 'rec-busy-card', 'aria-live': 'polite' }, h('h2', { class: 'sheet-title' }, params.build ? 'Opening your import' : 'Working on your recording'),
      h('div', { style: 'height:6px;border-radius:3px;background:var(--surface-var);overflow:hidden' }, h('div', { class: 'indeterminate' })),
      h('p', { 'data-testid': 'rec-status' }, msg), cancel ? bigButton('Cancel', () => leave(), { primary: false }) : null));
    busy.style.display = '';
  }
  const busyHide = () => { busy.style.display = 'none'; };
  const busyMsg = (m) => { const p = busy.querySelector('[data-testid=rec-status]'); if (p) p.textContent = m; };
  function failed(msg) {
    mount(busy, h('div', { class: 'rec-busy-card', 'aria-live': 'polite' }, h('h2', { class: 'sheet-title' }, params.build ? "We couldn’t open that" : "We couldn’t use that recording"), h('p', { 'data-testid': 'rec-error' }, msg),
      h('p', { class: 'sheet-note' }, params.build ? 'Nothing was saved. Paste or Type Recipe also works.' : 'Nothing was saved. Screenshots or Paste or Type Recipe also work.'), bigButton('Back to Import', () => { nav.backOr(Routes.IMPORT); })));
    busy.style.display = '';
  }

  // ---- start
  function measure() { W = Math.max(260, Math.floor(scrollEl.clientWidth - 40)); }
  async function start() {
    busyShow(params.startMessage || 'Starting…');
    try {
      measure();
      // the letters of a pasted page follow the text size like everything else a person reads (counted in thousandths of the page's width)
      const ts = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--ts')) || 1;
      const o = { onStatus: (m) => { if (alive) busyMsg(m); }, isCancelled: () => cancelled || !alive, letters: Math.round(Math.min(84, Math.max(34, (14.5 * ts * 1000) / W))) };
      const out = params.build ? await params.build(o) : await processRecording(native, params.videoPath, o);
      if (!alive) { await native.cleanup([...(out.temp.files || []), out.temp.video]); return; }
      model = out; model.stats = out.stats; measure(); rerender(); busyHide();
      if (recipes().length > 1) sayRecipe(`There seem to be ${recipes().length} recipes here. The first one, ${recipes()[0].title ? `“${recipes()[0].title}”` : 'at the top'}, is colored.`);
      else say('Colored words become your recipe. Swipe right on a line to add words, left to remove them.', { ms: 8000 });
    } catch (e) {
      if (!alive || e instanceof RecordingCancelled || (e && e.name === 'PagesCancelled')) return;
      if (params.videoPath) await native.cleanup([params.videoPath]);
      failed((e && e.userMessage) || (params.build ? "That couldn’t be opened. Try again, or use Paste or Type Recipe." : "That recording couldn’t be read. Try recording again, or import screenshots instead."));
    }
  }
  const screen = { el, destroy() { alive = false; cancelled = true; cancelAnimationFrame(raf); if (!finished) cleanup(); } };
  if (model) { busyHide(); setTimeout(() => { measure(); rerender(); }, 0); } else setTimeout(start, 0);
  return screen;
}
