// A picture that can be looked at closely: two fingers make it larger, one moves it, two taps go in and back out again.
import { h } from './dom.js';

export function zoomPicture({ alt = '', cls = '', testid = null } = {}) {
  const img = h('img', { alt, draggable: 'false', onload: () => { if (img.naturalWidth) el.style.setProperty('--shape', `${img.naturalWidth} / ${img.naturalHeight}`); } }), el = h('div', { class: `lens ${cls}`, 'data-testid': testid }, img), fingers = new Map(); let scale = 1, x = 0, y = 0, tap = 0;
  const middle = () => { const p = [...fingers.values()], n = p.length || 1; return { x: p.reduce((a, q) => a + q.x, 0) / n, y: p.reduce((a, q) => a + q.y, 0) / n, apart: p.length > 1 ? Math.hypot(p[0].x - p[1].x, p[0].y - p[1].y) : 0 }; };
  const place = () => { const w = el.clientWidth, t = el.clientHeight, mx = (w * (scale - 1)) / 2, my = (t * (scale - 1)) / 2; x = Math.min(mx, Math.max(-mx, x)); y = Math.min(my, Math.max(-my, y)); img.style.transform = scale > 1 ? `translate(${x}px, ${y}px) scale(${scale})` : ''; };
  /** The spot under the fingers stays under them. */
  const zoom = (to, at) => { const next = Math.min(6, Math.max(1, to)), r = el.getBoundingClientRect(), cx = at.x - r.left - r.width / 2, cy = at.y - r.top - r.height / 2; x = cx - ((cx - x) * next) / scale; y = cy - ((cy - y) * next) / scale; scale = next; place(); };
  el.addEventListener('pointerdown', (e) => { fingers.set(e.pointerId, { x: e.clientX, y: e.clientY }); try { el.setPointerCapture(e.pointerId); } catch { /* a test's pointer */ } });
  el.addEventListener('pointermove', (e) => { if (!fingers.has(e.pointerId)) return; const was = middle(); fingers.set(e.pointerId, { x: e.clientX, y: e.clientY }); const now = middle(); x += now.x - was.x; y += now.y - was.y; if (was.apart && now.apart) zoom((scale * now.apart) / was.apart, now); else place(); });
  const up = (e) => { const alone = fingers.size === 1; fingers.delete(e.pointerId); if (e.type !== 'pointerup' || !alone) return; if (e.timeStamp - tap < 300) { zoom(scale > 1.05 ? 1 : 2.6, { x: e.clientX, y: e.clientY }); tap = 0; } else tap = e.timeStamp; };
  el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up);
  return { el, show(src) { scale = 1; x = y = 0; place(); if (src) img.src = src; else img.removeAttribute('src'); } };
}
