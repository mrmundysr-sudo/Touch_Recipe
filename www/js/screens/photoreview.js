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
  title: '#e11d48', ingredients: '#2563eb', steps: '#16a34a',
  outside: '#ffffff', inside: '#aaaaaa',
};

export function photoReviewScreen(params, ctx, nav) {
  const files = params.files || [];
  if (!files.length) { nav.backOr(Routes.IMPORT); return { el: h('div'), destroy() {} }; }

  const state = {
    index: 0,
    photos: files.map((f) => ({
      file: f,
      url: URL.createObjectURL(f),
      history: [[]],
      histIdx: 0,
      boxes: [],
      nextId: 1,
    })),
    mode: MODES.NONE,
    panelOpen: true,
    zoom: 1,
    panX: 0,
    panY: 0,
    activeBoxId: null,
    creating: null,
  };

  const root = h('div', { style: 'position:absolute;inset:0;background:#111;overflow:hidden;touch-action:none;user-select:none' });
  const canvas = h('canvas', { style: 'position:absolute;inset:0;width:100%;height:100%' });
  const progress = h('div', { style: 'position:absolute;top:12px;left:50%;transform:translateX(-50%);color:#fff;font-size:15px;background:rgba(0,0,0,.55);padding:4px 12px;border-radius:12px;z-index:5;pointer-events:none' });
  const thinRow = h('div', { style: 'position:absolute;bottom:0;left:0;right:0;height:52px;background:#1a1a1a;display:flex;align-items:center;justify-content:space-around;z-index:10;border-top:1px solid #333' });
  const panel = h('div', { style: 'position:absolute;left:0;right:0;background:#222;color:#fff;padding:12px 12px 8px;z-index:9;transition:transform .22s ease;max-height:42vh;overflow:auto;border-top:1px solid #333' });
  const panelHandle = h('div', { style: 'position:absolute;top:-18px;left:50%;transform:translateX(-50%);width:48px;height:6px;background:#666;border-radius:3px;z-index:11' });

  root.append(canvas, progress, panel, thinRow);
  panel.append(panelHandle);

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
    if (p.histIdx > 0) {
      p.histIdx--;
      p.boxes = JSON.parse(JSON.stringify(p.history[p.histIdx]));
      state.activeBoxId = null;
      draw();
    }
  }
  function redo() {
    const p = current();
    if (p.histIdx < p.history.length - 1) {
      p.histIdx++;
      p.boxes = JSON.parse(JSON.stringify(p.history[p.histIdx]));
      draw();
    }
  }

  function setPanel(open) {
    state.panelOpen = open;
    panel.style.transform = open ? 'translateY(0)' : 'translateY(calc(100% - 18px))';
    panel.style.bottom = '52px';
  }
  setPanel(true);

  function proposeBoxes() {
    const p = current();
    if (p.boxes.length) return;
    // Conservative auto-proposals: title near top, ingredients middle, steps lower.
    // Coordinates are in canvas world space (centered on image).
    const proposals = [
      { type: 'title', x: -140, y: -180, w: 280, h: 60, color: SECTION_COLORS.title },
      { type: 'ingredients', x: -160, y: -40, w: 320, h: 140, color: SECTION_COLORS.ingredients },
      { type: 'steps', x: -160, y: 120, w: 320, h: 160, color: SECTION_COLORS.steps },
    ];
    p.boxes = proposals.map((b) => ({ ...b, id: p.nextId++ }));
    pushHistory();
    draw();
  }

  function draw() {
    const p = current();
    progress.textContent = `Photo ${state.index + 1} of ${state.photos.length}`;
    const w = canvas.width = canvas.clientWidth || window.innerWidth;
    const h = canvas.height = canvas.clientHeight || window.innerHeight;
    ctx2d.clearRect(0, 0, w, h);
    ctx2d.save();
    ctx2d.translate(w / 2 + state.panX, h / 2 + state.panY);
    ctx2d.scale(state.zoom, state.zoom);

    if (img.complete && img.naturalWidth) {
      const scale = Math.min(w / img.naturalWidth, h / img.naturalHeight) * 0.85;
      const iw = img.naturalWidth * scale;
      const ih = img.naturalHeight * scale;
      ctx2d.drawImage(img, -iw / 2, -ih / 2, iw, ih);

      // Live black overlay for Outside Mask: black everything not inside a keep box
      const keep = p.boxes.filter((b) => b.type === 'title' || b.type === 'ingredients' || b.type === 'steps' || b.type === 'outside');
      if (keep.length && p.boxes.some((b) => b.type === 'outside' || state.mode === MODES.OUTSIDE)) {
        ctx2d.fillStyle = 'rgba(0,0,0,0.72)';
        ctx2d.fillRect(-iw / 2 - 200, -ih / 2 - 200, iw + 400, ih + 400);
        ctx2d.globalCompositeOperation = 'destination-out';
        keep.forEach((b) => ctx2d.fillRect(b.x, b.y, b.w, b.h));
        ctx2d.globalCompositeOperation = 'source-over';
      }

      // Draw boxes
      p.boxes.forEach((b) => {
        const active = b.id === state.activeBoxId;
        ctx2d.strokeStyle = b.color || '#fff';
        ctx2d.lineWidth = (active ? 4 : 2.5) / state.zoom;
        ctx2d.strokeRect(b.x, b.y, b.w, b.h);
        if (b.type === 'inside') {
          ctx2d.fillStyle = 'rgba(0,0,0,0.65)';
          ctx2d.fillRect(b.x, b.y, b.w, b.h);
        }
        // label
        ctx2d.fillStyle = b.color || '#fff';
        ctx2d.font = `${12 / state.zoom}px system-ui`;
        ctx2d.fillText(b.type, b.x + 4, b.y - 4);
      });

      // creating preview
      if (state.creating) {
        const c = state.creating;
        ctx2d.strokeStyle = SECTION_COLORS[c.type] || '#fff';
        ctx2d.setLineDash([6 / state.zoom, 4 / state.zoom]);
        ctx2d.strokeRect(c.x, c.y, c.w, c.h);
        ctx2d.setLineDash([]);
      }
    }
    ctx2d.restore();
  }

  function loadPhoto() {
    const p = current();
    img.onload = () => { proposeBoxes(); draw(); };
    img.src = p.url;
    if (img.complete) proposeBoxes();
    draw();
  }

  // Thin row
  const tools = [
    ['Undo', undo], ['Redo', redo],
    ['Magnify', () => { state.mode = MODES.MAGNIFY; say('Magnify: drag up/down'); }],
    ['Pan', () => { state.mode = MODES.PAN; say('Pan: drag to move view'); }],
    ['Select', () => { state.mode = MODES.SELECT; say('Select: tap a box'); }],
    ['Move', () => { state.mode = MODES.MOVE; say('Move: drag a box'); }],
  ];
  tools.forEach(([label, fn]) => {
    thinRow.append(h('button', {
      type: 'button',
      style: 'background:none;border:none;color:#fff;font-size:13px;padding:8px 4px;min-width:52px',
      onclick: fn,
    }, label));
  });

  function buildPanel() {
    const btns = ['Outside Mask', 'Inside Mask', 'Title', 'Ingredients', 'Steps', 'Keep'];
    panel.replaceChildren(
      panelHandle,
      h('div', { style: 'font-size:13px;margin:4px 0 10px;opacity:.85' }, 'Black areas will be ignored when Touch Recipe reads the recipe.'),
      h('div', { style: 'display:flex;flex-wrap:wrap;gap:8px' },
        ...btns.map((label) => h('button', {
          type: 'button',
          style: 'background:#3a3a3a;color:#fff;border:none;padding:10px 12px;border-radius:8px;font-size:14px',
          onclick: () => handlePanel(label),
        }, label))
      )
    );
  }

  function handlePanel(label) {
    if (label === 'Keep') return doKeep();
    const map = {
      'Outside Mask': MODES.OUTSIDE,
      'Inside Mask': MODES.INSIDE,
      Title: MODES.TITLE,
      Ingredients: MODES.INGREDIENTS,
      Steps: MODES.STEPS,
    };
    state.mode = map[label] || MODES.NONE;
    say(label + ' — drag on the photo to draw a box');
    setPanel(false);
  }
  buildPanel();

  // Panel slide: swipe on handle or tap handle
  let panelStartY = 0;
  panelHandle.addEventListener('pointerdown', (e) => {
    panelStartY = e.clientY;
    e.stopPropagation();
  });
  panelHandle.addEventListener('pointerup', (e) => {
    const dy = e.clientY - panelStartY;
    if (Math.abs(dy) > 20) setPanel(dy < 0);
    else setPanel(!state.panelOpen);
  });

  function doKeep() {
    if (state.index < state.photos.length - 1) {
      state.index++;
      state.zoom = 1; state.panX = 0; state.panY = 0; state.activeBoxId = null;
      loadPhoto();
      setPanel(true);
      return;
    }
    finishImport();
  }

  async function finishImport() {
    const markup = state.photos.map((p) => ({ boxes: p.boxes }));
    const input = { type: 'images-markup', files: state.photos.map((p) => p.file), markup };
    nav.go(Routes.IMPORT, { startImport: input });
  }

  // Coordinate helpers
  function toWorld(clientX, clientY) {
    const rect = canvas.getBoundingClientRect();
    const x = (clientX - rect.left - canvas.width / 2 - state.panX) / state.zoom;
    const y = (clientY - rect.top - canvas.height / 2 - state.panY) / state.zoom;
    return { x, y };
  }

  function hitBox(wx, wy) {
    const p = current();
    for (let i = p.boxes.length - 1; i >= 0; i--) {
      const b = p.boxes[i];
      if (wx >= b.x && wx <= b.x + b.w && wy >= b.y && wy <= b.y + b.h) return b;
    }
    return null;
  }

  // Touch / pointer
  let ptr = null;
  canvas.addEventListener('pointerdown', (e) => {
    const wpt = toWorld(e.clientX, e.clientY);
    ptr = { x: e.clientX, y: e.clientY, wx: wpt.x, wy: wpt.y, mode: state.mode, moved: false };

    if (state.mode === MODES.SELECT || state.mode === MODES.MOVE || state.mode === MODES.NONE) {
      const hit = hitBox(wpt.x, wpt.y);
      if (hit) {
        state.activeBoxId = hit.id;
        state.mode = MODES.MOVE;
        ptr.box = hit;
        draw();
      }
    } else if ([MODES.OUTSIDE, MODES.INSIDE, MODES.TITLE, MODES.INGREDIENTS, MODES.STEPS].includes(state.mode)) {
      state.creating = { type: state.mode, x: wpt.x, y: wpt.y, w: 0, h: 0, color: SECTION_COLORS[state.mode] };
    }
  });

  canvas.addEventListener('pointermove', (e) => {
    if (!ptr) return;
    const dx = e.clientX - ptr.x;
    const dy = e.clientY - ptr.y;
    if (Math.abs(dx) + Math.abs(dy) > 4) ptr.moved = true;
    const wpt = toWorld(e.clientX, e.clientY);

    if (state.mode === MODES.PAN) {
      state.panX += dx; state.panY += dy;
      ptr.x = e.clientX; ptr.y = e.clientY;
      draw();
    } else if (state.mode === MODES.MAGNIFY) {
      state.zoom = Math.max(0.4, Math.min(5, state.zoom + (-dy) * 0.008));
      ptr.y = e.clientY;
      draw();
    } else if (state.creating) {
      state.creating.w = wpt.x - state.creating.x;
      state.creating.h = wpt.y - state.creating.y;
      draw();
    } else if (ptr.box && state.mode === MODES.MOVE) {
      ptr.box.x += (wpt.x - ptr.wx);
      ptr.box.y += (wpt.y - ptr.wy);
      ptr.wx = wpt.x; ptr.wy = wpt.y;
      draw();
    }
  });

  canvas.addEventListener('pointerup', () => {
    if (state.creating && (Math.abs(state.creating.w) > 20 || Math.abs(state.creating.h) > 20)) {
      const c = state.creating;
      if (c.w < 0) { c.x += c.w; c.w = -c.w; }
      if (c.h < 0) { c.y += c.h; c.h = -c.h; }
      const p = current();
      p.boxes.push({ ...c, id: p.nextId++ });
      pushHistory();
      state.activeBoxId = p.boxes[p.boxes.length - 1].id;
    }
    state.creating = null;
    ptr = null;
    draw();
  });

  // Resize on window change
  const ro = new ResizeObserver(() => draw());
  ro.observe(root);

  loadPhoto();
  return {
    el: root,
    destroy() {
      ro.disconnect();
      state.photos.forEach((p) => URL.revokeObjectURL(p.url));
    },
  };
}
