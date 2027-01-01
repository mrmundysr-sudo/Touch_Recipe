#!/bin/bash
# An iPhone with 1.5.1 gets this version, in Apple's simulator: 1.5.1's own pages fill the phone and are opened once more, then this version is installed
# over them, the way an update is. What is filled in and how it is judged stands in update.mjs beside this file. Both times it is the program that was just
# built and only the pages differ; 1.5.1 keeps everything in them. Starts with an empty phone and ends with 1 when anything is missing.
# Usage: update.sh <device> <bundle id> <App.app> <folder with 1.5.1's pages> <a .touchrecipe kitchen> <folder for pictures>
set -eu; DEV=$1 ID=$2 APP=$3 OLD=$4 KITCHEN=$5 SHOTS=$6; HERE=$(cd "$(dirname "$0")" && pwd); W=$(mktemp -d); mkdir -p "$SHOTS"
NOW=$(plutil -extract CFBundleShortVersionString raw "$APP/Info.plist")
put() {   # <version> <its pages> <fill or check>: installs it, over whatever is there
  local app="$W/$1.app"; cp -R "$APP" "$app"; rm -rf "$app/public"; cp -R "$2" "$app/public"; cp "$HERE/update.mjs" "$app/public/"; cp "$KITCHEN" "$app/public/update-kitchen.touchrecipe"
  perl -0pi -e "s#<script>window.__TOUR__=1</script>##; s#</body>#<script>window.__UPDATE__='$3'</script><script type=\"module\" src=\"update.mjs\"></script></body>#" "$app/public/index.html"
  grep -q "__UPDATE__='$3'" "$app/public/index.html"; if grep -q __TOUR__ "$app/public/index.html"; then echo "UPDATE $1 FAIL the tour is still in it"; return 1; fi
  plutil -replace CFBundleShortVersionString -string "$1" "$app/Info.plist"; xcrun simctl install "$DEV" "$app"
}
open_it() {   # <version> <the file it leaves behind>: opens it, waits for its answer, closes it
  local file='' end=$((SECONDS + 150)); xcrun simctl launch "$DEV" "$ID" > /dev/null
  while [ $SECONDS -lt $end ]; do file="$(xcrun simctl get_app_container "$DEV" "$ID" data)/Documents/update/$2"; [ -s "$file" ] && break; sleep 0.5; done
  xcrun simctl io "$DEV" screenshot "$SHOTS/update-$1-${2%.txt}.png" > /dev/null 2>&1 || true
  if [ -s "$file" ]; then sed "s/^/UPDATE $1 /" "$file"; else echo "UPDATE $1 FAIL nothing was written within 150 s"; fi
  sleep 3; xcrun simctl terminate "$DEV" "$ID" > /dev/null 2>&1 || true   # what was written last takes a moment to the disk
}
xcrun simctl terminate "$DEV" "$ID" > /dev/null 2>&1 || true; xcrun simctl uninstall "$DEV" "$ID" || true; xcrun simctl ui "$DEV" appearance light; xcrun simctl ui "$DEV" content_size large
{ put 1.5.1 "$OLD" fill; open_it 1.5.1 filled.txt; open_it 1.5.1 again.txt; put "$NOW" "$APP/public" check; open_it "$NOW" checked.txt; } | tee "$W/said.txt"
[ "$(grep -c ' ok ' "$W/said.txt")" = 5 ] && ! grep -q FAIL "$W/said.txt"
