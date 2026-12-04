#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUTPUT="$(mktemp -d)"
trap 'rm -rf "$OUTPUT"' EXIT
javac --release 11 -d "$OUTPUT" \
  src/main/java/com/example/protege/copilot/verification/GeneratedTurtleReviewContext.java \
  test/Phase7GeneratedTurtleContextSmoke.java
java -cp "$OUTPUT" Phase7GeneratedTurtleContextSmoke
python3 - <<'PY'
from pathlib import Path
s=Path('src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java').read_text()
assert 'showProposal(plan.proposal(), true);' in s
assert 'generatedTurtleContext.retainForCorrection()' in s
assert 'generatedTurtleContext.activateNewProposal()' in s
assert 'generatedTurtleContext.clear();' in s
assert 'generatedTurtleContext.active()' in s
assert 'pendingGeneratedTurtle' not in s
print('PHASE 7 WORKSPACE RE-VERIFICATION WIRING GUARDS PASSED')
PY
