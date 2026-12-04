#!/usr/bin/env bash
# v0.9.8, optional: RIGOR-Lite end to end in the real workspace (step 3 → Run → plan dialog →
# board → Change Preview → Run report → Verification) through the real Ollama HTTP client,
# against a local stand-in model on a free port. Needs a display (Xvfb on Linux) and
# ./build.sh's target/classes. Screenshots go to target/rigor-lite-e2e.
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
OUT=target/rigor-lite-e2e
mkdir -p "$OUT/classes" "$OUT/screens"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT/classes" test/RigorLiteE2E.java
java -cp "$OUT/classes:$CP" com.example.protege.copilot.ui.RigorLiteE2E "$OUT/screens" \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO|OWLRDFConsumer|OBOFormat|obo2owl' >&2) \
  | grep -E 'RIGOR-LITE END TO END|Model calls|Rows with origins'
