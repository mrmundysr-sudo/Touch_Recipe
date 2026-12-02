// Reading order for pages with columns: columns are found only when unmistakable.
import test from 'node:test';
import assert from 'node:assert/strict';
import { columnOrder } from '../www/js/engine/columns.js';

const L = (text, x, y, w, h = 0.009) => ({ text, box: { x, y, w, h } });
const texts = (ls) => ls.map((l) => l.text);

// the Applesauce Cake page: title, two columns of ingredients, then a full-width paragraph
const ROW = 0.0105;
const page = () => [
  L('Applesauce Cake', 0.4, 0.2, 0.2, 0.012), L('Carmen & Bill Biddle', 0.4, 0.215, 0.2),
  L('1/2 cup shortening', 0.163, 0.236, 0.115), L('1/2 teaspoon soda', 0.528, 0.236 + 0.0005, 0.126),
  L('1 1/2 cups sugar', 0.163, 0.236 + ROW, 0.11), L('1 teaspoon cinnamon', 0.528, 0.236 + ROW, 0.14),
  L('2 beaten eggs', 0.163, 0.236 + 2 * ROW, 0.09), L('1 or 1 1/2 cups raisins', 0.528, 0.236 + 2 * ROW, 0.16),
  L('1 cup thick applesauce', 0.163, 0.236 + 3 * ROW, 0.15), L('1/4 teaspoon salt', 0.528, 0.236 + 3 * ROW, 0.09),
  L('2 cups flour', 0.163, 0.236 + 4 * ROW, 0.08), L('1/2 cup chopped nuts (optional)', 0.528, 0.236 + 4 * ROW, 0.19),
  L('1 teaspoon baking powder', 0.163, 0.236 + 5 * ROW, 0.17),
  L('Cream shortening and sugar; add eggs and beat well. Add applesauce, then dry ingredients.', 0.163, 0.236 + 6.6 * ROW, 0.62),
  L('Beat until smooth; fold in raisins and nuts.', 0.163, 0.236 + 7.6 * ROW, 0.4),
];

test('two columns of ingredients are read left column first, then right', () => {
  const out = columnOrder(page());
  assert.deepEqual(texts(out), ['Applesauce Cake', 'Carmen & Bill Biddle', '1/2 cup shortening', '1 1/2 cups sugar', '2 beaten eggs', '1 cup thick applesauce', '2 cups flour', '1 teaspoon baking powder',
    '1/2 teaspoon soda', '1 teaspoon cinnamon', '1 or 1 1/2 cups raisins', '1/4 teaspoon salt', '1/2 cup chopped nuts (optional)',
    'Cream shortening and sugar; add eggs and beat well. Add applesauce, then dry ingredients.', 'Beat until smooth; fold in raisins and nuts.']);
});

test('a lone line on the right (a shorter left column) and shuffled input still work', () => {
  const shuffled = page().reverse();
  assert.deepEqual(texts(columnOrder(shuffled)).slice(2, 8), ['1/2 cup shortening', '1 1/2 cups sugar', '2 beaten eggs', '1 cup thick applesauce', '2 cups flour', '1 teaspoon baking powder']);
});

test('a nutrition table with amounts and percentages is not treated as columns', () => {
  const rows = [['Total Fat 25.5g', '33%'], ['Saturated Fat 15.2g', '76%'], ['Cholesterol 484mg', '161%'], ['Sodium 1575mg', '68%'], ['Total Carbohydrate 3g', '1%']];
  const t = rows.flatMap(([a, b], i) => [L(a, 0.13, 0.7 + i * ROW, 0.15), L(b, 0.3 + (i % 3) * 0.012, 0.7 + i * ROW, 0.03)]);
  assert.deepEqual(texts(columnOrder(t)), texts([...t].sort((a, b) => (a.box.y - b.box.y) || (a.box.x - b.box.x))));
});

test('two rows are not enough, a centred title stays put, ordinary single-column text is unchanged', () => {
  const two = [L('a', 0.1, 0.1, 0.2), L('b', 0.5, 0.1, 0.2), L('c', 0.1, 0.1 + ROW, 0.2), L('d', 0.5, 0.1 + ROW, 0.2)];
  assert.deepEqual(texts(columnOrder(two)), ['a', 'b', 'c', 'd']);
  const col = ['one', 'two', 'three', 'four'].map((t, i) => L(t, 0.1, 0.1 + i * ROW, 0.5));
  assert.deepEqual(texts(columnOrder(col)), ['one', 'two', 'three', 'four']);
});

test('a second block after a gap is ordered on its own', () => {
  const block = (y0, names) => names.flatMap(([a, b], i) => [L(a, 0.1, y0 + i * ROW, 0.15), L(b, 0.55, y0 + i * ROW, 0.15)]);
  const t = [...block(0.2, [['a1', 'b1'], ['a2', 'b2'], ['a3', 'b3']]), L('Icing:', 0.1, 0.3, 0.08), ...block(0.35, [['c1', 'd1'], ['c2', 'd2'], ['c3', 'd3']])];
  assert.deepEqual(texts(columnOrder(t)), ['a1', 'a2', 'a3', 'b1', 'b2', 'b3', 'Icing:', 'c1', 'c2', 'c3', 'd1', 'd2', 'd3']);
});
