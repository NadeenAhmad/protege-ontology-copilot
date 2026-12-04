package com.example.protege.copilot.model;

import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One human-reviewable row in a Copilot change proposal.
 *
 * <p>A row may contain several low-level OWLAPI changes. For example, creating
 * a class can require a declaration axiom, a label annotation and optionally a
 * comment. The user should review that as one modelling action, not as three
 * unrelated implementation details.</p>
 */
public final class ProposedChange {

    public enum Kind {
        ADD,
        REMOVE,
        MODIFY
    }

    private final Kind kind;
    private final String summary;
    private final String currentOntology;
    private final String proposedOntology;
    private final String formalSyntax;
    private final List<OWLOntologyChange> ontologyChanges;
    private boolean selected = true;
    private List<String> origins = Collections.emptyList();

    public ProposedChange(Kind kind,
                          String summary,
                          String currentOntology,
                          String proposedOntology,
                          String formalSyntax,
                          List<OWLOntologyChange> ontologyChanges) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.summary = clean(summary);
        this.currentOntology = clean(currentOntology);
        this.proposedOntology = clean(proposedOntology);
        this.formalSyntax = clean(formalSyntax);
        this.ontologyChanges = Collections.unmodifiableList(
                new ArrayList<>(Objects.requireNonNull(ontologyChanges, "ontologyChanges")));
    }

    public Kind kind() {
        return kind;
    }

    public String summary() {
        return summary;
    }

    public String currentOntology() {
        return currentOntology;
    }

    public String proposedOntology() {
        return proposedOntology;
    }

    public String formalSyntax() {
        return formalSyntax;
    }

    public List<OWLOntologyChange> ontologyChanges() {
        return ontologyChanges;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    /** Where this change came from, e.g. the Ontogenia step and its CQs; empty when unknown. */
    public List<String> origins() {
        return origins;
    }

    public void setOrigins(List<String> notes) {
        origins = notes == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(notes));
    }

    public int owlChangeCount() {
        return ontologyChanges.size();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
