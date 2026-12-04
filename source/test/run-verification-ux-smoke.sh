#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PYTEST'
from pathlib import Path
base=Path('src/main/java/com/example/protege/copilot')
p=(base/'ui/VerificationPanel.java').read_text()
w=(base/'ui/CopilotWorkspace.java').read_text()
a=(base/'analysis/ProposalReasonerValidator.java').read_text()
o=(base/'verification/OopsVerificationClient.java').read_text()
checks={
 'Local and reasoner verification together': 'new JButton[]{local, reasoner, decide, correction, save}' in p,
 'RDFLib local check preserved': 'RdflibSyntaxValidator.validate(turtle)' in p,
 'OWL 2 DL local check preserved': 'Owl2DlProfileVerifier.check(snapshot)' in p,
 'CQ assessment not part of verification gate': 'CqCoverageAssessor.assess(' not in p,
 'CQs still displayed in separate tab': 'resultTabs.insertTab(CQS_TITLE' in w,
 'Reasoner check moved out of sidebar': 'reviewActions.add(reasonerCheck)' not in w,
 'Post apply reasoner button enabled': 'reasonerCheck.setEnabled(context.modelManager() != null && !reasonerRunning)' in w,
 'Post apply checks current ontology': 'ProposalReasonerValidator.validateCurrent(' in w and 'DetachedOntologySnapshot.currentOntology(activeOntology)' in a,
 'Stale revision guarded': 'stampToCheck.isCurrent(activeProposal, proposalSelectionRevision)' in w,
 'OOPS intentionally hidden': 'new JButton[]{local, reasoner, oops' not in p and 'oops.addActionListener' not in p,
 'OOPS HTTP details captured': 'OOPS! HTTP ' in o,
 'No OOPS network initiated through UI': 'oops.addActionListener' not in p and 'skip.addActionListener' not in p,
 'Reasoner report included in exported verification': 'report.append("Reasoner: ")' in p,
 'No direct ontology changes during checking': 'applyChanges(' not in p,
}
for title,ok in checks.items():
    if not ok: raise SystemExit('FAIL: '+title)
print(f'VERIFICATION UX: {len(checks)} source checks passed')
PYTEST
