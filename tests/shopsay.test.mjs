// The same cases as ShopPageTest.amountsReadTheWayPeopleSayThem on Android.
import test from 'node:test';
import assert from 'node:assert/strict';
import { say, figure, amounts } from '../www/js/engine/shop/say.js';
import { item } from '../www/js/engine/shop/names.js';
import { GroceryCore, quantities } from '../www/js/engine/shop/core.js';
import * as R from '../www/js/engine/shop/recipes.js';
import { Recipe, Ingredient } from '../www/js/engine/models.js';

const said = (text, label = item(text).raw) => { const i = item(text), s = say(label, i.original, [{ amount: i.quantity, unit: i.unit }]); return [s.name, s.amount, s.size].filter(Boolean).join('|'); };

test('amounts read the way people say them', () => {
  assert.equal(said('4 garlic', 'garlic · clove'), 'garlic|4 cloves'); assert.equal(said('cilantro', 'cilantro · bunch'), 'cilantro|1 bunch');
  assert.equal(said('2 crushed tomatoes', 'crushed tomatoes · 14 oz can'), 'crushed tomatoes|2 cans|14 oz');
  assert.equal(said('1 gallon milk'), 'milk|1 gallon'); assert.equal(said('bag of rice'), 'rice|1 bag'); assert.equal(said('2 bunches of spinach'), 'spinach|2 bunches');
  assert.equal(said('2 cups heavy cream'), 'heavy cream|2 cups'); assert.equal(said('1/2 cup flour'), 'flour|½ cup'); assert.equal(said('1.5 lbs chicken'), 'chicken|1½ lb');
  assert.equal(said('can opener'), 'can opener'); assert.equal(said('6 bananas'), 'bananas|6'); assert.equal(said('milk'), 'milk');
});

test('garlic typed by hand joins the garlic of a recipe', () => {
  const soup = Recipe({ id: 's', title: 'Soup', servings: 4, ingredients: [Ingredient({ id: 'a', text: '3 cloves garlic, minced' }), Ingredient({ id: 'b', text: '1 stick unsalted butter' })], directions: [] });
  for (const typedFirst of [true, false]) {
    const c = new GroceryCore();
    const type = () => c.add([item('2 cloves garlic'), item('2 sticks of unsalted butter')]), cook = () => R.add(c, soup, null);
    if (typedFirst) { type(); cook(); } else { cook(); type(); }
    assert.deepEqual(c.live().map((l) => { const s = say(l.label, l.portions[0].original, quantities(l).groups); return `${s.name}: ${s.amount}`; }).sort(), ['garlic: 5 cloves', 'unsalted butter: 3 sticks']);
  }
  assert.deepEqual(['1 head and shoulders shampoo', '2 stick blenders', '3 bunches', '1 clove', '2 heads lettuce'].map((t) => item(t).raw), ['head and shoulders shampoo', 'stick blenders', 'bunches', 'clove', 'lettuce · head']);
});

test('fractions where people use them, figures where they do not', () => {
  assert.deepEqual([0.5, 1.25, 2 / 3, 0.333, 2.75, 3, 0.46, 1.999].map((n) => figure(n, 'CUP')), ['½', '1¼', '⅔', '⅓', '2¾', '3', '0.46', '1.999']);
  assert.equal(figure(1.5, 'KG'), '1.5'); assert.equal(figure(0.5, 'L'), '0.5');
  assert.equal(amounts([{ amount: 2, unit: 'CUP' }, { amount: 1, unit: 'EACH' }]), '2 cups + 1');
});
