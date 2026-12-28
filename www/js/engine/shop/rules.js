// Port of shop/Smart.kt, Suggest.kt, PlannerRules.estimate/totals, BrowserProductText.kt and ProductCapture helpers.
import * as N from './names.js';
import { UnitSize, pretty } from './names.js';
import * as C from './core.js';

export const money = (cents) => '$' + (cents / 100).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export function productCode(raw) {
  const s = (raw ?? '').trim();
  if (![8, 12, 13, 14].includes(s.length) || !/^\d+$/.test(s) || /^0+$/.test(s)) return null;
  const sum = [...s].reverse().reduce((a, c, i) => a + Number(c) * (i % 2 === 0 ? 1 : 3), 0);
  return sum % 10 === 0 ? s.padStart(14, '0') : null;
}
const skip = /\b(total|subtotal|tax|visa|mastercard|amex|cash|card|debit|credit|change|balance|loyalty|tender|receipt|phone|account|coupon|discount|savings|approved|auth|register|member|signature)\b/i;
export function receiptLines(text) {
  return String(text).split('\n').map((line) => {
    if (skip.test(line) || /\b\d{15,}\b/.test(line)) return null;
    const m = /^(.+?)\s+[$]?\s*(\d{1,5})[.](\d{2})\s*[A-Z]?\s*$/.exec(line.trim());
    if (!m) return null;
    const codes = [...new Set((m[1].match(/\b\d{8,14}\b/g) ?? []).map(productCode).filter(Boolean))];
    const name = m[1].replace(/\b\d{8,14}\b/g, '').trim();
    if (name.length < 2 || name.length > 100 || !/\p{L}/u.test(name)) return null;
    const cents = Number(m[2]) * 100 + Number(m[3]);
    return cents > 0 ? { name, cents, code: codes.length === 1 ? codes[0] : null } : null;
  }).filter(Boolean).slice(0, 100);
}
/** Puts text pieces with positions back into printed rows, so a price stays on the line with its item. */
export function rowsFromPieces(pieces) {
  const rows = [];
  for (const p of [...pieces].sort((a, b) => (a.top + a.bottom) - (b.top + b.bottom))) {
    const mid = (p.top + p.bottom) / 2;
    const row = rows.find((r) => Math.abs(r.mid - mid) < (p.bottom - p.top) * 0.6);
    if (row) row.parts.push(p); else rows.push({ mid, parts: [p] });
  }
  return rows.map((r) => r.parts.sort((a, b) => a.left - b.left).map((p) => p.text).join(' ')).join('\n');
}
/** Exact names win: no fuzzy first-scan guesses when two items are plausible. */
export function labelCandidate(text, keys) {
  const found = [...new Set(String(text).split('\n').map(N.key).filter((k) => keys.includes(k)))];
  if (found.length) return found.length === 1 ? found[0] : null;
  const whole = ` ${N.key(text)} `;
  const inside = keys.filter((k) => k.length >= 3 && whole.includes(` ${k} `));
  return inside.length === 1 ? inside[0] : null;
}
export function readPackageSize(label) {
  const all = [...new Set((String(label).match(/\b\d{1,4}(?:[.,]\d{1,2})?\s*(?:fl\.?\s?oz|oz|lbs?|ml|kg|g|liters?|l|ct|count)\b/gi) ?? []).map((s) => s.trim()))];
  return all.length === 1 ? all[0] : null;
}
export async function receiptFingerprint(parsed, store, date, manual) {
  const norm = (v) => v.trim().toLowerCase().replace(/\s+/g, ' ');
  const source = parsed.some((l) => l.name.trim()) ? parsed.map((l) => `${norm(l.name)}:${l.cents}:${l.code ?? ''}`) : manual.map(([n, c]) => `${norm(n)}:${c}:`);
  const day = date ? new Date(date).toLocaleDateString('en-CA') : '';
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${norm(store ?? '')}\n${day}\n` + source.sort().join('\n')));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

// ---- suggestions --------------------------------------------------------------------------------------------------
const common = ['Milk', 'Eggs', 'Bread', 'Bananas', 'Butter', 'Cheese', 'Chicken', 'Apples', 'Tomatoes', 'Onions', 'Lettuce', 'Potatoes', 'Coffee', 'Rice', 'Pasta', 'Yogurt', 'Carrots', 'Ground beef', 'Orange juice', 'Cereal', 'Sugar', 'Flour', 'Olive oil', 'Salt', 'Garlic', 'Lemons', 'Avocados', 'Strawberries', 'Spinach', 'Bacon', 'Tortillas', 'Peanut butter', 'Jelly', 'Frozen pizza', 'Ice cream', 'Paper towels', 'Toilet paper', 'Dish soap', 'Laundry detergent', 'Toothpaste'];
export const upFirst = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s);
const onList = (st) => new Set(Object.values(st.lines).filter((l) => !l.trashed && !l.checked).map((l) => N.key(l.label)));
export function suggest(st, query, limit = 8) {
  const q = query.trim().toLowerCase(), taken = onList(st);
  const history = Object.values(st.lines).sort((a, b) => (Number(b.staple) - Number(a.staple)) || ((st.dates[b.key] ?? 0) - (st.dates[a.key] ?? 0))).map((l) => upFirst(l.label));
  // With nothing typed only the shopper's own items are offered; guesses would be noise.
  const pool = q ? [...history, ...common] : history;
  const seen = new Set();
  return pool.filter((label) => {
    const k = N.key(label), low = label.toLowerCase();
    if (!k || taken.has(k) || seen.has(k) || !(!q || low.startsWith(q) || low.includes(' ' + q))) return false;
    seen.add(k); return true;
  }).slice(0, limit);
}
export function missingStaples(st) {
  const taken = onList(st), seen = new Set();
  return Object.values(st.lines).filter((l) => l.staple && !taken.has(N.key(l.label)))
    .filter((l) => (seen.has(N.key(l.label)) ? false : seen.add(N.key(l.label))))
    .sort((a, b) => a.label.toLowerCase().localeCompare(b.label.toLowerCase()));
}
export function shareText(lines) {
  const groups = new Map();
  for (const l of lines.filter((x) => !x.trashed && !x.checked && !C.allHave(x))) { if (!groups.has(l.aisle)) groups.set(l.aisle, []); groups.get(l.aisle).push(l); }
  return 'Grocery list\n' + [...groups].map(([aisle, items]) => `\n${aisle}\n` + items.map((r) => {
    const q = C.needed(r).map((t) => (t.unit === 'EACH' ? pretty(t.amount) : C.totalText(t))).join(' + ');
    return '• ' + upFirst(r.label) + (!q || q === '1' ? '' : ` (${q})`);
  }).join('\n')).join('\n');
}

// ---- prices -------------------------------------------------------------------------------------------------------
const clean = (s) => (s ?? '').toLowerCase().trim().replace(/\s+/g, ' ');
const scale = (cents, target, source) => (source > 0 ? Math.round(cents * target / source) : null);
const base = (t) => t.amount * UnitSize[t.unit].factor;
function priceOffer(remaining, q, label) {
  if (q.cents == null) return { components: [], needed: remaining.length };
  const single = remaining.length === 1 ? remaining[0] : null;
  const component = (t, cents, extra = {}) => ({ total: t, cents, source: label, at: q.at, ...extra });
  if (q.basis === 'LINE') {
    // A fixed line quote is tied to the requirements when it was accepted; no pro-rating is invented.
    if (q.qty != null && q.unit && (!single || UnitSize[q.unit].basis !== UnitSize[single.unit].basis || Math.abs(q.qty * UnitSize[q.unit].factor - base(single)) > 1e-6)) return { components: [], needed: remaining.length };
    if (single) return { components: [component(single, q.cents)], needed: 1 };
    return remaining.length ? { components: [component(remaining[0], q.cents)], needed: 1 } : { components: [], needed: 0 };
  }
  const u = q.basis === 'PACKAGE' ? 'PACK' : q.unit;
  const components = remaining.map((t) => (!u || UnitSize[u].basis !== UnitSize[t.unit].basis ? null
    : component(t, scale(q.cents, base(t), UnitSize[u].factor), { sourceQty: 1, sourceUnit: u, sourceCents: q.cents }))).filter(Boolean);
  return { components, needed: remaining.length };
}
/** quotes: {manual, browser}. receipts are the older per-item price observations. */
export function estimate(row, { stores, products, purchases, receipts, quotes = {} }) {
  const remaining = C.needed(row);
  if (!remaining.length || row.trashed) return { components: [], needed: 0 };
  if (quotes.manual?.cents != null) return priceOffer(remaining, quotes.manual, 'Plan price');
  if (quotes.browser?.cents != null) return priceOffer(remaining, quotes.browser, 'Browser · ' + (stores.find((s) => s.id === quotes.browser.storeId)?.name ?? 'website'));
  const product = products.find((p) => p.id === row.productId);
  const assigned = stores.find((s) => s.id === row.storeId);
  const plain = !row.portions.some((p) => p.mealOrigin && (p.mealOrigin.variant || p.mealOrigin.packageLabel));
  const matches = [];
  for (const batch of purchases) {
    const st = stores.find((s) => s.id === batch.storeId);
    const source = st ? [st.name, st.address].filter(Boolean).join(' · ') : batch.store;
    const preferred = !!assigned && (batch.storeId === assigned.id || (!batch.storeId && clean(batch.store) === clean(assigned.name) && !assigned.address?.trim()));
    for (const e of batch.lines) {
      const sameProduct = (e.productId && e.productId === row.productId) || (product?.code && product.code === e.code);
      const sameSize = !product?.size || !e.size || clean(product.size) === clean(e.size);
      if (e.quantity == null || !e.unit || !sameSize || (row.productId ? !sameProduct : !(e.ingredientKey === row.ingredientKey && plain))) continue;
      matches.push({ e, store: source, preferred, at: batch.date, recorded: batch.receivedAt });
    }
  }
  for (const r of receipts) {
    // Older records defaulted a blank quantity to 1; that default is never passed off as a real unit price.
    if (r.key !== row.ingredientKey || !plain || r.quantity === 1 || (row.productId && !(product?.code && r.code === product.code))) continue;
    matches.push({ e: { unit: r.unit, quantity: r.quantity, cents: r.cents }, store: r.store, preferred: !!assigned && !assigned.address?.trim() && clean(r.store) === clean(assigned.name), at: r.time, recorded: r.time });
  }
  const components = remaining.map((t) => {
    const best = matches.filter((m) => UnitSize[m.e.unit].basis === UnitSize[t.unit].basis && (UnitSize[t.unit].basis !== 'PACKAGE' || row.productId))
      .sort((a, b) => (Number(b.preferred) - Number(a.preferred)) || ((b.at ?? b.recorded) - (a.at ?? a.recorded)) || (b.recorded - a.recorded))[0];
    if (!best) return null;
    const cents = scale(best.e.cents, base(t), best.e.quantity * UnitSize[best.e.unit].factor);
    return cents == null ? null : { total: t, cents, source: best.store ?? 'Receipt · store unknown', at: best.at, fromOtherStore: !!assigned && !best.preferred, sourceQty: best.e.quantity, sourceUnit: best.e.unit, sourceCents: best.e.cents };
  }).filter(Boolean);
  return { components, needed: remaining.length };
}
export const priceCents = (p) => p.components.reduce((a, c) => a + c.cents, 0);
export const isPriced = (p) => p.needed > 0 && p.components.length === p.needed;
export function totals(lines, prices) {
  const included = lines.filter((l) => !l.trashed && !C.allHave(l)), rest = included.filter((l) => !l.checked);
  const cost = (rs) => rs.reduce((a, r) => a + (prices[r.key] ? priceCents(prices[r.key]) : 0), 0);
  const count = (rs) => rs.filter((r) => prices[r.key] && isPriced(prices[r.key])).length;
  return { cost: cost(included), priced: count(included), lines: included.length, remainingCost: cost(rest), remainingPriced: count(rest), remainingLines: rest.length };
}
export function unitPrice(c, unit) {
  if (!c.sourceUnit || UnitSize[c.sourceUnit].basis !== UnitSize[unit].basis || c.sourceCents == null) return null;
  return scale(c.sourceCents, UnitSize[unit].factor, c.sourceQty * UnitSize[c.sourceUnit].factor);
}

// ---- links --------------------------------------------------------------------------------------------------------
export function website(value) {
  const s = (value ?? '').trim();
  if (!s || s.length > 2048 || /[\s\\]/.test(s)) return null;
  try {
    const u = new URL(s.includes('://') ? s : 'https://' + s);
    return ['https:', 'http:'].includes(u.protocol) && u.hostname.includes('.') && !u.username && !u.password ? u.href : null;
  } catch { return null; }
}
export function dial(phone) { const n = (phone ?? '').trim(); return n.length >= 3 && n.length <= 45 && /^[\d+ \-().]+$/.test(n) ? 'tel:' + n.replace(/ /g, '') : null; }
export function directions(store) {
  const q = store.mapLocation?.trim() || (store.address?.trim() ? `${store.name} ${store.address.trim()}` : '');
  return q ? 'https://maps.apple.com/?q=' + encodeURIComponent(q) : null;
}

// ---- store pages --------------------------------------------------------------------------------------------------
const chrome = /^(?:current(?:\s+price)?|price|was|now|add(?: to (?:cart|list))?|pickup|delivery|shipping|out of stock|sponsored|overall pick|online price|price when purchased online|(?:free )?\d+[- ]day returns|save(?:\s+now)?|\d+ reviews?)$/i;
const unitOnly = /^\d+(?:\.\d+)?\s*(?:¢|cents?)\s*[/a-z ]*$/i;
const squash = (s) => s.replace(/\s+/g, ' ').trim();
export function validName(s) {
  const t = squash(s), low = t.toLowerCase();
  return /\p{L}/u.test(t) && !chrome.test(t) && !unitOnly.test(t) && !t.startsWith('$') && !low.startsWith('current price') && !low.startsWith('price when purchased');
}
export const listLines = (raw) => String(raw).split(/[\n;]+/).map((s) => s.trim()).filter(validName).map(N.item).filter(Boolean);
function amounts(texts) {
  return [...new Set(texts.flatMap((text) => {
    if (/(?:\/|\bper\s+)(?:lb|oz|g|kg|ml|unit|pack|each)\b/i.test(text) || /\b(?:was|save|discount|coupon|membership)\b/i.test(text)) return [];
    return [...squash(text).matchAll(/\$\s*(\d{1,6})(?:\s*\.\s*(\d{2})\b|\s+(\d{2})(?![\d.])(?=\s|$))?(?![\d.])/g)].map((m) => {
      const cents = m[2] ?? m[3] ?? '';
      // A bare multi-digit figure may be split retailer markup with no decimal point.
      return !cents && m[1].length > 2 ? null : `${Number(m[1])}.${cents || '00'}`;
    }).filter(Boolean);
  }))];
}
/** A first guess at name, package size and price from the words picked on a store page. */
export function productDraft(text) {
  const rows = String(text).split('\n').map(squash).filter(Boolean).slice(0, 30);
  const rawName = rows.map((r) => r.split('$')[0].trim().replace(/[·–—:]+$/, '')).find(validName) ?? '';
  const pack = /(?:,\s*|\s+|\()((?:\d{1,5}(?:\.\d{1,3})?)\s*(?:fl\.?\s*oz|lbs?\.?|pounds?|oz\.?|ounces?|kg|g|grams?|ml|l|ct|count|packs?))\)?\s*$/i.exec(rawName);
  const name = pack ? rawName.slice(0, pack.index).trim().replace(/,$/, '') : rawName;
  const explicit = amounts(rows), combined = amounts([rows.join(' ')]);
  const one = (a) => (a.length === 1 ? a[0] : null);
  const price = (explicit.length > 1 ? null : explicit.some((p) => !p.endsWith('.00')) ? one(explicit) : combined.length ? one(combined) : one(explicit)) ?? '';
  return { name: name.slice(0, 160), packageSize: pack?.[1]?.trim() ?? '', price };
}
