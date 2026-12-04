#!/usr/bin/env bash
# Optional real OWLAPI test. Requires plugin built using the exact Protégé 5.6.7 libraries.
set -euo pipefail
cd "$(dirname "$0")/.."
APP="${1:-${PROTEGE_APP:-}}"
if [[ -z "$APP" || ! -d "$APP/Contents/bundles" ]]; then
  echo 'ERROR: provide Protégé.app path for actual OWLAPI runtime test.' >&2
  exit 2
fi
JAR='target/protege-ontology-copilot-0.9.39.jar'
if [[ ! -f "$JAR" ]]; then echo 'ERROR: first compile with build.sh.' >&2; exit 2; fi
CP="$JAR:$APP/Contents/bundles/*"
mkdir -p target/phase5-owl-runtime
javac --release 11 -encoding UTF-8 -cp "$CP" -d target/phase5-owl-runtime test/Phase5RealOwlSmoke.java
java -cp "target/phase5-owl-runtime:$CP" Phase5RealOwlSmoke
