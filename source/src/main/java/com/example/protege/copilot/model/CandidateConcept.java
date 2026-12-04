package com.example.protege.copilot.model;

/**
 * A concept the Copilot proposes as a candidate class, with the evidence that
 * produced it. Nothing here is committed to the ontology until the user accepts it.
 */
public final class CandidateConcept {

    private String label;
    private final String originalLabel;
    private String note;
    /** IRI when this concept already exists in the ontology; empty when it is new. */
    private String existingIri = "";
    private final String evidence;
    private final String source;
    private int mentions;
    private boolean accepted;

    public CandidateConcept(String label, String note, String evidence, String source, int mentions) {
        this.label = label == null ? "" : label.trim();
        this.originalLabel = this.label;
        this.note = note == null ? "" : note;
        this.evidence = evidence == null ? "" : evidence;
        this.source = source == null ? "" : source;
        this.mentions = Math.max(mentions, 1);
    }

    public String label() {
        return label;
    }

    /** Renames the concept. For an existing entity this becomes an rdfs:label edit. */
    public void setLabel(String label) {
        this.label = label == null ? "" : label.trim();
    }

    /** The label as first loaded, so a rename can be detected. */
    public String originalLabel() {
        return originalLabel;
    }

    public boolean isRenamed() {
        return !label.equals(originalLabel);
    }

    /** Non-empty when this concept is already in the ontology. */
    public String existingIri() {
        return existingIri;
    }

    public void setExistingIri(String existingIri) {
        this.existingIri = existingIri == null ? "" : existingIri;
    }

    public boolean isExisting() {
        return !existingIri.isEmpty();
    }

    /** Why this is a candidate, or a gloss of what it means. */
    public String note() {
        return note;
    }

    public void setNote(String note) {
        this.note = note == null ? "" : note;
    }

    /** The snippet of input it was drawn from. */
    public String evidence() {
        return evidence;
    }

    /** Which input artifact, or the model name. */
    public String source() {
        return source;
    }

    public int mentions() {
        return mentions;
    }

    public void addMentions(int extra) {
        this.mentions += Math.max(extra, 0);
    }

    public boolean isAccepted() {
        return accepted;
    }

    public void setAccepted(boolean accepted) {
        this.accepted = accepted;
    }

    /** CamelCase form suitable for an OWL class name. */
    public String toClassName() {
        StringBuilder out = new StringBuilder();
        for (String word : label.split("[^\\p{L}\\p{N}]+")) {
            if (word.isEmpty()) {
                continue;
            }
            out.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                out.append(word.substring(1));
            }
        }
        return out.length() == 0 ? "UnnamedConcept" : out.toString();
    }

    @Override
    public String toString() {
        return label;
    }
}
