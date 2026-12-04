import com.example.protege.copilot.model.*;
import com.example.protege.copilot.verification.*;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import java.util.*;

/** Runs against actual OWLAPI ONLY when explicitly enabled on macOS. */
public final class Phase5RealOwlSmoke {
    public static void main(String[] args) throws Exception {
        OWLOntologyManager mgr = OWLManager.createOWLOntologyManager();
        OWLDataFactory factory = mgr.getOWLDataFactory();
        OWLOntology active = mgr.createOntology();
        OWLClass a = factory.getOWLClass(IRI.create("http://example.org/phase5#Course"));
        OWLClass b = factory.getOWLClass(IRI.create("http://example.org/phase5#Student"));
        OWLAxiom courseDeclaration = factory.getOWLDeclarationAxiom(a);
        OWLAxiom studentDeclaration = factory.getOWLDeclarationAxiom(b);
        mgr.addAxiom(active, courseDeclaration);
        ProposedChange baseRow = new ProposedChange(ProposedChange.Kind.ADD,
                "Add label to Course", "", "new label", "", Arrays.asList(
                new AddAxiom(active, factory.getOWLAnnotationAssertionAxiom(
                        factory.getRDFSLabel(), a.getIRI(), factory.getOWLLiteral("Course")))));
        ChangeProposal original = new ChangeProposal("University", "Ontology correction", "test",
                "NeOn-GPT", "local", active, Arrays.asList(baseRow));
        VerificationReviewSession review = new VerificationReviewSession();
        VerificationFinding cq = new VerificationFinding("CQ structural screening", "CQ-1",
                "Missing Student", "Add declared Student class", true);
        review.setLocalResults(review.revision(), Arrays.asList(cq));
        cq.decide(VerificationFinding.Decision.NEEDS_CORRECTION, "Student required for the test CQ");
        VerificationCorrectionPlanner.Plan plan = VerificationCorrectionPlanner.prepare(original,
                review, review.revision(), Arrays.asList(new VerificationCorrectionPlanner.Edit(
                    VerificationCorrectionPlanner.Operation.ADD, cq.category(), cq.code(),
                    studentDeclaration, "Explicitly declare Student")));
        if (plan.proposal().changes().get(1).isSelected()) throw new AssertionError("Selected without consent");
        plan.proposal().changes().get(1).setSelected(true);
        OWLOntology verifiedSnapshot = DetachedOntologySnapshot.selectedProposal(plan.proposal());
        if (!verifiedSnapshot.containsAxiom(studentDeclaration)) throw new AssertionError("Missing correction in snapshot");
        if (active.containsAxiom(studentDeclaration)) throw new AssertionError("Active ontology unexpectedly changed");
        VerificationCorrectionPlanner.Reverification result = plan.reverify(null);
        if (!result.owl2dl().passed()) throw new AssertionError("Actual OWL 2 DL check failed");
        if (result.reasoner().status() != DetachedReasonerVerifier.Status.UNAVAILABLE)
            throw new AssertionError("Null reasoner incorrectly labeled consistent");
        review.invalidate();
        if (plan.isCurrent()) throw new AssertionError("Stale plan accepted");
        System.out.println("PHASE 5 REAL OWLAPI SNAPSHOT/CORRECTION/PROFILE: PASS (reasoner intentionally unavailable)");
    }
}
