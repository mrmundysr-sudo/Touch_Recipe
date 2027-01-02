# Branch Status and Development Handoff

> Handoff guide only. Verify live GitHub state before acting.

## Work waiting for the owner — 2027-01-02: `claude-premium-polish`
- **Paused on 2027-01-02, not finished.** What is left and how to go on: [HANDOFF.md](HANDOFF.md). The places marked `@@` are filled after the final test round.
- Started from `main` @ `d0f9d5a` on 2026-12-30 with the owner's free hand for a polish pass (DEC-029). **Not merged, nothing released, no pull request.** `main` has not moved since, so a merge would be a fast-forward.
- Carries version 1.6.0 of both apps. The last commit that changes code is `@@CODE@@`; what comes after it changes documents only.
- Runs on that commit: @@RUNS@@
- What changed and why: [PREMIUM_POLISH.md](PREMIUM_POLISH.md). Decisions to look through: DEC-029 in [DECISIONS.md](DECISIONS.md). Evidence: [work report](knowledge/reports/2026-12-31-premium-polish.md).
- Trying it on an Android phone beside the regular app: [ANDROID_TEST_BUILD.md](ANDROID_TEST_BUILD.md). There is no iPhone test build of it; TestFlight needs the owner's go-ahead.
- `delivery/premium-preview-20261230` @ `54d30b9` built the preview of December 30 from `ddf9c65` of this branch (shown as 1.5.1, build 120) into a draft release only the owner sees. It holds nothing that is missing here except its own workflow file.
- Open pull requests on 2027-01-02: none.

## Published state — 2026-12-28
- Android 1.5.0 meal reminders and iOS parity: approved release candidate `d3a8cd88ca5bf8faf8fbdf444ce83c16042b7da6` is fully merged into `main` (fast-forward). Android CI 52330261753 passed on the exact candidate; prior iOS simulator check 52326429269 passed at `664cb21` and the remaining changes are parity documentation/utility copy. The two fully merged branches `claude/recipe-grocery-unified` and `claude/ios-live-page-selection` were deleted after verifying their full ancestry; no commit history or tags were removed.
- iOS TestFlight: build 117, marketing version 1.5.0, workflow run 52334640252 on main (`668c624`). Signed and uploaded successfully; 345 Node tests passed, one skipped. Apple validated build 117 and enabled internal TestFlight. Both existing Internal Testers and Family groups are assigned; Apple approved Family beta testing on 2026-12-29; build 117 is assigned to Family and external status verified IN_BETA_TESTING (1:30 AM ET). The existing app ID is `com.mundymorning.touchrecipe`. Physical iPhone testing remains required.
- Default branch `main` is now the source of truth for both platforms. The remaining entries below are historical handoff records only, not instructions to use obsolete branches.

- **Voice adding with + (2026-12-28, after build 117):** committed to `main`, Android 1.5.1. Not in TestFlight build 117; a new TestFlight build needs owner approval. See `docs/knowledge/reports/2026-12-28-voice-entries.md`.

## Historical handoff records
- **Major-update branch (current work): `ccr-c5e79198-7pqe4i`.** Created from the planning branch, then merged `claude/ios-testflight` @ `8018f84` (verified to contain every other branch and all test-build tags). Holds the importer repair stage.
- Android source before the update: `claude/gallant-knuth-8dfywe` @ `20a819b` (rollback point; last pre-update test build `devtest-recipe-42186752200-20a819b`).
- iOS source before the update: `claude/ios-testflight` @ `8018f84` (rollback point). The iOS app (`www/`) does not yet contain the importer repairs.
- Older lines, fully contained in the above: `claude/blissful-rubin-d0ni9m`, `claude/relaxed-faraday-ijecx2`, `planning/touch-recipe-product-discovery`.
- **iOS screen-recording import (2026-11-27):** branch `claude/ios-screen-recording-import` (from the iOS line). Swift compile verified on CI; not tested on a device. See its work report.
- **Screen-recording review rework (2026-11-28):** branch `ccr-screenrec-swipe-markup`, from `claude/ios-screen-recording-import` @ `ad3a485`. Scroll up/down, drag right = blue, drag left = plain, ✓ on the last page, no kept originals. Browser e2e and unit tests pass; not tested on a device. See `docs/knowledge/reports/2026-11-28-screenrec-swipe-markup.md`.
- **Screen-recording tools and stitch (2026-11-28):** branch `ccr-screenrec-tools-stitch`, from `ccr-screenrec-swipe-markup` @ `01e2c67`. Box tool, eraser, page delete, dimming of non-target pages, undo/redo of every action, text-based stitch with join chips. Unit tests and browser e2e pass; not tested on a device. See `docs/knowledge/reports/2026-11-28-screenrec-tools-stitch.md`.
- **Live page word selection (2026-12-01):** branch `claude/ios-live-page-selection`, from `main` @ `cf94f9b` (not from the ccr-* lines above; owner's choice, kept separate to test and then merge or drop). Paste Recipe URL: JSON-LD check, else live in-page word selection with categories. JS tests and browser e2e pass; Swift verified only by the macOS CI run; not tested on a device. See `docs/knowledge/reports/2026-12-01-live-page-word-selection.md`.
- **Categories on every import (2026-12-01):** committed directly to `main` after the owner merged `claude/ios-live-page-selection` (`35ce299`). JSON-LD links skip the review; every other import's review screen uses the box tool, category picker and category colours. See `docs/knowledge/reports/2026-12-01-categories-in-all-imports.md`.
- Open PRs: none at 2026-11-11. Check live GitHub.
- Current task: complete functional update (authorized 2026-11-12). Done on this branch: importer repair, recipe photographs and cropping, Recipe Rescue, unfinished recipes, kept originals, scrolling Recipe Detail / Cook Mode / Import Review / Grocery List. Not done: final artwork (template in `docs/art-template/2026-11/`), iOS parity.
- Rollback points on this branch: `69bcbdb` (importer repair only, CI run 43158027710 green, test build `devtest-recipe-43108667815-1f8c0c1`).
- Latest verified build and CI run: see `docs/knowledge/reports/2026-11-12-functional-update.md`.
- Last reviewed: 2026-11-12.

## Startup requirements
1. Confirm exact repository and default branch.
2. Read this file, CLAUDE.md, PRODUCT_VISION.md, DECISIONS.md, DEVELOPMENT_PLAN.md, VISUAL_ASSET_SPEC.md and relevant knowledge reports.
3. Enumerate live branches, open PRs, commits, workflow runs and artifacts; do not assume newest branch contains latest source.
4. Select a safe base and report its name and SHA before coding.
5. Never reset, force-push, delete branches or discard work.

## Completion requirements
Record development branch/HEAD SHA, base branch/SHA, PR, workflow/run result, artifact, actual tests, known limitations and next step. Do not merge, release or publish without explicit owner approval.

## 2026-11-13 iOS update
`ccr-c5e79198-7pqe4i` now carries the iOS functional update on top of the Android 1.2.0 work. `claude/ios-testflight` is untouched. See `docs/knowledge/reports/2026-11-13-ios-functional-update.md`.

## 2026-11-28 import markup for all imports
`ccr-import-markup-all` (off `ccr-screenrec-tools-stitch` @ c6dead4) brings the blue-word review to photos, PDFs, links, pasted text and handwriting. Not merged; nothing released. See `docs/knowledge/reports/2026-11-28-import-markup-all.md`.

## 2026-11-28 Rescue inline editing
`ccr-rescue-inline-edit` (off `ccr-import-markup-all` @ 156769b) adds tap-to-place-cursor editing and Enter-to-split in Recipe Rescue. Not merged; nothing released. See `docs/knowledge/reports/2026-11-28-rescue-inline-edit.md`. Note: CI for `ccr-import-markup-all` @ 156769b later passed on both iOS build check and Android CI (the earlier failure at ee6f4ca was the GitHub billing block).

## 2026-11-28 next update
`ccr-next-update` (off `ccr-rescue-inline-edit` @ 5a8e006) carries the Cook Mode fix, amount tidy-up, Review & Save page and the in-app iPhone browser. Not merged; nothing released. See `docs/knowledge/reports/2026-11-28-next-update.md`.


### Update 2026-11-29
`ccr-next-update` now also holds to-do items 5 to 7 (iOS/web) and Android parity work (see `docs/knowledge/reports/2026-11-28-next-update.md`, addendum). Still not merged or released. CI results are recorded in the report once verified.


## 2026-11-29 iOS PDF positional-reading repair
The PDF layout correction from `ccr-ios-pdf-layout-fix` is being integrated into the `ccr-next-update` baseline. It adds positioned PDF text pieces, layout-aware ordering, and plain-text fallback. Rescue zoom/pan is intentionally excluded. See `docs/knowledge/reports/2026-11-13-ios-pdf-layout.md` for the original limitations and verification status.

## 2026-12-01 Cook Mode read-aloud and voice control
Committed directly to `main` (started from `94de08c`). Optional read-aloud with word highlighting, time amounts marked, and an off-by-default microphone toggle with a "Recipe" wake word, iOS only. Not tested on a device. See `docs/knowledge/reports/2026-12-01-cook-mode-read-aloud-voice.md`.

## 2026-12-01 Cook Mode voice fix
Follow-up on `main` (from `42316d2`): wake word survives recognition restarts, tolerant command matching, on-screen voice feedback, native recognizer errors surfaced, voice chooser with previews. Not tested on a device. See the follow-up section of `docs/knowledge/reports/2026-12-01-cook-mode-read-aloud-voice.md`.

## 2026-12-02 Cook Mode voice stall fix
On `main` (from `bf65bd1`): command parser positions by audio time, recognition restarts after each command and when a transcript gets long, stall watchdog, repeat-command cooldown. Not tested on a device. See the second follow-up in `docs/knowledge/reports/2026-12-01-cook-mode-read-aloud-voice.md`.

## 2026-12-02 Picture reading accuracy (diagnostics)
On `main` (from `73e98fa`): reading report in the review screen, words never silently dropped, macOS reader probe workflow (`ocr-probe.yml`, manual). Cause of the wrong ingredient words not yet known. See `docs/knowledge/reports/2026-12-02-picture-reading-accuracy.md`.

## 2026-12-02 The next-update list (items 8-17)
On `main` (from `0109f2d`): star rating with Top rated sort, collection sort fix, pinned bars, picture first-guess improvements, voice carry-overs. Not tested on a device. See `docs/knowledge/reports/2026-12-02-next-update.md`.
