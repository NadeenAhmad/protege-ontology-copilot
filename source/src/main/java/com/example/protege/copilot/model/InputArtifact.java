package com.example.protege.copilot.model;

import java.util.Objects;

/**
 * One piece of user-supplied input, plus the user's own account of what it is and
 * how the Copilot should treat it.
 *
 * That second part matters: the same table schema might be authoritative structure
 * to mirror, or a legacy artefact to migrate away from. Only the user knows which,
 * so we capture it rather than inferring it.
 */
public final class InputArtifact {

    private InputType type;
    private String name;
    private String content;
    private String userExplanation;
    private String sourcePath;

    public InputArtifact(InputType type, String name, String content) {
        this.type = Objects.requireNonNull(type, "type");
        this.name = name == null ? "" : name;
        this.content = content == null ? "" : content;
        this.userExplanation = "";
        this.sourcePath = "";
    }

    public InputType type() {
        return type;
    }

    public void setType(InputType type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    public String content() {
        return content;
    }

    public void setContent(String content) {
        this.content = content == null ? "" : content;
    }

    /** The user's description of what this input represents and how to use it. */
    public String userExplanation() {
        return userExplanation;
    }

    public void setUserExplanation(String userExplanation) {
        this.userExplanation = userExplanation == null ? "" : userExplanation;
    }

    public String sourcePath() {
        return sourcePath;
    }

    public void setSourcePath(String sourcePath) {
        this.sourcePath = sourcePath == null ? "" : sourcePath;
    }

    public boolean hasContent() {
        return !content.trim().isEmpty();
    }

    public int approximateWordCount() {
        String trimmed = content.trim();
        return trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
    }

    /**
     * Number of non-empty lines, after list markers are stripped.
     *
     * For competency questions this is the count that matters - "12 words" tells you
     * nothing about whether your CQs landed, whereas "4 questions" does.
     */
    public int lineItemCount() {
        int count = 0;
        for (String line : content.split("\\R")) {
            if (!stripListMarker(line).isEmpty()) {
                count++;
            }
        }
        return count;
    }

    /** Removes leading bullets and numbering; mirrors CopilotProject's CQ parsing. */
    public static String stripListMarker(String line) {
        String cleaned = line.trim();
        cleaned = cleaned.replaceFirst("^[-*\u2022]\\s+", "");
        cleaned = cleaned.replaceFirst("^(?:CQ)?\\s*\\d+[.)]\\s*", "");
        return cleaned.trim();
    }

    /** How much material this artifact holds, counted in whatever unit suits it. */
    public String sizeLabel() {
        switch (type) {
            case COMPETENCY_QUESTIONS: {
                int count = lineItemCount();
                return count + (count == 1 ? " question" : " questions");
            }
            case USER_STORIES: {
                int count = lineItemCount();
                return count + (count == 1 ? " line" : " lines");
            }
            case DESIGN_PATTERNS:
                // OWL source has no meaningful word count; size is what costs tokens.
                return (content.length() + 1023) / 1024 + " KB";
            default:
                return approximateWordCount() + " words";
        }
    }

    /** Short one-line summary for list rendering. */
    public String summary() {
        String base = name.isEmpty() ? type.label() : name;
        return base + "  ·  " + type.label() + "  ·  " + sizeLabel();
    }

    @Override
    public String toString() {
        return summary();
    }
}
