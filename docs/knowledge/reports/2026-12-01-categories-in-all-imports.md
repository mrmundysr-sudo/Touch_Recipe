# Work Report — 2026-12-01 — Categories on every import, and no review step for recipe data

**Status:** Awaiting review (JavaScript and browser end-to-end verified here; iOS build check passed on `main`; not yet tried on a device)
**Repository / branch / commit:** `mrmundysr-sudo/touch_recipe` / `main` (owner merged `claude/ios-live-page-selection` at `35ce299` and asked for this work on `main`) / commit: see `git log`
**Scope authorized by owner:** (1) when a pasted link's page has JSON-LD recipe data, skip the word-selection screen and just fill the recipe in (owner: it is almost always right, and there is an edit button); (2) bring the box select, floating category picker and category colours from the live page to all the other input methods, reusing `livesel.js`; (3) work on `main`.
**Related issue / PR:** none

## Baseline and knowledge reviewed
`CLAUDE.md`, the previous report (`2026-12-01-live-page-word-selection.md`), `www/js/screens/recording.js`, `www/js/engine/recstate.js`, `recipeguess.js`, `www/js/data/pages.js`, `www/css/recording.css`, `import.js`. Every other input method (photos, PDFs, pasted text, screen recordings, HTML/text files, handwritten-card text, the Browse-for-a-recipe pictures) already shares one screen, `recording.js` (the old "blue-word review"), so one change there covers them all.

## Changes made
- **Paste Recipe URL, recipe data found:** no review. `import.js` `openStructured` puts the draft in the import session (photo candidate saved as before) and opens **Review & Save** (editable). The no-data path (live page) is unchanged.
- **Review screen, categories instead of blue:**
  - `engine/recstate.js`: a kept word now has a category. The model replays the same action list (`mark`, `box`, new `cat`, `eraseFrame`, …) through `engine/livesel.js` `resolve` (extended with `initial`, a starting `active`, `chosen`, and a per-action category), so box ownership, "newest box wins" and "changing an older box does not take words back" are the live page's rules. New `assembleLines`, `linesOfIds`; `wordLook` returns the category.
  - `engine/recipeguess.js`: `catsForLines` (the app's first sort: headings set the section, first short line is the title, meta lines are time, steps/ingredients by line kind) and `guessBoxCategory` (what a boxed group of lines is: taller text = title, times, ingredients, steps with their wrapped lines, notes; otherwise the default sequence Title → Notes → Time → Ingredients → Steps after the previous box's category).
  - `screens/recording.js`: the box tool draws one box, releasing ends the tool, a **category picker** (the same code as the live page) shows the guess first; swiping it loops both ways and each step is one history step; tapping the label accepts; later swipes to the right add words in the latest chosen category (before any choice, the app's guess for the words); swipe left removes; undo/redo walk the whole history and hide the picker if its box was undone. Bubbles are the category's colour with white text; the screen's other tools (eraser, page delete, move page, join chips, typing text) are unchanged.
  - Result text is built from categories (`linesToText`) and handed to the same `finishDraft` → Recipe Rescue path.
- **Shared picker:** `engine/catpicker.js` (plain DOM, no imports) is used by both the live page and the review screen; `tools/livebundle.cjs` and `.py` include it in the injected script (a test checks both bundles are identical). The live page was refactored onto it and its end-to-end test still passes.
- **Times on one line:** `linesToText` now cuts Time text before each label ("Yield: 8 servings Prep Time: 5 minutes Bake Time: 60 to 70 minutes" parsed as prep 195 before; now prep 5, servings 8). This also fixes the same gap on the live page. A selected "Ingredients"/"Directions"/"Notes" heading word is not written twice.
- Wording: "blue" is gone from the review's messages and help text.

## Decisions and tradeoffs
- **JSON-LD found → Review & Save** (not Recipe Rescue): the recipe is already complete and editable there. One line to change if Rescue is preferred.
- **Defaults chosen without a reply from the owner (easy to change):** marked words are a bubble filled with the category colour and white text; the eraser, page delete, move page and join chips carry over; Android is untouched (this screen only exists in the iPhone app).
- The first guess still stops at the last heading (a note line after "Notes" starts plain); this is the existing behaviour of `guessRecipe`, and the box tool is the remedy.
- A wrongly guessed category is now more visible than before (it changes the section the line lands in). Before, all blue text went through the parser's own section detection. The first sort uses the same headings, and the picker fixes the rest.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `npm test` | Node 22, this container | 262 pass / 0 fail / 1 skipped (real-page benchmark needs a corpus); 5 new tests (`tests/reviewcats.test.mjs`) | local |
| `tools/e2e-reviewcats.cjs` (new): guess arrives in 5 colours; box → guess shown first; picker loops both ways; swipe uses the latest category; 9-step undo to the exact first guess and redo; result reaches Rescue with title, prep 15, cook 45 (times printed on one line), ingredients and steps | real Chromium, phone viewport | pass | local |
| `tools/e2e-recording.py`, `tools/e2e-import-markup.py` (existing: recording, two photos, handwriting, typed text, pasted text, PDF) | real Chromium, Python Playwright | 0 failed checks, 0 console errors | local |
| `tools/e2e-liveurl.cjs` (updated: recipe-data page now opens Review & Save with no selection step), `e2e-livepage.cjs`, `e2e.cjs`, `e2e-import-bar`, `e2e-rescue`, `e2e-rescue-edit`, `e2e-review`, `e2e-share` | real Chromium | pass | local |
| Swift compile of the patched app with the new embedded script | macOS runner, `iOS build check` run 46590626746 on `main` @ `8b84276` | `BUILD SUCCEEDED` (unsigned, iOS Simulator); JS tests in that run: 263 pass, 0 fail (the real-page benchmark ran there) | `gh run view 46590626746 --log` |
| Device, real photos/PDFs/sites | iPhone | **not tested** | — |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | none yet | | | | | |

## Problems and fixes
- Caught while writing the tests: starting a drag two pixels left of a word picks up the neighbouring word (existing `hitWords` behaviour, not changed); tests start inside the words.

## Knowledge updates
- Pattern: one rules module (`livesel.js`) and one picker (`catpicker.js`) now serve the live page (in a WKWebView) and the review screen (in the app); changes to either run under node, Chromium and the iOS build.

## Outstanding work and approvals
- Limits: the category guess is a heuristic (lines read as steps, ingredients, times; taller text as titles); two-column pages are read in OCR order and grouped by category, so a wrong guess can mix columns until corrected; colour is the main cue (the picker names the category in words) and a pattern or letter per category is not added yet.
- Not done: Android; a device test; other named improvements (e.g. including note lines after the last heading in the first guess).
- Merge/release authorized: work is on `main` at the owner's direction; no release.
