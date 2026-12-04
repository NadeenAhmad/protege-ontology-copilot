#!/usr/bin/env bash
# v0.9.16, optional: the guided tour in the real workspace outside Protégé, at 1000×700 and at a
# docked 640×300, one PNG per step. Needs a display (Xvfb on Linux) and ./build.sh's
# target/classes. Real Preferences are not touched. Screenshots go to target/tour-screens.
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
OUT=target/tour-screens
mkdir -p "$OUT/classes"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT/classes" test/TourScreens.java
java -cp "$OUT/classes:$CP" com.example.protege.copilot.ui.TourScreens "$OUT" \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO|OWLRDFConsumer|OBOFormat|obo2owl' >&2) \
  | grep -v -E ' (DEBUG|INFO) '
