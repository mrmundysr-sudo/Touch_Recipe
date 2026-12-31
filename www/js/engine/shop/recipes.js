// Port of shop/RecipeShopping.kt and MealImport.apply: the bridge between recipes, the meal plan and the shopping list.
// Every ingredient remembers the recipe it came from, so adding twice does nothing, changed servings replace the old amount,
// and a dish taken off the plan takes its ingredients with it.
import * as N from './names.js';
import { UnitSize, round } from './names.js';
import { Line } from './core.js';
import { nameUuid } from './md5.js';
import { parse, displayName } from '../grocery.js';
import { factor as qFactor } from '../quantity.js';
import { Family } from '../units.js';
import { dayLabel } from '../planner.js';
import { MealSlot } from '../meals.js';

export const DIRECT = 'recipe';
const WEEK = 'week:';
export const weekPlan = (week) => WEEK + week;

const trailing = /\s*\b(to taste|for serving|for garnish|for the pan|for greasing|as needed|optional|plus more|or more)\b.*$/i;
const water = /^((cold|hot|warm|boiling|iced?|lukewarm|tap)\s+)?water$/i;
const containers = new Set(['can', 'jar', 'bottle', 'bag', 'box', 'package', 'packet', 'pkg', 'carton']);
const vague = new Set(['pinch', 'dash', 'handful']);
const hex = (s) => { let h = 0; for (let i = 0; i < s.length; i++) h = (Math.imul(h, 31) + s.charCodeAt(i)) | 0; return (h >>> 0).toString(16); };

function amount(q, unit, countWord, note) {
  const none = { quantity: 1, unit: 'EACH', pack: '', unmeasured: true };
  if (q == null || !(q > 0) || vague.has(countWord)) return none;
  let value = q, size = 'EACH';
  if (unit) {
    const map = { tsp: 'TSP', tbsp: 'TBSP', cup: 'CUP', ml: 'ML', l: 'L', oz: 'OZ', lb: 'LB', g: 'G', kg: 'KG' };
    const times = { 'fl oz': ['TBSP', 2], pint: ['CUP', 2], quart: ['CUP', 4], gallon: ['CUP', 16] };
    if (map[unit.name]) size = map[unit.name];
    else if (times[unit.name]) { size = times[unit.name][0]; value *= times[unit.name][1]; }
    else if (unit.family !== Family.COUNT) return none;
  }
  const pack = unit ? '' : containers.has(countWord) ? [note, countWord].filter((x) => x.trim()).join(' ') : countWord;
  const rounded = round(value, 4);
  if (!(rounded > 0) || rounded > 1000000) return none;
  return { quantity: rounded, unit: size, pack: pack.slice(0, 50), unmeasured: false };
}

/** Recipe lines as shopping contributions. `only` limits them to the ingredient ids picked. */
export function contributions(recipe, servings, only, planId, mealId, mealName) {
  const factor = qFactor(recipe.servings, servings ?? recipe.servings);
  const served = String(servings ?? recipe.servings ?? 1);
  const title = (recipe.title.trim() || 'Untitled recipe').slice(0, 160);
  return recipe.ingredients.map((ing, index) => {
    if (ing.header || !ing.text.trim() || (only && !only.has(ing.id))) return null;
    const parsed = parse(ing.text);
    const note = /\(([^)]*)\)/.exec(parsed.name)?.[1]?.trim() ?? '';
    const name = displayName(parsed.name).replace(trailing, '').trim().replace(/^[,;-]+|[,;-]+$/g, '').slice(0, 120);
    if (!N.key(name) || water.test(name)) return null;
    const a = amount(parsed.quantity != null ? parsed.quantity * factor : null, parsed.unit, parsed.unitText, note);
    const ingredientId = `i${index}-${hex(ing.text)}`;
    const origin = {
      planId, mealId, mealName, recipeId: recipe.id, recipeSlotId: recipe.id, recipeName: title, servings: served, ingredientId,
      signature: [title, mealName, served, name, String(a.quantity), a.unit, a.pack, a.unmeasured].join('|'), variant: '', packageLabel: a.pack, unmeasured: a.unmeasured,
    };
    const input = { raw: name, quantity: a.quantity, unit: a.unit, original: ing.text.slice(0, 250) };
    return {
      input, origin,
      id: 'meal:' + nameUuid([planId, mealId, origin.recipeSlotId, ingredientId].join('\u0000')),
      get label() { return [name, '', a.pack].filter((x) => x.trim()).join(' · '); },
      get key() { return N.key(this.label); },
      source: `${mealName} · ${title} (${served} servings)`,
    };
  }).filter(Boolean);
}

/** MealImport.apply: puts contributions on the list, replacing earlier versions of the same ones. */
function applyContributions(st, input) {
  const rows = st.lines;
  for (const c of input) {
    const current = Object.values(rows).find((r) => r.portions.some((p) => p.id === c.id));
    const previous = current?.portions.find((p) => p.id === c.id);
    if (previous?.mealOrigin?.signature === c.origin.signature) continue;
    if (current?.checked || current?.trashed) continue;
    const ingredient = N.key(c.input.raw);
    const same = current && previous && N.key(previous.raw) === ingredient && previous.mealOrigin?.variant === c.origin.variant && previous.mealOrigin?.packageLabel === c.origin.packageLabel ? current.key : null;
    const dest = same
      ?? Object.values(rows).find((r) => !r.checked && !r.trashed && (r.ingredientKey === ingredient || r.ingredientKey === c.key) && !r.storeId && !r.productId && N.key(r.label) === c.key)?.key
      ?? (rows[c.key] ? c.id : c.key);
    if (current && current.key !== dest) {
      const kept = current.portions.filter((p) => p.id !== c.id);
      if (kept.length) rows[current.key] = { ...current, portions: kept }; else delete rows[current.key];
    }
    const dst = rows[dest] ?? Line(dest, c.label, st.learnedAisles[dest] ?? st.learnedAisles[c.key] ?? N.aisle(c.key, c.label), { ingredientKey: ingredient });
    const portion = { id: c.id, source: c.source, raw: c.input.raw, original: c.input.original, base: round(c.input.quantity * UnitSize[c.input.unit].factor), unit: c.input.unit, mealOrigin: c.origin };
    rows[dest] = { ...dst, portions: [...dst.portions.filter((p) => p.id !== c.id), portion] };
  }
}

const open = (l) => !l.checked && !l.trashed;
/** Removes contributions matched by `drop` from rows still waiting to be bought. */
function without(st, drop) {
  for (const [k, row] of Object.entries(st.lines)) {
    const kept = open(row) ? row.portions.filter((p) => !drop(p)) : row.portions;
    if (kept.length === row.portions.length) continue;
    if (kept.length) st.lines[k] = { ...row, portions: kept };
    // Nothing left: keep the row only if it remembers something worth keeping.
    else if (row.staple || st.dates[k] != null) st.lines[k] = { ...row, portions: [], trashed: true };
    else delete st.lines[k];
  }
}
/** Asking to add something that was deleted or finished on an earlier trip brings its row back. */
function revive(st, input) {
  const ids = new Set(input.map((c) => c.id)), keys = new Set(input.map((c) => c.key));
  for (const [k, row] of Object.entries(st.lines)) {
    if (!row.trashed) continue;
    if (keys.has(k) && !row.storeId && !row.productId) st.lines[k] = { ...row, trashed: false, checked: false, portions: [], previousBought: null, have: {}, pantryDebit: 0 };
    else st.lines[k] = { ...row, portions: row.portions.filter((p) => !ids.has(p.id)) };
  }
}
function apply(core, label, input, stale) {
  const before = core.state;
  const old = new Map(Object.values(before.lines).filter((l) => !l.trashed).flatMap((l) => l.portions.map((p) => [p.id, p])));
  const bought = new Set(Object.values(before.lines).filter((l) => l.checked && !l.trashed).flatMap((l) => l.portions.map((p) => p.id)));
  const ids = new Set(input.map((c) => c.id));
  const removed = Object.values(before.lines).filter(open).reduce((n, l) => n + l.portions.filter((p) => stale(p) && !ids.has(p.id)).length, 0);
  core.update(label, (st) => { without(st, (p) => stale(p) && !ids.has(p.id)); revive(st, input); applyContributions(st, input); });
  const added = input.filter((c) => !bought.has(c.id) && old.get(c.id)?.mealOrigin?.signature !== c.origin.signature).length;
  return { added, alreadyBought: input.filter((c) => bought.has(c.id)).length, removed };
}

/** "Add to Grocery List" on a recipe. */
export function add(core, recipe, servings, only = null) {
  // What the week's meal plan already put on the list is not added a second time.
  const planned = new Set(Object.values(core.state.lines).filter((l) => !l.trashed).flatMap((l) => l.portions)
    .filter((p) => p.mealOrigin && p.mealOrigin.planId.startsWith(WEEK) && p.mealOrigin.recipeId === recipe.id).map((p) => p.mealOrigin.ingredientId));
  const input = contributions(recipe, servings, only, DIRECT, recipe.id, 'Recipe').filter((c) => !planned.has(c.origin.ingredientId));
  return apply(core, 'Add ' + (recipe.title.trim() || 'recipe'), input, () => false);
}

/** Makes the list match the dishes planned for `week`. meals: [{date, slot, recipe, servings}]. */
export function syncWeek(core, week, meals) {
  const plan = weekPlan(week), seen = new Map();
  const input = meals.flatMap((m) => {
    const slot = m.slot ?? 'DINNER';
    const meal = slot === 'DINNER' ? m.date : `${m.date}.${slot.toLowerCase()}`;
    const n = (seen.get(meal + '/' + m.recipe.id) ?? 0) + 1;
    seen.set(meal + '/' + m.recipe.id, n);
    const day = dayLabel(m.date);
    return contributions(m.recipe, m.servings, null, plan, n === 1 ? meal : `${meal}.${n}`, slot === 'DINNER' ? day : `${day} ${MealSlot[slot].toLowerCase()}`);
  });
  const recipes = new Set(input.map((c) => c.origin.recipeId));
  return apply(core, 'Add planned meals', input, (p) => !!p.mealOrigin && (p.mealOrigin.planId === plan || (p.mealOrigin.planId === DIRECT && recipes.has(p.mealOrigin.recipeId))));
}

/** A weekly list from an earlier Touch Recipe version (or an old backup): items still to buy move over, merged by name. */
export function importLegacy(core, items) {
  const input = items.filter((i) => !i.checked).map((i) => {
    const text = `${(i.quantityText ?? '').split(' + ')[0]} ${i.name}`.trim();
    const parsed = parse(text);
    const a = amount(parsed.quantity, parsed.unit, parsed.unitText, '');
    const name = i.name.trim().slice(0, 120);
    return N.key(name) ? { raw: name, quantity: a.quantity, unit: a.unit, original: text.slice(0, 250) } : null;
  }).filter(Boolean);
  if (input.length) core.add(input, 'Earlier weekly list');
  return input.length;
}
