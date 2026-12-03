# Work Report — 2026-12-03 — Android "Pick the words" workspace

**Status:** Awaiting device test (built, unit-tested and UI-flow-tested on GitHub Actions; swipe and box feel not tested on a phone by me).
**Repository / branch / commit:** `mrmundysr-sudo/Touch_Recipe` / `main`, no new branch
**Scope authorized by owner:** "Android is missing the box and swipe to select category workspace from iPhone" then "1)" (phases 1 to 3, phase 4 later).
**Related issue / PR:** none

## What was built
| Part | Where (app/src/main/java/com/mundymorning/touchrecipe) |
|---|---|
| Words with positions from the text reader (ML Kit elements), reading order keeps them | `core/importer/LayoutReader.kt` (`WordBox`, `readingOrder`), `data/Ocr.kt` |
| Review model: document, actions (mark, box, category, clear page, remove page, move page, typed), `resolve` replays the list so undo/redo are a shorter or longer list, swipe and box hit-testing, kept words as category lines, text for the parser | `core/markup/Markup.kt` |
| The app's first guess: which lines are the recipe, a category per line, a guess per box, the five categories and their colours | `core/markup/MarkupGuess.kt` (reuses the picture first-guess rules) |
| Documents from pictures, PDF pages and pasted text (laid out as text pages) | `core/markup/MarkupDocs.kt` |
| The screen: pages drawn with the words coloured, swipe right/left on a line, Box tool with floating picker, tools, Make recipe / Use automatic reading | `ui/screens/MarkupScreen.kt` |
| Wiring: opens after a picture, PDF or pasted-text read; result goes to the normal review; Settings switch "Pick the words after reading..." | `ui/screens/ImportScreen.kt`, `ui/Root.kt`, `AppContainer.kt`, `data/Prefs.kt`, `ui/screens/UtilityScreens.kt` |

## Tests
`MarkupTest` (guess, text for the parser, swipe right/left, box and later category choice, clear/remove/move page, typed text, word boxes in column order), two UI flows in `FlowsTest` (pasted text opens the page and Make recipe reaches the review and saves; skipping uses the automatic reading). Android CI run 47171700764 green.

## Found on the way
Finishing popped the screen twice (back past the import to the hub); fixed.

## Limits
Paste Recipe URL word selection (phase 4), screen recording and page-joining are not built. PDFs read by their own text layer are read again from the rendered page for this screen.

## Follow-up (same day): the in-app browser and every input
| Part | Where |
|---|---|
| WebView screen with address bar, Box / Undo / Redo, "Use N words"; the shared page script is injected on every page load; messages come back through a JavaScript interface; only http/https pages open | `ui/screens/BrowserScreen.kt`, `app/src/main/assets/livepage.js` |
| The selected lines become a draft with the page address as its source; the automatic check's pictures are kept when the person stayed on that site | `core/markup/LiveSelection.kt` |
| Routing: link without recipe data, blocked site, saved HTML page, Browse tile, URL sheet button, "Open the page here" after a failed import | `ui/screens/ImportScreen.kt`, `AppContainer.kt`, `ui/Root.kt` |
| Tests | `LiveSelectionTest`, three `FlowsTest` flows (Browse tile, page without recipe data, blocked site), `tests/livesel.test.mjs` (Android copy of the script equals the bundle). Android CI run 47185848762 green |

Not built: the iPhone's box-and-photograph browser mode (replaced by live selection), screen recording import, the card photo of a handwritten recipe. The swipe, box and page-script behaviour inside a real WebView is untested on a phone.
