# 2026-11-30 Handwriting reading: recipe words, evened-out copy, original picture beside the lines

- Source: `main`. No AI and no cost: everything runs on the phone with Apple's own reader.
- Recipe word list (`trRecipeWords`) and shared settings (`trConfigure`) for both Vision requests in `tools/patch_ios.py`.
- New third reading `flat` (`trFlatten`): evens out lighting and fades pale ruled lines. Photos and PDF pages now read raw plus the better of CLAHE/flat (`readSecond`, `www/js/data/recording.js`, unit test `tests/readsecond.test.mjs`).
- Review & Save: "Show the picture I imported" keeps the kept original pinned above the lines (tap to enlarge) while correcting.
- Not tested on a device. Cursive stays rough: Apple's reader is built mainly for print. Next step: check with real handwritten cards (block letters, messy print, cursive).
- Earlier the same day: fixed the PDF-picture crash (pointer to array storage handed to a C callback), builds 104 to 105.
