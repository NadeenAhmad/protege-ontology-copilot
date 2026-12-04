package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;

/**
 * Conservative, deterministic CQ-to-signature screening, not CQ answering.
 * Never claims entailment, SPARQL answerability, or semantic completeness.
 * CQ observations are advisory; they do not gate Apply or prove answerability.
 */
public final class CqCoverageAssessor {
    private CqCoverageAssessor() { }

    private static final Map<String, String[]> TOPICS = new LinkedHashMap<>();
    static {
        TOPICS.put("management", new String[]{"manag", "administrat"});
        TOPICS.put("participation", new String[]{"participat", "involv", "member"});
        TOPICS.put("leadership", new String[]{"lead", "principalinvestigator", "pi"});
        TOPICS.put("funding", new String[]{"fund", "grant", "sponsor"});
        TOPICS.put("start date", new String[]{"startdate", "start", "began", "begin"});
        TOPICS.put("end date", new String[]{"enddate", "end", "finish", "completion"});
        TOPICS.put("topic", new String[]{"topic", "subject", "investigat"});
    }

    public static List<VerificationFinding> assess(OWLOntology ontology, String generatedCqs) {
        if (ontology == null || generatedCqs == null || generatedCqs.trim().isEmpty())
            return Collections.emptyList();

        List<VerificationFinding> result = new ArrayList<>();
        List<NamedEntity> properties = new ArrayList<>();
        Set<String> classes = new LinkedHashSet<>();
        for (OWLClass c : ontology.getClassesInSignature())
            classes.add(normalize(c.getIRI().getShortForm()));
        for (OWLObjectProperty p : ontology.getObjectPropertiesInSignature())
            properties.add(new NamedEntity(p, names(ontology, p), "object property"));
        for (OWLDataProperty p : ontology.getDataPropertiesInSignature())
            properties.add(new NamedEntity(p, names(ontology, p), "data property"));

        int index = 0;
        for (String original : generatedCqs.split("\\R")) {
            String cq = original.trim();
            if (!cq.endsWith("?") || cq.length() < 10 || index >= 100) continue;
            index++;
            String question = normalize(cq.replaceFirst("^\\d+[.)]\\s*", ""));
            List<String> targets = new ArrayList<>();
            for (Map.Entry<String, String[]> t : TOPICS.entrySet()) {
                if (containsAny(question, t.getValue())) targets.add(t.getKey());
            }
            List<String> evidence = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            if (targets.isEmpty()) {
                missing.add("No supported deterministic CQ pattern recognized; manual structural assessment required");
            }
            for (String topic : targets) {
                boolean matched = false;
                for (NamedEntity p : properties) {
                    if (containsAny(p.names, TOPICS.get(topic))) {
                        matched = true;
                        evidence.add(topic + " → " + p.kind + " " + p.entity.getIRI()
                                + " (candidate by name/label; check domain, range, direction and restrictions)");
                        break;
                    }
                }
                if (!matched) missing.add("No matching declared property for " + topic);
            }
            if (question.contains("project") && classes.stream().noneMatch(c -> c.contains("project")))
                missing.add("No declared Project / ResearchProject class found");
            String status = missing.isEmpty() ? "POTENTIAL STRUCTURAL SUPPORT" : "REVIEW REQUIRED";
            String detail = "Automated keyword/name/label screening only (not a SPARQL execution or "
                    + "proof of semantic correctness). Status: " + status + ".\n"
                    + "Topics: " + (targets.isEmpty() ? "unrecognized" : String.join(", ", targets)) + ".\n"
                    + "Candidate evidence:\n- " + (evidence.isEmpty() ? "None" : String.join("\n- ", evidence))
                    + "\nMissing/uncertain:\n- " + (missing.isEmpty() ? "No obvious signature gap; still requires expert verification" : String.join("\n- ", missing))
                    + "\nCheck whether the axioms can support this question for populated data. "
                    + "Optional: record modeling evidence or a correction in an expert decision.";
            result.add(new VerificationFinding("CQ structural screening", "CQ-" + index,
                    cq, detail, true, false, true));
        }
        return result;
    }

    private static final class NamedEntity {
        private final OWLEntity entity;
        private final String names;
        private final String kind;
        private NamedEntity(OWLEntity entity, String names, String kind) {
            this.entity = entity; this.names = names; this.kind = kind;
        }
    }

    private static String names(OWLOntology ontology, OWLEntity entity) {
        StringBuilder names = new StringBuilder(normalize(entity.getIRI().getShortForm()));
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (!(axiom instanceof OWLAnnotationAssertionAxiom)) continue;
            OWLAnnotationAssertionAxiom annotation = (OWLAnnotationAssertionAxiom) axiom;
            if (annotation.getSubject().equals(entity.getIRI()) && annotation.getProperty().isLabel()) {
                if (annotation.getValue() instanceof OWLLiteral)
                    names.append(' ').append(normalize(((OWLLiteral) annotation.getValue()).getLiteral()));
            }
        }
        return names.toString();
    }

    private static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
    private static boolean containsAny(String haystack, String[] needles) {
        for (String needle : needles) if (haystack.contains(needle)) return true;
        return false;
    }
}
