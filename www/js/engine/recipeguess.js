// Screen-recording import: the app's first opinion of where the recipe is. Lines inside the guess get a black bubble; everything
// else is left as the original picture. The person's swipe is the final word: this guess only decides what is drawn first.
// Pure logic: no DOM.
import { ingredientLike } from './pagescan.js';
import { looksLikeIngredient, continues, ofThePage, CHAPTER, DISH } from './textparser.js';
import { guessCategory } from './livesel.js';

const HEADING = /^\W*(ingredients?(?:\s+(?:list|needed|required|you(?:.?ll)?\s+need))?|(?:(?:cooking|recipe|baking|preparation|assembly|step[- ]by[- ]step)\s+)?(?:directions?|instructions?|method)|(?:cooking|recipe|preparation)\s+steps|step[- ]by[- ]step|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|(?:(?:recipe|cook|chef|baker|baking|cooking|kitchen|serving|storage|family|my|our|grandma|mom)(?:.?s)?\s+)?(?:notes?|tips?)|variations?|substitutions?|storage|make[- ]ahead|steps?)\W*$/i;
// "Prep time 10 min", "Serves 4", "Ready in 20 minutes": time and servings. "Cook the rice for 15 minutes." and "Serve with rice." are steps
const HOW_MANY = '(?:(?:about|approx(?:imately|\\.)?|around|up to|at least)\\s*)?(?:[\\d¼½¾⅐-⅞]|(?:one|two|three|four|five|six|seven|eight|nine|ten|twelve|half)\\b|an?\\s+(?:dozen|crowd|few)\\b)';
const META = new RegExp(`^\\W*(?:(?:active|inactive|hands[- ]on|prep(?:aration)?|cook(?:ing)?|bak(?:e|ing)|total|rest(?:ing)?|chill(?:ing)?|rising|marinating)\\s+time\\b|ready\\s+in\\s+${HOW_MANY}|(?:serves|servings?|yields?|makes)\\s*(?::|${HOW_MANY})|servings?\\W*$)`, 'i');
// "Frosting Ingredients", "Ingredients for the cake": another list. "Combine dry ingredients" is a step
const LIST_HEAD = /^\W*(?:ingredients for .{2,40}|(?:[\p{L}'’&-]+\s+){1,3}ingredients)\W*$/iu;
/** How many it is for: also at the end of the steps no part of them. */
const SERVES = /^\W*(?:serves|servings?|yields?|makes)\b/i;
const TIME_LABEL = /^\W*(?:prep(?:aration)?|cook(?:ing)?|bake|chill|rest|total|time|oven|temp(?:erature)?)\s*:/i;
const TIME_UNIT = /minutes?|mins?\b|hours?|hrs?\b|[°º]|degrees?|serve|serving|\b(?:prep|cook|bake|total|oven)\b/i;
const TIME_TALK = /\b(?:prep|cook|bake|total|rest|chill|oven|temperature|temp|time|at|for|about|to|or|and|serves?|servings?|people|minutes?|mins?|hours?|hrs?|h|m|days?|degrees?|fahrenheit|celsius|f|c)\b/g;
/** "Prep 5 min", "350 degrees, 10 minutes": nothing but times, or a label in front of them. Among the steps it is part of a step. */
export function onlyTimes(t) {
  if (TIME_LABEL.test(t)) return true;
  return /\d/.test(t) && TIME_UNIT.test(t) && !/[.!]$/.test(t) && !/\p{L}/u.test(t.toLowerCase().replace(/[\d°º]+/g, ' ').replace(TIME_TALK, ''));
}
const JUNK = /(https?:\/\/|www\.|\.com\b|(^|\s)#[a-z]|(^|\s)@\w|\bsubscribe\b|\bsponsored\b|\badd to cart\b|\bshop now\b|see more|view all|\d+(\.\d+)?\s?[km]?\s+(likes|views)\b|\b\d+\s?(h|m|d|w|hr|min|mins|hours?|days?|weeks?)\s+ago\b|^\W*(like|reply|send|share|save)\W*$)/i;
/** Words of a button or a count that stand in steps too: "follow the directions on the box", "share between four bowls". Only a line with hardly a word more is no step. */
const BUTTON = /\bfollow\b(?!\s+(?:the|these|this|with|by|up)\b)|\bcomments?\b|\bshares?\b/i;
const MEASURED = /^[^\p{L}\p{N}]*[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞-]*(?:cups?|tbsps?|tablespoons?|tsps?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|cans?|cloves?|sticks?)\b/iu;
const NUMBERED = /^\W*(?:step\s*)?\d{1,2}(?:\s*[.):](?!\d)|\s*-\s+(?!\d)|\s+-(?!\s*\d))\s*\S/i;   // not "3-4 lb", "1.5 cups" or "2-inch"
const VERBS = ['add', 'bake', 'beat', 'blend', 'boil', 'bring', 'broil', 'brown', 'chill', 'chop', 'combine', 'cook', 'cover', 'cream(?! (?:cheese|of))', 'cut', 'drain', 'drizzle', 'fold', 'fry', 'garnish', 'grate', 'grill', 'heat', 'knead', 'let', 'marinate', 'mash', 'melt', 'mix', 'place', 'pour', 'preheat', 'prep', 'put', 'reduce', 'remove', 'rest', 'roast', 'roll', 'saute', 'sauté', 'season', 'serve', 'set', 'simmer', 'slice', 'spread', 'sprinkle', 'stir', 'toss', 'top', 'transfer', 'turn', 'whisk', 'wash', 'dice', 'mince', 'rinse', 'spoon', 'layer', 'repeat', 'enjoy', 'arrange', 'assemble', 'brush', 'crush', 'discard', 'dissolve', 'divide', 'fill', 'flip', 'form', 'grease', 'halve', 'lay', 'lift', 'line', 'lower', 'pat(?! of)', 'peel(?! of)', 'press', 'rub', 'scoop', 'scrape', 'sear', 'shape', 'shred', 'sift', 'skim', 'soak', 'soften', 'squeeze', 'steam', 'strain', 'stuff', 'trim', 'tuck', 'warm(?! (?:water|milk))'];
const VERB_RE = new RegExp(`^\\W*(?:then\\s+)?(?:${VERBS.join('|')})(?!\\p{L})`, 'iu');   // no \b: behind "sauté" it sees no end of a word

/** Words of a method: what is done, in what, and until when. "In a medium saucepan, heat the broth over low heat until" begins with none of the verbs. */
const KITCHEN = new RegExp(`\\b(?:(?:${VERBS.filter((v) => !/[^a-zé]/.test(v)).join('|')})(?:s|es|ed|ing)?|bowls?|(?:sauce|frying )?pans?|pots?|skillet|saucepans?|oven|stove|mixer|blender|processor|spatula|sheets?|rack|foil|parchment|refrigerator|refrigerate|fridge|freezer|microwave|wok|colander|sieve|tray|tin|dough|batter|mixture|marinade|minutes?|mins?|hours?|heat|golden|bubbly|tender|crispy|smooth|combined?|aside|overnight|stirring|ingredients?)(?!\\p{L})|\\d\\s?°`, 'iu');
const count = (t) => t.split(/\s+/).length;
export const isJunk = (t) => (BUTTON.test(t) && count(t) <= 5) || (JUNK.test(t) && !MEASURED.test(t) && !(count(t) >= 10 && (NUMBERED.test(t) || VERB_RE.test(t))));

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
const CREDIT_IN = /\b(?:recipe (?:from|by|courtesy of)|(?:submitted|contributed|shared|sent in) by|courtesy of|adapted from)\s+(\S)/i;
const byline = (t) => (CREDIT_LEAD.test(t) && looksLikeCredit(t)) || (t.length <= 60 && !/\d|[.!?]$/.test(t) && /\p{Lu}/u.test(CREDIT_IN.exec(t)?.[1] ?? ''));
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
  if (isJunk(t)) return 'junk';
  if (HEADING.test(t) && !/^\p{Ll}.*\.$/u.test(t)) return 'heading';   // "ingredients." is how a wrapped step ends
  if (t.length < 90 && LIST_HEAD.test(t) && /^\P{L}*\p{Lu}/u.test(t) && !/\.$/.test(t) && !VERB_RE.test(t)) return 'heading';
  if (META.test(t) && t.length <= 90) return 'meta';
  if (NUMBERED.test(t)) return 'step';
  if (onlyTimes(t)) return 'meta';
  if (VERB_RE.test(t) && t.length >= 18 && !named(t)) return 'step';
  if ((looksLikeIngredient(t) || ingredientLike(t)) && !countedName(t) && !(/^\W*(?:one|two|three|four|five|half)-/i.test(t) && named(t))) return 'ingredient';   // "Two-Cheese Baked Ziti" is a dish
  return 'other';
}

/** The usual size of the letters. Letters 1.35 times as large are meant to be seen first, like the name of a recipe. */
const usual = (hs) => { const v = hs.filter((h) => h > 0).sort((a, b) => a - b); return v.length ? v[v.length >> 1] : 0; };
const TALL = 1.35, NAME_ROWS = 5;
const RATING = /\b(?:votes?|ratings?|reviews?|stars?)\b/i;
/**
 * Lines of the page ("Home / Recipes", "Log in", "March 3, 2024") above another line that can be the name of the recipe. At the very top they are as good as
 * not there, and so is a rating everywhere: "4.8 from 120 votes" is no food.
 */
function pageLines(words, kinds) {
  const out = new Set(), rows = []; kinds.forEach((k, i) => { if (k !== 'blank' && k !== 'junk') rows.push(i); });
  const page = (i) => (kinds[i] === 'other' || kinds[i] === 'ingredient') && ofThePage(words[i]), rating = (i) => page(i) && RATING.test(words[i]);
  let top = 0; while (top < rows.length && page(rows[top])) top++;
  const name = rows[top], named = name !== undefined && (kinds[name] === 'other' || (kinds[name] === 'ingredient' && !MEASURED.test(words[name])));
  for (let n = rows.length - 1, below = null; n >= 0; n--) {
    const i = rows[n], junk = rating(i) || (n < top && named);
    if (junk || (page(i) && kinds[i] === 'other' && below === 'other')) out.add(i); else if (!page(i) || kinds[i] !== 'other') below = kinds[i];
    if (junk) kinds[i] = 'junk';
  }
  return out;
}
/** "20-Minute", "30 Minutes": a time without a word about what takes so long. Between rows in large letters it is part of a name. */
const bareTime = (t) => onlyTimes(t) && !TIME_LABEL.test(t) && !META.test(t);
/** "5 Cup Salad" at the very top, above "By Rose Miller", a few sentences, "Serves 8" or "Ingredients": a name, not food. Returns its row, or -1. */
function numberedName(words, kinds) {
  const there = []; for (let i = 0; i < kinds.length && there.length < 9; i++) if (kinds[i] !== 'blank' && kinds[i] !== 'junk') there.push(i);
  const first = there[0]; if (first === undefined || kinds[first] !== 'ingredient' || words[first].length > 110) return -1;
  const between = (i) => kinds[i] === 'meta' || byline(words[i]) || signed(words[i]) || (kinds[i] === 'other' && words[i].length >= 25 && /[.!?]$/.test(words[i]));
  let j = 1; while (j < there.length && between(there[j])) j++;
  return j < there.length && ((kinds[there[j]] === 'heading' && sectionOf(words[there[j]]) === 'ingredients') || (j > 1 && kinds[there[j]] === 'ingredient')) ? first : -1;
}
/** How tall the letters of a line are: its words say it better than the line, whose box grows when a page was photographed at a slant. */
export const letterSize = (l) => usual((l.words || []).map((w) => w.box?.h ?? 0)) || l.box?.h || 0;
/** Rows of one name: as tall as each other, and one right below the other. */
const alike = (a, b) => Math.abs(a - b) <= 0.25 * Math.max(a, b);

/**
 * Marks `line.bubbled` on every visible line of the document in place and returns { first, last, count }.
 * Recipe lines cluster: the biggest cluster of heading/ingredient/step lines (positives no more than `gap` lines apart) becomes the
 * recipe. The lines between its ends are bubbled (junk lines excluded). Its name comes with it, and what is written between the two: a credit,
 * a few sentences about the dish. So do its last words: a short closing step, and what stands under "Notes". Of several recipes the first is
 * the guess, or the one the person asked for (`pick`).
 */
export function guessRecipe(doc, { gap = 4, written = false, pick = 0 } = {}) {
  const lines = [], pageOf = [];
  doc.frames.forEach((f, n) => { for (const l of f.lines) if (!l.hidden) { lines.push(l); pageOf.push(n); } });
  const words = lines.map((l) => String(l.text ?? '').trim()), kinds = lines.map((l) => (isDeviceChrome(l.text, l.box) ? 'junk' : lineKind(l.text)));
  const page = pageLines(words, kinds), there = (i) => kinds[i] !== 'blank' && kinds[i] !== 'junk', rests = (i) => i > 0 && i < lines.length && continues(words[i - 1], words[i]);
  // how large the letters are; pasted words have only one size
  const tall = lines.map(letterSize), normal = written ? 0 : usual(tall.filter((h, i) => there(i))), size = (i) => (normal && tall[i] ? tall[i] / normal : 1), large = (i) => size(i) >= TALL;
  // a few rows in large letters are a name, whatever their words: "3 Ingredient Shortbread". A whole list in large letters is a list
  for (let i = 0; i < lines.length; i++) {
    let j = i; while (j < lines.length && there(j) && large(j)) j++;
    if (j > i && j - i <= NAME_ROWS) for (let k = i; k < j; k++) if (kinds[k] === 'ingredient' || kinds[k] === 'step' || (j - i > 1 && bareTime(words[k]))) kinds[k] = 'other';
    if (j > i) i = j;
  }
  const numbered = numberedName(words, kinds); if (numbered >= 0) kinds[numbered] = 'other';
  // the rest of a wrapped step is no ingredient, whatever its words: "Handle it as little as you" and then "can!"
  for (let i = 0, cooking = false; i < lines.length; i++) {
    if (kinds[i] === 'ingredient' && cooking && rests(i)) kinds[i] = 'step';
    if (kinds[i] === 'step') cooking = true; else if (kinds[i] === 'ingredient' || kinds[i] === 'heading') cooking = false;
  }
  let lo = 0, hi = lines.length;                                                       // between which lines the recipe is looked for
  const other = (i) => i >= lo && i < hi && kinds[i] === 'other', who = (i) => byline(words[i]) || signed(words[i]);
  const prev = (i) => { for (let j = i - 1; j >= lo; j--) if (there(j)) return j; return -1; };
  /** A line that can be the name of a recipe, by its words or by its letters. A page number has none. */
  const short = (i) => other(i) && !page.has(i) && /\p{L}{2}/u.test(words[i]) && (titleLike(words[i]) || (written ? longName(words[i]) : large(i) && words[i].length <= 60 && !/[.:;]$/.test(words[i])));
  /** The first row of the name that ends in row i: a long name in large letters takes several. */
  const nameFrom = (i) => {
    let at = i; const above = (j) => other(j) && large(j) && words[j].length <= 60 && !/[.:;]$/.test(words[j]) && !CHAPTER.test(words[j]) && pageOf[j] === pageOf[j + 1] && alike(tall[j], tall[j + 1]) && lines[j + 1].box.y > lines[j].box.y && lines[j + 1].box.y - lines[j].box.y < 2.2 * lines[j + 1].box.h;
    while (i - at < NAME_ROWS - 1 && large(at) && above(at - 1)) at--; return at;
  };
  /** Words of a text and not of a list: also a row in the middle of a paragraph that begins with a number, "two delicious layers that form while". */
  const prose = (i) => other(i) || (i >= lo && i < hi && there(i) && kinds[i] !== 'heading' && !NUMBERED.test(words[i]) && (kinds[i] === 'step' || rests(i)));
  /** The last row of a paragraph can look like a name: "... decorating these spooky" and then "Halloween". */
  const tail = (i) => { const up = prev(i); return !large(i) && prose(up) && !large(up) && words[up].length >= 25 && !/[.!?:]$/.test(words[up]) && !named(words[up]); };
  /** The rest of the line above it: "1 can beans," and then "drained and rinsed", "Total time: 1 hour 10" and then "minutes". */
  const rest = (i) => { let up = i - 1; while (up >= 0 && kinds[up] === 'junk') up--; return up >= 0 && kinds[up] !== 'blank' && !large(i) && (/^\p{Ll}/u.test(words[i]) || continues(words[up], words[i])); };
  /**
   * The row the name ends in, when the recipe's first sure line comes after row i; -1 when there is none. Mostly it is row i itself. But between the
   * two there can be a credit and a few sentences, whose last row can look like a name: then it is the line in large letters, or the one above
   * "By Rose Miller", and in a pasted text the first short one.
   */
  const nameAt = (i) => {
    if (i < 0) return -1;
    const plain = short(i) && !who(i) && named(words[i]) && !tail(i), up = prev(i);
    // a page of a cookbook can say a lot between the two, and some of it sounds like a step: "Let your little monsters do their worst"
    if (!written) for (let j = i, n = 0, said = 0, below = -1, steps = false; prose(j) && n < 24 && said <= 1200; below = j, j = prev(j), n++) {
      if (large(j) && short(j)) {
        if (CHAPTER.test(words[j]) && below >= 0 && !who(below) && (longName(words[below]) || (short(below) && (below === i || named(words[below]))))) return below;
        return steps && plain ? i : j;                                                    // the steps of another recipe stand between the two
      }
      if (kinds[j] === 'step') steps = true; said += words[j].length;
    }
    const way = []; for (let j = i, said = 0; (written ? other(j) : prose(j)) && way.length < (written ? 4 : 9) && said <= 500; j = prev(j)) { way.push(j); said += words[j].length; }
    if (!way.length) return -1;
    // "Potato Salad", then "Carmen & Bill Biddle"
    const credited = short(up) && (named(words[up]) || DISH.test(words[up])) && !/\d/.test(words[up]) && !CHAPTER.test(words[up]) && looksLikeCredit(words[i]) && !DISH.test(words[i]), near = !short(i) ? -1 : credited ? up : i;
    if (near >= 0 && !who(near) && (size(near) >= 1.15 || (named(words[near]) && !tail(near)))) return near;
    for (const j of way) { const over = prev(j); if (short(over) && !/^\p{Ll}/u.test(words[over]) && (byline(words[j]) || (signed(words[j]) && named(words[over])))) return over; }
    if (near === i && !who(i) && short(up) && named(words[up]) && !who(up) && !CHAPTER.test(words[up]) && (DISH.test(words[up]) || !DISH.test(words[i]))) return up;   // "Potato Salad", then "a family favorite"
    const first = written ? way.find((j) => short(j) && !who(j)) : undefined, top = way[way.length - 1];
    if (first !== undefined) return first;
    return written && (near < 0 || who(near)) && prev(top) < 0 && !who(top) && words[top].length <= 110 && !/\.$/.test(words[top]) ? top : near;   // the very first line of a pasted text
  };
  // Where each recipe on the picture starts. It is noticed by where its list begins: "Serves 8", the heading "Ingredients", or several ingredients; its name stands above
  const next = (i, n) => { const out = []; for (let j = i + 1; j < lines.length && out.length < n; j++) if (there(j)) out.push(j); return out; };
  const list = (j) => kinds[j] === 'heading' && sectionOf(words[j]) === 'ingredients', food = (j) => kinds[j] === 'ingredient';
  /** What comes after "Serves 8": the list of a recipe, first the name of the next one, or (at the end of a recipe) neither. */
  const after = (i) => {
    for (let j = i, n = 0; j < lines.length && n < 24; j++) {
      if (!there(j)) continue; n++;
      if (food(j) || list(j)) return 'list';
      if ((kinds[j] === 'heading' && sectionOf(words[j])) || NUMBERED.test(words[j])) return null;
      if (short(j) && !who(j) && (large(j) || named(words[j]))) { const [k] = next(j, 1); if (k !== undefined && (food(k) || list(k) || kinds[k] === 'meta')) return 'name'; }
    }
    return null;
  };
  /** Surely a name, not "Cool on a rack". */
  const firm = (i) => large(i) || named(words[i]) || (DISH.test(words[i]) && !VERB_RE.test(words[i]));
  const starts = [], names = [], from = []; let stepSeen = true, open = 0;               // from: where the list was noticed; open: how many steps it takes to be sure that a list of ingredients is over
  for (let i = 0; i < lines.length; i++) {
    let up = prev(i); while (up >= 0 && (kinds[up] === 'meta' || (rests(up) && kinds[prev(up)] === 'meta'))) up = prev(up);   // "Oven: 425°F" can stand between the name and the list
    const t = words[i], then = kinds[i] === 'meta' && RECIPE_META.test(t) ? after(i) : null, sure = list(i) || then === 'list' || (then === 'name' && !starts.length);
    const several = () => 1 + next(i, 12).filter((j) => !rests(j)).slice(0, 3).filter(food).length >= 3 || (up >= 0 && looksLikeCredit(words[up]) && !DISH.test(words[up]) && short(prev(up)));
    if (stepSeen && open < 2 && (sure || (!open && food(i) && several()) || (!open && kinds[i] === 'heading' && !sectionOf(t) && next(i, 1).some(food)))) {
      const end = nameAt(up), no = end < 0 || who(end) || rest(end) || NUTRITION.test(words[end]) || (/\d/.test(words[end]) && !large(end) && !countedName(words[end]) && end !== numbered) || ((starts.length || then === 'name') && !firm(end)), at = no ? -1 : nameFrom(end);
      if (at > (starts[starts.length - 1] ?? -1)) { starts.push(at); names.push(words.slice(at, end + 1).join(' ')); from.push(i); stepSeen = false; }
    }
    if (kinds[i] === 'step') { stepSeen = true; open = NUMBERED.test(t) ? 0 : Math.max(0, open - 1); } else if (food(i)) open = Math.max(open, 1); else if (kinds[i] === 'heading') open = sectionOf(t) === 'ingredients' ? 2 : sectionOf(t) ? 0 : open;
  }
  // Lines above the first name are the end of an earlier recipe. But with something written over it, a list and steps are a recipe of their own, whose name wasn't recognized
  if (starts.length) {
    const above = lines.map((l, j) => j).filter((j) => j < starts[0] && there(j)), a = above.findIndex(food);
    if (a > 0 && above.filter(food).length >= 2 && above.slice(a).some((j) => kinds[j] === 'step')) { starts.unshift(0); names.unshift(''); from.unshift(-1); }
  }
  // a nutrition block belongs to the recipe before it, not to the recipe: it and the amounts under it are left out
  for (let i = 0; i < lines.length; i++) {
    if (!NUTRITION.test(String(lines[i].text || ''))) continue;
    const end = starts.find((x) => x > i) ?? lines.length;
    for (let j = i; j < end; j++) kinds[j] = 'junk';
  }
  for (const l of lines) l.bubbled = false;
  // with several recipes on the picture the first one is the guess, until the person asks for another
  const nth = Math.min(pick, Math.max(0, starts.length - 1)); if (starts.length) { lo = starts[nth]; hi = starts[nth + 1] ?? hi; }
  const told = () => { const out = []; kinds.forEach((k, i) => { if (i >= lo && i < hi && (k === 'heading' || k === 'ingredient' || k === 'step' || k === 'meta')) out.push(i); }); return out; };
  let pos = told();
  // pages of a cookbook often look like several recipes (side notes, a how-to page): when the first one's lines hold nothing, look at everything
  if (!pos.length && !nth && doc.noOverlap) { lo = 0; hi = lines.length; pos = told(); }
  const extra = { recipes: Math.max(1, starts.length), starts: starts.map((i, n) => ({ index: i, title: names[n] })) };
  if (!pos.length) return { first: -1, last: -1, count: 0, ...extra };
  // between "Ingredients" and "Directions" a short line is on the list, also when it is only "Basil" or "Garlic". Sentences are not
  const entry = (i) => words[i].length <= 60 && !rests(i) && !(/[.!?]$/.test(words[i]) && words[i].split(/\s+/).length >= 6);
  const listed = new Set(); kinds.forEach((k, i) => { if (k !== 'heading' || sectionOf(words[i]) !== 'ingredients' || i < lo) return; let j = i + 1; while (j < hi && j - i <= 60 && !(kinds[j] === 'heading' && sectionOf(words[j]))) j++; if (j < hi && kinds[j] === 'heading' && sectionOf(words[j]) === 'steps') for (let n = i + 1; n < j; n++) if (entry(n)) listed.add(n); });
  // a long stretch of talk between the list and "Directions" is neither: the steps stand below that heading
  if (written) for (let i = lo + 1; i < hi; i++) if (kinds[i] === 'heading' && sectionOf(words[i]) === 'steps') {
    const talk = []; let j = i - 1; while (j >= lo && !listed.has(j) && (kinds[j] === 'other' || kinds[j] === 'junk' || kinds[j] === 'blank')) { if (kinds[j] === 'other') talk.push(j); j--; }
    if (talk.length > gap && j >= lo && (listed.has(j) || kinds[j] === 'ingredient')) for (const n of talk) kinds[n] = 'junk';
  }
  /** Somebody chose the words of a pasted text: a whole sentence below the list is a step, also when it begins with "In a small bowl" or "While the bread is baking". */
  const sentence = (i) => other(i) && words[i].length >= 25 && /[.!?)]$/.test(words[i]);
  /** "For the glaze", "To serve": a few words over the next step. */
  const heads = (i) => words[i].length <= 50 && !/[.!?]$/.test(words[i]) && next(i, 1).some((k) => k < hi && (kinds[k] === 'step' || sentence(k)));
  /** A row of running text that is about cooking. Between the list and the steps, and among them, it belongs to the method. */
  const cooking = (i) => other(i) && !large(i) && words[i].length >= 20 && KITCHEN.test(words[i]) && !NUTRITION.test(words[i]);
  const clusters = [[pos[0]]];
  for (let p = 1; p < pos.length; p++) {
    const c = clusters[clusters.length - 1];
    // junk between two lines does not count toward the distance: it is just in the way
    let between = 0; const steps = kinds[c[c.length - 1]] === 'step' && kinds[pos[p]] === 'step';
    for (let i = c[c.length - 1] + 1; i < pos[p]; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank' && !listed.has(i) && !(steps && rests(i)) && !(written && sentence(i)) && !(kinds[pos[p]] === 'step' && cooking(i))) between++;   // between two steps the rest of a wrapped line is no line of its own
    if (between <= gap) c.push(pos[p]); else clusters.push([pos[p]]);
  }
  const best = clusters.reduce((a, b) => (b.length > a.length ? b : a), clusters[0]);
  // photos of several pages (a recipe over two pages of a cookbook, the steps on the later one): every real cluster counts, not only the biggest
  const many = doc.noOverlap && new Set(pageOf).size > 1 ? clusters.filter((c) => c !== best && c.length >= Math.max(3, best.length / 3)) : [];
  let first = many.length && many[0][0] < best[0] ? many[0][0] : best[0]; let last = best[best.length - 1];
  const far = (i, j) => normal > 0 && pageOf[i] === pageOf[j] && lines[j].box.y - lines[i].box.y > 4 * normal;   // on a picture, empty paper instead of an empty line
  // the last words: the rest of a wrapped line, then short closing steps ("Chill overnight.") and sentences ("Once it is completely cooked, yummy lobster is ready to serve.")
  const end = last; let whole = words[last]; if (kinds[last] !== 'heading') while (other(last + 1) && rests(last + 1)) whole += ` ${words[++last]}`;
  const method = () => { const [j] = next(last, 1); return j < hi && cooking(j) && !far(last, j); };   // the whole method begins with none of the verbs: "In a large bowl, combine all"
  const step = kinds[end] === 'step' || (kinds[end] === 'ingredient' && !plainAmount(whole) && [1, 2, 3].some((n) => kinds[end - n] === 'step')) || method();   // "Pour into a buttered", "4x8-inch pan."
  for (let j = last + 1, n = 0; written ? n < 80 && !(kinds[end] === 'heading' && sectionOf(words[end]) === 'notes') : step && n < 8; n += written || !cooking(j) ? 1 : 0) {
    while (kinds[j] === 'blank' || (written && kinds[j] === 'junk')) j++;
    if (!(other(j) || (written && j < hi && kinds[j] === 'step')) || far(last, j)) break;
    let k = j, t = words[j]; while (k - j < 5 && other(k + 1) && rests(k + 1)) t += ` ${words[++k]}`;
    if (!NOTE_LINE.test(t) && !cooking(j) && !(/[.!?]$/.test(t) && (t.length >= 25 || VERB_RE.test(t) || /^\W*(?:don.?t|never|always)\b/i.test(t) || t.split(/\s+/).length >= 3)) && !(written && (kinds[j] === 'step' || heads(j)))) break;
    last = k; j = k + 1;
  }
  if (step && other(last + 1) && who(last + 1)) last++;                                 // "Submitted by Rose Miller"
  // what stands under "Notes" at the end, down to an empty line
  let under = last; while (under > best[0] && !(kinds[under] === 'heading' && sectionOf(words[under]))) under--;
  if (kinds[under] === 'heading' && sectionOf(words[under]) === 'notes') {
    let j = last + 1, said = 0; if (last === under) while (j < hi && kinds[j] === 'blank') j++;
    for (let n = 0; n < 8 && other(j) && said + words[j].length <= 1000 && !(last !== under && (far(last, j) || (!written && pageOf[last] !== pageOf[j]))); n++, j++) { said += words[j].length; last = j; }
  }
  // the name above, and with it what is written between the two
  if (starts.length && lo === starts[nth] && first <= from[nth]) first = lo; else { const name = nameAt(prev(first)); if (name >= 0) first = Math.max(lo, nameFrom(name)); }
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
  let section = null, titled = false, flow = null, above = null, name = -1, begun = false;   // begun: food or a step with words has been seen
  const normal = sizes ? usual(sizes) : 0, large = (i) => normal > 0 && sizes[i] >= TALL * normal;
  const words = texts.map((t) => String(t || '').trim()), kinds = texts.map((t) => lineKind(t)), page = pageLines(words, kinds), numbered = numberedName(words, kinds);
  /** Line i with the rest of it: "One hour later they are" and "ready." */
  const whole = (i) => { let t = String(texts[i] || '').trim(); for (let j = i + 1; j < texts.length && j <= i + 3 && continues(t, String(texts[j] || '').trim()); j++) t += ` ${String(texts[j]).trim()}`; return t; };
  // notes come last; "Notes" above everything else is a button of the page, unless the list and the steps have headings of their own further down
  const parts = (i) => texts.some((t, j) => j > i && kinds[j] === 'heading' && /^(?:ingredients|steps)$/.test(sectionOf(String(t || '').trim()) ?? ''));
  const sort = (t, k, i) => {
    if (section === 'notes' && !begun && (k === 'ingredient' || k === 'step') && !parts(i)) section = null;
    if (section === 'notes') return k === 'meta' && !onlyTimes(t) ? 'time' : 'notes';
    if (NOTE_LINE.test(t)) return 'notes';
    if (!titled && !section && !flow && !page.has(i) && (i === numbered || (large(i) && (k !== 'meta' || (bareTime(t) && large(i + 1))) && t.length <= 60) || named(t) || longName(t))) { titled = true; return 'title'; }
    if (k === 'step') return 'steps';
    if (above && (above.cat === 'steps' || above.cat === 'ingredients') && continues(above.text, t)) return above.cat;
    if (k === 'other' && (byline(t) || signed(t))) return 'notes';
    if (above?.cat === 'time' && !/\p{L}/u.test(t.toLowerCase().replace(TIME_TALK, ''))) return 'time';   // "Prep 10 minutes, cook 40" and then "minutes"
    const cooking = section === 'steps' || (!section && flow === 'steps');
    if (k === 'meta') return cooking && onlyTimes(t) && !SERVES.test(t) ? 'steps' : 'time';
    if (k === 'ingredient' && (!cooking || plainAmount(whole(i)))) return 'ingredients';
    if (section) return section;
    if (flow) return flow === 'ingredients' && (/[.!?]$/.test(t) || t.split(/\s+/).length >= 8) ? 'steps' : flow;
    if (!titled && !page.has(i) && ((t.length <= 70 && !/[.!?]$/.test(t)) || (i === 0 && t.length <= 110 && !/\.$/.test(t)))) { titled = true; return 'title'; }
    return 'notes';
  };
  return texts.map((text, i) => {
    const t = String(text || '').trim(), k = kinds[i];
    if (name >= 0 && i - name < NAME_ROWS && k !== 'heading' && (k !== 'meta' || bareTime(t)) && k !== 'blank' && large(i) && alike(sizes[i], sizes[i - 1]) && t.length <= 60) return 'title'; else name = -1;   // a name in several rows
    if (k === 'heading' || k === 'blank') { const s = sectionOf(t); if (s) section = s; above = null; return section || flow || (k === 'blank' ? 'notes' : 'ingredients'); }
    const cat = sort(t, k, i); if (cat === 'steps' || cat === 'ingredients') { flow = cat; begun ||= /\p{L}/u.test(t); } above = { text: t, cat }; if (cat === 'title' && large(i)) name = i;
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
