// The reading report and the "no word may go missing" rule for reads from the phone.
import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeRead } from '../www/js/data/recording.js';
import { mergeReads } from '../www/js/engine/readmerge.js';
import { readingReport } from '../www/js/engine/readreport.js';

const line = (text, y, words, conf = 0.9, extra = {}) => ({ text, conf, x: 0.1, y, w: 0.8, h: 0.012, words, ...extra });
const wd = (t, x) => ({ text: t, x, y: 0, w: 0.05, h: 0.012 });

test('a read whose line has fewer words than its text gets them rebuilt, so a quantity cannot vanish', () => {
  const r = normalizeRead({ width: 1000, height: 2000, bytes: 123456, lines: [line('4 tablespoons melted unsalted butter', 0.3, [wd('tablespoons', 0.2), wd('melted', 0.4), wd('unsalted', 0.5), wd('butter', 0.7)])] });
  assert.deepEqual(r.lines[0].words.map((w) => w.text), ['4', 'tablespoons', 'melted', 'unsalted', 'butter']);
  assert.ok(r.lines[0].words.every((w) => w.est)); assert.ok(r.lines[0].rebuilt); assert.equal(r.bytes, 123456);
});

test('a complete read is left alone, and words the phone marked as estimated stay marked', () => {
  const ok = normalizeRead({ width: 1, height: 1, lines: [line('2 teaspoons lemon juice', 0.5, [wd('2', 0.1), wd('teaspoons', 0.15), { ...wd('lemon', 0.4), est: true }, wd('juice', 0.6)], 0.95, { alts: [{ t: '2 teaspoons lemon juice.', c: 0.5 }] })] });
  assert.ok(!ok.lines[0].rebuilt); assert.equal(ok.lines[0].words.length, 4); assert.ok(ok.lines[0].words[2].est); assert.equal(ok.lines[0].alts.length, 1);
});

test('the report names the picture size, the winner of each line, the other read and what Apple also considered', () => {
  const raw = normalizeRead({ width: 1179, height: 2556, bytes: 812345, lines: [line('4 lobster tails', 0.3, [wd('4', 0.1), wd('lobster', 0.2), wd('tails', 0.4)], 0.5, { alts: [{ t: '1 lobster tails', c: 0.4 }] }), line('Required salt', 0.33, [wd('Required', 0.1), wd('salt', 0.3)], 0.95)] });
  const enh = normalizeRead({ width: 1179, height: 2556, lines: [line('1 lobster tails', 0.3, [wd('1', 0.1), wd('lobster', 0.2), wd('tails', 0.4)], 0.8), line('Required salt', 0.33, [wd('Required', 0.1), wd('salt', 0.3)], 0.95)] });
  const m = mergeReads(raw, enh);
  const rep = readingReport([{ width: 1179, height: 2556, lines: m.lines, reads: { raw, clahe: enh }, mergeStats: m.stats }]);
  assert.match(rep, /1179 x 2556 px, file 793 KB/); assert.match(rep, /1 lobster tails/); assert.match(rep, /other read \(plain/); assert.match(rep, /also considered: "1 lobster tails"/);
  assert.match(rep, /Required salt/);
});

test('lines the phone cut out of a tall block keep that fact, and the report says so', () => {
  const tall = (text, y) => ({ text, conf: 1, x: 0.1, y, w: 0.4, h: 0.012, words: text.split(' ').map((t, i) => ({ text: t, x: 0.1 + i * 0.05, y, w: 0.04, h: 0.012 })), split: 2, tallText: '2 tablespons mope unsated butter' });
  const raw = normalizeRead({ width: 1015, height: 2200, bytes: 1, lines: [tall('4 tablespoons melted unsalted butter', 0.3), tall('2 tablespoons chopped garlic', 0.312), line('Required salt', 0.33, [wd('Required', 0.1), wd('salt', 0.3)])] });
  assert.equal(raw.lines[0].split, 2); assert.equal(raw.lines[0].tallText, '2 tablespons mope unsated butter'); assert.equal(raw.lines[2].split, undefined);
  const m = mergeReads(raw, raw);
  const rep = readingReport([{ width: 1015, height: 2200, lines: m.lines, reads: { raw, clahe: raw }, mergeStats: m.stats }]);
  assert.match(rep, /tall blocks cut back into lines and re-read: 4/); assert.match(rep, /apple returned 2 lines as one tall block "2 tablespons mope unsated butter"; re-read as "2 tablespoons chopped garlic"/);
});
