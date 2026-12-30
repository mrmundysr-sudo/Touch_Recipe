// Star rating: the set / clear / change rule, storage, sorting, backup and restore, sharing.
import test from 'node:test';
import assert from 'node:assert/strict';
import { Repository, MemoryBackend } from '../www/js/data/repo.js';
import { Prefs, MemoryStorage } from '../www/js/data/prefs.js';
import { BackupManager, decode, encode } from '../www/js/data/backup.js';
import { Recipe, normalizeRating, nextRating } from '../www/js/engine/models.js';
import { filter, Sort } from '../www/js/engine/search.js';

let clock = 1000;
const mk = async () => new Repository(new MemoryBackend(), () => (clock += 10)).init();

test('the rule: tap sets, tapping the same star clears, another star changes', () => {
  assert.equal(nextRating(null, 4), 4); assert.equal(nextRating(4, 4), null); assert.equal(nextRating(4, 2), 2); assert.equal(nextRating(2, 5), 5); assert.equal(nextRating(5, 5), null);
});

test('only whole numbers 1 to 5 are ratings', () => {
  assert.deepEqual([1, 5, 0, 6, 2.5, -1, '3', null, undefined, NaN].map(normalizeRating), [1, 5, null, null, null, null, null, null, null, null]);
});

test('a new recipe starts unrated; setting and clearing is saved at once and does not count as an edit', async () => {
  const r = await mk(); const a = await r.saveRecipe(Recipe({ id: 'r1', title: 'Cake' }));
  assert.equal(r.recipe('r1').rating, null);
  await r.setRating('r1', 4); assert.equal(r.recipe('r1').rating, 4); assert.equal(r.recipe('r1').updatedAt, a.updatedAt);
  await r.setRating('r1', 9); assert.equal(r.recipe('r1').rating, null, 'a value that is not 1 to 5 is not a rating');
  await r.setRating('r1', 2); await r.setRating('r1', null); assert.equal(r.recipe('r1').rating, null);
  await r.setRating('missing', 3);                                        // no recipe, no error
});

test('editing a recipe keeps its rating (the editors pass the recipe back with its fields)', async () => {
  const r = await mk(); await r.saveRecipe(Recipe({ id: 'r1', title: 'Cake', rating: 5 }));
  await r.saveRecipe({ ...r.recipe('r1'), title: 'Cake v2' }); assert.equal(r.recipe('r1').rating, 5);
});

test('Top rated: 5 stars down to 1, unrated last, the same rating newest first', () => {
  const rec = [['a', 3, 10], ['b', null, 50], ['c', 5, 20], ['d', 4, 30], ['e', 4, 40], ['f', null, 60]].map(([id, rating, createdAt]) => Recipe({ id, title: id, rating, createdAt }));
  assert.deepEqual(filter(rec, [], '', null, false, Sort.TOP_RATED).map((x) => x.id), ['c', 'e', 'd', 'a', 'f', 'b']);
  assert.equal(Sort.TOP_RATED, 'Top rated'); assert.ok(!Object.values(Sort).includes('Lowest rated first'));
  assert.deepEqual(filter(rec, [], '', null, false, Sort.TITLE).map((x) => x.id), ['a', 'b', 'c', 'd', 'e', 'f']);   // the other sorts are unchanged
});

test('Top rated works with Favorites only and a category', () => {
  const rec = [Recipe({ id: 'a', title: 'a', rating: 5, favorite: true, categoryIds: ['x'] }), Recipe({ id: 'b', title: 'b', rating: 3, favorite: true, categoryIds: ['x'] }), Recipe({ id: 'c', title: 'c', rating: 4, favorite: false, categoryIds: ['x'] })];
  assert.deepEqual(filter(rec, [{ id: 'x', name: 'X' }], '', 'x', true, Sort.TOP_RATED).map((r) => r.id), ['a', 'b']);
});

const fakePhotos = () => { const m = new Map(); return { backend: { putPhoto: async (n, b) => m.set(n, b) }, blob: async (n) => m.get(n) ?? null, all: async () => [], exists: async (n) => m.has(n), m }; };
async function setup() { const repo = await mk(); return { repo, mgr: new BackupManager({ repo, photos: fakePhotos(), prefs: new Prefs(new MemoryStorage()), clock: () => 5 }) }; }

test('backup: the rating survives export and restore; older backups and bad values restore as not rated', async () => {
  const a = await setup(); await a.repo.saveRecipe(Recipe({ id: 'r1', title: 'Cake', rating: 4 })); await a.repo.saveRecipe(Recipe({ id: 'r2', title: 'Soup' }));
  const { bytes } = await a.mgr.exportZip(); const b = await setup(); await b.mgr.restore(bytes, 'REPLACE');
  assert.equal(b.repo.recipe('r1').rating, 4); assert.equal(b.repo.recipe('r2').rating, null);
  const file = JSON.parse(encode({ format: 'touch-recipe-backup', version: 1, recipes: [{ id: 'x', title: 'Old' }, { id: 'y', title: 'Bad', rating: 7 }, { id: 'z', title: 'Str', rating: 'five' }, { id: 'w', title: 'Ok', rating: 5 }] }));
  const d = decode(JSON.stringify(file)); assert.deepEqual(d.recipes.map((r) => r.rating), [null, null, null, 5]);
});

import { PhotoStore } from '../www/js/data/photos.js';
import { buildShare, parseShare, importShared } from '../www/js/data/share.js';
const mkShare = async () => { const be = new MemoryBackend(); const repo = await new Repository(be, () => (clock += 10)).init(); return { repo, photos: new PhotoStore(be), be }; };

test('share: the rating travels in the file; a new copy starts with it; replacing keeps your own rating if you have one', async () => {
  const a = await mkShare(); await a.repo.saveRecipe(Recipe({ id: 'r1', title: 'Cake', rating: 5 })); await a.repo.saveRecipe(Recipe({ id: 'r2', title: 'Soup' }));
  const bytes = (await buildShare(a, ['r1', 'r2'])).bytes;
  const b = await mkShare(); await importShared(b, await parseShare(bytes));
  assert.equal(b.repo.recipes().find((r) => r.title === 'Cake').rating, 5); assert.equal(b.repo.recipes().find((r) => r.title === 'Soup').rating, null);
  // replacing: the receiver's own rating wins; with none, the shared one is taken
  const c = await mkShare(); await c.repo.saveRecipe(Recipe({ id: 'r1', title: 'Cake', rating: 2 })); await c.repo.saveRecipe(Recipe({ id: 'r2', title: 'Soup' }));
  await importShared(c, await parseShare(bytes), { r1: 'replace', r2: 'replace' });
  assert.equal(c.repo.recipe('r1').rating, 2); assert.equal(c.repo.recipe('r2').rating, null);
  const d = await mkShare(); await d.repo.saveRecipe(Recipe({ id: 'r1', title: 'Cake' }));
  await importShared(d, await parseShare(bytes), { r1: 'replace' }); assert.equal(d.repo.recipe('r1').rating, 5);
});

test('every sort works when given the key the collection screen uses (TITLE) as well as the label ("Title A–Z")', () => {
  // a: oldest, slowest, 1 star.  b: middle, 5 minutes, 2 stars.  c: newest, quickest, 3 stars, a favorite.
  const rec = [['b', 2, 5, 2, false], ['a', 1, 9, 1, false], ['c', 3, 1, 3, true]].map(([id, createdAt, prepMinutes, rating, favorite]) => Recipe({ id, title: id, createdAt, prepMinutes, rating, favorite }));
  const ids = (s) => filter(rec, [], '', null, false, s).map((x) => x.id).join('');
  assert.equal(ids('TITLE'), 'abc'); assert.equal(ids(Sort.TITLE), 'abc');
  assert.equal(ids('RECENT'), 'cba'); assert.equal(ids(Sort.RECENT), 'cba');
  assert.equal(ids('OLDEST'), 'abc'); assert.equal(ids('QUICKEST'), 'cba'); assert.equal(ids('FAVORITES'), 'cab'); assert.equal(ids('TOP_RATED'), 'cba'); assert.equal(ids(Sort.TOP_RATED), 'cba');
});
