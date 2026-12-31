// Port of core/search/SearchWords.kt. What a search compares. Nobody types accents, and a phone's keyboard writes ’ where a website has ':
// "grandmas creme brulee" has to find "Grandma’s Crème Brûlée". tests/fixtures/search.json is asked of both apps.
const OTHER = { œ: 'oe', æ: 'ae', ß: 'ss', ø: 'o', ł: 'l', đ: 'd', ı: 'i', '\u00a0': ' ', '\u2009': ' ', '\u202f': ' ', '‐': '-', '‑': '-', '–': '-', '—': '-' };

/** Small letters without accents, vowel points or apostrophes. */
export function plain(text) {
  const low = (text ?? '').toLowerCase();
  if (!/[^\x00-\x7f]|['`]/.test(low)) return low;
  return low.normalize('NFD').replace(/['`’‘ʼ´′\u0300-\u036f\u0591-\u05c7\u064b-\u065f]/g, '').replace(/[œæßøłđı\u00a0\u2009\u202f‐‑–—]/g, (c) => OTHER[c]);
}

/** What was asked for, word by word. "Mac & cheese," asks for two words, not for a sign and a comma. */
export function wordsOf(query) {
  const all = plain(query).split(/\s+/).filter(Boolean), kept = all.map((w) => w.replace(/^[^\p{L}\p{Nd}]+|[^\p{L}\p{Nd}]+$/gu, '')).filter((w) => w && w !== 'and');
  return kept.length ? kept : all;
}

/** Every word has to be somewhere in `text`, which is plain already. "Berries" also finds a berry, and "berry" the berries. */
export const allIn = (text, words) => words.every((w) => inside(text, w));

function inside(text, word) {
  if (text.includes(word)) return true;
  if (word.length > 3 && /[^aeiou]y$/.test(word) && text.includes(word.slice(0, -1) + 'ies')) return true;
  if (word.length < 4 || !/[^s]s$/.test(word)) return false;
  // one of many, but only as a word of its own: "peas" is a pea, never a peach
  return whole(text, word.slice(0, -1)) || (word.endsWith('es') && whole(text, word.slice(0, -2))) || (word.endsWith('ies') && whole(text, word.slice(0, -3) + 'y'));
}

const letter = (c) => c !== undefined && /\p{L}/u.test(c);
function whole(text, word) {
  for (let i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + 1)) if (!letter(text[i - 1]) && !letter(text[i + word.length])) return true;
  return false;
}
