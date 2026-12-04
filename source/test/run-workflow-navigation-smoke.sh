#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
DIR="$(mktemp -d)"
trap 'rm -rf "$DIR"' EXIT
javac --release 11 -encoding UTF-8 -d "$DIR" \
    src/main/java/com/example/protege/copilot/model/InputType.java \
    src/main/java/com/example/protege/copilot/analysis/Methodology.java \
    src/main/java/com/example/protege/copilot/ui/WorkflowStepRouting.java \
    test/WorkflowStepRoutingSmoke.java
java -cp "$DIR" com.example.protege.copilot.ui.WorkflowStepRoutingSmoke
# Compile-time traceability: asserted label occurs in the actual NeOn method workflow.
grep -Fq '"2. Add optional context and reuse"' src/main/java/com/example/protege/copilot/analysis/Methodology.java
grep -Fq '"2. Add CQs and design patterns"' src/main/java/com/example/protege/copilot/analysis/Methodology.java
grep -Fq '"2. Add schema and context"' src/main/java/com/example/protege/copilot/analysis/Methodology.java
# Guard the production CardLayout branch, not only the stand-alone router.
# Since 0.9.26 steps are routed by position: step index 1 is the Inputs page for every method.
grep -Fq 'if (index == 1) {' src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
grep -Fq 'workCards.show(workArea, CARD_INPUTS)' src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
