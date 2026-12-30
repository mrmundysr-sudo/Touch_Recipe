#!/usr/bin/env python3
"""Writes the drawables of the shopping screens' Android views from the app's own pen-drawn icons (ui/art/Glyphs.kt),
so a page drawn with Compose and a sheet made of views show the same drawing. Run it after changing one of these glyphs.
"""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GLYPHS = ROOT / "app/src/main/java/com/mundymorning/touchrecipe/ui/art/Glyphs.kt"
OUT = ROOT / "app/src/main/res/drawable"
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
    glyphs = read()
    for file, name in ICONS.items():
        line, fill, width = glyphs[name]
        body = ""
        if fill:
            body += f'    <path android:fillColor="#FF000000" android:pathData="{fill}"/>\n'
        if line:
            body += f'    <path android:strokeColor="#FF000000" android:strokeWidth="{width}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{line}"/>\n'
        (OUT / f"ic_{file}.xml").write_text(
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n' + body + "</vector>\n")
    print(len(ICONS), "icons")


if __name__ == "__main__":
    main()
