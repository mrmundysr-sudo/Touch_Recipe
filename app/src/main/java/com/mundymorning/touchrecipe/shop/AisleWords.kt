package com.mundymorning.touchrecipe.shop

/**
 * Where a store keeps things. The last word that is known decides, because that is what a thing is: lemon pepper chicken is chicken, chicken
 * broth is a broth. Longer names go before shorter ones ("peanut butter" before "butter").
 *
 * The list is the same, word for word, as in www/js/engine/shop/aislewords.js; a test compares them.
 */
internal object AisleWords {
    private const val WORDS = """
Produce: apple, apricot, artichoke, arugula, asparagus, avocado, banana, beet, berry, blackberry, blueberry, bok choy, broccoli, broccolini, butternut, cabbage, cantaloupe, carrot, cauliflower, celery, celery rib, chard, cherry, chile, chilies, clementine, collard, corn, cranberry, cucumber, daikon, edible flower, eggplant, endive, escarole, fennel, fig, garlic, garlic clove, ginger, grape, grapefruit, greens, habanero, honeydew, horseradish root, jalapeno, jicama, kale, kiwi, kohlrabi, leek, lemon, lemongrass, lettuce, lime, lychee, mandarin, mango, melon, mushroom, nectarine, okra, onion, orange, papaya, parsnip, passion fruit, pea, peach, pear, persimmon, pineapple, plantain, plum, poblano, pomegranate, pomegranate seed, potato, pumpkin, radicchio, radish, raspberry, rhubarb, romaine, rutabaga, scallion, serrano, shallot, spinach, sprout, squash, strawberry, sugar snap, tangerine, tomatillo, tomato, turnip, watercress, watermelon, yam, zucchini
 green bean, wax bean, string bean, runner bean, french bean, haricot vert, snap pea, snow pea, baby bella, cremini, portobello, shiitake
 bell pepper, red pepper, green pepper, yellow pepper, orange pepper, sweet pepper, hot pepper, chili pepper, chile pepper, banana pepper, jalapeno pepper, serrano pepper, poblano pepper, habanero pepper, thai pepper, mini pepper, fresh pepper, diced pepper, chopped pepper, sliced pepper, red chili, thai chili, fresh chili
 basil, chive, cilantro, dill, mint, parsley, herb, sprig, curry leaf, coriander leaf
 fruit, vegetable, veggie, salad, salad mix, spring mix, coleslaw mix, slaw mix, salad kit, slaw, zest, peel, lemon juice, lime juice, guacamole, pico de gallo, tofu, tempeh, seitan, kimchi, wrapper, flower, bouquet
Bakery: bagel, baguette, biscuit, bread, breadstick, bread stick, brioche, bun, cake, cheesecake, ciabatta, cornbread, croissant, cupcake, danish, donut, dough, doughnut, flatbread, focaccia, hoagie, loaf, muffin, naan, pastry, pie, pita, pizza crust, pumpernickel, roll, scone, sourdough, toast, tortilla, wrap
Deli: bologna, capicola, chicken salad, cold cut, cole slaw, coleslaw, deli, dip, egg salad, hummus, liverwurst, lunch meat, luncheon meat, lunchmeat, macaroni salad, mortadella, pancetta, pasta salad, pastrami, pepperoni, potato salad, prosciutto, roast beef, rotisserie, salami, sandwich, sliced ham, sliced turkey, soppressata, tuna salad
Meat & seafood: andouille, bacon, beef, bone, brat, bratwurst, breast, brisket, burger, calamari, catfish, chicken, chorizo, chop, chuck, clam, cod, crab, crab cake, crawfish, cutlet, drumstick, duck, filet, fillet, fish, flounder, giblet, goose, ground round, haddock, halibut, ham, hamburger, hock, hot dog, kielbasa, lamb, liver, lobster, loin, mahi mahi, meat, meatball, mince, mussel, octopus, oxtail, oyster, patty, pork, prawn, rabbit, rib, roast, salmon, sausage, scallop, shank, shrimp, sirloin, snapper, squid, steak, swordfish, tenderloin, thigh, tilapia, trout, turkey, veal, venison, wing, ahi tuna, fresh tuna, yellowfin tuna
Dairy: american cheese, asiago, brie, burrata, butter, buttermilk, camembert, cheddar, cheese, colby, cookie dough, cotija, cream, creamer, creme fraiche, crescent roll, egg, egg nog, eggnog, feta, gorgonzola, gouda, gruyere, half and half, halloumi, havarti, kefir, margarine, mascarpone, milk, monterey jack, mozzarella, muenster, neufchatel, paneer, parmesan, parmigiano, pecorino, pepper jack, provolone, queso, ravioli, reggiano, ricotta, romano, swiss, tortellini, whipped cream, yogurt, yoghurt, yolk
Frozen: cauliflower rice, cool whip, corn dog, edamame, egg roll, filo, fish stick, french fry, frozen, gelato, hash brown, ice, ice cream, ice cream bar, ice cream cake, ice cream sandwich, ice cube, mixed vegetable, nugget, onion ring, phyllo, phyllo dough, filo dough, pie crust, pie dough, pie shell, pizza, popsicle, pot pie, puff pastry, sherbet, sorbet, spring roll, tart shell, tater tot, texas toast, veggie burger, veggie patty, waffle, whipped topping
Pantry: baking powder, baking soda, bran, breadcrumb, bread crumb, cake mix, chocolate chip, chocolate chunk, chocolate morsel, baking chip, butterscotch chip, cinnamon chip, peanut butter chip, white chocolate, baking chocolate, bittersweet chocolate, dark baking chocolate, german chocolate, semi sweet chocolate, semisweet chocolate, unsweetened chocolate, cocoa, coconut, corn starch, corn syrup, cornflour, cornmeal, cornstarch, crumb, crust, extract, filling, flour, food color, food coloring, frosting, gelatin, guar gum, icing, jell o, jello, marshmallow, meringue powder, mix, molasses, pectin, powder, pudding, raisin, sprinkles, starch, stevia, sugar, sweetener, syrup, tapioca, vanilla, xanthan gum, yeast, almond meal, arrowroot
 chopped almond, ground almond, slivered almond, sliced almond, chopped nut, hazelnut, macadamia, pecan, pine nut, walnut, craisin, currant, date, prune, sultana
 allspice, bay leaf, black pepper, caraway, cardamom, cayenne, chili, cinnamon, clove, coriander, crushed red pepper, cumin, curry, dill weed, five spice, flake, garam masala, marjoram, masala, nutmeg, old bay, oregano, paprika, pepper, peppercorn, rosemary, rub, saffron, sage, salt, seasoning, seed, spice, star anise, tarragon, thyme, turmeric, vanilla bean
 bouillon, broth, chowder, consomme, gravy, ramen, soup, stew, stock, stuffing, hash, helper, spam, tuna, sardine, anchovy
 artichoke heart, bamboo shoot, bean, black eyed pea, caper, chestnut, chick pea, chickpea, crushed pineapple, pineapple chunk, pineapple tidbit, crushed tomato, fire roasted tomato, stewed tomato, san marzano, sun dried tomato, creamed corn, cream style corn, fruit cocktail, garbanzo, gherkin, giardiniera, green chile, green chili, hearts of palm, heart of palm, lentil, maraschino cherry, olive, pepperoncini, pickle, pimento, pimiento, puree, relish, roasted pepper, roasted red pepper, sauerkraut, split pea, crispy onion, fried onion
 adobo, agave, almond butter, apple butter, applesauce, barbecue, bbq, chipotle, chutney, coconut cream, coconut milk, condensed milk, cookie butter, cream of coconut, dressing, dry milk, evaporated milk, ghee, hoisin, honey, horseradish, jam, jelly, ketchup, liquid smoke, marinade, marinara, marmalade, mayo, mayonnaise, milk powder, mirin, miso, mustard, nutella, paste, peanut butter, pesto, powdered milk, preserve, ranch, salsa, sauce, sriracha, tabasco, tahini, tamari, teriyaki, vinegar, wasabi, worcestershire
 baking spray, cooking spray, cooking wine, crisco, lard, nonstick spray, oil, shortening, orange blossom water, rose water
 barley, bulgur, capellini, cereal, chia, couscous, crouton, farfalle, farro, fettuccine, fettucine, flax, flaxseed, fusilli, gnocchi, granola, grits, instant mashed potato, lasagna, linguine, mac and cheese, macaroni, macaroni and cheese, masa, millet, noodle, nori, oat, oatmeal, oats, orzo, panko, pasta, penne, polenta, quinoa, rice, rice paper, rigatoni, rotini, seaweed, shell, soba, spaghetti, udon, vermicelli, wheat germ, wild rice, ziti
Snacks: almond, bar, brownie, candy, candy corn, caramel, cashew, chip, chocolate, cone, cookie, cracker, gingersnap, goldfish, graham, gum, gummy, jelly bean, jerky, ladyfinger, licorice, lollipop, melba toast, nut, oreo, peanut, peanut butter cup, peppermint, pistachio, popcorn, pretzel, pumpkin seed, rice cake, saltine, snack, snack mix, chex mix, sunflower seed, toffee, trail mix, truffle, wafer
Beverages: ale, beer, bourbon, brandy, champagne, cider, cocoa mix, coffee, coffee bean, coke, cola, cognac, dr pepper, drink, drink mix, espresso, gatorade, gin, hot chocolate, hot chocolate mix, hot cocoa, juice, k cup, kahlua, kombucha, lemonade, limeade, liqueur, marsala, margarita mix, pepsi, prosecco, punch, rum, seltzer, sherry, smoothie, soda, sparkling, sprite, tea, tea bag, tequila, tonic, vermouth, vodka, water, whiskey, whisky, wine
Household: baking cup, battery, bleach, broom, candle, charcoal, cheesecloth, cleaner, cleaning, cleaning wipe, clorox, coffee filter, cupcake liner, detergent, dish, dish soap, dishwasher, disinfectant, disinfecting wipe, dryer sheet, fabric softener, foil, freezer bag, garbage, garbage bag, gift bag, glove, kleenex, laundry, laundry soap, light bulb, liner, lunch bag, lysol, match, mop, muffin cup, napkin, oven bag, paper, paper cup, paper plate, paper towel, paper towel roll, paper roll, parchment, plastic cup, plastic wrap, plate, propane, sandwich bag, saran wrap, skewer, sponge, storage bag, straw, tissue, toilet, toilet paper roll, toothpick, towel, trash, trash bag, twine, washing powder, laundry powder, windex, wrapping paper, zip loc, ziploc
Personal care: advil, aspirin, band aid, bandage, body wash, chapstick, conditioner, cotton ball, cotton swab, cough drop, deodorant, epsom salt, essential oil, face cream, face wash, fish oil, floss, hair spray, hairspray, hand cream, hand soap, ibuprofen, lip balm, lotion, makeup, medicine, mouthwash, nail polish, q tip, qtip, razor, sanitizer, shampoo, shaving cream, soap, sunscreen, tampon, toothbrush, toothpaste, tylenol, vitamin
Baby & pet: baby, baby oil, baby powder, bird seed, cat, diaper, diaper cream, dog, dog biscuit, dog treat, formula, kibble, kitten, litter, pet, puppy, wipe
"""
    private val book: Map<String, String> by lazy {
        val out = HashMap<String, String>(); var aisle = ""
        for (line in WORDS.trim('\n').split('\n')) {
            val list = if (line.startsWith(' ')) line else { aisle = line.substringBefore(':'); line.substringAfter(':') }
            list.split(',').forEach { out[Names.key(it)] = aisle }
        }
        out
    }
    private const val LONGEST = 4
    private val tins = setOf("can", "canned", "jar", "jarred", "tin", "tinned", "bottled", "pickled", "dried")
    private val milled = setOf("dry", "ground", "powdered")
    private val tinned = setOf("Produce", "Meat & seafood", "Other")
    private val fresh = setOf("fresh", "sprig", "bunch", "leaf")
    private val herbs = setOf("thyme", "rosemary", "sage", "oregano", "tarragon", "marjoram", "coriander")

    /** [written] is the name as the person or the recipe wrote it: "peppers" are vegetables, "pepper" is the spice. */
    fun aisle(key: String, written: String = key): String {
        val words = key.split(' ').filter(String::isNotEmpty).map { if (book.containsKey(it)) it else Names.key(it) }
        if ("frozen" in words) return "Frozen"
        if ("cream of " in key) return "Pantry"
        var found = "Other"; var thing = ""
        search@ for (end in words.size downTo 1) for (start in maxOf(0, end - LONGEST) until end) {
            val said = words.subList(start, end).joinToString(" "); found = book[said] ?: continue; thing = said; break@search
        }
        return when {
            thing == "pepper" && written.trim().endsWith("peppers", ignoreCase = true) -> "Produce"
            found in tinned && words.any { it in tins } || found == "Produce" && words.any { it in milled } -> "Pantry"
            thing in herbs && words.any { it in fresh } && words.none { it in tins || it in milled } -> "Produce"
            found in deli && words.any { it == "deli" || it == "rotisserie" } -> "Deli"
            else -> found
        }
    }
    private val deli = setOf("Meat & seafood", "Dairy", "Other")
}
