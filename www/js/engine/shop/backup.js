// The Android shopping backup (shopping.json, "touch-grocery-backup" v1): the same tables and the same JSON, both ways.
export const FORMAT = 'touch-grocery-backup';
export const PLANNER_KINDS = ['store', 'product', 'manual', 'browser', 'purchase', 'settings'];
export const emptyPlanner = () => Object.fromEntries(PLANNER_KINDS.map((k) => [k, {}]));

// Android reads a JSON null as the text "null", so absent values are left out, as its own writer does.
const json = (v) => JSON.stringify(v, (_, x) => (x === null || x === undefined ? undefined : x));
const strMap = (o) => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, String(v)]));
const numMap = (o) => Object.fromEntries(Object.entries(o ?? {}).map(([k, v]) => [k, Number(v)]));
const num = (v, d = 0) => { const n = Number(v); return Number.isFinite(n) ? n : d; };

export function write({ list, planner, budgetCents, coupons }) {
  const item = Object.entries(list.lines).map(([k, r]) => ({ k, trashed: r.trashed ? '1' : '0', body: json({
    label: r.label, aisle: r.aisle, staple: r.staple, checked: r.checked, pref: r.preferred, previousBought: r.previousBought, pantryDebit: String(r.pantryDebit),
    previousAisle: r.previousAisle, ingredientKey: r.ingredientKey, storeId: r.storeId, productId: r.productId, priceScope: r.priceScope, have: strMap(r.have),
    parts: r.portions.map((p) => ({ id: p.id, src: p.source, raw: p.raw, original: p.original, base: String(p.base), unit: p.unit, mealOrigin: p.mealOrigin })),
  }) }));
  const receipt = list.receipts.map((r, i) => ({ seq: String(i), body: json({ key: r.key, store: r.store, cents: r.cents, qty: String(r.quantity), unit: r.unit, time: r.time, code: r.code ?? '' }) }));
  const meta = Object.entries({ dates: list.dates, aisles: list.learnedAisles, rank: list.aisleRank, codes: list.codes, pantry: strMap(list.pantry) })
    .map(([k, v]) => ({ k, body: json(v) }));
  const rows = PLANNER_KINDS.flatMap((kind) => Object.entries(planner[kind] ?? {}).map(([k, body]) => ({ kind, k, body: json(body) })));
  return JSON.stringify({ format: FORMAT, version: 1, budgetCents: budgetCents ?? 0, item, receipt, meta, planner: rows, coupons: coupons ?? [] });
}

const UNITS = ['EACH', 'CUP', 'TBSP', 'TSP', 'OZ', 'LB', 'G', 'KG', 'ML', 'L', 'PACK'];
const COUPON_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const unit = (u) => { if (!UNITS.includes(u)) throw new Error('unit'); return u; };
const need = (v) => { if (v === undefined || v === null) throw new Error('missing'); return v; };

/** Reads the whole file before anything is replaced; a damaged one throws and changes nothing. */
export function read(text) {
  let root; try { root = JSON.parse(text); } catch { root = null; }
  if (!root || root.format !== FORMAT || root.version !== 1) throw new Error('This isn’t a shopping-list backup file.');
  try {
    const lines = {};
    for (const row of need(root.item)) {
      const o = JSON.parse(row.body), k = String(need(row.k));
      lines[k] = {
        key: k, label: String(need(o.label)), aisle: String(need(o.aisle)), staple: !!o.staple, checked: !!o.checked, trashed: String(row.trashed) === '1',
        portions: need(o.parts).map((p) => ({ id: String(need(p.id)), source: String(need(p.src)), raw: String(need(p.raw)), original: String(need(p.original)), base: num(p.base), unit: unit(p.unit), mealOrigin: p.mealOrigin ?? null })),
        preferred: o.pref ?? {}, previousBought: o.previousBought ?? null, pantryDebit: num(o.pantryDebit), previousAisle: o.previousAisle || null,
        ingredientKey: o.ingredientKey ?? k, storeId: o.storeId || null, productId: o.productId || null, have: numMap(o.have), priceScope: o.priceScope ?? k,
      };
    }
    const meta = Object.fromEntries(need(root.meta).map((m) => [m.k, JSON.parse(m.body)]));
    const receipts = [...need(root.receipt)].sort((a, b) => num(a.seq) - num(b.seq)).map((row) => {
      const o = JSON.parse(row.body);
      return { key: o.key, store: o.store, cents: num(o.cents), quantity: num(o.qty, 1), unit: unit(o.unit), time: num(o.time), code: o.code || null };
    });
    const planner = emptyPlanner();
    for (const row of need(root.planner)) if (PLANNER_KINDS.includes(row.kind)) planner[row.kind][String(need(row.k))] = JSON.parse(row.body);
    const coupons = need(root.coupons).map((c) => { if (!COUPON_ID.test(c.id)) throw new Error('coupon'); return c; });
    return {
      list: { lines, dates: numMap(meta.dates), learnedAisles: meta.aisles ?? {}, aisleRank: numMap(meta.rank), codes: meta.codes ?? {}, receipts, pantry: numMap(meta.pantry) },
      planner, budgetCents: num(root.budgetCents), coupons,
    };
  } catch { throw new Error('That shopping-list backup is damaged. Nothing was changed.'); }
}
