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

export function looseMinutes(s) {
  let total = 0, found = false;
  for (const m of s.matchAll(/(\d+(?:[.,]\d+)?)\s*(days?|d|hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b/gi)) {
    const v = num(m[1]);
    const u = m[2].toLowerCase();
    total += u.startsWith('d') ? v * 1440 : u.startsWith('h') ? v * 60 : u.startsWith('m') ? v : v / 60;
    found = true;
  }
  if (!found) { const plain = /^\d+$/.exec(s.trim()); return plain ? parseInt(plain[0], 10) : null; }
  return total > 0 ? Math.max(1, Math.round(total)) : null;
}

// "1 1/2", "1½", "½", "1.5" all count
const GLYPH = { '¼': 0.25, '½': 0.5, '¾': 0.75, '⅐': 1 / 7, '⅑': 1 / 9, '⅒': 0.1, '⅓': 1 / 3, '⅔': 2 / 3, '⅕': 0.2, '⅖': 0.4, '⅗': 0.6, '⅘': 0.8, '⅙': 1 / 6, '⅚': 5 / 6, '⅛': 0.125, '⅜': 0.375, '⅝': 0.625, '⅞': 0.875 };
const AMT = '(\\d+(?:[.,]\\d+)?(?:\\s+\\d+\\/\\d+|\\s*[¼½¾⅐-⅞])?|\\d+\\/\\d+|[¼½¾⅐-⅞])';
const amount = (t) => {
  const s = String(t).trim();
  let m = /^(\d+(?:[.,]\d+)?)\s+(\d+)\/(\d+)$/.exec(s); if (m) return num(m[1]) + Number(m[2]) / Number(m[3]);
  m = /^(\d+)\/(\d+)$/.exec(s); if (m) return Number(m[1]) / Number(m[2]);
  m = /^(\d+(?:[.,]\d+)?)\s*([¼½¾⅐-⅞])$/.exec(s); if (m) return num(m[1]) + GLYPH[m[2]];
  if (GLYPH[s]) return GLYPH[s];
  return num(s);
};

export function timerSeconds(direction) {
  const m = new RegExp(`${AMT}(?:\\s*(?:-|–|to|or)\\s*${AMT})?\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\\b`, 'i').exec(direction);
  if (!m) return null;
  const v = amount(m[1]);
  const u = m[3].toLowerCase();
  const seconds = u.startsWith('h') ? v * 3600 : u.startsWith('m') ? v * 60 : v;
  const r = Math.round(seconds);
  return r >= 5 && r <= 24 * 3600 ? r : null;
}

const DURATION_WORDS = /\b(prep(aration)?|cook(ing)?|total|ready in|active|inactive|bake|baking|chill(ing)?|rest(ing)?|time|takes?|about|approx(imately)?|only|just|and|or|to)\b/gi;
const DURATION_AMOUNTS = /(?:\bPT?[0-9WDHMS.,]+\b|(?:\d+(?:[.,]\d+)?\s*[¼½¾⅓⅔⅛]?|[¼½¾⅓⅔⅛])\s*(?:hours?|hrs?|h|minutes?|mins?|m|days?|d|seconds?|secs?|s)\b\.?|\d+\s*\/\s*\d+|[¼½¾⅓⅔⅛]|\d+)/gi;
/** A "description" that is only a time ("20 Mins", "Total Time: 1 hr 5 mins", "PT20M"): the Prep / Cook / Total tiles already show times, so it is not a description. */
export function isOnlyDuration(text) {
  const s = String(text ?? '').trim(); if (!s || !/\d/.test(s)) return false;
  return !/[\p{L}\p{N}]/u.test(s.replace(DURATION_WORDS, ' ').replace(DURATION_AMOUNTS, ' '));
}
/** `text` unless it is only a duration. */
export const descriptionOrBlank = (text) => (text && !isOnlyDuration(text) ? text : '');
