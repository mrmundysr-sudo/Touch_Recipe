#!/bin/bash
cd /home/user/touch_recipe; ls tools/e2e*.cjs tools/e2e*.py | xargs -P 4 -n 1 __SCRATCH__/one_e2e.sh; echo ALL-DONE
