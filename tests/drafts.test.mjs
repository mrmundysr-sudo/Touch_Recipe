// Unfinished recipes and kept originals (port of the Android DraftStore tests).
import test from 'node:test';
import assert from 'node:assert/strict';
import { MemoryBackend } from '../www/js/data/repo.js';
import { DraftStore } from '../www/js/data/drafts.js';
import { ImportService } from '../www/js/data/importer.js';
import * as R from '../www/js/engine/rescue.js';
import { Recipe } from '../www/js/engine/models.js';

let t = 100; const mk = () => new DraftStore(new MemoryBackend(), () => (t += 10));
const draft = (title, source) => R.newDraft({ recipe: Recipe({ title }), source: source || R.emptySource() });

test('drafts: save, list newest first, reopen unchanged', async () => {
  const s = mk(); const a = await s.save(draft('A')); await s.save(draft('B'));
  assert.deepEqual((await s.list()).map((d) => d.recipe.title), ['B', 'A']);
  assert.equal((await s.get(a.id)).recipe.title, 'A'); assert.equal(await s.count(), 2);
});
test('drafts: edit history survives a save and reload', async () => {
  const s = mk(); let st = R.state(draft('X')); st = R.addIngredients(st, '2 cups flour\n1 egg'); st = R.setTitle(st, 'Pancakes');
  await s.save(st.draft); const back = R.state(await s.get(st.draft.id));
  assert.equal(R.canUndo(back), true); assert.equal(R.undo(back).draft.recipe.title, 'X');
});
test('drafts: discard removes its original files', async () => {
  const s = mk(); const f = await s.saveFile(new Blob(['x']), 'jpg'); const d = await s.save(draft('A', { ...R.emptySource(), kind: 'IMAGE', files: [f] }));
  assert.ok(await s.file(f)); await s.discard(d.id); assert.equal(await s.file(f), null); assert.equal(await s.count(), 0);
});
test('drafts: turning a draft into a recipe keeps the original with the recipe', async () => {
  const s = mk(); const f = await s.saveFile(new Blob(['page']), 'jpg');
  const d = await s.save(draft('A', { ...R.emptySource(), kind: 'IMAGE', files: [f], text: 'line' })); await s.link('recipe-1', d.source, d.helpNotes); await s.drop(d.id);
  assert.equal(await s.count(), 0); const o = await s.forRecipe('recipe-1'); assert.equal(o.source.kind, 'IMAGE'); assert.ok(await s.file(f));
  await s.unlink('recipe-1'); assert.equal(await s.forRecipe('recipe-1'), null); assert.equal(await s.file(f), null);
});
test('drafts: the stored copy of an original is really removed, also on a phone without room; its text and questions stay', async () => {
  const s = mk(), f = await s.saveFile(new Blob(['page']), 'jpg'), c = await s.saveFile(new Blob(['card']), 'jpg'), asked = [{ id: 'q', text: 'How hot?', resolved: false }];
  await s.link('card', { ...R.emptySource(), kind: 'IMAGE', files: [c] }, []); await s.removeFiles('card'); assert.equal(await s.file(c), null);
  await s.link('scan', { ...R.emptySource(), kind: 'IMAGE', files: [f], text: '2 onions' }, asked); const put = s.backend.putDraft.bind(s.backend);
  let full = true; s.backend.putDraft = async (...a) => { if (full || await s.file(f)) throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); return put(...a); };
  await assert.rejects(s.removeFiles('scan')); assert.equal(await s.file(f), null); assert.equal((await s.forRecipe('scan')).source.text, '2 onions', 'the old note stays until there is a new one'); full = false;
  const again = await s.saveFile(new Blob(['page']), 'jpg'); await put('link:scan', { ...(await s.forRecipe('scan')), source: { ...(await s.forRecipe('scan')).source, files: [again] } }); s.backend.putDraft = async (...a) => { if (await s.file(again)) throw new Error('full'); return put(...a); };
  await s.removeFiles('scan'); assert.equal(await s.file(again), null); const o = await s.forRecipe('scan'); assert.equal(await s.file(f), null); assert.deepEqual([o.source.text, o.source.files, o.helpNotes], ['2 onions', [], asked]);
});
test('drafts: links never show up as unfinished recipes', async () => {
  const s = mk(); await s.link('r9', { ...R.emptySource(), kind: 'TEXT', text: 'hello' }, []); assert.equal(await s.count(), 0); assert.equal((await s.allLinked()).length, 1);
});
test('questions of a recipe: two that are ticked one right after the other are both answered', async () => {
  const s = mk(), asked = ['How many eggs?', 'Which pan?', 'How long?'].map((text, i) => ({ id: `q${i}`, text, lineId: null, resolved: false }));
  await s.link('pie', { ...R.emptySource(), kind: 'TEXT', text: 'pie' }, asked); const tick = (id) => s.updateHelp('pie', (l) => l.map((x) => (x.id === id ? { ...x, resolved: true } : x)));
  await Promise.all([tick('q0'), tick('q2')]);
  assert.deepEqual((await s.forRecipe('pie')).helpNotes.map((n) => n.resolved), [true, false, true]);
  await s.updateHelp('nobody', () => { throw new Error('there is nothing to change'); }); await tick('q1'); assert.ok((await s.forRecipe('pie')).helpNotes.every((n) => n.resolved));
});
test('import: text import keeps the pasted text as the original', async () => {
  const imp = new ImportService({ photos: null, originals: mk(), clock: () => 5 });
  const d = await imp.import({ type: 'text', text: 'Pancakes\nIngredients\n2 cups flour\nMethod\nMix.' });
  assert.equal(d.source.kind, 'TEXT'); assert.ok(d.source.text.includes('2 cups flour')); assert.equal(d.source.capturedAt, 5);
});

test('an unfinished recipe from a backup or an older version that lacks a list opens all the same', () => {
  const st = R.state({ id: 'old', recipe: Recipe({ title: 'Lemon Bars', ingredients: [], directions: [] }), source: { kind: 'IMAGE', files: ['card.jpg'] } });
  assert.equal(R.canUndo(st), false); assert.equal(R.canRedo(st), false); assert.deepEqual(R.findings(st.draft), []); assert.equal(R.openQuestions(st.draft), 0);
  assert.deepEqual(st.draft.source.files, ['card.jpg']); assert.equal(R.sourceIsEmpty(st.draft.source), false);
  assert.equal(R.canUndo(R.setTitle(st, "Rose's Lemon Bars")), true);
});
