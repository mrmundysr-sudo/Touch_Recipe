#!/usr/bin/env python3
"""The same kitchen in two versions of the app, photographed page by page. Needs a phone, eyes.apk, and the sample kitchen already in the app.
    compare.py <package> <folder> before|after     "before" is 1.5.1, which can only be found by the words it says to a screen reader"""
import sys, time
from phone import Phone, SLOW, sh

package, shots, which = sys.argv[1:4]
old = which == "before"; p = Phone(package, shots, which + "-")
ROAST = ("~Sunday Pot Roast", "#recipe-card:roast")
# from the kitchen to the page: what to touch in 1.5.1, and in this version
PAGES = [("kitchen", []), ("rolodex", [("Recipe Rolodex", "#art:rolodex")]), ("recipe", [("Recipe Rolodex", "#art:rolodex"), ROAST]), ("cook", [("Recipe Rolodex", "#art:rolodex"), ROAST, ("Cook Mode", "#art:cook")]),
         ("planner", [("Cat calendar", "#art:calendar")]), ("groceries", [("Grocery bag", "#art:grocery")]), ("import", [("Refrigerator new recipe card", "#art:new_recipe")]), ("drawer", [("Kitchen junk drawer", "#art:drawer")]),
         ("backup", [("Kitchen junk drawer", "#art:drawer"), ("Backup and Export notebook", "#art:backup")])]


def go(name, way):
    p.stop(); p.start(); p.wait("Recipe Rolodex" if old else "#art:rolodex", seconds=60); time.sleep(5 * SLOW)      # things light up on the first visits
    for step in way:
        what = step[0 if old else 1]
        if step is ROAST:
            p.reach(what)
        p.tap(what); time.sleep(2.5 * SLOW)
    p.shot(name)
    if name == "recipe":
        p.down(0.5); p.down(0.35); time.sleep(0.8 * SLOW); p.shot("recipe-below")
    if name.endswith("cook"):
        step = sorted(n.box for n in p.nodes() if n.words.startswith("Heat the oven to 300") and n.box[1] < p.h * 0.45)          # in the upper half: the step being cooked, not the recipe below it
        return f"the step being cooked has {max(0, step[0][3] - step[0][1]) / p.dp:.0f} dp of the screen's {p.h / p.dp:.0f}" if step else "the step being cooked is not on the screen"
    return ""


def shopped():
    """This version gets the week's groceries as a person would; 1.5.1 got them when the kitchen was brought in."""
    p.stop(); p.start(); p.wait("#art:calendar", seconds=60); p.tap("#art:calendar"); p.tap("#plan-shop"); p.wait("#shop-go"); p.reach("#shop-go"); p.tap("#shop-go"); time.sleep(3 * SLOW)


if not old:
    p.step("The week's groceries", shopped)
for name, way in PAGES:
    p.step(f"{which}: {name}", lambda: go(name, way))
sh("cmd uimode night yes"); time.sleep(3)
for name, way in PAGES[:4]:
    p.step(f"{which}: {name} in the evening", lambda: go("dark-" + name, way))
sh("cmd uimode night no"); sh("settings put system font_scale 2.0"); time.sleep(3)          # Android's largest text
for name, way in PAGES[2:4]:                                                                 # the list is several times as long then, so the way leads over the favorites
    p.step(f"{which}: {name} at Android's largest text", lambda: go("large-" + name, [way[0], ("Favorites", "Favorites"), *way[1:]]))
sh("settings put system font_scale 1.0")
sys.exit(0 if all(ok for _, ok, _ in p.steps) else 1)
