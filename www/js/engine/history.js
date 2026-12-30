// Port of core/model/History.kt: what counts as a change worth keeping, and what is different between two versions of a recipe, in plain words.
import { familyIsEmpty } from './models.js';

/** Why an earlier version was kept. */
export const Kept = { EDITED: 'EDITED', REPLACED: 'REPLACED', DELETED: 'DELETED' };
/** Earlier versions kept for each recipe. Enough for years of small changes; the text of a version is a few kilobytes. */
export const KEEP_VERSIONS = 30;

const family = (f) => (familyIsEmpty(f) ? null : { from: f.from ?? '', since: f.since ?? '', place: f.place ?? '', occasion: f.occasion ?? '', story: f.story ?? '',
  photos: (f.photos ?? []).map((p) => [p.file, p.caption ?? '']), memories: (f.memories ?? []).map((m) => [m.id, m.date ?? '', m.text ?? '', m.photo ?? null, m.by ?? '']) });

/** The recipe without the things that change while it is only being used: ticks, favorite, stars, dates, categories. Always in the same order, so two can be compared as text. */
export const bare = (r) => JSON.stringify([r.id, r.title ?? '', r.description ?? '', r.notes ?? '', r.photo ?? null, r.sourceUrl ?? null, r.sourceName ?? null, r.cuisine ?? null,
  r.prepMinutes ?? null, r.cookMinutes ?? null, r.totalMinutes ?? null, r.servings ?? null, (r.ingredients ?? []).map((i) => [i.id, i.text, !!i.header]),
  (r.directions ?? []).map((d) => [d.id, d.text, d.timerSeconds ?? null, !!d.header, d.image ?? null]), family(r.family), r.variationOf ?? null, r.variationOfTitle ?? null]);

/** True when nothing a person wrote is different, so there is no earlier version worth keeping. */
export const sameContent = (a, b) => bare(a) === bare(b);

/** A short mark of what a recipe says, to tell later whether it was changed since it arrived. */
export function mark(r) {
  const s = bare(r); let a = 0xdeadbeef, b = 0x41c6ce57;
  for (let i = 0; i < s.length; i++) { const c = s.charCodeAt(i); a = Math.imul(a ^ c, 2654435761); b = Math.imul(b ^ c, 1597334677); }
  a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909); b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
  return (b >>> 0).toString(16).padStart(8, '0') + (a >>> 0).toString(16).padStart(8, '0') + s.length.toString(16);
}

/** What changed from `old` to `now`: used to explain an earlier version before anything is replaced. */
export const differences = (old, now) => compare(old, now, false);
/** The same for a recipe someone sent, where neither copy is older: `mine` is what is here, `theirs` is what came. */
export const betweenCopies = (mine, theirs) => compare(mine, theirs, true);

function compare(old, now, copies) {
  const out = [], t = (s) => (s ?? '').trim();
  const changed = (name, a, b) => {
    const x = a.map(t).filter(Boolean), y = b.map(t).filter(Boolean);
    if (x.length === y.length && x.every((l, i) => l === y[i])) return;
    const added = y.filter((l) => !x.includes(l)).length, gone = x.filter((l) => !y.includes(l)).length;
    out.push(`${name}: ` + (!added && !gone ? (copies ? 'in another order' : 'new order')
      : copies ? [added && `${added} only in theirs`, gone && `${gone} only in yours`].filter(Boolean).join(', ')
        : added && gone ? `${added} new or changed, ${gone} taken out` : added ? `${added} added` : `${gone} taken out`));
  };
  if (t(old.title) !== t(now.title)) out.push(copies ? `Title: yours is “${t(old.title)}”, theirs “${t(now.title)}”` : `Title: “${t(old.title)}” is now “${t(now.title)}”`);
  changed('Ingredients', old.ingredients.map((i) => i.text), now.ingredients.map((i) => i.text));
  changed('Directions', old.directions.map((d) => d.text), now.directions.map((d) => d.text));
  const s = (n) => n ?? 'not set';
  if ((old.servings ?? null) !== (now.servings ?? null)) out.push(copies ? `Servings: ${s(old.servings)} in yours, ${s(now.servings)} in theirs` : `Servings: ${s(old.servings)} is now ${s(now.servings)}`);
  if (['prepMinutes', 'cookMinutes', 'totalMinutes'].some((k) => (old[k] ?? null) !== (now[k] ?? null))) out.push('Times are different');
  if ((old.photo ?? null) !== (now.photo ?? null)) out.push(!old.photo ? (copies ? 'Theirs has a photo' : 'A photo was added') : !now.photo ? (copies ? 'Only yours has a photo' : 'The photo was taken out') : 'The photo is different');
  if (t(old.notes) !== t(now.notes)) out.push(!t(now.notes) ? (copies ? 'Only yours has notes' : 'The notes were taken out') : copies && !t(old.notes) ? 'Theirs has notes' : 'The notes are different');
  if (t(old.description) !== t(now.description)) out.push('The description is different');
  const f = family(old.family), g = family(now.family);
  if (JSON.stringify(f) !== JSON.stringify(g)) out.push(!f ? (copies ? 'Theirs has a family story' : 'A family story was added') : !g ? (copies ? 'Only yours has a family story' : 'The family story was taken out') : 'The family story is different');
  if (t(old.cuisine) !== t(now.cuisine) || (old.sourceUrl ?? null) !== (now.sourceUrl ?? null) || (old.sourceName ?? null) !== (now.sourceName ?? null)) out.push('The source or cuisine is different');
  return out;
}

/** An incoming version fills in, but never empties, what an older app or a shorter file does not carry. */
export function keepingWhatOnlyIHave(incoming, mine) {
  const images = new Map(mine.directions.filter((d) => d.image).map((d) => [d.id, d.image]));
  return { ...incoming, family: familyIsEmpty(incoming.family) ? mine.family ?? null : incoming.family, variationOf: incoming.variationOf ?? mine.variationOf ?? null, variationOfTitle: incoming.variationOfTitle ?? mine.variationOfTitle ?? null,
    rawSource: incoming.rawSource ?? mine.rawSource ?? null, directions: incoming.directions.map((d) => (!d.image && images.has(d.id) ? { ...d, image: images.get(d.id) } : d)) };
}
