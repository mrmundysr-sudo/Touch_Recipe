#!/usr/bin/env python3
"""Developer-only end-to-end check of the screen-recording import in a phone-size Chromium (not part of `npm test`).
Needs python3 + playwright + Pillow and a Chrome/Chromium binary (set CHROME=/path if it is not /usr/bin/google-chrome).
It draws a few scrolled "screenshots" of a recipe post, pretends to be the native bridge (video picker, stills, two reads per still),
then drives the real screen with a mouse: first pass, swipe, restart (green/yellow), accept-all, the circle sheet, and the handoff
to Recipe Rescue. Screenshots go to $OUT (default /tmp/e2e-recording). Exit code 1 on any failed check or console error."""
import base64, io, json, os, shutil, subprocess, sys, tempfile, time
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
OUT = Path(os.environ.get("OUT", "/tmp/e2e-recording")); OUT.mkdir(parents=True, exist_ok=True)
CHROME = os.environ.get("CHROME", "/usr/bin/google-chrome")
PORT = 8765

LINES = ["@chefmia  2h ago  #pasta", "Creamy Garlic Pasta", "Ingredients", "2 cups pasta", "1 1/2 cups water", "1 tbsp olive oil", "3 cloves garlic",
         "1/2 tsp salt", "2 tbsp grated cheese", "Directions", "1. Boil the pasta in salted water until tender.", "2. Drain well and set the pasta aside.",
         "3. Heat the olive oil in a large pan.", "4. Stir in the garlic and cook for one minute.", "5. Add the pasta and toss to coat.",
         "6. Serve warm with grated cheese.", "Follow for more recipes! #foodie", "1.2K likes"]
FW, FH, PITCH, TOP = 600, 560, 56, 24
PAGE_H = TOP + PITCH * len(LINES) + 40
font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 22)

page_img = Image.new("RGB", (FW, PAGE_H), (250, 246, 238)); d = ImageDraw.Draw(page_img)
words_at = []  # per line: [(text, x, w)]
for i, text in enumerate(LINES):
    x = 30; row = []
    for tok in text.split(" "):
        if not tok: x += 8; continue
        w = d.textlength(tok, font=font); d.text((x, TOP + i * PITCH), tok, font=font, fill=(40, 30, 20)); row.append((tok, x, w)); x += w + d.textlength(" ", font=font)
    words_at.append(row)

def frame_at(pos): return page_img.crop((0, pos, FW, pos + FH))
def fp(img):
    g = img.convert("L").resize((24, 96)); return base64.b64encode(g.tobytes()).decode()
def lines_at(pos, variant):
    out = []
    for i, row in enumerate(words_at):
        y = TOP + i * PITCH - pos
        if y < 6 or y + 30 > FH - 6: continue
        text = " ".join(t for t, _, _ in row)
        shown = text
        if variant == "raw" and text == "1 1/2 cups water": shown = "11/2 cups water"
        toks = shown.split(" ")
        words = [{"text": t, "x": row[min(k, len(row) - 1)][1] / FW, "y": y / FH, "w": row[min(k, len(row) - 1)][2] / FW, "h": 28 / FH} for k, t in enumerate(toks)]
        x0 = row[0][1] / FW; w1 = (row[-1][1] + row[-1][2]) / FW - x0
        out.append({"text": shown, "conf": 0.9 if variant == "raw" else 0.8, "x": x0, "y": y / FH, "w": w1, "h": 28 / FH, "words": words})
    return {"lines": out, "width": FW, "height": FH, "variant": variant}

www = Path(tempfile.mkdtemp()) / "www"; shutil.copytree(ROOT / "www", www)
(www / "frames").mkdir()
positions = list(range(0, PAGE_H - FH + 1, 70))
cands, reads = [], {}
for k, pos in enumerate(positions):
    im = frame_at(pos); fn = f"f{pos}.jpg"; im.save(www / "frames" / fn, quality=92)
    cands.append({"id": f"c{k}", "t": k * 0.25, "file": f"/frames/{fn}", "sharp": 90.0, "fp": fp(im), "w": FW, "h": FH})
    for v in ("raw", "clahe"): reads[f"/frames/{fn}:{v}"] = lines_at(pos, v)
MOCK = """
(() => { const D = %s, R = %s; window.__deleted = []; window.__calls = [];
  const video = { async pickVideo() { return { path: '/frames/rec.mov' }; }, async extractCandidates() { window.__calls.push('extract'); return { frames: D, dir: '/frames', duration: 3 }; },
    async recognizeFile({ path, variant }) { window.__calls.push(variant); return R[path + ':' + variant]; }, async deleteFiles({ paths }) { window.__deleted.push(...paths); return { deleted: paths.length }; } };
  window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: (n) => n === 'TouchRecipeVideo', Plugins: { TouchRecipeVideo: video }, convertFileSrc: (p) => p.replace('file://', '') }; })();
""" % (json.dumps(cands), json.dumps(reads))

srv = subprocess.Popen([sys.executable, "-m", "http.server", str(PORT), "--bind", "127.0.0.1"], cwd=www, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
time.sleep(0.8)
fails, errors = [], []
def ok(cond, msg):
    print(("ok   - " if cond else "FAIL - ") + msg)
    if not cond: fails.append(msg)

try:
    with sync_playwright() as p:
        b = p.chromium.launch(executable_path=CHROME, args=["--no-sandbox"])
        ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2)
        pg = ctx.new_page(); pg.add_init_script(MOCK)
        pg.on("pageerror", lambda e: errors.append("pageerror: " + str(e)))
        pg.on("console", lambda m: errors.append("console: " + m.text + " " + str(m.location.get("url"))) if m.type == "error" and "favicon" not in str(m.location.get("url")) else None)
        pg.goto(f"http://127.0.0.1:{PORT}/"); pg.wait_for_function("window.__app", timeout=20000)
        pg.evaluate("window.__app.ctx.prefs.welcomeSeen = true")
        pg.wait_for_function("window.__app.nav.current.name === 'hub'", timeout=20000)
        pg.evaluate("window.__app.nav.go('recording', { videoPath: '/frames/rec.mov' })")
        pg.wait_for_selector(".rec-doc .rec-w", timeout=20000); pg.wait_for_timeout(400)
        shot = lambda n: pg.screenshot(path=str(OUT / f"{n}.png"))
        shot("01-first-pass")

        n_words = pg.locator(".rec-w").count()
        calls = pg.evaluate("window.__calls")
        ok(n_words > 40, f"words drawn ({n_words})")
        ok(calls.count("raw") == calls.count("clahe") and calls.count("raw") >= 2, f"every chosen still is read twice ({calls})")
        ok(pg.locator(".rec-frame").count() == 3, "three pages chosen from the recording")
        ok(pg.locator(".rec-seam").count() == 2, "a cut between each page")
        ok(pg.locator(".rec-line").count() > 8, "black bubbles drawn for the app's guess")
        ok(pg.locator(".rec-w.anchor").count() >= 4, "join words marked on both sides of each cut")
        ok(pg.locator(".rec-w.k-guess").count() > 20 and pg.locator(".rec-w.k-cut").count() == 0, "nothing is struck out before the person reviews")
        ok(len(pg.evaluate("window.__deleted")) >= len(cands) - 3, "unused stills are deleted straight away")

        def rect(wid):
            r = pg.locator(f'[data-w="{wid}"]').bounding_box(); return r
        def swipe(a, b_, steps=14):
            ra, rb = rect(a), rect(b_)
            pg.mouse.move(ra["x"] + ra["width"] / 2, ra["y"] + ra["height"] / 2); pg.mouse.down()
            pg.mouse.move(rb["x"] + rb["width"] / 2, rb["y"] + rb["height"] / 2, steps=steps); pg.mouse.up(); pg.wait_for_timeout(200)
        cls = lambda wid: pg.locator(f'[data-w="{wid}"]').get_attribute("class")

        # one swipe along "2 cups pasta" (line 3 of page 1)
        swipe("f0.3.0", "f0.3.2"); shot("02-first-swipe")
        ok("k-agreed" in cls("f0.3.0") and "c-blue" in cls("f0.3.2"), "a swipe over the app's guess turns the text blue inside the black bubble")
        ok("k-cut" in cls("f0.6.0"), "the guessed lines left out are struck through once reviewing starts")
        ok(pg.locator('[data-testid="rec-done"]').inner_text().strip() in ("Make my recipe", "1 spot to confirm"), "the Done button shows the state")

        # pause and restart on "1 tbsp olive oil": stroke to "tbsp", lift, stroke again from "tbsp"
        swipe("f0.5.0", "f0.5.1"); swipe("f0.5.1", "f0.5.3"); shot("03-restart")
        ok("c-green" in cls("f0.5.1"), "the word the finger restarted on is green")
        ok("c-yellow" in cls("f0.5.2") and "c-yellow" in cls("f0.5.3"), "the rest of the restarted stroke is yellow")
        ok("c-blue" in cls("f0.5.0"), "the words before the pause stay blue")

        # a swipe past the app's guess: the sign-off line is outside the guess, so the words get a blue bubble of their own
        pg.evaluate("document.querySelector('.rec-scroll').scrollTop = document.querySelector('.rec-scroll').scrollHeight")
        pg.wait_for_timeout(250); shot("04-end-of-page")

        # tap a line to keep it, then tap again to cut it
        pg.evaluate("document.querySelector('.rec-scroll').scrollTop = 0"); pg.wait_for_timeout(200)
        r = rect("f0.7.0"); pg.mouse.click(r["x"] + 4, r["y"] + r["height"] / 2); pg.wait_for_timeout(200)
        ok("k-agreed" in cls("f0.7.0"), "tapping a line keeps it")
        r = rect("f0.7.0"); pg.mouse.click(r["x"] + 4, r["y"] + r["height"] / 2); pg.wait_for_timeout(200)
        ok("k-cut" in cls("f0.7.0"), "tapping it again cuts it")

        # undo and redo
        pg.locator('[data-testid="rec-undo"]').click(); pg.wait_for_timeout(150)
        ok("k-agreed" in cls("f0.7.0"), "undo brings the line back")
        pg.locator('[data-testid="rec-redo"]').click(); pg.wait_for_timeout(150)
        ok("k-cut" in cls("f0.7.0"), "redo cuts it again")

        # accept everything: the circled amount must be answered first
        pg.locator('[data-testid="rec-check"]').click(); pg.wait_for_timeout(500); shot("05-accepted")
        ok(pg.locator(".rec-w.flagged").count() >= 1, "the amount the two reads disagreed about is circled")
        ok("confirm" in pg.locator('[data-testid="rec-done"]').inner_text(), "Done waits for the circled spot")
        ok(pg.evaluate("window.__app.nav.current.name") == "recording", "the check does not finish while a circle is open")
        pg.evaluate("document.querySelector('.rec-scroll').scrollTop = 0"); pg.wait_for_timeout(250)
        fl = pg.locator(".rec-w.flagged").first.bounding_box()
        pg.mouse.click(fl["x"] + fl["width"] / 2, fl["y"] + fl["height"] / 2); pg.wait_for_selector('[data-testid="rec-flag-alt"]'); shot("06-circle-sheet")
        ok("1 1/2 cups water" in pg.locator('[data-testid="rec-flag-alt"]').inner_text(), "the sheet offers the other reading")
        pg.locator('[data-testid="rec-flag-alt"]').click(); pg.wait_for_timeout(500)
        ok(pg.locator(".rec-w.flagged").count() == 0, "the circle clears once answered")
        ok("Make my recipe" in pg.locator('[data-testid="rec-done"]').inner_text(), "Done is ready")
        pg.locator('[data-testid="rec-done"]').click(); pg.wait_for_function("window.__app.nav.current.name === 'rescue'", timeout=15000); pg.wait_for_timeout(800); shot("07-rescue")
        draft = pg.evaluate("(() => { const d = window.__app.ctx.importSession.draft; return d ? { ing: d.recipe.ingredients.map((i) => i.text), title: d.recipe.title, src: d.source.kind, files: d.source.files.length } : null; })()")
        ok(draft is not None and any("1 1/2 cups water" in t for t in draft["ing"]), f"the recipe reaches Recipe Rescue with the corrected amount ({draft and draft['ing']})")
        ok(draft is not None and not any("11/2" in t for t in draft["ing"]), "the slipped reading is gone")
        ok(draft is not None and draft["src"] == "IMAGE" and draft["files"] == 3, "the three pages are kept as the original")
        ok(len(pg.evaluate("window.__deleted")) >= len(cands), "all temporary pictures are deleted when the recipe is made")
        b.close()
finally:
    srv.terminate(); shutil.rmtree(www.parent, ignore_errors=True)

for e in errors: print("ERROR", e)
print(f"\n{len(fails)} failed checks, {len(errors)} console errors. Screenshots in {OUT}")
sys.exit(1 if fails or errors else 0)
