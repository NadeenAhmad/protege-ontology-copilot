import com.example.protege.copilot.verification.*;
import java.util.*;
/** CQ quality observations are never prerequisites for applying an otherwise verified ontology. */
public final class CqAdvisoryApplySmoke {
    private static int assertions;
    private static void check(boolean condition, String text) {
        assertions++;
        if (!condition) throw new AssertionError(text);
    }
    private static VerificationFinding cq() {
        return new VerificationFinding("CQ structural screening", "CQ-1", "Who produces wine?",
                "Candidate properties only, not SPARQL proof", true, false, true);
    }
    private static VerificationFinding pitfall() {
        return new VerificationFinding("OOPS! pitfall", "P04", "Missing domain",
                "Potential ontology modeling issue", true, false);
    }
    private static VerificationFinding syntaxFailure() {
        return new VerificationFinding("RDFLib", "RDFLIB-ERROR", "Syntax failed",
                "Invalid Turtle", false, true);
    }
    private static boolean canApply(VerificationReviewSession s, boolean consistent) {
        return VerificationApplyPolicy.canApply(true, false, false,
                s.localCompleted() && s.pendingDecisions() == 0, consistent, false, false, 1);
    }
    public static void main(String[] args) {
        VerificationReviewSession s = new VerificationReviewSession();
        int rev = s.invalidate();
        VerificationFinding f = cq();
        check(f.advisory(), "CQ marked advisory");
        check(!f.blocksApproval(), "Unreviewed CQ cannot block");
        check(s.setLocalResults(rev, Collections.singletonList(f)), "local completed");
        check(s.pendingDecisions() == 0, "CQ not pending gate");
        check(canApply(s, true), "consistent ontology may Apply despite unreviewed CQ");
        f.decide(VerificationFinding.Decision.NEEDS_CORRECTION, "Optional modeling gap");
        check(!f.blocksApproval(), "Advisory decision does not override gate");
        check(canApply(s, true), "optional correction decision cannot block Apply");
        check(!canApply(s, false), "reasoner failure must block Apply");
        check(s.beginOops(rev, true), "external scan with consent");
        check(s.completeOops(rev, Collections.singletonList(pitfall())), "pitfalls included");
        check(s.pendingDecisions() == 1, "unreviewed OOPS pitfall still blocks");
        check(!canApply(s, true), "OOPS finding unresolved must block");
        s.findings().get(1).decide(VerificationFinding.Decision.NOT_APPLICABLE, "Intended domain design");
        check(canApply(s, true), "reviewed OOPS pitfall clears block");
        rev = s.invalidate();
        check(!canApply(s, true), "revision invalidates previous verification");
        check(s.setLocalResults(rev, Collections.singletonList(syntaxFailure())), "local hard failure available");
        check(s.pendingDecisions() == 1, "RDFLib hard failure blocks");
        check(!canApply(s, true), "hard failure cannot pass gate");
        try {
            new VerificationFinding("OWL profile", "PROFILE", "Invalid", "Bad", false, true, true);
            throw new AssertionError("A formal violation cannot be advisory");
        } catch (IllegalArgumentException expected) { assertions++; }
        System.out.println("CQ ADVISORY APPLY POLICY PASSED: " + assertions + " assertions");
    }
}
