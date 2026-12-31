#!/usr/bin/env python3
"""Writes a lived-in kitchen into one .touchrecipe file, the way "Send everything" on another phone would.

    tools/device/kitchen.py out.touchrecipe [--photos folder] [--more N] [--from Anna]

Every recipe, name and story is invented. The pictures are cut from the app's own artwork unless a folder with pot.jpg, pasta.jpg …
is given. --more adds plain recipes, to try a very large library. --from writes what someone in the family would send to this kitchen
instead: the soup with a change of theirs, a recipe that is new here, and a few words.
"""
import argparse, datetime, io, json, os, random, zipfile
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
ART = os.path.join(ROOT, "app/src/main/assets/art")
HAND = os.path.join(ROOT, "app/src/main/res/font/caveat_semibold.ttf")
CUTS = {"roast": ("hub", (0, 655, 235, 850)), "soup": ("hub", (285, 490, 600, 752)), "pasta": ("hub", (330, 1420, 500, 1590)), "tacos": ("review", (620, 0, 841, 240)),
        "lasagna": ("hub", (60, 430, 260, 600)), "salmon": ("splash", (0, 640, 841, 1000)), "table": ("splash", (0, 900, 841, 1500)), "kitchen1962": ("hub", (0, 0, 520, 420))}


def jpeg(im, q=88):
    b = io.BytesIO(); im.convert("RGB").save(b, "JPEG", quality=q); return b.getvalue()


def picture(name, folder):
    if folder and os.path.isfile(os.path.join(folder, name + ".jpg")):
        return open(os.path.join(folder, name + ".jpg"), "rb").read()
    page, box = CUTS[name]
    im = Image.open(os.path.join(ART, page, "clean.webp")).convert("RGB").crop(box)
    if name == "kitchen1962":
        im = im.convert("L").convert("RGB")
    return jpeg(im.resize((1400, 1400 * im.height // im.width), Image.LANCZOS))


def card(folder):
    """A recipe card in somebody's handwriting."""
    if folder and os.path.isfile(os.path.join(folder, "card.jpg")):
        return open(os.path.join(folder, "card.jpg"), "rb").read()
    im = Image.new("RGB", (1500, 1000), (247, 238, 217)); d = ImageDraw.Draw(im)
    font = lambda s: ImageFont.truetype(HAND, s) if os.path.isfile(HAND) else ImageFont.load_default()
    d.line((60, 190, 1440, 190), fill=(196, 92, 70), width=4)
    for y in range(270, 960, 76):
        d.line((60, y, 1440, y), fill=(178, 196, 208), width=2)
    d.text((90, 90), "Sunday Pot Roast", font=font(96), fill=(48, 52, 96)); d.text((1090, 110), "from Rose", font=font(64), fill=(48, 52, 96))
    for i, l in enumerate(["3-4 lb chuck roast", "2 T. oil    1 lg. onion", "4 carrots   2 c. broth", "Brown well on all sides.", "Slow oven (300) about 3 hrs.", "Don't lift the lid!"]):
        d.text((100, 206 + i * 76), l, font=font(68), fill=(48, 52, 96))
    return jpeg(im)


def typed_card():
    """A recipe somebody typed long ago, photographed: for trying the text recognition."""
    im = Image.new("RGB", (1500, 1100), (250, 246, 235)); d = ImageDraw.Draw(im); font = lambda s: ImageFont.truetype(os.path.join(ROOT, "app/src/main/res/font/print_serif.ttf"), s)
    d.text((90, 50), "Molasses Cookies", font=font(74), fill=(30, 30, 40))
    for i, l in enumerate(["3/4 cup butter", "1 cup sugar", "1/4 cup molasses", "2 cups flour", "2 tsp baking soda", "Cream the butter and sugar.", "Stir in the flour and baking soda.", "Bake at 375 degrees for 10 minutes."]):
        d.text((90, 200 + i * 91), l, font=font(52), fill=(30, 30, 40))
    return jpeg(im, 90)


def build(folder=None, more=0, today=None):
    today = today or datetime.date.today(); now = int(datetime.datetime.combine(today, datetime.time(8)).timestamp() * 1000)
    files = {"photos": {}, "originals": {}}

    def pic(name):
        files["photos"].setdefault(name + ".jpg", picture(name, folder)); return name + ".jpg"

    def recipe(id, title, ing, steps, **k):
        return {"id": id, "title": title, "createdAt": now - 86_400_000 * (40 - len(recipes)), "updatedAt": now - 3_600_000 * (40 - len(recipes)),
                "ingredients": [{"id": f"i{n}", "text": t.lstrip("#"), "header": t.startswith("#"), "checked": False} for n, t in enumerate(ing)],
                "directions": [{"id": f"d{n}", "text": s[0] if isinstance(s, tuple) else s, "timerSeconds": s[1] if isinstance(s, tuple) else None, "header": False} for n, s in enumerate(steps)], **k}

    recipes = []; add = lambda *a, **k: recipes.append(recipe(*a, **k))
    add("roast", "Sunday Pot Roast",
        ["3-4 lb chuck roast", "2 tsp kosher salt", "1 tsp black pepper", "2 tbsp olive oil", "1 large onion, cut into chunks", "4 cloves garlic, smashed", "2 tbsp tomato paste", "2 cups beef broth", "1 lb carrots, cut into chunks", "1 1/2 lb small potatoes, halved", "#For the gravy", "2 tbsp all-purpose flour", "1/4 cup cold water"],
        ["Heat the oven to 300°F. Pat the roast dry and season it all over with the salt and pepper.", ("Warm the oil in a heavy pot over medium-high heat. Sear the roast for 5 minutes on each side.", 300), ("Lift out the roast. Add the onion and garlic and cook for 4 minutes, then stir in the tomato paste.", 240),
         "Pour in the broth and scrape up the brown bits. Put the roast back.", ("Cover and cook in the oven for 2 hours.", 7200), ("Add the carrots and potatoes, cover again and cook for 1 more hour.", 3600), ("Rest the roast for 10 minutes. Stir the flour into the cold water, whisk it into the juices and simmer until thick.", 600)],
        photo=pic("roast"), description="Fall-apart beef, tender vegetables and a rich gravy. The kind of meal that turns an ordinary Sunday into something special.", notes="Don’t lift the lid. It really does need all three hours.", servings=6, prepMinutes=20, cookMinutes=200, rating=5, favorite=True, categoryIds=["b_dinner"],
        family={"from": "Grandma Rose", "since": "1962", "place": "The farm kitchen in Lancaster", "occasion": "Every Sunday after church", "story": "Rose made this in the oven of the old farm kitchen, and nobody was allowed to lift the lid. When the clock struck one, everyone knew to wash their hands.",
                "photos": [{"file": pic("kitchen1962"), "caption": "Rose’s kitchen, 1962"}, {"file": pic("table"), "caption": "Easter at the long table"}],
                "memories": [{"id": "m1", "date": "2024-11-28", "text": "Leo asked for seconds. And thirds.", "photo": None, "by": "Anna"}, {"id": "m2", "date": "1998-04-12", "text": "The year the lights went out and we ate by candlelight.", "photo": None, "by": "Grandpa Joe"}]})
    add("pasta", "Creamy Garlic Chicken Pasta", ["12 oz penne", "1 1/2 lb chicken breast", "1 tbsp olive oil", "6 cloves garlic, minced", "1 cup heavy cream", "1/2 cup chicken broth", "3/4 cup grated Parmesan", "2 cups baby spinach"],
        [("Cook the penne in salted water for 11 minutes.", 660), ("Brown the chicken in the oil for 6 minutes on each side. Slice it.", 360), ("Soften the garlic for 1 minute, then add the cream and broth and simmer for 5 minutes.", 300), "Stir in the Parmesan and spinach, then the penne and chicken."],
        photo=pic("pasta"), description="Tender chicken, al dente pasta and a rich, creamy garlic sauce with Parmesan.", servings=4, prepMinutes=10, cookMinutes=20, rating=4, favorite=True, categoryIds=["b_dinner"], sourceUrl="https://example.com/creamy-garlic-chicken-pasta", sourceName="example.com")
    add("soup", "Tomato Basil Soup", ["2 lb Roma tomatoes", "1 yellow onion", "4 cloves garlic", "2 tbsp olive oil", "2 cups vegetable stock", "1/2 cup fresh basil", "1/4 cup cream"],
        [("Roast the tomatoes, onion and garlic with the oil at 425°F for 25 minutes.", 1500), "Blend them with the stock and basil.", ("Simmer for 10 minutes and stir in the cream.", 600)], photo=pic("soup"), servings=4, prepMinutes=10, cookMinutes=35, rating=4, categoryIds=["b_dinner"])
    add("tacos", "Beef Tacos", ["1 lb ground beef", "2 tsp chili powder", "1 tsp cumin", "12 corn tortillas", "2 cups shredded lettuce", "1 cup diced tomatoes", "1 cup shredded cheddar", "1 lime"],
        [("Brown the beef with the spices for 8 minutes.", 480), "Warm the tortillas in a dry pan.", "Fill them and squeeze the lime over."], photo=pic("tacos"), servings=6, prepMinutes=10, cookMinutes=10, categoryIds=["b_dinner"])
    add("salmon", "Teriyaki Salmon Bowls", ["4 salmon fillets", "1/3 cup soy sauce", "2 tbsp honey", "1 tbsp rice vinegar", "1 1/2 cups jasmine rice", "1 cucumber", "1 avocado"],
        [("Cook the rice for 15 minutes.", 900), ("Bake the salmon with the sauce at 400°F for 12 minutes.", 720), "Pile everything into bowls."], photo=pic("salmon"), servings=4, prepMinutes=15, cookMinutes=15, categoryIds=["b_dinner"])
    add("lasagna", "One-Pot Lasagna", ["1 lb Italian sausage", "1 onion, diced", "1 jar (24 oz) marinara", "3 cups water", "10 lasagna noodles, broken", "1 cup ricotta", "1 cup shredded mozzarella"],
        [("Brown the sausage and onion for 8 minutes.", 480), ("Add the marinara, water and noodles. Cover and simmer for 20 minutes.", 1200), ("Spoon the cheeses over, cover and rest for 5 minutes.", 300)], photo=pic("lasagna"), servings=6, prepMinutes=10, cookMinutes=35, rating=5, categoryIds=["b_dinner"],
        family={"from": "Uncle Tony", "since": "", "place": "", "occasion": "", "story": "", "photos": [], "memories": []})
    add("pie", "Grandma Rose’s Apple Pie", ["6 tart apples, peeled and sliced", "3/4 cup sugar", "1 tsp cinnamon", "2 pie crusts", "1 tbsp butter"], ["Toss the apples with the sugar and cinnamon.", "Fill the bottom crust, dot with butter and close the pie.", ("Bake at 375°F for 50 minutes.", 3000)],
        servings=8, prepMinutes=40, cookMinutes=50, rating=5, categoryIds=["b_desserts", "c_christmas"], family={"from": "Grandma Rose", "since": "1938", "place": "", "occasion": "Christmas Eve", "story": "", "photos": [], "memories": []})
    add("pancakes", "Buttermilk Pancakes", ["2 cups flour", "2 tbsp sugar", "2 tsp baking powder", "2 cups buttermilk", "2 eggs", "3 tbsp melted butter"], ["Whisk the dry things, then stir in the rest until just mixed.", ("Cook each one for 2 minutes on the first side, until it bubbles, then turn it.", 120)], servings=4, prepMinutes=10, cookMinutes=15, categoryIds=["b_breakfast"])
    add("bars", "Lemon Bars", ["#For the crust", "1 cup flour", "1/2 cup butter", "1/4 cup powdered sugar", "#For the filling", "2 eggs", "1 cup sugar", "2 lemons"], [("Press the crust into a pan and bake at 350°F for 20 minutes.", 1200), ("Pour the filling over and bake for 25 minutes more.", 1500)], servings=12, prepMinutes=15, cookMinutes=45, categoryIds=["b_desserts"])
    add("dressing", "Mom’s dressing", ["oil", "vinegar", "a little sugar"], ["Shake it in a jar."])
    titles = ["Skillet Cornbread", "Chicken Noodle Soup", "Banana Bread", "Shepherd’s Pie", "Greek Salad", "Black Bean Chili", "Peach Cobbler", "Mushroom Risotto", "Roast Chicken", "Potato Salad", "Clam Chowder", "Pumpkin Bread", "Meatloaf", "Fried Rice", "Baked Ziti", "Cinnamon Rolls"]
    pots = ["butter", "flour", "onions", "carrots", "rice", "chicken thighs", "black beans", "cheddar", "eggs", "cream", "peaches", "mushrooms"]
    for n in range(8 + more):
        t = titles[n % len(titles)] + (f" No. {n // len(titles) + 1}" if n >= len(titles) else ""); r = random.Random(n)
        add(f"x{n}", t, [(lambda c: f"{c} cup{'s' if c > 1 else ''} {pots[(n + k) % len(pots)]}")(r.randint(1, 4)) for k in range(5)], [(f"Cook the {pots[n % len(pots)]} for {5 + n % 20} minutes.", (5 + n % 20) * 60), "Season to taste and serve."], servings=2 + n % 7, prepMinutes=10, cookMinutes=15 + n % 40, rating=n % 6, categoryIds=[["b_dinner", "b_desserts", "b_breakfast"][n % 3]],
            **({"photo": pic(["roast", "soup", "pasta", "tacos", "lasagna", "salmon"][n % 6])} if more and n % 3 == 0 else {}))

    files["originals"]["card.jpg"] = card(folder)
    d = lambda n: (today + datetime.timedelta(days=n)).isoformat()
    meal = lambda n, r, slot="DINNER", s=4, pos=0: {"date": d(n), "recipeId": r, "servings": s, "id": f"meal{n}{slot}{pos}", "slot": slot, "title": "", "course": "MAIN", "position": pos, "cooked": False, "leftover": False}
    data = {"format": "touch-recipe-backup", "version": 1, "exportedAt": now, "appVersion": "walk", "recipes": recipes,
            "categories": [{"id": "c_christmas", "name": "Christmas Eve", "group": "Custom", "builtIn": False, "enabled": True, "sortOrder": 1000}],
            "mealPlan": [meal(0, "roast", s=6), meal(1, "tacos", s=6), meal(1, "pancakes", "BREAKFAST"), meal(2, "soup"), meal(-1, "pasta")], "dayNotes": [{"date": d(1), "text": "Soccer until six"}],
            "menus": [], "groceryItems": [], "preferences": {}, "originals": [{"recipeId": "roast", "source": {"kind": "IMAGE", "files": ["card.jpg"], "text": "Sunday Pot Roast\nfrom Rose\n3-4 lb chuck roast\n2 T. oil\n1 lg. onion", "capturedAt": now}, "helpNotes": []}],
            "cookbooks": [{"id": "book", "title": "The Rose Family Table", "subtitle": "Three generations of Sunday dinners", "dedication": "For everyone who ever licked the spoon.", "cover": pic("table"), "createdAt": now, "updatedAt": now,
                           "chapters": [{"id": "ch1", "title": "Sundays", "intro": "", "recipeIds": ["roast", "lasagna", "soup"]}, {"id": "ch2", "title": "Sweet things", "intro": "", "recipeIds": ["pie", "bars"]}]}], "unfinished": []}
    data["contents"] = {"photos": len(files["photos"]), "originals": len(files["originals"])}
    return data, files


def sent(data, files, who):
    soup = next(r for r in data["recipes"] if r["id"] == "soup"); soup["ingredients"][4]["text"] = "3 cups vegetable stock"; soup["notes"] = "A spoonful of pesto on top."; soup["updatedAt"] += 1000
    line = lambda n, t: {"id": f"p{n}", "text": t, "header": False}
    cake = {"id": "plums", "title": f"{who}’s Plum Cake", "createdAt": data["exportedAt"], "updatedAt": data["exportedAt"], "servings": 10, "prepMinutes": 20, "cookMinutes": 40, "categoryIds": ["b_desserts"],
            "ingredients": [line(n, t) for n, t in enumerate(["2 lb plums, halved", "1 1/2 cups flour", "3/4 cup sugar", "1/2 cup butter", "2 eggs"])],
            "directions": [line(10 + n, t) for n, t in enumerate(["Beat the butter with the sugar and the eggs, then fold in the flour.", "Spread it in a pan and press in the plums, cut side up.", "Bake at 350°F for 40 minutes."])],
            "family": {"from": f"{who}’s mother-in-law", "since": "", "place": "", "occasion": "The last week of August", "story": "The tree behind the garage never asks whether anybody has time.", "photos": [], "memories": []}}
    return ({"format": data["format"], "version": 1, "exportedAt": data["exportedAt"], "appVersion": "walk", "kind": "share", "share": {"from": who, "message": "Our soup the way we make it now, and the plum cake you asked for."},
             "recipes": [soup, cake], "contents": {"photos": 1, "originals": 0}}, {"photos": {"soup.jpg": files["photos"]["soup.jpg"]}})


def main():
    a = argparse.ArgumentParser(); a.add_argument("out"); a.add_argument("--photos"); a.add_argument("--more", type=int, default=0); a.add_argument("--from", dest="who"); a = a.parse_args()
    data, files = build(a.photos, a.more)
    if a.who:
        data, files = sent(data, files, a.who)
    with zipfile.ZipFile(a.out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("data.json", json.dumps(data, ensure_ascii=False))
        for folder, l in files.items():
            for name, b in l.items():
                z.writestr(zipfile.ZipInfo(f"{folder}/{name}"), b)
    print(f"{a.out}: {len(data['recipes'])} recipes, {len(files['photos'])} photos, {os.path.getsize(a.out)} bytes")


if __name__ == "__main__":
    main()
