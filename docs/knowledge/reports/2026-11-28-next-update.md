# 2026-11-28 Next update: Cook Mode fix, amount tidy-up, Review & Save page, in-app browser

Branch `ccr-next-update`, base `ccr-rescue-inline-edit` @ 5a8e006 (CI there: iOS and Android success after one Maven re-run). Not merged, not released. CI results for this branch are recorded at the end once the runs finish.

## Request (owner)
"Agreed let's build it": all four to-do items in one update, in order: (a) Cook Mode overlap, (b) amount tidy-up, (c) Review & Save look, (d) in-app browser box capture, with ad blocking added after the Cromite discussion.

## Reuse check
Touch-Modules registry (empty at 3f4e5ed) has nothing. Cromite was considered for the browser and rejected: no iOS build (WebKit is mandatory on iPhone), GPLv3 would bind the app, and Chromium is far too large. WebKit's own content-rule-list blocks ads instead.

## What changed
- (a) `app.css`: `.sp-body > * { flex-shrink: 0 }` so cards never squeeze below their contents. `tools/e2e-cook-layout.cjs` reproduced the overlap before the fix.
- (b) `engine/quantity.js` `tidyAmounts` / `decimalToFraction`: 0.33333334326744 cup -> ⅓ cup, 1.75 -> 1¾, 1 1/2 -> 1½, 1 ½ -> 1½. Only amounts at the start of a line, in a range, or before a unit; temperatures, pan sizes, times, dates, prices untouched; amounts not near a common fraction stay decimals; fractions without a character (1/16) stay as written. Applied in `ImportService.withSource` (every import), when a Rescue ingredient line is left, in Review & Save when a line is left, and when showing recipes (detail, Cook Mode). One-time clean-up of saved recipes in `data/tidyrun.js`: only lines with an obvious decimal; backup zip written first on the phone (`Backups/before-amount-tidy.zip`; if it cannot be written nothing changes and it tries next start); exact originals kept in a setting so Undo restores them; flag `amount_tidy_v1_done` stops it running again; message "Tidied N amounts · Undo".
- (c) `screens/review.js` rewritten on `ScrollPage`: photo, title, source, categories, Prep/Cook/Total tiles, Servings with − and +, full-width ingredient cards and numbered step cards each ending in ⋯ ▲ ▼ (flat, at least 44 px), "Line deleted · Undo", Enter adds a line, Details (cuisine, link, description, notes) open on the page, Save Recipe pinned at the bottom. The painted art, small scrolling boxes, drag handle and Edit details sheet are gone. Named slots (`data-art-slot`) remain for optional replaceable art. Same ways in: Edit details on a saved recipe, Continue to Review after an import.
- (d) `tools/patch_ios.py` `TouchRecipeBrowserPlugin`: full-screen WKWebView with Close, Back, URL/search bar, Box (drag a box; corners adjustable; page auto-scrolls near the top/bottom edge), Capture (scrolls the boxed range at a steady pace, takes overlapping pictures of just the boxed area, hides fixed/sticky elements while capturing, restores them after), Stop (discards everything), and a WebKit content-rule-list ad/tracker blocker. JS: `data/browser.js`, `processSnapshots` (recording.js), `browserSource` (markupsources.js); entries in Scan a recipe ("Browse to a recipe page") and the Paste Recipe URL sheet. The pictures open in the blue-word review like a screen recording.

## Evidence (local)
- `tests/tidyamounts.test.mjs` (8), `tests/tidyrun.test.mjs` (2: plan only touches obvious decimals; runs once; Undo restores byte-identical originals), `tests/browsercap.test.mjs` (3).
- `node --test tests/*.test.mjs`: 133 pass, 6 fail (same six pre-existing files that need `linkedom`, which is not installed offline; CI has it).
- Chromium phone-size e2e: `tools/e2e.cjs` (full flow, now expecting 2¼), `e2e-rescue`, `e2e-rescue-edit`, `e2e-cook-layout` (no overlap at 390 px), new `e2e-review.cjs` (no nested scrollers, Save pinned, tidy on leaving a line, Enter, 44 px controls, move, delete + Undo, saved text tidied; screenshot viewed).

## Limitations
- The browser is Swift that cannot be compiled here: only the iOS CI compiles it. It has not been run on any device by me; box drawing, auto-scroll, snapshot alignment and the ad blocker are untested in practice. The JS side is tested only with a fake bridge.
- Exact page text for the boxed region (DOM text instead of reading the pictures) was not built; the pictures are read with on-device text recognition like a recording. Left for a later update.
- Google/Facebook sign-in may not work inside an embedded browser. Android has no in-app browser yet.
- The one-time clean-up's backup is written only on the phone app; in a plain browser the Undo record is still kept.
- Cook Mode's pinned step card is about 394 px tall on an 844 px screen (no overlap, but a large part of the screen).
- Review & Save has not been seen on a real iPhone.

## Addendum 2026-11-29: items 5 to 7 and Android parity
**iOS/web (4c2866b):** lone "Step N" labels dropped; short ":" lines become unnumbered headings; mid-sentence breaks joined (also when the next line starts with a number); fractions tidied in directions; Backspace-at-start joins and Enter splits in Rescue and Review & Save; Import page button is the owner's "Browse for a Recipe" art (original saved at `art-sources/import/browse_for_a_recipe_source.png`) with a coded "Recipe waiting / N unfinished" bar hidden when there is nothing to show.
- CI on 4c2866b: iOS build check FAILED on two old expectations in `tests/import-fixes.test.mjs` (they still wanted "1/2" in a direction; the new rule writes "½"). Fixed in 2317f44 (JS and Kotlin test assertions only; fixtures untouched). Result of the re-run is recorded below once seen.

**Android (3e2ff32, 3f4b8a2, 2317f44), compiled and tested only by CI (no Gradle here):**
- Ported: `Quantities.tidyAmounts/decimalToFraction`, fraction-aware `Durations.timerSeconds`, parser rules (Step labels, headings, dangling join, tidy), `Rescue.splitLine/joinPrev`, tidy of ingredients on new imports (`ImportService.import`).
- UI: Import target `continue` renamed `browse` (opens the link sheet, which already can open a page); coded `waiting-bar` replaces `unfinished-chip`; Rescue lines split on Enter, join on Backspace at start (hidden marker character detects the soft-keyboard Backspace), plus a "Join with the line above" menu item with Undo. Tests: new `TidyAndStepsTest.kt`; `tapArt("continue")` tests now tap `waiting-bar`.
- NOT ported: Review & Save restyle, one-time clean-up of already saved recipes with backup/Undo, the in-app browser box capture (Swift/iOS only), the blue-word review for all imports, Cook Mode overlap check, moving the cursor to the join after Backspace/Enter.

### CI result (verified)
Commit 4659787 on `ccr-next-update`: iOS build check SUCCESS and Android CI SUCCESS (compile plus unit/UI tests). Earlier failures on the way, all fixed: iOS on 4c2866b (stale "1/2" expectation), Android on 2317f44 and e73b8c0 (draft not collected so the waiting bar never appeared; stale slash-fraction expectations). Android also does not yet tidy lines transferred from the original in Rescue (JS does on finish).
No APK was produced or attached by me in this session; nothing is merged or released.
