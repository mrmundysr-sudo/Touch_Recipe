# Touch Recipe on iOS

The Android app (`app/`, Kotlin + Compose) and the iPhone app (**Capacitor**, `www/`) live in the same repository. Both platforms are now merged into `main` as of 2026-12-28; see `docs/BRANCH_STATUS.md`.

## Why a Capacitor web app
The studio's portfolio TestFlight launcher (`Touch_Music_ID` → `.github/workflows/portfolio-ios-testflight.yml`) builds Capacitor projects: it checks out a source repo and ref, runs `npm install`, `npm test`, `npx cap add ios`, `npx cap sync ios`, then `tools/patch_ios.py` if present, signs with the existing cloud-managed key, uploads to TestFlight and waits for Apple's processing. This repository follows that contract, exactly as Touch 7 Come 11 does. No signing workflow was created here and no credentials are stored here.

## Layout (repository root, so the launcher finds it)
| Path | What |
|---|---|
| `package.json`, `capacitor.config.json` | Capacitor 7 (CocoaPods → `App.xcworkspace`), bundle id `com.mundymorning.touchrecipe`, name "Touch Recipe" |
| `www/` | the whole app: plain HTML/CSS/ES modules, no bundler |
| `www/art/` | the same art + `manifest.json` the Android app ships (byte-identical, enforced by `tests/art-sync.test.mjs`) |
| `www/js/engine/` | pure logic ported from `app/.../core` (quantity, grocery, importers, categories, planner, timers, converter, search) |
| `www/js/data/` | repository (Room equivalent over IndexedDB), backup + ZIP, prefs, import service, notifications |
| `www/js/ui/`, `www/js/screens/` | art/touch engine, widgets, and every screen |
| `tools/patch_ios.py` | runs after `cap sync`: portrait iPhone, opaque icon, export compliance, launch screen, on-device text recognition bridge |
| `tests/` | `npm test` (Node): ports of the Android engine/importer/data tests + art sync |
| `.github/workflows/ios-check.yml` | unsigned simulator build check (no secrets, never uploads) |
| `tools/e2e.cjs`, `tools/serve.mjs` | developer tools: browser end-to-end check, dev server (`npm run serve`) |

The visual source is `touch_recipe_visual_assets.zip` (chunked in `.touch-uploads/`). `app/src/main/assets/art` is generated from it by `tools/build_assets.py`; `www/art` is a copy of that output.

## Parity with Android
Screens, rules, data and files match: Splash, Kitchen Hub (physical-object touch with cutout hit-testing, first-load illumination), Recipe Collection (search, sort, filters, favorites, category tabs), Recipe Detail (servings scaling, ingredient ticks, editors, photo, share, delete with undo), Cook Mode (wall-clock timer that survives leaving the screen, step list, finish), Import (link, paste/type, scan, PDF/file) → Review (warning badges, editors, categories, duplicate check) → Save, Meal Planner, the **open-parchment Grocery List** (bold category headings with their items in one scrolling panel; add, check, clear checked, grouping, collapse, row options, undo), and the Junk Drawer pages (Settings, Category Management, Themes, Help, Backup & Export, Timer & Tools, Print & Share).
Backups use the same ZIP/`data.json` format (`docs/BACKUP_FORMAT.md`): a backup made on Android restores on iOS and back.

### Deliberate differences (platform limits, none hidden)
- **No iOS Share-sheet entry** ("Import to Touch Recipe"). A Share Extension is a separate signed target; instead every import screen has "Paste from clipboard" and the Share-help sheet explains copy → paste.
- **Scan / PDF** use Apple Vision + PDFKit through a small native bridge (installed by `patch_ios.py`); recognition is on-device. In a desktop browser the bridge is absent and the app offers Paste or Type.
- **Timer alerts** use Capacitor Local Notifications (permission explained first, at the first timer start). Vibration uses Haptics.
- **Print** buttons open the iOS share sheet (it contains Print and Save to Files).
- **Keep screen on** uses the Screen Wake Lock API (iOS 16.4+).
- Text size uses the in-app setting (iOS Dynamic Type is not applied to the artwork pages).

## Delivering to TestFlight
The repository now has a main-only, manually dispatched **Touch Recipe TestFlight** workflow (`.github/workflows/recipe-testflight.yml`) using the established Apple signing setup, Capacitor generation and automatic provisioning. It uses the existing App Store Connect app `com.mundymorning.touchrecipe`. Select a standard GitHub-hosted macOS runner and supply a unique build number; do not incur paid runner minutes or change repository visibility without approval. The initial release-candidate dispatch is 1.5.0 / 117. The previous portfolio launcher remains historical. Family testing requires Apple's external beta approval and assignment to the existing Family group.

## Shopping, planner and reminders on iPhone (2026-12-28)
| Feature | iPhone |
|---|---|
| Shopping list: aisles, stores, prices, budget, staples, rescue, paste, share, backup | Same as Android |
| Meal planner: meals per day, week and month, menus, suggestions, leftovers, shop by day | Same as Android |
| Meal reminders | Same choices. iOS cannot read the plan when a notification fires, so the next 12 days (at most 60 notifications) are scheduled ahead and refreshed on every change and app open. If the app is not opened for 12 days, reminders stop until it is |
| Voice adding | Apple speech recognition, then the list is reviewed before adding |
| Barcode, label and receipt scanning | Camera or library picture read by Apple Vision; a barcode can also be typed |
| Coupons | Same wallet; brightness button raises the screen and puts it back |
| Store pages | In-app browser box capture, then a review form |
| Add to phone calendar | Saves an `.ics` event through the share sheet (Android opens the calendar app) |
| Print | Share sheet, then Print |
| Home-screen shortcuts, `shopping` intent | Android only |

## Verification
- `npm test` — Node tests (engine, data, backup, art sync).
- `node tools/e2e.cjs` — browser checks in a phone-size window, zero console errors. The camera, Vision, speech, notifications and brightness are not available there.
- `ios-check.yml` — unsigned macOS build: project generation, patching, compile for the iOS Simulator (including the Swift bridge), launch, and a CI-only tour of every screen.

## Parity with the Android functional update (2026-11): status

Ported to `www/` and verified by `npm test` (126 tests; the real-page benchmark runs in CI) and the browser end-to-end checks (`tools/e2e.cjs`, `tools/e2e-rescue.cjs`). The native Swift additions compile only on the macOS runner (`ios-check.yml`).

| Android piece | iOS status |
|---|---|
| Importer repair: PageScan, Reconcile, ImportValidator, ImageCandidates, repaired text parser | Ported 1:1 (`www/js/engine/`), same test cases, benchmark within ~0.4 points of Android |
| Recipe Rescue (select, send, replace, Smart Paste, Start Fresh, undo/redo, family questions) | Ported (`screens/rescue.js`); phone layout uses two tabs (Recipe / Original) |
| Unfinished recipes, kept originals, View the original, removal and orphan clean-up | Ported (`data/drafts.js`, IndexedDB v2 stores `drafts`, `originals`; `screens/unfinished.js`) |
| Straightening, brightness, dish-photo cut-out, manual crop | Ported with canvas (`data/imagetools.js`, `screens/crop.js`); drag four handles, or "Find the photo for me" |
| PDF first page as picture + dish photo | New native method `renderPdfPage` in `tools/patch_ios.py` (PDFKit) |
| Detail and Cook Mode as continuous scrolling pages | Done (`ui/page.js`, art slots `page_11`, `page_13`) |
| Grocery list, Import Review | **Not rebuilt.** Grocery already scrolls as one list inside its artwork panel; Review is a form. Both unchanged and working. |

### Known limits on iOS
- `LayoutReader` (column-aware reading order) is now fed for **PDFs** (2026-11-13): the native bridge sends each piece of text with its position, and the app reads them in layout order (`docs/knowledge/reports/2026-11-13-ios-pdf-layout.md`). Photos and scans are still read in Vision's order, so two-column cookbook scans may read in page order; Rescue's Original tab is the remedy.
- Live selection on a recipe page (Paste Recipe URL, branch `claude/ios-live-page-selection`) reads the page's own top-level text; words inside cross-origin frames, canvas or images of text cannot be selected, and following a link restarts the selection (see `docs/knowledge/reports/2026-12-01-live-page-word-selection.md`). Use Share/Copy and paste, or Paste or Type Recipe, for those.
- "Open the PDF" uses a blob link and may not open in the web view; the cleaned page picture is shown instead.
- Drafts and originals are not part of the backup ZIP yet (same as Android).
- Recipe Rescue is portrait (the app is portrait-only on iPhone).
- Swift changes were not compiled locally.
