// Compares what Apple's reader returned (from probe.swift) with the lines that are really on the page, for each way the app reads a picture and for
// the merged result the app would use.   node judge.mjs <reads.json> <truth.json> [label]
import fs from 'node:fs';
import { normalizeRead, readScore } from '../../www/js/data/recording.js';
import { mergeReads, levenshtein, voteLines } from '../../www/js/engine/readmerge.js';

const [readsFile, truthFile, label = 'page'] = process.argv.slice(2);
const norm = (t) => String(t).replace(/\s+/g, ' ').trim();

const reads = JSON.parse(fs.readFileSync(readsFile, 'utf8')), truth = JSON.parse(fs.readFileSync(truthFile, 'utf8'));
const raw = normalizeRead(reads.raw), clahe = normalizeRead(reads.clahe), flat = reads.flat ? normalizeRead(reads.flat) : null;
const second = flat && readScore(flat) > readScore(clahe) * 1.05 ? flat : clahe;          // the same choice the app makes (readSecond)
const merged = mergeReads(raw, second);
const sets = { plain: raw.lines, enhanced: clahe.lines, 'evened-out': flat ? flat.lines : [], 'app result (merged)': merged.lines };
for (const k of Object.keys(reads)) if (k.startsWith('s_')) sets['remedy ' + k.slice(2)] = normalizeRead(reads[k]).lines;

// --- majority vote across several independent reads of the same picture (a candidate fix; not in the app yet) ---
const sim = (a, b) => { const x = norm(a).toLowerCase(), y = norm(b).toLowerCase(); const m = Math.max(x.length, y.length) || 1; return 1 - levenshtein(x, y) / m; };
function vote(readList) {
  const [skel, ...others] = readList; const out = [];
  for (const S of skel) {
    const cands = [norm(S.text)];
    for (const R of others) { let b = null; for (const l of R) { const v = sim(S.text, l.text); if (!b || v > b.v) b = { v, text: norm(l.text) }; } if (b && b.v >= 0.6) cands.push(b.text); }
    const count = new Map(); for (const c of cands) count.set(c, (count.get(c) || 0) + 1);
    // most common text wins; a tie goes to the longer one, because the damage seen is letters lost at the ends
    const win = [...count.entries()].sort((p, q) => (q[1] - p[1]) || (q[0].length - p[0].length))[0][0];
    out.push({ text: win });
  }
  // lines the first read missed entirely but at least two other reads found
  const extra = new Map();
  for (const R of others) for (const l of R) if (!skel.some((S) => sim(S.text, l.text) >= 0.6)) { const k = norm(l.text); extra.set(k, (extra.get(k) || 0) + 1); }
  for (const [t, n] of extra) if (n >= 2) out.push({ text: t });
  return out;
}
const pick = (k) => (reads[k] ? normalizeRead(reads[k]).lines : null);
const pool = [raw.lines, clahe.lines, pick('s_pad'), pick('s_up2_pad'), pick('s_up15_pad'), pick('s_nocorrection'), pick('s_up2')].filter(Boolean);
if (pool.length >= 4) { sets['VOTE of 4 reads (plain, enhanced, padded, enlarged+padded)'] = vote([raw.lines, clahe.lines, pick('s_pad') || [], pick('s_up2_pad') || []]); sets['VOTE of all ' + pool.length + ' reads'] = vote(pool); }
if (reads.pad && reads.up2pad) { const v = voteLines(merged.lines, [raw, clahe, normalizeRead(reads.pad), normalizeRead(reads.up2pad)]); sets['APP RESULT with the vote (what the app now does)'] = v.lines; console.log(`vote: changed ${v.stats.replaced} line(s), added ${v.stats.added}`); }
const want = [...truth.title, ...truth.meta, ...truth.ingredients, ...truth.steps];
const best = (lines, t) => { let b = null; for (const l of lines) { const d = levenshtein(norm(l.text).toLowerCase(), t.toLowerCase()); if (!b || d < b.d) b = { d, text: norm(l.text), alts: (l.alts || []).map((a) => `${norm(a.t)} (${Number(a.c).toFixed(2)})`), conf: l.conf }; } return b; };

console.log(`\n=== ${label}: ${raw.width} x ${raw.height} px, ${Math.round((raw.bytes || 0) / 1024)} KB ===`);
const score = {};
for (const [name, lines] of Object.entries(sets)) score[name] = { exact: 0, near: 0, wrong: [] };
for (const t of want) for (const [name, lines] of Object.entries(sets)) {
  const b = best(lines, t);
  if (b && b.d === 0) score[name].exact++; else { if (b && b.d <= Math.max(2, t.length * 0.15)) score[name].near++; score[name].wrong.push({ want: t, got: b ? b.text : '(nothing)', alts: b ? b.alts : [], conf: b ? b.conf : null }); }
}
const total = want.length;
for (const [name, s] of Object.entries(score)) console.log(`${name.padEnd(22)} exact ${String(s.exact).padStart(2)} / ${total}   (near misses ${s.near}, missing or wrong ${s.wrong.length})`);
for (const [name, s] of Object.entries(score)) if (s.wrong.length) { console.log(`\n--- ${name}: lines that are not exactly right`); for (const w of s.wrong) console.log(`  want: ${w.want}\n   got: ${w.got}${typeof w.conf === 'number' ? `  (confidence ${w.conf.toFixed(2)})` : ''}${w.alts && w.alts.length ? `\n   Apple also considered: ${w.alts.join(' | ')}` : ''}`); }
const noWord = (r) => r.lines.filter((l) => l.rebuilt || l.words.some((w) => w.est)).length;
console.log(`\nlines with words that had no measured position: plain ${noWord(raw)}, enhanced ${noWord(clahe)}`);
console.log(`merge: ${JSON.stringify(merged.stats)}`);
const appKey = score['APP RESULT with the vote (what the app now does)'] ? 'APP RESULT with the vote (what the app now does)' : 'app result (merged)';
const bad = score[appKey].wrong.length;
console.log(`\nPROBE RESULT ${label}: app result exactly right for ${total - bad} of ${total} lines`);
if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `**${label}** (${raw.width}x${raw.height}): plain ${score.plain.exact}/${total}, enhanced ${score.enhanced.exact}/${total}, app result ${total - bad}/${total}\n\n`);
