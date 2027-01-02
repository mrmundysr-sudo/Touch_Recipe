// A recipe being written, and one that was just brought in: neither may be lost when the app is closed, the phone is full, or another one begins.
import test from 'node:test';
import assert from 'node:assert/strict';
import { MemoryBackend } from '../www/js/data/repo.js';
import { DraftStore } from '../www/js/data/drafts.js';
import { EditorStore, ImportSession, NO_ROOM } from '../www/js/data/atwork.js';
import { EditRow, rowsOf, split, join, move, toggleHeader, editedIngredients, editedSteps, formOf, intoRecipe, problems, hasWords } from '../www/js/engine/editrows.js';
import { emptySource, newDraft, openName } from '../www/js/engine/rescue.js';
import { Direction, FamilyStory, Ingredient, Recipe } from '../www/js/engine/models.js';

const ing = (...l) => l.map((text) => Ingredient({ text })), steps = (...l) => l.map((text) => Direction({ text }));
const recipe = (title, o = {}) => Recipe({ title, ingredients: ing('2 cups flour'), directions: steps('Bake for 20 minutes.'), ...o });
const page = (url, o = {}) => ({ ...emptySource(), kind: 'WEB', url, text: 'page', ...o });
const arrived = (title, url, o = {}) => ({ recipe: recipe(title), method: 'JSON_LD', confidence: 'HIGH', warnings: [], unplaced: [], imageCandidates: [], source: page(url), ...o });
const open = (r, editId = null, o = {}) => ({ editId, recipe: r, sourceText: '', source: emptySource(), imageCandidates: [], helpNotes: [], ...o });
let clock = 1000; const now = () => ++clock;
async function phone(backend = new MemoryBackend()) { const drafts = new DraftStore(backend, now), editor = new EditorStore(drafts, now), session = new ImportSession(drafts, editor, now); await editor.load(); await session.load(); return { backend, drafts, editor, session, again: () => phone(backend) }; }
const photos = { saveBlob: async () => 'dish.jpg' }, titles = async (h) => (await h.drafts.list()).map((d) => d.recipe.title).sort();
const full = (h) => { const put = h.backend.putDraft; h.backend.putDraft = async () => { throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); }; return () => { h.backend.putDraft = put; }; };

test('lines: Enter splits, a pasted list becomes its lines, Backspace joins, a line can move', () => {
  const rows = [EditRow('2 cups flour'), EditRow('1 egg, beaten')], [a, b] = rows;
  const cut = split(rows, b.id, '1 egg,\nbeaten'); assert.deepEqual(cut.rows.map((r) => r.text), ['2 cups flour', '1 egg,', 'beaten']); assert.equal(cut.rows[1].id, b.id); assert.equal(cut.focus, cut.rows[2].id); assert.equal(cut.caret, 0);
  const list = split(rows, a.id, '2 cups flour\r\n\r\n1 tsp salt\n  1 cup milk \n'); assert.deepEqual(list.rows.map((r) => r.text), ['2 cups flour', '1 tsp salt', '1 cup milk', '1 egg, beaten']); assert.equal(list.caret, '1 cup milk'.length);
  const back = join(cut.rows, cut.rows[2].id); assert.deepEqual(back.rows.map((r) => r.text), ['2 cups flour', '1 egg, beaten']); assert.equal(back.caret, '1 egg, '.length); assert.equal(back.focus, b.id);
  assert.equal(join(rows, a.id), null, 'nothing above the first line'); assert.equal(join(toggleHeader(rows, a.id), b.id), null, 'a section title is left alone');
  assert.deepEqual(move(rows, 1, 0).map((r) => r.id), [b.id, a.id]); assert.equal(move(rows, 0, 5), rows);
});

test('editing a line leaves its tick, its picture and an unchanged timer alone; a new time sets the timer', () => {
  const before = [Ingredient({ text: '1 egg', checked: true }), Ingredient({ text: 'salt' })], rows = rowsOf(before); rows[0].text = '2 eggs ';
  const after = editedIngredients(before, [rows[1], rows[0], EditRow('pepper')]); assert.deepEqual(after.map((i) => [i.text, i.checked]), [['salt', false], ['2 eggs', true], ['pepper', false]]); assert.equal(after[1].id, before[0].id);
  const cook = [Direction({ text: 'Bake for 20 minutes.', timerSeconds: 1200, image: 'oven.jpg' }), Direction({ text: 'Rest it.', timerSeconds: 90, image: 'rest.jpg' })], lines = rowsOf(cook); lines[0].text = 'Bake for 35 minutes.';
  const done = editedSteps(cook, lines); assert.deepEqual(done.map((d) => [d.timerSeconds, d.image]), [[2100, 'oven.jpg'], [90, 'rest.jpg']], 'a timer set by hand stays when the words did');
  assert.equal(editedSteps(cook, toggleHeader(lines, lines[0].id))[0].timerSeconds, null, 'a title has no timer');
});

test('the review page changes only what it shows', () => {
  const r = recipe('Molasses Cookies', { rating: 5, favorite: true, variationOf: 'x', sourceName: 'Good Food', sourceUrl: 'https://good.example/molasses', servings: 12, prepMinutes: 20,
    directions: [Direction({ text: 'Roll them.', image: 'roll.jpg' })], family: FamilyStory({ from: 'Grandma Rose', since: '1962', story: 'Every Christmas Eve.' }) });
  assert.deepEqual(intoRecipe(formOf(r), r), r, 'nothing changed: nothing changes');
  const f = { ...formOf(r), title: ' Ginger Cookies ', servings: '24', from: 'Rose', ingredients: [...formOf(r).ingredients, EditRow('  ')] }, out = intoRecipe(f, r);
  assert.equal(out.title, 'Ginger Cookies'); assert.equal(out.servings, 24); assert.equal(out.family.from, 'Rose'); assert.equal(out.family.story, 'Every Christmas Eve.'); assert.equal(out.directions[0].image, 'roll.jpg'); assert.equal(out.rating, 5); assert.equal(out.variationOf, 'x'); assert.equal(out.ingredients.length, 1);
  assert.equal(intoRecipe({ ...f, sourceText: 'https://www.other.example/a' }, r).sourceName, 'other.example'); assert.equal(intoRecipe({ ...f, sourceText: 'Aunt May' }, r).sourceUrl, 'https://good.example/molasses');
  assert.deepEqual(problems(formOf(Recipe())), ['Add a title.', 'Add at least one ingredient or direction.']); assert.equal(hasWords(Recipe()), false);
});

test('what is being written is still there after the app was closed, and is never written over by another recipe', async () => {
  const h = await phone(), r = recipe('Rye Bread'); assert.equal(await h.editor.save(open(r, null, { sourceText: 'Aunt May' })), true); assert.equal(await h.drafts.count(), 0, 'it is not listed twice');
  const b = await h.again(); assert.equal(b.editor.find().recipe.title, 'Rye Bread'); assert.equal(b.editor.find().sourceText, 'Aunt May'); assert.equal(b.editor.find('other'), null);
  assert.equal(await b.editor.save(open(recipe('Soup'))), true); assert.equal(b.editor.open.recipe.title, 'Soup'); assert.deepEqual(await titles(b), ['Rye Bread'], 'the one that was open waits with the unfinished recipes'); assert.equal((await b.drafts.list())[0].id, openName(r));
  const c = await b.again(), d = (await c.drafts.list())[0]; assert.equal(await c.editor.takeUp(d), true); assert.equal(c.editor.open.recipe.title, 'Rye Bread'); assert.equal(c.editor.open.sourceText, 'Aunt May'); assert.deepEqual(await titles(c), ['Soup'], 'the one that was open waits instead');
  await c.editor.clear(); assert.equal((await c.again()).editor.open, null);
});

test('a blank page is not worth keeping, and a full phone says so without losing anything', async () => {
  const h = await phone(); await h.editor.save(open(Recipe())); assert.equal(h.editor.open, null);
  await h.editor.save(open(recipe('Rye Bread'))); const room = full(h); assert.equal(await h.editor.save(open(h.editor.open.recipe, null, { sourceText: 'x' })), false); assert.equal(await h.editor.setAside(), false); assert.equal(h.editor.open.recipe.title, 'Rye Bread');
  assert.equal(await h.editor.save(open(recipe('Soup'))), false, 'another recipe has to wait then'); assert.equal(h.editor.open.recipe.title, 'Rye Bread'); assert.equal((await h.again()).editor.open.recipe.title, 'Rye Bread');
  room(); assert.equal(await h.editor.setAside(), true); assert.deepEqual(await titles(h), ['Rye Bread']);
});

test('a recipe that was brought in waits through a restart, with its picture and what was said about it', async () => {
  const h = await phone(), said = { field: 'servings', message: 'No servings given.', severity: 'INFO' };
  const got = await h.session.receive(arrived('Apple Pie', 'https://pie.example/apple', { warnings: [said], dishPhotoBlob: new Blob(['x']) }), photos); assert.equal(got.moved, null); assert.equal(h.session.photoFile, 'dish.jpg');
  await h.session.queue; const b = await h.again(); assert.equal(b.session.draft.recipe.title, 'Apple Pie'); assert.deepEqual(b.session.draft.warnings, [said]); assert.equal(b.session.photoFile, 'dish.jpg'); assert.equal(b.session.draft.source.url, 'https://pie.example/apple'); assert.equal(await b.drafts.count(), 0);
});

test('the next import never pushes the one before it out; reading the same page again replaces it', async () => {
  const h = await phone(); await h.session.receive(arrived('Apple Pie', 'https://pie.example/apple'), photos);
  const same = await h.session.receive(arrived('Apple Pie', 'https://www.pie.example/apple/'), photos); assert.equal(same.moved, null); assert.equal(await h.drafts.count(), 0);
  const other = await h.session.receive(arrived('Soup', 'https://soup.example/'), photos); assert.equal(other.moved, 'Apple Pie'); assert.equal(h.session.draft.recipe.title, 'Soup'); assert.deepEqual(await titles(h), ['Apple Pie']);
  // corrected already: the corrections are what is kept, once
  await h.editor.save(open({ ...h.session.draft.recipe, title: 'Tomato Soup' })); assert.equal(h.editor.isOf(h.session.draft), true); const third = await h.session.receive(arrived('Bread', 'https://bread.example/'), photos);
  assert.equal(third.moved, 'Soup'); assert.deepEqual(await titles(h), ['Apple Pie', 'Tomato Soup']); assert.equal(h.editor.open, null);
});

test('a recipe put aside knows when, so the newest of the unfinished recipes comes first', async () => {
  const h = await phone(), from = clock; for (const t of ['Apple Pie', 'Soup', 'Bread']) { await h.session.receive(arrived(t, `https://${t.length}.example/`), photos); await h.session.setAside(); }
  const l = await h.drafts.list(); assert.deepEqual(l.map((d) => d.recipe.title), ['Bread', 'Soup', 'Apple Pie']); assert.ok(l.every((d) => d.updatedAt > from && d.createdAt > from), JSON.stringify(l.map((d) => [d.createdAt, d.updatedAt])));
});

test('when the phone is full the recipe that waits stays, and the new one is not taken', async () => {
  const h = await phone(); await h.session.receive(arrived('Apple Pie', 'https://pie.example/apple'), photos); await h.session.queue; const room = full(h);
  assert.equal(await h.session.receive(arrived('Soup', 'https://soup.example/'), photos), null); assert.equal(h.session.draft.recipe.title, 'Apple Pie'); assert.match(NO_ROOM, /Nothing was lost/);
  room(); assert.equal((await h.session.receive(arrived('Soup', 'https://soup.example/'), photos)).moved, 'Apple Pie');
  const noPicture = await h.session.receive(arrived('Cake', 'https://cake.example/', { dishPhotoBlob: new Blob(['x']) }), { saveBlob: async () => null }); assert.equal(noPicture.draft.warnings.at(-1).field, 'photo', 'a picture that could not be kept is said, not dropped quietly');
});

test('a picture two unfinished recipes share stays until the last of them is gone', async () => {
  const h = await phone(), f = await h.drafts.saveFile(new Blob(['card']), 'jpg'), source = { ...emptySource(), kind: 'IMAGE', files: [f] };
  const a = await h.drafts.save(newDraft({ recipe: recipe('Front'), source })), b = await h.drafts.save(newDraft({ recipe: recipe('Back'), source })); await h.drafts.link('saved', source, [{ id: 'q', text: 'Which flour?' }]);
  await h.drafts.discard(a.id); await h.drafts.discard(b.id); assert.ok(await h.drafts.file(f), 'a saved recipe still shows it');
  await h.drafts.removeFiles('saved'); assert.equal(await h.drafts.file(f), null); const left = await h.drafts.forRecipe('saved'); assert.deepEqual(left.source.files, []); assert.equal(left.helpNotes.length, 1);
});
