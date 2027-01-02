#!/bin/bash
# every page and sheet of the iPhone app at several sizes, one after another:  reachall.sh <folder for the results>
S=__SCRATCH__; cd /home/user/touch_recipe; export NODE_PATH=$(npm root -g) KITCHEN=$S/reachkitchen.touchrecipe; mkdir -p $S/$1
for x in "375 667 1.2" "320 568 1.2" "375 812 1.7" "320 568 1.7"; do set -- $1 $x; W=$2 H=$3 timeout 600 node tools/reach.cjs $4 > "$S/$1/$2x$3-$4.txt" 2>&1; echo "$2x$3 letters $4: $(head -1 "$S/$1/$2x$3-$4.txt")"; done; echo ALL-DONE
