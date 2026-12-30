// Lines while they are being edited, what an editor shows of a recipe, and how that goes back into it. Port of core/model/EditRows.kt and of
// ReviewViewModel in the Android app. An editor starts from the stored recipe and changes only what it shows: a story, a step's picture, a tick
// or a rating it knows nothing about is never lost.
import { Direction, FamilyStory, familyIsEmpty, Ingredient, newId } from './models.js';
import { timerSeconds } from './durations.js';

/** One line: an ingredient, a step, or the title of a section. It never holds a line break. */
export const EditRow = (text = '', header = false) => ({ id: newId(), text, header });
export const rowsOf = (list) => list.map((x) => ({ id: x.id, text: x.text, header: !!x.header }));

/**
 * `text` is what line `id` holds now, with one or more line breaks in it. Enter cuts the line at the cursor and what follows becomes a new line
 * below. A pasted list becomes one line for each of its own; its blank lines are left out. -> { rows, focus, caret }
 */
export function split(rows, id, text) {
  const i = rows.findIndex((r) => r.id === id), all = text.replace(/\r\n?/g, '\n').split('\n').map((x) => x.trim());
  if (i < 0 || all.length < 2) return { rows, focus: id, caret: text.length };
  const typed = all.length === 2, some = all.filter(Boolean), pieces = typed ? all : some.length ? some : [''], added = pieces.slice(1).map((x) => EditRow(x)), out = [...rows];
  out[i] = { ...rows[i], text: pieces[0] }; out.splice(i + 1, 0, ...added); const last = added[added.length - 1];
  return last ? { rows: out, focus: last.id, caret: typed ? 0 : last.text.length } : { rows: out, focus: id, caret: pieces[0].length };
}
/** Backspace at the very start of a line joins it onto the one above, with one space between. Section titles and the first line are left alone: null. */
export function join(rows, id) {
  const i = rows.findIndex((r) => r.id === id); if (i <= 0 || rows[i].header || rows[i - 1].header) return null;
  const up = rows[i - 1], rest = rows[i].text.trim(), gap = !up.text || !rest || /[\s-]$/.test(up.text) ? '' : ' ', out = [...rows];
  out[i - 1] = { ...up, text: up.text + gap + rest }; out.splice(i, 1); return { rows: out, focus: up.id, caret: up.text.length + gap.length };
}
export function move(rows, from, to) { if (from === to || !rows[from] || !rows[to]) return rows; const out = [...rows], [x] = out.splice(from, 1); out.splice(to, 0, x); return out; }
export const toggleHeader = (rows, id) => rows.map((r) => (r.id === id ? { ...r, header: !r.header } : r));

/** The edited lines put back. What a line had besides its words (a tick) stays with it. */
export function editedIngredients(before, rows) { const old = new Map(before.map((i) => [i.id, i])); return rows.map((x) => Ingredient({ ...(old.get(x.id) ?? {}), id: x.id, text: x.text.trim(), header: x.header })); }
/** A step keeps its picture whatever happens to its words. Its timer follows the time its words name, unless the words did not change. */
export function editedSteps(before, rows) {
  const old = new Map(before.map((d) => [d.id, d]));
  return rows.map((x) => { const was = old.get(x.id), text = x.text.trim(); return Direction({ ...(was ?? {}), id: x.id, text, header: x.header, timerSeconds: x.header ? null : was && was.text === text && !was.header ? was.timerSeconds : timerSeconds(text) }); });
}

const number = (s) => (/^\s*\d+\s*$/.test(s ?? '') ? parseInt(s, 10) : null), words = (n) => (n == null ? '' : String(n));
const isAddress = (s) => /^https?:\/\//i.test(s), host = (u) => { try { return new URL(u).hostname.replace(/^www\./, '') || null; } catch { return null; } };

/** The recipe as the review page shows it. */
export const formOf = (r) => ({
  title: r.title, description: r.description, notes: r.notes, cuisine: r.cuisine ?? '', sourceText: r.sourceName ?? r.sourceUrl ?? '', sourceUrl: r.sourceUrl ?? '', from: r.family?.from ?? '', photo: r.photo ?? null,
  ingredients: rowsOf(r.ingredients), directions: rowsOf(r.directions), prep: words(r.prepMinutes), cook: words(r.cookMinutes), total: words(r.totalMinutes), servings: words(r.servings), categories: [...r.categoryIds],
});
/** Puts what was written into `r`, leaving everything else about it alone. */
export function intoRecipe(form, r, { blankLines = false } = {}) {
  const where = form.sourceText.trim(), typedLink = isAddress(where), link = typedLink && where !== r.sourceUrl ? where : form.sourceUrl.trim(), keep = (l) => l.filter((x) => blankLines || x.text.trim());
  const family = FamilyStory({ ...(r.family ?? {}), from: form.from.trim() });
  return { ...r, title: form.title.trim(), description: form.description.trim(), notes: form.notes.trim(), cuisine: form.cuisine.trim() || null, photo: form.photo,
    sourceUrl: link || null, sourceName: typedLink ? (link === r.sourceUrl && r.sourceName ? r.sourceName : host(link)) : where || null,
    prepMinutes: number(form.prep), cookMinutes: number(form.cook), totalMinutes: number(form.total), servings: number(form.servings) || null, categoryIds: [...form.categories],
    family: familyIsEmpty(family) ? null : family, ingredients: editedIngredients(r.ingredients, keep(form.ingredients)), directions: editedSteps(r.directions, keep(form.directions)) };
}
export function problems(form) {
  const some = (l) => l.some((x) => x.text.trim() && !x.header);
  return [form.title.trim() ? null : 'Add a title.', some(form.ingredients) || some(form.directions) ? null : 'Add at least one ingredient or direction.'].filter(Boolean);
}
/** Whether anything at all is written on it. */
export const hasWords = (r) => !!(r.title.trim() || r.description.trim() || r.notes.trim() || r.photo || r.ingredients.some((i) => i.text.trim()) || r.directions.some((d) => d.text.trim()) || !familyIsEmpty(r.family));
