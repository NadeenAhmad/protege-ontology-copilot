#!/usr/bin/env bash
# Offline Java 11 contract checks against OWLAPI-shaped test doubles; NEVER mutates a real ontology.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/phase5-correction-doubles
javac --release 11 -encoding UTF-8 -d target/phase5-correction-doubles \
  $(find test/phase2-owl-stubs -name '*.java' ! -path '*/com/example/protege/copilot/model/ChangeProposal.java' -print) \
  src/main/java/com/example/protege/copilot/model/ChangeProposal.java \
  src/main/java/com/example/protege/copilot/model/ProposedChange.java \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/VerificationReviewSession.java \
  src/main/java/com/example/protege/copilot/verification/DetachedOntologySnapshot.java \
  src/main/java/com/example/protege/copilot/verification/Owl2DlProfileVerifier.java \
  src/main/java/com/example/protege/copilot/verification/DetachedReasonerVerifier.java \
  src/main/java/com/example/protege/copilot/verification/AxiomText.java \
  src/main/java/com/example/protege/copilot/verification/VerificationCorrectionPlanner.java \
  test/Phase5CorrectionSmoke.java
java -cp target/phase5-correction-doubles Phase5CorrectionSmoke
