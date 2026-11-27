// Screen-recording import: the review screen and its entry sheet.
// The recording becomes one continuous scroll of the stills with a clear cut between pages. The app's first pass turns the lines it
// thinks are the recipe into white text in black bubbles; the finger brings colour in (see engine/recstate.js for the rules).
// One finger swipes; two fingers (or the strip on the right edge) scroll. Tap a line to keep or cut it. Nothing leaves the device.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { bigButton, textButton, sheet, confirmDialog, say, iconBtn, backChip } from '../ui/widgets.js';
import { RecordingNative, processRecording, RecordingCancelled, RecordingFailure, evaluationBundle } from '../data/recording.js';
import { resolve, wordLook, assemble, strokeJson, signals } from '../engine/recstate.js';
import { newId } from '../engine/models.js';
import { plugin } from '../data/native.js';
import { shareText } from '../ui/shared.js';

const HOLD_MS = 350;
const TAP_PX = 8, TAP_MS = 320;
const EDGE = 64;
const SEEN_KEY = 'rec_tutorial_seen';

const seen = (ctx) => { try { return ctx.prefs.sp.getItem(SEEN_KEY) === '1'; } catch { return false; } };
const markSeen = (ctx) => { try { ctx.prefs.sp.setItem(SEEN_KEY, '1'); } catch { /* storage unavailable */ } };
const tick = () => { try { plugin('Haptics')?.impact?.({ style: 'LIGHT' }); } catch { /* no haptics */ } };

// ------------------------------------------------------------------------------------------------------------ entry
/** Called from Import: how to record, a short animated demo the first time, then the system video picker. */
export function recordingEntrySheet(ctx, nav, { native = new RecordingNative() } = {}) {
  if (!native.available) { say('Screen recording import works in the iPhone app.'); return; }
  const first = !seen(ctx);
  sheet({ label: 'Import a screen recording', tall: first, content: (close) => {
    const demo = h('div', { class: 'rec-demo', 'aria-hidden': 'true' }, h('span', { class: 'd1' }, '2'), h('span', { class: 'd2' }, 'cups'), h('span', { class: 'd3' }, 'flour,'), h('span', { class: 'd4' }, 'sifted'), h('span', { class: 'd5' }, 'twice'), h('i', { class: 'finger' }));
    const steps = h('ol', { class: 'rec-steps' },
      h('li', null, 'Open the recipe post and expand the whole recipe.'),
      h('li', null, 'Swipe down from the top-right corner and tap the record button (a circle inside a circle). You can leave it in Control Center for next time.'),
      h('li', null, 'Scroll slowly and pause every few lines. Leave a line or two from the previous view still showing.'),
      h('li', null, 'Stop the recording, come back here and choose it.'));
    const go = async () => {
      close(false); markSeen(ctx);
      try { const path = await native.pickVideo(); if (path) nav.go(Routes.RECORDING, { videoPath: path }); } catch { say("That recording couldn't be opened."); }
    };
    return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Import a screen recording'),
      h('p', { class: 'sheet-note' }, 'Record the recipe as you scroll it. Touch Recipe turns the recording into one recipe. It all happens on this phone.'),
      first ? demo : null, first ? h('p', { class: 'sheet-note' }, 'Swipe along the words you want. Lift and swipe again from the last word to continue: that word turns green and the rest yellow.') : null,
      steps, h('p', { class: 'sheet-note' }, "Keep the original recording in Photos if you'd like to refer to it later."),
      bigButton('Choose a recording', go, { testid: 'rec-choose' }), textButton('Not now', () => close()));
  } });
}

// ------------------------------------------------------------------------------------------------------------ screen
export function recordingScreen(params, ctx, nav) {
  const native = params.native || new RecordingNative();
  let alive = true, cancelled = false, finished = false;
  let model = params.preloaded || null;          // { doc, frames, temp }
  let actions = [], redo = [], W = 320, res = null;
  let anchorMode = null;                          // seam index while the person picks a join word
  let stroke = null;                              // the stroke being drawn
  const wordEls = new Map();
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
  const check = h('button', { type: 'button', class: 'rec-check', 'aria-label': 'Accept everything the app found', 'data-testid': 'rec-check', onclick: () => acceptAll() }, '✓');
  const done = h('button', { type: 'button', class: 'big-btn primary rec-done', 'data-testid': 'rec-done', onclick: () => onDone() }, 'Make my recipe');
  const bar = h('div', { class: 'rec-bar' }, check, done);
  const busy = h('div', { class: 'rec-busy', 'data-testid': 'rec-busy' });
  const el = h('div', { class: 'rec', role: 'main', 'aria-label': 'Screen recording', 'data-testid': 'rec' }, head, scrollEl, trail, scrub, bar, busy);

  // ---- computing and drawing
  const compute = (extra = null) => resolve(model.doc, extra ? [...actions, extra] : actions, W);
  const flagWordIds = () => { const s = new Set(); if (res) for (const f of res.flags) if (f.open) for (const i of f.wordIdx) { const w = f.line.words[i]; if (w) s.add(w.id); } return s; };

  function renderDoc() {
    wordEls.clear(); lastCls = new Map();
    const lay = res.layout;
    mount(docEl); docEl.style.width = `${W}px`; docEl.style.height = `${lay.height}px`;
    res.view.frames.forEach((F, idx) => {
      const lf = lay.frames[idx];
      const fr = h('div', { class: 'rec-frame', style: { top: `${lf.top}px`, height: `${lf.height}px`, width: `${W}px` }, 'data-testid': `rec-frame-${idx}`, role: 'img', 'aria-label': `Page ${idx + 1} of the recording` });
      fr.append(h('img', { src: F.uri, alt: '', draggable: 'false', style: { top: `${-lf.cropTop}px`, width: `${W}px`, height: `${lf.fullHeight}px` } }));
      for (const l of F.lines) {
        if (l.hidden) continue;
        const lr = lay.linePx.get(l.id); if (!lr) continue;
        if (l.bubbled) fr.append(h('div', { class: 'rec-line', style: { left: `${lr.x - 4}px`, top: `${lr.y - lf.top - 3}px`, width: `${lr.w + 8}px`, height: `${lr.h + 6}px` } }));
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
    paint(res, false);
  }
  function paint(r, provisional) {
    const flagged = flagWordIds();
    for (const [id, o] of wordEls) {
      const look = wordLook(r, o.word, o.line, { provisional });
      const cls = `rec-w k-${look.kind} ${look.color ? `c-${look.color}` : ''} ${look.anchor ? 'anchor' : ''} ${flagged.has(id) ? 'flagged' : ''}`.replace(/\s+/g, ' ').trim();
      if (lastCls.get(id) !== cls) { o.el.className = cls; lastCls.set(id, cls); }
    }
    updateBar(r);
  }
  function updateBar(r) {
    const n = r.blocking.length;
    undoBtn.disabled = actions.length === 0; redoBtn.disabled = redo.length === 0;
    let label, ok = true;
    if (!r.reviewing || r.keptWords === 0) { label = 'Swipe the recipe, or tap ✓'; ok = false; }
    else if (n > 0) { label = n === 1 ? '1 spot to confirm' : `${n} spots to confirm`; ok = false; }
    else label = 'Make my recipe';
    done.textContent = label; done.setAttribute('aria-disabled', String(!ok)); done.classList.toggle('primary', ok);
    done.classList.toggle('outline', !ok);
  }
  function setThumb() {
    const sh = scrollEl.scrollHeight, ch = scrollEl.clientHeight; if (sh <= ch) { thumb.style.display = 'none'; return; }
    thumb.style.display = ''; const hgt = Math.max(36, (ch / sh) * ch); thumb.style.height = `${hgt}px`; thumb.style.top = `${(scrollEl.scrollTop / (sh - ch)) * (ch - hgt)}px`;
  }
  const rerender = () => { res = compute(); renderDoc(); setThumb(); };

  // ---- actions
  function push(a) { actions.push(a); redo = []; rerender(); }
  function undo() { if (!actions.length) return; redo.push(actions.pop()); anchorMode = null; rerender(); }
  function redoIt() { if (!redo.length) return; actions.push(redo.pop()); rerender(); }
  function acceptAll() {
    push({ type: 'acceptAll' });
    if (res.blocking.length) { const n = res.blocking.length; say(n === 1 ? '1 spot to confirm before your recipe is made.' : `${n} spots to confirm before your recipe is made.`); focusFlag(res.blocking[0]); } else finish();
  }
  function focusFlag(f) {
    const w = f.line.words[f.wordIdx[0] ?? 0]; const o = w && wordEls.get(w.id); if (!o) return;
    scrollEl.scrollTo({ top: Math.max(0, docEl.offsetTop + o.wr.y - scrollEl.clientHeight / 3), behavior: 'smooth' });
    o.el.classList.add('pulse'); setTimeout(() => o.el.classList.remove('pulse'), 2000);
  }
  function onDone() {
    if (!res.reviewing || res.keptWords === 0) { say('Swipe along the recipe first, or tap ✓ to accept what the app found.'); return; }
    if (res.blocking.length) { const n = res.blocking.length; say(n === 1 ? '1 spot to confirm.' : `${n} spots to confirm.`); focusFlag(res.blocking[0]); return; }
    finish();
  }
  function pickJoin(seamIdx) {
    anchorMode = seamIdx; say('Tap the word on the next page where the last page ended.', { ms: 6000 });
  }

  // ---- circles
  function lineCrop(line, F, maxW) {
    const b = line.box; const cw = Math.min(maxW, 340); const k = cw / Math.max(0.05, b.w); const ih = F.height / F.width;
    const ch = Math.max(26, Math.min(90, b.h * k * ih * 1.5));
    return h('div', { class: 'rec-crop', role: 'img', 'aria-label': 'The line in the picture', style: { width: `${cw}px`, height: `${ch}px`, backgroundImage: `url("${F.uri}")`, backgroundSize: `${cw / b.w}px auto`, backgroundPosition: `${-b.x * k}px ${-(b.y - b.h * 0.25) * k * ih}px` } });
  }
  function flagSheet(f) {
    const F = res.view.frames[f.line.fi]; const line = f.line;
    sheet({ label: 'Check this amount', content: (close) => {
      const apply = (choice) => { close(false); push({ type: 'flag', lineId: line.id, choice }); };
      const typed = h('input', { class: 'field', type: 'text', 'aria-label': 'Type the line', value: line.text, 'data-testid': 'rec-flag-input' });
      const opts = [bigButton(line.text, () => apply('confirm'), { primary: !line.alt, testid: 'rec-flag-keep' })];
      opts[0].classList.add('rec-opt');
      if (line.alt && line.alt.text) opts.push(bigButton(line.alt.text, () => apply('alt'), { primary: false, testid: 'rec-flag-alt' }));
      return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Check this amount'),
        h('p', { class: 'sheet-note' }, 'The two readings of this line disagree about an amount. Pick the one that matches the picture.'), lineCrop(line, F, window.innerWidth - 40),
        h('p', { class: 'sheet-note' }, line.alt ? 'Tap the one that is right:' : 'The reader was not sure about this line:'), ...opts,
        h('p', { class: 'sheet-note' }, 'Or type it yourself:'), typed, bigButton('Use what I typed', () => { const t = typed.value.trim(); if (t) apply({ custom: t }); }, { primary: false, testid: 'rec-flag-custom' }));
    } });
  }

  // ---- touch
  const pointers = new Map();
  let mode = null, holdTimer = null, startAt = 0, startPt = null, moved = 0, raf = 0, lastClient = null;
  const mid = () => { let x = 0, y = 0; for (const p of pointers.values()) { x += p.x; y += p.y; } return { x: x / pointers.size, y: y / pointers.size }; };
  const toDoc = (cx, cy) => { const r = docEl.getBoundingClientRect(); return { x: cx - r.left, y: cy - r.top }; };

  function beginStroke(e) {
    mode = 'stroke'; startAt = performance.now(); startPt = { x: e.clientX, y: e.clientY }; moved = 0; lastClient = { x: e.clientX, y: e.clientY };
    const p = toDoc(e.clientX, e.clientY);
    stroke = { path: [{ ...p, t: 0 }], held: false, t0: Date.now() };
    holdTimer = setTimeout(() => { if (stroke && moved < TAP_PX) { stroke.held = true; tick(); schedule(); } }, HOLD_MS);
  }
  function addPoint(cx, cy) {
    lastClient = { x: cx, y: cy };
    const p = toDoc(cx, cy); const last = stroke.path[stroke.path.length - 1];
    if (Math.hypot(p.x - last.x, p.y - last.y) < 2) return;
    stroke.path.push({ ...p, t: Math.round(performance.now() - startAt) });
    schedule();
  }
  function schedule() { if (!raf) raf = requestAnimationFrame(frame); }
  function frame() {
    raf = 0; if (!alive) return;
    if (stroke && mode === 'stroke') {
      // near the top or bottom edge the page scrolls by itself so a long swipe can go on
      const r = scrollEl.getBoundingClientRect();
      if (lastClient && moved >= TAP_PX) {
        const topD = lastClient.y - r.top, botD = r.bottom - lastClient.y; let dy = 0;
        if (topD < EDGE) dy = -Math.ceil((EDGE - Math.max(0, topD)) / 5); else if (botD < EDGE) dy = Math.ceil((EDGE - Math.max(0, botD)) / 5);
        if (dy) { const before = scrollEl.scrollTop; scrollEl.scrollTop += dy; if (scrollEl.scrollTop !== before) { const p = toDoc(lastClient.x, lastClient.y); stroke.path.push({ ...p, t: Math.round(performance.now() - startAt) }); } raf = requestAnimationFrame(frame); }
      }
      const cur = compute({ type: 'stroke', path: stroke.path, held: stroke.held });
      paint(cur, true); drawTrail(cur);
    }
  }
  function drawTrail(cur) {
    const dpr = window.devicePixelRatio || 1; const hr = el.getBoundingClientRect();
    if (trail.width !== Math.round(hr.width * dpr)) { trail.width = Math.round(hr.width * dpr); trail.height = Math.round(hr.height * dpr); }
    const g = trail.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, hr.width, hr.height);
    if (!stroke) return;
    const d = docEl.getBoundingClientRect(); const lag = 2; // the highlight trails a little behind the finger so the confirmed part is always visible
    const pts = stroke.path.slice(0, Math.max(1, stroke.path.length - lag));
    const restart = cur && cur.strokes.length && cur.strokes[cur.strokes.length - 1].restart;
    g.lineCap = 'round'; g.lineJoin = 'round'; g.lineWidth = stroke.held ? 26 : 12; g.strokeStyle = restart ? 'rgba(255, 224, 102, .55)' : 'rgba(124, 196, 255, .55)';
    g.beginPath(); pts.forEach((p, i) => { const x = p.x + d.left - hr.left, y = p.y + d.top - hr.top; if (i) g.lineTo(x, y); else g.moveTo(x, y); }); g.stroke();
  }
  function clearTrail() { const g = trail.getContext('2d'); g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, trail.width, trail.height); }
  function endStroke() {
    clearTimeout(holdTimer); const s = stroke; stroke = null; clearTrail();
    if (!s) return;
    const dt = performance.now() - startAt;
    if (moved < TAP_PX && dt < TAP_MS) { tapAt(s.path[0]); paint(res, false); return; }
    if (s.path.length < 2) { paint(res, false); return; }
    const a = { type: 'stroke', path: s.path, held: s.held, t0: s.t0, t1: Date.now() };
    const probe = resolve(model.doc, [...actions, a], W);
    if (probe.strokes.length === res.strokes.length) { paint(res, false); return; } // the swipe touched no words
    push(a);
  }
  function nearestWord(p, pred) {
    let best = null, bd = Infinity;
    for (const o of wordEls.values()) { if (pred && !pred(o)) continue; const r = o.wr; const dx = p.x < r.x ? r.x - p.x : p.x > r.x + r.w ? p.x - r.x - r.w : 0; const dy = p.y < r.y ? r.y - p.y : p.y > r.y + r.h ? p.y - r.y - r.h : 0; const d = Math.hypot(dx, dy); if (d < bd) { bd = d; best = o; } }
    return bd <= 12 ? best : null;
  }
  function tapAt(pt) {
    if (anchorMode != null) {
      const seam = res.view.seams[anchorMode];
      const o = nearestWord(pt, (x) => x.line.fi === seam.to && !x.word.dim);
      if (!o) { say('Tap a word on the next page.'); return; }
      const idx = anchorMode; anchorMode = null; push({ type: 'anchor', seam: idx, lineIdx: o.word.li, wordIdx: o.word.wi }); return;
    }
    const flagged = flagWordIds();
    const fo = nearestWord(pt, (x) => flagged.has(x.word.id));
    if (fo) { const f = res.flags.find((q) => q.lineId === fo.line.id); if (f) { flagSheet(f); return; } }
    const lo = nearestWord(pt, null);
    if (lo) { const line = lo.line; const kept = line.words.some((w) => !w.dim && res.kept(w)); push({ type: kept ? 'cutLine' : 'keepLine', lineId: line.id }); }
  }

  scrollEl.addEventListener('pointerdown', (e) => {
    if (e.target.closest && e.target.closest('button')) return;
    if (!model) return;
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    try { scrollEl.setPointerCapture(e.pointerId); } catch { /* not capturable */ }
    if (pointers.size === 1) beginStroke(e);
    else { // a second finger: this is scrolling, not a swipe
      if (stroke) { clearTimeout(holdTimer); stroke = null; clearTrail(); paint(res, false); }
      mode = 'scroll'; lastMid = mid();
    }
  });
  let lastMid = null;
  scrollEl.addEventListener('pointermove', (e) => {
    if (!pointers.has(e.pointerId)) return;
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (mode === 'scroll') { const m = mid(); if (lastMid) scrollEl.scrollTop -= m.y - lastMid.y; lastMid = m; setThumb(); return; }
    if (mode === 'stroke' && stroke) { moved = Math.max(moved, Math.hypot(e.clientX - startPt.x, e.clientY - startPt.y)); if (moved >= TAP_PX) clearTimeout(holdTimer); addPoint(e.clientX, e.clientY); }
  });
  const up = (e) => {
    if (!pointers.has(e.pointerId)) return;
    pointers.delete(e.pointerId);
    if (pointers.size === 0) { if (mode === 'stroke') endStroke(); mode = null; lastMid = null; } else if (mode === 'scroll') lastMid = mid();
  };
  scrollEl.addEventListener('pointerup', up); scrollEl.addEventListener('pointercancel', (e) => { if (mode === 'stroke') { clearTimeout(holdTimer); stroke = null; clearTrail(); paint(res, false); } up(e); });
  scrollEl.addEventListener('scroll', setThumb, { passive: true });
  // the strip on the right edge scrolls with one finger
  scrub.addEventListener('pointerdown', (e) => { scrub.setPointerCapture(e.pointerId); scrub._on = true; scrubTo(e); });
  scrub.addEventListener('pointermove', (e) => { if (scrub._on) scrubTo(e); });
  scrub.addEventListener('pointerup', () => { scrub._on = false; }); scrub.addEventListener('pointercancel', () => { scrub._on = false; });
  function scrubTo(e) { const r = scrub.getBoundingClientRect(); const f = Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)); scrollEl.scrollTop = f * (scrollEl.scrollHeight - scrollEl.clientHeight); }

  // ---- menus, leaving, finishing
  function moreSheet() {
    sheet({ label: 'More', content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'More'),
      h('p', { class: 'sheet-note' }, 'Tap a line to keep or cut it. Use two fingers, or the strip on the right edge, to scroll.'),
      model ? bigButton('Share how it read my recording (for testing)', async () => { close(false); const ok = await shareText('Touch Recipe reads', JSON.stringify(evaluationBundle(model.frames, null))); if (!ok) say('Sharing is not available here.'); }, { primary: false }) : null,
      textButton('Close', () => close())) });
  }
  const cleanup = async () => { if (!model || !model.temp) return; const t = model.temp; model.temp = null; await native.cleanup([...(t.files || []), t.video, t.dir].filter(Boolean)); };
  function leave() {
    const out = async () => { cancelled = true; await cleanup(); if (params.videoPath && !model) await native.cleanup([params.videoPath]); nav.backOr(Routes.IMPORT); };
    if (actions.length) confirmDialog('Leave without making a recipe?', 'Your swipes on this recording will be lost.', 'Leave', out, true); else out();
  }
  async function finish() {
    if (finished) return; finished = true;
    const text = assemble(res);
    if (!text.trim()) { finished = false; say('Nothing is kept yet.'); return; }
    busyShow('Making your recipe…');
    try {
      let draft = ctx.importer.ocrDraft(text);
      const names = [];
      for (const F of model.frames) { try { const b = await (await fetch(F.uri)).blob(); names.push(await ctx.drafts.saveFile(b, 'jpg')); } catch { /* keeping the pages is best effort */ } }
      const sig = signals(res);
      draft = ctx.importer.withSource(draft, { kind: 'IMAGE', files: names, cleaned: [], text, dishPhoto: null, recording: { strokes: strokeJson(res), signals: sig, pages: model.frames.length, stats: model.stats || null } });
      const notes = [];
      res.view.seams.forEach((s) => {
        if (s.method !== 'none' || s.manual) return;
        const side = (fi) => res.view.frames[fi].lines.some((l) => l.words.some((w) => !w.dim && res.kept(w)));
        if (side(s.from) && side(s.to)) notes.push({ id: newId(), target: 'f:notes', text: `Some text may be missing between page ${s.from + 1} and page ${s.to + 1} of the recording. Check the Original tab.`, resolved: false, page: s.to, x: null, y: null });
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
  function measure() { W = Math.max(260, Math.floor(scrollEl.clientWidth - 24)); }
  async function start() {
    busyShow('Starting…');
    try {
      const out = await processRecording(native, params.videoPath, { onStatus: (m) => { if (alive) busyMsg(m); }, isCancelled: () => cancelled || !alive });
      if (!alive) { await native.cleanup([...(out.temp.files || []), out.temp.video]); return; }
      model = out; model.stats = out.stats; measure(); rerender(); busyHide();
      title.textContent = `Screen recording · ${model.frames.length} page${model.frames.length === 1 ? '' : 's'}`;
      if (!seen(ctx)) { markSeen(ctx); }
      say('Swipe along the recipe. Two fingers scroll. Tap a line to keep or cut it.', { ms: 6500 });
    } catch (e) {
      if (!alive || e instanceof RecordingCancelled) return;
      await native.cleanup([params.videoPath]);
      failed(e instanceof RecordingFailure ? e.userMessage : "That recording couldn't be read. Try recording again, or import screenshots instead.");
    }
  }
  const screen = { el, destroy() { alive = false; cancelled = true; cancelAnimationFrame(raf); clearTimeout(holdTimer); if (!finished) cleanup(); } };
  if (model) { busyHide(); setTimeout(() => { measure(); rerender(); }, 0); } else setTimeout(start, 0);
  return screen;
}
