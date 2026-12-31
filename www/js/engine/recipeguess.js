// Screen-recording import: the app's first opinion of where the recipe is. Lines inside the guess get a black bubble; everything
// else is left as the original picture. The person's swipe is the final word: this guess only decides what is drawn first.
// Pure logic: no DOM.
import { ingredientLike } from './pagescan.js';
import { looksLikeIngredient, continues } from './textparser.js';
import { guessCategory } from './livesel.js';

const HEADING = /^\W*(ingredients?|directions?|instructions?|method|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|notes?|tips?|steps?)\W*$/i;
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

/** "Roast Chicken with Lemon", "One-Pot Lasagna": written the way a dish is named. */
const named = (t) => titleLike(t) && !/\d/.test(t) && t.split(/[\s-]+/).every((w, i) => /^\P{Ll}/u.test(w) || (i > 0 && /^(?:with|from|and|the|of|in|on|for|to|a|an|or|de|la|al|&)$/.test(w)));

export function lineKind(text) {
  const t = String(text || '').trim();
  if (!t) return 'blank';
  if (JUNK.test(t)) return 'junk';
  if (HEADING.test(t)) return 'heading';
  if (META.test(t) && t.length <= 90) return 'meta';
  if (NUMBERED.test(t)) return 'step';
  if (onlyTimes(t)) return 'meta';
  if (VERB_RE.test(t) && t.length >= 18 && !named(t)) return 'step';
  if ((looksLikeIngredient(t) || ingredientLike(t)) && !(/^\W*(?:one|two|three|four|five|half)-/i.test(t) && named(t))) return 'ingredient';   // "Two-Cheese Baked Ziti" is a dish
  return 'other';
}

/**
 * Marks `line.bubbled` on every visible line of the document in place and returns { first, last, count }.
 * Recipe lines cluster: the biggest cluster of heading/ingredient/step lines (positives no more than `gap` lines apart) becomes the
 * recipe. The lines between its ends are bubbled (junk lines excluded); one short title-like line just above it is bubbled too.
 */
export function guessRecipe(doc, { gap = 4, written = false } = {}) {
  const lines = [], pageOf = [];
  doc.frames.forEach((f, n) => { for (const l of f.lines) if (!l.hidden) { lines.push(l); pageOf.push(n); } });
  const kinds = lines.map((l) => (isDeviceChrome(l.text, l.box) ? 'junk' : lineKind(l.text)));
  // where each recipe on the picture starts: a title-like line that is followed by its details (times, a credit and then ingredients, an Ingredients heading, or a run of ingredients)
  const next = (i, n) => { const out = []; for (let j = i + 1; j < lines.length && out.length < n; j++) if (kinds[j] !== 'blank' && kinds[j] !== 'junk') out.push(j); return out; };
  const starts = []; let stepSeen = true;
  for (let i = 0; i < lines.length; i++) {
    if (kinds[i] === 'step') stepSeen = true;
    if (kinds[i] !== 'other' || !titleLike(lines[i].text) || /\d/.test(lines[i].text) || NUTRITION.test(String(lines[i].text)) || !stepSeen) continue;
    const n = next(i, 4); if (!n.length) continue;
    const k = n.map((j) => kinds[j]);
    const credit = looksLikeCredit(lines[n[0]].text);
    const ok = (k[0] === 'meta' && RECIPE_META.test(String(lines[n[0]].text))) || (k[0] === 'heading' && /ingredient/i.test(lines[n[0]].text)) || (credit && (k[1] === 'ingredient' || k[1] === 'heading' || k[1] === 'meta')) || k.filter((x) => x === 'ingredient').length >= 3;
    if (ok) { starts.push(i); stepSeen = false; }
  }
  // a nutrition block belongs to the recipe before it, not to the recipe: it and the amounts under it are left out
  for (let i = 0; i < lines.length; i++) {
    if (!NUTRITION.test(String(lines[i].text || ''))) continue;
    const end = starts.find((x) => x > i) ?? lines.length;
    for (let j = i; j < end; j++) kinds[j] = 'junk';
  }
  for (const l of lines) l.bubbled = false;
  // with several recipes on the picture the first one is the guess; the others are left for the person to box
  let lo = starts.length ? starts[0] : 0, hi = starts.length >= 2 ? starts[1] : lines.length;   // lines above the first title are the end of an earlier recipe
  const told = () => { const out = []; kinds.forEach((k, i) => { if (i >= lo && i < hi && (k === 'heading' || k === 'ingredient' || k === 'step' || k === 'meta')) out.push(i); }); return out; };
  let pos = told();
  // pages of a cookbook often look like several recipes (side notes, a how-to page): when the first one's lines hold nothing, look at everything
  if (!pos.length && doc.noOverlap) { lo = 0; hi = lines.length; pos = told(); }
  const extra = { recipes: Math.max(1, starts.length), starts: starts.map((i) => ({ index: i, title: String(lines[i].text || '').trim() })) };
  if (!pos.length) return { first: -1, last: -1, count: 0, ...extra };
  const clusters = [[pos[0]]];
  for (let p = 1; p < pos.length; p++) {
    const c = clusters[clusters.length - 1];
    // junk between two lines does not count toward the distance: it is just in the way
    let between = 0; for (let i = c[c.length - 1] + 1; i < pos[p]; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank') between++;
    if (between <= gap) c.push(pos[p]); else clusters.push([pos[p]]);
  }
  const best = clusters.reduce((a, b) => (b.length > a.length ? b : a), clusters[0]);
  // photos of several pages (a recipe over two pages of a cookbook, the steps on the later one): every real cluster counts, not only the biggest
  const many = doc.noOverlap && new Set(pageOf).size > 1 ? clusters.filter((c) => c !== best && c.length >= Math.max(3, best.length / 3)) : [];
  let first = many.length && many[0][0] < best[0] ? many[0][0] : best[0]; let last = best[best.length - 1];
  // a closing sentence that does not start with a cooking verb ("Once it is completely cooked, yummy lobster is ready to serve.") is still the last step
  if (kinds[last] === 'step') for (let j = last + 1; j < hi && j <= last + 2 && kinds[j] === 'other'; j++) { const t = String(lines[j].text || '').trim(); if (t.length >= 25 && /[.!?]$/.test(t)) last = j; else break; }
  // the title just above (and a credit line under it) come with the recipe
  const prev = (i) => { for (let j = i - 1; j >= lo; j--) if (kinds[j] !== 'blank' && kinds[j] !== 'junk') return j; return -1; };
  const a1 = prev(first);
  if (a1 >= 0 && kinds[a1] === 'other' && titleLike(lines[a1].text)) {
    const a2 = prev(a1);
    first = (a2 >= 0 && kinds[a2] === 'other' && titleLike(lines[a2].text) && looksLikeCredit(lines[a1].text)) ? a2 : a1;
  } else if (written && a1 >= 0) {
    // "Tomato Soup", then "This soup reminds me of rainy days at the lake.", then "Serves 4": the way families pass recipes on
    let j = a1, said = 0, sentences = 0;
    while (j >= 0 && kinds[j] === 'other' && !titleLike(lines[j].text) && sentences < 3 && said + lines[j].text.length <= 500) { said += lines[j].text.length; sentences++; j = prev(j); }
    if (j >= 0 && kinds[j] === 'other' && titleLike(lines[j].text)) first = j;
  }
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
const sectionOf = (t) => (/ingredient|what you.?ll need|you will need/i.test(t) ? 'ingredients' : /direction|instruction|method|preparation|procedure|steps?\b/i.test(t) ? 'steps' : /\b(notes?|tips?)\b/i.test(t) ? 'notes' : null);

const NOTE_LINE = /^\W*(?:notes?|tips?|variations?|storage|make[- ]ahead)\s*[:–—-]/i;
/** An amount and nothing that sounds like a sentence. The dot of "2 tbsp." ends no sentence. */
const plainAmount = (t) => !/[.!?]$/.test(t) || /\b(?:tbsps?|tsps?|oz|lbs?|pkgs?|pt|qt|doz|c|t)\.$/i.test(t);

/**
 * A category for each of the kept lines, in reading order (texts = the lines' text). A heading sets the section that follows it; the first
 * short line before anything else is the title; lines that read like a step or an ingredient say so, and the rest of a wrapped line stays with
 * its beginning. A line that is none of these stays in the section it is in. Without headings the first sentence after the ingredients
 * begins the steps, and what stands before the ingredients is a note.
 */
export function catsForLines(texts) {
  let section = null, titled = false, flow = null, above = null;
  const sort = (t, k) => {
    if (section === 'notes') return k === 'meta' && !onlyTimes(t) ? 'time' : 'notes';
    if (NOTE_LINE.test(t)) return 'notes';
    if (!titled && !section && !flow && named(t)) { titled = true; return 'title'; }
    if (k === 'step') return 'steps';
    if (above && (above.cat === 'steps' || above.cat === 'ingredients') && continues(above.text, t)) return above.cat;
    const cooking = section === 'steps' || (!section && flow === 'steps');
    if (k === 'meta') return cooking && onlyTimes(t) ? 'steps' : 'time';
    if (k === 'ingredient' && (!cooking || plainAmount(t))) return 'ingredients';
    if (section) return section;
    if (flow) return flow === 'ingredients' && (/[.!?]$/.test(t) || t.split(/\s+/).length >= 8) ? 'steps' : flow;
    if (!titled && t.length <= 70 && !/[.!?]$/.test(t)) { titled = true; return 'title'; }
    return 'notes';
  };
  return texts.map((text) => {
    const t = String(text || '').trim(), k = lineKind(t);
    if (k === 'heading' || k === 'blank') { const s = sectionOf(t); if (s) section = s; above = null; return section || flow || (k === 'blank' ? 'notes' : 'ingredients'); }
    const cat = sort(t, k); if (cat === 'steps' || cat === 'ingredients') flow = cat; above = { text: t, cat };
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
