#!/usr/bin/env bash
# Comprehensive no-Protégé Phase 5 regression entrypoint. This does not confirm real GUI linking.
set -euo pipefail
cd "$(dirname "$0")/.."
bash test/run-phase4-offline-regression.sh
bash test/run-phase2-structural-verification.sh
bash test/run-phase5-correction-smoke.sh
echo 'PHASE 5 OFFLINE REGRESSIONS PASSED (test doubles used for OWLAPI)'
