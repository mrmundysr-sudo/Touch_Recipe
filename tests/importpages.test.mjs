// Photos, PDFs, links, pasted text and handwriting in the blue-word review: page order, typed text, text pages and the page builders.
// Synthetic pages and a fake native bridge only: no photos, no network.
import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeReads } from '../www/js/engine/readmerge.js';
import { resolve, assemble, assembleLines } from '../www/js/engine/recstate.js';
import { linesToText } from '../www/js/engine/livesel.js';
import { plainDocument, layoutTextPages, buildTextDoc, buildPhotoDoc, buildPdfDoc, linesOfRecipe, rowsForPage, rowsForText, PagesFailure } from '../www/js/data/pages.js';

const H = 0.02;
function mkLine(text, y) {
  const toks = text.split(/\s+/).filter(Boolean); const total = toks.reduce((n, t) => n + t.length, 0) + toks.length - 1;
  let x = 0.05; const words = toks.map((t) => { const w = 0.9 * (t.length / total); const box = { x, y, w, h: H }; x += 0.9 * ((t.length + 1) / total); return { text: t, box }; });
  return { text, conf: 0.9, box: { x: 0.05, y, w: 0.9, h: H }, words };
}
const pageLines = (texts, y0 = 0.05) => texts.map((t, i) => mkLine(t, y0 + i * 0.04));
const mkFrame = (id, texts, blue = true) => { const m = mergeReads({ lines: pageLines(texts) }, { lines: pageLines(texts) }); return { id, width: 1000, height: 2000, lines: m.lines.map((l) => ({ ...l, bubbled: blue })) }; };
const doc3 = () => plainDocument([mkFrame('f0', ['Pancakes', '1 cup flour']), mkFrame('f1', ['2 eggs', '1 cup milk']), mkFrame('f2', ['Mix well', 'Fry in butter'])]);
const W = 1000;

test('separate pages never get a line-matching seam', () => {
  const d = plainDocument([mkFrame('a', ['1 cup flour', '2 eggs']), mkFrame('b', ['1 cup flour', '2 eggs'])]);
  assert.ok(d.noOverlap); const r = resolve(d, [], W);
  assert.equal(r.view.seams[0].method, 'none'); assert.equal(r.view.frames[1].lines.filter((l) => l.hidden).length, 0);
});
test('moving a page changes the order the recipe is read in, and undo puts it back', () => {
  const d = doc3(); const base = assemble(resolve(d, [], W));
  assert.equal(base.split('\n')[0], 'Pancakes');
  const moved = resolve(d, [{ type: 'movePage', fi: 1, dir: -1 }], W);
  assert.deepEqual(moved.view.frames.map((F) => F.fi), [1, 0, 2]); assert.equal(assemble(moved).split('\n')[0], '2 eggs');
  const down = resolve(d, [{ type: 'movePage', fi: 0, dir: 1 }, { type: 'movePage', fi: 0, dir: 1 }], W);
  assert.deepEqual(down.view.frames.map((F) => F.fi), [1, 2, 0]);
  assert.equal(assemble(resolve(d, [], W)), base);
});
test('moving the first page up or the last page down does nothing', () => {
  const d = doc3();
  assert.deepEqual(resolve(d, [{ type: 'movePage', fi: 0, dir: -1 }], W).view.frames.map((F) => F.fi), [0, 1, 2]);
  assert.deepEqual(resolve(d, [{ type: 'movePage', fi: 2, dir: 1 }], W).view.frames.map((F) => F.fi), [0, 1, 2]);
});
test('moving skips a deleted page', () => {
  const d = doc3();
  const r = resolve(d, [{ type: 'deleteFrame', fi: 1 }, { type: 'movePage', fi: 2, dir: -1 }], W);
  assert.deepEqual(r.view.frames.map((F) => F.fi), [2, 0]);
});
test('a typed page starts blue, sits in reading order, and can replace what was read', () => {
  const d = plainDocument([mkFrame('f0', ['smudge ~~', 'xx'], false)]);
  assert.equal(resolve(d, [], W).keptWords, 0);
  const add = resolve(d, [{ type: 'typed', id: 't1', fi: 0, y: 0.5, text: '1 cup flour\n2 eggs', replace: [] }], W);
  assert.equal(add.keptWords, 5); assert.equal(assemble(add), '1 cup flour\n2 eggs');
  const ids = d.frames[0].lines.map((l) => l.id);
  const rep = resolve(d, [{ type: 'typed', id: 't2', fi: 0, y: 0.05, text: 'Soup', replace: ids }], W);
  assert.equal(assemble(rep), 'Soup'); assert.equal(rep.view.frames[0].lines.filter((l) => l.hidden).length, 2);
});
test('a typed line can be swiped plain like any other, and undo removes it', () => {
  const d = plainDocument([mkFrame('f0', ['x'], false)]);
  const a = { type: 'typed', id: 't1', fi: 0, y: 0.3, text: 'Salt', replace: [] };
  assert.equal(resolve(d, [a], W).keptWords, 1);
  assert.equal(resolve(d, [], W).keptWords, 0);
  const r = resolve(d, [a], W); const id = [...r.view.words.values()].find((w) => w.text === 'Salt').id;
  assert.equal(resolve(d, [a, { type: 'mark', mode: 'remove', ids: [id] }], W).keptWords, 0);
});
test('words repeated at a page join are written once across photos', () => {
  const d = plainDocument([mkFrame('a', ['Stir in 1 cup of cheddar']), mkFrame('b', ['of cheddar cheese', 'Bake 20 minutes'])]);
  assert.equal(assemble(resolve(d, [], W)).replace(/\s+/g, ' '), 'Stir in 1 cup of cheddar cheese Bake 20 minutes');
});

// ---- text pages ---------------------------------------------------------------------------------------------------------------
const measure = (t) => t.length * 10;
test('text wraps into lines and pages with normalized word boxes', () => {
  const rows = Array.from({ length: 50 }, (_, i) => ({ text: `row ${i} ` + 'word '.repeat(30), blue: i % 2 === 0 }));
  const pages = layoutTextPages(rows, { measure, perPage: 20 });
  assert.ok(pages.length > 3);
  for (const p of pages) for (const l of p.lines) { assert.ok(l.box.x >= 0 && l.box.x + l.box.w <= 1.001); assert.ok(l.box.y + l.box.h <= 1.001); assert.ok(l.words.length); }
  assert.ok(pages[0].lines.some((l) => l.blue) && pages[0].lines.some((l) => !l.blue));
});
test('a link with recipe data starts with the recipe blue and the rest of the page plain', () => {
  const recipe = { title: 'Pancakes', ingredients: [{ text: '1 cup flour' }, { text: '2 eggs' }], directions: [{ text: 'Mix.' }, { text: 'Fry.' }], notes: '' };
  const { rows, structured } = rowsForPage(recipe, 'Subscribe now\nPancakes\nShare this recipe\n1 cup flour');
  assert.ok(structured);
  const m = buildTextDoc(rows, { guess: false, measure, render: () => 'data:' });
  const r = resolve(m.doc, [], W);
  assert.equal(assemble(r), 'Pancakes\nIngredients\n1 cup flour\n2 eggs\nDirections\nMix.\nFry.');
  assert.ok([...r.view.words.values()].some((w) => w.text === 'Subscribe' && !r.kept(w)));
});
test('a link with no recipe data shows the page text and lets the guess decide', () => {
  const { rows, structured } = rowsForPage({ ingredients: [], directions: [] }, 'Welcome\nIngredients\n2 cups flour\n1 tsp salt\nDirections\nMix the flour and salt together.\nBake for 20 minutes.');
  assert.ok(!structured);
  const m = buildTextDoc(rows, { guess: true, measure, render: () => 'data:' });
  assert.ok(resolve(m.doc, [], W).keptWords > 0);
});
test('pasted text with nothing recipe-like starts all blue', () => {
  const m = buildTextDoc(rowsForText('hello there\nfriendly note'), { guess: true, measure, render: () => 'data:' });
  assert.equal(assemble(resolve(m.doc, [], W)), 'hello there\nfriendly note');
});
const COFFEE_CAKE = `Grandma's Coffee Cake
Prep time: 20 minutes
Ingredients
2 1/2 cups all-purpose flour, spooned into the cup and leveled with the back of a knife
1 cup brown sugar, packed, or half brown and half white if that is what you have in the house
3/4 cup unsalted butter, softened at room temperature for at least one hour before you start
2 eggs
Directions
Cream the butter with both sugars until it is light and fluffy, about 5 minutes. Scrape down the sides of the bowl.
Add the eggs one at a time and beat well after each one.
Bake at 350 degrees for 45 minutes until a toothpick comes out clean.`;
const lettersOf = (size) => (s) => s.length * size * 0.5;
test('a pasted line that takes several rows comes back as the line it was, at every size of letters', () => {
  const came = [28, 34, 46, 60, 84].map((letters) => {
    const m = buildTextDoc(rowsForText(COFFEE_CAKE), { guess: true, letters, measure: lettersOf(letters), render: () => 'data:' });
    for (const f of m.doc.frames) for (const l of f.lines) assert.ok(l.box.x + l.box.w <= 1.001 && l.box.y + l.box.h <= 1.001);
    return linesToText(assembleLines(resolve(m.doc, [], W)));
  });
  assert.equal(new Set(came).size, 1, "the answer doesn't depend on the size of the letters");
  for (const line of COFFEE_CAKE.split('\n')) assert.ok(came[0].split('\n').includes(line), `missing: ${line}\nin:\n${came[0]}`);
});
test('a pasted text that goes on on the next page loses no word that stands on both sides of the cut', () => {
  const rows = ['Salt Bread', 'Ingredients', ...Array.from({ length: 23 }, (_, i) => `${i + 1} cups flour`), '1 teaspoon salt', 'salt for the top', 'Directions', 'Mix everything and bake for 40 minutes.'];
  const m = buildTextDoc(rowsForText(rows.join('\n')), { guess: true, measure, render: () => 'data:' });
  assert.ok(m.doc.frames.length > 1); assert.equal(m.doc.frames[1].lines[0].text, 'salt for the top');
  assert.ok(assembleLines(resolve(m.doc, [], W)).some((l) => l.text === 'salt for the top'));
});
test('a name with a few sentences below it is the title and its introduction', () => {
  const got = (text) => assembleLines(resolve(buildTextDoc(rowsForText(text), { guess: true, measure, render: () => 'data:' }).doc, [], W));
  const soup = got('Tomato Soup\nThis soup reminds me of rainy days at the lake.\nServes 4\nIngredients\n2 cups stock\n3 tomatoes\nDirections\nSimmer everything for 20 minutes.');
  assert.deepEqual(soup.slice(0, 3), [{ cat: 'title', text: 'Tomato Soup' }, { cat: 'notes', text: 'This soup reminds me of rainy days at the lake.' }, { cat: 'time', text: 'Serves 4' }]);
  const essay = got(`Our Summer at the Lake\n${Array.from({ length: 9 }, (_, i) => `On day ${i + 1} we walked along the shore and talked about what we would cook in the evening.`).join('\n')}\nServes 4\nIngredients\n2 cups stock\n3 tomatoes`);
  assert.ok(essay.every((l) => !/^On day|^Our Summer/.test(l.text)));
});
test('an empty line ends the notes; of two recipes the first is colored and the other is known by its name', () => {
  const pasted = (text) => buildTextDoc(rowsForText(text), { guess: true, measure, render: () => 'data:' }), lines = (m) => assembleLines(resolve(m.doc, [], W)).map((l) => l.text);
  const soup = 'Tomato Soup\n\nServes 4\n\n2 cups stock\n3 tomatoes\n\nSimmer everything for 20 minutes.\n\nServe hot.\n\nNotes\nKeeps four days in the fridge.';
  const one = pasted(`${soup}\n\nBlue folder on the shelf.`); assert.deepEqual(lines(one), soup.split('\n').filter(Boolean)); assert.equal(one.stats.guess.recipes, 1);
  const two = pasted(`${soup}\n\nGarlic Bread\nServes 6\nIngredients\n1 loaf bread\n4 cloves garlic\nDirections\nBake at 400 for 10 minutes.`);
  assert.deepEqual(two.stats.guess.starts.map((s) => s.title), ['Tomato Soup', 'Garlic Bread']); assert.deepEqual(lines(two), lines(one));
});
test('another recipe of the page takes the place of the first, and undo brings it back', () => {
  const { doc } = buildTextDoc(rowsForText('Tomato Soup\nServes 4\nIngredients\n2 cups stock\n3 tomatoes\nDirections\nSimmer everything for 20 minutes.\n\nGarlic Bread\nServes 6\nIngredients\n1 loaf bread\n4 cloves garlic\nDirections\nBake at 400 for 10 minutes.'), { guess: true, measure, render: () => 'data:' });
  const got = (...actions) => assembleLines(resolve(doc, actions, W)).map((l) => `${l.cat}: ${l.text}`), word = (text) => [...resolve(doc, [], W).view.words.values()].find((w) => w.text === text).id;
  const soup = got(), other = { type: 'recipe', nth: 1, lines: linesOfRecipe(doc, 1) }, bread = ['title: Garlic Bread', 'time: Serves 6', 'ingredients: Ingredients', 'ingredients: 1 loaf bread', 'ingredients: 4 cloves garlic', 'steps: Directions', 'steps: Bake at 400 for 10 minutes.'];
  assert.equal(soup[0], 'title: Tomato Soup'); assert.deepEqual(got(other), bread); assert.deepEqual(got(other, { type: 'recipe', nth: 0, lines: linesOfRecipe(doc, 0) }), soup, 'and back again'); assert.deepEqual(got(), soup, 'asking changes nothing on the pages');
  // what was marked before belongs to the recipe that is no longer meant; what is marked afterwards counts
  const before = { type: 'mark', mode: 'add', cat: 'notes', ids: [word('stock')], path: [] }, after = { type: 'mark', mode: 'remove', ids: [word('loaf')], path: [] };
  assert.deepEqual(got(before, { type: 'typed', id: 'x1', fi: 0, y: 0.5, text: '2 bay leaves', replace: [] }, other), bread); assert.deepEqual(got(other, after), bread.map((l) => l.replace('1 loaf bread', '1 bread')));
  assert.ok(got(other, { type: 'typed', id: 'x2', fi: 0, y: 0.5, text: '1 pinch salt', replace: [] }).some((l) => l.endsWith('1 pinch salt')));
});
test('words typed onto a pasted page stand below its last row, and the page grows', () => {
  const m = buildTextDoc(rowsForText(COFFEE_CAKE), { guess: true, letters: 80, measure: lettersOf(80), render: () => 'data:' });
  const r = resolve(m.doc, [{ type: 'typed', id: 'x1', fi: 0, y: 0.1, text: '1 teaspoon cinnamon, or a little more if the children like it\n1 pinch salt', replace: [] }], W);
  const rows = r.view.frames[0].lines.map((l) => r.layout.linePx.get(l.id));
  for (let i = 1; i < rows.length; i++) assert.ok(rows[i - 1].y + rows[i - 1].h <= rows[i].y + 0.01, 'no row lies on another');
  assert.ok(rows[rows.length - 1].y + rows[rows.length - 1].h <= r.layout.frames[0].height); assert.ok(r.layout.frames[0].fullHeight < r.layout.frames[0].height, 'the picture keeps its own height');
  const text = assembleLines(r).map((l) => l.text);
  assert.ok(text.includes('1 teaspoon cinnamon, or a little more if the children like it') && text.includes('1 pinch salt'));
});
test('empty text is refused', () => { assert.throws(() => buildTextDoc(rowsForText('  \n '), { measure, render: () => '' }), PagesFailure); });

// ---- photo and PDF builders with a fake bridge ----------------------------------------------------------------------------------
class FakeNative {
  constructor(pagesText) { this.saved = []; this.deleted = []; this.pagesText = pagesText; }
  async saveImage(b64) { const p = `/tmp/import-${this.saved.length}.jpg`; this.saved.push({ p, b64 }); return p; }
  async recognize(path) { const i = this.saved.findIndex((s) => s.p === path); return { width: 1000, height: 2000, lines: pageLines(this.pagesText[i]).map((l) => ({ text: l.text, conf: 0.9, ...l.box, words: l.words.map((w) => ({ text: w.text, ...w.box })) })) }; }
  fileUrl(p) { return 'file://' + p; }
  async cleanup(paths) { this.deleted.push(...paths); return paths.length; }
}
const deps = { prepare: async (b) => b, toB64: async () => 'AAAA', renderPdfPage: null };
test('photos are read twice, joined as separate pages and the first guess is blue', async () => {
  const n = new FakeNative([['Pancakes', '1 cup flour', '2 eggs', 'Mix and fry the batter in butter'], ['Syrup', '3 tbsp butter']]);
  const out = await buildPhotoDoc(n, [new Blob(['a']), new Blob(['b'])], { deps });
  assert.equal(out.frames.length, 2); assert.ok(out.doc.noOverlap); assert.equal(out.originals.length, 2);
  assert.equal(out.temp.files.length, 2); assert.ok(out.frames[0].reads.raw && out.frames[0].reads.clahe);
  assert.ok(resolve(out.doc, [], W).keptWords > 0);
});
test('a failed read leaves no temporary pictures behind', async () => {
  const n = new FakeNative([['x']]); n.recognize = async () => { throw new Error('boom'); };
  await assert.rejects(() => buildPhotoDoc(n, [new Blob(['a'])], { deps }), PagesFailure);
  assert.deepEqual(n.deleted, n.saved.map((s) => s.p));
});
test('a PDF page by page, stopping where the pages end', async () => {
  const n = new FakeNative([['Soup', '2 cups stock'], ['Simmer for 20 minutes then serve hot']]);
  let calls = 0; const d = { ...deps, renderPdfPage: async (pdf, i) => { calls++; return i < 2 ? new Blob(['p' + i]) : null; } };
  const out = await buildPdfDoc(n, new Blob(['pdf']), { deps: d });
  assert.equal(out.frames.length, 2); assert.equal(calls, 3); assert.equal(out.pageBlobs.length, 2); assert.ok(!out.capped);
});
test('an unreadable PDF says so', async () => {
  const d = { ...deps, renderPdfPage: async () => null };
  await assert.rejects(() => buildPdfDoc(new FakeNative([]), new Blob(['x']), { deps: d }), PagesFailure);
});
test('cancelling stops reading and removes the pictures', async () => {
  const n = new FakeNative([['a'], ['b']]); let k = 0;
  await assert.rejects(() => buildPhotoDoc(n, [new Blob(['a']), new Blob(['b'])], { deps, isCancelled: () => ++k > 2 }), { name: 'PagesCancelled' });
  assert.equal(n.deleted.length, n.saved.length);
});

// ---- the draft from the blue words --------------------------------------------------------------------------------------------
import { ImportService } from '../www/js/data/importer.js';
test('a link keeps its address and the page details the blue words do not carry', async () => {
  const svc = new ImportService({ fetcher: {}, ocr: {}, photos: {}, originals: null });
  const base = { recipe: { title: 'Pancakes', sourceUrl: 'https://ex.com/p', sourceName: 'ex.com', servings: 4, prepMinutes: 10, ingredients: [], directions: [] }, imageCandidates: ['https://ex.com/a.jpg'] };
  const d = await svc.fromMarkup('Pancakes\nIngredients\n1 cup flour\n2 eggs\nDirections\nMix.\nFry.', { kind: 'WEB', url: 'https://ex.com/p', pageText: 'all the page', base });
  assert.equal(d.source.kind, 'WEB'); assert.equal(d.source.url, 'https://ex.com/p'); assert.equal(d.source.text, 'all the page');
  assert.equal(d.recipe.sourceUrl, 'https://ex.com/p'); assert.equal(d.recipe.servings, 4); assert.equal(d.recipe.prepMinutes, 10);
  assert.deepEqual(d.imageCandidates, ['https://ex.com/a.jpg']); assert.equal(d.recipe.ingredients.length, 2);
});
test('the page’s own title stands in for one that was not picked, and is then not called missing', async () => {
  const svc = new ImportService({ fetcher: {}, ocr: {}, photos: {}, originals: null }), noted = (d) => d.warnings.filter((w) => w.field === 'title').length;
  const pick = (more) => svc.fromMarkup('Ingredients:\n2 cups beans', { kind: 'WEB', url: 'https://ex.com/chili', ...more });
  const a = await pick({ title: 'Smoky Chili' }); assert.equal(a.recipe.title, 'Smoky Chili'); assert.equal(noted(a), 0); assert.ok(a.warnings.some((w) => w.field === 'directions'), 'what is really missing is still said');
  const b = await pick({ title: 'Smoky Chili | A Website', base: { recipe: { title: 'Smoky Chili', sourceUrl: 'https://ex.com/chili' } } }); assert.equal(b.recipe.title, 'Smoky Chili'); assert.equal(noted(b), 0);
  const c = await pick({}); assert.equal(c.recipe.title, ''); assert.equal(noted(c), 1);
});
test('photos keep their originals and the dish photo is looked for after the markup', async () => {
  const saved = []; const originals = { saveFile: async (b, ext) => { saved.push(ext); return `f${saved.length}.${ext}`; } };
  const svc = new ImportService({ fetcher: {}, ocr: {}, photos: {}, originals });
  const d = await svc.fromMarkup('Soup\nIngredients\n2 cups stock\nDirections\nSimmer.', { kind: 'IMAGE', originals: [] });
  assert.equal(d.source.kind, 'IMAGE'); assert.equal(d.recipe.ingredients.length, 1);
  const pdf = await svc.fromMarkup('Soup\nIngredients\n2 cups stock', { kind: 'PDF', pdf: new Blob(['x']), pageBlobs: [] });
  assert.deepEqual(pdf.source.files, ['f1.pdf']);
});
test('nothing blue is refused', async () => {
  const svc = new ImportService({ fetcher: {}, ocr: {}, photos: {} });
  await assert.rejects(() => svc.fromMarkup('  ', { kind: 'TEXT' }), { name: 'Error' });
});
