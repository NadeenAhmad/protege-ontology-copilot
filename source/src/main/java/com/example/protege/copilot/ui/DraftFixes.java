package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.DraftProblemExplainer;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.List;

/**
 * Since 0.9.28: the draft's problems in plain words, for the yellow box and Apply's list. "The same IRI is used as
 * both an object property and a data property: …" becomes one sentence per property that names the cause ("hasLocation
 * is a link to another thing, but its range xsd:string is a value …"). Other problems keep their text.
 */
final class DraftFixes {
    /**
     * Since 0.9.29: a note that is good news ("The checks passed.") starts with this. It is shown as a green line
     * next to the note box, never inside it: a ⚠ box saying "The checks passed" worried people for nothing.
     */
    static final String PASSED_PREFIX = "✓ ";

    /**
     * Since 0.9.29: the classes and properties the ticked rows use but nobody declares (not the rows, not the open
     * ontology or its imports). OWL 2 DL requires a declaration; "Declare them" adds them.
     */
    static List<org.semanticweb.owlapi.model.OWLEntity> undeclared(ChangeProposal value) {
        List<org.semanticweb.owlapi.model.OWLEntity> out = new ArrayList<>();
        if (value == null) return out;
        java.util.Set<org.semanticweb.owlapi.model.OWLEntity> declared = new java.util.HashSet<>();
        java.util.Set<org.semanticweb.owlapi.model.OWLEntity> used = new java.util.LinkedHashSet<>();
        for (OWLOntologyChange c : value.selectedOntologyChanges()) {
            if (!(c instanceof org.semanticweb.owlapi.model.AddAxiom)) continue;
            OWLAxiom axiom = c.getAxiom();
            if (axiom instanceof org.semanticweb.owlapi.model.OWLDeclarationAxiom) {
                declared.add(((org.semanticweb.owlapi.model.OWLDeclarationAxiom) axiom).getEntity());
            }
            for (org.semanticweb.owlapi.model.OWLEntity e : axiom.getSignature()) {
                if (!e.isBuiltIn() && !e.isOWLNamedIndividual() && !e.isOWLDatatype()) used.add(e);
            }
        }
        org.semanticweb.owlapi.model.OWLOntology target = value.targetOntology();
        for (org.semanticweb.owlapi.model.OWLEntity e : used) {
            if (declared.contains(e)) continue;
            if (target != null && target.isDeclared(e, org.semanticweb.owlapi.model.parameters.Imports.INCLUDED)) continue;
            out.add(e);
        }
        return out;
    }

    /** The good-news notes, without their "✓ ". */
    static List<String> passedNotes(ChangeProposal value) {
        List<String> out = new ArrayList<>();
        if (value == null) return out;
        for (String note : value.validationWarnings()) {
            if (note.startsWith(PASSED_PREFIX)) out.add(note.substring(PASSED_PREFIX.length()));
        }
        return out;
    }

    /**
     * Since 0.9.29: the one sentence shown wherever a draft is reviewed when RDFLib isn't installed (in plain
     * words). The note box offers "Install RDFLib" next to it.
     */
    static final String FILE_CHECK_SKIPPED = ChangePreviewPanel.FILE_CHECK_SKIPPED;

    private DraftFixes() { }

    /** The draft's added axioms (all rows). */
    static List<OWLAxiom> addedAxioms(ChangeProposal value) {
        List<OWLAxiom> out = new ArrayList<>();
        if (value == null) return out;
        for (ProposedChange change : value.changes()) {
            for (OWLOntologyChange c : change.ontologyChanges()) {
                if (c.isAddAxiom()) out.add(c.getAxiom());
            }
        }
        return out;
    }

    static List<DraftProblemExplainer.Problem> problems(ChangeProposal value) {
        return DraftProblemExplainer.explain(addedAxioms(value));
    }

    /**
     * The draft's notes in plain words: the basic draft check's technical notes ("deterministic Turtle syntax repair
     * before OWLAPI could parse it", "placeholders in …") are said simply; the others keep their text.
     */
    static List<String> plainNotes(ChangeProposal value) {
        List<String> out = new ArrayList<>();
        if (value == null) return out;
        for (String note : value.validationWarnings()) {
            if (note.startsWith(PASSED_PREFIX)) continue;
            if (note.startsWith("The model output required deterministic Turtle syntax repair")) {
                out.add("The model's Turtle had small syntax slips; the plugin fixed them before reading it.");
            } else if (note.contains("refer to a class expression the OWL API could not interpret")) {
                String n = note.replaceAll("^(\\d+).*$", "$1");
                out.add((n.matches("\\d+") ? n + " part" + ("1".equals(n) ? "" : "s") : "Some parts")
                        + " of the draft could not be read (often an \"either … or\" over classes that are not "
                        + "declared), so " + ("1".equals(n) ? "it is" : "they are") + " left out of the review.");
            } else {
                out.add(note);
            }
        }
        return out;
    }

    static List<String> plainProblems(ChangeProposal value) {
        List<String> out = new ArrayList<>();
        if (value == null) return out;
        List<DraftProblemExplainer.Problem> causes = null;
        for (String issue : value.blockingIssues()) {
            if (issue.startsWith("The same IRI is used as both an object property and a data property")) {
                if (causes == null) causes = problems(value);
                if (!causes.isEmpty()) {
                    for (DraftProblemExplainer.Problem p : causes) out.add(p.plain());
                    continue;
                }
            }
            out.add(issue);
        }
        return out;
    }
}
