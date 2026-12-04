package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Suggests ODPA content patterns for the competency questions, in one of the two ways
 * Settings offers. The user decides which suggestions to add.
 * <ul>
 *   <li>{@link Mode#KEYWORDS}, as in eXtreme Design: the CQs' content words are matched
 *       against each pattern's name, intent, own competency questions and domains. Words
 *       that many patterns share count less than rare ones. Local and instant; nothing is
 *       sent.</li>
 *   <li>{@link Mode#LLM}: one call with the CQs, the scenario and every pattern's name and
 *       intent; the model picks the patterns and says why.</li>
 * </ul>
 */
public final class PatternRecommender {

    public enum Mode {
        KEYWORDS("Keyword match (as in eXtreme Design)"),
        LLM("LLM (one call, when you click Suggest)");

        private final String label;

        Mode(String label) {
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

    /** At most this many suggestions: each added pattern goes into every Ontogenia call. */
    public static final int MAX = 8;

    /** One suggested pattern, the CQs it fits (numbered from 1) and why. */
    public static final class Suggestion {
        private final PatternCatalogue.Entry entry;
        private final List<Integer> cqs;
        private final String why;

        public Suggestion(PatternCatalogue.Entry entry, List<Integer> cqs, String why) {
            this.entry = entry;
            this.cqs = Collections.unmodifiableList(cqs);
            this.why = why;
        }

        public PatternCatalogue.Entry entry() { return entry; }
        public List<Integer> cqs() { return cqs; }
        public String why() { return why; }
    }

    private PatternRecommender() { }

    // ----------------------------------------------------------------- keywords

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "what", "which", "who", "whom", "whose", "where", "when", "why", "how", "is", "are", "was",
            "were", "be", "been", "being", "do", "does", "did", "done", "can", "could", "should", "would",
            "will", "shall", "may", "might", "must", "the", "a", "an", "of", "in", "on", "at", "to", "for",
            "from", "by", "with", "about", "into", "onto", "over", "under", "between", "during", "and",
            "or", "not", "no", "yes", "there", "this", "that", "these", "those", "it", "its", "they",
            "them", "their", "has", "have", "had", "all", "any", "some", "each", "every", "other",
            "another", "such", "same", "more", "most", "many", "much", "given", "certain", "kind",
            "type", "sort", "list", "name", "thing", "one", "use", "used", "also", "than", "then", "i",
            "we", "you", "he", "she", "my", "our", "your", "his", "her", "as", "if", "so", "get", "make",
            "made", "very", "just", "only", "own", "per", "via", "etc", "ie", "eg", "represent", "pattern",
            "model", "ontology", "odp", "intent", "allow", "describe", "need", "needed", "take", "taken",
            "took", "happen", "happened", "long", "know", "known", "find", "give", "able", "possible",
            "live", "lives", "lived", "exist", "exists"));

    /** A word matching more than this share of the patterns says little about any one of them. */
    private static final double COMMON = 0.4;

    /**
     * Patterns whose name, intent, own CQs or domains share words with the CQs, best first.
     * A pattern is suggested when a word matches its name or intent, or two words match its
     * CQs or domains.
     */
    public static List<Suggestion> byKeywords(PatternCatalogue catalogue, List<String> questions, int max) {
        List<PatternCatalogue.Entry> entries = catalogue.entries();
        if (entries.isEmpty() || questions.isEmpty()) return new ArrayList<>();

        // Content words of the CQs: stem → the word as first written, and the CQs using it.
        Map<String, String> shown = new LinkedHashMap<>();
        Map<String, Set<Integer>> usedIn = new LinkedHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            for (String word : words(questions.get(i))) {
                String stem = stem(word);
                shown.putIfAbsent(stem, word);
                usedIn.computeIfAbsent(stem, k -> new LinkedHashSet<>()).add(i + 1);
            }
        }

        List<Fields> fields = new ArrayList<>();
        for (PatternCatalogue.Entry entry : entries) fields.add(new Fields(entry));

        double[] scores = new double[entries.size()];
        List<List<String>> matched = new ArrayList<>();
        List<Set<Integer>> cqs = new ArrayList<>();
        int[] strong = new int[entries.size()];
        int[] weak = new int[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            matched.add(new ArrayList<>());
            cqs.add(new java.util.TreeSet<>());
        }
        for (Map.Entry<String, Set<Integer>> word : usedIn.entrySet()) {
            String stem = word.getKey();
            double[] weight = new double[entries.size()];
            int frequency = 0;
            for (int i = 0; i < entries.size(); i++) {
                weight[i] = fields.get(i).weight(stem);
                if (weight[i] > 0) frequency++;
            }
            if (frequency == 0 || frequency > COMMON * entries.size()) continue;
            double rarity = Math.log((double) entries.size() / frequency) + 1;
            for (int i = 0; i < entries.size(); i++) {
                if (weight[i] == 0) continue;
                scores[i] += weight[i] * rarity * word.getValue().size();
                matched.get(i).add(shown.get(stem));
                cqs.get(i).addAll(word.getValue());
                if (weight[i] >= Fields.INTENT) strong[i]++;
                else weak[i]++;
            }
        }

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (strong[i] > 0 || weak[i] >= 2) order.add(i);
        }
        order.sort((a, b) -> scores[a] != scores[b] ? Double.compare(scores[b], scores[a])
                : Long.compare(entries.get(a).size(), entries.get(b).size()));
        List<Suggestion> out = new ArrayList<>();
        for (int i : order) {
            if (out.size() == max) break;
            out.add(new Suggestion(entries.get(i), new ArrayList<>(cqs.get(i)),
                    "Your CQs mention " + String.join(", ", matched.get(i)) + "."));
        }
        return out;
    }

    /** One pattern's text, by field; a word found in several fields counts for the best one. */
    private static final class Fields {
        static final double NAME = 3;
        static final double INTENT = 2;
        static final double QUESTIONS = 1.5;
        static final double DOMAINS = 1;

        private final String squashedName;
        private final Set<String> name;
        private final Set<String> intent;
        private final Set<String> questions;
        private final Set<String> domains;

        Fields(PatternCatalogue.Entry entry) {
            String both = entry.folder() + " " + entry.name();
            squashedName = both.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            name = stems(splitCamel(both));
            intent = stems(entry.intent());
            questions = stems(entry.questions());
            domains = stems(entry.domains());
        }

        double weight(String stem) {
            // Folder names are often run together (agentrole): look inside them too.
            if (matches(stem, name) || (stem.length() >= 4 && squashedName.contains(stem))) return NAME;
            if (matches(stem, intent)) return INTENT;
            if (matches(stem, questions)) return QUESTIONS;
            if (matches(stem, domains)) return DOMAINS;
            return 0;
        }

        private static boolean matches(String stem, Set<String> stems) {
            if (stems.contains(stem)) return true;
            for (String other : stems) {
                String shorter = other.length() < stem.length() ? other : stem;
                String longer = shorter == other ? stem : other;
                if (shorter.length() >= 5 && longer.startsWith(shorter)) return true;
            }
            return false;
        }

        private static Set<String> stems(String text) {
            Set<String> out = new HashSet<>();
            for (String word : words(text)) out.add(stem(word));
            return out;
        }
    }

    /** The CQs (numbered from 1) that no suggestion fits. */
    public static List<Integer> uncovered(List<Suggestion> suggestions, int questionCount) {
        Set<Integer> covered = new HashSet<>();
        for (Suggestion suggestion : suggestions) covered.addAll(suggestion.cqs());
        List<Integer> out = new ArrayList<>();
        for (int i = 1; i <= questionCount; i++) {
            if (!covered.contains(i)) out.add(i);
        }
        return out;
    }

    /** The CQs' content words, as first written, one per stem, at most {@code max}: search terms. */
    public static List<String> keywords(List<String> questions, int max) {
        Map<String, String> byStem = new LinkedHashMap<>();
        for (String question : questions) {
            for (String word : words(question)) byStem.putIfAbsent(stem(word), word);
        }
        List<String> out = new ArrayList<>(byStem.values());
        return out.size() > max ? out.subList(0, max) : out;
    }

    /** Lower-case content words of three letters or more, stop words dropped. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String word : splitCamel(text).toLowerCase(Locale.ROOT).split("[^a-z]+")) {
            if (word.length() >= 3 && !STOP.contains(word)) out.add(word);
        }
        return out;
    }

    /** Light stemming, the same on both sides: plural, -ing, -ed and a final e. */
    static String stem(String word) {
        String w = word;
        if (w.endsWith("ies") && w.length() > 4) w = w.substring(0, w.length() - 3) + "y";
        else if (w.endsWith("sses")) w = w.substring(0, w.length() - 2);
        else if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")
                && w.length() > 3) w = w.substring(0, w.length() - 1);
        if (w.endsWith("ing") && w.length() > 5) w = w.substring(0, w.length() - 3);
        else if (w.endsWith("ed") && w.length() > 4) w = w.substring(0, w.length() - 2);
        if (w.endsWith("e") && w.length() > 3) w = w.substring(0, w.length() - 1);
        return w;
    }

    private static String splitCamel(String text) {
        return text == null ? "" : text.replaceAll("([a-z])([A-Z])", "$1 $2");
    }

    // ---------------------------------------------------------------------- LLM

    public static final String SYSTEM_PROMPT = "You select ontology design patterns for an ontology "
            + "engineer, as in eXtreme Design: a content pattern fits when its intent covers what a "
            + "competency question asks.";

    private static final int INTENT_CHARS = 160;

    /** The one call of the LLM recommender: the CQs, the scenario and the whole catalogue. */
    public static String llmPrompt(PatternCatalogue catalogue, List<String> questions, String scenario) {
        StringBuilder out = new StringBuilder();
        if (scenario != null && !scenario.trim().isEmpty()) {
            out.append("Scenario: '").append(scenario.trim()).append("'\n\n");
        }
        out.append("Competency questions:\n");
        for (int i = 0; i < questions.size(); i++) {
            out.append(i + 1).append(". ").append(questions.get(i)).append('\n');
        }
        out.append("\nContent ontology design patterns available (name: intent [domains]):\n");
        for (PatternCatalogue.Entry entry : catalogue.entries()) {
            out.append(entry.folder());
            String intent = entry.intent().trim();
            if (!intent.isEmpty()) {
                out.append(": ").append(intent.length() > INTENT_CHARS
                        ? intent.substring(0, INTENT_CHARS) + "…" : intent);
            }
            if (!entry.domains().trim().isEmpty()) out.append(" [").append(entry.domains().trim()).append(']');
            out.append('\n');
        }
        out.append("\nChoose the patterns, at most ").append(MAX).append(", that would help answer these "
                + "competency questions, best first. Use only names from the list, written exactly as "
                + "listed. Answer with JSON only, no other text:\n"
                + "[{\"pattern\": \"AgentRole\", \"cqs\": [1, 3], \"why\": \"one short sentence\"}]\n"
                + "If no pattern fits, answer [].");
        return out.toString();
    }

    /**
     * The model's choices, in its order. Names not in the catalogue are dropped.
     *
     * @throws IllegalArgumentException when the answer holds no JSON list
     */
    public static List<Suggestion> fromLlmAnswer(PatternCatalogue catalogue, String answer, int max) {
        String text = answer == null ? "" : answer;
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("the answer was not the JSON list asked for");
        }
        Object parsed;
        try {
            parsed = Json.parse(text.substring(start, end + 1));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("the answer's JSON did not parse (" + e.getMessage() + ")");
        }
        if (!(parsed instanceof List)) {
            throw new IllegalArgumentException("the answer was not the JSON list asked for");
        }
        Map<String, PatternCatalogue.Entry> byName = new LinkedHashMap<>();
        for (PatternCatalogue.Entry entry : catalogue.entries()) {
            byName.putIfAbsent(entry.folder().toLowerCase(Locale.ROOT), entry);
        }
        for (PatternCatalogue.Entry entry : catalogue.entries()) {
            byName.putIfAbsent(entry.name().toLowerCase(Locale.ROOT), entry);
        }
        List<Suggestion> out = new ArrayList<>();
        Set<PatternCatalogue.Entry> seen = new HashSet<>();
        for (Object item : (List<?>) parsed) {
            String name = Json.digString(item, "pattern");
            PatternCatalogue.Entry entry = name == null ? null : byName.get(name.trim().toLowerCase(Locale.ROOT));
            if (entry == null || !seen.add(entry)) continue;
            List<Integer> cqs = new ArrayList<>();
            Object numbers = Json.dig(item, "cqs");
            if (numbers instanceof List) {
                for (Object number : (List<?>) numbers) {
                    if (number instanceof Number) cqs.add(((Number) number).intValue());
                }
            }
            String why = Json.digString(item, "why");
            out.add(new Suggestion(entry, cqs, why == null ? "" : why.trim()));
            if (out.size() == max) break;
        }
        return out;
    }
}
