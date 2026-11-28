// Screen-recording import: the review screen and its entry sheet.
// The recording becomes one continuous scroll of the stills with a clear cut between pages. The app's first pass turns the lines it
// thinks are the recipe blue (blue text in a black bubble); the finger fine-tunes it (see engine/recstate.js for the rules).
// Up and down scrolls the page. A drag to the right turns the words it touches blue; a drag to the left turns them plain. A drag only
// touches the line it started on. Only blue text becomes the recipe. Nothing leaves the device.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { bigButton, textButton, sheet, confirmDialog, say, iconBtn, backChip } from '../ui/widgets.js';
import { RecordingNative, processRecording, RecordingCancelled, RecordingFailure, evaluationBundle } from '../data/recording.js';
import { resolve, wordLook, assemble, strokeJson, signals, swipeMode } from '../engine/recstate.js';
import { newId } from '../engine/models.js';
import { shareText } from '../ui/shared.js';

const TAP_PX = 8;          // less than this and it was a tap
const AXIS_PX = 10;        // how far the finger goes before it is called horizontal or vertical
const AXIS_RATIO = 1;      // horizontal wins when |dx| >= AXIS_RATIO * |dy|; raise it to make marking stricter
const MIN_MARK_PX = 14;    // a drag shorter than this across is ignored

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
      try { const path = await native.pickVideo(); if (path) nav.go(Routes.RECORDING, { videoPath: path }); } catch { say("That recording couldn't be opened."); }
    };
    return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Import a screen recording'),
      h('p', { class: 'sheet-note' }, 'Record the recipe as you scroll it. Touch Recipe turns the recording into one recipe. It all happens on this phone.'),
      steps, h('p', { class: 'sheet-note' }, "Keep the original recording in Photos if you'd like to refer to it later."),
      bigButton('Choose a recording', go, { testid: 'rec-choose' }), textButton('Not now', () => close()));
  } });
}

// ------------------------------------------------------------------------------------------------------------ screen
export function recordingScreen(params, ctx, nav) {
  const native = params.native || new RecordingNative();
  let alive = true, cancelled = false, finished = false;
  let model = params.preloaded || null;          // { doc, frames, temp }
  let actions = [], redo = [], W = 320, res = null, shown = null;
  let anchorMode = null;                          // seam index while the person picks a join word
  const wordEls = new Map();                      // wordId -> { el, span, word, line, wr }
  const lineEls = new Map();                      // lineId -> { line, fr, lf, lr, runs, sig }
  let lastCls = new Map();

  // ---- frame
  const title = h('h1', { class: 'rec-title', role: 'heading', 'aria-level': '1' }, 'Screen recording');
  const undoBtn = iconBtn('Undo', '↶', () => undo()); const redoBtn = iconBtn('Redo', '↷', () => redoIt());
  undoBtn.dataset.testid = 'rec-undo'; redoBtn.dataset.testid = 'rec-redo';
  const moreBtn = iconBtn('More', '⋯', () => moreSheet()); moreBtn.dataset.testid = 'rec-more';
  const head = h('div', { class: 'rec-head' }, backChip(() => leave()), title, undoBtn, redoBtn, moreBtn);
  const docEl = h('div', { class: 'rec-doc', 'data-testid': 'rec-doc' });
  const trail = h('canvas', { class: 'rec-trail' });
  const scrollEl = h('div', { class: 'rec-scroll', 'data-testid': 'rec-scroll' }, docEl);
  const thumb = h('i'); const scrub = h('div', { class: 'rec-scrub', 'aria-hidden': 'true' }, thumb);
  // the check only shows once the last page is on screen: it accepts everything that is blue and makes the recipe
  const check = h('button', { type: 'button', class: 'rec-check', 'aria-label': 'Accept and make my recipe', 'data-testid': 'rec-check', onclick: () => onDone() }, '✓');
  const bar = h('div', { class: 'rec-bar', 'data-testid': 'rec-bar' }, check, h('span', { class: 'rec-cap' }, 'Accept and make my recipe'));
  bar.style.display = 'none';
  const busy = h('div', { class: 'rec-busy', 'data-testid': 'rec-busy' });
  const el = h('div', { class: 'rec', role: 'main', 'aria-label': 'Screen recording', 'data-testid': 'rec' }, head, scrollEl, trail, scrub, bar, busy);

  // ---- computing and drawing
  const compute = (extra = null) => resolve(model.doc, extra ? [...actions, extra] : actions, W);

  function renderDoc() {
    wordEls.clear(); lineEls.clear(); lastCls = new Map();
    const lay = res.layout;
    mount(docEl); docEl.style.width = `${W}px`; docEl.style.height = `${lay.height}px`;
    res.view.frames.forEach((F, idx) => {
      const lf = lay.frames[idx];
      const fr = h('div', { class: 'rec-frame', style: { top: `${lf.top}px`, height: `${lf.height}px`, width: `${W}px` }, 'data-testid': `rec-frame-${idx}`, role: 'img', 'aria-label': `Page ${idx + 1} of the recording` });
      fr.append(h('img', { src: F.uri, alt: '', draggable: 'false', style: { top: `${-lf.cropTop}px`, width: `${W}px`, height: `${lf.fullHeight}px` } }));
      for (const l of F.lines) {
        if (l.hidden) continue;
        const lr = lay.linePx.get(l.id); if (!lr) continue;
        lineEls.set(l.id, { line: l, fr, lf, lr, runs: [], sig: null });
        for (const w of l.words) {
          const wr = lay.wordPx.get(w.id); if (!wr) continue;
          const span = h('span', null, w.text); span.style.fontSize = `${Math.max(8, wr.h * 0.8)}px`;
          const we = h('div', { class: 'rec-w', 'data-w': w.id, style: { left: `${wr.x}px`, top: `${wr.y - lf.top}px`, width: `${wr.w}px`, height: `${wr.h}px` } }, span);
          fr.append(we); wordEls.set(w.id, { el: we, span, word: w, line: l, wr });
        }
      }
      docEl.append(fr);
      if (idx < res.view.frames.length - 1) {
        const s = res.view.seams[idx]; const top = lf.top + lf.height;
        const label = s.gap && s.method === 'none' && !s.manual ? 'Possible missing text. Tap to choose the join word' : `Page ${idx + 2}`;
        const btn = h('button', { type: 'button', class: s.gap && s.method === 'none' && !s.manual ? 'gap' : '', 'data-testid': `rec-seam-${idx}`, 'aria-label': `${label}. Choose the join word`, onclick: () => pickJoin(idx) }, label);
        docEl.append(h('div', { class: 'rec-seam', style: { top: `${top}px` } }, btn));
      }
    });
    // fit each word's text to its box (the readers measured the box; the font is ours)
    const natural = [...wordEls.values()].map((o) => o.span.offsetWidth);
    [...wordEls.values()].forEach((o, i) => { const n = natural[i] || 1; o.span.style.transform = `scaleX(${Math.max(0.45, Math.min(1.8, o.wr.w / n)).toFixed(3)})`; });
    paint(res);
  }
  /** One black bubble behind each unbroken run of blue words on a line, so the kept part of a line reads as one piece. */
  function paintRuns(r) {
    for (const L of lineEls.values()) {
      const flags = L.line.words.map((w) => (!w.dim && wordEls.has(w.id) && r.kept(w)) ? 1 : 0);
      const sig = flags.join('');
      if (sig === L.sig) continue;
      L.sig = sig; for (const e of L.runs) e.remove(); L.runs = [];
      let i = 0;
      while (i < flags.length) {
        if (!flags[i]) { i++; continue; }
        let j = i; while (j + 1 < flags.length && flags[j + 1]) j++;
        const a = wordEls.get(L.line.words[i].id).wr, b = wordEls.get(L.line.words[j].id).wr;
        const run = h('div', { class: 'rec-run', style: { left: `${a.x - 4}px`, top: `${L.lr.y - L.lf.top - 3}px`, width: `${b.x + b.w - a.x + 8}px`, height: `${L.lr.h + 6}px` } });
        L.fr.append(run); L.runs.push(run); i = j + 1;
      }
    }
  }
  function paint(r) {
    shown = r;
    for (const [id, o] of wordEls) {
      const look = wordLook(r, o.word);
      const cls = `rec-w k-${look.kind}${look.anchor ? ' anchor' : ''}`;
      if (lastCls.get(id) !== cls) { o.el.className = cls; lastCls.set(id, cls); }
    }
    paintRuns(r);
    updateBar(r);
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
  const onScroll = () => { setThumb(); if (shown) updateBar(shown); };
  const rerender = () => { res = compute(); renderDoc(); setThumb(); };

  // ---- actions
  function push(a) { actions.push(a); redo = []; rerender(); }
  function undo() { if (!actions.length) return; redo.push(actions.pop()); anchorMode = null; rerender(); }
  function redoIt() { if (!redo.length) return; actions.push(redo.pop()); rerender(); }
  function onDone() {
    if (!res || res.keptWords === 0) { say('Nothing is blue yet. Drag to the right along the recipe words.'); return; }
    finish();
  }
  function pickJoin(seamIdx) {
    anchorMode = seamIdx; say('Tap the word on the next page where the last page ended.', { ms: 6000 });
  }

  // ---- touch
  // Up and down is the page scrolling (the browser does it: touch-action is pan-y, so a vertical drag never reaches us). A mostly
  // horizontal drag is a mark: to the right turns the words it touches blue, to the left turns them plain.
  let drag = null, raf = 0;
  const toDoc = (cx, cy) => { const r = docEl.getBoundingClientRect(); return { x: cx - r.left, y: cy - r.top }; };

  function nearestWord(p, pred) {
    let best = null, bd = Infinity;
    for (const o of wordEls.values()) { if (pred && !pred(o)) continue; const r = o.wr; const dx = p.x < r.x ? r.x - p.x : p.x > r.x + r.w ? p.x - r.x - r.w : 0; const dy = p.y < r.y ? r.y - p.y : p.y > r.y + r.h ? p.y - r.y - r.h : 0; const d = Math.hypot(dx, dy); if (d < bd) { bd = d; best = o; } }
    return bd <= 12 ? best : null;
  }
  function tapAt(pt) {
    if (anchorMode == null) return;
    const seam = res.view.seams[anchorMode];
    const o = nearestWord(pt, (x) => x.line.fi === seam.to && !x.word.dim);
    if (!o) { say('Tap a word on the next page.'); return; }
    const idx = anchorMode; anchorMode = null; push({ type: 'anchor', seam: idx, lineIdx: o.word.li, wordIdx: o.word.wi });
  }
  const markOf = (d) => ({ type: 'mark', mode: swipeMode(d.path), path: d.path });
  function schedule() { if (!raf) raf = requestAnimationFrame(frame); }
  function frame() {
    raf = 0; if (!alive || !drag || drag.axis !== 'h') return;
    paint(compute(markOf(drag))); drawTrail();
  }
  function drawTrail() {
    const dpr = window.devicePixelRatio || 1; const hr = el.getBoundingClientRect();
    if (trail.width !== Math.round(hr.width * dpr)) { trail.width = Math.round(hr.width * dpr); trail.height = Math.round(hr.height * dpr); }
    const g = trail.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, hr.width, hr.height);
    if (!drag) return;
    const d = docEl.getBoundingClientRect(); const removing = swipeMode(drag.path) === 'remove';
    g.lineCap = 'round'; g.lineJoin = 'round'; g.lineWidth = 12;
    g.strokeStyle = removing ? 'rgba(255, 255, 255, .85)' : 'rgba(124, 196, 255, .55)'; g.setLineDash(removing ? [2, 14] : []);
    g.beginPath(); drag.path.forEach((p, i) => { const x = p.x + d.left - hr.left, y = p.y + d.top - hr.top; if (i) g.lineTo(x, y); else g.moveTo(x, y); }); g.stroke();
  }
  function clearTrail() { const g = trail.getContext('2d'); g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, trail.width, trail.height); }
  function abortDrag() { drag = null; clearTrail(); if (shown !== res && res) paint(res); }
  function endDrag() {
    const d = drag; drag = null; clearTrail(); if (!d) return;
    if (d.moved < TAP_PX) { tapAt(d.path[0]); if (res) paint(res); return; }
    const first = d.path[0], last = d.path[d.path.length - 1];
    if (d.axis !== 'h' || Math.abs(last.x - first.x) < MIN_MARK_PX) { paint(res); return; }
    const a = { ...markOf(d), t0: d.t0, t1: Date.now() };
    const probe = resolve(model.doc, [...actions, a], W);
    if (probe.marks.length === res.marks.length || probe.state.size === res.state.size) { paint(res); return; } // it touched nothing, or nothing changed
    push(a);
  }

  scrollEl.addEventListener('pointerdown', (e) => {
    if (!model || (e.target.closest && e.target.closest('button'))) return;
    if (drag) { abortDrag(); return; } // a second finger is not a mark
    if (e.pointerType === 'mouse') { try { scrollEl.setPointerCapture(e.pointerId); } catch { /* not capturable */ } }
    const p = toDoc(e.clientX, e.clientY);
    drag = { id: e.pointerId, type: e.pointerType, path: [{ ...p, t: 0 }], startAt: performance.now(), t0: Date.now(), x0: e.clientX, y0: e.clientY, lastY: e.clientY, moved: 0, axis: null };
  });
  scrollEl.addEventListener('pointermove', (e) => {
    if (!drag || e.pointerId !== drag.id) return;
    const dx = e.clientX - drag.x0, dy = e.clientY - drag.y0;
    drag.moved = Math.max(drag.moved, Math.hypot(dx, dy));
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
  // the strip on the right edge scrolls with one finger (it sits in the margin, clear of the words)
  scrub.addEventListener('pointerdown', (e) => { scrub.setPointerCapture(e.pointerId); scrub._on = true; scrubTo(e); });
  scrub.addEventListener('pointermove', (e) => { if (scrub._on) scrubTo(e); });
  scrub.addEventListener('pointerup', () => { scrub._on = false; }); scrub.addEventListener('pointercancel', () => { scrub._on = false; });
  function scrubTo(e) { const r = scrub.getBoundingClientRect(); const f = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)); scrollEl.scrollTop = f * (scrollEl.scrollHeight - scrollEl.clientHeight); }

  // ---- menus, leaving, finishing
  function moreSheet() {
    sheet({ label: 'More', content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'More'),
      h('p', { class: 'sheet-note' }, 'Drag to the right along words to make them blue. Drag to the left to take the blue off. Scroll up and down as usual. Only blue words become the recipe.'),
      model ? bigButton('Share how it read my recording (for testing)', async () => { close(false); const ok = await shareText('Touch Recipe reads', JSON.stringify(evaluationBundle(model.frames, null))); if (!ok) say('Sharing is not available here.'); }, { primary: false }) : null,
      textButton('Close', () => close())) });
  }
  const cleanup = async () => { if (!model || !model.temp) return; const t = model.temp; model.temp = null; await native.cleanup([...(t.files || []), t.video, t.dir].filter(Boolean)); };
  function leave() {
    const out = async () => { cancelled = true; await cleanup(); if (params.videoPath && !model) await native.cleanup([params.videoPath]); nav.backOr(Routes.IMPORT); };
    if (actions.length) confirmDialog('Leave without making a recipe?', 'Your changes to this recording will be lost.', 'Leave', out, true); else out();
  }
  async function finish() {
    if (finished) return; finished = true;
    const text = assemble(res);
    if (!text.trim()) { finished = false; say('Nothing is blue yet.'); return; }
    busyShow('Making your recipe…');
    try {
      let draft = ctx.importer.ocrDraft(text);
      // the pictures from the recording are not kept: the recipe is the text the person approved
      const sig = signals(res);
      draft = ctx.importer.withSource(draft, { kind: 'IMAGE', files: [], cleaned: [], text, dishPhoto: null, recording: { strokes: strokeJson(res), signals: sig, pages: model.frames.length, stats: model.stats || null } });
      const notes = [];
      res.view.seams.forEach((s) => {
        if (s.method !== 'none' || s.manual) return;
        const side = (fi) => res.view.frames[fi].lines.some((l) => l.words.some((w) => !w.dim && res.kept(w)));
        if (side(s.from) && side(s.to)) notes.push({ id: newId(), target: 'f:notes', text: `Some text may be missing between page ${s.from + 1} and page ${s.to + 1} of the recording.`, resolved: false, page: s.to, x: null, y: null });
      });
      ctx.importSession.clear(); ctx.importSession.draft = { ...draft, helpNotes: notes };
      await cleanup();
      nav.go(Routes.RESCUE, {}, { replace: true });
    } catch (e) {
      console.error('Recording finish failed', e); finished = false; busyHide(); say((e && e.userMessage) || (e && e.message) || "That didn't work. Nothing was lost; try again.");
    }
  }

  // ---- busy / failure card
  function busyShow(msg, { cancel = true } = {}) {
    mount(busy, h('div', { class: 'rec-busy-card', 'aria-live': 'polite' }, h('h2', { class: 'sheet-title' }, 'Working on your recording'),
      h('div', { style: 'height:6px;border-radius:3px;background:var(--surface-var);overflow:hidden' }, h('div', { class: 'indeterminate' })),
      h('p', { 'data-testid': 'rec-status' }, msg), cancel ? bigButton('Cancel', () => leave(), { primary: false }) : null));
    busy.style.display = '';
  }
  const busyHide = () => { busy.style.display = 'none'; };
  const busyMsg = (m) => { const p = busy.querySelector('[data-testid=rec-status]'); if (p) p.textContent = m; };
  function failed(msg) {
    mount(busy, h('div', { class: 'rec-busy-card', 'aria-live': 'polite' }, h('h2', { class: 'sheet-title' }, "We couldn't use that recording"), h('p', { 'data-testid': 'rec-error' }, msg),
      h('p', { class: 'sheet-note' }, 'Nothing was saved. Screenshots or Paste or Type Recipe also work.'), bigButton('Back to Import', () => { nav.backOr(Routes.IMPORT); })));
    busy.style.display = '';
  }

  // ---- start
  function measure() { W = Math.max(260, Math.floor(scrollEl.clientWidth - 40)); }
  async function start() {
    busyShow('Starting…');
    try {
      const out = await processRecording(native, params.videoPath, { onStatus: (m) => { if (alive) busyMsg(m); }, isCancelled: () => cancelled || !alive });
      if (!alive) { await native.cleanup([...(out.temp.files || []), out.temp.video]); return; }
      model = out; model.stats = out.stats; measure(); rerender(); busyHide();
      title.textContent = `Screen recording · ${model.frames.length} page${model.frames.length === 1 ? '' : 's'}`;
      say('Blue words become your recipe. Drag right to add words, left to remove them.', { ms: 6500 });
    } catch (e) {
      if (!alive || e instanceof RecordingCancelled) return;
      await native.cleanup([params.videoPath]);
      failed(e instanceof RecordingFailure ? e.userMessage : "That recording couldn't be read. Try recording again, or import screenshots instead.");
    }
  }
  const screen = { el, destroy() { alive = false; cancelled = true; cancelAnimationFrame(raf); if (!finished) cleanup(); } };
  if (model) { busyHide(); setTimeout(() => { measure(); rerender(); }, 0); } else setTimeout(start, 0);
  return screen;
}
