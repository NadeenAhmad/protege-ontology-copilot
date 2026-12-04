package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.HashSet;
import java.util.Set;

/**
 * Since 0.9.28: the reasoner check of a draft without every axiom that mentions one of {@code leaveOut} (a property
 * used both as a link and as a value, which HermiT cannot reason about). The rest of the draft is still checked, so
 * such a draft no longer skips the reasoner altogether.
 */
public final class ProposalReasonerWithout {
    private ProposalReasonerWithout() { }

    public static ProposalReasonerValidator.Result validateWithout(OWLModelManager modelManager, ChangeProposal proposal,
                                                                   Set<IRI> leaveOut) {
        if (leaveOut == null || leaveOut.isEmpty()) return ProposalReasonerValidator.validate(modelManager, proposal);
        if (modelManager == null || proposal == null) {
            return ProposalReasonerValidator.validateDetached(null, null);
        }
        try {
            OWLOntology snapshot = DetachedOntologySnapshot.selectedProposal(proposal);
            Set<OWLAxiom> drop = new HashSet<>();
            for (OWLAxiom axiom : snapshot.getAxioms()) {
                for (OWLEntity e : axiom.getSignature()) {
                    if (leaveOut.contains(e.getIRI()) && (e.isOWLObjectProperty() || e.isOWLDataProperty())) {
                        drop.add(axiom);
                        break;
                    }
                }
            }
            snapshot.getOWLOntologyManager().removeAxioms(snapshot, drop);
            return ProposalReasonerValidator.validateDetached(modelManager, snapshot);
        } catch (Exception e) {
            return ProposalReasonerValidator.failed("Could not create detached proposal snapshot: " + e.getMessage());
        }
    }
}
