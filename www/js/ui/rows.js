// Lines that can be written: Enter splits one, Backspace at the start joins it onto the one above, a pasted list becomes one line for each of its
// own, and a line can be dragged by its handle, turned into a section title or removed. The line being edited shows its own small tools, so the
// others stay quiet. Port of ui/components/Rows.kt; what happens to the lines is in engine/editrows.js.
import { h } from './dom.js';
import { glyph, numberSeal, inkLink, painted, heading } from './parts.js';
import { sheet, undoable } from './widgets.js';
import { EditRow, join, move, split, toggleHeader } from '../engine/editrows.js';
import { tidyAmounts } from '../engine/quantity.js';
import { keepWords } from '../data/unsaved.js';

const EDGE = 96, same = (a, b) => a.length === b.length && a.every((x, i) => x.id === b[i].id && x.text === b[i].text && x.header === b[i].header);

/**
 * -> { el, rows, set(rows), add(header) }. `onRows` hears every change. `numbered` for steps; ingredient amounts typed as 1 1/2 become 1½ when the
 * line is left. `say(message, undo)` offers Undo after a line was removed or joined.
 */
export function editableRows({ rows, onRows, numbered = false, hint, tag, say = undoable }) {
  const noun = numbered ? 'step' : 'ingredient', list = h('div', { class: 'lines', 'data-testid': tag }), nodes = new Map();
  let now = rows.length ? rows : [EditRow()], active = null, held = null;

  const put = (next, { focus = null, caret = 0 } = {}) => { now = next.length ? next : [EditRow()]; onRows(now); draw(focus, caret); };
  const at = (id) => now.findIndex((r) => r.id === id), shift = (id, by) => { const i = at(id), to = i + by; if (to < 0 || to >= now.length) return false; put(move(now, i, to)); return true; };
  function remove(id) { const before = now, i = at(id), n = now.slice(0, i + 1).filter((r) => !r.header).length, was = now[i]; put(now.filter((r) => r.id !== id)); if (was.text.trim()) say(was.header ? 'Removed the section title' : `Removed ${noun} ${n}`, () => put(before)); }

  function make(id) {
    const row = () => now[at(id)], words = h('textarea', { rows: 1, autocapitalize: 'sentences', enterkeyhint: 'enter', spellcheck: 'true' });
    words.fit = () => { words.style.height = 'auto'; words.style.height = `${words.scrollHeight}px`; };
    words.addEventListener('input', () => {
      if (words.value.includes('\n')) { const r = split(now, id, words.value); put(r.rows, r); return; }   // Enter, or a pasted list
      now = now.map((r) => (r.id === id ? { ...r, text: words.value } : r)); onRows(now); words.fit();
    });
    words.addEventListener('keydown', (e) => {
      if (e.isComposing || e.key !== 'Backspace' || words.selectionStart || words.selectionEnd) return;
      const before = now, had = row().text.trim(), r = join(now, id); if (!r) return; e.preventDefault(); put(r.rows, r); if (had) say('Joined with the line above', () => put(before));
    });
    words.addEventListener('focus', () => { active = id; draw(); });
    words.addEventListener('blur', () => { const r = row(); if (active === id) active = null; if (r && !r.header && !numbered) { const t = tidyAmounts(r.text.trim()); if (t !== r.text) { now = now.map((x) => (x.id === id ? { ...x, text: t } : x)); onRows(now); } } draw(); });
    const grip = h('button', { type: 'button', class: 'line-grip', onkeydown: (e) => { const by = { ArrowUp: -1, ArrowDown: 1 }[e.key]; if (by) { e.preventDefault(); shift(id, by); grip.focus(); } } }, glyph('Grip', 22)), number = h('span', { class: 'line-number' });
    const less = h('button', { type: 'button', class: 'line-less', onclick: () => remove(id) }, glyph('Minus', 21));
    // a tap on these tools must not take the cursor out of the line
    const tool = (label, icon, act) => { const b = inkLink(label, act, { icon, cls: 'line-tool' }); b.addEventListener('pointerdown', (e) => e.preventDefault()); return b; };
    const title = tool('', null, () => put(toggleHeader(now, id))), up = tool('Up', 'Up', () => shift(id, -1)), down = tool('Down', 'Down', () => shift(id, 1));
    up.setAttribute('aria-label', 'Move this line up'); down.setAttribute('aria-label', 'Move this line down');
    const el = h('div', { class: 'line' }, h('div', { class: 'line-main' }, grip, number, words, less), h('div', { class: 'line-tools' }, title, up, down));
    grip.addEventListener('pointerdown', (e) => drag(e, id, el, grip)); return { el, words, grip, number, less, title, up, down };
  }

  /** Lines keep their own elements, so the cursor, the keyboard and a finger holding a line are never lost when others move. */
  function draw(focus = null, caret = 0) {
    let n = 0;
    now.forEach((r, i) => {
      let x = nodes.get(r.id); if (!x) nodes.set(r.id, (x = make(r.id))); const num = r.header ? 0 : ++n, name = r.header ? 'Section title' : `${numbered ? 'Step' : 'Ingredient'} ${num}`;
      while (list.children[i] !== x.el) { const other = list.children[i]; if (other && (held === r.id || x.el.contains(document.activeElement))) x.el.after(other); else list.insertBefore(x.el, other ?? null); }
      x.el.className = `line${r.header ? ' title' : ''}${active === r.id ? ' active' : ''}${held === r.id ? ' held' : ''}`; x.el.dataset.testid = `${tag}:row:${i}`; x.el.dataset.id = r.id;
      if (x.words.value !== r.text) { const c = x.words.selectionStart; x.words.value = r.text; if (x.words === document.activeElement) x.words.setSelectionRange(c, c); }
      x.words.setAttribute('aria-label', name); x.words.placeholder = r.header ? 'Section title, e.g. For the sauce' : hint; x.grip.setAttribute('aria-label', `Move ${name}. Drag it, or use the arrow keys.`); x.less.setAttribute('aria-label', `Delete ${name.toLowerCase()}`);
      const seal = numbered && num ? String(num) : ''; if (x.number.dataset.n !== seal) { x.number.dataset.n = seal; x.number.replaceChildren(...(seal ? [numberSeal(num)] : [])); }
      x.title.lastElementChild.textContent = r.header ? 'Make it a normal line' : 'Make it a section title'; x.up.hidden = i === 0; x.down.hidden = i === now.length - 1;
    });
    // the cursor goes to its new line before the old one is taken away: the keyboard stays, and a line that leaves with the cursor in it would call this again
    if (focus) { const x = nodes.get(focus); x?.words.focus({ preventScroll: true }); x?.words.setSelectionRange(caret, caret); x?.el.scrollIntoView({ block: 'nearest' }); }
    const keep = new Set(now.map((r) => r.id)); for (const [id, x] of [...nodes]) if (!keep.has(id)) { nodes.delete(id); x.el.remove(); }
    requestAnimationFrame(() => { for (const x of nodes.values()) x.words.fit(); });
  }

  /** The held line changes places with a neighbour once it covers more than half of it. Near the edge of the page it pulls the rest along. */
  function drag(e, id, el, grip) {
    if (e.button) return; e.preventDefault(); held = id; let y = e.clientY, delta = 0, frame = 0, last = y; const page = el.closest('.pp-body, .sheet-scroll'); try { grip.setPointerCapture(e.pointerId); } catch { /* a mouse in a test */ } draw();
    const settle = () => { const i = at(id), to = delta > 0 ? i + 1 : i - 1, other = nodes.get(now[to]?.id)?.el; if (other) { const step = Math.abs(other.offsetTop - el.offsetTop); if (Math.abs(delta) > step * 0.6) { const top = el.offsetTop; now = move(now, i, to); onRows(now); draw(); delta -= el.offsetTop - top; } } el.style.transform = `translateY(${delta}px)`; };
    const pull = () => { const r = el.getBoundingClientRect(), box = (page ?? document.documentElement).getBoundingClientRect(), by = r.top < box.top + EDGE && delta < 0 ? -Math.min(14, (box.top + EDGE - r.top) / 7) : r.bottom > box.bottom - EDGE && delta > 0 ? Math.min(14, (r.bottom - box.bottom + EDGE) / 7) : 0; if (by && page) { const was = page.scrollTop; page.scrollTop += by; delta += page.scrollTop - was; settle(); } frame = requestAnimationFrame(pull); };
    const go = (ev) => { delta += ev.clientY - last; last = ev.clientY; settle(); };
    const end = () => { cancelAnimationFrame(frame); for (const [n, f] of [['pointermove', go], ['pointerup', end], ['pointercancel', end]]) grip.removeEventListener(n, f); held = null; el.style.transform = ''; draw(); };
    for (const [n, f] of [['pointermove', go], ['pointerup', end], ['pointercancel', end]]) grip.addEventListener(n, f); frame = requestAnimationFrame(pull);
  }
  draw(); requestAnimationFrame(() => draw());
  return { el: list, get rows() { return now; }, set(next) { now = next.length ? next : [EditRow()]; draw(); }, add(header = false) { const r = EditRow('', header); put([...now, r], { focus: r.id }); } };
}

/** The ingredients or the steps of a saved recipe, changed on the spot. Words wait here if the sheet is swiped away before they are saved. */
export function rowsSheet({ key, title, rows, numbered = false, hint, note = null, onSave }) {
  const kept = keepWords(key, rows);
  return sheet({ label: title, tall: true, content: (close) => {
    const notice = h('div', { class: 'sheet-snack', 'aria-live': 'polite' }); let timer = null;
    const say = (message, undo) => { clearTimeout(timer); notice.replaceChildren(h('div', { class: 'snack' }, h('span', { class: 'snack-text' }, message), h('button', { type: 'button', class: 'snack-action', onclick: () => { notice.replaceChildren(); undo(); } }, 'Undo'))); timer = setTimeout(() => notice.replaceChildren(), 6500); };
    const again = h('div', { class: 'continued', hidden: !kept.continued }, h('span', null, 'Here is what you were writing.'), inkLink('Start over', () => { kept.startOver(); again.hidden = true; lines.set(kept.value); }));
    const lines = editableRows({ rows: kept.value, onRows: (r) => kept.set(r), numbered, hint, tag: 'editor-rows', say });
    return h('div', { class: 'sheet-col' }, heading(title), note ? h('p', { class: 'sheet-note' }, note) : null, again, h('div', { class: 'sheet-scroll' }, lines.el, h('div', { class: 'links' }, inkLink(numbered ? 'Add a step' : 'Add an ingredient', () => lines.add(), { icon: 'Plus', testid: 'editor-add' }), inkLink('Add a section title', () => lines.add(true), { icon: 'Plus' }))), notice,
      h('div', { class: 'pair', style: 'padding-top:10px' }, painted('Cancel', () => { kept.done(); close(false); }, { tone: 'paper' }), painted('Save', () => { const all = lines.rows.map((r) => ({ ...r, text: r.header || numbered ? r.text.trim() : tidyAmounts(r.text.trim()) })).filter((r) => r.text); kept.done(); close(false); if (!same(all, rows)) onSave(all); }, { testid: 'editor-save' })));
  } });
}
