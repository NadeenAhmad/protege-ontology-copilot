#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/src/com/example/protege/copilot/ui" "$TMP/src/com/example/protege/copilot/analysis" "$TMP/classes"
cat > "$TMP/src/com/example/protege/copilot/ui/CopilotContext.java" <<'JAVA'
package com.example.protege.copilot.ui;
import com.example.protege.copilot.model.InputArtifact;
import java.util.*;
final class CopilotContext {
    private final Project project = new Project();
    Project project() { return project; }
    void reportStatus(String message) { }
    void log(String event, Object... fields) { }
    static final class Project {
        private final java.util.List<InputArtifact> inputs = new ArrayList<>();
        private String persona="", keywords="", examples="";
        private final com.example.protege.copilot.model.ProjectRequirements requirements =
                new com.example.protege.copilot.model.ProjectRequirements();
        com.example.protege.copilot.model.ProjectRequirements requirements() { return requirements; }
        java.util.List<InputArtifact> inputs() { return inputs; }
        void addInput(InputArtifact input) { inputs.add(input); }
        void removeInput(InputArtifact input) { inputs.remove(input); }
        java.util.List<String> competencyQuestions() {
            java.util.List<String> questions = new ArrayList<>();
            for (InputArtifact input : inputs) {
                if (input.type() == com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS) {
                    for (String line : input.content().split("\\R")) if (!line.trim().isEmpty()) questions.add(line);
                }
            }
            return questions;
        }
        String neonPersona() { return persona; }
        String neonKeywords() { return keywords; }
        String neonFewShot() { return examples; }
        void setNeonPersona(String value) { persona = value; }
        void setNeonKeywords(String value) { keywords = value; }
        void setNeonFewShot(String value) { examples = value; }
    }
}
JAVA
cat > "$TMP/src/com/example/protege/copilot/analysis/PatternFiles.java" <<'JAVA'
package com.example.protege.copilot.analysis;
public final class PatternFiles {
    public static boolean readable(String text) { return true; }
}
JAVA
cat > "$TMP/src/com/example/protege/copilot/analysis/OntologyFragmentReader.java" <<'JAVA'
package com.example.protege.copilot.analysis;
import java.io.File;
import java.util.List;
import java.util.Collections;
public final class OntologyFragmentReader {
    public static Report read(File file) { return new Report(); }
    public static class Report {
        public String render() { return ""; }
        public boolean isLoaded() { return false; }
        public String ontologyIri() { return ""; }
        public List<String> classLabels() { return Collections.emptyList(); }
        public List<String> objectPropertyLabels() { return Collections.emptyList(); }
        public List<String> dataPropertyLabels() { return Collections.emptyList(); }
        public int axiomCount() { return 0; }
    }
}
JAVA
javac --release 11 -Xlint:all,-serial -encoding UTF-8 -d "$TMP/classes" \
    "$TMP/src/com/example/protege/copilot/ui/CopilotContext.java" \
    "$TMP/src/com/example/protege/copilot/analysis/OntologyFragmentReader.java" \
    "$TMP/src/com/example/protege/copilot/analysis/PatternFiles.java" \
    src/main/java/com/example/protege/copilot/llm/Json.java \
    src/main/java/com/example/protege/copilot/analysis/RigorSchema.java \
    src/main/java/com/example/protege/copilot/model/InputType.java \
    src/main/java/com/example/protege/copilot/model/ProjectRequirements.java \
    src/main/java/com/example/protege/copilot/model/InputArtifact.java \
    src/main/java/com/example/protege/copilot/ui/UiUtils.java \
    src/main/java/com/example/protege/copilot/ui/InputsPanel.java \
    src/main/java/com/example/protege/copilot/ui/CodeView.java \
    src/main/java/com/example/protege/copilot/ui/PatternSearchDialog.java \
    src/main/java/com/example/protege/copilot/ui/Working.java \
    src/main/java/com/example/protege/copilot/ui/CopilotMark.java \
    src/main/java/com/example/protege/copilot/analysis/PatternCatalogue.java \
    test/Step2UiSmoke.java
java -Djava.awt.headless=true -cp "$TMP/classes" com.example.protege.copilot.ui.Step2UiSmoke
