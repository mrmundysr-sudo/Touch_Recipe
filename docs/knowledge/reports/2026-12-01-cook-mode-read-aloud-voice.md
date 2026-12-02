# Work Report — 2026-12-01 — Cook Mode read-aloud and optional voice control (iOS)

**Status:** Awaiting review (JavaScript, browser end-to-end with a fake native plugin, and the iOS compile check passed; **not tested on a device**: speech, microphone and recognition accuracy are unverified)
**Repository / branch / commit:** `mrmundysr-sudo/touch_recipe` / `main`, no new branch / starting commit `94de08c7496a045283ae051c313898fb979c44c7`; feature commit `3b863e5`
**Scope authorized by owner:** read the current direction aloud (play/pause, repeat, read on step change), highlight spoken words and time amounts, optional microphone toggle with first-use explanation, wake word "Recipe" with commands next step / repeat that / repeat the step / previous step / stop. iOS Cook Mode only; Android untouched; work on `main`.
**Related issue / PR:** none

## Baseline and knowledge reviewed
`CLAUDE.md`, `docs/BRANCH_STATUS.md`, `IOS.md`, `docs/IOS.md`, `www/js/screens/cook.js`, `tools/patch_ios.py`, `www/js/data/{native,notify,prefs}.js`, `tools/e2e-cook-layout.cjs`. Before this change the app had **no** speech, microphone or recognition code and no related permissions; Cook Mode had Previous / Next step, a step timer and the step list. The paste's Paprika screenshots were used only as behaviour references (Step n of N, read the highlighted step, highlighted time amounts, mic toggle).

## Changes made
- `www/js/engine/voicecmd.js` (new, pure): time-amount finder (`5 minutes`, `15-20 minutes`, `1 ½ hours`, `half an hour`), `segments()` (cuts a direction into pieces; joined they equal the original text), wake-word command reader.
- `www/js/data/speech.js` (new): `createReader` (native plugin; Web Speech fallback in a plain browser) and `createVoice` (native only).
- `www/js/screens/cookaudio.js` (new): state and flows (play/pause/repeat, read on step change, permission explanation, denied-permission route to Settings, listening state, interruption/background/error handling, teardown).
- `www/js/screens/cook.js`: play/pause, repeat and microphone buttons in the step card; listening indicator; time amounts styled in the step card and the All-steps list; spoken word and whole-step highlight; navigation returns `moved/same/finish` so both buttons and voice commands read the new step; audio is destroyed when the screen is left (also immediately on the next route event).
- `www/js/data/prefs.js`: `voiceIntroSeen`, `voiceEnabled` (both default false); `www/css/app.css`: styles only.
- `tools/patch_ios.py`: `NSMicrophoneUsageDescription`, `NSSpeechRecognitionUsageDescription`, `import Speech`, and the native plugin `TouchRecipeSpeechPlugin` (AVSpeechSynthesizer + SFSpeechRecognizer + AVAudioEngine), registered with the other plugins.
- Tests: `tests/voicecmd.test.mjs` (7), `tools/e2e-cook-audio.cjs` (new, 25 checks with a fake plugin).

## Behaviour
- Nothing speaks or listens when Cook Mode opens. Play reads the current step; tapping again pauses/resumes; Repeat reads it again.
- Reading mode: after Play, Repeat or any voice command, Next/Previous/jump read the step they land on. Moving always silences the old step first. "Recipe stop" (or leaving) ends reading mode, so buttons then move silently until Play is tapped again. Voice commands next/previous/repeat always read.
- Highlight: the whole step is tinted while it is being read, and the spoken word is highlighted from the native word-range events. If a voice reports no word ranges, only the step-level tint is shown. Time amounts are bold, blue and dotted-underlined at all times. The recipe text is never rewritten.
- Microphone: normal mic icon = on, struck-through mic = off. First tap (while iOS has not decided) shows the exact explanation text from the brief, Continue / Not now; Continue asks for microphone then speech-recognition permission; Not now changes nothing (and the explanation is shown again next tap, because nothing was ever granted). After the iOS prompt has been answered, the explanation is not shown again. If iOS has denied either permission, a dialog explains and offers **Open Settings**. If recognition is not available on-device for this language, a sentence is added to the explanation that Apple may process speech on its servers.
- The choice is remembered: voice control stays on for the next Cook Mode only if permission is still granted (an indicator shows it; it never prompts at that point). Turning the toggle off clears it.
- Listening indicator: "● Listening for “Recipe”" while the microphone is in use; "Voice control paused" when it is on but not listening (interruption, background). iOS also shows its own orange microphone dot.
- Microphone is released on: toggle off, leaving Cook Mode or opening another recipe, app to background (native and JS both stop it; it restarts on return if the toggle is still on), repeated recognizer failures (toggle turns off with a message), audio interruption (pauses, resumes automatically when iOS says to).

## Limitations (please read)
1. **Not a true wake-word system.** iOS has no public always-on wake-word API for third-party apps. Voice control runs `SFSpeechRecognizer` continuously while Cook Mode is open, toggle on, and app in the foreground, and the web layer looks for "Recipe" followed by a command in the running transcript. It will not work with the screen locked or the app in the background, uses more battery than normal, and may mishear "Recipe" in noise or with an accent (it only accepts the word "recipe"). A recognition request is restarted automatically when iOS ends it (silence or time limit), so there are brief gaps (~0.3 s).
2. **On-device vs network.** Text-to-speech is always on device. Speech recognition is forced on device when `supportsOnDeviceRecognition` is true for English (en-US); on devices/languages where it is not, Apple's speech servers receive the audio and this is stated in the explanation. Touch Recipe uses no other cloud service and stores no audio or transcripts. Recognition is English-only for now.
3. **Hearing itself.** While the phone reads aloud and listens at once, the session uses `playAndRecord` + `voiceChat` mode so the speaker is cancelled out of the microphone. Echo behaviour, speaker volume in this mode and the Bluetooth route are **untested on a device** and may need tuning.
4. Word highlighting depends on iOS reporting word ranges (`willSpeakRangeOfSpeechString`); some voices (for example some downloaded or Personal Voices) are known not to. Then only the step-level highlight is shown.
5. Command window: a "Recipe" not followed by a command within 6 seconds is dropped.

## Tests and evidence
| Check | Environment | Result | Evidence |
|---|---|---|---|
| `node --test tests/voicecmd.test.mjs` | Node, this container | 7 pass | local |
| `npm test` | Node, this container | 191 tests: 184 pass, 7 fail. The same 7 fail on a clean checkout of `94de08c` in this container (importer tests that need `linkedom`, not installed here); the 7 new tests pass | local |
| `tools/e2e-cook-audio.cjs` (new) | Chromium, fake plugin | 25 checks pass, 0 console errors | local |
| `tools/e2e-cook-layout.cjs`, `tools/e2e.cjs` | Chromium | pass | local |
| Swift compile with the new plugin | macOS runner, iOS build check run 46737570111 on `main` @ `3b863e5` | `BUILD SUCCEEDED` (unsigned, iOS Simulator); JS tests in that run 270 pass, 0 fail (the 7 local failures need `linkedom`, installed on the runner) | `gh run view 46737570111` |
| Speech, microphone, recognition accuracy, interruptions | iPhone | **not tested** | — |

## Owner punch list
| ID | Reproduction | Expected | Actual | Priority | Fix | Retest |
|---|---|---|---|---|---|---|
| — | none yet | | | | | |

## Problems and fixes
- Caught in own tests: a stale wake word could combine with a later "next step" in the same transcript; fixed by expiring it before matching.

## Knowledge updates
- Pattern: native plugins here are injected as Swift by `tools/patch_ios.py` and events use `notifyListeners`; the JS side is testable by injecting a fake `Capacitor.Plugins.TouchRecipeSpeech` (see `tools/e2e-cook-audio.cjs`).

## Outstanding work and approvals
- Device test needed first (reading, highlight sync, wake word in a noisy kitchen, interruption by a call/timer notification, route changes with AirPods).
- Merge/release authorized: committed to `main` as the owner approved; nothing released or published.

---

# Follow-up fix — 2026-12-01 — Voice commands not working, robotic voice (found on device)

**Status:** Awaiting device retest. JavaScript, browser end-to-end (fake plugin) and the iOS compile check; **speech recognition, the chosen voice, audio routing and command recognition are NOT verified on a device.**
**Starting commit:** `42316d268a084ec6888ccf883e9b097554d6e28d` on `main` (clean tree, no branch created). iOS Cook Mode only; Android and unrelated recipe behaviour untouched.

## What the owner saw
1. The read-aloud voice sounded robotic compared with Paprika.
2. After enabling the microphone and saying "Recipe" + a command (together, or as two phrases), nothing happened although the screen said "Listening for ‘Recipe’."

## Trace of the command path and the failure points found
Path: mic toggle → permissions → `SFSpeechRecognizer` availability → audio capture → `transcript` events → wake-word parser → command dispatch → step navigation / read aloud. Found by reading the code (not yet confirmed on the device, which is why diagnostics were added):
1. **Armed wake word lost on every recognition restart.** Native sends `listenState` each time it starts a new recognition request; the web layer called `parser.reset()` on it. iOS ends a request after a pause, so "Recipe … (pause) … next step" never matched. **Fixed**: the parser now has `newSession()`, which keeps an armed "Recipe" (and any command words after it) across a restart; the reset on `listenState` is gone. The window is 8 s.
2. **Silent failure loop.** Native treated error codes 1101, 203 and 216 as harmless and restarted forever without counting them. If on-device recognition could not run (Dictation off, language model missing) the UI still said "Listening" while nothing arrived. **Fixed**: only 1110 (no speech), 216 and 301 are benign; every other error is reported to the screen ("Recognizer: … (code)"), counted, and after two on-device failures the next request uses Apple's speech servers (the screen then shows "Apple's speech servers"); Dictation-off errors (201, 1101, 1107) stop voice control with a message pointing to Settings > General > Keyboard > Enable Dictation.
3. **Exact-word matching.** On-device recognisers often write "recipes", "receipe", "recipie", "receipt", "steps". **Fixed**: tolerant matching (edit distance ≤ 1 for the wake word plus aliases for the command words); a command still never runs without a recognised wake word.
4. **`taskHint = .confirmation`** biased recognition toward yes/no answers. **Removed**; punctuation off.
5. **Stale audio engine.** One `AVAudioEngine` was reused and its input format cached across audio-session and route changes. **Fixed**: a new engine per recognition request; route-change handler restarts the request.
6. **No visibility.** **Added** a feedback line (memory only, never stored or sent): status ("Heard “Recipe” — say a command…", "✓ Next step", "Didn’t understand “…”", "“Recipe” timed out"), "Heard: “last words”", a microphone level meter, whether recognition is on this iPhone or Apple's servers, and the last recognizer error. If the level meter never moves, audio capture is the problem; if it moves but "Heard" stays empty, recognition is; if "Heard" shows the words but nothing happens, the parser/dispatch is.
7. **Voice processing.** `.voiceChat` mode (chosen earlier for echo cancellation) runs playback through call-style processing, which makes speech sound thin and robotic while listening. **Changed** to the default mode; see limitations.

## Voice quality
- Native `listVoices` and voice selection: voices for the device language (else English), without novelty/legacy voices, ranked Premium > Enhanced > Standard, then device region, then a short list of well-liked names (Ava, Evan, Zoe, Samantha, Allison, Nicky, …). The best is used automatically; rate 0.48 (default is 0.5) for clearer instruction reading.
- **Voice** button next to the mic: lists the voices on this iPhone with quality, a **Preview** for each, "Automatic", and remembers the choice (`ttsVoice` preference). If no Enhanced/Premium voice is installed, it says how to download one (Settings > Accessibility > Spoken Content > Voices). Voices differ between devices; none is promised. No cloud speech and no voice cloning.

## Files changed
`tools/patch_ios.py` (Swift plugin), `www/js/engine/voicecmd.js`, `www/js/data/speech.js`, `www/js/data/prefs.js`, `www/js/screens/cookaudio.js`, `www/js/screens/cook.js`, `www/css/app.css`, `tests/voicecmd.test.mjs`, `tools/e2e-cook-audio.cjs`, this report.

## Tests and evidence
| Check | Environment | Result |
|---|---|---|
| `tests/voicecmd.test.mjs` (now 11: variants, punctuation, separate phrases, restart, revisions, expiry, feedback events) | Node | pass |
| `tools/e2e-cook-audio.cjs` (now 31 checks incl. separate phrases across a restart, mis-hearing, rejected command, feedback line, voice chooser/preview/remembered voice) | Chromium + fake plugin | pass |
| `npm test` | Node | 195 tests, 188 pass; the same 7 importer tests fail without `linkedom` as on a clean checkout |
| `tools/e2e-cook-layout.cjs` | Chromium | pass |
| Swift compile | macOS runner | see the CI row below |
| Recognition, voice, routing on iPhone | iPhone | **not tested** |

## Remaining limitations
- Still continuous recognition, **not** an iOS always-on wake-word API; foreground only, extra battery, English (en-US) only.
- The default audio mode means no acoustic echo cancellation: while the phone is reading, it may hear itself and mis-hear you. Saying "Recipe, stop" mid-sentence may need a louder voice or a closer phone. If that proves unreliable on the device, the option is voice-chat mode (better echo cancellation, worse playback quality) or pausing recognition while reading.
- Automatic fallback to Apple's speech servers after on-device recognition fails twice is a privacy-relevant default I chose; it is visible on screen and in the explanation text. Easy to remove if you prefer on-device only.

## Device retest steps (iPhone)
1. Install the new build. Settings > General > Keyboard: make sure **Enable Dictation** is on. Optional: Settings > Accessibility > Spoken Content > Voices > English: download an Enhanced or Premium voice (e.g. Ava, Zoe).
2. Open a recipe > Cook Mode. Tap **Voice**: pick a voice, tap **Preview** on a few, **Use this voice**; tap Play and compare with Paprika. Try Automatic.
3. Tap the mic (first time: explanation > Continue > allow Microphone and Speech Recognition). Expect "Listening for “Recipe”", the feedback line and the Mic meter.
4. Say anything: the meter should move and "Heard: …" should show your words. Note which of the three (meter, Heard, status) fails if nothing works, plus any "Recognizer: … (code)" line; "On this iPhone" vs "Apple's speech servers" should show.
5. Say, each as one phrase: "Recipe, next step", "Recipe, repeat that", "Recipe, previous step". Expect "✓ …" and the step to change and be read.
6. Say "Recipe" … pause 2–3 s … "next step". Expect "Heard “Recipe” — say a command…" then "✓ Next step". Wait 10 s after "Recipe" alone: expect "“Recipe” timed out".
7. Say "Recipe, dance": expect "Didn’t understand". Say "next step" without "Recipe": nothing happens.
8. While it reads, say "Recipe, stop". Try with the screen at normal volume and with AirPods.
9. Turn the mic off, leave Cook Mode, switch recipes and background the app: the orange mic dot must disappear each time; foregrounding should resume only if the toggle was on. Call/Siri interruption: "Voice control paused", then it resumes.
10. Report whether the Mic meter moved, what "Heard" showed, any Recognizer code, and whether step 8 (stop while reading) works.

---

# Follow-up 2 — 2026-12-02 — Voice commands stall until a touch (device report)

**Starting commit:** `bf65bd1` on `main` (clean; no branch). iOS Cook Mode only.
**Status:** Awaiting device retest. JavaScript unit tests, browser end-to-end (fake plugin) pass; Swift compile check passed (iOS build check run 46791997131 on `main` @ `b9fcf0d`: `BUILD SUCCEEDED`, unsigned iOS Simulator; JS tests in that run 278 pass, 0 fail). **Not tested on a device.**

## Report from the device
Voice commands were better, but sometimes stopped working while the screen kept listing what was said ("Heard: …" kept updating); pressing a button reset it. Recognition was therefore alive; the failure was in how heard words were turned into commands.

## Cause found (reproduced in a test, not yet on a device)
The parser remembered what it had already handled as a **word count** into the running transcript. iOS can trim words from the front of a long transcript or rewrite earlier words. After that, the remembered count pointed past the new words, so a new "Recipe, next step" was treated as already handled and ignored. A new recognition request starts counting from zero, which is why a touch seemed to reset it (pressing Next starts the voice, and starting playback can restart the microphone). The same mechanism can also re-run an old command when a partial result shrinks and regrows (the earlier "step 1 to step 5").

Reproduction: a 40-word transcript, 6 words trimmed from the front, then a new command → ignored (now fixed, tests in `tests/voicecmd.test.mjs`).

## Fix (three layers, so no single one has to be right)
1. **Position by audio time, not word count.** Native now sends each word's time in the audio (`segments`); the parser remembers the audio time of the last handled command word, which does not move when text is trimmed or rewritten. (When no timings are supplied it falls back to word numbers, as before.)
2. **Never let a transcript get stale.** Recognition is restarted (fresh request, empty transcript) right after every accepted command, and whenever the transcript grows beyond 40 words. It is never restarted while "Recipe" is waiting for its command; an armed "Recipe" is still carried over any restart.
3. **Watchdog.** The microphone reports its level four times a second; if those stop for 3.5 s while listening, recognition restarts (up to 3 tries) and the screen says so.
- A 1-second cooldown means one spoken command can never run twice in a row ("Ignored a repeat command").
- Feedback line now also shows "N commands · N words in this pass · N restarts", so the next device test shows whether the restarts are happening.
- New native method `restartListening`; `transcript` events carry `segments`.

## Files
`www/js/engine/voicecmd.js`, `www/js/screens/cookaudio.js`, `www/js/screens/cook.js`, `www/js/data/speech.js`, `tools/patch_ios.py`, `tests/voicecmd.test.mjs` (15 tests), `tools/e2e-cook-audio.cjs` (36 checks).

## Remaining limitations
- A restart leaves a gap of roughly 0.1–0.3 s with no recognition (after each command, and about every 40 words). A word spoken exactly then can be missed.
- While the phone reads aloud, its own voice is still picked up (no echo cancellation), which is why transcripts grow quickly and recognition restarts often during reading.
- Not verified that iOS supplies word timings in every case; if it does not, the word-number fallback (with the earlier weakness) applies, and the 40-word restart limits how far it can drift.

## Device retest
1. Install the new build, open Cook Mode, tap the mic. Note the line "0 commands · 0 words in this pass · 0 restarts".
2. Say "Recipe, next step", wait for it to finish reading, and again; repeat 10–15 times over a few minutes without touching the screen. Each should work; "commands" and "restarts" should count up together.
3. Talk for about a minute (or let a step read aloud twice), then give a command. It should still work.
4. If it ever stalls again, note the three numbers, the status line, the "Heard:" text and whether the Mic bar was moving, then touch Next and note whether it recovers.

---

# Follow-up 3 — 2026-12-02 — Echo cancellation experiment and 10-second gapless reset

**Starting commit:** `93163e472073793693d29ccf26968acf3ac6cdb2` on `main` (clean; no branch). iOS Cook Mode only.
**Status:** EXPERIMENTAL, awaiting device test. JavaScript unit tests and browser end-to-end (fake plugin) pass; Swift compile check passed (iOS build check run 46796973054 on `main` @ `23a706a`: `BUILD SUCCEEDED`, unsigned iOS Simulator; JS tests in that run 278 pass, 0 fail). **Echo cancellation, the voice quality through the new playback path, and the word highlight in this mode are all unverified on a device.**

## Owner request
Stop the app hearing its own voice; try playing the voice through the app's own audio engine so iOS can cancel it from the microphone; make the recognition reset every 10 seconds without a gap.

## What changed
- **One shared audio engine while listening** (native, `tools/patch_ios.py`). The microphone tap and the playback now live in one `AVAudioEngine` that keeps running; recognition requests are swapped on it (a new request starts hearing before the old one is closed). That is what makes resets gapless: there is never a moment without a listener. (Before, every restart rebuilt the engine, leaving a gap of about 0.1–0.3 s.)
- **Echo-cancelled playback (experimental, on by default, switchable).** While voice control is on and echo cancellation is enabled, the voice is rendered to audio buffers (`AVSpeechSynthesizer.write`) and played through that same engine, which has voice processing enabled on its input, so iOS can subtract the phone's own voice from the microphone. With voice control off, or the setting off, reading uses the normal system playback (best sound quality).
  - Word highlight in this mode: synthesis runs ahead of playback, so each spoken word is stamped with how much audio existed when it came up and shown when playback reaches that point (approximate; if iOS reports no word positions the whole step is highlighted, as before).
  - Safety: if no audio arrives within 2.5 s the app falls back to normal playback and says so; a crash guard (two flags in app storage) switches echo cancellation off by itself if a previous attempt did not finish, and says so on screen. Re-enabling it in Voice settings retries.
- **Voice settings** (the **Voice** button): new switch "Cancel echo while listening (experimental)". Changing it while voice control is on restarts voice control.
- **10-second reset** (`cookaudio.js`): every 10 s recognition is swapped for a fresh request. It waits for a quiet moment (nothing said for 1 s), and goes ahead anyway after 20 s of continuous sound; it never happens while "Recipe" is waiting for its command. Also kept: reset after each command, after 40 words, on a stalled microphone.
- Feedback line now shows "echo cancel on/off" next to the recognition mode.

## Tests
| Check | Environment | Result |
|---|---|---|
| `tests/voicecmd.test.mjs` | Node | 15 pass |
| `tools/e2e-cook-audio.cjs` (now 42 checks: periodic reset when quiet, deferred while talking, never while armed, echo setting restarts voice control with the right options) | Chromium + fake plugin | pass |
| `npm test` / `e2e-cook-layout` | Node / Chromium | same 7 pre-existing importer failures (need `linkedom`); layout pass |
| Swift compile | macOS runner | `BUILD SUCCEEDED` (run 46796973054) |
| Echo cancellation, voice quality, highlight sync, headphones/Bluetooth, interruptions | iPhone | **not tested** |

## Risks and what to look for on the device
- Voice processing can make the voice sound narrower or quieter, and may duck other audio (music). That is the cost being tested; compare with the switch off.
- Enabling voice processing or reconnecting audio nodes can fail on some audio routes (Swift cannot catch every audio-engine error), hence the crash guard and fallback.
- If iOS gives no word positions while writing audio buffers, highlighting falls back to the whole step.
- Pause/resume and the repeat button go through the player in this mode; check them.

## Device retest
1. Install, open Cook Mode, tap the mic. Feedback line should say "echo cancel on".
2. Tap Play and let a step read aloud on the speaker. Watch "Heard:" and the Mic bar: with echo cancellation working, the phone's own voice should mostly not appear in "Heard:". Then say "Recipe, stop" while it reads.
3. Compare the voice with Voice > echo switch off (it restarts voice control). Is it noticeably worse on? Is the word highlight still in step?
4. Try with AirPods and with the phone on a counter (different distances).
5. Let it idle for a minute: "restarts" should rise by about 6 per minute with no missed commands (say a command right after one).
6. If the app closes during any of this, reopen it: the feedback line/Voice settings should say echo cancellation was switched off.
