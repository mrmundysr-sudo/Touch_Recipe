// Port of ShopPages.say (shop/ShopPage.kt): what a line of the shopping list is called and how much of it, the way one would say it:
// "Garlic", "4 cloves", not "Garlic · clove", "4 each"; "½ cup", not "0.5 cup". tests/shopsay.test.mjs has the Android app's cases.
import { UnitSize, key, pretty } from './names.js';

const containers = new Set(['bag', 'box', 'can', 'jar', 'bottle', 'carton', 'package', 'packet', 'pack', 'tub', 'container', 'case', 'roll', 'tube', 'loaf', 'stick', 'slice', 'piece', 'dozen', 'basket', 'block']);
const measures = new Set(['gallon', 'quart', 'pint', 'bunch', 'head', 'clove', 'stalk', 'sprig', 'carton']);
const parts = [[1 / 8, '⅛'], [1 / 4, '¼'], [1 / 3, '⅓'], [3 / 8, '⅜'], [1 / 2, '½'], [5 / 8, '⅝'], [2 / 3, '⅔'], [3 / 4, '¾'], [7 / 8, '⅞']];
const metric = new Set(['G', 'KG', 'ML', 'L']);

/** "½", "1½", "6". Grams and litres stay in figures, and so does whatever is no everyday fraction. */
export function figure(n, unit = 'EACH') {
  const whole = Math.floor(n + 0.004), part = metric.has(unit) ? null : parts.find(([v]) => Math.abs(n - Math.floor(n) - v) < 0.004);
  return part ? `${whole || ''}${part[1]}` : pretty(n);
}
function many(word) {
  if (/(loaf|half|leaf)$/.test(word)) return word.slice(0, -1) + 'ves';
  if (/(ch|sh|s|x)$/.test(word)) return word + 'es';
  if (/[^aeiou]y$/.test(word)) return word.slice(0, -1) + 'ies';
  return word + 's';
}
const one = (t) => `${figure(t.amount, t.unit)} ${t.amount > 1 && (t.unit === 'CUP' || t.unit === 'PACK') ? many(UnitSize[t.unit].label) : UnitSize[t.unit].label}`;
/** Several amounts, or one, without the word "each" that nobody says. */
export const amounts = (totals) => totals.map(one).join(' + ').replace(/ each\b/g, '');

export function say(label, original, totals) {
  const only = totals.length === 1 && totals[0].unit === 'EACH' ? totals[0].amount : null;
  if (only === null) return { name: label, amount: totals.map(one).join(' + '), size: '' };
  const counted = (name, word, size = '') => ({ name, amount: `${figure(only)} ${only > 1 ? many(word) : word}`, size });
  // from a recipe: the word that counts it follows the name, a can or a jar with its size
  const at = label.lastIndexOf(' · ');
  if (at > 0) { const pack = label.slice(at + 3).trim(), word = pack.slice(pack.lastIndexOf(' ') + 1); if (/^\p{L}+$/u.test(word)) return counted(label.slice(0, at), word, pack.includes(' ') ? pack.slice(0, pack.lastIndexOf(' ')) : ''); }
  // written by hand: "1 gallon milk", "bag of rice"
  const gap = label.indexOf(' '), first = key(gap < 0 ? label : label.slice(0, gap)), rest = gap < 0 ? '' : label.slice(gap + 1);
  if (rest.startsWith('of ') && (containers.has(first) || measures.has(first))) return counted(rest.slice(3), first);
  if (rest && measures.has(first) && /^\s*\d/.test(original ?? '')) return counted(rest, first);
  return { name: label, amount: only === 1 ? '' : figure(only), size: '' };
}
