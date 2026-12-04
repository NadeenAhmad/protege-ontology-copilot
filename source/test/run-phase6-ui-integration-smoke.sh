#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/phase6-policy
javac --release 11 -encoding UTF-8 -d target/phase6-policy \
    src/main/java/com/example/protege/copilot/verification/VerificationApplyPolicy.java \
    test/Phase6ApplyPolicySmoke.java
java -cp target/phase6-policy Phase6ApplyPolicySmoke
python3 - <<'PY'
from pathlib import Path
base=Path('src/main/java/com/example/protege/copilot')
workspace=(base/'ui/CopilotWorkspace.java').read_text()
panel=(base/'ui/VerificationPanel.java').read_text()
analysis=(base/'ui/AnalysisPanel.java').read_text()
checks={
  # Since 0.9.28 the Verification panel is the engine of the Checks tab, which replaces its tab.
  'Quality check tab present':'resultTabs.addTab(QUALITY_TITLE, checksPanel)' in workspace and 'new ChecksPanel(checksSource(), oopsPanel)' in workspace,
  # Since 0.9.26 Apply waits for the checks, then lists what they found once (it no longer blocks on them).
  'Apply waits for finished checks':'VerificationApplyPolicy.canApplyAfterChecks(' in workspace and 'verificationPanel.readyForInformedOverride()' in workspace,
  'Findings listed at the mutation point':'List<String> warnings = applyWarnings();' in workspace and '"Apply anyway"' in workspace and 'verificationPanel.warnings()' in workspace,
  'Reasoner result listed before Apply':'case INCONSISTENT:' in workspace and 'reasonerDone' in workspace,
  'Detected ontology changes invalidate results':'observedManager.addOntologyChangeListener(observedChanges)' in workspace,
  'Listener removed on discard/dispose':'detachOntologyListener();' in workspace,
  'Selected rows reset verification':'verificationPanel.selectionChanged();' in workspace,
  'Post Apply fresh verification':'verificationPanel.afterApply();' in workspace,
  'Corrections returned to Change Preview':'showProposal(plan.proposal(), true);' in workspace,
  'Original Turtle forwarded for syntax validation':'generatedTurtleSink.accept(result.turtle())' in analysis,
  'OWL profile verification':'Owl2DlProfileVerifier.check(snapshot)' in panel,
  'CQ screening excluded from ontology verification':'CqCoverageAssessor.assess(' not in panel and 'CQS_TITLE' in workspace,
  'RDFLib syntax validation':'RdflibSyntaxValidator.validate(turtle)' in panel,
  # Since 0.9.28 OOPS! runs from its own tab (OopsCheck / OopsPanel), never from the Verification tab.
  'OOPS! in its own tab, not in Verification':'OopsVerificationClient' not in panel and 'oops.addActionListener' not in panel
      and 'new OopsPanel(oopsCheck)' in workspace,
  'Stale async results rejected':'revision != review.revision()' in panel,
  'Human decisions':'f.decide(choice, reason)' in panel,
  'Corrections are planner-based':'VerificationCorrectionPlanner.prepare(' in panel,
  'Formal issues nonwaivable':'if (f.hardBlock())' in panel,
  'Review export includes decisions':'reportText()' in panel and 'f.justification()' in panel,
  'No direct apply inside VerificationPanel':'applyChanges(' not in panel,
}
for name, ok in checks.items():
    if not ok: raise SystemExit('FAIL: '+name)
print(f'PHASE 6 SOURCE WIRING: {len(checks)} contract checks passed')
PY
