package com.example.protege.copilot.model;

/**
 * A single competency question and its classification on two independent axes.
 *
 * <h2>Provenance of the two axes - please read before citing</h2>
 *
 * <b>Scoping vs Verified</b> comes from Alharbi, Tamma, Grasso and Payne,
 * "A Review and Comparison of Competency Question Engineering Approaches"
 * (EKAW 2024). That paper introduces them as two of three benchmark task
 * categories in its proposed CQsBEN benchmark, on an explicit queryability
 * criterion: scoping CQs "may help to define the domain, but are not used for
 * querying", whereas verified CQs "can be directly queried". The paper gives no
 * example CQs for either category and no linguistic cues, so the heuristics in
 * {@code CqClassifier} are our own operationalisation of its criterion, not a
 * procedure the paper specifies.
 *
 * <b>Retrieval vs Reasoning</b> is <i>not</i> from that paper. It contains no such
 * distinction and never discusses reasoners. We model it here because it is a
 * genuinely useful engineering axis - it decides whether a CQ can be answered by
 * SPARQL over asserted triples or needs an OWL reasoner - but it should be
 * attributed to the general ontology-engineering literature, not to Alharbi et al.
 */
public final class CompetencyQuestion {

    /**
     * Does answering this CQ require entailment, or only asserted facts?
     * Determines whether a reasoner must be in the loop.
     */
    public enum Inference {
        RETRIEVAL("Retrieval", "Answerable by querying asserted facts (e.g. plain SPARQL)."),
        REASONING("Reasoning", "Needs entailment: subsumption, classification, transitivity, negation."),
        UNCLASSIFIED("Unclassified", "Not yet classified.");

        private final String label;
        private final String description;

        Inference(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String label() {
            return label;
        }

        public String description() {
            return description;
        }
    }

    /**
     * Alharbi et al.'s queryability split: does this CQ delimit the domain, or is it
     * a concrete question the finished ontology must be able to answer?
     */
    public enum Role {
        SCOPING("Scoping", "Helps define the domain and its boundaries; not itself a query."),
        VERIFIED("Verified", "Can be transformed directly into a query and used as a test."),
        UNCLASSIFIED("Unclassified", "Not yet classified.");

        private final String label;
        private final String description;

        Role(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String label() {
            return label;
        }

        public String description() {
            return description;
        }
    }

    private final String text;
    private Inference inference = Inference.UNCLASSIFIED;
    private Role role = Role.UNCLASSIFIED;
    private String rationale = "";
    private String classifiedBy = "";
    private boolean lowConfidence;

    public CompetencyQuestion(String text) {
        this.text = text == null ? "" : text.trim();
    }

    public String text() {
        return text;
    }

    public Inference inference() {
        return inference;
    }

    public Role role() {
        return role;
    }

    public String rationale() {
        return rationale;
    }

    /** "heuristic" or the model name, so the user can tell rules from LLM output. */
    public String classifiedBy() {
        return classifiedBy;
    }

    public boolean isLowConfidence() {
        return lowConfidence;
    }

    public void classify(Inference inference, Role role, String rationale,
                         String classifiedBy, boolean lowConfidence) {
        this.inference = inference == null ? Inference.UNCLASSIFIED : inference;
        this.role = role == null ? Role.UNCLASSIFIED : role;
        this.rationale = rationale == null ? "" : rationale;
        this.classifiedBy = classifiedBy == null ? "" : classifiedBy;
        this.lowConfidence = lowConfidence;
    }

    public boolean isClassified() {
        return inference != Inference.UNCLASSIFIED || role != Role.UNCLASSIFIED;
    }

    @Override
    public String toString() {
        return text;
    }
}
