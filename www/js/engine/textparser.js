// Port of core/importer/TextRecipeParser.kt: pasted / typed / OCR / caption text -> draft recipe.
import { Recipe, Ingredient, Direction, Confidence, ImportMethod, Severity, warn } from './models.js';
import { timerSeconds } from './durations.js';
import { factsIn, factAcross, loneLabel } from './facts.js';
import { tidyAmounts, fixMisreadOne } from './quantity.js';
import { ingredientLike, stepLike } from './pagescan.js';
import { validate } from './validator.js';

// a heading may carry a count or the scale buttons of a recipe card: "Ingredients (12)", "Ingredients 1x 2x 3x", "Ingredients: 10"
const HEAD_TAIL = '(?:\\s*\\(?\\d{1,3}\\)?|(?:\\s+\\d(?:/\\d)?\\s?x)+|\\s+(?:us customary|metric|scale|cook mode)(?:\\s.*)?)?';
const ingHeader = new RegExp('^\\W*(ingredients?|what you.?ll need|you will need|for the .*)\\W*' + HEAD_TAIL + '\\W*$', 'i');
const dirHeader = new RegExp('^\\W*(directions?|instructions?|method|preparation|steps?|procedure|how to make( it)?)\\W*' + HEAD_TAIL + '\\W*$', 'i');
// the same, said in more words: "Cooking Instructions", "Ingredients needed", "Ingredients (US cup = 240 ml)"
const ingLonger = /^\W*(?:(?:the|recipe|all|your|our)\s+)?ingredients?(?:\s+(?:list|needed|required|(?:that\s+)?(?:you|we)(?:.?ll)?\s+need))?(?:\s*\([^()]{1,40}\))?\W*$/i;
const dirLonger = /^\W*(?:(?:(?:the|cooking|recipe|baking|preparation|assembly|step[- ]by[- ]step)\s+){0,4}(?:directions?|instructions?|method|steps?)|step[- ]by[- ]step)(?:\s*\([^()]{1,40}\))?\W*$/i;
// what can be a heading as well, or a name: "Ingredients for banana bread", "How to make banana bread". It opens a part and never cuts one that is running
const ingMaybe = /^\W*(?:ingredients? (?:for|of)\s.{3,40}|(?:list of|main) ingredients|shopping list)\W*$/i;
const dirMaybe = /^\W*(?:how (?:to|i|we) (?:make|cook|bake|prepare)\b.{0,50}|steps to make it|(?:let.?s )?make it|the process)\W*$/i;
const noteHeader = /^\W*(?:(?:recipe|chef'?s?|cook'?s?|baker'?s?|expert|helpful|pro|top|my|our|kitchen|quick|extra|storage)\s+)?(notes?|tips?(?:\s+(?:and|&)\s+(?:tricks|notes))?(?:\s+from\s+(?:our|the)\s+\p{L}+)?|substitutions?|variations?|(?:the )?story(?: behind (?:it|(?:this|the) recipe))?)\W*:?\s*$/iu;
// any leading marks (bullets, tick boxes, circled numbers, private-use glyphs) that are not text, a digit, a fraction or a bracket
const bullet = /^[^\p{L}\p{Nd}(\[¼½¾⅓⅔⅛⅜⅝⅞]+/u;
const stepNum = /^\s*(?:step\s*)?\d{1,2}\s*[.):\-]\s+/i;
const qtyStart = /^\s*(?:\d|[¼½¾⅓⅔⅛⅜⅝⅞]|a\s+(?:pinch|dash|handful|few)|one\s|two\s|three\s|half\s)/i;
const unitWord = /\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|grams?|g|kg|ml|l|cloves?|cans?|pinch|dash|slices?|sticks?|packages?|bunch|sprigs?)\b/i;

// Browser print/PDF furniture that must never become part of a recipe.
const FURNITURE = new Set(['learn more', 'print', 'print recipe', 'save', 'save recipe', 'share', 'pin', 'pin it', 'pin recipe', 'jump to recipe', 'jump to video', 'advertisement', 'advertisement continue reading below', 'ad', 'skip to content', 'menu', 'cook mode', 'prevent your screen from going dark',
  'cook mode prevent your screen from going dark', 'scale', 'units', 'units scale', 'us customary', 'metric', 'imperial', 'us customary metric', 'get recipe ingredients', 'loading', 'email', 'tweet', 'facebook', 'pinterest']);
/** "1x 2x 3x", the buttons that make more of a recipe. */
const SCALES = /^(?:\d(?:\/\d)?\s?x\s*){1,12}$/i;
const plain = (t) => (t.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? []).join(' ');
const URL_ONLY = /^(?:https?:\/\/|www\.)\S+$/i;
const STAMP = /^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}[,\s]+\d{1,2}[: ]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?$/;
const PAGE_NO = /^page\s+\d+\s*(?:of|\/)\s*\d+$/i;
const LONE_MARK = /^[^\p{L}\p{N}]{1,3}$/u;
const INLINE_FOOTER = /\s*(?:https?:\/\/\S+\s+)?\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}[,\s]+\d{1,2}[: ]\d{2}(?:\s*[AaPp][Mm])?\b/g;
const INLINE_URL_FRAGMENT = /\s*https?:\/\/\S*#\S*/g;
/** Chrome/Safari print header: "11/6/26, 3:04 PM  Page title". */
const STAMPED_HEADER = /^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4},?\s+\d{1,2}[:\s\u2236]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?\s+\S.*$/;
const STAMP_PREFIX = /^\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4},?\s+\d{1,2}[:\s\u2236]\d{2}(?:\s*[AaPp]\.?[Mm]\.?)?\s+/;
const PAGE_MARK = /\s*\bpage\s+\d+\s*(?:of|\/)\s*\d+\b\s*/i;
const PAGE_FRACTION = /\s+\d{1,3}\/\d{1,3}$/;
const END_HEADER = new RegExp('^\\W*(?:nutrition(?:al)?(?: facts| information| info| values?| guide| data| disclaimers?)?(?: \\(?per serving\\)?)?|(?:\\d+ )?(?:comments?|reviews?|ratings?|recipe reviews)(?: \\(?\\d+\\)?)?|leave a (?:reply|comment|review|rating)(?: ?cancel reply)?'
  + '|recipe ratings?|rate this(?: recipe)?|reviewed by .*|you (?:may|might)(?: also)? (?:like|enjoy|love)|you[\'’]?ll(?: also)? love|(?:related|similar|more) (?:recipes|articles|posts)|more (?:like this|from .{2,40})|recommended products'
  + '|(?:did you (?:make|try|love)|(?:tried|try|love|loved|made|want to save) this|if you(?:[\'’]ve)? (?:make|made|try|tried) this)\\b.*|save this recipe|get this recipe sent .*|(?:how-to |recipe |watch (?:the |our )?)?videos?|watch how to .*|share this(?: recipe)?'
  + '|about (?:the author|me|us)|popular recipes|filed under.*|tags:?|(?:course|cuisine|keywords?|category)\\s*:.*|last modified.*|where to buy|contact us|newsletter|keep reading|reader interactions|post navigation|discussion)\\W*:?\\s*$', 'i');
/** "Step 1", "Step 2:" label a single step; they are not the Directions heading. */
const STEP_LABEL = /^\W*steps?\s*\d/i;
const LEADING_STEP_NUMBER = /^\s*(?:step\s*)?(\d{1,2})\s*[.):\-]\s+/i;

// what a page says around its recipe; a line made of nothing else is not the recipe's name
const PAGE_WORDS = new RegExp('(?<!\\p{L})(?:home|search|menu|recipes?(?: (?:index|box))?|all recipes|shop|store|blog|about(?: (?:me|us))?|contact(?: (?:me|us))?|log ?(?:in|out)|sign (?:in|up|out)|register|(?:my )?account|cart|subscribe|newsletter|join(?: (?:now|us))?'
  + '|(?:jump|skip|go|back|scroll) to (?:the )?(?:recipe|(?:main )?content|video|top|comments)|(?:print|pin|save|share|rate|tweet|email)(?: (?:this|the))?(?: (?:recipe|it|page))?|facebook|pinterest|instagram|twitter|tiktok|youtube|advertisements?|sponsored'
  + '|desserts?|breakfasts?|brunch|lunch|dinners?|appetizers?|snacks|drinks|beverages|main (?:dish(?:es)?|courses?)|mains|side dishes|sides|soups|salads|breads'
  + '|rated|out of|stars?|votes?|ratings?|reviews?|comments?|from|by|on|of|and|posted|published|updated|modified|last'
  + '|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|(?:mon|tues|wednes|thurs|fri|satur|sun)day|\\d+(?:st|nd|rd|th))(?!\\p{L})', 'giu');
const PAGE_LINE = /\b(?:affiliate links?|affiliate disclosure|all rights reserved|cookie (?:policy|settings))\b|^\W*(?:written |posted )?by\s.{2,40}?\W\s*(?:(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)\p{L}*\.?\s+\d{1,2},?\s+\d{4}|\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4})\W*$/iu;
/** A line of the page around a recipe: "Home / Recipes / Dessert", "4.8 from 120 votes", "Posted on March 3, 2024", "★★★★★". */
export const ofThePage = (line) => PAGE_LINE.test(line) || !/\p{L}/u.test(line.replace(PAGE_WORDS, ' '));

/** "Best Banana Bread Recipe - Site Name" -> "Best Banana Bread Recipe". */
export function pageTitle(t) {
  const parts = t.trim().split(/\s+[|\-–—•·:]\s+/);
  const best = (parts.length > 1 && parts[0].length >= 6 ? parts[0] : t.trim()).replace(/\s+recipe$/i, '').trim();
  return best.length >= 3 && best.length <= 120 ? best : null;
}

/** An address that stood in a text, without the place on the page and without what only ends the sentence around it. */
function inText(found) { const s = found.replace(/#.*$/, '').replace(/[.,;\]>"'’”]+$/, ''); return s.endsWith(')') && !s.includes('(') ? s.replace(/[.,;\])>"'’”]+$/, '') : s; }

/** Removes page furniture (footers, stamps, page numbers, bare web addresses, lone punctuation, UI words). Returns the cleaned text, for each of its lines the number it had before (`at`), and the first page address found. */
export function cleanPageText(raw) {
  let sourceUrl = null, titleHint = null;
  const out = [], at = [];
  for (const [n, line0] of raw.replace(/\r/g, '').split('\n').entries()) {
    let line = line0.trim();
    if (!line) { out.push(''); at.push(n); continue; }
    const first = /https?:\/\/\S+/.exec(line);
    if (first && PAGE_MARK.test(line)) line = line.replace(new RegExp(PAGE_MARK.source, 'gi'), ' ').trim();
    if (first && line.startsWith(first[0])) line = line.replace(PAGE_FRACTION, '');
    if (STAMPED_HEADER.test(line) && !first) {
      // the browser prints the page title beside the date: the best title a printed page has
      if (titleHint == null) titleHint = pageTitle(line.replace(STAMP_PREFIX, ''));
      continue;
    }
    line = line.replace(INLINE_FOOTER, ' ').replace(INLINE_URL_FRAGMENT, ' ').trim();
    if (URL_ONLY.test(line)) { if (!sourceUrl) sourceUrl = inText(line); continue; }
    if (!line) { if (first && !sourceUrl) sourceUrl = inText(first[0]); continue; }
    if (STAMP.test(line) || PAGE_NO.test(line) || LONE_MARK.test(line) || SCALES.test(line) || FURNITURE.has(plain(line))) continue;
    out.push(line); at.push(n);
  }
  return { text: out.join('\n'), sourceUrl, titleHint, at };
}

/** True when a PDF text layer looks damaged by web-font ligatures (e.g. "Di!iculty", an unmatched quote inside a word): read the page by OCR instead. */
export function looksGarbled(text) {
  if (/[A-Za-z][!#%*][a-z]/.test(text) || /\uFFFD/.test(text)) return true;
  for (const line of text.split('\n')) { const q = (line.match(/"/g) || []).length; if (q % 2 === 1 && !/[“”]/.test(line)) return true; }
  return false;
}

const trimSet = (s, chars) => { let a = 0, b = s.length; while (a < b && chars.includes(s[a])) a++; while (b > a && chars.includes(s[b - 1])) b--; return s.slice(a, b); };
const isLetter = (c) => /\p{L}/u.test(c);
const cleanTitle = (s) => trimSet(s.replace(bullet, '').trim(), ['#', '*', ' ']).trim();

export function looksLikeIngredient(line) {
  const t = line.replace(bullet, '').trim();
  if (t.length > 120 || !t) return false;
  if (stepNum.test(t) && !qtyStart.test(t.replace(stepNum, ''))) return false;
  const words = t.split(' ').length;
  if (qtyStart.test(t) && (unitWord.test(t) || words <= 6)) return !endsLikeSentence(t) || unitWord.test(t);
  return words <= 4 && unitWord.test(t);
}
const endsLikeSentence = (t) => t.endsWith('.') && t.split(' ').length > 8;

/** Joins wrapped lines into steps. A line continues the previous one when that one has no sentence ending and either stops on a comma or a word
 *  no sentence ends on, or this one starts like a continuation; lines that carried their own bullet or number always start a new step. */
// words a sentence cannot end on: a line that stops on one continues on the next line, even when that line starts with a number
const DANGLING = /\b(?:at|to|for|in|on|of|and|or|the|a|an|with|until|about|into|than|by|from|over|under|every|each|around|between)$/i;
// words no step ends on, whatever the next line starts with
export const STUCK = /\b(?:the|a|an|and|or|of|with|at|into|from|than|until|between)$/i;
// "20 minutes more.", "350°F", "1/4 inch thick": how long, how hot or how thick is never the beginning of a step
const HOW_LONG = /^[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞–—-]*(?:(?:to|or|more|full|additional)\s+[\d\s./⁄¼½¾⅐-⅞–—-]*){0,6}(?:[°º]|(?:degrees?|minutes?|mins?|hours?|hrs?|seconds?|secs?|days?|weeks?|inch(?:es)?|times)\b)/i;
/** Is this line the rest of the one above it? Nothing goes on across an empty line. */
export function continues(prev, text) {
  if (!prev || !text || /[.!?:]$/.test(prev)) return false;   // a semicolon is a clause break, not the end of a step
  return /^[a-z(\[,;)]/.test(text) || (/[,;]$/.test(prev) || STUCK.test(prev) ? !namesAPart(text, { open: true }) : HOW_LONG.test(text) || (/^[\d¼½¾⅐-⅞]/.test(text) && DANGLING.test(prev)));
}
/**
 * Was the line above full? Text that was printed is broken where the next word had no room; a list somebody typed, or copied from a web page, is
 * broken where the next thing begins. Returns (above, line) => true when the first word of `line` would hardly have fitted above.
 * @param unbroken the text has lines too long for any page: none of its lines was broken for want of room
 */
function full(lines, unbroken) {
  const width = Math.max(0, ...lines.map(breadth));
  return (above, line) => !unbroken && breadth(`${above} ${line.split(' ')[0]}`) > width * 0.95;
}
/** How much room a line takes in print, in letters of common width: an "l" is narrow, an "m" is wide. */
function breadth(line) {
  let n = 0; for (const c of line) n += NARROW.has(c) ? 0.6 : WIDE.has(c) ? 1.65 : /\p{Lu}/u.test(c) ? 1.3 : 1;
  return n;
}
const NARROW = new Set("iljtfrI.,:;'’!|()[]/- "), WIDE = new Set('mwMW@%');
const small = (t) => /^\p{Ll}/u.test(t);
function mergeWrapped(items, unbroken = false) {
  const out = [], noRoom = full(items.map((x) => x.text), unbroken), careless = items.length > 0 && !items[0].mark && small(items[0].text);   // "preheat the oven": whoever begins like this begins every step like this
  items.forEach(({ text, mark }, i) => {
    const prev = out[out.length - 1];
    if (!mark && prev !== undefined && continues(prev, text) && !(careless && small(text) && !/[,;(]$/.test(prev) && !STUCK.test(prev) && !noRoom(items[i - 1].text, text))) out[out.length - 1] = prev.endsWith('-') && /^[a-z]/.test(text) ? prev.slice(0, -1) + text : `${prev} ${text}`;
    else out.push(text);
  });
  return out;
}

// "to taste", "or more", "at room temperature": words that go on with the ingredient above, and ones it cannot end on
const GOES_ON = /^(?:[,;)]|\((?!optional\)\s)|(?:and|or|plus|to|for|at|with|in|into|if|from|but|as|such|see|about|preferably|ideally|divided|softened|melted|optional)\b(?![^:]{0,25}:))/;
const HANGS = /\b(?:and|or|plus|of|with|for|to|in|into|at|about|a|an|the)$/i;
// what an ingredient never ends on when its line is full: "2 cups freshly grated" / "Parmesan cheese"
const UNFINISHED = /\b(?:freshly|finely|roughly|coarsely|thinly|lightly|ground|grated|shredded|unsalted|salted|fresh|dried|frozen|cooked|smoked|cold|hot|warm|large|medium|small|whole|extra|virgin|plain|light|dark|heavy|sweet|black|white|red|green|yellow|brown|golden|all-purpose|self-rising|granulated|powdered|unsweetened|skinless|boneless|baking|cooking|whipping|vanilla|cocoa|olive|vegetable|canola|coconut|almond|sesame|maple|soy|chili|cider|parmesan|cheddar|mozzarella|greek|italian|organic|low-sodium|reduced-sodium|kosher|sea|lemon|lime|chicken|beef|monk|gluten|free|gourmet|room|see|use|your|any|other|not|on|by|if|from|but|as)$/i;
// what begins an ingredient of its own although no amount stands before it: "pinch of salt", "zest from 1 lemon"
const BEGINS = /^(?:(?:a |an |good |small |large |big |generous ){0,6}(?:pinch|handful|dash|splash|squeeze|drizzle|sprinkle|zest|juice|knob)|(?:sea |kosher |table |flaky )?salt|flaky|toasted|nutritional|edible|assorted|additional|extra|optional:|(?:non-?stick |cooking ){0,3}spray|olive oil|ice|honey|water)\b/i;
const CAPITAL_END = /\s\p{Lu}[^\s]*$/u;   // "2 Tablespoons Crushed Nilla": in such a list a capital does not begin anything
// an amount and nothing it is of: "3 tablespoons (21 grams)", "1 cup /"
const AMOUNT_ALONE = /^[\d¼½¾⅐-⅞][\d\s./⁄¼½¾⅐-⅞–-]*(?:(?:to|or)\s[\d\s./⁄¼½¾⅐-⅞–-]+)?\s*(?:x\s)?(?:cups?|c\.?|tablespoons?|tbsps?\.?|tbs\.?|teaspoons?|tsps?\.?|grams?|g|kg|ml|l|lit(?:er|re)s?|ounces?|oz\.?|pounds?|lbs?\.?|fl\.? ?oz\.?|cans?|boxe?s?|packages?|packets?|pkgs?\.?|bottles?|jars?|bags?|sticks?|cloves?|large|medium|small)?\s*(?:\([^)]*\)\s*)?[/+]?$/i;
const LIST_NAME = /^(?=\p{Lu})(?:[Ii]ngredients? for .{2,40}|(?:[\p{L}'’&-]+\s+){1,3}[Ii]ngredients)$/u;   // "Dry ingredients", "Ingredients for the filling": a part of the list
/** The ingredients and the headings of a block of lines: "1 cup butter," and "softened" are one ingredient, "1 egg" and "pinch of salt" are two. */
function ingredientsOf(block, unbroken) {
  // first of all the misread ones: "l cup butter" would seem to be the rest of the line above, and "| cup" would lose its 1
  const items = block.map(fixMisreadOne).map((l) => ({ mark: bullet.test(l), t: l.replace(bullet, '').trim() })).filter((x) => x.t);
  const noRoom = full(items.map((x) => x.t), unbroken), commas = items.filter((x) => x.t.endsWith(',')).length > items.length / 2;   // a comma behind every ingredient says nothing
  const out = [];
  items.forEach(({ mark, t }, i) => {
    const last = out[out.length - 1], above = last && !last.header ? last.text : null, comma = !commas && !!above?.endsWith(',');
    const open = !!above && (above.match(/\(/g) ?? []).length > (above.match(/\)/g) ?? []).length, end = (above ?? '').slice(-60);   // how the line above ends; it can grow long
    const part = namesAPart(t, { capitals: !!last && last.text === last.text.toUpperCase(), open: comma }) || (LIST_NAME.test(t) && !comma && !open && !HANGS.test(end));
    const goesOn = !!above && !part && !mark && !t.endsWith(':') && t.length < 80 && !/^[Il]\d/.test(t)
      && (qtyStart.test(t) ? (open && /^[^(]*\)/.test(t)) || HANGS.test(end) : comma || open || HANGS.test(end) || GOES_ON.test(t)
        || (noRoom(items[i - 1].t, t) && (UNFINISHED.test(end) || AMOUNT_ALONE.test(above) || ((small(t) || CAPITAL_END.test(end)) && !above.endsWith(')') && !BEGINS.test(t)))));
    if (goesOn) { last.text = `${above} ${t}`; return; }
    const header = part || t.endsWith(':') || (t.length < 40 && /^for /i.test(t) && t.split(' ').length <= 4 && !/[\d,]/.test(t)) || (t.length < 40 && t === t.toUpperCase() && [...t].some(isLetter) && !qtyStart.test(t));
    out.push({ text: t, header });
  });
  return out;
}

// a line that is only a step label ("Step 2", "Step 2:") carries no instruction; the next line is that step
const LONE_STEP_LABEL = /^\W*steps?\s*\d{1,2}\s*[.):\-]?\W*$/i;
const HEADING_AT_THE_END = /^(.*\S)\s+(FOR(?: THE)? [A-Z][A-Z '&-]{2,30}:?|For the [\p{L} '&-]{3,30}:)$/u, NOT_ALL_CAPITALS = /\p{Ll}.*\S/u;
/**
 * A line that names the part of the dish what follows belongs to: "FOR THE FRY MIX", "For the sauce", "Dressing:". It is a line of its own,
 * never the end of the line above. capitals: everything around it is in capitals too, so capitals say nothing. open: the line above ends in
 * a comma, so a single word in capitals ("DIVIDED") still belongs to it.
 */
export function namesAPart(t, { capitals = false, open = false } = {}) {
  const words = t.trim().split(/\s+/).length;
  if (t.length >= 50 || words > 7 || qtyStart.test(t) || ![...t].some(isLetter) || /[\d,]/.test(t)) return false;
  if (t.endsWith(':')) return true;
  if (t.length >= 40 || /[.!?;]$/.test(t)) return false;
  return (/^(?:For|FOR) \p{L}/u.test(t) && words <= 6) || (!capitals && t === t.toUpperCase() && !(open && words === 1));
}
/** "1 tsp salt FOR THE FRY MIX": two lines of a page read as one. */
const apartFromHeading = (line) => {
  const cut = Math.max(0, line.length - 80), m = HEADING_AT_THE_END.exec(line.slice(cut)), front = m && line.slice(0, cut) + m[1];   // only the end of a line: a whole page can come as a single one
  return m && NOT_ALL_CAPITALS.test(front) ? [front, m[2]] : [line];
};

// a short line ending in ":" ("Chill the dough:") heads the steps under it; it is not a step itself
const stepHeading = (t) => t.length < 50 && t.endsWith(':') && t.split(/\s+/).length <= 7;

const maxBy = (arr, f) => { let best = arr[0], bs = -Infinity; for (const x of arr) { const v = f(x); if (v > bs) { bs = v; best = x; } } return best; };
const ingLike = (l) => looksLikeIngredient(l) || ingredientLike(l.replace(bullet, ''));
const subHeader = (l) => l.length < 50 && (l.endsWith(':') || (/^for /i.test(l) && l.split(' ').length <= 4 && !/[\d,]/.test(l)));
const stepChars = (b) => b.filter(stepLike).reduce((n, l) => n + l.length, 0);

/** How convincing a block under an "Ingredients" heading is: many ingredient lines, few others, directions right after it. */
function ingScore(b, dirBlocks) {
  const n = b.lines.length; if (!n) return -1;
  const head = b.lines.slice(0, 40); const l = head.filter(ingLike).length;
  const nexts = dirBlocks.map((x) => x.order).filter((o) => o > b.order);
  const next = nexts.length ? Math.min(...nexts) : null;
  return l * Math.sqrt(l / head.length) + (next != null && next - b.order <= n + 2 ? 2.0 : 0.0);
}

// The parts of a text whose words a person picked (engine/livesel.js, linesToText): each stands under the app's own heading, in this order
const PICKED = [['ing', /^ingredients:?$/i], ['dir', /^directions:?$/i], ['note', /^notes:?$/i]];

/**
 * @param picked the words were picked on "Pick the words": every line belongs to the part it stands in, so there is nothing to look for and nothing to cut
 */
export function parse(raw, method = ImportMethod.TEXT, sourceUrl = null, titleHint = null, { picked = false } = {}) {
  return read(raw, method, sourceUrl, titleHint, picked).draft;
}

/**
 * Which lines of a copied web page are its recipe: the number of its name (-1: not found) and those of the rest. Null when the page has no list of
 * ingredients and no steps under headings of their own, or several recipes. "Pick the words" begins with these lines.
 */
export function recipeLines(text) {
  const { rows, recipes } = read(text, ImportMethod.TEXT, null, null, false);
  return rows && recipes < 2 ? { name: nameOnPage(text.split('\n'), rows), rows } : null;
}

function read(raw, method, sourceUrl, titleHint, picked) {
  const first = readWith(raw, method, sourceUrl, titleHint, picked, false); if (picked || first.rows) return first;
  const second = readWith(raw, method, sourceUrl, titleHint, picked, true); return second.rows ? second : first;
}
/** @param wide also the less usual headings count: asked when the usual ones led to nothing */
function readWith(raw, method, sourceUrl, titleHint, picked, wide) {
  const warnings = [];
  const cleaned = cleanPageText(raw.replace(/\u00a0/g, ' '));
  sourceUrl = sourceUrl ?? cleaned.sourceUrl;
  const lines = cleaned.text.split('\n').map((l) => l.trim());
  // a recipe card is often copied with the label on one line and its value on the next ("Cook Time:" / "1 hr 15 mins")
  const below = new Map();   // the line a value was taken from
  for (let i = 0; i < lines.length - 1; i++) {
    if (!lines[i]) continue;
    let next = i + 1;
    while (next < lines.length && !lines[next]) next++;
    const both = factAcross(lines[i], lines[next]);
    if (both) { lines[i] = both; lines[next] = ''; below.set(i, next); }
  }
  const extras = []; let author = null;
  if (!lines.some((l) => l)) {
    return { rows: null, draft: { recipe: Recipe({ sourceUrl, rawSource: raw }), method, confidence: Confidence.LOW, warnings: [warn('recipe', 'No text was found to build a recipe from.', Severity.ERROR)], imageCandidates: [], unplaced: [] } };
  }
  const known = {}, yields = { rank: 0 };   // what the recipe says about itself: times and servings
  const sections = { pre: [], ing: [], dir: [], note: [] };
  let current = 'pre', sawIngHeader = false, sawDirHeader = false;
  const stepNumbers = [];
  // every "Ingredients" / "Directions" heading starts its own block; the best block of each kind is chosen afterwards,
  // so a printed web page's menus and sidebars do not end up in the recipe
  const ingBlocks = [], dirBlocks = [], noteRows = [], factRows = [];
  let order = 0, reached = -1, row = 0;
  const open = (kind) => { current = kind; if (kind === 'ing') sawIngHeader = true; else sawDirHeader = true; (kind === 'ing' ? ingBlocks : dirBlocks).push({ order, lines: [], head: row, at: [] }); };
  /** Takes the times and the servings out of a line that holds nothing else. What its words say beyond the numbers goes to the notes. */
  const takeFacts = (line) => {
    const facts = factsIn(line); if (!facts) return false;
    if (current !== 'pre' && current !== 'ing') { for (const f of facts) if (f.key !== 'other') known[f.key] ??= f.value; return false; }   // among the steps and the notes the line stays where it is
    for (const f of facts) {
      if (f.key === 'servings') { if (f.rank >= yields.rank) { known.servings = f.value; yields.rank = f.rank; } } else if (f.key !== 'other') known[f.key] = f.value;
      if (f.more && !extras.includes(f.text)) extras.push(f.text);
    }
    return true;
  };

  for (const [n, line] of lines.entries()) {
    if (!line) continue;
    order++; row = cleaned.at[n];
    if (current === 'pre') {
      const diff = /^di.{0,3}cult\w*\s*[:\-]\s*(\S.*)$/i.exec(line);
      if (diff && line.length < 60) { extras.push(`Difficulty: ${diff[1].trim()}`); continue; }
      const by = picked ? null : /^by\s+(\S[^:]{1,40})$/i.exec(line);
      if (by && sections.pre.length <= 2 && !/\d/.test(line)) { author = by[1].trim(); continue; }
    }
    if (current !== 'post' && (takeFacts(line) || (current === 'pre' && loneLabel(line)))) { factRows.push(row, ...(below.has(n) ? [cleaned.at[below.get(n)]] : [])); continue; }
    const own = picked ? PICKED.findIndex(([, head]) => head.test(line)) : -1;
    if (own > reached) {
      reached = own; if (PICKED[own][0] === 'note') current = 'note'; else open(PICKED[own][0]);
      continue;
    }
    // a step that wraps onto a line holding one word ("Combine first 6" / "ingredients.") is not a heading
    const wrapsStep = current === 'dir' && /\.$/.test(line) && ((x) => x != null && !/[.!?:;]$/.test(x))(dirBlocks[dirBlocks.length - 1]?.lines.at(-1));
    const more = wide || (picked && current !== 'pre');   // above the list "How to make banana bread" is a name
    const newIng = !wrapsStep && (ingHeader.test(line) || (more && ingLonger.test(line)) || (wide && current !== 'ing' && ingMaybe.test(line))) && !line.toLowerCase().startsWith('for the ');
    const newDir = !wrapsStep && (dirHeader.test(line) || (more && dirLonger.test(line)) || (wide && sawIngHeader && current !== 'dir' && dirMaybe.test(line))) && !STEP_LABEL.test(line);
    if (picked && current !== 'pre') { if (newIng || newDir) continue; }   // the page's own heading, picked along with what stands under it
    else {
      if (newIng) { open('ing'); continue; }
      if (newDir) { open('dir'); continue; }
      if (!wrapsStep && noteHeader.test(line)) { current = 'note'; noteRows.push(row); continue; }
      if ((sawIngHeader || sawDirHeader) && END_HEADER.test(line)) { current = 'post'; continue; }
    }
    if (current === 'post') continue;   // page furniture after the recipe; the full text is still kept in rawSource
    const block = current === 'ing' ? ingBlocks.at(-1) : current === 'dir' ? dirBlocks.at(-1) : null;
    if (block) { block.lines.push(line); block.at.push(row); } else { sections[current].push(line); if (current === 'note') noteRows.push(row); }
  }
  const unplaced = [], used = [], recipes = recipesUnderHeadings(ingBlocks, dirBlocks);   // used: the blocks the recipe is made of, each with how many of its lines, and whether they are steps
  if (ingBlocks.length) {
    const best = maxBy(ingBlocks, (b) => ingScore(b, dirBlocks));
    let chosen = best.lines;
    if (sawDirHeader && !picked) {
      // cut the block where ingredient lines stop; what is cut is kept for review (of a whole printed page only what looks like an ingredient)
      let miss = 0, cutAt = chosen.length;
      for (let i = 0; i < chosen.length; i++) {
        const l = chosen[i];
        if (ingLike(l) || subHeader(l)) miss = 0;
        else if (l.length > 140 || ++miss === 5) { cutAt = i - (l.length > 140 ? 0 : 4); break; }
      }
      if (cutAt < chosen.length && chosen.slice(0, cutAt).filter(ingLike).length >= 2) { const rest = chosen.slice(cutAt); unplaced.push(...(rest.length <= 40 ? rest.filter((l) => /\p{L}/u.test(l)) : rest.filter(ingLike).slice(0, 8))); chosen = chosen.slice(0, cutAt); }
      used.push([best, best.lines.length - chosen.length <= REST ? best.lines.length : chosen.length]);   // a few lines without amounts at the end still belong to the list
      // further blocks that are clearly ingredient lists (a recipe in parts), unless they repeat the chosen one
      const seen = new Set(chosen);
      ingBlocks.filter((b) => b !== best && b.lines.length >= 2 && b.lines.filter(ingLike).length >= b.lines.length * 0.7 && b.lines.length <= 40 && b.lines.filter((l) => seen.has(l)).length < b.lines.length * 0.5)
        .sort((a, b) => a.order - b.order).forEach((b) => { used.push([b, b.lines.length]); chosen = b.order < best.order ? [...b.lines, ...chosen] : [...chosen, ...b.lines]; });
    }
    sections.ing.push(...chosen);
  }
  if (dirBlocks.length) {
    const top = ingBlocks.length ? maxBy(ingBlocks, (b) => ingScore(b, dirBlocks)) : null;
    const ingAt = top ? top.order : 0;
    const after = dirBlocks.filter((b) => b.order > ingAt && stepChars(b.lines) > 0);
    const best = after[0] ?? maxBy(dirBlocks, (b) => stepChars(b.lines));
    let chosen = best.lines;
    // trailing menu-like lines (short, not sentences) after the last real step are page furniture
    let lastStep = -1; if (!picked) for (let i = chosen.length - 1; i >= 0; i--) if (stepLike(chosen[i]) || stepNum.test(chosen[i])) { lastStep = i; break; }
    if (lastStep >= 0 && chosen.length - lastStep > 4) chosen = chosen.slice(0, lastStep + 1);
    // a long run of short lines in the middle is a menu or an advert block, not a step
    let run = 0, cut = -1;
    if (!picked) for (let i = 0; i < chosen.length; i++) { const l = chosen[i]; if (l.length < 25 && !stepNum.test(l) && !subHeader(l) && !/[.!]$/.test(l)) { if (++run === 6) { cut = i - 5; break; } } else run = 0; }
    if (cut > 0 && chosen.slice(0, cut).some(stepLike)) chosen = chosen.slice(0, cut);
    used.push([best, chosen.length, true]);
    chosen.forEach((l) => { const m = LEADING_STEP_NUMBER.exec(l); if (m) stepNumbers.push(parseInt(m[1], 10)); });
    sections.dir.push(...chosen);
  }

  let above = 0;   // lines of the page above the name
  if (!picked) { while (above < sections.pre.length && ofThePage(sections.pre[above])) above++; if (above === sections.pre.length) above = 0; sections.pre = sections.pre.slice(above); }
  if (!picked && !sawIngHeader && !sawDirHeader) {
    const pre = sections.pre;
    const title = pre.find((l) => !looksLikeIngredient(l) && l.length < 100);
    const body = pre.filter((l) => l !== title);
    sections.pre = title !== undefined ? [title] : [];
    for (const l of body) (looksLikeIngredient(l) && l.length < 120 ? sections.ing : sections.dir).push(l);
  } else if (sawIngHeader && !sawDirHeader && sections.dir.length === 0) {
    const ing = sections.ing;
    const split = ing.findIndex((l) => !looksLikeIngredient(l) && l.length > 40);
    if (split > 0) { const tail = ing.splice(split); sections.dir.push(...tail); }
  }

  if (known.bake != null && known.cook != null && known.bake !== known.cook && !extras.some((x) => /^\W*bak/i.test(x))) extras.push(`Bake time: ${known.bake} minutes`);
  if (picked) { const name = sections.pre.findIndex((l) => !/^[^\p{L}\p{N}]*(?:\p{L}+\s+)?time\s*:/iu.test(l)); extras.push(...sections.pre.filter((_, i) => i !== name)); sections.pre = name < 0 ? [] : [sections.pre[name]]; }
  const hint = titleHint ?? cleaned.titleHint;
  const pagePrint = above + sections.pre.length > 12;   // a whole printed page: what precedes the recipe is mostly menus
  const rows = sawIngHeader && sawDirHeader && !picked ? rowsOf(used, factRows, noteRows) : null, named = pagePrint && hint == null && rows ? nameOnPage(raw.split('\n'), rows) : -1;
  const titleLine = named >= 0 ? raw.split('\n')[named].trim() : sections.pre.find((l) => l.length < 120);
  const title = hint ? cleanTitle(hint) : titleLine !== undefined ? cleanTitle(titleLine) : '';
  const unbroken = Math.max(...lines.map((l) => l.length)) > 120;   // a text with such a line was never broken to fit a page
  const ingredients = ingredientsOf(sections.ing.flatMap(apartFromHeading), unbroken).map(({ text: t, header }) => Ingredient({ text: header ? trimSet(t, [':']).trim() : t, header }));
  const stepLines = mergeWrapped(sections.dir.filter((l) => !LONE_STEP_LABEL.test(l)).map((l) => ({ text: l.replace(bullet, '').replace(stepNum, '').trim(), mark: bullet.test(l) || stepNum.test(l) })).filter((x) => x.text), unbroken);
  const capitals = stepLines.filter((t) => t === t.toUpperCase()).length * 2 > stepLines.length;
  const directions = stepLines
    .map((t) => (stepHeading(t) || namesAPart(t, { capitals }) ? Direction({ text: trimSet(t, [':']).trim(), header: true }) : Direction({ text: tidyAmounts(t), timerSeconds: timerSeconds(t) })));
  let host = null; if (sourceUrl) { try { host = new URL(sourceUrl).host.replace(/^www\./, '') || null; } catch { host = null; } }
  const notes = [...(author && sourceUrl ? [`By ${author}`] : []), ...extras, ...sections.note.map((l) => l.replace(bullet, '').trim())].join('\n');
  const intro = pagePrint ? '' : (hint == null ? sections.pre.slice(1) : sections.pre.filter((l) => cleanTitle(l) !== title)).join(' ').trim();

  if (!title) warnings.push(warn('title', "We couldn’t tell what this recipe is called. Please add a title."));
  if (!ingredients.some((i) => !i.header)) warnings.push(warn('ingredients', 'No ingredients were recognized. Check the ingredients list.'));
  if (!directions.some((d) => !d.header)) warnings.push(warn('directions', 'No directions were recognized. Check the directions.'));
  warnings.push(warn('recipe', method === ImportMethod.OCR ? 'Text was read from a photo or file and may contain mistakes. Please check quantities and steps.' : 'Recipe text was interpreted automatically. Please check each field.', Severity.INFO));
  // numbered steps that skip a number mean a step was lost on the way in
  const distinct = [...new Set(stepNumbers)];
  if (distinct.length >= 3 && distinct.every((v, i) => i === 0 || distinct[i - 1] < v) && distinct[0] === 1) {
    const missing = []; for (let n = 1; n <= distinct[distinct.length - 1]; n++) if (!distinct.includes(n)) missing.push(n);
    if (missing.length && missing.length <= 5) warnings.push(warn('directions', `Step${missing.length === 1 ? '' : 's'} ${missing.join(', ')} ${missing.length === 1 ? 'seems' : 'seem'} to be missing: the numbering jumps. Compare with the original.`));
  }

  const confidence = title && ingredients.length && directions.length && (sawIngHeader || sawDirHeader) && method !== ImportMethod.OCR ? Confidence.MEDIUM : Confidence.LOW;
  const recipe = Recipe({ title, description: intro, notes, sourceUrl, sourceName: host ?? author, prepMinutes: known.prep ?? null, cookMinutes: known.cook ?? known.bake ?? null, totalMinutes: known.total ?? null, servings: known.servings ?? null, ingredients, directions, rawSource: raw });
  return { draft: validate({ recipe, method, confidence, warnings, imageCandidates: [], unplaced: [...new Set(unplaced)] }), rows, recipes };
}

/** A chapter of a cookbook, or the book itself: "Soups & Salads", "The Smith Family Cookbook". It is no name when one stands below it. */
const PARTS = 'appetizers?|starters|snacks|beverages|drinks|breads|breakfasts?|brunch|lunch(?:es)?|dinners|soups|stews|salads|dressings|sandwiches|dish(?:es)?|courses?|entr[eé]es|meats?|poultry|seafood|fish|vegetables|sides|sauces|desserts?|cakes|cookies|pies|candies|sweets|holidays?|miscellaneous';
export const CHAPTER = new RegExp(`^(?=.*\\b(?:${PARTS})\\b)\\W*(?:(?:hearty|easy|quick|holiday|christmas|family|our|favorite|main|side|first|sweet|savory|homemade|other)\\s+){0,6}(?:(?:${PARTS}|rolls|biscuits|muffins|beef|pork|chicken|pasta|rice|eggs|cheese|casseroles|relishes|pickles|brownies|bars|pastries|puddings)(?:\\s*(?:,|&|\\band\\b|\\/|\\+|-)\\s*|\\W*$)){1,40}$|\\b(?:cook\\s?books?|recipes|recipe (?:book|box|collection))\\W*$`, 'i');
/** Words that tell a dish from a person: "Beef Stew" and "Rose Miller". */
export const DISH = /\b(?:soups?|stews?|salads?|sandwich(?:es)?|cakes?|cupcakes?|pies?|tarts?|breads?|rolls?|buns?|biscuits?|muffins?|pancakes?|waffles?|cookies|brownies|bars|fudge|candy|pudding|custard|cobbler|crisp|casseroles?|chili|curry|pasta|spaghetti|noodles|lasagna|pizza|tacos|rice|beans|potatoes|slaw|dip|sauce|gravy|dressing|jam|jelly|relish|pickles|punch|tea|chicken|turkey|beef|pork|ham|lamb|meat\s?loaf|meatballs|fish|salmon|shrimp|eggs?|omelet|cheese|roast|steaks?|ribs|squares|balls|bake)\b/i;
/** Lines of a page that are never the name of its recipe. */
const NO_NAME = /^\W*(?:home|search|menu|(?:skip|jump|scroll|back|go|join) to .*|print.*|pin\b.*|save.*|share.*|rate\b.*|follow.*|view all|notes?|about\b.*|equipment|ingredients?\b.*|instructions?|directions?|method|tips?\b.*|.*\?|.*\brecipes|recipe|by\b.*|written by\b.*|(?:last )?(?:updated|published|posted|modified)\b.*|categor.*|(?:gluten|dairy|nut|egg|grain|sugar)[ -]free|vegan|vegetarian|keto|paleo|whole30|low[ -]carb|(?:prep|cook|bake|total|active|chill|rest|additional)(?:ing)? ?(?:time)?|(?:course|cuisine|keywords?|author)\b.*|.*\b(?:comments?|reviews?|votes?|ratings?|newsletters?|cook ?books?|privacy|policy|contact|subscribe|log ?in|sign (?:in|up)|minutes?|mins?|hours?|servings?|calories|copyright|advertisement|disclosure|classes|facebook)\b.*)\W*$/i;
const SMALL_WORDS = new Set('the a an and or of with in on for to from my your our best easy quick simple homemade recipe recipes how make made'.split(' '));
/**
 * The line of a copied web page that names its recipe, or -1. It stands above the list, mostly more than once (over the page and on the recipe card), and
 * its words come back among the ingredients and the steps.
 */
function nameOnPage(lines, rows) {
  const first = rows[0], used = new Set(rows), tokens = lines.slice(0, 3000).map((l) => l.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? []), all = tokens.map((w) => w.join(' ')), said = new Set(rows.slice(1).flatMap((i) => tokens[i] ?? []));
  let best = -1, most = -Infinity;
  for (let i = 0; i < Math.min(first, all.length); i++) {
    const t = lines[i].trim(), w = tokens[i], key = all[i];
    if (!key || used.has(i) || t.length < 4 || t.length > 110 || w.length > 16 || (/[.!?]$/.test(t) && t.length > 60) || /[:;,]$/.test(t) || !/^\P{L}*\P{Ll}/u.test(t) || NO_NAME.test(t) || CHAPTER.test(t) || looksLikeIngredient(t)) continue;
    const core = w.filter((x) => x.length > 2 && !SMALL_WORDS.has(x) && !/^\d+$/.test(x)); if (!core.length) continue;
    let times = 0; for (const a of all) if (a === key) times += 1; else if (w.length > 1 && a.length < 200 && ` ${a} `.includes(` ${key} `)) times += 0.6;
    const known = core.filter((x) => said.has(x) || said.has(x.replace(/e?s$/, '')) || said.has(`${x}s`)).length / core.length;
    const score = 0.8 * Math.min(4, times) + 2 * known + (first - i <= 15 ? 2.5 : first - i <= 45 ? 1.7 : 0) - 0.13 * Math.max(0, w.length - 8) - (core.length === 1 ? 2 : 0) + (DISH.test(t) ? 1 : 0);
    if (score >= most) { most = score; best = i; }
  }
  return best;
}

/** So many lines without amounts may end a list of ingredients ("Fresh herbs", "Fried shallots"). */
const REST = 10;
/** How many different recipes the text holds, each with a list of ingredients and steps under headings of their own. */
function recipesUnderHeadings(ingBlocks, dirBlocks) {
  const lists = ingBlocks.filter((b) => b.lines.filter(ingLike).length >= 3), seen = new Set(); let n = 0;
  lists.forEach((b, i) => {
    const end = lists[i + 1]?.order ?? Infinity; if (!dirBlocks.some((d) => d.order > b.order && d.order < end && stepChars(d.lines) >= 40)) return;
    if (b.lines.filter((l) => seen.has(l)).length >= b.lines.length * 0.5) return;   // the same recipe once more
    n++; for (const l of b.lines) seen.add(l);
  });
  return n;
}
/** The numbers of the lines the recipe is made of: its blocks with their headings, the times above or in them, and the notes right below. */
function rowsOf(used, facts, notes) {
  const blocks = used.filter(([, n]) => n > 0); if (!blocks.some(([b, n, steps]) => !steps && b.lines.slice(0, n).filter(ingLike).length >= 3) || !blocks.some(([b, n, steps]) => steps && stepChars(b.lines.slice(0, n)) >= 40)) return null;
  const rows = new Set(blocks.flatMap(([b, n]) => [b.head, ...b.at.slice(0, n)])), first = Math.min(...rows), last = Math.max(...rows);
  for (const r of facts) if (r >= first - 30 && r <= last) rows.add(r);
  const near = notes.findIndex((r) => r > last && r <= last + 12); if (near >= 0) for (let i = near; i < notes.length && i < near + 9 && notes[i] <= notes[near] + 16; i++) rows.add(notes[i]);
  return [...rows].sort((a, b) => a - b);
}
