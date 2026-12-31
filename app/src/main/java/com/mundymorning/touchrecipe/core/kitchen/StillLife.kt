package com.mundymorning.touchrecipe.core.kitchen

/**
 * What a recipe shows until there is a photograph of the dish: one of the owner's still lifes that fits it. Bread for what comes out of the oven in a loaf,
 * a pot for what simmers, eggs and milk for what is stirred together for dessert. The recipe's own words decide, then its categories, and otherwise
 * its id picks one of the paintings that suit any kitchen, always the same one.
 *
 * www/js/engine/stilllife.js is the same for the iPhone; tests/fixtures/stills.json holds the examples both are checked with.
 */
enum class StillLife(val piece: String) {
    BREAD("aisle_bakery"), DAIRY("aisle_dairy"), PANTRY("aisle_pantry"), PRODUCE("aisle_produce"), POT("dutch_oven"), ROOTS("vegetables"), LEMON("lemon_corner");

    companion object {
        private fun words(list: String) = Regex("""(?:^|[^a-z])(?:$list)(?![a-z])""")

        /** In this order: the first that matches the title wins. "Chicken noodle soup" is a soup, "key lime pie" is about the lime. */
        private val titles = listOf(
            PRODUCE to words("(?:egg|spring|summer|cabbage|sushi) rolls?|(?:crab|fish|salmon) cakes?|green beans?(?! casserole)"),
            POT to words("soups?|stews?|chili|chowder|gumbo|roast|braised|pot|casserole|curry|goulash|jambalaya|brisket|broth|stock|bisque|beans?|short ribs|ragout|shepherd['’]?s pie|cottage pie|slow[ -]cooker|cassoulet|cholent"),
            LEMON to words("lemons?|limes?|lemonade|limeade|citrus|punch|cocktails?|margaritas?|mojitos?|sangria|iced tea|sweet tea|juice|spritz(?:er)?"),
            BREAD to words("breads?|cornbread|gingerbread|flatbreads?|rolls?|loaf|loaves|buns?|biscuits?|bagels?|baguettes?|focaccia|challah|brioche|sourdough|toast|sandwich(?:es)?|sliders?|scones?|pretzels?|pita|naan|dough|croissants?|muffins?"),
            PANTRY to words("pasta|spaghetti|noodles?|lasagn[ae]|macaroni|mac|ziti|penne|ravioli|gnocchi|fettuccine|linguine|tortellini|orzo|risotto|alfredo|marinara|pesto|carbonara|bolognese|sauce|gravy|dressing|vinaigrette|marinade|rub|seasoning"),
            DAIRY to words("cakes?|cupcakes?|cheesecakes?|shortcakes?|cookies?|brownies?|blondies?|bars?|pies?|tarts?|puddings?|custard|flan|ice cream|sundaes?|frosting|icing|fudge|caramels?|toffee|cand(?:y|ies)|shortbread|meringues?|macaroons?|macarons?|donuts?|doughnuts?|cobbler|crumble|tiramisu|trifle|mousse|truffles?|kugel|pancakes?|waffles?|cr[eê]pes?|blintz(?:es)?|omelet(?:te)?s?|eggs?|quiche|frittata|souffl[eé]|strata|cheese|yogurt|eggnog|cocoa|hot chocolate|latte|milkshakes?|smoothies?"),
            PRODUCE to words("salads?|slaw|coleslaw|salsa|guacamole|tomato(?:es)?|bruschetta|caprese|gazpacho|ratatouille|zucchini|asparagus|broccoli|spinach|kale|cucumbers?|peppers?|vegetables?|veggies?|fruits?|berr(?:y|ies)|apples?|peach(?:es)?|jam|jelly|relish|pickles?|tacos?|burritos?|enchiladas?|fajitas?|quesadillas?|pizza|hummus|dip"),
            ROOTS to words("chicken|turkey|duck|beef|pork|lamb|ham|meat(?:balls?|loaf)?|steaks?|chops?|ribs|sausages?|bacon|burgers?|potato(?:es)?|carrots?|onions?|garlic|mushrooms?|stuffing|hash|rice|fish|salmon|shrimp|tuna|cod|stir[ -]?fry"),
        )

        private val shelves = listOf(
            LEMON to "drinks",
            BREAD to "bread_and_rolls sandwich_and_wrap",
            DAIRY to "desserts cookies_and_bars cakes_and_cupcakes pies_and_tarts eggs dairy_and_cheese breakfast brunch",
            PANTRY to "pasta_and_noodles rice_and_grains sauces_dressings_and_condiments italian",
            POT to "soup_and_stew casserole_and_bake one_pot_meal slow_cooker pressure_cooker roasting beans_and_lentils comfort_food",
            PRODUCE to "salad vegetables fruit vegetarian vegan appetizers snacks pizza_and_flatbread tacos_and_burritos no_cook mexican greek mediterranean",
            ROOTS to "chicken_and_turkey beef pork lamb seafood stir_fry sheet_pan_meal air_fryer grilling_and_bbq side_dishes",
        ).flatMap { (still, ids) -> ids.split(' ').map { "b_$it" to still } }.toMap()

        private val any = listOf(PRODUCE, POT, ROOTS, PANTRY)

        fun of(title: String, categoryIds: List<String>, id: String): StillLife {
            val t = title.lowercase()
            return titles.firstOrNull { (_, words) -> words.containsMatchIn(t) }?.first
                ?: categoryIds.firstNotNullOfOrNull { shelves[it] }
                ?: any[Math.floorMod(id.hashCode(), any.size)]
        }
    }
}
