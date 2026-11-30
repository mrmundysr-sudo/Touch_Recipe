# 2026-11-30 Handwriting reading: recipe words, evened-out copy, original picture beside the lines

- Source: `main`. No AI and no cost: everything runs on the phone with Apple's own reader.
- Recipe word list (`trRecipeWords`) and shared settings (`trConfigure`) for both Vision requests in `tools/patch_ios.py`.
- New third reading `flat` (`trFlatten`): evens out lighting and fades pale ruled lines. Photos and PDF pages now read raw plus the better of CLAHE/flat (`readSecond`, `www/js/data/recording.js`, unit test `tests/readsecond.test.mjs`).
- Review & Save: "Show the picture I imported" keeps the kept original pinned above the lines (tap to enlarge) while correcting.
- Not tested on a device. Cursive stays rough: Apple's reader is built mainly for print. Next step: check with real handwritten cards (block letters, messy print, cursive).
- Earlier the same day: fixed the PDF-picture crash (pointer to array storage handed to a C callback), builds 104 to 105.

## Get help from your own assistant (2026-11-30, owner-approved)
- Scan sheet gets "Handwritten card? Get help from your own assistant" (`www/js/screens/assistant.js`): choose the card photo, copy the instructions (`ASSISTANT_PROMPT`), share the photo (`navigator.share` with the file) or open Gemini/ChatGPT/Grok/Claude on the web, paste the typed answer back.
- The answer goes through the normal blue-word review as text; the card photo is kept (`source.files`) and shown by "Show the picture I imported" on Review & Save.
- `tidyAssistantText` turns a ditto mark into the unit above; `[?]` marks stay visible and add a review warning.
- No AI in the app, no cost, nothing uploaded by the app. Tests: `tests/assistant.test.mjs`. Not tested on a device; the share sheet needs a real phone.
- Why: a handwritten cursive card read badly on Apple's reader; Gemini's typed answer was close (one missed digit in an amount), Grok's changed one amount. See the chat comparison of 2026-11-30.
