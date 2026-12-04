package com.example.protege.copilot.model;

/**
 * A proposed relationship between two candidate concepts - the raw material for an
 * object property with a domain and range.
 */
public final class CandidateRelationship {

    private final String subject;
    private String predicate;
    private final String originalPredicate;
    private final String object;
    /** IRI when this property already exists in the ontology; empty when it is new. */
    private String existingIri = "";
    private final String evidence;
    private final String source;
    private boolean accepted;

    public CandidateRelationship(String subject, String predicate, String object,
                                 String evidence, String source) {
        this.subject = nullSafe(subject);
        this.predicate = nullSafe(predicate);
        this.originalPredicate = this.predicate;
        this.object = nullSafe(object);
        this.evidence = nullSafe(evidence);
        this.source = nullSafe(source);
    }

    public String subject() {
        return subject;
    }

    public String predicate() {
        return predicate;
    }

    public void setPredicate(String predicate) {
        this.predicate = nullSafe(predicate);
    }

    public String originalPredicate() {
        return originalPredicate;
    }

    public boolean isRenamed() {
        return !predicate.equals(originalPredicate);
    }

    public String existingIri() {
        return existingIri;
    }

    public void setExistingIri(String existingIri) {
        this.existingIri = existingIri == null ? "" : existingIri;
    }

    public boolean isExisting() {
        return !existingIri.isEmpty();
    }

    public String object() {
        return object;
    }

    public String evidence() {
        return evidence;
    }

    public String source() {
        return source;
    }

    public boolean isAccepted() {
        return accepted;
    }

    public void setAccepted(boolean accepted) {
        this.accepted = accepted;
    }

    /** lowerCamelCase form suitable for an OWL object property name. */
    public String toPropertyName() {
        String[] words = predicate.split("[^\\p{L}\\p{N}]+");
        StringBuilder out = new StringBuilder();
        boolean first = true;
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (first) {
                out.append(Character.toLowerCase(word.charAt(0)));
                first = false;
            } else {
                out.append(Character.toUpperCase(word.charAt(0)));
            }
            if (word.length() > 1) {
                out.append(word.substring(1));
            }
        }
        return out.length() == 0 ? "relatedTo" : out.toString();
    }

    public String render() {
        return subject + "  --" + predicate + "->  " + object;
    }

    @Override
    public String toString() {
        return render();
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value.trim();
    }
}
