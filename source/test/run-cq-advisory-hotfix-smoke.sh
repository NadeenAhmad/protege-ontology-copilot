#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TEMP="$(mktemp -d)"
trap 'rm -rf "$TEMP"' EXIT
javac --release 11 -encoding UTF-8 -d "$TEMP" \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/VerificationReviewSession.java \
  src/main/java/com/example/protege/copilot/verification/VerificationApplyPolicy.java \
  test/CqAdvisoryApplySmoke.java
java -cp "$TEMP" CqAdvisoryApplySmoke
python3 - <<'PY'
from pathlib import Path
ui=Path('src/main/java/com/example/protege/copilot/ui/VerificationPanel.java').read_text()
selection=ui.split('private void showSelected()',1)[1].split('private void decideFinding()',1)[0]
assert 'refresh();' in selection, 'Review button not refreshed on finding selection'
# Since 0.9.26 the column is "Warning" (nothing blocks Apply any more; Apply lists them).
assert 'return f.blocksApproval() ? "Yes" : "No (note)"' in ui
print('REVIEW SELECTION/BUTTON-WIRING GUARD PASSED')
PY
