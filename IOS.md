
## Screen-recording import (2026-11-27)
Import hub → scan sheet → "Import a screen recording". Native plugin `TouchRecipeVideo` (injected by `tools/patch_ios.py`) picks a video, extracts stills and reads each twice (raw + CLAHE) with Apple Vision. Logic is in `www/js/engine/{readmerge,frameselect,framejoin,recipeguess,recstate}.js`, screen in `www/js/screens/recording.js`. Check with `npm test` and `python3 tools/e2e-recording.py` (needs Playwright, Pillow, Chrome). See the work report in `docs/knowledge/reports/`.

## Cook Mode read-aloud and voice control (2026-12-01)
Play/pause, repeat and a microphone toggle in the Cook Mode step card. Native plugin `TouchRecipeSpeech` (AVSpeechSynthesizer + SFSpeechRecognizer, injected by `tools/patch_ios.py`); logic in `www/js/engine/voicecmd.js`, `www/js/data/speech.js`, `www/js/screens/cookaudio.js`. Voice control is off by default and listens only while Cook Mode is open, the app is in the foreground and the toggle is on; it is continuous recognition, not an OS wake-word. Check with `npm test` and `node tools/e2e-cook-audio.cjs`. See the work report in `docs/knowledge/reports/`.
