package com.example.protege.copilot.verification;

/** A verification observation, not an ontology mutation. User judgements are explicit. */
public final class VerificationFinding {
    public enum Decision { UNRESOLVED, ACCEPTED_WITH_REASON, NOT_APPLICABLE, NEEDS_CORRECTION }

    private final String category;
    private final String code;
    private final String title;
    private final String detail;
    private final boolean needsExpert;
    private final boolean hardBlock;
    private final boolean advisory;
    private Decision decision = Decision.UNRESOLVED;
    private String justification = "";
    /** Axioms (OWLAxiom objects) the finding is about, so the UI can point at their rows. */
    private final java.util.List<Object> related = new java.util.ArrayList<>();

    public VerificationFinding(String category, String code, String title,
                               String detail, boolean needsExpert) {
        this(category, code, title, detail, needsExpert, false, false);
    }

    /** Formal errors cannot be waived as domain-expert preferences. */
    public VerificationFinding(String category, String code, String title,
                               String detail, boolean needsExpert, boolean hardBlock) {
        this(category, code, title, detail, needsExpert, hardBlock, false);
    }

    /** Advisory observations can be reviewed but never gate Apply. */
    public VerificationFinding(String category, String code, String title,
                               String detail, boolean needsExpert, boolean hardBlock, boolean advisory) {
        if (advisory && hardBlock)
            throw new IllegalArgumentException("A non-waivable formal finding cannot be advisory.");
        this.category = clean(category);
        this.hardBlock = hardBlock;
        this.advisory = advisory;
        this.code = clean(code);
        this.title = clean(title);
        this.detail = clean(detail);
        this.needsExpert = needsExpert;
    }

    public String category() { return category; }
    public String code() { return code; }
    public String title() { return title; }
    public String detail() { return detail; }
    public boolean needsExpert() { return needsExpert; }
    public boolean hardBlock() { return hardBlock; }
    public boolean advisory() { return advisory; }
    public Decision decision() { return decision; }
    public String justification() { return justification; }

    /** Records an axiom this finding is about. Evidence only; it changes nothing. */
    public VerificationFinding relate(Object axiom) {
        if (axiom != null && !related.contains(axiom)) related.add(axiom);
        return this;
    }

    /** The axioms this finding is about, in the order they were recorded. */
    public java.util.List<Object> related() { return java.util.Collections.unmodifiableList(related); }

    public void decide(Decision choice, String reason) {
        if (hardBlock) throw new IllegalArgumentException(
                "Formal OWL 2 DL violations require a corrected ontology and reverification; "
                + "they cannot be waived by an expert decision.");
        if (choice == null || choice == Decision.UNRESOLVED) {
            decision = Decision.UNRESOLVED;
            justification = "";
            return;
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("Record a reason for the expert decision.");
        }
        decision = choice;
        justification = clean(reason);
    }

    public boolean blocksApproval() {
        return !advisory && (hardBlock || (needsExpert && (decision == Decision.UNRESOLVED
                || decision == Decision.NEEDS_CORRECTION)));
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
