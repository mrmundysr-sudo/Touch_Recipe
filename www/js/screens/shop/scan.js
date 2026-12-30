// Port of shop/ScanActivity.kt: scan a barcode or label to check something off, or review a receipt line by line.
import { h, mount } from '../../ui/dom.js';
import { sheet, bigButton, say, undoable, confirmDialog } from '../../ui/widgets.js';
import { actions, choose, form, cents, amount, safely, dateText } from './kit.js';
import { storeLabel } from './dialogs.js';
import { takePicture, readBarcodes, readText, canRead } from './camera.js';
import { key as nameKey, UnitSize } from '../../engine/shop/names.js';
import * as C from '../../engine/shop/core.js';
import { say as sayLine } from '../../engine/shop/say.js';
import * as R from '../../engine/shop/rules.js';
import * as Planner from '../../engine/planner.js';

const up = R.upFirst;
const RECEIPT_UNITS = ['EACH', 'OZ', 'LB', 'G', 'CUP', 'PACK'];

export function openScan(ctx, db, { receipt = false } = {}) {
  const core = () => ctx.repo.shopList();
  const open = () => core().live().filter((l) => !l.checked && !C.allHave(l));
  const undo = () => { if (core().undo()) say('Undone'); };
  const checked = (label) => undoable(`${up(label)} in the cart`, undo);

  function pickItem(code = null) {
    const rows = open();
    if (!rows.length) { say('Nothing left to check off.'); return; }
    choose('Choose item', rows.map((l) => { const s = sayLine(l.label, l.portions[0]?.original, C.quantities(l).groups); return up(s.name) + (s.amount && ` · ${s.amount}`); }), (i) => {
      if (core().scan(rows[i].key, code, Date.now())) checked(rows[i].label); else say('That barcode already belongs to another item.');
    });
  }
  const openLine = (ingredient) => open().find((l) => l.ingredientKey === ingredient);
  function offerCheck(line, code, note) {
    confirmDialog(`Check off ${up(line.label)}?`, note, 'Check off', () => safely(() => {
      if (core().scan(line.key, code, Date.now())) checked(line.label); else say('That item couldn’t be checked off.');
    }));
  }
  function onCode(code) {
    const linked = core().state.codes[code];
    const product = db.productForCode(code);
    const line = (linked && core().state.lines[linked.key]) || (product?.ingredientKey && openLine(product.ingredientKey));
    if (line && !line.trashed) {
      if (line.checked || C.allHave(line)) { say(`${up(line.label)} is already ${line.checked ? 'in the cart' : 'at home'}.`); return; }
      offerCheck(line, code, product ? [product.name, product.brand, product.size].filter(Boolean).join(' · ') : 'Matched by barcode.');
      return;
    }
    if (product) {
      confirmDialog(`Add ${product.name} to the list?`, [product.brand, product.size].filter(Boolean).join(' · ') || 'A product you saved before.', 'Add', () => safely(() => {
        core().add([{ raw: product.name, quantity: 1, unit: 'EACH', original: product.name }], 'Scan'); say(`Added ${product.name}`);
      }));
      return;
    }
    reviewProduct(code);
  }
  function reviewProduct(code) {
    const rows = open();
    form('Review product', [
      { name: 'link', label: 'Which grocery is this?', options: [['', 'Not on my list'], ...rows.map((l) => [l.key, up(l.label)])] },
      { name: 'name', label: 'Product name' }, { name: 'brand', label: 'Brand' }, { name: 'size', label: 'Package size' }, { name: 'variant', label: 'Variant' },
      { name: 'check', label: 'Check it off', type: 'check', value: true },
    ], 'Save product', (v) => {
      const line = rows.find((l) => l.key === v.link);
      const name = v.name || (line ? up(line.label) : '');
      if (!name) throw new Error('Enter the product name.');
      db.identifyProduct(code, { name, brand: v.brand, size: v.size, variant: v.variant, ingredientKey: line?.ingredientKey ?? nameKey(name) });
      if (line && v.check && core().scan(line.key, code, Date.now())) checked(line.label); else say('Product saved');
    }, { note: `New barcode ${code.replace(/^0+/, '')}. Saved on this iPhone for next time.` });
  }

  async function photoScan(camera) {
    const picture = await takePicture({ camera });
    if (!picture) return;
    const { codes } = await readBarcodes(picture);
    if (codes.length === 1) { onCode(codes[0]); return; }
    if (codes.length > 1) { choose('Several barcodes were found', codes.map((c) => c.replace(/^0+/, '')), (i) => onCode(codes[i])); return; }
    const text = await readText(picture);
    const rows = open();
    const match = R.labelCandidate(text, rows.map((l) => nameKey(l.label)));
    const line = match && rows.find((l) => nameKey(l.label) === match);
    if (line) offerCheck(line, null, 'Matched by the words on the label.');
    else actions('Not sure what this is', [{ label: 'Choose item', sub: 'Check one off by hand', run: () => pickItem() }, { label: 'Try another picture', run: () => photoScan(true) }], { note: 'No barcode or single matching name was found.' });
  }
  const typeCode = () => form('Type a barcode', [{ name: 'code', label: 'The digits under the bars', inputmode: 'numeric' }], 'Look up', (v) => {
    const code = R.productCode(v.code.replace(/\D/g, ''));
    if (!code) throw new Error('That isn’t a valid barcode. Check the digits.');
    onCode(code);
  });

  // ---- receipts ---------------------------------------------------------------------------------------------------
  async function photoReceipt(camera) {
    const picture = await takePicture({ camera, edge: 2600 });
    if (!picture) return;
    say('Reading the receipt…');
    const found = R.receiptLines(await readText(picture));
    if (!found.length) { actions('No prices were read', [{ label: 'Try another picture', run: () => photoReceipt(true) }, { label: 'Enter purchase manually', run: () => review([]) }], { note: 'Flat, well-lit receipts read best.' }); return; }
    review(found);
  }

  function review(found) {
    const rows = open();
    const items = found.map((f) => {
      const match = R.labelCandidate(f.name, rows.map((l) => nameKey(l.label)));
      const line = match && rows.find((l) => nameKey(l.label) === match);
      return { use: true, name: f.name, price: (f.cents / 100).toFixed(2), code: f.code, lineKey: line?.key ?? (f.code && core().state.codes[f.code]?.key) ?? '', quantity: '', unit: 'EACH', brand: '', size: '', storeItemId: '', discount: '' };
    });
    if (!items.length) items.push(blank());
    function blank() { return { use: true, name: '', price: '', code: null, lineKey: '', quantity: '', unit: 'EACH', brand: '', size: '', storeItemId: '', discount: '' }; }
    const stores = db.stores();
    const head = { storeId: '', store: '', date: Planner.today() };
    const error = h('p', { class: 'form-error', role: 'alert' });
    const list = h('div', null);
    const field = (item, k, label, extra = {}) => h('label', { class: 'lbl' }, label, h('input', { class: 'field', value: item[k], autocomplete: 'off', 'data-testid': `receipt-${k}`, oninput: (e) => { item[k] = e.target.value; }, ...extra }));
    const select = (value, options, onchange) => h('select', { class: 'field', onchange: (e) => onchange(e.target.value) }, options.map(([v, l]) => h('option', { value: v, selected: v === value }, l)));
    const draw = () => mount(list, items.map((it, i) => h('fieldset', { class: 'receipt-line' }, h('legend', null, `Line ${i + 1}`),
      h('label', { class: 'check-line' }, h('input', { type: 'checkbox', checked: it.use, onchange: (e) => { it.use = e.target.checked; } }), h('span', null, 'Save this line')),
      field(it, 'name', 'Name'),
      h('label', { class: 'lbl' }, 'Grocery on my list', select(it.lineKey, [['', 'Not on my list'], ...rows.map((l) => [l.key, up(l.label)])], (v) => { it.lineKey = v; })),
      h('div', { class: 'sheet-row' }, field(it, 'price', 'Price', { inputmode: 'decimal' }), field(it, 'quantity', 'Quantity', { inputmode: 'decimal' }), h('label', { class: 'lbl' }, 'Unit', select(it.unit, RECEIPT_UNITS.map((u) => [u, UnitSize[u].label]), (v) => { it.unit = v; }))),
      h('details', null, h('summary', null, 'Brand, size, item number and discount'), field(it, 'brand', 'Brand'), field(it, 'size', 'Package size'), field(it, 'storeItemId', 'Store item number'), field(it, 'discount', 'Discount', { inputmode: 'decimal' })))));
    draw();
    sheet({ label: 'Review receipt', tall: true, content: (close) => h('div', { class: 'sheet-col' },
      h('h2', { class: 'sheet-title' }, 'Review receipt'),
      h('div', { class: 'sheet-scroll' },
        h('p', { class: 'sheet-note' }, 'Check every line. Only what you save is kept.'),
        h('label', { class: 'lbl' }, 'Store', select('', [['', 'Other / not saved'], ...stores.map((s) => [s.id, storeLabel(s)])], (v) => { head.storeId = v; })),
        field(head, 'store', 'Store name (if not above)'), field(head, 'date', 'Date', { type: 'date' }),
        list, h('button', { type: 'button', class: 'text-btn', onclick: () => { items.push(blank()); draw(); } }, '+ Add a line'), error),
      h('div', { class: 'sheet-row' }, bigButton('Cancel', () => close(), { primary: false }), bigButton('Save receipt', () => save(close).catch((e) => { error.textContent = e.message; error.scrollIntoView({ block: 'nearest' }); }), { testid: 'receipt-save' }))) });

    async function save(close) {
      const chosen = items.filter((it) => it.use && (it.name.trim() || it.price.trim()));
      if (!chosen.length) throw new Error('Add at least one line.');
      const lines = chosen.map((it) => {
        if (!it.name.trim()) throw new Error('Every saved line needs a name.');
        const line = rows.find((l) => l.key === it.lineKey);
        return {
          name: it.name.trim(), cents: cents(it.price), code: it.code, lineKey: line?.key, ingredientKey: line?.ingredientKey, productId: line?.productId ?? (it.code ? db.productForCode(it.code)?.id : null),
          quantity: it.quantity.trim() ? amount(it.quantity) : null, unit: it.quantity.trim() ? it.unit : null, brand: it.brand, size: it.size, storeItemId: it.storeItemId,
          discountCents: it.discount.trim() ? cents(it.discount, 'discount') : null,
        };
      });
      const store = stores.find((s) => s.id === head.storeId)?.name ?? head.store.trim();
      const date = head.date ? Planner.fromIso(head.date).getTime() : null;
      const fingerprint = await R.receiptFingerprint(found, store, date, lines.map((l) => [l.name, l.cents]));
      if (!db.recordReceipt(fingerprint, store, date, lines, head.storeId || null)) throw new Error(db.receiptKnown(fingerprint) ? 'This receipt is already saved.' : 'Check the lines: a price or quantity is out of range.');
      close(false);
      const matched = lines.map((l) => l.lineKey).filter(Boolean);
      if (matched.length && core().strikeAll(matched, Date.now())) undoable(`Saved ${lines.length} prices · ${matched.length} checked off`, undo);
      else say(`Saved ${lines.length} ${lines.length === 1 ? 'price' : 'prices'}${date ? ' from ' + dateText(date) : ''}`);
    }
  }

  if (receipt) {
    actions('Receipt', [
      ...(canRead() ? [{ label: 'Photograph a receipt', run: () => photoReceipt(true) }, { label: 'Choose a receipt picture', run: () => photoReceipt(false) }] : []),
      { label: 'Enter purchase manually', testid: 'receipt-manual', run: () => review([]) },
    ], { note: 'Prices are read on this iPhone and reviewed by you before saving.' });
  } else {
    actions('Scan', [
      ...(canRead() ? [{ label: 'Photograph a barcode or label', run: () => photoScan(true) }, { label: 'Choose a picture', run: () => photoScan(false) }] : []),
      { label: 'Type a barcode', testid: 'scan-type', run: typeCode }, { label: 'Choose item', sub: 'Check one off by hand', run: () => pickItem() },
    ], { note: 'Check things off as they go in the cart.' });
  }
}
