// Regression tests for the import problems found with Paula Deen's "Southern Fried Chicken":
// (1) a JSON-LD block ending in "};" was thrown away, (2) pages without a data block lost times/servings,
// (3) browser PDF footers became directions, (4) damaged PDF text layers ("Southern \"ied", "Di!iculty"),
// (5) wrapped lines starting with a bracket became separate steps, (6) byline / difficulty polluted the description.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { parseHTML } from 'linkedom';
import * as Web from '../www/js/engine/webextract.js';
import * as Text from '../www/js/engine/textparser.js';
import { ImportService, WEB_WORDS, answered, unreachable } from '../www/js/data/importer.js';
import { ImportMethod, Confidence } from '../www/js/engine/models.js';

Web.setHtmlParser((html) => parseHTML(/<html[\s>]/i.test(html) ? html : `<html><head></head><body>${html}</body></html>`).document);
const fx = (n) => fs.readFileSync(new URL(`./fixtures/${n}`, import.meta.url), 'utf8');
const URL_ = 'https://www.pauladeen.com/recipe/southern-fried-chicken-recipe/';

// ---------- 1. the real page ----------
test('real page: a JSON-LD block ending in "};" is still read (complete, high confidence)', () => {
  const d = Web.extract(fx('paula-deen-page-jsonld-with-semicolon.html'), URL_); const r = d.recipe;
  assert.equal(d.method, ImportMethod.JSON_LD); assert.equal(d.confidence, Confidence.HIGH);
  assert.equal(r.title, 'Southern Fried Chicken'); assert.equal(r.servings, 10); assert.equal(r.prepMinutes, 10); assert.equal(r.cookMinutes, 10); assert.equal(r.totalMinutes, 20);
  assert.equal(r.sourceName, 'Paula Deen'); assert.equal(r.ingredients.length, 5); assert.equal(r.directions.length, 2);
  assert.equal(r.ingredients[0].text, "Paula Deen's House Seasoning"); assert.equal(r.ingredients[4].text, '3 eggs');
  assert.ok(r.directions[1].text.includes('(about 1 cup)')); assert.ok(d.imageCandidates.some((u) => u.endsWith('southern_fried_chicken_1.jpg')));
  assert.ok(r.description.includes('classic Southern Fried Chicken'), 'blank JSON-LD description falls back to the page description');
});
/** The page tools/device/walk.py opens on a virtual phone by its web address. */
test('the test page of our own is read completely', () => {
  const d = Web.extract(fx('web-recipe.html'), 'https://example.com/chowder'), r = d.recipe;
  assert.equal(d.confidence, Confidence.HIGH); assert.deepEqual([r.title, r.servings, r.prepMinutes, r.cookMinutes, r.totalMinutes, r.ingredients.length, r.directions.length], ['Harbor Street Fish Chowder', 6, 15, 35, 50, 10, 5]);
  assert.equal(r.ingredients[8].text, '½ teaspoon smoked paprika'); assert.equal(r.directions[2].timerSeconds, 720); assert.equal(d.imageCandidates.length, 1);
});
test('json-ld reader tolerates trailing semicolons, assignments, BOM/CDATA, commas and several objects', () => {
  const one = '{"@type":"Recipe","name":"X","recipeIngredient":["1 egg"],"recipeInstructions":"Cook."}';
  for (const raw of [one + ';', `var data = ${one};`, '\uFEFF' + one, `//<![CDATA[\n${one}\n//]]>`, one.replace('"Cook."}', '"Cook.",}'), `{"@type":"WebPage"}\n${one};`]) {
    const vals = Web.parseLenientAll(raw); assert.ok(vals.some((v) => v['@type'] === 'Recipe'), raw.slice(0, 30));
  }
  const d = Web.extract(`<script type="application/ld+json">{"@type":"WebPage"}${one};</script>`, null);
  assert.equal(d.recipe.title, 'X'); assert.equal(d.method, ImportMethod.JSON_LD);
  assert.deepEqual(Web.parseLenientAll('not json at all'), []);
});

// ---------- 2. pages with no data block ----------
test('page without a data block still gets servings and times from visible labels', () => {
  const html = `<html><head><title>Soup</title></head><body><h1>Soup</h1><div class="meta"><span>Servings: 6</span><span>Prep time: 15 minutes</span><span>Cook time: 1 hour</span></div>
    <h2>Ingredients</h2><ul><li>1 onion</li><li>2 cups stock</li></ul><h2>Instructions</h2><ol><li>Chop onion.</li><li>Simmer 20 minutes.</li></ol></body></html>`;
  const d = Web.extract(html, 'https://blog.example/soup'); const r = d.recipe;
  assert.equal(d.method, ImportMethod.HTML); assert.equal(r.servings, 6); assert.equal(r.prepMinutes, 15); assert.equal(r.cookMinutes, 60); assert.equal(r.ingredients.length, 2);
});
test('PDF OCR with time labels and values on separate lines fills all three time fields', () => {
  const text = `Peach Cobbler\nPrep Time\n15 mins\nCook Time\n40 mins\nTotal Time\n55 mins\nServings: 9\nIngredients\n5 peaches\nDirections\nBake for 40 minutes.`;
  const r = Text.parse(text, ImportMethod.OCR).recipe;
  assert.equal(r.prepMinutes, 15); assert.equal(r.cookMinutes, 40); assert.equal(r.totalMinutes, 55);
  assert.equal(r.servings, 9); assert.equal(r.title, 'Peach Cobbler');
  assert.equal(r.ingredients.length, 1); assert.equal(r.directions.length, 1);
});

// ---------- 3 + 5 + 6. PDF text ----------
for (const name of ['paula-deen-pdf-reading-order.txt', 'paula-deen-pdf-layout.txt']) {
  test(`PDF text (${name}): footers are dropped, the sentence across the page break is rejoined, byline and difficulty go to notes`, () => {
    const d = Text.parse(fx(name), ImportMethod.OCR); const r = d.recipe;
    assert.equal(r.directions.length, 2, r.directions.map((x) => x.text).join(' | '));
    assert.equal(r.directions[0].text, 'Heat the oil to 350 °F in a deep pot. Do not fill the pot more than ½ full with oil.');
    assert.ok(r.directions[1].text.startsWith('In a medium size bowl'));
    assert.ok(r.directions[1].text.includes('bright orange (about 1 cup). Season'), 'wrapped line starting with "(" joins the previous line');
    assert.ok(r.directions[1].text.includes('Approximate cooking time is 13 to 14 minutes'), 'page break sentence rejoined');
    for (const junk of ['http', 'Page 1', 'Page 2', 'Learn more', '3 04 AM']) assert.ok(!r.directions.some((x) => x.text.includes(junk)), junk);
    assert.ok(!r.directions.some((x) => x.text.trim() === ':'));
    assert.equal(r.ingredients.length, 5); assert.equal(r.servings, 10); assert.equal(r.prepMinutes, 10); assert.equal(r.cookMinutes, 10);
    assert.equal(r.sourceUrl, URL_, 'the address printed in the footer becomes the source link (fragment removed)'); assert.equal(r.sourceName, 'pauladeen.com');
    assert.ok(!r.description.includes('By Paula Deen') && !/Di.{0,3}cult/.test(r.description), r.description);
    assert.ok(r.description.startsWith('Paula’s southern fried chicken recipe'));
    assert.equal(r.notes, 'By Paula Deen\nDifficulty: Medium');
    assert.equal(r.directions[1].timerSeconds, 780);
  });
}
test('cleanPageText: removes furniture, keeps recipe lines, reports the first address', () => {
  const c = Text.cleanPageText('Pancakes\n\nhttps://x.com/p/#ingredients\n11/6/26, 3 04 AM\nPage 1 of 2\n:\nLearn more\n2 eggs\nMix well https://x.com/p/#a 1/2/2026, 10:30 PM');
  assert.equal(c.sourceUrl, 'https://x.com/p/'); assert.equal(c.text, 'Pancakes\n\n2 eggs\nMix well');
});
test('wrapped lines: continuation rules', () => {
  const merged = Text.parse('Stew\nIngredients\n2 carrots\nDirections\nPeel the carrots and chop them\n(about 2 cups)\nand add to the pot.\nSimmer for 20 minutes.').recipe.directions.map((d) => d.text);
  assert.deepEqual(merged, ['Peel the carrots and chop them (about 2 cups) and add to the pot.', 'Simmer for 20 minutes.']);
  const numbered = Text.parse('Stew\nIngredients\n2 carrots\nDirections\n1. Preheat oven\n2. Mix dry ingredients\n3. Bake').recipe.directions.map((d) => d.text);
  assert.deepEqual(numbered, ['Preheat oven', 'Mix dry ingredients', 'Bake'], 'numbered steps stay separate even without punctuation');
  const plain = Text.parse('Stew\nIngredients\n2 carrots\nDirections\nPreheat oven to 350\nMix dry ingredients\nBake 20 min').recipe.directions.map((d) => d.text);
  assert.equal(plain.length, 3, 'unpunctuated steps that each start a sentence are not glued together');
});
/** Printed pages keep "5 minutes" on one line, so the next line often begins with a number. It is still the same step. (Kotlin: ImportFixesTest) */
const WRAPPED = [
  [['Season the roast and sear it on all sides,', '5 minutes per side.'], ['Season the roast and sear it on all sides, 5 minutes per side.']],
  [['Cover and simmer gently', '20 minutes more.', 'Serve warm.'], ['Cover and simmer gently 20 minutes more.', 'Serve warm.']],
  [['Bake the cobbler', '1 1/2 hours, or until golden', 'Let it cool'], ['Bake the cobbler 1½ hours, or until golden', 'Let it cool']],
  [['Roast the carrots and potatoes', '35–40 minutes.', 'Heat the oven', '350°F. Grease a pan.'], ['Roast the carrots and potatoes 35–40 minutes.', 'Heat the oven 350°F. Grease a pan.']],
  [['Stir in the salt, the pepper,', 'Parmesan and basil.', 'Roll the dough', '1/4 inch thick'], ['Stir in the salt, the pepper, Parmesan and basil.', 'Roll the dough ¼ inch thick']],
  [['Fry the onions,', 'For the sauce:', 'Whisk the broth and', '2 tbsp flour'], ['Fry the onions,', 'For the sauce', 'Whisk the broth and 2 tbsp flour']],
  [['1. Chill the dough,', '2. Roll it out', '3. Bake 12 minutes'], ['Chill the dough,', 'Roll it out', 'Bake 12 minutes']],
];
test('a wrapped line that begins with a number stays in its step', () => {
  for (const [lines, steps] of WRAPPED) assert.deepEqual(Text.parse(`Stew\nIngredients\n2 carrots\nDirections\n${lines.join('\n')}`).recipe.directions.map((d) => d.text), steps);
});

// ---------- 4. damaged text layer ----------
test('looksGarbled flags web-font ligature damage but not ordinary text', () => {
  assert.ok(Text.looksGarbled('Southern "ied Chicken\nBy Paula Deen')); assert.ok(Text.looksGarbled('Di!iculty: Medium')); assert.ok(Text.looksGarbled('bad \uFFFD char'));
  assert.ok(!Text.looksGarbled('Southern Fried Chicken\nDifficulty: Medium\nAdd "extra" hot sauce! Then serve.\n2 cups flour'));
});
test('PDF import re-reads the pages by OCR when the text layer is damaged, and keeps the layer when OCR is much shorter', async () => {
  const garbled = fx('paula-deen-pdf-reading-order.txt');
  const clean = garbled.replace('Southern "ied Chicken', 'Southern Fried Chicken').replace('Di!iculty', 'Difficulty');
  const calls = [];
  const svc = new ImportService({ photos: null, ocr: { recognizePdf: async (f, o = {}) => { calls.push(!!o.forceOcr); return { text: o.forceOcr ? clean : garbled, pages: 2 }; } } });
  const d = await svc.fromPdf(new Blob(['x']), () => {});
  assert.deepEqual(calls, [false, true]); assert.equal(d.recipe.title, 'Southern Fried Chicken'); assert.equal(d.recipe.directions.length, 2); assert.equal(d.method, ImportMethod.OCR);
  const calls2 = [];
  const svc2 = new ImportService({ photos: null, ocr: { recognizePdf: async (f, o = {}) => { calls2.push(!!o.forceOcr); return { text: o.forceOcr ? 'x' : garbled, pages: 2 }; } } });
  assert.equal((await svc2.fromPdf(new Blob(['x']), () => {})).recipe.title, 'Southern "ied Chicken');
  const svc3 = new ImportService({ photos: null, ocr: { recognizePdf: async () => ({ text: clean, pages: 2 }) } });
  assert.equal((await svc3.fromPdf(new Blob(['x']), () => {})).recipe.title, 'Southern Fried Chicken');
});

/** "Keep it as a picture" on a card whose writing no reader can make out: the photographs are kept exactly as they were taken, all of them or none. */
test('a card nobody’s reader can make out is kept as it was photographed, or not at all', async () => {
  const kept = new Map(); let room = 9, n = 0; const originals = { saveFile: async (f, ext) => { if (room-- <= 0) throw new Error('the phone is full'); const name = `card${n++}.${ext}`; kept.set(name, f); return name; }, deleteFile: async (name) => { kept.delete(name); } };
  const before = globalThis.createImageBitmap, shout = console.error; globalThis.createImageBitmap = async (f) => { if (f.size === 0) throw new Error('not a picture'); return { close() {} }; }; console.error = () => {};
  try {
    const s = new ImportService({ originals, clock: () => 1_700_000_000_000 }), front = new Blob(['front of the card'], { type: 'image/jpeg' }), back = new Blob(['back'], { type: 'image/png' });
    const d = await s.keepPictures([front, back]); assert.deepEqual(d.source, { ...d.source, kind: 'IMAGE', files: ['card0.jpg', 'card1.png'], capturedAt: 1_700_000_000_000 }); assert.equal(kept.get('card0.jpg'), front, 'the very photograph, not a smaller copy');
    assert.equal(d.method, ImportMethod.MANUAL); assert.equal(d.recipe.title, ''); assert.equal(d.recipe.ingredients.length, 0);
    room = 1; await assert.rejects(s.keepPictures([front, back]), /could not be kept/); assert.equal(kept.size, 2, 'half a card is not left behind'); room = 9; await assert.rejects(s.keepPictures([front, new Blob([])]), /could not be kept/); assert.equal(kept.size, 2);
  } finally { globalThis.createImageBitmap = before; console.error = shout; }
});

/** An address that leads nowhere is said in plain words, the same on both phones (Android: ImportFixesTest, data/Fetcher.kt). */
test('why an address did not work: nothing there, no such website, no connection, trouble at the website', () => {
  assert.deepEqual(answered(404), { kind: 'failure', message: WEB_WORDS.noPage, wrongAddress: true }); assert.equal(answered(410).wrongAddress, true); assert.equal(answered(403).kind, 'blocked'); for (const code of [400, 402, 406, 418, 429, 451, 503]) assert.equal(answered(code).kind, 'blocked', `${code}: a real browser shows whether the page is there`);
  assert.equal(answered(500).message, WEB_WORDS.trouble); assert.equal(answered(502).wrongAddress, undefined);
  assert.deepEqual(unreachable('A server with the specified hostname could not be found.', true), { kind: 'failure', message: WEB_WORDS.noSite, wrongAddress: true });
  assert.equal(unreachable('A server with the specified hostname could not be found.', false).offline, true, 'without a connection the address is not to blame'); assert.equal(unreachable('The Internet connection appears to be offline.', true).offline, true);
  assert.equal(unreachable('The request timed out.', true).message, WEB_WORDS.slow); assert.equal(unreachable('The request timed out.', true).offline, undefined); assert.match(unreachable('An SSL error has occurred', true).message, /secure connection/);
  const kt = fs.readFileSync(new URL('../app/src/main/java/com/mundymorning/touchrecipe/data/Fetcher.kt', import.meta.url), 'utf8'); for (const w of Object.values(WEB_WORDS)) assert.ok(kt.includes(`"${w}"`), `Android says it too: ${w}`);
});
test('a wrong address is told apart all the way to the import page', async () => {
  const s = new ImportService({ fetcher: { fetchPage: async () => answered(404) } }); const p = await s.probeUrl('https://example.com/recipe'); assert.equal(p.structured, false); assert.equal(p.failure.wrongAddress, true); assert.equal(p.failure.userMessage, WEB_WORDS.noPage);
});
