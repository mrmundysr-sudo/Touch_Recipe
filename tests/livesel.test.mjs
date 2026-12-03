// Live-page word selection: the pure rules (www/js/engine/livesel.js) and that the injected bundle is built from them.
import test from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import * as S from '../www/js/engine/livesel.js';
import * as Text from '../www/js/engine/textparser.js';

const require = createRequire(import.meta.url);
// words laid out in a column of blocks: each block is a row of words
let order = 0;
const rows = (blocks, { head = false } = {}) => blocks.flatMap((text, bi) => text.split(' ').map((t, i) => ({ id: `${head ? 'h' : 'p'}${bi}:${i}`, text: t, x: 10 + i * 40, y: 20 + bi * 30 + (head ? 0 : 200), w: 36, h: 20, order: order++, blk: `${head ? 'h' : 'p'}${bi}`, head, h1: head })));
const W = (blocks, o) => { order = 0; return rows(blocks, o); };

test('categories: fixed distinct colours and a loop in both directions', () => {
  assert.deepEqual(S.SEQUENCE, ['title', 'notes', 'time', 'ingredients', 'steps']);
  assert.equal(new Set(S.CATEGORIES.map((c) => c.color)).size, 5);
  assert.equal(S.categoryOf('title').color, '#1E7B46');
  assert.equal(S.cycle('steps', 1), 'title');
  assert.equal(S.cycle('title', -1), 'steps');
  let c = 'notes'; for (let i = 0; i < 5; i++) c = S.cycle(c, 1); assert.equal(c, 'notes');
});

test('guess: confident guesses for each kind of text', () => {
  assert.equal(S.guessCategory(W(['Smoky Weeknight Chili'], { head: true })).id, 'title');
  assert.equal(S.guessCategory(W(['Prep Time: 15 minutes Cook Time: 45 minutes'])).id, 'time');
  assert.equal(S.guessCategory(W(['2 tablespoons olive oil', '1 large onion, diced', '3 cloves garlic, minced', '1 pound ground beef'])).id, 'ingredients');
  assert.equal(S.guessCategory(W(['Heat the oil in a large pot over medium heat and cook the onion until soft.', 'Add the garlic and beef and cook until browned, breaking up the meat.'])).id, 'steps');
  assert.equal(S.guessCategory(W(['Note: leftovers keep for four days in the fridge.'])).id, 'notes');
  assert.ok(S.guessCategory(W(['2 tablespoons olive oil', '1 large onion, diced', '3 cloves garlic, minced'])).confident);
});

test('guess: when unsure, the default sequence Title → Notes → Time → Ingredients → Steps', () => {
  const vague = W(['Something that is hard to place']);
  const g = S.guessCategory(vague); assert.equal(g.confident, false); assert.equal(g.id, 'title');
  assert.equal(S.guessCategory(vague, 'title').id, 'notes');
  assert.equal(S.guessCategory(vague, 'notes').id, 'time');
  assert.equal(S.guessCategory(vague, 'time').id, 'ingredients');
  assert.equal(S.guessCategory(vague, 'ingredients').id, 'steps');
  assert.equal(S.guessCategory(vague, 'steps').id, 'title');
});

const ids = (ws) => ws.map((w) => w.id);
test('rect and swipe hit-testing: a swipe touches only the line it started on', () => {
  const ws = W(['one two three four', 'five six seven eight'], { head: true });
  assert.deepEqual(S.wordsInRect(ws, { x: 0, y: 0, w: 100, h: 60 }).map((w) => w.text), ['one', 'two', 'five', 'six']);
  const line = (y0, x0, x1) => [{ x: x0, y: y0 }, { x: (x0 + x1) / 2, y: y0 + 3 }, { x: x1, y: y0 + 25 }];  // the finger drifts down a little
  assert.deepEqual(S.swipeWords(ws, line(30, 12, 112)).map((w) => w.text), ['one', 'two', 'three']);
  assert.equal(S.swipeMode([{ x: 100, y: 0 }, { x: 10, y: 0 }]), 'remove');
  assert.equal(S.swipeMode([{ x: 10, y: 0 }, { x: 100, y: 0 }]), 'add');
});

test('resolve: box, category change, swipe add/remove, newest box wins, ownership', () => {
  const box = (id, idsIn, cat) => ({ type: 'box', id, ids: idsIn, cat });
  let r = S.resolve([]); assert.equal(r.cats.size, 0); assert.equal(r.active, 'title');
  r = S.resolve([box('b1', ['a', 'b', 'c', 'd'], 'ingredients')]);
  assert.equal(r.active, 'ingredients'); assert.equal(r.cats.get('a'), 'ingredients');
  // the person picks another category for that box: its words follow
  r = S.resolve([box('b1', ['a', 'b', 'c', 'd'], 'ingredients'), { type: 'cat', boxId: 'b1', cat: 'steps' }]);
  assert.deepEqual([...r.cats.values()], ['steps', 'steps', 'steps', 'steps']); assert.equal(r.active, 'steps');
  // a newer overlapping box takes the shared words; a later change to the OLDER box does not take them back
  const acts = [box('b1', ['a', 'b', 'c', 'd'], 'ingredients'), box('b2', ['c', 'd', 'e'], 'steps'), { type: 'cat', boxId: 'b1', cat: 'notes' }];
  r = S.resolve(acts);
  assert.deepEqual(['a', 'b', 'c', 'd', 'e'].map((k) => r.cats.get(k)), ['notes', 'notes', 'steps', 'steps', 'steps']);
  assert.equal(r.active, 'steps', 'the latest box stays the active category');
  // swipes: add in the category that was active when made; left removes whatever category the words had
  r = S.resolve([...acts, { type: 'mark', mode: 'add', ids: ['x', 'y'], cat: 'steps' }, { type: 'mark', mode: 'remove', ids: ['a', 'x'], cat: 'steps' }]);
  assert.equal(r.cats.get('x'), undefined); assert.equal(r.cats.get('y'), 'steps'); assert.equal(r.cats.get('a'), undefined);
  // a category change of box b1 must not touch words a swipe took over
  r = S.resolve([box('b1', ['a', 'b'], 'notes'), { type: 'mark', mode: 'add', ids: ['b'], cat: 'time' }, { type: 'cat', boxId: 'b1', cat: 'steps' }]);
  assert.deepEqual([r.cats.get('a'), r.cats.get('b')], ['steps', 'time']);
});

test('undo / redo is replaying a shorter or longer list: every prefix resolves', () => {
  const acts = [{ type: 'box', id: 'b1', ids: ['a', 'b'], cat: 'title' }, { type: 'cat', boxId: 'b1', cat: 'notes' }, { type: 'mark', mode: 'add', ids: ['c'], cat: 'notes' }, { type: 'mark', mode: 'remove', ids: ['a'], cat: 'notes' }];
  const sizes = [0, 1, 2, 3, 3].slice(0, 5); const got = [];
  for (let n = 0; n <= acts.length; n++) got.push(S.resolve(acts.slice(0, n)).cats.size);
  assert.deepEqual(got, [0, 2, 2, 3, 2]); void sizes;
});

test('assemble and text: lines per block, in page order, under headings the parser knows', () => {
  const ws = [...W(['Smoky Weeknight Chili'], { head: true }), ...W(['Prep Time: 15 minutes'])];
  order = 0;
  const all = [
    ...['Smoky', 'Weeknight', 'Chili'].map((t, i) => ({ id: `t${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: i, blk: 'h', head: true })),
    ...['Prep', 'Time:', '15', 'minutes'].map((t, i) => ({ id: `m${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: 3 + i, blk: 'p1', head: false })),
    ...['2', 'tablespoons', 'olive', 'oil'].map((t, i) => ({ id: `i${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: 7 + i, blk: 'li1', head: false })),
    ...['1', 'large', 'onion,', 'diced'].map((t, i) => ({ id: `j${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: 11 + i, blk: 'li2', head: false })),
    ...['Heat', 'the', 'oil', 'in', 'a', 'large', 'pot', 'over', 'medium', 'heat.'].map((t, i) => ({ id: `s${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: 15 + i, blk: 'st1', head: false })),
    ...['Note:', 'keeps', 'four', 'days.'].map((t, i) => ({ id: `n${i}`, text: t, x: 0, y: 0, w: 1, h: 1, order: 25 + i, blk: 'nt', head: false })),
  ]; void ws;
  const cats = new Map();
  const put = (prefix, n, c) => { for (let i = 0; i < n; i++) cats.set(`${prefix}${i}`, c); };
  put('t', 3, 'title'); put('m', 4, 'time'); put('i', 4, 'ingredients'); put('j', 4, 'ingredients'); put('s', 10, 'steps'); put('n', 4, 'notes');
  const lines = S.assemble(all, cats);
  assert.deepEqual(lines.map((l) => [l.cat, l.text]), [['title', 'Smoky Weeknight Chili'], ['time', 'Prep Time: 15 minutes'], ['ingredients', '2 tablespoons olive oil'], ['ingredients', '1 large onion, diced'], ['steps', 'Heat the oil in a large pot over medium heat.'], ['notes', 'Note: keeps four days.']]);
  const text = S.linesToText(lines);
  assert.match(text, /^Smoky Weeknight Chili\n\nPrep Time: 15 minutes\n\nIngredients\n2 tablespoons olive oil\n1 large onion, diced\n\nDirections\nHeat the oil/);
  // the existing importer reads it: title, ingredients and directions land in the right places
  const d = Text.parse(text, 'TEXT', null);
  assert.equal(d.recipe.title, 'Smoky Weeknight Chili');
  assert.equal(d.recipe.ingredients.filter((i) => !i.header).length, 2);
  assert.equal(d.recipe.directions.filter((x) => !x.header).length, 1);
});

test('a line break only where the page has one: words of one block in two categories stay in separate lines', () => {
  const ws = ['a', 'b', 'c', 'd'].map((t, i) => ({ id: String(i), text: t, order: i, blk: 'x' }));
  const lines = S.assemble(ws, new Map([['0', 'title'], ['1', 'title'], ['2', 'notes'], ['3', 'notes']]));
  assert.deepEqual(lines, [{ cat: 'title', text: 'a b' }, { cat: 'notes', text: 'c d' }]);
});

test('the page bundle is built from these rules and parses', () => {
  const { bundle } = require('../tools/livebundle.cjs');
  const js = bundle();
  assert.ok(js.includes('function resolve(') && js.includes('window.__trLive') && !/^export /m.test(js));
  assert.doesNotThrow(() => new Function(js));
  assert.ok(!js.includes('"""'), 'safe to embed in a Swift raw string');
});

test('the Python bundle that patch_ios.py embeds is identical to the one the browser test uses', async () => {
  const { spawnSync } = await import('node:child_process');
  const { bundle } = require('../tools/livebundle.cjs');
  const r = spawnSync('python3', ['tools/livebundle.py'], { encoding: 'utf8', cwd: new URL('..', import.meta.url).pathname });
  if (r.error) { console.warn('python3 not available; skipped'); return; }
  assert.equal(r.status, 0, r.stderr);
  assert.equal(r.stdout, bundle());
});

test('the copy of the page script the Android app ships is identical to the bundle (run: python3 tools/livebundle.py > app/src/main/assets/livepage.js)', async () => {
  const { readFileSync } = await import('node:fs');
  const { bundle } = require('../tools/livebundle.cjs');
  assert.equal(readFileSync(new URL('../app/src/main/assets/livepage.js', import.meta.url), 'utf8'), bundle());
});
