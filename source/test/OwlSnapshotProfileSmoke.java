import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import com.example.protege.copilot.verification.Owl2DlProfileVerifier;
import com.example.protege.copilot.verification.VerificationFinding;
import java.util.Arrays;
import java.util.Collections;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

/** Only executed when real Protégé 5.6.7 OWLAPI jars are available. */
public final class OwlSnapshotProfileSmoke {
    public static void main(String[] args) throws Exception {
        OWLOntologyManager mgr = OWLManager.createOWLOntologyManager();
        OWLOntology active = mgr.createOntology();
        OWLDataFactory f = mgr.getOWLDataFactory();
        OWLClass a = f.getOWLClass(IRI.create("https://example.org/A"));
        OWLClass b = f.getOWLClass(IRI.create("https://example.org/B"));
        OWLAxiom aDeclaration = f.getOWLDeclarationAxiom(a);
        OWLAxiom bDeclaration = f.getOWLDeclarationAxiom(b);
        mgr.addAxiom(active, aDeclaration);
        ProposedChange selected = new ProposedChange(ProposedChange.Kind.ADD,"add B","","","",
                Collections.singletonList(new AddAxiom(active, bDeclaration)));
        ProposedChange unselected = new ProposedChange(ProposedChange.Kind.REMOVE,"remove A","","","",
                Collections.singletonList(new RemoveAxiom(active, aDeclaration)));
        unselected.setSelected(false);
        ChangeProposal p = new ChangeProposal("fixture","","","NeOn-GPT","", active,
                Arrays.asList(selected, unselected));
        OWLOntology detached = DetachedOntologySnapshot.selectedProposal(p);
        assertTrue(detached.containsAxiom(aDeclaration), "unselected removal changed detached view");
        assertTrue(detached.containsAxiom(bDeclaration), "selected addition not present");
        assertTrue(active.containsAxiom(aDeclaration), "active original axiom removed");
        assertTrue(!active.containsAxiom(bDeclaration), "active ontology mutated");
        Owl2DlProfileVerifier.Result result = Owl2DlProfileVerifier.check(detached);
        assertTrue(result.status() == Owl2DlProfileVerifier.Status.PASS,
                "trivial OWL DL ontology incorrectly rejected: " + result.detail());
        ProposedChange removal = new ProposedChange(ProposedChange.Kind.REMOVE, "remove A", "", "", "",
                Collections.singletonList(new RemoveAxiom(active, aDeclaration)));
        ChangeProposal p2 = new ChangeProposal("remove fixture", "", "", "NeOn-GPT", "", active,
                Collections.singletonList(removal));
        OWLOntology removedSnapshot = DetachedOntologySnapshot.selectedProposal(p2);
        assertTrue(!removedSnapshot.containsAxiom(aDeclaration), "selected removal was not applied to snapshot");
        assertTrue(active.containsAxiom(aDeclaration), "selected removal mutated live ontology");
        OWLOntology invalid = mgr.createOntology();
        IRI conflict = IRI.create("https://example.org/punning-property");
        mgr.addAxiom(invalid, f.getOWLDeclarationAxiom(f.getOWLObjectProperty(conflict)));
        mgr.addAxiom(invalid, f.getOWLDeclarationAxiom(f.getOWLDataProperty(conflict)));
        Owl2DlProfileVerifier.Result violations = Owl2DlProfileVerifier.check(invalid);
        assertTrue(violations.status() == Owl2DlProfileVerifier.Status.VIOLATIONS,
                "illegal object/data property punning was not detected");
        assertTrue(violations.violationCount() > 0, "missing violation count");
        for (VerificationFinding finding : violations.findings()) {
            assertTrue(finding.hardBlock() && finding.blocksApproval(), "formal violation must block");
            boolean rejected = false;
            try { finding.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "waive"); }
            catch (IllegalArgumentException expected) { rejected = true; }
            assertTrue(rejected, "formal violation incorrectly waivable");
        }
        OWLOntology post = DetachedOntologySnapshot.currentOntology(active);
        assertTrue(!post.containsAxiom(bDeclaration), "current snapshot contains unapplied change");
        for (VerificationFinding finding : result.findings())
            assertTrue(finding.hardBlock(), "OWL DL formal finding must be non-waivable");
        System.out.println("PHASE 2 REAL OWLAPI DETACHED/PROFILE SMOKE PASS");
    }
    private static void assertTrue(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
