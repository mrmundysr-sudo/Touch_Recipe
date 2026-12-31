// Port of core/quantity/Quantity.kt: leading-quantity parsing, safe scaling and friendly formatting.
const vulgar = {
  '¼': 0.25, '½': 0.5, '¾': 0.75, '⅐': 1 / 7, '⅑': 1 / 9, '⅒': 0.1, '⅓': 1 / 3, '⅔': 2 / 3, '⅕': 0.2, '⅖': 0.4,
  '⅗': 0.6, '⅘': 0.8, '⅙': 1 / 6, '⅚': 5 / 6, '⅛': 0.125, '⅜': 0.375, '⅝': 0.625, '⅞': 0.875,
};
const VULGAR_CLASS = '[¼½¾⅐-⅞]';

/** Anchored match (Kotlin's \G) of `src` at index `i` of `s`; returns the RegExp exec array with `.end`. */
export function at(src, s, i, flags = '') {
  const re = new RegExp(src, 'y' + flags);
  re.lastIndex = i;
  const m = re.exec(s);
  if (m) m.end = i + m[0].length;
  return m;
}

function number(s, start) {
  let i = start;
  const m = at('\\d+', s, i);
  if (m) {
    i = m.end;
    let v = parseFloat(m[0]);
    const dec = at('[.,](\\d{1,2})(?!\\d)', s, i);
    if (dec) { v += parseFloat('0.' + dec[1]); return [v, dec.end]; }
    const fr = at('\\s?[/⁄∕]\\s?(\\d+)', s, i);   // web pages and PDFs also use the "fraction slash" ⁄
    if (fr) {
      const d = parseFloat(fr[1]);
      if (d === 0) return null;
      return [v / d, fr.end];
    }
    if (i < s.length && vulgar[s[i]] !== undefined) return [v + vulgar[s[i]], i + 1];
    const mixed = at('[ \\u00a0\\u2009\\-](\\d+)\\s?[/⁄∕]\\s?(\\d+)', s, i);
    if (mixed) {
      const d = parseFloat(mixed[2]);
      if (d !== 0) return [v + parseFloat(mixed[1]) / d, mixed.end];
    }
    const mv = at('[ \\u00a0\\u2009](' + VULGAR_CLASS + ')', s, i);
    if (mv) return [v + vulgar[mv[1]], mv.end];
    return [v, i];
  }
  if (start < s.length && vulgar[s[start]] !== undefined) return [vulgar[s[start]], start + 1];
  if (start < s.length && s[start] === '.') {
    const d = at('\\.(\\d+)', s, start);
    if (d) return [parseFloat('0.' + d[1]), d.end];
  }
  return null;
}

export function parseLeading(line) {
  const s = fixMisreadOne(line).trimStart();   // recipes saved before the repair can still say "l cup": that is one cup, and two for twice as many people
  const offset = line.length - s.length;
  const first = number(s, 0);
  if (!first) return null;
  const low = first[0];
  let end = first[1];
  let high = null;
  const range = at('\\s*(?:-|–|—|to|or)\\s*', s, end, 'i');
  if (range) {
    const second = number(s, range.end);
    if (second && second[0] >= low) { high = second[0]; end = second[1]; }
  }
  if (end < s.length && /\p{L}/u.test(s[end]) && s[end] !== ' ') {
    const unitGlued = at('(g|kg|ml|l|oz|lb|lbs|cl|dl|tsp|tbsp)\\b', s, end, 'i');
    if (!unitGlued) return null;
  }
  return { low, high, endIndex: end + offset };
}

function reduce(n, d) {
  let a = n, b = d;
  while (b !== 0) { const t = a % b; a = b; b = t; }
  return a === 0 ? [n, d] : [n / a, d / a];
}

// Kotlin's roundToInt rounds half up (toward +infinity); Math.round does the same for the values used here.
export function format(value) {
  if (value <= 0) return '0';
  if (value >= 100) return String(Math.round(value));
  const whole = Math.floor(value);
  const frac = value - whole;
  if (frac < 0.02) return String(whole);
  if (frac > 0.98) return String(whole + 1);
  if (value < 10 || exact(frac)) {
    const eighths = frac * 8;
    const nearest = Math.round(eighths);
    if (Math.abs(eighths - nearest) < 0.16) {
      const [n, d] = reduce(nearest, 8);
      if (n === 0) return String(whole);
      if (n === d) return String(whole + 1);
      if (whole === 0) return `${n}/${d}`;
      return `${whole} ${n}/${d}`;
    }
    const thirds = frac * 3;
    const t = Math.round(thirds);
    if (Math.abs(thirds - t) < 0.06 && t >= 1 && t <= 2) return whole === 0 ? `${t}/3` : `${whole} ${t}/3`;
    if (Math.abs(frac * 6 - 1) < 1e-6) return whole === 0 ? '1/6' : `${whole} 1/6`;
  }
  const r = Math.round(value * 10) / 10;
  return r === Math.floor(r) ? String(Math.trunc(r)) : String(r);
}

const regular = new Set(['cup', 'tablespoon', 'teaspoon', 'ounce', 'pound', 'clove', 'can', 'slice', 'stick', 'package', 'head', 'sprig', 'stalk', 'jar', 'bottle', 'piece', 'fillet', 'bag', 'box']);

export function adjustUnitNumber(rest, amount) {
  const m = /^(\s+)([A-Za-z]+)(?=[\s,.;)]|$)/.exec(rest);
  if (!m) return rest;
  const word = m[2];
  const lower = word.toLowerCase();
  const singular = lower.endsWith('s') && regular.has(lower.slice(0, -1)) ? lower.slice(0, -1) : lower;
  if (!regular.has(singular)) return rest;
  const out = amount > 1.0 ? singular + 's' : singular;
  const cased = word[0] === word[0].toUpperCase() && word[0] !== word[0].toLowerCase() ? out[0].toUpperCase() + out.slice(1) : out;
  return m[1] + cased + rest.slice(m[0].length);
}

export function scale(line, factor) {
  if (factor === 1 || factor <= 0 || !Number.isFinite(factor)) return line;
  const q = parseLeading(line);
  if (!q) return line;
  const lead = line.slice(0, line.length - line.trimStart().length);
  const rest = line.slice(q.endIndex);
  const low = measured(q.low * factor, rest), top = q.high != null ? measured(q.high * factor, rest) : null;
  const text = top != null && format(top) !== format(low) ? `${format(low)}-${format(top)}` : format(top ?? low);
  return lead + text + adjustUnitNumber(rest, top ?? low);
}

const METRIC = /^\s*(g|gr|grams?|ml|milliliters?|millilitres?|kg|kilos?|kilograms?|l|liters?|litres?|dl|cl)\b/i;
const SPOONS = [0, 1 / 8, 1 / 4, 1 / 3, 3 / 8, 1 / 2, 5 / 8, 2 / 3, 3 / 4, 7 / 8, 1], QUARTERS = [0, 1 / 4, 1 / 3, 1 / 2, 2 / 3, 3 / 4, 1], HALVES = [0, 1 / 2, 1];
/** Once there are a few of these, nobody cuts a third off the last one: 5 cloves of garlic, not 5 1/3. */
const TAKEN_WHOLE = /^\s*(?:(?:small|medium|large|big|whole|fresh|thin|thick)\s+)?(?:cloves?|sprigs?|stalks?|ribs?|slices?|strips?|leaf|leaves|handfuls?|pinch(?:es)?|dash(?:es)?)\b/i;
/**
 * An amount as a kitchen can measure it: nobody has a cup for 2.9, but everybody has one for 2 7/8. Small metric amounts are whole numbers.
 * What would change by much (3/16 teaspoon has no spoon) stays as it is. Both apps use the same examples: tests/fixtures/scaled.json.
 */
function measured(value, rest) {
  if (value <= 0 || value >= 100) return value;
  const m = METRIC.exec(rest);
  if (m) return value >= 10 && 'gm'.includes(m[1][0].toLowerCase()) ? Math.round(value) : value;
  if (value >= 3 && TAKEN_WHOLE.test(rest) && Math.abs(Math.round(value) - value) <= value * 0.12) return Math.round(value);
  const whole = Math.floor(value), part = value - whole;
  const near = (value < 10 ? SPOONS : value < 20 ? QUARTERS : HALVES).reduce((a, b) => (Math.abs(b - part) < Math.abs(a - part) ? b : a));
  return Math.abs(near - part) > value * 0.12 ? value : whole + near;
}
/** A third, a quarter or a half to the last digit: that is what someone measured, however large the number before it. */
const exact = (part) => QUARTERS.some((q) => Math.abs(q - part) < 1e-9);

export function factor(baseServings, targetServings) {
  if (baseServings == null || baseServings <= 0 || targetServings == null || targetServings <= 0) return 1;
  return targetServings / baseServings;
}

// ---- tidy amounts -------------------------------------------------------------------------------------------------------------
// Decimals and slash fractions become the real fraction characters, set tight against the whole number: 0.33333334326744 cup -> ⅓ cup,
// 1.75 -> 1¾, 1 1/2 -> 1½, 1 ½ -> 1½. Only amounts are touched: a decimal must start the line or sit before a unit (cups, tbsp, oz ...) or in a
// range, so oven temperatures (350.5°), pan sizes (9 x 13), dates and times are left alone. Running it twice changes nothing more.
const SLASH_GLYPH = { '1/2': '½', '1/3': '⅓', '2/3': '⅔', '1/4': '¼', '3/4': '¾', '1/5': '⅕', '2/5': '⅖', '3/5': '⅗', '4/5': '⅘', '1/6': '⅙', '5/6': '⅚', '1/8': '⅛', '3/8': '⅜', '5/8': '⅝', '7/8': '⅞' };
const NICE = [[1 / 8, '⅛'], [1 / 6, '⅙'], [1 / 4, '¼'], [1 / 3, '⅓'], [3 / 8, '⅜'], [1 / 2, '½'], [5 / 8, '⅝'], [2 / 3, '⅔'], [3 / 4, '¾'], [5 / 6, '⅚'], [7 / 8, '⅞']];
const UNIT_AFTER = /^\s*(?:cups?|c|tbsps?|tbs|tablespoons?|tsps?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|litres?|quarts?|qt|pints?|pt|gallons?|sticks?|cloves?|cans?|packages?|pkgs?|pinch(?:es)?|dash(?:es)?|slices?|pieces?|heads?|sprigs?|stalks?|bunch(?:es)?|jars?|bottles?)(?![A-Za-z])/i;
const NEAR = 0.012;

/** A decimal (as a number) as whole + fraction character, or null when it is not close to a common fraction. */
export function decimalToFraction(v) {
  if (!Number.isFinite(v) || v < 0 || v >= 100) return null;
  const w = Math.floor(v), f = v - w;
  if (f < NEAR) return String(w);
  if (f > 1 - NEAR) return String(w + 1);
  for (const [x, g] of NICE) if (Math.abs(f - x) < NEAR) return (w ? String(w) : '') + g;
  return null;
}

const MISREAD_ONE_UNITS = 'cups?|tablespoons?|teaspoons?|tbsp|tbs|tsp|pounds?|lbs?|lb|ounces?|oz|cloves?|cans?|sticks?|pinch(?:es)?|dash(?:es)?|large|medium|small|slices?|packages?|pkgs?|quarts?|pints?|gallons?|grams?|kg|ml|liters?|litres?|heads?|bunch(?:es)?|stalks?|sprigs?|whole|egg|eggs';
// an upright line before a fraction is more often the frame around the ingredients: only "| 1/2 cups" (cups, not cup) says one and a half
const MISREAD_ONE = new RegExp(`^(\\s*[-–•*·]?\\s*)(?:[Il](?=\\s+(?:${MISREAD_ONE_UNITS})\\b|\\s*[¼½¾⅐-⅞]|\\s+\\d+/\\d+|\\s?[/⁄]\\s?\\d|\\s?[-–]\\s?\\d)|[|!](?=\\s+(?:${MISREAD_ONE_UNITS})\\b|\\s*(?:[¼½¾⅐-⅞]|\\d+/\\d+)\\s+(?:cups|tablespoons|teaspoons|pounds|ounces|sticks|cans|quarts|pints)\\b))`, 'i');
const LONE_L = /^(\s*[-–•*·]?\s*)l(?=\s+\p{L})/u;   // "l onion": no word is a small l
const TEN = /^(\s*[-–•*·]?\s*)[Il|][0O](?=\s)/;      // "l0 oz"; but "l2 oz" can be twelve, or a frame before a two, and stays for the person to see
/** A printed or scanned "1" is often read as the letter I, l or |. At the start of a line, before a measuring unit or a fraction, that can only be a 1. The line stays as long as it was. */
export function fixMisreadOne(text) { return String(text ?? '').replace(MISREAD_ONE, (m, lead) => `${lead}1`).replace(LONE_L, (m, lead) => `${lead}1`).replace(TEN, (m, lead) => `${lead}10`); }

const LOST_LINE = /^\s*[-–•*·]?\s*([1-9]\s?)?(1[2348]|23|3[48]|58|78)\s+(cups?|c|teaspoons?|tablespoons?|tsps?|tbsps?|tbs|t|lbs?|pounds?|sticks?)\b(?![-'’])\.?/i;
const HOLDS_CUPS = /\b(?:pans?|tins?|mou?lds?|makers?|processors?|cookers?|trays?|jars?|bundt)\b/i;
const HEAVY = /\b(?:turkeys?|hams?|briskets?|goose|roasts?|ribs?|shoulders?|legs?|butts?|pigs?|lambs?|salmon|watermelons?|pumpkins?|bags?|sacks?|box|boxes)\b/i;
const FAT = /\b(?:butter|margarine|ghee|shortening)\b/i;
/** "1/2 teaspoon" that lost the line of its fraction reads "12 teaspoon". What such an amount may mean ("½ teaspoon"), or null when it can stand as it is:
 *  "12 cups", "12 tbsp butter", a 14 lb turkey, a 12 cup mold. Nothing is changed; the person is asked (validator.js). Both apps use the same examples: tests/fixtures/lostline.json. */
export function lostLine(text) {
  const s = String(text ?? ''), m = LOST_LINE.exec(s); if (!m) return null; const [all, whole = '', digits, unit] = m, u = unit.toLowerCase(), rest = s.slice(all.length);
  const fits = u[0] === 'c' ? HOLDS_CUPS : u[0] === 'l' || u[0] === 'p' ? HEAVY : !whole && (u.startsWith('tb') || unit === 'T') ? FAT : null;
  if ((!whole && u.endsWith('s') && u !== 'tbs') || fits?.test(rest)) return null;
  return `${whole.trim()}${SLASH_GLYPH[`${digits[0]}/${digits[1]}`]} ${unit}`;
}

export function tidyAmounts(text) {
  let s = fixMisreadOne(String(text ?? '').replace(/(?<=\d)\s?[⁄∕]\s?(?=\d)/g, '/'));
  if (!/[\d¼½¾⅐-⅞]/.test(s)) return s;
  // 1 1/2 and 1-1/2 -> 1½
  s = s.replace(/(?<![\d.,/])(\d+)(?:\s+|-)(\d{1,2})\/(\d{1,2})(?![\d/])/g, (m, w, n, d) => (SLASH_GLYPH[`${n}/${d}`] ? w + SLASH_GLYPH[`${n}/${d}`] : m));
  // 3/4 -> ¾
  s = s.replace(/(?<![\d.,/])(\d{1,2})\/(\d{1,2})(?![\d/])/g, (m, n, d) => SLASH_GLYPH[`${n}/${d}`] || m);
  // 1 ½ -> 1½ (tight)
  s = s.replace(/(\d)[   ]+([¼½¾⅐-⅞])/g, '$1$2');
  // 0.33333334326744 cup -> ⅓ cup (only where it is an amount)
  s = s.replace(/(?<![\d.,/$])(\d*)\.(\d+)(?![\d/])/g, (m, whole, dec, offset, str) => {
    const after = str.slice(offset + m.length), before = str.slice(0, offset);
    const atStart = /^[\s\-–•*·]*$/.test(before) && !/^\s*[°%]/.test(after);
    const inRange = /\d\s*(?:-|–|to)\s*$/.test(before) || /^\s*(?:-|–|to)\s*\d/.test(after);
    if (!(atStart || inRange || UNIT_AFTER.test(after))) return m;
    const out = decimalToFraction(parseFloat(`${whole || 0}.${dec}`));
    return out == null ? m : out;
  });
  return s;
}
