// Every category there is, and a line to write a new one. Port of ui/screens/CategoryParts.kt. While a recipe is being written (`selected`
// given) a tap puts the recipe in a category or takes it out; on Category Management it decides which categories are offered at all.
import { h, mount } from '../ui/dom.js';
import { chip, sheet, confirmDialog } from '../ui/widgets.js';
import { count, glyph, painted, sheetOf } from '../ui/parts.js';
import * as Cat from '../engine/categories.js';

export function categoryCatalogContent(ctx, selected, onSelect) {
  const root = h('div', { class: 'groups' }), hint = 'Write a name and press Enter.', say = h('small', { class: 'soft', 'aria-live': 'polite' }, hint), own = h('div', { class: 'own-list' }), number = h('small', { class: 'soft' }), rest = h('div', { class: 'groups' });
  const field = h('input', { class: 'field', type: 'text', 'data-testid': 'custom-category-field', 'aria-label': 'New category', placeholder: 'Sunday at Grandma’s', autocapitalize: 'words', enterkeyhint: 'done', oninput: () => tell(hint), onkeydown: (e) => { if (e.key === 'Enter') { e.preventDefault(); commit(); } } });
  const tell = (words, wrong = false) => { say.textContent = words; say.className = wrong ? 'form-error' : 'soft'; };
  async function commit() {
    const [res, id] = await ctx.repo.addCustomCategoryReturningId(field.value);
    if (!res.ok) { tell(res.reason, true); field.focus(); return; }
    onSelect?.(id, true); field.value = ''; tell(hint); draw(); field.focus();   // an empty line, ready for the next one
  }
  const on = (cat) => (selected ? selected.has(cat.id) : cat.enabled);
  async function tap(cat) {
    const now = !on(cat);
    if (!selected) await ctx.repo.setCategoryEnabled(cat.id, now);
    else { if (now && !cat.enabled) await ctx.repo.setCategoryEnabled(cat.id, true); onSelect?.(cat.id, now); }
    draw();
  }
  const small = (icon, label, onclick) => h('button', { type: 'button', class: 'box-button', 'aria-label': label, onclick }, glyph(icon, 21));
  root.append(sheetOf([h('h3', { class: 'label' }, 'Your own'), h('div', { class: 'row-line' }, field, small('Plus', 'Add this category', commit)), say, own, number]), rest);

  function draw() {
    const cats = ctx.repo.categories(), mine = cats.filter((c) => !c.builtIn);
    number.textContent = `Custom categories (${mine.length} of ${Cat.MAX_CUSTOM_CATEGORIES})`;
    mount(own, mine.map((cat) => h('div', { class: 'row-line', 'data-testid': `custom:${cat.name}` }, h('div', { class: 'own-name' }, chip(cat.name, on(cat), () => tap(cat))), small('Pencil', `Rename ${cat.name}`, () => rename(cat)), small('Trash', `Delete ${cat.name}`, () => remove(cat)))));
    mount(rest, Cat.groups.map(([group, names]) => sheetOf([h('h3', { class: 'label' }, group), h('div', { class: 'chips' }, names.map((n) => cats.find((c) => c.id === Cat.idFor(n))).filter(Boolean).map((cat) => chip(cat.name, on(cat), () => tap(cat), { 'data-testid': `category:${cat.id}` })))])),
      selected ? null : h('p', { class: 'soft small' }, 'A category you turn off is only hidden. Your recipes stay in it, and it comes back as it was.'));
  }
  function rename(cat) {
    const v = h('input', { class: 'field', type: 'text', value: cat.name, 'aria-label': 'Name', 'data-testid': 'category-rename', enterkeyhint: 'done', oninput: () => { err.textContent = ''; }, onkeydown: (e) => { if (e.key === 'Enter') save(); } }), err = h('small', { class: 'form-error' });
    const s = sheet({ label: 'Rename category', content: h('div', { class: 'stack' }, h('h2', { class: 'sheet-title' }, 'Rename category'), v, err, painted('Save', () => save(), { icon: 'Check' })) });
    const save = async () => { const r = await ctx.repo.renameCategory(cat.id, v.value); if (r.ok) { s.close(); draw(); } else err.textContent = r.reason; };
  }
  function remove(cat) {
    const n = ctx.repo.recipesUsingCategory(cat.id);
    confirmDialog(`Delete “${cat.name}”?`, n === 0 ? 'No recipes use it.' : `It will be removed from ${count(n, 'recipe')}. The recipes themselves are kept.`, 'Delete', async () => { await ctx.repo.deleteCustomCategory(cat.id); if (selected?.has(cat.id)) onSelect?.(cat.id, false); draw(); }, true);
  }
  let seen = false; const stop = ctx.repo.subscribe(() => { if (root.isConnected) { seen = true; if (document.activeElement !== field) draw(); } else if (seen) stop(); });
  draw();
  return root;
}

/** The same choice while a recipe is being written, or straight from its card. */
export function addCategorySheet(ctx, selected, onSelect) {
  return sheet({ label: 'Which categories?', tall: true, content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Which categories?'),
    h('div', { class: 'sheet-scroll' }, categoryCatalogContent(ctx, selected, onSelect)), painted('Done', () => close(), { icon: 'Check', testid: 'cats-done' })) });
}
