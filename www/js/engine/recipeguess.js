// Screen-recording import: the app's first opinion of where the recipe is. Lines inside the guess get a black bubble; everything
// else is left as the original picture. The person's swipe is the final word: this guess only decides what is drawn first.
// Pure logic: no DOM.
import { ingredientLike } from './pagescan.js';
import { looksLikeIngredient, continues } from './textparser.js';
import { guessCategory } from './livesel.js';

const HEADING = /^\W*(ingredients?|directions?|instructions?|method|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|(?:(?:recipe|cook|chef|baker|baking|cooking|kitchen|serving|storage|family|my|our|grandma|mom)(?:.?s)?\s+)?(?:notes?|tips?)|variations?|substitutions?|storage|make[- ]ahead|steps?)\W*$/i;
// "Prep time 10 min", "Serves 4", "Ready in 20 minutes": time and servings. "Cook the rice for 15 minutes." and "Serve with rice." are steps
const HOW_MANY = '(?:(?:about|approx(?:imately|\\.)?|around|up to|at least)\\s*)?(?:[\\d¼½¾⅐-⅞]|(?:one|two|three|four|five|six|seven|eight|nine|ten|twelve|half)\\b|an?\\s+(?:dozen|crowd|few)\\b)';
const META = new RegExp(`^\\W*(?:(?:active|inactive|hands[- ]on|prep(?:aration)?|cook(?:ing)?|bak(?:e|ing)|total|rest(?:ing)?|chill(?:ing)?|rising|marinating)\\s+time\\b|ready\\s+in\\s+${HOW_MANY}|(?:serves|servings?|yields?|makes)\\s*(?::|${HOW_MANY})|servings?\\W*$)`, 'i');
const TIME_LABEL = /^\W*(?:prep(?:aration)?|cook(?:ing)?|bake|chill|rest|total|time|oven|temp(?:erature)?)\s*:/i;
const TIME_UNIT = /minutes?|mins?\b|hours?|hrs?\b|[°º]|degrees?|serve|serving|\b(?:prep|cook|bake|total|oven)\b/i;
const TIME_TALK = /\b(?:prep|cook|bake|total|rest|chill|oven|temperature|temp|time|at|for|about|to|or|and|serves?|servings?|people|minutes?|mins?|hours?|hrs?|h|m|days?|degrees?|fahrenheit|celsius|f|c)\b/g;
/** "Prep 5 min", "350 degrees, 10 minutes": nothing but times, or a label in front of them. Among the steps it is part of a step. */
export function onlyTimes(t) {
  if (TIME_LABEL.test(t)) return true;
  return /\d/.test(t) && TIME_UNIT.test(t) && !/[.!]$/.test(t) && !/\p{L}/u.test(t.toLowerCase().replace(/[\d°º]+/g, ' ').replace(TIME_TALK, ''));
}
const JUNK = /(https?:\/\/|www\.|\.com\b|#\w|(^|\s)@\w|\bfollow\b|\bsubscribe\b|\bsponsored\b|\badd to cart\b|\bshop now\b|see more|view all|\bcomments?\b|\bshares?\b|\d+(\.\d+)?\s?[km]?\s+(likes|views)\b|\b\d+\s?(h|m|d|w|hr|min|mins|hours?|days?|weeks?)\s+ago\b|^\W*(like|reply|send|share|save)\W*$)/i;
const NUMBERED = /^\W*(?:step\s*)?\d{1,2}(?:\s*[.):](?!\d)|\s*-\s+(?!\d)|\s+-(?!\s*\d))\s*\S/i;   // not "3-4 lb", "1.5 cups" or "2-inch"
const VERBS = ['add', 'bake', 'beat', 'blend', 'boil', 'bring', 'broil', 'brown', 'chill', 'chop', 'combine', 'cook', 'cover', 'cream(?! (?:cheese|of))', 'cut', 'drain', 'drizzle', 'fold', 'fry', 'garnish', 'grate', 'grill', 'heat', 'knead', 'let', 'marinate', 'mash', 'melt', 'mix', 'place', 'pour', 'preheat', 'prep', 'put', 'reduce', 'remove', 'rest', 'roast', 'roll', 'saute', 'sauté', 'season', 'serve', 'set', 'simmer', 'slice', 'spread', 'sprinkle', 'stir', 'toss', 'top', 'transfer', 'turn', 'whisk', 'wash', 'dice', 'mince', 'rinse', 'spoon', 'layer', 'repeat', 'enjoy', 'arrange', 'assemble', 'brush', 'crush', 'discard', 'dissolve', 'divide', 'fill', 'flip', 'form', 'grease', 'halve', 'lay', 'lift', 'line', 'lower', 'pat(?! of)', 'peel(?! of)', 'press', 'rub', 'scoop', 'scrape', 'sear', 'shape', 'shred', 'sift', 'skim', 'soak', 'soften', 'squeeze', 'steam', 'strain', 'stuff', 'trim', 'tuck', 'warm(?! (?:water|milk))'];
const VERB_RE = new RegExp(`^\\W*(?:then\\s+)?(?:${VERBS.join('|')})\\b`, 'i');

export const isJunk = (t) => JUNK.test(t);

// ------------------------------------------------------------------------------------ the phone around the recipe
// A screenshot of another phone (or a browser or reader app) carries its own status bar, title bar, page counter and buttons. Those lines are never
// part of the recipe, so they are left out of the first guess. They stay on the page: the person can still select one.
const TOP_BAND = 0.10, BOTTOM_BAND = 0.88;
const CHROME_ANYWHERE = [/^\W*\d[\d,]*\s+of\s+[\d,]+\W*$/i, /^\W*page\s+\d+\s*\(\d+\s*\/\s*\d+\)\W*$/i, /^\W*pdf\s+reader\W*$/i, /^\W*chrome:\/\//i];
const CHROME_IN_BAND = [/^\W*\d{1,2}:\d{2}(\s?[ap]\.?m\.?)?\W*$/i, /^\W*\d{1,3}\s?%?\W*$/, /^\W*(lte|5g|4g|3g|wi-?fi|battery|no service)\W*$/i,
  /^\W*(share|favorite|flag|download|print|search|menu|back|close|done|bookmark|more|reader|pdf)\W*$/i, /\b(internet archive|archive\.org|google play|app store|safari|chrome)\b/i];
/** True for a line that belongs to the phone's own screen (status bar, app bars, page counters) and not to the recipe. box = { y, h } as fractions of the page. */
export function isDeviceChrome(text, box = null) {
  const t = String(text || '').trim();
  if (!t) return false;
  if (CHROME_ANYWHERE.some((r) => r.test(t))) return true;
  const inBand = !!box && (box.y < TOP_BAND || box.y + box.h > BOTTOM_BAND);
  return inBand && CHROME_IN_BAND.some((r) => r.test(t));
}

// ------------------------------------------------------------------------------------ title, credit, several recipes
const NUTRITION = /^\W*nutrition(al)?\s+(facts|information|info)\b/i;
// the times line of a recipe (not a nutrition row such as "Total Fat 18g 23%", which the general meta rule also matches)
const RECIPE_META = /^\W*(prep(aration)?( time)?|cook(ing)?( time)?|serves?|servings?|yields?|makes)\b/i;
const CREDIT_LEAD = /^\W*(recipe\s+)?(by|from|courtesy of|submitted by|contributed by|adapted from|source)\b[:\s]/i;
const cap = (w) => /^[A-Z][A-Za-z'’.-]*$/.test(w);
/** A short title-like line: a few words, no sentence ending. */
export const titleLike = (t) => { const s = String(t || '').trim(); return s.length >= 3 && s.length <= 60 && !/[.!?:;,]$/.test(s) && s.split(/\s+/).length <= 8; };
/**
 * A line under a recipe's title that credits a person ("Carmen & Bill Biddle", "by Anna Lee", "Recipe from Aunt May"): no digits, a few words, either a
 * lead word (by, from, ...) or only capitalised names. Meant to be asked of the line directly under a title; it ends up in Notes.
 */
export function looksLikeCredit(t) {
  const s = String(t || '').trim();
  if (!s || s.length > 60 || /\d/.test(s) || /[.!?]$/.test(s)) return false;
  if (CREDIT_LEAD.test(s)) return true;
  const w = s.split(/\s+/);
  return w.length >= 2 && w.length <= 6 && w.every((x) => cap(x) || /^(&|and|de|van|von|la|le)$/i.test(x));
}

/** "By Rose Miller", "Recipe from Aunt May": a credit that says so. */
const byline = (t) => CREDIT_LEAD.test(t) && looksLikeCredit(t);
/** "– Grandma Rose": who wrote the words above. */
const signed = (t) => /^[–—~-]\s*\p{Lu}/u.test(t) && looksLikeCredit(t.replace(/^[–—~-]\s*/, 'By '));

const COUNTED = /^\W*(?:\d{1,3}|one|two|three|four|five|six|seven)[\s-]+(?:(minutes?|mins?|hours?|ingredients?)|day|pan|pot|skillet|bowl|step|layer|way)\s+(\S+)/i;
/** "20-Minute Chicken", "3 Ingredient Shortbread", "One Pan Salmon": a number that counts no food. */
const countedName = (t) => { const m = COUNTED.exec(t); return !!m && (m[1] ? /^\P{L}*(?!(?:or|and|to|until|per|on|in|at|of|for|each|more|longer|total|rest|before|after|a|the)\b)\p{L}/iu.test(m[2]) && !/ing\b/i.test(m[2]) : /^\P{L}*\p{Lu}/u.test(m[2])); };
/** "Roast Chicken with Lemon", "One-Pot Lasagna": written the way a dish is named. */
const named = (t) => titleLike(t) && (!/\d/.test(t) || (countedName(t) && !/\d/.test(t.replace(/^\W*\d+/, '')))) && t.replace(/^\W*\d+[\s-]*/, '').split(/[\s-]+/).every((w, i) => /^\P{Ll}/u.test(w) || (i > 0 && /^(?:with|from|and|the|of|in|on|for|to|a|an|or|de|la|al|&)$/.test(w)));

/** A name that is longer than most: "Prosciutto, Apple, and Goat Cheese Salad with Fig Vinaigrette". */
const longName = (t) => t.length > 40 && t.length <= 110 && !/[.:;,]$/.test(t) && !/\d/.test(t.replace(/^\W*\d+/, '')) && (() => { const w = t.split(/[\s-]+/).filter((x) => /\p{L}/u.test(x)); return w.length <= 18 && w.filter((x) => /^\P{L}*\P{Ll}/u.test(x)).length >= w.length * 0.6; })();

export function lineKind(text) {
  const t = String(text || '').trim();
  if (!t) return 'blank';
  if (JUNK.test(t)) return 'junk';
  if (HEADING.test(t) && !/^\p{Ll}.*\.$/u.test(t)) return 'heading';   // "ingredients." is how a wrapped step ends
  if (META.test(t) && t.length <= 90) return 'meta';
  if (NUMBERED.test(t)) return 'step';
  if (onlyTimes(t)) return 'meta';
  if (VERB_RE.test(t) && t.length >= 18 && !named(t)) return 'step';
  if ((looksLikeIngredient(t) || ingredientLike(t)) && !countedName(t) && !(/^\W*(?:one|two|three|four|five|half)-/i.test(t) && named(t))) return 'ingredient';   // "Two-Cheese Baked Ziti" is a dish
  return 'other';
}

/** The usual size of the letters. Letters 1.35 times as large are meant to be seen first, like the name of a recipe. */
const usual = (hs) => { const v = hs.filter((h) => h > 0).sort((a, b) => a - b); return v.length ? v[v.length >> 1] : 0; };
const TALL = 1.35;
/** How tall the letters of a line are: its words say it better than the line, whose box grows when a page was photographed at a slant. */
export const letterSize = (l) => usual((l.words || []).map((w) => w.box?.h ?? 0)) || l.box?.h || 0;
/** Rows of one name: as tall as each other, and one right below the other. */
const alike = (a, b) => Math.abs(a - b) <= 0.25 * Math.max(a, b);

/**
 * Marks `line.bubbled` on every visible line of the document in place and returns { first, last, count }.
 * Recipe lines cluster: the biggest cluster of heading/ingredient/step lines (positives no more than `gap` lines apart) becomes the
 * recipe. The lines between its ends are bubbled (junk lines excluded). Its name comes with it, and what is written between the two: a credit,
 * a few sentences about the dish. So do its last words: a short closing step, and what stands under "Notes".
 */
export function guessRecipe(doc, { gap = 4, written = false } = {}) {
  const lines = [], pageOf = [];
  doc.frames.forEach((f, n) => { for (const l of f.lines) if (!l.hidden) { lines.push(l); pageOf.push(n); } });
  const words = lines.map((l) => String(l.text ?? '').trim()), kinds = lines.map((l) => (isDeviceChrome(l.text, l.box) ? 'junk' : lineKind(l.text)));
  const there = (i) => kinds[i] !== 'blank' && kinds[i] !== 'junk', rests = (i) => i > 0 && i < lines.length && continues(words[i - 1], words[i]);
  // how large the letters are; pasted words have only one size
  const tall = lines.map(letterSize), normal = written ? 0 : usual(tall.filter((h, i) => there(i))), size = (i) => (normal && tall[i] ? tall[i] / normal : 1), large = (i) => size(i) >= TALL;
  // one to three rows in large letters are a name, whatever their words: "3 Ingredient Shortbread". A whole list in large letters is a list
  for (let i = 0; i < lines.length; i++) {
    let j = i; while (j < lines.length && there(j) && large(j)) j++;
    if (j > i && j - i <= 3) for (let k = i; k < j; k++) if (kinds[k] === 'ingredient' || kinds[k] === 'step') kinds[k] = 'other';
    if (j > i) i = j;
  }
  // the rest of a wrapped step is no ingredient, whatever its words: "Handle it as little as you" and then "can!"
  for (let i = 0, cooking = false; i < lines.length; i++) {
    if (kinds[i] === 'ingredient' && cooking && rests(i)) kinds[i] = 'step';
    if (kinds[i] === 'step') cooking = true; else if (kinds[i] === 'ingredient' || kinds[i] === 'heading') cooking = false;
  }
  let lo = 0, hi = lines.length;                                                       // between which lines the recipe is looked for
  const other = (i) => i >= lo && i < hi && kinds[i] === 'other', who = (i) => byline(words[i]) || signed(words[i]);
  const prev = (i) => { for (let j = i - 1; j >= lo; j--) if (there(j)) return j; return -1; };
  /** A line that can be the name of a recipe, by its words or by its letters. */
  const short = (i) => other(i) && (titleLike(words[i]) || (written ? longName(words[i]) : large(i) && words[i].length <= 60 && !/[.:;]$/.test(words[i])));
  /** The first row of the name that ends in row i: a long name in large letters takes two or three. */
  const nameFrom = (i) => {
    let at = i; const above = (j) => other(j) && large(j) && words[j].length <= 60 && !/[.:;]$/.test(words[j]) && pageOf[j] === pageOf[j + 1] && alike(tall[j], tall[j + 1]) && lines[j + 1].box.y > lines[j].box.y && lines[j + 1].box.y - lines[j].box.y < 2.2 * lines[j + 1].box.h;
    while (i - at < 2 && large(at) && above(at - 1)) at--; return at;
  };
  /**
   * The row the name ends in, when the recipe's first sure line comes after row i; -1 when there is none. Mostly it is row i itself. But between the
   * two there can be a credit and a few sentences, whose last row can look like a name: then it is the line in large letters, or the one above
   * "By Rose Miller", and in a pasted text the first short one.
   */
  const nameAt = (i) => {
    const way = []; for (let j = i, said = 0; other(j) && way.length < (written ? 4 : 9) && said <= 500; j = prev(j)) { way.push(j); said += words[j].length; }
    if (!way.length) return -1;
    const big = way.find((j) => large(j) && short(j)); if (big !== undefined) return big;
    const up = prev(i), near = !short(i) ? -1 : short(up) && looksLikeCredit(words[i]) && !/\d/.test(words[up]) ? up : i;   // "Potato Salad", then "Carmen & Bill Biddle"
    if (near >= 0 && !who(near) && (size(near) >= 1.15 || named(words[near]))) return near;
    for (const j of way) { const over = prev(j); if (short(over) && !/^\p{Ll}/u.test(words[over]) && (byline(words[j]) || (signed(words[j]) && named(words[over])))) return over; }
    const first = written ? way.find((j) => short(j) && !who(j)) : undefined, top = way[way.length - 1];
    if (first !== undefined) return first;
    return written && near < 0 && prev(top) < 0 && !who(top) && words[top].length <= 110 && !/\.$/.test(words[top]) ? top : near;   // the very first line of a pasted text
  };
  // where each recipe on the picture starts: with its name, which is followed by its details (times, a credit and then ingredients, an Ingredients heading, or a run of ingredients)
  const next = (i, n) => { const out = []; for (let j = i + 1; j < lines.length && out.length < n; j++) if (there(j)) out.push(j); return out; };
  const starts = [], names = []; let stepSeen = true, over = null, open = 0;            // open: how many steps it takes to be sure that a list of ingredients is over; "Kosher Salt" in it starts nothing
  for (let i = 0; i < lines.length; i++) {
    const k0 = kinds[i], t = words[i];
    if (k0 === 'step') { stepSeen = true; open = NUMBERED.test(t) ? 0 : Math.max(0, open - 1); } else if (k0 === 'ingredient') open = Math.max(open, 1); else if (k0 === 'heading') open = sectionOf(t) === 'ingredients' ? 2 : sectionOf(t) ? 0 : open;
    const rest = over !== null && !large(i) && (/^\p{Ll}/u.test(t) || continues(over, t));   // "1 can beans," and then "drained and rinsed": no new recipe
    if (k0 !== 'junk') over = k0 === 'blank' ? null : t;
    if (open > 1 || rest || !stepSeen || !short(i) || (/\d/.test(t) && !large(i) && !countedName(t)) || NUTRITION.test(t)) continue;
    const n = next(i, 4); if (!n.length) continue;
    const k = n.map((j) => kinds[j]), credit = looksLikeCredit(words[n[0]]);
    const begins = (j) => (kinds[j] === 'meta' && RECIPE_META.test(words[j])) || (kinds[j] === 'heading' && sectionOf(words[j]) === 'ingredients');
    const ok = begins(n[0]) || (credit && n.length > 1 && begins(n[1])) || (!open && ((credit && ['ingredient', 'heading', 'meta'].includes(k[1])) || k.filter((x) => x === 'ingredient').length >= 3));
    const end = !ok ? -1 : !who(i) && (large(i) || (named(t) && !next(i - 10, 10).some((j) => j < i && other(j) && large(j)))) ? i : nameAt(i); if (end < 0 || who(end)) continue;                   // "By Rose Miller" alone is no name
    const at = nameFrom(end); starts.push(at); names.push(words.slice(at, end + 1).join(' ')); stepSeen = false;
  }
  // a nutrition block belongs to the recipe before it, not to the recipe: it and the amounts under it are left out
  for (let i = 0; i < lines.length; i++) {
    if (!NUTRITION.test(String(lines[i].text || ''))) continue;
    const end = starts.find((x) => x > i) ?? lines.length;
    for (let j = i; j < end; j++) kinds[j] = 'junk';
  }
  for (const l of lines) l.bubbled = false;
  // with several recipes on the picture the first one is the guess; the others are left for the person to box
  if (starts.length) lo = starts[0]; if (starts.length >= 2) hi = starts[1];              // lines above the first name are the end of an earlier recipe
  const told = () => { const out = []; kinds.forEach((k, i) => { if (i >= lo && i < hi && (k === 'heading' || k === 'ingredient' || k === 'step' || k === 'meta')) out.push(i); }); return out; };
  let pos = told();
  // pages of a cookbook often look like several recipes (side notes, a how-to page): when the first one's lines hold nothing, look at everything
  if (!pos.length && doc.noOverlap) { lo = 0; hi = lines.length; pos = told(); }
  const extra = { recipes: Math.max(1, starts.length), starts: starts.map((i, n) => ({ index: i, title: names[n] })) };
  if (!pos.length) return { first: -1, last: -1, count: 0, ...extra };
  const clusters = [[pos[0]]];
  for (let p = 1; p < pos.length; p++) {
    const c = clusters[clusters.length - 1];
    // junk between two lines does not count toward the distance: it is just in the way
    let between = 0; const steps = kinds[c[c.length - 1]] === 'step' && kinds[pos[p]] === 'step';
    for (let i = c[c.length - 1] + 1; i < pos[p]; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank' && !(steps && rests(i))) between++;   // between two steps the rest of a wrapped line is no line of its own
    if (between <= gap) c.push(pos[p]); else clusters.push([pos[p]]);
  }
  const best = clusters.reduce((a, b) => (b.length > a.length ? b : a), clusters[0]);
  // photos of several pages (a recipe over two pages of a cookbook, the steps on the later one): every real cluster counts, not only the biggest
  const many = doc.noOverlap && new Set(pageOf).size > 1 ? clusters.filter((c) => c !== best && c.length >= Math.max(3, best.length / 3)) : [];
  let first = many.length && many[0][0] < best[0] ? many[0][0] : best[0]; let last = best[best.length - 1];
  const far = (i, j) => normal > 0 && pageOf[i] === pageOf[j] && lines[j].box.y - lines[i].box.y > 4 * normal;   // on a picture, empty paper instead of an empty line
  // the last words: the rest of a wrapped line, then short closing steps ("Chill overnight.") and sentences ("Once it is completely cooked, yummy lobster is ready to serve.")
  const end = last; let whole = words[last]; if (kinds[last] !== 'heading') while (other(last + 1) && rests(last + 1)) whole += ` ${words[++last]}`;
  const step = kinds[end] === 'step' || (kinds[end] === 'ingredient' && !plainAmount(whole) && [1, 2, 3].some((n) => kinds[end - n] === 'step'));   // "Pour into a buttered", "4x8-inch pan."
  for (let j = last + 1, n = 0; step && n < 8; n++) {
    if (kinds[j] === 'blank') j++;
    if (!other(j) || far(last, j)) break;
    let k = j, t = words[j]; while (k - j < 5 && other(k + 1) && rests(k + 1)) t += ` ${words[++k]}`;
    if (!NOTE_LINE.test(t) && !(/[.!?]$/.test(t) && (t.length >= 25 || VERB_RE.test(t) || /^\W*(?:don.?t|never|always)\b/i.test(t) || t.split(/\s+/).length >= 3))) break;
    last = k; j = k + 1;
  }
  if (step && other(last + 1) && who(last + 1)) last++;                                 // "Submitted by Rose Miller"
  // what stands under "Notes" at the end, down to an empty line
  let under = last; while (under > first && !(kinds[under] === 'heading' && sectionOf(words[under]))) under--;
  if (kinds[under] === 'heading' && sectionOf(words[under]) === 'notes') {
    let j = last + 1, said = 0; if (last === under) while (j < hi && kinds[j] === 'blank') j++;
    for (let n = 0; n < 8 && other(j) && said + words[j].length <= 1000 && !(last !== under && (far(last, j) || (!written && pageOf[last] !== pageOf[j]))); n++, j++) { said += words[j].length; last = j; }
  }
  // the name above, and with it what is written between the two
  const name = nameAt(prev(first)); if (name >= 0) first = Math.max(lo, nameFrom(name));
  let count = 0;
  const mark = (from, to) => { for (let i = from; i <= to; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank' && !lines[i].bubbled) { lines[i].bubbled = true; count++; } };
  const head = many.length && many[0][0] < best[0] ? many[0] : best;                    // what is above the first cluster belongs to it
  mark(first, head === best ? last : head[head.length - 1]);
  if (head !== best) mark(best[0], last);
  for (const c of many) if (c !== head) mark(c[0], c[c.length - 1]);
  return { first, last: Math.max(last, ...many.map((c) => c[c.length - 1])), count, ...extra };
}

// ---------------------------------------------------------------------------------------------------- categories
// The review screens colour every kept word by what it is (title, notes, time, ingredients, steps). These rules give the app's own
// first answer, so a photo or PDF of a plain recipe arrives already sorted; the person fixes the rest with the box tool and picker.
/** Which part of the recipe a heading line starts ("Ingredients" → ingredients), or null for a sub-heading ("For the sauce"). */
const sectionOf = (t) => (/ingredient|what you.?ll need|you will need/i.test(t) ? 'ingredients' : /direction|instruction|method|preparation|procedure|steps?\b/i.test(t) ? 'steps' : /\b(notes?|tips?|variations?|substitutions?|storage|make[- ]ahead)\b/i.test(t) ? 'notes' : null);

const NOTE_LINE = /^\W*(?:notes?|tips?|variations?|storage|make[- ]ahead)\s*[:–—-]/i;
/** An amount and nothing that sounds like a sentence. The dot of "2 tbsp." ends no sentence. */
const plainAmount = (t) => !/[.!?]$/.test(t) || /\b(?:tbsps?|tsps?|oz|lbs?|pkgs?|pt|qt|doz|c|t)\.$/i.test(t);

/**
 * A category for each of the kept lines, in reading order (texts = the lines' text). A heading sets the section that follows it; the first
 * short line before anything else is the title; lines that read like a step or an ingredient say so, and the rest of a wrapped line stays with
 * its beginning. A line that is none of these stays in the section it is in. Without headings the first sentence after the ingredients
 * begins the steps, and what stands before the ingredients is a note. `sizes`: how tall the lines are on a picture (0 or none for pasted
 * text); a name in large letters can take two or three of them.
 */
export function catsForLines(texts, sizes = null) {
  let section = null, titled = false, flow = null, above = null, name = -1;
  const normal = sizes ? usual(sizes) : 0, large = (i) => normal > 0 && sizes[i] >= TALL * normal;
  /** Line i with the rest of it: "One hour later they are" and "ready." */
  const whole = (i) => { let t = String(texts[i] || '').trim(); for (let j = i + 1; j < texts.length && j <= i + 3 && continues(t, String(texts[j] || '').trim()); j++) t += ` ${String(texts[j]).trim()}`; return t; };
  const sort = (t, k, i) => {
    if (section === 'notes') return k === 'meta' && !onlyTimes(t) ? 'time' : 'notes';
    if (NOTE_LINE.test(t)) return 'notes';
    if (!titled && !section && !flow && ((large(i) && k !== 'meta' && t.length <= 60) || named(t) || longName(t))) { titled = true; return 'title'; }
    if (k === 'step') return 'steps';
    if (above && (above.cat === 'steps' || above.cat === 'ingredients') && continues(above.text, t)) return above.cat;
    if (k === 'other' && (byline(t) || signed(t))) return 'notes';
    if (above?.cat === 'time' && !/\p{L}/u.test(t.toLowerCase().replace(TIME_TALK, ''))) return 'time';   // "Prep 10 minutes, cook 40" and then "minutes"
    const cooking = section === 'steps' || (!section && flow === 'steps');
    if (k === 'meta') return cooking && onlyTimes(t) ? 'steps' : 'time';
    if (k === 'ingredient' && (!cooking || plainAmount(whole(i)))) return 'ingredients';
    if (section) return section;
    if (flow) return flow === 'ingredients' && (/[.!?]$/.test(t) || t.split(/\s+/).length >= 8) ? 'steps' : flow;
    if (!titled && ((t.length <= 70 && !/[.!?]$/.test(t)) || (i === 0 && t.length <= 110 && !/\.$/.test(t)))) { titled = true; return 'title'; }
    return 'notes';
  };
  return texts.map((text, i) => {
    const t = String(text || '').trim(), k = lineKind(t);
    if (name >= 0 && i - name <= 2 && k !== 'heading' && k !== 'meta' && k !== 'blank' && large(i) && alike(sizes[i], sizes[i - 1]) && t.length <= 60) return 'title'; else name = -1;   // a name in two rows
    if (k === 'heading' || k === 'blank') { const s = sectionOf(t); if (s) section = s; above = null; return section || flow || (k === 'blank' ? 'notes' : 'ingredients'); }
    const cat = sort(t, k, i); if (cat === 'steps' || cat === 'ingredients') flow = cat; above = { text: t, cat }; if (cat === 'title' && large(i)) name = i;
    return cat;
  });
}

/**
 * The best guess at what a box of lines is. boxLines = [{ text, h }] (h = the line's height as a fraction of its page); medianH is the
 * usual line height of the document (a heading is noticeably taller). Returns { id, confident }; when nothing stands out, the next
 * category in the default sequence after `previous` (Title first).
 */
export function guessBoxCategory(boxLines, previous = null, { medianH = 0 } = {}) {
  const n = boxLines.length;
  if (!n) return guessCategory([], previous);
  const texts = boxLines.map((l) => String(l.text || '').trim());
  const kinds = texts.map(lineKind);
  const frac = (k) => kinds.filter((x) => x === k).length / n;
  const wordCount = texts.join(' ').split(/\s+/).filter(Boolean).length;
  if (medianH && n <= 3 && wordCount <= 14 && boxLines.every((l) => l.h >= medianH * 1.35)) return { id: 'title', confident: true };
  if (frac('meta') >= 0.5) return { id: 'time', confident: true };
  const first = texts[0];
  if (kinds[0] === 'heading' && sectionOf(first)) return { id: sectionOf(first), confident: true };
  if (/^(notes?|tips?|chef'?s? notes?|storage|variations?|substitut\w+)\b/i.test(first)) return { id: 'notes', confident: true };
  if (frac('ingredient') >= 0.5) return { id: 'ingredients', confident: true };
  // wrapped lines of a long step read as "other": a step line plus its wraps still makes steps
  if (frac('step') > 0 && frac('ingredient') === 0 && (frac('step') + frac('other')) >= 0.8 && wordCount / n >= 5) return { id: 'steps', confident: true };
  if (frac('step') >= 0.4) return { id: 'steps', confident: true };
  return guessCategory(texts.flatMap((t, i) => t.split(/\s+/).filter(Boolean).map((w) => ({ id: `${i}`, text: w, order: i, blk: i, head: false }))), previous);
}
