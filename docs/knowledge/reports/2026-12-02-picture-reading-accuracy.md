# Work Report — 2026-12-02 — Picture reading accuracy: diagnostics and a macOS reader probe

**Status:** Awaiting device test. Diagnostics and a robustness fix (per-line vote over four reads) are built and measured on look-alike pages with Apple's real reader on a macOS runner. The exact cause of the owner's two bad imports is still NOT proven, and nothing is tested on a device.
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


## Update — what the macOS probe showed (runs on `main`; Reader probe workflow, Apple's real text recognition)
Pages drawn by `tools/ocr_probe/make_page.py` (original recipe text, the same structure as the owner's page; one page also uses the owner's six ingredient lines), each read the way the app reads them. Exact lines out of 14:
- **Apple's reader is unstable from one view of a picture to the next.** The same line comes back right on one view and with a letter or a leading quantity lost on another (examples seen: "Required peppe", "teaspoons chopped parsl" for "2 teaspoons chopped parsley", "easpoon orange lul" for "1 teaspoon orange juice", "ook the shrimp", whole lines missing). It reports confidence 1.00 on those wrong lines, and the alternative readings it lists are equally clipped, so confidence (what the app used to pick between reads) cannot catch it.
- **The worst damage came from the "evened-out" read** (used only for in-app-browser captures, not for pictures): lost leading quantities and missing lines. The plain and enhanced reads were mostly right (12 to 14 of 14 on the app's own prepared picture size).
- **The probe did not reproduce the owner's larger errors** ("4" read as "1", "mope unsated") on clean look-alike pages, including with the owner's exact ingredient lines. So the exact cause on the owner's pictures is still unproven; it may depend on the real renderer's text or something the look-alike does not capture.
- **No single remedy wins** (padding, enlarging, language correction off each fixed some pages and broke others), but **a majority vote over several reads** never did worse than the best single read.

Fix built: the picture is read four ways (as it is, contrast-enhanced, padded, enlarged and padded; the last two are mapped back to the original's coordinates), each line takes the text most reads agree on (a tie goes to the longer text), and a line two reads found that the first two missed is added. For a long PDF (more than four pages) only the first two reads are made, to keep the import quick. The probe ran the app's real vote on Apple's real output:

| Picture | Before | With the vote |
|---|---|---|
| dense page enlarged 1.5x | 13 | 14 |
| lobster block enlarged 1.5x | 12 | 14 |
| page at 70% | 11 | 13 |
| the app's own prepared picture | 12 | 13 |
| six other pictures | same | same (never worse) |

Left over in the probe: "fryer" read as "fiyer" by every read on my pages (a font quirk of the test pages), which a vote cannot fix; a vocabulary check would. Reading now takes roughly twice as long per picture (four reads instead of two) and uses more memory for the enlarged copy.

## Still to do
- Device test of the new build: redo the lobster import, then **More > Share a reading report** and send it.
- A vocabulary check for words that are not real words ("fiyer", "peppe").
- Keep the leading quantity: if a line's text starts a quantity in other reads, never accept a read without it unless most reads agree.
- Whatever the owner's reading report shows about the original pictures.


## Owner device results after the vote build (2026-12-02)
- **Lobster Tails (the page that failed twice):** imported with every ingredient and quantity right (6 of 6), all 6 steps right, title, servings 2, prep 15, cook 8. One run, so not proof of the cause (the reader is unstable); more runs asked for.
- **Applesauce Cake (Internet Archive scan, two ingredient columns):** 11 of 11 ingredients and both steps right except one line: "I teaspoon baking powder" for "1 teaspoon baking powder" (the scan's serif 1 looks like an I). Fixed in this pass by `fixMisreadOne` (a lone I, l or | at the start of a line before a unit or a fraction becomes 1; "I used two eggs", "Icing" and "Lemon juice" are untouched; tests in `tests/tidyamounts.test.mjs`). The two columns were read row by row (interleaved), now to-do item 14.


## Column order and spelling repair (2026-12-02, owner agreed to both)
- **Columns** (`www/js/engine/columns.js`, used when a picture is read): a block is recognised only when it is unmistakable (at least 3 consecutive rows with two lines of at least 6% width and a gap of at least 3.5%, left lines starting at the same x and right lines at the same x, no blank line between). The block is then read left column first, then right. A nutrition table with amounts and percentages, a centred title, a full-width paragraph and ordinary single-column text are left in place (tests with the Applesauce Cake layout and the lobster nutrition table).
- **Spelling repair** (`www/js/engine/spellfix.js`, native `spellCheck` in the video plugin using UITextChecker): the phone's dictionary says which words are not words and guesses; a guess is accepted only if it is an OCR-type slip (look-alike letter swap such as r/i, o/e, c/e; one letter lost at the start or end, e.g. "peppe" to "pepper"; merges such as rn/m, cl/d). If several guesses qualify, the one that also appears elsewhere on the same page (from any of the reads) wins; otherwise nothing changes. Real words are never changed, so a clipped real word ("butte") stays with the vote. The check never runs on words with digits or fewer than 4 letters. A failing dictionary changes nothing.
- The reading report now lists spelling repairs and whether columns were reordered.
- Tests: `tests/columns.test.mjs` (5), `tests/spellfix.test.mjs` (5), two end-to-end tests in `tests/voteread.test.mjs`. The dictionary behaviour on the phone (what UITextChecker actually guesses) is untested; the probe cannot run UITextChecker on the macOS runner.
