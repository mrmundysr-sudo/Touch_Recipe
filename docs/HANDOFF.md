# Handoff: finishing Touch Recipe 1.6.0

> Paused on 2027-01-02 at the owner's request. Everything is on GitHub in the branch `claude-premium-polish`. Nothing is running, and nothing needed lies only on a computer.
>
> **To go on, tell Claude:** "Continue from docs/HANDOFF.md on the branch claude-premium-polish."
>
> Delete this file and `tools/handoff/` when the work is done, before any merge.

## Where it stands

- **Both apps are finished as far as known.** The last commit that changes the Android app is `4540e20`, the last one that changes the iPhone pages (`www/`) is `7c7a33d`. Later commits change tests and documents only.
- **No test APK has been handed over yet.** It comes out of the final round below. APKs of earlier rounds must **not** be handed over: everything up to `a9b7d82` lacks later repairs, and rounds before `1ec9881` was repaired could delete set-aside edits.
- **Not merged, nothing released, no pull request.** `main` is still `d0f9d5a` (1.5.1); a merge would be a fast-forward. Merging and releasing need the owner's yes.

## Left to do, in this order

1. **Run the repaired grocery test.** Android run 53342180139 on `4540e20`: 160 tests, 6 failed, all six rounds of `RandomGroceriesTest` with the same cause. `close()` sends the page to the background and rebuilds it there, and the test then looked for it without bringing it back to the front. The missing `moveToState(RESUMED)` was added when pausing and **has not been run**. So random taps have proven nothing about the grocery page yet. Run `android.yml` with `look_at` = `*RandomGroceriesTest` and repair what it finds, in the app or in the test.
2. **Shorten the suite.** Take the exploring rounds out (`onTheList11` to `13` in `RandomGroceriesTest`, rounds 15 to 18 in `RandomTapsTest`); keep 1, 2, 3 and 1, 2, 3, 4. The line of `RandomTapsTest` round 3 is missing in the log although the test passes: see why if it is quick. `values.py` needs three such lines.
3. **Final round, all on one commit.** Copy `tools/handoff/run-full2.txt` over `tools/device/run.txt` (36 trials; it holds only the three random ones now), commit, push. That push starts the device walk (about 42 minutes). At once start `android.yml` (without `look_at`) and `ios-check.yml` by hand on the same commit. Explain every failure from its log before repeating anything.
4. **Fill the documents** with the scripts (see below), then by hand: K-041 in `docs/knowledge/KNOWN_ISSUES.md` (memory figures and run id from the final `measure` trial) and the dates, for example "Until January 9" in `docs/ANDROID_TEST_BUILD.md`. Afterwards `grep -rnI "@@\|follows with" docs README.md` must find nothing except in this file. Commit without touching `run.txt`.
5. **Hand over the test APK.** Artifact `Touch-Recipe-Premium-Preview-1.6.0-build160` of the final walk, kept for 7 days. Check its sha256 against the build log, run `tools/device/contents.py` and `elf16.py`, then attach it in chat. Its storage host (`productionresultssaNN.blob.core.windows.net`, the number differs per run; read it from the redirect's `Location`) is blocked in Claude's container until the owner allows it. Without that the owner can download it from the run's page when signed in.
6. **Closing report** with repository, branch, commit, runs, validation, limitations and the questions below.

If `www/` changes again: `npm test`, `run_e2e.sh` and the random rounds (`tools/random.cjs`) have to be repeated, and `next/iphone-random.json` adjusted.

## Open places in the documents

`fill.py` fills all of them after the final round.

| Document | Open |
|---|---|
| `docs/ANDROID_TEST_BUILD.md` | WALKURL, SIZE, COMMIT, SHA, RUN, the number of tests |
| `docs/PREMIUM_POLISH.md` | LARGE and four passages "follows with the last test run" (pictures, measured, tested, upgrade) |
| `docs/knowledge/reports/2026-12-31-premium-polish.md` | CODE, LARGE, STAT, BOTH, TESTS |
| `docs/TESTING.md` | PHONES |
| `docs/BRANCH_STATUS.md` | CODE, RUNS |

The documents already describe random taps on the grocery page. That is true only once step 1 has passed.

## The helper scripts

They were written outside the repository and are kept in `tools/handoff/` for the restart. Put them into the new scratchpad:

```bash
S=/path/to/scratchpad; cp -a /home/user/touch_recipe/tools/handoff/. "$S"/ && grep -rlI __SCRATCH__ "$S" --include=*.py --include=*.sh | xargs sed -i "s#__SCRATCH__#$S#g"
```

| Script | What for |
|---|---|
| `watch.py <runs>` | says when jobs of GitHub runs end |
| `gather.py <run> <folder>` | all logs of a run |
| `next/collect.py <CI> <walk> <iOS> <commit>` | reads the folders `fw` (walk), `fc` (Android CI), `fi` (iPhone) and writes `next/found.json` |
| `next/values.py`, then `next/fill.py` | checks the figures and writes them into the documents |
| `pairs.py <pictures> docs/premium-polish` | the before-and-after pictures, from the job "compare on Android API 36" (take them out of its log with `tools/device/pictures.py read <log> <folder>`) |
| `elf16.py <apk>`, `links.py` | 16 KB pages; links in the documents (only the older `docs/SHARE_APP_TO_APP_PLAN.md` is known to be missing) |
| `run_e2e.sh` | all 20 browser checks, 2 to 5 minutes, ends with `ALL-DONE` |
| `syntax/both.sh`, `syntax/parse.sh` | look for Kotlin mistakes without Android. `both.sh` compares with `7cbe921`, which has to be laid out in `syntax/allold` the same way as `allnew` first; the first Gradle run needs the network |
| `groc/` | random changes to the grocery rules without Android |
| `reachall.sh <folder>` | every page and sheet of the iPhone app at four sizes. It and `tools/random.cjs` need a sample kitchen (`KITCHEN=`): any backup with a dozen invented recipes, cookbooks and pictures does; the last one was not kept |
| `samepics.py`, `largepics.py`, `sheet6.py` | compare pictures, put several on one sheet |

The picture scripts need a Python environment with `pillow`.

## Good to know

- A push that changes `tools/device/run.txt` or the walk's workflow file starts a device walk and cancels a running one. Starting `android.yml` or `ios-check.yml` cancels a running one of the same kind. Other pushes start nothing.
- Start by hand: `POST https://api.github.com/repos/mrmundysr-sudo/touch_recipe/actions/workflows/android.yml/dispatches` with `{"ref":"claude-premium-polish","inputs":{"look_at":"*RandomGroceriesTest"}}`; answer 204 means started. Android CI prints `FAILED-TEST`, `RANDOM-TAPS`, `TORN-WORD` and `TEST-TOTALS` at the end of `build-test`.
- Android cannot be compiled in Claude's container (`dl.google.com` is blocked). Only GitHub proves it.
- Every round signs its APK with another throw-away key. An older test build, also the preview of December 30, must be uninstalled first, after a backup.

## Evidence so far

| State | Run | Result |
|---|---|---|
| `4540e20` | Android 53342180139 (chosen tests) | 154 of 160 passed, among them all 8 of `FullPhoneTest`; the 6 failures are step 1. Seven printed rounds of `RandomTapsTest`: 2,100 steps, closed 70 times, 338 entries compared, nothing found |
| `4540e20` | grocery rules alone, in the container | 330,000 random changes, 52,795 taken back, nothing found |
| `7c7a33d` (`www/` unchanged since) | `npm test`, 20 browser checks, 21 random rounds | 464 tests, 0 failed, 1 skipped; all 20 passed; 5,571 steps, nothing found |
| `7c7a33d` | Android 53309798530 (chosen tests) | passed |
| `ae444e9` | device walk 53307199557 (three random trials, Android 9, 11, 16) | 30,000 events, no crash, no recipe changed |
| `721a4ba` | iPhone 53305638270 | everything passed except one check misled by Apple's hyphen ("Risot-to"); the check was corrected in `fb278bc` and has not run since |
| `a9b7d82` | device walk 53275106036, iPhone 53275106089 | 33 of 34 jobs, the one failure explained and repaired in `28cdda1`; iPhone passed. Last complete round |

The [work report](knowledge/reports/2026-12-31-premium-polish.md) has the rest.

## Left as it is on purpose

- "Start over" in the small story and memory sheets and removing a kitchen timer have no Undo. Short entries in open sheets and grocery forms live only in memory while they are being typed.
- An import that is still being read is cancelled when another one is shared. A memory's photo must be taken again if Android closes the app while the camera is open; its words are kept.
- On a full Android phone the quantity and home-count forms close although the app says it was not saved, a photo caption closed at that moment is lost (the app says so), and a phone too full to open the database at all is not handled.
- If a phone closes the app exactly between two writes, an unfinished recipe can be there twice, never lost.
- iPhone: a scan is kept only from "Make my recipe" on (K-052); long names in some lists are cut after three lines; old coupon pictures stay behind unseen after the large backup's "Replace".

## Questions for the owner at the end

1. **DEC-029, I1** needs an explicit yes: switching off the usage figures of Google's text recognition.
2. **Merge?** Advice: try the test build first.
3. **A fixed key for test builds?** Then a new one could be installed over an old one.
4. **An update for people who have 1.5.1?** It can lose data: a full phone ends the Android app at the first tap that must be stored, an iPhone loses changes silently when full, Recipe Rescue on the iPhone can lose corrections, and Cook Mode is unreadable on iPhones in dark mode. TestFlight needs the owner's go-ahead.
5. **Real devices.** Nothing was tried on a physical phone, with a real camera or with real handwriting, and reading pictures on a real 32-bit phone is untried (K-048). Whether the half-second rule against double taps suits everybody should be watched (K-050).
