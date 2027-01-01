// Live-page word selection (Paste Recipe URL, when the page has no recipe data): the pure rules. No DOM in this file, so it runs under
// node --test. tools/swift/livepage.js (the script injected into the in-app browser's web page) is built from this file plus the
// page-side code (tools/patch_ios.py and tools/e2e-livepage.cjs both do that), so the app and the tests share one set of rules.
//
// Everything the person does is a list of actions; resolve() replays the list, so undo and redo are just a shorter or longer list
// (the same idea as engine/recstate.js, the blue-word review). Actions, each one undo step:
//   box ... a rectangle: every word inside takes the box's category (guessed when the box is made)
//   cat ... the person picked another category for the latest box: the words that box still owns change colour
//   mark .. a horizontal swipe: to the right adds the words it touches in the active category, to the left removes them
// A word is identified by an id the page keeps stable (text node + offset), so a category stays with its word when the page scrolls.

export const CATEGORIES = [
  { id: 'title', label: 'Title', color: '#1E7B46' },
  { id: 'notes', label: 'Notes', color: '#7A4FB5' },
  { id: 'time', label: 'Time & servings', color: '#1F6FB8' },
  { id: 'ingredients', label: 'Ingredients', color: '#C24E1B' },
  { id: 'steps', label: 'Steps', color: '#8A6A00' },
];
/** The order the picker loops through, and the order used when a guess is not confident. */
export const SEQUENCE = CATEGORIES.map((c) => c.id);
export const categoryOf = (id) => CATEGORIES.find((c) => c.id === id) || CATEGORIES[0];
/** The next (dir = 1) or previous (dir = -1) category, looping at both ends. */
export const cycle = (id, dir = 1) => { const i = Math.max(0, SEQUENCE.indexOf(id)); return SEQUENCE[(i + (dir < 0 ? -1 : 1) + SEQUENCE.length) % SEQUENCE.length]; };

// ---------------------------------------------------------------------------------------------------- geometry
// A word: { id, text, x, y, w, h, order, blk, head }  (page coordinates; order = reading order; blk = its block of text; head = in a heading)
const centre = (w) => ({ x: w.x + w.w / 2, y: w.y + w.h / 2 });

/** The words whose middle lies inside the rectangle { x, y, w, h }. */
export function wordsInRect(words, r) {
  const out = [];
  for (const w of words) { const c = centre(w); if (c.x >= r.x && c.x <= r.x + r.w && c.y >= r.y && c.y <= r.y + r.h) out.push(w); }
  return out;
}

/**
 * The words a horizontal swipe touches. Like the blue-word review, a swipe only touches the line it started on: the words on that line
 * whose middle lies between where the finger started and where it is now. path = [{ x, y }] in page coordinates.
 */
export function swipeWords(words, path) {
  if (!path || path.length < 2) return [];
  const a = path[0], b = path[path.length - 1];
  let best = null, bestD = Infinity;
  for (const w of words) {
    const dy = a.y < w.y ? w.y - a.y : a.y > w.y + w.h ? a.y - (w.y + w.h) : 0;
    const dx = a.x < w.x ? w.x - a.x : a.x > w.x + w.w ? a.x - (w.x + w.w) : 0;
    const d = dy * 3 + dx; if (dy <= w.h * 0.6 && dx < 60 && d < bestD) { best = w; bestD = d; }
  }
  if (!best) return [];
  const cy = centre(best).y, lo = Math.min(a.x, b.x), hi = Math.max(a.x, b.x);
  return words.filter((w) => { const c = centre(w); return Math.abs(c.y - cy) <= best.h * 0.55 && c.x >= lo - 1 && c.x <= hi + 1; });
}
export const swipeMode = (path) => (path && path.length > 1 && path[path.length - 1].x < path[0].x ? 'remove' : 'add');

// ---------------------------------------------------------------------------------------------------- the guess
const DURATION = /\b\d+(?:[.,]\d+)?\s*(?:-|–|to)?\s*(?:\d+\s*)?(?:min(?:ute)?s?|hrs?|hours?|days?)\b/i;
const TIME_WORDS = /\b(prep(?:aration)?|cook(?:ing)?|total|bake|baking|chill|rest|ready in|marinate|active|inactive|servings?|serves|yield|makes)\b/i;
const QTY = /^(?:\d+(?:[./]\d+)?(?:\s+\d\/\d)?|[¼½¾⅓⅔⅛]|a|an|one|two|three|half)\b/i;
const UNIT = /\b(cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|lbs?|pounds?|g|grams?|kg|ml|l|liters?|cloves?|pinch|dash|cans?|sticks?|slices?|pieces?|large|medium|small|packages?|bunch|sprigs?)\b/i;
const VERBS = /^(?:\d+[.)]\s*)?(?:preheat|mix|stir|add|bake|heat|combine|place|cook|bring|serve|whisk|pour|cut|chop|season|remove|let|cover|reduce|simmer|drain|spread|fold|beat|top|transfer|set|in a|in the|using|meanwhile|once|when|after|cream|melt|toss|grease|line|sprinkle|brush|slice|dice|mash|knead|roll|boil|fry|saut[eé]|grill|roast|rinse|wash|peel|stir|blend|process|garnish|taste|continue|repeat|divide|arrange|layer|return|allow)(?!\p{L})/iu;
const NOTE = /^(?:notes?|tips?|chef'?s? notes?|storage|storing|make[- ]ahead|variations?|substitut\w+|recipe notes?|nutrition)\b/i;

/** The words of each block (reading order), as strings. */
function blocksOf(words) {
  const by = new Map();
  for (const w of [...words].sort((p, q) => p.order - q.order)) { if (!by.has(w.blk)) by.set(w.blk, []); by.get(w.blk).push(w.text); }
  return [...by.values()].map((a) => a.join(' ').trim()).filter(Boolean);
}

/**
 * The best guess at what the words in a box are. Returns { id, confident, scores }. When no category stands out, `id` is the next one in
 * the default sequence after `previous` (Title first), and confident is false.
 */
export function guessCategory(words, previous = null) {
  const sc = { title: 0, notes: 0, time: 0, ingredients: 0, steps: 0 };
  const blocks = blocksOf(words), n = Math.max(1, blocks.length), text = blocks.join(' ');
  const count = words.length;
  if (count) {
    const heads = words.filter((w) => w.head).length / count;
    if (heads >= 0.6 && count <= 14 && !/\d/.test(text)) sc.title += 3;
    if (heads >= 0.6 && count <= 14 && words.some((w) => w.h1)) sc.title += 1;
    const dur = blocks.filter((b) => DURATION.test(b)).length, tw = blocks.filter((b) => TIME_WORDS.test(b)).length;
    if (count <= 30 && dur && tw) sc.time += 3 + (dur === n ? 1 : 0); else if (count <= 20 && dur) sc.time += 2;
    const ing = blocks.filter((b) => QTY.test(b) && UNIT.test(b)).length / n, qty = blocks.filter((b) => QTY.test(b)).length / n;
    if (ing >= 0.5) sc.ingredients += 4; else if (ing >= 0.3 || (qty >= 0.6 && n >= 3)) sc.ingredients += 2;
    if (/^ingredients?\b/i.test(text)) sc.ingredients += 2;
    const verbs = blocks.filter((b) => VERBS.test(b)).length / n, long = blocks.filter((b) => b.split(/\s+/).length >= 8).length / n;
    if (verbs >= 0.5 && long >= 0.5) sc.steps += 4; else if (verbs >= 0.5 || (long >= 0.7 && n >= 2)) sc.steps += 2;
    if (/^(?:instructions?|directions?|method|steps?|preparation)\b/i.test(text)) sc.steps += 2;
    if (blocks.filter((b) => /^\d+[.)]\s/.test(b)).length >= 2) sc.steps += 2;
    if (blocks.some((b) => NOTE.test(b))) sc.notes += 4;
  }
  const ranked = Object.entries(sc).sort((a, b) => b[1] - a[1]);
  const [top, second] = ranked;
  if (top[1] >= 3 && top[1] - second[1] >= 2) return { id: top[0], confident: true, scores: sc };
  return { id: previous ? cycle(previous, 1) : SEQUENCE[0], confident: false, scores: sc };
}

// ---------------------------------------------------------------------------------------------------- the action list
/**
 * Replays the actions. Returns { cats: Map(wordId -> categoryId), active, lastBox, chosen }.
 * The newest box wins: a word inside two boxes belongs to the one made later; words outside it keep what they had. Picking another
 * category for a box only changes the words that box still owns (a newer box, or a swipe, may have taken some).
 * `initial` (wordId -> categoryId) is where the person starts (the app's own guess in the review screens); `active` is the category a
 * swipe uses before any box or choice was made. `chosen` says whether the person has made a box or picked a category yet.
 */
export function resolve(actions, { initial = null, active: startActive = SEQUENCE[0] } = {}) {
  const cats = new Map(initial || []), owner = new Map(), boxCat = new Map();
  let active = startActive, lastBox = null, chosen = false;
  actions.forEach((a, i) => {
    if (a.type === 'box') {
      const cat = a.cat || active; chosen = true;
      boxCat.set(a.id, cat); lastBox = a.id; active = cat;
      for (const id of a.ids) { cats.set(id, cat); owner.set(id, a.id); }
    } else if (a.type === 'cat') {
      if (!boxCat.has(a.boxId)) return;
      chosen = true;
      boxCat.set(a.boxId, a.cat);
      if (a.boxId === lastBox) active = a.cat;
      for (const [id, o] of owner) if (o === a.boxId) cats.set(id, a.cat);
    } else if (a.type === 'mark') {
      if (a.mode === 'remove') { for (const id of a.ids) { cats.delete(id); owner.delete(id); } }
      else { const cat = a.cat || active; for (const id of a.ids) { cats.set(id, cat); owner.set(id, `m${i}`); } }
    }
  });
  return { cats, active, lastBox, chosen };
}

// ---------------------------------------------------------------------------------------------------- the result
/** The selected words as lines of one category each, in reading order: [{ cat, text }]. A line is one block of the page (a list item, a paragraph). */
export function assemble(words, cats) {
  const lines = [];
  let cur = null;
  for (const w of [...words].sort((a, b) => a.order - b.order)) {
    const cat = cats.get(w.id); if (!cat) { continue; }
    if (cur && cur.blk === w.blk && cur.cat === cat) cur.words.push(w.text);
    else { cur = { cat, blk: w.blk, words: [w.text] }; lines.push(cur); }
  }
  return lines.map((l) => ({ cat: l.cat, text: l.words.join(' ').replace(/\s+/g, ' ').trim() })).filter((l) => l.text);
}

/** A line that is only a section heading ("Ingredients"): the text below puts its own headings in, so a selected one is not repeated. */
const HEADING_ONLY = /^\W*(ingredients?|directions?|instructions?|method|steps?|preparation|notes?|tips?)\W*$/i;
/**
 * Times printed on one line ("Prep Time: 5 minutes Bake Time: 60 minutes") are cut before each label, one per line, so each is read on its own. A label is one
 * only in front of a colon, the word "time" or a number: "20 minutes plus chilling" is one time.
 */
const TIME_SPLIT = /\s+(?=(?:prep(?:aration)?|cook(?:ing)?|bake|baking|total|cool(?:ing)?|chill(?:ing)?|rest(?:ing)?|marinat(?:e|ing)|active|inactive|additional|yields?|serves|servings?|makes)(?:\s+time\b|\s*:)|(?:prep|cook|total|yields?|serves|makes)\s+\d)/i;

/**
 * The plain text the importer reads (the same text the blue-word review used to hand over): the title, the times, then Ingredients,
 * Directions and Notes under headings the parser knows. Order within each part is the page's order.
 */
export function linesToText(lines) {
  const of = (c) => lines.filter((l) => l.cat === c).flatMap((l) => (c === 'time' ? l.text.split(TIME_SPLIT) : [l.text]))
    .map((t) => t.trim()).filter((t) => t && !(c !== 'title' && c !== 'time' && HEADING_ONLY.test(t)));
  const out = [];
  const title = of('title'); if (title.length) out.push(title.join(' '));
  const time = of('time'); if (time.length) out.push(time.join('\n'));
  const ing = of('ingredients'); if (ing.length) out.push(['Ingredients', ...ing].join('\n'));
  const steps = of('steps'); if (steps.length) out.push(['Directions', ...steps].join('\n'));
  const notes = of('notes'); if (notes.length) out.push(['Notes', ...notes].join('\n'));
  return out.join('\n\n');
}
