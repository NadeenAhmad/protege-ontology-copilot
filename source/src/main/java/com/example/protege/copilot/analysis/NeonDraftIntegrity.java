package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.OWLOntology;

import java.util.HashSet;
import java.util.Set;

/**
 * Safeguards stage-to-stage structural continuity. It does not claim semantic
 * correctness, but prevents a later LLM call from silently replacing a
 * parseable ontology with missing structural entities or asserted logical axioms.
 */
public final class NeonDraftIntegrity {
    private NeonDraftIntegrity() { }

    public static final class Choice {
        private final OntologyGenerator.Result result;
        private final String note;
        private final boolean comparable;
        private String plainNote = "";
        private Choice(OntologyGenerator.Result result, String note, boolean comparable) {
            this.result = result;
            this.note = note;
            this.comparable = comparable;
        }
        public OntologyGenerator.Result result() { return result; }
        public String note() { return note; }
        /** Since 0.9.27: the same in plain words for the review (the note above stays in the run record). */
        public String plainNote() { return plainNote; }
        public boolean comparable() { return comparable; }
    }

    /** Choose the last valid FULL stage that retains the prior stage's entities. */
    public static Choice choose(NeonGptGenerator.Result neon) {
        OntologyGenerator.Result kept = null;
        String keptStage = "";
        StringBuilder notes = new StringBuilder();
        java.util.List<String> unread = new java.util.ArrayList<>();
        java.util.List<String> dropped = new java.util.ArrayList<>();
        int parsedCount = 0;
        for (NeonGptGenerator.StageRecord stage : neon.stages()) {
            String label = stage.name();
            if (!"OWL implementation (Turtle)".equals(label)
                    && !"Formal enrichment".equals(label)
                    && !"Documentation and grounded population".equals(label)) continue;
            OntologyGenerator.Result candidate = OntologyGenerator.parse(
                    NeonGptGenerator.turtleOnly(stage.output()));
            if (!candidate.isParsed()) {
                notes.append(label).append(" did not parse; ");
                unread.add(label);
                continue;
            }
            parsedCount++;
            if (kept != null && !retainsStructuralContent(kept.ontology(), candidate.ontology())) {
                notes.append(label).append(" dropped structural entities or logical axioms from ")
                        .append(keptStage).append("; ");
                dropped.add(label);
                continue;
            }
            kept = candidate;
            keptStage = label;
        }
        if (kept == null) {
            Choice none = new Choice(OntologyGenerator.parse(neon.turtle()),
                    "No OWL stage produced parseable Turtle. All raw stages were archived; "
                    + "syntax repair must be reviewed for content loss.", false);
            none.plainNote = "None of the OWL stages gave Turtle that could be read.";
            return none;
        }
        String note = notes.length() == 0 ? "" : notes.toString().trim()
                + " Retained the last structurally complete stage: " + keptStage + ".";
        Choice choice = new Choice(kept, note, parsedCount > 1);
        StringBuilder plain = new StringBuilder();
        if (!unread.isEmpty()) {
            plain.append("Not used: ").append(join(unread)).append(unread.size() == 1 ? " (its" : " (their")
                    .append(" Turtle could not be read). ");
        }
        if (!dropped.isEmpty()) {
            plain.append("Not used: ").append(join(dropped)).append(dropped.size() == 1 ? " (it" : " (they")
                    .append(" left out classes or axioms of the stage before). ");
        }
        if (plain.length() > 0) plain.append("The draft comes from ").append(keptStage).append('.');
        choice.plainNote = plain.toString().trim();
        return choice;
    }

    private static String join(java.util.List<String> labels) {
        if (labels.size() == 1) return labels.get(0);
        return String.join(", ", labels.subList(0, labels.size() - 1)) + " and " + labels.get(labels.size() - 1);
    }

    /** Prevent silent loss of explicit logical axioms, not merely named entities. */
    public static boolean retainsStructuralContent(OWLOntology before, OWLOntology after) {
        return retainsStructuralEntities(before, after)
                && after.getLogicalAxioms().containsAll(before.getLogicalAxioms());
    }

    /** True if every named class/object/data property in 'before' remains in 'after'. */
    public static boolean retainsStructuralEntities(OWLOntology before, OWLOntology after) {
        return entities(after).containsAll(entities(before));
    }

    public static Set<String> entities(OWLOntology ontology) {
        Set<String> result = new HashSet<>();
        for (org.semanticweb.owlapi.model.OWLClass c : ontology.getClassesInSignature()) {
            if (!c.isOWLThing() && !c.isOWLNothing()) result.add("C:" + c.getIRI());
        }
        for (org.semanticweb.owlapi.model.OWLObjectProperty o : ontology.getObjectPropertiesInSignature()) {
            if (!o.isOWLTopObjectProperty() && !o.isOWLBottomObjectProperty()) result.add("O:" + o.getIRI());
        }
        for (org.semanticweb.owlapi.model.OWLDataProperty d : ontology.getDataPropertiesInSignature()) {
            if (!d.isOWLTopDataProperty() && !d.isOWLBottomDataProperty()) result.add("D:" + d.getIRI());
        }
        return result;
    }
}
