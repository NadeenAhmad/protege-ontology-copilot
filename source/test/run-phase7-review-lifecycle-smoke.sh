#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT
javac --release 11 -encoding UTF-8 -d "$TEMP" \
  src/main/java/com/example/protege/copilot/verification/GeneratedTurtleReviewContext.java \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/VerificationReviewSession.java \
  src/main/java/com/example/protege/copilot/verification/VerificationApplyPolicy.java \
  test/Phase7ReviewLifecycleSmoke.java
java -cp "$TEMP" Phase7ReviewLifecycleSmoke
