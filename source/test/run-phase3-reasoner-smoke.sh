#!/usr/bin/env bash
# Contract tests use OWLAPI + Protégé test doubles, not a real OWL reasoner.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/phase3-reasoner-doubles
javac --release 11 -encoding UTF-8 -d target/phase3-reasoner-doubles \
  $(find test/phase2-owl-stubs test/phase3-reasoner-stubs -name '*.java' -print) \
  src/main/java/com/example/protege/copilot/verification/DetachedOntologySnapshot.java \
  src/main/java/com/example/protege/copilot/verification/DetachedReasonerVerifier.java \
  src/main/java/com/example/protege/copilot/verification/AxiomText.java \
  src/main/java/com/example/protege/copilot/verification/ReasonerResultFreshness.java \
  src/main/java/com/example/protege/copilot/analysis/ProposalReasonerValidator.java \
  test/Phase3ReasonerContractSmoke.java
java -cp target/phase3-reasoner-doubles Phase3ReasonerContractSmoke
python3 - <<'PY'
from pathlib import Path
v=Path('src/main/java/com/example/protege/copilot/verification/DetachedReasonerVerifier.java').read_text()
w=Path('src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java').read_text()
p=Path('src/main/java/com/example/protege/copilot/analysis/ProposalReasonerValidator.java').read_text()
assert 'DetachedOntologySnapshot.selectedProposal(proposal)' in p
assert 'ReasonerResultFreshness.capture(proposalToCheck' in w
assert 'stampToCheck.isCurrent' in w
assert 'reasonerReviewStale' in w
assert 'reasonerStamp.isCurrent' in w
assert 'Status.UNSATISFIABLE' in v and 'Status.INCONSISTENT' in v
assert 'invokeNoArg(reasoner, "dispose")' in v
assert 'OWLManager.createOWLOntologyManager()' not in p
print('PHASE 3 REASONER INTEGRATION SOURCE GUARDS PASS')
PY
