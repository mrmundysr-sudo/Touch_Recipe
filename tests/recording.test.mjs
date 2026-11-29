// Screen-recording import: the pure logic (read merge, frame choice, frame join, recipe guess, review model).
// Synthetic pages only: no photos, no native calls, no network.
import test from 'node:test';
import assert from 'node:assert/strict';
import { mergeReads, quantitySignature, normalizeText } from '../www/js/engine/readmerge.js';
import { selectFrames, estimateShift, movedFraction, FP_COLS, FP_ROWS } from '../www/js/engine/frameselect.js';
import { findOverlap, buildDocument, voteOnLine, similarity } from '../www/js/engine/framejoin.js';
import { guessRecipe, lineKind } from '../www/js/engine/recipeguess.js';
import { resolve, hitWords, boxWords, finalize, assemble, wordLook, strokeJson, signals, swipeMode } from '../www/js/engine/recstate.js';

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
const drag = (base, id, i, j) => along(base, id, i, j);              // left to right when i < j, right to left when i > j
const add = (path) => ({ type: 'mark', mode: swipeMode(path), path });
const wordsOf = (res, id) => res.view.lines.get(id).words;
const kind = (res, id, i) => wordLook(res, wordsOf(res, id)[i]).kind;

test('the seam is found, its join word is marked on both sides, and the shared line is written once', () => {
  const doc = twoFrameDoc(); assert.equal(doc.seams[0].method, 'auto');
  const res = resolve(doc, [], W);
  const sa = res.view.seams[0]; assert.ok(sa.anchorA && sa.anchorB); assert.equal(sa.anchorA.text, 'tender.'); assert.equal(sa.anchorA.link, sa.anchorB.id);
  assert.equal(wordLook(res, sa.anchorA).anchor, true); assert.equal(wordLook(res, sa.anchorA).kind, 'kept'); assert.equal(wordLook(res, sa.anchorB).kind, 'kept');
  const txt = assemble(res);
  assert.equal(txt.split('\n').filter((l) => l.includes('Boil the pasta')).length, 1);
  assert.ok(!txt.includes('Thanks'), 'the sign-off was not part of the guess');
});
test('the app\'s guess starts out blue: nothing has to be done to keep it', () => {
  const doc = twoFrameDoc(); const res = resolve(doc, [], W);
  assert.ok(res.keptWords > 20); assert.equal(signals(res).cut, 0); assert.equal(signals(res).added, 0);
  assert.equal(kind(res, lineId(doc, 0, 2), 0), 'kept'); assert.equal(kind(res, lineId(doc, 1, 3), 0), 'plain', 'the sign-off below the recipe is not part of the guess');
  assert.deepEqual(new Set(res.view.words.size ? [...res.view.words.values()].map((w) => wordLook(res, w).kind) : []), new Set(['kept', 'plain']), 'two looks only');
});
test('a drag to the right turns the words it touches blue, outside the guess too', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 1, 3); // the sign-off is outside the guess
  assert.equal(doc.frames[1].lines[3].bubbled, false);
  const res = resolve(doc, [add(drag(base, id, 0, 3))], W);
  assert.equal(kind(res, id, 0), 'kept'); assert.equal(kind(res, id, 3), 'kept'); assert.equal(kind(res, id, 4), 'plain');
  assert.equal(signals(res).added, 1); assert.ok(assemble(res).includes('Thanks for watching, see'));
});
test('a drag to the left takes the blue off, and nothing is struck through: only blue is the recipe', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 0, 2); // "2 cups pasta", part of the guess
  const res = resolve(doc, [add(drag(base, id, 2, 0))], W);
  assert.equal(res.marks[0].mode, 'remove');
  for (let i = 0; i < 3; i++) assert.equal(kind(res, id, i), 'plain');
  assert.ok(!assemble(res).includes('2 cups pasta')); assert.ok(assemble(res).includes('1 tbsp olive oil'));
  assert.equal(signals(res).cut, 1);
});
test('a drag to the left takes the blue off a word the person added themselves', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 1, 3);
  const res = resolve(doc, [add(drag(base, id, 0, 3)), add(drag(base, id, 3, 1))], W);
  assert.deepEqual([0, 1, 2, 3].map((i) => kind(res, id, i)), ['kept', 'plain', 'plain', 'plain']);
});
test('a quick drag does not skip the words between its ends', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const id = lineId(doc, 0, 5); const n = wordsOf(base, id).length;
  const res = resolve(doc, [add(drag(base, id, 7, 2))], W);
  assert.deepEqual(wordsOf(res, id).map((_, i) => kind(res, id, i)), wordsOf(res, id).map((_, i) => (i >= 2 && i <= 7 ? 'plain' : 'kept')));
  assert.ok(n > 8);
});
test('a drag only touches the line it started on, however far the finger drifts', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const a = base.layout.wordPx.get(wordsOf(base, lineId(doc, 0, 2))[2].id), b = base.layout.wordPx.get(wordsOf(base, lineId(doc, 0, 3))[0].id);
  const path = [{ x: a.x + a.w / 2, y: a.y + a.h / 2 }, { x: b.x + b.w / 2, y: b.y + b.h / 2 }]; // starts on "2 cups pasta", ends on the next line
  const res = resolve(doc, [{ type: 'mark', mode: 'remove', path }], W);
  assert.ok(!assemble(res).includes('2 cups pasta')); assert.ok(assemble(res).includes('1 tbsp olive oil'), 'the line the finger drifted onto is untouched');
});
test('a drag that starts between lines, or far from any word, touches nothing', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const l2 = base.layout.linePx.get(lineId(doc, 0, 2)), l3 = base.layout.linePx.get(lineId(doc, 0, 3));
  const midGap = l2.y + l2.h + (l3.y - l2.y - l2.h) / 2;   // halfway between two lines, outside the start band of both
  assert.equal(hitWords([{ x: 400, y: midGap }, { x: 600, y: midGap }], base.view, base.layout).length, 0);
  assert.equal(resolve(doc, [{ type: 'mark', mode: 'remove', path: [{ x: 600, y: midGap }, { x: 400, y: midGap }] }], W).marks.length, 0);
  assert.equal(hitWords([{ x: 400, y: l2.y + l2.h / 2 }, { x: 600, y: l2.y + l2.h / 2 }], base.view, base.layout).length > 0, true, 'on the line it does touch');
});
test('the direction of a drag decides add or remove', () => {
  assert.equal(swipeMode([{ x: 10, y: 0 }, { x: 90, y: 4 }]), 'add'); assert.equal(swipeMode([{ x: 90, y: 0 }, { x: 10, y: 4 }]), 'remove');
});
test('dropping a join word drops it on both pages, and undo is a shorter list', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const sa = base.view.seams[0];
  const id = sa.anchorA.lineId; const idx = wordsOf(base, id).findIndex((w) => w.id === sa.anchorA.id);
  const gone = resolve(doc, [{ type: 'mark', mode: 'remove', path: drag(base, id, idx, idx) }], W);
  assert.equal(gone.kept(sa.anchorA), false); assert.equal(gone.kept(sa.anchorB), false);
  assert.equal(resolve(doc, [], W).kept(sa.anchorA), true);
});
test('doubted amounts are not circled at this stage: the reading with the higher confidence is used', () => {
  const fl = mergeReads(read(mkLine('1 and 5 cups flour', 0.1, 0.9), mkLine('Mix well', 0.15)), read(mkLine('1 and ½ cups flour', 0.1, 0.8), mkLine('Mix well', 0.15)));
  const doc = buildDocument([{ id: 'f0', width: 1000, height: 2000, lines: fl.lines }]); guessRecipe(doc);
  const res = resolve(doc, [], W);
  assert.equal(res.blocking, undefined); assert.equal(res.flags, undefined);
  assert.ok(doc.frames[0].lines[0].flag, 'the doubt is still recorded on the line for the audio stage to settle');
});
test('drag JSON carries path, bounding box, time and direction', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W);
  const res = resolve(doc, [{ type: 'mark', mode: 'add', path: along(base, lineId(doc, 1, 3), 0, 2), t0: 5, t1: 905 }], W);
  const j = strokeJson(res)[0]; assert.ok(j.path.length === 2 && j.bbox.w > 0 && j.t1 === 905 && j.mode === 'add' && j.words === 3);
});

// ---- the stitch, the box, the eraser and the page delete ------------------------------------------------------------------------
/** ids of words i..j (inclusive) of line li of frame fi; no i/j = the whole line */
const ids = (doc, fi, li, i = 0, j = null) => { const l = doc.frames[fi].lines[li]; const last = j ?? l.words.length - 1; const out = []; for (let k = i; k <= last; k++) out.push(`${l.id}.${k}`); return out; };
const blue = (...lists) => ({ type: 'mark', mode: 'add', ids: lists.flat() });
const plain = (...lists) => ({ type: 'mark', mode: 'remove', ids: lists.flat() });
const textOf = (doc, acts) => assemble(resolve(doc, acts, W));
const stitchOf = (doc, acts, key = '0-1') => resolve(doc, acts, W).stitches.get(key);

test('pages continue one after the other when the person marks only new lines', () => {
  const doc = buildDocument([frame('f0', ['Ingredients', '1 cup flour']), frame('f1', ['2 eggs', 'Mix well'])]);
  const acts = [blue(ids(doc, 0, 0), ids(doc, 0, 1), ids(doc, 1, 0), ids(doc, 1, 1))];
  assert.equal(textOf(doc, acts), 'Ingredients\n1 cup flour\n2 eggs\nMix well');
  assert.equal(stitchOf(doc, acts).kind, 'new');
});
test('a line marked from its middle on the next page continues the line above', () => {
  const doc = buildDocument([frame('f0', ['1 cup']), frame('f1', ['1 cup of cheddar cheese', 'Salt'])]);
  const acts = [blue(ids(doc, 0, 0), ids(doc, 1, 0, 2, 4), ids(doc, 1, 1))];
  assert.equal(textOf(doc, acts), '1 cup of cheddar cheese\nSalt'); assert.equal(stitchOf(doc, acts).kind, 'continue');
});
test('a repeat of part of a line is kept once and the rest of that line continues', () => {
  const doc = buildDocument([frame('f0', ['1 cup']), frame('f1', ['1 cup of cheddar cheese', 'Salt'])]);
  const acts = [blue(ids(doc, 0, 0), ids(doc, 1, 0), ids(doc, 1, 1))];
  assert.equal(textOf(doc, acts), '1 cup of cheddar cheese\nSalt');
  const st = stitchOf(doc, acts); assert.equal(st.kind, 'repeat'); assert.deepEqual(st.words, ['1', 'cup']);
});
test('a repeated whole line is kept once and what follows is a new line', () => {
  const doc = buildDocument([frame('f0', ['Heat the oil', 'Add the pasta']), frame('f1', ['Add the pasta', 'Serve warm'])]);
  const acts = [blue(ids(doc, 0, 0), ids(doc, 0, 1), ids(doc, 1, 0), ids(doc, 1, 1))];
  assert.equal(textOf(doc, acts), 'Heat the oil\nAdd the pasta\nServe warm');
});
test('a repeated sentence over several lines is kept once', () => {
  const doc = buildDocument([frame('f0', ['Boil the pasta until tender.', 'Drain well.']), frame('f1', ['Boil the pasta until tender.', 'Drain well.', 'Toss with sauce.'])]);
  const acts = [blue([0, 1].flatMap((li) => ids(doc, 0, li)), [0, 1, 2].flatMap((li) => ids(doc, 1, li)))];
  assert.equal(textOf(doc, acts), 'Boil the pasta until tender.\nDrain well.\nToss with sauce.');
});
test('repeats match ignoring case and punctuation and one misread letter, but never a different amount', () => {
  const doc = buildDocument([frame('f0', ['2 cups grated cheese,', 'Bake 10']), frame('f1', ['Cheese and bacon', '11 minutes'])]);
  const a = [blue(ids(doc, 0, 0), ids(doc, 1, 0))]; assert.equal(textOf(doc, a), '2 cups grated cheese, and bacon');
  const doc2 = buildDocument([frame('f0', ['Bake 10']), frame('f1', ['11 minutes'])]);
  const b = [blue(ids(doc2, 0, 0), ids(doc2, 1, 0))]; assert.equal(textOf(doc2, b), 'Bake 10\n11 minutes');
  const doc3 = buildDocument([frame('f0', ['Stir in the chocolate']), frame('f1', ['chocolat chips and nuts'])]);
  assert.equal(textOf(doc3, [blue(ids(doc3, 0, 0), ids(doc3, 1, 0))]), 'Stir in the chocolate chips and nuts');
});
test('the person can flip what the app decided at a join, and flip it back', () => {
  const doc = buildDocument([frame('f0', ['1 cup']), frame('f1', ['of cheddar cheese'])]);
  const mark = blue(ids(doc, 0, 0), ids(doc, 1, 0, 1, 2));          // "cheddar cheese" starts mid-line on page 2
  assert.equal(stitchOf(doc, [mark]).kind, 'continue'); assert.equal(stitchOf(doc, [mark]).next, 'newline');
  const nl = { type: 'seam', key: '0-1', mode: 'newline' };
  assert.equal(textOf(doc, [mark, nl]), '1 cup\ncheddar cheese'); assert.equal(stitchOf(doc, [mark, nl]).next, 'auto');
  assert.equal(textOf(doc, [mark, nl, { type: 'seam', key: '0-1', mode: 'auto' }]), '1 cup cheddar cheese');
  const rep = buildDocument([frame('f0', ['1 cup']), frame('f1', ['1 cup of cheddar cheese'])]);
  const all = blue(ids(rep, 0, 0), ids(rep, 1, 0)); assert.equal(textOf(rep, [all]), '1 cup of cheddar cheese');
  assert.equal(textOf(rep, [all, { type: 'seam', key: '0-1', mode: 'norepeat' }]), '1 cup\n1 cup of cheddar cheese', 'keep both');
  const nw = buildDocument([frame('f0', ['Heat the oil']), frame('f1', ['Add the pasta'])]);
  const two = blue(ids(nw, 0, 0), ids(nw, 1, 0)); assert.equal(stitchOf(nw, [two]).next, 'continue');
  assert.equal(textOf(nw, [two, { type: 'seam', key: '0-1', mode: 'continue' }]), 'Heat the oil Add the pasta');
});
test('there is no join to decide when one of the two pages has nothing blue', () => {
  const doc = buildDocument([frame('f0', ['Heat the oil']), frame('f1', ['Add the pasta'])]);
  assert.equal(resolve(doc, [blue(ids(doc, 1, 0))], W).stitches.size, 0);
});
test('a box turns every word inside it blue, on the page it started on only', () => {
  const doc = twoFrameDoc(); const base = resolve(doc, [], W); const px = (id) => base.layout.wordPx.get(id);
  const a = px(`${lineId(doc, 1, 2)}.0`), b = px(`${lineId(doc, 1, 3)}.1`);   // two lines of page 2
  const rect = { x: a.x - 2, y: a.y - 2, w: b.x + b.w - a.x + 4, h: b.y + b.h - a.y + 4 };
  const got = boxWords({ rect, y0: a.y + 1 }, base.view, base.layout);
  assert.ok(got.includes(`${lineId(doc, 1, 2)}.0`) && got.includes(`${lineId(doc, 1, 3)}.1`) && !got.includes(`${lineId(doc, 1, 3)}.2`));
  assert.ok(got.every((id) => id.startsWith('f1.')), 'only page 2');
  const res = resolve(doc, [{ type: 'box', rect, y0: a.y + 1 }], W);
  assert.equal(wordLook(res, res.view.words.get(`${lineId(doc, 1, 3)}.0`)).kind, 'kept'); assert.equal(strokeJson(res)[0].kind, 'box');
  assert.deepEqual(boxWords({ rect, y0: -500 }, base.view, base.layout), [], 'a box that starts outside every page is empty');
  assert.deepEqual(boxWords({ rect: { x: 0, y: 0, w: 0, h: 5 }, y0: 1 }, base.view, base.layout), []);
});
test('the eraser clears the blue from one page only, and a join word stays blue on the page next door', () => {
  const doc = twoFrameDoc(); const res0 = resolve(doc, [], W); const sa = res0.view.seams[0];
  const e1 = resolve(doc, [{ type: 'eraseFrame', fi: 1 }], W);
  assert.ok(e1.keptWords > 0); assert.equal([...e1.view.words.values()].some((w) => w.fi === 1 && e1.kept(w)), false);
  assert.equal(e1.kept(sa.anchorA), true); assert.ok(assemble(e1).includes('tender.'));
  const e0 = resolve(doc, [{ type: 'eraseFrame', fi: 0 }], W);
  assert.equal([...e0.view.words.values()].some((w) => w.fi === 0 && e0.kept(w)), false); assert.equal(e0.kept(sa.anchorB), true);
  assert.ok(e0.keptWords > 0 && assemble(e0).includes('tender.'));
  assert.equal(resolve(doc, [{ type: 'eraseFrame', fi: 0 }, { type: 'eraseFrame', fi: 1 }], W).keptWords, 0);
  assert.ok(resolve(doc, [{ type: 'eraseFrame', fi: 1 }, blue(ids(doc, 1, 3))], W).keptWords > e1.keptWords, 'marking after erasing blue-marks again');
});
const threePages = () => buildDocument([
  frame('f0', ['Title here', 'shared overlap line number one']),
  frame('f1', ['unrelated middle page words', 'nothing to do with it']),
  frame('f2', ['shared overlap line number one', 'after the overlap line goes here'])]);
test('a deleted page is gone, and the pages either side of it are joined to each other', () => {
  const doc = threePages(); const all = [0, 1].flatMap((li) => [0, 1, 2].flatMap((fi) => ids(doc, fi, li)));
  const full = resolve(doc, [blue(all)], W); assert.equal(full.view.frames.length, 3); assert.ok(assemble(full).includes('unrelated middle'));
  const del = [blue(all), { type: 'deleteFrame', fi: 1 }]; const res = resolve(doc, del, W);
  assert.equal(res.view.frames.length, 2); assert.deepEqual(res.view.frames.map((F) => F.fi), [0, 2]);
  assert.ok(!assemble(res).includes('unrelated')); assert.equal(res.view.seams[0].key, '0-2'); assert.equal(res.view.seams[0].method, 'auto', 'the new neighbours were matched on the spot');
  assert.equal(resolve(doc, [blue(all)], W).view.frames.length, 3, 'undo (one action fewer) brings the page back');
  assert.equal(res.layout.frames.length, 2); assert.ok(res.layout.height < full.layout.height);
});
test('a mark made before a page delete still means the same words afterwards', () => {
  const doc = threePages(); const base = resolve(doc, [], W);
  const raw = { type: 'mark', mode: 'add', path: along(base, lineId(doc, 2, 1), 0, 2) };
  const fin = finalize(raw, base); assert.deepEqual(fin.ids, ['f2.1.0', 'f2.1.1', 'f2.1.2']);
  const res = resolve(doc, [fin, { type: 'deleteFrame', fi: 1 }], W);
  assert.deepEqual(['f2.1.0', 'f2.1.1', 'f2.1.2'].map((id) => res.kept(res.view.words.get(id))), [true, true, true]);
  assert.equal(finalize(fin, base), fin, 'finalizing twice changes nothing');
});
test('undo and redo step through every kind of action', () => {
  const doc = threePages(); const base = resolve(doc, [], W);
  const acts = [blue(ids(doc, 0, 0), ids(doc, 0, 1)), blue(ids(doc, 2, 0), ids(doc, 2, 1)), { type: 'eraseFrame', fi: 0 }, { type: 'deleteFrame', fi: 1 }, { type: 'seam', key: '0-2', mode: 'newline' }];
  const snap = (n) => { const r = resolve(doc, acts.slice(0, n), W); return `${r.view.frames.length}|${r.keptWords}|${assemble(r)}|${r.view.seams.map((x) => r.seamModes.get(x.key) || '').join()}`; };
  const forward = [0, 1, 2, 3, 4, 5].map(snap);
  const backward = [5, 4, 3, 2, 1, 0].map(snap).reverse();
  assert.deepEqual(backward, forward, 'stepping back and forth lands on the same state every time');
  assert.equal(new Set(forward).size, 6, 'every action is a step of its own');
  assert.ok(forward[3].startsWith('3|') && forward[4].startsWith('2|'));
  assert.equal(base.view.frames.length, 3);
});
