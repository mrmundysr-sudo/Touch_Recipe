// Backspace at the start of a Recipe Rescue line joins it onto the line above, in one Undo step.
import test from 'node:test';
import assert from 'node:assert/strict';
import * as R from '../www/js/engine/rescue.js';
import { Recipe, Ingredient, Direction } from '../www/js/engine/models.js';

const mk = () => R.state(R.newDraft({ recipe: Recipe({
  directions: [Direction({ text: 'Bake one sheet at time on the center rack at' }), Direction({ text: '375°F until brown, about 10 minutes.' }), Direction({ text: 'Chill', header: true }), Direction({ text: 'Rest.' })],
  ingredients: [Ingredient({ text: '1 cup' }), Ingredient({ text: 'flour' })] }) }));
const D = (s) => s.draft.recipe.directions;
test('a step joins the end of the step above with one space and the caret at the join', () => {
  const s = mk(); const j = R.joinPrev(s, D(s)[1].id, D(s)[1].text);
  assert.equal(D(j.state)[0].text, 'Bake one sheet at time on the center rack at 375°F until brown, about 10 minutes.'); assert.equal(j.caret, 'Bake one sheet at time on the center rack at'.length + 1);
  assert.equal(j.prevId, D(s)[0].id); assert.equal(D(j.state).length, 3); assert.equal(D(j.state)[0].timerSeconds, 600);
});
test('one undo splits it again', () => { const s = mk(); const j = R.joinPrev(s, D(s)[1].id, D(s)[1].text); assert.deepEqual(D(R.undo(j.state)).map((x) => x.text), D(s).map((x) => x.text)); });
test('the text now in the box (not yet saved) is what gets joined', () => { const s = mk(); const j = R.joinPrev(s, D(s)[1].id, 'edited text'); assert.equal(D(j.state)[0].text, 'Bake one sheet at time on the center rack at edited text'); });
test('first line and headings do nothing', () => {
  const s = mk();
  assert.equal(R.joinPrev(s, D(s)[0].id, 'x'), null); assert.equal(R.joinPrev(s, D(s)[2].id, 'Chill'), null); assert.equal(R.joinPrev(s, D(s)[3].id, 'Rest.'), null);
});
test('ingredients join too, and an empty line just disappears', () => {
  const s = mk(); const i = s.draft.recipe.ingredients;
  assert.equal(R.joinPrev(s, i[1].id, 'flour').state.draft.recipe.ingredients[0].text, '1 cup flour');
  assert.equal(R.joinPrev(s, i[1].id, '').state.draft.recipe.ingredients.length, 1);
});
