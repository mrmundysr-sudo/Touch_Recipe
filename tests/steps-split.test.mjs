// One recipe step is one step: labels dropped, short ":" headings become headings, mid-sentence breaks joined, fractions tidied.
import test from 'node:test';
import assert from 'node:assert/strict';
import * as Text from '../www/js/engine/textparser.js';
import { timerSeconds } from '../www/js/engine/durations.js';

const parse = (t) => Text.parse(t, 'TEXT', null).recipe;
const COOKIES = `Peanut Butter Cookies
Ingredients
1 cup butter
2 cups flour
Directions
Step 1
Make the cookie dough:
Beat the butter until creamy, 2 minutes. Add the sugar.
Step 2
Chill the dough:
Wrap dough in plastic and refrigerate at least 3 hours.
Step 3
Preheat the oven to 375°F (190°C).
Step 4
Shape the cookies:
Shape the dough into 1 1/4 inch balls. Place them 3 inches apart.
Step 5
Bake the cookies:
Bake one sheet at time on the center rack at
375°F (190°C) until light brown, about 9 to 11 minutes.
Step 6
Enjoy!`;

test('six recipe steps stay six steps, with headings between', () => {
  const d = parse(COOKIES).directions;
  assert.equal(d.filter((x) => !x.header).length, 6);
  assert.deepEqual(d.filter((x) => x.header).map((x) => x.text), ['Make the cookie dough', 'Chill the dough', 'Shape the cookies', 'Bake the cookies']);
  assert.ok(!d.some((x) => /^step\s*\d/i.test(x.text)), 'no lone Step N line');
  assert.equal(d.filter((x) => x.header).every((x) => x.timerSeconds == null), true);
});
test('a line that stops mid-sentence is joined with the one that carries on, even when that starts with a number', () => {
  const t = parse(COOKIES).directions.map((x) => x.text).find((x) => /center rack/.test(x));
  assert.match(t, /on the center rack at 375°F \(190°C\) until light brown/);
});
test('fractions in directions are tidied; temperatures and times are left alone', () => {
  const all = parse(COOKIES).directions.map((x) => x.text).join(' | ');
  assert.match(all, /1¼ inch balls/); assert.match(all, /375°F \(190°C\)/); assert.match(all, /9 to 11 minutes/); assert.match(all, /3 inches apart/);
});
test('numbered steps that are already real steps are unchanged', () => {
  const r = parse('Soup\nIngredients\n1 onion\nDirections\n1. Chop the onion.\n2. Simmer for 10 minutes.\n3. Serve.');
  assert.deepEqual(r.directions.map((x) => [x.text, !!x.header]), [['Chop the onion.', false], ['Simmer for 10 minutes.', false], ['Serve.', false]]);
});
test('a lone Step N line never becomes a step', () => {
  const r = parse('Soup\nIngredients\n1 onion\nDirections\nStep 1\nChop the onion.\nStep 2:\nSimmer.');
  assert.deepEqual(r.directions.map((x) => x.text), ['Chop the onion.', 'Simmer.']);
});
test('timers understand fractions and fraction characters', () => {
  assert.equal(timerSeconds('Bake 1 1/2 hours'), 5400); assert.equal(timerSeconds('Bake 1½ hours'), 5400); assert.equal(timerSeconds('Simmer 2½ minutes'), 150); assert.equal(timerSeconds('Cook 10 to 12 minutes'), 600);
});

test('a heading inside the list keeps its own line', () => {
  const show = (rows) => rows.map((x) => (x.header ? '*' : '') + x.text);
  const r = parse('Fried Chicken\n\nIngredients\n8 chicken thighs\n2 cups buttermilk,\nshaken\n1 tsp salt,\nFOR THE FRY MIX\n2 cups flour\n1 cup sugar,\nDIVIDED\n1 tbsp paprika FOR THE HOT HONEY\n½ cup honey\nFor the dipping sauce\n1 cup mayo\n\nDirections\nFOR THE CHICKEN\nSoak the thighs overnight.\nFor the sauce\nStir everything together.\nFor the sauce, use a small bowl.');
  assert.deepEqual(show(r.ingredients), ['8 chicken thighs', '2 cups buttermilk, shaken', '1 tsp salt,', '*FOR THE FRY MIX', '2 cups flour', '1 cup sugar, DIVIDED', '1 tbsp paprika', '*FOR THE HOT HONEY', '½ cup honey', '*For the dipping sauce', '1 cup mayo']);
  assert.deepEqual(show(r.directions), ['*FOR THE CHICKEN', 'Soak the thighs overnight.', '*For the sauce', 'Stir everything together.', 'For the sauce, use a small bowl.']);
  // on a page set all in capitals, capitals say nothing
  assert.deepEqual(parse('CAKE\n\nINGREDIENTS\n1 CUP BUTTER,\nVERY SOFT\n2 CUPS FLOUR\n\nDIRECTIONS\nMIX IT ALL.').ingredients.map((x) => x.text), ['1 CUP BUTTER, VERY SOFT', '2 CUPS FLOUR']);
});
