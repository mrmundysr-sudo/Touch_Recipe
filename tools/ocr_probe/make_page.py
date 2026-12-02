#!/usr/bin/env python3
"""Draws look-alike pages for the reader probe: a phone screenshot of a PDF cookbook page (white page, serif text, a short stack of ingredient
lines that each start with a quantity, a page gap, numbered-free directions, a nutrition block, the next recipe starting). The recipe text is
original (not from any book). Writes, for a normal and a denser page: the original screenshot (page_full*, page_dense_full), what the app reads today after
its own shrinking to 2200 px and JPEG saving (page_app, page_dense_app), the original enlarged 1.5x (page_up15, page_dense_up15), a 70% copy (page_small),
and truth.json (the lines that must be read).
    python3 -I make_page.py <out-dir>"""
import json
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

OUT = Path(sys.argv[1]); OUT.mkdir(parents=True, exist_ok=True)
FONTS = ["/System/Library/Fonts/Supplemental/Times New Roman.ttf", "/Library/Fonts/Times New Roman.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf"]
BOLD = ["/System/Library/Fonts/Supplemental/Times New Roman Bold.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf"]
def font(paths, size):
    for p in paths:
        if Path(p).exists():
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()

W, H = 1179, 2556

def render(SZ, GAP, ing1=None, ing2=None, title=None, meta=None):
    """SZ = text size (27 is about 12 pt text on a fit-to-width phone view of a letter-size PDF page), GAP = line pitch."""
    pg = Image.new("RGB", (W, H), "#FAFAFA"); d = ImageDraw.Draw(pg)
    f, fb = font(FONTS, SZ), font(BOLD, SZ + 3)
    x = 100
    truth = {"ingredients": [], "steps": [], "meta": [], "title": []}
    def line(y, text, bold=False, key=None):
        d.text((x, y), text, fill="#111111", font=fb if bold else f)
        if key: truth[key].append(text)

    # status bar and reader chrome like a phone screenshot
    d.rectangle([0, 0, W, 170], fill="#F2F2F2"); d.text((60, 60), "11:10", fill="#000", font=font(BOLD, 40)); d.text((130, 120), "Cookbook PDF", fill="#000", font=fb)
    y = 230
    for t in ["Total Carbohydrate 0.3g   0%", "Dietary Fiber 0g   0%", "Total Sugars 0.1g", "Protein 38.2g"]:
        line(y, t); y += GAP
    y += 160
    line(y, title or "Garlic Butter Shrimp", True, "title"); y += 65
    line(y, meta or "Prep: 10 Minutes | Cook Time:6 Minutes | Makes: 2 Servings", False, "meta"); y += 55
    line(y, "Ingredients"); y += 55
    for t in (ing1 or ["12 large shrimp", "3 tablespoons melted salted butter", "2 tablespoons minced garlic", "Required pepper"]):
        line(y, t, False, "ingredients"); y += GAP
    y += 380
    d.rectangle([0, y, W, y + 28], fill="#D8D8DC"); y += 28 + 200      # the gap between two PDF pages
    for t in (ing2 or ["2 teaspoons chopped parsley", "1 teaspoon orange juice"]):
        line(y, t, False, "ingredients"); y += GAP
    y += 22
    line(y, "Directions"); y += 52
    for t in ["Take a bowl and add butter, garlic, pepper, parsley, and orange juice. Stir it well.",
              "Peel and devein the shrimp, then pat them dry with a paper towel.",
              "Toss the shrimp in the butter and keep them in the air fryer basket.",
              "Cook the shrimp for 3 minutes at 400 degrees Fahrenheit.",
              "Add more butter and continue to cook the shrimp for 3 minutes.",
              "Once they are completely cooked, juicy shrimp is ready to serve."]:
        line(y, t, False, "steps"); y += GAP
    y += 28
    for t in ["Nutrition Facts", "Servings: 2", "Amount per serving", "Calories     412", "% Daily Value*", "Total Fat 21.5g     28%", "Saturated Fat 12.2g   61%", "Cholesterol 310mg   103%", "Sodium 1260mg     55%"]:
        line(y, t); y += GAP
    y += 120
    line(y, "Air Fryer Salmon", True); y += 65
    line(y, "Prep: 12 minutes | cook time:10  minutes | makes: 3 servings"); y += 55
    line(y, "Ingredients")
    return pg, truth

def app_path(img):
    """What the app does to a picture before reading it (importer.js prepareImage): longest side capped at 2200 px, re-saved as JPEG at 0.9."""
    sc = min(1.0, 2200 / max(img.size))
    im = img.resize((round(img.width * sc), round(img.height * sc)), Image.BILINEAR) if sc < 1 else img
    return im

pg, truth = render(27, 33)
pg.save(OUT / "page_full.png")                                            # the original screenshot, as the phone made it
a = app_path(pg); a.save(OUT / "page_app.jpg", quality=90)               # what the app reads today
pg.resize((int(pg.width * 1.5), int(pg.height * 1.5)), Image.LANCZOS).save(OUT / "page_up15.png")   # candidate fix: read the original enlarged
pg.resize((int(W * 0.7), int(H * 0.7)), Image.LANCZOS).save(OUT / "page_small.png")
dn, _ = render(23, 28)                                                    # denser, smaller text, like a PDF page squeezed onto a phone
dn.save(OUT / "page_dense_full.png"); app_path(dn).save(OUT / "page_dense_app.jpg", quality=90)
dn.resize((int(dn.width * 1.5), int(dn.height * 1.5)), Image.LANCZOS).save(OUT / "page_dense_up15.png")
(OUT / "truth.json").write_text(json.dumps(truth, indent=1))
# the ingredient block the owner's import got wrong (short, factual ingredient lines; everything else on the page is the original text above)
lb, lbt = render(27, 33, ["4 lobster tails", "4 tablespoons melted unsalted butter", "2 tablespoons chopped garlic", "Required salt"], ["2 teaspoons chopped chives", "2 teaspoons lemon juice"], "Lobster Tails", "Prep: 15 Minutes | Cook Time:8 Minutes | Makes: 2 Servings")
lb.save(OUT / "page_lobster_full.png"); app_path(lb).save(OUT / "page_lobster_app.jpg", quality=90)
lb.resize((int(lb.width * 1.5), int(lb.height * 1.5)), Image.LANCZOS).save(OUT / "page_lobster_up15.png")
(OUT / "truth_lobster.json").write_text(json.dumps(lbt, indent=1))
print("wrote", OUT)
