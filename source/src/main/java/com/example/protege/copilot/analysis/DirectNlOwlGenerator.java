package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CompetencyQuestion;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import java.util.List;

/**
 * Phase-4 executable generation baseline.
 *
 * <p>This is deliberately simple: one LLM call maps the natural-language project
 * brief (plus optional supporting prose/CQs) to a Turtle ontology draft. The
 * result is parsed by {@link OntologyGenerator} and routed through the existing
 * Change Preview. It is inspired by da Silva et al. (ETFA 2024). The system
 * prompt below still names Mateiu & Groza on purpose: it is kept byte-identical
 * to the evaluated 0.9.38 prompt.</p>
 */
public final class DirectNlOwlGenerator {

    private DirectNlOwlGenerator() {
    }

    public static String systemPrompt() {
        return "You are an ontology engineer producing an initial OWL ontology draft from "
                + "a natural-language domain description.\n\n"
                + "This is a lightweight Direct NL→OWL baseline inspired by Mateiu & Groza "
                + "(SYNASC 2023). Do not claim to reproduce their fine-tuned model exactly.\n\n"
                + "MODELLING RULES:\n"
                + "- Model domain concepts as OWL classes only when the supplied text supports them.\n"
                + "- Use rdfs:subClassOf only for genuine is-a relationships: every child must be "
                + "a kind of its parent.\n"
                + "- Use owl:ObjectProperty for relationships between individuals/resources.\n"
                + "- Use owl:DatatypeProperty for literal values such as strings, numbers, dates, "
                + "measurements or codes.\n"
                + "- Give properties sensible rdfs:domain and rdfs:range when the text supports them.\n"
                + "- Prefer a small coherent ontology over speculative breadth.\n"
                + "- Do not invent facts, classes, restrictions or individuals that are not supported "
                + "by the supplied material.\n"
                + "- Add restrictions/disjointness only when they are clearly justified.\n"
                + "- Competency questions are requirements: include enough structure for them to be "
                + "answerable where possible.\n\n"
                + "STRICT TURTLE OUTPUT RULES:\n"
                + "- Return ONLY Turtle. No prose, markdown fences, headings or explanation.\n"
                + "- Declare @prefix owl:, rdf:, rdfs:, xsd:, and ex: exactly once.\n"
                + "- ex: MUST use the base IRI supplied by the user.\n"
                + "- Include a valid ontology header. Use the supplied base IRI with any trailing # removed as the ontology IRI.\n"
                + "- Explicitly type every class/property (owl:Class, owl:ObjectProperty, "
                + "owl:DatatypeProperty).\n"
                + "- Do not encode OWL vocabulary terms such as Class, ObjectProperty, SubClassOf, "
                + "domain or range as annotation values; express them as actual RDF/OWL triples.\n"
                + "- When the brief supplies domain concepts or relations, the draft must contain "
                + "actual structural OWL declarations/axioms, not only labels and comments.\n"
                + "- Add rdfs:label and concise rdfs:comment annotations to each generated class and "
                + "property.\n"
                + "- Every statement ends with a period.\n"
                + "- Never use function-style OWL syntax; output RDF/Turtle triples only.\n";
    }

    public static String userPrompt(CopilotProject project, String baseIri) {
        StringBuilder out = new StringBuilder();
        out.append("Base IRI for generated entities: ").append(baseIri).append("\n\n");
        out.append("PROJECT BRIEF\n")
           .append(project.requirements().toPromptBlock()).append('\n');

        List<CompetencyQuestion> questions = project.competencyQuestions();
        if (!questions.isEmpty()) {
            out.append("COMPETENCY QUESTIONS\n");
            for (int i = 0; i < questions.size(); i++) {
                out.append(i + 1).append(". ").append(questions.get(i).text()).append('\n');
            }
            out.append('\n');
        }

        for (InputArtifact artifact : project.inputs()) {
            if (!artifact.hasContent()) {
                continue;
            }
            if (artifact.type() != InputType.DOMAIN_DOCUMENT
                    && artifact.type() != InputType.USER_STORIES) {
                continue;
            }
            out.append("--- ").append(artifact.type().label());
            if (!artifact.name().isEmpty()) {
                out.append(" · ").append(artifact.name());
            }
            out.append(" ---\n");
            if (!artifact.userExplanation().trim().isEmpty()) {
                out.append("User note: ").append(artifact.userExplanation().trim()).append('\n');
            }
            out.append(clip(artifact.content(), 9000)).append("\n\n");
        }

        out.append("Generate a concise initial ontology draft now. Use only the supplied knowledge. "
                + "Return Turtle only.");
        return out.toString();
    }

    private static String clip(String text, int maxChars) {
        String value = text == null ? "" : text;
        if (value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars) + "\n[content clipped]";
    }
}
