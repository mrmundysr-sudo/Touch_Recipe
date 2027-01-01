// Port of core/importer/Facts.kt: the lines in which a recipe says how long it takes and how many it is for.
// "Prep Time: 10 min", "Serves 4-6", "Servings: 36 Prep time: 20 minutes Cook time: 11 minutes" are such lines. "Cooking spray", "Cook the rice for 15 minutes."
// and "Prepare the pan" only begin with the same words: an ingredient and two steps, and they stay what they are.
import { looseMinutes, isOnlyDuration } from './durations.js';

const COUNTS = { one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10, eleven: 11, twelve: 12 };
const ABOUT = '(?:(?:about|approx(?:imately|\\.)?|around|roughly|up to|at least|~)\\s*)?';
const NUMBER = `${ABOUT}(?:[\\d¼½¾⅐-⅞]|(?:${Object.keys(COUNTS).join('|')}|half)\\b|an?\\s+(?:dozen|half|hour)\\b)`;
const OTHER = 'active|inactive|hands[ -]o(?:n|ff)|passive|additional|extra|chill(?:ing)?|cool(?:ing)?|rest(?:ing)?|ris(?:e|ing)|proof(?:ing)?|marinat(?:e|ing)|soak(?:ing)?|freez(?:e|ing)|stand(?:ing)?|set(?:ting)?|roast(?:ing)?|grill(?:ing)?|fry(?:ing)?|simmer(?:ing)?|boil(?:ing)?|brew(?:ing)?';
const TIMES = `prep(?:aration)?|cook(?:ing)?|total|bak(?:e|ing)|${OTHER}`;
const YIELDS = 'serv(?:es|ings?)|yields?|makes';
// a label is one only in front of a colon or a number: "Serves well with rice" has none
const LABEL = new RegExp(`(?:(${TIMES})([\\s-]+time)?|(time)|(ready in)|(${YIELDS}))(?=\\s*:|\\s*[-–—]?\\s*${NUMBER})`, 'giu');
const LONE = new RegExp(`^[^\\p{L}\\p{N}]*(?:(?:(?:${TIMES})[\\s-]+)?time|${TIMES}|ready in|${YIELDS})\\s*[:–—-]?$`, 'iu');
// "36Prep time: 20 minutesCook time: 11 minutes": what stood side by side on the page was read without the gap between
const GLUED = new RegExp(`([\\p{Ll}\\d)]|MINS?|MINUTES?|HRS?|HOURS?)(?=(?:(?:P(?:rep(?:aration)?|REP(?:ARATION)?)|C(?:ook(?:ing)?|OOK(?:ING)?)|T(?:otal|OTAL)|B(?:ak(?:e|ing)|AK(?:E|ING))|A(?:ctive|CTIVE|dditional|DDITIONAL)|Inactive|INACTIVE)(?:\\s+(?:[Tt]ime|TIME))?|Serv(?:es|ings?)|SERV(?:ES|INGS?)|Yields?|YIELDS?|Makes|MAKES|Ready in|READY IN)\\s*(?::|\\d))`, 'gu');

const word = (t) => (t.match(/[\p{L}\p{N}'’]+/gu) ?? []).length;
/** What a count counts when it counts nothing but helpings. */
const HELPINGS = /\b(?:servings?|serves|people|persons?|portions?|guests?|adults|helpings?|or|to|and|more|about|approx(?:imately)?|around|roughly|up to|at least|generously)\b/gi;
const SPAN = /(?:\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)(?:\s*(?:-|–|—|to|or)\s*(?:\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve))?/i;
/** A weight, a volume or a size says nothing about helpings: "500 ml", "9-inch". */
const MEASURE = /^\s*-?\s*(?:g|grams?|kg|ml|l|lit(?:er|re)s?|oz|ounces?|lbs?|pounds?|inch(?:es)?|in|cm|°|%|["”″x×])(?!\p{L})/iu;

/** How many a yield is for: "4-6 servings" 4, "2 dozen cookies" 24, "one 9-inch pie" 1, "about 500 ml" none. */
export function servingsIn(text) {
  const s = String(text ?? ''), first = new RegExp(`^[^\\p{L}\\p{N}]*${ABOUT}(${Object.keys(COUNTS).join('|')}|an?(?=\\s+dozen))\\b`, 'iu').exec(s);
  let n = null, after = '';
  if (first) { n = COUNTS[first[1].toLowerCase()] ?? 1; after = s.slice(first[0].length); }
  else for (const m of s.matchAll(/\d+/g)) { const rest = s.slice(m.index + m[0].length); if (MEASURE.test(rest)) continue; n = parseInt(m[0], 10); after = rest; break; }
  if (n == null) return null;
  const dozen = /^(?:\s*(?:(1\/2|½)|(?:-|–|to|or)\s*\d+))?\s*dozen\b/i.exec(after);
  if (dozen) n = n * 12 + (dozen[1] ? 6 : 0);
  return n >= 1 && n <= 999 ? n : null;
}

/** One label and what stands behind it, or null when that is not a time or a number of helpings. */
function fact(label, named, colon, text, value) {
  const v = value.trim(), l = label.toLowerCase();
  if (/^(?:serv|yield|makes)/.test(l)) {
    const n = servingsIn(v), left = v.replace(SPAN, ' ');
    if (n == null || word(left) > (colon ? 12 : 8) || (!colon && !new RegExp(`^${NUMBER}`, 'iu').test(v))) return null;
    return { key: 'servings', value: n, rank: l.startsWith('serv') ? 2 : 1, text, more: /[\p{L}\d]/u.test(left.replace(HELPINGS, ' ').replace(/\(s\)/g, ' ')) };
  }
  const minutes = looseMinutes(v), only = isOnlyDuration(v);
  // without a colon or the word "time" the words could be the beginning of a step: "Cook 10 minutes, then turn."
  if (minutes == null || (colon || named ? word(v) > (named ? 18 : 10) : !only || !/\p{L}/u.test(v) || /\p{L}{5,}\.$/u.test(v))) return null;
  const key = l.startsWith('prep') ? 'prep' : l.startsWith('cook') ? 'cook' : l.startsWith('bak') ? 'bake' : l === 'total' || l === 'time' || l.startsWith('ready') ? 'total' : 'other';
  if ((key === 'other' || key === 'bake' || l === 'time') && !colon && !named) return null;
  return { key, value: minutes, rank: 1, text, more: key === 'other' || !only };
}

/** The line with a gap in front of every label. */
const apart = (line) => line.replace(GLUED, '$1 ');
function labels(line) {
  const out = [];
  for (const m of line.matchAll(LABEL)) if (m.index === 0 || !/[\p{L}\p{N}]/u.test(line[m.index - 1])) out.push({ at: m.index, end: m.index + m[0].length, label: m[1] ?? m[3] ?? m[4] ?? m[5], named: !!m[2] });
  return out;
}

/**
 * The facts of a line that holds nothing else: [{ key: prep|cook|bake|total|other|servings, value, text, more }], or null for every other line. `more` says that
 * the words tell more than the number does ("20 minutes plus overnight marinating", "24 cookies"), so they are worth keeping.
 */
export function factsIn(line) {
  const t = apart(String(line ?? '').trim()), at = labels(t);
  if (!at.length || /[\p{L}\p{N}]/u.test(t.slice(0, at[0].at))) return null;
  const out = [];
  for (let i = 0; i < at.length; i++) {
    const text = t.slice(at[i].at, at[i + 1]?.at ?? t.length).replace(/[\s|•·;,/–—-]+$/, ''), rest = t.slice(at[i].end, at[i].at + text.length), colon = /^\s*:/.test(rest);
    const f = fact(at[i].label, at[i].named, colon, text, rest.replace(/^\s*[:–—-]?\s*/, ''));
    if (!f) return null;
    out.push(f);
  }
  return out;
}

/** "Cook Time:" with its value on the line below ("1 hr 15 mins"), the way recipe cards are copied. Returns both as one line, or null. */
export function factAcross(line, below) {
  if (!LONE.test(line) || !below) return null;
  const joined = `${line.replace(/\s*[:–—-]?\s*$/, '')}: ${below}`, f = factsIn(joined);
  return f && f.length === 1 && (f[0].key === 'servings' ? word(below) <= 5 && !/\b(?:cups?|tbsp|tsp|tablespoons?|teaspoons?|cloves?|cans?|sticks?|large|medium|small)\b/i.test(below) : isOnlyDuration(below)) ? joined : null;
}
/** Only the label of a fact, with nothing behind it. */
export const loneLabel = (line) => LONE.test(line) && (/:\s*$/.test(line) || /\btime\b/i.test(line));
