// Reading a picture several ways and taking the per-line majority (Apple's reader loses letters and leading quantities on some views of a picture).
import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeRead } from '../www/js/data/recording.js';
import { mergeReads, voteLines } from '../www/js/engine/readmerge.js';
import { buildPhotoDoc } from '../www/js/data/pages.js';

const mk = (texts, y0 = 0.30, slots = null) => ({ width: 1000, height: 2000, lines: texts.map((t, i) => { const y = y0 + (slots ? slots[i] : i) * 0.016; const toks = t.split(' '); return { text: t, conf: 1, x: 0.1, y, w: 0.6, h: 0.012, words: toks.map((w, k) => ({ text: w, x: 0.1 + k * 0.05, y, w: 0.04, h: 0.012 })) }; }) });
const rd = (texts, slots = null) => normalizeRead(mk(texts, 0.30, slots));
const GOOD = ['4 lobster tails', '4 tablespoons melted unsalted butter', '2 tablespoons chopped garlic', 'Required pepper'];

test('a last letter lost by two reads is restored by the other two (a tie goes to the longer text)', () => {
  const clipped = ['4 lobster tails', '4 tablespoons melted unsalted butter', '2 tablespoons chopped garlic', 'Required peppe'];
  const raw = rd(clipped), clahe = rd(clipped), pad = rd(GOOD), up = rd(GOOD);
  const m = mergeReads(raw, clahe), v = voteLines(m.lines, [raw, clahe, pad, up]);
  assert.deepEqual(v.lines.map((l) => l.text), GOOD); assert.equal(v.stats.replaced, 1);
  assert.equal(v.lines[3].source, 'vote'); assert.equal(v.lines[3].alt.text, 'Required peppe');
});

test('a lost leading quantity is restored when most reads kept it', () => {
  const lost = ['4 lobster tails', 'tablespoons melted unsalted butte', '2 tablespoons chopped garlic', 'Required pepper'];
  const raw = rd(lost), clahe = rd(GOOD), pad = rd(GOOD), up = rd(GOOD);
  const v = voteLines(mergeReads(raw, clahe).lines, [raw, clahe, pad, up]);
  assert.equal(v.lines[1].text, '4 tablespoons melted unsalted butter'); assert.deepEqual(v.lines[1].words.map((w) => w.text).slice(0, 2), ['4', 'tablespoons']);
});

test('the majority wins even against the first two reads, but never with fewer than three reads', () => {
  const wrong = ['1 lobster tails', GOOD[1], GOOD[2], GOOD[3]];
  const raw = rd(wrong), clahe = rd(wrong), pad = rd(GOOD), up = rd(GOOD), up2 = rd(GOOD);
  assert.equal(voteLines(mergeReads(raw, clahe).lines, [raw, clahe, pad, up, up2]).lines[0].text, '4 lobster tails');
  const two = voteLines(mergeReads(raw, clahe).lines, [raw, clahe]); assert.equal(two.lines[0].text, '1 lobster tails'); assert.equal(two.stats.replaced, 0);
});

test('a line the first two reads missed is added when two other reads found it, and not when only one did', () => {
  const miss = ['4 lobster tails', '4 tablespoons melted unsalted butter', 'Required pepper'];
  const raw = rd(miss, [0, 1, 3]), clahe = rd(miss, [0, 1, 3]), pad = rd(GOOD), up = rd(GOOD);   // the missing line leaves a gap, as on a real page
  const v = voteLines(mergeReads(raw, clahe).lines, [raw, clahe, pad, up]);
  assert.ok(v.lines.some((l) => l.text === '2 tablespoons chopped garlic')); assert.equal(v.stats.added, 1);
  const only = voteLines(mergeReads(raw, clahe).lines, [raw, clahe, pad, rd(miss, [0, 1, 3])]);
  assert.ok(!only.lines.some((l) => l.text === '2 tablespoons chopped garlic'));
});

test('reads that agree change nothing', () => {
  const a = rd(GOOD), b = rd(GOOD), c = rd(GOOD), d = rd(GOOD);
  const m = mergeReads(a, b), v = voteLines(m.lines, [a, b, c, d]);
  assert.deepEqual(v.lines.map((l) => l.text), GOOD); assert.equal(v.stats.replaced, 0); assert.equal(v.stats.added, 0);
});

class Native {
  constructor(byVariant) { this.by = byVariant; this.saved = []; }
  async saveImage() { const p = `/tmp/p${this.saved.length}.jpg`; this.saved.push(p); return p; }
  async recognize(path, variant) { const r = this.by[variant]; if (r instanceof Error) throw r; return r; }
  fileUrl(p) { return 'file://' + p; }
  async cleanup() { return 0; }
}
const deps = { prepare: async (b) => b, toB64: async () => 'AAAA', renderPdfPage: null };

test('importing a picture reads it four ways and the page lines are the voted lines', async () => {
  const bad = mk(['4 lobster tails', 'tablespoons melted unsalted butte', '2 tablespoons chopped garlic', 'Required pepper']);
  const n = new Native({ raw: bad, clahe: bad, pad: mk(GOOD), up2pad: mk(GOOD) });
  const out = await buildPhotoDoc(n, [new Blob(['a'])], { deps });
  assert.deepEqual(out.frames[0].lines.map((l) => l.text), GOOD); assert.ok(out.frames[0].reads.pad && out.frames[0].reads.up2pad); assert.equal(out.frames[0].mergeStats.voteReplaced, 1);
});

test('if the extra views fail the picture is still read from the first two', async () => {
  const good = mk(GOOD);
  const n = new Native({ raw: good, clahe: good, pad: new Error('no memory'), up2pad: new Error('no memory') });
  const out = await buildPhotoDoc(n, [new Blob(['a'])], { deps });
  assert.deepEqual(out.frames[0].lines.map((l) => l.text), GOOD); assert.ok(!out.frames[0].reads.pad);
});

// ---- the whole picture path: vote, spelling repair and column order together ----
const raw2 = (rows) => ({ width: 1000, height: 2000, lines: rows.map(([t, x, y, w]) => ({ text: t, conf: 1, x, y, w, h: 0.009, words: t.split(' ').map((k, i) => ({ text: k, x: x + i * 0.02, y, w: 0.018, h: 0.009 })) })) });
test('a picture with two ingredient columns and a mis-read word comes out in column order with the word repaired', async () => {
  const cols = [['1/2 cup shortening', 0.163, 0.236, 0.115], ['1/2 teaspoon soda', 0.528, 0.236, 0.126], ['2 beaten eggs', 0.163, 0.2465, 0.09], ['1 teaspoon cinnamon', 0.528, 0.2465, 0.14],
    ['1 cup thick applesauce', 0.163, 0.257, 0.15], ['1/4 teaspoon salt', 0.528, 0.257, 0.09], ['2 cups flour', 0.163, 0.2675, 0.08], ['1/2 cup chopped fiyer', 0.528, 0.2675, 0.14]];
  const r = raw2(cols);
  const n = new Native({ raw: r, clahe: r, pad: r, up2pad: r });
  n.spell = async (ws) => ws.map((w) => (w === 'fiyer' ? { bad: true, guesses: ['fiber', 'fryer'] } : { bad: false, guesses: [] }));
  const out = await buildPhotoDoc(n, [new Blob(['a'])], { deps });
  assert.deepEqual(out.frames[0].lines.map((l) => l.text), ['1/2 cup shortening', '2 beaten eggs', '1 cup thick applesauce', '2 cups flour', '1/2 teaspoon soda', '1 teaspoon cinnamon', '1/4 teaspoon salt', '1/2 cup chopped fryer']);
  assert.equal(out.frames[0].mergeStats.columns, true); assert.deepEqual(out.frames[0].mergeStats.spelled, [{ from: 'fiyer', to: 'fryer' }]);
});

test('if the dictionary fails the picture is still read and ordered', async () => {
  const r = raw2([['2 cups flour', 0.1, 0.2, 0.2]]);
  const n = new Native({ raw: r, clahe: r }); n.spell = async () => { throw new Error('no dictionary'); };
  const out = await buildPhotoDoc(n, [new Blob(['a'])], { deps });
  assert.deepEqual(out.frames[0].lines.map((l) => l.text), ['2 cups flour']);
});
