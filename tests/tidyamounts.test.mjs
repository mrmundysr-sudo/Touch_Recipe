// Decimals and slash fractions become tight fraction characters; temperatures, sizes and times are left alone.
import test from 'node:test';
import assert from 'node:assert/strict';
import { tidyAmounts as t, decimalToFraction, parseLeading, scale } from '../www/js/engine/quantity.js';

test('long decimals from imports become fractions', () => {
  assert.equal(t('0.33333334326744 cup diced green bell pepper'), '⅓ cup diced green bell pepper');
  assert.equal(t('0.6666666 cup stock'), '⅔ cup stock');
  assert.equal(t('1.75 cups chicken stock, or as needed'), '1¾ cups chicken stock, or as needed');
  assert.equal(t('0.5 cup diced tomatoes'), '½ cup diced tomatoes');
  assert.equal(t('2.5 pounds beef'), '2½ pounds beef');
  assert.equal(t('0.125 teaspoon salt'), '⅛ teaspoon salt'); assert.equal(t('1.0 cup flour'), '1 cup flour');
});
test('slash fractions and spaced fraction characters become tight', () => {
  assert.equal(t('1/3 cup diced onion'), '⅓ cup diced onion'); assert.equal(t('3 1/2 cups flour'), '3½ cups flour');
  assert.equal(t('1-1/2 cups milk'), '1½ cups milk'); assert.equal(t('1 ½ cups milk'), '1½ cups milk'); assert.equal(t('1/2-3/4 cup'), '½-¾ cup');
});
test('amounts that are not close to a common fraction stay as written', () => {
  assert.equal(t('0.4 cup honey'), '0.4 cup honey'); assert.equal(t('1.3 cups flour'), '1.3 cups flour'); assert.equal(t('1/16 teaspoon'), '1/16 teaspoon');
});
test('temperatures, sizes, dates, times and prices are left alone', () => {
  for (const x of ['Bake at 350.5° for 20 minutes', 'Use a 9 x 13 pan', 'Preheat to 350°F', 'Cook 1.5 hours', 'Date 1/2/2024', 'Ratio 50/50', 'Costs $2.50', 'Step 2. Mix', 'Serves 4-6', 'Fry for 15-20 minutes', '1 teaspoon salt', '2 packages yeast', '3 tablespoons butter']) assert.equal(t(x), x, x);
});
test('a decimal in a range before a unit is tidied', () => { assert.equal(t('1.5-2 cups flour'), '1½-2 cups flour'); });
test('running it twice changes nothing more', () => { for (const x of ['0.33333334326744 cup', '1 1/2 cups', '1.75 cups', '3½ cups flour']) assert.equal(t(t(x)), t(x)); });
test('the quantity reader still understands the tidied text', () => {
  assert.equal(parseLeading('1½ cups flour').low, 1.5); assert.equal(parseLeading('⅓ cup diced onion').low, 1 / 3); assert.equal(parseLeading('2¾ cups').low, 2.75);
  assert.equal(scale('1½ cups flour', 2), '3 cups flour');
});
test('decimalToFraction', () => { assert.equal(decimalToFraction(1 / 3), '⅓'); assert.equal(decimalToFraction(0.37), '⅜'); assert.equal(decimalToFraction(0.4), null); assert.equal(decimalToFraction(2.9999), '3'); });

import { fixMisreadOne } from '../www/js/engine/quantity.js';
import { parse } from '../www/js/engine/textparser.js';
test('a scanned 1 read as the letter I, l or | is put right only before a unit or a fraction', () => {
  assert.equal(fixMisreadOne('I teaspoon baking powder'), '1 teaspoon baking powder');
  assert.equal(fixMisreadOne('l cup thick applesauce'), '1 cup thick applesauce');
  assert.equal(fixMisreadOne('| tablespoon white syrup'), '1 tablespoon white syrup');
  assert.equal(fixMisreadOne('I ½ cups sugar'), '1 ½ cups sugar'); assert.equal(fixMisreadOne('I 1/2 cups sugar'), '1 1/2 cups sugar');
  assert.equal(fixMisreadOne('- I large onion, diced'), '- 1 large onion, diced');
  assert.equal(t('I teaspoon salt'), '1 teaspoon salt'); assert.equal(t('I ½ cups sugar'), '1½ cups sugar');
  assert.equal(fixMisreadOne('l/2 cup milk'), '1/2 cup milk'); assert.equal(fixMisreadOne('I-2 tbsp honey'), '1-2 tbsp honey'); assert.equal(fixMisreadOne('l onion, chopped'), '1 onion, chopped');
  assert.equal(fixMisreadOne('| cup butter'), '1 cup butter'); assert.equal(fixMisreadOne('| 1/2 cups sugar'), '1 1/2 cups sugar'); assert.equal(fixMisreadOne('lO oz chocolate'), '10 oz chocolate');
  for (const x of ['| 1/2 cup sugar', '| ½ tsp salt', '| 2 cups flour', 'l2 oz penne', 'lo mein noodles', 'I onion', 'I like it sweet', 'low-fat milk']) assert.equal(fixMisreadOne(x), x, `${x}: a frame, or nothing that is sure`);
  for (const x of ['I used two eggs', 'Icing (see below)', 'Lemon juice', 'lime wedges', 'I', '1 teaspoon baking powder', 'Required salt', 'Ice cubes']) assert.equal(fixMisreadOne(x), x, x);
});

/** The same ingredients as PictureGuessTest.kt. */
test('an ingredient that begins with a misread 1 is an ingredient of its own, and keeps its amount', () => {
  const read = ['3 cups flour', 'l cup butter', '| cup milk', 'l/2 tsp salt', 'I½ cups sugar', '| 1/2 cup nuts', 'l onion', 'l2 oz chocolate', 'l0 oz cream', '2 eggs,', 'beaten'];
  const got = parse(`Pound Cake\nIngredients\n${read.join('\n')}\nDirections\nMix everything and bake for an hour.`, 'ocr').recipe.ingredients.map((i) => i.text);
  assert.deepEqual(got, ['3 cups flour', '1 cup butter', '1 cup milk', '1/2 tsp salt', '1½ cups sugar', '1/2 cup nuts', '1 onion', 'l2 oz chocolate', '10 oz cream', '2 eggs, beaten']);
});
