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

test('the fraction slash of web pages and PDFs is a real amount', () => {
  assert.equal(Q.parseLeading('1 1⁄2 cups turkey').low, 1.5);
  assert.equal(Q.scale('1 1⁄2 cups turkey', 2), '3 cups turkey');
  assert.equal(Q.scale('1∕4 tsp salt', 2), '1/2 tsp salt');
  assert.equal(Q.tidyAmounts('1 1⁄2 cups turkey'), '1½ cups turkey');
  assert.equal(Q.tidyAmounts('salt⁄pepper mix'), 'salt⁄pepper mix');
});
