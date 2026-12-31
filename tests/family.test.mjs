// The family's side of a recipe, words not saved yet, the converter, timers, and the clean-up of files. Small rules that people notice when they are wrong.
import { readFileSync } from 'node:fs';
import { stillLifeOf, turnOf } from '../www/js/engine/stilllife.js';
import test from 'node:test';
import assert from 'node:assert/strict';
import * as H from '../www/js/engine/heritage.js';
import { Recipe, Ingredient, Direction, FamilyStory, Memory, familyIsEmpty } from '../www/js/engine/models.js';
import { filter, Sort } from '../www/js/engine/search.js';
import { readAmount, convertFood } from '../www/js/engine/convert.js';
import * as T from '../www/js/engine/timer.js';
import { flowing } from '../www/js/screens/utility.js';
import { addressIn } from '../www/js/screens/import.js';
import { ImportService } from '../www/js/data/importer.js';
import { Repository, MemoryBackend } from '../www/js/data/repo.js';
import { PhotoStore } from '../www/js/data/photos.js';
import { DraftStore } from '../www/js/data/drafts.js';
import { Prefs, MemoryStorage } from '../www/js/data/prefs.js';
import { SafetyCopies } from '../www/js/data/copies.js';
import { Housekeeping } from '../www/js/data/housekeeping.js';
import { newDraft } from '../www/js/engine/rescue.js';

globalThis.localStorage = new MemoryStorage();
const { keepWords, unsavedPhotos, forgetAllWords } = await import('../www/js/data/unsaved.js');
const roast = (o = {}) => Recipe({ id: 'roast', title: 'Sunday Pot Roast', categoryIds: ['b_dinner'], ingredients: [Ingredient({ id: 'i1', text: '3 lb chuck roast', checked: true })], directions: [Direction({ id: 'd1', text: 'Brown it.', image: 'step.jpg' })], ...o });

test('who a recipe is from reads like a sentence, however much is known', () => {
  assert.equal(H.byLine(null), ''); assert.equal(H.byLine(FamilyStory({})), ''); assert.equal(H.byLine(FamilyStory({ from: ' Grandma Rose ' })), 'From Grandma Rose');
  assert.equal(H.byLine(FamilyStory({ from: 'Grandma Rose', since: '1962' })), 'From Grandma Rose, since 1962'); assert.equal(H.byLine(FamilyStory({ since: 'the 1930s' })), 'Since the 1930s');
  assert.equal(H.byLine(FamilyStory({ from: 'Rose', since: 'since the war' })), 'From Rose, since the war');       // the word was typed into the field, too
  assert.equal(H.fromLine(FamilyStory({ from: 'Uncle Tony', since: '1980' })), 'From Uncle Tony'); assert.equal(H.fromLine(FamilyStory({ since: '1980' })), null); assert.equal(H.fromLine(null), null);
});

test('days are said the way people say them', () => {
  assert.equal(H.dayText('2026-12-30', '2026-12-30'), 'Today'); assert.equal(H.dayText('2026-12-31', '2027-01-01'), 'Yesterday'); assert.equal(H.dayText('1962-12-24', '2026-12-30'), 'December 24, 1962');
  assert.equal(H.dayText('', '2026-12-30'), ''); assert.equal(H.dayText(null, '2026-12-30'), ''); assert.equal(H.dayText('one Easter', '2026-12-30'), 'one Easter');
  assert.match(H.momentText(new Date(2026, 11, 30, 15, 41).getTime(), '2026-12-30'), /^today, 3:41\sPM$/); assert.match(H.momentText(new Date(2026, 11, 24, 9, 5).getTime(), '2026-12-30'), /^December 24, 2026, 9:05\sAM$/);
});

test('a memory is added, changed and taken away without touching the rest, and an empty page is none', () => {
  const one = Memory({ id: 'm1', date: '2025-12-24', text: 'Ben ate nine.' }), two = Memory({ id: 'm2', date: '2026-04-05', text: 'Easter.' });
  let r = H.withMemory(H.withMemory(roast(), one), two); assert.deepEqual(H.memoriesByDate(r.family).map((m) => m.id), ['m2', 'm1']);
  r = H.withMemory(r, { ...one, text: 'Ben ate ten.' }); assert.equal(r.family.memories.length, 2); assert.equal(r.family.memories.find((m) => m.id === 'm1').text, 'Ben ate ten.');
  r = H.withStory(r, (f) => ({ ...f, from: 'Grandma Rose' })); assert.equal(r.family.memories.length, 2); assert.equal(r.title, 'Sunday Pot Roast');
  r = H.withStory(r, (f) => ({ ...f, from: '', memories: [] })); assert.equal(r.family, null);
});

test('a variation starts as the recipe, with a life of its own', () => {
  const base = H.withMemory(roast({ favorite: true, rating: 5, family: FamilyStory({ from: 'Grandma Rose', story: 'Every Sunday.' }) }), Memory({ id: 'm1', date: '2025-12-24', text: 'Nine.' })), v = H.asVariation(base, 5);
  assert.equal(v.title, 'Sunday Pot Roast (my version)'); assert.equal(v.variationOf, 'roast'); assert.equal(v.variationOfTitle, 'Sunday Pot Roast'); assert.equal(v.favorite, false); assert.equal(v.rating, null); assert.equal(v.createdAt, 5);
  assert.notEqual(v.id, base.id); assert.notEqual(v.ingredients[0].id, 'i1'); assert.equal(v.ingredients[0].checked, false); assert.notEqual(v.directions[0].id, 'd1'); assert.equal(v.directions[0].image, 'step.jpg');
  assert.equal(v.family.from, 'Grandma Rose'); assert.equal(v.family.memories.length, 0); assert.equal(base.family.memories.length, 1);       // the memories stay where they were made
  const w = H.asVariation(v, 6); assert.equal(w.variationOf, 'roast'); assert.equal(w.variationOfTitle, 'Sunday Pot Roast');                  // a version of a version still belongs to the first
  const plain = H.asVariation(roast({ family: FamilyStory({ memories: [Memory({ id: 'm', date: '', text: 'x' })] }) })); assert.equal(plain.family, null); assert.ok(familyIsEmpty(plain.family));
});

test('the painting that stands in for a photo is the same on both kinds of phone', () => {
  assert.deepEqual(['roast', 'soup', 'plums', '3b1c9f7e-7d3c-4d6a-9b1f-2f0d7f4d8a11', ''].map((id) => turnOf(id, 4)), [1, 3, 3, 0, 0]);           // Java's hashCode of the id, modulo four
  const wrong = JSON.parse(readFileSync('tests/fixtures/stills.json', 'utf8')).map((e) => [e.title, e.piece, stillLifeOf(e.title, e.categories, e.id)]).filter(([, want, got]) => want !== got);
  assert.deepEqual(wrong, []);                                                                                                                       // read by the Android app too (KitchenNotesTest)
});

test('the Family tab shows what somebody gave or told, and nothing else', () => {
  const all = [roast({ family: FamilyStory({ from: 'Grandma Rose' }) }), Recipe({ id: 'b', title: 'Tacos', family: FamilyStory({}) }), Recipe({ id: 'c', title: 'Soup' })], cats = [];
  assert.deepEqual(filter(all, cats, '', null, false, Sort.TITLE, true).map((r) => r.id), ['roast']); assert.equal(filter(all, cats, '', null, false, Sort.TITLE).length, 3);
});

test('words in a sheet that was swiped away are there again, unless the recipe has changed meanwhile', () => {
  const start = { text: '', photo: '' }; let w = keepWords('memory:roast', start); assert.equal(w.continued, false); w.set({ text: 'Mia made the gravy', photo: 'mia.jpg' });
  w = keepWords('memory:roast', start); assert.equal(w.continued, true); assert.equal(w.value.text, 'Mia made the gravy'); assert.deepEqual(unsavedPhotos(), ['mia.jpg']);
  assert.equal(keepWords('memory:soup', start).continued, false); assert.equal(keepWords('memory:roast', { text: 'other', photo: '' }).continued, false);
  w.startOver(); assert.deepEqual(w.value, start); assert.equal(keepWords('memory:roast', start).continued, false);
  w.set({ text: 'again', photo: '' }); w.set({ ...start }); assert.equal(keepWords('memory:roast', start).continued, false);                       // typed and taken back: nothing to bring up
  w.set({ text: 'saved', photo: '' }); w.done(); assert.equal(keepWords('memory:roast', start).continued, false); w.set({ text: 'x', photo: 'y.jpg' }); forgetAllWords(); assert.deepEqual(unsavedPhotos(), []);
});

test('the converter takes amounts the way a recipe writes them', () => {
  assert.deepEqual(['1 1/2', '½', '1½', '2', '2.5', '2,5', ' 3/4 ', '.5'].map(readAmount), [1.5, 0.5, 1.5, 2, 2.5, 2.5, 0.75, 0.5]); assert.deepEqual(['', 'a cup', '1-2', '2 cups', '1/0', null].map(readAmount), [null, null, null, null, null, null]);
  assert.equal(convertFood(1, 'cup', 'g', 120), '120 g'); assert.equal(convertFood(250, 'g', 'cup', 200), '1 1/4 (1.25) cup'); assert.equal(convertFood(8, 'tbsp', 'oz', 227), '4 (4.00) oz'.replace(' (4.00)', '')); assert.equal(convertFood(1, 'lb', 'g', 120), '454 g');
});

test('one more minute counts from what is left, running, paused or over', () => {
  const run = T.start(T.withDuration(60), 1000), more = T.plus(run, 60_000, 31_000); assert.equal(T.remaining(more, 31_000), 90_000); assert.equal(T.remaining(more, 41_000), 80_000); assert.equal(more.totalMs, 120_000);
  const held = T.plus(T.pause(run, 21_000), 60_000, 500_000); assert.equal(T.timerRunning(held), false); assert.equal(T.remaining(held, 900_000), 100_000);
  const over = T.plus(run, 60_000, 200_000); assert.equal(T.remaining(over, 200_000), 60_000); assert.equal(T.timerRunning(over), true); assert.equal(over.totalMs, 60_000);
});

test('a license reads as paragraphs, with not a word lost', () => {
  const text = 'SIL OPEN FONT LICENSE\nVersion 1.1\n\nThe goals of the Open Font License are to stimulate worldwide\ndevelopment of collaborative font projects.\n-----------\n1) Neither the Font Software nor any of its individual components\n2) Original or Modified Versions', out = flowing(text);
  assert.deepEqual(out, ['SIL OPEN FONT LICENSE\nVersion 1.1', 'The goals of the Open Font License are to stimulate worldwide development of collaborative font projects.', '———', '1) Neither the Font Software nor any of its individual components\n2) Original or Modified Versions']);
  const bare = (s) => s.replace(/[-—\s]+/g, ' ').trim(); assert.equal(bare(out.join(' ')), bare(text));
});

test('a copied web address is found in the words around it, and a number is not one', () => {
  const im = new ImportService({}), at = (t) => addressIn(im, t);
  assert.equal(at('https://example.com/soup'), 'https://example.com/soup'); assert.equal(at('Look at this! https://example.com/soup.'), 'https://example.com/soup'); assert.equal(at('example.com/soup'), 'https://example.com/soup'); assert.equal(at('(see https://example.com/a?b=1&c=2)'), 'https://example.com/a?b=1&c=2');
  assert.deepEqual(['', null, '3.5', '1.5.1', 'butter', '2 cups flour', 'mailto:rose@example.com', 'rose@example.com', 'x'.repeat(3001)].map(at), Array(9).fill(null)); assert.equal(at('192.168.1.20/recipe'), 'https://192.168.1.20/recipe');
});

test('files nobody needs go after two tidy-ups, files in use never do', async () => {
  let now = 1_700_000_000_000; const DAY = 24 * 3600 * 1000, backend = new MemoryBackend(), repo = await new Repository(backend, () => now).init(), photos = new PhotoStore(backend), drafts = new DraftStore(backend, () => now), prefs = new Prefs(new MemoryStorage()), copies = new SafetyCopies({ repo, prefs, drafts, clock: () => now });
  const keep = new Housekeeping({ repo, photos, drafts, prefs, copies, backend, importSession: { draft: { recipe: Recipe({ photo: 'waiting.jpg' }) } } }, () => now), pic = () => new Blob([new Uint8Array(9)], { type: 'image/jpeg' });
  await repo.saveRecipe(roast({ photo: 'cover.jpg' })); for (const n of ['cover.jpg', 'step.jpg', 'waiting.jpg', 'idle.jpg']) await backend.putPhoto(n, pic());
  for (const n of ['card.jpg', 'half.jpg', 'thrown-away.jpg']) await backend.putOriginal(n, pic());
  const source = (f) => ({ kind: 'IMAGE', url: null, files: [f], text: '', capturedAt: 0, cleaned: [], dishPhoto: null }); await drafts.link('roast', source('card.jpg'), []); await drafts.save(newDraft({ id: 'open', recipe: Recipe({ id: 'x', title: 'Half' }), source: source('half.jpg') }));
  await repo.flush(); await keep.upkeep('1'); assert.equal((await backend.photoNames()).length, 4); assert.equal((await backend.originalNames()).length, 3);                    // seen idle for the first time: nothing goes yet
  now += DAY; await keep.upkeep('1'); assert.equal((await backend.photoNames()).length, 4);
  now += 2 * DAY; await keep.upkeep('1'); assert.deepEqual((await backend.photoNames()).sort(), ['cover.jpg', 'step.jpg', 'waiting.jpg']); assert.deepEqual((await backend.originalNames()).sort(), ['card.jpg', 'half.jpg']);
  await repo.deleteRecipe('roast'); now += 3 * DAY; await keep.upkeep('1'); now += 3 * DAY; await keep.upkeep('1'); assert.deepEqual((await backend.photoNames()).sort(), ['cover.jpg', 'step.jpg', 'waiting.jpg']); assert.ok((await backend.originalNames()).includes('card.jpg'));       // it may still come back
});

test('a recipe goes in and out of a category by itself', async () => {
  const repo = await new Repository(new MemoryBackend()).init(); await repo.saveRecipe(roast()); const before = repo.recipe('roast').updatedAt;
  await repo.setInCategory('roast', 'b_soups', true); await repo.setInCategory('roast', 'b_soups', true); assert.deepEqual(repo.recipe('roast').categoryIds, ['b_dinner', 'b_soups']);
  await repo.setInCategory('roast', 'b_dinner', false); assert.deepEqual(repo.recipe('roast').categoryIds, ['b_soups']); assert.equal(repo.versionCount('roast'), 0); assert.equal(repo.recipe('roast').updatedAt, before); await repo.setInCategory('gone', 'b_dinner', true);
});
