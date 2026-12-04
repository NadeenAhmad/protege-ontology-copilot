import com.example.protege.copilot.verification.VerificationApplyPolicy;

/** Dependency-free tests for the exact Phase 6 Apply gate used by CopilotWorkspace. */
public class Phase6ApplyPolicySmoke {
    static int passed = 0;
    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        passed++;
    }
    static boolean allow(boolean active, boolean applied, boolean draft, boolean local,
            boolean reasoner, boolean running, boolean stale, int changes) {
        return VerificationApplyPolicy.canApply(active, applied, draft, local,
                reasoner, running, stale, changes);
    }
    public static void main(String[] args) {
        check(allow(true, false, false, true, true, false, false, 1), "verified selection can apply");
        check(allow(true, false, false, true, true, false, false, 10), "multiple verified axioms");
        check(!allow(false, false, false, true, true, false, false, 1), "missing model");
        check(!allow(true, true, false, true, true, false, false, 1), "already applied");
        check(!allow(true, false, true, true, true, false, false, 1), "draft blocked");
        check(!allow(true, false, false, false, true, false, false, 1), "local missing or pending");
        check(!allow(true, false, false, true, false, false, false, 1), "inconclusive reasoner");
        check(!allow(true, false, false, true, true, true, false, 1), "reasoner still running");
        check(!allow(true, false, false, true, true, false, true, 1), "stale reasoner");
        check(!allow(true, false, false, true, true, false, false, 0), "nothing selected");
        // Methods without a verification step: only something to apply is needed.
        check(VerificationApplyPolicy.canApplyUnverified(true, false, 1), "unverified method can apply");
        check(!VerificationApplyPolicy.canApplyUnverified(false, false, 1), "unverified: missing model");
        check(!VerificationApplyPolicy.canApplyUnverified(true, true, 1), "unverified: already applied");
        check(!VerificationApplyPolicy.canApplyUnverified(true, false, 0), "unverified: nothing selected");
        System.out.println("PHASE 6 APPLY POLICY: " + passed + " assertions passed");
    }
}
