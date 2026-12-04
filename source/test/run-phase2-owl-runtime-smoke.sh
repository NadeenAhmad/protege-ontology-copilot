#!/usr/bin/env bash
# Run only with the exact Protégé.app Java classpath and a built plugin JAR.
set -euo pipefail
cd "$(dirname "$0")/.."
APP="${1:-${PROTEGE_APP:-}}"
if [[ -z "$APP" || ! -d "$APP/Contents/bundles" ]]; then
  echo 'ERROR: provide path to the Protégé.app (runtime OWLAPI bundles required).' >&2
  exit 2
fi
JAR=target/protege-ontology-copilot-0.9.39.jar
if [[ ! -f "$JAR" ]]; then
  echo 'ERROR: compile via build.sh before OWL runtime smoke test.' >&2
  exit 2
fi
mkdir -p target/phase2-owl-test
CP="$JAR:$APP/Contents/bundles/*"
javac --release 11 -cp "$CP" -d target/phase2-owl-test test/OwlSnapshotProfileSmoke.java
java -cp "target/phase2-owl-test:$CP" OwlSnapshotProfileSmoke
