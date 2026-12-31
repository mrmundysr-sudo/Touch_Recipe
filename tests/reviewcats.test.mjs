// Categories in the review screens (photos, PDFs, text, recordings, files): the app's first sort, the box guess, the model that replays
// boxes / category changes / swipes / erases, and the text handed to the importer. Synthetic pages only: no photos, no network.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { mergeReads } from '../www/js/engine/readmerge.js';
import { resolve, assembleLines, linesOfIds, wordLook } from '../www/js/engine/recstate.js';
import { plainDocument } from '../www/js/data/pages.js';
import { catsForLines, guessBoxCategory, guessRecipe, lineKind } from '../www/js/engine/recipeguess.js';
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

/** Twenty-four invented recipes in many styles, as they come from a pasted text and from a narrow photo, with and without headings. (Kotlin: SortingTest) */
const SORTED = JSON.parse(readFileSync(new URL('./fixtures/sorting.json', import.meta.url))), SORTING = SORTED.recipes;
const wrapped = (t, n) => t.split(' ').reduce((out, w) => { const l = out[out.length - 1]; if (out.length && `${l} ${w}`.length <= n) out[out.length - 1] = `${l} ${w}`; else out.push(w); return out; }, []);
test('first sort: every line of recipes in many styles goes where it belongs', () => {
  assert.equal(SORTING.length, 24); const wrong = [];
  for (const r of SORTING) for (const width of [999, 42]) for (const heads of [true, false]) {
    const of = (list, cat) => list.flatMap((t) => wrapped(t, width).map((l) => [l, cat]));
    const lines = [[r.title, 'title'], ...r.times.map((t) => [t, 'time']), ...(heads ? [['Ingredients', 'ingredients']] : []), ...of(r.ingredients, 'ingredients'), ...(heads ? [['Directions', 'steps']] : []), ...of(r.steps, 'steps')];
    const got = catsForLines(lines.map(([t]) => t)); lines.forEach(([t, want], i) => { if (got[i] !== want) wrong.push(`${r.title} (${width}${heads ? '' : ', no headings'}): “${t}” is ${want}, not ${got[i]}`); });
  }
  assert.deepEqual(wrong, []);
});
/** What the first guess makes of the rows of a page, each [text, what it is, how large its letters are]; width 0 is a pasted text, pick the recipe asked for. Says what is wrong. */
const misread = (rows, width, names, pick = 0) => {
  let y = 0.06; const lines = rows.map(([text, , size], i) => { const h = 0.008 * size, line = { id: `l${i}`, text, box: { x: 0.1, y, w: 0.6, h }, words: [] }; y += h * 1.45; return line; });
  const { starts } = guessRecipe({ frames: [{ lines }], noOverlap: true }, { written: !width, pick });
  const kept = lines.filter((l) => l.bubbled), cats = catsForLines(kept.map((l) => l.text), kept.map((l) => (width ? l.box.h : 0)));
  const wrong = rows.flatMap(([text, want], i) => { const got = lines[i].bubbled ? cats[kept.indexOf(lines[i])] : 'left out'; return got === want ? [] : [`“${text}” is ${want}, not ${got}`]; });
  const seen = starts.map((s) => s.title).join(' ¦ '); return seen === names.join(' ¦ ') ? wrong : [...wrong, `the recipes are ${names.join(' ¦ ')}, not ${seen}`];
};
/** Writes the rows of a page: add(lines, what they are, letters to a row or 0, how large). */
const writing = () => { const rows = []; return { rows, add: (list, cat, n = 0, size = 1) => list.forEach((t) => (n ? wrapped(t, n) : [t]).forEach((l) => rows.push([l, cat, size]))) }; };
const LARGE = 1.8, ABOUT = SORTED.around[4].above;
/** The same recipes on pages of a cookbook (the name in large letters, narrow and wide columns) and as pasted text, with what can stand around them. */
test('first guess: the whole recipe is kept and sorted, with its name, who it is from, the words about it and its notes', () => {
  const wrong = []; let pages = 0;
  const sizes = [[0, 0], ...SORTED.widths.flatMap((w) => SORTED.nameWidths.map((n) => [w, n]))], page = (title, r, { above, below }, heads, width, nameWidth) => {
    const { rows, add } = writing(); add([title], 'title', nameWidth, width ? LARGE : 1); add(above, 'notes', width); add(r.times, 'time', width); if (heads) add(['Ingredients'], 'ingredients'); add(r.ingredients, 'ingredients', width);
    if (heads) add(['Directions'], 'steps'); add(r.steps.map((t, i) => (heads ? `${i + 1}. ${t}` : t)), 'steps', width); add(below, 'notes', width);
    pages++; misread(rows, width, [title]).forEach((x) => wrong.push(`${title} (${width || 'pasted'}/${nameWidth}${heads ? '' : ', no headings'}, ${above.length}+${below.length}): ${x}`));
  };
  for (const r of SORTING) for (const around of SORTED.around) for (const heads of [true, false]) for (const [w, n] of sizes) page(r.title, r, around, heads, w, n);
  assert.equal(pages, 3024); assert.deepEqual(wrong.slice(0, 12), [], `${wrong.length} lines`);
  // names of other kinds, some of which read like food, a time or a step
  SORTED.names.forEach((name, i) => { for (const around of [SORTED.around[0], SORTED.around[1], SORTED.around[4]]) for (const heads of [true, false]) for (const [w, n] of [[0, 0], [36, 16], [64, 30]]) page(name, SORTING[i % SORTING.length], around, heads, w, n); });
  assert.equal(pages, 3024 + 26 * 18); assert.deepEqual(wrong.slice(0, 12), [], `${wrong.length} lines`);
});
/** Pages of a cookbook that hold more than the recipe: nothing of it is lost, and nothing else comes in. */
test('first guess: the chapter, a page number, the recipe above and the next one stay out; the next one is known by its name and can be asked for', () => {
  const wrong = []; let pages = 0;
  SORTING.forEach((r, i) => { for (const p of SORTED.pages) for (const about of [[], ABOUT]) for (const heads of [true, false]) for (const width of [36, 64]) {
    const { rows, add } = writing(), next = SORTING[(i + 1) % SORTING.length], nameWidth = p.name > 1 ? Math.round(width / p.name) : 0;
    for (const [t, size] of p.above) add([t], 'left out', width, size);
    add([r.title], 'title', nameWidth, p.name); add(about, 'notes', width); if (!p.end) add(r.times, 'time', width); if (heads) add(['Ingredients'], 'ingredients'); add(r.ingredients, 'ingredients', width); if (heads) add(['Directions'], 'steps'); add(r.steps, 'steps', width); add(p.end || [], 'time', width);
    if (p.second) { add([p.second.head], 'ingredients'); add(p.second.ingredients, 'ingredients', width); if (heads) add(['Directions'], 'steps'); add(p.second.steps, 'steps', width); }
    const theirs = writing(), names = p.next ? [r.title, next.title] : [r.title], out = (list) => list.map(([t, , size]) => [t, 'left out', size]), say = (x) => wrong.push(`${r.title}, ${p.what} (${width}${heads ? '' : ', no headings'}${about.length ? ', with an introduction' : ''}): ${x}`);
    if (p.next) { theirs.add([next.title], 'title', nameWidth, p.name); theirs.add(next.times, 'time', width); if (heads) theirs.add(['Ingredients'], 'ingredients'); theirs.add(next.ingredients, 'ingredients', width); if (heads) theirs.add(['Directions'], 'steps'); theirs.add(next.steps, 'steps', width); }
    pages++; misread([...rows, ...out(theirs.rows)], width, names).forEach(say); if (p.next) misread([...out(rows), ...theirs.rows], width, names, 1).forEach((x) => say(`asked for the next: ${x}`));
  } });
  assert.equal(pages, 1920); assert.deepEqual(wrong.slice(0, 12), [], `${wrong.length} lines`);
});
test('first sort: what looks like a time, a step number or a title and is none', () => {
  const kinds = { step: ['Cook the rice for 15 minutes.', 'Prep the vegetables the night before.', '1. Mix', '2) Fold in the berries', '3 - Bake', 'Step 4: Cool on a rack', 'Cream butter and sugar until light.'],
    ingredient: ['3-4 lb chuck roast', '1.5 cups milk', '2-inch piece ginger', '3 - 4 carrots', '1 1/2 tsp salt', '½ cup oats'],
    meta: ['Prep 5 min', 'Prep time: 10 minutes', 'Cook: 45 min', 'Serves 4 to 6', 'Servings: 4', 'Makes 12 muffins', 'Yield: 1 loaf', 'Ready in 20 minutes', '350 degrees, 10 minutes', 'Oven: 425°F', 'Chill time 2 hours'],
    other: ['Serve cold.', 'Makes a fine present for the neighbors', 'Total Fat 18g 23%', 'Roast Chicken with Lemon', 'Two-Cheese Baked Ziti', 'Cooking runs in the family'] };
  for (const [kind, lines] of Object.entries(kinds)) for (const l of lines) assert.equal(lineKind(l), kind, l);
  assert.deepEqual(catsForLines(['Directions', 'Bake', '20 minutes', 'Note: it keeps for a week.', 'Cool on a rack.']), ['steps', 'steps', 'steps', 'notes', 'steps']);
  assert.deepEqual(catsForLines(['', 'Tomato Soup', '', 'Our rainy day soup since 1980.', '2 cans tomatoes']), ['notes', 'title', 'notes', 'notes', 'ingredients'], 'an empty line is no title, and what is said before the ingredients is a note');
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
