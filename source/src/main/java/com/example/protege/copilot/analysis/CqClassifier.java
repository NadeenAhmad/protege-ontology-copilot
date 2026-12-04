package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CompetencyQuestion;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A rules-only first pass at classifying competency questions on both axes.
 *
 * This exists so the Copilot is useful with no LLM configured at all. It is a
 * lexical heuristic, not a semantic analysis: it flags its own weak calls via
 * {@link CompetencyQuestion#isLowConfidence()} so the user knows which rows to
 * review, and the LLM classifier can overwrite any of them.
 *
 * <p>On provenance: the Scoping/Verified criterion is taken from Alharbi et al.
 * (EKAW 2024) - scoping CQs delimit the domain, verified CQs can be turned
 * straight into a query. That paper supplies the criterion but no cues, so the
 * specific trigger words below are ours.
 */
public final class CqClassifier {

    /** Cues that answering needs entailment rather than a lookup. */
    private static final String[] REASONING_CUES = {
            "all", "every", "any", "always", "never", "must", "cannot", "can not",
            "subclass", "sub-class", "kind of", "type of", "a form of", "belongs to",
            "transitive", "transitively", "indirectly", "ancestor", "descendant",
            "inferred", "implied", "entail", "entailed", "consistent", "inconsistent",
            "equivalent", "the same as", "disjoint", "overlap",
            "at least", "at most", "exactly", "no more than", "only",
            "classify", "classified", "which class", "what kind",
            "not", "without", "except", "other than",
    };

    /** Cues that a plain query over asserted facts is enough. */
    private static final String[] RETRIEVAL_CUES = {
            "list", "how many", "who", "when", "where", "name the",
            "what is the", "what are the", "which", "give me", "show me",
            "how much", "what date", "what time",
    };

    /** Cues that the question is about what the ontology should cover. */
    private static final String[] SCOPING_CUES = {
            "should the", "should we", "should it", "need to cover", "needs to cover",
            "in scope", "out of scope", "the scope", "cover", "covered",
            "represent", "represented", "model", "modelled", "modeled",
            "what information", "what aspects", "which aspects", "what data",
            "what is meant by", "what do we mean", "how do we define",
            "relevant to", "important for", "main types", "main kinds",
            "what are the types", "what are the kinds", "granularity",
    };

    /** Cues of a concrete, directly answerable question. */
    private static final String[] VERIFIED_CUES = {
            "how many", "which", "who", "when", "where", "list",
            "what is the", "does", "do", "is there", "are there", "has", "have",
    };

    private CqClassifier() {
    }

    /** Classifies one question in place. */
    public static void classify(CompetencyQuestion question) {
        String text = question.text().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return;
        }
        int reasoningHits = countHits(text, REASONING_PATTERNS);
        int retrievalHits = countHits(text, RETRIEVAL_PATTERNS);
        int scopingHits = countHits(text, SCOPING_PATTERNS);
        int verifiedHits = countHits(text, VERIFIED_PATTERNS);

        CompetencyQuestion.Inference inference;
        String inferenceWhy;
        if (reasoningHits > 0) {
            inference = CompetencyQuestion.Inference.REASONING;
            inferenceWhy = "matched " + reasoningHits + " entailment cue(s) "
                    + "(quantification, negation, subsumption or cardinality)";
        } else {
            inference = CompetencyQuestion.Inference.RETRIEVAL;
            inferenceWhy = retrievalHits > 0
                    ? "reads as a direct lookup over asserted facts"
                    : "no entailment cue found, so treated as a lookup";
        }

        CompetencyQuestion.Role role;
        String roleWhy;
        if (scopingHits > verifiedHits) {
            role = CompetencyQuestion.Role.SCOPING;
            roleWhy = "phrased in terms of what the ontology should cover, "
                    + "rather than as a query with an answer set";
        } else if (verifiedHits > 0) {
            role = CompetencyQuestion.Role.VERIFIED;
            roleWhy = "looks directly transformable into a query";
        } else {
            role = CompetencyQuestion.Role.SCOPING;
            roleWhy = "no concrete query shape detected; defaulting to scoping";
        }

        // Flag the calls a human should look at: no signal either way, or a tie.
        boolean weak = (reasoningHits == 0 && retrievalHits == 0)
                || (scopingHits == 0 && verifiedHits == 0)
                || (scopingHits > 0 && scopingHits == verifiedHits);

        question.classify(inference, role,
                inferenceWhy + "; " + roleWhy,
                "heuristic", weak);
    }

    /**
     * Cue matchers, compiled once.
     *
     * These must match on word boundaries, not as bare substrings. Plain
     * {@code contains} makes "how m(any o)rders" match the "any" cue and
     * "sm(all)" match "all", which silently mislabels ordinary retrieval
     * questions as needing a reasoner.
     */
    private static final Pattern[] REASONING_PATTERNS = compile(REASONING_CUES);
    private static final Pattern[] RETRIEVAL_PATTERNS = compile(RETRIEVAL_CUES);
    private static final Pattern[] SCOPING_PATTERNS = compile(SCOPING_CUES);
    private static final Pattern[] VERIFIED_PATTERNS = compile(VERIFIED_CUES);

    private static Pattern[] compile(String[] cues) {
        Pattern[] patterns = new Pattern[cues.length];
        for (int i = 0; i < cues.length; i++) {
            patterns[i] = Pattern.compile(
                    "\\b" + Pattern.quote(cues[i]) + "\\b", Pattern.CASE_INSENSITIVE);
        }
        return patterns;
    }

    private static int countHits(String text, Pattern[] patterns) {
        int hits = 0;
        for (Pattern pattern : patterns) {
            if (pattern.matcher(text).find()) {
                hits++;
            }
        }
        return hits;
    }
}
