"""fills the open places of the documents from values.json (written when the last runs are done)"""
import json,re,sys
V=json.load(open('__SCRATCH__/next/values.json')); R='/home/user/touch_recipe/'
G='https://github.com/mrmundysr-sudo/Touch_Recipe/actions/runs/'
ROUNDS,STEPS,CLOSED=json.load(open('__SCRATCH__/next/iphone-random.json'))      # from the rounds run here
run=lambda n: f"[{V[n]}]({G}{V[n]})"
def edit(f,pairs):
    s=open(R+f,encoding='utf8').read()
    for a,b in pairs:
        assert s.count(a)==1,(f,s.count(a),a[:120]); s=s.replace(a,b)
    open(R+f,'w',encoding='utf8').write(s)
pic=lambda n,alt: f"![{alt}](premium-polish/{n}.jpg)"
edit('docs/PREMIUM_POLISH.md',[
('The same recipes in both versions, photographed on the same virtual phone (Android 16). All recipes and names are invented.\n\n*(follows with the last test run: pictures)*',
f'''The same recipes in both versions, photographed on the same virtual phone (Android 16). 1.5.1 is on the left, 1.6.0 on the right. All recipes and names are invented.

| The kitchen | A recipe |
|---|---|
| {pic('kitchen','The kitchen in 1.5.1 and in 1.6.0')} | {pic('recipe','A recipe in 1.5.1 and in 1.6.0')} |
| **The Rolodex** | **Cooking** |
| {pic('recipes','The recipes in 1.5.1 and in 1.6.0')} | {pic('cooking','Cook Mode in 1.5.1 and in 1.6.0')} |
| **The grocery list** | **In the dark theme** |
| {pic('groceries','The grocery list in 1.5.1 and in 1.6.0')} | {pic('evening','A recipe in the dark theme in 1.5.1 and in 1.6.0')} |
| **The week** | **Cooking at Android's largest text** |
| {pic('planner','The meal plan in 1.5.1 and in 1.6.0')} | {pic('large-text','Cook Mode at the largest text in 1.5.1 and in 1.6.0')} |'''),
('*(follows with the last test run: measured)*',f'''| | 1.5.1 | 1.6.0 |
|---|---|---|
| From the tap on the icon to the finished kitchen | {V['hub_old']} s | {V['hub_new']} s |
| The same, once Android has optimized the app | {V['hubc_old']} s | {V['hubc_new']} s |
| Until the phone shows the first picture of the app | {V['first_old']} s | {V['first_new']} s |
| Until the painted title page is drawn | {V['splash_old']} s | {V['splash_new']} s |
| Memory with the kitchen open | {V['mem_old']} MB | {V['mem_new']} MB |
| Size of the app, for one kind of processor | {V['size_old']} MB | {V['size_new']} MB |

Middle values of {V['rounds']} starts of each version, taking turns, and of {V['rounds2']} for the second line.'''),
('*(follows with the last test run: tested)*',f'''All of this ran on the code this page describes, commit `{V['code']}`.

| What | Where | Result |
|---|---|---|
| Rules, data and every page of the Android app | GitHub's computer ([run]({G}{V['ci']})) | {V['android_tests']} tests, none failed |
| Everything that reads, scales and plans | virtual phones with Android 9 and 16 ([run]({G}{V['walk']})) | {V['engine_tests']} tests on each, none failed |
| The whole app, used the way a person does | {V['phones']} virtual phones and tablets with Android 9, 11, 13 and 16 (same run) | {V['walk_result']} |
| Random taps, as when a child has got hold of the phone | virtual phones with Android 9, 11 and 16 (same run); the Android app on GitHub's computer; the iPhone's pages in a browser | {V['random_events']} taps, swipes and keys on the virtual phones; {V['rt_steps']+V['rg_steps']:,} steps in the Android app and about {STEPS} on the iPhone's pages, with the app closed in the middle {V['rt_closed']+V['rg_closed']} and {CLOSED} times. No crash, and no recipe and no word of one was lost |
| Rules and data of the iPhone app | GitHub's Mac ([run]({G}{V['ios']})) | {V['node_tests']} tests, none failed |
| Pages of the iPhone app | a browser with the size of a phone | 20 checks, none failed |
| The iPhone app itself, built on that Mac | Apple's simulator (same run) | {V['tour']} |
| 1,125 real recipe pages, saved by an [open project](https://github.com/hhursev/recipe-scrapers) | both importers | {V['bench_android']} percent come in complete on Android, 90.2 on the iPhone, as many as in 1.5.1 |
| 904 real recipes, laid out as 29,832 pages by a script | "Pick the words" of both apps | the same answer for each of 1,479,905 lines |
| 72,629 texts with times, servings, steps and whole recipes | both apps | the same recipe from each |'''),
('*(follows with the last test run: upgrade)*',V['upgrade']),
('213 engine tests now run on the phones themselves',f"{V['engine_tests']} engine tests now run on the phones themselves"),
])
s=open(R+'docs/PREMIUM_POLISH.md',encoding='utf8').read(); s=s.replace('@@LARGE@@',V['large_row']); open(R+'docs/PREMIUM_POLISH.md','w',encoding='utf8').write(s)
f='docs/knowledge/reports/2026-12-31-premium-polish.md'
edit(f,[('@@CODE@@',f"`{V['code']}`"),('@@LARGE@@',V['large_known']),('@@STAT@@',V['stat']),('@@BOTH@@',V['both']),('199 engine tests run',f"{V['engine_tests']} engine tests run"),('@@TESTS@@',f'''All of it ran on one commit, `{V['code']}`. What came after it changes documents only.

| Check | Environment | Result | Evidence |
|---|---|---|---|
| Android: rules, data, pages | GitHub, Robolectric | {V['android_tests']} tests, 0 failed{V['android_skipped']} | {run('ci')} |
| Android: importer benchmark | {V['bench_pages']} saved pages of real recipe sites | {V['bench_line']} | same run |
| Android: builds, lint, first start on Android 14 | GitHub | {V['ci_rest']} | same run |
| Virtual phones and tablets | {V['phones']} trials, Android 9, 11, 13 and 16 | {V['walk_result']} | {run('walk')} |
| Random taps, swipes and keys | Android 9, 11 and 16, in the app as a family gets it and in the build for testing | {V['random_events']} events in 12 rounds: no crash, the app never hung, it started again each time. In the build for testing the recipes were read before and after: {V['random_words']} | same run |
| The same inside the app, with everything compared | GitHub, Robolectric | {V['rt_rounds']} rounds with {V['rt_steps']:,} steps through the recipes' pages and {V['rg_rounds']} with {V['rg_steps']:,} on the grocery list, one of each on a phone without any room. The app was closed in the middle {V['rt_closed']+V['rg_closed']} times, and {V['rt_compared']} lines of an open editor were looked for afterwards: no error, no empty page, everything as it was | {run('ci')} |
| The same on the iPhone's pages | Chromium in phone size, four sizes | {ROUNDS} rounds with about {STEPS} steps, the app closed in the middle {CLOSED} times and started again at the end of each round: no error, no empty page, everything as it was | `tools/random.cjs`, run here |
| Engine tests on phones | Android 9 and 16 | {V['engine_tests']} on each, 0 failed | same run |
| Update over 1.5.1 | Android 16 | {V['upgrade']} | same run |
| Moving from 1.5.1 with its own backup | Android 16 | {V['move']} | same run |
| Bell with the app closed, in deep sleep, behind another app | Android 13 and 16 | {V['bell']} | same run |
| Eight recipe websites by address | Android 16 | {V['websites']} | same run |
| iPhone: rules and data | Node 20 on GitHub's Mac, with the saved recipe pages and Pillow, so that none is skipped | {V['node_tests']} tests, 0 failed | {run('ios')} |
| iPhone: importer benchmark | 1,125 saved pages | 90.2 percent complete, exactly as 1.5.1 on the same pages | same run; also run here with both versions |
| iPhone: pages | Chromium in phone size | 20 of 20 checks | `tools/e2e*`, run here |
| iPhone: update from 1.5.1 | Apple's simulator, and Chromium | {V['ios_update']} | same run as the tour; `tools/e2e-update.cjs`, run here |
| iPhone: build and tour | Xcode, iPhone simulator | {V['tour']} | same run |
| iPhone: words of a PDF | the app's own Swift code on a Mac | 9 of 9 lines right in all four test files | [52972364184]({G}52972364184) |
| Both apps judge the same pages | 29,832 pages, 1,479,905 lines | no line differs | run here with a script |
| First guess on 904 real English recipes, laid out by a script | pasted, narrow and wide; with and without headings; with an author and an introduction | whole name right on 97.6 to 99.8 of 100, lines on 90.2 to 99.9 of 100 (without headings in a narrow column least) | run here with a script |
| From words to the finished recipe, nobody correcting anything | 900 real recipes, pasted and as rows of a picture in 14 ways; 888 whole web pages; each on 1.5.1 and on this branch | rows 44 to 49 above | run here with scripts |
| Both apps read the same out of words | 72,629 texts: times, servings, addresses, steps, whole recipes | no answer differs | run here with a script; a part of them in every test run (`reading.json`) |
| The file for the family | {V['apk_checked']} | {V['apk_result']} | {run('walk')} |'''),
])
edit('docs/BRANCH_STATUS.md',[('@@CODE@@',V['code']),('@@RUNS@@',f"Android CI {run('ci')}, {V['android_tests']} tests; {V['phones']} trials on virtual phones {run('walk')}; iPhone build, tests and simulator {run('ios')}. All passed.")])
edit('docs/TESTING.md',[('@@PHONES@@',str(V['phones']))])
edit('docs/knowledge/LESSONS_LEARNED.md',[('213 engine tests on virtual phones',f"{V['engine_tests']} engine tests on virtual phones")])
edit('docs/ANDROID_TEST_BUILD.md',[('| Bell | A timer with the app closed','| Random taps | Thousands of taps, swipes and keys wherever they fell, also while the phone was being turned. The app neither crashed nor hung and started again each time. No recipe was lost, and where the words of one had changed, the old ones were under Earlier versions |\n| Bell | A timer with the app closed'),('@@WALKURL@@',f"{G}{V['walk']}#artifacts"),('@@SIZE@@',V['apk_size']),('@@COMMIT@@',f"`{V['code']}`"),('@@SHA@@',f"`{V['apk_sha']}`"),('@@RUN@@',f"This is the [run]({G}{V['walk']}) with exactly this file and its twins for the virtual phones: {V['walk_result']}."),('213 tests of reading, scaling and planning',f"{V['engine_tests']} tests of reading, scaling and planning")])
f='docs/knowledge/TESTING_HISTORY.md'; s=open(R+f,encoding='utf8').read().rstrip('\n'); assert '2027-01-02' not in s
s+=f'''
| 2027-01-02 | `claude-premium-polish` @ `{V['code']}` | GitHub: Ubuntu with virtual phones (Android 9, 11, 13, 16), a Mac with Apple's simulator; browser checks in the working container | Android CI {run('ci')}; Device walk {run('walk')} with the full `tools/device/run.txt`; iOS build check {run('ios')}; 20 scripts `tools/e2e*` | Android {V['android_tests']} tests, 0 failed; {V['phones']} trials on virtual phones, {V['walk_result']}; iPhone {V['node_tests']} tests, 0 failed, {V['tour']} | No physical phone, no real camera, handwriting, voice, sound or printer; Chromium is no proof for WebKit; see "Not verified" in `docs/PREMIUM_POLISH.md` |
'''
open(R+f,'w',encoding='utf8').write(s); print('filled')
