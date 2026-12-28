# Work Report — 2026-12-28 — Voice adding with several entries

**Status:** Awaiting review
**Repository / branch:** Touch_Recipe, `main`, from `74dc18d`.
**Scope authorized by owner:** a + button on the voice sheet, Android and iPhone (DEC-027).

## Changes made
- `www/js/engine/shop/voice.js`, `www/js/screens/grocery.js`.
- `shop/VoiceAdd.kt` (new Android sheet), `ShoppingActivity.kt`; version 1.5.1.

## Tests and evidence
- `npm test`: 349 passed. `tools/e2e-voice.cjs` (stand-in speech plugin) and `tools/e2e.cjs` passed.
- Android unit and Robolectric tests: 305 run, 0 failed, 2 skipped. `lintDebug`: 0 errors.

## Not verified
- No real microphone was used on either platform. Android recognition restarting after a pause, and any start sound it makes, are untested on a phone.

## Outstanding work and approvals
- Owner device testing. New TestFlight build authorized: No.
