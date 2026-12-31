// Port of ui/components/*: snackbar (top, with Undo), bottom sheets, dialogs, buttons, chips, FitText,
// and the photo image with a safe placeholder. Lines that can be written are in rows.js.
import { h, mount } from './dom.js';

// ---------- snackbar: shown at the top, over the pages' decorative title space ----------
let snackHost = null;
export function initSnack(root) { snackHost = h('div', { class: 'snack-host', 'aria-live': 'polite' }); root.append(snackHost); }
let snackTimer = null;
/** The slip follows the finger, and a flick in any direction takes it away. */
function flicked(el, away) {
  let from = null; const rest = () => { from = null; el.style.transform = ''; el.style.opacity = ''; };
  el.addEventListener('pointerdown', (e) => { if (e.target.closest('button')) return; from = [e.clientX, e.clientY]; try { el.setPointerCapture(e.pointerId); } catch { /* the finger is already gone */ } });
  el.addEventListener('pointermove', (e) => { if (!from) return; const x = e.clientX - from[0], y = e.clientY - from[1]; el.style.transform = `translate(${x}px, ${y}px)`; el.style.opacity = String(1 - Math.min(0.8, Math.max(Math.abs(x), Math.abs(y)) / 260)); });
  el.addEventListener('pointerup', (e) => { if (!from) return; const far = Math.abs(e.clientX - from[0]) > 56 || Math.abs(e.clientY - from[1]) > 28; rest(); if (far) away(); });
  el.addEventListener('pointercancel', rest);
  return el;
}
/** `low`: at the lower edge, for a page that is read and worked on from its first line. */
export function say(message, { action = null, onAction = null, ms = 3800, low = false, below = false } = {}) {
  if (!snackHost) return;
  clearTimeout(snackTimer); snackHost.classList.toggle('low', low);
  const away = () => { clearTimeout(snackTimer); mount(snackHost); };
  mount(snackHost, flicked(h('div', { class: below ? 'snack below' : 'snack', role: 'status', 'data-testid': 'snack' },
    h('span', { class: 'snack-text' }, message),
    action ? h('button', { class: 'snack-action', type: 'button', onclick: () => { away(); onAction && onAction(); } }, action) : null), away));
  snackTimer = setTimeout(away, ms);
}
export const undoable = (message, onUndo) => say(message, { action: 'Undo', onAction: onUndo, ms: 6500 });

// ---------- overlays ----------
let overlayHost = null;
export function initOverlays(root) { overlayHost = h('div', { class: 'overlay-host' }); root.append(overlayHost); }

/** Modal bottom sheet. content: Node or (close)=>Node. Returns { close, el }. */
export function sheet({ content, onDismiss, tall = false, label = '' }) {
  const prev = document.activeElement;
  const back = h('div', { class: 'sheet-backdrop' });
  const grab = h('div', { class: 'sheet-grab', 'aria-hidden': 'true' });
  const body = h('div', { class: 'sheet-body' });
  const panel = h('div', { class: 'sheet' + (tall ? ' tall' : ''), role: 'dialog', 'aria-modal': 'true', 'aria-label': label, tabindex: '-1' }, grab, body);
  const wrap = h('div', { class: 'sheet-wrap' }, back, panel);
  let closed = false;
  const close = (dismissed = true) => {
    if (closed) return; closed = true; document.removeEventListener('keydown', key);
    panel.classList.add('out'); back.classList.add('out');
    setTimeout(() => { wrap.remove(); try { prev?.focus?.(); } catch { /* ignore */ } }, 180);
    if (dismissed && onDismiss) onDismiss();
  };
  back.addEventListener('click', () => close());
  // drag the grabber down to dismiss
  let sy = null;
  grab.addEventListener('touchstart', (e) => { sy = e.touches[0].clientY; }, { passive: true });
  grab.addEventListener('touchmove', (e) => { if (sy != null) { const d = Math.max(0, e.touches[0].clientY - sy); panel.style.transform = `translateY(${d}px)`; } }, { passive: true });
  grab.addEventListener('touchend', (e) => { if (sy != null) { const d = (e.changedTouches[0].clientY - sy); sy = null; if (d > 90) close(); else panel.style.transform = ''; } });
  // the uppermost sheet goes, wherever the cursor is: what is in a sheet can be drawn anew while it is open
  const key = (e) => { if (e.key === 'Escape' && !e.defaultPrevented && wrap === overlayHost.lastElementChild) { e.preventDefault(); close(); } }; document.addEventListener('keydown', key);
  const node = typeof content === 'function' ? content(close) : content;
  body.append(node);
  overlayHost.append(wrap);
  requestAnimationFrame(() => { panel.classList.add('in'); back.classList.add('in'); });
  // VoiceOver reads the sheet's name and goes on from there; the keyboard stays away until a field is touched
  if (!panel.contains(document.activeElement)) panel.focus({ preventScroll: true });
  return { close, el: panel, body };
}

export function dialog({ title, text, confirm = 'OK', cancel = 'Cancel', destructive = false, onConfirm, onCancel, content = null, noCancel = false, dismissable = true, other = null }) {
  const back = h('div', { class: 'dialog-backdrop' });
  let wrap;
  const close = () => wrap.remove();
  const box = h('div', { class: 'dialog', role: 'alertdialog', 'aria-modal': 'true', 'aria-label': title },
    h('h2', { class: 'dialog-title' }, title),
    content || h('div', { class: 'dialog-text' }, ...String(text || '').split('\n').map((l) => h('p', null, l))),
    h('div', { class: 'dialog-actions' + (other ? ' three' : '') },
      other ? h('button', { class: 'text-btn' + (other.destructive ? ' danger' : ''), type: 'button', 'data-testid': other.testid ?? null, onclick: () => { close(); other.onClick(); } }, other.label) : null,
      noCancel ? null : h('button', { class: 'text-btn', type: 'button', onclick: () => { close(); onCancel && onCancel(); } }, cancel),
      confirm ? h('button', { class: 'text-btn' + (destructive ? ' danger' : ''), type: 'button', 'data-testid': 'dialog-confirm', onclick: () => { close(); onConfirm && onConfirm(); } }, confirm) : null));
  wrap = h('div', { class: 'dialog-wrap' }, back, box);
  if (dismissable) back.addEventListener('click', () => { close(); onCancel && onCancel(); });
  overlayHost.append(wrap);
  return { close };
}
export const confirmDialog = (title, text, confirm, onConfirm, destructive = false) => dialog({ title, text, confirm, destructive, onConfirm });

// ---------- star rating ----------
/**
 * Five stars. `value` is 1-5 or null. Tapping star N calls onChange(N), or onChange(null) when N is already the rating. A group of buttons so
 * VoiceOver reads "3 stars, selected"; filled vs outlined shows the rating by shape, not colour alone. Each star is at least 44 px (see .stars in app.css).
 */
export function starRating({ value = null, onChange = () => {}, testid = 'rating' } = {}) {
  const wrap = h('div', { class: 'stars', role: 'group', 'aria-label': value ? `Rating: ${value} of 5 stars` : 'Rating: not rated', 'data-testid': testid, 'data-value': value ? String(value) : '' });
  for (let n = 1; n <= 5; n++) {
    const on = value != null && n <= value;
    wrap.append(h('button', { type: 'button', class: `star${on ? ' on' : ''}`, 'aria-label': `${n} ${n === 1 ? 'star' : 'stars'}`, 'aria-pressed': String(value === n), 'data-testid': `${testid}:${n}`, onclick: () => onChange(n === value ? null : n) }, on ? '★' : '☆'));
  }
  return wrap;
}
/** A small read-only row of stars for a recipe card; null when the recipe is not rated. */
export function starsMini(value) {
  if (!value) return null;
  return h('div', { class: 'stars-mini', role: 'img', 'aria-label': `Rated ${value} of 5 stars`, 'data-testid': 'rating-mini' }, '★'.repeat(value) + '☆'.repeat(5 - value));
}

// ---------- controls ----------
export const bigButton = (label, onClick, { primary = true, disabled = false, cls = '', testid = null } = {}) =>
  h('button', { class: `big-btn ${primary ? 'primary' : 'outline'} ${cls}`, type: 'button', disabled, onclick: onClick, 'data-testid': testid }, label);
export const textButton = (label, onClick, cls = '') => h('button', { class: `text-btn ${cls}`, type: 'button', onclick: onClick }, label);

export function chip(label, selected, onClick, extra = {}) {
  return h('button', { class: 'chip' + (selected ? ' selected' : ''), type: 'button', 'aria-pressed': String(!!selected), onclick: onClick, ...extra }, selected ? `✓ ${label}` : label);
}
export const backChip = (onClick) => h('button', { class: 'back-chip', type: 'button', 'aria-label': 'Back', 'data-testid': 'back-chip', onclick: onClick }, '←');
export const iconBtn = (label, glyph, onClick, cls = '') => h('button', { class: `icon-btn ${cls}`, type: 'button', 'aria-label': label, onclick: onClick }, glyph);

/** Text that shrinks (down to minScale) to stay inside a fixed artwork region instead of clipping. */
export function fitText(text, { minScale = 0.55, cls = '', style = '', lines = 1 } = {}) {
  const el = h('div', { class: 'fit ' + cls, style }, text);
  if (lines > 1) Object.assign(el.style, { whiteSpace: 'normal', display: '-webkit-box', webkitLineClamp: String(lines), webkitBoxOrient: 'vertical', overflow: 'hidden' });
  const fit = () => {
    if (!el.isConnected) return;
    let scale = 1, n = 0;
    const base = parseFloat(getComputedStyle(el).fontSize);
    const over = () => (lines > 1 ? el.scrollHeight > el.clientHeight + 1 : el.scrollWidth > el.clientWidth + 1);
    while (over() && scale > minScale && n++ < 20) { scale = Math.max(minScale, scale * 0.9); el.style.fontSize = `${base * scale}px`; }
  };
  requestAnimationFrame(() => requestAnimationFrame(fit));
  return el;
}

/** Recipe photo with a safe placeholder: missing or unreadable files never break layout. */
export function photoImg(photos, name, { fallback = '', cls = '', alt = '' } = {}) {
  const box = h('div', { class: 'photo ' + cls, role: alt ? 'img' : null, 'aria-label': alt || null },
    h('span', { class: 'photo-fallback' }, (fallback.trim()[0] || '✦').toUpperCase()));
  const show = (u, now) => { if (u) { box.textContent = ''; box.append(h('img', { src: u, alt: '', draggable: 'false', decoding: now ? 'sync' : null })); } };
  // a picture that was shown before is there at once, so a list that is drawn anew does not flicker
  const known = name && photos.urls?.get(name); if (known) show(known, true); else if (name) photos.url(name).then(show).catch(() => {});
  return box;
}

export function menu(anchor, items) {
  const back = h('div', { class: 'menu-backdrop' });
  const box = h('div', { class: 'menu', role: 'menu' }, items.map((it) => h('button', { class: 'menu-item', type: 'button', role: 'menuitem', onclick: () => { wrap.remove(); it.onClick(); } }, it.label)));
  const wrap = h('div', { class: 'menu-wrap' }, back, box);
  back.addEventListener('click', () => wrap.remove());
  overlayHost.append(wrap);
  const r = anchor.getBoundingClientRect();
  box.style.top = `${Math.min(r.bottom + 4, window.innerHeight - box.offsetHeight - 12)}px`;
  box.style.right = `${Math.max(8, window.innerWidth - r.right)}px`;
  return { close: () => wrap.remove() };
}
