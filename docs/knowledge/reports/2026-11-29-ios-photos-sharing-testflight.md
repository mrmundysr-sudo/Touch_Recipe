# Work Report — 2026-11-29 — iOS photos and recipe sharing

**Status:** Awaiting CI and TestFlight
**Repository / branch / commit:** `mrmundysr-sudo/Touch_Recipe`, baseline branch `ccr-c5e79198-7pqe4i`, base `f877c30042fd24aeeee14aa5e105c92c7b6f04a2`
**Scope authorized by owner:** Restore recipe-to-recipe sharing and ensure recipe imports choose a source photo when available, with a way to change it. Prepare an iOS TestFlight build. Keep Rescue zoom/pan out.
**Related issue / PR:** None

## Baseline and knowledge reviewed
- Verified `origin/HEAD` and the local baseline branch both pointed to `f877c30` before changes.
- Reviewed `docs/IOS.md`, `CLAUDE.md`, `docs/BRANCH_STATUS.md`, importer, import review/rescue, backup format, and the older photo and sharing implementations in Git history.
- The Touch-Modules registry had previously been checked and was empty.

## Changes made
- Restored the iOS `.touchrecipe` share file flow: select one or more recipes, share through the iOS system share sheet, preview a received file, choose how to handle duplicates, then add.
- Added native PDF embedded-image extraction through PDFKit/CoreGraphics. The importer ranks embedded images, avoids treating a rendered web-print page as a cover, and offers other candidates in Review and Rescue.
- Added automatic web-image candidate handling and source-image alternatives, while retaining the existing library/camera options.
- No Rescue zoom or pan implementation was copied into this baseline.

## Decisions and tradeoffs
- Plain text by itself has no image source, so it cannot auto-fill a photo; a user can add one manually.
- A PDF's rendered page is not automatically used as its cover, because banners/ads can be mistaken for the recipe photo. Embedded images are preferred; a scan is handled as a page image and its dish crop is offered for review.
- The `.touchrecipe` file uses the existing backup JSON and ZIP-with-photos structure. iOS sending and receiving are implemented here; Android app-to-app handling is a separate parity item and is not included in this TestFlight build.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `npm test` | Node 24 | Passed: 230 pass, 1 skipped, 0 failed | Local run after installing project dependencies. |
| `node tools/e2e-share.cjs` | Linux / Playwright | Blocked | Playwright Chromium download was rejected with HTTP 403 from the browser CDN. |
| iOS simulator compile | macOS CI | Pending | Not yet run for this commit. |
| TestFlight upload | Portfolio launcher | Pending | Not yet submitted. |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | — | — | — | — | — | — |

## Problems and fixes
- The first local test run lacked `linkedom`; `npm install` restored the declared dependencies. The full suite then passed.
- The local browser end-to-end check could not run because the Playwright browser CDN returned HTTP 403. CI uses its own configured macOS runner.

## Knowledge updates
- Recorded current test and delivery status here. No device behavior is claimed as verified.

## Outstanding work and approvals
- Wait for iOS build-check CI; fix any build failure before TestFlight submission.
- Submit through `Touch_Music_ID` → `Portfolio iOS TestFlight Launcher` using bundle ID `com.mundymorning.touchrecipe` and source branch `ccr-c5e79198-7pqe4i`.
- Verify source-photo selection and iOS-to-iOS share receipt on-device. The owner’s recipe PDF should be used for the iPhone check.
- Merge/release authorized: TestFlight submission is explicitly requested; App Store release is not requested.
