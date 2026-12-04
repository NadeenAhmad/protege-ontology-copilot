package com.example.protege.copilot.verification;

/**
 * Central, deterministic and testable Apply gate.
 *
 * <p>{@link #canApply} is the NeOn-GPT gate: every condition must hold, and
 * UNAVAILABLE/ERROR reasoner outputs and incomplete local checks never count as
 * success. The other methods have no verification step, so {@link #canApplyUnverified}
 * only needs something to apply; their draft warnings are confirmed, not blocking.</p>
 */
public final class VerificationApplyPolicy {
    private VerificationApplyPolicy() { }

    public static boolean canApply(boolean hasActiveModel, boolean alreadyApplied,
            boolean draftBlocked, boolean localReviewReady, boolean reasonerConsistent,
            boolean reasonerRunning, boolean reasonerStale, int selectedChanges) {
        return hasActiveModel && !alreadyApplied && !draftBlocked && localReviewReady
                && reasonerConsistent && !reasonerRunning && !reasonerStale
                && selectedChanges > 0;
    }

    /**
     * Since 0.9.26 the NeOn-GPT / RIGOR-Lite Apply: it waits for the checks to finish, but what they
     * find (and checks that could not run) is listed once for confirmation instead of blocking.
     * Only a draft that failed to parse, nothing ticked, or no open ontology still blocks.
     */
    public static boolean canApplyAfterChecks(boolean hasActiveModel, boolean alreadyApplied,
            boolean draftBlocked, boolean checksFinished, int selectedChanges) {
        return hasActiveModel && !alreadyApplied && !draftBlocked && checksFinished && selectedChanges > 0;
    }

    public static boolean canApplyUnverified(boolean hasActiveModel, boolean alreadyApplied,
            int selectedChanges) {
        return hasActiveModel && !alreadyApplied && selectedChanges > 0;
    }
}
