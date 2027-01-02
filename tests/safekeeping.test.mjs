// Nothing a family wrote may get lost: failed saves, earlier versions, Recently deleted, whole backups, the second copy as files, and clean-up.
import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync, mkdtempSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { Repository, MemoryBackend } from '../www/js/data/repo.js';
import { PhotoStore } from '../www/js/data/photos.js';
import { DraftStore } from '../www/js/data/drafts.js';
import { Prefs, MemoryStorage } from '../www/js/data/prefs.js';
import { SafetyCopies } from '../www/js/data/copies.js';
import { SecondCopy } from '../www/js/data/secondcopy.js';
import { openLibrary } from '../www/js/data/safekeeping.js';
import { Housekeeping } from '../www/js/data/housekeeping.js';
import { BackupManager, BackupException, decode, encode, notRead } from '../www/js/data/backup.js';
import { EditorStore } from '../www/js/data/atwork.js';
import { unzip, zip, openZip } from '../www/js/data/zip.js';
import { Recipe, Ingredient, Direction, FamilyStory, Memory, Cookbook, Chapter, photoFiles } from '../www/js/engine/models.js';
import { sameContent, differences, KEEP_VERSIONS } from '../www/js/engine/history.js';
import { newDraft } from '../www/js/engine/rescue.js';

let clock = 1_700_000_000_000; const now = () => (clock += 1000);
async function home(backend = new MemoryBackend(), storage = new MemoryStorage()) {
  const repo = await new Repository(backend, now).init(), photos = new PhotoStore(backend), drafts = new DraftStore(backend, now), prefs = new Prefs(storage), copies = new SafetyCopies({ repo, prefs, drafts, clock: now });
  const ctx = { repo, photos, drafts, prefs, copies, backend, storage, importSession: { clear() {} } };
  return { ...ctx, mgr: new BackupManager({ ...ctx, clock: now }), housekeeping: new Housekeeping(ctx, () => clock) };
}
const pic = (n) => new Blob([new Uint8Array(n).fill(n)], { type: 'image/jpeg' });
const rec = (id, title, o = {}) => Recipe({ id, title, ingredients: [Ingredient({ id: `${id}i`, text: '2 cups flour' })], directions: [Direction({ id: `${id}d`, text: 'Bake.' })], ...o });
const rose = () => rec('rose', 'Molasses Cookies', { photo: 'cover.jpg', directions: [Direction({ id: 'd1', text: 'Cream the butter.', image: 'step.jpg' })],
  family: FamilyStory({ from: 'Grandma Rose', since: '1962', story: 'Every Christmas Eve.', photos: [{ file: 'rose.jpg', caption: 'Rose, 1962' }], memories: [Memory({ id: 'm1', date: '2025-12-24', text: 'Ben ate nine.', photo: 'ben.jpg', by: 'Mom' })] }) });
async function family(h) {
  await h.repo.saveRecipe(rose()); await h.repo.saveRecipe(rec('soup', 'Tomato Soup')); for (const [n, s] of [['cover.jpg', 11], ['step.jpg', 12], ['rose.jpg', 13], ['ben.jpg', 14], ['book.jpg', 15]]) await h.backend.putPhoto(n, pic(s));
  await h.repo.saveCookbook(Cookbook({ id: 'book', title: 'The Rose Table', cover: 'book.jpg', chapters: [Chapter({ id: 'c1', title: 'Cookies', recipeIds: ['rose'] })] }));
  await h.backend.putOriginal('card.jpg', pic(21)); await h.drafts.link('rose', { kind: 'IMAGE', url: null, files: ['card.jpg'], text: 'Molasses', capturedAt: 5, cleaned: [], dishPhoto: null }, [{ id: 'q', target: 'f:title', text: 'Which molasses?', resolved: false }]);
  await h.backend.putOriginal('half.jpg', pic(22)); await h.drafts.save(newDraft({ id: 'open', recipe: rec('x', 'Half a card'), source: { kind: 'IMAGE', url: null, files: ['half.jpg'], text: '', capturedAt: 0, cleaned: [], dishPhoto: null } }));
  await h.repo.addMeal('2026-12-24', h.repo.recipe('rose'), 12); await h.repo.setNote('2026-12-24', 'Church at five'); h.repo.shopList().add([{ raw: 'Milk', quantity: 1, unit: 'L' }]); await h.repo.flush();
}

test('an edit keeps what was there; ticks, hearts and an unchanged save do not', async () => {
  const { repo } = await home(); await repo.saveRecipe(rec('a', 'Soup')); await repo.saveRecipe({ ...repo.recipe('a'), title: 'Better Soup' });
  await repo.setFavorite('a', true); await repo.updateIngredients('a', (l) => l.map((i) => ({ ...i, checked: true }))); await repo.saveRecipe({ ...repo.recipe('a') });
  assert.equal(repo.versionCount('a'), 1); const [v] = await repo.versions('a'); assert.equal(v.recipe.title, 'Soup'); assert.deepEqual(differences(v.recipe, repo.recipe('a')), ['Title: “Soup” is now “Better Soup”']);
  await repo.returnTo(v.id); assert.equal(repo.recipe('a').title, 'Soup'); assert.equal(repo.recipe('a').favorite, true); assert.equal((await repo.versions('a'))[0].recipe.title, 'Better Soup');
  for (let i = 0; i < 40; i++) await repo.saveRecipe({ ...repo.recipe('a'), notes: `n${i}` }); assert.equal(repo.versionCount('a'), KEEP_VERSIONS); assert.equal((await repo.versions('a'))[0].recipe.notes, 'n38');
});

test('a deleted recipe waits in Recently deleted with its meals, comes back beside a newer one, and is removed for good only when asked', async () => {
  const { repo, backend } = await home(); await repo.saveRecipe(rec('a', 'Soup')); await repo.addMeal('2026-12-30', repo.recipe('a'), 4); await repo.deleteRecipe('a'); await repo.flush();
  const again = await new Repository(backend, now).init(); assert.equal(again.deletedCount(), 1); const [k] = await again.deletedRecipes(); assert.equal(k.title, 'Soup');
  await again.bringBack(k.id); assert.equal(again.recipe('a').title, 'Soup'); assert.equal(again.allMeals().length, 1); assert.equal(again.deletedCount(), 0);
  // tapped twice before the first tap is done: still one recipe
  await again.deleteRecipe('a'); const [gone] = await again.deletedRecipes(); await Promise.all([again.bringBack(gone.id), again.bringBack(gone.id)]); assert.deepEqual([again.recipes().map((x) => x.title), again.allMeals().length, again.deletedCount()], [['Soup'], 1, 0]);
  const r = await again.deleteRecipe('a'); await again.restoreRecipe(r); assert.equal(again.deletedCount(), 0); assert.equal(again.allMeals().length, 1);
  await again.deleteRecipe('a'); await again.saveRecipe(rec('a', 'New Soup')); await again.bringBack((await again.deletedRecipes())[0].id); assert.deepEqual(again.recipes().map((x) => x.title).sort(), ['New Soup', 'Soup (brought back)']);
  await again.deleteRecipe('a'); await again.forgetDeleted((await again.deletedRecipes()).map((x) => x.id)); await again.flush(); assert.deepEqual((await backend.keptIds()).filter((x) => x.includes('|a|')), []);
});

test('a save that fails is never forgotten: it is said, tried again, and nothing written meanwhile is lost', async () => {
  const backend = new MemoryBackend(), save = backend.save.bind(backend); let broken = false; backend.save = async (...a) => { if (broken) throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); return save(...a); };
  const repo = await new Repository(backend, now).init(); await repo.saveRecipe(rec('a', 'Soup')); assert.equal(await repo.flush(), true); broken = true;
  await repo.saveRecipe({ ...repo.recipe('a'), title: 'Better' }); assert.equal(await repo.flush(), false); assert.equal(repo.trouble.full, true); assert.equal((await repo.versions('a'))[0].recipe.title, 'Soup', 'the earlier version can be read before it is stored');
  await repo.saveRecipe(rec('b', 'Bread')); assert.equal(await repo.saveNow(), false); assert.ok(repo.trouble.tries >= 2);
  broken = false; assert.equal(await repo.saveNow(), true); assert.equal(repo.trouble, null);
  const again = await new Repository(backend, now).init(); assert.deepEqual(again.recipes().map((r) => r.title).sort(), ['Better', 'Bread']); assert.equal((await again.versions('a'))[0].recipe.title, 'Soup');
});

test('what a recipe was made from is let go once the recipe is stored, at once or when there is room again', async () => {
  const backend = new MemoryBackend(), save = backend.save.bind(backend); let broken = false, gone = []; backend.save = async (...a) => { if (broken) throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); return save(...a); };
  const repo = await new Repository(backend, now).init(); await repo.saveRecipe(rec('a', 'Soup')); assert.equal(await repo.whenStored(() => gone.push('a')), true); assert.deepEqual(gone, ['a']);
  broken = true; await repo.saveRecipe(rec('b', 'Bread')); assert.equal(await repo.whenStored(() => gone.push('b')), false); assert.equal(await repo.saveNow(), false); await repo.saveRecipe(rec('c', 'Cake')); assert.equal(await repo.flush(), false); assert.deepEqual(gone, ['a'], 'nothing is let go as long as it is not stored');
  broken = false; assert.equal(await repo.saveNow(), true); await null; assert.deepEqual(gone, ['a', 'b']); await repo.saveRecipe(rec('d', 'Dip')); await repo.flush(); assert.deepEqual(gone, ['a', 'b'], 'and only once');
  assert.equal(await repo.whenStored(async () => { throw new Error('it cannot be removed'); }), true, 'the recipe is stored all the same');
});

test('a library that cannot be read is never replaced by an empty one', async () => {
  const backend = new MemoryBackend({ recipes: { a: rec('a', 'Soup') } }); backend.load = async () => { throw new Error('damaged'); }; let saved = 0; backend.save = async () => { saved++; };
  await assert.rejects(new Repository(backend, now).init()); await new Promise((r) => setTimeout(r, 20)); assert.equal(saved, 0);
});

test('a whole backup holds everything, and a new phone has all of it afterwards', async () => {
  const a = await home(); await family(a); a.prefs.setTheme('GARDEN'); const { bytes } = await a.mgr.exportZip(), names = (await unzip(bytes)).map((e) => e.name).sort();
  assert.deepEqual(names, ['data.json', 'originals/card.jpg', 'originals/half.jpg', 'photos/ben.jpg', 'photos/book.jpg', 'photos/cover.jpg', 'photos/rose.jpg', 'photos/step.jpg', 'shopping.json']);
  const b = await home(), opened = await b.mgr.open(bytes); assert.equal(b.repo.recipeCount(), 0, 'looking changes nothing'); assert.deepEqual([opened.preview.recipes, opened.preview.photos, opened.preview.originals, opened.preview.cookbooks, opened.missing], [2, 5, 2, 1, 0]);
  const s = await b.mgr.restore(opened, 'REPLACE'); assert.deepEqual([s.added, s.photos, s.originals, s.cookbooks, s.groceries, s.missing], [2, 5, 2, 1, 1, 0]);
  assert.ok(sameContent(a.repo.recipe('rose'), b.repo.recipe('rose'))); assert.deepEqual(b.repo.recipe('rose').family, a.repo.recipe('rose').family); assert.deepEqual(b.repo.cookbook('book'), a.repo.cookbook('book'));
  assert.equal((await b.drafts.forRecipe('rose')).helpNotes[0].text, 'Which molasses?'); assert.equal((await b.drafts.list())[0].recipe.title, 'Half a card'); assert.equal((await b.drafts.file('card.jpg')).size, 21); assert.equal(b.repo.notes('2026-12-24', '2026-12-24')['2026-12-24'], 'Church at five');
  assert.equal(b.prefs.lastBackup.recipes, 2, 'the file they came from is their backup'); assert.equal(b.prefs.theme, 'GARDEN');
});

test('merging keeps what it replaces and never empties a family story; replacing can be undone from the safety copy', async () => {
  const a = await home(); await a.repo.saveRecipe(rec('rose', 'Molasses Cookies', { notes: 'from an older app' })); clock += 1e6; await a.repo.saveRecipe({ ...a.repo.recipe('rose'), notes: 'newer words' }); const { bytes } = await a.mgr.exportZip();
  clock -= 9e5; const b = await home(); await family(b); clock += 2e6; const s = await b.mgr.restore(bytes, 'MERGE'); assert.deepEqual([s.updated, s.added], [1, 0]);
  assert.equal(b.repo.recipe('rose').notes, 'newer words'); assert.equal(b.repo.recipe('rose').family.from, 'Grandma Rose'); assert.equal((await b.repo.versions('rose'))[0].kind, 'REPLACED'); assert.ok(b.repo.recipe('soup'));
  await b.mgr.restore(bytes, 'REPLACE'); assert.equal(b.repo.recipe('soup'), null); const [c] = await b.copies.all(); assert.equal(c.reason, 'BEFORE_RESTORE'); assert.equal(c.recipes, 2);
  await b.copies.restore(c.id); assert.ok(b.repo.recipe('soup')); assert.equal(b.repo.cookbooks().length, 1); assert.equal((await b.copies.all()).length, 2, 'what was replaced the second time is kept as well');
});

test('a backup that is cut short, damaged or too big for the phone changes nothing', async () => {
  const a = await home(); await family(a); const { bytes } = await a.mgr.exportZip(), b = await home(); await b.repo.saveRecipe(rec('mine', 'Mine')); await b.repo.flush(); const before = JSON.stringify(b.backend.data);
  for (const bad of [bytes.slice(0, bytes.length - 30), bytes.slice(0, 2000), (() => { const x = bytes.slice(); x[60] ^= 0xff; return x; })()]) await assert.rejects(b.mgr.restore(bad, 'REPLACE'), BackupException);
  const hurt = bytes.slice(); const at = Buffer.from(hurt).indexOf(Buffer.from(new Uint8Array(14).fill(14))); hurt[at] ^= 1; await assert.rejects(b.mgr.restore(hurt, 'MERGE'), BackupException);
  const save = b.backend.save.bind(b.backend); b.backend.save = async () => { throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); }; await assert.rejects(b.mgr.restore(bytes, 'MERGE'), /not changed/); b.backend.save = save;
  assert.equal(JSON.stringify(b.backend.data), before); assert.deepEqual(b.repo.recipes().map((r) => r.title), ['Mine']); assert.equal(b.repo.trouble, null); await b.repo.saveRecipe(rec('next', 'Next')); assert.equal(await b.repo.flush(), true); assert.equal((await new Repository(b.backend, now).init()).recipeCount(), 2);
});

/** Every file and every word that is stored, except the safety copies. */
const stored = ({ backend: b }) => JSON.stringify([b.data, [...b.kept], [...b.drafts], ...[b.photoMap, b.originals, b.couponMap].map((m) => [...m].map(([n, x]) => `${n} ${x.size}`).sort())]);
test('a restore that breaks off at any point leaves everything as it was, to the last file, and works when it is tried again', async () => {
  const a = await home(); await family(a); const coupon = '00000000-0000-0000-0000-000000000001'; await a.backend.putCoupon(coupon, pic(31)); a.repo.state.shop.coupons = [{ id: coupon, title: 'Milk' }]; const { bytes } = await a.mgr.exportZip();
  for (const mode of ['MERGE', 'REPLACE']) for (const [what, from] of [['putPhoto', 0], ['putPhoto', 3], ['putOriginal', 1], ['putDraft', 0], ['putDraft', 1], ['putCoupon', 0], ['save', 0]]) {
    const b = await home(); await b.repo.saveRecipe(rec('mine', 'Mine')); await b.drafts.save(newDraft({ id: 'own', recipe: rec('y', 'Mine too') })); await b.repo.flush(); const before = stored(b), at = `${mode}, ${what} ${from}`;
    const real = b.backend[what].bind(b.backend); let n = 0; b.backend[what] = async (...x) => { if (n++ >= from) throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); return real(...x); };
    await assert.rejects(b.mgr.restore(bytes, mode), (e) => e instanceof BackupException && /not changed/.test(e.message), at); b.backend[what] = real;
    assert.equal(stored(b), before, at); assert.deepEqual(b.repo.recipes().map((r) => r.title), ['Mine'], at);
    const s = await b.mgr.restore(bytes, mode); assert.equal(s.added, 2); assert.equal((await b.photos.blob('ben.jpg')).size, 14); assert.equal((await b.drafts.forRecipe('rose')).helpNotes[0].text, 'Which molasses?'); assert.equal((await b.drafts.list()).length, 2);
  }
});

const cardOf = async (h, id = 'rose') => (await h.drafts.forRecipe(id))?.source.files;
test('replacing brings back the card that was there then, and the safety copy brings the other one back', async () => {
  const a = await home(); await family(a); const { bytes } = await a.mgr.exportZip(), tidy = async () => { for (let i = 0; i < 3; i++) { clock += 3 * 86400000; await a.housekeeping.upkeep('1'); } };
  await a.backend.putOriginal('other.jpg', pic(23)); await a.drafts.link('rose', { kind: 'IMAGE', url: null, files: ['other.jpg'], text: 'another card', capturedAt: 9, cleaned: [], dishPhoto: null }, []);
  await a.mgr.restore(bytes, 'MERGE'); assert.deepEqual(await cardOf(a), ['other.jpg'], 'adding keeps mine');
  await a.mgr.restore(bytes, 'REPLACE'); assert.deepEqual(await cardOf(a), ['card.jpg']); const c = (await a.copies.all()).find((x) => x.reason === 'BEFORE_RESTORE'); await tidy(); assert.equal((await a.drafts.file('other.jpg')).size, 23, 'the copy still needs it');
  await a.copies.restore(c.id); assert.deepEqual(await cardOf(a), ['other.jpg']); assert.equal((await a.drafts.forRecipe('rose')).source.text, 'another card'); await tidy(); assert.ok(await a.drafts.file('card.jpg'), 'and now a copy needs this one');
});

test('"Delete everything" with a safety copy takes what was begun as well; a second time keeps the first copy; and the way back has all of it', async () => {
  const a = await home(); await family(a); await a.backend.putPhoto('begun.jpg', pic(24)); await a.drafts.save(newDraft({ id: 'soon', recipe: rec('z', 'Begun', { photo: 'begun.jpg' }) }));
  const kept = await a.housekeeping.eraseEverything(true); assert.equal(kept.recipes, 2); assert.deepEqual([(await a.drafts.list({ all: true })).length, (await a.drafts.allLinked()).length, a.repo.recipeCount()], [0, 0, 0], 'the app is empty');
  assert.equal(await a.housekeeping.eraseEverything(true), null, 'there is nothing new to keep'); assert.deepEqual((await a.copies.all()).map((c) => c.id), [kept.id], 'the first copy is still there');
  for (let i = 0; i < 3; i++) { clock += 3 * 86400000; await a.housekeeping.upkeep('1'); }
  await a.copies.restore(kept.id); assert.ok(sameContent(a.repo.recipe('rose'), rose())); assert.deepEqual((await a.drafts.list()).map((d) => d.recipe.title).sort(), ['Begun', 'Half a card']); assert.equal((await a.drafts.forRecipe('rose')).helpNotes[0].text, 'Which molasses?');
  for (const n of [...photoFiles(rose()), 'book.jpg', 'begun.jpg']) assert.ok(await a.photos.exists(n), n); for (const n of ['card.jpg', 'half.jpg']) assert.ok(await a.drafts.file(n), n);
});

test('without a safety copy nothing is deleted', async () => {
  const a = await home(); await family(a); const before = stored(a); a.backend.putCopy = async () => { throw new Error('full'); };
  await assert.rejects(a.housekeeping.eraseEverything(true), (e) => e instanceof BackupException && /^Nothing was deleted/.test(e.message)); await assert.rejects(a.mgr.restore((await a.mgr.exportZip()).bytes, 'REPLACE'), (e) => e instanceof BackupException && /not changed/.test(e.message)); assert.equal(stored(a), before);
});

test('a ZIP is read piece by piece from a Blob, and a wrong checksum is noticed', async () => {
  const bytes = await zip([{ name: 'data.json', data: 'hello' }, { name: 'photos/a.jpg', data: new Uint8Array([1, 2, 3]) }]), list = await openZip(new Blob([bytes])); assert.deepEqual([...(await list[1].read())], [1, 2, 3]);
  const bad = bytes.slice(); bad[bad.indexOf(104)] = 105; await assert.rejects((await openZip(bad))[0].read()); await assert.rejects(openZip(bytes.slice(0, 50)));
});

test('adding an older backup leaves the notes, meals and menus of today alone; what is missing comes back', async () => {
  const h = await home(); await family(h); await h.repo.setNote('2026-12-25', 'Soccer'); await h.repo.saveMenu('Our usual week', '2026-12-21'); await h.repo.flush();
  const old = (await h.mgr.exportZip()).bytes, st = h.repo.snapshot(), meal = Object.values(st.meals)[0], menu = st.menus[0];
  st.notes['2026-12-24'] = 'Church at six'; delete st.notes['2026-12-25']; st.meals[meal.id] = { ...meal, date: '2026-12-26', servings: 3, cooked: true }; st.menus = [{ ...menu, name: 'Our summer week' }]; assert.ok(await h.repo.replaceAll(st));
  await h.mgr.restore(old, 'MERGE'); let now = h.repo.snapshot(); assert.equal(now.notes['2026-12-24'], 'Church at six'); assert.equal(now.notes['2026-12-25'], 'Soccer'); assert.deepEqual([now.meals[meal.id].date, now.meals[meal.id].servings, now.meals[meal.id].cooked], ['2026-12-26', 3, true]); assert.deepEqual(now.menus.map((m) => m.name), ['Our summer week']);
  await h.mgr.restore(old, 'REPLACE'); now = h.repo.snapshot(); assert.equal(now.notes['2026-12-24'], 'Church at five'); assert.equal(now.meals[meal.id].date, meal.date); assert.deepEqual(now.menus.map((m) => m.name), ['Our usual week']);
});
/** Written by the untouched apps of version 1.5.1. This is how a family moves over, so every value is compared with the file itself. (Kotlin: SafekeepingTest.whatVersion151SavedArrivesWhole) */
test('what version 1.5.1 saved arrives whole, from Android and from an iPhone', async () => {
  for (const [name, count] of [['android-1.5.1.zip', 4], ['iphone-1.5.1.zip', 5]]) for (const mode of ['MERGE', 'REPLACE']) {
    const bytes = new Uint8Array(readFileSync(`tests/fixtures/backup/${name}`)), files = new Map((await unzip(bytes)).map((e) => [e.name, e.data])), said = JSON.parse(new TextDecoder().decode(files.get('data.json'))), shop = JSON.parse(new TextDecoder().decode(files.get('shopping.json')));
    const h = await home(), s = await h.mgr.restore(bytes, mode); assert.equal(s.added, count, `${name} ${mode}`); assert.equal(s.missing, 0); assert.equal(s.unread, 0); assert.equal(s.listProblem, false); assert.equal(s.groceries, 7);
    for (const r of said.recipes) { const now = h.repo.recipe(r.id); for (const [k, v] of Object.entries(r)) { if (k === 'rating') assert.equal(now[k] || 0, v || 0); else if (Array.isArray(v) && typeof v[0] === 'object') { assert.equal(now[k].length, v.length); v.forEach((o, i) => { for (const [f, x] of Object.entries(o)) assert.deepEqual(now[k][i][f], x, `${r.title} ${k} ${i} ${f}`); }); } else assert.deepEqual(now[k], v, `${r.title} ${k}`); } }
    for (const [n, data] of files) if (n.startsWith('photos/')) assert.deepEqual(new Uint8Array(await (await h.photos.blob(n.slice(7))).arrayBuffer()), new Uint8Array(data));
    const st = h.repo.snapshot(); assert.equal(st.notes['2026-12-28'], 'Nana comes at five'); assert.deepEqual(st.menus.map((m) => m.name), ['Our usual week']); assert.deepEqual(Object.values(st.meals).sort((a, b) => (a.date < b.date ? -1 : 1)).map((m) => [m.recipeId, m.servings, m.title]), said.mealPlan.map((m) => [m.recipeId, m.servings ?? null, m.title]));
    const eve = st.categories.find((c) => c.name === 'Christmas Eve'); assert.ok(eve.enabled && h.repo.recipe('roast').categoryIds.includes(eve.id)); if (mode === 'REPLACE') assert.equal(h.prefs.exportable().plan_servings, '5');
    const lines = Object.values(st.shop.list.lines); assert.equal(lines.length, 7); assert.equal(st.shop.budgetCents, 12000); assert.equal(st.shop.coupons[0].title, 'Coffee $1 off'); assert.deepEqual(new Uint8Array(await (await h.repo.backend.getCoupon(st.shop.coupons[0].id)).arrayBuffer()), new Uint8Array(Buffer.from(shop.coupons[0].image, 'base64')));
  }
});
test('a whole kitchen from an Android phone arrives complete, and goes back the same', async (t) => {
  const file = join(mkdtempSync(join(tmpdir(), 'kitchen-')), 'kitchen.touchrecipe'); try { execFileSync('python3', ['tools/device/kitchen.py', file], { stdio: 'pipe' }); } catch (e) { return t.skip('needs Python with Pillow'); }
  const h = await home(), bytes = new Uint8Array(readFileSync(file)), s = await h.mgr.restore(bytes, 'MERGE'); assert.equal(s.recipes, 18); assert.equal(s.missing, 0); assert.ok(s.photos > 3 && s.originals > 0 && s.cookbooks === 1);
  const said = decode(new TextDecoder().decode((await unzip(bytes)).find((e) => e.name === 'data.json').data)), again = await home(); await again.mgr.restore((await h.mgr.exportZip()).bytes, 'REPLACE');
  for (const r of said.recipes) assert.ok(sameContent(r, again.repo.recipe(r.id)), r.title); assert.deepEqual(again.repo.cookbooks()[0].chapters, said.cookbooks[0].chapters); assert.equal((await again.photos.all()).length, (await h.photos.all()).length);
});

/** The Filesystem plugin, in memory; `sick` cuts the next library file short, as a dying battery would. */
class Disk {
  constructor() { this.files = new Map(); this.sick = false; }
  async writeFile({ path, data, encoding }) { if (this.sick && /library/.test(path)) { this.files.set(path, { data: data.slice(0, data.length / 2), encoding }); throw new Error('no power'); } this.files.set(path, { data, encoding }); return { uri: path }; }
  async readFile({ path }) { const f = this.files.get(path); if (!f) throw new Error('missing'); return { data: f.data }; }
  async deleteFile({ path }) { if (!this.files.delete(path)) throw new Error('missing'); }
  async rmdir({ path }) { for (const k of [...this.files.keys()]) if (k.startsWith(path)) this.files.delete(k); }
  async readdir({ path }) { return { files: [...this.files].filter(([k]) => k.startsWith(`${path}/`)).map(([k, f]) => ({ name: k.slice(path.length + 1), type: 'file', size: f.encoding ? f.data.length : atob(f.data).length })) }; }
}
/** Android reads the same file in EnginesTest.oneUnreadableThingDoesNotCostTheRest. */
test('one odd value in a backup does not cost the rest', async () => {
  const text = readFileSync('tests/fixtures/backup/odd.json', 'utf8'), f = decode(text); assert.deepEqual(f.recipes.map((r) => r.title), ['Whole', '', 'Part', 'Numbers as words']); const b = f.recipes[2];
  assert.deepEqual(b.ingredients.map((i) => i.text), ['flour', 'sugar'], 'a line keeps its words when only its tick is odd'); assert.equal(b.ingredients[0].checked, false); assert.equal(b.notes, "Mum's"); assert.equal(b.servings, null); assert.equal(b.directions[0].text, 'Stir'); assert.equal(b.directions[0].timerSeconds, null);
  assert.equal(b.family.from, 'Grandma Rose'); assert.equal(b.family.story, ''); assert.deepEqual(b.family.photos, [{ file: 'rose.jpg', caption: '' }]); assert.equal(b.family.memories.length, 1); assert.equal(b.family.memories[0].text, 'Ben ate nine'); assert.equal(f.recipes[3].servings, 6); assert.equal(f.recipes[3].createdAt, 1_700_000_000_000);
  assert.deepEqual(f.mealPlan.map((m) => m.date), ['2026-12-24']); assert.deepEqual(f.preferences, { theme: 'DARK' }); assert.equal(f.contents, null); assert.deepEqual(f.cookbooks[0].chapters[0].recipeIds, ['a', 'b']); assert.equal(f.unfinished[0].recipe.title, 'Half done'); assert.equal(f.unfinished[0].createdAt, 5); assert.deepEqual(f.unfinished[0].findings, []);
  assert.equal(f.unread, 8); assert.equal(decode(encode(f)).unread, 0);
  const h = await home(), bytes = new TextEncoder().encode(text), s = await h.mgr.restore(bytes, 'MERGE'); assert.equal(s.unread, 8); assert.equal(s.added, 4); assert.equal(notRead(8), '8 things in this file could not be read, or only in part. Everything else is here.');
  for (const other of ['[1, 2]', '{}', '"touch-recipe-backup"', 'null', '{"recipes":[{"title":"Not ours"}]}', '{"format":"touch-recipe-backup","version":99,"exportedAt":1}', text.slice(0, 900)]) assert.throws(() => decode(other), BackupException);
});

/** What each value is called and what kind it is, without the values. */
const kinds = (v, at = '', out = new Set()) => { if (Array.isArray(v)) v.forEach((x) => kinds(x, `${at}[]`, out)); else if (v && typeof v === 'object') for (const [k, x] of Object.entries(v)) kinds(x, `${at}.${k}`, out); else out.add(`${at}: ${v === null ? 'nothing' : typeof v}`); return out; };
/** EnginesTest.aBackupFromAnIphone reads tests/fixtures/backup/iphone.json; here it is made sure that this is what the iPhone app writes. After a change on purpose: WRITE=1 node --test tests/safekeeping.test.mjs */
test('Android can read every value the iPhone writes', async () => {
  const h = await home(); await family(h); await h.repo.addCustomCategoryReturningId?.('Aunt May'); await h.repo.setRating('rose', 5); await h.repo.setFavorite('rose', true); await h.repo.saveRecipe({ ...h.repo.recipe('soup'), variationOf: 'rose', variationOfTitle: 'Molasses Cookies', servings: 4, sourceUrl: 'https://example.com/soup' });
  const at = new EditorStore(h.drafts, now); await at.save({ editId: 'soup', recipe: { ...h.repo.recipe('soup'), notes: 'being written' }, sourceText: 'Soup', source: null, imageCandidates: [], helpNotes: [] });
  const file = await h.mgr.snapshot(), text = encode({ ...file, contents: { photos: 5, originals: 2 } }), kept = 'tests/fixtures/backup/iphone.json'; assert.equal(decode(text).unread, 0);
  if (process.env.WRITE) writeFileSync(kept, `${text}\n`); assert.deepEqual([...kinds(JSON.parse(text))].sort(), [...kinds(JSON.parse(readFileSync(kept, 'utf8')))].sort());
});

test('when iOS clears the database, everything comes back from the second copy', async () => {
  const fs = new Disk(), a = await home(), second = new SecondCopy({ ...a, fs, clock: now }); await family(a); await a.repo.saveRecipe({ ...a.repo.recipe('soup'), notes: 'more basil' }); await a.repo.deleteRecipe('soup'); a.prefs.setTheme('BERRY');
  assert.equal((await second.write()).pictures, 7); assert.equal((await second.write()).pictures, 0, 'every picture is written once');
  const empty = new MemoryBackend(), b = await home(empty); assert.equal(b.repo.fresh, true); const again = new SecondCopy({ ...b, fs, clock: now }); assert.equal((await again.find()).recipes, 1);
  await again.bringBack(); await b.repo.init(); assert.ok(sameContent(b.repo.recipe('rose'), a.repo.recipe('rose'))); assert.equal((await b.repo.deletedRecipes())[0].title, 'Tomato Soup'); assert.equal((await b.repo.versions('soup'))[0].recipe.notes, '');
  assert.equal((await b.photos.blob('ben.jpg')).size, 14); assert.equal((await b.drafts.file('card.jpg')).size, 21); assert.equal((await b.drafts.list())[0].recipe.title, 'Half a card'); assert.equal(new Prefs(b.storage).theme, 'BERRY'); assert.equal(b.repo.cookbooks().length, 1);
});
test('a way back from the second copy that is interrupted begins again at the next start', async () => {
  const fs = new Disk(), a = await home(); await family(a); await new SecondCopy({ ...a, fs, clock: now }).write();
  const node = () => ({ style: {}, dataset: {}, append() {}, replaceChildren() {}, setAttribute() {}, addEventListener() {}, classList: { add() {} } }); globalThis.document = { createElement: node, createElementNS: node, createTextNode: node }; const shout = console.error; console.error = () => {};
  try {
    const backend = new MemoryBackend(), storage = new MemoryStorage();
    const start = async () => { const ctx = { repo: new Repository(backend, now), photos: new PhotoStore(backend), drafts: new DraftStore(backend, now), prefs: new Prefs(storage), backend, storage }; return { ...ctx, back: await openLibrary(node(), { repo: ctx.repo, second: new SecondCopy({ ...ctx, fs, clock: now }) }) }; };
    const save = backend.save; let tried = 0; backend.save = async () => { tried++; throw new Error('no power'); };
    await Promise.race([start(), new Promise((r) => setTimeout(r, 60))]); assert.equal(tried, 1); assert.equal(await backend.load(), null, 'an empty library must not be stored before everything is back');
    backend.save = save; const b = await start(); assert.equal(b.back.recipes, 2); assert.ok(sameContent(b.repo.recipe('rose'), a.repo.recipe('rose'))); assert.equal((await b.photos.blob('ben.jpg')).size, 14); assert.equal((await start()).back, null, 'the next start is an ordinary one');
    const none = new MemoryBackend(), first = new Repository(none, now); assert.equal(await openLibrary(node(), { repo: first, second: new SecondCopy({ ...a, repo: first, backend: none, fs: new Disk(), clock: now }) }), null); assert.ok(first.categories().length > 5, 'a first start has its categories');
  } finally { delete globalThis.document; console.error = shout; }
});
test('a second copy that was cut short never costs the last good one, and "delete everything" empties it', async () => {
  const fs = new Disk(), a = await home(), second = new SecondCopy({ ...a, fs, clock: now }); await family(a); await second.write();
  fs.sick = true; await a.repo.saveRecipe(rec('late', 'Late')); await assert.rejects(second.write()); assert.equal((await new SecondCopy({ ...a, fs }).find()).recipes, 2); fs.sick = false; await second.write(); assert.equal((await second.find()).recipes, 3);
  let forgotten = 0; const browser = { forgetVisits: async () => { forgotten++; } };   // the websites that were opened in the app
  const kept = await new Housekeeping({ ...a, secondCopy: second, browser }, now).eraseEverything(true); assert.equal(kept.recipes, 3); assert.equal(forgotten, 1); assert.equal(a.repo.recipeCount(), 0); assert.ok(await a.photos.exists('rose.jpg'), 'the safety copy still needs it');
  await a.copies.restore(kept.id); assert.equal(a.repo.recipeCount(), 3); await new Housekeeping({ ...a, secondCopy: second }, now).eraseEverything(false);
  assert.equal((await a.photos.all()).length + (await a.backend.originalNames()).length + (await a.backend.keptIds()).length + (await a.copies.all()).length, 0); assert.equal((await second.find()).recipes, 0); assert.ok(![...fs.files.keys()].some((k) => /jpg|history/.test(k)));
});

test('clean-up only ever takes pictures that nothing has used for two days', async () => {
  const h = await home(); await family(h); await h.repo.saveRecipe({ ...h.repo.recipe('rose'), photo: 'new.jpg' }); await h.backend.putPhoto('new.jpg', pic(16)); await h.backend.putPhoto('left.jpg', pic(17)); await h.repo.deleteRecipe('soup'); h.prefs.lastVersion = '1';
  await h.housekeeping.upkeep('1'); assert.ok(await h.photos.exists('left.jpg')); clock += 3 * 86400000; await h.housekeeping.upkeep('1');
  assert.equal(await h.photos.exists('left.jpg'), false); for (const n of [...photoFiles(rose()), 'book.jpg', 'new.jpg']) assert.ok(await h.photos.exists(n), n);
  await h.housekeeping.upkeep('2'); assert.equal((await h.copies.all())[0].reason, 'AFTER_UPDATE');
});
