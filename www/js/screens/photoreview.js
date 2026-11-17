// Photo review & masking for Touch Recipe import (one-finger, Toolbox-style).
// Opens after Take/Choose photo(s). User can mask and box Title/Ingredients/Steps.
// On final Keep, returns clean images + JSON markup to the importer.

import { h } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { say } from '../ui/widgets.js';

const MODES = {
  NONE: 'none', SELECT: 'select', MOVE: 'move', SHAPE: 'shape',
  PAN: 'pan', MAGNIFY: 'magnify',
  OUTSIDE: 'outside', INSIDE: 'inside',
  TITLE: 'title', INGREDIENTS: 'ingredients', STEPS: 'steps',
};

const SECTION_COLORS = {
  title: '#e11d48', ingredients: '#2563eb', steps: '#16a34a', outside: '#000', inside: '#444',
};

export function photoReviewScreen(params, ctx, nav) {
  const files = params.files || [];
  if (!files.length) { nav.backOr(Routes.IMPORT); return { el: h('div'), destroy() {} }; }

  const state = {
    index: 0,
    photos: files.map((f) => ({
      file: f,
      url: URL.createObjectURL(f),
      history: [[]], // stack of box snapshots
      histIdx: 0,
      boxes: [], // {id, type, x,y,w,h, color}
      nextId: 1,
    })),
    mode: MODES.NONE,
    panelOpen: true,
    zoom: 1, panX: 0, panY: 0,
    activeBox: null,
  };

  const root = h('div', { style: 'position:absolute;inset:0;background:#111;overflow:hidden;touch-action:none' });
  const canvas = h('canvas', { style: 'position:absolute;inset:0;width:100%;height:100%' });
  const progress = h('div', { style: 'position:absolute;top:12px;left:50%;transform:translateX(-50%);color:#fff;font-size:15px;background:rgba(0,0,0,.5);padding:4px 12px;border-radius:12px;z-index:5' });
  const thinRow = h('div', { style: 'position:absolute;bottom:0;left:0;right:0;height:52px;background:#1a1a1a;display:flex;align-items:center;justify-content:space-around;z-index:10;border-top:1px solid #333' });
  const panel = h('div', { style: 'position:absolute;bottom:52px;left:0;right:0;background:#222;color:#fff;padding:12px;z-index:9;transition:transform .2s;max-height:40vh;overflow:auto' });

  root.append(canvas, progress, panel, thinRow);

  const ctx2d = canvas.getContext('2d');
  let img = new Image();

  function current() { return state.photos[state.index]; }
  function pushHistory() {
    const p = current();
    p.history = p.history.slice(0, p.histIdx + 1);
    p.history.push(JSON.parse(JSON.stringify(p.boxes)));
    p.histIdx = p.history.length - 1;
  }
  function undo() {
    const p = current();
    if (p.histIdx > 0) { p.histIdx--; p.boxes = JSON.parse(JSON.stringify(p.history[p.histIdx])); draw(); }
  }
  function redo() {
    const p = current();
    if (p.histIdx < p.history.length - 1) { p.histIdx++; p.boxes = JSON.parse(JSON.stringify(p.history[p.histIdx])); draw(); }
  }

  function draw() {
    const p = current();
    progress.textContent = `Photo ${state.index + 1} of ${state.photos.length}`;
    const w = canvas.width = canvas.clientWidth;
    const h = canvas.height = canvas.clientHeight;
    ctx2d.clearRect(0, 0, w, h);
    ctx2d.save();
    ctx2d.translate(w / 2 + state.panX, h / 2 + state.panY);
    ctx2d.scale(state.zoom, state.zoom);
    if (img.complete && img.naturalWidth) {
      const scale = Math.min(w / img.naturalWidth, h / img.naturalHeight) * 0.9;
      ctx2d.drawImage(img, -img.naturalWidth * scale / 2, -img.naturalHeight * scale / 2, img.naturalWidth * scale, img.naturalHeight * scale);
      // masks & boxes
      p.boxes.forEach((b) => {
        ctx2d.strokeStyle = b.color || '#fff';
        ctx2d.lineWidth = 3 / state.zoom;
        ctx2d.strokeRect(b.x, b.y, b.w, b.h);
        if (b.type === 'outside' || b.type === 'inside') {
          ctx2d.fillStyle = 'rgba(0,0,0,0.75)';
          // simplified live overlay placeholder
          if (b.type === 'inside') ctx2d.fillRect(b.x, b.y, b.w, b.h);
        }
      });
    }
    ctx2d.restore();
  }

  function loadPhoto() {
    const p = current();
    img.onload = draw;
    img.src = p.url;
    draw();
  }

  // Thin row buttons
  const tools = [
    ['Undo', undo], ['Redo', redo],
    ['Magnify', () => { state.mode = MODES.MAGNIFY; }],
    ['Pan', () => { state.mode = MODES.PAN; }],
    ['Select', () => { state.mode = MODES.SELECT; }],
    ['Move', () => { state.mode = MODES.MOVE; }],
  ];
  tools.forEach(([label, fn]) => {
    thinRow.append(h('button', { type: 'button', style: 'background:none;border:none;color:#fff;font-size:13px;padding:8px', onclick: fn }, label));
  });

  // Panel
  function buildPanel() {
    panel.replaceChildren(
      h('div', { style: 'font-size:13px;margin-bottom:8px;opacity:.8' }, 'Black areas will be ignored when Touch Recipe reads the recipe.'),
      h('div', { style: 'display:flex;flex-wrap:wrap;gap:8px' },
        ...['Outside Mask', 'Inside Mask', 'Title', 'Ingredients', 'Steps', 'Keep'].map((label) =>
          h('button', {
            type: 'button',
            style: 'background:#333;color:#fff;border:none;padding:10px 14px;border-radius:8px;font-size:14px',
            onclick: () => handlePanel(label),
          }, label)
        )
      )
    );
  }
  function handlePanel(label) {
    if (label === 'Keep') return doKeep();
    const map = { 'Outside Mask': MODES.OUTSIDE, 'Inside Mask': MODES.INSIDE, Title: MODES.TITLE, Ingredients: MODES.INGREDIENTS, Steps: MODES.STEPS };
    state.mode = map[label] || MODES.NONE;
    say(label + ' mode');
  }
  buildPanel();

  function doKeep() {
    if (state.index < state.photos.length - 1) {
      state.index++;
      loadPhoto();
      return;
    }
    // Final: build clean images + markup and hand off
    finishImport();
  }

  async function finishImport() {
    const markup = state.photos.map((p) => ({
      boxes: p.boxes,
      // clean image would be generated here by applying black masks
    }));
    // For now, pass original files + markup; importer can apply masks
    const input = { type: 'images-markup', files: state.photos.map((p) => p.file), markup };
    nav.go(Routes.IMPORT, { startImport: input });
    // Actual start happens in import screen via param
  }

  // Basic touch handling (one-finger)
  let start = null;
  canvas.addEventListener('pointerdown', (e) => { start = { x: e.clientX, y: e.clientY, mode: state.mode }; });
  canvas.addEventListener('pointermove', (e) => {
    if (!start) return;
    const dx = e.clientX - start.x, dy = e.clientY - start.y;
    if (state.mode === MODES.PAN) { state.panX += dx; state.panY += dy; start.x = e.clientX; start.y = e.clientY; draw(); }
    if (state.mode === MODES.MAGNIFY) { state.zoom = Math.max(0.5, Math.min(4, state.zoom + dy * -0.005)); draw(); }
  });
  canvas.addEventListener('pointerup', () => { start = null; });

  loadPhoto();
  return { el: root, destroy() { state.photos.forEach((p) => URL.revokeObjectURL(p.url)); } };
}
