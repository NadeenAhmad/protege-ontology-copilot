package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLImportsDeclaration;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Accumulates the answers of one Ontogenia run into a single draft.
 *
 * <p>Each answer is parsed on its own first, so one broken step is reported and left
 * out instead of spoiling the whole draft. Parsed answers are then concatenated, as
 * Ontogenia's own code does with {@code cumulative_output}, and the concatenation is
 * parsed once more: the OWL API keeps axioms as a set, so the result is their union.
 * The same concatenation is the "previous output" handed to the next thematic group.</p>
 *
 * <p>Deliberately uses only parsing - no {@code OWLOntologyManager} mutation or
 * storer - so it links against exactly the OWL API packages the plugin bundle
 * already imports inside Protégé's OSGi runtime.</p>
 */
public final class OntogeniaRun {

    /** What happened to one step. */
    public static final class StepOutcome {
        private final OntogeniaGenerator.Step step;
        private final boolean parsed;
        private final String detail;

        StepOutcome(OntogeniaGenerator.Step step, boolean parsed, String detail) {
            this.step = step;
            this.parsed = parsed;
            this.detail = detail;
        }

        public OntogeniaGenerator.Step step() {
            return step;
        }

        public boolean parsed() {
            return parsed;
        }

        /** Entity counts when parsed; the parser's complaint when not. */
        public String detail() {
            return detail;
        }
    }

    private final StringBuilder cumulative = new StringBuilder();
    private final List<StepOutcome> outcomes = new ArrayList<>();
    private final Set<String> imports = new LinkedHashSet<>();
    private final Map<OWLAxiom, String> origins = new LinkedHashMap<>();
    private final String projectNamespace;
    private final Set<String> patternNamespaces;
    /** IRIs the patterns define; null when unknown (then a pattern namespace is left as it is). */
    private final Set<String> patternEntities;
    /** Prefixes the patterns declare, for answers that use one without declaring it. */
    private final Map<String, String> patternPrefixes = new LinkedHashMap<>();

    /** A run that keeps every answer's namespaces as the model wrote them. */
    public OntogeniaRun() {
        this("", Collections.<String>emptySet());
    }

    /**
     * @param projectNamespace  where each answer's own namespace is mapped, normally the
     *                          active ontology's; empty to keep the model's namespaces
     * @param patternNamespaces namespaces of the supplied patterns, never rewritten
     */
    public OntogeniaRun(String projectNamespace, Set<String> patternNamespaces) {
        this(projectNamespace, patternNamespaces, null);
    }

    /**
     * @param patternEntities IRIs of the classes and properties the patterns define: a name
     *                        an answer mints in a pattern's namespace but the pattern does not
     *                        define is moved to {@code projectNamespace} (see {@link #moveNewEntities})
     */
    public OntogeniaRun(String projectNamespace, Set<String> patternNamespaces, Set<String> patternEntities) {
        this.projectNamespace = projectNamespace == null ? "" : projectNamespace.trim();
        this.patternNamespaces = new java.util.HashSet<>(patternNamespaces);
        this.patternEntities = patternEntities == null ? null : new java.util.HashSet<>(patternEntities);
    }

    /** Answers often copy a pattern's prefixed names without its prefix line: these supply it. */
    public void usePrefixesOf(List<OntogeniaGenerator.Pattern> patterns) {
        for (OntogeniaGenerator.Pattern pattern : patterns) {
            java.util.regex.Matcher xml = XMLNS.matcher(pattern.owl());
            while (xml.find()) patternPrefixes.putIfAbsent(xml.group(1), xml.group(2));
            java.util.regex.Matcher ttl = PREFIX_DECLARATION.matcher(pattern.owl());
            while (ttl.find()) {
                if (ttl.group(1) != null) patternPrefixes.putIfAbsent(ttl.group(1), ttl.group(2));
            }
        }
    }

    private static final java.util.regex.Pattern XMLNS =
            java.util.regex.Pattern.compile("xmlns:([A-Za-z][\\w.-]*)=\"([^\"]+)\"");

    /** The text with a prefix line for each pattern prefix it uses but does not declare. */
    String withPatternPrefixes(String turtle) {
        StringBuilder added = new StringBuilder();
        for (Map.Entry<String, String> prefix : patternPrefixes.entrySet()) {
            String name = java.util.regex.Pattern.quote(prefix.getKey());
            boolean used = java.util.regex.Pattern.compile("(?<![\\w<\"#/:.-])" + name + ":[A-Za-z_]")
                    .matcher(turtle.replaceAll("<[^>]*>", " ")).find();
            boolean declared = java.util.regex.Pattern.compile("(?im)^[ \\t]*(?:@prefix|PREFIX)[ \\t]+" + name + ":")
                    .matcher(turtle).find();
            if (used && !declared) {
                added.append("@prefix ").append(prefix.getKey()).append(": <").append(prefix.getValue()).append("> .\n");
            }
        }
        return added.length() == 0 ? turtle : added + turtle;
    }

    /**
     * Parses one step's answer and, if it parses and passes the draft quality gate
     * on its own and together with the earlier steps, adds it to the draft.
     *
     * <p>Every single-CQ call invents its own namespace, so before merging, the
     * namespace an answer mints its entities in is mapped to the project namespace
     * (see {@link #unifyNamespace}); "Animal" from every step is then one class.
     * Shared names can then disagree between steps - one answer's data property is
     * another's object property - so a step that would make the merged draft fail
     * validation is left out, and the earlier steps stand.</p>
     *
     * <p>Left-out answers stay on disk and are reported with the reason.</p>
     */
    public StepOutcome accept(OntogeniaGenerator.Step step, String answer) {
        StepOutcome outcome = evaluate(step, answer);
        outcomes.add(outcome);
        return outcome;
    }

    /** Detail of a step whose answer the provider cut off at the output limit. */
    public static final String CUT_OFF = "Cut off by the output limit, so not used: ";

    /**
     * Records a step whose answer was cut off by the output limit (0.9.19). Nothing of it is parsed or merged;
     * it counts as a step that did not parse, and the run goes on with the next step.
     */
    public StepOutcome cutOff(OntogeniaGenerator.Step step, String message) {
        StepOutcome outcome = new StepOutcome(step, false, CUT_OFF + message);
        outcomes.add(outcome);
        return outcome;
    }

    /** Steps recorded by {@link #cutOff}. */
    public int cutOffSteps() {
        int cut = 0;
        for (StepOutcome outcome : outcomes) {
            if (!outcome.parsed() && outcome.detail() != null && outcome.detail().startsWith(CUT_OFF)) {
                cut++;
            }
        }
        return cut;
    }

    private StepOutcome evaluate(OntogeniaGenerator.Step step, String answer) {
        String turtle = OntogeniaGenerator.extractTurtle(answer);
        OntologyGenerator.Result result = OntologyGenerator.parseOffline(turtle);
        List<String> notes = new ArrayList<>();
        if (!result.isParsed()) {
            String trimmed = OntogeniaGenerator.withoutTrailingProse(turtle);
            if (!trimmed.equals(turtle)) {
                OntologyGenerator.Result retry = OntologyGenerator.parseOffline(trimmed);
                if (retry.isParsed()) {
                    int dropped = turtle.substring(trimmed.length()).trim().split("\\R").length;
                    notes.add(dropped + " line(s) of prose after the Turtle were dropped");
                    result = retry;
                }
            }
        }
        if (!result.isParsed()) {
            for (String candidate : new String[]{turtle, OntogeniaGenerator.withoutTrailingProse(turtle)}) {
                String declared = withPatternPrefixes(candidate);
                if (declared.equals(candidate)) continue;
                OntologyGenerator.Result retry = OntologyGenerator.parseOffline(declared);
                if (retry.isParsed()) {
                    notes.add("a pattern's prefix the answer used without declaring it was declared");
                    result = retry;
                    break;
                }
            }
        }
        if (!result.isParsed()) {
            return new StepOutcome(step, false, "Turtle did not parse: "
                    + OntologyGenerator.turtleProblem(result.error()));
        }
        String syntax = syntaxOf(result.ontology());
        if (!syntax.contains("Turtle")) {
            // The OWL API reads RDF/XML too, but the draft is built by concatenating
            // Turtle, where another syntax would corrupt every later step.
            return new StepOutcome(step, false, "The answer parsed as " + syntax
                    + ", not the Turtle the prompt asks for, so it was not merged.");
        }
        boolean repaired = result.neededPrefixRepair();

        Unified unified = unifyNamespace(result.turtle(), projectNamespace, patternNamespaces);
        if (unified != null) {
            OntologyGenerator.Result remapped = OntologyGenerator.parseOffline(unified.turtle);
            if (remapped.isParsed()) {
                result = remapped;
                notes.add("namespace " + unified.from + " mapped to " + projectNamespace);
            }
        }
        Moved moved = moveNewEntities(result.turtle(), projectNamespace, patternNamespaces, patternEntities);
        if (moved != null) {
            OntologyGenerator.Result relocated = OntologyGenerator.parseOffline(moved.turtle);
            if (relocated.isParsed()) {
                result = relocated;
                notes.add(moved.names.size() + " new name(s) moved from a pattern's namespace to "
                        + projectNamespace + " (" + String.join(", ", moved.names) + ")");
            }
        }

        DraftQualityReport quality = DraftQualityValidator.evaluate(result.ontology(), "", false);
        if (quality.blocked()) {
            return new StepOutcome(step, false, "Parsed, but left out of the draft: "
                    + quality.blockers().get(0));
        }

        String piece = "# --- Ontogenia step " + step.number() + " ---\n"
                + relabelBlankNodes(result.turtle(), "s" + step.number() + "_");
        if (cumulative.length() > 0) {
            OntologyGenerator.Result combined =
                    OntologyGenerator.parseOffline(cumulative + "\n\n" + piece);
            if (!combined.isParsed()) {
                return new StepOutcome(step, false, "Parsed alone, but not together with the "
                        + "earlier steps: " + OntologyGenerator.turtleProblem(combined.error()));
            }
            DraftQualityReport together =
                    DraftQualityValidator.evaluate(combined.ontology(), "", false);
            if (together.blocked()) {
                return new StepOutcome(step, false, "Conflicts with the earlier steps, so it was "
                        + "left out: " + together.blockers().get(0));
            }
        }

        OWLOntology ontology = result.ontology();
        for (OWLImportsDeclaration declaration : ontology.getImportsDeclarations()) {
            imports.add(declaration.getIRI().toString());
        }
        if (cumulative.length() > 0) {
            cumulative.append("\n\n");
        }
        cumulative.append(piece);
        String origin = originNote(step, answer);
        for (OWLAxiom axiom : ontology.getAxioms()) {
            origins.putIfAbsent(axiom, origin);
        }
        StringBuilder detail = new StringBuilder(OntologyGenerator.describe(ontology));
        if (repaired) {
            detail.append(" (after syntax repair)");
        }
        for (String note : notes) {
            detail.append("; ").append(note);
        }
        return new StepOutcome(step, true, detail.toString());
    }

    // ------------------------------------------------------------- namespaces

    /** An answer whose own namespace was mapped to the project namespace. */
    static final class Unified {
        final String turtle;
        final String from;

        Unified(String turtle, String from) {
            this.turtle = turtle;
            this.from = from;
        }
    }

    private static final java.util.regex.Pattern EMPTY_PREFIX = java.util.regex.Pattern.compile(
            "(?im)^([ \\t]*(?:@prefix[ \\t]+|PREFIX[ \\t]+):[ \\t]*)<([^>]*)>");
    private static final java.util.regex.Pattern ONTOLOGY_HEADER = java.util.regex.Pattern.compile(
            "<([^>]+)>\\s+(?:a|rdf:type)\\s+owl:Ontology\\b");

    /** RDF, RDFS and OWL terms a model may legitimately write with ":" if ":" really is RDFS. */
    private static final Set<String> VOCABULARY_TERMS = new java.util.HashSet<>(java.util.Arrays.asList(
            "label", "comment", "subClassOf", "subPropertyOf", "domain", "range", "seeAlso",
            "isDefinedBy", "member", "Class", "Resource", "Literal", "Datatype", "Container",
            "type", "Property", "List", "first", "rest", "nil", "Thing", "Nothing",
            "ObjectProperty", "DatatypeProperty", "AnnotationProperty", "Restriction",
            "onProperty", "someValuesFrom", "allValuesFrom", "hasValue", "minCardinality",
            "maxCardinality", "cardinality", "equivalentClass", "disjointWith", "inverseOf",
            "unionOf", "intersectionOf", "complementOf", "oneOf", "Ontology", "imports",
            "versionInfo", "NamedIndividual", "sameAs", "differentFrom"));

    /**
     * Maps the namespace an answer mints its own entities in onto the project namespace.
     *
     * The answer's own namespace is the one bound to the empty prefix, or else the one
     * its ontology IRI names. It is left alone when it already is the project namespace,
     * when it belongs to a supplied pattern (that is reuse), or when it does not end in
     * '#' or '/'. A ":" bound to a W3C namespace - gpt-4.1-nano bound it to RDFS in 3 of
     * 14 answers - is rebound only if no ":" name in the answer is an RDF/RDFS/OWL term,
     * and only the ":" declaration changes. Otherwise every declaration and full IRI in
     * that namespace, and the ontology IRI, are rewritten as text.
     *
     * @return the rewritten answer, or null when nothing should change
     */
    static Unified unifyNamespace(String turtle, String project, Set<String> patternNamespaces) {
        if (project == null || project.isEmpty()) {
            return null;
        }
        String own = null;
        java.util.regex.Matcher declared = EMPTY_PREFIX.matcher(turtle);
        if (declared.find()) {
            own = declared.group(2);
        } else {
            java.util.regex.Matcher header = ONTOLOGY_HEADER.matcher(turtle);
            if (header.find()) {
                String ontologyIri = header.group(1);
                for (String candidate : new String[]{ontologyIri + "#", ontologyIri + "/", ontologyIri}) {
                    if ((candidate.endsWith("#") || candidate.endsWith("/"))
                            && turtle.contains("<" + candidate + ">")) {
                        own = candidate;
                        break;
                    }
                }
            }
        }
        if (own == null || own.equals(project) || patternNamespaces.contains(own)
                || !(own.endsWith("#") || own.endsWith("/"))) {
            return null;
        }
        String out;
        if (isReservedNamespace(own)) {
            if (usesVocabularyTermWithEmptyPrefix(turtle)) {
                return null;
            }
            java.util.regex.Matcher m = EMPTY_PREFIX.matcher(turtle);
            StringBuffer buffer = new StringBuffer();
            while (m.find()) {
                String replacement = m.group(2).equals(own) ? m.group(1) + "<" + project + ">" : m.group(0);
                m.appendReplacement(buffer, java.util.regex.Matcher.quoteReplacement(replacement));
            }
            m.appendTail(buffer);
            out = buffer.toString();
        } else {
            out = turtle.replace("<" + own, "<" + project);
            out = out.replace("<" + trimSeparator(own) + ">", "<" + trimSeparator(project) + ">");
        }
        return out.equals(turtle) ? null : new Unified(out, own);
    }

    /** An answer whose new names were moved out of a pattern's namespace. */
    static final class Moved {
        final String turtle;
        final List<String> names;

        Moved(String turtle, List<String> names) {
            this.turtle = turtle;
            this.names = names;
        }
    }

    private static final java.util.regex.Pattern PREFIX_DECLARATION = java.util.regex.Pattern.compile(
            "(?im)^[ \\t]*(?:@prefix|PREFIX)[ \\t]+([A-Za-z][\\w.-]*)?:[ \\t]*<([^>]*)>");

    /**
     * When an answer writes in a pattern's namespace, only the names that pattern defines
     * stay there: every other class or property it mints there (a class the pattern never
     * had) is new, and is moved to the project namespace. Prefixed names and full IRIs are
     * rewritten; strings and comments are left alone.
     *
     * @return the rewritten Turtle and the moved names, or null when nothing moved
     */
    static Moved moveNewEntities(String turtle, String project, Set<String> patternNamespaces,
                                 Set<String> patternEntities) {
        if (project == null || project.isEmpty() || patternEntities == null || patternEntities.isEmpty()
                || patternNamespaces.isEmpty() || patternNamespaces.contains(project)) {
            return null;
        }
        Map<String, String> prefixes = new LinkedHashMap<>();
        java.util.regex.Matcher declared = PREFIX_DECLARATION.matcher(turtle);
        while (declared.find()) {
            prefixes.put(declared.group(1) == null ? "" : declared.group(1), declared.group(2));
        }
        Set<String> moved = new LinkedHashSet<>();
        StringBuilder out = new StringBuilder(turtle.length() + 64);
        int i = 0;
        int n = turtle.length();
        while (i < n) {
            char c = turtle.charAt(i);
            if (c == '#') {                                       // comment to the end of the line
                int end = turtle.indexOf('\n', i);
                end = end < 0 ? n : end;
                out.append(turtle, i, end);
                i = end;
            } else if (c == '"' || c == '\'') {                  // string, short or long
                String quote = turtle.startsWith(String.valueOf(c).repeat(3), i) ? String.valueOf(c).repeat(3)
                        : String.valueOf(c);
                int end = i + quote.length();
                while (end < n && !turtle.startsWith(quote, end)) {
                    end += turtle.charAt(end) == '\\' ? 2 : 1;
                }
                end = Math.min(n, end + quote.length());
                out.append(turtle, i, end);
                i = end;
            } else if (c == '<') {                                // full IRI
                int end = turtle.indexOf('>', i);
                if (end < 0) {
                    out.append(turtle.substring(i));
                    break;
                }
                String iri = turtle.substring(i + 1, end);
                String local = newLocalName(iri, patternNamespaces, patternEntities);
                if (local != null) {
                    out.append('<').append(project).append(local).append('>');
                    moved.add(local);
                } else {
                    out.append(turtle, i, end + 1);
                }
                i = end + 1;
            } else if ((c == ':' || Character.isLetter(c)) && (i == 0 || isDelimiter(turtle.charAt(i - 1)))) {
                int colon = turtle.indexOf(':', i);
                int stop = i;
                while (stop < n && (Character.isLetterOrDigit(turtle.charAt(stop)) || "_.-".indexOf(turtle.charAt(stop)) >= 0)) {
                    stop++;
                }
                if (colon == stop) {                              // prefix:local
                    String prefix = turtle.substring(i, colon);
                    int end = colon + 1;
                    while (end < n && (Character.isLetterOrDigit(turtle.charAt(end)) || "_.-".indexOf(turtle.charAt(end)) >= 0)) {
                        end++;
                    }
                    while (end > colon + 1 && turtle.charAt(end - 1) == '.') end--;   // statement end, not the name
                    String local = turtle.substring(colon + 1, end);
                    String namespace = prefixes.get(prefix);
                    if (!local.isEmpty() && namespace != null && patternNamespaces.contains(namespace)
                            && !patternEntities.contains(namespace + local) && !inPrefixDeclaration(turtle, i)) {
                        out.append('<').append(project).append(local).append('>');
                        moved.add(local);
                    } else {
                        out.append(turtle, i, end);
                    }
                    i = end;
                } else {
                    out.append(turtle, i, Math.max(stop, i + 1));
                    i = Math.max(stop, i + 1);
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return moved.isEmpty() ? null : new Moved(out.toString(), new ArrayList<>(moved));
    }

    /** The local name of an IRI minted in a pattern namespace that the pattern does not define, else null. */
    private static String newLocalName(String iri, Set<String> patternNamespaces, Set<String> patternEntities) {
        String namespace = namespaceOf(iri);
        if (!patternNamespaces.contains(namespace) || patternEntities.contains(iri)) return null;
        String local = iri.substring(namespace.length());
        return local.isEmpty() ? null : local;
    }

    private static boolean isDelimiter(char c) {
        return Character.isWhitespace(c) || ";,.()[]^".indexOf(c) >= 0;
    }

    private static boolean inPrefixDeclaration(String turtle, int at) {
        int line = turtle.lastIndexOf('\n', at) + 1;
        String start = turtle.substring(line, at).trim().toLowerCase(java.util.Locale.ROOT);
        return start.startsWith("@prefix") || start.startsWith("prefix") || start.startsWith("@base");
    }

    private static boolean usesVocabularyTermWithEmptyPrefix(String turtle) {
        String scannable;
        try {
            // Possessive since 0.9.21: the old pattern recursed once per character and could overflow the stack.
            scannable = turtle
                    .replaceAll("<[^>]*>", " ")
                    .replaceAll("(?s)\"\"\".*?\"\"\"", " ")
                    .replaceAll("\"(?:[^\"\\\\]++|\\\\.)*+\"", " ")
                    .replaceAll("(?m)#.*$", " ");
        } catch (StackOverflowError e) {
            return false;   // only a hint; without it nothing is flagged
        }
        java.util.regex.Matcher names = java.util.regex.Pattern
                .compile("(?<![\\w:/#.-]):([A-Za-z_][\\w-]*)").matcher(scannable);
        while (names.find()) {
            if (VOCABULARY_TERMS.contains(names.group(1))) {
                return true;
            }
        }
        return false;
    }

    private static String trimSeparator(String namespace) {
        return namespace.endsWith("#") || namespace.endsWith("/")
                ? namespace.substring(0, namespace.length() - 1) : namespace;
    }

    /** The IRI up to and including its last '#' or '/'. */
    public static String namespaceOf(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 ? iri.substring(0, cut + 1) : iri;
    }

    public static boolean isReservedNamespace(String namespace) {
        return DraftQualityValidator.isReservedIri(namespace);
    }

    /** The parser's format name, e.g. "TurtleDocumentFormat"; never references a format class. */
    private static String syntaxOf(OWLOntology ontology) {
        Object format = ontology.getOWLOntologyManager().getOntologyFormat(ontology);
        return format == null ? "Turtle (format not reported)" : format.getClass().getSimpleName();
    }

    /** The Turtle of every parsed step so far, in order; the grouped prompt's previous output. */
    public String cumulativeTurtle() {
        return cumulative.toString();
    }

    public boolean hasParsedSteps() {
        return cumulative.length() > 0;
    }

    public List<StepOutcome> outcomes() {
        return Collections.unmodifiableList(outcomes);
    }

    public int failedSteps() {
        int failed = 0;
        for (StepOutcome outcome : outcomes) {
            if (!outcome.parsed()) {
                failed++;
            }
        }
        return failed;
    }

    /**
     * The step that first produced each merged axiom: the CQs it answered and the
     * model's own reasoning for them. Axioms with blank nodes are relabelled when
     * merged and so have no entry.
     */
    public Map<OWLAxiom, String> origins() {
        return Collections.unmodifiableMap(origins);
    }

    private static String originNote(OntogeniaGenerator.Step step, String answer) {
        StringBuilder note = new StringBuilder("Ontogenia step ").append(step.number())
                .append(", answering: ").append(String.join(" | ", step.questions()));
        String reasoning = OntogeniaGenerator.proseOutsideTurtle(answer);
        if (!reasoning.isEmpty()) {
            note.append("\nThe model's own reasoning and confidence for that step: ").append(reasoning);
        }
        return note.toString();
    }

    /**
     * The revised prompt's last call checked the draft against all CQs together. Its answer
     * replaces the draft if it parses, passes the draft checks and keeps (almost) every class
     * and property the steps made; otherwise the merged answers stand.
     *
     * @return null when the integrated draft was taken, else why it was not
     */
    public String acceptIntegration(String answer) {
        String turtle = OntogeniaGenerator.extractTurtle(answer);
        OntologyGenerator.Result result = OntologyGenerator.parseOffline(turtle);
        if (!result.isParsed()) {
            String trimmed = OntogeniaGenerator.withoutTrailingProse(turtle);
            if (!trimmed.equals(turtle)) {
                OntologyGenerator.Result retry = OntologyGenerator.parseOffline(trimmed);
                if (retry.isParsed()) result = retry;
            }
        }
        if (!result.isParsed()) {
            for (String candidate : new String[]{turtle, OntogeniaGenerator.withoutTrailingProse(turtle)}) {
                String declared = withPatternPrefixes(candidate);
                if (declared.equals(candidate)) continue;
                OntologyGenerator.Result retry = OntologyGenerator.parseOffline(declared);
                if (retry.isParsed()) {
                    result = retry;
                    break;
                }
            }
        }
        if (!result.isParsed()) {
            return "its Turtle did not parse (" + OntologyGenerator.turtleProblem(result.error()) + ")";
        }
        Unified unified = unifyNamespace(result.turtle(), projectNamespace, patternNamespaces);
        if (unified != null) {
            OntologyGenerator.Result remapped = OntologyGenerator.parseOffline(unified.turtle);
            if (remapped.isParsed()) result = remapped;
        }
        Moved moved = moveNewEntities(result.turtle(), projectNamespace, patternNamespaces, patternEntities);
        if (moved != null) {
            OntologyGenerator.Result relocated = OntologyGenerator.parseOffline(moved.turtle);
            if (relocated.isParsed()) result = relocated;
        }
        DraftQualityReport quality = DraftQualityValidator.evaluate(result.ontology(), "", false);
        if (quality.blocked()) {
            return "it did not pass the draft checks (" + quality.blockers().get(0) + ")";
        }
        OntologyGenerator.Result before = merged();
        if (before.isParsed()) {
            Set<String> made = declared(before.ontology());
            Set<String> kept = declared(result.ontology());
            Set<String> dropped = new LinkedHashSet<>(made);
            dropped.removeAll(kept);
            if (dropped.size() > Math.max(2, made.size() / 10)) {
                return "it dropped " + dropped.size() + " of the " + made.size() + " classes and properties";
            }
        }
        String origin = "Integration: the draft checked against all competency questions together";
        for (OWLAxiom axiom : result.ontology().getAxioms()) {
            origins.putIfAbsent(axiom, origin);
        }
        cumulative.setLength(0);
        cumulative.append("# --- Ontogenia: all competency questions checked together ---\n").append(result.turtle());
        return null;
    }

    private static Set<String> declared(OWLOntology ontology) {
        Set<String> iris = new LinkedHashSet<>();
        for (org.semanticweb.owlapi.model.OWLDeclarationAxiom declaration
                : ontology.getAxioms(org.semanticweb.owlapi.model.AxiomType.DECLARATION)) {
            org.semanticweb.owlapi.model.OWLEntity entity = declaration.getEntity();
            if (entity.isOWLClass() || entity.isOWLObjectProperty() || entity.isOWLDataProperty()) {
                iris.add(entity.getIRI().toString());
            }
        }
        return iris;
    }

    /** owl:imports the answers declared. Never fetched, and not part of any proposal. */
    public Set<String> declaredImports() {
        return Collections.unmodifiableSet(imports);
    }

    /** Parses the union of all parsed steps. */
    public OntologyGenerator.Result merged() {
        return OntologyGenerator.parseOffline(cumulative.toString());
    }

    /**
     * Which namespaces the generated classes and properties live in.
     *
     * Ontogenia's prompt names no base IRI and invites reuse of pattern entities, so
     * entities outside the active ontology's namespace are expected rather than an
     * error. This replaces the generic "ignored the requested namespace" blocker with
     * a statement of where the entities will actually land.
     *
     * @return a review note, or null when every entity is in {@code activeNamespace}
     */
    public static String namespaceReport(OWLOntology ontology, String activeNamespace) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        java.util.List<org.semanticweb.owlapi.model.OWLEntity> entities = new ArrayList<>();
        for (org.semanticweb.owlapi.model.OWLClass entity : ontology.getClassesInSignature()) {
            if (!entity.isOWLThing() && !entity.isOWLNothing()) entities.add(entity);
        }
        for (org.semanticweb.owlapi.model.OWLObjectProperty entity
                : ontology.getObjectPropertiesInSignature()) {
            if (!entity.isOWLTopObjectProperty() && !entity.isOWLBottomObjectProperty()) entities.add(entity);
        }
        for (org.semanticweb.owlapi.model.OWLDataProperty entity
                : ontology.getDataPropertiesInSignature()) {
            if (!entity.isOWLTopDataProperty() && !entity.isOWLBottomDataProperty()) entities.add(entity);
        }
        String active = activeNamespace == null ? "" : activeNamespace.trim();
        int outside = 0;
        for (org.semanticweb.owlapi.model.OWLEntity entity : entities) {
            String iri = entity.getIRI().toString();
            if (iri.startsWith(DraftQualityValidator.PLACEHOLDER_NAMESPACE)) {
                continue; // reported separately, and never offered for review
            }
            // Since 0.9.28 only the namespaces outside the user's own are named: the old note
            // listed the user's namespace as "the model's IRIs".
            if (active.isEmpty() || !iri.startsWith(active)) {
                counts.merge(namespaceOf(iri), 1, Integer::sum);
                outside++;
            }
        }
        if (outside == 0) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        out.append(outside == 1 ? "1 class or property keeps an IRI from outside your ontology: "
                : outside + " classes and properties keep IRIs from outside your ontology: ");
        boolean first = true;
        for (java.util.Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (!first) {
                out.append(", ");
            }
            out.append(entry.getKey()).append(" (").append(entry.getValue()).append(')');
            first = false;
        }
        out.append(". That is normal for design-pattern classes; you can rename ")
                .append(outside == 1 ? "it" : "them").append(" in Protégé after applying.");
        return out.toString();
    }

    /**
     * Prefixes labelled blank nodes ({@code _:r1}) with a per-step tag.
     *
     * Within one Turtle document a label names one node; across concatenated
     * documents two steps that both wrote {@code _:r1} for different restrictions
     * would be fused into a single malformed node. IRIs, literals and comments are
     * copied untouched.
     */
    static String relabelBlankNodes(String turtle, String tag) {
        StringBuilder out = new StringBuilder(turtle.length() + 32);
        int i = 0;
        int n = turtle.length();
        while (i < n) {
            char c = turtle.charAt(i);
            if (c == '<') {
                int end = turtle.indexOf('>', i + 1);
                int stop = end < 0 ? n : end + 1;
                out.append(turtle, i, stop);
                i = stop;
            } else if (c == '"' || c == '\'') {
                int stop = endOfString(turtle, i);
                out.append(turtle, i, stop);
                i = stop;
            } else if (c == '#') {
                int end = turtle.indexOf('\n', i);
                int stop = end < 0 ? n : end;
                out.append(turtle, i, stop);
                i = stop;
            } else if (c == '_' && i + 1 < n && turtle.charAt(i + 1) == ':'
                    && (i == 0 || !isNameChar(turtle.charAt(i - 1)))) {
                out.append("_:").append(tag);
                i += 2;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == ':';
    }

    /** Index just past the string literal opening at {@code start}, long or short form. */
    private static int endOfString(String text, int start) {
        char quote = text.charAt(start);
        String triple = new String(new char[]{quote, quote, quote});
        if (text.startsWith(triple, start)) {
            int i = start + 3;
            while (i < text.length()) {
                if (text.charAt(i) == '\\') {
                    i += 2;
                } else if (text.startsWith(triple, i)) {
                    return i + 3;
                } else {
                    i++;
                }
            }
            return text.length();
        }
        int i = start + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote || c == '\n') {
                return i + 1;
            } else {
                i++;
            }
        }
        return text.length();
    }
}
