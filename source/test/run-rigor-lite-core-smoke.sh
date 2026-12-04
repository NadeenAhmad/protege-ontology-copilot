#!/usr/bin/env bash
# v0.9.7 RIGOR-Lite Phase A: the Java direct mapping compared line by line with RIGOR's own
# output (test/fixtures/rigor), the validator rules, the SQL DDL reader and the retriever.
# Real OWLAPI, headless, no model. Needs ./build.sh's target/classes.
set -euo pipefail
cd "$(dirname "$0")/.."

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
B="$PROTEGE_APP/Contents/bundles"
CP="target/classes:$B/*"
# Caffeine and friends are nested inside the OWLAPI bundle; see run-tests.sh.
NESTED=target/test-lib
if [[ ! -d "$NESTED/lib" ]]; then
  mkdir -p "$NESTED"
  (cd "$NESTED" && unzip -qo "$B/owlapi-osgidistribution.jar" 'lib/*.jar' 2>/dev/null || true)
fi
for nested in "$NESTED"/lib/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done

OUT=target/rigor-lite-core-smoke
mkdir -p "$OUT"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT" test/RigorLiteCoreSmoke.java
java -Djava.awt.headless=true -cp "$OUT:$CP" com.example.protege.copilot.analysis.RigorLiteCoreSmoke test/fixtures/rigor \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO' >&2) | grep -v -E ' (DEBUG|INFO) '
