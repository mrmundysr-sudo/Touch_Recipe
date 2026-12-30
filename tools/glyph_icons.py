#!/usr/bin/env python3
"""Writes the app's own pen-drawn icons (ui/art/Glyphs.kt) for the places that can't read Kotlin: the drawables of the
shopping screens' Android views, and www/js/ui/glyphs.js for the iPhone app. One drawing, the same everywhere.
Run it after changing a glyph; tests/paper.test.mjs fails when the iPhone's copy is behind.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GLYPHS = ROOT / "app/src/main/java/com/mundymorning/touchrecipe/ui/art/Glyphs.kt"
OUT = ROOT / "app/src/main/res/drawable"
WEB = ROOT / "www/js/ui/glyphs.js"
ICONS = {"add": "Plus", "book": "Book", "cart": "Basket", "check": "Check", "close": "Close", "coupon": "Ticket", "edit": "Pencil", "left": "ChevronLeft", "right": "Chevron", "list": "Rows",
         "mic": "Mic", "more": "MoreVertical", "receipt": "Receipt", "scan": "Scan", "share": "Share", "store": "Shop", "torch": "Torch", "trash": "Trash", "undo": "Undo", "home": "Home", "sign": "Signpost", "star": "Star", "coin": "Coin", "clock": "History", "minus": "Minus", "calendar": "Calendar"}


def dot(x, y, r):
    return f"M{x - r:g} {y:g}a{r:g} {r:g} 0 1 0 {2 * r:g} 0a{r:g} {r:g} 0 1 0 {-2 * r:g} 0Z"


def read():
    text = GLYPHS.read_text()
    names = {"dot": dot, "ring": dot}
    for name, value in re.findall(r'private const val (\w+) = ("[^"]*")', text):
        names[name] = eval(value)
    found = {}
    for name, args in re.findall(r'val (\w+) by ink\((.*)\)\n', text):
        args = re.sub(r"(\d(?:\.\d+)?)f\b", r"\1", args)
        found[name] = eval(f"(lambda name, line='', fill='', width=1.8: (line, fill, width))({args})", dict(names))
    return found


def main():
    """With --check nothing is written: it says which copies are behind and ends with an error if there are any."""
    glyphs, check, behind = read(), "--check" in sys.argv, []

    def put(file, text):
        if not check:
            file.write_text(text)
        elif not file.exists() or file.read_text() != text:
            behind.append(file.name)

    for file, name in ICONS.items():
        line, fill, width = glyphs[name]
        body = ""
        if fill:
            body += f'    <path android:fillColor="#FF000000" android:pathData="{fill}"/>\n'
        if line:
            body += f'    <path android:strokeColor="#FF000000" android:strokeWidth="{width}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{line}"/>\n'
        put(OUT / f"ic_{file}.xml",
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n' + body + "</vector>\n")
    rows = ",\n".join(f"  {name}: {json.dumps([line, fill, float(width)])}" for name, (line, fill, width) in glyphs.items())
    put(WEB, "// Written by tools/glyph_icons.py from the Android app's Glyphs.kt. Don't edit it here.\n// name: [the pen's line, what is filled, the pen's width], drawn on a square of 24.\nexport const GLYPHS = {\n" + rows + ",\n};\n")
    if behind:
        sys.exit("behind Glyphs.kt, run tools/glyph_icons.py: " + ", ".join(behind))
    print(len(ICONS), "Android drawables,", len(glyphs), "icons for the iPhone app")


if __name__ == "__main__":
    main()
