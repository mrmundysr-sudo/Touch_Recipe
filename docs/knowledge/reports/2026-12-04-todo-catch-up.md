# Work Report — 2026-12-04 — To-do catch-up in one pass

**Status:** Awaiting device test (browser end-to-end, JavaScript tests, Android CI and the iOS build check passed; nothing here is tested on a phone by me).
**Repository / branch / commit:** `mrmundysr-sudo/Touch_Recipe` / `main`, no new branch
**Scope authorized by owner:** "Yes and please catch everything on the to do list up too on a single pass update" (2026-12-04), after the question about choosing several photos on Android.

## Changes
| Item | What | Where |
|---|---|---|
| Android: several photos | "Choose photos" picks several pictures at once (up to 10); they are the pages of one recipe in the order chosen. The camera offers "Add another page" after each photo. Several picture files from the file picker work the same; a mix of other files asks for one at a time | `data/ImportService.kt` (`ImportInput.Images`), `ui/components/Sheets.kt`, `ui/screens/ImportScreen.kt` |
| To-do 1: iPhone Cook Mode split screen | Two equal halves under the title bar. Top: the step as large as it fits (44 down to 22 px at Normal text, scaled by the Text size setting), scrolling with a fade and a scroll bar only when it does not fit at the smallest size, the spoken word kept in view unless touched in the last 4 s; read-aloud, timer and Previous / Next pinned in this half; voice feedback is one line that expands on tap; compact controls on phones under 700 px tall. Bottom: the whole recipe (times, servings, every ingredient, every step, notes), scrolling on its own, following the current step unless scrolled in the last 4 s | `www/js/engine/stepfit.js`, `www/js/screens/cook.js`, `www/css/app.css` |
| To-do 2: "20 Mins" under the title | A description that is only a time is dropped (JSON-LD, microdata and meta tags), on both importers; a real page description is used instead when there is one | `www/js/engine/durations.js`, `webextract.js`; `core/importer/Durations.kt`, `WebRecipeExtractor.kt` |

## Tests and evidence
| Check | Result |
|---|---|
| `npm test` with linkedom installed (all JS tests, including the 7 that need it) | 325 pass, 0 fail |
| `tools/e2e-cook-layout.cjs` (rewritten for the split screen) at 390x844, 320x568, 430x932 | all checks pass: halves equal within 1 px, controls inside the top half, short step at the largest size that fits, longer steps shrink, a 200-word step stays at the smallest size and scrolls to its last line, Text size x1 / x1.2 / x1.4 scale both limits, the list scrolls alone and tapping a step jumps |
| `tools/e2e-cook-audio.cjs`, `e2e-pinned-bar.cjs`, `e2e.cjs` | pass |
| iOS build check 47277127429 | success |
| Android CI 47279098017 (unit + Robolectric, lint, debug and release APKs, emulator) | success |

## Notes
- A step of about 60 words does not fit without scrolling in the top half on a 390 x 844 phone (about 150 px of text area once the controls are pinned); it shows at the smallest size and scrolls. The owner's acceptance idea assumed more room; shorter steps (about 15 words) fit, and the choice is always the largest size that fits.
- The JS tests that need `linkedom` can be run locally with `npm i linkedom --no-save`.
- Not tested on a phone: the iPhone split screen (sizes, feel of the two scroll areas), the Android several-photo flow.
