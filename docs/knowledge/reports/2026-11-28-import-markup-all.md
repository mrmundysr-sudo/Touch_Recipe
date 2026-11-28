# 2026-11-28 Blue-word review for every import

Branch `ccr-import-markup-all`, base `ccr-screenrec-tools-stitch` @ c6dead4. Not merged, not released.

## Decisions (owner)
Photos, PDF, link, pasted text and handwriting use the screen-recording review. Photo Review masks/labelled boxes are replaced on iPhone (parser places the text). Originals kept for photos, PDFs and links; recordings keep nothing. Page up/down added. Dish photo and cropping stay a separate step after markup. iPhone only; without the native bridge the old flows still run. All in one pass.

## Reuse check
Touch-Modules registry (`registry/components.json` @ 3f4e5ed) has `components: []`: nothing to reuse. Reused in this repo: `recstate.js` review model, `readmerge`/`recipeguess`, native `recognizeFile` (raw + CLAHE), `renderPdfPage`, `deleteFiles`, `ImportService` originals/cleaning/dish photo, Recipe Rescue handoff.

## What changed
- Swift (`tools/patch_ios.py`): one new method `saveImage` (writes a web-layer picture to the temporary folder so it can be read like a still). Not compilable locally; verified only by the iOS CI build.
- `data/pages.js`: photo and PDF page builders (each picture read twice), text pages for links/pasted text (laid out with measured word boxes), `plainDocument` (no line-matching between separate pages).
- `engine/recstate.js`: actions `movePage` and `typed`; `doc.noOverlap`.
- `screens/recording.js`: pluggable source (`build`, `finishDraft`), page pager, type-onto-page (More sheet and a prompt on pages with no readable text), originals/dish-photo/link handoff.
- `screens/markupsources.js`, `screens/import.js`: every import path opens the review when the bridge exists.
- `ImportService.fromMarkup`: parser places the blue text; links keep URL, name, times, servings, photo candidates; pictures/PDFs keep originals and look for the dish photo.

## Acceptance criteria and evidence
See the CI section below. Local: `node --test tests/*.test.mjs` = 114 pass, 6 fail (pre-existing: `linkedom` is not installed offline; same six files as before this branch). New `tests/importpages.test.mjs` = 20 pass. `tools/e2e-import-markup.py` (headless Chrome, mocked bridge) = 0 failed checks, 0 console errors across photos (pager, undo, repeat kept once, originals step, temp files deleted), handwriting (type-in, undo/redo), pasted text and PDF.

## Limitations
- Not run on a real iPhone: Vision reading quality, `saveImage`, PDF rendering speed and memory with many pages are unverified.
- PDFs are read from rendered page pictures (no text layer); at most 12 pages.
- Link pages show up to about 160 extra lines of page text as plain text; very long pages are cut.
- Android and browsers keep the earlier import flows for now.
- Photo Review remains in the code for those cases.
