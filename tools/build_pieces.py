#!/usr/bin/env python3
"""Lifts single decorations out of the owner's page art into app/src/main/assets/art/pieces.

Usage:
    python3 -I tools/build_pieces.py <extracted-package-dir> [out-dir]

The package is the same one tools/build_assets.py reads. Needs: Pillow, numpy, scipy, opencv-python-headless.

Why pieces: recipes have any length, so the long pages can't use one fixed picture. Each decoration is
lifted off its paper with its soft shadow and a clear background, and code decides where it goes.
No words are ever part of a piece. To replace one, drop in a WebP of the same name (any size; code
scales it to the width it wants) or change its box below and run this again.
"""
import json
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
from scipy import ndimage as ndi

PAGES = {"detail": "page_04_recipe_detail", "cook": "page_05_cook_mode", "review": "page_07_import_review",
         "import": "page_06_import_recipe", "planner": "page_08_meal_planner", "grocery": "page_09_grocery_list"}

# name: page, picture, box(l, t, r, b), options
#   tol    how far (Lab) a pixel must be from the paper to belong to the drawing
#   holes  fill closed outlines larger than this many pixels (a clock's dial, a garlic bulb)
#   fill   outlines (page pixels) that are solid although they are as pale as the paper, such as petals;
#          an oval is written (centre x, centre y, half width, half height)
#   erase  outlines to leave out: words, neighbours
#   edge   sides on which the drawing runs off the page and must stay cut straight
#   shape  for photographs: keep exactly this outline, with an edge softened by `soft` pixels
#   fade   for full-width strips: how many pixels the top takes to appear
#   again  look at the paper twice, for paper that darkens towards an edge
#   shadow how far a soft shadow may reach from the drawing (page pixels)
#   dial   centre and radius of a face that code draws on (stored as fractions of the piece)
#   outline, openings   for things with a clear edge that code also shows large: exactly this outline, drawn as a smooth curve
#          `zoom` times as fine as the page; what the owner painted around it stays as a shadow only, so it also stands on dark paper
PETALS = [
    [(655, 57), (664, 54), (675, 60), (685, 66), (676, 67), (664, 62)],
    [(655, 84), (655, 77), (664, 71), (676, 69), (681, 73), (670, 81), (661, 85)],
    [(682, 73), (687, 69), (693, 74), (698, 81), (698, 87), (692, 90), (686, 87), (682, 80)],
    [(807, 126), (809, 116), (815, 112), (821, 113), (825, 122), (824, 134), (820, 141), (811, 138), (808, 133)],
    [(824, 137), (828, 122), (834, 115), (841, 113), (841, 127), (835, 136), (826, 142)],
    [(780, 143), (783, 136), (794, 133), (808, 134), (816, 142), (812, 148), (802, 151), (790, 153), (782, 150)],
    [(797, 173), (798, 164), (805, 154), (815, 148), (818, 153), (815, 166), (808, 175), (800, 178)],
    [(818, 152), (824, 149), (834, 157), (838, 168), (836, 176), (831, 179), (824, 172), (819, 162)],
    [(826, 143), (834, 138), (841, 136), (841, 155), (834, 153), (827, 149)],
]
CAT = [(178, 405), (177, 395), (184, 380), (195, 369), (207, 362), (204, 350), (209, 336), (222, 320), (240, 306), (262, 294), (280, 281),
       (295, 269), (303, 251), (306, 241), (312, 234), (322, 237), (332, 251), (345, 259), (360, 265), (376, 271), (390, 275), (410, 278),
       (425, 285), (440, 280), (455, 277), (466, 275), (473, 277), (469, 292), (462, 312), (465, 322), (472, 338), (479, 352), (485, 366), (489, 378),
       (494, 384), (497, 430), (501, 480), (503, 497), (484, 517), (470, 521), (300, 514), (273, 512), (271, 508), (290, 430), (294, 407),
       (275, 402), (255, 404), (235, 408), (215, 413), (200, 419), (188, 417), (181, 412)]
TOMATOES = [(0, 1762), (12, 1764), (24, 1772), (32, 1784), (35, 1797), (40, 1803), (52, 1804), (62, 1799), (60, 1805), (70, 1810), (80, 1819),
            (86, 1829), (94, 1834), (98, 1833), (102, 1822), (103, 1812), (106, 1814), (108, 1824), (113, 1826), (119, 1821), (131, 1818),
            (145, 1820), (157, 1827), (167, 1837), (175, 1851), (178, 1870), (0, 1870)]
KNOB = [(196, 1746), (214, 1737), (243, 1734), (274, 1737), (298, 1746), (302, 1757), (284, 1767), (276, 1785), (292, 1806), (292, 1816), (200, 1816), (200, 1806), (214, 1785), (208, 1767), (188, 1757)]

POT = [(110.7, 1368.5), (111.0, 1366.8), (112.5, 1365.0), (115, 1363.8), (118, 1363.2), (122, 1363.0), (127, 1363.0), (131, 1363.4), (134, 1364.6), (136, 1366.5), (136.4, 1368.5), (135.3, 1370.5), (133, 1372), (131.8, 1373.0),
       (134, 1372.9), (140, 1373.1), (146, 1373.9), (152, 1375.2), (158, 1377), (163, 1378.6), (168, 1380.4), (173, 1382.8), (177.5, 1385.4), (180.5, 1388), (182.5, 1390.3), (186, 1389.9), (190, 1390.0), (194, 1390.8), (197, 1392.6),
       (199, 1395.3), (199.9, 1398.5), (199.7, 1402), (198.6, 1405.2), (196.5, 1407.4), (193, 1408.9), (189, 1410), (185, 1411), (182.6, 1412.6), (181.4, 1415), (181, 1418), (180.4, 1423), (179.6, 1429), (178.6, 1435), (177.6, 1440),
       (176.8, 1445), (175.6, 1448.6), (173.5, 1451.8), (170, 1455.4), (165, 1459), (159, 1462), (152, 1464.4), (145, 1466.2), (137, 1467.6), (129, 1468.1), (120, 1468.1), (112, 1467.4), (104, 1466.1), (97, 1464.4), (90, 1462.2),
       (83.5, 1459.4), (78, 1456.2), (73.8, 1452.4), (70.9, 1448.5), (69.5, 1444), (68.2, 1438), (66.9, 1431), (65.9, 1424), (65.2, 1417), (65, 1413.6), (63.5, 1412.3), (60, 1411), (55, 1409.6), (51, 1408), (48.2, 1405.5), (46.8, 1402),
       (46.3, 1398), (47, 1394.8), (49, 1392.6), (52.5, 1391.0), (57, 1390.4), (62, 1390.2), (64.6, 1389.8), (66, 1387.6), (68.8, 1385), (73, 1382.6), (78, 1380.3), (84, 1378.2), (90, 1376.4), (97, 1374.8), (104, 1373.6), (110, 1373.0),
       (114.0, 1372.8), (112.0, 1370.9)]
HANDLES = [[(53, 1399.7), (55, 1398.3), (58, 1397.7), (61.5, 1397.8), (63.4, 1398.8), (63.9, 1400.6), (62.6, 1402.2), (60, 1402.4), (56.5, 1401.3)], [(183.2, 1397.4), (187, 1397.1), (190, 1397.4), (192.2, 1398.6), (191.5, 1399.9), (188, 1400.7), (185, 1401.6), (183, 1402)]]

RINGS = {"ring_left": (212, 1655, 270, 1746), "ring_right": (564, 1655, 622, 1746)}   # down to the edge of the card only: below it the page itself shows them

# the pale things on the aisle cards of the grocery page, which are too close to the paper to be told apart by colour
SHRIMP = [(498, 906), (497, 890), (506, 876), (522, 870), (538, 859), (556, 856), (576, 859), (598, 868), (614, 880), (623, 896), (626, 916), (625, 936), (612, 943),
          (604, 933), (592, 933), (582, 931), (572, 940), (556, 940), (540, 932), (524, 921), (508, 921)]
CHICKEN = [(587, 856), (590, 842), (606, 832), (628, 820), (646, 814), (645, 806), (662, 797), (690, 789), (712, 787), (738, 792), (760, 805), (782, 822), (800, 838), (808, 850), (804, 858),
           (780, 858), (756, 858), (744, 868), (736, 880), (722, 892), (704, 897), (686, 890), (664, 878), (640, 876), (612, 868), (594, 864)]
BACON = [(676, 924), (690, 914), (716, 905), (748, 896), (780, 882), (806, 874), (823, 869), (823, 916), (800, 922), (770, 934), (744, 944), (720, 955), (706, 955), (700, 946), (680, 938)]
MILK = [(713, 990), (724, 987), (756, 987), (768, 990), (768, 1002), (764, 1006), (767, 1014), (763, 1022), (766, 1036), (776, 1056), (780, 1076), (781, 1112), (766, 1113), (742, 1124), (726, 1133), (722, 1150),
        (712, 1166), (704, 1172), (700, 1160), (708, 1140), (711, 1127), (701, 1118), (700, 1082), (703, 1062), (712, 1040), (717, 1022), (713, 1014), (716, 1006), (713, 1000)]
EGGS = [(636, 1097, 29, 21), (673, 1121, 26, 25), (596, 1130, 27, 20), (627, 1137, 23, 17)]
BOWL = [(560, 1128), (570, 1122), (700, 1122), (711, 1126), (709, 1140), (700, 1156), (672, 1160), (640, 1169), (611, 1181), (611, 1188), (594, 1187), (582, 1178), (570, 1162), (562, 1146)]
BUTTER = [(611, 1181), (640, 1170), (672, 1160), (702, 1168), (703, 1190), (672, 1204), (641, 1215), (611, 1207)]
WRAPPER = [(582, 1196), (611, 1190), (612, 1207), (641, 1215), (702, 1190), (722, 1200), (708, 1206), (697, 1221), (672, 1217), (646, 1211), (632, 1222), (604, 1209)]
CHEESE = [(712, 1168), (722, 1150), (725, 1132), (768, 1112), (808, 1122), (811, 1142), (812, 1192), (776, 1205), (748, 1192), (736, 1195), (702, 1199), (708, 1186)]
OIL = [(584, 1270), (592, 1263), (590, 1249), (627, 1249), (626, 1262), (634, 1269), (627, 1282), (629, 1318), (644, 1332), (649, 1352), (649, 1474), (567, 1452), (566, 1352), (574, 1332), (588, 1318), (591, 1284)]
SAUCE = [(654, 1294), (676, 1289), (730, 1289), (751, 1295), (751, 1312), (748, 1318), (756, 1340), (757, 1470), (650, 1470), (649, 1346), (656, 1322), (654, 1312)]
PENNE = [(711, 1350), (728, 1339), (770, 1335), (806, 1339), (822, 1350), (820, 1372), (823, 1384), (821, 1492), (810, 1505), (770, 1511), (728, 1504), (712, 1488), (711, 1392), (707, 1378), (713, 1366)]
GARLIC = [(664, 1424), (665, 1413), (681, 1413), (684, 1428), (698, 1438), (711, 1456), (711, 1476), (698, 1492), (672, 1499), (646, 1494), (628, 1478), (623, 1462), (632, 1446), (650, 1434)]
SALT = [(518, 1452), (532, 1443), (560, 1434), (592, 1440), (615, 1452), (613, 1472), (600, 1496), (578, 1503), (546, 1500), (529, 1482), (520, 1466)]
BREAD = [(572, 1654), (577, 1642), (590, 1626), (601, 1612), (612, 1598), (626, 1580), (645, 1564), (668, 1554), (700, 1549), (728, 1546), (752, 1539), (768, 1536), (790, 1541), (806, 1546), (841, 1535), (841, 1731),
         (628, 1731), (614, 1712), (604, 1706), (596, 1690), (582, 1672), (574, 1664)]

# three of the planner's herbs are pencil outlines on bare paper
BULB = [(764.5, 775.8), (772.0, 775.8), (772.0, 785.4), (773.7, 795.0), (779.5, 803.3), (785.3, 811.7), (787.0, 820.8), (783.7, 830.0), (774.1, 835.4), (761.6, 836.7), (755.3, 839.2), (749.1, 836.7), (742.8, 834.6), (735.8, 831.2), (729.5, 824.2), (727.8, 815.0), (731.2, 804.2), (738.7, 797.5), (753.7, 793.3), (760.8, 789.2), (763.2, 783.3)]
OLIVE = [[(736.0, 968.3), (739.3, 977.7), (733.7, 988.4), (729.0, 993.1), (727.6, 987.0), (730.4, 976.3)], [(753.3, 943.6), (758.4, 956.7), (753.7, 973.0), (748.6, 979.1), (746.3, 966.0), (748.6, 952.9)], [(767.3, 952.0), (770.5, 959.0), (768.7, 966.0), (764.0, 969.7), (763.1, 960.4)], [(788.7, 943.6), (787.3, 952.9), (780.3, 961.3), (771.0, 966.9), (770.5, 959.0), (778.0, 949.7)], [(768.7, 971.6), (778.0, 968.3), (789.2, 972.1), (782.7, 977.7), (772.4, 979.1)], [(753.7, 982.3), (761.7, 982.3), (769.6, 988.4), (774.3, 998.7), (766.3, 996.3), (758.4, 991.7)], [(731.3, 993.1), (740.7, 993.1), (750.0, 999.6), (755.6, 1012.7), (745.3, 1010.3), (736.0, 1004.3)]]
SAGE = [[(744.4, 612.9), (747.7, 619.5), (746.7, 633.5), (741.1, 644.7), (732.3, 653.5), (730.4, 644.7), (734.1, 630.7), (739.3, 620.4)], [(737.4, 653.1), (749.1, 649.3), (764.0, 651.7), (774.7, 658.7), (764.9, 663.3), (759.8, 668.9), (746.7, 664.7), (739.7, 658.7)]]

PIECES = {
    "blossom_corner": ("cook", "other_1", (606, 0, 841, 186), dict(tol=11, fill=PETALS, edge="tr", erase=[[(600, 108), (662, 108), (662, 186), (600, 186)]])),
    "laurel": ("cook", "clean", (296, 268, 524, 352), dict(tol=10, holes=60)),
    "thyme_tall": ("cook", "other_1", (650, 938, 808, 1300), dict(tol=9)),
    "brass_clock": ("cook", "other_1", (52, 1326, 362, 1524), dict(tol=12, fill=[(211.5, 1433.5, 78, 80)], dial=(211.5, 1433.5, 66))),
    "pot_lid": ("cook", "other_1", (0, 1716, 841, 1870), dict(fade=52, fill=[KNOB], edge="ltrb")),
    "sprig": ("cook", "other_1", (380, 938, 466, 992), dict(tol=12)),
    "lemon_corner": ("review", "clean", (548, 0, 841, 330), dict(tol=17, again=True, fill=[(838, 135, 74, 76), (770, 44, 64, 50)], edge="tr", erase=[[(540, 170), (655, 170), (655, 262), (690, 262), (690, 340), (540, 340)]])),
    "parsley_left": ("review", "clean", (0, 104, 150, 352), dict(tol=17, again=True, edge="l")),
    "sage_sprig": ("review", "clean", (14, 556, 128, 658), dict(tol=24)),
    "leaf": ("review", "clean", (297, 670, 362, 716), dict(tol=11)),
    "tomatoes": ("review", "clean", (0, 1744, 180, 1870), dict(shape=[TOMATOES], soft=0.9, edge="lb")),
    "brand_sprig": ("review", "clean", (346, 26, 460, 86), dict(tol=17, again=True)),
    "thyme": ("detail", "clean", (612, 400, 786, 662), dict(tol=15)),
    "vegetables": ("detail", "clean", (524, 880, 841, 1332), dict(tol=20, again=True, fill=[(664, 1076, 70, 58), (694, 1160, 66, 56), (720, 1236, 34, 34), [(780, 1100), (841, 1080), (841, 1300), (812, 1325), (796, 1300), (770, 1180)]], edge="r")),
    "rosemary": ("detail", "clean", (676, 1570, 812, 1756), dict(tol=16)),
    "dutch_oven": ("detail", "clean", (42, 1360, 208, 1478), dict(tol=16, outline=POT, openings=HANDLES, zoom=3)),
    "grocery_bag": ("detail", "clean", (452, 1344, 600, 1496), dict(tol=16, fill=[[(492, 1397), (567, 1397), (565, 1471), (534, 1474), (493, 1467)]])),
    # one herb for every day of the planner's week, in the order the finished picture has them
    "day_sage": ("planner", "other_1", (694, 584, 806, 672), dict(tol=9, fill=SAGE)),
    "day_garlic": ("planner", "other_1", (722, 750, 800, 850), dict(tol=9, holes=1, fill=[BULB])),
    "day_olive": ("planner", "other_1", (694, 938, 806, 1024), dict(tol=9, holes=1, fill=OLIVE)),
    "day_parsley": ("planner", "other_1", (704, 1094, 806, 1194), dict(tol=9)),
    "day_basil": ("planner", "other_1", (686, 1258, 806, 1372), dict(tol=9, holes=1)),
    "day_cilantro": ("planner", "other_1", (696, 1428, 800, 1544), dict(tol=9)),
    "day_rosemary": ("planner", "other_1", (702, 1604, 786, 1704), dict(tol=9)),
    # what the owner painted beside the aisles of the grocery list
    "aisle_produce": ("grocery", "other_1", (466, 428, 816, 696), dict(tol=15, again=True, holes=14, shadow=9, fill=[(702, 625, 46, 44), (569, 550, 33, 33), (632, 519, 34, 27), (635, 585, 40, 35), (692, 542, 36, 34), (757, 594, 50, 42)], erase=[[(466, 424), (570, 424), (570, 503), (466, 503)], [(466, 600), (480, 600), (478, 630), (466, 630)]])),
    "aisle_meat": ("grocery", "other_1", (484, 730, 820, 957), dict(tol=14, again=True, holes=14, shadow=9, fill=[SHRIMP, CHICKEN, BACON], erase=[[(484, 726), (722, 726), (712, 786), (690, 789), (640, 789), (484, 789)]], edge="r")),
    "aisle_dairy": ("grocery", "other_1", (496, 978, 816, 1224), dict(tol=14, again=True, holes=14, shadow=9, fill=[MILK, BOWL, BUTTER, WRAPPER, CHEESE] + EGGS, erase=[[(496, 978), (700, 978), (690, 1054), (496, 1054)]])),
    "aisle_pantry": ("grocery", "other_1", (466, 1244, 823, 1512), dict(tol=14, again=True, holes=14, shadow=9, fill=[OIL, SAUCE, PENNE, GARLIC, SALT], erase=[[(466, 1244), (574, 1244), (574, 1319), (466, 1319)], [(466, 1319), (482, 1319), (482, 1448), (466, 1448)]])),
    "aisle_bakery": ("grocery", "other_1", (500, 1534, 841, 1731), dict(tol=14, again=True, shadow=9, fill=[BREAD], erase=[[(496, 1532), (524, 1532), (518, 1612), (496, 1612)]], edge="rb")),
    "kitchen_cat": ("planner", "clean", (170, 226, 510, 526), dict(shape=[CAT], soft=1.6)),
}


def paper_behind(rgb, drawing):
    """The paper as it would look without the drawing: its own colour, carried smoothly across."""
    known = ~ndi.binary_dilation(drawing, iterations=9)
    if known.mean() < 0.02:
        known = ~drawing
    out = np.empty_like(rgb)
    for sigma in (14, 40, 160):
        w = ndi.gaussian_filter(known.astype(np.float32), sigma)
        for c in range(3):
            v = ndi.gaussian_filter(rgb[..., c] * known, sigma) / np.maximum(w, 1e-4)
            if sigma == 14:
                out[..., c] = v
            else:
                out[..., c] = np.where(filled, out[..., c], v)
        filled = (w > 0.02) if sigma == 14 else (filled | (w > 0.02))
    return out


def lift(rgb, box, opt):
    l, t, r, b = box
    h, w = rgb.shape[:2]

    def inside(polys):
        m = np.zeros((h * 4, w * 4), np.uint8)
        for poly in polys:
            if not isinstance(poly[0], (tuple, list)):
                cx, cy, rx, ry = poly
                poly = [(cx + rx * np.cos(a), cy + ry * np.sin(a)) for a in np.linspace(0, 2 * np.pi, 72)]
            cv2.fillPoly(m, [np.array([((x - l) * 4, (y - t) * 4) for x, y in poly], np.int32)], 255)
        return cv2.resize(m, (w, h), interpolation=cv2.INTER_AREA).astype(np.float32) / 255

    if "shape" in opt or "fade" in opt:
        if "shape" in opt:
            m = np.pad(inside(opt["shape"]), 12, mode="edge")
            a = np.clip(ndi.gaussian_filter(m, opt["soft"]) * 1.25 - 0.25, 0, 1)[12:-12, 12:-12]
        else:
            ramp = np.clip((np.arange(h) - 6) / opt["fade"], 0, 1)
            a = np.maximum(np.repeat((ramp * ramp * (3 - 2 * ramp))[:, None], w, 1), ndi.gaussian_filter(inside(opt.get("fill", [])), 0.8))
        return Image.fromarray(np.dstack([rgb, (a * 255).round()]).astype(np.uint8), "RGBA")
    lab = cv2.cvtColor(rgb.astype(np.float32) / 255, cv2.COLOR_RGB2LAB)
    # first guess of the paper: the most common light colour of the crop
    light = lab[..., 0] > np.percentile(lab[..., 0], 55)
    base = np.median(lab[light], axis=0)
    far = np.sqrt((((lab - base) * (0.75, 1.25, 1.25)) ** 2).sum(-1))
    drawing = far > opt["tol"] * 1.3
    paper = paper_behind(rgb.astype(np.float32), drawing)
    plab = cv2.cvtColor((paper / 255).astype(np.float32), cv2.COLOR_RGB2LAB)
    d = lab - plab
    # a shadow is darker paper of the same hue; the drawing itself changes hue too
    far = np.sqrt((d[..., 0] * 0.6) ** 2 + (d[..., 1] * 1.35) ** 2 + (d[..., 2] * 1.1) ** 2)
    if opt.get("again"):
        # paper that darkens towards a corner was taken for a drawing; judged by its hue it is paper, so look at the paper once more
        hue = np.sqrt((d[..., 0] * 0.22) ** 2 + (d[..., 1] * 1.35) ** 2 + (d[..., 2] * 0.9) ** 2) > opt["tol"]
        hue = ndi.binary_opening(hue, iterations=1) | (inside(opt.get("fill", [])) > 0.5)
        paper = paper_behind(rgb.astype(np.float32), hue)
        d = lab - cv2.cvtColor((paper / 255).astype(np.float32), cv2.COLOR_RGB2LAB)
        far = np.sqrt((d[..., 0] * 0.6) ** 2 + (d[..., 1] * 1.35) ** 2 + (d[..., 2] * 1.1) ** 2)
    core = far > opt["tol"]
    core = ndi.binary_opening(core, iterations=1) | (far > opt["tol"] * 2)
    pad, side = 6, opt.get("edge", "")
    big = np.pad(core, pad)
    # where the drawing leaves the page its outline is open: close it there before filling
    if "t" in side: big[:pad, pad:-pad] = core[0]
    if "b" in side: big[-pad:, pad:-pad] = core[-1]
    if "l" in side: big[pad:-pad, :pad] = core[:, :1]
    if "r" in side: big[pad:-pad, -pad:] = core[:, -1:]
    disc = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3)).astype(bool)
    closed = ndi.binary_closing(big, disc, iterations=2)
    holes = ndi.binary_fill_holes(closed) & ~big
    lbl, n = ndi.label(holes)
    if n:
        # gaps between leaves stay open; pin-holes in a leaf and big closed faces are filled
        size = ndi.sum(holes, lbl, range(1, n + 1))
        big |= np.isin(lbl, [i + 1 for i in range(n) if size[i] < 14 or size[i] >= opt.get("holes", 10 ** 9)])
    core = big[pad:-pad, pad:-pad]
    lbl, n = ndi.label(core, structure=np.ones((3, 3)))
    if n:
        size = ndi.sum(core, lbl, range(1, n + 1))
        core = np.isin(lbl, [i + 1 for i in range(n) if size[i] > 18])
    keepout = inside(opt.get("erase", [])) > 0.5
    core = (core | (inside(opt.get("fill", [])) > 0.5)) & ~keepout
    # soft edge: how much of the paper's light is missing, beyond the grain of the paper itself
    c, p = rgb.astype(np.float32), np.maximum(paper, 1)
    missing = np.clip(1 - (c / p).min(-1), 0, 1)
    soft = np.clip((missing - 0.045) / (1 - 0.045), 0, 1)
    near = np.clip(1 - ndi.distance_transform_edt(~core) / opt.get("shadow", 16), 0, 1)
    soft = ndi.gaussian_filter(soft, 0.6) * near
    solid = np.clip(ndi.gaussian_filter(core.astype(np.float32), 0.7) * 1.9 - 0.45, 0, 1)
    alpha = np.maximum(solid, soft) * ~keepout
    a = alpha[..., None]
    colour = np.where(a > 0.02, (c - (1 - a) * p) / np.maximum(a, 0.02), c)
    colour = np.where(solid[..., None] > 0.97, c, np.clip(colour, 0, 255))
    out = np.dstack([colour, alpha * 255]).round().clip(0, 255).astype(np.uint8)
    out[out[..., 3] < 4] = 0
    return Image.fromarray(out, "RGBA")


def drawn_round(rgb, box, opt):
    """A thing with a clear edge: cut along its traced outline at `zoom` times the page's fineness, over the shadow the owner painted under it."""
    l, t, r, b = box
    k, (h, w) = opt["zoom"], rgb.shape[:2]

    def area(polys):
        m = np.zeros((h * k * 4, w * k * 4), np.uint8)
        for poly in polys:
            p = np.array(poly, np.float64)
            for _ in range(3):   # cut every corner three times: a smooth curve
                n = np.roll(p, -1, 0)
                p = np.stack([p * 0.75 + n * 0.25, p * 0.25 + n * 0.75], 1).reshape(-1, 2)
            cv2.fillPoly(m, [np.round((p - (l, t)) * k * 4).astype(np.int32)], 255)
        return cv2.resize(m, (w * k, h * k), interpolation=cv2.INTER_AREA).astype(np.float32) / 255

    solid = ndi.gaussian_filter(np.clip(area([opt["outline"]]) - area(opt["openings"]), 0, 1), 0.7)
    fine = cv2.resize(rgb, (w * k, h * k), interpolation=cv2.INTER_LANCZOS4).astype(np.float32)
    # a light line runs around the drawing on the page; at the edge the colour just inside is taken wherever it is darker
    inner = ndi.distance_transform_edt(solid > 0.5) > 1.5 * k
    near = ndi.distance_transform_edt(~inner, return_distances=False, return_indices=True)
    within = ndi.gaussian_filter(fine[near[0], near[1]], (1, 1, 0))
    colour = np.where((~inner & (fine.mean(-1) > within.mean(-1)))[..., None], within, fine)
    # the painted shadow: how much of the paper's light is missing
    paper = paper_behind(rgb.astype(np.float32), ndi.binary_dilation(cv2.resize(solid, (w, h), interpolation=cv2.INTER_AREA) > 0.02, iterations=2) | (np.asarray(rgb).min(-1) < 170))
    paper = np.maximum(cv2.resize(paper, (w * k, h * k), interpolation=cv2.INTER_CUBIC), 1)
    missing = np.clip((1 - (fine / paper).min(-1) - 0.05) / 0.95, 0, 1)
    wash = np.maximum(ndi.gaussian_filter(missing, k * 0.6), 0) * (1 - ndi.gaussian_filter(area(opt["openings"]), k * 0.5))
    dark = np.clip((fine - (1 - wash[..., None]) * paper) / np.maximum(wash[..., None], 0.05), 0, 70)
    a = solid + wash * (1 - solid)
    mix = (colour * solid[..., None] + dark * (wash * (1 - solid))[..., None]) / np.maximum(a, 1e-3)[..., None]
    out = np.dstack([mix, a * 255]).round().clip(0, 255).astype(np.uint8)
    out[out[..., 3] < 6] = 0
    return Image.fromarray(out, "RGBA")


def trim(im, edge):
    l, t, r, b = im.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox()
    if "l" in edge: l = 0
    if "t" in edge: t = 0
    if "r" in edge: r = im.width
    if "b" in edge: b = im.height
    return im.crop((l, t, r, b)), (l, t)


def specks(strength=1.0):
    """The same grain for the iPhone app, carrying its own transparency: brownish where the paper is darker, white where it is lighter.
    Safari's engine does not blend a page's texture with its colour (background-blend-mode), so the tile must work on any paper as it is."""
    g = np.asarray(grain()).astype(np.float32) / 127.5 - 1            # -1 dark … 1 light, 0 = plain paper
    rgb = np.where(g[..., None] < 0, np.float32([209, 172, 108]), 255.0); a = np.where(g < 0, -g * 0.30, g * 0.49) * strength
    return Image.fromarray(np.dstack([rgb, a.clip(0, 1) * 255]).round().astype(np.uint8), "RGBA")


def grain(n=512):
    """Paper fibres as a grey tile (mid-grey = plain paper). Drawn here, not cut from a page, so it repeats without a seam in every direction."""
    rng = np.random.default_rng(1962)
    fx, fy = np.fft.fftfreq(n)[None, :], np.fft.fftfreq(n)[:, None]

    def cloud(sx, sy):
        z = np.fft.ifft2(np.fft.fft2(rng.standard_normal((n, n))) * np.exp(-2 * np.pi ** 2 * ((sx * fx) ** 2 + (sy * fy) ** 2))).real
        return (z - z.mean()) / z.std()

    z = 0.55 * cloud(5.0, 1.0) + 0.45 * cloud(0.9, 0.9) + 0.45 * cloud(16, 11)
    fibres = np.zeros((n, n), np.float32)
    for _ in range(420):   # short hairs of the pulp, lighter and darker
        x, y, a, bend = rng.uniform(0, n), rng.uniform(0, n), rng.uniform(0, 2 * np.pi), rng.normal(0, 0.03)
        tone = rng.choice([-1.0, 1.0]) * rng.uniform(0.6, 1.6)
        for _ in range(int(rng.uniform(10, 34))):
            fibres[int(y) % n, int(x) % n] += tone
            x, y, a = x + np.cos(a), y + np.sin(a) * 0.6, a + bend
    z = z + 1.5 * ndi.gaussian_filter(fibres, 0.7, mode="wrap") / max(ndi.gaussian_filter(np.abs(fibres), 0.7, mode="wrap").max(), 0.1) * 2.2
    z = np.clip((z - z.mean()) / z.std() * 15, -52, 52)
    return Image.fromarray((128 + z).round().astype(np.uint8), "L")


def blank_card(rgb):
    """The Rolodex page with nothing printed on its front card, so a real recipe (or a list of them) can be set on it.

    The paper is rebuilt, not painted flat: its slow change of light comes from a smooth surface fitted to the parts of
    the card that were always empty, and its texture from one of those parts.
    """
    h, w = rgb.shape[:2]
    img = rgb.astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    known = np.zeros((h, w), bool)
    for l, t, r, b in [(516, 244, 806, 790), (420, 1016, 806, 1640), (24, 1016, 378, 1640), (26, 240, 44, 900), (400, 1016, 416, 1640)]:
        known[t:b, l:r] = True
    known &= np.abs(rgb.astype(int) - np.median(rgb[known], axis=0)).max(2) < 40
    u, v = xx / w - 0.5, yy / h - 0.5
    basis = np.stack([np.ones_like(u), u, v, u * u, u * v, v * v, u * u * v, u * v * v, u ** 3, v ** 3], -1)
    step = (slice(None, None, 3), slice(None, None, 3))
    a = basis[step][known[step]]
    light = np.stack([basis @ np.linalg.lstsq(a, img[step][known[step]][:, c], rcond=None)[0] for c in range(3)], -1)
    patch = img[1030:1630, 424:800]
    fibre = patch - cv2.GaussianBlur(patch, (0, 0), 14)
    fibre = np.concatenate([fibre, fibre[:, ::-1]], 1)
    fibre = np.concatenate([fibre, fibre[::-1]], 0)
    fibre = np.tile(fibre, (h // fibre.shape[0] + 1, w // fibre.shape[1] + 1, 1))[:h, :w]
    printed = np.zeros((h, w), np.uint8)
    cv2.fillPoly(printed, [np.array([(40, 243), (800, 243), (812, 1000), (816, 1648), (640, 1648), (626, 1640), (560, 1640), (548, 1704), (290, 1704), (274, 1640), (210, 1640), (200, 1648), (24, 1648), (30, 1000)])], 255)
    m = cv2.GaussianBlur(printed.astype(np.float32) / 255, (0, 0), 5)[..., None]
    return Image.fromarray((img * (1 - m) + (light + fibre) * m).clip(0, 255).round().astype(np.uint8), "RGB")


def ring(rgb, box):
    """A brass ring that lies in front of the card it holds: the ring and the dark hole it goes through, without the paper around them."""
    l, t, r, b = box
    im = rgb[t:b, l:r].astype(np.float32)
    lab = cv2.cvtColor((im / 255).astype(np.float32), cv2.COLOR_RGB2LAB)
    paper = cv2.cvtColor(np.float32([[[0.93, 0.85, 0.735]]]), cv2.COLOR_RGB2LAB)[0, 0]
    far = np.sqrt(((lab - paper) * np.float32([1, 1, 1])) ** 2).sum(2)
    cx = (r - l) / 2
    yy, xx = np.mgrid[0:b - t, 0:r - l].astype(np.float32)
    inside = (np.abs(xx - cx) < cx - 3)
    solid = ndi.binary_fill_holes(ndi.binary_closing((far > 30) & inside, iterations=3))
    lab_n, n = ndi.label(solid)
    if n:
        solid = lab_n == 1 + np.argmax(ndi.sum(solid, lab_n, range(1, n + 1)))
    alpha = cv2.GaussianBlur(ndi.binary_erosion(solid, iterations=1).astype(np.float32), (0, 0), 0.9)
    return Image.fromarray(np.dstack([im, alpha * 255]).round().clip(0, 255).astype(np.uint8), "RGBA")


WALL = 130   # how much wall is added above the planner's picture, for the status bar and the back control


def planner_top(clean, finished):
    """The planner's kitchen without its painted date, and with more wall above it.

    The date is drawn by code, so its printed box (and the sample date of the finished picture) go. The added wall carries
    the picture on: leaves and sunlight are mirrored, the framed painting simply hangs a little higher.
    """
    img = clean[:525].copy()
    l, t, r, b = 122, 192, 418, 252
    img[t:b, l:r] = finished[t:b, l:r]
    lab = cv2.cvtColor(img[195:232, 140:405].astype(np.float32) / 255, cv2.COLOR_RGB2LAB)
    around = cv2.GaussianBlur(lab, (0, 0), 14)
    ink = np.zeros(img.shape[:2], np.uint8)
    ink[195:232, 140:405] = (lab[..., 0] < around[..., 0] - 7).astype(np.uint8) * 255
    ink = cv2.dilate(ink, np.ones((7, 7), np.uint8))
    ink[228:] = 0   # the cat's ears begin here
    wall = cv2.inpaint(img, ink, 9, cv2.INPAINT_TELEA).astype(np.float32)
    rnd = np.random.default_rng(7).normal(0, 1, (525, 841, 1)).astype(np.float32)
    fibre = (cv2.GaussianBlur(rnd, (0, 0), 0.8) * 3.2 + cv2.GaussianBlur(rnd, (0, 0), 2.4) * 5)[..., None]   # the wall's own fine unevenness
    m = cv2.GaussianBlur(ink.astype(np.float32) / 255, (0, 0), 1.6)[..., None]
    img = wall * m + img * (1 - m) + fibre * m
    # the lettering must not be mirrored with the wall
    letters = np.zeros(img.shape[:2], np.uint8)
    letters[88:200, 55:505] = (img[88:200, 55:505].max(-1) < 135).astype(np.uint8) * 255
    letters = cv2.dilate(letters, np.ones((9, 9), np.uint8))
    bare = cv2.inpaint(img.clip(0, 255).astype(np.uint8), letters, 7, cv2.INPAINT_TELEA).astype(np.float32)
    lm = cv2.GaussianBlur(letters.astype(np.float32) / 255, (0, 0), 2)[..., None]
    bare = cv2.GaussianBlur(bare, (0, 0), 5) * lm + bare * (1 - lm) + fibre * lm
    mirrored = bare[1:WALL + 1][::-1]
    carried = np.repeat(cv2.GaussianBlur(img[:7], (0, 0), 1.2).mean(0, keepdims=True), WALL, 0) + fibre[:WALL]
    x = np.arange(841, dtype=np.float32)
    k = np.clip((x - 440) / 60, 0, 1)[None, :, None]
    above = mirrored * (1 - k) + carried * k
    return Image.fromarray(np.concatenate([above, img], 0).clip(0, 255).round().astype(np.uint8), "RGB")


def table_end(clean):
    """The near edge of the kitchen table, with the towel and the tomatoes, for the foot of a long page."""
    top, l = 1680, 0
    im = clean[top:].astype(np.float32)
    h, w = im.shape[:2]
    lab = cv2.cvtColor((im / 255).astype(np.float32), cv2.COLOR_RGB2LAB)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    towel = np.zeros((h, w), np.uint8)
    cv2.fillPoly(towel, [np.array([(x, y - top) for x, y in [(0, 1683), (15, 1685), (31, 1689), (44, 1697), (58, 1704), (74, 1712), (88, 1719), (100, 1726), (100, 1870), (0, 1870)]], np.int32)], 255)
    # the last day card ends at 1723; whatever is darker than its paper there is a leaf or a stem that lies over it
    leaf = (lab[..., 0] < 62) & (xx > 636) & (yy + top > 1701) & ((xx < 810) | (yy + top > 1716))
    leaf = ndi.binary_opening(leaf, iterations=1)
    wood = np.clip((yy + top - 1724) / 14, 0, 1) * (yy + top >= 1724)
    a = np.maximum(np.maximum(cv2.GaussianBlur(towel, (0, 0), 1.1).astype(np.float32) / 255, cv2.GaussianBlur(leaf.astype(np.float32), (0, 0), 0.8)), wood)
    return Image.fromarray(np.dstack([im, a * 255]).round().clip(0, 255).astype(np.uint8), "RGBA")


def grocery_top(clean, finished):
    """The shopping basket in its kitchen, without the lettering, the back button and the empty field: code writes the title.

    Behind the letters there is only soft light, so the room's own colours are carried across them from close by.
    """
    img = clean[:424].astype(np.float32)
    h, w = img.shape[:2]
    yy, xx = np.mgrid[0:h, 0:w]

    def box(l, t, r, b):
        return (xx >= l) & (xx < r) & (yy >= t) & (yy < b)

    # the finished picture shows the room where the clean one has the field, with two thin lines of words over it
    m = cv2.GaussianBlur(box(36, 296, 346, 372).astype(np.float32), (0, 0), 3)[..., None]
    img = img * (1 - m) + finished[:424].astype(np.float32) * m
    lab = cv2.cvtColor((img / 255).astype(np.float32), cv2.COLOR_RGB2LAB)
    around = ndi.gaussian_filter(lab[..., 0], 22)
    letters = ndi.binary_opening(box(34, 98, 412, 282) & (lab[..., 0] < 46) & (lab[..., 1] < 3), iterations=1)
    ink = ndi.binary_dilation(letters, iterations=7) & box(30, 94, 416, 288)
    ink |= ndi.binary_dilation(box(228, 196, 346, 298) & (lab[..., 0] < around - 2), iterations=4)
    ink |= ndi.binary_dilation(box(36, 300, 336, 372) & (lab[..., 0] < around - 1.6), iterations=4)
    ink |= (xx - 74) ** 2 + (yy - 62) ** 2 < 44 ** 2
    for _ in range(2):   # the second look finds the specks of ink the first one missed
        out, done = np.zeros_like(img), np.zeros((h, w), bool)
        for s in (5, 12, 30, 80):
            near = ndi.gaussian_filter((~ink).astype(np.float32), s)
            here = (near > 0.05) & ~done
            for c in range(3):
                out[..., c][here] = (ndi.gaussian_filter(img[..., c] * ~ink, s) / np.maximum(near, 1e-4))[here]
            done |= here
        m = cv2.GaussianBlur(ink.astype(np.float32), (0, 0), 1.6)[..., None]
        img = img * (1 - m) + out * m
        light = cv2.cvtColor((img / 255).astype(np.float32), cv2.COLOR_RGB2LAB)[..., 0]
        specks = box(36, 98, 330, 296) & (light < ndi.median_filter(light, 13) - 3)
        ink = ndi.binary_dilation(specks, iterations=3)
    return Image.fromarray(img[:420, 2:].clip(0, 255).round().astype(np.uint8), "RGB")


def main():
    src = Path(sys.argv[1]) / "pages"
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(__file__).resolve().parent.parent / "app/src/main/assets/art/pieces"
    out.mkdir(parents=True, exist_ok=True)
    pages, info = {}, {}
    for name, (page, pic, box, opt) in PIECES.items():
        key = (page, pic)
        if key not in pages:
            pages[key] = Image.open(src / PAGES[page] / f"{pic}.png").convert("RGB")
        im, (dx, dy) = trim((drawn_round if "outline" in opt else lift)(np.asarray(pages[key].crop(box)), box, opt), opt.get("edge", ""))
        im.save(out / f"{name}.webp", "WEBP", quality=88, alpha_quality=92, method=6)
        info[name] = {"file": f"art/pieces/{name}.webp", "size": list(im.size), "from": f"{PAGES[page]}/{pic}.png", "box": list(box)}
        if "dial" in opt:
            cx, cy, rad = opt["dial"]
            info[name]["dial"] = [round((cx - box[0] - dx) / im.width, 4), round((cy - box[1] - dy) / im.height, 4), round(rad / im.width, 4)]
    rolodex = np.asarray(Image.open(src / "page_03_recipe_collection" / "clean.png").convert("RGB"))
    blank_card(rolodex).save(out / "rolodex_blank.webp", "WEBP", quality=84, method=6)
    info["rolodex_blank"] = {"file": "art/pieces/rolodex_blank.webp", "size": [841, 1870], "from": "page_03_recipe_collection/clean.png"}
    for name, box in RINGS.items():
        ring(rolodex, box).save(out / f"{name}.webp", "WEBP", quality=88, alpha_quality=92, method=6)
        info[name] = {"file": f"art/pieces/{name}.webp", "size": [box[2] - box[0], box[3] - box[1]], "from": "page_03_recipe_collection/clean.png", "box": list(box)}
    planner = [np.asarray(Image.open(src / "page_08_meal_planner" / f"{n}.png").convert("RGB")) for n in ("clean", "other_1")]
    scene, table = planner_top(*planner), table_end(planner[0])
    scene.save(out / "planner_top.webp", "WEBP", quality=86, method=6)
    table.save(out / "table_end.webp", "WEBP", quality=86, alpha_quality=92, method=6)
    info["planner_top"] = {"file": "art/pieces/planner_top.webp", "size": list(scene.size), "from": "page_08_meal_planner/clean.png and other_1.png", "added_above": WALL}
    info["table_end"] = {"file": "art/pieces/table_end.webp", "size": list(table.size), "from": "page_08_meal_planner/clean.png", "box": [0, 1680, 841, 1870]}
    grocery = [np.asarray(Image.open(src / "page_09_grocery_list" / f"{n}.png").convert("RGB")) for n in ("clean", "other_1")]
    basket = grocery_top(*grocery)
    basket.save(out / "grocery_top.webp", "WEBP", quality=86, method=6)
    info["grocery_top"] = {"file": "art/pieces/grocery_top.webp", "size": list(basket.size), "from": "page_09_grocery_list/clean.png and other_1.png"}
    grain().save(out / "paper_grain.webp", "WEBP", quality=80, method=6)
    specks().save(Path(__file__).resolve().parent.parent / "www/img/paper_specks.webp", "WEBP", quality=70, alpha_quality=60, method=6)
    info["paper_grain"] = {"file": "art/pieces/paper_grain.webp", "size": [512, 512], "from": "drawn by tools/build_pieces.py"}
    (out / "pieces.json").write_text(json.dumps({"schema": "touch-recipe/pieces@1", "pieces": info}, indent=1) + "\n")
    print(len(info), "pieces", sum(f.stat().st_size for f in out.glob("*.webp")) // 1024, "KB")


if __name__ == "__main__":
    main()
