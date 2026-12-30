// Port of shop/GroceryCore.kt (Names, UnitSize, Parse): what a typed, pasted or spoken line means.
export const UnitSize = {
  EACH: { label: 'each', basis: 'COUNT', factor: 1, tokens: 'each|count|ct' },
  CUP: { label: 'cup', basis: 'VOLUME', factor: 48, tokens: 'cups?|c' },
  TBSP: { label: 'tbsp', basis: 'VOLUME', factor: 3, tokens: 'tbsp|tbsps|tablespoons?' },
  TSP: { label: 'tsp', basis: 'VOLUME', factor: 1, tokens: 'tsp|tsps|teaspoons?' },
  OZ: { label: 'oz', basis: 'WEIGHT', factor: 1, tokens: 'oz|ounces?' },
  LB: { label: 'lb', basis: 'WEIGHT', factor: 16, tokens: 'lbs?|pounds?' },
  G: { label: 'g', basis: 'GRAM', factor: 1, tokens: 'g|grams?' },
  KG: { label: 'kg', basis: 'GRAM', factor: 1000, tokens: 'kg|kilos?|kilograms?' },
  ML: { label: 'ml', basis: 'METRIC', factor: 1, tokens: 'ml|milliliters?|millilitres?' },
  L: { label: 'l', basis: 'METRIC', factor: 1000, tokens: 'l|liters?|litres?' },
  PACK: { label: 'pack', basis: 'PACKAGE', factor: 1, tokens: 'packs?|packages?' },
};
export const unitOf = (token) => Object.keys(UnitSize).find((k) => new RegExp(`^(?:${UnitSize[k].tokens})$`, 'i').test(token)) ?? null;

/** Amounts are plain numbers; this trims the floating point noise the way the Android app's decimals print. */
export const round = (n, places = 6) => { const f = 10 ** places; return Math.round((n + Number.EPSILON) * f) / f; };
export const pretty = (n) => String(round(n, 3));

const aliases = { scallion: 'green onion', 'spring onion': 'green onion', 'garbanzo bean': 'chickpea', 'confectioner sugar': 'powdered sugar', 'icing sugar': 'powdered sugar', 'bell pepper red': 'red bell pepper', 'all purpose flour': 'flour', 'clove of garlic': 'garlic clove', 'loaf of bread': 'bread' };
const irregular = { potatoes: 'potato', tomatoes: 'tomato', leaves: 'leaf', loaves: 'loaf', berries: 'berry', strawberries: 'strawberry', blueberries: 'blueberry', cherries: 'cherry', peaches: 'peach', eggs: 'egg', avocados: 'avocado', olives: 'olive', bunches: 'bunch', cookies: 'cookie', brownies: 'brownie', smoothies: 'smoothie', veggies: 'veggie', pies: 'pie' };
const keep = new Set(['asparagus', 'hummus', 'couscous', 'molasses', 'citrus', 'srirachas', 'oats', 'grits', 'greens', 'sprinkles', 'oat bran', 'swiss', 'glass', 'grass']);
function singular(s) {
  if (irregular[s]) return irregular[s];
  if (keep.has(s) || s.length < 4 || s.endsWith('ss') || s.endsWith('us') || s.endsWith('is')) return s;
  if (s.endsWith('ies') && s.length > 4) return s.slice(0, -3) + 'y';
  if (['ches', 'shes', 'xes', 'zzes'].some((e) => s.endsWith(e))) return s.slice(0, -2);
  return s.endsWith('s') ? s.slice(0, -1) : s;
}
export function key(raw) {
  const clean = String(raw).toLowerCase().normalize('NFKD').replace(/\p{M}+/gu, '').replace(/['’]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
  if (!clean) return '';
  const words = clean.split(' ');
  words[words.length - 1] = singular(words[words.length - 1]);
  const normalized = words.join(' ');
  return Object.hasOwn(aliases, normalized) ? aliases[normalized] : normalized;
}

export const standardAisles = ['Produce', 'Bakery', 'Deli', 'Meat & seafood', 'Dairy', 'Frozen', 'Pantry', 'Snacks', 'Beverages', 'Household', 'Personal care', 'Baby & pet', 'Other'];
const words = (...w) => new RegExp('\\b(?:' + w.join('|') + ')(?:s|es)?\\b');
// First match wins, so compound names ("peanut butter", "ice cream") come before their parts.
const aisleRules = [
  ['Dairy', words('almond milk', 'oat milk', 'soy milk', 'rice milk', 'chocolate milk', 'creamer')],
  ['Produce', words('green bean', 'snap pea')],
  ['Frozen', words('frozen', 'ice cream', 'popsicle', 'waffle', 'pizza', 'sorbet', 'ice')],
  ['Household', words('paper towel', 'toilet paper', 'trash bag', 'garbage bag', 'dish soap', 'detergent', 'bleach', 'sponge', 'foil', 'plastic wrap', 'napkin', 'cleaner', 'battery', 'batteries', 'light bulb', 'zip ?loc', 'sandwich bag', 'dryer sheet', 'fabric softener')],
  ['Personal care', words('shampoo', 'conditioner', 'toothpaste', 'toothbrush', 'deodorant', 'lotion', 'body wash', 'hand soap', 'soap', 'razor', 'floss', 'mouthwash', 'sunscreen', 'tampon', 'bandage', 'vitamin', 'ibuprofen', 'tylenol', 'medicine', 'q ?tip', 'cotton swab')],
  ['Baby & pet', words('diaper', 'wipe', 'formula', 'baby food', 'dog food', 'cat food', 'cat litter', 'litter', 'pet food', 'dog treat', 'cat treat')],
  ['Pantry', words('peanut butter', 'almond butter', 'apple butter', 'coconut milk', 'condensed milk', 'evaporated milk', 'almond flour', 'cream of \\w+', 'tomato sauce', 'tomato paste', 'pasta sauce', 'broth', 'stock', 'soup', 'sauce', 'canned \\w*', 'can', 'jar', 'dried \\w+', 'black pepper', 'peppercorn', 'garlic powder', 'onion powder', 'chili powder', 'seasoning', 'spice', 'vinegar', 'ketchup', 'mustard', 'mayonnaise', 'mayo', 'dressing', 'salsa', 'jam', 'jelly', 'honey', 'syrup', 'bean', 'lentil', 'chickpea', 'cereal', 'oatmeal', 'oat', 'granola', 'flour', 'oil', 'rice', 'pasta', 'spaghetti', 'noodle', 'sugar', 'salt', 'baking soda', 'baking powder', 'yeast', 'vanilla', 'cinnamon', 'tuna', 'mac and cheese')],
  ['Beverages', words('water', 'juice', 'soda', 'cola', 'coffee', 'tea', 'beer', 'wine', 'lemonade', 'seltzer', 'sparkling', 'kombucha', 'gatorade', 'drink')],
  ['Snacks', words('chip', 'cracker', 'cookie', 'pretzel', 'popcorn', 'candy', 'chocolate', 'nut', 'almond', 'cashew', 'peanut', 'trail mix', 'granola bar', 'protein bar', 'snack', 'gum')],
  ['Deli', words('deli', 'salami', 'prosciutto', 'lunch meat', 'rotisserie', 'hummus', 'sliced turkey', 'sliced ham')],
  ['Dairy', words('egg', 'milk', 'yogurt', 'butter', 'cheese', 'cream', 'half and half', 'margarine', 'cottage cheese', 'cheddar', 'mozzarella', 'parmesan', 'feta', 'creamer')],
  ['Bakery', words('bread', 'bagel', 'tortilla', 'bun', 'roll', 'muffin', 'croissant', 'cake', 'pie', 'donut', 'doughnut', 'pita', 'naan', 'baguette', 'loaf')],
  ['Meat & seafood', words('chicken', 'beef', 'pork', 'steak', 'turkey', 'salmon', 'shrimp', 'fish', 'bacon', 'sausage', 'ham', 'lamb', 'crab', 'lobster', 'tilapia', 'cod', 'meatball', 'hot dog', 'ground meat', 'rib', 'wing')],
  ['Produce', words('apple', 'avocado', 'onion', 'garlic', 'banana', 'tomato', 'tomatoe', 'lettuce', 'potato', 'potatoe', 'lemon', 'lime', 'berry', 'strawberry', 'strawberries', 'blueberry', 'blueberries', 'raspberry', 'raspberries', 'blackberry', 'blackberries', 'cherry', 'cherries', 'broccoli', 'carrot', 'pepper', 'orange', 'spinach', 'cilantro', 'parsley', 'basil', 'ginger', 'celery', 'cucumber', 'zucchini', 'squash', 'mushroom', 'grape', 'melon', 'watermelon', 'cantaloupe', 'pineapple', 'mango', 'peach', 'pear', 'plum', 'kiwi', 'kale', 'cabbage', 'cauliflower', 'corn', 'asparagus', 'green bean', 'salad', 'fruit', 'vegetable', 'herb', 'radish', 'beet', 'eggplant', 'jalapeno', 'shallot', 'leek', 'scallion')],
];
export const aisle = (k) => aisleRules.find(([, re]) => re.test(k))?.[0] ?? 'Other';

// ---- typed lines --------------------------------------------------------------------------------------------------
const numberWords = { a: '1', an: '1', one: '1', two: '2', three: '3', four: '4', five: '5', six: '6', seven: '7', eight: '8', nine: '9', ten: '10', dozen: '12' };
const vulgar = { '¼': '1/4', '½': '1/2', '¾': '3/4', '⅓': '1/3', '⅔': '2/3', '⅛': '1/8', '⅜': '3/8', '⅝': '5/8', '⅞': '7/8' };
const startRe = new RegExp(`^(?:(\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:\\.\\d+)?|\\.\\d+|${Object.keys(numberWords).join('|')})\\s+)(.*)$`, 'i');
function value(s) {
  let sum = 0;
  for (const part of String(numberWords[s.toLowerCase()] ?? s).trim().split(/\s+/)) {
    const f = part.split('/');
    sum += f.length === 2 ? Number(f[0]) / Number(f[1]) : Number(part);
  }
  return Number.isFinite(sum) ? sum : null;
}
const counted = /^(cloves?|bunch(?:es)?|heads?|stalks?|sprigs?|slices?|sticks?(?= (?:of )?(?:un)?(?:salted )?(?:butter|margarine|cinnamon|celery))) (?:of )?(?!and |& )(\S.*)$/i;
/** Shorthand shoppers actually type: "2lbs chicken", "3x milk", "yogurt x4", "a dozen eggs". */
function shorthand(s) {
  let t = s.replace(/^(?:a\s+)?half\s+(?:a\s+)?dozen\s+(?:of\s+)?/i, '6 ');
  const m = /^(?:(\d{1,4}|a|an|one|two|three|four|five|six)\s+)?dozen\s+(?:of\s+)?/i.exec(t);
  if (m) { const g = (m[1] ?? '').toLowerCase(); const count = /^\d+$/.test(g) ? Number(g) : Number(numberWords[g] ?? 1); t = `${count * 12} ` + t.slice(m[0].length); }
  t = t.replace(/^(\d+(?:\.\d+)?)(lbs?|oz|g)\b/i, '$1 $2').replace(/^(\d{1,4})\s*[x×]\s+/i, '$1 ');
  if (!/^\d/.test(t)) { const x = /\s+[x×]\s?(\d{1,4})$/i.exec(t); if (x) t = `${x[1]} ${t.slice(0, x.index)}`; }
  return t;
}
export function item(line) {
  const raw = line.trim().replace(/^(?:[-*•]\s+|\[\s*[xX]?\s*\]\s*)/, '').trim();
  if (!raw || raw.length > 250) return null;
  let expanded = '';
  for (const c of raw) {
    if (vulgar[c]) { if (/\d$/.test(expanded)) expanded += ' '; expanded += vulgar[c] + ' '; } else expanded += c;
  }
  expanded = shorthand(expanded.replace(/\s+/g, ' ').trim());
  const m = startRe.exec(expanded);
  if (!m) return key(raw) ? { raw, quantity: 1, unit: 'EACH', original: line.trim() } : null;
  const q = value(m[1]);
  if (q == null || !(q > 0) || q > 1000000) return null;
  let rest = m[2].trim();
  const first = rest.split(' ')[0].replace(/\.+$/, '');
  const unit = unitOf(first);
  if (unit) rest = (rest.includes(' ') ? rest.slice(rest.indexOf(' ') + 1) : '').replace(/^of /, '').trim();
  if (rest.startsWith('loaf of ')) rest = rest.slice(8);
  // "2 cloves garlic" is the garlic a recipe asks for, counted in cloves: one line on the list, not two.
  const by = unit ? null : counted.exec(rest);
  if (by) rest = `${by[2]} · ${key(by[1])}`;
  if (!key(rest)) return null;
  return { raw: rest, quantity: q, unit: unit ?? 'EACH', original: line.trim() };
}
export const lines = (s) => String(s).split(/[\n;]+/).map(item).filter(Boolean);
/** Quick-add: "milk, eggs, bread" is three items, but "Sugar, 4 lbs" stays one. */
export function quick(s) {
  return String(s).split(/[\n;]+/).flatMap((row) => {
    const parts = row.split(',').filter((p) => p.trim());
    const each = parts.map(item);
    if (parts.length > 1 && each.every(Boolean)) return each;
    const one = item(row);
    return one ? [one] : [];
  });
}
/** "milk and eggs" is two items; "half and half" is one. Voice results are reviewed before saving. */
export function speech(s) {
  const kept = String(s).replace(/\b(half|mac|macaroni|salt|sweet|cookies|peanut butter|pork|oil) and (half|cheese|pepper|sour|cream|jelly|beans|vinegar)\b/gi, '$1\u0000$2');
  return kept.split(/,\s*|\s+and\s+/i).flatMap((p) => lines(p.replace(/\u0000/g, ' and ')));
}
