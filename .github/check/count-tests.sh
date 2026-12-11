#!/usr/bin/env bash
# Fails when fewer than $1 tests ran in <module>/target/surefire-reports (given $2): a -Dtest pattern that matches nothing passes.
min=$1; mod=$2
total=0; skipped=0
for f in $(find "$mod/target/surefire-reports" -name 'TEST-*.xml' 2>/dev/null); do
  t=$(grep -o -m1 '<testsuite [^>]*' "$f" | grep -o ' tests="[0-9]*"' | grep -o '[0-9]*')
  k=$(grep -o -m1 '<testsuite [^>]*' "$f" | grep -o ' skipped="[0-9]*"' | grep -o '[0-9]*')
  total=$((total + ${t:-0})); skipped=$((skipped + ${k:-0}))
done
ran=$((total - skipped))
echo "$mod: $total tests, $skipped skipped, $ran ran (floor $min)"
if [ "$ran" -lt "$min" ]; then echo "FAIL: fewer than $min tests ran in $mod"; exit 1; fi
