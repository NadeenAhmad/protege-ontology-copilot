package com.example.protege.copilot.model;

/**
 * The kinds of requirement input the Copilot can ingest before any ontology exists.
 */
public enum InputType {

    COMPETENCY_QUESTIONS(
            "Competency questions",
            "One question per line. These drive scope and are classified on two axes."),

    USER_STORIES(
            "User stories",
            "Free text, typically \"As a <role> I want <goal> so that <benefit>\"."),

    DB_SCHEMA(
            "Relational schema",
            "SQL: CREATE TABLE statements, or a .sql file (RIGOR's JSON format works too)."),

    ONTOLOGY_FRAGMENT(
            "Ontology to reuse",
            "An OWL/RDF file to reuse or align with. Parsed read-only, never merged automatically."),

    DOMAIN_DOCUMENT(
            "Domain documentation",
            "Any supporting prose: standards, glossaries, manuals, papers."),

    DESIGN_PATTERNS(
            "Ontology design patterns",
            "Content ODPs for Ontogenia: one OWL/RDF file per pattern. Sent verbatim "
            + "inside the Ontogenia prompt.");

    private final String label;
    private final String hint;

    InputType(String label, String hint) {
        this.label = label;
        this.hint = hint;
    }

    public String label() {
        return label;
    }

    public String hint() {
        return hint;
    }

    @Override
    public String toString() {
        return label;
    }
}
