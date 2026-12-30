#!/bin/bash
# The update a family will really make: version 1.5.1 with a lived-in kitchen, this version installed over it, and every
# recipe, picture, plan and setting compared afterwards. Needs one phone or virtual device; removes the debug app from it first.
#   tools/device/upgrade.sh <1.5.1.apk> <1.5.1-androidTest.apk> <new.apk> <new-androidTest.apk>
# The two old files come from the 1.5.1 commit with tools/device/Seed151.kt added to its androidTest folder. All four must be
# signed with the same debug key, so build them on the same machine. No call waits for ever: a phone that has died ends the trial.
set -u
P=com.mundymorning.touchrecipe.debug; R=$P.test/androidx.test.runner.AndroidJUnitRunner
[ $# -eq 4 ] || { sed -n 2,8p "$0"; exit 2; }
a() { timeout "${T:-90}" adb "$@"; }
alive() { [ "$(T=20 a get-state 2>/dev/null)" = device ] || { echo "GONE the phone no longer answers ($1)"; exit 75; }; }
run() { T=420 a shell am instrument -w -e class "$1" $R | tee /tmp/upgrade-out.txt | cut -c1-600; grep -q '^OK (' /tmp/upgrade-out.txt; }
# How long the app takes to start with this kitchen: ten cold starts, the one in the middle.
starts() { for i in 1 2 3 4 5 6 7 8 9 10; do a shell am force-stop $P; sleep 1.5; a shell am start -W -n $P/com.mundymorning.touchrecipe.MainActivity | sed -n 's/TotalTime: //p'; sleep 2; done | sort -n | tr '\n' ' ' | sed "s/^/STARTS $1 ms: /"; echo; }
a uninstall $P >/dev/null 2>&1; a uninstall $P.test >/dev/null 2>&1
echo "== 1.5.1"; T=240 a install -g "$1" | tail -1; T=240 a install -g "$2" | tail -1
run com.mundymorning.touchrecipe.Seed151 || { alive "while 1.5.1 was filled"; echo "1.5.1 could not be filled"; exit 1; }
starts 1.5.1; alive "after 1.5.1"; a shell am force-stop $P
echo "== the update"; T=240 a install -r -g "$3" | tail -1; T=240 a install -r -g "$4" | tail -1
a logcat -c; a shell am start -W -n $P/com.mundymorning.touchrecipe.MainActivity | grep -E "Status|TotalTime"
for i in $(seq 1 60); do T=20 a shell run-as $P ls files/safety 2>/dev/null | grep -q AFTER_UPDATE && break; [ $((i % 10)) = 0 ] && alive "at the first start after the update"; sleep 2; done   # the copy made at the first start
a logcat -d | grep -E "FATAL EXCEPTION|TouchRecipe:" | head
run com.mundymorning.touchrecipe.UpgradeCheckTest; ok=$?
a logcat -d -s UPGRADE | grep UPGRADE | cut -c1-240; alive "after the check"
starts new
exit $ok
