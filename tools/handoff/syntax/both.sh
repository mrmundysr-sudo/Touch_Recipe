#!/bin/bash
# app and tests together, as they are now, against 7cbe921 (which GitHub has compiled): every objection that is new
cd __SCRATCH__/syntax; R=/home/user/touch_recipe/app/src
cp -a $R/main/java/. allnew/app/src/main/java/; cp -a $R/test/java/. allnew/app/src/main/java/t/; cp -a $R/androidTest/java/. allnew/app/src/main/java/t/
[ -s allold.log ] || timeout 280 gradle --console=plain --offline -Pkotlin.daemon.jvmargs=-Xmx5g -Pwhich=allold compileKotlin > allold.log 2>&1
timeout 280 gradle --console=plain --offline -Pkotlin.daemon.jvmargs=-Xmx5g -Pwhich=allnew compileKotlin > allnew.log 2>&1
grep -q "^e: " allnew.log && ! grep -q "Not enough memory" allnew.log || { echo "the compiler did not get through"; tail -5 allnew.log; exit 1; }
sed -e "s/old2.log/allold.log/" -e "s/new3.log/allnew.log/" diff3.py > diffboth.py; python3 -I diffboth.py | cut -c1-260
