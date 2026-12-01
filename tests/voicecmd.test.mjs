// Cook Mode read-aloud: time amounts, highlight pieces, and the wake-word command reader.
import test from 'node:test';
import assert from 'node:assert/strict';
import { timeSpans, segments, createCommandParser } from '../www/js/engine/voicecmd.js';

const found = (t) => timeSpans(t).map((s) => t.slice(s.start, s.end));

test('time amounts are found and nothing else is', () => {
  assert.deepEqual(found('Soften for 5 minutes. Set aside.'), ['5 minutes']);
  assert.deepEqual(found('Chill for 15 minutes, or up to overnight.'), ['15 minutes']);
  assert.deepEqual(found('Bake 15-20 minutes, then rest 1 ½ hours.'), ['15-20 minutes', '1 ½ hours']);
  assert.deepEqual(found('Simmer 1 1/2 hrs or half an hour; a minute more'), ['1 1/2 hrs', 'half an hour', 'a minute']);
  assert.deepEqual(found('Bake at 350° with 2 cups flour and a 9 x 13 pan'), []);
  assert.deepEqual(found('Use a second pan'), []);
});

test('segments rebuild the exact text and mark time amounts and the spoken word', () => {
  const t = 'Soften for 5 minutes. Set aside.';
  const hl = { start: t.indexOf('Set'), length: 3 };
  const seg = segments(t, hl);
  assert.equal(seg.map((s) => s.text).join(''), t);
  assert.deepEqual(seg.filter((s) => s.time).map((s) => s.text), ['5 minutes']);
  assert.deepEqual(seg.filter((s) => s.spoken).map((s) => s.text), ['Set']);
  const inTime = segments(t, { start: t.indexOf('5'), length: 1 });   // a spoken word inside a time amount keeps both marks
  assert.equal(inTime.map((s) => s.text).join(''), t);
  assert.deepEqual(inTime.filter((s) => s.spoken && s.time).map((s) => s.text), ['5']);
  assert.equal(segments(t, { start: 999, length: 4 }).map((s) => s.text).join(''), t);
  assert.deepEqual(segments(''), []);
});

const run = (parts) => { const p = createCommandParser(); const out = []; let t = 0; for (const x of parts) { const c = p.feed(x, (t += 300)); if (c) out.push(c); } return out; };

test('each command works only after the wake word, as a growing transcript', () => {
  assert.deepEqual(run(['Recipe', 'Recipe next', 'Recipe next step']), ['next']);
  assert.deepEqual(run(['recipe previous step']), ['previous']);
  assert.deepEqual(run(['Recipe, repeat that!']), ['repeat']);
  assert.deepEqual(run(['Recipe repeat', 'Recipe repeat the', 'Recipe repeat the step']), ['repeat']);
  assert.deepEqual(run(['Recipe stop']), ['stop']);
});

test('speech without the wake word, or with something else after it, does nothing', () => {
  assert.deepEqual(run(['next step', 'stop', 'repeat that', 'previous step']), []);
  assert.deepEqual(run(['this recipe is great', 'this recipe is great and then stop']), []);
  assert.deepEqual(run(['Recipe what time is it']), []);
});

test('a command is reported once, and the next one in the same transcript still works', () => {
  assert.deepEqual(run(['Recipe next step', 'Recipe next step and', 'Recipe next step and Recipe stop']), ['next', 'stop']);
  assert.deepEqual(run(['Recipe next step', 'Recipe next step Recipe next step']), ['next', 'next']);
});

test('a revised transcript or a new session starts clean', () => {
  const p = createCommandParser();
  assert.equal(p.feed('Recipe next step', 1), 'next');
  p.reset();
  assert.equal(p.feed('Recipe next step', 2), 'next');
  assert.equal(p.feed('hello', 3), null);   // shorter transcript than before
  assert.equal(p.feed('hello Recipe stop', 4), 'stop');
});

test('a wake word that is never followed by a command expires', () => {
  const p = createCommandParser({ windowMs: 1000 });
  assert.equal(p.feed('Recipe', 0), null); assert.ok(p.armed);
  p.tick(1500); assert.ok(!p.armed);
  assert.equal(p.feed('Recipe Recipe stop', 2000), 'stop');   // the transcript keeps growing
  const q = createCommandParser({ windowMs: 1000 });
  q.feed('Recipe', 0);
  assert.equal(q.feed('Recipe next step', 1500), null);   // too late: the old wake word expired
});
