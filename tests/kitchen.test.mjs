// The kitchen's own rules: holidays, the slip on the counter, the dish on the Rolodex, the photograph on the fridge.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import * as K from '../www/js/engine/kitchen.js';
import { Recipe } from '../www/js/engine/models.js';
import { MealEntry, withId } from '../www/js/engine/meals.js';
import { MemoryStorage, Prefs } from '../www/js/data/prefs.js';

const shared = (n) => JSON.parse(readFileSync(new URL(`./fixtures/${n}`, import.meta.url), 'utf8'));

test('holidays fall on the days calendars say (tests/fixtures/holidays.json, made with other people’s calendar code)', () => {
  let n = 0;
  for (const [year, row] of Object.entries(shared('holidays.json'))) for (const [what, day] of Object.entries(row)) {
    const [name, land = 'US'] = what.split(' in '), mine = K.holidayOn(name, Number(year), land); n++;
    if (name === 'EID') assert.ok(Math.abs(K.dayNo(mine) - K.dayNo(day)) <= 1, `${year}: ${mine}, not ${day}; tables differ by a day at most`); else assert.equal(mine, day, `${what} ${year}`);
  }
  assert.ok(n > 300);
});

test('a recipe belongs to a holiday by its own words', () => {
  assert.ok(K.speaksOf('CHRISTMAS', 'Every Christmas Eve') && K.speaksOf('CHRISTMAS', 'XMAS morning') && K.speaksOf('EASTER', 'easter sunday') && K.speaksOf('EID', 'For Eid.'));
  assert.ok(!K.speaksOf('EASTER', 'northeastern') && !K.speaksOf('EID', 'Eider duck') && !K.speaksOf('EID', undefined));
  assert.deepEqual(K.soon('2026-12-18', 10).map((x) => x[0]), ['CHRISTMAS']); assert.deepEqual(K.soon('2026-12-28', 10), [['NEW_YEAR', '2027-01-01']]);
});

test('the slip on the counter says what Android’s slip says (tests/fixtures/counter.json)', () => {
  const { recipes, cases } = shared('counter.json'), all = new Map(recipes.map((r) => [r.id, Recipe(r)]));
  for (const c of cases) {
    const n = K.counterNote({ today: c.now.slice(0, 10), hour: Number(c.now.slice(11, 13)), recipes: c.use.map((id) => all.get(id)), meals: (c.meals ?? []).map((m) => withId(MealEntry(m))), copied: c.copied ?? null, cookingId: c.cooking ?? null, cookingStep: c.step ?? 0,
      writing: c.writing == null ? null : Recipe({ id: 'w', title: c.writing }), checking: c.checking == null ? null : Recipe({ id: 'c', title: c.checking }), unsaved: c.unsaved ?? 0, backedUp: c.backedUp ?? null, firstRecipe: c.firstRecipe ?? null, hidden: (x) => (c.hide ?? []).includes(x.kind) });
    assert.deepEqual(n, c.expect && { recipeId: null, query: null, ...c.expect }, `${c.now} ${JSON.stringify(c.expect)}`);
  }
  assert.ok(cases.length >= 25);
});

test('the front card shows tonight’s dish, or another of the family’s every day', () => {
  const roast = Recipe({ id: 'roast', title: 'Roast', photo: 'a.jpg', favorite: true }), cookies = Recipe({ id: 'cookies', title: 'Cookies', photo: 'b.jpg', family: { from: 'Rose' } }), all = [roast, cookies, Recipe({ id: 'plain', title: 'No picture' })];
  assert.equal(K.dishOfTheDay('2026-12-18', all, [MealEntry({ date: '2026-12-18', recipeId: 'roast' })]).id, 'roast');
  assert.deepEqual(new Set(['2026-12-18', '2026-12-19', '2026-12-20'].map((d) => K.dishOfTheDay(d, all, []).id)), new Set(['roast', 'cookies'])); assert.equal(K.dishOfTheDay('2026-12-18', [all[2]], []), null);
});

test('the fridge shows the pinned photograph, or another every day', () => {
  const r = Recipe({ id: 'r', title: 'Pie', family: { from: 'Rose', since: '1962', photos: [{ file: 'one.jpg', caption: '' }, { file: 'two.jpg', caption: 'Rose’s kitchen' }], memories: [{ id: 'm', date: '2019-07-04', text: 'x', photo: 'three.jpg' }, { id: 'n', date: '', text: 'y' }] } });
  assert.deepEqual(K.familyPictures([r]).map((p) => [p.file, p.caption]), [['one.jpg', '1962'], ['two.jpg', 'Rose’s kitchen'], ['three.jpg', '2019']]);
  assert.equal(K.fridgePicture('2026-12-18', [r], 'two.jpg').file, 'two.jpg'); assert.equal(new Set(['2026-12-18', '2026-12-19', '2026-12-20'].map((d) => K.fridgePicture(d, [r], 'gone.jpg').file)).size, 3); assert.equal(K.fridgePicture('2026-12-18', []), null);
  assert.deepEqual(K.shortened('Easter at the long table'.split(' ')), ['Easter at the long', 'Easter']); assert.deepEqual(K.shortened(['The', 'one']), ['The']);
});

test('a slip that was put away stays away until its day, and the kitchen’s settings travel in a backup', () => {
  const p = new Prefs(new MemoryStorage()); p.hideNote('meal:2026-12-18:DINNER', '2026-12-19');
  assert.ok(p.isHidden('meal:2026-12-18:DINNER', '2026-12-18') && !p.isHidden('meal:2026-12-18:DINNER', '2026-12-19') && !p.isHidden('backup', '2026-12-18'));
  for (let i = 0; i < 40; i++) p.hideNote(`k${i}`, K.dayOf(K.dayNo('2027-01-01') + i)); assert.ok(p.isHidden('k39', '2027-01-01') && !p.isHidden('k3', '2027-01-01'), 'only the latest two dozen are remembered');
  assert.deepEqual([p.fridgePhoto, p.fridgePinned, p.kitchenNames], [true, '', false]); p.setFridgePhoto(false); p.fridgePinned = 'two.jpg'; p.setKitchenNames(true);
  const q = new Prefs(new MemoryStorage()); q.restore(p.exportable()); assert.deepEqual([q.fridgePhoto, q.fridgePinned, q.kitchenNames], [false, 'two.jpg', true]);
});
