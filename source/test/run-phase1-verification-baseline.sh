#!/usr/bin/env bash
# Phase 1: non-installing offline regression baseline, with optional old source check.
# Usage: bash test/run-phase1-verification-baseline.sh [path-to-extracted-v0.8.12]
set -euo pipefail
cd "$(dirname "$0")/.."
echo '== Source baseline and scope guards =='
python3 - <<'PYCODE'
from pathlib import Path
r=Path('src/main/java/com/example/protege/copilot')
required=[
 'analysis/NeonGptGenerator.java',
 'analysis/OntogeniaGenerator.java',
 'analysis/MethodRecommender.java',
 'analysis/Methodology.java',
 'analysis/ProposalReasonerValidator.java',
 'ui/CopilotWorkspace.java',
 'ui/OntogeniaRunner.java',
 'llm/OutputLimitException.java',
]
for name in required:
    if not (r/name).is_file(): raise SystemExit('MISSING merged baseline: '+name)
assert 'ONTOGENIA.executable()' in Path('build.sh').read_text(), 'Merged Ontogenia regression guard missing'
print('MERGED SOURCE BASELINE: PASS (existing workflow components retained)')
PYCODE
printf '
== Latest merged plugin offline regression suite ==
'
bash test/run-phase4-offline-regression.sh
if [[ $# -gt 1 ]]; then
 echo 'Usage: bash test/run-phase1-verification-baseline.sh [extracted-old-v0.8.12-source-dir]' >&2
 exit 2
fi
if [[ $# -eq 1 ]]; then
 src="$1"
 if [[ ! -f "$src/tests/run-verification-smoke.sh" ]] || [[ ! -f "$src/tests/run-cq-coverage-smoke.sh" ]]; then
   echo "ERROR: no v0.8.12 verification tests found in $src" >&2
   exit 2
 fi
 printf '
== Original old version reference checks ==
'
 (cd "$src" && bash tests/run-verification-smoke.sh && bash tests/run-cq-coverage-smoke.sh)
fi
printf '
MERGED REGRESSION BASELINE PASSED — run Phase 2 checks separately; no exact Protégé check here.
'
