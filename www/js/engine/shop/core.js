// Port of shop/GroceryCore.kt (the list itself and every change to it) and the pricing/pantry rules in PlannerRules.kt.
// The state has the same shape as the Android app's tables, so a shopping backup moves between the two.
import * as N from './names.js';
import { UnitSize, round, pretty } from './names.js';
import { newId } from '../models.js';

export const emptyState = () => ({ lines: {}, dates: {}, learnedAisles: {}, aisleRank: {}, codes: {}, receipts: [], pantry: {} });
export const Line = (key, label, aisle, extra = {}) => ({
  key, label, aisle, staple: false, checked: false, trashed: false, portions: [], preferred: {}, previousBought: null, pantryDebit: 0,
  previousAisle: null, ingredientKey: key, storeId: null, productId: null, have: {}, priceScope: key, ...extra,
});

/** A line's amounts, one total per kind of unit. */
export function quantities(line) {
  // An ingredient with no amount ("salt to taste") adds nothing to measured amounts of the same thing.
  const measured = line.portions.filter((p) => !p.mealOrigin?.unmeasured);
  const counted = measured.length ? measured : line.portions.slice(0, 1);
  const byBasis = new Map();
  for (const p of counted) { const b = UnitSize[p.unit].basis; if (!byBasis.has(b)) byBasis.set(b, []); byBasis.get(b).push(p); }
  const groups = [...byBasis].map(([basis, group]) => {
    const perUnit = new Map();
    for (const p of group) perUnit.set(p.unit, (perUnit.get(p.unit) ?? 0) + p.base);
    const pref = line.preferred[basis];
    const dominant = pref && UnitSize[pref].basis === basis ? pref : [...perUnit].reduce((a, b) => (b[1] > a[1] ? b : a))[0];
    const total = [...perUnit.values()].reduce((a, b) => a + b, 0);
    return { amount: total / UnitSize[dominant].factor, unit: dominant };
  });
  return { groups, override: new Set(counted.map((p) => p.unit)).size > 1, incompatible: groups.length > 1 };
}
export const totalText = (t) => `${pretty(t.amount)} ${UnitSize[t.unit].label}`;
export const display = (line) => quantities(line).groups.map(totalText).join(' + ');
export function needed(line) {
  return quantities(line).groups.map((q) => {
    const rest = round(q.amount * UnitSize[q.unit].factor - (line.have[UnitSize[q.unit].basis] ?? 0));
    return rest > 0 ? { unit: q.unit, amount: rest / UnitSize[q.unit].factor } : null;
  }).filter(Boolean);
}
export const allHave = (line) => line.portions.length > 0 && needed(line).length === 0;
/** How much of it is already in the house. */
export const atHome = (line) => quantities(line).groups.map((q) => {
  const base = line.have[UnitSize[q.unit].basis];
  return base ? { unit: q.unit, amount: Math.min(base, q.amount * UnitSize[q.unit].factor) / UnitSize[q.unit].factor } : null;
}).filter(Boolean);
export const haveSummary = (line) => atHome(line).map(totalText).join(' + ');
export const countText = (line) => {
  const q = quantities(line), only = q.groups.length === 1 ? q.groups[0] : null;
  if (only && only.unit === 'EACH') return round(only.amount, 3) === 1 ? '' : '× ' + pretty(only.amount);
  return display(line);
};

const clone = (v) => structuredClone(v);

/**
 * What the app could not place when it was written down, but knows by now, moves to its aisle: a name that was once on the list keeps its row,
 * and with it "Other", for good. What the shopper has put somewhere stays there.
 */
export const placed = (st) => ({ ...st, lines: Object.fromEntries(Object.entries(st.lines ?? {}).map(([k, l]) => [k, l?.aisle !== 'Other' || !l.label || st.learnedAisles?.[k] || st.learnedAisles?.[l.ingredientKey] ? l : { ...l, aisle: N.aisle(N.key(l.label), l.label) }])) });

export class GroceryCore {
  constructor(state = emptyState(), save = () => {}) { this.state = state; this.save = save; this.undoStack = []; }
  get latest() { return this.undoStack.length ? this.undoStack[this.undoStack.length - 1][0] : null; }
  _commit(label, next) {
    if (JSON.stringify(next) === JSON.stringify(this.state)) return false;
    this.undoStack.push([label, this.state]);
    if (this.undoStack.length > 80) this.undoStack.shift();
    this.state = next;
    this.save(next);
    return true;
  }
  /** Runs `fn` on a copy of the state; `fn` may return a replacement state. */
  update(label, fn) { const next = clone(this.state); return this._commit(label, fn(next) ?? next); }
  undo() {
    const prev = this.undoStack.pop();
    if (!prev) return false;
    this.state = prev[1]; this.save(this.state);
    return true;
  }
  /** The list in the order of the shop, what is in the cart last. What is in [settling] keeps its place, although it is ticked. */
  live(settling = new Set()) {
    const last = (l) => l.checked && !settling.has(l.key);
    const rank = (a) => this.state.aisleRank[a] ?? Infinity;
    const std = (a) => { const i = N.standardAisles.indexOf(a); return i < 0 ? N.standardAisles.length : i; };
    const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
    return Object.values(this.state.lines).filter((l) => !l.trashed).sort((a, b) =>
      cmp(last(a), last(b)) || cmp(rank(a.aisle), rank(b.aisle)) || cmp(std(a.aisle), std(b.aisle)) || cmp(a.aisle, b.aisle) || cmp(a.label.toLowerCase(), b.label.toLowerCase()));
  }
  add(inputs, source = 'Manual') {
    return this.update('Add / merge', (st) => {
      for (const input of inputs) {
        const k = N.key(input.raw);
        if (!k || !(input.quantity > 0) || input.quantity > 1000000) continue;
        const def = st.lines[k];
        let target = k;
        if (def && (def.storeId || def.productId)) {
          const open = Object.values(st.lines).find((l) => l.ingredientKey === k && N.key(l.label) === k && !l.storeId && !l.productId && !l.trashed && !l.checked);
          target = open?.key ?? newId();
        }
        const prev = st.lines[target];
        const portion = { id: newId(), source, raw: input.raw, original: input.original ?? input.raw, base: round(input.quantity * UnitSize[input.unit].factor), unit: input.unit, mealOrigin: null };
        const existing = prev && !prev.trashed && !prev.checked ? prev.portions : [];
        const row = prev ?? Line(target, input.raw, st.learnedAisles[k] ?? N.aisle(k, input.raw), { ingredientKey: k });
        st.lines[target] = {
          ...row, checked: false, trashed: false, portions: [...existing, portion], previousBought: null, pantryDebit: 0, have: existing.length ? row.have : {},
          priceScope: prev?.checked || prev?.trashed ? newId() : prev?.priceScope ?? target,
        };
      }
    });
  }
  /** A new row of its own (used when a price is saved from a store page). Returns its key. */
  addAllocation(input, storeId = null, productId = null, aisle = null, source = 'Shopping allocation') {
    const ingredient = N.key(input.raw);
    if (!ingredient || !(input.quantity > 0)) return null;
    const k = newId();
    this.update('Add shopping allocation', (st) => {
      st.lines[k] = Line(k, input.raw, (aisle ?? '').trim().slice(0, 45) || st.learnedAisles[ingredient] || N.aisle(ingredient, input.raw), {
        portions: [{ id: newId(), source, raw: input.raw, original: input.original ?? input.raw, base: round(input.quantity * UnitSize[input.unit].factor), unit: input.unit, mealOrigin: null }],
        ingredientKey: ingredient, storeId, productId,
      });
    });
    return k;
  }
  _edit(label, keys, fn) {
    const set = new Set(keys);
    return this.update(label, (st) => { for (const k of Object.keys(st.lines)) if (set.has(k)) st.lines[k] = fn(st.lines[k]) ?? st.lines[k]; });
  }
  assign(k, storeId, productId) { return this._edit('Assign grocery', [k], (l) => (l.storeId === storeId && l.productId === productId ? l : { ...l, storeId, productId, priceScope: newId() })); }
  setHave(k, unit, qty) {
    const line = this.state.lines[k];
    if (!line || line.checked || line.trashed) return false;
    const total = quantities(line).groups.find((g) => UnitSize[g.unit].basis === UnitSize[unit].basis);
    if (!total) return false;
    const base = round(qty * UnitSize[unit].factor);
    if (!(qty >= 0) || base > round(total.amount * UnitSize[total.unit].factor)) throw new Error('Enter a quantity between zero and the amount planned.');
    return this._edit('Set Have', [k], (l) => { if (!qty) delete l.have[UnitSize[unit].basis]; else l.have[UnitSize[unit].basis] = base; });
  }
  setHaveAll(keys, have) {
    return this._edit(have ? 'Mark Have' : 'Need again', keys, (l) => {
      if (l.checked || l.trashed) return;
      l.have = have ? Object.fromEntries(quantities(l).groups.map((g) => [UnitSize[g.unit].basis, round(g.amount * UnitSize[g.unit].factor)])) : {};
    });
  }
  /** Moves one contribution of a row to another store. */
  allocatePortion(k, portionId, storeId, productId = null) {
    const from = this.state.lines[k];
    if (!from || from.checked || from.trashed) return false;
    const part = from.portions.find((p) => p.id === portionId);
    if (!part) return false;
    if (from.portions.length === 1) return this.assign(k, storeId, productId);
    const id = newId(), basis = UnitSize[part.unit].basis;
    const kept = from.portions.filter((p) => p.id !== portionId);
    const keptBase = kept.filter((p) => UnitSize[p.unit].basis === basis).reduce((a, p) => a + p.base, 0);
    const shifted = Math.min(Math.max(round((from.have[basis] ?? 0) - keptBase), 0), part.base);
    const stays = round((from.have[basis] ?? 0) - shifted);
    return this.update('Split shopping allocation', (st) => {
      const oldHave = { ...from.have }; if (stays) oldHave[basis] = stays; else delete oldHave[basis];
      st.lines[id] = { ...clone(from), key: id, storeId, productId, portions: [clone(part)], have: shifted ? { [basis]: shifted } : {}, priceScope: id };
      st.lines[k] = { ...st.lines[k], portions: clone(kept), have: oldHave, priceScope: newId() };
    });
  }
  _struck(st, keys, at) {
    const rows = [...keys].map((k) => st.lines[k]).filter((l) => l && !l.checked && !l.trashed && !allHave(l));
    for (const row of rows) {
      if (row.aisle !== 'Other' && st.aisleRank[row.aisle] == null) st.aisleRank[row.aisle] = at;
      const count = needed(row).find((n) => n.unit === 'EACH')?.amount;
      const stock = st.pantry[row.ingredientKey];
      const debit = count != null && stock != null ? Math.min(count, stock) : 0;
      if (stock != null) st.pantry[row.ingredientKey] = round(stock - debit);
      st.lines[row.key] = { ...row, checked: true, previousBought: st.dates[row.key] ?? null, pantryDebit: debit };
      st.dates[row.key] = at;
    }
    return st;
  }
  strike(k, at) { return this.strikeAll([k], at); }
  strikeAll(keys, at) { return this.update('Check off', (st) => this._struck(st, keys, at)); }
  unstrike(k) {
    const r = this.state.lines[k];
    if (!r || !r.checked || r.trashed) return false;
    return this.update('Uncheck', (st) => {
      if (r.previousBought != null) st.dates[k] = r.previousBought; else delete st.dates[k];
      if (st.pantry[r.ingredientKey] != null) st.pantry[r.ingredientKey] = round(st.pantry[r.ingredientKey] + r.pantryDebit);
      st.lines[k] = { ...st.lines[k], checked: false, previousBought: null, pantryDebit: 0 };
    });
  }
  /** Check off from the camera: a new barcode is remembered for this item; one already linked elsewhere is refused. */
  scan(k, code, at) {
    const line = this.state.lines[k];
    if (!line || line.trashed || line.checked || allHave(line)) return false;
    const current = code ? this.state.codes[code] : null;
    if (current && current.key !== k) return false;
    return this.update('Scan / check off', (st) => { this._struck(st, [k], at); if (code && !current) st.codes[code] = { key: k, verified: false }; });
  }
  trash(keys) { return this._edit('Move to trash', keys, (l) => ({ ...l, trashed: true })); }
  restore(keys) { return this._edit('Restore', keys, (l) => ({ ...l, trashed: false })); }
  emptyTrash() {
    for (const [k, l] of Object.entries(this.state.lines)) if (l.trashed) delete this.state.lines[k];
    this.undoStack = []; this.save(this.state);
  }
  startNextTrip() { return this.trash(Object.values(this.state.lines).filter((l) => l.checked && !l.trashed).map((l) => l.key)); }
  clearCodeMappings() { return this.update('Clear barcode mappings', (st) => { st.codes = {}; }); }
  staple(keys) { return this._edit('Mark as staple', keys, (l) => ({ ...l, staple: true })); }
  unStaple(keys) { return this._edit('Remove staple', keys, (l) => ({ ...l, staple: false })); }
  move(keys, aisle) {
    const to = aisle.trim().slice(0, 45);
    const live = [...keys].filter((k) => this.state.lines[k] && !this.state.lines[k].trashed);
    if (!to || !live.length) return false;
    return this.update('Move aisle', (st) => { for (const k of live) { const l = st.lines[k]; if (l.aisle !== to) { l.previousAisle = l.aisle; l.aisle = to; } st.learnedAisles[k] = to; } });
  }
  restoreAisle(k) {
    const row = this.state.lines[k];
    if (!row || row.trashed || !row.previousAisle) return false;
    return this.update('Restore aisle', (st) => { st.lines[k] = { ...st.lines[k], aisle: row.previousAisle, previousAisle: null }; st.learnedAisles[k] = row.previousAisle; });
  }
  override(k, unit) { return this._edit('Change displayed unit', [k], (l) => { if (l.portions.some((p) => UnitSize[p.unit].basis === UnitSize[unit].basis)) l.preferred[UnitSize[unit].basis] = unit; }); }
  replace(k, basis, amount, unit) {
    if (!(amount > 0) || amount > 1000000 || UnitSize[unit].basis !== basis) return false;
    return this._edit('Change quantity', [k], (l) => {
      const inGroup = (p) => UnitSize[p.unit].basis === basis && !p.mealOrigin?.unmeasured;
      const group = l.portions.filter(inGroup);
      if (!group.length) return;
      const before = group.reduce((a, p) => a + p.base, 0), wanted = amount * UnitSize[unit].factor;
      let unassigned = wanted;
      const scaled = group.map((p, i) => { const base = i === group.length - 1 ? round(unassigned) : round(p.base * wanted / before); unassigned -= base; return { ...p, base }; });
      l.portions = [...l.portions.filter((p) => UnitSize[p.unit].basis !== basis), ...scaled];
      l.preferred[basis] = unit;
    });
  }
  /** Renames a grocery. Ordinary rows move to the new name's key so later adds merge into it. */
  rename(k, name) {
    const row = this.state.lines[k];
    if (!row || row.trashed) return false;
    const label = name.trim().slice(0, 180), next = N.key(label);
    if (!next || label === row.label) return false;
    const ordinary = row.key === row.ingredientKey;
    if (!ordinary || next === k) return this._edit('Rename', [k], (l) => ({ ...l, label, ingredientKey: ordinary ? l.ingredientKey : next }));
    const other = this.state.lines[next];
    // Never silently overwrite or merge with another row the shopper can still see.
    if (other && !other.trashed) return false;
    return this.update('Rename', (st) => {
      st.lines[next] = { ...st.lines[k], key: next, label, ingredientKey: next, staple: row.staple || !!other?.staple };
      delete st.lines[k];
      if (st.dates[k] != null) { st.dates[next] = st.dates[k]; delete st.dates[k]; }
    });
  }
  removeSource(source) {
    if (source === 'Manual' || source === 'Manual correction') return false;
    return this._edit('Remove import', Object.keys(this.state.lines), (l) => {
      if (l.trashed || l.checked) return;
      const kept = l.portions.filter((p) => p.source !== source);
      return kept.length ? { ...l, portions: kept } : { ...l, trashed: true };
    });
  }
  split(k, portionId, correctedName) {
    const row = this.state.lines[k];
    if (!row || row.checked || row.trashed) return false;
    const p = row.portions.find((x) => x.id === portionId), next = N.key(correctedName);
    if (!p || !next || next === k || correctedName.length > 180 || this.state.lines[next]?.trashed) return false;
    return this.update('Split / rename', (st) => {
      const dst = st.lines[next] ?? Line(next, correctedName.trim(), st.learnedAisles[next] ?? row.aisle);
      const rest = st.lines[k].portions.filter((x) => x.id !== portionId);
      st.lines[k] = rest.length ? { ...st.lines[k], portions: rest } : { ...st.lines[k], trashed: true };
      st.lines[next] = { ...dst, checked: false, portions: [...(dst.checked ? [] : dst.portions), clone(p)] };
    });
  }
  setPantry(k, value) {
    const line = this.state.lines[k];
    if (!line || !(value >= 0) || value > 1000000) return false;
    return this.update('Update pantry', (st) => { st.pantry[line.ingredientKey] = value; });
  }
  removeMealIngredient(id) {
    return this.update('Remove recipe ingredient', (st) => {
      for (const [k, l] of Object.entries(st.lines)) {
        if (l.checked || l.trashed || !l.portions.some((p) => p.id === id && p.mealOrigin)) continue;
        const kept = l.portions.filter((p) => p.id !== id);
        st.lines[k] = kept.length ? { ...l, portions: kept } : { ...l, trashed: true };
      }
    });
  }
}
