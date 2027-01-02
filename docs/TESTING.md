# Testing

## What runs where
| Layer | Tooling | Where it runs | Location |
|---|---|---|---|
| Rules and engines (quantity scaling, importer, grocery, categories, timer, planner, backup codec, converters) | JUnit | JVM | `app/src/test/.../core` |
| Persistence, backup/restore, import service (OCR with a fake engine, files, social captions, offline/blocked) | Robolectric + Room | JVM | `.../data/DataTest.kt` |
| Every page, navigation through every illustrated object, first-load glow, reduced motion, import → review → save, share intent flow, no-network retry, dynamic rows with undo and reorder, categories incl. the 50 limit, serving scaling, Cook Mode timer/steps/persistence/finish, planner, grocery generation/dedupe/purchased/clear, settings/themes | Robolectric + Compose UI test (real touch injection through the art layer) | JVM | `.../ui/FlowsTest.kt`, `ScreensSmokeTest.kt` |
| Touch-target audit, labels, orientation lock, permission list | JUnit/Robolectric | JVM | `.../ui/QualityTest.kt` (`ManifestTest`) |
| Small phone (320×568), tablet (800×1280), dark mode, 200 % font scale tours with screenshots (at 200 % also the seven pages behind the drawer); on every page nothing leaves the screen, no word is broken in the middle, and whatever can be pressed exists for a screen reader | Robolectric native graphics | JVM | `.../ui/QualityTest.kt` |
| Every page and every sheet drawn four times: on a phone by day and by night, in the largest letters Android has, and the ones used most on tablets; the grocery list and its sheets too. The pictures are for looking at; a word that is broken in the middle on any of them makes the test fail | Robolectric native graphics | JVM | `.../ui/PagesShotsTest.kt`, `.../shop/ShopShotsTest.kt` |
| Real device smoke test (splash → hub → each hub object) | `connectedDebugAndroidTest` | emulator in CI | `app/src/androidTest` |

Run locally: `./gradlew :app:testDebugUnitTest` (set `ROBOLECTRIC_DEPS_DIR` to a folder holding the Robolectric `android-all-instrumented` jars on networks that block Maven downloads; `android.yml` does the same, keeps the jars from run to run and lists their checksums). Screenshots of every page at each size are written to `app/build/screens`. Words that are broken in the middle on such a page, and texts that end in dots, are listed at the end of the log of `android.yml` (`TORN-WORD`, `CUT-WORDS`). To look at pages without downloading anything, start `android.yml` with `look_at` set to one or more patterns of test classes, for example `*PagesInLargeLettersTest *ShopInLargeLettersTest` (every page at Android's largest text): only these run, and their pictures go into the log, from which `tools/device/pictures.py read <log> <folder>` takes them out again.

Opt-in live import check on a machine with internet: `./gradlew :app:testDebugUnitTest -Dtr.live.urls=https://site/recipe1,https://site/recipe2` (prints method, confidence and counts per URL).

## Not covered by automated tests (do these on a device before release)
- Pictures from a real camera and real handwriting. (Printed pages, a photographed card and PDFs are read by the real text recognition on virtual phones since 1.6.0.)
- The share sheet of a real browser, TikTok or Instagram; vibration. (Handing over a picture, a PDF, a text and a link the way another app does it, and the bell with the screen dark, are tried on virtual phones since 1.6.0.)
- Meal reminders on a phone: permission prompt, delivery with the screen off, after a restart, and tapping one with the app closed.
- Screen-reader walkthrough (TalkBack, VoiceOver), hardware keyboard focus order.
- ANR/crash monitoring over a long session, low-end device performance.

## iPhone app
`npm test` runs the engine, importer, data, backup and art-sync tests; `tools/e2e*` drive the pages in a phone-size browser; `.github/workflows/ios-check.yml` builds the generated Xcode project on a macOS runner (unsigned), starts it in the simulator and goes through it. Real-device checks (camera/Vision quality, notification delivery, TestFlight install) remain manual. More in [IOS.md](IOS.md) and below.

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
| iPhone pages | `NODE_PATH=$(npm root -g) SHOTS=<folder> node tools/e2e….cjs`, `python3 tools/e2e-….py` (18 and 2 files, each by itself) | in a phone-sized Chromium; Chromium is no proof for WebKit, see the tour below. `tools/largetext.cjs` stands in for the text size in the iPhone's Settings |
| Update of the iPhone app | `NODE_PATH=$(npm root -g) node tools/e2e-update.cjs` (one of the files above) | takes 1.5.1 out of the history, fills it with its own code, lets this version open the same store and compares everything. `tools/iphone/update.sh` does the same in Apple's simulator, as a step of `ios-check.yml`. What is filled in and how it is judged stands in `tools/iphone/update.mjs`; whoever adds something a person can keep adds it there |
| Whether a finger can reach everything | `KITCHEN=… W=320 H=568 NODE_PATH=$(npm root -g) node tools/reach.cjs 1.2` | asks every control of every iPhone page and sheet, looks for words that are torn apart, and lists what a person should look at. A tool for looking, not a test; how to start it stands at its top |
| Random taps in the iPhone app | `KITCHEN=… NODE_PATH=$(npm root -g) node tools/random.cjs 60 1 2 3` | taps, types, scrolls and goes back at random, half of the time on pages where recipes are changed, and closes the app now and then in the middle of it. Nothing may throw an error and no page may be empty. Each time the app was closed, and after it has tidied up, everything has to be as it was: every recipe there or under Recently deleted, where its words have changed an earlier version has the old ones, and what was being written is still there. `AT=review` or `AT=rescue` keeps it in the editor or in Recipe Rescue, where most can be lost. A tool for looking, not a test |
| Random taps in the Android app | part of the first row (`ui/RandomTapsTest.kt`, `shop/RandomGroceriesTest.kt`) | the same for Android, with fixed rounds: everywhere, in the editor, in Recipe Rescue, on the grocery list with its sheets and forms, and on a phone without any room, where nothing may end the app and nothing may change. Another number in `round(…)` taps its way elsewhere. What it did last stands below each finding, and in a run with `look_at` the page as it was then is printed into the log |
| A phone without any room | part of the first row (`ui/FullPhoneTest.kt`, `data/SafekeepingTest.kt`; on the iPhone `atwork`, `drafts` and `safekeeping.test.mjs`, and `tools/e2e.cjs`, `e2e-review.cjs` and `e2e-rescue-edit.cjs`) | every write is refused with the words the database has for it, and then there is room again: what could not be stored is said, the app goes on, and words written in a sheet are still there |
| Android 8.0 and 9 | part of the first row (`data/OldPhonesTest.kt` repeats the data tests on both) | on these versions every backup and restore of 1.5.1 fails |

New test classes worth knowing: `SafekeepingTest` (history, merging, restoring, interrupted work), `ShareTest`, `TimerAlarmTest`, `MealRemindersTest`, `EditRowsTest`, `SortingTest` (the first guess, see below), `ReadingTest` (from words to the finished recipe; on the iPhone `reading.test.mjs`), `PolishTest` (aisles, amounts), `TappedTwiceTest` (two quick taps; on the iPhone `tools/e2e-twice.cjs`), `CropToolTest` (straightening a card on a narrow phone and in the largest letters; on the iPhone `tools/e2e-rescue.cjs` and `tools/e2e-small.cjs`, the smallest screens), `KitchenNotesTest` (slip on the counter, holidays, still lifes), `PaperDetailsTest` (among them: a wide word is drawn smaller, and nothing that people write gets too small to read), `BringingInTest`, `CookbookFlowsTest`, `DrawerTest`, `FirstLookTest` (one table of the database comes last, on purpose: until then no page may claim anything), `RegressionsTest` (faults that were in 1.5.1), `PagesShotsTest` (pictures of every page into `app/build/screens`); on the iPhone side `reviewcats` (the first guess), `safekeeping`, `family`, `kitchen`, `paper`, `shopsay`, `awake`, `atwork`, `stepfit`, `import-fixes`.

**Shared examples.** Both apps are tested against the same files, so they cannot drift apart: `tests/fixtures/aisles.json` (473 groceries), `scaled.json` (amounts for other servings), `lostline.json` (amounts that lost the line of their fraction, and such that only look so), `reading.json` (what is read out of words: times, servings, addresses, steps, whole recipes, names below the menu of a web page, and texts that never end), `search.json`, `stills.json`, `counter.json` (the slip on the counter), `holidays.json` (336 dates), `web-recipe.html`, `backup/iphone.json`, `backup/odd.json`, the backups that 1.5.1 itself wrote on both phones (`backup/android-1.5.1.zip` with `android-1.5.1-recipes.json`, `backup/iphone-1.5.1.zip`), and `sorting.json`. `tests/paper.test.mjs` compares colours and icons with the Android sources, `tests/import-fixes.test.mjs` the words for a web address that does not work.

**The first guess** ("Pick the words": which lines of a page are the recipe, and what each of them is) is judged on `sorting.json`: 24 invented recipes in many styles of writing and 26 names that sound like food, a time or a step. Both apps lay them out as pages: narrow and wide columns, with and without headings, as pictures and as pasted text; with an author, an introduction or notes; under a chapter title, a page number or the end of the recipe above; with the next recipe below, which can then be asked for. That makes 5,412 pages, and **every line of every page has to be right**. Whoever changes the rule changes it in `MarkupGuess.kt` and in `recipeguess.js`; the examples hold the two together.

### On virtual phones
`tools/device/README.md` describes the walk: a script finds things on the screen, taps, types and swipes like a finger, and takes a picture of every page. `tools/device/run.txt` lists what to try and on which Android, one virtual phone for each line (@@PHONES@@ at the end of this pass); pushing a change of that file to `claude-premium-polish` starts `.github/workflows/device-walk.yml`, which publishes nothing.

| Area | What it proves |
|---|---|
| `upgrade` | 1.5.1 with 41 recipes, 36 pictures, plan, groceries, a running timer; this version installed over it; everything compared field by field, pictures by checksum |
| `move` | 1.5.1 and this version side by side: 1.5.1 saves its backup through its own page, this version brings it in and saves one of its own; both files compared value by value and picture by picture |
| `compare` | the same kitchen in 1.5.1 and in this version, photographed page by page |
| `measure` | how long both versions take to open, and how much memory they use, taking turns on one phone |
| `android_backup` | the app is removed and brought back from Android's own backup |
| `restart`, `bell` | timers after the phone was switched off and on; how punctual the bell is with the app closed, and with the phone in deep sleep, without the exact-alarm permission |
| `engines` | the rules' tests run on the phone itself (its text patterns are not a computer's); `RealPhoneTest` (text recognition, PDF, printing) runs after `upgrade` |
| `scanning` | a photographed card, a PDF with two columns, a PDF that is only a picture, and a text with two recipes, handed over by another app and saved, with the build a family gets. Five lines of each page are compared word for word, and an amount that was read wrong has to be pointed out. `arm64` is the file for real phones, `x86` stands for 32 bits (the device readme says why not `arm32`) |
| `random` | thousands of taps, swipes and keys wherever they fall, with Android's own `monkey`, in the app as a family gets it and in the build for testing. It may neither crash nor hang and has to start again afterwards. In the build for testing the recipes are read before and after: no recipe and no word of one is lost |
| `websites` | real recipe pages, fetched by the app from the internet; several sites ask GitHub's computers to prove that a person is reading |
| `twice` | what is opened with two quick taps (a recipe, its menu, Settings, the planner, "Delete everything") is the same page as with one, and nothing on it has been touched; a tick and a kitchen timer stay as the first tap left them; an ingredient that is ticked and scrolled away in one go is ticked, and the page moves at once |
| `collection` … `drawer`, `sharing`, `printing`, `bringing_in` | every page, in light, dark, at 150 percent text, on tablets upright and sideways. `bringing_in` also looks at the app's browser while the page is still loading, lets another app share something while words are being picked, and lets Android close the app over what is not saved yet |
| `camera` | two photos with the camera app that Android's own test images bring along; it shows a test picture. Android closes the app while the camera is open, and the photo has to arrive all the same; both sides are kept with the recipe and go when they are taken away. Only on request, and not on Android 9, where the virtual camera breaks off as soon as it takes a picture |

Lines worth looking for in a log: `ok`/`FAIL`, `ACCESS` (something that can be tapped but has no spoken name or is smaller than 44 dp; things half covered by a message slip or cut off at the edge of a sideways row are false alarms), `BELL`, `MEASURED`, `MEMORY`, `RESULT`. After a `FAIL` the line `told:` lists everything a screen reader was told at that moment, and where it stood.

### In the iPhone simulator
`gh workflow run ios-check.yml --ref <branch>` compiles the Swift and runs the tour (`www/js/tour.js`, `tools/iphone/tour.sh`): 14 checks and 38 pictures. Then it starts the smallest iPhone that iOS still supports (375 points wide) and asks there, in the usual and in the largest letters, whether a word is torn on any page: 2 checks and 18 pictures.

### Still to be done by hand
Real camera pictures of real cards, voice control in a real kitchen, receiving a file over Messages and AirDrop, TalkBack and VoiceOver by somebody who uses them, a real printer, and a few weeks of ordinary use.
