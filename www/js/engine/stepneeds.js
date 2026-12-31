// Port of core/cook/StepNeeds.kt: which ingredients a step talks about, so Cook Mode can put them, with their amounts, right beside the step.
// It only ever points at lines of the recipe; it never guesses an amount for one step out of a shared one. tests/stepneeds.test.mjs has the Android app's cases.
import { normalizeKey, parse } from './grocery.js';
import { parseLeading, at } from './quantity.js';
import { Units } from './units.js';

/** Words that describe an ingredient but never name it on their own ("add the dry…", "the large…"). */
const describing = new Set(('all purpose plain self rising raising kosher sea table iodized unsalted salted white brown black red green yellow purple golden sweet hot cold warm dry dried ground crushed canned whole half '
  + 'heavy light low fat free sodium reduced lean virgin extra pure granulated caster powdered superfine flaky italian french greek chinese japanese mexican spanish thai english baby young old firm soft silken '
  + 'smoked toasted roasted cooked uncooked frozen thawed instant quick active organic natural unsweetened sweetened semisweet bittersweet good quality favorite favourite your additional more such as like '
  + 'in with without for from into each per used needed total weight size inch piece cut left leftover beaten juiced zested quartered halved cubed trimmed rinsed drained seeded pitted cored crumbled torn picked washed skin on bone').split(' '));
/** Parts and forms: they name an ingredient only when nothing better in its name does. */
const form = new Set(['leaf', 'clove', 'breast', 'thigh', 'fillet', 'powder', 'juice', 'zest', 'extract', 'stock', 'broth', 'sauce', 'paste', 'seed', 'flake', 'sprig', 'stalk', 'stick', 'head', 'slice', 'wedge', 'chunk', 'chip', 'crumb', 'mix', 'cube',
  'strip', 'rind', 'peel', 'essence', 'puree', 'oil', 'cream', 'cheese', 'vinegar', 'syrup', 'water', 'milk', 'root', 'bulb', 'kernel', 'bean', 'nut', 'wine', 'bread']);

const words = (text) => normalizeKey(text.replace(/[-/]/g, ' ').replace(/,/g, ' ')).split(' ').filter((w) => w.length > 1);

function named(list) {
  return list.filter((i) => !i.header).map((ing) => {
    const all = words(parse(ing.text).name.split(',')[0].replace(/\([^)]*\)/g, ' ')), names = all.filter((w) => !describing.has(w)), strong = names.filter((w) => !form.has(w));
    return { ing, all, names, strong: strong.length ? strong : names };
  }).filter((n) => n.names.length);
}

function find(step, ings) {
  const tokens = words(step), hit = new Set(); if (!tokens.length) return hit;
  const used = tokens.map(() => false);
  // whole names first, the longest ones before the shorter: "peanut butter" must not also count as "butter"
  for (const n of [...ings].sort((a, b) => b.names.length - a.names.length)) {
    const phrase = n.names; if (phrase.length < 2 && n.strong.length === phrase.length && n.all.length > 1) continue;
    for (let i = 0; i <= tokens.length - phrase.length; i++) if (phrase.every((w, k) => !used[i + k] && tokens[i + k] === w)) { hit.add(n.ing.id); if (phrase.length > 1) phrase.forEach((_, k) => { used[i + k] = true; }); }
  }
  tokens.forEach((t, i) => {
    if (used[i]) return;
    const can = ings.filter((n) => n.strong.includes(t) || (n.names.includes(t) && ings.filter((o) => o.names.includes(t)).length === 1)); if (!can.length) return;
    // several ingredients share this word ("brown sugar", "sugar"): the one the step describes best, or all of them when it doesn't say
    const fit = (n) => { const c = n.all.filter((w) => tokens.includes(w)).length; return c * 100 + Math.trunc((100 * c) / n.all.length); };
    const peppers = t === 'pepper' && i > 0 && tokens[i - 1] === 'salt' ? can.filter((n) => n.all.some((w) => ['black', 'white', 'peppercorn'].includes(w)) || n.all.join(' ') === 'pepper') : [];
    const pool = peppers.length ? peppers : can, best = Math.max(...pool.map(fit));
    pool.filter((n) => fit(n) === best).forEach((n) => hit.add(n.ing.id));
  });
  return hit;
}

const everything = /\b(all|remaining|rest of|other|dry|wet)( of)?( the)? (dry |wet )?ingredients\b/i;

/** For every step (section titles left out), the ingredients it needs, in the order the recipe lists them. `alsoIn` are the other steps (from 1) that mention one: its amount is then for all of them. */
export function needsOfSteps(steps, ingredients) {
  const ings = named(ingredients), found = steps.map((s) => find(s.text, ings));
  return steps.map((s, i) => (everything.test(s.text) ? [] : ings.filter((n) => found[i].has(n.ing.id)).map((n) => ({ ingredient: n.ing, alsoIn: found.map((f, k) => (k !== i && f.has(n.ing.id) ? k + 1 : 0)).filter(Boolean) }))));
}

/** Where the amount and its unit end ("1 1/2 cups| flour"), so an amount can be set in bold. 0 when the line has no amount. */
export function amountEnd(line) {
  const q = parseLeading(line); if (!q) return 0;
  let end = q.endIndex;
  const inside = at('\\s*\\([^)]{1,24}\\)', line, end); if (inside) end = inside.end;
  const unit = at('\\s*(fl\\.?\\s?oz\\.?|[A-Za-z]+\\.?)(?![A-Za-z])', line, end), u = unit?.[1] ?? '';
  if (unit && (Units.lookup(u) || Units.isCountUnit(u) || (/^fl/i.test(u) && /oz/i.test(u)))) end = unit.end;
  return end;
}

const measured = /(\d|[¼½¾⅐-⅞])\s*(cups?|tbsps?|tablespoons?|tsps?|teaspoons?|ounces?|oz|pounds?|lbs?|grams?|g|kg|ml|l|liters?|litres?|quarts?|pints?|cloves?|sticks?|cans?)\b/i;
/** True when a step names amounts of its own. They are the recipe's words and are never rewritten, so a changed serving count needs a word of warning. */
export const namesAmounts = (step) => measured.test(step);

/** "in all; also step 3", "in all; also steps 1, 3 and 4", "in all; also steps 1, 2, 3 and more". */
export function alsoWords(alsoIn) {
  const l = alsoIn.length > 3 ? [...alsoIn.slice(0, 3), 'more'] : alsoIn;
  return l.length < 2 ? `in all; also step ${l[0]}` : `in all; also steps ${l.slice(0, -1).join(', ')} and ${l.at(-1)}`;
}
