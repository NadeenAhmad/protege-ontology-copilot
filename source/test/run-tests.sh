#!/usr/bin/env bash
# Runs the offline smoke test, and the live Ollama test if a server is up.
set -euo pipefail
cd "$(dirname "$0")/.."

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
B="$PROTEGE_APP/Contents/bundles"
CP="target/classes:$B/protege-editor-core.jar:$B/protege-editor-owl.jar"
CP="$CP:$B/owlapi-osgidistribution.jar:$B/protege-common.jar:$B/guava.jar:$B/slf4j-api.jar"
# OWLManager.createOWLOntologyManager() pulls in javax.inject and Caffeine. Inside
# Protege those resolve through OSGi: javax.inject is its own bundle, and Caffeine is
# a NESTED jar inside owlapi-osgidistribution.jar declared via Bundle-ClassPath. A
# plain -cp cannot see nested jars, so extract them once for the test harness.
CP="$CP:$B/org.apache.servicemix.bundles.javax-inject.jar"
NESTED=target/test-lib
if [[ ! -d "$NESTED" ]]; then
  mkdir -p "$NESTED"
  (cd "$NESTED" && unzip -qo "$B/owlapi-osgidistribution.jar" 'lib/*.jar' 2>/dev/null || true)
fi
for nested in "$NESTED"/lib/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done
OUT=target/test-classes

if [[ ! -d target/classes ]]; then
  echo "Run ./build.sh first." >&2
  exit 1
fi

mkdir -p "$OUT"
javac -nowarn -cp "$CP" -d "$OUT" test/SmokeTest.java test/Phase2SmokeTest.java test/Phase3PlannerTest.java test/LiveTest.java

echo "== Offline smoke test =="
java -Djava.awt.headless=false -cp "$OUT:$CP" SmokeTest

echo
echo "== Phase 2 proposal/review smoke test =="
java -Djava.awt.headless=false -cp "$OUT:$CP" Phase2SmokeTest

echo
echo "== Phase 3 conversational planner smoke test =="
java -cp "$OUT:$CP" Phase3PlannerTest

if curl -s -m 3 http://127.0.0.1:11434/api/tags >/dev/null 2>&1; then
  MODEL="${OLLAMA_MODEL:-llama3.2:3b}"
  echo
  echo "== Live test against local Ollama (model: $MODEL) =="
  java -cp "$OUT:$CP" LiveTest "$MODEL"
else
  echo
  echo "== Live test skipped: no Ollama server on 127.0.0.1:11434 =="
fi
