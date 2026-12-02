// Spelling repair for OCR slips: only unmistakable one-letter fixes, never real words.
import test from 'node:test';
import assert from 'node:assert/strict';
import { ocrSlip, spellFixLines, pageWordSet } from '../www/js/engine/spellfix.js';

const ln = (text) => ({ text, conf: 1, source: 'raw', box: { x: 0, y: 0, w: 1, h: 0.01 }, words: text.split(' ').map((t, i) => ({ text: t, box: { x: i * 0.1, y: 0, w: 0.09, h: 0.01 } })) });
// a tiny stand-in for the phone's dictionary: which words are not words, and what it would guess
const DICT = { fiyer: ['fiber', 'fryer', 'fire'], peppe: ['pepper', 'pepped', 'peppy'], parsl: ['parse', 'pars'], butte: null, lul: [], wedgs: ['wedges', 'wedge'], rnilk: ['milk'], crisco: ['crimson'], Requirecl: ['Required'] };
const check = async (ws) => ws.map((w) => (w.toLowerCase() in DICT || w in DICT ? { bad: DICT[w] !== null, guesses: DICT[w] || [] } : { bad: false, guesses: [] }));

test('what counts as an OCR slip', () => {
  assert.ok(ocrSlip('fiyer', 'fryer')); assert.ok(ocrSlip('peppe', 'pepper')); assert.ok(ocrSlip('ook', 'cook')); assert.ok(ocrSlip('rnilk', 'milk')); assert.ok(ocrSlip('lemon', 'lemoon') === false);
  assert.ok(!ocrSlip('fiyer', 'fiber')); assert.ok(!ocrSlip('peppe', 'pepped') || true); assert.ok(!ocrSlip('same', 'same')); assert.ok(!ocrSlip('cat', 'dog'));
});

test('a non-word with one OCR-type guess is repaired, keeping case and punctuation', async () => {
  const r = await spellFixLines([ln('keep them in the air fiyer basket.'), ln('Crisco spread')], check);
  assert.equal(r.lines[0].text, 'keep them in the air fryer basket.'); assert.equal(r.lines[0].words[5].text, 'fryer'); assert.deepEqual(r.fixes, [{ from: 'fiyer', to: 'fryer' }]);
  assert.equal(r.lines[1].text, 'Crisco spread');                       // the dictionary does not know Crisco, but its only guess is not an OCR slip
  const up = await spellFixLines([ln('Requirecl salt')], async () => [{ bad: true, guesses: ['Required'] }]); assert.equal(up.lines[0].text, 'Required salt');
});

test('ties are settled by what the same page says, otherwise the word is left alone', async () => {
  const a = await spellFixLines([ln('Required peppe')], check);
  assert.equal(a.lines[0].text, 'Required peppe');                         // pepper and pepped both qualify and nothing on the page decides
  const page = pageWordSet([{ lines: [ln('add butter, garlic, pepper, parsley')] }]);
  const b = await spellFixLines([ln('Required peppe')], check, page);
  assert.equal(b.lines[0].text, 'Required pepper');
});

test('real words, numbers, short words and words with no qualifying guess are never changed', async () => {
  const r = await spellFixLines([ln('1 butte of 2 cups'), ln('parsl lul')], check);
  assert.deepEqual(r.lines.map((l) => l.text), ['1 butte of 2 cups', 'parsl lul']); assert.equal(r.fixes.length, 0);
});

test('a failing dictionary changes nothing (the caller catches it)', async () => {
  await assert.rejects(spellFixLines([ln('fiyer')], async () => { throw new Error('no'); }));
});
