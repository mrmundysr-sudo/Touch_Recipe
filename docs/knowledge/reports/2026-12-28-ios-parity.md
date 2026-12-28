# Work Report — 2026-12-28 — iPhone parity and polish

**Status:** Awaiting review
**Repository / branch / commit:** Touch_Recipe, `claude/recipe-grocery-unified`, from `4416929` (commits `ea8b316`, `8843ddf`, `664cb21`, then a text-and-documentation commit).
**Scope authorized by owner:** bring iOS to parity wherever possible, with a complete polish pass (DEC-026).

## Changes made
- Shopping engine, data model (database version 3 in IndexedDB) and `shopping.json` backup ported; the old iPhone grocery list is replaced and its items are carried over.
- New screens: shopping list, meal planner, scan and receipt review, coupons, store-page review, meal reminders.
- Swift (`tools/patch_ios.py`): barcode detection, positioned text for receipts, screen brightness, store mode in the in-app browser, camera and photo permission text.
- Feature-by-feature differences from Android: `docs/IOS.md`.
- Android app code is unchanged since `4416929` (1.5.0).

## Tests and evidence
- `npm test`: 346 passed on the macOS runner (run 52326429269).
- The 14 browser scripts `tools/e2e*.cjs`: passed locally; `tools/e2e.cjs` 49 checks, no console errors.
- Screenshots reviewed in the browser at 390×844 light and 320×568 dark with extra-large text.
- iOS build check run 52326429269 (commit `664cb21`): success; Swift compiled, simulator launched. Its screenshots showed the recipe, planner, shopping list and drawer pages; not the coupons screen.
- Android CI run 52323449954: success.
- The first iOS run (52323447638) was cancelled because GitHub assigned no macOS runner.

## Not verified
- Nothing was run on a physical iPhone. Camera, barcode and receipt reading, speech, notification delivery and tapping, brightness, the store browser and the calendar file are untested on a device.
- Simulator and browser checks do not exercise those native features.

## Outstanding work and approvals
- Owner device testing. TestFlight, merge or release authorized: No.
