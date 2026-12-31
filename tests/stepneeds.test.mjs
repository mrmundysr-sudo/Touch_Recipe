// The same cases as app/src/test/.../core/StepNeedsTest.kt: both apps must put the same ingredients beside a step.
import test from 'node:test';
import assert from 'node:assert/strict';
import { needsOfSteps, amountEnd, namesAmounts, alsoWords } from '../www/js/engine/stepneeds.js';
import { Ingredient, Direction } from '../www/js/engine/models.js';

const needs = (ingredients, ...steps) => needsOfSteps(steps.map((text) => Direction({ text })), ingredients.map((text) => Ingredient({ text }))).map((l) => l.map((n) => n.ingredient.text));

test('finds what each step needs', () => {
  const r = needs(['1 lb spaghetti', '2 tbsp olive oil', '3 cloves garlic, minced', '1 can (14 oz) crushed tomatoes', 'salt to taste', '1/2 cup fresh basil leaves, torn'],
    'Bring a large pot of salted water to a boil and cook the spaghetti for 9 minutes.', 'Warm the oil and soften the garlic for 2 minutes.', 'Add the tomatoes and simmer 15 minutes. Toss with the pasta and basil.');
  assert.deepEqual(r[0].filter((x) => !x.includes('salt')), ['1 lb spaghetti']);
  assert.deepEqual(r[1], ['2 tbsp olive oil', '3 cloves garlic, minced']);
  assert.deepEqual(r[2], ['1 can (14 oz) crushed tomatoes', '1/2 cup fresh basil leaves, torn']);
});

test('tells similar ingredients apart', () => {
  const r = needs(['1 cup butter, softened', '1/2 cup peanut butter', '1 cup brown sugar', '1/2 cup granulated sugar', '2 large eggs', '2 cups all-purpose flour', '1 tsp baking powder', '1 tsp baking soda', '1 tsp vanilla extract'],
    'Beat the butter, brown sugar and vanilla until pale.', 'Stir in the peanut butter.', 'Cream the butter and sugar.', 'Whisk flour, baking powder and baking soda.', 'Beat in the eggs one at a time.');
  assert.deepEqual(r[0], ['1 cup butter, softened', '1 cup brown sugar', '1 tsp vanilla extract']);
  assert.deepEqual(r[1], ['1/2 cup peanut butter']);
  assert.ok(['1 cup butter, softened', '1 cup brown sugar', '1/2 cup granulated sugar'].every((x) => r[2].includes(x)) && !r[2].includes('1/2 cup peanut butter'));
  assert.deepEqual(r[3], ['2 cups all-purpose flour', '1 tsp baking powder', '1 tsp baking soda']);
  assert.deepEqual(r[4], ['2 large eggs']);
});

test('seasoning, and an amount shared by two steps', () => {
  const r = needs(['1 red bell pepper, sliced', '1/2 tsp black pepper', '1 tsp kosher salt', '4 tbsp butter, divided'], 'Season with salt and pepper.', 'Fry the bell pepper in half of the butter.', 'Finish with the rest of the butter.');
  assert.deepEqual(r[0], ['1/2 tsp black pepper', '1 tsp kosher salt']);
  assert.deepEqual(r[1], ['1 red bell pepper, sliced', '4 tbsp butter, divided']);
  const shared = needsOfSteps(['Fry in half of the butter.', 'Rest.', 'Finish with the rest of the butter.'].map((text) => Direction({ text })), [Ingredient({ text: '4 tbsp butter, divided' })]);
  assert.deepEqual(shared[0][0].alsoIn, [3]); assert.deepEqual(shared[2][0].alsoIn, [1]); assert.equal(shared[1].length, 0);
  assert.deepEqual([[3], [1, 3], [1, 3, 4], [1, 2, 3, 4]].map(alsoWords), ['in all; also step 3', 'in all; also steps 1 and 3', 'in all; also steps 1, 3 and 4', 'in all; also steps 1, 2, 3 and more']);
});

test('stays quiet when a step names nothing', () => {
  assert.deepEqual(needs(['1 cup flour', '1 cup milk'], 'Preheat the oven to 350F.', 'Mix all the ingredients.', 'Let it cool completely.'), [[], [], []]);
  assert.deepEqual(needs([], 'Add the flour.'), [[]]);
});

test('where the amount of a line ends', () => {
  const lead = (s) => s.slice(0, amountEnd(s));
  for (const [line, amount] of [['1 1/2 cups flour', '1 1/2 cups'], ['2 boneless, skinless chicken breasts', '2'], ['1 (14 oz) can tomatoes', '1 (14 oz) can'], ['½ tsp salt', '½ tsp'], ['salt to taste', ''], ['8 fl oz milk', '8 fl oz'], ['2-3 tbsp oil', '2-3 tbsp']]) assert.equal(lead(line), amount);
});

test('a step with amounts of its own is recognised', () => {
  assert.ok(namesAmounts('Add 2 cups of the flour.')); assert.ok(namesAmounts('Stir in ½ cup milk.')); assert.ok(!namesAmounts('Bake for 20 minutes at 350°F.'));
});
