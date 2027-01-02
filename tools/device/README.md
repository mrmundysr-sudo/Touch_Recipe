# Trying the app on a real or virtual Android phone

These scripts use Touch Recipe the way a family does: they look at the screen, tap it with a finger, type, swipe, and take a picture of
every page they pass. They need `adb`, Python 3 with Pillow, and a phone with developer options on. Everything in the sample kitchen
is invented. **Use a phone or virtual phone without recipes of your own:** `--fresh` clears the Preview build before it begins, and the
upgrade trial removes the debug build.

| File | What it is for |
|---|---|
| `kitchen.py` | Writes a lived-in sample kitchen (18 recipes, photos, a handwritten card, a meal plan, a cookbook) into one `.touchrecipe` file, or what a relative would send (`--from Anna`) |
| `eyes/` | A small helper app for the phone that sees and touches the screen; `eyes/build.sh eyes.apk` builds it |
| `phone.py` | What a person can do with a phone: find, tap, reach, write, swipe, look |
| `walk.py` | The walk through the app, area by area |
| `upgrade.sh`, `Seed151.kt` | Version 1.5.1 with a full kitchen, this version installed over it, every recipe and picture compared afterwards |
| `move.py`, `same.py`, `Kitchen151.kt` | Both versions side by side: 1.5.1 saves its backup through its own page, this version brings it in and saves one of its own, and `same.py` compares the two files value by value and picture by picture |
| `compare.py` | The same kitchen in 1.5.1 and in this version, photographed page by page |
| `random_taps.py` | Thousands of taps, swipes and keys wherever they fall, with Android's own `monkey`: the app must neither crash nor hang, must start again afterwards, and no recipe and no word of one may be lost |
| `measure.py`, `mark151.py` | Starting time and memory of several builds, taking turns on the same phone; `mark151.py` puts the same marks into a copy of 1.5.1 so both are measured alike |
| `Amounts151.kt` | Shows on a phone which amounts 1.5.1 got wrong |
| `ci.sh`, `run.txt` | The same on GitHub's virtual phones: `run.txt` lists what to try, and pushing it starts `.github/workflows/device-walk.yml` |
| `pictures.py` | Puts the pictures into a job's log and gets them out again (`pictures.py read log.txt folder`) |
| `contents.py` | Says what is in an APK (processors, the commit it was built from, one checksum over everything but the signature), or whether two of them hold the same |

## By hand

```bash
./gradlew :app:assemblePreview
adb install app/build/outputs/apk/preview/app-preview.apk
tools/device/eyes/build.sh eyes.apk && adb install -g eyes.apk
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s 0; done
python3 tools/device/kitchen.py kitchen.touchrecipe
python3 tools/device/kitchen.py from-anna.touchrecipe --from Anna
python3 tools/device/walk.py com.mundymorning.touchrecipe.preview pictures --fresh --kitchen kitchen.touchrecipe
```

Without area names the walk goes everywhere except `restart` (restarts the phone while a timer counts), `android_backup` (removes the
app and brings it back from Android's own backup), `bell` (waits for two timers with the screen dark), `websites` (real recipe pages
from the internet) and `camera` (two photos with the camera app of a virtual phone, which Android's own test images bring along; a real phone's
camera app looks different); name those to try them. `SLOW=2.5` gives a slow virtual phone more time. Set the
three animation scales back to 1 afterwards.

## On GitHub

The virtual phones have the size of a Galaxy S26 Ultra (384 × 832 dp) unless `mode` in `run.txt` says otherwise: `dark`, `large`
(Android's text at 150 percent), `tablet` and `tablet-wide`. `arm64` and `arm32` try the file a family gets, which is built for the
processors of real phones; Google's virtual phones translate it (`arm32` only up to Android 11). `x86` is the same app as a program of
32 bits that needs no translation: what fails with `arm32` and works there is the translator's fault. So it is with `scanning`: the
translator does not know an instruction (VCVTN) that Google's text recognition uses (K-048), therefore 32 bits read pictures with `x86`
only. When something ends in machine code, the log says where, after "The first crash in machine code". The emulator is held at version
35.6.11, because 37.3.10 ends without a word soon after the app draws its first picture. Nothing is published. The built files are
kept for one day. The file a family gets is also checked (name, version, processors, signature, memory pages) and kept by itself
for seven.
