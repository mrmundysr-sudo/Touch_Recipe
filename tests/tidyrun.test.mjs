import test from 'node:test';
import assert from 'node:assert/strict';
import { planTidy, runAmountTidy, undoAmountTidy } from '../www/js/data/tidyrun.js';
import { Prefs, MemoryStorage } from '../www/js/data/prefs.js';

const mk = () => {
  const recipes = { a: { id: 'a', ingredients: [{ id: 'i1', text: '0.33333334326744 cup diced pepper' }, { id: 'i2', text: '1 1/2 cups flour' }, { id: 'i3', text: 'Bake at 350.5° ' }, { id: 'h', header: true, text: 'Sauce' }] } };
  const repo = { recipes: () => Object.values(recipes), async updateIngredients(id, f) { recipes[id] = { ...recipes[id], ingredients: f(recipes[id].ingredients) }; } };
  return { recipes, ctx: { repo, prefs: new Prefs(new MemoryStorage()) } };
};
test('plan only touches lines with an obvious decimal', () => {
  const { recipes } = mk(); const p = planTidy(Object.values(recipes));
  assert.deepEqual(p.map((c) => [c.ingredientId, c.after]), [['i1', '⅓ cup diced pepper']]);
});
test('runs once, then undo restores the exact originals', async () => {
  const { recipes, ctx } = mk(); const before = JSON.stringify(recipes);
  assert.equal(await runAmountTidy(ctx, {}), 1);
  assert.equal(recipes.a.ingredients[0].text, '⅓ cup diced pepper'); assert.equal(recipes.a.ingredients[1].text, '1 1/2 cups flour');
  assert.equal(await runAmountTidy(ctx, {}), 0);
  assert.equal(await undoAmountTidy(ctx), 1); assert.equal(JSON.stringify(recipes), before);
});
