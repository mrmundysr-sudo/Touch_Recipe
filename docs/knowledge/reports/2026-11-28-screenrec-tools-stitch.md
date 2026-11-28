# Work Report — 2026-11-28 — Screen-recording review: box, eraser, page delete, stitch

**Status:** Awaiting review (not tried on a real iPhone)
**Repository / branch / commit:** mrmundysr-sudo/Touch_Recipe / `ccr-screenrec-tools-stitch` / `fed06ff`, from `ccr-screenrec-swipe-markup` @ `01e2c67` (verified as the live head before starting)
**Scope authorized by owner:** 2026-11-28, "Go" after the plan and the three open questions were answered in chat (box tool locks scrolling and turns itself off; non-target pages dimmed; stitch rules).
**Related issue / PR:** none yet

## Baseline and knowledge reviewed
CLAUDE.md, BRANCH_STATUS, `docs/knowledge/reports/2026-11-28-screenrec-swipe-markup.md`, `engine/framejoin.js`, `engine/recstate.js`, `engine/recipeguess.js`, `screens/recording.js`, `textparser.js` (it already joins some wrapped lines later, in Recipe Rescue).

## Changes made
- **Header (`www/js/screens/recording.js`, `www/css/recording.css`):** title removed. Back, box tool, eraser, delete page on the left; Undo, Redo, More on the right (44 px targets, fits a 390 pt screen).
- **Box tool:** a toggle. While it is on the page does not scroll (`touch-action: none`, `overflow-y: hidden`, edge strip disabled) and one drag draws a dashed rectangle; the words whose centre is inside it, on the page where the drag started, turn blue live. On release the box is committed and the tool switches itself off. A tap-sized drag keeps the tool on.
- **Eraser / delete page:** act on the page with the most on screen (ties go to the one nearest the middle). Every other page is dimmed (`.rec-frame.dim`, opacity .62); with one page nothing is dimmed. Eraser clears that page's blue only (a join word stays blue on the neighbouring page). Delete is blocked on the last remaining page, shows a short toast, and is undone from the Undo button.
- **Undo/redo:** every action is one step: `mark`, `box`, `eraseFrame`, `deleteFrame`, `seam`. Marks and boxes are turned into word ids when they are made (`finalize`), so a later page delete cannot move them.
- **Page delete in the engine (`www/js/engine/recstate.js`):** the view is built from the pages that are left; pages that became neighbours are matched on the spot with the existing `findOverlap`.
- **Stitch (`recstate.js`):** the recipe is the blue words of each page in order. A word or sentence repeated at the end of one page's blue and the start of the next's is written once (case, punctuation and one misread letter in a word of four or more letters are ignored; amounts must match exactly; longest repeat first, up to 30 words). If the repeat covers part of a line, the rest of that line continues the line above. With no repeat, a next-page blue start in the middle of its line continues the line above; otherwise it is a new line. Only two neighbouring pages that both have blue words are stitched.
- **Join chips:** the cut between two pages says "Page N · repeated text kept once / line continues / new line" and a tap flips the decision (a second tap goes back to automatic).
- **Removed:** the "tap to choose the join word" step and the `anchor` action; the title; the gap chip styling. A stray blank line after a join word's line is fixed.
- **Not changed:** the native bridge, frame selection, the two reads, the guess, the geometric overlap that hides repeated lines, the (kept) green underline on a join word.

## Decisions and tradeoffs
- "Most prominent" = most visible height. On a phone showing one and a half pages this is clear; when several short pages are fully visible the one nearest the middle wins. The dimming shows the result.
- A single repeated word is merged (the owner's rule); a genuine new line that starts with the previous page's last word would be merged wrongly; the chip flips it.
- The eraser does not touch the neighbouring page's copy of a join word, so a join word can survive an erase.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `node --test tests/recording.test.mjs tests/recpipeline.test.mjs` | local node | 45 pass / 0 fail | new: new-info pages, mid-line continues, repeat of part of a line, repeated whole line, repeated sentence, fuzzy repeat and exact amounts, seam flips both ways, no stitch with an empty page, box (live words, page only, empty cases), eraser (one page, join word survives), page delete (neighbours joined, undo), finalize stability, undo/redo of all action kinds |
| `npm test` (whole suite) | local node | 94 pass / 6 fail | the 6 are the pre-existing `linkedom` failures (no network) |
| Browser e2e `tools/e2e-recording.py` | headless Chrome 390x844, mocked native bridge, synthetic pages | 0 failed checks, 0 console errors | header icons; target + dimming; join chip flip/undo; eraser one page + undo; page delete + undo/redo; box tool lock, live words, one box, tool off, scrolling back; swipe on boxed words; undo through swipe and box; ✓ and Rescue; no pictures kept. Screenshots in `/tmp/e2e-recording2` (not stored) |
| iOS build check | GitHub macOS runner, run 46186756389 on `fed06ff` | success | JS tests 171 pass / 0 fail (with `linkedom` installed); project generated, patched, built, launched |
| Android CI | run 46186756328 on `fed06ff` | success | Kotlin app untouched by this change; confirms nothing else broke |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | Real recording on iPhone: box, eraser, delete a page, undo/redo, check the join chips on a real overlap and a real mid-line split | As described above | **Not run** | High | Owner test | — |

## Problems and fixes
A blank line appeared after a join word's line (a line whose only blue word had already been written on the page above counted as "skipped"); fixed and covered by a test. The e2e assumed the middle page is the target, which is not true when several short pages are on screen; it now compares against the page with the most on screen.

## Knowledge updates
This report; DECISIONS row 2026-11-28 (second round); BRANCH_STATUS line.

## Outstanding work and approvals
- Real-device test: box drawing feel, target page choice, join chips on real recordings, single-word repeat merges.
- Not done: audio input and its circles, the first-time demo, Android, a stitch across a page that has no blue words.
- Merge/release authorized: No
