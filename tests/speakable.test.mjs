// What the voice says (cleaned) versus what is shown (untouched), the highlight mapping back, and not hearing itself.
import test from 'node:test';
import assert from 'node:assert/strict';
import { speakable, stripEcho } from '../www/js/engine/speakable.js';

const say = (t) => speakable(t).text;

test('fractions, abbreviations, temperatures, ranges and sizes are spoken in full', () => {
  assert.equal(say('Roll into 1½-inch meatballs.'), 'Roll into 1 and a half-inch meatballs.');
  assert.equal(say('Add ½ cup flour and ¼ teaspoon salt.'), 'Add half a cup flour and a quarter teaspoon salt.');
  assert.equal(say('Add 1/2 cup flour, 3/4 cup sugar.'), 'Add half a cup flour, three quarters of a cup sugar.');
  assert.equal(say('Use 1 1/2 cups of milk.'), 'Use 1 and a half cups of milk.');
  assert.equal(say('Stir in 2 tbsp butter and 1 tsp salt.'), 'Stir in 2 tablespoons butter and 1 teaspoon salt.');
  assert.equal(say('Bake at 350°F for 15-20 min.'), 'Bake at 350 degrees Fahrenheit for 15 to 20 minutes.');
  assert.equal(say('Heat to 180°C.'), 'Heat to 180 degrees Celsius.');
  assert.equal(say('Pour into a 9 x 13 pan.'), 'Pour into a 9 by 13 pan.'); assert.equal(say('A 9x13 pan'), 'A 9 by 13 pan');
  assert.equal(say('Add 250g flour and 1 lb butter, 2 lbs sugar.'), 'Add 250 grams flour and 1 pound butter, 2 pounds sugar.');
  assert.equal(say('Salt & pepper, 5% cream, etc.'), 'Salt and pepper, 5 percent cream, et cetera');
});

test('plain text is left exactly as it is', () => {
  for (const t of ['Heat the oil in a large skillet over medium heat.', 'Mix well, then chill for 2 hours.', 'Cook 4 minutes at 380 degrees Fahrenheit.', 'Take 2 of the 3 eggs.', 'Serves 4-6 people.']) { const s = speakable(t); assert.equal(s.text, t); assert.ok(!s.changed); assert.deepEqual(s.toOriginal(5, 3), { start: 5, length: 3 }); }
});

test('the highlight maps back to the words that are shown', () => {
  const orig = 'Roll 1½-inch balls, bake 15-20 min at 350°F until done.';
  const s = speakable(orig);
  const find = (spoken, word) => { const i = s.text.indexOf(word, spoken); return i; };
  // a word before any change maps to itself
  const roll = s.toOriginal(s.text.indexOf('Roll'), 4); assert.equal(orig.substr(roll.start, roll.length), 'Roll');
  // a word inside a replaced piece maps to the whole piece
  const half = s.toOriginal(s.text.indexOf('half'), 4); assert.equal(orig.substr(half.start, half.length), '1½');
  const to = s.toOriginal(s.text.indexOf(' to ') + 1, 2); assert.ok(orig.substr(to.start, to.length).includes('15'));
  const f = s.toOriginal(s.text.indexOf('Fahrenheit'), 10); assert.equal(orig.substr(f.start, f.length), '350°F');
  // a word after all the changes still lands right
  const until = s.toOriginal(s.text.indexOf('until'), 5); assert.equal(orig.substr(until.start, until.length), 'until');
  const done = s.toOriginal(s.text.indexOf('done'), 4); assert.equal(orig.substr(done.start, done.length), 'done');
  const balls = s.toOriginal(s.text.indexOf('balls'), 5); assert.equal(orig.substr(balls.start, balls.length), 'balls');
});

test('hearing itself: runs of the direction being read are dropped, the person\'s words stay', () => {
  const step = 'Heat remaining olive oil in a large skillet over medium-high heat.';
  const heard = 'olive oil in a large skillet recipe stop over medium high heat'.split(' ').map((t) => ({ t }));
  const r = stripEcho(heard, step);
  assert.deepEqual(r.kept.map((x) => x.t), ['recipe', 'stop']); assert.equal(r.removed, 10);
  // a command that is not part of the step is untouched; short coincidences (fewer than 3 words in a row) are kept
  assert.equal(stripEcho('recipe next step'.split(' ').map((t) => ({ t })), step).removed, 0);
  assert.equal(stripEcho('recipe the heat'.split(' ').map((t) => ({ t })), step).removed, 0);
  // even if the step itself says "next step", the person's wake word keeps it from being swallowed
  const odd = stripEcho('recipe next step'.split(' ').map((t) => ({ t })), 'Go to the next step now.'); assert.deepEqual(odd.kept.map((x) => x.t), ['recipe', 'next', 'step']);
});
