// Port of ui/screens/KitchenLife.kt: what a family's own day adds to the painted kitchen. Their dish on the Rolodex, this month on the wall, what is
// left to buy on the grocery bag, a family photograph on the fridge, steam over the pot while something cooks, and a slip of paper on the counter.
// All of it lies on the artwork in the artwork's own pixels (841 wide) and is simply absent when there is nothing to show.
import { esc, h, mount } from '../ui/dom.js';
import { excerpt, facts, glyph } from '../ui/parts.js';
import { dayNo, dayOf, shortened } from '../engine/kitchen.js';

/** Lays a flat box of [w] by [h] onto four corners of the picture: top left, top right, bottom right, bottom left. */
export function onto(w, hh, [x0, y0], [x1, y1], [x2, y2], [x3, y3]) {
  const dx1 = x1 - x2, dx2 = x3 - x2, sx = x0 - x1 + x2 - x3, dy1 = y1 - y2, dy2 = y3 - y2, sy = y0 - y1 + y2 - y3, det = dx1 * dy2 - dx2 * dy1, g = (sx * dy2 - dx2 * sy) / det, k = (dx1 * sy - sx * dy1) / det;
  const m = [(x1 - x0 + g * x1) / w, (y1 - y0 + g * y1) / w, 0, g / w, (x3 - x0 + k * x3) / hh, (y3 - y0 + k * y3) / hh, 0, k / hh, 0, 0, 1, 0, x0, y0, 0, 1];
  return `matrix3d(${m.map((v) => Number(v.toFixed(9))).join(',')})`;
}
const flat = (cls, w, hh, corners, ...kids) => h('div', { class: `on-art ${cls}`, style: { width: `${w}px`, height: `${hh}px`, transform: onto(w, hh, ...corners) } }, kids);

/** The month on the wall, today in red, a small green dot on the days that are planned. */
function wallCalendar({ today, sundayFirst, planned }) {
  const first = `${today.slice(0, 7)}-01`, start = dayNo(first), long = new Date(Date.UTC(Number(today.slice(0, 4)), Number(today.slice(5, 7)), 0)).getUTCDate();
  const weekday = (no) => (((no + 4) % 7) + 7) % 7, lead = (weekday(start) - (sundayFirst ? 0 : 1) + 7) % 7, rows = Math.ceil((lead + long) / 7), col = 448 / 7, top = 54, row = (316 - top - 4) / rows, size = rows > 5 ? 27 : 30;
  const month = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric', timeZone: 'UTC' }).format(new Date(start * 86_400_000));
  let out = `<text x="224" y="27" class="month"${month.length > 15 ? ' textLength="400" lengthAdjust="spacingAndGlyphs"' : ''}>${esc(month)}</text>`;
  for (let r = 0; r <= rows; r++) out += `<path d="M8 ${top + r * row}H440"/>`; for (let c = 1; c < 7; c++) out += `<path d="M${c * col} ${top}V${top + rows * row}"/>`;
  for (let n = 1; n <= long; n++) {
    const no = start + n - 1, i = lead + n - 1, x = ((i % 7) + 0.5) * col, y = top + (Math.floor(i / 7) + 0.5) * row, now = dayOf(no) === today;
    if (now) out += `<circle cx="${x}" cy="${y}" r="${Math.min(row, col) * 0.47}" class="today"/>`; else if (planned.has(dayOf(no))) out += `<circle cx="${x + col * 0.33}" cy="${y - row * 0.26}" r="4.6" class="planned"/>`;
    out += `<text x="${x}" y="${y}" style="font-size:${size}px"${now ? ' class="now"' : weekday(no) === 0 ? ' class="sunday"' : ''}>${n}</text>`;
  }
  return flat('wall-calendar', 224, 158, [[344, 331], [567, 324], [568, 486], [344, 486]], h('div', { html: `<svg viewBox="0 0 448 316" width="224" height="158">${out}</svg>` }));
}

/** A label tied to the bag: how many things are still to be bought. */
const bagTag = (n) => [h('div', { class: 'on-art bag-string', html: '<svg viewBox="410 612 60 66" width="60" height="66"><path d="M430 622Q420 648 436 668M452 624Q450 650 436 668" class="under"/><path d="M430 622Q420 648 436 668M452 624Q450 650 436 668"/></svg>' }),
  h('div', { class: 'on-art bag-tag', 'data-testid': 'bag-tag' }, h('b', null, n > 99 ? '99+' : String(n)), h('span', null, 'to buy'))];

const pen = (() => { let c; return (words, px) => { c ??= document.createElement('canvas').getContext('2d'); c.font = `600 ${px}px Caveat, cursive`; return c.measureText(words).width; }; })();
/** As many whole words as fit under the print, a little smaller if that lets all of them in. */
function captionFor(text) {
  const all = text.trim(); if (!all) return null; const wide = pen(all, 24);
  if (wide <= 148) return [all, Math.min(30, Math.max(24, (30 * 146) / Math.max(1, pen(all, 30))))];
  const short = shortened(all.split(/\s+/)).find((t) => pen(t, 28) <= 148); return short ? [short, 28] : null;
}
/** A print under a magnet on the fridge's lower door. */
function fridgePrint(picture, caption) {
  const c = captionFor(caption); return h('div', { class: 'on-art fridge-print' }, h('div', { class: 'print-photo' }, picture), c ? h('span', { style: `font-size:${c[1]}px` }, c[0]) : null, h('i'));
}
/** The front card of the Rolodex carries a photograph of one of the family's own dishes. */
const frontCard = (picture) => flat('front-card', 310, 165, [[212, 1371], [521, 1435], [478, 1608], [169, 1524]], h('div', { class: 'card-photo' }, picture), h('i'));
const steam = () => h('div', { class: 'on-art steam', 'data-testid': 'steam' }, Array.from({ length: 7 }, (_, i) => h('i', { style: `left:${66 + ((i % 3) - 1) * 17}px;animation-delay:${(-i * 5.2) / 7}s` })));

/**
 * The layer on the artwork. show({ today, sundayFirst, planned, dish, toBuy, print: { file, caption }, cooking }) draws what changed; a photograph
 * takes its place only once it can be seen, so the painted card is never replaced by an empty one.
 */
export function kitchenDress(photos, stage) {
  const slots = Object.fromEntries(['calendar', 'bag', 'print', 'card', 'steam'].map((k) => [k, h('div', { class: 'kitchen-part' })])), el = h('div', { class: 'kitchen-dress' }, Object.values(slots)), drawn = {}; let alive = true;
  const fit = () => { const w = parseFloat(getComputedStyle(stage).width); if (w > 0) el.style.transform = `scale(${w / 841})`; };
  const watch = typeof ResizeObserver === 'function' ? new ResizeObserver(fit) : null; watch?.observe(stage); requestAnimationFrame(fit);
  const part = (name, key, make) => { if (drawn[name] === key) return; drawn[name] = key; mount(slots[name], make()); };
  async function photo(name, file, key, make) {
    if (drawn[name] === key) return; drawn[name] = key; if (!file) return mount(slots[name]);
    const url = await photos.url(file).catch(() => null), img = h('img', { alt: '', draggable: 'false' }); if (url) { img.src = url; await img.decode?.().catch(() => {}); }
    if (alive && drawn[name] === key) mount(slots[name], url && (img.naturalWidth || !img.decode) ? make(img) : null);
  }
  return {
    el,
    show(k) {
      part('calendar', JSON.stringify([k.today, k.sundayFirst, [...k.planned].sort()]), () => wallCalendar(k));
      part('bag', String(k.toBuy), () => (k.toBuy > 0 ? bagTag(k.toBuy) : []));
      part('steam', String(k.cooking), () => (k.cooking ? steam() : []));
      const caption = k.print?.caption ?? '';
      photo('card', k.dish, k.dish ?? '', frontCard); photo('print', k.print?.file, k.print ? `${k.print.file}|${caption}` : '', (img) => fridgePrint(img, caption));
      // the caption is measured in its own handwriting, which may still be on its way
      if (caption && document.fonts && !document.fonts.check('600 28px Caveat')) document.fonts.load('600 28px Caveat').then(() => { if (alive) { drawn.print = null; photo('print', k.print.file, `${k.print.file}|${caption}`, (img) => fridgePrint(img, caption)); } }, () => {});
    },
    destroy() { alive = false; watch?.disconnect(); },
  };
}

const ICONS = { COOKING: 'PotFull', COPIED: 'Globe', WRITING: 'Pencil', CHECKING: 'Note', BACKUP: 'Shield', MEAL: 'ForkKnife', MEMORY: 'Quill', HOLIDAY: 'Calendar' };
const side = (details) => (details.length > 1 ? facts(details) : h('span', null, details[0]));
const spoken = (note, details) => `${note.lead}: ${note.title}. ${details.join(', ')}`.trim();
/** The slip on the counter: one thing worth knowing. Touching it goes there. Of several details, one that has no room is left out as a whole. */
export function counterSlip(note, details, onOpen, onHide) {
  return [h('button', { type: 'button', class: 'waiting-main', 'data-testid': 'counter-note', 'aria-label': spoken(note, details), onclick: onOpen }, glyph(ICONS[note.kind], 25),
    h('span', { class: 'words' }, h('span', { class: 'lead' }, h('small', { class: 'hand' }, note.lead), details.length ? h('small', { class: 'soft' + (details.length > 1 ? ' one-row' : '') }, side(details)) : null), excerpt(note.title, '', { tag: 'strong' })), onHide ? null : glyph('Chevron', 20, 'dim')),
    onHide ? h('button', { type: 'button', class: 'waiting-away', 'aria-label': 'Put this note away', 'data-testid': 'counter-note-hide', onclick: onHide }, glyph('Close', 18)) : null];
}
/** The same slip with the time that is left now. */
export function tellTime(slip, note, details) { const at = slip.querySelector('.soft'); if (at) mount(at, side(details)); slip.querySelector('.waiting-main')?.setAttribute('aria-label', spoken(note, details)); }
