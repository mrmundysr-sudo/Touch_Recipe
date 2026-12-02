// Compares what Apple's reader returned (from probe.swift) with the lines that are really on the page, for each way the app reads a picture and for
// the merged result the app would use.   node judge.mjs <reads.json> <truth.json> [label]
import fs from 'node:fs';
import { normalizeRead, readScore } from '../../www/js/data/recording.js';
import { mergeReads, levenshtein } from '../../www/js/engine/readmerge.js';

const [readsFile, truthFile, label = 'page'] = process.argv.slice(2);
const reads = JSON.parse(fs.readFileSync(readsFile, 'utf8')), truth = JSON.parse(fs.readFileSync(truthFile, 'utf8'));
const raw = normalizeRead(reads.raw), clahe = normalizeRead(reads.clahe), flat = reads.flat ? normalizeRead(reads.flat) : null;
const second = flat && readScore(flat) > readScore(clahe) * 1.05 ? flat : clahe;          // the same choice the app makes (readSecond)
const merged = mergeReads(raw, second);
const sets = { plain: raw.lines, enhanced: clahe.lines, 'evened-out': flat ? flat.lines : [], 'app result (merged)': merged.lines };
for (const k of Object.keys(reads)) if (k.startsWith('s_')) sets['remedy ' + k.slice(2)] = normalizeRead(reads[k]).lines;
const want = [...truth.title, ...truth.meta, ...truth.ingredients, ...truth.steps];
const norm = (t) => String(t).replace(/\s+/g, ' ').trim();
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
const bad = score['app result (merged)'].wrong.length;
console.log(`\nPROBE RESULT ${label}: app result exactly right for ${total - bad} of ${total} lines`);
if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `**${label}** (${raw.width}x${raw.height}): plain ${score.plain.exact}/${total}, enhanced ${score.enhanced.exact}/${total}, app result ${total - bad}/${total}\n\n`);
