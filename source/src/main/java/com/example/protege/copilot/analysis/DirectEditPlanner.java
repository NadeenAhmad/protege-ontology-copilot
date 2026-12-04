package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;
import com.example.protege.copilot.model.CopilotProject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One-call router for conversational Copilot requests: answers, questions back, or edits
 * from a fixed set of operations (additions, deletions, labels and translations, comments).
 *
 * <p>The model never gets permission to mutate Protégé. It must return either a
 * prose answer or a small, constrained edit plan. Java subsequently validates
 * and translates that plan into the Phase-2 ChangeProposal model.</p>
 */
public final class DirectEditPlanner {

    private DirectEditPlanner() {
    }

    public static String systemPrompt() {
        return "You are the Ontology Copilot inside Protégé, talking with the ontology engineer "
                + "about the ontology that is open.\n"
                + "Reply with JSON only. No markdown fences and no prose outside the JSON.\n\n"
                + "To answer a question, or to ask one short question back:\n"
                + "{\"mode\":\"answer\",\"answer\":\"...\"}\n\n"
                + "To change the ontology:\n"
                + "{\"mode\":\"edit\",\"summary\":\"what you will do, in one friendly sentence\","
                + "\"operations\":[...]}\n\n"
                + "Allowed operations are ONLY:\n"
                + "Additions\n"
                + "1. {\"type\":\"add_class\",\"name\":\"LocalName\",\"label\":\"Human label\","
                + "\"comment\":\"optional\",\"parentIri\":\"absolute IRI or empty\","
                + "\"childIris\":[\"absolute IRIs of EXISTING classes that become its subclasses\"]} "
                + "(childIris is optional; use it for a new superclass)\n"
                + "2. {\"type\":\"add_subclass\",\"subClassIri\":\"absolute IRI\","
                + "\"superClassIri\":\"absolute IRI\"} (links two classes that already exist)\n"
                + "3. {\"type\":\"add_object_property\",\"name\":\"localName\","
                + "\"label\":\"Human label\",\"domainIri\":\"absolute class IRI\","
                + "\"rangeIri\":\"absolute class IRI\"}\n"
                + "4. {\"type\":\"add_data_property\",\"name\":\"localName\","
                + "\"label\":\"Human label\",\"domainIri\":\"absolute class IRI\","
                + "\"datatypeIri\":\"absolute XSD datatype IRI\"}\n"
                + "Deletions\n"
                + "5. {\"type\":\"delete_entity\",\"entityIri\":\"absolute existing IRI\"} "
                + "(deletes a class, property or individual and every axiom of the active "
                + "ontology that mentions it)\n"
                + "6. {\"type\":\"remove_subclass\",\"subClassIri\":\"absolute existing child class IRI\","
                + "\"superClassIri\":\"absolute existing parent class IRI\"} (removes one asserted "
                + "subclass link; both classes stay)\n"
                + "Labels and translations\n"
                + "7. {\"type\":\"set_label\",\"entityIri\":\"absolute existing IRI\","
                + "\"label\":\"new label\",\"lang\":\"language code or empty\"} (rename: replaces "
                + "the label in that language)\n"
                + "8. {\"type\":\"add_label\",\"entityIri\":\"absolute existing IRI\","
                + "\"label\":\"translated label\",\"lang\":\"it\"} (translation: adds a label in "
                + "another language and keeps the others)\n"
                + "Comments\n"
                + "9. {\"type\":\"set_comment\",\"entityIri\":\"absolute existing IRI\","
                + "\"comment\":\"new comment\",\"lang\":\"language code or empty\"} (replaces the "
                + "comment in that language)\n"
                + "10. {\"type\":\"add_comment\",\"entityIri\":\"absolute existing IRI\","
                + "\"comment\":\"comment\",\"lang\":\"language code or empty\"} (adds a comment)\n"
                + "Property domains and ranges\n"
                + "11. {\"type\":\"set_domain_range\",\"entityIri\":\"absolute existing property IRI\","
                + "\"domainIri\":\"absolute class IRI or empty\",\"rangeIri\":\"absolute class IRI or empty "
                + "(object property)\",\"datatypeIri\":\"absolute XSD IRI or empty (data property)\"} "
                + "(replaces the property's domain and/or range; an empty field keeps the current one)\n"
                + "Moving\n"
                + "12. {\"type\":\"move_class\",\"subClassIri\":\"absolute existing class IRI\","
                + "\"superClassIri\":\"absolute existing class IRI, or http://www.w3.org/2002/07/owl#Thing for the top "
                + "level\"} (moves an existing class: it leaves its current parent(s) and goes under the new one)\n\n"
                + "How to behave:\n"
                + "- Be conversational and helpful. If the request is clear enough, do it: do not ask "
                + "for details you can infer from the ontology, the selection or the conversation so far.\n"
                + "- Ask (mode answer) only when you cannot tell which entity is meant (no match, or "
                + "several entities share the name), or when a new entity's name or place would be "
                + "pure guesswork. Ask one short question and offer the likely options.\n"
                + "- Use CONVERSATION SO FAR to resolve 'it', 'that one', 'yes' and answers to your own "
                + "earlier questions.\n"
                + "- 'Delete (or remove) the class X' means delete_entity for X. Never ask for X's "
                + "parent. Its subclasses stay in the ontology without that parent; say so in the "
                + "summary.\n"
                + "- 'Remove X from Y' or 'X is not a Y' means remove_subclass.\n"
                // Since 0.9.37: a moved class loses its old parent ("put Supplier under Kitchen staff" kept the old parent too).
                + "- 'Move X under Y', 'put X under Y' or 'X should be under Y (only)', for a class X that already "
                + "exists, means move_class: the Copilot finds and removes X's current parents itself. Use add_subclass "
                + "only when X should also stay where it is ('also under Y', 'a second parent').\n"
                + "- 'Rename' means set_label; never change an entity IRI.\n"
                + "- 'Add a superclass for X' or 'group X and Y under a new class' means ONE add_class with "
                + "childIris [X, Y] and parentIri set to X's current parent (if it has one), so the new "
                + "class sits between them; the Copilot then moves X under the new class.\n"
                + "- 'Change the domain/range of P' or 'P should point to C' means set_domain_range.\n"
                + "- 'This property' (rename it, translate it, change its range) means CURRENTLY SELECTED PROPERTY.\n"
                + "- 'Translate ... into <language>' means one add_label per entity, with the ISO "
                + "639-1 code as lang and a faithful translation of its current label. For 'all "
                + "labels', include every class and property in the catalogue.\n"
                + "- Comments: set_comment to replace a comment, add_comment to add one.\n"
                + "- Ground every existing entity in the supplied catalogue and use its IRI, not its "
                + "display name: labels can be duplicated. Never invent an IRI for an existing entity.\n"
                + "- New entity names are local names only; Java chooses the active ontology namespace.\n"
                + "- New classes/properties MUST have meaningful domain-specific names and human-readable "
                + "labels grounded in the supplied context.\n"
                + "- NEVER use placeholders such as Class1, Subclass1, NewClass, ExampleClass, Child1, "
                + "Concept1, Entity1, Item1, Thing1, or numbered/lettered variants.\n"
                + "- For NEW subclasses use one add_class per subclass with parentIri set to the "
                + "existing parent; add_subclass only links two classes already in the catalogue, and "
                + "you never fabricate child IRIs.\n"
                + "- Before proposing subclasses, check SELECTED CLASS DETAILS and avoid duplicating "
                + "existing subclasses or near-identical names.\n"
                + "- For each proposed subclass, silently test the sentence "
                + "'Every <child> is a <selected parent>'. If that is not true by meaning, do not propose it.\n"
                + "- If the request says 'this class' or similar, use CURRENTLY SELECTED CLASS.\n"
                + "- NEVER use remove_subclass to delete a class (use delete_entity), and never delete "
                + "inferred or imported axioms.\n"
                + "- Do not invent a domain/range entity that is absent from the supplied catalogue.\n"
                + "- Do not add facts that the user's request does not ask for.\n"
                // Since 0.9.32: plain answers for what the chat can't do, instead of a substitute.
                + "- If the user asks for a change that none of the allowed operations makes (for example adding "
                + "individuals, restrictions such as some/only, equivalent or disjoint classes, or property "
                + "characteristics such as functional or transitive), use mode answer: say in one or two plain "
                + "sentences that you can't make this change yet and how to do it in Protégé (for example the "
                + "class's Description view, the property's Characteristics view, the Individuals by class tab). "
                + "Never make a different change instead.\n"
                + "- If the message is not about this ontology or ontology engineering, use mode answer and reply: "
                + "\"I can only help with this ontology. Click 'What can I ask Ontology Copilot?' below the box to "
                + "see what I can do.\"\n";
    }

    public static String userPrompt(CopilotProject project, String editContext, String request) {
        return userPrompt(project, editContext, Collections.emptyList(), request);
    }

    /** @param history earlier turns, oldest first, each "You: ..." or "Copilot: ..." */
    public static String userPrompt(CopilotProject project, String editContext,
                                    List<String> history, String request) {
        StringBuilder out = new StringBuilder();
        out.append("PROJECT REQUIREMENTS\n")
                .append(project.requirements().toPromptBlock()).append('\n');
        out.append("\nPROTÉGÉ EDIT CONTEXT\n").append(editContext).append('\n');
        if (history != null && !history.isEmpty()) {
            out.append("\nCONVERSATION SO FAR\n");
            for (String turn : history) {
                out.append(turn).append('\n');
            }
        }
        out.append("\nUSER MESSAGE\n").append(request);
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    public static Plan parse(String response) {
        String json = extractObject(response);
        final Object root;
        try {
            root = Json.parse(json);
        } catch (RuntimeException e) {
            return Plan.error("The model did not return a valid edit-plan JSON object: "
                    + e.getMessage());
        }
        if (!(root instanceof Map)) {
            return Plan.error("The model response was not a JSON object.");
        }
        String mode = lower(Json.digString(root, "mode"));
        if ("answer".equals(mode)) {
            String answer = clean(Json.digString(root, "answer"));
            return answer.isEmpty()
                    ? Plan.error("The model chose answer mode but returned no answer.")
                    : Plan.answer(answer);
        }
        Map<String, Object> top = (Map<String, Object>) root;
        // v0.9.17: some models write one operation flat, with its type in the mode slot
        // ({"mode":"add_subclass","subClassIri":...}) or as a bare operation ({"type":...}).
        // Read it as a one-operation edit; the builder still checks every field.
        String flatType = OPERATION_TYPES.contains(mode) ? mode
                : mode.isEmpty() ? lower(asString(top.get("type"))) : "";
        if (OPERATION_TYPES.contains(flatType) && !(Json.dig(root, "operations") instanceof List)) {
            Operation single = operation(top, flatType);
            return Plan.edit(clean(Json.digString(root, "summary")), Collections.singletonList(single));
        }
        if (!"edit".equals(mode) && !(mode.isEmpty() && Json.dig(root, "operations") instanceof List)) {
            return Plan.error("The model response must use mode 'answer' or 'edit'.");
        }

        Object rawOperations = Json.dig(root, "operations");
        if (!(rawOperations instanceof List)) {
            return Plan.error("The model chose edit mode but returned no operations array.");
        }
        List<Operation> operations = new ArrayList<>();
        for (Object raw : (List<Object>) rawOperations) {
            if (!(raw instanceof Map)) {
                continue;
            }
            Map<String, Object> map = (Map<String, Object>) raw;
            String type = lower(asString(map.get("type")));
            if (type.isEmpty()) {
                continue;
            }
            operations.add(operation(map, type));
        }
        if (operations.isEmpty()) {
            return Plan.error("The model chose edit mode but proposed no supported operations.");
        }
        return Plan.edit(clean(Json.digString(root, "summary")), operations);
    }

    /** The operation types the proposal builder knows. */
    static final java.util.Set<String> OPERATION_TYPES = new java.util.HashSet<>(java.util.Arrays.asList(
            "add_class", "add_subclass", "remove_subclass", "add_object_property", "add_data_property",
            "delete_entity", "set_domain_range", "set_label", "add_label", "set_comment", "add_comment", "move_class"));

    private static Operation operation(Map<String, Object> map, String type) {
        return new Operation(
                type,
                clean(asString(map.get("name"))),
                clean(asString(map.get("label"))),
                clean(asString(map.get("comment"))),
                clean(asString(map.get("parentIri"))),
                clean(asString(map.get("subClassIri"))),
                clean(asString(map.get("superClassIri"))),
                clean(asString(map.get("domainIri"))),
                clean(asString(map.get("rangeIri"))),
                clean(asString(map.get("datatypeIri"))),
                clean(asString(map.get("entityIri"))),
                clean(asString(map.get("lang"))),
                strings(map.get("childIris")));
    }

    /** A JSON array of strings (or one string), trimmed, empties dropped. */
    private static List<String> strings(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                String text = clean(asString(item));
                if (!text.isEmpty()) out.add(text);
            }
        } else if (value instanceof String && !((String) value).trim().isEmpty()) {
            out.add(((String) value).trim());
        }
        return out;
    }

    private static String asString(Object value) {
        return value instanceof String ? (String) value : "";
    }

    /** Extract one balanced JSON object from occasional model chatter/fences. */
    static String extractObject(String response) {
        String text = response == null ? "" : response.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline >= 0) {
                text = text.substring(firstNewline + 1);
            }
            int closing = text.lastIndexOf("```");
            if (closing >= 0) {
                text = text.substring(0, closing);
            }
        }
        int open = text.indexOf('{');
        if (open < 0) {
            return text.trim();
        }
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    quoted = false;
                }
                continue;
            }
            if (c == '"') {
                quoted = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(open, i + 1);
                }
            }
        }
        return text.substring(open).trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String lower(String value) {
        return clean(value).toLowerCase(Locale.ROOT);
    }

    public static final class Plan {
        public enum Mode { ANSWER, EDIT, ERROR }

        private final Mode mode;
        private final String answer;
        private final String summary;
        private final String error;
        private final List<Operation> operations;

        private Plan(Mode mode, String answer, String summary, String error,
                     List<Operation> operations) {
            this.mode = mode;
            this.answer = clean(answer);
            this.summary = clean(summary);
            this.error = clean(error);
            this.operations = Collections.unmodifiableList(new ArrayList<>(operations));
        }

        static Plan answer(String answer) {
            return new Plan(Mode.ANSWER, answer, "", "", Collections.emptyList());
        }

        static Plan edit(String summary, List<Operation> operations) {
            return new Plan(Mode.EDIT, "", summary, "", operations);
        }

        static Plan error(String error) {
            return new Plan(Mode.ERROR, "", "", error, Collections.emptyList());
        }

        public Mode mode() { return mode; }
        public String answer() { return answer; }
        public String summary() { return summary; }
        public String error() { return error; }
        public List<Operation> operations() { return operations; }
    }

    public static final class Operation {
        private final String type;
        private final String name;
        private final String label;
        private final String comment;
        private final String parentIri;
        private final String subClassIri;
        private final String superClassIri;
        private final String domainIri;
        private final String rangeIri;
        private final String datatypeIri;
        private final String entityIri;
        private final String lang;
        private final List<String> childIris;

        Operation(String type, String name, String label, String comment,
                  String parentIri, String subClassIri, String superClassIri,
                  String domainIri, String rangeIri, String datatypeIri,
                  String entityIri, String lang) {
            this(type, name, label, comment, parentIri, subClassIri, superClassIri, domainIri,
                    rangeIri, datatypeIri, entityIri, lang, Collections.<String>emptyList());
        }

        Operation(String type, String name, String label, String comment,
                  String parentIri, String subClassIri, String superClassIri,
                  String domainIri, String rangeIri, String datatypeIri,
                  String entityIri, String lang, List<String> childIris) {
            this.childIris = Collections.unmodifiableList(new ArrayList<>(childIris));
            this.type = type;
            this.name = name;
            this.label = label;
            this.comment = comment;
            this.parentIri = parentIri;
            this.subClassIri = subClassIri;
            this.superClassIri = superClassIri;
            this.domainIri = domainIri;
            this.rangeIri = rangeIri;
            this.datatypeIri = datatypeIri;
            this.entityIri = entityIri;
            this.lang = lang == null ? "" : lang.trim().toLowerCase(Locale.ROOT);
        }

        public String type() { return type; }
        public String name() { return name; }
        public String label() { return label; }
        public String comment() { return comment; }
        public String parentIri() { return parentIri; }
        public String subClassIri() { return subClassIri; }
        public String superClassIri() { return superClassIri; }
        public String domainIri() { return domainIri; }
        public String rangeIri() { return rangeIri; }
        public String datatypeIri() { return datatypeIri; }
        public String entityIri() { return entityIri; }
        /** add_class: existing classes that become subclasses of the new class. */
        public List<String> childIris() { return childIris; }
        /** Language tag for labels and comments; empty for none. */
        public String lang() { return lang; }
    }
}
