package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CandidateConcept;
import com.example.protege.copilot.model.CandidateRelationship;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.DomainNote;
import com.example.protege.copilot.model.ExtractionResult;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts candidate concepts, relationships and domain notes from the inputs using
 * local rules only.
 *
 * This is shallow by design - term frequency, a stop list, and a handful of surface
 * patterns. It exists so that the Analysis tab does something useful with no model
 * configured, and so there is a baseline to compare the LLM's output against. For
 * prose of any subtlety the LLM path will do considerably better, and the UI says so.
 */
public final class HeuristicExtractor {

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "a", "an", "the", "and", "or", "but", "if", "then", "than", "that", "this",
            "these", "those", "is", "are", "was", "were", "be", "been", "being", "am",
            "do", "does", "did", "done", "have", "has", "had", "having",
            "can", "could", "will", "would", "shall", "should", "may", "might", "must",
            "i", "you", "he", "she", "it", "we", "they", "them", "their", "his", "her",
            "its", "our", "your", "my", "me", "us", "him",
            "of", "in", "on", "at", "to", "for", "with", "by", "from", "as", "into",
            "about", "between", "through", "during", "before", "after", "above", "below",
            "up", "down", "out", "off", "over", "under", "again", "further",
            "what", "which", "who", "whom", "whose", "when", "where", "why", "how",
            "all", "any", "both", "each", "few", "more", "most", "other", "some", "such",
            "no", "nor", "not", "only", "own", "same", "so", "too", "very", "just",
            "there", "here", "also", "want", "need", "like", "get", "make", "made",
            "given", "list", "many", "much", "used", "using", "use", "provide", "provided",
            "system", "data", "information", "ontology", "class", "classes", "order",
            "able", "want", "wants", "role", "user", "users"
    ));

    /** Verbs that usually signal a relation worth modelling as an object property. */
    private static final String VERB_ALTERNATION =
            "has|have|contains|contain|includes|include|belongs to|belong to|"
            + "is part of|are part of|part of|consists of|consist of|produces|produce|"
            + "requires|require|uses|use|performs|perform|manages|manage|owns|own|"
            + "creates|create|supplies|supply|provides|provide|causes|cause|"
            + "works for|works at|located in|located at|made of|made from|"
            + "refers to|relates to|depends on|associated with|assigned to";

    /** "<Term> <verb> <Term>" over multi-word terms. */
    private static final Pattern RELATION_PATTERN = Pattern.compile(
            "([\\p{L}][\\p{L}\\- ]{1,40}?)\\s+(" + VERB_ALTERNATION + ")\\s+([\\p{L}][\\p{L}\\- ]{1,40}?)"
            + "(?=[\\s,.;:?!]|$)",
            Pattern.CASE_INSENSITIVE);

    /** CREATE TABLE <name> ( ... ) */
    private static final Pattern CREATE_TABLE = Pattern.compile(
            "create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?[`\"\\[]?([\\w.]+)[`\"\\]]?\\s*\\(",
            Pattern.CASE_INSENSITIVE);

    /** REFERENCES <table> */
    private static final Pattern REFERENCES = Pattern.compile(
            "references\\s+[`\"\\[]?([\\w.]+)[`\"\\]]?", Pattern.CASE_INSENSITIVE);

    /** Sentences carrying a constraint worth recording as a domain note. */
    private static final Pattern CONSTRAINT_SENTENCE = Pattern.compile(
            "\\b(must|shall|cannot|may not|required|mandatory|at least|at most|exactly|"
            + "unique|never|always|only if|measured in|expressed in|unit of)\\b",
            Pattern.CASE_INSENSITIVE);

    private HeuristicExtractor() {
    }

    /** Runs extraction over every input in the project, replacing prior results. */
    public static void extract(CopilotProject project) {
        ExtractionResult result = project.extraction();
        result.clear();
        result.setProducedBy("heuristic");

        for (InputArtifact artifact : project.inputs()) {
            if (!artifact.hasContent()) {
                continue;
            }
            if (artifact.type() == InputType.DB_SCHEMA) {
                extractFromSchema(artifact, result);
            } else if (artifact.type() != InputType.ONTOLOGY_FRAGMENT
                    && artifact.type() != InputType.DESIGN_PATTERNS) {
                // Ontology fragments are inspected with the OWL API instead, by
                // OntologyFragmentReader - parsing them as prose would be nonsense.
                // Design patterns are OWL too, and are consumed only by Ontogenia.
                extractFromText(artifact, result);
            }
        }

        // The requirements text is itself evidence about the domain.
        String domain = project.requirements().domain();
        if (!domain.trim().isEmpty()) {
            for (String term : candidateTerms(domain, 1).keySet()) {
                result.addConcept(new CandidateConcept(titleCase(term),
                        "named in the stated domain", domain.trim(), "Requirements: domain", 2));
            }
        }

        result.sortConceptsBySupport();
        result.setSummary(buildSummary(result, project));
    }

    // ----------------------------------------------------------------- schema

    private static void extractFromSchema(InputArtifact artifact, ExtractionResult result) {
        String source = sourceLabel(artifact);
        String content = artifact.content();

        Matcher tables = CREATE_TABLE.matcher(content);
        List<String> tableNames = new ArrayList<>();
        while (tables.find()) {
            String raw = tables.group(1);
            String simple = raw.contains(".") ? raw.substring(raw.lastIndexOf('.') + 1) : raw;
            tableNames.add(simple);
            result.addConcept(new CandidateConcept(
                    titleCase(singularise(humanise(simple))),
                    "table in the supplied schema",
                    "CREATE TABLE " + raw,
                    source, 3));
        }

        // Foreign keys are the schema's own statement of how things relate.
        Matcher refs = REFERENCES.matcher(content);
        int tableCursor = 0;
        String[] statements = content.split(";");
        for (String statement : statements) {
            Matcher tableInStatement = CREATE_TABLE.matcher(statement);
            if (!tableInStatement.find()) {
                continue;
            }
            String owningRaw = tableInStatement.group(1);
            String owning = owningRaw.contains(".")
                    ? owningRaw.substring(owningRaw.lastIndexOf('.') + 1) : owningRaw;
            Matcher localRefs = REFERENCES.matcher(statement);
            while (localRefs.find()) {
                String targetRaw = localRefs.group(1);
                String target = targetRaw.contains(".")
                        ? targetRaw.substring(targetRaw.lastIndexOf('.') + 1) : targetRaw;
                String subject = titleCase(singularise(humanise(owning)));
                String object = titleCase(singularise(humanise(target)));
                result.addRelationship(new CandidateRelationship(
                        subject,
                        "references " + object.toLowerCase(Locale.ROOT),
                        object,
                        "FOREIGN KEY ... REFERENCES " + targetRaw,
                        source));
            }
        }
        if (refs.reset().find()) {
            result.addDomainNote(new DomainNote(
                    "Foreign keys are not automatically object properties",
                    "Each FK may be a genuine relation, a reified association table, or pure "
                    + "implementation plumbing. Decide per key before accepting.",
                    source));
        }
        if (!tableNames.isEmpty()) {
            result.addDomainNote(new DomainNote(
                    "Schema-derived names need review",
                    "Table and column names carry database conventions (plurals, prefixes, "
                    + "abbreviations, surrogate keys). Rename to domain vocabulary as you accept them.",
                    source));
        }
        if (!artifact.userExplanation().trim().isEmpty()) {
            result.addDomainNote(new DomainNote(
                    "How the user said to treat this schema",
                    artifact.userExplanation().trim(), source));
        }
    }

    // ------------------------------------------------------------------- text

    private static void extractFromText(InputArtifact artifact, ExtractionResult result) {
        String source = sourceLabel(artifact);
        String content = artifact.content();

        int minimumMentions = artifact.approximateWordCount() > 400 ? 2 : 1;
        Map<String, Integer> terms = candidateTerms(content, minimumMentions);
        for (Map.Entry<String, Integer> entry : terms.entrySet()) {
            result.addConcept(new CandidateConcept(
                    titleCase(entry.getKey()),
                    "recurring term (" + entry.getValue() + " mention"
                            + (entry.getValue() == 1 ? "" : "s") + ")",
                    firstSentenceContaining(content, entry.getKey()),
                    source,
                    entry.getValue()));
        }

        Matcher relations = RELATION_PATTERN.matcher(content);
        while (relations.find()) {
            String subject = cleanTerm(relations.group(1));
            String predicate = relations.group(2).trim().toLowerCase(Locale.ROOT);
            String object = cleanTerm(relations.group(3));
            if (subject.isEmpty() || object.isEmpty()
                    || subject.equalsIgnoreCase(object)) {
                continue;
            }
            result.addRelationship(new CandidateRelationship(
                    titleCase(subject), predicate, titleCase(object),
                    trimTo(relations.group(0).trim(), 120), source));
        }

        for (String sentence : content.split("(?<=[.!?])\\s+|\\R")) {
            String trimmed = sentence.trim();
            if (trimmed.length() < 15 || !CONSTRAINT_SENTENCE.matcher(trimmed).find()) {
                continue;
            }
            result.addDomainNote(new DomainNote(
                    "Possible constraint", trimTo(trimmed, 240), source));
        }

        if (!artifact.userExplanation().trim().isEmpty()) {
            result.addDomainNote(new DomainNote(
                    "How the user said to treat \"" + displayName(artifact) + "\"",
                    artifact.userExplanation().trim(), source));
        }
    }

    /**
     * Frequency-ranked multi-word candidate terms: maximal runs of non-stop words,
     * plus the individual non-stop words themselves.
     */
    private static Map<String, Integer> candidateTerms(String text, int minimumMentions) {
        Map<String, Integer> counts = new HashMap<>();
        for (String sentence : text.split("(?<=[.!?])\\s+|\\R|[,;:()\\[\\]\"]")) {
            List<String> run = new ArrayList<>();
            for (String rawWord : sentence.split("[^\\p{L}\\-]+")) {
                String word = rawWord.trim().toLowerCase(Locale.ROOT);
                if (word.length() < 3 || STOP_WORDS.contains(word)) {
                    flushRun(run, counts);
                    continue;
                }
                run.add(word);
                if (run.size() > 3) {
                    run.remove(0);
                }
            }
            flushRun(run, counts);
        }
        Map<String, Integer> kept = new HashMap<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() >= minimumMentions) {
                kept.put(entry.getKey(), entry.getValue());
            }
        }
        // Guard against a pathological input swamping the table.
        if (kept.size() > 120) {
            List<Map.Entry<String, Integer>> ranked = new ArrayList<>(kept.entrySet());
            ranked.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            Map<String, Integer> trimmed = new HashMap<>();
            for (Map.Entry<String, Integer> entry : ranked.subList(0, 120)) {
                trimmed.put(entry.getKey(), entry.getValue());
            }
            return trimmed;
        }
        return kept;
    }

    private static void flushRun(List<String> run, Map<String, Integer> counts) {
        if (run.isEmpty()) {
            return;
        }
        String phrase = String.join(" ", run);
        counts.merge(phrase, 1, Integer::sum);
        if (run.size() > 1) {
            // Also count the head word on its own.
            counts.merge(run.get(run.size() - 1), 1, Integer::sum);
        }
        run.clear();
    }

    // ---------------------------------------------------------------- helpers

    private static String buildSummary(ExtractionResult result, CopilotProject project) {
        return "Local rules over " + project.inputs().size() + " input(s): "
                + result.concepts().size() + " candidate concept(s), "
                + result.relationships().size() + " candidate relationship(s), "
                + result.domainNotes().size() + " domain note(s). "
                + "Shallow frequency-and-pattern analysis — expect noise, and prefer the "
                + "LLM pass for prose.";
    }

    private static String sourceLabel(InputArtifact artifact) {
        return displayName(artifact) + " (" + artifact.type().label() + ")";
    }

    private static String displayName(InputArtifact artifact) {
        return artifact.name().isEmpty() ? artifact.type().label() : artifact.name();
    }

    private static String cleanTerm(String raw) {
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        // Strip a leading stop word, e.g. "the customer" -> "customer".
        String[] words = cleaned.split("\\s+");
        List<String> kept = new ArrayList<>();
        for (String word : words) {
            if (!STOP_WORDS.contains(word) && word.length() >= 2) {
                kept.add(word);
            }
        }
        if (kept.size() > 4) {
            kept = kept.subList(kept.size() - 4, kept.size());
        }
        return String.join(" ", kept);
    }

    private static String firstSentenceContaining(String text, String term) {
        for (String sentence : text.split("(?<=[.!?])\\s+|\\R")) {
            if (sentence.toLowerCase(Locale.ROOT).contains(term)) {
                return trimTo(sentence.trim(), 160);
            }
        }
        return "";
    }

    private static String trimTo(String text, int limit) {
        String collapsed = text.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= limit ? collapsed : collapsed.substring(0, limit) + "…";
    }

    /** snake_case / camelCase identifier to spaced words. */
    private static String humanise(String identifier) {
        String spaced = identifier.replaceAll("[_\\-]+", " ");
        spaced = spaced.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        return spaced.trim().toLowerCase(Locale.ROOT);
    }

    /** Crude English de-pluralisation, good enough for table names. */
    private static String singularise(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.endsWith("ies") && lower.length() > 4) {
            return lower.substring(0, lower.length() - 3) + "y";
        }
        if (lower.endsWith("sses") || lower.endsWith("shes") || lower.endsWith("ches")) {
            return lower.substring(0, lower.length() - 2);
        }
        if (lower.endsWith("s") && !lower.endsWith("ss") && !lower.endsWith("us")
                && !lower.endsWith("is") && lower.length() > 3) {
            return lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    private static String titleCase(String phrase) {
        StringBuilder out = new StringBuilder();
        for (String word : phrase.trim().split("\\s+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                out.append(word.substring(1));
            }
        }
        return out.toString();
    }
}
