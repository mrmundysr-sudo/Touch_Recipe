# Work Report — 2026-12-02 — The next-update to-do list (items 8-17)

**Status:** Awaiting device test (JavaScript, browser end-to-end and the iOS build check passed; nothing here is tested on an iPhone by me).
**Repository / branch / commit:** `mrmundysr-sudo/touch_recipe` / `main`, no new branch / started from `0109f2d`
**Scope authorized by owner:** "let's do an update now addressing the entire to do list" (2026-12-02), including the star rating decisions (Top rated sort chip, no Lowest rated chip, rating on collection cards, rating in shared files, iOS first). Android untouched.
**Related issue / PR:** none

## Baseline and knowledge reviewed
`CLAUDE.md`, `docs/knowledge/archive/2026-12-02-next-update-todo.md` (all items), `docs/BACKUP_FORMAT.md`, the earlier 2026-12-01 and 2026-12-02 reports. Items 1-7 were checked against `main` and are present (see the to-do file).

## Changes made
| Item | What | Where |
|---|---|---|
| 17 Star rating | `Recipe.rating` (1-5 or none), `starRating` under the title (tap sets, same star clears, any star changes, always selectable, 44 px, VoiceOver "3 stars, selected", shape not colour), small stars on collection cards when set, **Top rated** chip (5 down to 1, unrated last, ties newest first), kept by the editors, optional field in backups and shared files (older files restore as not rated; a shared copy starts with the sender's rating; replacing keeps the receiver's own rating if set) | `engine/models.js`, `data/repo.js`, `engine/search.js`, `ui/widgets.js`, `screens/detail.js`, `screens/collection.js`, `screens/review.js`, `data/backup.js`, `data/share.js`, `docs/BACKUP_FORMAT.md` |
| (found) Sort bug | The collection screen passed sort KEYS (`TITLE`) to a filter that compared sort LABELS ("Title A-Z"), so every sort except the default was silently ignored (the list stayed in storage order). Existing since the sort sheet was written; the filter now accepts both. Title A-Z, Quickest first, Favorites first and Oldest first now work | `engine/search.js` |
| 11 Pinned bars | A sticky button bar inside a scroll area with bottom padding let cards scroll through the strip below it. While a sticky bar is the last item the area drops its bottom padding and the bar carries its own, including the home-indicator inset (Recipe Rescue, Original tab) | `ui/page.js`, `css/app.css` |
| 9 Phone chrome | Status bar times and battery, reader and browser bars, page counters ("460 of 1,125"), URL bars are left out of the first guess (by wording and position; still selectable) | `engine/recipeguess.js` |
| 10 Several recipes | Recipe starts are found (title plus its details); the first recipe is the guess; a message says how many were found; the nutrition block is left out; a closing sentence that does not start with a cooking verb is kept as the last step | `engine/recipeguess.js`, `screens/recording.js` |
| 15 Credit line | A name line under the title ("Carmen & Bill Biddle", "by Anna Lee") comes with the recipe and lands in Notes | `engine/recipeguess.js` |
| 12 Voice | Spoken-text cleanup with the highlight mapped back to the shown text; the phone's own voice is dropped from what it hears (runs of 3+ words of the direction), so "Recipe, stop" still works while it reads; headphones/earbuds detected (no voice processing, normal voice quality); optional Personal Voice (iOS 17) in the Voice picker | `engine/speakable.js`, `screens/cookaudio.js`, `screens/cook.js`, `data/speech.js`, `tools/patch_ios.py` (Swift, `NSPersonalVoiceUsageDescription`) |
| 8, 13 | Picture reading closed out as built earlier today (vote, columns, spelling, 1/I); housekeeping done in the to-do file | docs |

## Decisions and tradeoffs
- A shared recipe's rating is a starting value for the receiver, who can change it any time. Replacing an existing recipe keeps the receiver's own rating.
- A Personal Voice is never chosen automatically; the person must pick it.
- A Bluetooth speaker looks like headphones to iOS, so only wired headphones and Bluetooth devices whose name says earphones/headset/buds/pods count as headphones.
- With several recipes in one picture only the first is coloured; the rest are left for the box tool.

## Tests and evidence
| Check | Environment | Result |
|---|---|---|
| `npm test` | Node | 240 tests; 233 pass; the same 7 importer tests fail without `linkedom` here (they pass on the macOS runner) |
| New unit tests | Node | `tests/rating.test.mjs` (9), `tests/guess-picture.test.mjs` (5), `tests/speakable.test.mjs` (4) |
| `tools/e2e-rating.cjs`, `tools/e2e-pinned-bar.cjs`, `tools/e2e-cook-audio.cjs` (now 49 checks) | Chromium, 390 px | pass (the pinned-bar check failed before the fix: the bar ended 24 px above the bottom) |
| `tools/e2e.cjs`, `e2e-rescue`, `e2e-rescue-edit`, `e2e-reviewcats`, `e2e-cook-layout`, `e2e-import-bar` | Chromium | pass |
| iOS build check (Swift compile of Personal Voice, headphones) | macOS runner | first run on `69ad839` FAILED to compile (a closure shorthand inside a nested closure in the Personal Voice list); fixed in `1b76d61`; run 46827372500 on `1b76d61`: `BUILD SUCCEEDED`, JS tests on the runner 319 pass, 0 fail |
| Device | iPhone | **not tested** |

## Limitations
- Sort by stars, card stars, and all other behaviour here are untested on a device. The home-indicator inset (item 11) can only be seen on an iPhone; Chromium has none, so the check there proves the bar reaches the edge and the CSS adds the inset.
- The spoken-text cleanup covers common cooking forms; anything it does not know is spoken as written.
- Headphone detection by name can miss unusual earbuds (they then get echo cancellation as before).
- Android has no star rating yet.

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | none yet | | | | | |
