// A plain, continuously scrolling page for the functional screens (Recipe Rescue, Unfinished Recipes, Original, and the scrolling
// Detail/Cook/Grocery/Review pages). Everything is real text and real buttons; no artwork is needed to use it. Each page exposes
// named art slots (data-art-slot) where the owner's artwork can later be placed without touching the logic.
import { h } from './dom.js';
import { backChip } from './widgets.js';

export function ScrollPage({ title, onBack, actions = [], slot = null, testid = null }) {
  const body = h('div', { class: 'sp-body', 'data-testid': testid ? `${testid}-body` : null });
  const head = h('div', { class: 'sp-head' }, backChip(onBack), h('h1', { class: 'sp-title', role: 'heading', 'aria-level': '1' }, title), h('div', { class: 'sp-actions' }, ...actions));
  const el = h('div', { class: 'sp', 'data-art-slot': slot, 'data-testid': testid, role: 'main', 'aria-label': title }, head, body);
  // A button bar pinned to the bottom (a sticky .sp-bar as the last item) must reach the very bottom edge. The scroll area's own bottom padding would leave a
  // strip below it where the cards scroll past, so while such a bar is there the padding is dropped and the bar carries its own (see .has-bar in app.css).
  const pin = () => { const b = body.lastElementChild; body.classList.toggle('has-bar', !!(b && b.classList.contains('sp-bar') && getComputedStyle(b).position === 'sticky')); };
  if (typeof MutationObserver !== 'undefined') new MutationObserver(pin).observe(body, { childList: true });
  return { el, body, head, setTitle: (t) => { head.querySelector('.sp-title').textContent = t; el.setAttribute('aria-label', t); }, destroy: null };
}

/** A small titled block inside a scrolling page. */
export const Section = (title, ...kids) => h('section', { class: 'sp-sec' }, title ? h('h2', { class: 'sp-h2' }, title) : null, ...kids);
