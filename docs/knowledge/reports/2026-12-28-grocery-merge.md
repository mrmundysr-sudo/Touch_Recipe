# Work Report — 2026-12-28 — Combine Touch Grocery into Touch Recipe

**Status:** Awaiting review
**Repository / branch / commit:** Touch_Recipe, `claude/recipe-grocery-unified`, from `main` @ `b5c05ab`. Grocery source: Touch_Grocery `polish/design-and-fixes-0.3` @ `be13a67`.
**Scope authorized by owner:** new branch; combine both apps; the grocery app replaces the grocery list throughout; full creative control and a polish round (DEC-023).

## Changes made
- `shop/`: Touch Grocery's sources, tests and features. `RecipeShopping.kt` connects recipes and the planner; `ShopLook.kt` applies artwork, theme choice and safe areas.
- Removed `GroceryScreen`, the weekly list engine and its repository calls. Backup adds `shopping.json`. Version 1.3.0.
- Shared text can go to "Import to Touch Recipe" or "Add to Grocery List".

## Decisions and tradeoffs
- Grocery screens stay as Android Views in their own activities instead of being rewritten in Compose: the tested behaviour is kept.
- `CAMERA` declared for scanning, so recipe photo capture now asks for it too.

## Tests and evidence
| Check | Environment | Result |
|---|---|---|
| Unit and Robolectric tests | local | 282 run, 0 failed, 2 skipped |
| `lintDebug` | local | 0 errors (two false positives in `RescueScreen.kt` suppressed after the test build) |
| `assembleRelease` (R8) | local | builds |
| Launch, shopping screen, add an item | API 34 x86_64 emulator, no acceleration | works; no app crash (the emulator's system services were unstable) |
| GitHub Actions run 52247905107 | GitHub | **did not start**: account billing / spending limit |

Not exercised: instrumented tests, live camera, voice, store websites, a physical phone.

## Outstanding work and approvals
- iOS/web grocery list unchanged.
- Device testing by the owner.
- Merge/release authorized: No
