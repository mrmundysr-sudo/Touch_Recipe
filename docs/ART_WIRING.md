# Art wiring: how the supplied visual package drives the app

Source of truth: `touch_recipe_visual_assets.zip` (reassemble with `cat .touch-uploads/*/* > touch_recipe_visual_assets.zip`; sha256 in the `.touchmanifest` (currently `04b9d405…`) is checked in `touch_recipe_visual_assets.zip.touchmanifest`).

## Pipeline
```
zip → tools/build_assets.py (+ tools/art_map.py) → app/src/main/assets/art/<page>/clean.webp, cutout_N.webp, manifest.json
```
- `clean.png` → `clean.webp` (841×1870, the page art, never edited).
- PSD “Cutout N” layers → `cutout_N.webp` with alpha: these are the *objects* (stove, calendar, …). They give (a) the glow silhouette and (b) pixel-accurate hit testing.
- `tools/art_map.py` maps layer numbers to target ids, labels, hints and padding, and defines content windows. `manifest.json` stores everything as 0..1 fractions of the page.
- `python3 tools/mapping_sheet.py` draws every target (blue = hit region, red = object box) and window (green) over the art into `docs/art-map/`, so cut pieces can be checked against controls.
- To replace art: drop in a new `clean.png`/PSD with the same layer order, rerun `build_assets.py`. No Kotlin changes are needed unless a window moves (edit `art_map.py`).

## Touch handling
One tap layer per page resolves a tap: (1) the top-most cutout whose pixel is opaque at the tap, (2) the smallest explicit box containing it (small controls on big cards win), (3) the nearest padded hit region. Separate semantic nodes (no pointer handling) give TalkBack, switch and keyboard users the same targets, with labels/hints from the manifest (planner/grocery override them with live text), a visible white focus ring, and Enter/Space activation. `ManifestTest` fails the build if any target is unlabeled or smaller than 44 dp on a 360 dp-wide phone.

## Painted pages and pages on paper (since 1.6.0)

The owner's paintings are used in two ways. **Painted pages** show one whole picture and light up what can be touched. **Paper pages** hold text of any length, so they are laid out by code on paper, with single pieces lifted out of the same paintings.

| Page | What is painted | What code draws |
|---|---|---|
| Splash | `page_01` | nothing |
| Kitchen Hub | `page_02` + 7 layers: stove → Cook Mode, calendar → planner, fridge card → import, magnifier → search, bag → groceries, drawer → junk drawer, Rolodex → collection | the living kitchen (below), the slip on the counter, the name tags |
| Import Recipe | `page_06` + 7 layers | the "On a website? Start here" slip, the offer of a copied address, the waiting bar, all sheets |
| Junk Drawer | `page_10` + 8 layers (the drawer itself is not a target) | at very large text the page becomes a list, because the painted labels do not grow |
| Recipe Collection | the empty Rolodex `rolodex_blank` in three slices (top and foot keep their shape, the middle grows), the two rings laid over the cards again | tabs, cards, search, the flip-through card, everything written |
| Meal Planner | `planner_top`, `table_end`, one herb per day | days, dishes, sheets |
| Grocery List | `grocery_top`, five aisle still lifes | aisle cards, rows, the entry row |
| Recipe, Cook Mode, Review, Family, Deleted, Versions, Sending, Receiving, Settings, Backup, Themes, Help, Tools, Print | corner decorations and still lifes from `pieces/` | everything else |

The single pages' old target lists in `manifest.json` stay in the package; `ManifestTest` still checks every target for a spoken name and 44 dp.

### Pieces
```
extracted package → python3 -I tools/build_pieces.py <package> <out> → assets/art/pieces/*.webp + pieces.json, www/img/paper_specks.webp
```
- 37 pieces, each lifted off its paper with its soft shadow and a clear background. No functional text is ever part of a piece; the lettering that belongs to a painting ("My Meal Plan", the cat's note) stays.
- **Pieces that run off their page are cut straight on that side and may only stand at that side of a screen:** `tomatoes` (left and foot), `vegetables` (right), `lemon_corner` (top and right), `parsley_left` (left), `blossom_corner` (top and right), and the tables of `aisle_meat`, `aisle_dairy`, `aisle_pantry` and `aisle_bakery` (right and foot). Whole pieces that may stand anywhere: `dutch_oven`, `grocery_bag`, `thyme`, `rosemary`, `kitchen_cat`, `brass_clock`, `sage_sprig`, `laurel`, `leaf`, `brand_sprig`.
- The options (`tol`, `holes`, `fill`, `erase`, `edge`, `shape`, `fade`, `again`, `shadow`, `dial`) are explained at the top of `tools/build_pieces.py`. `again` judges by colour instead of brightness, for paper that darkens towards an edge. Look at every new piece on dark paper too: a pale rest of paper is invisible on light paper.
- To replace a piece, drop in a WebP of the same name; code scales it to the width it wants.
- `www/art` is a byte-for-byte copy of `app/src/main/assets/art` (`tests/art-sync.test.mjs`). Pictures only the iPhone needs go into `www/img`.

### How a painted page fills any screen
- The page keeps its shape. It is as wide as the screen; what does not fit above or below is cut inside a safe range (`safe`: splash 0.06 to 0.36, kitchen 0.055 to 0.955, drawer 0.013 to 0.84, import 0.014 to 0.968), so nothing that can be touched is ever cut off.
- Behind the clock only the first **bare** rows of the picture are drawn out (`drawnOut`, `BARE_TOP` = 0.86 percent of the height, 16 rows; the Rolodex 54 rows, the planner 1.2 percent). A picture is never mirrored where it holds lettering or buttons.
- On wide screens the page stands in the middle, its sides melt into a blurred copy of itself, and an edge shade hides the seam.
- `dress` is the layer for things that hang or lie in the kitchen. It lies under the evening layer, so in the dark theme it gets darker with the room. In the dark theme the kitchen, the import page and the drawer are shown in the evening, with lamp light, instead of as a bright picture on a dark phone.

### The living kitchen
The calendar shows the real month with today and the planned days, the Rolodex a card of one of the family's dishes, the bag what is still to buy, the fridge a family photo (chosen anew each day, or pinned), the pot steams while something is on the stove. `KitchenLife.kt` and `www/js/screens/kitchen.js` place them with the same corner points. The steam has a layer of its own, because redrawing the whole kitchen for it cost about 400 ms a picture on a slow virtual phone.

### Recipes without a photo
`core/kitchen/StillLife.kt` and `www/js/engine/stilllife.js` choose one of the still lifes by the recipe's words and categories (shared examples: `tests/fixtures/stills.json`). The painting with raw meat is never used.

### Colours, paper and icons
- `ui/art/Paper.kt` holds the five papers (Light, Dark, Garden, Harvest, Berry). The iPhone's `ui/paper.js` holds the same colours; `tests/paper.test.mjs` compares them.
- Paper grain is one small grey texture (`paper_grain.webp`) laid over the colour on Android, and dark and light specks on the iPhone (WebKit treats blend modes differently from Chromium).
- `ui/art/Glyphs.kt` is the only place where icons are drawn. `python3 tools/glyph_icons.py` writes the shopping screens' drawables and `www/js/ui/glyphs.js` from it; `--check` fails when a copy is behind.
- The app icon's one-colour layer (`ic_launcher_mono.xml`) is a drawing of its own, for Android's themed icons.
- A clock veil keeps the phone's clock readable while a page scrolls under it.

## Known art caveats
- WebP sources are 841 px wide and look soft on large tablets.
- The Grocery List `clean.png` was derived from an owner-supplied phone screenshot; swap in a native export when available and rerun `build_assets.py` and `build_pieces.py`.
- The template in `docs/art-template/2026-11/` for further pages (`page_11` to `page_19`) is no longer needed: its places are filled with pieces of the existing paintings.
