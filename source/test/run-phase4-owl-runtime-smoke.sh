#!/usr/bin/env bash
# Opt-in exact-runtime CQ check on macOS; no GUI, no ontology mutation.
set -euo pipefail
cd "$(dirname "$0")/.."
APP="${1:-${PROTEGE_APP:-}}"
BUNDLES="$APP/Contents/bundles"
if [[ -z "$APP" || ! -d "$BUNDLES" ]]; then
  echo 'ERROR: provide the full path to Protégé.app containing Contents/bundles.' >&2
  exit 2
fi
mkdir -p target/phase4-owl-runtime
javac --release 11 -encoding UTF-8 -cp "$BUNDLES/*" -d target/phase4-owl-runtime \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/CqCoverageAssessor.java \
  test/Phase4CqOwlApiRuntimeSmoke.java
java -cp "target/phase4-owl-runtime:$BUNDLES/*" Phase4CqOwlApiRuntimeSmoke
