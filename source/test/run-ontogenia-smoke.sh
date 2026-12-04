#!/usr/bin/env bash
# Offline Ontogenia checks: inputs gate, verbatim prompts against a Python
# reference built from the published templates, offline imports, merge, review.
# No model is called. Needs ./build.sh's target/classes and python3 with pandas.
set -euo pipefail
cd "$(dirname "$0")/.."

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
B="$PROTEGE_APP/Contents/bundles"
CP="target/classes:$B/owlapi-osgidistribution.jar:$B/guava.jar:$B/slf4j-api.jar"
CP="$CP:$B/org.apache.servicemix.bundles.javax-inject.jar"
# Caffeine and friends are nested inside the OWLAPI bundle; see run-tests.sh.
NESTED=target/test-lib
if [[ ! -d "$NESTED/lib" ]]; then
  mkdir -p "$NESTED"
  (cd "$NESTED" && unzip -qo "$B/owlapi-osgidistribution.jar" 'lib/*.jar' 2>/dev/null || true)
fi
for nested in "$NESTED"/lib/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done

REF=target/ontogenia-reference
OUT=target/ontogenia-test-classes
mkdir -p "$OUT"

if python3 -I -c 'import pandas' 2>/dev/null; then
  python3 -I test/ontogenia_reference.py test/fixtures "$REF"
else
  echo "ERROR: python3 with pandas is needed to build the reference prompts." >&2
  exit 1
fi

javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT" test/OntogeniaSmokeTest.java
java -cp "$OUT:$CP" com.example.protege.copilot.analysis.OntogeniaSmokeTest test/fixtures "$REF" \
  2> >(grep -v -E 'SLF4J|StatusLogger' >&2)
