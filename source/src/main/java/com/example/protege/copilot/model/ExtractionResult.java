package com.example.protege.copilot.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What the analysis pass found: candidate concepts, relationships and domain notes. */
public final class ExtractionResult {

    private final List<CandidateConcept> concepts = new ArrayList<>();
    private final List<CandidateRelationship> relationships = new ArrayList<>();
    private final List<DomainNote> domainNotes = new ArrayList<>();
    private String producedBy = "";
    private String summary = "";

    public List<CandidateConcept> concepts() {
        return Collections.unmodifiableList(concepts);
    }

    public List<CandidateRelationship> relationships() {
        return Collections.unmodifiableList(relationships);
    }

    public List<DomainNote> domainNotes() {
        return Collections.unmodifiableList(domainNotes);
    }

    public void addConcept(CandidateConcept concept) {
        // Merge duplicates by case-insensitive label rather than listing them twice.
        for (CandidateConcept existing : concepts) {
            if (existing.label().equalsIgnoreCase(concept.label())) {
                existing.addMentions(concept.mentions());
                return;
            }
        }
        concepts.add(concept);
    }

    public void addRelationship(CandidateRelationship relationship) {
        for (CandidateRelationship existing : relationships) {
            if (existing.subject().equalsIgnoreCase(relationship.subject())
                    && existing.predicate().equalsIgnoreCase(relationship.predicate())
                    && existing.object().equalsIgnoreCase(relationship.object())) {
                return;
            }
        }
        relationships.add(relationship);
    }

    public void addDomainNote(DomainNote note) {
        domainNotes.add(note);
    }

    /** "heuristic" or the model name. */
    public String producedBy() {
        return producedBy;
    }

    public void setProducedBy(String producedBy) {
        this.producedBy = producedBy == null ? "" : producedBy;
    }

    public String summary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary == null ? "" : summary;
    }

    public boolean isEmpty() {
        return concepts.isEmpty() && relationships.isEmpty() && domainNotes.isEmpty();
    }

    public void clear() {
        concepts.clear();
        relationships.clear();
        domainNotes.clear();
        producedBy = "";
        summary = "";
    }

    /** Sorts concepts by mention count, most-supported first. */
    public void sortConceptsBySupport() {
        concepts.sort((a, b) -> {
            int byMentions = Integer.compare(b.mentions(), a.mentions());
            return byMentions != 0 ? byMentions : a.label().compareToIgnoreCase(b.label());
        });
    }
}
