#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PYTEST'
from pathlib import Path
b=Path('src/main/java/com/example/protege/copilot')
p=(b/'ui/VerificationPanel.java').read_text()
w=(b/'ui/CopilotWorkspace.java').read_text()
a=(b/'ui/AnalysisPanel.java').read_text()
assert 'new JButton[]{local, reasoner, decide, correction, save}' in p
assert 'oops.addActionListener' not in p
assert 'skip.addActionListener' not in p
assert ' | OOPS!:' not in p
assert 'review.oopsStatus() == VerificationReviewSession.OopsStatus.STALE' not in p[p.index('boolean blocksApply()'):p.index('private void invalidateAndCheck()')]
# Since 0.9.28 OOPS! is no longer deferred: it has its own tab, asks once, and never runs from Verification.
o=(b/'ui/OopsCheck.java').read_text()
c=(b/'ui/OopsConsent.java').read_text()
assert 'OopsConsent.allowed()' in o and 'transportForTests' in o and 'ANSWER_LIMIT_MS = 300_000' in o
assert 'isHeadless()' in c and 'return Answer.NO' in c
assert 'new OopsPanel(oopsCheck)' in w and 'askOopsOnce(proposal)' in w
assert 'new ChecksPanel(checksSource(), oopsPanel)' in w and 'oopsPanel.setEmbedded(true)' in w
assert 'RDFLib: ' in p and 'OWL 2 DL: ' in p
assert 'Owl2DlProfileVerifier.check(snapshot)' in p
assert 'RdflibSyntaxValidator.validate(turtle)' in p
assert 'reasonerStatus' in p
assert 'NeonAutoRepair.run(originalDraft,' in a
assert 'NeonAutoRepair.MAX_ATTEMPTS' not in w or 'canApplyWithWarnings' in w
# Since 0.9.26 Apply waits for the checks, then lists their findings once (no repair-count gate).
assert 'VerificationApplyPolicy.canApplyAfterChecks(' in w
assert '"Apply anyway"' in w and 'UiUtils.showOptionDialog' in w
print('OOPS! IN CHECKS / LOCAL VERIFICATION ENGINE / AUTO-REPAIR UI CONTRACT: 18 checks passed')
PYTEST
