import com.example.protege.copilot.verification.*;
import java.util.*;

/** Integration of the REAL dependency-free verification/review/apply policies. */
public final class Phase7ReviewLifecycleSmoke {
    static int checks;
    static void ok(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
    static boolean gate(VerificationReviewSession s, boolean reasonerVerified, boolean stale) {
        boolean current = s.localCompleted() && s.pendingDecisions() == 0
                && s.oopsStatus() != VerificationReviewSession.OopsStatus.STALE
                && s.oopsStatus() != VerificationReviewSession.OopsStatus.RUNNING;
        return VerificationApplyPolicy.canApply(true, false, false, current, reasonerVerified, false, stale, 1);
    }
    static VerificationFinding finding(String id, boolean hard) {
        return new VerificationFinding(hard ? "OWL 2 DL" : "CQ screening", id,
                "Review " + id, "Evidence " + id, !hard, hard, !hard && id.startsWith("CQ-"));
    }
    public static void main(String[] args) {
        GeneratedTurtleReviewContext input = new GeneratedTurtleReviewContext();
        input.stage("@prefix : <urn:university#>. :Course a :Class.");
        input.activateNewProposal();
        VerificationReviewSession s = new VerificationReviewSession();
        int rev = s.invalidate();
        ok(!gate(s, true, false), "cannot apply before local verification");
        ok(s.setLocalResults(rev, Arrays.asList(finding("CQ-1", false), finding("OWL2DL-1", true))),
                "local checks may report CQ and formal problems together");
        ok(!gate(s, true, false), "formal violation blocks despite advisory CQ");
        try {
            s.findings().get(1).decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "waive");
            throw new AssertionError("formal violation was waived");
        } catch (IllegalArgumentException expected) { checks++; }
        s.findings().get(0).decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "Human reviewed source");
        ok(!gate(s, true, false), "optional CQ review cannot hide hard formal violation");
        int fixed = s.invalidate();
        ok(input.retainForCorrection().contains("Course"), "correction maintains original RDFLib source");
        ok(!gate(s, true, false), "correction invalidates old check");
        ok(s.setLocalResults(fixed, Collections.singletonList(finding("CQ-2", false))),
                "new correction may produce a fresh advisory CQ");
        ok(s.pendingDecisions() == 0, "unreviewed advisory CQ does not block Apply");
        ok(!gate(s, false, false), "missing or failed reasoner still blocks");
        ok(gate(s, true, false), "newly verified result may pass policy");
        ok(s.beginOops(fixed, true), "user opts into online OOPS scan");
        ok(!gate(s, true, false), "pending remote scan blocks");
        ok(s.completeOops(fixed, Collections.singletonList(finding("P10", false))),
                "remote pitfalls become review findings");
        ok(!gate(s, true, false), "unresolved pitfall blocks");
        s.findings().get(1).decide(VerificationFinding.Decision.NOT_APPLICABLE, "Justified by domain scope");
        ok(gate(s, true, false), "documented expert review may clear optional pitfall");
        int changed = s.invalidate();
        ok(!gate(s, true, true), "ontology/selection edit invalidates earlier approvals");
        ok(s.oopsStatus() == VerificationReviewSession.OopsStatus.STALE, "OOPS needs consent or skip");
        ok(s.setLocalResults(changed, Collections.emptyList()), "fresh local checks after edit");
        ok(!gate(s, true, false), "stale OOPS remains blocking");
        ok(s.skipStaleOops(changed, "Ontology remains private; external scan deferred"),
                "fresh explicit skip permits optional remote check to remain unverified");
        ok(gate(s, true, false), "fresh local+reasoner and OOPS skip permit gate");
        input.clear();
        ok(input.retainForCorrection().isEmpty(), "discard prevents stale source reuse");
        System.out.println("PHASE 7 REVIEW LIFECYCLE PASSED: " + checks + " assertions");
    }
}
