// The parts the paper pages are built from: the web counterpart of ui/art/ScrollPage.kt. Colours, edges and fonts are in css/paper.css.
import { h, mount } from './dom.js';
import { GLYPHS } from './glyphs.js';

/** One of the app's own pen-drawn icons. It takes the colour of the words around it and is never read out loud. */
export function glyph(name, size = 22, extra = '') {
  const [line, fill, width] = GLYPHS[name] ?? GLYPHS.More, el = document.createElement('span');
  el.className = `glyph ${extra}`.trim(); el.setAttribute('aria-hidden', 'true'); el.style.cssText = `width:${size}px;height:${size}px`;
  el.innerHTML = `<svg viewBox="0 0 24 24" width="100%" height="100%" fill="none">${fill ? `<path d="${fill}" fill="currentColor"/>` : ''}${line ? `<path d="${line}" stroke="currentColor" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round"/>` : ''}</svg>`;
  return el;
}

/** A round control on a small paper seal: back, more, favourite. */
export const seal = (icon, label, onclick, { testid = null, art = null, cls = '', pressed = null, size = 25 } = {}) =>
  h('button', { type: 'button', class: `seal ${cls}`, 'aria-label': label, 'aria-pressed': pressed == null ? null : String(pressed), 'data-testid': testid, 'data-art': art, onclick }, glyph(icon, size));

/** A control painted on the page: `main` (tomato) for the one main action, `green` or `paper` for the others. */
export function painted(label, onclick, { tone = 'main', icon = null, testid = null, art = null, disabled = false, cls = '', hint = null } = {}) {
  return h('button', { type: 'button', class: `paint ${tone} ${cls}`, disabled, 'data-testid': testid, 'data-art': art, 'aria-label': hint, onclick }, icon ? glyph(icon) : null, h('span', null, label));
}

/** A quiet text action with a full-size touch area. */
export const inkLink = (label, onclick, { icon = null, testid = null, cls = '' } = {}) => h('button', { type: 'button', class: `ink-link ${cls}`, 'data-testid': testid, onclick }, icon ? glyph(icon, 20) : null, h('span', null, label));

/** A heading in the display face; a leaf and a brass rule fill what is left of the line. */
export const heading = (text, { action = null, sprig = true, level = 2, testid = null } = {}) =>
  h('div', { class: 'heading' }, h(`h${level}`, { 'data-testid': testid }, text), h('span', { class: 'heading-rule' + (sprig ? ' sprig' : ''), 'aria-hidden': 'true' }), action);

export const rule = () => h('div', { class: 'brass-rule', 'aria-hidden': 'true' });
export const handwritten = (text, { testid = null, tag = 'div', cls = '' } = {}) => h(tag, { class: `hand ${cls}`, 'data-testid': testid }, text);
export const sheetOf = (kids, { cls = '', testid = null, tag = 'section', label = null } = {}) => h(tag, { class: `torn ${cls}`, 'data-testid': testid, 'aria-label': label }, kids);
export const numberSeal = (n, { done = false } = {}) => h('span', { class: 'num-seal' + (done ? ' done' : ''), 'aria-hidden': 'true' }, done ? glyph('Check', 20) : String(n));
/** "Prep 20 min · Cook 3 hr 20 min": a line may only end between two facts, never inside one. */
export const facts = (list) => h('span', { class: 'fact-line' }, h('span', null, list.filter(Boolean).map((f, i) => [i ? ' ' : null, h('span', null, String(f))])));
export const paperBox = (checked) => h('span', { class: 'paper-box' + (checked ? ' on' : ''), 'aria-hidden': 'true' }, glyph('Check', 21));
/**
 * The beginning of something longer: it ends after a whole word, never in the middle of one. How many lines there is room for is up to the style sheet;
 * with `upTo`, a text of no more lines than that is shown whole. `onCut(true|false)` hears whether something was left out.
 */
export function excerpt(text, cls = '', { upTo = 0, onCut = null, testid = null, tag = 'p' } = {}) {
  // it may end before a space, and inside "Strawberry-Rhubarb" at the hyphen
  const whole = text.trim(), ends = [...whole.matchAll(/\s+|-(?=\p{L})/gu)].map((m) => m.index).filter((i) => i > 0), el = h(tag, { class: `clamp ${cls}`, 'data-testid': testid }, whole); let wide = 0, line = 0;
  const fits = (n) => { el.textContent = n < ends.length ? `${whole.slice(0, ends[n]).replace(/[\s.,;:·–—-]+$/, '')}…` : whole; return el.scrollHeight < el.clientHeight + line / 2; };   // letters may stand out of a tight line, a line more never goes unnoticed
  const fit = () => { line = parseFloat(getComputedStyle(el).lineHeight) || 20; if (upTo) el.style.webkitLineClamp = String(upTo); const all = fits(ends.length); onCut?.(!all); if (all || !ends.length) return; el.style.webkitLineClamp = ''; let a = 0, b = ends.length - 1; while (a < b) { const m = (a + b + 1) >> 1; if (fits(m)) a = m; else b = m - 1; } fits(a); };
  new ResizeObserver(() => { if (el.clientWidth && el.clientWidth !== wide) { wide = el.clientWidth; fit(); } }).observe(el); el.again = () => { if (el.clientWidth) fit(); };
  return el;
}
/** One of the cut-out paintings, laid on the page as decoration. */
export const artPiece = (name, cls = '', style = null) => h('img', { class: `piece ${cls}`, src: `art/pieces/${name}.webp`, alt: '', draggable: 'false', style });

/** A row that leads somewhere or does something: icon, words, a line below them. */
export const actionRow = (icon, title, detail, onclick, { testid = null, tone = '', trailing = 'Chevron' } = {}) =>
  h('button', { type: 'button', class: `action-row ${tone}`, 'data-testid': testid, onclick }, h('span', { class: 'action-icon' }, glyph(icon, 24)), h('span', { class: 'action-words' }, h('strong', null, title), detail ? h('small', null, detail) : null), trailing ? glyph(trailing, 20, 'dim') : null);

/**
 * A page on the family's paper. `body` scrolls; `setBar(...)` pins controls to the bottom; `corner` lays a painted sprig in the upper right.
 * With `photo` the page opens under a photograph that reaches the top of the screen, and the title bar floats over it.
 */
export function PaperPage({ title, onBack, actions = [], corner = null, cornerWidth = 150, testid = null, slot = null, floating = false }) {
  // the bar over a photograph has room for one line: as many whole words as fit, and VoiceOver reads all of them
  const written = (t) => { if (!floating) return h('h1', { class: 'pp-title', role: 'heading', 'aria-level': '1' }, t); const e = excerpt(t, 'pp-title', { tag: 'h1' }); e.setAttribute('aria-label', t); return e; };
  let words = written(title);
  // a title never runs into the painted sprig: it takes a second line instead
  const head = h('div', { class: 'pp-head', style: corner && !floating && !actions.length ? `padding-right:${Math.round(cornerWidth * 0.8)}px` : null }, seal('Back', 'Back', onBack, { testid: 'back-chip' }), words, h('div', { class: 'pp-actions' }, actions));
  const body = h('div', { class: 'pp-body', 'data-testid': testid ? `${testid}-body` : null }), bar = h('div', { class: 'pp-bar', hidden: true }), inner = h('div', { class: 'pp-column' });
  body.append(inner);
  const sprig = corner && !floating ? artPiece(corner, 'pp-corner', `width:${cornerWidth}px`) : null, el = h('div', { class: 'pp' + (floating ? ' floating' : ''), role: 'main', 'aria-label': title, 'data-testid': testid, 'data-art-slot': slot }, sprig, head, body, bar);
  // what hangs below the title of the sprig makes room, as soon as the page moves, for the words passing there
  if (sprig) { let gone = 0; body.addEventListener('scroll', () => { const g = Math.min(1, Math.max(0, body.scrollTop / 48)); if (g === gone) return; gone = g; sprig.style.setProperty('--gone', g); sprig.style.setProperty('--end', `${head.offsetTop + head.offsetHeight}px`); }, { passive: true }); }
  return {
    el, body, inner, head, bar, destroy: null,
    setTitle(t) { if (floating) { const e = written(t); words.replaceWith(e); words = e; } else words.textContent = t; el.setAttribute('aria-label', t); },
    setActions(...a) { mount(head.lastElementChild, a); },
    setBar(...kids) { const k = kids.flat().filter(Boolean); mount(bar, h('div', { class: 'pp-column' }, k)); bar.hidden = !k.length; el.classList.toggle('barred', !!k.length); },
    show(...kids) { const at = body.scrollTop; mount(inner, kids); body.scrollTop = at; },
  };
}

/** A line to write on, with its question above it. */
export function field(label, value, onInput, { testid, hint = '', lines = 1, words = false, type = 'text', numbers = false, keys = null } = {}) {
  const big = lines > 1, input = h(big ? 'textarea' : 'input', { class: 'field' + (big ? ' big' : ''), type: big ? null : type, rows: big ? String(lines) : null, placeholder: hint, 'data-testid': testid, inputmode: numbers ? 'numeric' : type === 'url' ? 'url' : null,
    autocapitalize: type === 'url' ? 'none' : words ? 'words' : 'sentences', autocorrect: type === 'url' ? 'off' : null, enterkeyhint: keys, oninput: (e) => { if (numbers) e.target.value = e.target.value.replace(/\D/g, '').slice(0, 4); onInput(e.target.value); } });
  input.value = value ?? ''; return h('label', { class: 'lbl' }, label, input);
}

/** Switches a control off while its work runs, and shows that something is happening. */
export async function whileBusy(button, work) { button.disabled = true; button.setAttribute('aria-busy', 'true'); try { return await work(); } finally { button.disabled = false; button.removeAttribute('aria-busy'); } }
/** "1 recipe", "12 recipes". */
export const count = (n, one, many = `${one}s`) => `${n.toLocaleString('en-US')} ${n === 1 ? one : many}`;
/** "Tuesday, December 2" or, in another year, "December 2, 2025". */
export function dayWords(ms, now = Date.now()) {
  const d = new Date(ms), n = new Date(now), start = (x) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime(), days = Math.round((start(n) - start(d)) / 86400000);
  if (days === 0) return 'today'; if (days === 1) return 'yesterday'; if (days > 1 && days < 7) return d.toLocaleDateString('en-US', { weekday: 'long' });
  return d.toLocaleDateString('en-US', d.getFullYear() === n.getFullYear() ? { month: 'long', day: 'numeric' } : { year: 'numeric', month: 'long', day: 'numeric' });
}
/** The first letter large, for a line that begins with it. */
export const upper = (t) => t.charAt(0).toUpperCase() + t.slice(1);
export const clockWords = (ms) => new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' }).replace(/\s/g, '\u00a0');   // "8:00" and "AM" stay on one line
