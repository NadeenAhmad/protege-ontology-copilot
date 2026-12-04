package com.example.protege.copilot.verification;

import com.example.protege.copilot.model.ChangeProposal;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable evidence of the proposal selection and source ontology/imports closure at check start.
 * Detects edits, import changes, and selection changes even without a GUI listener.
 * This is a defensive freshness check, not a cross-thread ontology mutation lock.
 */
public final class ReasonerResultFreshness {
    private ReasonerResultFreshness() { }

    public static final class Stamp {
        private final ChangeProposal proposal;
        private final Map<OWLOntology, Set<OWLAxiom>> closure;
        private final List<OWLOntologyChange> selected;
        private final long selectionRevision;

        private Stamp(ChangeProposal proposal, long selectionRevision) {
            this.proposal = proposal;
            this.selectionRevision = selectionRevision;
            this.closure = snapshotClosure(proposal.targetOntology());
            this.selected = new ArrayList<>(proposal.selectedOntologyChanges());
        }

        public boolean isCurrent(ChangeProposal currentProposal, long currentSelectionRevision) {
            if (proposal != currentProposal || selectionRevision != currentSelectionRevision) return false;
            if (!selected.equals(currentProposal.selectedOntologyChanges())) return false;
            return closure.equals(snapshotClosure(currentProposal.targetOntology()));
        }
    }

    public static Stamp capture(ChangeProposal proposal, long selectionRevision) {
        if (proposal == null) throw new IllegalArgumentException("Proposal is required.");
        return new Stamp(proposal, selectionRevision);
    }

    private static Map<OWLOntology, Set<OWLAxiom>> snapshotClosure(OWLOntology target) {
        Map<OWLOntology, Set<OWLAxiom>> copy = new LinkedHashMap<>();
        for (OWLOntology ontology : target.getImportsClosure())
            copy.put(ontology, new LinkedHashSet<>(ontology.getAxioms()));
        return copy;
    }
}
