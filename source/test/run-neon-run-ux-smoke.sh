#!/usr/bin/env bash
# v0.9.5 NeOn-GPT run experience: stage board, run plan, CQ checkpoint helpers, run report
# with repair log, and the step-3 readiness summary. Headless; no model is called.
# Needs ./build.sh's target/classes.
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

OUT=target/neon-run-ux-smoke
mkdir -p "$OUT"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT" test/NeonRunUxSmoke.java
java -Djava.awt.headless=true -cp "$OUT:$CP" com.example.protege.copilot.ui.NeonRunUxSmoke \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO' >&2) | grep -v -E ' (DEBUG|INFO) '
# v0.9.23: without RDFLib the plugin says so (saved-draft note, NeOn-GPT summary).
COPILOT_PYTHON='/nonexistent/copilot/python' java -Djava.awt.headless=true -cp "$OUT:$CP" \
  com.example.protege.copilot.ui.NeonRunUxSmoke rdflib-missing \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO' >&2) | grep -v -E ' (DEBUG|INFO) '
