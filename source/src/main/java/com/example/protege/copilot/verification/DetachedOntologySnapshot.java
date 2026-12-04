package com.example.protege.copilot.verification;

import com.example.protege.copilot.model.ChangeProposal;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.RemoveAxiom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Detached snapshot of active ontology + its imports closure + ONLY selected proposal changes. */
public final class DetachedOntologySnapshot {
    private DetachedOntologySnapshot() { }

    public static OWLOntology selectedProposal(ChangeProposal proposal) throws Exception {
        if (proposal == null) throw new IllegalArgumentException("Proposal is required.");
        List<OWLOntologyChange> changes = proposal.selectedOntologyChanges();
        if (changes.isEmpty()) throw new IllegalArgumentException("Select proposed changes before verification.");
        Map<OWLOntology, Set<OWLAxiom>> byOntology = copyClosure(proposal.targetOntology());
        for (OWLOntologyChange change : changes) {
            Set<OWLAxiom> axioms = byOntology.get(change.getOntology());
            if (axioms == null) throw new IllegalArgumentException(
                    "Selected change targets an ontology outside the target imports closure.");
            if (change instanceof AddAxiom) axioms.add(((AddAxiom) change).getAxiom());
            else if (change instanceof RemoveAxiom) axioms.remove(((RemoveAxiom) change).getAxiom());
            else throw new IllegalArgumentException(
                    "Unsupported selected ontology change: " + change.getClass().getSimpleName());
        }
        return flatten(byOntology);
    }

    /** Read-only detached snapshot used to verify current (e.g. post-Apply) ontology state. */
    public static OWLOntology currentOntology(OWLOntology target) throws Exception {
        if (target == null) throw new IllegalArgumentException("Target ontology is required.");
        return flatten(copyClosure(target));
    }

    private static Map<OWLOntology, Set<OWLAxiom>> copyClosure(OWLOntology target) {
        Map<OWLOntology, Set<OWLAxiom>> copy = new LinkedHashMap<>();
        for (OWLOntology ontology : target.getImportsClosure())
            copy.put(ontology, new LinkedHashSet<>(ontology.getAxioms()));
        return copy;
    }

    private static OWLOntology flatten(Map<OWLOntology, Set<OWLAxiom>> sources) throws Exception {
        Set<OWLAxiom> union = new LinkedHashSet<>();
        for (Set<OWLAxiom> sourceAxioms : sources.values()) union.addAll(sourceAxioms);
        return OWLManager.createOWLOntologyManager().createOntology(union);
    }
}
