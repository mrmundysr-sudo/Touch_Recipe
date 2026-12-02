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
| Sharing | Same `.touchrecipe` file as the iPhone app (backup format with `kind: "share"`, photos included). Print & Share has "To another Touch Recipe user": **Send recipes** (checklist, one file through Android's share sheet) and **Open a shared recipe file**. Files opened from other apps (VIEW and SEND filters for `.touchrecipe`) open the same preview: new / already here, Skip / Keep both / Replace mine per duplicate and for all, Add, undo. Replace keeps the receiver's id, favorite and rating | `core/share/RecipeShare.kt`, `data/ShareImporter.kt`, `ui/screens/SharingUi.kt`, `ui/screens/UtilityScreens.kt`, `MainActivity.kt`, `AndroidManifest.xml` |
| Fix (found on device) | Opening a shared file did nothing: clearing the pending-file marker cancelled its own reading. Cards with tall photos were far taller than the rest: the photo no longer sets the card height | `ui/screens/SharingUi.kt`, `ui/screens/CollectionScreen.kt` |
| Cook Mode split screen (owner request, Android) | Two equal halves under the title bar. Top: the step as large as fits (44 down to 22 sp, scaled by Text size; `StepFit.largest`), scrolling with a fade and scroll bar only when it will not fit at 22, the spoken word kept in view unless touched in the last 4 s; read-aloud row (voice details collapse to one line, tap to expand), timer row and Previous / Next pinned in this half (measured first, so they cannot be pushed out). Bottom: the whole recipe (title, times and servings, tickable ingredients, numbered steps with the current one marked, tap to jump, notes), scrolling on its own and following the current step unless scrolled in the last 4 s. Small phones (under 700 dp tall) get compact controls | `core/cook/StepFit.kt`, `ui/screens/CookStepText.kt`, `ui/screens/CookScreen.kt`, `ui/screens/CookAudioUi.kt` |
| Long press on a recipe card (owner request) | Opens a sheet to tick categories (grouped, saved at once, Manage categories button); TalkBack gets a "Choose categories" action | `ui/screens/CollectionScreen.kt` |
| Room schema | CI prints the generated schema; version 2 committed | `app/schemas/.../2.json`, `.github/workflows/android.yml` |
| CI | The APK artifact also carries `app/schemas` so the generated Room schema can be committed | `.github/workflows/android.yml` |

## Not ported (and why)
Apple Vision 4-read vote and tall-observation cutting (ML Kit is a different engine); in-app browser box capture and screen-recording import (iOS-only); spelling repair and the reading report; Personal Voice; echo cancellation (the phone's own voice is filtered out instead). Rating is not editable on the Android review screen and not part of a separate share file (Android has none; backups carry it).

## Limitations
- Android cannot pause speech: Pause stops, Resume continues from the word it was on.
- The recognizer ends each request after a pause and the next starts at once; some phones play a listening sound each time, and some phones' recognizers need the internet (the screen says "On this phone" or "May use Google's speech service").
- Voices that need the internet are never offered for reading.

## Tests and evidence
| Check | Result |
|---|---|
| Android CI run 46908861408 (`main`): unit + Robolectric UI tests, lint, debug and release (R8) APKs, emulator instrumentation tests | all green; APK artifact `touch-recipe-apks` |
| New tests | `RatingTest`, `SpeechTest`, `CookAudioTest`, `PictureGuessTest`, `ShareTest` |
| Owner device test, 2026-12-02 | A 48-recipe `.touchrecipe` file from the iPhone app imported on Android (after the reading fix); oversized cards reported and fixed. Everything else still to test on a phone |

Latest green run with everything above: Android CI 46923129015. No DEV/TEST release was made (that workflow only runs from `claude/` or `ccr-` branches). The Cook Mode split screen and the long-press categories are not yet tested on a phone.
