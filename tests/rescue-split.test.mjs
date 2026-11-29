// Enter inside a Recipe Rescue line splits it at the cursor: the text after the cursor becomes a new line below, in one Undo step.
import test from 'node:test';
import assert from 'node:assert/strict';
import * as R from '../www/js/engine/rescue.js';
import { Recipe, Ingredient, Direction } from '../www/js/engine/models.js';

const mk = () => {
  const d = [Direction({ text: 'Mix the flour. Add the eggs and stir for 5 minutes.' }), Direction({ text: 'Bake.' })];
  const i = [Ingredient({ text: '1 cup flour 2 eggs' })];
  return R.state(R.newDraft({ recipe: Recipe({ directions: d, ingredients: i }) }));
};
test('a step splits at the cursor: before stays, after becomes the next step', () => {
  const s = mk(); const id = s.draft.recipe.directions[0].id; const text = s.draft.recipe.directions[0].text; const at = text.indexOf('Add');
  const n = R.splitLine(s, id, text.slice(0, at), text.slice(at), 'new1');
  const d = n.draft.recipe.directions;
  assert.deepEqual(d.map((x) => x.text), ['Mix the flour.', 'Add the eggs and stir for 5 minutes.', 'Bake.']); assert.equal(d[1].id, 'new1');
  assert.equal(d[1].timerSeconds, 300); assert.equal(d[0].timerSeconds, null);
});
test('one undo puts the step back together', () => {
  const s = mk(); const id = s.draft.recipe.directions[0].id;
  const n = R.splitLine(s, id, 'Mix', 'the flour. Add the eggs and stir for 5 minutes.', 'n');
  assert.equal(R.undo(n).draft.recipe.directions.length, 2); assert.equal(R.undo(n).draft.recipe.directions[0].text, s.draft.recipe.directions[0].text);
});
test('Enter at the end makes an empty new step below; at the start, the text moves down', () => {
  const s = mk(); const id = s.draft.recipe.directions[1].id;
  assert.deepEqual(R.splitLine(s, id, 'Bake.', '', 'e').draft.recipe.directions.map((x) => x.text), ['Mix the flour. Add the eggs and stir for 5 minutes.', 'Bake.', '']);
  assert.deepEqual(R.splitLine(s, id, '', 'Bake.', 'e').draft.recipe.directions.map((x) => x.text).slice(1), ['', 'Bake.']);
});
test('ingredients split the same way, and the new line is not a heading', () => {
  const s = mk(); const id = s.draft.recipe.ingredients[0].id;
  const n = R.splitLine(R.toggleHeader(s, id), id, '1 cup flour', '2 eggs', 'i2'); const l = n.draft.recipe.ingredients;
  assert.deepEqual(l.map((x) => x.text), ['1 cup flour', '2 eggs']); assert.equal(l[0].header, true); assert.equal(l[1].header, false);
});
test('a selected range is replaced: text between the two ends is dropped', () => {
  const s = mk(); const id = s.draft.recipe.directions[1].id;
  assert.deepEqual(R.splitLine(s, id, 'Ba', 'e.', 'x').draft.recipe.directions.map((x) => x.text).slice(1), ['Ba', 'e.']);
});
test('an unknown id changes nothing', () => { const s = mk(); assert.equal(R.splitLine(s, 'nope', 'a', 'b', 'x'), s); });
