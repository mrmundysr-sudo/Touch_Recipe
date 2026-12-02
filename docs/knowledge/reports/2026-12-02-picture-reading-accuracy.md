# Work Report — 2026-12-02 — Picture reading accuracy: diagnostics and a macOS reader probe

**Status:** In progress. Diagnostics built; the cause is NOT yet known and no behaviour fix has been made. Nothing tested on a device.
**Repository / branch / commit:** `mrmundysr-sudo/touch_recipe` / `main` (no new branch) / starting commit `73e98fa`
**Scope authorized by owner:** (1) reading details for each picture, (2) a macOS reader test, (3) stop silent drops and a fix aimed at what they show. Android untouched.

## What the owner saw
Scan a Recipe > choose a picture > boxes and categories > Recipe Rescue, on a clean screenshot of a PDF cookbook page (lobster tails recipe).
- Attempt 1 (screenshot made on an Android phone, sent with Touch Share): "4 lobster tails" came out "1 lobster tails"; "4 tablespoons melted unsalted butter" came out "2 tablespons mope unsated butter"; "2 tablespoons chopped garlic" was missing. Nothing was circled for checking. The six steps were exact.
- Attempt 2 (PDF emailed to the iPhone, screenshot made on the iPhone): "4 lobster tails" correct; the butter and garlic lines were joined into one ingredient reading "tablespoons melted unsalted butte tablespoons chopped garlic" (both quantities and the last letter of "butter" missing). The six steps were exact again.

## What was ruled out (evidence)
| Suspect | Evidence |
|---|---|
| Transfer between phones (Touch Share) | Attempt 2 did not use it. Reading the Touch Share repository: files are streamed or zipped store-only, no image decoding or re-encoding; a test asserts received bytes equal sent bytes. |
| Blur or compression of the picture | The long step lines (same font and size) were read perfectly both times. |
| Parsing and tidying after reading | The correct words, run through the app's own parser, gave the right recipe: 6 ingredients, 6 steps, prep 15, cook 8, servings 2 (checked with a throw-away script). |
| Boxing and text assembly after reading | The correct words at the real line positions of the page, run through the same boxing, category and assembly code, kept every ingredient line and number, including a box over only the four ingredient lines (throw-away script). |
| Saving the picture | The native save writes the received bytes unchanged. |

## What is left
Apple's own reading of the picture (plain, contrast-enhanced and evened-out copies), the choice between the reads (by Apple's confidence score, which is not the same as being right), and the way words are listed for the review. Errors differ between attempts and are confined to the stacked ingredient lines that start with a quantity.

## Weaknesses found by reading the code
1. The native reader looked up each word's position with `try?`; a word whose lookup failed was silently left out of the word list, and the review is built from that list. (Fixed in this pass, see below.)
2. Where the two reads disagree, the winner is the one with the higher Apple confidence, and only a changed quantity is flagged; if both reads agree on a wrong number nothing is flagged.
3. No check compares the final line count or text against the picture.

## Changes made
- `tools/patch_ios.py`: new shared `trReadLines` (used by the picture reader). A word whose position cannot be measured is kept with an estimated box (`est`), never dropped; each line carries Apple's other candidate readings (`alts`); the read also returns the file size. `recognizeFile` uses it.
- `www/js/data/recording.js`: `normalizeRead` rebuilds the words of a line from its text when the reader returned fewer words than the text has (so a quantity cannot be missing from the review), and keeps `alts`, `est`, `bytes`.
- `www/js/engine/readreport.js` (new) and the review screen's **More** menu: **Share a reading report (for testing)**: the picture's pixel and file size, each line with the read that won, the other read, any flag, and the lines Apple was unsure of with the other readings it considered. It stays on the phone unless shared. The older raw-reads button remains (renamed).
- `.github/workflows/ocr-probe.yml` + `tools/ocr_probe/` (new): a manual macOS run that draws look-alike pages (original recipe text, same structure as the owner's page, iPhone screenshot size and a 70% size), builds a probe from the app's own reading code (cut out of `patch_ios.py`, so it cannot drift), reads each page with Apple's text recognition (plain, enhanced, evened-out) and prints, for each way of reading and for the merged result the app would use, which lines are exactly right and what the wrong ones came out as.
- Tests: `tests/readreport.test.mjs` (3).

## Tests and evidence
| Check | Environment | Result |
|---|---|---|
| `npm test` | Node | 202 tests; 195 pass; the same 7 importer tests fail here without `linkedom` (as on a clean checkout) |
| judge script on synthetic reads | Node | reports exact/near/wrong per read and merged (demo with one deliberately wrong enhanced line) |
| iOS build check (Swift compile of the changed reader) | macOS runner | see below |
| Reader probe | macOS runner | see below |
| Device | iPhone | not tested |

## Next
Run the probe; read what Apple returns for each variant and what the merge picks; then fix the cause and add the probe result as a regression check. Also ask the owner for a Share-a-reading-report from the lobster page on the phone.
