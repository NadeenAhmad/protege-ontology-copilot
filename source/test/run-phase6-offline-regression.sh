#!/usr/bin/env bash
# No GUI, network or Protégé installation needed. Actual GUI compatibility still needs Mac testing.
set -euo pipefail
cd "$(dirname "$0")/.."
bash test/run-phase6-ui-integration-smoke.sh
bash test/run-phase5-correction-smoke.sh
bash test/run-phase4-offline-regression.sh
printf '\nPHASE 6 AVAILABLE OFFLINE REGRESSIONS PASSED (not exact Protégé runtime verification)\n'
