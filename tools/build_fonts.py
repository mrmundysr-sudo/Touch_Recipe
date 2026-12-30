#!/usr/bin/env python3
"""Letters for printed pages, made from the fonts the app shows on the screen.

    python3 -I tools/build_fonts.py        (needs: pip install fonttools)

On the screen the app uses variable fonts: one file with every weight. A PDF cannot hold those, so Android stores each weight
as dozens of small drawings instead. Printed pages therefore get plain fonts of one weight each, which go into the file once,
as fonts, as a print shop expects. They have no ligatures and no alternate letters, so the words in the file can be searched
and copied, and the figures of the display face all stand on the line.

Playfair Display and the Source fonts have reserved names: the SIL Open Font License asks that a changed copy carries another
name. So everything made here, and the two Source Serif files that were made smaller for the app, are named "Recipe …" inside.
The license texts come with the app (see tools/build_licenses.py).
"""
import os
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONTS = os.path.join(ROOT, "app/src/main/res/font")
WEB = os.path.join(ROOT, "www/fonts")

# Latin with every accent, Greek, Cyrillic, Vietnamese, punctuation, currency, fractions and the few signs a recipe uses
LETTERS = [*range(0x20, 0x530), *range(0x1E00, 0x1F00), *range(0x2000, 0x2070), *range(0x2070, 0x20D0), *range(0x2100, 0x2190), 0x2190, 0x2192, 0x2212, 0x2215, 0x2248, 0x2260, 0x2264, 0x2265, 0x25CA]


def rename(font, family, style):
    names = font["name"]
    for i in (3, 4, 16, 17, 21, 22, 25):
        names.removeNames(nameID=i)
    full = f"{family} {style}"
    for i, text in ((1, full if style != "Regular" else family), (2, "Regular"), (3, f"Touch Recipe: {full}"), (4, full), (6, full.replace(" ", "")), (16, family), (17, style)):
        names.setName(text, i, 3, 1, 0x409)
        names.setName(text, i, 1, 0, 0)


def still(source, target, weight, family, style, lining=False):
    font = TTFont(os.path.join(FONTS, source))
    if "fvar" in font:
        font = instancer.instantiateVariableFont(font, {"wght": weight})
    if lining:   # figures that stand on the line become the ordinary ones
        gsub = font["GSUB"].table
        for record in gsub.FeatureList.FeatureRecord:
            if record.FeatureTag == "lnum":
                for i in record.Feature.LookupListIndex:
                    for table in gsub.LookupList.Lookup[i].SubTable:
                        table = getattr(table, "ExtSubTable", table)
                        for cmap in font["cmap"].tables:
                            for code, glyph in list(cmap.cmap.items()):
                                if 0x30 <= code <= 0x39 and glyph in table.mapping:
                                    cmap.cmap[code] = table.mapping[glyph]
    options = subset.Options()
    options.layout_features = ["kern", "mark", "mkmk", "ccmp", "locl"]
    options.hinting = False
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.drop_tables += ["STAT", "DSIG", "meta"]
    s = subset.Subsetter(options)
    s.populate(unicodes=LETTERS)
    s.subset(font)
    rename(font, family, style)
    font["OS/2"].fsType = 0
    path = os.path.join(FONTS, target)
    font.save(path)
    print(f"{target}: {os.path.getsize(path) // 1024} KB, {len(font.getGlyphOrder())} letters")


def main():
    still("playfair_display.ttf", "print_display.ttf", 700, "Recipe Display", "Bold", lining=True)
    still("source_serif_4.ttf", "print_serif.ttf", 400, "Recipe Serif", "Regular")
    still("source_serif_4.ttf", "print_serif_bold.ttf", 600, "Recipe Serif", "SemiBold")
    still("source_serif_4_italic.ttf", "print_serif_italic.ttf", 400, "Recipe Serif", "Italic")
    still("source_sans_3.ttf", "print_sans.ttf", 400, "Recipe Sans", "Regular")
    still("source_sans_3.ttf", "print_sans_bold.ttf", 700, "Recipe Sans", "Bold")
    still("caveat_semibold.ttf", "print_hand.ttf", 600, "Caveat", "SemiBold")
    for name, style in (("source_serif_4.ttf", "Regular"), ("source_serif_4_italic.ttf", "Italic")):
        font = TTFont(os.path.join(FONTS, name))
        if font["name"].getDebugName(16) != "Recipe Serif Screen":
            rename(font, "Recipe Serif Screen", style)
            font.save(os.path.join(FONTS, name))
            with open(os.path.join(FONTS, name), "rb") as a, open(os.path.join(WEB, name), "wb") as b:
                b.write(a.read())
            print(f"{name}: named {font['name'].getDebugName(4)}")


if __name__ == "__main__":
    main()
