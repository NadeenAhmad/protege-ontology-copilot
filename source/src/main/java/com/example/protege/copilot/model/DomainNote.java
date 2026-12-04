package com.example.protege.copilot.model;

/**
 * A piece of domain information that is neither a concept nor a relationship but
 * still constrains the design: a rule, a cardinality, a unit, a standard, an
 * assumption worth recording before it is forgotten.
 */
public final class DomainNote {

    private final String heading;
    private final String detail;
    private final String source;

    public DomainNote(String heading, String detail, String source) {
        this.heading = heading == null ? "" : heading.trim();
        this.detail = detail == null ? "" : detail.trim();
        this.source = source == null ? "" : source.trim();
    }

    public String heading() {
        return heading;
    }

    public String detail() {
        return detail;
    }

    public String source() {
        return source;
    }

    @Override
    public String toString() {
        return heading.isEmpty() ? detail : heading + " - " + detail;
    }
}
