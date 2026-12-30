// Port of shop/PlannerDialogs.kt: store branches, assigning items, products, plan prices, "already have" and the purchase bank.
import { h } from '../../ui/dom.js';
import { say, confirmDialog } from '../../ui/widgets.js';
import { actions, choose, form, info, cents, amount, dateText, safely } from './kit.js';
import { quantities } from '../../engine/shop/core.js';
import { amounts } from '../../engine/shop/say.js';
import { UnitSize, pretty, key as nameKey } from '../../engine/shop/names.js';
import { dial, website, directions, money, unitPrice, estimate } from '../../engine/shop/rules.js';
import { openLink } from '../../ui/shared.js';
import { Routes } from '../../ui/nav.js';

export const storeLabel = (s) => [s.name, s.address].filter(Boolean).join(' · ');
export const productLabel = (p) => [...new Set([p.name, p.brand, p.size].filter(Boolean))].join(' · ');

export function shopDialogs(ctx, nav, db) {
  const core = () => ctx.repo.shopList();

  const call = (s) => { const u = dial(s.phone); if (!u) say('Save a phone number first.'); else globalThis.location.href = u; };
  const visit = (s) => { const u = website(s.website); if (!u) say('Save the store website first.'); else openLink(u); };
  const goThere = (s) => { const u = directions(s); if (!u) say('Save the branch address or map location first.'); else openLink(u); };

  function editStore(s = null) {
    form(s ? 'Edit store branch' : 'Add a store branch', [
      { name: 'name', label: 'Store name', value: s?.name }, { name: 'address', label: 'Branch or street address', value: s?.address },
      { name: 'phone', label: 'Phone', value: s?.phone, type: 'tel' }, { name: 'website', label: 'Website', value: s?.website, inputmode: 'url' },
      { name: 'mapLocation', label: 'Map location or coordinates', value: s?.mapLocation },
    ], 'Save', (v) => {
      if (!v.name) throw new Error('Enter a store name.');
      if (v.phone && !dial(v.phone)) throw new Error('Check the phone number.');
      if (v.website && !website(v.website)) throw new Error('Use a web address like https://example.com.');
      db.saveStore({ id: s?.id, ...v });
    }, { note: 'Only the store name is required.' });
  }
  const deleteStore = (s) => confirmDialog(`Delete ${s.name}?`, 'Items assigned here move to Any store. Receipts and prices are kept.', 'Delete', () => safely(() => db.deleteStore(s.id)), true);

  function allStores() {
    const stores = db.stores();
    actions('Store branches', [{ label: 'Add a store branch', run: () => editStore(), testid: 'store-add' }, ...stores.map((s) => ({ label: storeLabel(s), run: () => actions(storeLabel(s), [
      { label: 'Directions', run: () => goThere(s) }, { label: 'Call', run: () => call(s) }, { label: 'Website', run: () => visit(s) },
      { label: 'Browse for products', run: () => browse(s) }, { label: 'Edit branch', run: () => editStore(s) }, { label: 'Delete branch', run: () => deleteStore(s), danger: true },
    ]) }))]);
  }
  const browse = (s = null) => import('./browse.js').then((m) => m.browseStore(ctx, nav, db, s)).catch((e) => { console.error(e); say('The store browser couldn’t open.'); });

  function assign(line, part = null) {
    const stores = db.stores();
    choose(part ? 'Move this contribution to…' : `Shop for ${line.label} at…`, ['Any store', ...stores.map(storeLabel), 'Add a store branch'], (i) => {
      if (i === stores.length + 1) { editStore(); return; }
      const id = stores[i - 1]?.id ?? null;
      if (part) core().allocatePortion(line.key, part.id, id, line.productId); else core().assign(line.key, id, line.productId);
    });
  }
  function pickProduct(line) {
    const products = db.products().filter((p) => !p.ingredientKey || p.ingredientKey === line.ingredientKey);
    choose(`Product for ${line.label}`, ['Any compatible product', ...products.map(productLabel), 'Enter a specific product'], (i) => {
      if (i <= products.length) { core().assign(line.key, line.storeId, products[i - 1]?.id ?? null); return; }
      form('Specific product', [{ name: 'name', label: 'Product name', value: line.label }, { name: 'brand', label: 'Brand' }, { name: 'size', label: 'Package size' }, { name: 'variant', label: 'Variant' }], 'Save', (v) => {
        const id = db.saveProduct({ ...v, ingredientKey: line.ingredientKey });
        core().assign(line.key, line.storeId, id);
      });
    });
  }
  function have(line) {
    if (line.checked) { say('This item is already checked off. Uncheck it first to change Have.'); return; }
    const groups = quantities(line).groups;
    choose(`Already at home · ${line.label}`, ['Have all', 'Need all', ...groups.map((g) => `Enter amount in ${UnitSize[g.unit].label}`)], (i) => {
      if (i < 2) { core().setHaveAll([line.key], i === 0); return; }
      const g = groups[i - 2], saved = line.have[UnitSize[g.unit].basis];
      form(`Have · ${line.label}`, [{ name: 'n', label: `Amount in ${UnitSize[g.unit].label}`, inputmode: 'decimal', value: saved ? pretty(saved / UnitSize[g.unit].factor) : '' }], 'Save',
        (v) => { core().setHave(line.key, g.unit, v.n ? amount(v.n, { zero: true, what: 'amount' }) : 0); },
        { note: `This is separate from the item’s pantry count. The plan needs ${amounts([g])}.` });
    });
  }
  function price(line) {
    const current = db.quotes(line).manual;
    const input = (basis, unit) => form('Set price for this plan', [{ name: 'p', label: 'Price in dollars', inputmode: 'decimal', value: current && current.basis === basis && current.unit === unit && current.cents != null ? (current.cents / 100).toFixed(2) : '' }], 'Save', (v) => {
      const groups = quantities(line).groups;
      const single = basis === 'LINE' && groups.length === 1 ? groups[0] : null;
      db.saveOffer('manual', line.key, { name: line.label, cents: cents(v.p), basis, qty: single?.amount, unit: single?.unit ?? unit, storeId: line.storeId });
    }, { note: basis === 'PACKAGE' ? 'Package prices only count quantities entered in packs.' : 'This does not change your receipt history.' });
    choose('Price for this plan', ['Set whole-line total', 'Set price per unit', 'Set price per package', 'Remove my plan price'], (i) => {
      if (i === 3) db.removeManual(line.key);
      else if (i === 1) choose('Quoted unit', Object.values(UnitSize).map((u) => u.label), (j) => input('UNIT', Object.keys(UnitSize)[j]));
      else input(i === 0 ? 'LINE' : 'PACKAGE', null);
    });
  }
  function browserProduct(line) {
    const o = db.quotes(line).browser;
    if (!o) return;
    const branch = db.store(o.storeId);
    info(o.name, [o.brand, o.variant, o.size, branch && storeLabel(branch), o.cents != null && `${money(o.cents)} · ${o.basis === 'LINE' ? 'line total' : o.basis === 'PACKAGE' ? 'per package' : 'per ' + (UnitSize[o.unit]?.label ?? 'unit')}`,
      o.qty && `Quantity at capture: ${pretty(o.qty)}`, dateText(o.at), o.conditions, o.url].filter(Boolean).join('\n'));
  }
  function comparePrices(line) {
    const reviewed = db.purchases().flatMap((b) => b.lines.filter((l) => (line.productId ? l.productId === line.productId : l.ingredientKey === line.ingredientKey)).map((l) => [b, l])).slice(0, 20);
    const records = core().state.receipts.filter((r) => r.key === line.ingredientKey);
    if (!reviewed.length && !records.length) { say('No receipt prices saved for this item yet'); return; }
    const each = (l) => (l.quantity && l.unit ? ` for ${pretty(l.quantity)} ${UnitSize[l.unit].label}` : ' · quantity unknown');
    info(`${line.label} · prices`, [
      ...(reviewed.length ? ['Your receipts', ...reviewed.map(([b, l]) => [b.date && dateText(b.date), b.store ?? db.store(b.storeId)?.name, l.name, money(l.cents) + each(l)].filter(Boolean).join(' · '))] : []),
      ...(records.length ? ['Earlier prices', ...records.slice(-8).reverse().map((r) => `${dateText(r.time)} · ${r.store} · ${money(r.cents)}${each(r)}`)] : []),
    ].join('\n'));
  }
  function purchaseBank() {
    const records = db.purchases(), products = db.products(), legacy = core().state.receipts;
    choose('Purchase bank', [`Reviewed receipts (${records.length})`, `Earlier receipt history (${legacy.length})`, `Saved products (${products.length})`], (i) => {
      if (i === 0) choose('Reviewed receipts', records.map((b) => [b.date && dateText(b.date), b.store ?? db.store(b.storeId)?.name, money(b.lines.reduce((a, l) => a + l.cents, 0))].filter(Boolean).join(' · ')), (j) => {
        const b = records[j];
        choose(b.store ?? db.store(b.storeId)?.name ?? 'Receipt · store not saved', b.lines.map((l) => `${l.name} · ${money(l.cents)}` + (l.quantity && l.unit ? ` for ${pretty(l.quantity)} ${UnitSize[l.unit].label}` : ' · quantity unknown')), (k) => {
          const p = b.lines[k];
          info(p.name, [p.brand, p.size, p.code && `UPC/GTIN: ${p.code}`, p.storeItemId && `Store item: ${p.storeItemId}`, p.discountCents != null && `Reported discount: ${money(p.discountCents)}`].filter(Boolean).join('\n') || 'No additional details saved.');
        });
      });
      else if (i === 1) choose('Earlier matched receipt prices', [...legacy].reverse().slice(0, 60).map((r) => `${dateText(r.time)} · ${r.store} · ${r.key} · ${money(r.cents)}`), () => {});
      else choose('Saved products', products.map((p) => [...new Set([p.name, p.brand, p.size, p.variant].filter(Boolean))].join(' · ')), (j) => {
        const p = products[j];
        form(p.name, [{ name: 'name', label: 'Name', value: p.name }, { name: 'brand', label: 'Brand', value: p.brand }, { name: 'size', label: 'Package size', value: p.size }, { name: 'variant', label: 'Variant', value: p.variant }], 'Save', (v) => { db.saveProduct({ ...p, ...v }); });
      });
    });
  }
  return { editStore, allStores, browse, assign, pickProduct, have, price, browserProduct, comparePrices, purchaseBank, call, visit, goThere };
}
