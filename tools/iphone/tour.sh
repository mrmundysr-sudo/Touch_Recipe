#!/bin/bash
# Answers the tour that the app makes through itself in the iPhone simulator (www/js/tour.js): takes a picture, or changes something about the phone, each
# time the app asks. Usage: tour.sh <device> <bundle id> <folder for pictures> <a .touchrecipe file to open>. Ends with 1 when a check failed.
set -u; DEV=$1 ID=$2 OUT=$3 FILE=$4; mkdir -p "$OUT"; n=0
T="$(xcrun simctl get_app_container "$DEV" "$ID" data)/Documents/tour"
again() { rm -f "$T/ask.txt"; xcrun simctl terminate "$DEV" "$ID"; sleep 1; xcrun simctl launch "$DEV" "$ID"; }
end=$((SECONDS + 900)); done_=
while [ $SECONDS -lt $end ] && [ -z "$done_" ]; do
  if [ -s "$T/ask.txt" ]; then
    ask=$(cat "$T/ask.txt")
    case "$ask" in
      '!again') again ;;
      '!large') xcrun simctl ui "$DEV" content_size accessibility-medium; again ;;
      '!dark') xcrun simctl ui "$DEV" content_size large; xcrun simctl ui "$DEV" appearance dark; again ;;
      '!file') s=$SECONDS; xcrun simctl openurl "$DEV" "file://$FILE" || echo "the simulator does not open files from outside"; echo "opening the file took $((SECONDS - s)) s" ;;
      '!end') done_=1 ;;
      *) n=$((n + 1)); xcrun simctl io "$DEV" screenshot "$OUT/$(printf %02d $n)-$ask.png" > /dev/null 2>&1; echo "picture $ask" ;;
    esac
    rm -f "$T/ask.txt"
  fi
  sleep 0.15
done
echo "TOUR $n pictures, $SECONDS s${done_:+, to the end}"; cat "$T/report.txt"
[ -n "$done_" ] || { xcrun simctl io "$DEV" screenshot "$OUT/99-where-it-stopped.png"; echo "FAIL  the tour did not reach its end; it was at: $(cat "$T/stage.txt" 2>/dev/null)"; exit 1; }
! grep -q '^FAIL' "$T/report.txt"
