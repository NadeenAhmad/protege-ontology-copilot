import com.example.protege.copilot.verification.CqCoverageAssessor;
import com.example.protege.copilot.verification.VerificationFinding;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import java.util.List;

/** Optional real OWLAPI signature/CQ smoke test for the user's exact Protégé runtime. */
public final class Phase4CqOwlApiRuntimeSmoke {
    public static void main(String[] args) throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLOntology ontology = manager.createOntology();
        OWLDataFactory factory = manager.getOWLDataFactory();
        OWLClass project = factory.getOWLClass(IRI.create("http://example.org/test#ResearchProject"));
        OWLDataProperty startDate = factory.getOWLDataProperty(IRI.create("http://example.org/test#startDate"));
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(project));
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(startDate));
        String question = "What is the start date of a research project?";
        List<VerificationFinding> matched = CqCoverageAssessor.assess(ontology, question);
        if (matched.size() != 1 || !matched.get(0).detail().contains("POTENTIAL STRUCTURAL SUPPORT")
                || matched.get(0).blocksApproval() || !matched.get(0).advisory())
            throw new AssertionError("CQ evidence must remain advisory, not an Apply gate.");
        manager.removeAxiom(ontology, factory.getOWLDeclarationAxiom(startDate));
        List<VerificationFinding> missing = CqCoverageAssessor.assess(ontology, question);
        if (missing.size() != 1 || !missing.get(0).detail().contains("REVIEW REQUIRED"))
            throw new AssertionError("CQ must flag removed date property.");
        System.out.println("PHASE 4 REAL OWLAPI CQ SIGNATURE SMOKE PASSED");
    }
}
