#!/bin/bash
# The update a family will really make: version 1.5.1 with a lived-in kitchen, this version installed over it, and every
# recipe, picture, plan and setting compared afterwards. Needs one phone or virtual device; removes the debug app from it first.
#   tools/device/upgrade.sh <1.5.1.apk> <1.5.1-androidTest.apk> <new.apk> <new-androidTest.apk>
# The two old files come from the 1.5.1 commit with tools/device/Seed151.kt added to its androidTest folder. All four must be
# signed with the same debug key, so build them on the same machine.
set -u
P=com.mundymorning.touchrecipe.debug; R=$P.test/androidx.test.runner.AndroidJUnitRunner
[ $# -eq 4 ] || { sed -n 2,8p "$0"; exit 2; }
run() { adb shell am instrument -w -e class "$1" $R | tee /tmp/upgrade-out.txt | cut -c1-600; grep -q '^OK (' /tmp/upgrade-out.txt; }
adb uninstall $P >/dev/null 2>&1; adb uninstall $P.test >/dev/null 2>&1
echo "== 1.5.1"; adb install -g "$1" | tail -1; adb install -g "$2" | tail -1
run com.mundymorning.touchrecipe.Seed151 || { echo "1.5.1 could not be filled"; exit 1; }
adb shell am force-stop $P
echo "== the update"; adb install -r -g "$3" | tail -1; adb install -r -g "$4" | tail -1
adb logcat -c; adb shell am start -W -n $P/com.mundymorning.touchrecipe.MainActivity | grep -E "Status|TotalTime"
for i in $(seq 1 60); do adb shell run-as $P ls files/safety 2>/dev/null | grep -q AFTER_UPDATE && break; sleep 2; done   # the copy made at the first start
adb logcat -d | grep -E "FATAL EXCEPTION|TouchRecipe:" | head
run com.mundymorning.touchrecipe.UpgradeCheckTest; ok=$?
adb logcat -d -s UPGRADE | grep UPGRADE | cut -c1-240
exit $ok
