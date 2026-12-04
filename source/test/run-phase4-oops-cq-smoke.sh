#!/usr/bin/env bash
# Fully offline verification of OOPS! XML safety, explicit consent, review revision,
# and heuristic CQ signature screening against OWLAPI-shaped test doubles.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/phase4-oops-cq-tests
javac --release 11 -encoding UTF-8 -d target/phase4-oops-cq-tests \
  $(find test/phase4-cq-stubs -name '*.java' -print) \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/OopsXmlParser.java \
  src/main/java/com/example/protege/copilot/verification/OopsPitfall.java \
  src/main/java/com/example/protege/copilot/verification/OopsVerificationClient.java \
  src/main/java/com/example/protege/copilot/verification/CqCoverageAssessor.java \
  src/main/java/com/example/protege/copilot/verification/VerificationReviewSession.java \
  test/Phase4CqCoverageSmoke.java \
  test/Phase4OopsVerificationSmoke.java \
  test/Phase4ReviewAndOopsSmoke.java
java -cp target/phase4-oops-cq-tests Phase4CqCoverageSmoke
java -cp target/phase4-oops-cq-tests Phase4OopsVerificationSmoke
java -cp target/phase4-oops-cq-tests Phase4ReviewAndOopsSmoke
