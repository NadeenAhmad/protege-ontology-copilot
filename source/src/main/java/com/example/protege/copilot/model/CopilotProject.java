package com.example.protege.copilot.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Everything the Copilot knows about the project in progress.
 *
 * Held entirely in memory and entirely independent of the active OWL ontology, so
 * the requirements and analysis phases work before any ontology has been created
 * or opened.
 */
public final class CopilotProject {

    private final ProjectRequirements requirements = new ProjectRequirements();
    private final List<InputArtifact> inputs = new ArrayList<>();
    private final List<CompetencyQuestion> competencyQuestions = new ArrayList<>();
    /** CQs an applied Ontogenia draft already answered, so a later run can skip them. */
    private final java.util.Set<String> answeredCqs = new java.util.LinkedHashSet<>();
    private final ExtractionResult extraction = new ExtractionResult();
    private String methodRecommendation = "";
    private String approvedMethod = "";
    // NeOn-GPT generation-stage configuration. These are optional, user-authored
    // research inputs, not provider credentials and never hidden hardcoded facts.
    private String neonPersona = "";
    private String neonKeywords = "";
    private String neonFewShot = "";

    public String neonPersona() { return neonPersona; }
    public void setNeonPersona(String value) { neonPersona = value == null ? "" : value; }
    public String neonKeywords() { return neonKeywords; }
    public void setNeonKeywords(String value) { neonKeywords = value == null ? "" : value; }
    public String neonFewShot() { return neonFewShot; }
    public void setNeonFewShot(String value) { neonFewShot = value == null ? "" : value; }

    public ProjectRequirements requirements() {
        return requirements;
    }

    public List<InputArtifact> inputs() {
        return Collections.unmodifiableList(inputs);
    }

    public void addInput(InputArtifact artifact) {
        inputs.add(artifact);
    }

    public void removeInput(InputArtifact artifact) {
        inputs.remove(artifact);
    }

    public List<InputArtifact> inputsOfType(InputType type) {
        List<InputArtifact> matching = new ArrayList<>();
        for (InputArtifact artifact : inputs) {
            if (artifact.type() == type) {
                matching.add(artifact);
            }
        }
        return matching;
    }

    public boolean hasInputOfType(InputType type) {
        return !inputsOfType(type).isEmpty();
    }

    public boolean isCqAnswered(String question) {
        return answeredCqs.contains(normaliseCq(question));
    }

    public void markCqsAnswered(java.util.Collection<String> questions) {
        for (String question : questions) {
            answeredCqs.add(normaliseCq(question));
        }
    }

    public int answeredCqCount() {
        return answeredCqs.size();
    }

    /** Case, spacing and a trailing question mark do not make a question new. */
    private static String normaliseCq(String question) {
        return question == null ? "" : question.trim().replaceAll("\\s+", " ")
                .replaceAll("[?.!\\s]+$", "").toLowerCase(java.util.Locale.ROOT);
    }

    public List<CompetencyQuestion> competencyQuestions() {
        return Collections.unmodifiableList(competencyQuestions);
    }

    public void setCompetencyQuestions(List<CompetencyQuestion> questions) {
        competencyQuestions.clear();
        if (questions != null) {
            competencyQuestions.addAll(questions);
        }
    }

    /**
     * Re-reads every competency-question input and rebuilds the CQ list, preserving
     * any classification already attached to an identical question.
     */
    public void syncCompetencyQuestionsFromInputs() {
        List<CompetencyQuestion> previous = new ArrayList<>(competencyQuestions);
        List<CompetencyQuestion> rebuilt = new ArrayList<>();
        for (InputArtifact artifact : inputsOfType(InputType.COMPETENCY_QUESTIONS)) {
            for (String line : artifact.content().split("\\R")) {
                String cleaned = stripListMarker(line);
                if (cleaned.isEmpty()) {
                    continue;
                }
                rebuilt.add(reuseClassification(cleaned, previous));
            }
        }
        competencyQuestions.clear();
        competencyQuestions.addAll(rebuilt);
    }

    private static CompetencyQuestion reuseClassification(String text,
                                                          List<CompetencyQuestion> previous) {
        for (CompetencyQuestion old : previous) {
            if (old.text().equalsIgnoreCase(text) && old.isClassified()) {
                return old;
            }
        }
        return new CompetencyQuestion(text);
    }

    /** Delegates to {@link InputArtifact}, so the count and the parse never diverge. */
    private static String stripListMarker(String line) {
        return InputArtifact.stripListMarker(line);
    }

    public ExtractionResult extraction() {
        return extraction;
    }

    /**
     * The generation method the user has explicitly approved.
     *
     * Kept separate from the recommendation: the recommender proposes, the user
     * decides, and downstream steps should key off this rather than off whatever
     * the rules happened to rank first.
     */
    public String approvedMethod() {
        return approvedMethod;
    }

    public void setApprovedMethod(String approvedMethod) {
        this.approvedMethod = approvedMethod == null ? "" : approvedMethod;
    }

    public String methodRecommendation() {
        return methodRecommendation;
    }

    public void setMethodRecommendation(String methodRecommendation) {
        this.methodRecommendation = methodRecommendation == null ? "" : methodRecommendation;
    }

    /** Total words across all inputs - used to warn before a large LLM payload. */
    public int totalInputWords() {
        int total = 0;
        for (InputArtifact artifact : inputs) {
            total += artifact.approximateWordCount();
        }
        return total;
    }
}
