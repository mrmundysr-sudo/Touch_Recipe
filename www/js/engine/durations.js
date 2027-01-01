// Port of core/importer/Durations.kt.
const num = (s) => parseFloat(String(s).replace(',', '.'));

export function toMinutes(raw) {
  const s = (raw ?? '').trim();
  if (!s) return null;
  const iso = /^P(?:(\d+(?:[.,]\d+)?)W)?(?:(\d+(?:[.,]\d+)?)D)?(?:T(?:(\d+(?:[.,]\d+)?)H)?(?:(\d+(?:[.,]\d+)?)M)?(?:(\d+(?:[.,]\d+)?)S)?)?$/i.exec(s);
  if (iso && s.length > 1) {
    const g = (i) => (iso[i] ? num(iso[i]) : 0);
    const minutes = g(1) * 7 * 24 * 60 + g(2) * 24 * 60 + g(3) * 60 + g(4) + g(5) / 60;
    return minutes > 0 ? Math.max(1, Math.round(minutes)) : null;
  }
  return looseMinutes(s);
}

// the amounts people write before "hours" and "minutes": "1 1/2", "1-1/2", "1½", "3/4", "½", "1:30", "1.5", "90"
const GLYPH = { '¼': 0.25, '½': 0.5, '¾': 0.75, '⅐': 1 / 7, '⅑': 1 / 9, '⅒': 0.1, '⅓': 1 / 3, '⅔': 2 / 3, '⅕': 0.2, '⅖': 0.4, '⅗': 0.6, '⅘': 0.8, '⅙': 1 / 6, '⅚': 5 / 6, '⅛': 0.125, '⅜': 0.375, '⅝': 0.625, '⅞': 0.875 };
const AMT = '(\\d+:[0-5]\\d|\\d+(?:(?:\\s+|-)\\d+[/⁄]\\d+|\\s*[¼½¾⅐-⅞])|\\d+[/⁄]\\d+|[¼½¾⅐-⅞]|\\d+(?:[.,]\\d+)?)';
/** "3/4" is a fraction, "11/2" is "1 1/2" whose gap got lost on the way, and "10/15" a choice, of which the longer one counts. */
const over = (a, b) => { const n = Number(a), d = Number(b), last = Number(a.slice(-1)); return d >= 2 && d <= 4 && last > 0 && last < d ? (a.length > 1 ? Number(a.slice(0, -1)) : 0) + last / d : Math.max(n, d); };
const amount = (t) => {
  const s = String(t).trim();
  let m = /^(\d+):(\d\d)$/.exec(s); if (m) return Number(m[1]) + Number(m[2]) / 60;
  m = /^(\d+)(?:\s+|-)(\d+)[/⁄](\d+)$/.exec(s); if (m) return Number(m[1]) + (Number(m[3]) ? Number(m[2]) / Number(m[3]) : 0);
  m = /^(\d+)[/⁄](\d+)$/.exec(s); if (m) return over(m[1], m[2]);
  m = /^(\d+)\s*([¼½¾⅐-⅞])$/.exec(s); if (m) return Number(m[1]) + GLYPH[m[2]];
  if (GLYPH[s]) return GLYPH[s];
  return num(s);
};

const TIME = new RegExp(`${AMT}\\s*(days?|d|hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)(?!\\p{L})`, 'giu');
/**
 * How many minutes a text means: "1 1/2 hours" 90, "1 hr 15 min" 75, "1h30" 90. Of a range or a choice the longer one counts ("45 min to 1 hour" 60,
 * "3 hours on high or 6 hours on low" 360); everything else in the text is added up ("1 hour plus 2 hours chilling" 180).
 */
export function looseMinutes(s) {
  const sums = []; let end = 0;
  for (const m of s.matchAll(TIME)) {
    const v = amount(m[1]), u = m[2].toLowerCase(), between = s.slice(end, m.index);
    let minutes = u.startsWith('d') ? v * 1440 : u.startsWith('h') ? v * 60 : u.startsWith('m') ? v : v / 60;
    end = m.index + m[0].length;
    const rest = u.startsWith('h') ? /^\.?\s*([0-5]?\d)\s*(?=$|[(),;|])/.exec(s.slice(end)) : null;   // "1 hr 30"
    if (rest) { minutes += Number(rest[1]); end += rest[0].length; }
    const choice = /\bor\b|\s\/\s/i.test(between), range = /^\.?\s*(?:to|-|–|—)\s*$/i.test(between);
    if (!sums.length || choice || range) sums.push({ minutes, choice }); else sums[sums.length - 1].minutes += minutes;
  }
  if (!sums.length) { const plain = /^\d{1,6}$/.exec(s.trim()); return plain ? parseInt(plain[0], 10) : null; }
  const total = sums.reduce((a, b) => (b.choice || b.minutes >= a ? Math.max(a, b.minutes) : a + b.minutes), 0);
  return total > 0 ? Math.max(1, Math.round(total)) : null;
}

export function timerSeconds(direction) {
  const m = new RegExp(`${AMT}(?:\\s*(?:-|–|to|or)\\s*${AMT})?\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\\b`, 'i').exec(direction);
  if (!m) return null;
  const v = amount(m[1]);
  const u = m[3].toLowerCase();
  const seconds = u.startsWith('h') ? v * 3600 : u.startsWith('m') ? v * 60 : v;
  const r = Math.round(seconds);
  return r >= 5 && r <= 24 * 3600 ? r : null;
}

const DURATION_WORDS = /\b(prep(aration)?|cook(ing)?|total|ready in|active|inactive|bake|baking|chill(ing)?|rest(ing)?|time|takes?|about|approx(imately)?|only|just|and|or|to|hours?|hrs?|minutes?|mins?)\b/gi;
const DURATION_AMOUNTS = new RegExp(`\\bPT?[0-9WDHMS.,]+\\b|${AMT}\\s*(?:hours?|hrs?|h|minutes?|mins?|m|days?|d|seconds?|secs?|s)(?!\\p{L})\\.?|\\d+\\s*/\\s*\\d+|[¼½¾⅐-⅞]|\\d+`, 'giu');
/** A "description" that is only a time ("20 Mins", "Total Time: 1 hr 5 mins", "PT20M"): the Prep / Cook / Total tiles already show times, so it is not a description. */
export function isOnlyDuration(text) {
  const s = String(text ?? '').trim(); if (!s || !/\d/.test(s)) return false;
  return !/[\p{L}\p{N}]/u.test(s.replace(DURATION_WORDS, ' ').replace(DURATION_AMOUNTS, ' '));
}
/** `text` unless it is only a duration. */
export const descriptionOrBlank = (text) => (text && !isOnlyDuration(text) ? text : '');
