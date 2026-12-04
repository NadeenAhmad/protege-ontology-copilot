package com.example.protege.copilot.verification;

/**
 * Keeps the original generated Turtle associated with a review across explicitly
 * linked correction proposals. A new, unrelated proposal must never inherit the
 * previous source document or a half-finished generation's staged document.
 *
 * This state holder is used only on the Swing review coordinator; it never
 * modifies any ontology, Turtle document or verification result.
 */
public final class GeneratedTurtleReviewContext {
    private String staged = "";
    private String active = "";

    /** Stage the full raw Turtle from a completed generation pipeline. */
    public void stage(String turtle) {
        staged = turtle == null ? "" : turtle;
    }

    /** A new independent proposal consumes its own staged source, if any. */
    public String activateNewProposal() {
        active = staged;
        staged = "";
        return active;
    }

    /** A correction candidate inherits the SAME generated source for re-checks. */
    public String retainForCorrection() {
        // A new generation may have staged a separate source in the meantime.
        // The correction must not consume or discard that unrelated staged source.
        return active;
    }

    public String active() { return active; }

    public void clear() {
        staged = "";
        active = "";
    }
}
