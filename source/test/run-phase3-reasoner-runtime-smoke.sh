#!/usr/bin/env bash
# Real OWLAPI and complete DL reasoner are required; no GUI or ontology edits.
set -euo pipefail
cd "$(dirname "$0")/.."
APP="${1:-${PROTEGE_APP:-}}"
if [[ -z "$APP" || ! -d "$APP/Contents/bundles" ]]; then
  echo 'ERROR: Protégé.app bundles are required; pass its full path.' >&2; exit 2
fi
JAR=target/protege-ontology-copilot-0.9.39.jar
if [[ ! -f "$JAR" ]]; then
  echo 'ERROR: build the plugin with bash build.sh first.' >&2; exit 2
fi
mkdir -p target/phase3-reasoner-runtime-test
CP="$JAR:$APP/Contents/bundles/*"
javac --release 11 -cp "$CP" -d target/phase3-reasoner-runtime-test test/Phase3ReasonerRuntimeSmoke.java
java -cp "target/phase3-reasoner-runtime-test:$CP" Phase3ReasonerRuntimeSmoke
