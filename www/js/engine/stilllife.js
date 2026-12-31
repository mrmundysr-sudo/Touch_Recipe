// What a recipe shows until there is a photograph of the dish: one of the owner's still lifes that fits it. Bread for what comes out of the oven in a loaf,
// a pot for what simmers, eggs and milk for what is stirred together for dessert. The recipe's own words decide, then its categories, and otherwise its id
// picks one of the paintings that suit any kitchen, always the same one.
// The same as core/kitchen/StillLife.kt in the Android app; tests/fixtures/stills.json holds the examples both are checked with.

const words = (list) => new RegExp(`(?:^|[^a-z])(?:${list})(?![a-z])`);

/** In this order: the first that matches the title wins. "Chicken noodle soup" is a soup, "key lime pie" is about the lime. */
const TITLES = [
  ['aisle_produce', words('(?:egg|spring|summer|cabbage|sushi) rolls?|(?:crab|fish|salmon) cakes?|green beans?(?! casserole)')],
  ['dutch_oven', words('soups?|stews?|chili|chowder|gumbo|roast|braised|pot|casserole|curry|goulash|jambalaya|brisket|broth|stock|bisque|beans?|short ribs|ragout|shepherd[\'’]?s pie|cottage pie|slow[ -]cooker|cassoulet|cholent')],
  ['lemon_corner', words('lemons?|limes?|lemonade|limeade|citrus|punch|cocktails?|margaritas?|mojitos?|sangria|iced tea|sweet tea|juice|spritz(?:er)?')],
  ['aisle_bakery', words('breads?|cornbread|gingerbread|flatbreads?|rolls?|loaf|loaves|buns?|biscuits?|bagels?|baguettes?|focaccia|challah|brioche|sourdough|toast|sandwich(?:es)?|sliders?|scones?|pretzels?|pita|naan|dough|croissants?|muffins?')],
  ['aisle_pantry', words('pasta|spaghetti|noodles?|lasagn[ae]|macaroni|mac|ziti|penne|ravioli|gnocchi|fettuccine|linguine|tortellini|orzo|risotto|alfredo|marinara|pesto|carbonara|bolognese|sauce|gravy|dressing|vinaigrette|marinade|rub|seasoning')],
  ['aisle_dairy', words('cakes?|cupcakes?|cheesecakes?|shortcakes?|cookies?|brownies?|blondies?|bars?|pies?|tarts?|puddings?|custard|flan|ice cream|sundaes?|frosting|icing|fudge|caramels?|toffee|cand(?:y|ies)|shortbread|meringues?|macaroons?|macarons?|donuts?|doughnuts?|cobbler|crumble|tiramisu|trifle|mousse|truffles?|kugel|pancakes?|waffles?|cr[eê]pes?|blintz(?:es)?|omelet(?:te)?s?|eggs?|quiche|frittata|souffl[eé]|strata|cheese|yogurt|eggnog|cocoa|hot chocolate|latte|milkshakes?|smoothies?')],
  ['aisle_produce', words('salads?|slaw|coleslaw|salsa|guacamole|tomato(?:es)?|bruschetta|caprese|gazpacho|ratatouille|zucchini|asparagus|broccoli|spinach|kale|cucumbers?|peppers?|vegetables?|veggies?|fruits?|berr(?:y|ies)|apples?|peach(?:es)?|jam|jelly|relish|pickles?|tacos?|burritos?|enchiladas?|fajitas?|quesadillas?|pizza|hummus|dip')],
  ['vegetables', words('chicken|turkey|duck|beef|pork|lamb|ham|meat(?:balls?|loaf)?|steaks?|chops?|ribs|sausages?|bacon|burgers?|potato(?:es)?|carrots?|onions?|garlic|mushrooms?|stuffing|hash|rice|fish|salmon|shrimp|tuna|cod|stir[ -]?fry')],
];

const SHELVES = new Map([
  ['lemon_corner', 'drinks'],
  ['aisle_bakery', 'bread_and_rolls sandwich_and_wrap'],
  ['aisle_dairy', 'desserts cookies_and_bars cakes_and_cupcakes pies_and_tarts eggs dairy_and_cheese breakfast brunch'],
  ['aisle_pantry', 'pasta_and_noodles rice_and_grains sauces_dressings_and_condiments italian'],
  ['dutch_oven', 'soup_and_stew casserole_and_bake one_pot_meal slow_cooker pressure_cooker roasting beans_and_lentils comfort_food'],
  ['aisle_produce', 'salad vegetables fruit vegetarian vegan appetizers snacks pizza_and_flatbread tacos_and_burritos no_cook mexican greek mediterranean'],
  ['vegetables', 'chicken_and_turkey beef pork lamb seafood stir_fry sheet_pan_meal air_fryer grilling_and_bbq side_dishes'],
].flatMap(([piece, ids]) => ids.split(' ').map((id) => [`b_${id}`, piece])));

const ANY = ['aisle_produce', 'dutch_oven', 'vegetables', 'aisle_pantry'];

/** The same number the Android app gets from an id, so a recipe sent from one phone to another keeps its picture. */
export const turnOf = (id, n) => { let hash = 0; for (let i = 0; i < id.length; i++) hash = (Math.imul(31, hash) + id.charCodeAt(i)) | 0; return ((hash % n) + n) % n; };

export function stillLifeOf(title, categoryIds, id) {
  const t = (title ?? '').toLowerCase();
  return TITLES.find(([, w]) => w.test(t))?.[0] ?? (categoryIds ?? []).map((c) => SHELVES.get(c)).find(Boolean) ?? ANY[turnOf(id ?? '', ANY.length)];
}
