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
See the branch's CI run and the hand-off message. Unit and Robolectric tests run locally; live camera, voice, store websites and a physical phone were not exercised.

## Outstanding work and approvals
- iOS/web grocery list unchanged.
- Device testing by the owner.
- Merge/release authorized: No
