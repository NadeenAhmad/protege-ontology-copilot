package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ontogenia: ontology generation with metacognitive prompting (Lippolis, Ceriani,
 * Zuppiroli and Nuzzolese, ESWC 2024 poster), run with the published prompts.
 *
 * <p>The prompt has five inputs, and this class makes the provenance of each explicit:</p>
 * <ul>
 *   <li><b>scenario</b> - the user story; required from the user.</li>
 *   <li><b>CQ</b> - one competency question per call, or one thematic group per call;
 *       required from the user.</li>
 *   <li><b>procedure</b> - the metacognitive procedure; built in, verbatim from
 *       {@code data/procedure.txt} of the Ontogenia repository.</li>
 *   <li><b>ontology_elements</b> - the formalisation guidelines; built in, verbatim.</li>
 *   <li><b>patterns_json</b> - the Content ODPs, as {@code json.dumps({Name: Pattern_owl})};
 *       required from the user. The published method selects them manually, so the
 *       plugin never substitutes a default set.</li>
 * </ul>
 *
 * <p>{@link #check} is the gate: generation does not start until every user-supplied
 * input is present and at least one pattern has non-empty OWL.</p>
 */
public final class OntogeniaGenerator {

    public static final String SOURCE = "https://github.com/dersuchendee/Ontogenia";

    /** System message used by the repository's code-basic-cqs.py and code-thematic-cqs.py. */
    public static final String SYSTEM_PROMPT =
            "Follow the given examples and instructions and design the ontology";

    /**
     * Verbatim from data/procedure.txt as the repository's read_procedure() returns it:
     * text-mode read, so the file's final CRLF arrives as one trailing newline.
     */
    public static final String PROCEDURE =
            "Define an ontology using an overall procedure based on understanding each competency "
            + "question using this procedure: 1. Competency question understanding. 2. Preliminary "
            + "identification of the context. 3. Divide the competency question in subject, predicate, "
            + "object and predicate nominative. Assign each subject and object to a class, each "
            + "predicate to an object property where the domain is the subject and the range is "
            + "the object. If a predicate already exists, you can expand it by adding the new "
            + "relevant classes, if they are not present, in the domain and the range. Each predicate "
            + "nominative becomes a datatype property, referred to the subject or object.  4. "
            + "If you can answer yes to the question is A an element of B?, then A is a rdfs:subClassOf "
            + "B. If not sure, try to reassess. 5. Starting from your knowledge, extend the ontology "
            + "with these restrictions: if in your experience a class has a property that is true "
            + "for all instances of another class, then you can add an owl:allValuesFrom restriction; "
            + "if a class has a property that has a value, then you can add an owl:hasValue restriction; "
            + "if a class has a property that is true for some instances of another class, then "
            + "you can add an owl:someValuesFrom restriction. If a class has a property that can "
            + "be defined, you can have an owl:Restriction minCardinality with zero; if a class "
            + "has a property that must be defined, you can have an owl:Restriction minCardinality "
            + "with one. 6. Starting from your knowledge, if all individuals of class A are individuals "
            + "in the class B, and vice versa, then you can add an owl:equivalentClass; if all "
            + "individuals of the class A are not in the class B, then A is disjoint to B so you "
            + "can add an owl:disjointClass. 7. Now add all restrictions and cardinality and equivalent "
            + "and disjoint classes for this context in the owl ontology. 8. Confirm the final "
            + "answer and explain the reasoning. 9. Make a confidence evaluation and explanation "
            + "using the ontology reasoning and test it on some instances.\n";

    public static final String ONTOLOGY_ELEMENTS =
            "Classes, Object Properties, Datatype Properties. Object properties need to have "
            + "domain and range. All of them need to have an explanation in the rdfs:label. You "
            + "also need to add restrictions, and subclasses for both classes and object "
            + "properties when applicable.";

    /**
     * The revised prompt (the default since v0.9.4; the published one stays selectable):
     * step 4 asks the subclass question rather than the membership one, the guidelines
     * require a superclass for every class but the most general, every call carries the
     * ontology so far (not only in thematic groups), and a last call checks the draft
     * against all CQs together ({@link #integrationPrompt}). One-CQ calls that saw nothing
     * of each other left classes such as Herbivore without their parent Animal.
     */
    public enum Prompt { PUBLISHED, REVISED }

    static final String PUBLISHED_STEP_4 =
            "If you can answer yes to the question is A an element of B?, then A is a rdfs:subClassOf B.";
    static final String REVISED_STEP_4 =
            "If every A is a B (ask yourself: is every A a B?), then A is a rdfs:subClassOf B; if A is "
            + "one particular B, it is an individual of B, not a subclass.";

    public static final String PROCEDURE_REVISED = PROCEDURE.replace(PUBLISHED_STEP_4, REVISED_STEP_4);

    /** The revised guidelines. They name patterns, never domain examples, so they do not steer a test domain. */
    public static final String ONTOLOGY_ELEMENTS_REVISED = ONTOLOGY_ELEMENTS
            + " Every class except the most general ones must have a superclass, from this ontology or "
            + "from a pattern. A class defined by what its members do or have is a subclass of the general "
            + "class its members belong to, preferably defined as that general class with a restriction."
            + " Do not make a class a subclass of another only so that it fits the domain or range of a "
            + "property: give the property a domain or range that really includes it."
            + " A class that names a role, something its members are only in relation to something else, "
            + "is not a superclass of the kinds of things that can play it: model the role with a role "
            + "pattern such as AgentRole or ObjectRole, or with a property."
            + " Do not put a class of individual things and a class whose members are types or categories "
            + "of things in one hierarchy: relate them with a property or the Classification pattern."
            + " If a competency question asks whether something is of a kind, add the disjoint classes "
            + "its answer needs.";

    /** The published experiment ran with max_tokens=4096 and temperature=0. */
    public static final int REFERENCE_MAX_OUTPUT_TOKENS = 4096;

    /** Above this, a single call is large enough to be worth a warning. */
    static final int LARGE_CALL_TOKENS = 16000;

    private static final long MAX_PATTERN_FILE_BYTES = 5L * 1024 * 1024;

    private OntogeniaGenerator() {
    }

    // -------------------------------------------------------------------- modes

    /** The two prompt variants the method defines. */
    public enum Mode {
        ONE_CQ_AT_A_TIME("One CQ at a time",
                "Ontogenia's default: one call per competency question with the single-CQ "
                + "prompt. Each answer is parsed and merged into one draft."),
        THEMATIC_GROUPS("Thematic groups",
                "One call per Competency-questions input (one input per theme), using the "
                + "grouped prompt: the output of earlier groups is passed as previous output.");

        private final String label;
        private final String description;

        Mode(String label, String description) {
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

    // ----------------------------------------------------------------- patterns

    /** One Content ODP as it will appear in {@code patterns_json}. */
    public static final class Pattern {
        private final String name;
        private final String information;
        private final String owl;
        private final String source;

        Pattern(String name, String information, String owl, String source) {
            this.name = name;
            this.information = information == null ? "" : information;
            this.owl = owl;
            this.source = source;
        }

        public String name() {
            return name;
        }

        public String information() {
            return information;
        }

        public String owl() {
            return owl;
        }

        /** The input this pattern came from, for messages. */
        public String source() {
            return source;
        }
    }

    // ---------------------------------------------------------------- readiness

    /** Everything a run needs, plus what is missing or doubtful. */
    public static final class Readiness {
        private final List<String> blockers = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private final List<Pattern> patterns = new ArrayList<>();
        private final List<String> skippedPatterns = new ArrayList<>();
        private final List<CqGroup> groups = new ArrayList<>();
        private String scenario = "";
        private String scenarioSource = "user story";
        private String patternsJson = "{}";
        private final java.util.Set<String> patternNamespaces = new java.util.TreeSet<>();
        private final java.util.Set<String> patternEntities = new java.util.TreeSet<>();

        public boolean ready() {
            return blockers.isEmpty();
        }

        /** Missing inputs; generation must not start while any are present. */
        public List<String> blockers() {
            return Collections.unmodifiableList(blockers);
        }

        public List<String> warnings() {
            return Collections.unmodifiableList(warnings);
        }

        /** The patterns that will be sent, in prompt order. */
        public List<Pattern> patterns() {
            return Collections.unmodifiableList(patterns);
        }

        /** Patterns found in the inputs but left out of the prompt, with the reason. */
        public List<String> skippedPatterns() {
            return Collections.unmodifiableList(skippedPatterns);
        }

        public List<CqGroup> groups() {
            return Collections.unmodifiableList(groups);
        }

        public String scenario() {
            return scenario;
        }

        /** Where the scenario came from: "user story", "Purpose & scope", "project title" or "none". */
        public String scenarioSource() {
            return scenarioSource;
        }

        /**
         * Namespaces of the entities the supplied patterns define. Reusing one of these
         * is pattern reuse, so the merge never rewrites them into the project namespace.
         */
        public java.util.Set<String> patternNamespaces() {
            return Collections.unmodifiableSet(patternNamespaces);
        }

        /**
         * IRIs of the classes and properties the patterns themselves define. A name an answer
         * mints in a pattern's namespace but the pattern does not define is new, and belongs
         * in the project namespace.
         */
        public java.util.Set<String> patternEntities() {
            return Collections.unmodifiableSet(patternEntities);
        }

        public String patternsJson() {
            return patternsJson;
        }

        public int cqCount() {
            int count = 0;
            for (CqGroup group : groups) {
                count += group.questions().size();
            }
            return count;
        }

        public List<String> patternNames() {
            List<String> names = new ArrayList<>();
            for (Pattern pattern : patterns) {
                names.add(pattern.name());
            }
            return names;
        }
    }

    /** The CQs of one Competency-questions input: a thematic group. */
    public static final class CqGroup {
        private final String label;
        private final List<String> questions;

        CqGroup(String label, List<String> questions) {
            this.label = label;
            this.questions = Collections.unmodifiableList(new ArrayList<>(questions));
        }

        public String label() {
            return label;
        }

        public List<String> questions() {
            return questions;
        }
    }

    /**
     * Collects and checks every Ontogenia input in the project.
     *
     * <p>Blockers (generation refused): no user story, no competency questions, no
     * design-pattern input, or no pattern with non-empty OWL. Warnings (shown, not
     * blocking): patterns skipped for empty OWL, patterns that do not parse as OWL,
     * duplicate pattern names, and very large prompts.</p>
     */
    public static Readiness check(CopilotProject project) {
        Readiness readiness = new Readiness();

        // Scenario: the user stories, verbatim. Optional: without one, the project
        // brief's own description of the domain stands in as the scenario.
        List<String> stories = new ArrayList<>();
        for (InputArtifact artifact : project.inputsOfType(InputType.USER_STORIES)) {
            if (artifact.hasContent()) {
                stories.add(artifact.content().trim());
            }
        }
        readiness.scenario = String.join("\n\n", stories);
        if (readiness.scenario.isEmpty()) {
            readiness.scenario = briefScenario(project);
            readiness.scenarioSource = readiness.scenario.isEmpty() ? "none" : "Purpose & scope";
            String title = project.requirements().title() == null ? "" : project.requirements().title().trim();
            if (readiness.scenario.isEmpty() && !title.isEmpty()) {
                readiness.scenario = "An ontology about " + title + ".";
                readiness.scenarioSource = "project title";
            }
            readiness.warnings.add(readiness.scenario.isEmpty()
                    ? "No user story and no description in Purpose & scope, so the prompt's "
                      + "scenario is empty. A user story or a short description helps."
                    : readiness.scenarioSource.equals("project title")
                    ? "No user story and no description: the scenario is only \"" + readiness.scenario
                      + "\". A user story or a short description gives the model the context it needs."
                    : "No user story: the description in Purpose & scope is used as the scenario.");
        }

        // CQs: one group per Competency-questions input.
        int groupNumber = 0;
        for (InputArtifact artifact : project.inputsOfType(InputType.COMPETENCY_QUESTIONS)) {
            List<String> questions = new ArrayList<>();
            for (String line : artifact.content().split("\\R")) {
                String cleaned = InputArtifact.stripListMarker(line);
                if (!cleaned.isEmpty()) {
                    questions.add(cleaned);
                }
            }
            if (questions.isEmpty()) {
                continue;
            }
            groupNumber++;
            String label = artifact.name().trim().isEmpty()
                    ? "Group " + groupNumber : artifact.name().trim();
            readiness.groups.add(new CqGroup(label, questions));
        }
        if (readiness.groups.isEmpty()) {
            // Since 0.9.28 in plain words: this text is also the Approve dialog's list.
            readiness.blockers.add("Ontogenia needs at least one competency question. In step 2, click "
                    + "\"Add CQ or user story…\" and write one question per line. Questions that "
                    + "belong together go in the same input.");
        }

        // Patterns: required, and must actually contain OWL.
        List<InputArtifact> patternInputs = project.inputsOfType(InputType.DESIGN_PATTERNS);
        if (patternInputs.isEmpty()) {
            String hint = project.hasInputOfType(InputType.ONTOLOGY_FRAGMENT)
                    ? " If one of your \"" + InputType.ONTOLOGY_FRAGMENT.label() + "\" inputs is a "
                      + "pattern, select it and change its kind to \""
                      + InputType.DESIGN_PATTERNS.label() + "\"."
                    : "";
            readiness.blockers.add("Ontogenia needs at least one design pattern. Step 2 suggests "
                    + "patterns for your questions: tick the ones you want and click \"Add ticked\". "
                    + "You can also click \"Search ODP patterns…\" or \"Load pattern files…\"." + hint);
        } else {
            Map<String, Pattern> byName = new LinkedHashMap<>();
            for (InputArtifact artifact : patternInputs) {
                for (Pattern pattern : readPatterns(artifact, readiness.skippedPatterns,
                        readiness.warnings)) {
                    if (byName.containsKey(pattern.name())) {
                        readiness.warnings.add("Pattern name \"" + pattern.name() + "\" appears more "
                                + "than once; as in json.dumps of a dict, the later one ("
                                + pattern.source() + ") replaces the earlier.");
                        byName.remove(pattern.name());
                    }
                    byName.put(pattern.name(), pattern);
                }
            }
            readiness.patterns.addAll(byName.values());
            if (readiness.patterns.isEmpty()) {
                readiness.blockers.add("No usable ontology design pattern: your pattern inputs are "
                        + "empty. Ontogenia needs at least one pattern with its OWL file.");
            }
            for (Pattern pattern : readiness.patterns) {
                String problem = owlProblem(pattern.owl(), readiness.patternNamespaces, readiness.patternEntities);
                if (problem != null) {
                    readiness.warnings.add("Pattern \"" + pattern.name() + "\" does not parse as "
                            + "OWL; it will still be sent as written. " + problem);
                }
            }
        }
        for (String skipped : readiness.skippedPatterns) {
            readiness.warnings.add("Skipped pattern " + skipped);
        }

        readiness.patternsJson = patternsJson(readiness.patterns);
        return readiness;
    }

    /** Description and intended purpose from the brief, else its domain; empty if none. */
    private static String briefScenario(CopilotProject project) {
        com.example.protege.copilot.model.ProjectRequirements brief = project.requirements();
        List<String> parts = new ArrayList<>();
        for (String part : new String[]{brief.description(), brief.intendedPurpose()}) {
            if (part != null && !part.trim().isEmpty()) {
                parts.add(part.trim());
            }
        }
        if (parts.isEmpty() && brief.domain() != null && !brief.domain().trim().isEmpty()) {
            parts.add(brief.domain().trim());
        }
        return String.join("\n\n", parts);
    }

    /**
     * Reads the patterns in one input: Ontogenia's CSV (Name, Information, Pattern_owl),
     * or a single OWL document named after the input.
     */
    static List<Pattern> readPatterns(InputArtifact artifact, List<String> skipped,
                                      List<String> warnings) {
        List<Pattern> patterns = new ArrayList<>();
        String label = artifact.name().trim().isEmpty()
                ? InputType.DESIGN_PATTERNS.label() : artifact.name().trim();
        String text = artifact.content();
        if (text.trim().isEmpty() && !artifact.sourcePath().trim().isEmpty()) {
            // An input re-kinded from "Ontology to reuse" holds only a path.
            try {
                text = readFile(artifact.sourcePath().trim());
            } catch (IOException e) {
                warnings.add("Could not read pattern file " + artifact.sourcePath() + ": "
                        + e.getMessage());
                return patterns;
            }
        }
        if (text.trim().isEmpty()) {
            skipped.add("input \"" + label + "\": it is empty.");
            return patterns;
        }

        if (looksLikePatternCsv(text)) {
            List<List<String>> rows = parseCsv(text);
            List<String> header = rows.get(0);
            int nameColumn = column(header, "Name");
            int infoColumn = column(header, "Information");
            int owlColumn = column(header, "Pattern_owl");
            if (nameColumn < 0) {
                warnings.add("Pattern CSV \"" + label + "\" has a Pattern_owl column but no Name "
                        + "column, so its patterns cannot be keyed; it was ignored.");
                return patterns;
            }
            for (int r = 1; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String name = cell(row, nameColumn).trim();
                String owl = cell(row, owlColumn);
                if (name.isEmpty() && owl.trim().isEmpty()) {
                    continue;
                }
                if (name.isEmpty()) {
                    name = label + " row " + r;
                }
                if (owl.trim().isEmpty()) {
                    skipped.add("\"" + name + "\" (" + label + "): its Pattern_owl cell is empty, "
                            + "so there is no OWL to send.");
                    continue;
                }
                patterns.add(new Pattern(name, cell(row, infoColumn), owl, label));
            }
            return patterns;
        }

        patterns.add(new Pattern(stripExtension(label), "", text, label));
        return patterns;
    }

    private static boolean looksLikePatternCsv(String text) {
        String firstLine = text.trim().split("\\R", 2)[0];
        return firstLine.toLowerCase(Locale.ROOT).contains("pattern_owl");
    }

    private static int column(List<String> header, String name) {
        for (int i = 0; i < header.size(); i++) {
            if (header.get(i).trim().replace("﻿", "").equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> row, int index) {
        return index >= 0 && index < row.size() ? row.get(index) : "";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String readFile(String path) throws IOException {
        Path file = Paths.get(path);
        if (Files.size(file) > MAX_PATTERN_FILE_BYTES) {
            throw new IOException("larger than " + (MAX_PATTERN_FILE_BYTES / (1024 * 1024)) + " MB");
        }
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /**
     * Null when the document parses to OWL that declares at least one class or
     * property; else the reason. Imports are never fetched. Parsing alone proves
     * little: the OWL API tries every parser it has, and its lenient OBO parser reads
     * arbitrary text as an ontology with a stray annotation property.
     */
    private static String owlProblem(String document, java.util.Set<String> namespaces,
                                     java.util.Set<String> entities) {
        try {
            org.semanticweb.owlapi.model.OWLOntology ontology = OntologyGenerator.loadOffline(document);
            for (org.semanticweb.owlapi.model.OWLEntity entity : ontology.getSignature()) {
                String iri = entity.getIRI().toString();
                String namespace = OntogeniaRun.namespaceOf(iri);
                if (!OntogeniaRun.isReservedNamespace(namespace)) {
                    namespaces.add(namespace);
                    entities.add(iri);
                }
            }
            int structural = ontology.getObjectPropertiesInSignature().size()
                    + ontology.getDataPropertiesInSignature().size();
            for (org.semanticweb.owlapi.model.OWLClass owlClass : ontology.getClassesInSignature()) {
                if (!owlClass.isOWLThing() && !owlClass.isOWLNothing()) {
                    structural++;
                }
            }
            return structural == 0 ? "It declares no OWL classes or properties." : null;
        } catch (OutOfMemoryError e) {
            throw e;
        } catch (Throwable e) {
            String message = String.valueOf(e.getMessage()).trim();
            int newline = message.indexOf('\n');
            return newline > 0 ? message.substring(0, newline) : message;
        }
    }

    /**
     * Minimal RFC 4180 reader: quoted fields may hold commas, newlines and doubled
     * quotes - which is exactly what OWL/XML inside a CSV cell needs.
     */
    static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int i = text.startsWith("﻿") ? 1 : 0;
        for (; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        if (rows.isEmpty()) {
            rows.add(new ArrayList<>());
        }
        return rows;
    }

    /**
     * {@code json.dumps({Name: Pattern_owl})} as Python prints it: ", " and ": "
     * separators, and non-ASCII escaped (ensure_ascii=True).
     */
    public static String patternsJson(List<Pattern> patterns) {
        StringBuilder out = new StringBuilder("{");
        for (Pattern pattern : patterns) {
            if (out.length() > 1) {
                out.append(", ");
            }
            out.append(asciiJson(pattern.name())).append(": ").append(asciiJson(pattern.owl()));
        }
        return out.append('}').toString();
    }

    private static String asciiJson(String value) {
        String quoted = Json.quote(value);
        StringBuilder out = new StringBuilder(quoted.length());
        for (int i = 0; i < quoted.length(); i++) {
            char c = quoted.charAt(i);
            if (c > 0x7E) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    // ------------------------------------------------------------------- steps

    /** One model call in a run. */
    public static final class Step {
        private final int number;
        private final String label;
        private final List<String> questions;

        Step(int number, String label, List<String> questions) {
            this.number = number;
            this.label = label;
            this.questions = Collections.unmodifiableList(new ArrayList<>(questions));
        }

        /** 1-based. */
        public int number() {
            return number;
        }

        public String label() {
            return label;
        }

        public List<String> questions() {
            return questions;
        }
    }

    public static List<Step> plan(Readiness readiness, Mode mode) {
        List<Step> steps = new ArrayList<>();
        if (mode == Mode.THEMATIC_GROUPS) {
            for (CqGroup group : readiness.groups()) {
                steps.add(new Step(steps.size() + 1, group.label(), group.questions()));
            }
        } else {
            for (CqGroup group : readiness.groups()) {
                for (String question : group.questions()) {
                    List<String> single = new ArrayList<>();
                    single.add(question);
                    steps.add(new Step(steps.size() + 1, question, single));
                }
            }
        }
        return steps;
    }

    /**
     * The steps without the questions an earlier, applied run already answered, numbered
     * again from 1. A thematic group keeps its unanswered questions; an emptied one goes.
     */
    public static List<Step> withoutAnswered(List<Step> steps, java.util.function.Predicate<String> answered) {
        List<Step> fresh = new ArrayList<>();
        for (Step step : steps) {
            List<String> open = new ArrayList<>();
            for (String question : step.questions()) {
                if (!answered.test(question)) open.add(question);
            }
            if (open.isEmpty()) continue;
            String label = step.questions().size() == 1 ? open.get(0) : step.label();
            fresh.add(new Step(fresh.size() + 1, label, open));
        }
        return fresh;
    }

    /**
     * The user prompt for one step, with the published wording.
     *
     * @param previousOutput only used in {@link Mode#THEMATIC_GROUPS}; empty for the first group
     */
    public static String userPrompt(Readiness readiness, Mode mode, Step step,
                                    String previousOutput) {
        return userPrompt(readiness, mode, step, previousOutput, Prompt.PUBLISHED);
    }

    /**
     * The user prompt for one step. {@link Prompt#PUBLISHED} is the published wording, word
     * for word; {@link Prompt#REVISED} swaps in the revised procedure and guidelines and
     * carries the previous output in both modes.
     */
    public static String userPrompt(Readiness readiness, Mode mode, Step step,
                                    String previousOutput, Prompt prompt) {
        boolean revised = prompt == Prompt.REVISED;
        String cq = renderQuestions(step.questions());
        String body = "Read the following instructions: '" + (revised ? PROCEDURE_REVISED : PROCEDURE)
                + "'. Based on the scenario: '"
                + readiness.scenario() + "', design an ontology module that comprehensively answers "
                + "the following competency question: '" + cq + "'. You can use the following "
                + "ontology design patterns in OWL format: " + readiness.patternsJson()
                + ". Remember what are the ontology elements: "
                + (revised ? ONTOLOGY_ELEMENTS_REVISED : ONTOLOGY_ELEMENTS) + ". When "
                + "you're done send me only the whole ontology you've designed in Turtle (.ttl) "
                + "format, do not comment.";
        String previous = previousOutput == null ? "" : previousOutput;
        if (mode == Mode.THEMATIC_GROUPS || (revised && !previous.trim().isEmpty())) {
            return "Following the previous output: '" + previous + "' " + body;
        }
        return body;
    }

    /**
     * The revised prompt's last call: the draft built one CQ (or group) at a time, checked
     * against all CQs together and adjusted, returned whole.
     */
    public static String integrationPrompt(Readiness readiness, String draftTurtle) {
        return integrationPrompt(readiness, draftTurtle, "");
    }

    /** @param existing what the open ontology already has ({@code OntogeniaContext}), or empty */
    public static String integrationPrompt(Readiness readiness, String draftTurtle, String existing) {
        return integrationPrompt(readiness, draftTurtle, existing, Collections.emptyList());
    }

    /** @param findings what a local check of the draft found ({@code OntogeniaChecks}), or none */
    public static String integrationPrompt(Readiness readiness, String draftTurtle, String existing,
                                           List<String> findings) {
        List<String> questions = new ArrayList<>();
        for (CqGroup group : readiness.groups()) questions.addAll(group.questions());
        return "Read the following instructions: '" + PROCEDURE_REVISED + "'. Based on the scenario: '"
                + readiness.scenario() + "', the ontology below was built in several calls, one competency "
                + "question (or one group of questions) at a time." + (existing == null || existing.trim().isEmpty() ? ""
                        : " It extends an existing ontology: '" + existing.trim() + "'.")
                + " Check it as a whole against all the competency questions: '"
                + renderQuestions(questions) + "', and adjust it: every class except the most general "
                + "ones must have a superclass in this ontology or a pattern, and a class defined by what "
                + "its members do or have goes under the general class its members belong to; do not keep "
                + "a superclass that only makes a class fit a property's domain or range; model roles with a role pattern "
                + "or a property, not as superclasses of the kinds of things that play them; keep "
                + "individual things and their types or categories in separate hierarchies; add the "
                + "disjoint classes that yes-or-no competency questions need; merge classes or properties "
                + "that duplicate each other; correct domains and ranges that do not fit; keep everything "
                + "that answers a competency question, and keep the IRIs."
                + (findings == null || findings.isEmpty() ? ""
                        : " A check of the draft found: '" + numbered(findings) + "'. Fix each of these "
                          + "that is a real problem.")
                + " Remember what are the ontology elements: " + ONTOLOGY_ELEMENTS_REVISED + ". The ontology: '"
                + draftTurtle + "'. When you're done send me only the whole adjusted ontology in Turtle "
                + "(.ttl) format, do not comment.";
    }

    private static String numbered(List<String> items) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) out.append(' ');
            out.append(i + 1).append(". ").append(items.get(i).trim());
        }
        return out.toString();
    }

    private static String renderQuestions(List<String> questions) {
        if (questions.size() == 1) {
            return questions.get(0);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < questions.size(); i++) {
            if (i > 0) {
                out.append(' ');
            }
            out.append(i + 1).append(". ").append(questions.get(i));
        }
        return out.toString();
    }

    /** Rough size of the largest call in a run, ~4 characters per token. */
    public static int estimateTokensPerCall(Readiness readiness, Mode mode) {
        int longest = 0;
        for (Step step : plan(readiness, mode)) {
            longest = Math.max(longest, userPrompt(readiness, mode, step, "").length());
        }
        return (SYSTEM_PROMPT.length() + longest) / 4;
    }

    // ------------------------------------------------------------------ output

    /**
     * The Turtle part of an answer.
     *
     * Steps 8 and 9 of the procedure ask the model to explain its reasoning and
     * evaluate its confidence, while the prompt asks for Turtle only, so models often
     * answer with prose around a fenced block. Take the longest fenced block when
     * there is one; otherwise drop any prose before the first prefix declaration.
     * Prose <em>after</em> unfenced Turtle is handled by {@link #withoutTrailingProse},
     * only when the whole answer fails to parse.
     */
    public static String extractTurtle(String answer) {
        String text = answer == null ? "" : answer;
        java.util.regex.Matcher fences = java.util.regex.Pattern
                .compile("```[A-Za-z0-9_+-]*[ \\t]*\\R(.*?)```", java.util.regex.Pattern.DOTALL)
                .matcher(text);
        String best = null;
        while (fences.find()) {
            String block = fences.group(1);
            if (best == null || block.length() > best.length()) {
                best = block;
            }
        }
        if (best != null) {
            return best.trim();
        }
        java.util.regex.Matcher directive = java.util.regex.Pattern
                .compile("(?im)^[ \\t]*(?:@prefix|@base|PREFIX\\s|BASE\\s)").matcher(text);
        return directive.find() ? text.substring(directive.start()).trim() : text.trim();
    }

    /**
     * The prose of an answer, which {@link #extractTurtle} leaves out: steps 8 and 9 of
     * the procedure, the model's reasoning and confidence. Kept, shortened, so the
     * Explanation tab can say why a change was proposed.
     */
    public static String proseOutsideTurtle(String answer) {
        String text = answer == null ? "" : answer;
        String prose = text.replaceAll("(?s)```[A-Za-z0-9_+-]*[ \\t]*\\R.*?```", " ");
        if (prose.length() == text.length()) {
            // No fenced block: any prose comes before the first prefix declaration.
            java.util.regex.Matcher directive = java.util.regex.Pattern
                    .compile("(?im)^[ \\t]*(?:@prefix|@base|PREFIX\\s|BASE\\s)").matcher(text);
            prose = directive.find() ? text.substring(0, directive.start()) : "";
        }
        prose = prose.replaceAll("\\s+", " ").trim();
        return prose.length() > 900 ? prose.substring(0, 900) + "…" : prose;
    }

    /** A top-level line that can begin or continue a Turtle statement. */
    private static final java.util.regex.Pattern TURTLE_LINE = java.util.regex.Pattern.compile(
            "^(?:@|(?i:PREFIX|BASE)\\s|a\\s|<|\\[|\\(|_:|[;,.\\])\"'+-]\\S|[;,.\\])]\\s*$|:|[A-Za-z_][\\w.-]*:\\S)");

    /**
     * Cuts unfenced Turtle at the first top-level line that is prose.
     *
     * Models following steps 8 and 9 often end with "### Final notes" and bullet
     * points. The heading is a legal Turtle comment; the bullets are not, and they
     * fail the whole answer. A line is prose when it starts at column 0, is not a
     * comment, and cannot start or continue a Turtle statement - for example
     * "- The class...", "1. ...", "**Confidence**" or "Confidence: high" (a colon
     * followed by a space is not a prefixed name). Text inside long string literals
     * is never cut.
     *
     * @return the answer up to that line, or the answer unchanged when no line is prose
     */
    public static String withoutTrailingProse(String turtle) {
        String[] lines = turtle.split("\\R", -1);
        boolean inLongString = false;
        int offset = 0;
        for (String line : lines) {
            int quotes = countLongQuotes(line);
            boolean startsInString = inLongString;
            if (quotes % 2 == 1) {
                inLongString = !inLongString;
            }
            String trimmed = line.trim();
            boolean topLevel = !line.isEmpty() && !Character.isWhitespace(line.charAt(0));
            if (!startsInString && topLevel && !trimmed.startsWith("#")
                    && !TURTLE_LINE.matcher(line).find()) {
                return turtle.substring(0, offset).trim();
            }
            offset += line.length() + 1;
            if (offset > turtle.length()) {
                break;
            }
        }
        return turtle;
    }

    private static int countLongQuotes(String line) {
        int count = 0;
        for (int i = line.indexOf("\"\"\""); i >= 0; i = line.indexOf("\"\"\"", i + 3)) {
            count++;
        }
        return count;
    }
}
