#!/bin/bash
# only what the Kotlin parser itself objects to, in the test sources of the app
cd __SCRATCH__/syntax
timeout 110 gradle --console=plain --offline -Pwhich=tests compileKotlin > tests.log 2>&1
echo "objections in all: $(grep -c '^e: ' tests.log)"
grep -E '^e: ' tests.log | grep -iE "Unexpected tokens|Expecting|Syntax error|Unclosed|Illegal|missing" | sed 's|file://.*/java/||' | cut -c1-240 | head -20
