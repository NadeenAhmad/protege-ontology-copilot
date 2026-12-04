#!/usr/bin/env bash
# Ontology Copilot — non-installing exact-Protégé verification.
# This script DOES NOT modify or replace any installed plug-in.
set -euo pipefail
cd "$(dirname "$0")"
PROTEGE_APP="${1:-${PROTEGE_APP:-/Applications/Protégé.app}}"
export PROTEGE_APP
LOGDIR="${PWD}/verification-logs"
mkdir -p "$LOGDIR"
LOG="$LOGDIR/build-and-tests.log"
JAR='target/protege-ontology-copilot-0.9.39.jar'

cat <<EOF
Ontology Copilot — Protégé 5.6.7 verification
App: $PROTEGE_APP
Log: $LOG
Will NOT install or replace your existing plugin.
EOF
if [[ ! -d "$PROTEGE_APP/Contents/bundles" ]]; then
  echo "ERROR: Protégé bundles not found. Pass the full path to your Protégé.app:" >&2
  echo '  bash verify-on-mac.sh "/path/to/Protégé.app"' >&2
  exit 2
fi
if ! command -v javac >/dev/null 2>&1; then
  echo 'ERROR: a JDK with javac is required (Java 11+ recommended).' >&2
  exit 2
fi
if ! command -v python3 >/dev/null 2>&1 || ! python3 -I -c 'import pandas' >/dev/null 2>&1; then
  echo 'ERROR: Python 3 and the pandas package are needed for the Ontogenia reference comparison.' >&2
  echo 'Install them into an appropriate Python environment, then rerun this script.' >&2
  exit 2
fi
{
  echo "Test started: $(date -u)"
  echo "Protégé app: $PROTEGE_APP"
  echo '== Exact-runtime build and embedded regression tests =='
  bash build.sh
  echo '== NeOn-GPT bounded verification-and-repair policy =='
  bash test/run-neon-auto-repair-smoke.sh
  echo '== OOPS! in the Checks tab (asked once); the file / OWL 2 DL / reasoner engine unchanged =='
  bash test/run-oops-deferred-smoke.sh
  echo '== OOPS! client: reader, the copy that is sent, Skip and time limit (offline) =='
  bash test/run-oops-client-smoke.sh
  echo '== OOPS! repair of critical pitfalls: one request, checked, first draft kept (fake model) =='
  bash test/run-oops-repair-smoke.sh
  echo '== Plain causes and one-click fixes; the cause in NeOn-GPT and RIGOR-Lite requests =='
  bash test/run-draft-problem-smoke.sh
  echo '== OOPS XML class linkage contract == '
  bash test/run-oops-osgi-xml-smoke.sh
  echo '== RDFLib syntax verification tests =='
  bash test/run-phase2-structural-verification.sh
  if [[ "${PHASE2_OWL_RUNTIME_TEST:-0}" == "1" ]]; then
    echo '== Optional real OWLAPI detached/profile smoke test =='
    bash test/run-phase2-owl-runtime-smoke.sh "$PROTEGE_APP"
  fi
  echo '== Phase 3 detached reasoner / stale report tests =='
  bash test/run-phase3-reasoner-smoke.sh
  echo '== v0.9.5 reasoner explanations (real OWLAPI + HermiT from this Protégé) =='
  bash test/run-reasoner-explain-smoke.sh
  if [[ "${RIGOR_E2E_TEST:-0}" == "1" ]]; then
    echo '== Optional RIGOR-Lite end-to-end UI run (stand-in model on a free local port) =='
    bash test/run-rigor-lite-e2e.sh
  fi
  if [[ "${PHASE3_OWL_RUNTIME_TEST:-0}" == "1" ]]; then
    echo '== Optional real OWLAPI and complete DL reasoner smoke test =='
    PHASE3_REQUIRE_REAL_REASONER=1 bash test/run-phase3-reasoner-runtime-smoke.sh "$PROTEGE_APP"
  fi
  echo '== Phase 4 OOPS! / CQ / consent / expert review checks =='
  bash test/run-phase4-oops-cq-smoke.sh
  if [[ "${PHASE4_OWL_RUNTIME_TEST:-0}" == "1" ]]; then
    echo '== Optional real OWLAPI CQ signature smoke test =='
    bash test/run-phase4-owl-runtime-smoke.sh "$PROTEGE_APP"
  fi
  echo '== Phase 5 correction planning / revision guard checks =='
  bash test/run-phase5-correction-smoke.sh
  if [[ "${PHASE5_OWL_RUNTIME_TEST:-0}" == "1" ]]; then
    echo '== Optional REAL OWLAPI correction preview/OWL profile smoke test =='
    bash test/run-phase5-owl-runtime-smoke.sh "$PROTEGE_APP"
  fi
  echo '== Phase 6 UI integration and Apply gate contracts =='
  bash test/run-phase6-ui-integration-smoke.sh
  echo '== Phase 7 original Turtle and review lifecycle checks =='
  bash test/run-phase7-review-context-smoke.sh
  bash test/run-phase7-review-lifecycle-smoke.sh
  echo '== CQ advisory Apply and Review-button hotfix == '
  bash test/run-cq-advisory-hotfix-smoke.sh
  echo '== Independent offline regression checks =='
  bash test/run-phase4-offline-regression.sh
  echo '== Validate compiled plugin archive =='
  unzip -tqq "$JAR"
  for entry in \
    META-INF/MANIFEST.MF \
    plugin.xml \
    com/example/protege/copilot/OntologyCopilotView.class \
    com/example/protege/copilot/analysis/NeonGptGenerator.class     com/example/protege/copilot/analysis/NeonAutoRepair.class \
    com/example/protege/copilot/analysis/OntogeniaGenerator.class \
    com/example/protege/copilot/verification/DetachedOntologySnapshot.class     com/example/protege/copilot/verification/DetachedReasonerVerifier.class     com/example/protege/copilot/verification/ReasonerResultFreshness.class \
    com/example/protege/copilot/verification/Owl2DlProfileVerifier.class \
    com/example/protege/copilot/verification/RdflibSyntaxValidator.class \
    com/example/protege/copilot/verification/OopsXmlParser.class \
    com/example/protege/copilot/verification/OopsVerificationClient.class \
    com/example/protege/copilot/verification/CqCoverageAssessor.class \
    com/example/protege/copilot/verification/VerificationReviewSession.class \
    com/example/protege/copilot/verification/VerificationCorrectionPlanner.class \
    com/example/protege/copilot/verification/VerificationApplyPolicy.class \
    com/example/protege/copilot/verification/GeneratedTurtleReviewContext.class \
    com/example/protege/copilot/ui/VerificationPanel.class \
    verification/rdflib_validate.py; do
    if ! jar tf "$JAR" | grep -Fxq "$entry"; then
      echo "ERROR: compiled JAR missing $entry" >&2
      exit 1
    fi
  done
  unzip -p "$JAR" plugin.xml | grep -Fq 'Ontology Copilot (0.9.39)'
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$JAR"
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$JAR"
  fi
  bash test/run-verification-ux-smoke.sh
  echo 'PASS: exact-runtime build, available offline regressions, plugin structure and release name.'
  echo 'NOT VERIFIED: real Protégé GUI, Apply/Discard/Undo, live LLM runs. OOPS! tested with a fake service only.'
  if [[ "${PHASE3_OWL_RUNTIME_TEST:-0}" != "1" ]]; then
    echo 'Complete DL reasoner runtime smoke not run (opt in with PHASE3_OWL_RUNTIME_TEST=1).'
  fi
  if [[ "${PHASE5_OWL_RUNTIME_TEST:-0}" != "1" ]]; then
    echo 'Real OWLAPI Phase 5 correction smoke not run (opt in with PHASE5_OWL_RUNTIME_TEST=1).'
  fi
  if [[ "${PHASE4_OWL_RUNTIME_TEST:-0}" != "1" ]]; then
    echo 'Optional legacy CQ-assessor smoke not run (no longer part of Verification; opt in with PHASE4_OWL_RUNTIME_TEST=1).'
  fi
  if [[ "${PHASE2_OWL_RUNTIME_TEST:-0}" != "1" ]]; then
    echo 'Real OWL 2 DL engine runtime smoke not run (opt in with PHASE2_OWL_RUNTIME_TEST=1).'
  fi
  echo 'No installation performed. To install, quit Protégé and run: bash install.sh (see README.md).'
} 2>&1 | tee "$LOG"
