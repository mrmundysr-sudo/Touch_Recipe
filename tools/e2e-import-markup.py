#!/usr/bin/env python3
"""Developer-only end-to-end check of the blue-word review for photos, PDFs, links/pasted text and handwriting (not part of `npm test`).
Needs python3 + playwright + Pillow and a Chrome/Chromium binary (set CHROME=/path if it is not /usr/bin/google-chrome).
It pretends to be the native bridge (saveImage, two reads per picture, a PDF page renderer) and drives the real screen in a phone-size
Chromium: photos are read twice and start blue where they look like a recipe; the page pager moves pages; the text stitch writes repeated
words once; a page with no readable text is typed in; pasted text and PDF pages use the same review; the check hands the blue words to
Recipe Rescue with the originals kept. Screenshots go to $OUT. Exit code 1 on any failed check or console error."""
import base64, io, json, os, shutil, subprocess, sys, tempfile, time
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
OUT = Path(os.environ.get("OUT", "/tmp/e2e-import")); OUT.mkdir(parents=True, exist_ok=True)
CHROME = os.environ.get("CHROME", "/usr/bin/google-chrome")
PORT = 8766
FW, FH, PITCH, TOP = 600, 800, 52, 40
font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 22)
PAGES = [
    ["Lemon Pancakes", "Ingredients", "1 cup flour", "2 eggs", "1 cup of cheddar"],
    ["of cheddar cheese", "Directions", "1. Whisk the flour and eggs together.", "2. Pour batter into a hot buttered pan.", "3. Flip when bubbles form and serve warm.", "Follow me for more! #foodie"],
    [],  # handwriting: the readers find nothing
]

def draw(lines):
    im = Image.new("RGB", (FW, FH), (250, 246, 238)); d = ImageDraw.Draw(im); rows = []
    for i, text in enumerate(lines):
        x = 30; row = []
        for tok in text.split(" "):
            w = d.textlength(tok, font=font); d.text((x, TOP + i * PITCH), tok, font=font, fill=(40, 30, 20)); row.append((tok, x, w)); x += w + d.textlength(" ", font=font)
        rows.append(row)
    return im, rows

def reads_for(rows, variant):
    out = []
    for i, row in enumerate(rows):
        y = (TOP + i * PITCH) / FH; x0 = row[0][1] / FW
        words = [{"text": t, "x": x / FW, "y": y, "w": w / FW, "h": 28 / FH} for t, x, w in row]
        out.append({"text": " ".join(t for t, _, _ in row), "conf": 0.9 if variant == "raw" else 0.8, "x": x0, "y": y, "w": (row[-1][1] + row[-1][2]) / FW - x0, "h": 28 / FH, "words": words})
    return {"lines": out, "width": FW, "height": FH, "variant": variant}

www = Path(tempfile.mkdtemp()) / "www"; shutil.copytree(ROOT / "www", www); (www / "pics").mkdir()
reads, b64s = {}, []
for k, lines in enumerate(PAGES):
    im, rows = draw(lines); fn = f"p{k}.jpg"; im.save(www / "pics" / fn, quality=90)
    for v in ("raw", "clahe"): reads[f"/pics/{fn}:{v}"] = reads_for(rows, v)
    buf = io.BytesIO(); im.save(buf, "JPEG", quality=80); b64s.append(base64.b64encode(buf.getvalue()).decode())
MOCK = """
(() => { const R = %s, B = %s; window.__deleted = []; window.__saved = 0; window.__pdfPages = 2;
  const video = { async saveImage() { const p = '/pics/p' + (window.__saved %% 3) + '.jpg'; window.__saved++; return { path: p }; },
    async recognizeFile({ path, variant }) { return R[path + ':' + variant]; }, async deleteFiles({ paths }) { window.__deleted.push(...paths); return { deleted: paths.length }; } };
  const ocr = { async renderPdfPage({ page }) { if (page >= window.__pdfPages) throw new Error('no page'); return { image: B[page] }; } };
  window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: (n) => n === 'TouchRecipeVideo' || n === 'TouchRecipeOcr', Plugins: { TouchRecipeVideo: video, TouchRecipeOcr: ocr }, convertFileSrc: (p) => p.replace('file://', '') }; })();
""" % (json.dumps(reads), json.dumps(b64s))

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
        shot = lambda n: pg.screenshot(path=str(OUT / f"{n}.png"))
        def open_source(js):
            pg.evaluate("(async () => { const m = await import('/js/screens/markupsources.js'); const ctx = window.__app.ctx; const nav = window.__app.nav;" + js + " })()")
        def img_blob(i): return f"await (await fetch('/pics/p{i}.jpg')).blob()"
        scroll_end = lambda: pg.evaluate("document.querySelector('.rec-scroll').scrollTop = document.querySelector('.rec-scroll').scrollHeight")
        fis = lambda: pg.evaluate("[...document.querySelectorAll('.rec-frame')].map(f => f.dataset.fi)")
        def finish():
            scroll_end(); pg.wait_for_timeout(350)
            ok(pg.locator('[data-testid="rec-bar"]').is_visible(), "the check shows on the last page")
            pg.locator('[data-testid="rec-check"]').click(); pg.wait_for_function("window.__app.nav.current.name === 'rescue'", timeout=20000); pg.wait_for_timeout(600)
            return pg.evaluate("(async () => { const d = (await window.__app.ctx.drafts.list())[0]; return d ? { ing: d.recipe.ingredients.map((i) => i.text), dir: d.recipe.directions.map((i) => i.text), title: d.recipe.title, src: d.source.kind, files: d.source.files.length, text: d.source.text, url: d.recipe.sourceUrl } : null; })()")

        # ---------------------------------------------------------------- photos (two pictures; the second one repeats a phrase)
        open_source("const files = [" + img_blob(0) + ", " + img_blob(1) + "]; nav.go('recording', m.photoSource(ctx, files));")
        pg.wait_for_selector(".rec-doc .rec-w", timeout=20000); pg.wait_for_timeout(500); shot("01-photos")
        ok(pg.locator(".rec-frame").count() == 2, "two photos are two pages")
        ok(pg.locator(".rec-w.k-kept").count() > 10, "the recipe-looking lines start blue")
        ok(pg.evaluate("window.__saved") == 2, "each photo is handed to the reader once")
        ok(pg.locator('[data-testid="rec-pager"]').is_visible(), "the page pager shows when there is more than one page")
        ok("Page 1 of 2" in pg.locator('[data-testid="rec-page-no"]').inner_text(), "the pager says which page is in view")
        ok(pg.locator('[data-testid="rec-page-up"]').is_disabled() and pg.locator('[data-testid="rec-page-down"]').is_enabled(), "the first page cannot go up")
        pg.wait_for_timeout(6800)
        pg.locator('[data-testid="rec-page-down"]').click(); pg.wait_for_timeout(400); shot("02-moved")
        ok(fis() == ["1", "0"], f"page down moves the page in view below the next ({fis()})")
        ok("Page 2 of 2" in pg.locator('[data-testid="rec-page-no"]').inner_text(), "the moved page is kept in view")
        pg.locator('[data-testid="rec-undo"]').click(); pg.wait_for_timeout(300)
        ok(fis() == ["0", "1"], "undo puts the page back")
        ok(pg.locator("[data-testid=rec-seam-0]").get_attribute("data-kind") == "repeat", "the repeated words at the join are kept once")
        d = finish()
        ok(d is not None and d["src"] == "IMAGE", "the photos reach Recipe Rescue")
        if d:
            j = " | ".join(d["ing"] + d["dir"]).lower()
            ok("cheddar cheese" in j and j.count("cheddar") == 1, f"the repeated phrase is written once ({j})")
            ok("follow me" not in d["text"].lower(), "words that stayed plain are not in the recipe")
            ok(d["files"] == 2 or d["files"] == 0, "the originals step ran")
        ok(len(pg.evaluate("window.__deleted")) >= 2, "temporary pictures are deleted when the recipe is made")

        # ---------------------------------------------------------------- handwriting: nothing readable, so the page is typed
        pg.evaluate("window.__app.nav.go('hub')"); pg.wait_for_function("window.__app.nav.current.name === 'hub'")
        open_source("const files = [" + img_blob(2) + "]; nav.go('recording', m.photoSource(ctx, files));")
        pg.wait_for_selector(".rec-empty", timeout=20000); shot("03-handwriting")
        ok(pg.locator(".rec-w").count() == 0, "no words found on a handwritten page")
        pg.locator(".rec-empty").click(); pg.wait_for_selector('[data-testid="rec-type-field"]')
        pg.locator('[data-testid="rec-type-field"]').fill("Grandma's Soup\nIngredients\n2 cups stock\n1 onion\nDirections\nSimmer for 20 minutes.")
        pg.locator('[data-testid="rec-type-done"]').click(); pg.wait_for_timeout(500); shot("04-typed")
        ok(pg.locator(".rec-w.k-kept").count() == 13 and pg.locator(".rec-empty").count() == 0, f"typed words are blue ({pg.locator('.rec-w.k-kept').count()})")
        pg.locator('[data-testid="rec-undo"]').click(); pg.wait_for_timeout(300)
        ok(pg.locator(".rec-w").count() == 0 and pg.locator(".rec-empty").count() == 1, "undo takes the typed text away")
        pg.locator('[data-testid="rec-redo"]').click(); pg.wait_for_timeout(300)
        d = finish()
        ok(d is not None and "2 cups stock" in " | ".join(d["ing"]).lower(), f"typed text becomes the recipe ({d and d['ing']})")

        # ---------------------------------------------------------------- pasted text
        pg.evaluate("window.__app.nav.go('hub')"); pg.wait_for_function("window.__app.nav.current.name === 'hub'")
        open_source("nav.go('recording', m.textSource(ctx, 'Welcome to my blog\\nBanana Bread\\nIngredients\\n3 ripe bananas\\n2 cups flour\\nDirections\\nMash the bananas well.\\nBake for 50 minutes.\\nSubscribe to my newsletter'));")
        pg.wait_for_selector(".rec-doc .rec-w", timeout=20000); pg.wait_for_timeout(400); shot("05-text")
        ok(pg.locator(".rec-w.k-kept").count() > 8 and pg.locator(".rec-w.k-plain").count() > 3, "pasted text: the recipe is blue, the rest plain")
        ok(pg.locator('[data-testid="rec-pager"]').is_hidden(), "one page: no pager")
        d = finish()
        ok(d is not None and d["src"] == "TEXT" and "bananas" in " | ".join(d["ing"]).lower(), f"pasted text reaches Rescue ({d and d['ing']})")
        ok(d is not None and "newsletter" not in (d["text"] or "").lower(), "plain words are left out")

        # ---------------------------------------------------------------- PDF
        pg.evaluate("window.__app.nav.go('hub')"); pg.wait_for_function("window.__app.nav.current.name === 'hub'")
        open_source("nav.go('recording', m.pdfSource(ctx, new Blob(['%PDF-1.4'], { type: 'application/pdf' })));")
        pg.wait_for_selector(".rec-doc .rec-w", timeout=20000); pg.wait_for_timeout(500); shot("06-pdf")
        ok(pg.locator(".rec-frame").count() == 2, "every PDF page is a page")
        d = finish()
        ok(d is not None and d["src"] == "PDF", "the PDF reaches Rescue")
        b.close()
finally:
    srv.terminate(); shutil.rmtree(www.parent, ignore_errors=True)

for e in errors: print("ERROR", e)
print(f"\n{len(fails)} failed checks, {len(errors)} console errors. Screenshots in {OUT}")
sys.exit(1 if fails or errors else 0)
