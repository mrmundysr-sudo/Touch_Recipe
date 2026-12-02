#!/usr/bin/env python3
"""Draws look-alike pages for the reader probe: a phone screenshot of a PDF cookbook page (white page, serif text, a short stack of ingredient
lines that each start with a quantity, a page gap, numbered-free directions, a nutrition block, the next recipe starting). The recipe text is
original (not from any book). Writes page_full.png (iPhone screenshot size), page_small.png (70%) and truth.json (the lines that must be read).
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
SZ = 27          # about the size of 12 pt text on a fit-to-width phone view of a letter-size PDF page
GAP = 33         # line pitch inside a block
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
line(y, "Garlic Butter Shrimp", True, "title"); y += 65
line(y, "Prep: 10 Minutes | Cook Time:6 Minutes | Makes: 2 Servings", False, "meta"); y += 55
line(y, "Ingredients"); y += 55
for t in ["12 large shrimp", "3 tablespoons melted salted butter", "2 tablespoons minced garlic", "Required pepper"]:
    line(y, t, False, "ingredients"); y += GAP
y += 380
d.rectangle([0, y, W, y + 28], fill="#D8D8DC"); y += 28 + 200      # the gap between two PDF pages
for t in ["2 teaspoons chopped parsley", "1 teaspoon orange juice"]:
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
pg.save(OUT / "page_full.png")
small = pg.resize((int(W * 0.7), int(H * 0.7)), Image.LANCZOS); small.save(OUT / "page_small.png")
(OUT / "truth.json").write_text(json.dumps(truth, indent=1))
print("wrote", OUT, "font", f.path if hasattr(f, "path") else "default")
