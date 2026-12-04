import com.example.protege.copilot.model.*;
import com.example.protege.copilot.verification.*;
import org.semanticweb.owlapi.model.*;
import java.util.*;

/** Terminal-only Phase 5 contract test. OWLAPI-shaped doubles, NOT real Protégé. */
public final class Phase5CorrectionSmoke {
    private static int checks;
    private static void ok(boolean value, String name) {
        checks++; if (!value) throw new AssertionError(name);
    }
    private static void rejects(Throwing task, String name) {
        checks++;
        try { task.run(); } catch (IllegalArgumentException | IllegalStateException expected) { return; }
        catch (Exception other) { throw new AssertionError(name + ": wrong exception", other); }
        throw new AssertionError(name + ": should reject");
    }
    @FunctionalInterface interface Throwing { void run() throws Exception; }
    public static final class FakeReasonerFactory {
        public FakeReasoner createReasoner(OWLOntology ontology) { return new FakeReasoner(); }
    }
    public static final class FakeReasoner {
        public boolean isConsistent() { return true; }
        public FakeNode getUnsatisfiableClasses() { return new FakeNode(); }
        public void dispose() { }
    }
    public static final class FakeNode {
        public Set<String> getEntitiesMinusBottom() { return Collections.emptySet(); }
    }
    private static ProposedChange row(OWLOntology o, String id) {
        return new ProposedChange(ProposedChange.Kind.ADD, "Add " + id,
            "", id, id, Arrays.asList(new AddAxiom(o, new OWLAxiom(id))));
    }
    public static void main(String[] args) throws Exception {
        OWLOntology owner = new OWLOntology(new OWLAxiom("BASE"), new OWLAxiom("INVALID-bad"));
        OWLOntology imported = new OWLOntology(new OWLAxiom("IMPORTED"));
        owner.include(imported);
        ProposedChange originalRow = row(owner, "ORIGINAL");
        ChangeProposal original = new ChangeProposal("University", "Model", "NeOn-GPT stage trace",
            "NeOn-GPT", "Gemini", owner, Arrays.asList(originalRow));
        VerificationReviewSession review = new VerificationReviewSession();
        int revision = review.revision();
        VerificationFinding hard = new VerificationFinding("OWL 2 DL profile", "OWL2DL-1",
            "bad axiom", "Invalid signature", false, true);
        VerificationFinding cq = new VerificationFinding("CQ structural screening", "CQ-1",
            "Which researchers lead?", "Review signature", true);
        ok(review.setLocalResults(revision, Arrays.asList(hard, cq)), "current findings registered");
        cq.decide(VerificationFinding.Decision.NEEDS_CORRECTION,
            "Add a suitable object property after expert review");
        VerificationCorrectionPlanner.Edit remove = new VerificationCorrectionPlanner.Edit(
            VerificationCorrectionPlanner.Operation.REMOVE, "OWL 2 DL profile", "OWL2DL-1",
            new OWLAxiom("INVALID-bad"), "Remove unsupported axiom; check modeling intent");
        VerificationCorrectionPlanner.Edit add = new VerificationCorrectionPlanner.Edit(
            VerificationCorrectionPlanner.Operation.ADD, "CQ structural screening", "CQ-1",
            new OWLAxiom("PROPOSED-FIX"), "Add manually specified relationship axiom");
        VerificationCorrectionPlanner.Plan plan = VerificationCorrectionPlanner.prepare(original,
            review, revision, Arrays.asList(remove, add));
        ok(plan.isCurrent(), "fresh plan");
        ok(plan.correctionCount() == 2, "both corrections represented");
        ok(plan.proposal().changes().size() == 3, "original and correction rows");
        ok(plan.proposal().changes().get(0) != originalRow, "source rows copied");
        ok(originalRow.isSelected(), "original selection preserved");
        ok(plan.proposal().changes().get(0).isSelected(), "copied selection preserved");
        ok(!plan.proposal().changes().get(1).isSelected() && !plan.proposal().changes().get(2).isSelected(),
            "correction rows never auto selected");
        ok(!plan.hasSelectedCorrection(), "approval required");
        ok(plan.proposal().method().equals("NeOn-GPT") && plan.proposal().model().equals("Gemini"),
            "original provenance preserved");
        ok(plan.proposal().validationWarnings().toString().contains("unchecked by default"),
            "candidate warnings");
        ok(owner.getAxioms().contains(new OWLAxiom("INVALID-bad"))
            && !owner.getAxioms().contains(new OWLAxiom("PROPOSED-FIX")), "never mutates owner");
        rejects(() -> plan.reverify(new FakeReasonerFactory()), "no selected correction blocked");
        plan.proposal().changes().get(1).setSelected(true);
        ok(plan.hasSelectedCorrection(), "selection required");
        VerificationCorrectionPlanner.Reverification partial = plan.reverify(new FakeReasonerFactory());
        ok(partial.owl2dl().status() == Owl2DlProfileVerifier.Status.PASS,
            "reverify sees selected removal");
        ok(partial.structuralPreflightPassed() && partial.isCurrent(), "OWL + reasoner preflight only");
        VerificationCorrectionPlanner.Reverification unavailable = plan.reverify(null);
        ok(unavailable.reasoner().status() == DetachedReasonerVerifier.Status.UNAVAILABLE,
            "unknown reasoner not assumed consistent");
        ok(!unavailable.structuralPreflightPassed(), "unavailable reasoner blocks green preflight");
        plan.proposal().changes().get(2).setSelected(true);
        ok(!partial.isCurrent() && !partial.structuralPreflightPassed(),
            "candidate selection change invalidates earlier green preflight");
        OWLOntology snapshot = DetachedOntologySnapshot.selectedProposal(plan.proposal());
        ok(snapshot.getAxioms().contains(new OWLAxiom("PROPOSED-FIX")), "selected correction in detached snapshot");
        ok(!snapshot.getAxioms().contains(new OWLAxiom("INVALID-bad")), "selected removal in snapshot");
        ok(snapshot.getAxioms().contains(new OWLAxiom("IMPORTED")), "imports closure in snapshot");
        ok(owner.getAxioms().contains(new OWLAxiom("INVALID-bad")), "live ontology remains unchanged");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(new VerificationCorrectionPlanner.Edit(
                VerificationCorrectionPlanner.Operation.REMOVE, "OWL 2 DL profile", "OWL2DL-1",
                new OWLAxiom("IMPORTED"), "Remove imported ontology axiom"))),
            "cannot remove import axiom");
        imported.assertAxiom(new OWLAxiom("BASE"));
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(new VerificationCorrectionPlanner.Edit(
                VerificationCorrectionPlanner.Operation.REMOVE, "OWL 2 DL profile", "OWL2DL-1",
                new OWLAxiom("BASE"), "Ineffective because import also asserts"))),
            "reject local removal that cannot remove import-shared axiom");
        imported.removeAssertedAxiom(new OWLAxiom("BASE"));
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(new VerificationCorrectionPlanner.Edit(
                VerificationCorrectionPlanner.Operation.ADD, "CQ structural screening", "CQ-1",
                new OWLAxiom("ORIGINAL"), "No-op"))), "no duplicate addition");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(new VerificationCorrectionPlanner.Edit(
                VerificationCorrectionPlanner.Operation.REMOVE, "OWL 2 DL profile", "OWL2DL-1",
                new OWLAxiom("ORIGINAL"), "Remove proposal-only addition"))), "no removal of proposal-only axiom");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(remove, remove)), "duplicate conflicting edits");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(new VerificationCorrectionPlanner.Edit(
                VerificationCorrectionPlanner.Operation.ADD, "OOPS! Pitfall", "P99",
                new OWLAxiom("NEW"), "Not linked"))), "unmatched finding");
        cq.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "Correct as-is");
        ok(!plan.isCurrent(), "expert review change invalidates earlier proposal");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(add)), "resolved finding cannot make correction");
        cq.decide(VerificationFinding.Decision.NEEDS_CORRECTION,
            "Add a suitable object property after expert review");
        ok(plan.isCurrent(), "restored expert decision matches original plan context");
        rejects(() -> new VerificationCorrectionPlanner.Edit(
            VerificationCorrectionPlanner.Operation.ADD, "CQ", "CQ-1", new OWLAxiom("A"), ""),
            "rationale mandatory");
        originalRow.setSelected(false);
        ok(!plan.isCurrent(), "direct selection changes invalidate even without notification");
        ok(!unavailable.isCurrent(), "earlier reasoner result also stale after source mutation");
        rejects(() -> plan.reverify(new FakeReasonerFactory()), "stale selected state refuses reverification");
        originalRow.setSelected(true);
        imported.assertAxiom(new OWLAxiom("IMPORTED-EDIT"));
        ok(!plan.isCurrent(), "imports change invalidates plan");
        imported.removeAssertedAxiom(new OWLAxiom("IMPORTED-EDIT"));
        ok(plan.isCurrent(), "original snapshot fingerprint stable on restoration");
        int newer = review.invalidate();
        ok(newer == revision+1 && !plan.isCurrent(), "revision invalidates plan");
        rejects(() -> plan.reverify(new FakeReasonerFactory()), "cannot verify old revision");
        rejects(() -> VerificationCorrectionPlanner.prepare(original, review, revision,
            Arrays.asList(remove)), "cannot prepare using old review");
        ok(owner.getAxioms().contains(new OWLAxiom("INVALID-bad")), "no Apply occurred");
        System.out.println("PHASE 5 REVIEWABLE CORRECTION CONTRACTS: " + checks + " assertions passed");
    }
}
