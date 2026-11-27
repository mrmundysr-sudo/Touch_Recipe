# Work Report — 2026-11-27 — iOS screen-recording import

**Status:** Awaiting review (not verified on a real iPhone)
**Repository / branch / commit:** mrmundysr-sudo/Touch_Recipe / `claude/ios-screen-recording-import` / see PR (first pushed commit `63aad62`)
**Scope authorized by owner:** iOS first; plan in the Claude Doc "Touch Recipe Design Spec (v2)"; owner asked for all milestones in one pass with full autonomy. Android later. No merge/release.
**Related issue / PR:** none yet

## Baseline and knowledge reviewed
CLAUDE.md, BRANCH_STATUS, IOS.md, DECISIONS, DEVELOPMENT_PLAN, COMPONENT_REGISTRY (Touch-Modules registry is empty, so nothing reusable), knowledge README, Grok iOS photo-mask notes. Stack kept: Capacitor 7, web UI in `www/`, Swift bridge injected by `tools/patch_ios.py`.

## Changes made
- Native (Swift, `patch_ios.py`): `TouchRecipeVideo` plugin — system video picker (no photo permission), still extraction with sharpness + scroll fingerprint, Apple Vision read in two variants (raw and CLAHE), temp-file deletion limited to the work dir.
- Engine (`www/js/engine/`): `readmerge` (two reads per line, higher confidence wins, quantity disagreements circled), `frameselect`, `framejoin` (stitch pages by overlap, neighbour vote on a slipped quantity), `recipeguess` (black-bubble first pass), `recstate` (swipe → blue/green/yellow, strikethrough, circles, undo/redo, assemble text).
- Data/screen: `data/recording.js` pipeline; `screens/recording.js` + `css/recording.css`; entry in the Import "scan" sheet; handoff to Recipe Rescue (with help notes for unjoined page gaps).
- Tests/tools: `tests/recording.test.mjs`, `tests/recpipeline.test.mjs`, `tools/e2e-recording.py`.

## Decisions and tradeoffs
- Both reads run on every chosen still; no CLAHE pre-test (owner decision); measure later.
- Kept pages are saved through the existing kept-originals mechanism so Rescue's Original tab works. This differs from the plan's "frames are temporary" wording — **needs owner confirmation**. The recording itself stays in Photos; the temp video copy and unchosen stills are deleted.
- Mid-swipe state lives in memory only; persistence starts once the draft reaches Rescue.
- Entry point is the Import scan sheet (Junk Drawer art has no free slot).

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `npm test` | local node | 81 pass / 6 fail | the 6 failures are pre-existing (`linkedom` missing, no network); all 32 new tests pass |
| Browser e2e `tools/e2e-recording.py` | headless Chrome, 390x844, mocked native bridge, synthetic pages | 0 failed checks, 0 console errors (28 checks) | swipe colours, restart green/yellow, tap keep/cut, undo/redo, accept-all blocked by circle, circle sheet, handoff to Rescue, temp files deleted |
| Swift compile | GitHub macOS runner, run 45958863102 | `BUILD SUCCEEDED` | job log; the job then failed only on "artifact storage quota has been hit" (account limit, not code) |
| Android CI | run 45958863011 | failed at "Upload test reports" step | same artifact-quota cause; later steps not independently confirmed |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | Real FB recipe recording on iPhone | Acceptance criteria 1–8 in the spec | **Not run** | High | Owner test | — |

## Problems and fixes
Overlap false-positive on near-identical lines (soft-mismatch rule); test ordering with the splash timer in the e2e; first-pass tests corrected for bubbled sign-off lines.

## Knowledge updates
This report. Lesson: the splash screen navigates to the hub ~1.6 s after boot and will override a route set earlier in any browser test.

## Outstanding work and approvals
- Real-device verification (smoothness at 60 fps, OCR accuracy on real recordings, Control Center recording flow). OCR evaluation needs real frames: use "More → Share how it read my recording" to export the reads bundle.
- Not done: audio second opinion, green wipe on messy photos, Android, scrolling backwards in a recording.
- The Swift code is compile-checked only; it has never run.
- Merge/release authorized: No
