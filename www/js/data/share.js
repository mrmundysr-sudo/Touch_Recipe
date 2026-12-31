// Port of core/share/RecipeShare.kt + data/Sharing.kt. Sending recipes from one Touch Recipe to another, on iPhone and Android alike: a
// .touchrecipe file is the ordinary backup file (docs/BACKUP_FORMAT.md) holding only the chosen recipes, marked `kind: "share"`.
// Nothing goes through a server. Receiving never overwrites on its own, and what is replaced stays among the recipe's earlier versions.
import { unpack, blobOf, encode, plainIds, FORMAT, VERSION, BackupException } from './backup.js';
import { writeZip, joined } from './zip.js';
import { FileMaker, isPlainName, outOfSpace, oneAtATime, takeBack } from './files.js';
import { photoFiles, withPhotos, familyIsEmpty, newId } from '../engine/models.js';
import { Kept, sameContent, betweenCopies, mark } from '../engine/history.js';
import { allFiles, sourceIsEmpty } from '../engine/rescue.js';

export const SHARE_EXT = 'touchrecipe', SHARE_MIME = 'application/x-touchrecipe';
const BAD = 'This file is damaged, or it did not arrive complete. Ask for it to be sent again. Nothing was changed.';

export function shareName(recipes, book = null) {
  const name = (book?.title?.trim() || (recipes.length === 1 ? recipes[0].title : '')).replace(/[^\p{L}\p{N}]+/gu, '-').replace(/^-+|-+$/g, '').slice(0, 40).replace(/-+$/, '');
  return `${!book && recipes.length > 1 ? `${recipes.length}-recipes` : name || 'recipe'}.${SHARE_EXT}`;
}
/** What leaves the phone: without `story` the recipe goes alone and the family's story, photos and memories stay home. The sender's heart and ticks never go. */
export const outgoing = (r, story) => ({ ...r, favorite: false, family: story ? r.family ?? null : null, ingredients: r.ingredients.map((i) => ({ ...i, checked: false })) });

/** Only photographed cards are sent as originals. A copy of somebody's web page is no family treasure, and not ours to pass on. */
async function cardOf(drafts, id) { const o = drafts ? await drafts.forRecipe(id) : null; return o?.source?.kind === 'IMAGE' && (o.source.files ?? []).length ? { recipeId: id, source: o.source, helpNotes: [] } : null; }

async function gather({ repo, photos, drafts = null, appVersion = '', clock = () => Date.now() }, ids, { story = true, from = '', message = '', book = null } = {}) {
  const recipes = [...new Set(ids)].map((id) => repo.recipe(id)).filter(Boolean).map((r) => outgoing(r, story));
  if (!recipes.length) throw new BackupException('Choose at least one recipe to send.');
  const cards = story ? (await Promise.all(recipes.map((r) => cardOf(drafts, r.id)))).filter(Boolean) : [], here = new Set(await photos.all());
  const pics = [...new Set([...recipes.flatMap(photoFiles), book?.cover].filter(Boolean))].filter((n) => here.has(n));
  const pages = []; for (const n of new Set(cards.flatMap((c) => allFiles(c.source)))) if (await drafts.file(n)) pages.push(n);
  const file = { format: FORMAT, version: VERSION, kind: 'share', share: { from, message }, exportedAt: clock(), appVersion, recipes, categories: [], mealPlan: [], dayNotes: [], menus: [], groceryItems: [], preferences: {},
    cookbooks: book ? [book] : [], originals: cards, unfinished: [], contents: { photos: pics.length, originals: pages.length } };
  return { file, recipes, pics, pages, cards };
}
/** What a selection holds: how many pictures, stories and photographed cards, and roughly how large it is. */
export async function weigh(env, ids, story) {
  if (!ids.length) return { bytes: 0, pictures: 0, stories: 0, cards: 0 };
  const g = await gather(env, ids, { story }); let bytes = 0; for (const n of g.pics) bytes += (await env.photos.blob(n))?.size ?? 0; for (const n of g.pages) bytes += (await env.drafts.file(n))?.size ?? 0;
  return { bytes, pictures: g.pics.length + g.pages.length, stories: ids.filter((id) => !familyIsEmpty(env.repo.recipe(id)?.family)).length, cards: g.cards.length };
}
const parts = (env, g, onProgress = () => {}) => { const total = g.pics.length + g.pages.length; let n = 0; const lazy = (f) => () => { onProgress(n++, total); return f(); };
  return [{ name: 'data.json', data: encode(g.file) }, ...g.pics.map((name) => ({ name: `photos/${name}`, data: lazy(() => env.photos.blob(name)) })), ...g.pages.map((name) => ({ name: `originals/${name}`, data: lazy(() => env.drafts.file(name)) }))]; };

/** One finished file for the share sheet. -> { file, count, pictures } */
export async function makeShare(env, ids, options = {}) {
  const g = await gather(env, ids, options), f = new FileMaker(shareName(g.recipes, options.book), 'application/octet-stream');
  try { await writeZip(parts(env, g, options.onProgress), (b) => f.write(b)); await f.close(); return { file: f, count: g.recipes.length, pictures: g.pics.length + g.pages.length }; }
  catch (e) { await f.discard(); throw e instanceof BackupException ? e : new BackupException(outOfSpace(e) ? "There isn’t enough free space on this iPhone to make the file." : 'The file could not be made. Please try again.'); }
}
/** The same in memory. -> { bytes, count, name } */
export async function buildShare(env, ids, options = {}) { const g = await gather(env, ids, options), out = []; await writeZip(parts(env, g), async (b) => { out.push(b); }); return { bytes: joined(out), count: g.recipes.length, name: shareName(g.recipes, options.book) }; }

/** Reads and checks a received file without touching anything. A whole backup from another phone says so in `backup`. */
export async function parseShare(source) {
  const u = await unpack(source, BAD); if (!u.file.recipes.length) throw new BackupException('This file has no recipes in it.');
  const seen = new Set(), file = plainIds({ ...u.file, recipes: u.file.recipes.filter((r) => !seen.has(r.id) && seen.add(r.id)) });
  return { ...u, file, recipes: file.recipes, backup: file.kind !== 'share', unread: file.unread ?? 0, from: String(file.share?.from ?? '').trim().slice(0, 60), message: String(file.share?.message ?? '').trim().slice(0, 600), book: file.cookbooks[0] ?? null,
    hasCard: (id) => file.originals.some((o) => o.recipeId === id && !sourceIsEmpty(o.source)) };
}

const norm = (s) => (s ?? '').toLowerCase().replace(/\s+/g, ' ').trim();
const normUrl = (u) => norm(u).replace(/^https?:\/\/(www\.)?/, '').replace(/[#?].*$/, '').replace(/\/+$/, '');
const ingCount = (r) => (r.ingredients ?? []).filter((i) => !i.header).length;
/** The recipe already here that this incoming one duplicates, or null: same id, or same title and same source (same ingredient count when there is no source link). */
export function findDuplicate(incoming, existing) {
  const byId = existing.find((r) => r.id === incoming.id); if (byId) return byId;
  const t = norm(incoming.title); if (!t) return null; const u = normUrl(incoming.sourceUrl);
  return existing.find((r) => norm(r.title) === t && (u ? normUrl(r.sourceUrl) === u : !normUrl(r.sourceUrl) && ingCount(r) === ingCount(incoming))) ?? null;
}
/** The words of a recipe, whatever its lines are called inside: two phones that imported the same page have the same words. */
const words = (r) => JSON.stringify([r.title, r.description, r.notes, r.servings ?? null, r.prepMinutes ?? null, r.cookMinutes ?? null, r.totalMinutes ?? null, r.ingredients.map((i) => [i.text.trim(), !!i.header]), r.directions.map((d) => [d.text.trim(), !!d.header])]);

/**
 * -> [{ recipe, mine, state, suggested, differences }]. NEW: nothing like it here. SAME: already here, word for word. CHANGED: the same recipe, with
 * differences. ALIKE: another recipe with the same name and source. `untouched(mine)` says whether my copy is still exactly as it was once received:
 * only then is taking the sender's newer version suggested; if I have changed mine, or never received it, keeping mine is.
 */
export function classify(incoming, existing, untouched = () => false) {
  return incoming.map((r) => {
    const mine = findDuplicate(r, existing); if (!mine) return { recipe: r, mine: null, state: 'NEW', suggested: 'add', differences: [] };
    const next = arriving(r, mine);
    // a story sent without its photos, or a photo I took myself, is no reason to call it changed
    if (sameContent(next, mine) || (mine.id !== r.id && familyIsEmpty(r.family) && words(r) === words(mine))) return { recipe: r, mine, state: 'SAME', suggested: 'skip', differences: [] };
    return { recipe: r, mine, state: mine.id === r.id ? 'CHANGED' : 'ALIKE', suggested: mine.id === r.id && untouched(mine) ? 'replace' : 'skip', differences: betweenCopies(mine, next) };
  });
}
/** Whether my copy still says what it said when it was received. */
export const untouchedIn = (repo) => (mine) => repo.state.received[mine.id] === mark(mine);

/** What mine would become: their words, with everything that is mine alone (heart, stars, categories, my own memories and photos) kept. */
export function arriving(r, mine) {
  const steps = new Map(mine.directions.filter((d) => d.image).map((d) => [d.text.trim(), d.image]));
  return { ...r, id: mine.id, createdAt: mine.createdAt, favorite: mine.favorite, rating: mine.rating ?? r.rating ?? null, categoryIds: mine.categoryIds, photo: r.photo ?? mine.photo ?? null, rawSource: r.rawSource ?? mine.rawSource ?? null,
    variationOf: r.variationOf ?? mine.variationOf ?? null, variationOfTitle: r.variationOfTitle ?? mine.variationOfTitle ?? null,
    directions: r.directions.map((d) => (d.image ? d : { ...d, image: steps.get(d.text.trim()) ?? null })), family: together(r.family, mine.family) };
}
/** Their story, and what only I have of it: nobody's memory of a dish is lost because someone else wrote theirs down. */
export function together(theirs, mine) {
  if (familyIsEmpty(theirs)) return mine ?? null; if (familyIsEmpty(mine)) return theirs;
  const known = new Set(theirs.photos.map((p) => p.file)), told = new Set(theirs.memories.map((m) => m.id)), first = (k) => ((theirs[k] ?? '').trim() ? theirs[k] : mine[k] ?? '');
  return { ...theirs, from: first('from'), since: first('since'), place: first('place'), occasion: first('occasion'), story: first('story'), photos: [...theirs.photos, ...mine.photos.filter((p) => !known.has(p.file))], memories: [...theirs.memories, ...mine.memories.filter((m) => !told.has(m.id))] };
}

/**
 * Adds what was chosen: `choices` maps recipe id -> 'add' | 'skip' | 'copy' | 'replace'; nothing given means the suggestion.
 * -> { added, copied, replaced, skipped, cardsLost, ids, undo() }
 */
export const importShared = (env, parsed, choices = {}) => oneAtATime(() => take(env, parsed, choices));
async function take({ repo, photos, drafts = null }, parsed, choices) {
  const known = new Set(repo.categories().map((c) => c.id)), given = (id) => (choices instanceof Map ? choices.get(id) : choices[id]);
  const todo = classify(parsed.recipes, repo.recipes(), untouchedIn(repo)).map((row) => { const c = given(row.recipe.id) ?? row.suggested; return { ...row, choice: row.state === 'NEW' ? (c === 'skip' ? c : 'add') : c === 'add' ? 'skip' : c }; });
  const wanted = todo.filter((t) => t.choice !== 'skip').map((t) => t.recipe);
  // pictures first; what was added is taken away again when they don't all fit. A name used here for another picture gets a new one
  const back = [], adopt = async (names, from, have, put, drop) => {
    const out = new Map();
    for (const n of new Set(names.filter(Boolean))) { const e = from.get(n); if (!e || !isPlainName(n)) continue; const b = await blobOf(n, e), mine = await have(n); const to = !mine ? n : mine.size === b.size ? n : `${newId()}.${n.split('.').pop()}`; if (!mine || to !== n) { await put(to, b); back.push(() => drop(to)); } out.set(n, to); }
    return out;
  };
  let pics, pages; const cards = drafts ? parsed.file.originals.filter((o) => wanted.some((r) => r.id === o.recipeId)) : [];
  try {
    pics = await adopt([...wanted.flatMap(photoFiles), parsed.book?.cover], parsed.photos, (n) => photos.blob(n), (n, b) => photos.backend.putPhoto(n, b), (n) => photos.backend.deletePhoto(n));
    pages = await adopt(cards.flatMap((o) => allFiles(o.source)), parsed.originals, (n) => drafts?.file(n), (n, b) => drafts.backend.putOriginal(n, b), (n) => drafts.deleteFile(n));
  } catch (e) { await takeBack(back); throw new BackupException(outOfSpace(e) ? "There isn’t enough free space on this iPhone for these recipes. Nothing was changed." : BAD); }
  const here = new Set(await photos.all()), pic = (n) => pics.get(n) ?? (here.has(n) ? n : null);

  const added = [], replaced = [], became = new Map(), saved = []; let copied = 0;
  for (const { recipe, mine, choice } of todo) {
    const r = withPhotos(recipe, pic), cats = (r.categoryIds ?? []).filter((c) => known.has(c)); let out = null;
    if (choice === 'skip') { if (mine) became.set(recipe.id, mine.id); }
    else if (choice === 'replace') { const now = repo.recipe(mine.id); replaced.push(now); out = await repo.saveRecipe(arriving(r, now), Kept.REPLACED); }
    // added under the sender's own id, so that when they send it again later, it is recognised instead of doubled
    else if (choice === 'add') { out = await repo.saveRecipe({ ...r, createdAt: 0, favorite: false, categoryIds: cats }); added.push(out.id); }
    else { out = await repo.saveRecipe({ ...r, id: newId(), createdAt: 0, favorite: false, categoryIds: cats, title: r.title + (parsed.from ? ` (from ${parsed.from})` : ' (shared)'), ingredients: r.ingredients.map((i) => ({ ...i, id: newId() })), directions: r.directions.map((d) => ({ ...d, id: newId() })) }); added.push(out.id); copied++; }
    if (out) { became.set(recipe.id, out.id); saved.push(out); }
  }
  let bookBefore = null; const { book } = parsed;
  if (book) { bookBefore = repo.cookbook(book.id); await repo.saveCookbook(joinBooks(bookBefore, { ...book, cover: book.cover ? pic(book.cover) : null }, became)); }
  const linked = []; let cardsLost = 0;   // the recipes are here by now: a card that finds no room is said, and stops nothing
  for (const o of cards) { const id = became.get(o.recipeId); if (!id || !sourceIsEmpty((await drafts.forRecipe(id))?.source)) continue; const as = (n) => pages.get(n) ?? n;
    try { await drafts.link(id, { ...o.source, files: o.source.files.map(as), cleaned: (o.source.cleaned ?? []).map((n) => (n ? as(n) : n)), dishPhoto: o.source.dishPhoto ? as(o.source.dishPhoto) : null }); linked.push(id); } catch (e) { console.error(e); cardsLost++; } }
  await repo.markReceived(saved); await repo.flush();
  return { added: added.length, copied, replaced: replaced.length, skipped: todo.length - wanted.length, cardsLost, ids: [...became.values()],
    async undo() {
      await repo.takeBack(added); for (const r of replaced) await repo.restoreRecipe(r); for (const id of linked) await drafts.unlink(id); for (const id of added) delete repo.state.received[id];
      if (book) { if (bookBefore) await repo.saveCookbook(bookBefore); else await repo.deleteCookbook(book.id); }
    } };
}
/** A cookbook that is here already keeps its own title and order; recipes it does not have yet join the chapter they came in. */
function joinBooks(mine, theirs, became) {
  const chapters = theirs.chapters.map((c) => ({ ...c, recipeIds: c.recipeIds.map((id) => became.get(id)).filter(Boolean) })); if (!mine) return { ...theirs, chapters };
  const have = new Set(mine.chapters.flatMap((c) => c.recipeIds)), out = mine.chapters.map((c) => ({ ...c }));
  for (const c of chapters) { const fresh = c.recipeIds.filter((id) => !have.has(id)); if (!fresh.length) continue; const at = out.find((x) => x.title.toLowerCase() === c.title.toLowerCase()); if (at) at.recipeIds = [...at.recipeIds, ...fresh]; else out.push({ ...c, recipeIds: fresh }); }
  return { ...mine, chapters: out };
}
