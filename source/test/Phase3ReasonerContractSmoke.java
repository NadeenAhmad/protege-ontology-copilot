import com.example.protege.copilot.analysis.ProposalReasonerValidator;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.verification.DetachedReasonerVerifier;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import com.example.protege.copilot.verification.ReasonerResultFreshness;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.model.*;
import java.util.*;

/** Contract test with OWLAPI/Protégé-shaped test doubles (NOT actual reasoner execution). */
public final class Phase3ReasonerContractSmoke {
    private static int count;
    private static void check(boolean condition, String message) {
        count++; if (!condition) throw new AssertionError(message);
    }
    public static final class Factory {
        private final Object value;
        public Reader reasoner;
        public OWLOntology snapshot;
        public Factory(Object value) { this.value=value; }
        public Reader createReasoner(OWLOntology ontology) {
            snapshot=ontology;
            reasoner = new Reader(value);
            return reasoner;
        }
    }
    public static final class FailingFactory {
        public Reader createReasoner(OWLOntology ontology) { throw new IllegalStateException("boom"); }
    }
    public static final class NoOpReasonerFactory {
        public Reader createReasoner(OWLOntology ontology) { throw new AssertionError("Must not run"); }
    }
    public static final class NoReasonerFactory {
    }
    public static final class Reader {
        final Object value;
        boolean disposed;
        public Reader(Object value) { this.value=value; }
        public Object isConsistent() { return value instanceof IllegalArgumentException ? bad() : value; }
        private Object bad() { throw new IllegalArgumentException("reasoner crashed"); }
        public Node getUnsatisfiableClasses() { return new Node(value); }
        public void dispose() { disposed=true; }
    }
    public static final class Node {
        final Object value;
        public Node(Object value) { this.value=value; }
        public Set<?> getEntitiesMinusBottom() {
            if (value instanceof Set) return (Set<?>) value;
            return Collections.emptySet();
        }
    }
    public static final class Info {
        final Object factory;
        public Info(Object f) { factory=f; }
        public Object getReasonerFactory() { return factory; }
    }
    public static final class Manager {
        final Info info;
        public Manager(Info i) {info=i;}
        public Object getCurrentReasonerFactory() {return info;}
    }
    public static void main(String[] args) throws Exception {
        OWLAxiom a=new OWLAxiom("base"), b=new OWLAxiom("import"), c=new OWLAxiom("added");
        OWLOntology live = new OWLOntology(a);
        OWLOntology imported = new OWLOntology(b);
        live.include(imported);
        ChangeProposal proposal = new ChangeProposal(live, new AddAxiom(live, c), new RemoveAxiom(imported,b));
        OWLOntology detached = DetachedOntologySnapshot.selectedProposal(proposal);
        Factory factory = new Factory(Boolean.TRUE);
        DetachedReasonerVerifier.Result ok = DetachedReasonerVerifier.check(factory,detached);
        check(ok.status()==DetachedReasonerVerifier.Status.CONSISTENT,"valid ontology should be consistent");
        check(ok.verified() && !ok.blocksApply(),"valid result should not block");
        check(factory.snapshot==detached,"factory did not get detached ontology");
        check(factory.reasoner.disposed,"temporary reasoner not disposed on success");
        check(detached.getAxioms().contains(a) && detached.getAxioms().contains(c) && !detached.getAxioms().contains(b),"selected change snapshot is incorrect");
        check(live.getAxioms().contains(a) && !live.getAxioms().contains(c) && imported.getAxioms().contains(b),"original ontologies were mutated");
        factory = new Factory(Boolean.FALSE);
        DetachedReasonerVerifier.Result inconsistent = DetachedReasonerVerifier.check(factory, detached);
        check(inconsistent.status()==DetachedReasonerVerifier.Status.INCONSISTENT && inconsistent.blocksApply(),"inconsistent ontology must block");
        check(factory.reasoner.disposed,"temporary reasoner not disposed on inconsistency");
        factory = new Factory(new LinkedHashSet<>(Arrays.asList("urn:demo#BrokenA","urn:demo#BrokenB")));
        // Use a reader that reports consistent and then returns two unsatisfiable classes.
        DetachedReasonerVerifier.Result unsat = DetachedReasonerVerifier.check(new UnsatFactory(),detached);
        check(unsat.status()==DetachedReasonerVerifier.Status.UNSATISFIABLE,"unsatisfiable classes must not be labelled clean consistency");
        check(unsat.unsatisfiableClassCount()==2 && unsat.blocksApply(),"unsatisfiable class report incomplete");
        check(unsat.unsatisfiableClassExamples().size()==2,"unsat evidence not retained");
        check(DetachedReasonerVerifier.check(new Factory(null),detached).status()==DetachedReasonerVerifier.Status.ERROR,"unknown boolean must not PASS");
        check(DetachedReasonerVerifier.check(new Factory("true"),detached).status()==DetachedReasonerVerifier.Status.ERROR,"string TRUE must not PASS");
        Factory failingMethod = new Factory(new IllegalArgumentException());
        check(DetachedReasonerVerifier.check(failingMethod,detached).status()==DetachedReasonerVerifier.Status.ERROR,"provider error must not PASS");
        check(failingMethod.reasoner.disposed,"temporary reasoner must be disposed after method exception");
        check(DetachedReasonerVerifier.check(new FailingFactory(),detached).status()==DetachedReasonerVerifier.Status.ERROR,"factory error must not PASS");
        check(DetachedReasonerVerifier.check(new NoReasonerFactory(),detached).status()==DetachedReasonerVerifier.Status.ERROR,"missing factory method must not PASS");
        check(DetachedReasonerVerifier.check(new NoOpReasonerFactory(),detached).status()==DetachedReasonerVerifier.Status.UNAVAILABLE,"no-op reasoner should be unavailable");
        check(DetachedReasonerVerifier.check(null,detached).status()==DetachedReasonerVerifier.Status.UNAVAILABLE,"null reasoner must be unavailable");
        check(DetachedReasonerVerifier.check(new Factory(true),null).status()==DetachedReasonerVerifier.Status.ERROR,"null snapshot must not PASS");
        ReasonerResultFreshness.Stamp stamp = ReasonerResultFreshness.capture(proposal,1);
        check(stamp.isCurrent(proposal,1),"fresh report incorrectly stale");
        check(!stamp.isCurrent(proposal,2),"selection revision not invalidated");
        check(!stamp.isCurrent(new ChangeProposal(live,new AddAxiom(live,c)),1),"different proposal not invalidated");
        imported.assertAxiom(new OWLAxiom("new import"));
        check(!stamp.isCurrent(proposal,1),"import changes must invalidate reasoner result");
        ReasonerResultFreshness.Stamp stamp2 = ReasonerResultFreshness.capture(proposal,5);
        live.assertAxiom(new OWLAxiom("new axiom"));
        check(!stamp2.isCurrent(proposal,5),"target change must invalidate reasoner result");
        ReasonerResultFreshness.Stamp stamp3 = ReasonerResultFreshness.capture(proposal,7);
        OWLOntology sibling = new OWLOntology(new OWLAxiom("imported extra"));
        live.include(sibling);
        check(!stamp3.isCurrent(proposal,7),"imports closure change must invalidate reasoner result");
        Factory pFactory = new Factory(true);
        ProposalReasonerValidator.Result adapter = ProposalReasonerValidator.validate(
                new OWLModelManager(new Manager(new Info(pFactory))),proposal);
        check(adapter.status()==ProposalReasonerValidator.Status.CONSISTENT,"adapter did not use selected factory");
        check(pFactory.snapshot != live && pFactory.snapshot.getAxioms().contains(c),"adapter must use detached selected proposal");
        Factory rejectedFactory = new Factory(Boolean.FALSE);
        ProposalReasonerValidator.Result rejected = ProposalReasonerValidator.validate(
                new OWLModelManager(new Manager(new Info(rejectedFactory))),proposal);
        check(rejected.status()==ProposalReasonerValidator.Status.INCONSISTENT && rejected.blocksApply(),
                "inconsistent adapter result must block Apply");
        ProposalReasonerValidator.Result unsatAdapter = ProposalReasonerValidator.validate(
                new OWLModelManager(new Manager(new Info(new UnsatFactory()))),proposal);
        check(unsatAdapter.status()==ProposalReasonerValidator.Status.UNSATISFIABLE && unsatAdapter.blocksApply(),
                "unsatisfiable adapter result must block Apply");
        check(ProposalReasonerValidator.validate(new OWLModelManager(null),proposal).status()==ProposalReasonerValidator.Status.UNAVAILABLE,"missing Protégé manager must be unavailable");
        check(ProposalReasonerValidator.validate(null,proposal).status()==ProposalReasonerValidator.Status.ERROR,"missing active model must not PASS");
        // Post-Apply checks must inspect the CURRENT ontology, not apply an old proposal again.
        Factory postApply = new Factory(Boolean.TRUE);
        ProposalReasonerValidator.Result afterApply = ProposalReasonerValidator.validateCurrent(
                new OWLModelManager(new Manager(new Info(postApply))), live);
        check(afterApply.status() == ProposalReasonerValidator.Status.CONSISTENT,
                "post-Apply current ontology check must work");
        check(postApply.snapshot != live && postApply.snapshot.getAxioms().containsAll(live.getAxioms()) && postApply.snapshot.getAxioms().contains(b),
                "post-Apply snapshot must copy current axioms, not selected proposed additions");
        check(!postApply.snapshot.getAxioms().contains(c),
                "post-Apply must not reapply the old selected proposal");
        check(postApply.reasoner.disposed, "post-Apply temporary reasoner must be disposed");
        ChangeProposal outside = new ChangeProposal(live,new AddAxiom(new OWLOntology(),c));
        check(ProposalReasonerValidator.validate(new OWLModelManager(new Manager(new Info(new Factory(true)))),outside).status()==ProposalReasonerValidator.Status.ERROR,"outside-closure proposal must not PASS");
        System.out.println("PHASE 3 REASONER + FRESHNESS CONTRACT (OWLAPI/PROTÉGÉ TEST DOUBLES) PASS: " + count + " assertions");
    }
    public static final class UnsatFactory {
        public UnsatReader createReasoner(OWLOntology o) {return new UnsatReader();}
    }
    public static final class UnsatReader {
        public boolean isConsistent() {return true;}
        public UnsatNode getUnsatisfiableClasses() {return new UnsatNode();}
        public void dispose() {}
    }
    public static final class UnsatNode {
        public Set<String> getEntitiesMinusBottom() {return new LinkedHashSet<>(Arrays.asList("urn:demo#BrokenA","urn:demo#BrokenB"));}
    }
}
