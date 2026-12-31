# Touch Recipe

An illustrated, local-first recipe app for Android and iPhone from Mundy Morning Studios. Collect recipes from web links, the Share menu, photos, PDFs or pasted text; correct them in a quick review step; cook step by step with timers; plan the week and keep one shopping list with barcode and receipt scanning, store prices and coupons; make a family cookbook, print it and send recipes to each other. Everything is stored on the phone.

## Status
- `main` holds version 1.5.1.
- `claude-premium-polish` holds version 1.6.0 for both phones, the polish pass of December 2026: [what changed](docs/PREMIUM_POLISH.md), [evidence and limits](docs/knowledge/reports/2026-12-31-premium-polish.md), [the Android test build](docs/ANDROID_TEST_BUILD.md). **Not merged, not released;** the owner decides both.
- Branches, builds and what waits for the owner: [Branch status](docs/BRANCH_STATUS.md).

## Start here
1. [CLAUDE.md](CLAUDE.md) — working rules. 2. [Product Vision](docs/PRODUCT_VISION.md), [Decisions](docs/DECISIONS.md), [Development Plan](docs/DEVELOPMENT_PLAN.md).
3. [Art wiring](docs/ART_WIRING.md) · [Architecture](docs/ARCHITECTURE.md) · [Testing](docs/TESTING.md) · [Backup format](docs/BACKUP_FORMAT.md) · [Play listing notes](docs/store/PLAY_LISTING.md).

## Build and test
```bash
./gradlew :app:testDebugUnitTest          # rules, data and pages of the Android app (see docs/TESTING.md)
./gradlew :app:assembleDebug              # app/build/outputs/apk/debug/
./gradlew :app:assemblePreview            # the build for trying out: small and fast like a release, installs beside the real app as "Recipe Preview"
./gradlew :app:assembleRelease            # R8-minified; unsigned unless TR_KEYSTORE* variables are set
npm test                                  # rules and data of the iPhone app
```
Requires JDK 17, the Android SDK (platform 36) and Node 20 or later; the iPhone app is built on a Mac or by GitHub ([iOS](docs/IOS.md)). Regenerate artwork assets with `python3 tools/build_assets.py <extracted package>` (needs Pillow and psd-tools); `python3 tools/mapping_sheet.py` draws the touch-target overlay sheets in `docs/art-map/`.

## Layout
**Android:** `app/src/main/java/.../core` (pure Kotlin engines: model, quantity, importer, first guess, grocery, planner, categories, timer, backup, cookbook) · `data` (Room, repository, fetch, text recognition, backup, alarms) · `ui` (theme, art framework, components, screens) · `print` · `shop` · `app/src/main/assets/art` (wired artwork + manifest).
**iPhone:** `www/js/engine` (the same rules in JavaScript) · `www/js/data` · `www/js/screens` · `www/js/ui` · `www/css`; Capacitor puts it into an app, and `tools/patch_ios.py` adds the Swift parts.
**Both:** `tests` (the iPhone's tests and the examples both apps are tested against) · `tools` (artwork, browser checks, `device/` virtual Android phones, `iphone/` the simulator) · `docs`.
