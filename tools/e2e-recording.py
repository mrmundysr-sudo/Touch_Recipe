#!/usr/bin/env python3
"""Developer-only end-to-end check of the screen-recording import in a phone-size Chromium (not part of `npm test`).
Needs python3 + playwright + Pillow and a Chrome/Chromium binary (set CHROME=/path if it is not /usr/bin/google-chrome).
It draws a few scrolled "screenshots" of a recipe post, pretends to be the native bridge (video picker, stills, two reads per still),
then drives the real screen with a mouse: the app's guess is already blue, a vertical drag scrolls, a drag to the right turns words
blue, a drag to the left takes the blue off (only on the line it started on), undo/redo, the check on the last page, and the handoff
to Recipe Rescue (no pictures kept). Screenshots go to $OUT (default /tmp/e2e-recording). Exit code 1 on any failed check or console error."""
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

        pg.wait_for_timeout(7000)  # the one-line hint at the top fades after 6.5 s and would otherwise sit over the first lines
        n_words = pg.locator(".rec-w").count()
        calls = pg.evaluate("window.__calls")
        ok(n_words > 40, f"words drawn ({n_words})")
        ok(calls.count("raw") == calls.count("clahe") and calls.count("raw") >= 2, f"every chosen still is read twice ({calls})")
        ok(pg.locator(".rec-frame").count() == 3, "three pages chosen from the recording")
        ok(pg.locator(".rec-seam").count() == 2, "a cut between each page")
        ok(pg.locator(".rec-run").count() > 8, "black bubbles drawn behind the app's guess")
        ok(pg.locator(".rec-w.anchor").count() >= 4, "join words marked on both sides of each cut")
        ok(pg.locator(".rec-w.k-kept").count() > 20, "the app's guess is blue from the start")
        ok(pg.locator(".rec-w.k-cut, .rec-w.k-guess, .rec-w.k-agreed, .rec-w.k-added, .rec-w.flagged").count() == 0, "two looks only: no struck-through words, no circles")
        ok(pg.locator('[data-testid="rec-bar"]').is_hidden(), "the check is not shown until the last page")
        ok(pg.locator('[data-testid="rec-undo"]').is_disabled(), "nothing to undo yet")
        ok(len(pg.evaluate("window.__deleted")) >= len(cands) - 3, "unused stills are deleted straight away")

        def rect(wid): return pg.locator(f'[data-w="{wid}"]').bounding_box()
        def centre(wid): r = rect(wid); return r["x"] + r["width"] / 2, r["y"] + r["height"] / 2
        def swipe(a, b_, steps=14):
            ax, ay = centre(a); bx, by = centre(b_)
            pg.mouse.move(ax, ay); pg.mouse.down(); pg.mouse.move(bx, by, steps=steps); pg.mouse.up(); pg.wait_for_timeout(200)
        cls = lambda wid: pg.locator(f'[data-w="{wid}"]').get_attribute("class")
        kept = lambda wid: "k-kept" in cls(wid)
        n_kept = lambda: pg.locator(".rec-w.k-kept").count()
        scroll_top = lambda: pg.evaluate("document.querySelector('.rec-scroll').scrollTop")

        # up and down scrolls and never marks
        base = n_kept(); st0 = scroll_top()
        pg.mouse.move(200, 600); pg.mouse.down(); pg.mouse.move(204, 300, steps=12); pg.mouse.up(); pg.wait_for_timeout(250)
        ok(scroll_top() > st0 + 150, f"a vertical drag scrolls the page ({st0} -> {scroll_top()})")
        ok(n_kept() == base and pg.locator('[data-testid="rec-undo"]').is_disabled(), "a vertical drag marks nothing")
        pg.evaluate("document.querySelector('.rec-scroll').scrollTop = 0"); pg.wait_for_timeout(250)
        ok(pg.locator('[data-testid="rec-bar"]').is_hidden(), "the check stays hidden above the last page")

        # a drag to the right on a line outside the guess (the post header) turns its words blue
        ok(not kept("f0.0.0"), "the post header is not part of the guess")
        swipe("f0.0.0", "f0.0.3"); shot("02-added")
        ok(all(kept(f"f0.0.{i}") for i in range(4)), "a drag to the right turns the words it touches blue")
        ok(pg.locator('[data-testid="rec-undo"]').is_enabled(), "the drag can be undone")

        # a drag to the left takes the blue off a guessed line, and nothing is struck through
        ok(all(kept(f"f0.3.{i}") for i in range(3)), "2 cups pasta starts blue")
        swipe("f0.3.2", "f0.3.0"); shot("03-removed")
        ok(not any(kept(f"f0.3.{i}") for i in range(3)), "a drag to the left turns them plain")
        ok("k-plain" in cls("f0.3.1") and kept("f0.4.0"), "the next line is untouched")
        ok(pg.locator(".rec-w.k-cut").count() == 0, "nothing is struck through")

        # a drag only touches the line it started on: start at the end of "1 tbsp olive oil" and drift down onto the next line
        swipe("f0.5.3", "f0.6.0"); shot("04-start-line-only")
        ok(not any(kept(f"f0.5.{i}") for i in range(4)), "the line the drag started on is plain")
        ok(all(kept(f"f0.6.{i}") for i in range(3)), "the line the finger drifted onto is untouched")

        # undo and redo
        pg.locator('[data-testid="rec-undo"]').click(); pg.wait_for_timeout(150)
        ok(all(kept(f"f0.5.{i}") for i in range(4)), "undo brings the line back")
        pg.locator('[data-testid="rec-redo"]').click(); pg.wait_for_timeout(150)
        ok(not kept("f0.5.0"), "redo takes it off again")

        # the last page: the check shows, and accepts everything that is blue
        pg.evaluate("document.querySelector('.rec-scroll').scrollTop = document.querySelector('.rec-scroll').scrollHeight")
        pg.wait_for_timeout(300); shot("05-last-page")
        ok(pg.locator('[data-testid="rec-bar"]').is_visible(), "the check shows on the last page")
        ok(pg.evaluate("window.__app.nav.current.name") == "recording", "nothing finished by itself")
        pg.locator('[data-testid="rec-check"]').click(); pg.wait_for_function("window.__app.nav.current.name === 'rescue'", timeout=15000); pg.wait_for_timeout(800); shot("06-rescue")
        draft = pg.evaluate("(() => { const d = window.__app.ctx.importSession.draft; return d ? { ing: d.recipe.ingredients.map((i) => i.text), title: d.recipe.title, src: d.source.kind, files: d.source.files.length, text: d.source.text } : None; })()".replace("None", "null"))
        ok(draft is not None, "the recipe reaches Recipe Rescue")
        if draft:
            joined = " | ".join(draft["ing"]).lower()
            ok("garlic" in joined, f"blue lines are in the recipe ({draft['ing']})")
            ok("2 cups pasta" not in joined and "olive oil" not in joined, "the lines the person took the blue off are not")
            ok("follow for more" not in draft["text"].lower(), "words outside the guess that were never marked are not")
            ok(draft["src"] == "IMAGE" and draft["files"] == 0, "no pictures from the recording are kept")
        ok(len(pg.evaluate("window.__deleted")) >= len(cands), "all temporary pictures are deleted when the recipe is made")
        b.close()
finally:
    srv.terminate(); shutil.rmtree(www.parent, ignore_errors=True)

for e in errors: print("ERROR", e)
print(f"\n{len(fails)} failed checks, {len(errors)} console errors. Screenshots in {OUT}")
sys.exit(1 if fails or errors else 0)
