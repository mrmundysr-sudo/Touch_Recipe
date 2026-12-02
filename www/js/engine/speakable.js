// What the voice should SAY for a direction, without changing what is SHOWN. The recipe text keeps "1½-inch", "2 tbsp" and "350°F"; the voice is
// given "1 and a half-inch", "2 tablespoons" and "350 degrees Fahrenheit". Word positions the voice reports are mapped back to the shown text so the
// highlight still lands on the right word. Also: dropping words the phone itself is reading from what the microphone hears.

const GLYPH = { '½': ['half', 'a half'], '¼': ['one quarter', 'a quarter'], '¾': ['three quarters', 'three quarters'], '⅓': ['one third', 'a third'], '⅔': ['two thirds', 'two thirds'], '⅛': ['one eighth', 'an eighth'], '⅜': ['three eighths', 'three eighths'], '⅝': ['five eighths', 'five eighths'], '⅞': ['seven eighths', 'seven eighths'] };
const SLASH = { '1/2': '½', '1/4': '¼', '3/4': '¾', '1/3': '⅓', '2/3': '⅔', '1/8': '⅛', '3/8': '⅜', '5/8': '⅝', '7/8': '⅞' };
const UNITS_WORD = '(?:cups?|tablespoons?|teaspoons?|tbsp|tsp|pounds?|lbs?|ounces?|oz|sticks?|cans?|inch(?:es)?|minutes?|hours?)';
const ABBR = [[/^tbsps?\.?$/i, 'tablespoon'], [/^tbs\.?$/i, 'tablespoon'], [/^tsps?\.?$/i, 'teaspoon'], [/^oz\.?$/i, 'ounce'], [/^lbs?\.?$/i, 'pound'], [/^mins?\.?$/i, 'minute'], [/^hrs?\.?$/i, 'hour'], [/^secs?\.?$/i, 'second'],
  [/^pkgs?\.?$/i, 'package'], [/^qts?\.?$/i, 'quart'], [/^pts?\.?$/i, 'pint'], [/^gal\.?$/i, 'gallon'], [/^doz\.?$/i, 'dozen'], [/^ml$/i, 'milliliter'], [/^kg$/i, 'kilogram'], [/^g$/i, 'gram']];

// one regex, tried left to right; each match is replaced by `say(match, groups, text, index)`
const NUM = '\\d+(?:\\.\\d+)?';
const RULES = [
  // whole number + fraction glyph or slash fraction ("1½", "1 1/2", "1-1/2")
  [new RegExp(`(\\d+)\\s?-?\\s?([½¼¾⅓⅔⅛⅜⅝⅞])`, 'u'), (m, w, g) => `${w} and ${GLYPH[g][1]}`],
  [new RegExp(`(\\d+)[\\s-]+(1/2|1/4|3/4|1/3|2/3|1/8|3/8|5/8|7/8)(?!\\d)`, 'u'), (m, w, f) => `${w} and ${GLYPH[SLASH[f]][1]}`],
  // a fraction on its own before a unit ("½ cup" -> "half a cup") or not ("¾ of it")
  [new RegExp(`([½¼¾⅓⅔⅛⅜⅝⅞])(\\s+${UNITS_WORD}\\b)?`, 'iu'), (m, g, unit) => (unit ? (g === '½' ? 'half a' : g === '¼' ? 'a quarter' : g === '⅓' ? 'a third' : g === '⅛' ? 'an eighth' : GLYPH[g][0] + ' of a') + unit : GLYPH[g][0])],
  [new RegExp(`(?<![\\d/])(1/2|1/4|3/4|1/3|2/3|1/8|3/8|5/8|7/8)(\\s+${UNITS_WORD}\\b)?(?![\\d/])`, 'iu'), (m, f, unit) => { const g = SLASH[f]; return unit ? (g === '½' ? 'half a' : g === '¼' ? 'a quarter' : g === '⅓' ? 'a third' : g === '⅛' ? 'an eighth' : GLYPH[g][0] + ' of a') + unit : GLYPH[g][0]; }],
  // temperatures and degrees
  [new RegExp(`(${NUM})\\s?°\\s?F\\b`, 'u'), (m, n) => `${n} degrees Fahrenheit`],
  [new RegExp(`(${NUM})\\s?°\\s?C\\b`, 'u'), (m, n) => `${n} degrees Celsius`],
  [new RegExp(`(${NUM})\\s?°`, 'u'), (m, n) => `${n} degrees`],
  // ranges and sizes
  [new RegExp(`(${NUM})\\s?[-–]\\s?(?=${NUM}\\s*(?:minutes?|mins?|hours?|hrs?|seconds?|secs?|cups?|tablespoons?|teaspoons?|tbsp|tsp|pounds?|lbs?|ounces?|oz|inch|degrees|°|%|servings?|pieces?|minutes?)\\b)`, 'iu'), (m, n) => `${n} to `],
  [new RegExp(`(${NUM})\\s?[x×]\\s?(?=${NUM}\\b)`, 'iu'), (m, n) => `${n} by `],
  // percent and ampersand
  [/(\d)\s?%/, (m, n) => `${n} percent`],
  [/\s&\s/, () => ' and '],
  [/\betc\./i, () => 'et cetera'],
  // abbreviations after a number: "2 tbsp", "15 min", "250g"
  [new RegExp(`(${NUM})\\s?(tbsps?|tbs|tsps?|oz|lbs?|mins?|hrs?|secs?|pkgs?|qts?|pts?|gal|doz|ml|kg|g)(?![A-Za-z])`, 'iu'), (m, n, a) => { const one = Number(n) === 1; const w = ABBR.find(([r]) => r.test(a))[1]; return `${n} ${w}${one ? '' : w === 'dozen' ? '' : 's'}`; }],
];

/**
 * @returns { text, toOriginal(start, length) } — `text` is what to say; toOriginal maps a (start, length) in `text` to the (start, length) of the
 * words it came from in the original, so the highlight is drawn on the shown text.
 */
export function speakable(original) {
  const src = String(original ?? '');
  // collect non-overlapping matches from all rules, earliest first (longer first on ties)
  const hits = [];
  for (const [re, say] of RULES) {
    const g = new RegExp(re.source, re.flags.includes('g') ? re.flags : re.flags + 'g');
    for (const m of src.matchAll(g)) { const to = say(...m, m.index, src); if (typeof to === 'string' && to !== m[0]) hits.push({ s: m.index, e: m.index + m[0].length, to }); }
  }
  hits.sort((a, b) => (a.s - b.s) || (b.e - a.e));
  const used = []; let end = -1;
  for (const h of hits) if (h.s >= end) { used.push(h); end = h.e; }
  let out = '', pos = 0; const segs = [];
  for (const h of used) { out += src.slice(pos, h.s); segs.push({ os: h.s, oe: h.e, ss: out.length, se: out.length + h.to.length }); out += h.to; pos = h.e; }
  out += src.slice(pos);
  const toSrc = (i, forEnd) => {                       // a position in the spoken text -> a position in the original
    let delta = 0;
    for (const g of segs) {
      if (i >= g.se) { delta += (g.se - g.ss) - (g.oe - g.os); continue; }
      if (i > g.ss || (forEnd && i >= g.ss + 1)) return forEnd ? g.oe : g.os;        // inside a replaced piece: the whole original piece
      if (i === g.ss) return forEnd ? g.os : g.os;
      break;
    }
    return i - delta;
  };
  return {
    text: out, changed: out !== src,
    toOriginal(start, length) {
      if (!segs.length) return { start, length };
      const a = toSrc(start, false), b = toSrc(start + Math.max(1, length), true);
      return { start: a, length: Math.max(1, b - a) };
    },
  };
}

// ---------------------------------------------------------------------------------------------------- hearing itself
const norm = (w) => String(w || '').toLowerCase().replace(/[^a-z0-9]+/g, '');
const wordsOf = (t) => String(t || '').toLowerCase().split(/[^a-z0-9]+/).filter(Boolean);   // "medium-high" is two words, as the microphone hears it
/**
 * While the phone is reading a direction its own voice reaches the microphone. Any run of at least `minRun` heard words that is also a run of
 * words in the direction being read is the phone's own voice, not the person. Returns the heard tokens without those runs.
 * heard = [{ w, ... }] (anything with a text field `t` or `w`), spoken = the direction's text.
 */
export function stripEcho(heard, spoken, { minRun = 3 } = {}) {
  const sp = wordsOf(spoken); if (sp.length < minRun) return { kept: heard, removed: 0 };
  const tokens = heard.map((x) => norm(x.t ?? x.w ?? x));
  const drop = new Array(heard.length).fill(false);
  for (let i = 0; i < tokens.length; i++) {
    if (!tokens[i]) continue;
    for (let j = 0; j < sp.length; j++) {
      if (tokens[i] !== sp[j]) continue;
      let k = 0; while (i + k < tokens.length && j + k < sp.length && tokens[i + k] === sp[j + k]) k++;
      if (k >= minRun) { for (let q = 0; q < k; q++) drop[i + q] = true; i += k - 1; break; }
    }
  }
  const kept = heard.filter((_, i) => !drop[i]);
  return { kept, removed: heard.length - kept.length };
}
