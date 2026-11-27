// Screen-recording import: the whole app-side flow with a pretend native bridge (no video, no Vision): frames are chosen, every chosen
// frame is read twice, the reads are merged, the frames are joined and the review model produces the kept text.
import test from 'node:test';
import assert from 'node:assert/strict';
import { processRecording, RecordingNative, RecordingCancelled, evaluationBundle } from '../www/js/data/recording.js';
import { resolve, assemble } from '../www/js/engine/recstate.js';
import { FP_COLS, FP_ROWS } from '../www/js/engine/frameselect.js';

const ROWS_PER_LINE = 8;
const PAGE = ['Creamy Garlic Pasta', 'Ingredients', '2 cups pasta', '1 1/2 cups water', '1 tbsp olive oil', '3 cloves garlic', '1/2 tsp salt', '2 tbsp grated cheese', '1 cup chopped parsley', 'Directions',
  '1. Boil the pasta in salted water until tender.', '2. Drain well and set the pasta aside for later.', '3. Heat the olive oil in a large pan over medium heat.', '4. Stir in the garlic and cook for one minute.',
  '5. Add the pasta and toss to coat in the oil.', '6. Add a splash of the pasta water if it looks dry.', '7. Sprinkle with cheese and parsley.', '8. Serve warm with extra cheese on top.', '9. Store leftovers in the fridge for two days.', '10. Reheat gently before serving again.'];
const TOTAL_ROWS = PAGE.length * ROWS_PER_LINE + 40;

let seed = 11; const rnd = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff;
const texture = Array.from({ length: TOTAL_ROWS }, () => Array.from({ length: FP_COLS }, () => Math.floor(rnd() * 256)));
const fpAt = (pos) => { const b = Buffer.alloc(FP_COLS * FP_ROWS); for (let r = 0; r < FP_ROWS; r++) Buffer.from(texture[pos + r]).copy(b, r * FP_COLS); return b.toString('base64'); };

function fakeNative(log) {
  return new RecordingNative({
    async extractCandidates({ path }) {
      log.extract = path; const frames = []; let i = 0;
      for (let pos = 0; pos + FP_ROWS <= TOTAL_ROWS; pos += 4, i++) frames.push({ id: `c${i}`, t: i * 0.25, file: `/tmp/w/f${pos}.jpg`, sharp: 90, fp: fpAt(pos), w: 1000, h: 2000 });
      return { frames, dir: '/tmp/w', duration: i * 0.25 };
    },
    async recognizeFile({ path, variant }) {
      (log.reads ||= []).push(`${path}:${variant}`);
      const pos = +/f(\d+)\.jpg/.exec(path)[1]; const lines = [];
      PAGE.forEach((text, k) => {
        const row = k * ROWS_PER_LINE; if (row < pos + 3 || row + ROWS_PER_LINE > pos + FP_ROWS - 3) return;
        const y = ((row - pos) / FP_ROWS) * 0.94 + 0.03; const toks = text.split(' '); const per = 0.9 / toks.length;
        let shown = text, conf = variant === 'raw' ? 0.9 : 0.8;
        if (variant === 'raw' && text === '1 1/2 cups water') shown = '11/2 cups water';                              // slips on a line only one frame shows
        if (variant === 'raw' && text === '1 cup chopped parsley' && pos < 20) shown = 'l cup chopped parsley'; // slips on a line two frames show, in the first of them
        lines.push({ text: shown, conf, x: 0.05, y, w: 0.9, h: 0.02, words: shown.split(' ').map((t, i) => ({ text: t, x: 0.05 + i * per, y, w: per * 0.9, h: 0.02 })) });
      });
      return { lines, width: 1000, height: 2000, variant };
    },
    async deleteFiles({ paths }) { (log.deleted ||= []).push(...paths); return { deleted: paths.length }; },
  });
}

test('every chosen frame is read twice, frames are joined, and a wrong amount is settled by the neighbouring frame or circled', async () => {
  const log = {}; const native = fakeNative(log); const statuses = [];
  const out = await processRecording(native, '/tmp/w/recording.mov', { onStatus: (m) => statuses.push(m) });
  assert.ok(out.stats.chosen >= 3, `chose ${out.stats.chosen} frames`);
  assert.equal(out.stats.bothReadsEveryFrame, true);
  assert.equal(log.reads.length, out.stats.chosen * 2); assert.equal(log.reads.filter((r) => r.endsWith(':raw')).length, out.stats.chosen);
  assert.ok(out.stats.seams.every((m) => m === 'auto'), `seams ${out.stats.seams}`);
  assert.equal(log.deleted.length, out.stats.candidates - out.stats.chosen, 'unchosen stills are deleted straight away');
  assert.ok(statuses.some((s) => /Reading page 1 of/.test(s)));
  const res = resolve(out.doc, [{ type: 'acceptAll' }], 1000);
  const txt = assemble(res);
  assert.ok(txt.includes('1 cup chopped parsley') && !txt.includes('l cup'), 'a line two frames show: the neighbouring frame settled it');
  for (const line of PAGE.slice(1)) assert.equal(txt.split('\n').filter((l) => l === line || (line === '1 1/2 cups water' && l === '11/2 cups water')).length, 1, `"${line}" appears exactly once`);
  assert.equal(res.blocking.length, 1, 'the line only one frame shows is circled until the person answers');
  assert.equal(res.blocking[0].line.text, '11/2 cups water');
  const fixed = resolve(out.doc, [{ type: 'acceptAll' }, { type: 'flag', lineId: res.blocking[0].lineId, choice: 'alt' }], 1000);
  assert.ok(assemble(fixed).includes('1 1/2 cups water')); assert.equal(fixed.blocking.length, 0);
  const bundle = evaluationBundle(out.frames, PAGE.join('\n')); assert.equal(bundle.frames.length, out.stats.chosen); assert.ok(bundle.frames[0].raw.lines.length > 3);
});
test('a cancelled import stops quietly', async () => {
  const native = fakeNative({}); let n = 0;
  await assert.rejects(processRecording(native, '/x.mov', { isCancelled: () => ++n > 3 }), RecordingCancelled);
});
test('a recording the bridge cannot open fails with a message the person can act on', async () => {
  const native = new RecordingNative({ async extractCandidates() { throw new Error('boom'); } });
  await assert.rejects(processRecording(native, '/x.mov'), (e) => e.name === 'RecordingFailure' && /recording/.test(e.userMessage));
});
