// Port of shop/ImportActivity.kt: box part of a store's web page, review what was read, and put it on the list with its price.
import { BrowserNative } from '../../data/browser.js';
import { RecordingNative } from '../../data/recording.js';
import { say } from '../../ui/widgets.js';
import { form, cents, amount, actions, safely } from './kit.js';
import { openLink } from '../../ui/shared.js';
import { key as nameKey, UnitSize, standardAisles, aisle as aisleFor } from '../../engine/shop/names.js';
import * as C from '../../engine/shop/core.js';
import { productDraft, listLines, website, upFirst } from '../../engine/shop/rules.js';

const BASES = [['ITEM', 'Per item'], ['PACKAGE', 'Per package'], ['OZ', 'Per ounce'], ['LB', 'Per pound'], ['G', 'Per gram'], ['LINE', 'Total']];

export async function browseStore(ctx, nav, db, store = null) {
  const start = website(store?.website) ?? '';
  const browser = ctx.browser ?? new BrowserNative();
  if (!browser.available) {
    if (start) openLink(start);
    reviewProduct(ctx, db, { name: '', packageSize: '', price: '' }, store, start);
    return;
  }
  const cap = await browser.open(start, { store: true });
  if (!cap) return;
  say('Reading your selection…');
  const native = new RecordingNative();
  const reads = [];
  for (const shot of cap.files.slice(0, 6)) {
    const r = await native.recognize(shot.path, 'raw');
    reads.push(...(r.lines ?? []).map((l) => l.text).filter((t) => t && !reads.includes(t)));
  }
  const text = reads.join('\n');
  if (!text.trim()) { say('No words were found in that box. Try again a little larger.'); return; }
  actions('What did you box?', [
    { label: 'One product', sub: 'Name, size and price', run: () => reviewProduct(ctx, db, productDraft(text), store, cap.url) },
    { label: 'A list of groceries', sub: 'One per line', run: () => reviewList(ctx, listLines(text)) },
  ]);
}

function reviewList(ctx, inputs) {
  form('Import a list of grocery lines', [{ name: 'text', label: 'One item per line', multiline: true, value: inputs.map((i) => i.original).join('\n') }], 'Add to list', (v) => {
    const parsed = listLines(v.text);
    if (!parsed.length || parsed.length > 250) throw new Error('Keep at least one and at most 250 lines.');
    ctx.repo.shopList().add(parsed, `Store page ${new Date().toLocaleString('en-US')}`);
    say(`Added ${parsed.length} items`);
  }, { note: 'Delete anything that isn’t a grocery.' });
}

export function reviewProduct(ctx, db, draft, store, url) {
  const rows = ctx.repo.shopList().live().filter((l) => !l.checked);
  form('Review item', [
    { name: 'link', label: 'Add to', options: [['', 'A new item'], ...rows.map((l) => [l.key, upFirst(l.label)])] },
    { name: 'name', label: 'Product name', value: draft.name }, { name: 'aisle', label: 'Aisle', options: [['', 'Choose for me'], ...standardAisles.map((a) => [a, a])] },
    { name: 'size', label: 'Package size', value: draft.packageSize }, { name: 'price', label: 'Price', value: draft.price, inputmode: 'decimal' },
    { name: 'basis', label: 'Price is', options: BASES }, { name: 'qty', label: 'Quantity', value: '1', inputmode: 'decimal' },
    { name: 'brand', label: 'Brand' }, { name: 'variant', label: 'Variant' }, { name: 'conditions', label: 'Conditions (sale, membership…)' },
  ], 'Save', (v) => {
    if (!v.name) throw new Error('Enter the product name.');
    const qty = amount(v.qty || '1');
    const price = v.price ? cents(v.price) : null;
    const unit = v.basis === 'ITEM' ? 'EACH' : v.basis === 'PACKAGE' ? 'PACK' : v.basis === 'LINE' ? 'EACH' : v.basis;
    const core = ctx.repo.shopList();
    const existing = v.link ? core.state.lines[v.link] : null;
    const productId = db.saveProduct({ name: v.name, brand: v.brand, size: v.size, variant: v.variant, ingredientKey: existing?.ingredientKey ?? nameKey(v.name) });
    let lineKey = existing?.key;
    if (lineKey) core.assign(lineKey, store?.id ?? existing.storeId, productId);
    else lineKey = core.addAllocation({ raw: v.name, quantity: qty, unit, original: v.name }, store?.id ?? null, productId, v.aisle || aisleFor(nameKey(v.name)), 'Store page');
    if (!lineKey) throw new Error('Enter a product name with letters or numbers.');
    const line = ctx.repo.shopList().state.lines[lineKey];
    const only = C.quantities(line).groups.length === 1 ? C.quantities(line).groups[0] : null;
    const basis = v.basis === 'ITEM' ? 'UNIT' : v.basis === 'PACKAGE' ? 'PACKAGE' : v.basis === 'LINE' ? 'LINE' : 'UNIT';
    db.saveOffer('browser', lineKey, {
      name: v.name, brand: v.brand, variant: v.variant, size: v.size, cents: price, basis,
      qty: basis === 'LINE' ? only?.amount : null, unit: basis === 'LINE' ? only?.unit : basis === 'UNIT' ? (UnitSize[unit] ? unit : null) : null,
      storeId: store?.id, url, conditions: v.conditions,
    });
    safely(() => say(existing ? 'Saved to your item' : `Added ${v.name}`));
  });
}
