// Mirrors app/src/test/java/.../shop: the iPhone shopping list must behave like the Android one.
import test from 'node:test';
import assert from 'node:assert/strict';
import * as N from '../www/js/engine/shop/names.js';
import * as C from '../www/js/engine/shop/core.js';
import * as R from '../www/js/engine/shop/recipes.js';
import * as S from '../www/js/engine/shop/rules.js';
import * as B from '../www/js/engine/shop/backup.js';
import { nameUuid } from '../www/js/engine/shop/md5.js';
import { Recipe, Ingredient } from '../www/js/engine/models.js';
import { readFileSync } from 'node:fs';
import { WORDS } from '../www/js/engine/shop/aislewords.js';
import { Repository, MemoryBackend } from '../www/js/data/repo.js';

const core = () => new C.GroceryCore();
const row = (c, name) => { const l = c.live().filter((x) => x.label.toLowerCase().startsWith(name)); assert.equal(l.length, 1, name); return l[0]; };
const amount = (c, name) => C.display(row(c, name));
const recipe = (id, title, ...lines) => Recipe({ id, title, servings: 4, ingredients: lines.map((text, i) => Ingredient({ id: id + i, text })) });
const soup = recipe('s', 'Soup', '2 cups chicken broth', '1 (14 oz) can diced tomatoes', '3 cloves garlic, minced', 'salt to taste', '1 cup water', '500 ml milk', '1 kg potatoes');
const week = '2026-12-28';
const meal = (date, r, servings = null, slot = 'DINNER') => ({ date, recipe: r, servings, slot });

test('names, shorthand and speech', () => {
  assert.equal(N.key('  EGGS '), 'egg');
  assert.equal(N.key('scallions'), 'green onion');
  assert.equal(N.key('Garbanzo beans'), 'chickpea');
  assert.equal(N.key('  RÉD-bell peppers  '), 'red bell pepper');
  assert.equal(N.key('Swiss'), 'swiss');
  assert.equal(N.item('2 cups Flour').original, '2 cups Flour');
  for (const bad of ['1/0 eggs', '0 eggs', '2 tbsp']) assert.equal(N.item(bad), null, bad);
  assert.equal(N.item('a loaf of bread').raw, 'bread');
  assert.deepEqual(N.speech('two avocados and a loaf of bread').map((i) => N.key(i.raw)), ['avocado', 'bread']);
  assert.deepEqual(N.speech('half and half and milk').map((i) => i.raw), ['half and half', 'milk']);
  assert.deepEqual(N.quick('milk, eggs, bread').length, 3);
  assert.deepEqual(N.quick('Sugar, 4 lbs').map((i) => i.raw), ['Sugar, 4 lbs']);
  assert.equal(N.item('2lbs chicken').unit, 'LB');
  assert.equal(N.item('yogurt x4').quantity, 4);
  assert.equal(N.item('a dozen eggs').quantity, 12);
  assert.equal(N.item('1½ cups oats').quantity, 1.5);
});

test('sources add up, can be removed and undone', () => {
  const c = core(); c.add(N.lines('2 eggs'), 'A'); c.add(N.lines('3 egg'), 'B');
  assert.equal(c.live().length, 1); assert.equal(C.display(c.live()[0]), '5 each');
  c.removeSource('B'); assert.equal(C.display(c.live()[0]), '2 each');
  c.undo(); assert.equal(C.display(c.live()[0]), '5 each');
  c.removeSource('A'); c.removeSource('B');
  assert.equal(c.live().length, 0); assert.ok(c.state.lines.egg.trashed);
});

test('what is ticked goes to the end, but keeps its place for a moment', () => {
  const c = core(); c.add(N.quick('flour, sugar, rice')); const keys = () => c.live().map((l) => l.key), before = keys(), first = before[0];
  assert.equal(before.length, 3); c.strike(first, 1000);
  assert.deepEqual(c.live(new Set([first])).map((l) => l.key), before, 'the next one must not slip under the finger');
  assert.deepEqual(keys(), [...before.slice(1), first]);
});

test('units convert to the dominant one and keep incompatible amounts apart', () => {
  const c = core(); c.add(N.lines('2 cups flour\n3 tbsp flour\n1 tsp flour'));
  assert.ok(C.quantities(c.live()[0]).override); assert.equal(C.display(c.live()[0]), '2.208 cup');
  c.override('flour', 'TBSP'); assert.equal(C.display(c.live()[0]), '35.333 tbsp');
  c.add(N.lines('9 g flour'));
  assert.equal(c.live().length, 1); assert.equal(C.display(c.live()[0]), '35.333 tbsp + 9 g');
  assert.equal(c.override('flour', 'LB'), false);
  c.add(N.lines('1 lb chicken\n4 oz chicken'));
  assert.equal(amount(c, 'chicken'), '1.25 lb');
  c.replace('chicken', 'WEIGHT', 3, 'OZ'); assert.equal(amount(c, 'chicken'), '3 oz');
  c.undo(); assert.equal(amount(c, 'chicken'), '1.25 lb');
});

test('checking off, learned aisles, trash and empty trash', () => {
  let disk; const c = new C.GroceryCore(C.emptyState(), (s) => { disk = s; });
  c.add(N.lines('eggs\navocados')); c.move(['egg'], 'Aisle 7'); c.strikeAll(['egg', 'avocado'], 100);
  assert.deepEqual(c.state.dates, { egg: 100, avocado: 100 });
  assert.equal(c.strike('egg', 200), false);
  c.undo(); assert.deepEqual(c.state.dates, {});
  c.strike('egg', 300); c.trash(['egg']);
  const again = new C.GroceryCore(disk);
  assert.equal(again.undo(), false);
  again.restore(['egg']); assert.ok(again.state.lines.egg.checked); assert.equal(again.state.lines.egg.aisle, 'Aisle 7');
  again.add(N.lines('4 eggs')); assert.equal(C.display(again.state.lines.egg), '4 each'); assert.equal(again.state.lines.egg.checked, false);
  again.trash(['egg']); again.emptyTrash();
  assert.equal(again.state.lines.egg, undefined); assert.equal(again.state.dates.egg, 300); assert.equal(again.undo(), false);
});

test('split, rename and pantry debit', () => {
  const c = core(); c.add(N.lines('2 cheeses\n1 cheese'));
  const r = c.live()[0], p = r.portions.at(-1);
  assert.equal(c.split(r.key, p.id, 'cheeses'), false);
  assert.ok(c.split(r.key, p.id, 'smoked cheese'));
  assert.deepEqual(c.live().map((l) => l.key).sort(), ['cheese', 'smoked cheese']);
  c.undo(); assert.equal(C.display(c.live()[0]), '3 each');
  assert.ok(c.rename('cheese', 'Cheddar')); assert.ok(c.state.lines.cheddar);
  const e = core(); e.add(N.lines('6 eggs')); e.setPantry('egg', 2); e.strike('egg', 31);
  assert.equal(e.state.pantry.egg, 0); e.unstrike('egg'); assert.equal(e.state.pantry.egg, 2); assert.equal(e.state.dates.egg, undefined);
});

test('already have: partial and complete', () => {
  const c = core(); c.add(N.lines('6 eggs'));
  c.setHave('egg', 'EACH', 4);
  assert.deepEqual(C.needed(c.state.lines.egg), [{ unit: 'EACH', amount: 2 }]);
  assert.throws(() => c.setHave('egg', 'EACH', 7));
  c.setHaveAll(['egg'], true); assert.ok(C.allHave(c.state.lines.egg)); assert.equal(c.strike('egg', 1), false);
  c.setHaveAll(['egg'], false); assert.equal(C.allHave(c.state.lines.egg), false);
});

test('barcodes link once', () => {
  assert.equal(S.productCode('036000291452'), '00036000291452');
  assert.equal(S.productCode('036000291453'), null);
  assert.equal(S.productCode('000000000000'), null);
  const c = core(); c.add(N.lines('3 eggs\nmilk')); c.setPantry('egg', 8);
  assert.ok(c.scan('egg', '00036000291452', 1)); assert.equal(c.state.pantry.egg, 5);
  assert.equal(c.scan('milk', '00036000291452', 3), false);
  c.undo(); assert.equal(c.state.codes['00036000291452'], undefined); assert.equal(c.state.pantry.egg, 8);
});

test('labels and receipts are read cautiously', () => {
  assert.equal(S.labelCandidate('Fresh\nEGGS\n12 count', ['egg', 'milk']), 'egg');
  assert.equal(S.labelCandidate('Butter and eggs', ['egg', 'butter']), null);
  assert.equal(S.labelCandidate('milk', ['egg']), null);
  const parsed = S.receiptLines('EGGS 036000291452 2.49 A\nWHOLE MILK 6.17\nSUBTOTAL 8.66\nCARD VISA 8.66\nTAX 0.00\nCARD 1111222233334444 8.66');
  assert.equal(parsed.length, 2); assert.equal(parsed[0].cents, 249); assert.equal(parsed[0].code, '00036000291452');
  const rows = S.rowsFromPieces([{ text: '2.49', left: 80, right: 100, top: 10, bottom: 20 }, { text: 'EGGS', left: 0, right: 30, top: 11, bottom: 21 }, { text: 'MILK', left: 0, right: 30, top: 40, bottom: 50 }]);
  assert.equal(rows, 'EGGS 2.49\nMILK');
});

/** The same names, and the same list of words, as the Android app. */
test('everything has its aisle, the same one in both apps', () => {
  const said = JSON.parse(readFileSync(new URL('fixtures/aisles.json', import.meta.url), 'utf8'));
  assert.deepEqual(said.filter(([name, aisle]) => N.aisle(N.key(name), name) !== aisle).map(([name, aisle]) => `${name}: ${N.aisle(N.key(name), name)}, not ${aisle}`), []); assert.ok(said.length > 450);
  const kotlin = readFileSync(new URL('../app/src/main/java/com/mundymorning/touchrecipe/shop/AisleWords.kt', import.meta.url), 'utf8');
  assert.equal(WORDS.trim(), kotlin.split('"""')[1].trim(), 'both apps have the same list of words');
  const seen = new Set(), twice = []; let aisles = [];
  for (const line of WORDS.trim().split('\n')) { const at = line.startsWith(' ') ? -1 : line.indexOf(':'); if (at > 0) aisles.push(line.slice(0, at)); for (const w of line.slice(at + 1).split(',')) { if (seen.has(N.key(w))) twice.push(w.trim()); seen.add(N.key(w)); } }
  assert.deepEqual(twice, [], 'nothing stands in two aisles'); assert.ok(aisles.every((a) => N.standardAisles.includes(a)));
});

test('what was once unknown moves to its aisle, but not away from where the shopper put it', async () => {
  const c = core(); c.add(N.lines('buttermilk\ncumin\nzorblax\nchuck roast')); c.move(['cumin'], 'Other');
  const old = { ...c.state, lines: Object.fromEntries(Object.entries(c.state.lines).map(([k, l]) => [k, { ...l, aisle: 'Other' }])) };
  assert.deepEqual(Object.fromEntries(Object.entries(C.placed(old).lines).map(([k, l]) => [k, l.aisle])), { buttermilk: 'Dairy', cumin: 'Other', zorblax: 'Other', 'chuck roast': 'Meat & seafood' });
  assert.deepEqual(C.placed({ lines: { x: null, y: { aisle: 'Other' } } }).lines, { x: null, y: { aisle: 'Other' } }, 'an odd line does not stop the kitchen from opening');
  // undo still works after the kitchen was opened with an older list
  const backend = new MemoryBackend(); await backend.save({ recipes: {}, shop: { list: old } }, { put: new Map(), del: new Set() });
  const repo = await new Repository(backend).init(); assert.equal(repo.shopList().state.lines.buttermilk.aisle, 'Dairy');
  repo.shopList().add(N.lines('milk')); assert.equal(repo.shopList().undo(), true); assert.equal(repo.shopList().state.lines.milk, undefined);
});

test('a store page selection becomes one product', () => {
  const r = S.productDraft('Great Value Pure Granulated Sugar, 4 lbs\nCurrent\n$\n2\n97');
  assert.equal(r.name, 'Great Value Pure Granulated Sugar'); assert.equal(r.packageSize, '4 lbs'); assert.equal(r.price, '2.97');
  assert.equal(N.aisle(N.key(r.name)), 'Pantry');
  assert.equal(S.productDraft('Sugar\n$2.97\n$5.44').price, '');
  assert.deepEqual(S.listLines('2 eggs\nCurrent\n$2.97\n$\nPrice when purchased online\n74.3¢/lb').map((i) => i.raw), ['eggs']);
});

test('recipe ingredients arrive with units, aisles and their source', () => {
  const c = core();
  assert.equal(R.add(c, soup, null).added, 6);
  assert.equal(amount(c, 'chicken broth'), '2 cup'); assert.equal(row(c, 'chicken broth').aisle, 'Pantry');
  assert.ok(row(c, 'diced tomatoes').label.includes('14 oz can'));
  assert.equal(amount(c, 'garlic'), '3 each'); assert.equal(row(c, 'garlic').aisle, 'Produce');
  assert.equal(amount(c, 'milk'), '500 ml'); assert.equal(amount(c, 'potatoes'), '1 kg');
  assert.equal(row(c, 'salt').portions[0].mealOrigin.recipeName, 'Soup');
});

test('adding twice does not double; servings replace the amount', () => {
  const c = core(); R.add(c, soup, null);
  assert.equal(R.add(c, soup, null).added, 0); assert.equal(amount(c, 'chicken broth'), '2 cup');
  R.add(c, soup, 8); assert.equal(amount(c, 'chicken broth'), '4 cup');
  assert.ok(c.undo()); assert.equal(amount(c, 'chicken broth'), '2 cup');
});

test('manual and recipe amounts merge; bought items stay bought', () => {
  const c = core(); c.add(N.quick('1 cup chicken broth, salt')); R.add(c, soup, null);
  assert.equal(amount(c, 'chicken broth'), '3 cup'); assert.equal(c.live().filter((l) => l.label.toLowerCase() === 'salt').length, 1);
  c.strike(row(c, 'garlic').key, 5);
  assert.equal(R.add(c, soup, null).alreadyBought, 1);
  c.startNextTrip();
  assert.equal(R.add(c, soup, null).added, 1); assert.equal(amount(c, 'garlic'), '3 each');
  assert.equal(Object.values(c.state.lines).filter((l) => l.label.toLowerCase().startsWith('garlic')).length, 1);
});

test('the week follows the meal plan', () => {
  const c = core(), stew = recipe('t', 'Stew', '2 cloves garlic', '1 lb beef');
  R.add(c, soup, null);
  R.syncWeek(c, week, [meal(week, soup), meal('2026-12-29', stew)]);
  assert.equal(amount(c, 'garlic'), '5 each'); assert.equal(amount(c, 'chicken broth'), '2 cup');
  assert.equal(R.add(c, stew, null).added, 0);
  assert.ok(R.syncWeek(c, week, [meal('2026-12-29', stew, 8)]).removed > 0);
  assert.equal(amount(c, 'garlic'), '4 each'); assert.equal(amount(c, 'beef'), '2 lb');
  assert.ok(!c.live().some((l) => l.label.toLowerCase().startsWith('chicken')));
  const two = core(); R.syncWeek(two, week, [meal(week, soup), meal('2026-12-31', soup)]);
  assert.equal(amount(two, 'chicken broth'), '4 cup');
});

test('ingredient ids match Java UUID.nameUUIDFromBytes', () => {
  // python3: uuid.UUID(bytes=md5(b'hello').digest(), version=3)
  assert.equal(nameUuid('hello'), '5d41402a-bc4b-3a76-b971-9d911017c592');
});

test('prices: units, store preference and honest coverage', () => {
  const c = core(); c.add(N.lines('2 lb chicken\nflour'));
  const receipts = [{ key: 'chicken', store: 'A', cents: 640, quantity: 2, unit: 'LB', time: 1 }, { key: 'chicken', store: 'B', cents: 320, quantity: 16, unit: 'OZ', time: 2 }];
  const est = S.estimate(c.state.lines.chicken, { stores: [], products: [], purchases: [], receipts });
  assert.ok(S.isPriced(est)); assert.equal(S.priceCents(est), 640); assert.equal(S.unitPrice(est.components[0], 'LB'), 320);
  const t = S.totals(c.live(), { chicken: est });
  assert.deepEqual([t.cost, t.priced, t.lines], [640, 1, 2]);
  const manual = S.estimate(c.state.lines.chicken, { stores: [], products: [], purchases: [], receipts, quotes: { manual: { cents: 100, basis: 'UNIT', unit: 'LB' } } });
  assert.equal(S.priceCents(manual), 200);
});

test('the shopping backup keeps everything and leaves out empty values', () => {
  const c = core(); R.add(c, soup, null); c.add(N.lines('6 eggs')); c.setHave('egg', 'EACH', 2); c.setPantry('egg', 3); c.strike('garlic', 5);
  const planner = B.emptyPlanner(); planner.store.a = { name: 'Market', address: '1 Main St' };
  const text = B.write({ list: c.state, planner, budgetCents: 5000, coupons: [] });
  assert.ok(!text.includes('\\"storeId\\":null'));
  const back = B.read(text);
  assert.deepEqual(back.list.lines, c.state.lines);
  assert.deepEqual(back.list.dates, c.state.dates); assert.deepEqual(back.list.pantry, c.state.pantry);
  assert.equal(back.budgetCents, 5000); assert.equal(back.planner.store.a.name, 'Market');
  assert.throws(() => B.read('{}'), /isn’t a shopping/);
  assert.throws(() => B.read(text.replace('"item":[', '"item":[{"k":"x","body":"{"},')), /damaged/);
});

test('share text skips what is bought or already at home', () => {
  const c = core(); c.add(N.lines('6 eggs\nmilk\nbread')); c.strike('bread', 1); c.setHaveAll(['milk'], true);
  assert.equal(S.shareText(c.live()), 'Grocery list\n\nDairy\n• Eggs (6)');
});

test('a coupon says its last day with the year, and whether it is over', async () => {
  const { lastDay } = await import('../www/js/screens/coupons.js'), today = '2027-01-01';
  assert.deepEqual(['2031-01-01', today, '2026-12-31', '2026-11-05'].map((d) => lastDay(d, today)), ['Expires January 1, 2031', 'Expires today', 'Expired yesterday', 'Expired November 5, 2026']);
});
