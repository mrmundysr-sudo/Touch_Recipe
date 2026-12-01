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
