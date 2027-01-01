// What the app reads out of words: times, helpings, web addresses, steps and whole recipes, and what a pasted text is colored like at the start.
// The examples are shared with Android: tests/fixtures/reading.json, app/src/test/…/core/ReadingTest.kt.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { looseMinutes, timerSeconds } from '../www/js/engine/durations.js';
import { servingsIn, factsIn, factAcross } from '../www/js/engine/facts.js';
import { parse, recipeLines } from '../www/js/engine/textparser.js';
import { stepLines } from '../www/js/engine/rescue.js';
import { resolve, assembleLines } from '../www/js/engine/recstate.js';
import { linesToText } from '../www/js/engine/livesel.js';
import { buildTextDoc, rowsForText } from '../www/js/data/pages.js';
import { ImportService } from '../www/js/data/importer.js';

const shared = JSON.parse(readFileSync(new URL('./fixtures/reading.json', import.meta.url)));
/** Every example that is read otherwise, all of them at once. */
const same = (wrong) => assert.deepEqual(wrong.filter(([, got, want]) => JSON.stringify(got) !== JSON.stringify(want)), []);
const named = (list) => list.map((i) => `${i.header ? '#' : ''}${i.text.trim()}`);

test('times are read the way people write them', () => {
  same(shared.minutes.map(([t, want]) => [t, looseMinutes(t), want]));
  same(shared.timers.map(([t, want]) => [t, timerSeconds(t), want]));
});

test('helpings: a count of people or pieces, never a size or a volume', () => same(shared.servings.map(([t, want]) => [t, servingsIn(t), want])));

test('a line is a fact only when it holds nothing else', () => {
  same(shared.facts.map(([t, want]) => { const f = factsIn(t); return [t, f && Object.fromEntries(f.map((x) => [x.key, x.value])), want]; }));
  same(shared.across.map(([a, b, want]) => [`${a} / ${b}`, factAcross(a, b), want]));
});

test('web addresses in a text lose what the sentence put around them', () => same(shared.addresses.map(([line, url, site]) => {
  const r = parse(`Apple Cake\n${line}\nIngredients\n2 cups flour\n3 apples\n1 cup sugar\nDirections\nMix everything well and bake for 40 minutes.`).recipe; return [line, [r.sourceUrl, r.sourceName], [url, site]];
})));

test('a link is opened with every sign a browser would accept', () => same(shared.links.map(([typed, want]) => [typed, ImportService.prototype.normalizeUrl(typed), want])));

test('steps: a wrapped line joins the one above, typed small letters do not glue the steps together', () => same(shared.steps.map(([ls, want]) => [ls, stepLines(ls.join('\n')), want])));

test('whole recipes: every ingredient and every step arrives, each in its place', () => {
  for (const x of shared.recipes) {
    const r = parse(x.lines.join('\n')).recipe;
    assert.deepEqual([r.title, r.prepMinutes ?? null, r.cookMinutes ?? null, r.totalMinutes ?? null, r.servings ?? null], [x.title, x.prep, x.cook, x.total, x.servings], x.about);
    assert.deepEqual(named(r.ingredients), x.ingredients, x.about); assert.deepEqual(named(r.directions), x.steps, x.about);
    if (x.timers) assert.deepEqual(r.directions.map((d) => d.timerSeconds ?? null), x.timers, x.about);
    if (x.kept) { const l = recipeLines(x.lines.join('\n')); assert.deepEqual([...new Set([l.name, ...l.rows])].sort((a, b) => a - b), x.kept.flatMap(([a, b]) => Array.from({ length: b - a + 1 }, (_, i) => a + i)), x.about); }
  }
  for (const x of shared.picked) { const r = parse(x.lines.join('\n'), 'OCR', null, null, { picked: true }).recipe; assert.deepEqual([r.title, named(r.ingredients), named(r.directions)], [x.title, x.ingredients, x.steps], x.about); }
});

const start = (text) => buildTextDoc(rowsForText(text), { measure: (t) => t.length * 20, render: () => '' }).doc;

test('the name of a recipe is never what the page wrote above it', () => {
  const { above, names, alone, below } = shared.names, wrong = [];
  const both = (lines) => { const text = [...lines, ...below].join('\n'), made = parse(linesToText(assembleLines(resolve(start(text), [], 390))), 'OCR', null, null, { picked: true }).recipe; return [parse(text).recipe.title, made.title]; };
  for (const name of names) for (const a of [[], ...above]) wrong.push([[...a, name], both([...a, name]), [name, name]]);
  for (const name of alone) wrong.push([[name], both([name]), [name, name]]);
  same(wrong);
});

test('a page that comes as one endless line, or as thousands of tiny ones, neither hangs the app nor stops it', () => {
  const began = performance.now();
  for (const bit of shared.endless) {
    const long = bit.repeat(Math.ceil(12000 / bit.length)), text = `Cake\nPrep Time: 10 min\nIngredients\n1 cup ${long}\n2 eggs\nDirections\n1. Mix ${long}`;
    parse(long); parse(text); stepLines(long); timerSeconds(long); looseMinutes(long);
    assert.equal(parse(linesToText(assembleLines(resolve(start(text), [], 390))), 'OCR', null, null, { picked: true }).recipe.title, 'Cake', JSON.stringify(bit));
  }
  assert.ok(performance.now() - began < 60_000, 'it takes too long');
});

test('a pasted text starts with the recipe colored, and with everything when nothing looks like one', () => {
  for (const x of shared.starts) {
    const lines = [...x.above, ...Array(x.times).fill(x.talk), ...x.below], doc = start(lines.join('\n'));
    const all = doc.frames.flatMap((f) => f.lines), kept = [...new Set(all.filter((l) => l.bubbled).map((l) => l.of))].sort((a, b) => a - b), n = x.above.length;
    const want = lines.map((_, i) => i).filter((i) => (x.kept === 'around' ? i < n || i >= n + x.times : i >= x.kept[0] && i <= x.kept[1])); assert.deepEqual(kept, want, x.about);
  }
});
