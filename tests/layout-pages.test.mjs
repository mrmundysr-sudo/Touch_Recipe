// The pages in tests/fixtures/layout are read by both apps (Android in core/LayoutPagesTest.kt) and must give the same recipe.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import * as Layout from '../www/js/engine/layout.js';
import { parse } from '../www/js/engine/textparser.js';
import { ImportMethod } from '../www/js/engine/models.js';
import { pdfText } from '../www/js/data/importer.js';
import * as Q from '../www/js/engine/quantity.js';

const dir = new URL('./fixtures/layout/', import.meta.url);
const pages = readdirSync(dir).filter((f) => f.endsWith('.json')).sort().map((name) => ({ name, ...JSON.parse(readFileSync(new URL(name, dir), 'utf8')) }));
const piece = ([text, left, top, right, bottom, page = 0]) => ({ text, left, top, right, bottom, page });

/** The iPhone hands over one word at a time, in boxes as tall as the line instead of the letters. */
function asWords(l) {
  const per = (l.right - l.left) / l.text.length, h = l.bottom - l.top;
  return [...l.text.matchAll(/\S+/g)].map((m) => ({ text: m[0], left: l.left + per * m.index, right: l.left + per * (m.index + m[0].length), top: l.top - h * 0.2, bottom: l.bottom + h * 0.18, page: l.page }));
}

function check(p, pieces) {
  const x = parse(Layout.read(pieces), ImportMethod.TEXT).recipe;
  assert.deepEqual({ title: x.title, servings: x.servings, prep: x.prepMinutes, cook: x.cookMinutes, total: x.totalMinutes, ingredients: x.ingredients.map((i) => i.text), directions: x.directions.map((i) => i.text), notes: x.notes }, p.recipe, p.name);
}

test('every page is read in the right order', () => {
  assert.ok(pages.length >= 4);
  for (const p of pages) {
    const got = Layout.readWithNotes(p.pieces.map(piece));
    assert.equal(got.text, p.text.join('\n'), p.name);
    assert.deepEqual(got.extra.split('\n').filter(Boolean), p.another, p.name);
    assert.equal(got.notes.length > 0, p.another.length > 0, p.name);
  }
});

test('the order does not depend on the order in the file', () => {
  for (const p of pages) assert.equal(Layout.read(p.pieces.map(piece).reverse()), p.text.join('\n'), p.name);
});

test('the recipe is complete, from whole lines and from the iPhone\'s single words', () => {
  for (const p of pages) { check(p, p.pieces.map(piece)); check(p, p.pieces.map(piece).flatMap(asWords)); }
});

test('the iPhone bridge\'s answer goes through the reader', () => {
  const p = pages.find((x) => x.name === 'amount-table.json');
  const words = p.pieces.map(piece).flatMap(asWords);
  const got = pdfText({ text: words.map((w) => w.text).join(' '), lines: words });
  assert.deepEqual(got.text.split('\n').filter(Boolean), p.text.filter(Boolean)); assert.ok(got.extra.includes('Maple Carrots'));
});

/** Pages nobody printed, with rows of every distance, step numbers of every kind, one column or two, in whole lines or single words. (Kotlin: LayoutPagesTest) */
test('step numbers and rows of every size and distance give the same recipe', () => {
  const F = 10, W = 0.5, lists = [['1 cup sugar', '2 eggs, beaten', '3 tbsp melted butter', '4 cups flour', 'Juice of 2 lemons'], ['2 cups flour', '1/2 cup butter', '3 eggs', '1 cup sugar', '1 pinch of salt']];
  const steps = [['Heat the oven to 350 F and grease', 'a square pan with some butter.'], ['Press the crust into the pan.'], ['Whisk the eggs with the sugar and', 'the juice, pour them over the', 'crust and bake for 25 minutes.'], ['Cool completely before cutting.']];
  const box = (text, left, y, size, k) => ({ text, left, right: left + text.length * size * W, top: y - (size * k) / 2, bottom: y + (size * k) / 2 });
  const words = (t, x, y, size, k) => [...t.matchAll(/\S+/g)].map((m) => box(m[0], x + m.index * size * W, y, size, k)), whole = (t, x, y, size, k) => [box(t, x, y, size, k)];
  let pages = 0;
  for (const put of [words, whole]) for (const k of [0.7, 1, 1.28]) for (const pitch of [1.25, 1.5, 1.8]) for (const extra of [0, 0.4, 0.9]) for (const style of ['hanging', 'column', 'large', 'inline']) for (const beside of [false, true]) for (const list of lists) {
    if (style === 'large' && extra < 0.4) continue;                                                    // nobody prints large numbers that touch each other
    const p = F * pitch, all = put('Lemon Bars', 40, 40, 20, k), col = beside ? 300 : 40, text = col + { hanging: 12, column: 18, large: 22, inline: 14 }[style]; let y = 80;
    all.push(...put('Ingredients', 40, y, 14, k)); y += p + 8; for (const t of list) { all.push(...put(t, 52, y, F, k)); y += p + extra * F; }
    y = beside ? 80 : y + 16; all.push(...put('Directions', col, y, 14, k)); y += p + 8;
    steps.forEach((lines, i) => {
      if (style === 'inline') all.push(...put(`${i + 1}. ${lines[0]}`, col + 2, y, F, k));
      else { const t = style === 'hanging' ? `${i + 1}.` : `${i + 1}`, size = style === 'large' ? 22 : F; all.push(box(t, style === 'hanging' ? text - 2.7 - t.length * F * W : col, style === 'large' && lines.length > 1 ? y + p / 2 : y, size, k), ...put(lines[0], text, y, F, k)); }
      lines.slice(1).forEach((l, j) => all.push(...put(l, text, y + (j + 1) * p, F, k))); y += lines.length * p + extra * F + (style === 'large' ? 8 : 0);
    });
    const r = parse(Layout.read(all), ImportMethod.TEXT).recipe, about = `${put.name} ${style} ${k} ${pitch} ${extra} ${beside}`; pages++;
    assert.equal(r.title, 'Lemon Bars', about); assert.deepEqual(r.ingredients.map((i) => i.text), list, about); assert.deepEqual(r.directions.map((d) => d.text), steps.map((l) => l.join(' ')), about);
  }
  assert.equal(pages, 792);
});

test('the fraction slash of web pages and PDFs is a real amount', () => {
  assert.equal(Q.parseLeading('1 1⁄2 cups turkey').low, 1.5);
  assert.equal(Q.scale('1 1⁄2 cups turkey', 2), '3 cups turkey');
  assert.equal(Q.scale('1∕4 tsp salt', 2), '1/2 tsp salt');
  assert.equal(Q.tidyAmounts('1 1⁄2 cups turkey'), '1½ cups turkey');
  assert.equal(Q.tidyAmounts('salt⁄pepper mix'), 'salt⁄pepper mix');
});
