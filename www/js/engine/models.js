// Port of core/model/Models.kt. Plain data: factories fill the same defaults as the Kotlin data classes.
import { plain } from './searchwords.js';

export const newId = () => (globalThis.crypto && crypto.randomUUID ? crypto.randomUUID() : 'id-' + Date.now().toString(36) + Math.random().toString(36).slice(2, 10));

// An explicit `undefined` must never override a default (that once replaced a new recipe's id and made saved recipes overwrite each other).
const def = (o = {}) => Object.fromEntries(Object.entries(o).filter(([, v]) => v !== undefined));

export const Ingredient = (o) => ({ id: newId(), text: '', header: false, checked: false, ...def(o) });
export const Direction = (o) => ({ id: newId(), text: '', timerSeconds: null, header: false, image: null, ...def(o) });
export const Recipe = (o = {}) => ({
  id: newId(), title: '', description: '', notes: '', photo: null, sourceUrl: null, sourceName: null, cuisine: null,
  prepMinutes: null, cookMinutes: null, totalMinutes: null, servings: null, ingredients: [], directions: [], categoryIds: [],
  favorite: false, rating: null, rawSource: null, family: null, variationOf: null, variationOfTitle: null, createdAt: 0, updatedAt: 0, ...def(o),
});
/** Who a recipe comes from, its story, the family's photographs and memories. Every field is what somebody typed; nothing is required. */
export const FamilyStory = (o) => ({ from: '', since: '', place: '', occasion: '', story: '', photos: [], memories: [], ...def(o ?? {}) });
export const FamilyPhoto = (o) => ({ file: '', caption: '', ...def(o) });
export const Memory = (o) => ({ id: newId(), date: '', text: '', photo: null, by: '', ...def(o) });
export const familyIsEmpty = (f) => !f || (!['from', 'since', 'place', 'occasion', 'story'].some((k) => (f[k] ?? '').trim()) && !(f.photos ?? []).length && !(f.memories ?? []).length);
/** Every picture a recipe uses: cover, step pictures, the family's photographs and the pictures with memories. */
export const photoFiles = (r) => [...new Set([r.photo, ...(r.directions ?? []).map((d) => d.image), ...(r.family?.photos ?? []).map((p) => p.file), ...(r.family?.memories ?? []).map((m) => m.photo)].filter(Boolean))];
/** The recipe with every picture under another name; `name(file)` gives the new name, or null when the picture did not come along. */
export const withPhotos = (r, name) => ({ ...r, photo: r.photo ? name(r.photo) : null, directions: (r.directions ?? []).map((d) => (d.image ? { ...d, image: name(d.image) } : d)),
  family: r.family ? { ...r.family, photos: (r.family.photos ?? []).map((p) => ({ ...p, file: name(p.file) })).filter((p) => p.file), memories: (r.family.memories ?? []).map((m) => (m.photo ? { ...m, photo: name(m.photo) } : m)) } : null });
/** A family cookbook: chapters of recipes, a dedication and a cover. */
export const Cookbook = (o) => ({ id: newId(), title: '', subtitle: '', dedication: '', cover: null, chapters: [], createdAt: 0, updatedAt: 0, cards: true, paper: '', ...def(o) });
export const Chapter = (o) => ({ id: newId(), title: '', intro: '', recipeIds: [], ...def(o) });
/** A rating is a whole number from 1 to 5, or null (not rated). Anything else in a file or backup is treated as not rated. */
export const normalizeRating = (n) => (Number.isInteger(n) && n >= 1 && n <= 5 ? n : null);
/** Tapping the star that is already the rating clears it; any other star sets it. */
export const nextRating = (current, tapped) => (normalizeRating(current) === tapped ? null : normalizeRating(tapped));
export const GroceryItem = (o) => ({
  id: newId(), weekStart: '', name: '', quantityText: '', aisle: 'pantry', checked: false, sortIndex: 0, key: '',
  generated: false, edited: false, sources: [], ...def(o),
});

export const effectiveTotal = (r) => r.totalMinutes ?? ((r.prepMinutes != null || r.cookMinutes != null) ? (r.prepMinutes ?? 0) + (r.cookMinutes ?? 0) : null);
const familyText = (f) => (f ? [f.from, f.since, f.place, f.occasion, f.story, ...(f.photos ?? []).map((p) => p.caption), ...(f.memories ?? []).flatMap((m) => [m.text, m.by])].filter(Boolean).join('\n') : '');
/** Everything a search looks at, already plain (engine/searchwords.js). */
export const searchText = (r) => plain(
  [r.title, r.description, r.notes, r.sourceUrl ?? '', r.sourceName ?? '', r.cuisine ?? '', ...r.ingredients.map((i) => i.text), familyText(r.family)].join('\n') + '\n'
);

export const Confidence = { HIGH: 'HIGH', MEDIUM: 'MEDIUM', LOW: 'LOW' };
export const ImportMethod = { JSON_LD: 'JSON_LD', MICRODATA: 'MICRODATA', HTML: 'HTML', TEXT: 'TEXT', OCR: 'OCR', SOCIAL_CAPTION: 'SOCIAL_CAPTION', MANUAL: 'MANUAL' };
export const Severity = { INFO: 'INFO', WARNING: 'WARNING', ERROR: 'ERROR' };
export const warn = (field, message, severity = Severity.WARNING) => ({ field, message, severity });
