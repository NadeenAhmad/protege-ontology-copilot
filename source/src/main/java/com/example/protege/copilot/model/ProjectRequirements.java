package com.example.protege.copilot.model;

/**
 * The requirements the user states before any ontology exists.
 *
 * Every field is optional on purpose: the Copilot has to be useful when the user
 * knows only their domain and a rough purpose, and it must never block on a form.
 */
public final class ProjectRequirements {

    /** Rough scale, used to steer the method recommendation. */
    public enum Size {
        UNSPECIFIED("Not specified", 0),
        SMALL("Small (< 100 classes)", 100),
        MEDIUM("Medium (100-1000 classes)", 1000),
        LARGE("Large (> 1000 classes)", Integer.MAX_VALUE);

        private final String label;
        private final int upperBound;

        Size(String label, int upperBound) {
            this.label = label;
            this.upperBound = upperBound;
        }

        public String label() {
            return label;
        }

        public int upperBound() {
            return upperBound;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** The ontology engineering methodology the user wants followed. */
    public enum Methodology {
        UNSPECIFIED("No preference"),
        EXTREME_DESIGN("eXtreme Design"),
        NEON("NeOn methodology"),
        /** No methodology: one quick draft to refine afterwards (recommends Direct NL→OWL). */
        QUICK_DRAFT("None — quick first draft");

        private final String label;

        Methodology(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }


    /**
     * Whether existing ontologies or design patterns are reused. Since 0.9.33 it is no longer a field of its own: it
     * follows step 1's ticks ("What do you already have?"), so the prompts keep their "Reuse policy" line. The options
     * "Must align with specified ontologies" and "Build from scratch" were dropped.
     */
    public enum ReusePolicy {
        UNSPECIFIED("Not specified"),
        REUSE_PREFERRED("Reuse existing ontologies where possible"),
        REUSE_PATTERNS("Reuse ontology design patterns");

        private final String label;

        ReusePolicy(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private String title = "";
    private String domain = "";
    private String description = "";
    private String intendedPurpose = "";
    private Size expectedSize = Size.UNSPECIFIED;
    /** Since 0.9.33: step 1's "What do you already have?" ticks. Design patterns and ontologies to reuse never both. */
    private final java.util.EnumSet<InputType> have = java.util.EnumSet.noneOf(InputType.class);
    private Methodology methodology = Methodology.UNSPECIFIED;
    private String languages = "";
    private String constraints = "";

    public String title() {
        return title;
    }

    public void setTitle(String title) {
        this.title = nullSafe(title);
    }

    public String domain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = nullSafe(domain);
    }

    public String description() {
        return description;
    }

    public void setDescription(String description) {
        this.description = nullSafe(description);
    }

    /** Intended purpose and the input the finished ontology is expected to consume. */
    public String intendedPurpose() {
        return intendedPurpose;
    }

    public void setIntendedPurpose(String intendedPurpose) {
        this.intendedPurpose = nullSafe(intendedPurpose);
    }

    public Size expectedSize() {
        return expectedSize;
    }

    public void setExpectedSize(Size expectedSize) {
        this.expectedSize = expectedSize == null ? Size.UNSPECIFIED : expectedSize;
    }

    /** Since 0.9.33 it follows the ticks: design patterns, else ontologies to reuse, else not specified. */
    public ReusePolicy reusePolicy() {
        if (have.contains(InputType.DESIGN_PATTERNS)) return ReusePolicy.REUSE_PATTERNS;
        if (have.contains(InputType.ONTOLOGY_FRAGMENT)) return ReusePolicy.REUSE_PREFERRED;
        return ReusePolicy.UNSPECIFIED;
    }

    /** Sets the matching tick (ontologies to reuse, or design patterns) and clears the other. */
    public void setReusePolicy(ReusePolicy reusePolicy) {
        have.remove(InputType.ONTOLOGY_FRAGMENT);
        have.remove(InputType.DESIGN_PATTERNS);
        if (reusePolicy == ReusePolicy.REUSE_PREFERRED) have.add(InputType.ONTOLOGY_FRAGMENT);
        if (reusePolicy == ReusePolicy.REUSE_PATTERNS) have.add(InputType.DESIGN_PATTERNS);
    }

    /** Since 0.9.33: what the user said they already have (step 1's ticks). */
    public java.util.Set<InputType> have() {
        return java.util.Collections.unmodifiableSet(have);
    }

    public boolean has(InputType kind) {
        return kind != null && have.contains(kind);
    }

    /**
     * Since 0.9.33. No method uses design patterns and ontologies to reuse together: the form
     * never ticks both; if both come, design patterns stay, as the recommendation would pick Ontogenia anyway.
     */
    public void setHave(java.util.Collection<InputType> kinds) {
        have.clear();
        if (kinds != null) {
            for (InputType kind : kinds) if (kind != null) have.add(kind);
        }
        if (have.contains(InputType.DESIGN_PATTERNS)) have.remove(InputType.ONTOLOGY_FRAGMENT);
    }

    public Methodology methodology() {
        return methodology;
    }

    public void setMethodology(Methodology methodology) {
        this.methodology = methodology == null ? Methodology.UNSPECIFIED : methodology;
    }

    /** Preferred natural language(s) for labels and annotations. */
    public String languages() {
        return languages;
    }

    public void setLanguages(String languages) {
        this.languages = nullSafe(languages);
    }

    public String constraints() {
        return constraints;
    }

    public void setConstraints(String constraints) {
        this.constraints = nullSafe(constraints);
    }

    public boolean isEmpty() {
        return title.isEmpty() && domain.isEmpty() && description.isEmpty()
                && intendedPurpose.isEmpty() && languages.isEmpty() && constraints.isEmpty()
                && expectedSize == Size.UNSPECIFIED && have.isEmpty()
                && methodology == Methodology.UNSPECIFIED;
    }

    /** How much of the form is filled in, 0-9. Drives the "what's missing" nudge. */
    public int completedFieldCount() {
        int count = 0;
        if (!title.isEmpty()) count++;
        if (!domain.isEmpty()) count++;
        if (!description.isEmpty()) count++;
        if (!intendedPurpose.isEmpty()) count++;
        if (!languages.isEmpty()) count++;
        if (!constraints.isEmpty()) count++;
        if (expectedSize != Size.UNSPECIFIED) count++;
        if (!have.isEmpty()) count++;
        if (methodology != Methodology.UNSPECIFIED) count++;
        return count;
    }

    public static final int TOTAL_FIELDS = 9;

    /** Renders the requirements as prose for inclusion in an LLM prompt. */
    public String toPromptBlock() {
        StringBuilder out = new StringBuilder();
        appendIfSet(out, "Project title", title);
        appendIfSet(out, "Domain", domain);
        appendIfSet(out, "Description", description);
        appendIfSet(out, "Intended purpose and input", intendedPurpose);
        if (expectedSize != Size.UNSPECIFIED) {
            appendIfSet(out, "Expected size", expectedSize.label());
        }
        // Since 0.9.33 from the ticks; the same line as before, so the prompts don't change.
        if (reusePolicy() != ReusePolicy.UNSPECIFIED) {
            appendIfSet(out, "Reuse policy", reusePolicy().label());
        }
        if (methodology != Methodology.UNSPECIFIED && methodology != Methodology.QUICK_DRAFT) {
            appendIfSet(out, "Methodology", methodology.label());
        }
        appendIfSet(out, "Preferred language(s)", languages);
        appendIfSet(out, "Additional requirements and constraints", constraints);
        return out.length() == 0 ? "(no requirements stated yet)" : out.toString();
    }

    private static void appendIfSet(StringBuilder out, String label, String value) {
        if (value != null && !value.trim().isEmpty()) {
            out.append(label).append(": ").append(value.trim()).append('\n');
        }
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
