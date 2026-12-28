// Port of shop/PlannerStore.kt: saved store branches, products, prices and receipts, kept in the same JSON the Android app writes.
import { newId } from '../engine/models.js';
import { key as nameKey } from '../engine/shop/names.js';
import { productCode, website, money } from '../engine/shop/rules.js';
import { needed } from '../engine/shop/core.js';

const bounded = (s, max = 200) => { const t = (s ?? '').trim(); return t ? t.slice(0, max) : undefined; };
const clean = (o) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined && v !== null));
const num = (v) => (v === undefined || v === null || v === '' ? null : Number(v));

export class ShopStore {
  constructor(repo) { this.repo = repo; }
  get db() { return this.repo.shop.planner; }
  _done() { this.repo.touchShop(); return true; }
  _put(kind, k, body) { this.db[kind][k] = clean(body); return this._done(); }

  stores() {
    return Object.entries(this.db.store).map(([id, o]) => ({ id, name: o.name, address: o.address ?? '', phone: o.phone ?? '', website: o.website ?? '', mapLocation: o.map ?? '' }))
      .sort((a, b) => `${a.name} ${a.address}`.toLowerCase().localeCompare(`${b.name} ${b.address}`.toLowerCase()));
  }
  store(id) { return this.stores().find((s) => s.id === id) ?? null; }
  saveStore(s) {
    const name = bounded(s.name, 90); if (!name) return null;
    const id = s.id || newId();
    this._put('store', id, { name, address: bounded(s.address), phone: bounded(s.phone, 45), website: website(s.website) ?? undefined, map: bounded(s.mapLocation, 180) });
    return id;
  }
  /** Items assigned to a deleted store move to "Any store". Receipts and prices are kept. */
  deleteStore(id) {
    const core = this.repo.shopList();
    for (const l of Object.values(core.state.lines)) if (l.storeId === id) core.assign(l.key, null, l.productId);
    delete this.db.store[id]; return this._done();
  }

  products() {
    return Object.entries(this.db.product).map(([id, o]) => ({ id, name: o.name, ingredientKey: o.ingredient ?? null, code: o.code ?? null, brand: o.brand ?? '', size: o.size ?? '', variant: o.variant ?? '' }))
      .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  }
  product(id) { return this.products().find((p) => p.id === id) ?? null; }
  productForCode(code) { const c = productCode(code); if (!c) return null; const p = this.product('gtin:' + c); return p?.code === c ? p : null; }
  saveProduct(p) {
    const id = p.id || newId();
    if (!bounded(p.name)) throw new Error('Enter the product name.');
    this._put('product', id, { name: bounded(p.name), ingredient: bounded(p.ingredientKey), code: productCode(p.code) ?? undefined, brand: bounded(p.brand), size: bounded(p.size), variant: bounded(p.variant) });
    return id;
  }
  identifyProduct(code, { name, brand, size, variant, ingredientKey }) {
    const identity = productCode(code);
    if (!identity) throw new Error('This code is not a validated product barcode.');
    const id = 'gtin:' + identity, old = this.product(id);
    return this.saveProduct({ id, name: bounded(name) ?? old?.name, ingredientKey: bounded(ingredientKey) ?? old?.ingredientKey, code: identity, brand: bounded(brand) ?? old?.brand, size: bounded(size) ?? old?.size, variant: bounded(variant) ?? old?.variant });
  }
  /** Keeps products and purchase history; removes only what the scanner matches by. */
  clearBarcodes() { for (const o of Object.values(this.db.product)) delete o.code; return this._done(); }

  _scope(lineKey) { return this.repo.shopList().state.lines[lineKey]?.priceScope ?? lineKey; }
  quotes(line) {
    const read = (o) => (o ? { ...o, cents: num(o.cents), qty: num(o.qty) } : null);
    return { manual: read(this.db.manual[line.priceScope]), browser: read(this.db.browser[line.priceScope]) };
  }
  saveOffer(kind, lineKey, o) {
    if (o.cents != null && !(o.cents >= 0 && o.cents <= 10_000_000)) return false;
    const line = this.repo.shopList().state.lines[lineKey];
    const want = line ? needed(line) : [];
    let { qty, unit } = o;
    if (o.basis === 'LINE' && want.length === 1) { qty ??= want[0].amount; unit ??= want[0].unit; }
    return this._put(kind, this._scope(lineKey), {
      name: bounded(o.name) ?? 'Planned item', brand: bounded(o.brand), variant: bounded(o.variant), size: bounded(o.size), cents: o.cents, basis: o.basis,
      qty: qty == null ? undefined : String(qty), unit: unit ?? undefined, storeId: bounded(o.storeId), url: website(o.url) ?? undefined, at: o.at ?? Date.now(), conditions: bounded(o.conditions, 600),
    });
  }
  removeManual(lineKey) { delete this.db.manual[this._scope(lineKey)]; return this._done(); }

  receiptKnown(fingerprint) { return !!this.db.purchase[fingerprint]; }
  /** Returns false (and saves nothing) for a duplicate or invalid receipt. */
  recordReceipt(fingerprint, store, date, lines, storeId = null) {
    if (!fingerprint || fingerprint.length > 160 || !lines.length || lines.length > 100 || this.receiptKnown(fingerprint)) return false;
    if (lines.some((l) => !l.name?.trim() || !(l.cents >= 0 && l.cents <= 10_000_000) || (l.quantity != null && !(l.quantity > 0 && l.quantity <= 1000000)))) return false;
    return this._put('purchase', fingerprint, {
      store: bounded(store), storeId: bounded(storeId), date: date ?? undefined, recorded: Date.now(),
      lines: lines.map((l) => clean({
        name: bounded(l.name), ingredient: bounded(l.ingredientKey) ?? nameKey(l.name), code: productCode(l.code) ?? undefined, product: bounded(l.productId), brand: bounded(l.brand),
        size: bounded(l.size), qty: l.quantity == null ? undefined : String(l.quantity), unit: l.unit ?? undefined, cents: l.cents,
        discount: l.discountCents >= 0 && l.discountCents <= 10_000_000 ? l.discountCents : undefined, storeItem: /^[\p{L}\p{N}-]{1,32}$/u.test((l.storeItemId ?? '').trim()) ? l.storeItemId.trim() : undefined,
        lineKey: bounded(l.lineKey),
      })),
    });
  }
  purchases() {
    return Object.entries(this.db.purchase).map(([fingerprint, o]) => ({
      fingerprint, store: o.store ?? null, storeId: o.storeId ?? null, date: num(o.date), receivedAt: num(o.recorded) ?? 0,
      lines: (o.lines ?? []).map((r) => ({ name: r.name, ingredientKey: r.ingredient ?? null, code: r.code ?? null, productId: r.product ?? null, brand: r.brand ?? '', size: r.size ?? '',
        quantity: num(r.qty), unit: r.unit ?? null, cents: num(r.cents) ?? 0, discountCents: num(r.discount), storeItemId: r.storeItem ?? null, lineKey: r.lineKey ?? null })),
    })).sort((a, b) => (b.date ?? b.receivedAt) - (a.date ?? a.receivedAt));
  }
  tripStart() {
    const at = num(this.db.settings.trip?.at);
    if (at) return at;
    const d = new Date(); d.setHours(0, 0, 0, 0); return d.getTime();
  }
  startTrip() { return this._put('settings', 'trip', { at: Date.now() }); }
  spent() {
    const cut = this.tripStart();
    return this.purchases().filter((b) => b.receivedAt >= cut).reduce((a, b) => a + b.lines.reduce((x, l) => x + l.cents, 0), 0)
      + this.repo.shopList().state.receipts.filter((r) => r.time >= cut).reduce((a, r) => a + r.cents, 0);
  }
  budgetText() { return this.repo.shop.budgetCents ? money(this.repo.shop.budgetCents) : 'No limit'; }
}
