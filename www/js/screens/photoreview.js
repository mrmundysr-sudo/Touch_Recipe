// Photo review & masking for Touch Recipe import.
// One-finger Toolbox-style controls. Boxes stored in normalized image coordinates (0-1).
// Live black overlay for Outside Mask. On Keep, hands clean images + JSON to importer.

import { h } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { say } from '../ui/widgets.js';

const MODES = {
  NONE: 'none', SELECT: 'select', MOVE: 'move', SHAPE: 'shape',
  PAN: 'pan', MAGNIFY: 'magnify',
  OUTSIDE: 'outside', INSIDE: 'inside',
  TITLE: 'title', INGREDIENTS: 'ingredients', STEPS: 'steps',
};

const COLORS = {
  title: '#e11d48',
  ingredients: '#2563eb',
  steps: '#16a34a',
  outside: '#f8fafc',
  inside: '#94a3b8',
};

const HANDLE = 14;
const THIN_H = 56;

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
    resizing: null,
    imgRect: null,
  };

  const root = h('div', { style: 'position:absolute;inset:0;background:#0f1419;overflow:hidden;touch-action:none;user-select:none;-webkit-user-select:none' });
  const canvas = h('canvas', { style: 'position:absolute;inset:0;width:100%;height:100%' });
  const progress = h('div', { style: 'position:absolute;top:max(12px, env(safe-area-inset-top));left:50%;transform:translateX(-50%);color:#fff;font-size:15px;font-weight:600;background:rgba(0,0,0,.6);padding:6px 14px;border-radius:20px;z-index:5;pointer-events:none' });

  const thinRow = h('div', { style: `position:absolute;bottom:0;left:0;right:0;height:${THIN_H}px;background:#1a1f24;display:flex;align-items:center;justify-content:space-around;z-index:20;border-top:1px solid #2d333b;padding-bottom:env(safe-area-inset-bottom)` });

  const panel = h('div', {
    style: `position:absolute;left:0;right:0;bottom:${THIN_H}px;background:#1f2429;color:#e6edf3;z-index:15;transition:transform .25s ease;max-height:42vh;overflow:auto;border-top:1px solid #2d333b;box-shadow:0 -4px 16px rgba(0,0,0,.4)`,
  });
  const panelHandle = h('div', {
    style: 'position:absolute;top:-32px;left:50%;transform:translateX(-50%);width:80px;height:32px;background:#2d333b;border-radius:12px 12px 0 0;z-index:16;display:flex;align-items:center;justify-content:center;cursor:pointer;border:1px solid #444;border-bottom:none',
  });
  const handleChevron = h('span', { style: 'color:#c9d1d9;font-size:20px;font-weight:700;line-height:1' }, '▼');
  panelHandle.append(handleChevron);

  root.append(canvas, progress, panel, thinRow);
  panel.append(panelHandle);

  const ctx2d = canvas.getContext('2d');
  let img = new Image();
  img.crossOrigin = 'anonymous';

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
    // Measure content height so we can slide it fully down
    const contentH = panel.scrollHeight || 180;
    panel.style.transform = open ? 'translateY(0)' : `translateY(${contentH - 32}px)`;
    handleChevron.textContent = open ? '▼' : '▲';
  }
  setPanel(true);

  function proposeBoxes() {
    const p = current();
    if (p.boxes.length) return;
    const proposals = [
      { type: 'title', nx: 0.12, ny: 0.06, nw: 0.76, nh: 0.12 },
      { type: 'ingredients', nx: 0.08, ny: 0.22, nw: 0.84, nh: 0.28 },
      { type: 'steps', nx: 0.08, ny: 0.54, nw: 0.84, nh: 0.38 },
    ];
    p.boxes = proposals.map((b) => ({ ...b, id: p.nextId++, color: COLORS[b.type] }));
    pushHistory();
    draw();
  }

  function computeImgRect() {
    if (!img.complete || !img.naturalWidth) return null;
    const cw = canvas.width;
    const ch = canvas.height;
    const scale = Math.min(cw / img.naturalWidth, ch / img.naturalHeight) * 0.88 * state.zoom;
    const w = img.naturalWidth * scale;
    const h = img.naturalHeight * scale;
    const x = cw / 2 + state.panX - w / 2;
    const y = ch / 2 + state.panY - h / 2;
    return { x, y, w, h, scale };
  }

  function normToScreen(b) {
    const r = state.imgRect;
    if (!r) return null;
    return {
      x: r.x + b.nx * r.w,
      y: r.y + b.ny * r.h,
      w: b.nw * r.w,
      h: b.nh * r.h,
    };
  }

  function screenToNorm(sx, sy, sw, sh) {
    const r = state.imgRect;
    if (!r) return null;
    return {
      nx: (sx - r.x) / r.w,
      ny: (sy - r.y) / r.h,
      nw: sw / r.w,
      nh: sh / r.h,
    };
  }

  function draw() {
    const p = current();
    progress.textContent = `Photo ${state.index + 1} of ${state.photos.length}`;
    const w = canvas.width = canvas.clientWidth || window.innerWidth;
    const h = canvas.height = canvas.clientHeight || window.innerHeight;
    ctx2d.clearRect(0, 0, w, h);
    ctx2d.fillStyle = '#0f1419';
    ctx2d.fillRect(0, 0, w, h);

    state.imgRect = computeImgRect();
    const r = state.imgRect;
    if (r && img.complete) {
      ctx2d.drawImage(img, r.x, r.y, r.w, r.h);

      const keepTypes = ['title', 'ingredients', 'steps', 'outside'];
      const keeps = p.boxes.filter((b) => keepTypes.includes(b.type));
      const hasOutside = p.boxes.some((b) => b.type === 'outside') || state.mode === MODES.OUTSIDE;
      if (hasOutside && keeps.length) {
        ctx2d.save();
        ctx2d.beginPath();
        ctx2d.rect(r.x - 40, r.y - 40, r.w + 80, r.h + 80);
        keeps.forEach((b) => {
          const s = normToScreen(b);
          if (s) ctx2d.rect(s.x, s.y, s.w, s.h);
        });
        ctx2d.fillStyle = 'rgba(0,0,0,0.78)';
        ctx2d.fill('evenodd');
        ctx2d.restore();
      }

      p.boxes.filter((b) => b.type === 'inside').forEach((b) => {
        const s = normToScreen(b);
        if (s) {
          ctx2d.fillStyle = 'rgba(0,0,0,0.78)';
          ctx2d.fillRect(s.x, s.y, s.w, s.h);
        }
      });

      p.boxes.forEach((b) => {
        const s = normToScreen(b);
        if (!s) return;
        const active = b.id === state.activeBoxId;
        ctx2d.strokeStyle = b.color || COLORS[b.type] || '#fff';
        ctx2d.lineWidth = active ? 3.5 : 2;
        ctx2d.strokeRect(s.x, s.y, s.w, s.h);
        ctx2d.fillStyle = b.color || COLORS[b.type] || '#fff';
        ctx2d.font = '12px system-ui, -apple-system, sans-serif';
        ctx2d.fillText(b.type, s.x + 6, s.y - 6);

        if (active) {
          const hs = HANDLE;
          const pts = [
            [s.x, s.y], [s.x + s.w / 2, s.y], [s.x + s.w, s.y],
            [s.x, s.y + s.h / 2], [s.x + s.w, s.y + s.h / 2],
            [s.x, s.y + s.h], [s.x + s.w / 2, s.y + s.h], [s.x + s.w, s.y + s.h],
          ];
          ctx2d.fillStyle = '#fff';
          ctx2d.strokeStyle = '#111';
          pts.forEach(([px, py]) => {
            ctx2d.beginPath();
            ctx2d.arc(px, py, hs / 2, 0, Math.PI * 2);
            ctx2d.fill();
            ctx2d.stroke();
          });
        }
      });

      if (state.creating) {
        const c = state.creating;
        ctx2d.strokeStyle = COLORS[c.type] || '#fff';
        ctx2d.setLineDash([6, 4]);
        ctx2d.strokeRect(c.sx, c.sy, c.sw, c.sh);
        ctx2d.setLineDash([]);
      }
    }
  }

  function loadPhoto() {
    const p = current();
    img.onload = () => { proposeBoxes(); draw(); };
    img.src = p.url;
    if (img.complete) { proposeBoxes(); draw(); }
  }

  function highlightTool(label) {
    [...thinRow.children].forEach((btn) => {
      btn.style.background = btn.textContent === label ? '#2d333b' : 'transparent';
      btn.style.color = btn.textContent === label ? '#fff' : '#c9d1d9';
    });
  }

  const tools = [
    ['Undo', undo],
    ['Redo', redo],
    ['Magnify', () => { state.mode = MODES.MAGNIFY; highlightTool('Magnify'); say('Drag up to zoom in, down to zoom out'); }],
    ['Pan', () => { state.mode = MODES.PAN; highlightTool('Pan'); say('Drag to move the view'); }],
    ['Select', () => { state.mode = MODES.SELECT; highlightTool('Select'); say('Tap a box to select it'); }],
    ['Move', () => { state.mode = MODES.MOVE; highlightTool('Move'); say('Drag a selected box to move it'); }],
  ];
  tools.forEach(([label, fn]) => {
    thinRow.append(h('button', {
      type: 'button',
      style: 'background:transparent;border:none;color:#c9d1d9;font-size:13px;font-weight:600;padding:8px 6px;min-width:54px;border-radius:8px',
      onclick: fn,
    }, label));
  });

  function buildPanel() {
    const btns = [
      ['Outside Mask', MODES.OUTSIDE],
      ['Inside Mask', MODES.INSIDE],
      ['Title', MODES.TITLE],
      ['Ingredients', MODES.INGREDIENTS],
      ['Steps', MODES.STEPS],
      ['Delete', 'delete'],
      ['Reset', 'reset'],
      ['Keep', 'keep'],
    ];
    panel.replaceChildren(
      panelHandle,
      h('div', { style: 'display:flex;align-items:center;justify-content:space-between;padding:10px 14px 6px' },
        h('div', { style: 'font-size:13px;opacity:.9;line-height:1.35;flex:1;padding-right:10px' }, 'Black areas will be ignored when Touch Recipe reads the recipe.'),
        h('button', {
          type: 'button',
          style: 'background:#3a424b;color:#fff;border:none;padding:8px 14px;border-radius:8px;font-size:14px;font-weight:700;min-height:40px;flex:none',
          onclick: () => setPanel(false),
        }, 'Hide')
      ),
      h('div', { style: 'display:flex;flex-wrap:wrap;gap:8px;padding:0 14px 14px' },
        ...btns.map(([label, key]) => h('button', {
          type: 'button',
          style: `background:${state.mode === key ? '#c63d22' : '#2d333b'};color:#fff;border:none;padding:10px 12px;border-radius:10px;font-size:14px;font-weight:600;min-height:44px`,
          onclick: () => handlePanel(label, key),
        }, label))
      )
    );
    // Re-apply open/closed after content change
    requestAnimationFrame(() => setPanel(state.panelOpen));
  }

  function handlePanel(label, key) {
    if (key === 'keep') return doKeep();
    if (key === 'delete') {
      const p = current();
      if (state.activeBoxId) {
        p.boxes = p.boxes.filter((b) => b.id !== state.activeBoxId);
        state.activeBoxId = null;
        pushHistory();
        draw();
        say('Box deleted');
      }
      return;
    }
    if (key === 'reset') {
      const p = current();
      p.boxes = [];
      p.histIdx = 0;
      p.history = [[]];
      proposeBoxes();
      say('Proposals restored');
      return;
    }
    state.mode = key;
    highlightTool('');
    say(`${label} — drag on the photo to draw`);
    setPanel(false);
    buildPanel();
  }
  buildPanel();

  panelHandle.addEventListener('pointerdown', (e) => {
    e.stopPropagation();
    e.preventDefault();
  });
  panelHandle.addEventListener('pointerup', (e) => {
    e.stopPropagation();
    setPanel(!state.panelOpen);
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
    const markup = state.photos.map((p) => ({
      boxes: p.boxes.map((b) => ({ type: b.type, nx: b.nx, ny: b.ny, nw: b.nw, nh: b.nh })),
    }));
    const input = { type: 'images-markup', files: state.photos.map((p) => p.file), markup };
    nav.go(Routes.IMPORT, { startImport: input });
  }

  function hitHandle(sx, sy, boxScreen) {
    const hs = HANDLE + 6;
    const pts = [
      { id: 'nw', x: boxScreen.x, y: boxScreen.y },
      { id: 'n', x: boxScreen.x + boxScreen.w / 2, y: boxScreen.y },
      { id: 'ne', x: boxScreen.x + boxScreen.w, y: boxScreen.y },
      { id: 'w', x: boxScreen.x, y: boxScreen.y + boxScreen.h / 2 },
      { id: 'e', x: boxScreen.x + boxScreen.w, y: boxScreen.y + boxScreen.h / 2 },
      { id: 'sw', x: boxScreen.x, y: boxScreen.y + boxScreen.h },
      { id: 's', x: boxScreen.x + boxScreen.w / 2, y: boxScreen.y + boxScreen.h },
      { id: 'se', x: boxScreen.x + boxScreen.w, y: boxScreen.y + boxScreen.h },
    ];
    for (const pt of pts) {
      if (Math.hypot(sx - pt.x, sy - pt.y) <= hs) return pt.id;
    }
    return null;
  }

  function hitBox(sx, sy) {
    const p = current();
    for (let i = p.boxes.length - 1; i >= 0; i--) {
      const b = p.boxes[i];
      const s = normToScreen(b);
      if (!s) continue;
      if (sx >= s.x && sx <= s.x + s.w && sy >= s.y && sy <= s.y + s.h) return b;
    }
    return null;
  }

  let ptr = null;
  canvas.addEventListener('pointerdown', (e) => {
    const rect = canvas.getBoundingClientRect();
    const sx = e.clientX - rect.left;
    const sy = e.clientY - rect.top;
    ptr = { sx, sy, moved: false };

    if (state.activeBoxId && (state.mode === MODES.MOVE || state.mode === MODES.SELECT || state.mode === MODES.NONE || state.mode === MODES.SHAPE)) {
      const b = current().boxes.find((x) => x.id === state.activeBoxId);
      const s = b && normToScreen(b);
      if (s) {
        const handle = hitHandle(sx, sy, s);
        if (handle) {
          state.resizing = { id: b.id, handle, start: { ...b }, startScreen: s };
          state.mode = MODES.SHAPE;
          return;
        }
      }
    }

    const hit = hitBox(sx, sy);
    if (hit && (state.mode === MODES.SELECT || state.mode === MODES.MOVE || state.mode === MODES.NONE)) {
      state.activeBoxId = hit.id;
      state.mode = MODES.MOVE;
      ptr.box = hit;
      ptr.startNorm = { nx: hit.nx, ny: hit.ny };
      draw();
      return;
    }

    if ([MODES.OUTSIDE, MODES.INSIDE, MODES.TITLE, MODES.INGREDIENTS, MODES.STEPS].includes(state.mode)) {
      state.creating = { type: state.mode, sx, sy, sw: 0, sh: 0 };
    }
  });

  canvas.addEventListener('pointermove', (e) => {
    if (!ptr) return;
    const rect = canvas.getBoundingClientRect();
    const sx = e.clientX - rect.left;
    const sy = e.clientY - rect.top;
    const dx = sx - ptr.sx;
    const dy = sy - ptr.sy;
    if (Math.abs(dx) + Math.abs(dy) > 3) ptr.moved = true;

    if (state.mode === MODES.PAN) {
      state.panX += dx;
      state.panY += dy;
      ptr.sx = sx; ptr.sy = sy;
      draw();
    } else if (state.mode === MODES.MAGNIFY) {
      state.zoom = Math.max(0.35, Math.min(6, state.zoom + (-dy) * 0.01));
      ptr.sy = sy;
      draw();
    } else if (state.creating) {
      state.creating.sw = sx - state.creating.sx;
      state.creating.sh = sy - state.creating.sy;
      draw();
    } else if (state.resizing) {
      const r = state.imgRect;
      if (!r) return;
      const b = current().boxes.find((x) => x.id === state.resizing.id);
      if (!b) return;
      const start = state.resizing.start;
      const dsx = sx - ptr.sx;
      const dsy = sy - ptr.sy;
      const dnx = dsx / r.w;
      const dny = dsy / r.h;
      let nx = start.nx, ny = start.ny, nw = start.nw, nh = start.nh;
      const hdl = state.resizing.handle;
      if (hdl.includes('w')) { nx += dnx; nw -= dnx; }
      if (hdl.includes('e')) { nw += dnx; }
      if (hdl.includes('n')) { ny += dny; nh -= dny; }
      if (hdl.includes('s')) { nh += dny; }
      if (nw < 0.02) { nw = 0.02; }
      if (nh < 0.02) { nh = 0.02; }
      b.nx = Math.max(0, Math.min(1 - nw, nx));
      b.ny = Math.max(0, Math.min(1 - nh, ny));
      b.nw = Math.min(1 - b.nx, nw);
      b.nh = Math.min(1 - b.ny, nh);
      draw();
    } else if (ptr.box && state.mode === MODES.MOVE) {
      const r = state.imgRect;
      if (!r) return;
      const dnx = dx / r.w;
      const dny = dy / r.h;
      ptr.box.nx = Math.max(0, Math.min(1 - ptr.box.nw, ptr.startNorm.nx + dnx));
      ptr.box.ny = Math.max(0, Math.min(1 - ptr.box.nh, ptr.startNorm.ny + dny));
      draw();
    }
  });

  canvas.addEventListener('pointerup', () => {
    if (state.creating && (Math.abs(state.creating.sw) > 24 || Math.abs(state.creating.sh) > 24)) {
      let { sx, sy, sw, sh, type } = state.creating;
      if (sw < 0) { sx += sw; sw = -sw; }
      if (sh < 0) { sy += sh; sh = -sh; }
      const n = screenToNorm(sx, sy, sw, sh);
      if (n) {
        n.nx = Math.max(0, Math.min(1, n.nx));
        n.ny = Math.max(0, Math.min(1, n.ny));
        n.nw = Math.max(0.02, Math.min(1 - n.nx, n.nw));
        n.nh = Math.max(0.02, Math.min(1 - n.ny, n.nh));
        const p = current();
        const box = { id: p.nextId++, type, ...n, color: COLORS[type] };
        p.boxes.push(box);
        state.activeBoxId = box.id;
        pushHistory();
      }
    } else if (ptr && ptr.moved && (state.mode === MODES.MOVE || state.resizing)) {
      pushHistory();
    }
    state.creating = null;
    state.resizing = null;
    ptr = null;
    draw();
  });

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
