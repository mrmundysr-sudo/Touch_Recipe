# Work Report — 2026-11-28 — Screen-recording review: swipe markup rework

**Status:** Awaiting review (not tried on a real iPhone)
**Repository / branch / commit:** mrmundysr-sudo/Touch_Recipe / `ccr-screenrec-swipe-markup` / `5787270` (code), from `claude/ios-screen-recording-import` @ `ad3a485`
**Scope authorized by owner:** 2026-11-28, after trying the 2026-11-27 build ("start fresh with this screen record from what is currently working and not working"). Plan and answers agreed in chat before any code. iOS web layer only; the native bridge, frame selection, the two reads and the guess were kept as they were.
**Related issue / PR:** none yet

## Baseline and knowledge reviewed
CLAUDE.md, BRANCH_STATUS, `docs/knowledge/reports/2026-11-27-ios-screen-recording-import.md`, DECISIONS. Verified live branches: `claude/ios-screen-recording-import` @ `ad3a485` was the newest line (pushed 2026-11-28, CI-only commit on top of `eace684`). Nothing merged to `main`; no open PRs were checked (GraphQL is blocked in this environment, the REST list was not run).

## What the owner liked and kept
The recording becomes stills; the app guesses which words belong to the recipe and shows them in blue.

## Changes made
- **Gestures (`www/js/screens/recording.js`, `www/css/recording.css`):** the page scrolls natively (`touch-action: pan-y`); a drag that is mostly horizontal is a mark. To the right turns the words it touches blue, to the left turns them plain. A drag only touches the line it started on. Axis is decided after 10 px (`AXIS_PX`, `AXIS_RATIO` at the top of the file are the dials for strictness). A mouse or pen drag that is mostly vertical scrolls by hand so the screen works in a desktop browser. No Markup button.
- **Rules (`www/js/engine/recstate.js`):** two looks only, blue (kept) and plain. The guess starts kept. Actions are now `mark` (add or remove) and `anchor`; `acceptAll`, `keepLine`, `cutLine` and the circle/flag review are gone from the review model. Removed words are plain, not struck through. `hitWords` is start-line only; `swipeMode` gives the direction.
- **Removed for this stage:** tap-a-line, circles and the "spots to confirm" block, yellow/green continuation, hold-to-widen, the first-time demo and its animation, the 2-finger scroll. The doubt about an amount is still recorded on the line (`line.flag`) for the audio stage to settle.
- **Check (✓):** only appears when the end of the last page is on screen; it accepts everything that is blue and makes the recipe. "Make my recipe" as a second button is gone.
- **Join word** where two pages meet stays automatic; it is underlined in green on both pages (never a colour of its own) and is kept or dropped like any word (both pages together).
- **Right-edge scroll strip** narrowed to 18 px and the page width reduced by 16 px, so words never sit under it and a drag that ends at the screen edge is still a mark.
- **Kept originals dropped for recordings:** `finish()` no longer saves the stills (`source.files` is empty); the temporary stills and the video copy are deleted as before. The "Check the Original tab" wording is gone from the missing-text note.
- **Hint:** the one-line toast on opening the screen now reads "Blue words become your recipe. Drag right to add words, left to remove them." (not the demo; owner may remove it).

## Decisions and tradeoffs
- Native scroll means the browser picks the axis from the first few pixels; the extra axis lock in the code only tunes strictness for mouse/pen and as a guard. Tuning on a real phone is expected.
- Two decisions this report records for the owner: the join word stays visible as an underline (the plan said "automatic"); the toast hint was kept.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `node --test tests/recording.test.mjs tests/recpipeline.test.mjs` | local node | 33 pass / 0 fail | rewritten cases: guess starts blue, drag right adds (also outside the guess), drag left removes (also owner-added words), quick drag skips nothing, start-line only, no start between lines, join word drops on both pages, no circles, drag JSON |
| `npm test` (whole suite) | local node | 82 pass / 6 fail | the 6 are the same pre-existing failures: `linkedom` missing, no network |
| Browser e2e `tools/e2e-recording.py` | headless Chrome 390x844, mocked native bridge, synthetic pages | 0 failed checks, 0 console errors | vertical drag scrolls and marks nothing; drag right/left; start-line-only drift; undo/redo; ✓ hidden until the last page; handoff to Rescue with no pictures kept; temp files deleted. Screenshots in `/tmp/e2e-recording` (not stored) |
| iOS build check | GitHub macOS runner, run 46174425386 on `5787270` | success | JS tests 159 pass / 0 fail (with `linkedom` installed); project generated, patched, built, launched |
| Android CI | run 46174425395 on `5787270` (24 min) | success | Kotlin app untouched by this change; confirms nothing else broke |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | Real recording on iPhone: scroll, drag right, drag left, ✓ | Scroll never marks; horizontal drag marks the touched words on its start line | **Not run** | High | Owner test | — |

## Problems and fixes
Two e2e checks failed first: the hint toast covered the first lines (the e2e now waits for it to fade), and the ✓ appeared as soon as the last page's top edge was visible, which on a short recording was at the very top. The ✓ now needs the end of the last page on screen.

## Knowledge updates
This report; DECISIONS row 2026-11-28; BRANCH_STATUS line. Lesson: with a native-scroll page the e2e must wait out any overlay toast before dragging at the top of the page.

## Outstanding work and approvals
- Real-device test (feel of the axis decision, smoothness, word-hit accuracy on real recordings).
- Not done: audio input and its circles, the demo, Android, scrolling backwards in a recording.
- Merge/release authorized: No
