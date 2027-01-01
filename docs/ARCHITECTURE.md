# Architecture and reusable modules

Single Gradle module (`app`), package `com.mundymorning.touchrecipe`. Packages are layered so each reusable piece can later be lifted into its own Touch module; **nothing in `core/` touches Android or the UI.**

| Reusable piece | Package / files | Depends on |
|---|---|---|
| Recipe data model | `core/model/Models.kt` (serializable) | kotlinx.serialization |
| Quantity parsing / safe scaling | `core/quantity/Quantity.kt` | none |
| Import / extraction pipeline | `core/importer/` (`WebRecipeExtractor`: JSON-LD → microdata → HTML heuristics; `TextRecipeParser`: paste/OCR/captions; `Durations`; `Facts`: times and servings in a line; `WebAddress`; on the iPhone the same rules in `engine/{textparser,durations,facts}.js`, held together by `tests/fixtures/reading.json`) + `data/ImportService.kt` (URL, share, image/PDF/file orchestration), `data/Fetcher.kt`, `data/Ocr.kt` | jsoup, ML Kit (data layer only) |
| Import repair layer (2026-11) | `core/importer/PageScan.kt` (reads the visible page), `Reconcile.kt` (data block vs page), `ImportValidator.kt` (completeness findings), `LayoutReader.kt` (reading order from positioned text), `data/PdfTextLayer.kt` (PDF text with positions) | jsoup; PdfBox-Android (Apache-2.0, data layer only) |
| First guess, and picking the words of a page | `core/markup/` (`MarkupGuess`: which lines of a picture, a PDF or a pasted text are the recipe, what each of them is, and which other recipes the page holds; `MarkupDocs`; `Markup`: swipes, boxes and undo replayed over the page), `ui/screens/MarkupScreen.kt`; on the iPhone `engine/recipeguess.js` and `engine/recstate.js`, the same rules line by line (`tests/fixtures/sorting.json`) | none |
| Dynamic editable rows | `core/model/EditRows.kt` (what typing, Return, pasting and deleting do to a list), `ui/components/Rows.kt` (`EditableRows`), `ui/components/Sheets.kt` (`RowsEditorSheet`) | Compose |
| Category manager | `core/categories/`, `data/Repository.kt`, `ui/screens/CategoryParts.kt` | Room |
| Grocery engine | `core/grocery/` (`GroceryEngine`, `GroceryMerge`, `Units`) | `core/quantity` |
| Meal-planner engine | `core/planner/Planner.kt` + `Repository` meal methods | Room |
| Cook Mode timers, kitchen timers | `core/timer/CookTimer.kt` (wall-clock based), `NamedTimers.kt`, `OnTime.kt` (when to ask Android for an alarm so an inexact one is still on time), `data/TimerAlarm.kt`, `ui/screens/CookScreen.kt` | none / AlarmManager |
| Asset manifest + visual touch targets | `ui/art/ArtManifest.kt`, `ArtScreen.kt`, `tools/build_assets.py`, `tools/art_map.py` | Compose |
| First-load illumination | inside `ArtScreen` (`GlowController`, `LocalReducedMotion`) | none |
| Backup / export | `core/backup/Backup.kt`, `data/BackupManager.kt`, `SafetyCopies.kt`, `AutoBackup.kt`, `FamilyBackupAgent.kt`, `docs/BACKUP_FORMAT.md` | Room |
| Nothing is lost | `core/model/History.kt` (earlier versions, recently deleted), `data/Repository.kt` (`mergeIn`, `takeBack`, `bringBack`, `returnTo`), `EditorStore.kt` (what is being written), `SafeFiles.kt` (a file is written beside the old one and only then takes its place), `Housekeeping.kt` | Room |
| Family recipes | `Recipe.family` (who, since when, story, photos, memories), `variationOf`; `ui/screens/FamilyScreen.kt` | none |
| Sending recipes and cookbooks | `core/share/RecipeShare.kt`, `data/Sharing.kt` (`.touchrecipe` files, no server) | backup format |
| Family cookbook, printing | `core/book/BookMaker.kt` (fills a first book: which recipe goes into which chapter), `print/Press.kt` (sheets, and what a page looks like), `print/Typesetter.kt` (sets words, columns and photos on pages), `print/Printing.kt` (writes the PDF), `ui/screens/{CookbookScreens,PagesScreen}.kt` | Android's PDF writer for the letters, PdfBox-Android for the photos |
| Search | `core/search/SearchWords.kt` (accents, apostrophes, one and many) used by every search | none |
| Paper look | `ui/art/{Paper,Pieces,Glyphs,ScrollPage}.kt`, `ui/components/PaperSheet.kt`, `docs/ART_WIRING.md` | Compose |

## Data flow
Room, version 4 (`recipes`, `recipe_history`, `cookbooks`, `categories`, `meals`, `day_notes`, `week_menus`, `grocery_items`, `grocery_aisles`, `cook_state`; the shopping list has a database of its own, `grocery.db`) → `Repository` (flows + suspend writes) → screens (`remember`ed flows, small ViewModels where state must survive navigation: collection filters, detail servings, cook session, import, review). Schema is exported to `app/schemas` for migrations. Preferences are a small `SharedPreferences` wrapper (`data/Prefs.kt`).

Imports never write to the library: `ImportService` → `ImportDraft` → `ImportSession` → Review screen → `Repository.saveRecipe` on Save. The session is also written to a small file, so an import nobody has looked over is still waiting after the app was closed; when the next one arrives, it moves to Unfinished recipes (`data/DraftStore.kt`).

## Component-registry check (CLAUDE.md requirement)
The shared registry `Touch-Modules` (`registry/components.json`) was read on 2026-12-31 (commit `3f4e5ed`): it lists no component yet, so there was nothing to reuse. Nothing was modified outside this repo. Everything above is new code with its own tests. Libraries added: Compose/Material3 (Apache-2.0), Room (Apache-2.0), jsoup (MIT), Google ML Kit text recognition (bundled model, Google ML Kit terms), kotlinx.serialization/coroutines (Apache-2.0), Playfair Display and Source Sans 3 (OFL 1.1, license texts bundled in `assets/licenses`). Compare again before the next substantial piece of work.

## Ready for a printed family cookbook (before Mother's Day 2027)
No print service is built in or prepared for by name. What such an edition needs is already in the data and in one place:

| Needed | Where it is today |
|---|---|
| Choosing and ordering recipes, chapters with an introduction | `Cookbook`, `CookbookChapter` (saved with every change, part of every backup, can be sent to the family) |
| Title, subtitle, cover picture, dedication | `Cookbook` |
| Family stories, who a recipe comes from, photos with captions, scans of handwritten cards | `Recipe.family`, `RecipeOriginal` |
| Print-ready pages | `print/` sets pages in points, not from the screen. A sheet is a value (`Sheet.BOOK`: 8 × 10 in with an eighth of an inch of bleed is already there, not yet offered in the app); the letters are real text in embedded typefaces; the resolution of the photos is a parameter (240 dpi for printing at home) |
| Photos good enough for paper | photos are kept up to 2,048 px on the long side (at 300 dpi 6.8 in), handwritten cards, scans and PDFs are kept as they came, beside a straightened copy |

Still to do then: a page count that is a multiple of what the printer asks for, the cover as its own sheet with a spine as wide as the book is thick, 300 dpi pictures from the kept originals, the printer's PDF settings, and a rule for recipes that came from a website (the text of somebody else's recipe page should not be sold in print; the app knows the source of every recipe).
