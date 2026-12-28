// Mirrors the Android planner tests: several meals a day, menus, reminders and the upgrade from one dinner a day.
import test from 'node:test';
import assert from 'node:assert/strict';
import * as M from '../www/js/engine/meals.js';
import { Repository, MemoryBackend } from '../www/js/data/repo.js';
import { BackupManager } from '../www/js/data/backup.js';
import { Prefs, MemoryStorage } from '../www/js/data/prefs.js';
import { PhotoStore } from '../www/js/data/photos.js';
import { Recipe, Ingredient } from '../www/js/engine/models.js';

const rec = (id, title, extra = {}) => Recipe({ id, title, servings: 4, ingredients: [Ingredient({ id: id + 'i', text: '2 eggs' })], ...extra });
const week = '2026-12-28';

async function repoWith(...recipes) {
  const repo = new Repository(new MemoryBackend()); await repo.init();
  for (const r of recipes) await repo.saveRecipe(r);
  return repo;
}

test('an old one-dinner plan and weekly list move to the new shapes', async () => {
  const backend = new MemoryBackend({ recipes: { a: rec('a', 'Soup') }, categories: [], meals: { [week]: { date: week, recipeId: 'a', servings: 6 } },
    grocery: [{ id: 'g', weekStart: week, name: 'Flour', quantityText: '2 cups', checked: false }], aisles: [], cook: {}, version: 1 });
  const repo = new Repository(backend); await repo.init();
  const [m] = repo.mealsFor(week, week);
  assert.deepEqual([m.id, m.slot, m.servings], [`d-${week}-DINNER-a`, 'DINNER', 6]);
  assert.deepEqual(repo.shopList().live().map((l) => l.label), ['Flour']);
  assert.equal(repo.state.grocery.length, 0);
  await repo.flush();
  const again = new Repository(backend); await again.init();
  assert.equal(again.shopList().live().length, 1);
});

test('several dishes per meal keep their order; moving, copying and menus', async () => {
  const repo = await repoWith(rec('a', 'Soup'), rec('b', 'Salad'));
  const [x, y] = await repo.addMeals([{ date: week, recipeId: 'a', slot: 'DINNER' }, { date: week, recipeId: 'b', slot: 'DINNER' }]);
  await repo.addMeals([{ date: week, title: 'Toast', slot: 'BREAKFAST' }]);
  assert.deepEqual(repo.mealsFor(week, week).map((m) => m.recipeId || m.title), ['Toast', 'a', 'b']);
  await repo.reorderMeal(y, -1);
  assert.deepEqual(repo.mealsFor(week, week).map((m) => m.recipeId || m.title), ['Toast', 'b', 'a']);
  await repo.moveMeal(repo.state.meals[x.id], '2026-12-29', 'LUNCH');
  assert.equal(repo.state.meals[x.id].slot, 'LUNCH');
  await repo.copyWeek(week, '2027-01-04');
  assert.equal(repo.mealsFor('2027-01-04', '2027-01-10').length, 3);
  assert.ok(await repo.saveMenu('Usual', week));
  assert.ok(await repo.saveMenu('usual', week));
  assert.equal(repo.menus().length, 1);
  await repo.deleteRecipe('b');
  assert.equal((await repo.applyMenu(repo.menus()[0], '2027-01-11')).length, 2);
});

test('deleting a recipe and undoing brings its meals back; cooking ticks one off', async () => {
  const repo = await repoWith(rec('a', 'Soup'));
  await repo.addMeals([{ date: week, recipeId: 'a' }, { date: week, recipeId: 'a', slot: 'LUNCH' }]);
  const r = await repo.deleteRecipe('a'); assert.equal(repo.allMeals().length, 0);
  await repo.restoreRecipe(r); assert.equal(repo.allMeals().length, 2);
  await repo.markCooked('a', week);
  assert.deepEqual(repo.allMeals().map((m) => m.cooked), [true, false]);
});

test('shopping a week honours skipped days and remembers what it was built from', async () => {
  const repo = await repoWith(rec('a', 'Soup'));
  await repo.addMeals([{ date: week, recipeId: 'a' }, { date: '2026-12-29', recipeId: 'a' }, { date: '2026-12-30', recipeId: 'a', leftover: true }]);
  await repo.shopWeek(week, new Set([week]));
  assert.equal(repo.shopList().live()[0].portions.length, 1);
  await repo.shopWeek(week);
  assert.equal(repo.shopList().live()[0].portions.length, 1);
  assert.equal(repo.shop.shopped[week], M.shoppingSignature(repo.mealsFor(week, '2027-01-03')));
});

test('suggestions fill empty meals with mains and spread repeats', () => {
  const recipes = [rec('a', 'Soup'), rec('b', 'Stew'), rec('c', 'Cake', { categoryIds: ['b_desserts'] })];
  const out = M.suggest(recipes, [], [week, '2026-12-29'], new Set(['DINNER']), false, new Set(), () => 0);
  assert.deepEqual(out.map((s) => s.recipe.id), ['a', 'b']);
});

test('reminders say what is planned and skip cooked or empty meals', () => {
  const recipes = new Map([['a', rec('a', 'Soup')]]);
  const entries = [M.MealEntry({ id: '1', date: week, recipeId: 'a' }), M.MealEntry({ id: '2', date: week, slot: 'LUNCH', title: 'Sandwich', cooked: true })];
  assert.deepEqual(M.reminderMessage('DINNER', entries, 'thaw bread', recipes), { title: 'Dinner today', text: 'Soup\nNote: thaw bread' });
  assert.equal(M.reminderMessage('LUNCH', entries, '', recipes), null);
  assert.deepEqual(M.decodeReminders('DINNER=990,NOPE=1,LUNCH=99999'), { DINNER: 990 });
  const up = M.upcomingReminders({ DINNER: 990, TOMORROW: 1200 }, entries, {}, recipes, new Date(2026, 11, 27, 12));
  assert.deepEqual(up.map((u) => [u.kind, u.day]), [['TOMORROW', week], ['DINNER', week]]);
});

test('a backup carries meals, notes, menus, preferences and the shopping list', async () => {
  const repo = await repoWith(rec('a', 'Soup'));
  await repo.addMeals([{ date: week, recipeId: 'a', slot: 'LUNCH' }]);
  await repo.setNote(week, 'Company'); await repo.saveMenu('Mine', week); await repo.shopWeek(week);
  repo.shop.budgetCents = 1234; repo.shop.coupons.push({ id: '00000000-0000-0000-0000-000000000001', title: 'Off' });
  await repo.backend.putCoupon('00000000-0000-0000-0000-000000000001', new Blob([new Uint8Array([1, 2, 3])]));
  const prefs = new Prefs(new MemoryStorage()); prefs.setReminders({ DINNER: 990 }); prefs.setPlanServings(2);
  const { bytes } = await new BackupManager({ repo, photos: new PhotoStore(repo.backend), prefs }).exportZip();
  const other = await repoWith(); const p2 = new Prefs(new MemoryStorage());
  const summary = await new BackupManager({ repo: other, photos: new PhotoStore(other.backend), prefs: p2 }).restore(bytes, 'REPLACE');
  assert.equal(summary.meals, 1); assert.equal(other.mealsFor(week, week)[0].slot, 'LUNCH');
  assert.equal(other.state.notes[week], 'Company'); assert.equal(other.menus()[0].name, 'Mine');
  assert.equal(other.shopList().live().length, 1); assert.equal(other.shop.budgetCents, 1234);
  assert.equal((await other.backend.getCoupon('00000000-0000-0000-0000-000000000001')).size, 3);
  assert.deepEqual(p2.reminders, { DINNER: 990 }); assert.equal(p2.planServings, 2);
  // merging never overwrites a list in use
  const merged = await new BackupManager({ repo: other, photos: new PhotoStore(other.backend), prefs: p2 }).restore(bytes, 'MERGE');
  assert.ok(merged.keptList);
});
