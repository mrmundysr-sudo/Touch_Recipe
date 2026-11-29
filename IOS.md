
## Screen-recording import (2026-11-27)
Import hub → scan sheet → "Import a screen recording". Native plugin `TouchRecipeVideo` (injected by `tools/patch_ios.py`) picks a video, extracts stills and reads each twice (raw + CLAHE) with Apple Vision. Logic is in `www/js/engine/{readmerge,frameselect,framejoin,recipeguess,recstate}.js`, screen in `www/js/screens/recording.js`. Check with `npm test` and `python3 tools/e2e-recording.py` (needs Playwright, Pillow, Chrome). See the work report in `docs/knowledge/reports/`.
