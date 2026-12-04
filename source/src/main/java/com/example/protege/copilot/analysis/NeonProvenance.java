package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Where each axiom of a NeOn-GPT draft came from, for the Explanation tab (as Ontogenia's
 * rows already have): the stage that first produced it, the generated CQs it serves, and
 * the reused IRIs it uses. Also a CQ coverage list for the run report. Both are advisory,
 * found by comparing words and stage outputs; neither ever blocks Apply.
 */
public final class NeonProvenance {

    private NeonProvenance() { }

    /** The generated (or reviewed) CQs, one per line, without numbering. */
    public static List<String> questions(String cqs) {
        List<String> out = new ArrayList<>();
        for (String line : (cqs == null ? "" : cqs).split("\n")) {
            String text = line.trim().replaceFirst("^(?:CQ[-\\s]?\\d+[:.)]?|\\d+[.):]|[-*•])\\s*", "").trim();
            if (text.endsWith("?")) out.add(text);
        }
        return out;
    }

    /** Origin note per axiom of {@code draft}, keyed by the axiom and by its annotation-free form. */
    public static Map<OWLAxiom, String> origins(NeonGptGenerator.Result result, OWLOntology draft, String namespace) {
        Map<OWLAxiom, String> out = new LinkedHashMap<>();
        if (result == null || draft == null) return out;
        List<NeonGptGenerator.StageRecord> stages = result.stages();
        Set<OWLAxiom> implementation = parsedAxioms(stage(stages, "OWL implementation (Turtle)"));
        Set<OWLAxiom> enrichment = parsedAxioms(stage(stages, "Formal enrichment"));
        List<String> cqs = questions(result.generatedCompetencyQuestions());
        List<Set<String>> cqWords = new ArrayList<>();
        for (String cq : cqs) cqWords.add(words(cq));
        String ns = namespace == null ? "" : namespace;
        for (OWLAxiom axiom : draft.getAxioms()) {
            OWLAxiom plain = axiom.getAxiomWithoutAnnotations();
            String stage = implementation.contains(plain) ? label(stages, "OWL implementation (Turtle)")
                    : enrichment.contains(plain) ? label(stages, "Formal enrichment")
                    : label(stages, "Documentation and grounded population");
            StringBuilder note = new StringBuilder("NeOn-GPT · first produced at ").append(stage);
            Set<String> entityWords = new HashSet<>();
            List<String> reused = new ArrayList<>();
            for (OWLEntity entity : axiom.getSignature()) {
                if (entity.isBuiltIn()) continue;
                entityWords.addAll(words(name(draft, entity)));
                String iri = entity.getIRI().toString();
                if (!ns.isEmpty() && !iri.startsWith(ns) && !entity.isOWLAnnotationProperty() && reused.size() < 2) {
                    reused.add(iri);
                }
            }
            int shown = 0;
            for (int i = 0; i < cqs.size() && shown < 2; i++) {
                if (overlaps(entityWords, cqWords.get(i))) {
                    note.append(shown == 0 ? " · serves " : "; ").append("CQ ").append(i + 1).append(": ")
                        .append(shorten(cqs.get(i), 90));
                    shown++;
                }
            }
            if (!reused.isEmpty()) note.append(" · reuses ").append(String.join(", ", reused));
            String text = note.toString();
            out.put(axiom, text);
            out.putIfAbsent(plain, text);
        }
        return out;
    }

    /**
     * Each CQ with the draft's entities whose names share its words, plus the gaps the model
     * itself reported ("NOT YET SUPPORTED") in the conceptual model.
     */
    public static String coverage(NeonGptGenerator.Result result, OWLOntology draft) {
        if (result == null) return "";
        List<String> cqs = questions(result.generatedCompetencyQuestions());
        if (cqs.isEmpty()) return "";
        Map<OWLEntity, Set<String>> names = new LinkedHashMap<>();
        if (draft != null) {
            for (OWLEntity entity : draft.getSignature()) {
                if (!entity.isBuiltIn() && !entity.isOWLAnnotationProperty() && !entity.isOWLDatatype()) {
                    names.put(entity, words(name(draft, entity)));
                }
            }
        }
        StringBuilder out = new StringBuilder();
        int covered = 0;
        for (int i = 0; i < cqs.size(); i++) {
            Set<String> words = words(cqs.get(i));
            List<String> matches = new ArrayList<>();
            for (Map.Entry<OWLEntity, Set<String>> entry : names.entrySet()) {
                if (overlaps(entry.getValue(), words) && matches.size() < 6) matches.add(name(draft, entry.getKey()));
            }
            if (!matches.isEmpty()) covered++;
            out.append(matches.isEmpty() ? "○ " : "✓ ").append("CQ ").append(i + 1).append(": ").append(cqs.get(i))
               .append("\n     ").append(matches.isEmpty() ? "no entity of the draft shares its words"
                       : String.join(", ", matches)).append('\n');
        }
        StringBuilder head = new StringBuilder();
        head.append(covered).append(" of ").append(cqs.size()).append(" CQs have entities whose names share ")
            .append("their words. A word match, not a proof that the CQ can be answered; advisory only.\n");
        List<String> gaps = new ArrayList<>();
        for (String line : result.cqToAxiomDesignTrace().split("\n")) {
            if (line.toUpperCase(Locale.ROOT).contains("NOT YET SUPPORTED") && gaps.size() < 10) gaps.add(line.trim());
        }
        if (!gaps.isEmpty()) {
            out.append("\nGaps the model reported in the conceptual model:\n");
            for (String gap : gaps) out.append("   ").append(shorten(gap, 200)).append('\n');
        }
        return head.append('\n').append(out).toString();
    }

    private static String stage(List<NeonGptGenerator.StageRecord> stages, String name) {
        for (NeonGptGenerator.StageRecord stage : stages) if (name.equals(stage.name())) return stage.output();
        return "";
    }

    /** "stage 7, OWL implementation (Turtle)". */
    private static String label(List<NeonGptGenerator.StageRecord> stages, String name) {
        int number = 0;
        for (NeonGptGenerator.StageRecord stage : stages) {
            if (NeonGptGenerator.CQ_REVIEWED_STAGE.equals(stage.name())) continue;
            number++;
            if (name.equals(stage.name())) return "stage " + number + ", " + name;
        }
        return name;
    }

    private static Set<OWLAxiom> parsedAxioms(String output) {
        Set<OWLAxiom> out = new HashSet<>();
        if (output == null || output.trim().isEmpty()) return out;
        try {
            OntologyGenerator.Result parsed = OntologyGenerator.parse(NeonGptGenerator.turtleOnly(output));
            if (parsed.isParsed()) {
                for (OWLAxiom axiom : parsed.ontology().getAxioms()) out.add(axiom.getAxiomWithoutAnnotations());
            }
        } catch (RuntimeException ignored) {
            // A stage that does not parse simply cannot be credited.
        }
        return out;
    }

    /** rdfs:label if present, else the IRI's local name. */
    static String name(OWLOntology ontology, OWLEntity entity) {
        if (ontology != null) {
            for (OWLAnnotationAssertionAxiom axiom : ontology.getAnnotationAssertionAxioms(entity.getIRI())) {
                if (axiom.getProperty().isLabel() && axiom.getValue() instanceof OWLLiteral) {
                    String text = ((OWLLiteral) axiom.getValue()).getLiteral().trim();
                    if (!text.isEmpty()) return text;
                }
            }
        }
        String iri = entity.getIRI().toString();
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    /** Words of four or more letters, lower case, plural s dropped; camelCase split. */
    static Set<String> words(String text) {
        Set<String> out = new LinkedHashSet<>();
        String split = (text == null ? "" : text).replaceAll("([a-z])([A-Z])", "$1 $2");
        for (String raw : split.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            String word = raw.endsWith("s") && raw.length() > 4 ? raw.substring(0, raw.length() - 1) : raw;
            if (word.length() >= 4 && !STOP.contains(word)) out.add(word);
        }
        return out;
    }

    private static final Set<String> STOP = new HashSet<>(java.util.Arrays.asList(
            "which", "what", "when", "where", "whom", "whose", "that", "this", "there", "their", "with",
            "have", "ha", "does", "from", "into", "each", "many", "much", "list", "give", "kind", "type"));

    private static boolean overlaps(Set<String> a, Set<String> b) {
        for (String word : a) if (b.contains(word)) return true;
        return false;
    }

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
