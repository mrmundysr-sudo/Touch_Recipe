# Testing

## What runs where
| Layer | Tooling | Where it runs | Location |
|---|---|---|---|
| Rules and engines (quantity scaling, importer, grocery, categories, timer, planner, backup codec, converters) | JUnit | JVM | `app/src/test/.../core` |
| Persistence, backup/restore, import service (OCR with a fake engine, files, social captions, offline/blocked) | Robolectric + Room | JVM | `.../data/DataTest.kt` |
| Every page, navigation through every illustrated object, first-load glow, reduced motion, import → review → save, share intent flow, no-network retry, dynamic rows with undo and reorder, categories incl. the 50 limit, serving scaling, Cook Mode timer/steps/persistence/finish, planner, grocery generation/dedupe/purchased/clear, settings/themes | Robolectric + Compose UI test (real touch injection through the art layer) | JVM | `.../ui/FlowsTest.kt`, `ScreensSmokeTest.kt` |
| Touch-target audit, labels, orientation lock, permission list | JUnit/Robolectric | JVM | `.../ui/QualityTest.kt` (`ManifestTest`) |
| Small phone (320×568), tablet (800×1280), dark mode, 200 % font scale tours with “nothing leaves the screen” checks and screenshots | Robolectric native graphics | JVM | `.../ui/QualityTest.kt` |
| Real device smoke test (splash → hub → each hub object) | `connectedDebugAndroidTest` | emulator in CI | `app/src/androidTest` |

Run locally: `./gradlew :app:testDebugUnitTest` (set `ROBOLECTRIC_DEPS_DIR` to a folder holding the Robolectric `android-all-instrumented` jars on networks that block Maven downloads). Screenshots of every page at each size are written to `app/build/screens`.

Opt-in live import check on a machine with internet: `./gradlew :app:testDebugUnitTest -Dtr.live.urls=https://site/recipe1,https://site/recipe2` (prints method, confidence and counts per URL).

## Not covered by automated tests (do these on a device before release)
- Real camera capture, ML Kit recognition quality, PDF rendering (the JVM tests use a fake OCR engine and an invalid-PDF failure case).
- Android share sheet entry from a real browser/TikTok/Instagram, the notification permission dialog, alarm delivery with the screen off, vibration.
- Meal reminders on a phone: permission prompt, delivery with the screen off, after a restart, and tapping one with the app closed.
- Screen-reader walkthrough (TalkBack), hardware keyboard focus order, real IME behaviour with the art scrolling.
- Real-site import corpus (sandbox network was restricted; fixtures in `ImporterCorpusTest` stand in for common page shapes).
- ANR/crash monitoring over a long session, low-end device performance.

## iOS web shell (branch `claude/ios-testflight`)
`npm test` runs the Node ports of the engine, importer, data/backup and art-sync tests; `node tools/e2e.cjs` drives the UI in a phone-size browser; `.github/workflows/ios-check.yml` builds and launches the generated Xcode project on a macOS runner (unsigned). Real-device checks (camera/Vision quality, notification delivery, TestFlight install) remain manual.

## Importer benchmark and regression tests (2026-11)
| What | Where | Runs |
|---|---|---|
| One test per failure found in the import audit (partial data blocks, missing amounts, empty data, run-together lists, plain blog pages, multi-part recipes, page furniture, numbering gaps, cut-off steps, heading variants, two-column and table layouts, running headers and footers) | `core/ImportRepairTest.kt` (27 tests, synthetic pages) | every test run |
| Real-page benchmark: about 1,100 saved pages from about 650 sites (recipe-scrapers corpus, MIT, pinned commit `00b5297`) scored against maintained expected results, with floors that fail the build on regression | `core/RealPageBenchmarkTest.kt` | CI (corpus cloned at run time into `TR_CORPUS_DIR`); skipped when the variable is not set |
| PDF import through the Android service with PdfBox-Android: single column, two columns, amount/name table, 3 pages with browser header and footer, picture-only page | `data/DataTest.kt`, fixtures in `src/test/resources/fixtures/pdf` (generated for the tests, original content) | every test run |
| Two-column photo read column by column; low-confidence lines named; unplaced lines carried into notes | `data/DataTest.kt` | every test run |

Run the benchmark locally: clone `https://github.com/hhursev/recipe-scrapers`, check out the pinned commit, then `TR_CORPUS_DIR=/path/to/recipe-scrapers/tests/test_data ./gradlew :app:testDebugUnitTest --tests '*RealPageBenchmarkTest'`. The result line starts with `REAL-PAGE BENCHMARK`.

Measured 2026-11-11 (same pages, same scoring, before -> after): complete imports 83.6% -> 90.6%; major loss 12.6% -> 5.4%; major loss with no warning 3.5% -> 0.7%; pages with no ingredients 6.2% -> 1.4%; pages with no directions 7.4% -> 1.2%. These are saved pages: fetching live sites, real PDFs from the owner, camera recognition and handwriting are not covered and still need device testing.

## Functional update tests (2026-11-12)
`RescueTest`, `RecipeImagesTest` (pure Kotlin), `ImageImportTest` (Robolectric with real graphics), additions to `DataTest` and `FlowsTest`. See `docs/knowledge/reports/2026-11-12-functional-update.md` for what each covers. CI ends its log with `FAILED-TEST` lines and a `TEST-TOTALS` line. Device checks that no automated test replaces are in the Samsung checklist in that report.

## 1.6.0 (December 2026)

### On a computer
| What | Command | Notes |
|---|---|---|
| Android rules, data and pages | `./gradlew :app:testDebugUnitTest` | Compose's runtime 1.9.5 is used **for the tests only** (`testImplementation`): 1.8.2 loses about 6 percent of the changes that another thread reports (`ui/ChangesFromOtherThreadsTest.kt` provokes it). On a phone everything is reported from the main thread. |
| iPhone engine and data | `npm test` | |
| iPhone pages | `NODE_PATH=$(npm root -g) SHOTS=<folder> node tools/e2e*.cjs` (15 files, one at a time) | in a phone-sized Chromium; Chromium is no proof for WebKit, see the tour below |
| Android 8.0 and 9 | part of the first row (`data/OldPhonesTest.kt` repeats the data tests on both) | on these versions every backup, restore and safety copy of 1.5.1 fails |

New test classes worth knowing: `SafekeepingTest` (history, merging, restoring, interrupted work), `ShareTest`, `TimerAlarmTest`, `MealRemindersTest`, `PolishTest` (aisles, amounts), `KitchenNotesTest` (slip on the counter, holidays, still lifes), `PaperDetailsTest`, `BringingInTest`, `CookbookFlowsTest`, `DrawerTest`, `RegressionsTest` (faults that were in 1.5.1), `PagesShotsTest` (pictures of every page into `app/build/screens`); on the iPhone side `safekeeping`, `family`, `kitchen`, `paper`, `shopsay`, `awake`, `atwork`, `stepfit`, `import-fixes`.

**Shared examples.** Both apps are tested against the same files, so they cannot drift apart: `tests/fixtures/aisles.json` (473 groceries), `scaled.json` (amounts for other servings), `search.json`, `stills.json`, `counter.json` (the slip on the counter), `holidays.json` (336 dates), `web-recipe.html`, `backup/iphone.json`, `backup/odd.json`. `tests/paper.test.mjs` compares colours and icons with the Android sources, `tests/import-fixes.test.mjs` the words for a web address that does not work.

### On virtual phones
`tools/device/README.md` describes the walk: a script finds things on the screen, taps, types and swipes like a finger, and takes a picture of every page. `tools/device/run.txt` lists what to try and on which Android; pushing a change of that file to `claude-premium-polish` starts `.github/workflows/device-walk.yml` (22 virtual phones side by side, nothing is published).

| Area | What it proves |
|---|---|
| `upgrade` | 1.5.1 with 41 recipes, 36 pictures, plan, groceries, a running timer; this version installed over it; everything compared field by field, pictures by checksum |
| `android_backup` | the app is removed and brought back from Android's own backup |
| `restart`, `bell` | timers after the phone was switched off and on; how punctual the bell is with the app closed, and with the phone in deep sleep, without the exact-alarm permission |
| `engines` | the rules' and data tests run on the phone itself (regular expressions and SQLite differ from a computer's) and `RealPhoneTest` (text recognition, PDF, printing) |
| `websites` | real recipe pages, fetched by the app from the internet; several sites ask GitHub's computers to prove that a person is reading |
| `collection` … `drawer`, `sharing`, `printing`, `bringing_in` | every page, in light, dark, at 150 percent text, on tablets upright and sideways |

Lines worth looking for in a log: `ok`/`FAIL`, `ACCESS` (something that can be tapped but has no spoken name or is smaller than 44 dp; things half covered by a message slip or cut off at the edge of a sideways row are false alarms), `BELL`, `MEASURED`, `MEMORY`, `RESULT`.

### In the iPhone simulator
`gh workflow run ios-check.yml --ref <branch>` compiles the Swift and runs the tour (`www/js/tour.js`, `tools/iphone/tour.sh`): 10 checks and about 34 pictures.

### Still to be done by hand
Real camera pictures of real cards, voice control in a real kitchen, receiving a file over Messages and AirDrop, TalkBack and VoiceOver by somebody who uses them, a real printer, and a few weeks of ordinary use.
