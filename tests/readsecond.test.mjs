import test from 'node:test';
import assert from 'node:assert/strict';
import { readSecond, readScore } from '../www/js/data/recording.js';

const read = (text, conf) => ({ width: 100, height: 100, lines: [{ text, conf, x: 0, y: 0, w: 1, h: 0.1, words: [] }] });
const native = (clahe, flat) => ({ recognize: async (p, v) => { if (v === 'flat') { if (flat instanceof Error) throw flat; return flat; } return clahe; } });

test('the evened-out read wins only when it finds clearly more trustworthy text', async () => {
  const clahe = read('1 cup flour', 0.5), flat = read('1 cup flour and 2 eggs', 0.8);
  assert.equal(await readSecond(native(clahe, flat), 'p'), flat);
  assert.equal(await readSecond(native(flat, clahe), 'p'), flat);   // CLAHE kept when it is better
});
test('a failed evened-out read is ignored', async () => {
  const clahe = read('1 cup flour', 0.5);
  assert.equal(await readSecond(native(clahe, new Error('nope')), 'p'), clahe);
});
test('readScore counts length times confidence', () => { assert.equal(readScore(read('ab cd', 0.5)), 2); });
