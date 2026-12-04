import com.example.protege.copilot.verification.DetachedReasonerVerifier;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

/** Real OWLAPI + real reasoner smoke, only on the user's macOS Protégé runtime. */
public final class Phase3ReasonerRuntimeSmoke {
    private static void require(boolean condition, String detail) {if (!condition) throw new AssertionError(detail);}
    public static void main(String[] args) throws Exception {
        Object factory = findReasoner();
        if (factory == null) {
            String message = "SKIPPED: no recognised complete DL reasoner factory on standalone classpath";
            if ("1".equals(System.getenv("PHASE3_REQUIRE_REAL_REASONER"))) throw new AssertionError(message);
            System.out.println(message); return;
        }
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory f=manager.getOWLDataFactory();
        OWLClass cls=f.getOWLClass(IRI.create("urn:neongpt:phase3#A"));
        OWLOntology consistent = manager.createOntology();
        manager.addAxiom(consistent,f.getOWLDeclarationAxiom(cls));
        DetachedReasonerVerifier.Result pass=DetachedReasonerVerifier.check(factory,consistent);
        require(pass.status()==DetachedReasonerVerifier.Status.CONSISTENT, "clean consistency: " + pass.message());
        OWLOntology unsat = manager.createOntology();
        manager.addAxiom(unsat,f.getOWLSubClassOfAxiom(cls,f.getOWLNothing()));
        DetachedReasonerVerifier.Result unsatResult=DetachedReasonerVerifier.check(factory,unsat);
        require(unsatResult.status()==DetachedReasonerVerifier.Status.UNSATISFIABLE,"unsat classification: "+ unsatResult.message());
        OWLOntology inconsistent = manager.createOntology();
        manager.addAxiom(inconsistent,f.getOWLSubClassOfAxiom(cls,f.getOWLNothing()));
        manager.addAxiom(inconsistent,f.getOWLClassAssertionAxiom(cls, f.getOWLNamedIndividual(IRI.create("urn:neongpt:phase3#instance"))));
        DetachedReasonerVerifier.Result fail=DetachedReasonerVerifier.check(factory,inconsistent);
        require(fail.status()==DetachedReasonerVerifier.Status.INCONSISTENT,"inconsistency: "+ fail.message());
        System.out.println("PHASE 3 REAL OWLAPI/REASONER SMOKE PASS (consistent, unsatisfiable, inconsistent)");
    }
    private static Object findReasoner() {
        for (String name : new String[]{
                "org.semanticweb.HermiT.ReasonerFactory",
                "uk.ac.manchester.cs.jfact.JFactFactory"}) {
            try { return Class.forName(name).getDeclaredConstructor().newInstance(); }
            catch (ReflectiveOperationException | LinkageError ignored) { }
        }
        return null;
    }
}
