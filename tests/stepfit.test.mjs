// Cook Mode split screen: choosing the step's font size (www/js/engine/stepfit.js), with a fake measurement.
import test from 'node:test';
import assert from 'node:assert/strict';
import { largestFit, limitsFor, tight, MAX_PX, MIN_PX, LINE_HEIGHT } from '../www/js/engine/stepfit.js';

// a step of `chars` characters in a box w x h: each character is 0.5 x size wide, a line is LINE_HEIGHT x size tall
const fits = (chars, w, h) => (s) => { const perLine = Math.max(1, Math.floor(w / (s * 0.5))); return Math.ceil(chars / perLine) * s * LINE_HEIGHT <= h; };

test('the limits at Normal, Large and Extra large text', () => {
  assert.deepEqual(limitsFor(1), { tight: 22, min: 22, max: 44 });
  assert.deepEqual(limitsFor(1.2), { tight: 23, min: 26, max: 53 });
  assert.deepEqual(limitsFor(1.4), { tight: 27, min: 31, max: 62 });
  assert.deepEqual(limitsFor(0), { tight: 22, min: 22, max: 44 }); assert.equal(MAX_PX, 44); assert.equal(MIN_PX, 22);
  // at the largest text an iPhone and the app can add up to, a step gets more lines, and is still larger than everything else on the page
  assert.deepEqual(limitsFor(1.7), { tight: 34, min: 34, max: 75 }); assert.ok(limitsFor(1.7).min >= limitsFor(1.4).min);
});

test('a short step gets the largest size, a long one shrinks, one that never fits stays at the smallest', () => {
  assert.equal(largestFit(22, 44, fits(10, 360, 300)), 44);
  const f = fits(200, 360, 300), s = largestFit(22, 44, f);
  assert.ok(s > 22 && s < 44 && f(s) && !f(s + 1), `${s}`);
  assert.equal(largestFit(22, 44, fits(2000, 360, 300)), 22);
});

test('for every length the size is the largest that fits (the next one up overflows)', () => {
  for (const chars of [1, 20, 60, 120, 240, 400, 700]) {
    const f = fits(chars, 340, 260), s = largestFit(22, 44, f);
    if (s > 22) assert.ok(f(s), `${chars} at ${s}`);
    if (s < 44 && f(s)) assert.ok(!f(s + 1), `${chars}: ${s + 1} would also fit`);
  }
  assert.equal(largestFit(10, 30, () => true), 30); assert.equal(largestFit(10, 30, () => false), 10);
});

test('a step that is only a line too long shrinks a little instead of hiding its last word; a really long one stays comfortable and scrolls', () => {
  assert.deepEqual([1, 1.2, 1.4, 1.7, 2].map(tight), [22, 19, 19, 20, 18], 'the same limits as on Android');
  const { tight: t, min, max } = limitsFor(1.2); let saved = 0;
  for (let chars = 20; chars <= 900; chars += 10) {
    const f = fits(chars, 340, 260), s = largestFit(min, max, f, t);
    if (f(min)) assert.ok(s >= min, `${chars} characters fit at ${min}, so nothing shrinks further`);
    else if (f(t)) { assert.ok(f(s) && s >= t && s < min, `${chars} characters: ${s}`); saved++; } else assert.equal(s, min, `${chars} characters do not fit at all`);
  }
  assert.ok(saved >= 3, `${saved} lengths no longer scroll`);
  for (const scale of [1, 1.05, 1.1, 1.2, 1.3, 1.4, 1.5]) assert.ok(tight(scale) * scale >= MIN_PX - 0.3, `at ${scale} it is still ${tight(scale) * scale} px`);
});
