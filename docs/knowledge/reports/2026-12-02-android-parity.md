# Work Report — 2026-12-02 — Android brought up to the iPhone app

**Status:** Awaiting device test. Compiled, unit-tested and built on GitHub Actions; nothing here is tested on an Android phone by me (speech especially needs a real phone).
**Repository / branch / commit:** `mrmundysr-sudo/Touch_Recipe` / `main`, no new branch / started from `7f1e092`
**Scope authorized by owner:** "Please bring our android up to the same as the ios as much parity as possible" and, after the plan, "approve all ... match [voice control off by default] ... complete all this work in a single pass".
**Related issue / PR:** none

## Baseline and knowledge reviewed
`CLAUDE.md`, `docs/DECISIONS.md` (DEC-020 rating), the iPhone sources for each ported feature (`engine/speakable.js`, `engine/voicecmd.js`, `screens/cookaudio.js`, `engine/recipeguess.js`, `engine/quantity.js`), and the Android app (Room v1, Compose, ML Kit, `Backup.kt`, `CookScreen.kt`).

## Changes made
| Area | What | Where (app/src/main/java/com/mundymorning/touchrecipe) |
|---|---|---|
| Star rating | `Recipe.rating` 0-5 (0 = none), Room version 2 with `ALTER TABLE ... ADD COLUMN rating INTEGER NOT NULL DEFAULT 0`, stars under the title (tap sets, same star clears, 48 dp targets), small stars on cards, **Top rated** sort chip, optional field in backups (old backups load as not rated) | `core/model/Models.kt`, `data/Db.kt`, `data/Repository.kt`, `core/search/RecipeSearch.kt`, `ui/components/Components.kt`, `ui/screens/{Detail,Collection,Review}Screen.kt` |
| Read aloud | Android `TextToSpeech`, started only when asked; Read aloud / Pause / Resume / Repeat; the word being read and time amounts are marked on the shown text; spoken-text cleanup ("½ cup" → "half a cup", "350°F" → "350 degrees Fahrenheit") with the highlight mapped back; voice chooser with preview (on-device voices only, best first, choice remembered) | `core/speech/{Speakable,CookAudio}.kt`, `data/AndroidSpeech.kt`, `ui/screens/CookAudioUi.kt`, `ui/screens/CookScreen.kt` |
| Voice control | Off until turned on. First use shows the explanation text, then the microphone permission. "Recipe" + next step / previous step / repeat that / repeat the step / stop. Same parser as iPhone (wake-word spellings, armed "Recipe" survives a new request, once-only commands, 1 s cool-down). Feedback line (listening / heard / accepted / not understood), 10-second restart while quiet, stall restart, phone's own voice filtered out of what it hears, headphone note, stops in the background | `core/speech/VoiceCommands.kt`, `core/speech/CookAudio.kt`, `data/AndroidSpeech.kt`, `AndroidManifest.xml` (RECORD_AUDIO, queries) |
| Picture imports | Phone furniture (status bar, page counters, reader bars) dropped before reading; a credit line under the title goes to Notes; a warning when a picture seems to hold several recipes; "I cup" / "l egg" read as 1 | `core/importer/PictureGuess.kt`, `core/importer/TextRecipeParser.kt`, `data/ImportService.kt`, `core/quantity/Quantity.kt` |
| CI | The APK artifact also carries `app/schemas` so the generated Room schema can be committed | `.github/workflows/android.yml` |

## Not ported (and why)
Apple Vision 4-read vote and tall-observation cutting (ML Kit is a different engine); in-app browser box capture and screen-recording import (iOS-only); spelling repair and the reading report; Personal Voice; echo cancellation (the phone's own voice is filtered out instead). Rating is not editable on the Android review screen and not part of a separate share file (Android has none; backups carry it).

## Limitations
- Android cannot pause speech: Pause stops, Resume continues from the word it was on.
- The recognizer ends each request after a pause and the next starts at once; some phones play a listening sound each time, and some phones' recognizers need the internet (the screen says "On this phone" or "May use Google's speech service").
- Voices that need the internet are never offered for reading.

## Tests and evidence
See the CI run linked in the hand-off message; test files: `RatingTest`, `SpeechTest`, `CookAudioTest`, `PictureGuessTest`.
