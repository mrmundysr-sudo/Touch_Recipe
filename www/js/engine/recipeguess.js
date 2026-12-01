// Screen-recording import: the app's first opinion of where the recipe is. Lines inside the guess get a black bubble; everything
// else is left as the original picture. The person's swipe is the final word: this guess only decides what is drawn first.
// Pure logic: no DOM.
import { ingredientLike } from './pagescan.js';
import { looksLikeIngredient } from './textparser.js';
import { guessCategory } from './livesel.js';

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

// ---------------------------------------------------------------------------------------------------- categories
// The review screens colour every kept word by what it is (title, notes, time, ingredients, steps). These rules give the app's own
// first answer, so a photo or PDF of a plain recipe arrives already sorted; the person fixes the rest with the box tool and picker.
/** Which part of the recipe a heading line starts ("Ingredients" → ingredients), or null for a sub-heading ("For the sauce"). */
const sectionOf = (t) => (/ingredient|what you.?ll need|you will need/i.test(t) ? 'ingredients' : /direction|instruction|method|preparation|procedure|steps?\b/i.test(t) ? 'steps' : /\b(notes?|tips?)\b/i.test(t) ? 'notes' : null);

/**
 * A category for each of the kept lines, in reading order (texts = the lines' text). A heading sets the section that follows it; the
 * first short line before any section is the title; lines that read like a step or an ingredient say so; a line that is neither
 * stays in the section it is in (a wrapped line carries on its item) and, before any section, is a note.
 */
export function catsForLines(texts) {
  let section = null, titled = false;
  return texts.map((text) => {
    const k = lineKind(text); const t = String(text || '').trim();
    if (k === 'heading') { const s = sectionOf(t); if (s) section = s; return section || 'ingredients'; }
    if (k === 'meta') return 'time';
    if (k === 'step') return section === 'notes' ? 'notes' : 'steps';
    if (k === 'ingredient') return section === 'notes' ? 'notes' : 'ingredients';
    if (!titled && !section && t.length <= 70 && !/[.!?]$/.test(t)) { titled = true; return 'title'; }
    return section || 'notes';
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
