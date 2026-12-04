#!/usr/bin/env bash
# This is a NON-installing, NON-network test of available Phase 1–7 components.
# It does not prove compilation/loading against the macOS Protégé app.
set -euo pipefail
cd "$(dirname "$0")/.."
echo '== Phase 7 corrected generation/reverification state =='
bash test/run-phase7-review-context-smoke.sh
bash test/run-phase7-review-lifecycle-smoke.sh
echo '== RDFLib bridge, OWL snapshot and profile contracts =='
bash test/run-phase2-structural-verification.sh
echo '== Full inherited NeOn-GPT, Ontogenia, reasoner, OOPS, corrections, UI and installer regressions =='
bash test/run-phase6-offline-regression.sh
echo '== Non-installing package and source release sanity =='
python3 - <<'PY'
from pathlib import Path
p=Path('.')
required=[
  'build.sh', 'install.sh', 'verify-on-mac.sh',
  'src/main/resources/plugin.xml',
  'src/main/resources/META-INF/MANIFEST.MF',
  'src/main/resources/verification/rdflib_validate.py',
  'src/main/java/com/example/protege/copilot/ui/VerificationPanel.java',
  'src/main/java/com/example/protege/copilot/verification/GeneratedTurtleReviewContext.java',
  'src/main/java/com/example/protege/copilot/verification/DetachedOntologySnapshot.java',
  'src/main/java/com/example/protege/copilot/verification/DetachedReasonerVerifier.java',
  'src/main/java/com/example/protege/copilot/verification/OopsVerificationClient.java',
  'src/main/java/com/example/protege/copilot/verification/VerificationCorrectionPlanner.java',
]
for name in required:
    assert (p/name).is_file(), f'Required source missing: {name}'
for root in (p/'src',p/'test'):
    assert not list(root.rglob('*.class')),f'Compiled files unexpectedly shipped in {root}'
assert 'org.semanticweb.owlapi.profiles' in (p/'src/main/resources/META-INF/MANIFEST.MF').read_text()
assert 'RIGOR.executable()' not in (p/'src/main/java/com/example/protege/copilot/verification/VerificationApplyPolicy.java').read_text()
print('PHASE 7 SOURCE RELEASE AND RESOURCE SANITY PASSED')
PY
echo 'PHASE 7 ALL AVAILABLE OFFLINE CHECKS PASSED — NOT full Protégé runtime/GUI verification'
echo '== CQ advisory Apply gate / UI selection hotfix =='
bash test/run-cq-advisory-hotfix-smoke.sh

echo '== OOPS! tab contract; bounded NeOn-GPT verification and repair checks =='
bash test/run-oops-deferred-smoke.sh
bash test/run-neon-auto-repair-smoke.sh
