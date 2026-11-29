// Screen-recording import: the app's first opinion of where the recipe is. Lines inside the guess get a black bubble; everything
// else is left as the original picture. The person's swipe is the final word: this guess only decides what is drawn first.
// Pure logic: no DOM.
import { ingredientLike } from './pagescan.js';
import { looksLikeIngredient } from './textparser.js';

const HEADING = /^\W*(ingredients?|directions?|instructions?|method|preparation|procedure|what you.?ll need|you will need|for the [a-z ,'-]{2,40}|notes?|tips?|steps?)\W*$/i;
const META = /^\W*(prep(aration)?( time)?|cook(ing)?( time)?|total( time)?|serves?|servings?|yields?|makes|oven|temperature)\b/i;
const JUNK = /(https?:\/\/|www\.|\.com\b|#\w|(^|\s)@\w|\bfollow\b|\bsubscribe\b|\bsponsored\b|\badd to cart\b|\bshop now\b|see more|view all|\bcomments?\b|\bshares?\b|\d+(\.\d+)?\s?[km]?\s+(likes|views)\b|\b\d+\s?(h|m|d|w|hr|min|mins|hours?|days?|weeks?)\s+ago\b|^\W*(like|reply|send|share|save)\W*$)/i;
const NUMBERED = /^\W*(step\s*)?\d{1,2}\s*[.):-]\s*\S/i;
const VERBS = ['add', 'bake', 'beat', 'blend', 'boil', 'bring', 'broil', 'brown', 'chill', 'chop', 'combine', 'cook', 'cover', 'cream', 'cut', 'drain', 'drizzle', 'fold', 'fry', 'garnish', 'grate', 'grill', 'heat', 'knead', 'let', 'marinate', 'mash', 'melt', 'mix', 'place', 'pour', 'preheat', 'put', 'reduce', 'remove', 'rest', 'roast', 'roll', 'saute', 'sauté', 'season', 'serve', 'set', 'simmer', 'slice', 'spread', 'sprinkle', 'stir', 'toss', 'top', 'transfer', 'turn', 'whisk', 'wash', 'dice', 'mince', 'rinse', 'spoon', 'layer', 'repeat', 'enjoy'];
const VERB_RE = new RegExp(`^\\W*(?:then\\s+)?(?:${VERBS.join('|')})\\b`, 'i');

export const isJunk = (t) => JUNK.test(t);
export function lineKind(text) {
  const t = String(text || '').trim();
  if (!t) return 'blank';
  if (JUNK.test(t)) return 'junk';
  if (HEADING.test(t)) return 'heading';
  if (META.test(t)) return 'meta';
  if (NUMBERED.test(t) || (VERB_RE.test(t) && t.length >= 18)) return 'step';
  if (looksLikeIngredient(t) || ingredientLike(t)) return 'ingredient';
  return 'other';
}

/**
 * Marks `line.bubbled` on every visible line of the document in place and returns { first, last, count }.
 * Recipe lines cluster: the biggest cluster of heading/ingredient/step lines (positives no more than `gap` lines apart) becomes the
 * recipe. The lines between its ends are bubbled (junk lines excluded); one short title-like line just above it is bubbled too.
 */
export function guessRecipe(doc, { gap = 4 } = {}) {
  const lines = [];
  for (const f of doc.frames) for (const l of f.lines) if (!l.hidden) lines.push(l);
  const kinds = lines.map((l) => lineKind(l.text));
  const pos = [];
  kinds.forEach((k, i) => { if (k === 'heading' || k === 'ingredient' || k === 'step' || k === 'meta') pos.push(i); });
  for (const l of lines) l.bubbled = false;
  if (!pos.length) return { first: -1, last: -1, count: 0 };
  const clusters = [[pos[0]]];
  for (let p = 1; p < pos.length; p++) {
    const c = clusters[clusters.length - 1];
    // junk between two lines does not count toward the distance: it is just in the way
    let between = 0; for (let i = c[c.length - 1] + 1; i < pos[p]; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank') between++;
    if (between <= gap) c.push(pos[p]); else clusters.push([pos[p]]);
  }
  const best = clusters.reduce((a, b) => (b.length > a.length ? b : a), clusters[0]);
  let first = best[0]; const last = best[best.length - 1];
  const above = first - 1;
  if (above >= 0 && kinds[above] === 'other' && lines[above].text.trim().length <= 60 && !/[.!?]$/.test(lines[above].text.trim())) first = above;
  let count = 0;
  for (let i = first; i <= last; i++) if (kinds[i] !== 'junk' && kinds[i] !== 'blank') { lines[i].bubbled = true; count++; }
  return { first, last, count };
}
