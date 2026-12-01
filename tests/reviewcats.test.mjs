// Categories in the review screens (photos, PDFs, text, recordings, files): the app's first sort, the box guess, the model that replays
// boxes / category changes / swipes / erases, and the text handed to the importer. Synthetic pages only: no photos, no network.
import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeReads } from '../www/js/engine/readmerge.js';
import { resolve, assembleLines, linesOfIds, wordLook } from '../www/js/engine/recstate.js';
import { plainDocument } from '../www/js/data/pages.js';
import { catsForLines, guessBoxCategory } from '../www/js/engine/recipeguess.js';
import { linesToText, resolve as resolveCats } from '../www/js/engine/livesel.js';
import * as Text from '../www/js/engine/textparser.js';

const H = 0.02;
const mkLine = (text, y, h = H) => { const toks = text.split(/\s+/).filter(Boolean); const total = toks.reduce((n, t) => n + t.length, 0) + toks.length - 1; let x = 0.05; const words = toks.map((t) => { const w = 0.9 * (t.length / total); const box = { x, y, w, h }; x += 0.9 * ((t.length + 1) / total); return { text: t, box }; }); return { text, conf: 0.9, box: { x: 0.05, y, w: 0.9, h }, words }; };
const mkFrame = (id, texts, blue = true) => { const ls = texts.map((t, i) => mkLine(t, 0.05 + i * 0.04)); const m = mergeReads({ lines: ls }, { lines: ls }); return { id, width: 1000, height: 2000, lines: m.lines.map((l) => ({ ...l, bubbled: blue })) }; };
const W = 1000;
const RECIPE = ['Smoky Weeknight Chili', 'Prep Time: 15 minutes', 'Cook Time: 45 minutes', 'Ingredients', '2 tablespoons olive oil', '1 large onion, diced', 'Directions', '1. Heat the oil in a large pot over medium heat and cook the onion until soft.', '2. Add the garlic and cook one minute more.', 'Notes', 'Keeps four days in the fridge.'];
const RECT = { x: 0, y: 0, w: 1, h: 1 };
// the ids of the given words on one named line (so 'oil' in the ingredient is not 'oil' in the directions)
const idsOf = (res, text, line = null) => [...res.view.lines.values()].filter((l) => !line || l.text === line).flatMap((l) => l.words.filter((w) => text.split(' ').includes(w.text)).map((w) => w.id));
const OIL = '2 tablespoons olive oil';
const catOfWord = (res, text) => { const w = [...res.view.words.values()].find((x) => x.text === text); return res.state.get(w.id)?.cat; };

test('first sort: headings set the section, the first short line is the title, meta lines are time', () => {
  assert.deepEqual(catsForLines(RECIPE), ['title', 'time', 'time', 'ingredients', 'ingredients', 'ingredients', 'steps', 'steps', 'steps', 'notes', 'notes']);
  assert.deepEqual(catsForLines(['Ingredients', '1 cup flour', 'For the sauce', '2 eggs']), ['ingredients', 'ingredients', 'ingredients', 'ingredients'], 'a sub-heading keeps the section');
  assert.deepEqual(catsForLines(['Method', 'Mix well and set aside for ten minutes until it thickens.', 'then stir again']), ['steps', 'steps', 'steps'], 'a wrapped line stays in its section');
});

test('box guess: reads the lines in the box', () => {
  const g = (texts, prev = null, o = {}) => guessBoxCategory(texts.map((t) => ({ text: t, h: o.h || 0.02 })), prev, o);
  assert.equal(g(['2 tablespoons olive oil', '1 large onion, diced', '3 cloves garlic, minced']).id, 'ingredients');
  assert.equal(g(['1. Heat the oil in a large pot over medium heat and cook the onion until soft.', 'Add the garlic and cook one minute more.']).id, 'steps');
  assert.equal(g(['Prep Time: 15 minutes', 'Cook Time: 45 minutes']).id, 'time');
  assert.equal(g(['Notes', 'Keeps four days in the fridge.']).id, 'notes');
  assert.equal(g(['Smoky Weeknight Chili'], null, { h: 0.04, medianH: 0.02 }).id, 'title', 'taller text is a title');
  const v = g(['Something hard to place'], 'ingredients'); assert.equal(v.confident, false); assert.equal(v.id, 'steps', 'default sequence continues after the previous box');
});

test('the review starts sorted and coloured; the model replays box, category change, swipe and erase', () => {
  const doc = plainDocument([mkFrame('f0', RECIPE)]);
  let r = resolve(doc, [], W);
  assert.equal(r.chosen, false);
  assert.deepEqual(['Smoky', 'Prep', 'olive', 'Heat', 'Keeps'].map((t) => catOfWord(r, t)), ['title', 'time', 'ingredients', 'steps', 'notes']);
  assert.equal(wordLook(r, [...r.view.words.values()][0]).cat, 'title');
  // a box with a guessed category, then a category change: the box's words follow
  const ids = idsOf(r, 'olive oil', OIL);
  r = resolve(doc, [{ type: 'box', id: 'b1', ids, cat: 'notes', rect: RECT }], W);
  assert.equal(r.chosen, true); assert.equal(r.active, 'notes'); assert.equal(catOfWord(r, 'olive'), 'notes'); assert.equal(catOfWord(r, 'onion,'), 'ingredients');
  r = resolve(doc, [{ type: 'box', id: 'b1', ids, cat: 'notes', rect: RECT }, { type: 'cat', boxId: 'b1', cat: 'steps' }], W);
  assert.equal(catOfWord(r, 'olive'), 'steps'); assert.equal(r.active, 'steps');
  // newest box wins on overlap; a swipe to the left takes words out; erase clears the page
  const two = idsOf(r, 'oil 2', OIL); // overlaps 'oil' from the first box
  r = resolve(doc, [{ type: 'box', id: 'b1', ids, cat: 'notes', rect: RECT }, { type: 'box', id: 'b2', ids: two, cat: 'time', rect: RECT }, { type: 'cat', boxId: 'b1', cat: 'steps' }], W);
  assert.equal(catOfWord(r, 'oil'), 'time', 'the newer box owns the shared word'); assert.equal(catOfWord(r, 'olive'), 'steps');
  r = resolve(doc, [{ type: 'mark', mode: 'remove', ids: idsOf(r, 'Heat', RECIPE[7]) }], W);
  assert.equal(catOfWord(r, 'Heat'), undefined);
  r = resolve(doc, [{ type: 'eraseFrame', fi: 0 }], W); assert.equal(r.keptWords, 0);
  // old-style actions without a category still work (kept words, a category is filled in)
  r = resolve(doc, [{ type: 'mark', mode: 'remove', ids: idsOf(r, 'Heat', RECIPE[7]) }, { type: 'mark', mode: 'add', ids: idsOf(r, 'Heat', RECIPE[7]) }], W);
  assert.ok(catOfWord(r, 'Heat'));
});

test('lines and text: one line per category change; headings are not repeated; the importer reads the result', () => {
  const doc = plainDocument([mkFrame('f0', RECIPE)]);
  const r = resolve(doc, [], W);
  const lines = assembleLines(r);
  assert.deepEqual(lines.map((l) => l.cat), ['title', 'time', 'time', 'ingredients', 'ingredients', 'ingredients', 'steps', 'steps', 'steps', 'notes', 'notes']);
  const text = linesToText(lines);
  assert.equal((text.match(/^Ingredients$/gm) || []).length, 1, 'the selected "Ingredients" heading is not written twice');
  assert.equal((text.match(/^Directions$/gm) || []).length, 1); assert.equal((text.match(/^Notes$/gm) || []).length, 1);
  const d = Text.parse(text, 'OCR', null).recipe;
  assert.equal(d.title, 'Smoky Weeknight Chili'); assert.equal(d.prepMinutes, 15); assert.equal(d.cookMinutes, 45);
  assert.equal(d.ingredients.filter((i) => !i.header).length, 2); assert.equal(d.directions.filter((i) => !i.header).length, 2);
  assert.match(d.notes, /Keeps four days/);
  assert.deepEqual(linesOfIds(r, idsOf(r, 'olive oil', OIL)).map((l) => l.text), ['olive oil']);
});

test('shared rules: times printed on one line are split one per line; the start can be seeded; chosen is tracked', () => {
  const t = linesToText([{ cat: 'title', text: 'Pecan Pie' }, { cat: 'time', text: 'Yield: 8 servings Prep Time: 5 minutes Bake Time: 60 to 70 minutes Cool Time: 2 hours' }, { cat: 'ingredients', text: '1 cup Karo' }, { cat: 'steps', text: 'Preheat oven to 350F.' }]);
  assert.match(t, /^Pecan Pie\n\nYield: 8 servings\nPrep Time: 5 minutes\nBake Time: 60 to 70 minutes\nCool Time: 2 hours\n\nIngredients\n1 cup Karo\n\nDirections\nPreheat oven to 350F\.$/);
  const r = Text.parse(t, 'OCR', null).recipe; assert.equal(r.prepMinutes, 5); assert.equal(r.servings, 8);
  const seeded = resolveCats([], { initial: new Map([['a', 'time']]), active: 'ingredients' });
  assert.equal(seeded.cats.get('a'), 'time'); assert.equal(seeded.chosen, false); assert.equal(seeded.active, 'ingredients');
  assert.equal(resolveCats([{ type: 'box', id: 'b', ids: ['x'], cat: 'notes' }]).chosen, true);
});
