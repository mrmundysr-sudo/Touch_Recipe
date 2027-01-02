#!/bin/bash
# What the virtual phone in .github/workflows/device-walk.yml does. $1: walk | random | upgrade | move | compare | measure | engines; after walk: the areas to go through,
# after random: how many events, and the rounds. The files are in ./built.
# MODE changes the phone first: dark, large (Android's text at 150 percent), tablet, tablet-wide (lying on its side). arm64 and arm32 leave the phone alone and install the
# file a family gets, built for the processors of real phones; Google's virtual phones translate it while it runs (arm32 up to Android 11). x86 is the same app as a program
# of 32 bits that needs no translation.
set -u
export ANDROID_HOME=${ANDROID_HOME:-$ANDROID_SDK_ROOT}; P=com.mundymorning.touchrecipe
adb wait-for-device; adb shell getprop ro.build.version.release; adb shell getprop ro.build.version.sdk
size=1080x2340; density=450                                                                                                   # 384 x 832 dp, as on a Galaxy S26 Ultra
apk=built/app-preview.apk; abi=
case "${MODE:-}" in
arm64) apk=built/app-arm.apk; abi="--abi arm64-v8a" ;;
arm32) apk=built/app-arm.apk; abi="--abi armeabi-v7a" ;;
x86) apk=built/app-x86.apk; abi="--abi x86" ;;
dark) adb shell cmd uimode night yes ;;
large) adb shell settings put system font_scale 1.5 ;;
tablet) size=1600x2560; density=320 ;;                                                                                        # 800 x 1280 dp
tablet-wide) size=2560x1600; density=320 ;;
esac
adb shell wm size $size; adb shell wm density $density; adb shell wm size; adb shell wm density
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb shell settings put global hide_error_dialogs 1; adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural; adb shell svc power stayon true; adb shell input keyevent 82
ok=0; rm -f phone-died
gone() { [ "$(timeout 20 adb get-state 2>/dev/null)" = device ] || { echo "GONE the virtual phone died"; touch phone-died; }; }          # the workflow then starts another one and tries again
case "$1" in
walk)
    adb shell getprop ro.product.cpu.abilist; adb install -r -g built/eyes.apk; adb install -r $abi $apk || exit 1
    [ -z "$abi" ] || { python3 tools/device/contents.py $apk; adb shell dumpsys package $P.preview | grep -m1 primaryCpuAbi; }
    rm -rf shots; mkdir -p shots; python3 tools/device/kitchen.py kitchen.touchrecipe; python3 tools/device/kitchen.py from-anna.touchrecipe --from Anna
    timeout 1500 python3 tools/device/walk.py $P.preview shots "${@:2}" --kitchen kitchen.touchrecipe --apk $apk --fresh; ok=$?
    echo "RESULT walk ${*:2} $ok"; gone
    timeout 60 adb logcat -d > log.txt; grep -E "$P" log.txt | grep -E " [EF] " | cut -c1-260 | sort | uniq -c | sort -rn | head -40
    echo "ML Kit said:"; grep -iE "mlkit|firebase|datatransport|clearcut" log.txt | cut -c1-200 | sort | uniq -c | sort -rn | head -12
    timeout 60 adb logcat -d -b events | grep am_crash | cut -c1-260 | tail -5
    timeout 60 adb logcat -d -b crash > crash.txt; if grep -q "F DEBUG" crash.txt; then echo "The first crash in machine code:"; sed -nE 's/^.* F DEBUG +: //p' crash.txt | awk '/^\*\*\* \*\*\*/ { if (n++) exit } { print }' | grep -vE "^ +(r|e|x)[0-9a-z]+ " | cut -c1-240 | head -45; fi
    grep -E "lowmemorykiller|lmkd|ANR in|Watchdog|system_server.*died|Timeout waiting for IME" log.txt | cut -c1-220 | tail -12
    python3 tools/device/pictures.py print shots 1000 ;;
random)                                                                                                                       # thousands of taps wherever they fall: once in the app as a family gets it, once in the build whose recipes can be read
    adb install -r -g built/eyes.apk; python3 tools/device/kitchen.py kitchen.touchrecipe; rm -rf shots; mkdir -p shots; adb shell settings put system end_button_behavior 0; adb shell cmd statusbar disable-for-setup true
    for one in preview:built/app-preview.apk debug:built/new.apk; do
        q=$P.${one%%:*}; adb install -r -g ${one#*:} || exit 1; timeout 300 python3 tools/device/walk.py $q moving first_start --kitchen kitchen.touchrecipe --fresh || ok=1
        timeout 900 python3 tools/device/random_taps.py $q shots "${@:2}" || ok=1; adb uninstall $q
    done; gone; python3 tools/device/pictures.py print shots 700 ;;
upgrade)
    bash tools/device/upgrade.sh built/old.apk built/old-test.apk built/new.apk built/new-test.apk; ok=$?
    adb logcat -c; adb shell am instrument -w -e class $P.RealPhoneTest $P.debug.test/androidx.test.runner.AndroidJUnitRunner | tee real.txt | cut -c1-900; grep -q '^OK (' real.txt || ok=1
    adb logcat -d -s REAL | grep REAL | cut -c1-300 ;;
engines)                                                                                                                      # the tests of everything that reads and reckons, on a phone: its text patterns are not Java's
    adb install -r -g built/old.apk; adb install -r -g built/old-test.apk; adb shell am instrument -w -e class $P.Amounts151 $P.debug.test/androidx.test.runner.AndroidJUnitRunner | tail -3; adb logcat -d -s AMOUNTS | grep AMOUNTS | cut -c1-200
    adb uninstall $P.debug.test; adb uninstall $P.debug; adb install -r -g built/new.apk || exit 1; adb install -r -g built/new-test.apk || exit 1
    for part in core shop; do
        timeout 600 adb shell am instrument -w -e package $P.$part $P.debug.test/androidx.test.runner.AndroidJUnitRunner > engines.txt; grep -E "^(OK|FAILURES|Tests run|[0-9]+\) )" engines.txt; grep -A3 -E "^[0-9]+\) " engines.txt | cut -c1-300 | head -60
        grep -q '^OK (' engines.txt || ok=1
    done ;;
move)                                                                                                                         # both versions side by side: 1.5.1 saves its backup itself, this one brings it in
    adb install -r -g built/eyes.apk; python3 tools/device/kitchen.py kitchen.touchrecipe; rm -rf shots moved; mkdir -p shots
    adb install -r -g built/old.apk || exit 1; adb install -r -g built/old-test.apk || exit 1; adb push kitchen.touchrecipe /data/local/tmp/; adb shell run-as $P.debug mkdir -p cache; adb shell run-as $P.debug cp /data/local/tmp/kitchen.touchrecipe cache/
    adb shell am instrument -w -e class $P.Kitchen151 $P.debug.test/androidx.test.runner.AndroidJUnitRunner | grep -E "^(OK|FAIL|Tests)" || ok=1; adb logcat -d -s KITCHEN151 | tail -1
    adb install -r built/app-preview.apk || exit 1; timeout 900 python3 tools/device/move.py $P.debug $P.preview shots moved || ok=1
    ls -l moved; python3 tools/device/pictures.py print shots 1000 ;;
compare)                                                                                                                      # the same kitchen in 1.5.1 and in this version, photographed page by page
    adb install -r -g built/eyes.apk; python3 tools/device/kitchen.py kitchen.touchrecipe; rm -rf shots; mkdir -p shots
    adb install -r -g built/old.apk || exit 1; adb install -r -g built/old-test.apk || exit 1; adb push kitchen.touchrecipe /data/local/tmp/; adb shell run-as $P.debug mkdir -p cache; adb shell run-as $P.debug cp /data/local/tmp/kitchen.touchrecipe cache/
    adb shell am instrument -w -e class $P.Kitchen151 $P.debug.test/androidx.test.runner.AndroidJUnitRunner | tee moved.txt | tail -12 | cut -c1-400; grep -q '^OK (' moved.txt || ok=1; adb logcat -d -s KITCHEN151 | tail -1
    timeout 900 python3 tools/device/compare.py $P.debug shots before || ok=1
    adb uninstall $P.debug.test; adb uninstall $P.debug; adb install -r built/app-preview.apk || exit 1
    timeout 300 python3 tools/device/walk.py $P.preview moving first_start --kitchen kitchen.touchrecipe --fresh || ok=1
    timeout 900 python3 tools/device/compare.py $P.preview shots after || ok=1
    python3 tools/device/pictures.py print shots 1800 84 ;;
measure)
    adb install -r built/old-release.apk || exit 1; adb install -r built/app-preview.apk || exit 1
    timeout 1200 python3 tools/device/measure.py $P $P.preview; ok=$?; ls -l built/old-release.apk built/app-preview.apk ;;
esac
gone; echo "RESULT $1 ${*:2} $ok"; exit $ok
