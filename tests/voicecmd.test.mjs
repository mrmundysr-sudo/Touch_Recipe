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

const run = (parts) => { const p = createCommandParser(); const out = []; let t = 0; for (const x of parts) { const r = p.feed(x, (t += 300)); if (r.command) out.push(r.command); } return out; };

test('each command works only after the wake word, as a growing transcript', () => {
  assert.deepEqual(run(['Recipe', 'Recipe next', 'Recipe next step']), ['next']);
  assert.deepEqual(run(['recipe previous step']), ['previous']);
  assert.deepEqual(run(['Recipe, repeat that!']), ['repeat']);
  assert.deepEqual(run(['Recipe repeat', 'Recipe repeat the', 'Recipe repeat the step']), ['repeat']);
  assert.deepEqual(run(['Recipe stop']), ['stop']);
  assert.deepEqual(run(['RECIPE... Next Step.']), ['next']);
});

test('common mis-hearings of the wake word and the commands are accepted', () => {
  for (const t of ['Recipes next step', 'receipe next step', 'recipie next step', 'Resipe next step', 'receipt next step']) assert.deepEqual(run([t]), ['next'], t);
  assert.deepEqual(run(['recipe next steps']), ['next']); assert.deepEqual(run(['recipe repeat it']), ['repeat']); assert.deepEqual(run(['recipe previous steps']), ['previous']);
});

test('speech without the wake word, or with something else after it, does nothing', () => {
  assert.deepEqual(run(['next step', 'stop', 'repeat that', 'previous step']), []);
  assert.deepEqual(run(['this recipe is great', 'this recipe is great and then stop']), []);
  assert.deepEqual(run(['Recipe what time is it']), []);
  assert.deepEqual(run(['rest of the step', 'a reset next step', 'precise next step']), []);
});

test('a command is reported once, and the next one in the same transcript still works', () => {
  assert.deepEqual(run(['Recipe next step', 'Recipe next step and', 'Recipe next step and Recipe stop']), ['next', 'stop']);
  assert.deepEqual(run(['Recipe next step', 'Recipe next step Recipe next step']), ['next', 'next']);
});

test('the wake word and the command as two phrases, in one request or across a recognition restart', () => {
  const p = createCommandParser();
  assert.equal(p.feed('Recipe', 100).event, 'armed');
  assert.equal(p.feed('Recipe', 200).event, null);
  const r = p.feed('Recipe, next step', 3000); assert.equal(r.command, 'next');
  // the recogniser ended its request during the pause; the new request hears only the command
  const q = createCommandParser();
  assert.equal(q.feed('Recipe', 100).event, 'armed');
  q.newSession();
  assert.equal(q.armed, true);
  assert.equal(q.feed('next step', 2500).command, 'next');
  // the command itself split across the restart
  const t = createCommandParser(); t.feed('recipe next', 0); t.newSession(); assert.equal(t.feed('step', 500).command, 'next');
  // without an armed wake word a restart keeps nothing
  const u = createCommandParser(); u.feed('next step', 0); u.newSession(); assert.equal(u.feed('next step', 100).command, null);
  const v = createCommandParser(); v.feed('Recipe next step', 0); v.newSession(); assert.equal(v.feed('stop', 50).command, null);
});

test('a revised partial transcript still finds the command and does not fire twice', () => {
  const p = createCommandParser(); const seen = [];
  for (const [i, x] of ['recipes', 'Recipe next', 'Recipe, next step', 'Recipe, next step.', 'Recipe, next step. Thanks'].entries()) { const r = p.feed(x, i * 200); if (r.command) seen.push(r.command); }
  assert.deepEqual(seen, ['next']);
  const q = createCommandParser(); assert.equal(q.feed('recipe wrong', 0).event, 'rejected'); assert.equal(q.feed('recipe next step', 100).command, 'next');
});

test('feedback events: armed once, rejected once, command', () => {
  const p = createCommandParser();
  assert.equal(p.feed('hello there', 0).event, null);
  assert.equal(p.feed('hello there Recipe', 10).event, 'armed');
  assert.equal(p.feed('hello there Recipe', 20).event, null);
  const r = p.feed('hello there Recipe next step', 30); assert.equal(r.event, 'command'); assert.equal(r.heard, 'recipe next step');
  assert.equal(p.feed('hello there Recipe next step and Recipe dance', 40).event, 'rejected');
  assert.equal(p.feed('hello there Recipe next step and Recipe dance now', 50).event, null);   // same rejection, not announced twice
});

test('a new session starts clean, and a shorter transcript does not break it', () => {
  const p = createCommandParser();
  assert.equal(p.feed('Recipe next step', 1).command, 'next');
  p.reset();
  assert.equal(p.feed('Recipe next step', 2).command, 'next');
  assert.equal(p.feed('hello', 3).command, null);
  assert.equal(p.feed('hello Recipe stop', 4).command, 'stop');
});

test('a wake word that is never followed by a command expires, including across a restart', () => {
  const p = createCommandParser({ windowMs: 1000 });
  assert.equal(p.feed('Recipe', 0).event, 'armed'); assert.ok(p.armed);
  assert.equal(p.tick(1500), true); assert.ok(!p.armed);
  assert.equal(p.feed('Recipe Recipe stop', 2000).command, 'stop');
  const q = createCommandParser({ windowMs: 1000 });
  q.feed('Recipe', 0); q.newSession();
  assert.equal(q.feed('next step', 1500).command, null);   // too late: the wake word expired
  const r = createCommandParser({ windowMs: 1000 });
  r.feed('Recipe', 0);
  assert.equal(r.feed('Recipe next step', 1500).command, null);   // waited longer than the window
});

// ---- word timings (what iOS supplies): positions are audio time, so they survive the recogniser trimming or rewriting the transcript ----
const seg = (ws, t0 = 0) => ws.split(' ').map((t, i) => ({ t, ts: +(t0 + i * 0.4).toFixed(2) }));
const fed = (p, segs, now) => p.feed(segs.map((x) => x.t).join(' '), now, segs);

test('with word timings: a long transcript that loses its first words still accepts new commands, once each', () => {
  const p = createCommandParser();
  const filler = Array.from({ length: 40 }, (_, i) => 'blah' + i).join(' ');
  assert.equal(fed(p, seg(filler + ' recipe next step'), 1000).command, 'next');
  const grown = seg(filler + ' recipe next step recipe previous step');
  assert.equal(fed(p, grown.slice(6), 5000).command, 'previous');           // 6 words trimmed from the front
  assert.equal(fed(p, grown.slice(9), 5100).command, null);                  // trimmed again, nothing new said
  assert.equal(fed(p, seg(filler + ' recipe next step recipe previous step recipe repeat that').slice(12), 9000).command, 'repeat');
});

test('with word timings: a partial revised shorter and regrown does not fire the same command twice', () => {
  const p = createCommandParser();
  assert.equal(fed(p, seg('one two three recipe next step'), 100).command, 'next');
  assert.equal(fed(p, seg('one two recipe'), 300).command, null);
  assert.equal(fed(p, seg('one two three recipe next step'), 500).command, null);
  assert.equal(fed(p, seg('one two three recipe next step recipe stop'), 700).command, 'stop');
});

test('with word timings: a wake word armed in one session is completed in the next', () => {
  const p = createCommandParser();
  assert.equal(fed(p, seg('hello Recipe', 0), 100).event, 'armed');
  p.newSession();
  assert.equal(fed(p, seg('next step', 0.2), 2500).command, 'next');          // the new request restarts its clock at 0
  assert.equal(fed(p, seg('next step recipe stop', 0.2), 4000).command, 'stop');
});

test('size reports how many words are being read', () => {
  const p = createCommandParser(); p.feed('one two three four', 0); assert.equal(p.size, 4);
});

test('a number stays on one line with its "minutes"', () => {
  const shown = (t) => segments(t).map((p) => (p.keep ? `[${p.text}]` : p.text)).join('');
  assert.equal(shown('Soften for 5 minutes. Set aside.'), 'Soften for [5 minutes]. Set aside.');
  assert.equal(shown('Bake 15 to 20 minutes, then rest 1 ½ hours.'), 'Bake [15 to] [20 minutes], then rest [1 ½ hours].');
  assert.equal(shown('Bake at 350° in a 9 x 13 pan'), 'Bake at 350° in a 9 x 13 pan');
  assert.deepEqual(segments('Rest 5 minutes', { start: 5, length: 1 }).map((p) => [p.text, p.time, p.keep, p.spoken]), [['Rest ', false, false, false], ['5', true, true, true], [' minutes', true, true, false]]);
});
