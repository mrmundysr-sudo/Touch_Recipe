// What a family keeps with a recipe, and how it is said. Port of the helpers around FamilyStory in the Android app (RecipeParts.kt, FamilyScreen.kt, DetailScreen.kt).
import { newId, FamilyStory, familyIsEmpty } from './models.js';
import * as Planner from './planner.js';

/** "From Grandma Rose, since 1962": as much of it as the family has written down. */
export function byLine(f) {
  if (!f) return '';
  const from = (f.from ?? '').trim(), since = (f.since ?? '').trim();
  return [from ? `From ${from}` : null, since ? `${from ? 'since' : 'Since'} ${since}`.replace(/ince since /i, 'ince ') : null].filter(Boolean).join(', ');
}
/** Just the person: for lists, where there is no room for the year. */
export const fromLine = (f) => ((f?.from ?? '').trim() ? `From ${f.from.trim()}` : null);

/** "Today", "Yesterday", or the date written out. "" when nobody remembers. */
export function dayText(iso, today = Planner.today()) {
  if (!/^\d{4}-\d\d-\d\d$/.test(iso ?? '')) return iso ?? '';
  if (iso === today) return 'Today'; if (iso === Planner.addDays(today, -1)) return 'Yesterday';
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, m - 1, d).toLocaleDateString('en-US', { year: 'numeric', month: 'long', day: 'numeric' });
}
/** "today, 3:41 PM" or "December 24, 2026, 3:41 PM", as it reads inside a sentence. */
export function momentText(at, today = Planner.today()) {
  const t = new Date(at), iso = [t.getFullYear(), String(t.getMonth() + 1).padStart(2, '0'), String(t.getDate()).padStart(2, '0')].join('-');
  return `${dayText(iso, today).replace(/^(Today|Yesterday)$/, (w) => w.toLowerCase())}, ${t.toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' })}`;
}

/** Changes the family's page of a recipe. A page with nothing on it any more is none. */
export const withStory = (r, change) => { const f = change(FamilyStory(r.family)); return { ...r, family: familyIsEmpty(f) ? null : f }; };
export const withMemory = (r, m) => withStory(r, (f) => ({ ...f, memories: [...f.memories.filter((x) => x.id !== m.id), m] }));
export const memoriesByDate = (f) => [...(f?.memories ?? [])].sort((a, b) => (a.date < b.date ? 1 : a.date > b.date ? -1 : 0));

/** A second recipe that starts as this one. Lines get their own ids, so ticking one never touches the other. */
export function asVariation(r, now = Date.now()) {
  const family = r.family ? { ...r.family, memories: [] } : null;
  return { ...r, id: newId(), title: `${r.title.trim()} (my version)`, variationOf: r.variationOf ?? r.id, variationOfTitle: r.variationOf ? r.variationOfTitle : r.title, favorite: false, rating: null, createdAt: now, updatedAt: now,
    ingredients: r.ingredients.map((i) => ({ ...i, id: newId(), checked: false })), directions: r.directions.map((d) => ({ ...d, id: newId() })), family: familyIsEmpty(family) ? null : family };
}

/** Which painting stands in for a photograph: always the same one for the same recipe, and the same on both kinds of phone. */
export const stillLife = (id) => { let hash = 0; for (let i = 0; i < id.length; i++) hash = (Math.imul(31, hash) + id.charCodeAt(i)) | 0; return ((hash % 4) + 4) % 4; };
