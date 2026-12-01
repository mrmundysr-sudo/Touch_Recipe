# Work Report — 2026-12-01 — Paste Recipe URL: live, colour-coded word selection on the real page

**Status:** Awaiting review (JavaScript verified here; Swift compiles on the macOS runner; not yet tried on a device)
**Repository / branch / commit:** `mrmundysr-sudo/touch_recipe` / `claude/ios-live-page-selection` / started from `main` @ `cf94f9b` (see the branch for the final commit)
**Scope authorized by owner:** Owner asked for a separate branch from `main` @ `cf94f9b` for a significant update to the Paste Recipe URL path only, and pasted the specification (live word selection, categories, colours, picker, undo/redo, downstream screens unchanged). The branch is for testing; merge/delete is the owner's call later.
**Related issue / PR:** none (no PR opened)

## Baseline and knowledge reviewed
- `CLAUDE.md`, `docs/BRANCH_STATUS.md`, `docs/DECISIONS.md`, `docs/IOS.md`, `docs/knowledge/README.md`; code: `www/js/screens/import.js`, `recording.js`, `markupsources.js`, `www/js/engine/recstate.js`, `www/js/data/browser.js`, `www/js/data/importer.js`, `tools/patch_ios.py` (native in-app browser).
- Before: the in-app browser was a native WKWebView that took scrolling pictures of a boxed area; the pictures were read by OCR and shown in the blue-word review. The page's own words and positions were never used. `docs/IOS.md` said live selection was impossible ("cross-origin frames cannot be read in a WKWebView"); that applies to frames inside a page, not to the top-level page, which the app owns through WKWebView and can script.
- Touch-Modules registry: not reachable from this session, so no reuse check against it was possible. Reuse inside this repo: the in-app browser plugin and view controller, `importer.fromMarkup`, `ImportService.fromUrl`/`webextract` (JSON-LD detection), the existing Recipe Rescue route, and the action-list/undo design of `engine/recstate.js`.

## Changes made
Flow (Paste Recipe URL only; the other Bring a Recipe In options are unchanged):
1. URL entered → `ImportService.probeUrl` fetches the page and checks for usable schema.org JSON-LD (ingredients **and** directions).
2. Found → the existing structured flow (the blue-word review pre-marked from the data), unchanged.
3. Not found, blocked or failed fetch → the real page opens in the in-app browser in **live mode**.
4. The person selects words on the live page; Done hands the categorised lines to `importer.fromMarkup` and then Recipe Rescue (the same hand-off as the blue-word review).
Without the live browser (Android, desktop browser, an older iPhone build) the earlier link import runs as before (`BrowserNative.liveAvailable` is false).

Files:
- `www/js/engine/livesel.js` (new): categories, colours, loop, category guess, action list `resolve()` (box / cat / mark), swipe and box hit-testing, assembly into lines and import text. Pure, tested under node.
- `tools/swift/livepage.js` (new): the page-side script. Finds the page's real words with `Range.getClientRects` (no OCR, no pictures), keeps word identity as text node + offset, draws colour in one layer in page coordinates, handles the box tool, swipes, the floating category picker and undo/redo; talks to the app through `webkit.messageHandlers.trLive`.
- `tools/livebundle.cjs`, `tools/livebundle.py` (new): join `livesel.js` + `livepage.js` into one injected script (Node for tests, Python for `patch_ios.py`; a test checks the two outputs are identical).
- `tools/patch_ios.py`: `openLive` plugin method; live mode of `TRBrowserViewController` (toolbar: box icon, Undo, Redo, Done; the script runs in WebKit's isolated `defaultClient` world; ask before following a link or leaving with words selected; swipe-back gesture off in live mode); the script embedded as a Swift raw string.
- `www/js/data/browser.js` (`openLive`, `liveAvailable`), `www/js/data/importer.js` (`probeUrl`), `www/js/screens/liveimport.js` (new), `www/js/screens/import.js` (URL sheet wiring; the sheet's old "open in the in-app browser and box the recipe" button now opens the live page when available).
- Tests: `tests/livesel.test.mjs`, `tests/liveimport.test.mjs`, `tools/e2e-livepage.cjs`, `tools/e2e-liveurl.cjs`, fixture `tests/fixtures/live-recipe.html`.

Behaviour implemented, mapped to the specification:
- Box tool (box icon): drag sizes the box; words inside highlight immediately in the guessed category's colour; releasing ends the tool; one drag = one box; the page edge auto-scrolls while dragging a box.
- After release a floating picker shows the guessed category first (confident guesses by text signals; otherwise the default sequence Title → Notes → Time → Ingredients → Steps, continuing after the previous box's category). Swipe the label (left = next, right = previous) or use the arrows; it loops both ways; the label and the box's words use the category's fixed colour (Title green, Notes purple, Time blue, Ingredients tomato-orange, Steps gold). Tapping the label accepts it.
- The latest box's category is the active category. With no tool engaged, vertical drags scroll the page; a horizontal drag to the right adds the touched words (same line the drag started on) in the active category, to the left removes them.
- The newest box wins where boxes overlap; changing an older box's category does not take words back from a newer box or a swipe (ownership is tracked per word).
- Undo/redo: every box, category change and swipe is one step; undo walks back to the start and redo forward to the latest.
- Category assignments are keyed to stable word identities; the colour layer is in page coordinates so it moves with the page.

## Decisions and tradeoffs
- **Live word bounds are exposed**: injected JS can read the real page's text nodes and positions, so no still-capture fallback exists in the live path. If the live browser is unavailable the old link import runs; that is the existing behaviour, not a silent substitute.
- **Initial active category** before any box is Title (first in the sequence).
- **A box counts a word when the word's centre is inside it.**
- **Colour alone must not carry the meaning**: the picker names the category in text; the page overlay uses colour plus an underline stripe. A pattern/letter badge per category is not added (open question below).
- **JSON-LD only** counts as "usable recipe data" for step 2; microdata or heuristic extraction go to the live page. Say so if microdata should count.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `npm test` (all JS tests, incl. 18 new) | Node 22, this container | 257 pass / 0 fail / 1 skipped (the skip is the real-page benchmark, which needs a corpus); CI run also 258 tests, 0 fail | local run + iOS build check log |
| `node tools/e2e-livepage.cjs` (real Chromium, mobile viewport, touch via CDP) | this container | all checks pass: box highlight while sizing, tool ends on release, guess shown first, picker loops both ways, swipe add/remove, newest box wins, undo/redo through the whole history, vertical finger drag scrolls, overlay stays on words after scroll, no page errors | local run |
| `node tools/e2e-liveurl.cjs` (the real Paste Recipe URL screen, fake native bridge) | this container | no-data page → live browser → Recipe Rescue with the right title/ingredients/directions/source URL; closing the browser leaves nothing waiting; JSON-LD page → existing structured flow, live browser not opened | local run |
| Existing `tools/e2e.cjs`, `e2e-import-bar.cjs`, `e2e-rescue.cjs`, `e2e-review.cjs` | this container | pass | local run |
| Swift compile of the patched `AppDelegate.swift` (live browser mode, `openLive`, embedded script) | macOS runner, `iOS build check` run 46576545049 on `24ffd2f` | `BUILD SUCCEEDED` (unsigned, iOS Simulator); JS tests in that run: 258 pass, 0 fail | `gh run view 46576545049 --log` |
| On a real iPhone, on real recipe sites | device | **not tested** | — |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | none yet (needs a device build) | | | | | |

## Problems and fixes
- Picker taps were swallowed because the picker captured the pointer; fixed (no capture; a stale "swallow next click" flag is cleared on each press).
- The colour layer is attached to `<html>` rather than `<body>`, so a positioned or margined body cannot shift highlights.

## Knowledge updates
- `docs/IOS.md` known-limits line about live browsing corrected. Pattern worth keeping: **web-page interaction code lives in a plain script (`tools/swift/livepage.js`) built from a pure module, so the same rules run in node, in Chromium and in WKWebView.**

## Outstanding work and approvals
- Known limits: words inside cross-origin iframes, canvas/images of text and shadow DOM are not selectable; text in fixed or sticky elements is left out; following a link restarts selection on the new page (the app asks first); the page's own touch handling (carousels, drag-sort, maps) can compete with horizontal swipes; pinch-zoom is off in live mode (`touch-action: pan-y`) so coordinates stay exact; very long pages are rescanned after layout changes (lazy images) and a heavy page may need a moment; the category guess is a heuristic and the picker is the remedy.
- Open question for the owner: should each category also carry a non-colour cue (letter or pattern) for colour-blind readers?
- Not done: Android (the live browser exists only in the iPhone app), a device test, tests on real recipe sites.
- Merge/release authorized: No
