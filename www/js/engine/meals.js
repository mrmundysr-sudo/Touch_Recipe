// Port of core/planner/Meals.kt and Reminders.kt: planner rules with no storage or screen code.
import { idFor } from './categories.js';
import * as P from './planner.js';

export const MealSlot = { BREAKFAST: 'Breakfast', LUNCH: 'Lunch', DINNER: 'Dinner', SNACK: 'Snacks' };
export const SLOTS = Object.keys(MealSlot);
export const slotOf = (n) => (Object.hasOwn(MealSlot, n) ? n : 'DINNER');
export const Course = { MAIN: 'Main', SIDE: 'Side', STARTER: 'Starter', DESSERT: 'Dessert', DRINK: 'Drink', EXTRA: 'Extra' };

export const MealEntry = (o) => ({
  date: '', recipeId: '', servings: null, id: '', slot: 'DINNER', title: '', course: '', position: 0, cooked: false, leftover: false,
  ...Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined)),
});
/** A dinner saved by an earlier version (one per day, no id) keeps a stable id. */
export const withId = (m) => (m.id ? MealEntry(m) : MealEntry({ ...m, id: `d-${m.date}-${m.slot ?? 'DINNER'}-${m.recipeId ?? ''}` }));

const ids = (...names) => new Set(names.map(idFor));
const sides = ids('Side Dishes', 'Salad', 'Bread and Rolls', 'Sauces, Dressings and Condiments');
const desserts = ids('Desserts', 'Cakes and Cupcakes', 'Cookies and Bars', 'Pies and Tarts');
const breakfast = ids('Breakfast', 'Brunch');
const mains = ids('Main Dishes', 'Dinner', 'Lunch');

export function courseOf(r) {
  const c = r.categoryIds ?? [];
  if (c.includes(idFor('Main Dishes'))) return 'MAIN';
  if (c.some((x) => desserts.has(x))) return 'DESSERT';
  if (c.includes(idFor('Drinks'))) return 'DRINK';
  if (c.some((x) => sides.has(x))) return 'SIDE';
  if (c.includes(idFor('Appetizers'))) return 'STARTER';
  return 'MAIN';
}
const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
export const ordered = (entries) => [...entries].sort((a, b) =>
  cmp(a.date, b.date) || (SLOTS.indexOf(slotOf(a.slot)) - SLOTS.indexOf(slotOf(b.slot))) || (a.position - b.position) || cmp(a.id, b.id));

/** recipes: Map id -> recipe */
export function titleOf(e, recipes) {
  if (!e.recipeId) return e.title;
  const r = recipes.get(e.recipeId);
  return r ? (r.title.trim() || 'Untitled recipe') : (e.title.trim() || 'Deleted recipe');
}
export const shoppingSignature = (entries) => entries.filter((e) => e.recipeId && !e.leftover)
  .map((e) => `${e.date}/${e.slot}/${e.recipeId}/${e.servings ?? 0}`).sort().join('|');

export function planText(week, entries, notes, recipes) {
  const out = [`Meal plan: ${P.rangeLabel(week)}`];
  const all = ordered(entries);
  for (const day of P.days(week)) {
    out.push('', `${P.dayLabel(day)} ${P.dateLabel(day)}`);
    const meals = all.filter((e) => e.date === day);
    if (!meals.length) out.push('  —');
    for (const slot of SLOTS) {
      const dishes = meals.filter((e) => slotOf(e.slot) === slot);
      if (dishes.length) out.push(`  ${MealSlot[slot]}: ` + dishes.map((e) => titleOf(e, recipes) + (e.leftover ? ' (leftovers)' : e.servings ? ` (${e.servings} servings)` : '')).join(', '));
    }
    if (notes[day]?.trim()) out.push(`  Note: ${notes[day]}`);
  }
  return out.join('\n');
}

function suits(r, slot) {
  const c = r.categoryIds ?? [];
  if (courseOf(r) !== 'MAIN') return false;
  if (slot === 'BREAKFAST') return c.some((x) => breakfast.has(x));
  if (slot === 'SNACK') return c.includes(idFor('Snacks'));
  return c.some((x) => mains.has(x)) || (!c.some((x) => breakfast.has(x)) && !c.includes(idFor('Snacks')));
}
/** Picks a main dish for each empty meal; favorites and well-rated recipes come up more often. */
export function suggest(recipes, existing, days, slots, favoritesOnly, recentIds, random = Math.random) {
  const filled = new Set(existing.map((e) => `${e.date}/${slotOf(e.slot)}`));
  const used = new Map();
  for (const e of existing) used.set(e.recipeId, (used.get(e.recipeId) ?? 0) + 1);
  const out = [];
  for (const day of days) for (const slot of SLOTS.filter((s) => slots.has(s))) {
    if (filled.has(`${day}/${slot}`)) continue;
    const fitting = recipes.filter((r) => suits(r, slot) && (!favoritesOnly || r.favorite));
    if (!fitting.length) continue;
    const least = Math.min(...fitting.map((r) => used.get(r.id) ?? 0));
    const fresh = fitting.filter((r) => (used.get(r.id) ?? 0) === least);
    const unrecent = fresh.filter((r) => !recentIds.has(r.id));
    const pool = unrecent.length ? unrecent : fresh;
    const weights = pool.map((r) => 1 + (r.favorite ? 2 : 0) + Math.max((r.rating ?? 0) - 2, 0));
    let pick = Math.floor(random() * weights.reduce((a, b) => a + b, 0));
    const chosen = pool[weights.findIndex((w) => { pick -= w; return pick < 0; })];
    used.set(chosen.id, (used.get(chosen.id) ?? 0) + 1);
    out.push({ date: day, slot, recipe: chosen });
  }
  return out;
}

const dayIndex = (week, date) => Math.round((P.fromIso(date) - P.fromIso(week)) / 86400000);
export const menuItems = (week, entries) => ordered(entries).map((e) => {
  const day = dayIndex(week, e.date);
  return day < 0 || day > 6 ? null : { day, slot: e.slot, recipeId: e.recipeId, title: e.title, course: e.course, servings: e.servings };
}).filter(Boolean);

/** Whole weeks covering the month of `iso`, starting on weekday `first`. */
export function monthGrid(iso, first) {
  const d = P.fromIso(iso);
  const start = P.weekStart(P.toIso(new Date(d.getFullYear(), d.getMonth(), 1, 12)), first);
  const end = P.addDays(P.weekStart(P.toIso(new Date(d.getFullYear(), d.getMonth() + 1, 0, 12)), first), 6);
  const out = [];
  for (let x = start; x <= end; x = P.addDays(x, 1)) out.push(x);
  return out;
}

// ---- reminders ----------------------------------------------------------------------------------------------------
export const ReminderKind = {
  BREAKFAST: { label: 'Breakfast', detail: "What’s for breakfast today", defaultMinutes: 450, slot: 'BREAKFAST' },
  LUNCH: { label: 'Lunch', detail: "What’s for lunch today", defaultMinutes: 690, slot: 'LUNCH' },
  DINNER: { label: 'Dinner', detail: "What’s for dinner, in time to start cooking", defaultMinutes: 990, slot: 'DINNER' },
  SNACK: { label: 'Snacks', detail: 'Planned snacks', defaultMinutes: 900, slot: 'SNACK' },
  TOMORROW: { label: "Tomorrow’s meals", detail: 'The evening before, for thawing and prep', defaultMinutes: 1200, slot: null },
};
export const REMINDERS = Object.keys(ReminderKind);
export const encodeReminders = (times) => REMINDERS.filter((k) => times[k] != null).map((k) => `${k}=${times[k]}`).join(',');
export function decodeReminders(text) {
  const out = {};
  for (const part of String(text ?? '').split(',')) {
    const [kind, value] = part.split('=');
    const minutes = /^\d+$/.test(value ?? '') ? Number(value) : -1;
    if (Object.hasOwn(ReminderKind, kind) && minutes >= 0 && minutes < 1440) out[kind] = minutes;
  }
  return out;
}
/** What to say on the day `entries` and `note` belong to; null when nothing is worth interrupting for. */
export function reminderMessage(kind, entries, note, recipes) {
  const slot = ReminderKind[kind].slot;
  const waiting = ordered(entries).filter((e) => !e.cooked && (slot == null || slotOf(e.slot) === slot));
  if (!waiting.length) return null;
  const names = (list) => list.map((e) => titleOf(e, recipes) + (e.leftover ? ' (leftovers)' : '')).join(', ');
  const dishes = slot != null ? names(waiting) : SLOTS.map((s) => [s, waiting.filter((e) => slotOf(e.slot) === s)]).filter(([, l]) => l.length).map(([s, l]) => `${MealSlot[s]}: ${names(l)}`).join('\n');
  const title = kind === 'TOMORROW' ? "Tomorrow’s meals" : kind === 'SNACK' ? 'Snack time' : `${ReminderKind[kind].label} today`;
  return { title, text: dishes + (note?.trim() ? `\nNote: ${note}` : '') };
}
/**
 * iOS cannot read the plan when a notification goes off, so the next `days` of reminders are written out in advance
 * and written again whenever the plan changes or the app is opened.
 */
export function upcomingReminders(times, entries, notes, recipes, now = new Date(), days = 12, limit = 60) {
  const out = [];
  for (let i = 0; i < days; i++) {
    const date = P.addDays(P.toIso(now), i);
    for (const kind of REMINDERS) {
      if (times[kind] == null) continue;
      const at = P.fromIso(date); at.setHours(Math.floor(times[kind] / 60), times[kind] % 60, 0, 0);
      if (at <= now) continue;
      const about = kind === 'TOMORROW' ? P.addDays(date, 1) : date;
      const message = reminderMessage(kind, entries.filter((e) => e.date === about), notes[about], recipes);
      if (message) out.push({ kind, at, day: about, ...message });
    }
  }
  return out.sort((a, b) => a.at - b.at).slice(0, limit);
}
