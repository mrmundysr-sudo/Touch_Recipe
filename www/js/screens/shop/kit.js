// Small building blocks shared by the shopping screens: an action list, a form and a note, all as bottom sheets.
import { h, mount } from '../../ui/dom.js';
import { sheet, bigButton, dialog, say } from '../../ui/widgets.js';
import { outOfSpace } from '../../data/files.js';

/** items: [{label, sub?, run, danger?, testid?}] */
export function actions(title, items, { note = null, extra = null } = {}) {
  return sheet({ label: title, content: (close) => h('div', { class: 'sheet-col' },
    h('h2', { class: 'sheet-title' }, title),
    note ? h('p', { class: 'sheet-note' }, note) : null,
    extra ? extra(close) : null,
    h('div', { class: 'sheet-scroll' }, items.map((it) => h('button', { class: 'listrow act' + (it.danger ? ' danger' : ''), type: 'button', 'data-testid': it.testid ?? null,
      onclick: () => { close(false); safely(it.run); } }, h('span', null, it.label), it.sub ? h('small', null, it.sub) : null)))) });
}
export function choose(title, labels, pick, note = null) {
  if (!labels.length) { say('Nothing saved yet.'); return null; }
  return actions(title, labels.map((label, i) => ({ label, run: () => pick(i) })), { note });
}
export async function safely(fn) {
  try { await fn(); } catch (e) { console.error(e); say(outOfSpace(e) ? 'There isn’t enough free space on this iPhone for that.' : e?.message || 'Couldn’t save this change.'); }
}
/**
 * fields: [{ name, label, value?, type?, inputmode?, options?: [[value,label]], multiline?, placeholder? }].
 * save(values) returns normally to close the sheet, or throws with the message to show.
 */
export function form(title, fields, action, save, { note = null, extra = null } = {}) {
  const inputs = {};
  const error = h('p', { class: 'form-error', role: 'alert' });
  return sheet({ label: title, content: (close) => {
    const submit = async (e) => {
      e?.preventDefault();
      const values = Object.fromEntries(Object.entries(inputs).map(([k, el]) => [k, el.type === 'checkbox' ? el.checked : el.value.trim()]));
      try { if ((await save(values)) !== false) close(false); } catch (err) { error.textContent = err?.message || 'Couldn’t save this change.'; error.scrollIntoView({ block: 'nearest' }); }
    };
    return h('form', { class: 'sheet-col', novalidate: true, onsubmit: submit },
      h('h2', { class: 'sheet-title' }, title),
      note ? h('p', { class: 'sheet-note' }, note) : null,
      h('div', { class: 'sheet-scroll' },
        extra ? extra(inputs) : null,
        fields.map((f) => {
          let el;
          if (f.type === 'check') {
            el = inputs[f.name] = h('input', { type: 'checkbox', name: f.name, checked: !!f.value, 'data-testid': `field:${f.name}` });
            return h('label', { class: 'check-line' }, el, h('span', null, f.label));
          }
          if (f.options) el = h('select', { class: 'field', name: f.name }, f.options.map(([v, l]) => h('option', { value: v, selected: v === (f.value ?? '') }, l)));
          else if (f.multiline) el = h('textarea', { class: 'field', name: f.name, placeholder: f.placeholder ?? '', autocapitalize: 'sentences' }, f.value ?? '');
          else el = h('input', { class: 'field', name: f.name, type: f.type ?? 'text', inputmode: f.inputmode ?? null, value: f.value ?? '', placeholder: f.placeholder ?? '', autocomplete: 'off' });
          el.setAttribute('data-testid', `field:${f.name}`);
          inputs[f.name] = el;
          return h('label', { class: 'lbl' }, f.label, el);
        }), error),
      h('div', { class: 'sheet-row' }, bigButton('Cancel', () => close(), { primary: false }), bigButton(action, submit, { testid: 'form-save' })));
  } });
}
export const info = (title, text) => dialog({ title, text, confirm: 'Done', noCancel: true });
export const dateText = (t) => new Date(t).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
/** "4.99" -> 499 cents; throws when it is not a sensible price. */
export function cents(text, what = 'price') {
  const t = String(text).replace(/[$,\s]/g, '');
  if (!/^(\d{1,6})?(\.\d{0,2})?$/.test(t) || !/\d/.test(t) || Number(t) > 100000) throw new Error(`Check the ${what}.`);
  return Math.round(Number(t) * 100);
}
export function amount(text, { zero = false, what = 'quantity' } = {}) {
  const n = Number(String(text).trim().replace(',', '.'));
  if (String(text).trim() === '' || !Number.isFinite(n) || (zero ? n < 0 : n <= 0) || n > 1000000) throw new Error(zero ? `Enter a ${what} of zero or more.` : `Enter a ${what} above zero.`);
  return n;
}
export { mount };
