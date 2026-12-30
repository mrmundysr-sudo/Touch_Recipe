#!/bin/bash
# What the virtual phone in .github/workflows/device-walk.yml does. $1: walk | upgrade; after walk: the areas to go through. The files are in ./built.
set -u
export ANDROID_HOME=${ANDROID_HOME:-$ANDROID_SDK_ROOT}; P=com.mundymorning.touchrecipe
adb wait-for-device; adb shell getprop ro.build.version.release; adb shell getprop ro.build.version.sdk
adb shell wm size 1080x2340; adb shell wm density 450; adb shell wm size; adb shell wm density                                # 384 x 832 dp, as on a Galaxy S26 Ultra
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb shell settings put global hide_error_dialogs 1; adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural; adb shell svc power stayon true; adb shell input keyevent 82
ok=0; rm -f phone-died
gone() { [ "$(timeout 20 adb get-state 2>/dev/null)" = device ] || { echo "GONE the virtual phone died"; touch phone-died; }; }          # the workflow then starts another one and tries again
case "$1" in
walk)
    adb install -r -g built/eyes.apk; adb install -r built/app-preview.apk || exit 1
    rm -rf shots; mkdir -p shots; python3 tools/device/kitchen.py kitchen.touchrecipe
    timeout 1200 python3 tools/device/walk.py $P.preview shots "${@:2}" --kitchen kitchen.touchrecipe --fresh; ok=$?
    echo "RESULT walk ${*:2} $ok"; gone
    timeout 60 adb logcat -d > log.txt; grep -E "$P" log.txt | grep -E " [EF] " | cut -c1-260 | sort | uniq -c | sort -rn | head -40
    echo "ML Kit said:"; grep -iE "mlkit|firebase|datatransport|clearcut" log.txt | cut -c1-200 | sort | uniq -c | sort -rn | head -12
    grep -E "lowmemorykiller|lmkd|ANR in|Watchdog|system_server.*died" log.txt | cut -c1-220 | tail -12
    python3 tools/device/pictures.py print shots 1000 ;;
upgrade)
    bash tools/device/upgrade.sh built/old.apk built/old-test.apk built/new.apk built/new-test.apk; ok=$?
    adb logcat -c; adb shell am instrument -w -e class $P.RealPhoneTest $P.debug.test/androidx.test.runner.AndroidJUnitRunner | tee real.txt | cut -c1-900; grep -q '^OK (' real.txt || ok=1
    adb logcat -d -s REAL | grep REAL | cut -c1-300 ;;
esac
gone; echo "RESULT $1 ${*:2} $ok"; exit $ok
