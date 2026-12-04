package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;
import com.example.protege.copilot.model.CandidateConcept;
import com.example.protege.copilot.model.CandidateRelationship;
import com.example.protege.copilot.model.CompetencyQuestion;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.DomainNote;
import com.example.protege.copilot.model.ExtractionResult;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Prompt construction and response parsing for the model-backed passes.
 *
 * Kept separate from the transport layer so the prompts are reviewable in one
 * place, and separate from the UI so they can be tested without a live provider.
 */
public final class LlmAnalyst {

    /** Guardrail applied to every prompt: stay grounded, admit uncertainty. */
    private static final String COMMON_RULES =
            "You are assisting an ontology engineer working in Protégé.\n"
            + "Rules you must follow:\n"
            + "- Ground every answer in the supplied material. Do not invent domain facts.\n"
            + "- If the material is too thin to answer, say so rather than guessing.\n"
            + "- Prefer the user's own terminology over synonyms you would choose.\n"
            + "- Respond with JSON only. No prose before or after, no markdown fences.\n";

    private LlmAnalyst() {
    }

    // ------------------------------------------------- competency questions

    public static String classificationSystemPrompt() {
        return COMMON_RULES
            + "\nYou classify competency questions (CQs) on two independent axes.\n\n"
            + "AXIS 1 — inference. Either \"retrieval\" or \"reasoning\".\n"
            + "  retrieval: answerable by querying asserted facts, e.g. a plain SPARQL\n"
            + "             SELECT over the data, with no entailment needed.\n"
            + "  reasoning: needs an OWL reasoner — subsumption or classification,\n"
            + "             transitive closure, negation or complement, cardinality\n"
            + "             constraints, disjointness, or equivalence.\n\n"
            + "AXIS 2 — role. Either \"scoping\" or \"verified\".\n"
            + "  This axis follows Alharbi et al. (EKAW 2024), whose criterion is\n"
            + "  queryability:\n"
            + "  scoping:  the question helps define the domain and its boundaries but\n"
            + "            is not itself used for querying.\n"
            + "  verified: the question can be transformed directly into a query and\n"
            + "            used as a test of the finished ontology.\n\n"
            + "The two axes are independent: any combination is possible.\n\n"
            + "Do not mix the axes up. \"inference\" must be exactly \"retrieval\" or\n"
            + "\"reasoning\" — never \"scoping\" or \"verified\". \"role\" must be exactly\n"
            + "\"scoping\" or \"verified\" — never \"retrieval\" or \"reasoning\". Every\n"
            + "question gets a value on BOTH axes.\n\n"
            + "Return JSON of exactly this shape:\n"
            + "{\"classifications\":[{\"index\":0,\"inference\":\"retrieval|reasoning\","
            + "\"role\":\"scoping|verified\",\"confidence\":\"high|low\","
            + "\"rationale\":\"one sentence\"}]}\n"
            + "Include one entry for every question, using its given index.";
    }

    public static String classificationUserPrompt(CopilotProject project,
                                                  List<CompetencyQuestion> questions) {
        StringBuilder out = new StringBuilder();
        out.append("Project context:\n").append(project.requirements().toPromptBlock()).append('\n');
        out.append("Competency questions to classify:\n");
        for (int i = 0; i < questions.size(); i++) {
            out.append(i).append(": ").append(questions.get(i).text()).append('\n');
        }
        return out.toString();
    }

    /**
     * Applies a classification response to the question list.
     *
     * @return the number of questions successfully classified
     */
    @SuppressWarnings("unchecked")
    public static int applyClassification(String response, List<CompetencyQuestion> questions,
                                          String modelName) {
        Object parsed = Json.parse(stripFence(response));
        Object entries = Json.dig(parsed, "classifications");
        if (!(entries instanceof List)) {
            throw new IllegalArgumentException("Response had no \"classifications\" array.");
        }
        int applied = 0;
        for (Object entry : (List<Object>) entries) {
            if (!(entry instanceof Map)) {
                continue;
            }
            Object rawIndex = Json.dig(entry, "index");
            if (!(rawIndex instanceof Double)) {
                continue;
            }
            int index = (int) ((Double) rawIndex).doubleValue();
            if (index < 0 || index >= questions.size()) {
                continue;
            }
            String inference = lower(Json.digString(entry, "inference"));
            String role = lower(Json.digString(entry, "role"));
            String confidence = lower(Json.digString(entry, "confidence"));
            String rationale = Json.digString(entry, "rationale");

            CompetencyQuestion question = questions.get(index);

            CompetencyQuestion.Inference parsedInference =
                    "reasoning".equals(inference) ? CompetencyQuestion.Inference.REASONING
                    : "retrieval".equals(inference) ? CompetencyQuestion.Inference.RETRIEVAL
                    : null;
            CompetencyQuestion.Role parsedRole =
                    "verified".equals(role) ? CompetencyQuestion.Role.VERIFIED
                    : "scoping".equals(role) ? CompetencyQuestion.Role.SCOPING
                    : null;

            // Models confuse the two axes often enough to plan for it - a 7B model
            // will cheerfully put "scoping" in the inference field. Rather than
            // leaving the row unclassified, fall back to the local rules for
            // whichever axis came back unusable, and flag the row for review.
            boolean patched = false;
            if (parsedInference == null || parsedRole == null) {
                CompetencyQuestion fallback = new CompetencyQuestion(question.text());
                CqClassifier.classify(fallback);
                if (parsedInference == null) {
                    parsedInference = fallback.inference();
                    patched = true;
                }
                if (parsedRole == null) {
                    parsedRole = fallback.role();
                    patched = true;
                }
            }

            String finalRationale = rationale == null ? "" : rationale;
            if (patched) {
                finalRationale = (finalRationale.isEmpty() ? "" : finalRationale + "  ")
                        + "[" + modelName + " returned an unusable value for one axis; "
                        + "local rules filled it in — worth checking.]";
            }

            question.classify(parsedInference, parsedRole, finalRationale,
                    patched ? modelName + " + local rules" : modelName,
                    patched || "low".equals(confidence));
            applied++;
        }
        return applied;
    }

    // -------------------------------------------------------------- extraction

    public static String extractionSystemPrompt() {
        return COMMON_RULES
            + "\nYou read requirement material and identify the raw material for an\n"
            + "ontology. Return three things:\n"
            + "  concepts      — candidate classes. Singular noun phrases, in the\n"
            + "                  domain's own vocabulary.\n"
            + "  relationships — candidate object properties, as subject/predicate/object\n"
            + "                  triples over the concepts you listed.\n"
            + "  domainNotes   — everything else that constrains the design: business\n"
            + "                  rules, cardinalities, units, standards, assumptions,\n"
            + "                  ambiguities you noticed and think the engineer should\n"
            + "                  resolve.\n\n"
            + "For every item, quote the snippet of input it came from in \"evidence\".\n"
            + "Do not list a concept that has no support in the material.\n\n"
            + "Return JSON of exactly this shape:\n"
            + "{\"summary\":\"2-3 sentences on what this material covers and what is missing\",\n"
            + " \"concepts\":[{\"label\":\"\",\"note\":\"why it is a candidate\",\"evidence\":\"\"}],\n"
            + " \"relationships\":[{\"subject\":\"\",\"predicate\":\"\",\"object\":\"\",\"evidence\":\"\"}],\n"
            + " \"domainNotes\":[{\"heading\":\"\",\"detail\":\"\",\"evidence\":\"\"}]}";
    }

    public static String extractionUserPrompt(CopilotProject project) {
        StringBuilder out = new StringBuilder();
        out.append("PROJECT REQUIREMENTS\n").append(project.requirements().toPromptBlock()).append('\n');

        if (project.inputs().isEmpty()) {
            out.append("No input artifacts were supplied. Work from the requirements alone, ")
               .append("and say clearly in the summary that the material is thin.\n");
            return out.toString();
        }

        out.append("INPUT ARTIFACTS\n");
        int index = 1;
        for (InputArtifact artifact : project.inputs()) {
            // Design patterns are OWL source for Ontogenia, not domain evidence.
            if (!artifact.hasContent() || artifact.type() == InputType.DESIGN_PATTERNS) {
                continue;
            }
            out.append("\n--- Input ").append(index++).append(" ---\n");
            out.append("Kind: ").append(artifact.type().label()).append('\n');
            if (!artifact.name().isEmpty()) {
                out.append("Name: ").append(artifact.name()).append('\n');
            }
            if (!artifact.userExplanation().trim().isEmpty()) {
                // The user's own instructions outrank our defaults for this artifact.
                out.append("The engineer says this input is, and should be used as: ")
                   .append(artifact.userExplanation().trim()).append('\n');
            }
            out.append("Content:\n").append(clip(artifact.content(), 12000)).append('\n');
        }
        return out.toString();
    }

    /** Parses an extraction response into the project's result object. */
    @SuppressWarnings("unchecked")
    public static void applyExtraction(String response, ExtractionResult result, String modelName) {
        Object parsed = Json.parse(stripFence(response));
        result.clear();
        result.setProducedBy(modelName);

        String summary = Json.digString(parsed, "summary");
        result.setSummary(summary == null
                ? "Produced by " + modelName + "."
                : summary + "\n\n— Produced by " + modelName + ". Review before accepting anything.");

        Object concepts = Json.dig(parsed, "concepts");
        if (concepts instanceof List) {
            for (Object entry : (List<Object>) concepts) {
                String label = Json.digString(entry, "label");
                if (label == null || label.trim().isEmpty()) {
                    continue;
                }
                result.addConcept(new CandidateConcept(
                        label,
                        orEmpty(Json.digString(entry, "note")),
                        orEmpty(Json.digString(entry, "evidence")),
                        modelName,
                        1));
            }
        }

        Object relationships = Json.dig(parsed, "relationships");
        if (relationships instanceof List) {
            for (Object entry : (List<Object>) relationships) {
                String subject = Json.digString(entry, "subject");
                String predicate = Json.digString(entry, "predicate");
                String object = Json.digString(entry, "object");
                if (isBlank(subject) || isBlank(predicate) || isBlank(object)) {
                    continue;
                }
                result.addRelationship(new CandidateRelationship(
                        subject, predicate, object,
                        orEmpty(Json.digString(entry, "evidence")), modelName));
            }
        }

        Object notes = Json.dig(parsed, "domainNotes");
        if (notes instanceof List) {
            for (Object entry : (List<Object>) notes) {
                String heading = orEmpty(Json.digString(entry, "heading"));
                String detail = orEmpty(Json.digString(entry, "detail"));
                if (heading.isEmpty() && detail.isEmpty()) {
                    continue;
                }
                String evidence = orEmpty(Json.digString(entry, "evidence"));
                result.addDomainNote(new DomainNote(
                        heading,
                        evidence.isEmpty() ? detail : detail + "\n    Evidence: " + evidence,
                        modelName));
            }
        }
        result.sortConceptsBySupport();
    }

    // ------------------------------------------------------------------ misc

    /** Free-text chat, with the project as context. */
    public static String chatSystemPrompt() {
        return COMMON_RULES.replace(
                "- Respond with JSON only. No prose before or after, no markdown fences.\n", "")
            + "- Answer in prose. Be concrete and brief.\n"
            + "- You cannot edit the ontology yourself. Describe the change you would make,\n"
            + "  and let the engineer apply it in Protégé.\n";
    }

    public static String chatUserPrompt(CopilotProject project, String ontologyContext,
                                        String question) {
        StringBuilder out = new StringBuilder();
        out.append("PROJECT REQUIREMENTS\n").append(project.requirements().toPromptBlock()).append('\n');
        if (!project.inputs().isEmpty()) {
            out.append("INPUTS ON FILE: ");
            for (int i = 0; i < project.inputs().size(); i++) {
                if (i > 0) {
                    out.append("; ");
                }
                out.append(project.inputs().get(i).summary());
            }
            out.append('\n');
        }
        if (ontologyContext != null && !ontologyContext.trim().isEmpty()) {
            out.append("\nACTIVE ONTOLOGY IN PROTÉGÉ\n").append(ontologyContext).append('\n');
        }
        out.append("\nQUESTION\n").append(question);
        return out.toString();
    }

    /**
     * Extracts the JSON object from a model reply.
     *
     * Models are told to return bare JSON and mostly comply, but not reliably:
     * some wrap it in a markdown fence, some add a sentence of preamble, and some
     * append stray characters after the closing brace (a literal backslash-n is a
     * common one). Any of those makes a strict parse fail on an otherwise perfect
     * response, so rather than trusting the edges we scan for the first '{' and
     * return exactly through its matching '}'.
     *
     * The scan tracks string literals and their escapes, so a brace inside a
     * rationale string cannot end the object early.
     */
    static String stripFence(String response) {
        String trimmed = response == null ? "" : response.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            int closing = trimmed.lastIndexOf("```");
            if (closing >= 0) {
                trimmed = trimmed.substring(0, closing);
            }
            trimmed = trimmed.trim();
        }

        int open = trimmed.indexOf('{');
        if (open < 0) {
            return trimmed;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = open; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return trimmed.substring(open, i + 1);
                }
            }
        }
        // Unbalanced (usually a reply truncated by max_tokens); hand back what we
        // have so the parse error names the real problem.
        return trimmed.substring(open);
    }

    private static String clip(String text, int limit) {
        return text.length() <= limit
                ? text
                : text.substring(0, limit) + "\n[…truncated, " + (text.length() - limit)
                  + " more characters not sent]";
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
