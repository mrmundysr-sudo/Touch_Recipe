// The first guess for a picture: the phone's own screen is ignored, the first of several recipes is picked, a credit line under the title comes along.
import test from 'node:test';
import assert from 'node:assert/strict';
import { guessRecipe, isDeviceChrome, looksLikeCredit, lineKind } from '../www/js/engine/recipeguess.js';

const doc = (rows) => ({ frames: [{ lines: rows.map(([text, y = 0.5], i) => ({ text, id: `l${i}`, box: { x: 0.1, y, w: 0.6, h: 0.01 } })) }] });
const picked = (d) => d.frames[0].lines.filter((l) => l.bubbled).map((l) => l.text);

// the lobster screenshot: a status bar, the end of the previous recipe's nutrition, the recipe, its nutrition, the next recipe starting, a browser bar
const LOBSTER = [['11:10', 0.02], ['66', 0.03], ['Total Fat 18g 23%', 0.1], ['Saturated Fat 2g 10%', 0.11], ['460 of 1,125', 0.12], ['Total Carbohydrate 0.3g 0%', 0.13], ['Dietary Fiber 0g 0%', 0.14], ['Total Sugars 0.1g', 0.15], ['Protein 42.8g', 0.16],
  ['Lobster Tails', 0.25], ['Prep: 15 Minutes | Cook Time:8 Minutes | Makes: 2 Servings', 0.27], ['Ingredients', 0.29], ['4 lobster tails', 0.31], ['4 tablespoons melted unsalted butter', 0.32], ['2 tablespoons chopped garlic', 0.33], ['Required salt', 0.34],
  ['2 teaspoons chopped chives', 0.5], ['2 teaspoons lemon juice', 0.51], ['Directions', 0.54],
  ['Take a bowl and add butter, garlic, salt, chives, and lemon juice. Mix it well.', 0.56], ['Cut and clean the Butterfly lobster tails by removing the shell.', 0.57], ['Place the butter on top of lobster meat and keep it in the air fryer basket.', 0.58],
  ['Cook the lobster for 4 minutes at 380 degrees Fahrenheit.', 0.59], ['Add more butter and continue to cook the lobster for 4 minutes.', 0.6], ['Once it is completely cooked, yummy lobster is ready to serve.', 0.61],
  ['Nutrition Facts', 0.64], ['Servings: 2', 0.65], ['Amount per serving', 0.66], ['Calories 477', 0.67], ['Total Fat 25.5g 33%', 0.68], ['Saturated Fat 15.2g 76%', 0.69], ['Protein 55.9g', 0.74],
  ['Air Fryer Cod', 0.8], ['Prep: 12 minutes | cook time:10 minutes | makes: 3 servings', 0.82], ['Ingredients', 0.84], ['chrome://downloads', 0.93]];

test('phone chrome is recognised by what it says and where it is', () => {
  assert.ok(isDeviceChrome('11:10', { y: 0.02, h: 0.01 })); assert.ok(isDeviceChrome('76', { y: 0.03, h: 0.01 })); assert.ok(isDeviceChrome('PDF reader', { y: 0.08, h: 0.01 }));
  assert.ok(isDeviceChrome('460 of 1,125', { y: 0.12, h: 0.01 })); assert.ok(isDeviceChrome('Page 70 (69/119)', { y: 0.9, h: 0.01 })); assert.ok(isDeviceChrome('chrome://downloads', { y: 0.93, h: 0.01 }));
  assert.ok(isDeviceChrome('Favorite', { y: 0.95, h: 0.01 })); assert.ok(isDeviceChrome('INTERNET ARCHIVE', { y: 0.05, h: 0.01 }));
  // the same words in the middle of a recipe are recipe
  assert.ok(!isDeviceChrome('76', { y: 0.5, h: 0.01 })); assert.ok(!isDeviceChrome('Share the soup with friends', { y: 0.95, h: 0.01 })); assert.ok(!isDeviceChrome('2 cups flour', { y: 0.03, h: 0.01 }));
  assert.ok(!isDeviceChrome('Cook 11:10 minutes', { y: 0.02, h: 0.01 }));
});

test('the lobster screenshot: the first recipe only, none of the phone, none of the nutrition', () => {
  const d = doc(LOBSTER); const g = guessRecipe(d);
  const got = picked(d);
  assert.equal(got[0], 'Lobster Tails'); assert.equal(got[got.length - 1], 'Once it is completely cooked, yummy lobster is ready to serve.');
  assert.equal(got.length, 1 + 1 + 1 + 6 + 1 + 6, 'title, times, Ingredients, 6 ingredients, Directions, 6 steps'); // 1 title + 1 meta + heading + 6 + heading + 6
  for (const bad of ['11:10', '66', '460 of 1,125', 'Nutrition Facts', 'Calories 477', 'Protein 55.9g', 'Air Fryer Cod', 'chrome://downloads', 'Total Fat 18g 23%']) assert.ok(!got.includes(bad), bad);
  assert.equal(g.recipes, 2); assert.deepEqual(g.starts.map((s) => s.title), ['Lobster Tails', 'Air Fryer Cod']);
});

test('credit line: a name line under the title comes with the recipe', () => {
  assert.ok(looksLikeCredit('Carmen & Bill Biddle')); assert.ok(looksLikeCredit('by Anna Lee')); assert.ok(looksLikeCredit('Recipe from Aunt May')); assert.ok(looksLikeCredit('Harriet Stanley'));
  for (const no of ['2 cups flour', 'Mix well.', 'Ingredients', 'Bake for 55 minutes', 'This is a very long line that is not a name at all, really', 'Keeps four days']) assert.ok(!looksLikeCredit(no), no);
  const d = doc([['Applesauce Cake', 0.2], ['Carmen & Bill Biddle', 0.22], ['1/2 cup shortening', 0.25], ['1 1/2 cups sugar', 0.26], ['2 beaten eggs', 0.27], ['1 cup thick applesauce', 0.28], ['2 cups flour', 0.29],
    ['Cream shortening and sugar; add eggs and beat well. Add applesauce, then dry ingredients.', 0.33], ['Beat until smooth; fold in raisins and nuts. Bake in greased and floured tube pan at 350° for 55 minutes.', 0.34]]);
  guessRecipe(d); const got = picked(d); assert.equal(got[0], 'Applesauce Cake'); assert.equal(got[1], 'Carmen & Bill Biddle'); assert.equal(got.length, 9);
});

test('a page of several recipes with no times: the first is picked and the count is reported', () => {
  const d = doc([['Applesauce Cake', 0.2], ['Carmen & Bill Biddle', 0.22], ['1/2 cup shortening', 0.25], ['1 1/2 cups sugar', 0.26], ['2 beaten eggs', 0.27], ['2 cups flour', 0.29],
    ['Cream shortening and sugar; add eggs and beat well.', 0.33], ['Beat until smooth; fold in raisins and nuts.', 0.34],
    ['Prune Cake', 0.4], ['Olive Jacobson--recipe from Alfhild Peterson', 0.42], ['3 eggs', 0.45], ['1 1/2 cups sugar', 0.46], ['2 cups flour', 0.47], ['1 cup buttermilk', 0.48],
    ['Blend sugar and oil, add eggs and mix well. Sift all dry ingredients together.', 0.52], ['White Frosting', 0.6], ['Harriet Stanley', 0.62], ['2 egg whites', 0.64], ['2 cups powdered sugar', 0.65], ['1 teaspoon almond flavoring', 0.66]]);
  const g = guessRecipe(d); const got = picked(d);
  assert.equal(g.recipes, 3); assert.deepEqual(g.starts.map((s) => s.title), ['Applesauce Cake', 'Prune Cake', 'White Frosting']);
  assert.ok(got.includes('Applesauce Cake') && got.includes('Carmen & Bill Biddle') && got.includes('Beat until smooth; fold in raisins and nuts.'));
  assert.ok(!got.includes('Prune Cake') && !got.includes('3 eggs') && !got.includes('White Frosting'));
});

test('one recipe, no extras: behaves as before; a bare list of ingredients with no title still works', () => {
  const d = doc([['Pancakes', 0.2], ['1 cup flour', 0.22], ['2 eggs', 0.23], ['1 cup milk', 0.24], ['Mix the batter and fry in a hot pan until golden brown.', 0.28]]);
  const g = guessRecipe(d); assert.equal(g.recipes, 1); assert.equal(picked(d).length, 5);
  const e = doc([['1 cup flour', 0.2], ['2 eggs', 0.21], ['1 cup milk', 0.22], ['3 tablespoons sugar', 0.23]]); guessRecipe(e); assert.equal(picked(e).length, 4);
});
