// Screen-recording import: the pure logic (read merge, frame choice, frame join, recipe guess, review model).
// Synthetic pages only: no photos, no native calls, no network.
import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeReads, quantitySignature, normalizeText } from '../www/js/engine/readmerge.js';
import { selectFrames, estimateShift, movedFraction, FP_COLS, FP_ROWS } from '../www/js/engine/frameselect.js';
import { findOverlap, buildDocument, voteOnLine, similarity } from '../www/js/engine/framejoin.js';
import { guessRecipe, lineKind } from '../www/js/engine/recipeguess.js';
import { resolve, hitWords, assemble, wordLook, strokeJson, signals } from '../www/js/engine/recstate.js';

// ---- helpers -----------------------------------------------------------------------------------------------------------------
const H = 0.02;
function mkLine(text, y, conf = 0.9, h = H) {
  const toks = text.split(/\s+/).filter(Boolean); const total = toks.reduce((n, t) => n + t.length, 0) + toks.length - 1;
  let x = 0.05; const words = toks.map((t) => { const w = 0.9 * (t.length / total); const box = { x, y, w, h }; x += 0.9 * ((t.length + 1) / total); return { text: t, box }; });
  return { text, conf, box: { x: 0.05, y, w: 0.9, h }, words };
}
const read = (...lines) => ({ lines });
const page = (texts, y0 = 0.05, step = 0.04, conf = 0.9) => texts.map((t, i) => mkLine(t, y0 + i * step, conf));
function frame(id, texts, o = {}) {
  const m = mergeReads(read(...page(texts)), read(...page(texts)));
  return { id, t: o.t ?? 0, width: 1000, height: 2000, lines: m.lines, gapBefore: !!o.gapBefore };
}
const W = 1000;
const lineId = (doc, fi, li) => doc.frames[fi].lines[li].id;
/** a finger path along one line from word i to word j (centre to centre) */
function along(res, id, i, j) {
  const ws = res.view.lines.get(id).words; const a = res.layout.wordPx.get(ws[i].id), b = res.layout.wordPx.get(ws[j].id);
  const y = a.y + a.h / 2; return [{ x: a.x + a.w / 2, y, t: 0 }, { x: b.x + b.w / 2, y, t: 100 }];
}

// ---- read merge --------------------------------------------------------------------------------------------------------------
test('quantity signatures compare amounts, not spelling', () => {
  assert.equal(quantitySignature('1½ cups flour'), quantitySignature('1 1/2 cups flour'));
  assert.notEqual(quantitySignature('11/2 cups flour'), quantitySignature('1 1/2 cups flour'));
  assert.notEqual(quantitySignature('1 and 5 cups'), quantitySignature('1 and ½ cups'));
  assert.equal(quantitySignature('2 tablespoons sugar'), quantitySignature('2 tbsp sugar'));
  assert.equal(normalizeText('Flour,  ½ CUP!'), normalizeText('flour 1/2 cup'));
});
test('two reads that agree are accepted without a circle', () => {
  const l = mkLine('2 cups flour', 0.1);
  const m = mergeReads(read(l), read({ ...l, conf: 0.8 }));
  assert.equal(m.lines.length, 1); assert.equal(m.lines[0].source, 'both'); assert.equal(m.lines[0].flag, null); assert.equal(m.stats.agreed, 1);
});
test('higher confidence wins a wording difference without a circle', () => {
  const m = mergeReads(read(mkLine('2 cups fiour', 0.1, 0.55)), read(mkLine('2 cups flour', 0.1, 0.93)));
  assert.equal(m.lines[0].text, '2 cups flour'); assert.equal(m.lines[0].source, 'clahe'); assert.equal(m.lines[0].flag, null);
  assert.equal(m.lines[0].alt.text, '2 cups fiour');
});
test('a disagreement about an amount is circled whichever read scores higher', () => {
  const m = mergeReads(read(mkLine('1 and 5 cups flour', 0.1, 0.9)), read(mkLine('1 and ½ cups flour', 0.1, 0.6)));
  const l = m.lines[0];
  assert.equal(l.text, '1 and 5 cups flour'); assert.equal(l.flag.type, 'number'); assert.equal(l.flag.claheText, '1 and ½ cups flour');
  assert.ok(l.flag.wordIdx.includes(2)); assert.equal(m.stats.numberFlags, 1);
});
test('a line only one read saw is kept; a shaky amount in it is circled', () => {
  const m = mergeReads(read(mkLine('Stir well', 0.1)), read(mkLine('Stir well', 0.1), mkLine('3 tbsp butter', 0.2, 0.3)));
  assert.equal(m.lines.length, 2); const q = m.lines.find((l) => l.text.includes('butter'));
  assert.equal(q.source, 'clahe'); assert.equal(q.flag.type, 'lowconf'); assert.equal(m.stats.onlyClahe, 1);
});
test('different line splitting does not duplicate lines', () => {
  const joined = mkLine('Whisk the eggs and sugar together', 0.1, 0.8, 0.02);
  const a = { ...mkLine('Whisk the eggs', 0.1, 0.9, 0.02), box: { x: 0.05, y: 0.1, w: 0.45, h: 0.02 } };
  const b = { ...mkLine('and sugar together', 0.1, 0.9, 0.02), box: { x: 0.5, y: 0.1, w: 0.45, h: 0.02 } };
  const m = mergeReads(read(a, b), read(joined));
  assert.equal(m.lines.length, 2); assert.ok(m.lines.every((l) => l.source === 'both' || l.source === 'raw'));
});

// ---- frame choice ------------------------------------------------------------------------------------------------------------
function pageRows(n, seed = 7) { let s = seed; const rnd = () => (s = (s * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff; return Array.from({ length: n }, () => Array.from({ length: FP_COLS }, () => Math.floor(rnd() * 256))); }
const fpAt = (rows, pos) => { const out = new Uint8Array(FP_COLS * FP_ROWS); for (let r = 0; r < FP_ROWS; r++) out.set(rows[pos + r], r * FP_COLS); return out; };
test('shift between two screens is found', () => {
  const rows = pageRows(400); const e = estimateShift(fpAt(rows, 40), fpAt(rows, 70));
  assert.equal(e.shift, 30); assert.ok(e.err < 0.01);
  assert.equal(movedFraction(fpAt(rows, 0), fpAt(rows, 200)), 1);
});
test('frames are chosen so each shares lines with the last, the sharpest still wins, and the end is covered', () => {
  const rows = pageRows(420); const cands = []; let pos = 0, t = 0;
  const push = (sharp) => cands.push({ id: `c${cands.length}`, t: (t += 0.25), sharp, fp: fpAt(rows, pos) });
  for (let i = 0; i < 6; i++) push(80);                       // opening, still
  for (; pos < 320; pos += 3) push(70 + (pos % 9) * 4);       // slow scroll
  for (let i = 0; i < 5; i++) push(90);                       // pause at the end
  const sel = selectFrames(cands);
  assert.ok(sel.length >= 5 && sel.length <= 14, `chose ${sel.length}`);
  const posOf = (c) => { const k = cands.indexOf(c); return k; };
  for (let i = 1; i < sel.length; i++) { assert.ok(sel[i].moved >= 0.12 && sel[i].moved <= 0.61, `moved ${sel[i].moved}`); assert.equal(sel[i].gapBefore, false); }
  const last = sel[sel.length - 1]; const lastFp = last.fp; assert.ok(estimateShift(fpAt(rows, 320), lastFp).err < 0.02, 'the last frame shows the end of the page');
  assert.ok(posOf(sel[0]) < 6);
});
test('blurred stills are passed over', () => {
  const rows = pageRows(300); const cands = []; let t = 0;
  for (let pos = 0; pos <= 120; pos += 4) cands.push({ id: `c${pos}`, t: (t += 0.25), sharp: pos % 8 === 0 ? 5 : 100, fp: fpAt(rows, pos) });
  const sel = selectFrames(cands); assert.ok(sel.every((c) => c.sharp >= 50));
});
test('a jump of more than a screen is reported as a gap', () => {
  const rows = pageRows(500); const mk = (pos, i) => ({ id: `c${i}`, t: i * 0.25, sharp: 80, fp: fpAt(rows, pos) });
  const sel = selectFrames([mk(0, 0), mk(0, 1), mk(0, 2), mk(250, 3), mk(254, 4)]);
  assert.ok(sel.some((c) => c.gapBefore), 'the jump is flagged');
});

// ---- frame join --------------------------------------------------------------------------------------------------------------
const L = (n) => Array.from({ length: n }, (_, i) => `line number ${i} of the recipe text`);
test('overlap is found even with a header that stays put and a misread character', () => {
  const a = page(L(10)), b = [mkLine('Sticky Header Bar', 0.01), ...page(['line number 7 of the rec1pe text', ...L(14).slice(8)], 0.05)];
  const ov = findOverlap(a, b); assert.deepEqual([ov.m, ov.s], [3, 1]);
});
test('a lone repeated line is not trusted as a join', () => {
  const a = page(['2 cups flour and a pinch of salt', 'Mix well', '2 cups flour and a pinch of salt']);
  const b = page(['2 cups flour and a pinch of salt', 'Stir in the milk slowly until smooth']);
  assert.equal(findOverlap(a, b), null);
});
test('frames with nothing in common leave a gap seam', () => {
  const doc = buildDocument([frame('f0', ['alpha beta gamma delta epsilon', 'one two three four five six']), frame('f1', ['completely different text here', 'nothing shared at all in this one'])]);
  assert.equal(doc.seams[0].method, 'none'); assert.equal(doc.seams[0].gap, true);
});
test('a line seen in two frames: the answer most readings agree on wins and the circle goes', () => {
  const a = mergeReads(read(mkLine('11/2 cups flour', 0.1, 0.9)), read(mkLine('1 1/2 cups flour', 0.1, 0.7))).lines[0];
  const b = mergeReads(read(mkLine('1 1/2 cups flour', 0.1, 0.9)), read(mkLine('1 1/2 cups flour', 0.1, 0.9))).lines[0];
  assert.equal(a.flag.type, 'number');
  assert.equal(voteOnLine(a, b), true);
  assert.equal(a.text, '1 1/2 cups flour'); assert.equal(a.flag, null); assert.equal(a.resolvedBy, 'neighbors');
});
test('a two-way tie keeps the circle', () => {
  const a = mergeReads(read(mkLine('2 cups flour', 0.1, 0.9)), read(mkLine('3 cups flour', 0.1, 0.7))).lines[0];
  const b = mergeReads(read(mkLine('2 cups flour', 0.1, 0.9)), read(mkLine('3 cups flour', 0.1, 0.7))).lines[0];
  voteOnLine(a, b); assert.equal(a.flag.type, 'number');
});
test('similarity ignores case and punctuation', () => assert.ok(similarity('Add the Eggs!', 'add the eggs') > 0.99));

// ---- the guess ---------------------------------------------------------------------------------------------------------------
test('the recipe is found inside a social post and the junk around it is not bubbled', () => {
  const texts = ['@chefmia 2h ago #pasta', 'Creamy Garlic Pasta', 'Ingredients', '2 cups pasta', '1 tbsp olive oil', '3 cloves garlic', 'Directions', '1. Boil the pasta in salted water until tender.', 'Stir in the garlic and serve warm.', 'Follow for more! #foodie', '1.2K likes'];
  const doc = buildDocument([frame('f0', texts)]);
  const g = guessRecipe(doc); const b = doc.frames[0].lines.map((l) => l.bubbled);
  assert.deepEqual(b, [false, true, true, true, true, true, true, true, true, false, false]); assert.equal(g.count, 8);
  assert.equal(lineKind('Preheat the oven to 350'), 'step'); assert.equal(lineKind('www.example.com'), 'junk');
});

// ---- the review model --------------------------------------------------------------------------------------------------------
function twoFrameDoc() {
  const A = ['Creamy Garlic Pasta', 'Ingredients', '2 cups pasta', '1 tbsp olive oil', 'Directions', '1. Boil the pasta in salted water until tender.'];
  const B = ['1. Boil the pasta in salted water until tender.', '2. Stir in the garlic and olive oil gently.', 'Serve warm with cheese on top.', 'Thanks for watching, see you next time'];
  const doc = buildDocument([frame('f0', A), frame('f1', B)]); guessRecipe(doc); return doc;
}
test('the seam is found, its join word is green on both sides, and the shared line is written once', () => {
  const doc = twoFrameDoc(); assert.equal(doc.seams[0].method, 'auto');
  const res = resolve(doc, [], W);
  const sa = res.view.seams[0]; assert.ok(sa.anchorA && sa.anchorB); assert.equal(sa.anchorA.text, 'tender.'); assert.equal(sa.anchorA.link, sa.anchorB.id);
  assert.equal(wordLook(res, sa.anchorA, res.view.lines.get(sa.anchorA.lineId)).color, 'green');
  const all = resolve(doc, [{ type: 'acceptAll' }], W); const txt = assemble(all);
  assert.equal(txt.split('\n').filter((l) => l.includes('Boil the pasta')).length, 1);
  assert.ok(!txt.includes('Thanks'), 'the sign-off was not part of the guess');
});
test('a swipe turns the words it crosses blue and the rest of the guess is cut', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const id = lineId(doc, 0, 2);
  const res = resolve(doc, [{ type: 'stroke', path: along(base, id, 0, 2), held: false }], W);
  const look = (i) => wordLook(res, res.view.lines.get(id).words[i], res.view.lines.get(id));
  assert.equal(look(0).kind, 'agreed'); assert.equal(look(0).color, 'blue'); assert.equal(res.reviewing, true);
  assert.equal(wordLook(res, res.view.lines.get(lineId(doc, 0, 3)).words[0], res.view.lines.get(lineId(doc, 0, 3))).kind, 'cut');
  assert.equal(assemble(res), '2 cups pasta');
});
test('swiping past the guess adds the words in a blue bubble of their own', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 1, 3); // the sign-off is outside the guess
  assert.equal(doc.frames[1].lines[3].bubbled, false);
  const res = resolve(doc, [{ type: 'stroke', path: along(base, id, 0, 3), held: false }], W);
  assert.equal(wordLook(res, res.view.lines.get(id).words[1], res.view.lines.get(id)).kind, 'added');
  assert.equal(signals(res).added, 1);
});
test('lifting and starting again on the last word makes it green and the rest yellow', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 0, 5);
  const n = doc.frames[0].lines[5].words.length;
  const first = { type: 'stroke', path: along(base, id, 0, 3), held: false };
  const second = { type: 'stroke', path: along(base, id, 3, n - 2), held: false };
  const res = resolve(doc, [first, second], W); const ws = res.view.lines.get(id).words;
  const c = (i) => wordLook(res, ws[i], res.view.lines.get(id)).color;
  assert.deepEqual([c(0), c(2), c(3), c(4), c(n - 2)], ['blue', 'blue', 'green', 'yellow', 'yellow']);
  assert.equal(res.strokes[1].restart, true);
  assert.equal(assemble(res).split('\n')[0].split(' ').length, n - 1);
});
test('a stroke that starts elsewhere is a new blue run, not a restart', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const res = resolve(doc, [{ type: 'stroke', path: along(base, lineId(doc, 0, 2), 0, 2) }, { type: 'stroke', path: along(base, lineId(doc, 0, 3), 0, 3) }], W);
  assert.equal(res.strokes[1].restart, false);
});
test('a swipe down a column keeps whole lines', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const a = base.layout.wordPx.get(base.view.lines.get(lineId(doc, 0, 2)).words[0].id), b = base.layout.wordPx.get(base.view.lines.get(lineId(doc, 0, 3)).words[0].id);
  const path = [{ x: a.x + 4, y: a.y + a.h / 2 }, { x: a.x + 6, y: b.y + b.h / 2 }];
  assert.equal(assemble(resolve(doc, [{ type: 'stroke', path }], W)), '2 cups pasta\n1 tbsp olive oil');
});
test('holding before the swipe widens the band to the full text height', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 0, 2);
  const w0 = base.layout.wordPx.get(base.view.lines.get(id).words[0].id); const off = w0.h * 0.5;
  const path = [{ x: w0.x + 3, y: w0.y + w0.h / 2 + off }, { x: w0.x + 8, y: w0.y + w0.h / 2 + off }];
  assert.equal(hitWords(path, base.view, base.layout, { held: false }).length, 0); assert.ok(hitWords(path, base.view, base.layout, { held: true }).length >= 1);
});
test('accept-all keeps every bubbled word; undo is a shorter list', () => {
  const doc = twoFrameDoc(); const all = resolve(doc, [{ type: 'acceptAll' }], W);
  assert.ok(all.keptWords > 20); assert.equal(signals(all).cut, 0);
  assert.equal(resolve(doc, [], W).keptWords, 0);
});
test('tapping a line keeps it, and cutting takes it back out', () => {
  const doc = twoFrameDoc(); const id = lineId(doc, 0, 2);
  assert.equal(assemble(resolve(doc, [{ type: 'keepLine', lineId: id }], W)), '2 cups pasta');
  assert.equal(assemble(resolve(doc, [{ type: 'keepLine', lineId: id }, { type: 'cutLine', lineId: id }], W)), '');
});
test('a circle stays until the person answers it, and only matters for kept lines', () => {
  const fl = mergeReads(read(mkLine('1 and 5 cups flour', 0.1, 0.9), mkLine('Mix well', 0.15)), read(mkLine('1 and ½ cups flour', 0.1, 0.8), mkLine('Mix well', 0.15)));
  const doc = buildDocument([{ id: 'f0', width: 1000, height: 2000, lines: fl.lines }]); guessRecipe(doc);
  const id = doc.frames[0].lines[0].id; const base = resolve(doc, [], W);
  const kept = resolve(doc, [{ type: 'keepLine', lineId: id }], W); assert.equal(kept.blocking.length, 1);
  assert.equal(resolve(doc, [{ type: 'keepLine', lineId: id }, { type: 'flag', lineId: id, choice: 'confirm' }], W).blocking.length, 0);
  const other = resolve(doc, [{ type: 'keepLine', lineId: doc.frames[0].lines[1].id }], W); assert.equal(other.blocking.length, 0);
  const alt = resolve(doc, [{ type: 'keepLine', lineId: id }, { type: 'flag', lineId: id, choice: 'alt' }], W);
  assert.equal(assemble(alt), '1 and ½ cups flour'); assert.equal(alt.blocking.length, 0);
  const typed = resolve(doc, [{ type: 'keepLine', lineId: id }, { type: 'flag', lineId: id, choice: { custom: '1 1/2 cups flour' } }], W);
  assert.equal(assemble(typed), '1 1/2 cups flour'); assert.ok(base.openFlags.length >= 1);
});
test('with no overlap the person can pick the join word by hand', () => {
  const doc = buildDocument([frame('f0', ['alpha beta gamma delta epsilon', 'one two three four five six']), frame('f1', ['junk before the join', 'six seven eight nine ten eleven', 'next line of the recipe goes here'])]);
  assert.equal(resolve(doc, [], W).gaps.length, 1);
  const res = resolve(doc, [{ type: 'anchor', seam: 0, lineIdx: 1, wordIdx: 0 }], W);
  assert.equal(res.gaps.length, 0); assert.equal(res.view.lines.get('f1.0').hidden, true); assert.equal(res.view.seams[0].anchorB.text, 'six');
  assert.equal(res.view.seams[0].anchorA.text, 'six');
});
test('stroke JSON carries path, bounding box and time', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const res = resolve(doc, [{ type: 'stroke', path: along(base, lineId(doc, 0, 2), 0, 2), t0: 5, t1: 905 }], W);
  const j = strokeJson(res)[0]; assert.ok(j.path.length === 2 && j.bbox.w > 0 && j.t1 === 905 && j.restart === false);
});
