#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/stubs/com/example/protege/copilot/model" "$TMP/classes"
# Minimal stub for the planner's unrelated project-prompt entry point.
cat > "$TMP/stubs/com/example/protege/copilot/model/CopilotProject.java" <<'JAVA'
package com.example.protege.copilot.model;
public class CopilotProject {
    public Requirements requirements() { return new Requirements(); }
    public static class Requirements {
        public String toPromptBlock() { return ""; }
    }
}
JAVA
javac --release 11 -d "$TMP/classes" \
  "$TMP/stubs/com/example/protege/copilot/model/CopilotProject.java" \
  src/main/java/com/example/protege/copilot/llm/Json.java \
  src/main/java/com/example/protege/copilot/analysis/DirectEditPlanner.java \
  test/ControlledRemovalSmokeTest.java
java -ea -cp "$TMP/classes" com.example.protege.copilot.analysis.ControlledRemovalSmokeTest
# Static guards: deletions are RemoveAxiom rows of asserted axioms of the active ontology.
BUILDER=src/main/java/com/example/protege/copilot/analysis/DirectEditProposalBuilder.java
grep -q 'case "remove_subclass"' "$BUILDER"
grep -q 'case "delete_entity"' "$BUILDER"
grep -q 'case "add_label"' "$BUILDER"
grep -q 'case "add_comment"' "$BUILDER"
grep -q 'new RemoveAxiom(ontology, assertedAxiom)' "$BUILDER"
grep -q 'new ProposedChange(ProposedChange.Kind.REMOVE' "$BUILDER"
grep -q 'assertedNamedLink(ontology, child, parent)' "$BUILDER"
grep -q 'comes from an imported ontology' "$BUILDER"
grep -q 'Confirm ontology removal' src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
echo 'CONVERSATIONAL EDIT OWLAPI CODE PATH GUARDS PASSED'
