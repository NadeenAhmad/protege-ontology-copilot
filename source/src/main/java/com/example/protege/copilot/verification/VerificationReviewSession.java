package com.example.protege.copilot.verification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Review state for Phase 4 checks. A changing ontology/proposal requires a fresh session
 * revision: async remote responses from prior revisions are rejected, and previous
 * expert decisions cannot be silently carried forward.
 * UI wiring into Change Preview / Apply belongs to Phase 6.
 */
public final class VerificationReviewSession {
    public enum OopsStatus { NOT_RUN, RUNNING, COMPLETED, UNAVAILABLE, STALE, SKIPPED_AFTER_CHANGE }

    private int revision;
    private final List<VerificationFinding> local = new ArrayList<>();
    private final List<VerificationFinding> remote = new ArrayList<>();
    private OopsStatus oopsStatus = OopsStatus.NOT_RUN;
    private String oopsDetail = "Not run; no ontology was uploaded.";
    private boolean completedPreviously;
    private boolean localCompleted;

    public int revision() { return revision; }
    public OopsStatus oopsStatus() { return oopsStatus; }
    public String oopsDetail() { return oopsDetail; }
    public boolean localCompleted() { return localCompleted; }

    /** Call upon selected axiom, proposal, target ontology or imports closure changes. */
    public int invalidate() {
        revision++;
        local.clear();
        remote.clear();
        localCompleted = false;
        if (completedPreviously || oopsStatus == OopsStatus.RUNNING || oopsStatus == OopsStatus.UNAVAILABLE) {
            oopsStatus = OopsStatus.STALE;
            oopsDetail = "Previous OOPS! results invalidated; rerun with consent or explicitly skip.";
        } else {
            oopsStatus = OopsStatus.NOT_RUN;
            oopsDetail = "Not run for this proposal revision.";
        }
        return revision;
    }

    public boolean setLocalResults(int checkedRevision, List<VerificationFinding> results) {
        if (checkedRevision != revision) return false;
        validate(results);
        local.clear();
        local.addAll(results);
        localCompleted = true;
        return true;
    }

    /** The caller must first display a permission prompt and receive an affirmative response. */
    public boolean beginOops(int checkedRevision, boolean explicitConsent) {
        if (!explicitConsent) throw new IllegalStateException("OOPS! requires explicit user consent.");
        if (checkedRevision != revision) return false;
        if (oopsStatus == OopsStatus.RUNNING) return false;
        remote.clear();
        oopsStatus = OopsStatus.RUNNING;
        oopsDetail = "External OOPS! request in progress.";
        return true;
    }

    /** Returns false for a stale/cancelled async completion; never advertises it as current. */
    public boolean completeOops(int checkedRevision, List<VerificationFinding> findings) {
        if (checkedRevision != revision || oopsStatus != OopsStatus.RUNNING) return false;
        validate(findings);
        remote.clear();
        remote.addAll(findings);
        completedPreviously = true;
        oopsStatus = OopsStatus.COMPLETED;
        oopsDetail = "OOPS! returned " + findings.size() + " candidate findings; human review required.";
        return true;
    }

    public boolean failOops(int checkedRevision, String error) {
        if (checkedRevision != revision || oopsStatus != OopsStatus.RUNNING) return false;
        remote.clear();
        oopsStatus = OopsStatus.UNAVAILABLE;
        oopsDetail = "OOPS! unavailable (not a pass): " + String.valueOf(error);
        return true;
    }

    /** Explicitly bypass only a stale OPTIONAL external scan; never waive formal violations. */
    public boolean skipStaleOops(int checkedRevision, String justification) {
        if (checkedRevision != revision || oopsStatus != OopsStatus.STALE) return false;
        if (justification == null || justification.trim().isEmpty())
            throw new IllegalArgumentException("Record why the fresh OOPS! scan was skipped.");
        remote.clear();
        oopsStatus = OopsStatus.SKIPPED_AFTER_CHANGE;
        oopsDetail = "OOPS! deliberately skipped after change (not verified): " + justification.trim();
        return true;
    }

    public List<VerificationFinding> findings() {
        List<VerificationFinding> all = new ArrayList<>(local);
        all.addAll(remote);
        return Collections.unmodifiableList(all);
    }

    public long pendingDecisions() {
        return findings().stream().filter(VerificationFinding::blocksApproval).count();
    }

    private static void validate(List<VerificationFinding> findings) {
        if (findings == null) throw new IllegalArgumentException("Findings cannot be null.");
        for (VerificationFinding f : findings) {
            if (f == null || f.decision() != VerificationFinding.Decision.UNRESOLVED)
                throw new IllegalArgumentException("Cannot import null or previously decided findings.");
        }
    }
}
