#!/usr/bin/env python3
"""A walk through the whole app on a phone or a virtual one, with real taps, typing and swipes.

    tools/device/walk.py <package> <folder for pictures> [areas …] [--kitchen file.touchrecipe] [--fresh] [--anna file.touchrecipe] [--apk file.apk]

Without areas it does all of them. Every step says what it checked; a step that fails leaves a picture and the walk goes on.
The phone needs animations off (see tools/device/README.md). SLOW=2.5 gives a virtual phone without hardware support more time.
"""
import argparse, json, os, re, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phone import Phone, adb, sh, SLOW

HUB = "Kitchen Hub"
AREAS = {}


def area(f):
    AREAS[f.__name__] = f
    return f


class Walk(Phone):
    # ---- getting about
    def home(self):
        """Back to the kitchen, however deep the last step got."""
        for _ in range(9):
            seen = self.sees("#art:rolodex", "#welcome-done")
            if seen == "#art:rolodex":
                return
            if seen == "#welcome-done":
                self.tap(seen); continue
            if self.p not in self.front():
                self.start(); time.sleep(1.5 * SLOW); continue
            self.back(); time.sleep(0.4 * SLOW)                                  # the page that closes is on top for a moment and would take the next touch
        self.stop(); self.start(); self.wait("#art:rolodex", seconds=60)

    def hub(self, thing, page):
        self.home(); self.tap(f"#art:{thing}")
        if not self.wait(page, seconds=8, quiet=True):
            print(f"      note: the first tap on {thing} opened nothing", flush=True); self.tap(f"#art:{thing}"); self.wait(page)

    def recipe(self, id="roast", title="Sunday Pot Roast"):
        self.home(); self.tap("#art:rolodex"); self.wait("#recipe-list", "#rolodex-card")
        if not self.sees(f"#recipe-card:{id}"):
            self.tap("#art:search"); self.tap("#search-field"); self.write(re.sub(r"[^A-Za-z ]", " ", title).strip()); self.hide_keyboard()
        self.tap(f"#recipe-card:{id}"); self.wait("#ingredient-list", "#servings-value")

    def start_timer(self):
        """The first timer asks in the app's own words, then Android asks; both are answered with yes."""
        self.tap("#timer-button")
        if self.wait("Timer alerts", "Pause timer", seconds=8, quiet=True) == "Timer alerts":
            self.shot("timer-alerts"); self.tap("Continue"); yes = self.wait("Allow", seconds=10, quiet=True)
            if yes:
                self.shot("timer-permission"); self.tap(yes); time.sleep(0.8 * SLOW)

    def text_of(self, what):
        n = self.find(what)
        return " ".join(x.words for x in n) if n else ""

    def words_in(self, node, nodes):
        """All the words inside one thing."""
        l, t, r, b = node.box
        return " ".join(n.words for n in nodes if n.words and n.box[0] >= l and n.box[1] >= t and n.box[2] <= r and n.box[3] <= b)

    def inside(self, what):
        """All the words inside the thing that has this name."""
        nodes = self.nodes(); hit = self.find(what, nodes)
        return self.words_in(hit[0], nodes) if hit else ""

    def address(self, url, copied=False):
        """Asks for the recipe at a web address: typed, or copied somewhere else and brought in with one tap, the way most people do it. Says how."""
        if copied:
            self.home(); self.eyes.ask("copy " + url)
        self.hub("new_recipe", "#art:url"); time.sleep(0.8 * SLOW)
        if copied and self.sees("#copied-go"):
            self.shot("import-copied"); self.tap("#copied-go"); return "offered as soon as it was copied"
        if copied:
            self.tap("#art:url"); self.wait("#url-import"); self.shot("import-paste"); self.tap("#url-import"); return "pasted"
        self.shot("import"); self.tap("#art:url"); self.wait("#url-field"); self.shot("import-address"); self.tap("#url-field"); self.write(url); self.hide_keyboard(); self.reach("#url-import"); self.tap("#url-import"); return "typed"

    def read_and_save(self, name):
        """From the words the app has read to the saved recipe, the way a person taps through it."""
        seen = self.wait("#markup-done", "#result-continue", "#title-field", "#import-error", seconds=90); time.sleep(0.8 * SLOW); self.shot(name + "-text"); assert seen != "#import-error", self.text_of(seen)
        if seen == "#markup-done":                                               # the words are shown as they came, already sorted; the person has the last say
            self.tap(seen); seen = self.wait("#result-continue", "#title-field", "#rescue-save", "#rescue-list", seconds=60); self.shot(name + "-made"); self.sheet = "\n".join(n.words for n in self.nodes() if n.words)
        if seen == "#result-continue":
            self.reach(seen); self.tap(seen); seen = self.wait("#title-field")
        if seen == "#title-field":
            self.shot(name + "-review"); self.tap("#art:save")
        else:
            self.tap("#rescue-save")
        if self.wait("#ingredient-list", "Save as new", seconds=40) == "Save as new":          # a recipe with this name is here already, and the app asks
            self.shot(name + "-twice"); self.tap("Save as new"); self.wait("#ingredient-list", seconds=40)
        self.shot(name + "-saved")

    def made_room(self):
        """Android closes the app to make room for another one, as it does on phones short of memory. What was open on its pages must come back with it."""
        was = sh(f"pidof {self.p}").strip(); end = time.time() + 20 * SLOW; assert was, "the app was not running"
        while sh(f"pidof {self.p}").strip() == was:
            assert time.time() < end, "Android did not close the app"
            sh(f"am kill {self.p}"); time.sleep(0.8 * SLOW)

    def whole_page(self, tries=14):
        """Every word of a page, from its top to its end."""
        said, still = [], 0
        for _ in range(tries):
            new = [n.words for n in self.nodes() if n.words and self.p in n.get("package", "") and n.words not in said]; said += new; still = 0 if new else still + 1
            if still > 1:
                break
            self.down(0.4)
        return "\n".join(said)

    def pick_file(self, name):
        """Android's own file picker: opens Downloads if needed and taps the file, until the picker has gone. It lists files a moment before it takes a tap. Every third try is made the way a screen reader does it.
        A folder that is chosen again is read again from the start, so a slow phone is given time to list what is in it."""
        tapped, chosen, drawer, end = 0, None, False, time.time() + 120 * SLOW
        while time.time() < end:
            time.sleep(0.8 * SLOW); nodes = self.nodes()
            hit = [n for n in self.find(name, nodes) or self.find("~" + name.rsplit(".", 1)[0], nodes) if "documentsui" in n.get("package", "")]
            if hit and tapped < 6:
                l, t, r, b = hit[-1].box; (self.at if tapped % 3 < 2 else self.press)((l + r) / 2, (t + b) / 2); tapped += 1; time.sleep(1.2 * SLOW); continue
            if tapped and not any("documentsui" in n.get("package", "") for n in nodes):
                return
            roots = self.find("Show roots", nodes)
            down = self.find("Downloads", nodes) or self.find("Download", nodes)
            if down and (drawer or chosen is None) and any(n.get("resource-id", "").endswith("title") for n in down):
                l, t, r, b = down[-1].box; self.at((l + r) / 2, (t + b) / 2); chosen, drawer = time.time(), False; continue
            if roots and (chosen is None or time.time() - chosen > 30 * SLOW):
                l, t, r, b = roots[0].box; self.at((l + r) / 2, (t + b) / 2); drawer = True; continue
        self.shot("missing"); raise AssertionError(f"{name} could not be picked ({tapped} taps); there is: " + "; ".join(f"{n.words[:50]} [{n.get('package', '')[-14:]}]" for n in self.nodes() if n.words)[:900])


@area
def first_start(w, a):
    """A new phone: the welcome, and moving in with a file from the old phone."""
    if a.fresh:
        sh(f"pm clear {w.p}"); adb("push", a.kitchen, "/sdcard/Download/kitchen.touchrecipe")
        sh("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/kitchen.touchrecipe")

        def welcome():
            t = re.search(r"TotalTime: (\d+)", w.start()); w.wait("#welcome-done", seconds=60); w.shot("welcome")
            return f"first start {t.group(1)} ms" if t else ""

        def move_in():
            w.tap("#welcome-restore"); w.wait("#move-in"); w.shot("move-in"); w.reach("#backup-restore"); w.tap("#backup-restore"); w.pick_file("kitchen.touchrecipe"); w.wait("#restore-go", "#restore-inside", seconds=60); w.shot("restore-inside")
            what = w.inside("#restore-inside"); assert "18" in what or "18" in " ".join(n.words for n in w.nodes()), what
            w.reach("#restore-go"); w.tap("#restore-go"); w.wait("#restore-see", seconds=90); said = w.text_of("#backup-message") or w.text_of("~Done."); w.shot("restore-done"); assert "18 recipes added" in said, said
            return said[:120]

        w.step("Welcome on a new phone", welcome)
        w.step("Everything arrives from the file of the old phone", move_in)

    def kitchen():
        w.home(); w.shot("kitchen"); w.tap("#art:rolodex"); w.wait("#recipe-card:*", "#rolodex-card"); w.home()
    if not w.step("The kitchen shows the family's own things", kitchen):
        raise SystemExit("There are no recipes on this phone, so nothing else can be tried.")


@area
def collection(w, a):
    def listed():
        w.hub("rolodex", "#recipe-list"); w.shot("collection")
        w.tap("#art:search"); w.tap("#search-field"); w.write("rose"); time.sleep(0.8 * SLOW); w.hide_keyboard()
        got = [n.get("resource-id") for n in w.nodes() if n.get("resource-id", "").startswith("recipe-card:")]; w.shot("collection-search")
        assert "recipe-card:roast" in got and "recipe-card:pie" in got and "recipe-card:tacos" not in got, got
        return "“rose” finds what Grandma Rose gave us, not the tacos"

    def cards():
        w.hub("rolodex", "#recipe-list")
        if not w.sees("#shelf-view"):
            return "a wide screen shows the cards side by side instead"
        w.tap("#shelf-view"); w.wait("#rolodex-card"); w.shot("collection-cards"); one = w.inside("#rolodex-card")
        w.tap("#card-next"); time.sleep(0.8 * SLOW); two = w.inside("#rolodex-card"); assert one != two, "the next card is the same"; w.tap("#shelf-view"); w.wait("#recipe-list")
    w.step("Finding a recipe by the person it came from", listed)
    w.step("Flipping through the cards", cards)


@area
def recipe(w, a):
    def page():
        w.recipe(); w.shot("recipe"); w.reach("#servings-value"); was = w.inside("#servings-value"); w.tap("#art:serv_inc"); w.tap("#art:serv_inc"); time.sleep(0.6 * SLOW)
        now = w.inside("#servings-value"); assert was != now and "8" in now, (was, now)
        w.reach("#ingredient:*"); w.shot("recipe-servings"); first = w.inside("#ingredient:*"); assert re.search(r"4\s*[-–]\s*5", first), first      # 3 to 4 lb for 6 is 4 to 5 1/3 lb for 8
        w.up(); w.reach("#art:serv_dec"); w.tap("#art:serv_dec"); w.tap("#art:serv_dec"); return f"for {now}: {first[:60]}"

    def family():
        w.recipe(); w.reach("#story-card"); w.shot("recipe-family"); w.tap("#story-card"); w.wait("#family-page"); w.shot("family")
        w.reach("#family-photo:0"); w.tap("#family-photo:0"); w.wait("#viewer-close"); time.sleep(0.8 * SLOW); w.shot("family-photo"); w.tap("#viewer-close"); w.wait("#family-page")
        w.reach("#memory-add"); w.tap("#memory-add"); w.wait("#memory-text"); w.tap("#memory-text"); w.write("Mia made the gravy all by herself"); w.hide_keyboard(); w.shot("family-memory")
        w.reach("#memory-save"); w.tap("#memory-save"); w.reach("~Mia made the gravy"); w.shot("family-remembered")

    def original():
        w.recipe(); w.reach("#view-original", tries=34); w.tap("#view-original"); w.wait("#original-back"); time.sleep(1.5 * SLOW); w.shot("original")

    def rescue():
        """The card beside the recipe, and the tool that straightens a photographed one: first only to look, which leaves nothing unfinished behind, then in earnest."""
        def compare():
            w.recipe(); w.tap("#detail-more"); w.reach("#detail-rescue"); w.tap("#detail-rescue"); w.wait("#orig-tools", seconds=40); time.sleep(0.8 * SLOW)
        def corners():
            w.tap("#orig-tools"); w.wait("#orig-straighten"); w.reach("#orig-straighten"); w.tap("#orig-straighten"); w.wait("#crop-apply", seconds=40); time.sleep(0.8 * SLOW)
        def new():
            w.tap("#rescue-back"); w.wait("#detail-more"); w.hub("new_recipe", "#art:url"); time.sleep(0.8 * SLOW)
        compare(); w.shot("rescue"); corners(); w.shot("rescue-straighten"); seen = len(w.find("#crop-corner:*")); w.tap("#crop-cancel"); new(); assert seen == 4, seen; assert not w.sees("#waiting-bar"), w.inside("#waiting-bar")
        compare(); corners(); w.tap("#crop-find"); w.tap("#crop-apply"); w.wait("~Straightened", seconds=60); time.sleep(0.8 * SLOW); w.shot("rescue-straightened"); new(); waits = w.inside("#waiting-bar"); assert "1 unfinished recipe" in waits, waits
        w.tap("#waiting-bar"); w.wait("#unfinished-list"); time.sleep(0.6 * SLOW); w.shot("unfinished"); w.tap("Delete this unfinished recipe"); w.tap("Delete"); w.wait("#unfinished-empty"); return "a look leaves nothing behind; the straightened card waits with “1 unfinished recipe”"

    def heart():
        w.recipe(); on = w.sees("#heart-glyph:on", "#heart-glyph:off"); w.tap("#art:favorite"); time.sleep(0.5 * SLOW); assert w.sees("#heart-glyph:on", "#heart-glyph:off") != on, "the heart did not change"; w.tap("#art:favorite")

    def deleted():
        w.recipe("dressing", "Mom dressing"); w.tap("#detail-more"); w.wait("#detail-send"); w.shot("recipe-menu"); w.reach("Delete recipe"); w.tap("Delete recipe"); w.wait("Delete this recipe?"); w.tap("Delete")
        w.wait("#recipe-list", "#empty-state"); time.sleep(0.6 * SLOW); w.shot("deleted-gone")                                          # still looked for: the page says that it was deleted
        found = bool(w.sees("#empty-state")); w.reach("#open-deleted"); w.tap("#open-deleted"); w.wait("#deleted-list"); w.shot("deleted"); w.tap("#deleted:dressing"); w.tap(w.wait("#bring-back-now", "#bring-back"))
        w.recipe("dressing", "Mom dressing"); return "deleted, found under Recently deleted" + (" by looking for it" if found else "") + ", brought back"
    w.step("The recipe page, and more servings", page)
    w.step("The heart", heart)
    w.step("The family's story, and a new memory", family)
    w.step("The handwritten card behind the recipe", original)
    w.step("The card beside the recipe, in Recipe Rescue", rescue)
    w.step("Deleting a recipe and bringing it back", deleted)


@area
def cooking(w, a):
    def cook():
        w.recipe(); w.tap("#art:cook"); w.wait("#step-text"); time.sleep(0.8 * SLOW); w.shot("cook-1"); first = w.text_of("#step-text")
        w.tap("#art:next"); time.sleep(0.6 * SLOW); second = w.text_of("#step-text"); assert first != second and second, (first, second)
        w.start_timer(); time.sleep(3 * SLOW); w.shot("cook-timer"); left = w.text_of("#clock-face"); assert "04:" in left, left
        return f"step 2 of the pot roast, timer at {left}"

    def leave():
        w.key(3); time.sleep(4 * SLOW); sh("cmd statusbar expand-notifications"); time.sleep(1.5 * SLOW); w.shot("cook-notification"); seen = " ".join(n.words for n in w.nodes()); sh("cmd statusbar collapse")
        assert "Sunday Pot Roast" in seen or "Step 2" in seen, seen[:400]
        sh(f"am kill {w.p}"); w.start(); w.wait("#art:stove", "#step-text", seconds=60); w.home(); w.shot("kitchen-cooking"); w.tap("#art:stove"); w.wait("#step-text"); time.sleep(0.6 * SLOW); left = w.text_of("#clock-face"); w.shot("cook-back"); assert re.search(r"0[0-4]:\d\d", left), left
        return f"counting in the notifications; after the app was closed the stove leads back to the same step, {left} left"

    def finish():
        """The timer of step 2 goes on while the others are cooked. It stands above the recipe, in the lower half, and takes no room from the step itself."""
        def room():
            nodes = w.nodes(); return w.find("#audio-play", nodes)[0].box[1] - w.find("#cook-progress", nodes)[0].box[3]
        w.home(); w.tap("#art:stove"); w.wait("#step-text"); time.sleep(0.6 * SLOW); before = room(); pot = ""
        for _ in range(9):                                                                 # after the last step the sheet comes up a moment later, and covers the button
            was = w.text_of("#step-text"); w.tap("#art:next"); end = time.time() + 6 * SLOW
            while time.time() < end and not w.sees("#cook-finish") and w.text_of("#step-text") == was:
                time.sleep(0.3 * SLOW)
            if w.sees("#cook-finish"):
                break
            if not pot:
                time.sleep(0.6 * SLOW); w.shot("cook-pots"); pot = w.inside("#other-timer:*"); now = room()      # what is said about a thing that holds others stands on a child of it
                assert "Step 2 timer" in pot and "left" in pot, f"the timer of step 2 is not in sight, only “{pot}”"; assert w.w > w.h or now >= before - 2, f"the step had {before} points, and {now} beside another pot"
        w.wait("#cook-finish"); w.shot("cook-done"); w.tap("#cook-finish"); w.wait("#ingredient-list", "#art:rolodex", "#recipe-list"); return f"beside it: {pot}"
    w.step("Cooking step by step with a timer", cook)
    w.step("Leaving the app while it counts, and coming back", leave)
    w.step("The last step", finish)


@area
def planning(w, a):
    def week():
        w.hub("calendar", "#planner-list"); w.shot("planner"); w.reach("~Beef Tacos"); w.down(0.4); w.shot("planner-days")

    def add():
        w.hub("calendar", "#planner-list"); w.tap("#add:0:Dinner") if w.find("#add:0:Dinner") else (w.reach("#add:*"), w.tap("#add:*")); w.wait("#picker-list"); w.shot("planner-picker"); w.tap("#picker-search"); w.write("lemon"); w.hide_keyboard(); w.tap("#pick:bars"); w.wait("#add-go"); w.tap("#add-go"); w.wait("#planner-list"); w.reach("~Lemon Bars")

    def shop():
        w.hub("calendar", "#planner-list"); w.reach("#plan-shop"); w.tap("#plan-shop"); w.wait("#shop-go"); w.shot("planner-shop"); w.reach("#shop-go"); w.tap("#shop-go"); time.sleep(1.5 * SLOW); w.shot("planner-shopped")
    w.step("This week's dinners", week)
    w.step("A dessert for another day", add)
    w.step("Shopping for the week", shop)


@area
def groceries(w, a):
    def listed():
        w.hub("grocery", "#shop-list")
        if w.sees("#shop-add-week"):
            w.shot("groceries-empty"); w.reach("#shop-add-week"); w.tap("#shop-add-week"); w.wait("#shop-check:*", seconds=30); time.sleep(1 * SLOW)
        w.shot("groceries"); n = len(w.find("#shop-check:*")); assert n > 3, n
        w.tap("#shop-entry"); w.write("2 lb potatoes, milk, paper towels"); w.tap("#shop-add-now"); time.sleep(1 * SLOW); w.hide_keyboard(); w.reach("~Paper towels"); w.shot("groceries-added")

    def amounts():
        """What the recipes ask for, as the list says it. On phones the amounts were once read differently than on a computer ("/4 cup cold water")."""
        w.hub("grocery", "#shop-list"); seen = {}
        for _ in range(16):
            nodes = w.nodes(); new = {n["resource-id"]: w.words_in(n, nodes) for n in w.find("#shop-row:*", nodes) if n["resource-id"] not in seen}
            if seen and not new:
                break
            seen.update(new); w.down(0.4)
        w.shot("groceries-down"); said = list(seen.values())
        odd = [v for v in said if re.search(r"(^|[ ,])[/⁄]|\b(\d+)-\2\b", v)]; assert not odd, odd
        potatoes = [v for v in said if "potatoes" in v.lower()]; assert any("3½ lb" in v for v in potatoes), potatoes or said          # 1½ lb for the roast and the 2 lb typed by hand
        return "; ".join(said)[:600]

    def tick():
        w.hub("grocery", "#shop-list"); one = w.find("#shop-check:*")[0]; tag = one["resource-id"]; w.tap("#" + tag); time.sleep(2.5 * SLOW); w.shot("groceries-ticked"); w.tap("#shop-undo"); time.sleep(1 * SLOW); return tag
    w.step("The grocery list with the week on it, and three things typed", listed)
    w.step("Every amount on it is the one the recipes ask for", amounts)
    w.step("Ticking something off, and undo", tick)


@area
def bringing_in(w, a):
    def send(words):
        """Another app shares words, whatever the app is showing right now."""
        said = sh("am start -a android.intent.action.SEND -t text/plain -n %s/com.mundymorning.touchrecipe.ShareImport --es android.intent.extra.TEXT '%s'" % (w.p, words)); assert "Error" not in said and "Exception" not in said, said[-400:]

    def shared():
        w.home(); send("Skillet Peach Crisp\nServes 6\nIngredients\n6 ripe peaches\n1/2 cup brown sugar\n1 cup rolled oats\n1/3 cup flour\n1/2 cup butter\nDirections\n1. Heat the oven to 375 F.\n2. Slice the peaches into a skillet.\n3. Rub the rest into crumbs, scatter over and bake for 35 minutes.")
        w.read_and_save("import"); assert w.sees("~Skillet Peach Crisp")

    def kept(count, *titles):
        """Looks at what waits with the unfinished recipes, and clears it away again."""
        w.hub("new_recipe", "#waiting-bar"); said = w.inside("#waiting-bar"); w.tap("#waiting-bar"); w.wait("#unfinished-list"); time.sleep(0.6 * SLOW); w.shot("import-kept"); page = w.whole_page(); w.up(); w.up()
        there = len(w.find("#unfinished:*")); missing = [t for t in titles if t not in page]; assert there == count and not missing, f"{there} recipes wait instead of {count}, missing: {missing}; {page[:500]}"
        for _ in range(count):
            w.tap("Delete this unfinished recipe"); w.tap("Delete"); time.sleep(1 * SLOW)
        w.wait("#unfinished-empty"); return said

    def meanwhile():
        """While its words are being picked, Android closes the app; then a second recipe is shared, and while its words are being picked a third. The newest opens every time, and the two before it wait."""
        w.home(); send("Porch Lemonade\nIngredients\n6 lemons\n1 cup sugar\nDirections\n1. Squeeze the lemons.\n2. Stir in the sugar."); w.wait("#markup-done", seconds=60); time.sleep(1 * SLOW)
        w.key(3); time.sleep(2 * SLOW); w.made_room(); w.start(); seen = w.wait("#result-continue", "#art:new_recipe", seconds=60)
        if seen == "#art:new_recipe":
            w.tap(seen); w.wait("#result-continue")
        w.shot("picking-after-kill"); assert w.sees("~Porch Lemonade"), "what was read is gone"
        send("Fried Rice\nIngredients\n1 cup rice\n2 eggs\nDirections\n1. Cook the rice.\n2. Fry it with the eggs."); w.wait("~“Porch Lemonade” is kept under Unfinished recipes", seconds=40); w.wait("#markup-done", seconds=60); time.sleep(4.5 * SLOW)
        send("Skillet Corn\nIngredients\n4 ears corn\n2 tbsp butter\nDirections\n1. Cut the corn off the cob.\n2. Fry it in the butter."); w.wait("~“Fried Rice” is kept under Unfinished recipes", seconds=40); w.shot("picking-shared"); time.sleep(4.5 * SLOW)
        w.read_and_save("import-third"); assert w.sees("~Skillet Corn"), "another recipe than the one shared last was saved"; return kept(2, "Porch Lemonade", "Fried Rice")

    def typed():
        """Words in the sheet for pasting, and lines being edited on a recipe, while Android closes the app for another one."""
        w.hub("new_recipe", "#art:text"); w.tap("#art:text"); w.wait("#text-field"); w.reach("#text-field"); w.tap("#text-field"); w.write("Grandma Rose and her biscuits"); w.hide_keyboard()
        w.key(3); time.sleep(2 * SLOW); w.made_room(); w.start(); w.wait("#text-field", seconds=60); time.sleep(0.8 * SLOW); w.shot("paste-after-kill"); assert w.sees("~Grandma Rose and her biscuits"), "the words are gone"
        w.recipe(); w.reach("#edit-ingredients"); w.tap("#edit-ingredients"); w.wait("#editor-rows"); w.tap("Add line"); time.sleep(0.6 * SLOW); w.write("1 bay leaf for luck"); w.hide_keyboard()
        w.key(3); time.sleep(2 * SLOW); w.made_room(); w.start(); w.wait("#editor-rows", seconds=60); w.reach("~1 bay leaf for luck"); w.shot("lines-after-kill"); w.tap("Cancel"); w.wait("Save your changes?"); w.tap("Discard"); w.wait("#detail-more")

    def web():
        """A page with a recipe in it (one written for these tests), by its web address: title, amounts, steps and photo arrive without any help."""
        w.address(f"https://raw.githubusercontent.com/mrmundysr-sudo/Touch_Recipe/{os.environ.get('GITHUB_SHA') or 'claude-premium-polish'}/tests/fixtures/web-recipe.html")
        seen = w.wait("#result-continue", "#title-field", seconds=60); time.sleep(1.5 * SLOW); said = "straight to looking it over"
        if seen == "#result-continue":
            w.shot("import-web"); said = w.text_of("#result-headline"); w.reach("#result-continue"); w.tap("#result-continue"); w.wait("#title-field")
        w.shot("import-web-review"); title = w.text_of("#title-field")
        assert "Harbor Street Fish Chowder" in title, title
        w.tap("#art:save"); w.wait("#ingredient-list", seconds=40); time.sleep(1 * SLOW); w.shot("import-web-saved"); return f"{said}: {title}"[:160]

    def picked():
        """A page that keeps its recipe in plain sentences: the app's own browser opens, and a finger picks the words."""
        w.address("https://en.wikibooks.org/wiki/Cookbook:Chocolate_Chip_Cookies", copied=True)
        seen = w.wait("#browser-done", "#result-continue", "#markup-done", seconds=60)
        if seen != "#browser-done":
            w.shot("import-picked"); return f"no picking needed: {seen}"
        first = w.shot("browser-loading"); assert w.covered("#browser-close", first) is not True, "while the page is loading, its Close button and the address cannot be seen"
        w.wait("Techniques", "Equipment", "~Viewing full screen", "~Immersive mode", seconds=60)   # a page takes its time, and a finger waits for the words as well
        if w.wait("~Viewing full screen", "~Immersive mode", seconds=30, quiet=True):               # from here on words can be picked; a phone that has never shown anything in full screen explains it, once
            w.shot("browser"); w.tap("Got it")
        time.sleep(2 * SLOW); ready = w.shot("browser-ready")
        for what in ("#browser-close", "#browser-address", "#browser-go"):
            assert w.covered(what, ready) is False, f"{what} cannot be seen, or a screen reader is not told about it"
        for y in (0.42, 0.5, 0.58, 0.66):                                       # one swipe to the right along a line keeps its words
            w.swipe(w.w * 0.06, w.h * y, w.w * 0.8, w.h * y, 700)
        time.sleep(1 * SLOW); w.shot("browser-picked"); said = w.inside("#browser-done"); assert re.search(r"[0-9]", said), f"nothing is picked: {said}"
        w.back(); w.wait("Leave this page?"); w.shot("browser-leave"); w.tap("Stay"); time.sleep(0.6 * SLOW); assert w.inside("#browser-done") == said, "Back must not lose the words that were picked"
        w.tap("#browser-done"); seen = w.wait("#result-continue", "#title-field", "#markup-done", seconds=60); w.shot("import-picked")
        if seen == "#result-continue":                                          # any words will do for this test; the recipe made of them is not kept
            w.reach("Discard"); w.tap("Discard"); time.sleep(0.8 * SLOW)
        return f"{said}, then {seen}"

    def elsewhere():
        """Words are picked in the app's browser, and then something is shared from another app. What was picked waits with the unfinished recipes, and the browser does not come back."""
        w.address("https://en.wikibooks.org/wiki/Cookbook:Chocolate_Chip_Cookies", copied=True)
        if w.wait("#browser-done", "#result-continue", "#markup-done", seconds=60) != "#browser-done":
            return "no picking needed"
        w.wait("Techniques", "Equipment", seconds=60); time.sleep(4 * SLOW)
        for y in (0.42, 0.5, 0.58, 0.66):
            w.swipe(w.w * 0.06, w.h * y, w.w * 0.8, w.h * y, 700)
        time.sleep(1 * SLOW); said = w.inside("#browser-done"); assert re.search(r"[0-9]", said), f"nothing is picked: {said}"
        send("Skillet Corn\nIngredients\n4 ears corn\n2 tbsp butter\nDirections\n1. Cut the corn off the cob.\n2. Fry it in the butter."); w.wait("~is kept under Unfinished recipes", seconds=40); told = w.text_of("~is kept under Unfinished recipes"); w.wait("#markup-done", seconds=60); w.shot("browser-shared")
        assert not w.sees("#browser-address"), "the browser came back over what was shared"; w.tap("#markup-back"); w.tap("Leave"); w.wait("#art:url"); kept(1); return f"{said}; {told}"

    def by_hand():
        w.hub("new_recipe", "#art:text"); w.tap("#art:text"); w.wait("#write-blank"); w.shot("import-write"); w.tap("#write-blank"); w.wait("#title-field"); w.tap("#title-field"); w.write("Midnight Toast"); w.hide_keyboard(); w.reach("#ing-rows:row:0"); w.tap("#ing-rows:row:0"); w.write("2 slices bread\nbutter"); w.hide_keyboard(); w.shot("write")
        rows = " ".join(n.words for n in w.nodes()); assert "butter" in rows, rows[:300]
        w.key(3); time.sleep(2 * SLOW); w.made_room(); w.start(); w.wait("#art:rolodex", "#title-field", seconds=60); w.shot("write-after-kill")
        if not w.sees("#title-field"):
            w.home(); w.tap("#art:new_recipe"); w.wait("#art:url")
        seen = w.wait("#waiting-bar", "#title-field", "~Midnight Toast"); 
        if seen == "#waiting-bar":
            w.tap("#waiting-bar"); w.wait("#title-field")
        words = " ".join(n.words for n in w.nodes()); assert "Midnight Toast" in words, words[:400]
        w.tap("#art:save"); w.wait("#ingredient-list", "Save anyway", seconds=40); return "typed by hand, app closed by the system in between, nothing lost"
    w.step("A recipe shared from another app", shared)
    w.step("A recipe from the internet, by its web address", web)
    w.step("Words picked from a page in the app's browser", picked)
    w.step("Something is shared while words are being picked in that browser", elsewhere)
    w.step("Something is shared while the words of another recipe are being picked", meanwhile)
    w.step("Writing one by hand, interrupted", by_hand)
    w.step("Android closes the app over words and lines that are not saved yet", typed)


@area
def camera(w, a):
    """A handwritten card with its back, photographed with the camera app of the virtual phone. That shows a test picture and no card; what is tried is the way there and back,
    and that the first photo arrives although Android closes the app while the camera is open, as it does on phones short of memory."""
    asks = ("While using the app", "WHILE USING THE APP", "Allow", "ALLOW", "No thanks", "NO THANKS", "Don’t allow", "Next", "NEXT", "Got it", "GOT IT")
    shutter = ("#com.android.camera2:id/shutter_button", "Shutter"); tick = ("#com.android.camera2:id/done_button", "Done")

    def used_before():
        """A camera app that is opened for the very first time asks its own questions, and the one of Android 9 then goes on as an ordinary camera and hands no picture back. The camera of a real phone has been used before."""
        sh("am start -W -a android.media.action.STILL_IMAGE_CAMERA"); end = time.time() + 90 * SLOW; calm = 0
        while calm < 2:
            assert time.time() < end, "the camera app did not open; there is: " + "; ".join(n.words[:40] for n in w.nodes() if n.words)[:400]
            seen = w.sees(*asks, *shutter); calm = calm + 1 if seen in shutter else 0
            if seen in asks:
                w.tap(seen)
            time.sleep(1.5 * SLOW)
        sh("input keyevent 3"); sh("am force-stop com.android.camera2")

    def photo(away=False):
        """What Android asks the first time; then the shutter, and the tick under the picture."""
        end = time.time() + 120 * SLOW; done = False
        while time.time() < end:
            seen = w.sees(*tick, *asks, *shutter)
            if seen in tick:
                w.shot("camera-taken"); w.tap(seen); return
            if seen in shutter:
                if not done:
                    time.sleep(2 * SLOW); w.shot("camera-open")
                    if away:
                        w.made_room()
                w.tap(seen); done = True; time.sleep(2.5 * SLOW)
            elif seen:
                w.shot("camera-asks"); w.tap(seen); time.sleep(0.8 * SLOW)
            else:
                time.sleep(0.5 * SLOW)
        w.shot("missing"); raise AssertionError("the camera app did not take a picture; there is: " + "; ".join(n.words[:40] for n in w.nodes() if n.words)[:700])

    def card():
        if "No activity found" in sh("cmd package resolve-activity --brief -a android.media.action.IMAGE_CAPTURE"):
            return "this virtual phone has no camera app"
        used_before(); w.hub("new_recipe", "#art:scan"); w.tap("#art:scan"); w.wait("#scan-hand"); w.tap("#scan-hand"); time.sleep(0.6 * SLOW); w.tap("#scan-camera"); photo(away=True)
        w.wait("Got the card", seconds=60); w.shot("camera-first"); w.tap("Add the back"); photo(); w.wait("2 pages taken", seconds=60); w.shot("camera-both"); w.tap("Start typing")
        w.wait("#title-field", seconds=60); w.shot("camera-typing"); w.reach("#title-field"); w.tap("#title-field"); w.write("Roses Biscuits"); w.hide_keyboard(); w.reach("#ing-rows:row:0"); w.tap("#ing-rows:row:0"); w.write("2 cups flour"); w.hide_keyboard()
        w.tap("#art:save"); w.wait("#ingredient-list", seconds=40); w.reach("#view-original", tries=34); w.tap("#view-original"); w.wait("#original-back"); time.sleep(1.5 * SLOW); w.shot("camera-original"); page = " ".join(n.words for n in w.nodes()); assert "1 of 2" in page, page[:500]
        w.tap("#original-remove"); w.wait("Remove the stored original?"); w.tap("Remove"); w.wait("No original here"); w.shot("camera-removed")          # a card without text of its own: nothing of it may stay behind
        return "both sides of the card are kept with the recipe, and the first photo arrived although the app was closed while the camera was open; removed again when asked to"
    w.step("A handwritten card and its back, with the phone's camera", card)


@area
def scanning(w, a):
    """A photograph and two PDFs, handed over the way a gallery or a mail program does it, and read by the build a family gets: everything that looked unused was cut
    out of it, and its text recognition is Google's own machine code, once for every kind of processor. (RealPhoneTest reads the same things with the build for testing.)"""
    from kitchen import ROOT, typed_card
    pdfs = os.path.join(ROOT, "app/src/test/resources/fixtures/pdf"); cookies = ["2½ cups all-purpose flour", "1 cup (2 sticks) unsalted butter, softened", "1 tablespoon whole milk", "Heat the oven to 375", "Cool on the sheets for 5 minutes",
                                                                                "Prep time: 20 min", "Cook time: 11 min", "Serves: 36"]   # three facts side by side on one line: the gaps between them are often lost in reading
    with open("typed-card.jpg", "wb") as f:
        f.write(typed_card())

    def send(path, kind):
        """The file lies in the phone's storage, and the other app says where."""
        name = os.path.basename(path); there = f"/sdcard/Download/{name}"; adb("push", path, there); row = None; end = time.time() + 40 * SLOW
        sh(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{there}"); sh(f"content call --uri content://media/ --method scan_file --arg /storage/emulated/0/Download/{name}")
        while not row and time.time() < end:
            row = re.search(r"_id=(\d+)", sh(f"content query --uri content://media/external/file --projection _id --where \"_data='/storage/emulated/0/Download/{name}'\"")); time.sleep(0.5)          # by its place: Android 9 gives only pictures, films and songs a name in this list
        assert row, f"Android's list of files does not know {name}"
        uri = f"content://media/external/{'images/media' if kind.startswith('image') else 'file'}/{row[1]}"; w.home()
        said = sh(f"am start -W -a android.intent.action.SEND -n {w.p}/com.mundymorning.touchrecipe.ShareImport -d {uri} -t {kind} --eu android.intent.extra.STREAM {uri} --grant-read-uri-permission")
        assert "Error" not in said and "Exception" not in said, said[-400:]

    def read(name, path, kind, title, words):
        began = time.time(); send(path, kind); w.read_and_save(name); page = w.whole_page(); flat = re.sub(r"\s+", " ", page.replace("\u00a0", " "))
        missing = [x for x in [title, *words] if x not in flat]; assert not missing, f"missing: {missing}; read: {flat[:900]}"
        # the line of a small fraction is easily lost on the way ("12 teaspoon salt" for 1/2): then the app has to say so before anything is saved
        lost = "12 teaspoon fine sea salt" in flat; assert ("“12 teaspoon fine sea salt” may mean ½ teaspoon" in w.sheet) == lost, f"lost line {lost}, but the sheet says: {w.sheet[:600]}"
        return f"“{title}” and {len(words)} lines word for word{', the one amount read wrong was pointed out' if lost else ''}, {time.time() - began:.0f} s with every tap"
    w.step("A photographed card, read and saved", lambda: read("scan-card", "typed-card.jpg", "image/jpeg", "Molasses Cookies", ["¾ cup butter", "¼ cup molasses", "2 tsp baking soda", "Stir in the flour and baking soda.", "Bake at 375 degrees for 10 minutes."]))
    w.step("A PDF with two columns", lambda: read("scan-pdf", os.path.join(pdfs, "recipe-twocol.pdf"), "application/pdf", "Brown Sugar Chocolate Chip Cookies", cookies))

    def two():
        """Of two recipes in one text the first is colored, and a note says so by its name. One tap takes the other one instead."""
        text = "\\n".join(["Tomato Soup", "Serves 4", "Ingredients", "2 cups stock", "3 tomatoes", "Directions", "Simmer everything for 20 minutes.", "", "Garlic Bread", "Serves 6", "Ingredients", "1 loaf bread", "4 cloves garlic", "Directions", "Bake at 400 for 10 minutes."])
        w.home(); said = sh(f"am start -W -a android.intent.action.SEND -n {w.p}/com.mundymorning.touchrecipe.ShareImport -t text/plain --es android.intent.extra.TEXT $'{text}'"); assert "Error" not in said and "Exception" not in said, said[-400:]
        w.wait("~2 recipes here", seconds=60); note = w.text_of("~2 recipes here"); w.shot("scan-two"); assert "“Tomato Soup”" in note, note
        w.tap("#markup-other"); w.wait("~“Garlic Bread” is colored now"); w.shot("scan-other"); w.tap("#markup-done"); seen = w.wait("#result-continue", "#title-field", seconds=60)
        if seen == "#result-continue":
            w.reach(seen); w.tap(seen); w.wait("#title-field")
        name = w.text_of("#title-field"); page = w.whole_page(); assert name == "Garlic Bread" and "4 cloves garlic" in page and "tomatoes" not in page, f"{name}: {page[:600]}"
        w.stop(); w.start(); w.wait("#art:stove", seconds=60); return note
    w.step("Two recipes in one text", two)
    w.step("A PDF that is only a picture of a page", lambda: read("scan-picture", os.path.join(pdfs, "recipe-scanned.pdf"), "application/pdf", "Brown Sugar Chocolate Chip Cookies", cookies))


SITES = ["https://www.recipetineats.com/pancake-recipe/", "https://cookieandkate.com/best-lentil-soup-recipe/", "https://www.kingarthurbaking.com/recipes/classic-chocolate-chip-cookies-recipe", "https://www.budgetbytes.com/naan/",
         "https://sallysbakingaddiction.com/best-banana-bread-recipe/", "https://www.bbcgoodfood.com/recipes/easy-pancakes", "https://www.allrecipes.com/recipe/10813/best-chocolate-chip-cookies/", "https://www.inspiredtaste.net/24593/essential-pancake-recipe/"]


@area
def websites(w, a):
    """Pages people really cook from, each opened once, the way a person would. A site may answer a phone in a data centre differently from one at home, so a page that declines is written down and not counted as a fault of the app."""
    read = []

    def one(url):
        name = re.sub(r"^https://(www\.)?|/.*", "", url); said = w.address(url, copied=True); seen = w.wait("#result-continue", "#title-field", "#browser-done", "#browser-checking", "#import-error", seconds=70); time.sleep(1 * SLOW); w.shot(f"web-{name}")
        if seen == "#result-continue":                                          # a recipe that is sure opens on its review page by itself, and its result is not to be seen in passing
            assert w.sees(seen), "the result was shown for a moment on the way to the review page"
        if seen not in ("#title-field", "#result-continue"):
            said = w.text_of("#import-error")[:120] or "it only opens for a real browser, so the app opened its own there"; time.sleep(6 * SLOW); seen = w.sees("#title-field", "#result-continue", "#browser-recipe"); waits = w.sees("#browser-checking"); w.shot(f"web-{name}-later")
            if not seen:
                w.stop(); w.start(); w.wait("#art:stove", seconds=60); return said + ("; the website is still making sure that a person is reading, and the app says so" if waits else "")
            if seen == "#browser-recipe":                                       # a whole recipe is on the page, and one tap brings it in
                w.tap(seen); seen = w.wait("#title-field", "#result-continue", seconds=40)
            said += " and found the recipe on the page"
        read.append(name)
        if seen == "#title-field":                                              # everything was there: it opens to be looked over, and is saved
            title = w.text_of("#title-field"); w.tap("#art:save"); w.wait("#ingredient-list", seconds=60); time.sleep(1.5 * SLOW); w.shot(f"web-{name}-saved")
            facts = [n.words for n in w.nodes() if re.search(r"^(Prep|Cook|Total) time|^Serves|^Photo of", n.words)]; w.home(); return f"{said}; {title}: {'; '.join(facts)[:200]}"
        whole = " ".join(n.words for n in w.nodes()); facts = re.search(r"\d+ ingredients?.{0,40}", whole); headline = w.text_of("#result-headline")
        w.reach("Discard"); w.tap("Discard"); time.sleep(0.6 * SLOW); w.home(); return f"{said}; {headline} {facts[0] if facts else whole[:80]}"
    for url in SITES:
        w.step("From " + re.sub(r"^https://(www\.)?|/.*", "", url), lambda u=url: one(u))
    w.step("Most recipe websites arrive by their address", lambda: f"{len(read)} of {len(SITES)}: {', '.join(read)}")


@area
def safekeeping(w, a):
    def save():
        w.hub("drawer", "#art:backup"); w.shot("drawer"); w.tap("#art:backup"); w.wait("#backup-export"); w.shot("backup"); w.tap("#backup-export"); time.sleep(3 * SLOW); w.shot("backup-picker")
        w.tap("SAVE") if w.sees("SAVE") else w.tap("Save"); w.wait("~Saved and checked", "~Saved:", seconds=90); said = w.text_of("~Saved"); w.shot("backup-saved"); return said[:140]

    def folder():
        """The chooser opens in the phone's Documents folder, so all it takes is Use this folder and Allow."""
        w.home(); w.tap("#art:drawer"); w.tap("#art:backup"); w.reach("#auto-choose"); w.tap("#auto-choose"); time.sleep(3 * SLOW); w.shot("folder-picker")
        assert not w.sees("~Can’t use this folder", "~Can't use this folder"), "the chooser opens in a folder Android does not allow"
        for word in ("USE THIS FOLDER", "Use this folder", "SELECT", "Select", "ALLOW", "Allow"):
            if w.sees(word):
                w.tap(word); time.sleep(1.2 * SLOW)
        w.wait("#auto-state", seconds=60); w.reach("#auto-state"); w.shot("folder-chosen"); return w.text_of("#auto-state")
    w.step("A backup through Android's file picker", save)
    w.step("A folder for the daily backup", folder)


@area
def sharing(w, a):
    def send():
        w.recipe(); w.tap("#detail-more"); w.wait("#detail-send"); w.tap("#detail-send"); w.wait("#send-go", "#send-parcel"); w.shot("send"); w.reach("#send-go"); w.tap("#send-go"); time.sleep(5 * SLOW); w.shot("send-sheet")
        top = w.front(); own = w.sees("~Import to Touch Recipe"); w.back(); assert w.p not in top or w.sees("#send-status"), top
        assert not own, "the app offers to send the recipe to itself"
        return top[-90:]

    def receive():
        """Anna sends her version of our soup and a recipe that is new here. Nothing of ours may change without a tap."""
        adb("push", a.anna, "/sdcard/Download/from-anna.touchrecipe"); sh("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/from-anna.touchrecipe")
        w.hub("drawer", "#art:print"); w.tap("#art:print"); w.wait("#open-shared"); w.shot("print-and-share"); w.reach("#open-shared"); w.tap("#open-shared"); w.pick_file("from-anna.touchrecipe")
        w.wait("#receive-summary", seconds=60); w.shot("receive"); said = w.text_of("#receive-summary"); assert "1 new" in said and "1 different" in said, said
        w.down(0.4); w.shot("receive-below"); button = w.inside("#receive-add"); w.reach("#receive-add"); w.tap("#receive-add"); w.wait("#recipe-list", seconds=40); time.sleep(1 * SLOW); w.shot("received")
        w.recipe("plums", "Plum Cake"); w.shot("received-recipe"); return f"{said[:60]}; “{button}”"

    def opened():
        """The same file tapped in Android's own Files app."""
        w.home(); files = next((p for p in ("com.google.android.documentsui", "com.android.documentsui") if p in sh("pm list packages documentsui")), ""); sh(f"am start -n {files}/com.android.documentsui.files.FilesActivity"); time.sleep(2.5 * SLOW); w.shot("files-app")
        w.pick_file("from-anna.touchrecipe"); time.sleep(1.5 * SLOW); seen = w.wait("#receive-summary", "~Recipe Preview", "~Touch Recipe", seconds=30); w.shot("files-opened")
        if seen != "#receive-summary":                                           # two apps can open it, so Android asks which
            w.tap(seen); time.sleep(1 * SLOW); once = w.sees("Just once", "JUST ONCE")
            if once:
                w.tap(once)
            w.wait("#receive-summary", seconds=40)
        w.shot("files-received"); said = w.text_of("#receive-summary"); assert "Nothing will be added" in said, said; w.tap("#receive-close"); return said[:80]
    w.step("Sending a recipe opens Android's share sheet", send)
    w.step("What Anna sent", receive)
    w.step("Opening what Anna sent from the Files app", opened)


@area
def printing(w, a):
    def pages():
        w.recipe(); w.tap("#detail-more"); w.reach("#detail-print"); w.tap("#detail-print"); w.wait("#page:0", seconds=60); time.sleep(3 * SLOW); w.shot("pages"); w.tap("#page:0"); w.wait("#page-close"); time.sleep(4 * SLOW); w.shot("page-large"); w.tap("#page-close"); w.wait("#pages-print")

    def dialog():
        w.tap("#pages-print"); time.sleep(8 * SLOW); w.shot("print-dialog"); seen = " ".join(n.words for n in w.nodes()); top = w.front(); w.back(); assert "printspooler" in top or "PDF" in seen, top + seen[:200]
        return "Android's print dialog opens with the pages"

    def book():
        w.hub("drawer", "#art:print"); w.tap("#art:print"); w.wait("#cookbooks"); w.shot("print-share"); w.reach("#cookbooks"); w.tap("#cookbooks"); w.wait("#book-shelf", "#book:book", "#book-page"); w.shot("cookbooks")
        if w.sees("#book:book"):
            w.tap("#book:book")
        w.wait("#book-page"); w.shot("cookbook"); w.reach("#book-pages"); w.tap("#book-pages"); w.wait("#page:0", seconds=120); time.sleep(5 * SLOW); w.shot("cookbook-pages")
    w.step("The recipe on paper", pages)
    w.step("Android's print dialog", dialog)
    w.step("The family cookbook, typeset", book)


@area
def drawer(w, a):
    def each():
        for id, page in (("settings", "Settings"), ("categories", "Category Management"), ("themes", "Themes"), ("help", "Help"), ("tools", "Timer & Tools")):
            w.home(); w.tap("#art:drawer"); w.tap(f"#art:{id}"); w.wait(f"#utility:{page}", "#tool-timer"); w.shot("drawer-" + id)
        return "Settings, Categories, Themes, Help, Timer & Tools"

    def dark():
        w.home(); w.tap("#art:drawer"); w.tap("#art:themes"); w.wait("#theme:DARK"); w.tap("#theme:DARK"); time.sleep(1 * SLOW); w.shot("dark-themes"); w.home(); time.sleep(1 * SLOW); w.shot("dark-kitchen"); w.recipe(); w.shot("dark-recipe"); w.tap("#art:cook"); w.wait("#step-text"); w.shot("dark-cook")
        w.home(); w.tap("#art:calendar"); w.wait("#planner-list"); w.shot("dark-planner"); w.home(); w.tap("#art:drawer"); w.tap("#art:themes"); w.wait("#theme:SYSTEM"); w.tap("#theme:SYSTEM")
    w.step("Everything in the drawer opens", each)
    w.step("The dark theme", dark)


@area
def twice(w, a):
    """Many people tap everything twice. The second tap lands on what the first one has brought up: it must not press anything there, nor close it again."""
    def page():
        time.sleep(1.5 * SLOW); return [(n.get("resource-id", ""), n.words, n.get("checked"), n.get("selected")) for n in w.nodes() if w.p in n.get("package", "") and (n.words or n.get("resource-id"))]

    def same(what, before, thing):
        """One tap and two taps lead to the same page, and nothing on it has been touched."""
        before(); w.tap(thing); one = page(); before(); w.twice(thing); two = page(); w.shot("twice-" + what)
        odd = [x for x in two if x not in one] + [x for x in one if x not in two]; assert not odd, (what, odd[:6])

    def question():
        """“Delete everything” stands at the end of a long page. Who comes from the question itself is still there."""
        if w.sees("#wipe-go"):
            w.back(); time.sleep(0.8 * SLOW); w.wait("#wipe")
        else:
            w.home(); w.tap("#art:drawer"); w.tap("#art:settings"); w.reach("#wipe")

    def shelf():
        w.home(); w.tap("#art:rolodex"); w.wait("#recipe-card:*", "#rolodex-card")

    def opened():
        """Each of them twice over: the first look at a page may still show where to tap."""
        for what, before, thing in (("recipe", shelf, "#recipe-card:*"), ("menu", w.recipe, "#detail-more"), ("settings", lambda: (w.home(), w.tap("#art:drawer")), "#art:settings"), ("kitchen", w.home, "#art:calendar"), ("everything", question, "#wipe")):
            before(); w.tap(thing); time.sleep(1 * SLOW); same(what, before, thing)
        w.wait("#wipe-go"); w.recipe(); return "a recipe, its menu, Settings, the planner; “Delete everything” still asks, and everything is still there"

    def ticked():
        w.recipe(); w.reach("#ingredient:*"); row = w.find("#ingredient:*")[0]; tag = "#" + row["resource-id"]; was = row["checked"]; w.twice(tag); time.sleep(1 * SLOW); now = w.find(tag)[0]["checked"]; w.shot("twice-ticked"); assert now != was, "the second tap has taken the tick back"; w.tap(tag); return "one ingredient"

    def onward():
        """Only taps are left out: a finger that slides is heard at once, however soon after a tap it comes."""
        w.recipe(); w.reach("#ingredient:*"); row = w.find("#ingredient:*")[0]; tag = "#" + row["resource-id"]; was = row["checked"]; top = row.box[1]; w.onward(tag); time.sleep(1 * SLOW)
        now = w.find(tag); w.shot("twice-onward"); assert not now or now[0].box[1] < top - 60, f"the page has not moved: {top} -> {now[0].box[1]}"
        w.recipe(); w.reach(tag); assert w.find(tag)[0]["checked"] != was, "the tick is not there"; w.tap(tag); return "the ingredient is ticked and the page has moved" + (f" by {top - now[0].box[1]} points" if now else " on")

    def timers():
        w.home(); w.tap("#art:drawer"); w.tap("#art:tools"); w.wait("#tool-timer"); n = len(w.find("#timer:*")); w.reach("10 min"); w.twice("10 min"); time.sleep(1 * SLOW)
        if w.sees("Allow"):
            w.tap("Allow"); time.sleep(0.8 * SLOW)
        w.up(); w.shot("twice-timer"); assert len(w.find("#timer:*")) == n + 1 and w.sees("Pause"), [x.words for x in w.nodes() if x.words][:20]
        w.twice("Pause"); time.sleep(0.8 * SLOW); assert not w.sees("Pause"), "the second tap has started it again"; w.tap("~Remove "); return "ten minutes, one timer, and paused with two taps"
    w.step("Whatever is opened with two taps stays open and untouched", opened)
    w.step("A tick set with two taps stays", ticked)
    w.step("Ticked and scrolled on in one go", onward)
    w.step("A kitchen timer, and no second one", timers)


@area
def bell(w, a):
    """How punctual is the bell when the app is gone and the screen dark, on a phone where nobody has allowed exact alarms? And does it stay when another app is in front?"""
    def begin():
        """Starts the timer of a step and says when it is due."""
        w.recipe(); w.tap("#art:cook"); w.wait("#step-text")
        if not w.sees("#clock-face"):
            w.tap("#art:next"); time.sleep(0.6 * SLOW)
        sh("logcat -b events -c"); w.start_timer(); time.sleep(2 * SLOW); left = w.text_of("#clock-face"); now = float(sh("date +%s.%3N")); m, s = (int(x) for x in re.search(r"(\d+):(\d\d)", left).groups()); due = now + m * 60 + s
        exact = re.search(r"channel=timer_counting.*?when=(\d{13})", sh("dumpsys notification --noredact"), re.S)
        return int(exact[1]) / 1000 if exact and abs(int(exact[1]) / 1000 - due) < 30 else due

    def behind():
        """Someone reads their mail while the pot simmers: Cook Mode is still open behind the other app. The bell rings, and its notification waits until somebody looks."""
        due = begin(); w.key(3); time.sleep(1); sh("am start -a android.settings.SETTINGS"); rang = ""
        while not rang and float(sh("date +%s.%3N")) < due + 60:
            time.sleep(3); rang = sh("logcat -b events -v epoch -d | grep notification_enqueue | grep timer_bell | tail -1").strip()
        assert rang, "no bell a minute after it was due"; time.sleep(12); assert sh(f"pidof {w.p}").strip(), "the app was to stay open behind the other one"
        waits = "channel=timer_bell" in sh("dumpsys notification --noredact"); sh("cmd statusbar expand-notifications"); time.sleep(1.5 * SLOW); w.shot("bell-behind"); sh("cmd statusbar collapse"); assert waits, "the notification had gone twelve seconds after the bell"
        late = float(rang.split()[0]) - due; print(f"BELL behind another app: {late:+.1f} s", flush=True); w.start(); w.wait("~Time’s up", seconds=30); w.shot("bell-behind-back"); assert abs(late) < 5, f"{late:+.1f} s"
        w.tap("OK"); time.sleep(1 * SLOW); return f"the bell came {late:+.1f} s from when it was due, its notification waited, and Cook Mode said so too"

    def once(asleep):
        due = begin(); w.key(3); time.sleep(2); sh(f"am kill {w.p}"); gone = not sh(f"pidof {w.p}").strip(); sh("input keyevent 223")
        if asleep:
            sh("dumpsys battery unplug"); sh("dumpsys deviceidle force-idle deep")
        how = f"app {'gone' if gone else 'still there'}, {sh('dumpsys deviceidle get deep').strip().lower() if asleep else 'screen dark'}"; rang = ""
        while not rang and float(sh("date +%s.%3N")) < due + 300:
            time.sleep(4); rang = sh("logcat -b events -v epoch -d | grep notification_enqueue | grep timer_bell | tail -1").strip()
        if asleep:
            sh("dumpsys deviceidle unforce"); sh("dumpsys battery reset")
        sh("input keyevent 224"); sh("input keyevent 82"); time.sleep(1); sh("cmd statusbar expand-notifications"); time.sleep(1.5 * SLOW); w.shot("bell-asleep" if asleep else "bell"); sh("cmd statusbar collapse")
        assert rang, f"{how}: no bell five minutes after it was due"
        late = float(rang.split()[0]) - due; print(f"BELL {how}: {late:+.1f} s", flush=True); assert abs(late) < 5, f"{how}: {late:+.1f} s"
        return f"{how}: the bell came {late:+.1f} s from when it was due"
    w.step("The bell with the app closed", lambda: once(False))
    w.step("The bell while the phone is fast asleep", lambda: once(True))
    w.step("The bell while another app is open", behind)


@area
def restart(w, a):
    """The phone is switched off and on again while a timer counts."""
    def reboot():
        w.recipe(); w.tap("#art:cook"); w.wait("#step-text"); w.tap("#art:next"); time.sleep(0.6 * SLOW); w.start_timer(); time.sleep(2 * SLOW); asked = time.time(); left = w.text_of("#clock-face"); began = time.time(); assert "04:" in left, left
        adb("reboot"); time.sleep(12); adb("wait-for-device", timeout=240); end = time.time() + 240
        while sh("getprop sys.boot_completed").strip() != "1" and time.time() < end:
            time.sleep(2)
        up = time.time() - began; sh("input keyevent 82"); end = time.time() + 120; set_again = ""
        while not set_again and time.time() < end:
            set_again = sh(f"dumpsys alarm | grep -A4 '{w.p}' | grep -m1 -B1 -A3 TimerReceiver"); time.sleep(3)
        w.eyes.start(); assert set_again, "no alarm for the timer after the restart"
        w.start(); w.wait("#art:stove", seconds=60); w.home(); time.sleep(1 * SLOW); w.shot("restart-kitchen"); w.tap("#art:stove"); w.wait("#clock-face"); time.sleep(0.6 * SLOW)
        # reading the screen takes a moment, on a slow machine many seconds; the clock was read some time between asking and the answer
        ask2 = time.time(); now = w.text_of("#clock-face"); got2 = time.time(); w.shot("restart-cook")
        m, s = (int(x) for x in re.search(r"(\d+):(\d\d)", now).groups()); m0, s0 = (int(x) for x in re.search(r"(\d+):(\d\d)", left).groups()); gone = (m0 * 60 + s0) - (m * 60 + s); least, most = ask2 - began, got2 - asked
        assert least - 3 <= gone <= most + 3, f"{left} before, {now} after {least:.0f} to {most:.0f} s"
        w.key(3); w.until = began + m0 * 60 + s0; return f"back after {up:.0f} s, the alarm was set again by itself, the clock is right ({now})"

    def rings():
        time.sleep(max(0, w.until - time.time()) + 8); shade = sh("dumpsys notification --noredact"); mine = [x.strip() for x in shade.splitlines() if "android.title" in x or "android.text" in x]
        sh("cmd statusbar expand-notifications"); time.sleep(1.5 * SLOW); w.shot("restart-rings"); seen = " ".join(n.words for n in w.nodes()); sh("cmd statusbar collapse"); assert re.search(r"[Tt]ime.s up|is done|finished", seen), seen[:300] + " | " + " ".join(mine)[:300]
        return "it rings while something else is on the screen: " + next((x for x in mine if re.search(r"[Tt]ime.s up|done|finished", x)), "")[:90]
    if w.step("A timer lives through a restart of the phone", reboot):
        w.step("It rings when its time is up", rings)


@area
def android_backup(w, a):
    """Android's own backup, on a new phone with nothing but the person's Google account. Android's test service on the phone stands in for Google's."""
    def saved():
        sh("bmgr enable true"); names = [x.strip(" *") for x in sh("bmgr list transports").splitlines()]; local = next((x for x in names if "LocalTransport" in x), None); assert local, names
        sh("settings put secure backup_local_transport_parameters is_encrypted=true"); chosen = sh(f"bmgr transport {local}").strip(); w.home(); w.key(3); time.sleep(2 * SLOW)
        out = sh(f"bmgr backupnow {w.p}", timeout=400).strip(); assert f"Package {w.p} with result: Success" in out, chosen + " " + out[-500:]; return out.splitlines()[-1][:120]

    def back():
        adb("uninstall", w.p, timeout=120); adb("install", a.apk, timeout=240); out = sh(f"bmgr restore 1 {w.p}", timeout=400).strip()
        w.start(); seen = w.wait("#art:rolodex", "#welcome-done", seconds=60); w.shot("android-backup-kitchen"); assert seen == "#art:rolodex", "the welcome page of an empty app; " + out[-300:]
        w.recipe(); w.shot("android-backup-recipe"); w.reach("#view-original", tries=34); w.tap("#view-original"); w.wait("#original-back"); time.sleep(1.5 * SLOW); w.shot("android-backup-original")
        w.hub("rolodex", "#recipe-list"); n = w.text_of("~18 recipes"); return f"the kitchen, the photo and the handwritten card are back; {out.splitlines()[-1][:80]} {n[:40]}"
    if w.step("Android's own backup takes the kitchen", saved):
        w.step("On a new phone everything is there again", back)


def main():
    p = argparse.ArgumentParser(); p.add_argument("--anna", default="from-anna.touchrecipe"); p.add_argument("--apk", default="built/app-preview.apk"); p.add_argument("package"); p.add_argument("shots"); p.add_argument("areas", nargs="*"); p.add_argument("--kitchen", default="kitchen.touchrecipe"); p.add_argument("--fresh", action="store_true"); p.add_argument("--prefix", default="")
    a = p.parse_args(); w = Walk(a.package, a.shots, a.prefix); adb("logcat", "-b", "crash", "-c"); began = time.time()
    for name in a.areas or [x for x in AREAS if x not in ("restart", "android_backup", "bell", "websites", "camera")]:         # they change the phone, or need something outside the app, so they are only done when asked for
        print(f"-- {name.replace('_', ' ')}", flush=True)
        AREAS[name](w, a)
        try:
            bad = w.crashes()
        except subprocess.TimeoutExpired:
            print("GONE  the virtual phone stopped answering", flush=True); w.steps.append((f"the virtual phone lives through {name}", False, "it stopped answering")); break
        if bad:
            w.steps.append((f"no crash during {name}", False, " | ".join(bad[:3]))); print("CRASH", "\n".join(adb("logcat", "-d", "-b", "crash").splitlines()[:40]), flush=True); adb("logcat", "-b", "crash", "-c")
    for what, pages in sorted(w.access.items()):
        print(f"ACCESS {what} on {', '.join(dict.fromkeys(pages))}"[:300], flush=True)
    failed = [s for s in w.steps if not s[1]]
    with open(os.path.join(a.shots, f"{a.prefix}walk.json"), "w") as f:
        json.dump([{"step": n, "ok": ok, "said": said[:600]} for n, ok, said in w.steps], f, indent=1, ensure_ascii=False)
    print(f"WALK {len(w.steps)} steps, {len(failed)} failed, {time.time() - began:.0f} s", flush=True)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
