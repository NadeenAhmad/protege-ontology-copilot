#!/usr/bin/env bash
# Since 0.9.28: the one-call repair of critical OOPS! pitfalls, with a fake model. Offline: nothing is sent
# to a model or to OOPS!. Needs ./build.sh's target/classes and Protégé's OWL API bundles.
set -euo pipefail
cd "$(dirname "$0")/.."

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
B="$PROTEGE_APP/Contents/bundles"
CP="target/classes:$B/*"
NESTED=target/test-lib
if [[ ! -d "$NESTED/lib" ]]; then
  mkdir -p "$NESTED"
  (cd "$NESTED" && unzip -qo "$B/owlapi-osgidistribution.jar" 'lib/*.jar' 2>/dev/null || true)
fi
for nested in "$NESTED"/lib/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done

OUT=target/oops-repair-smoke
mkdir -p "$OUT"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT" test/OopsRepairSmoke.java
java -Djava.awt.headless=true -cp "$OUT:$CP" OopsRepairSmoke \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO' >&2) | grep -v -E ' (DEBUG|INFO) '
