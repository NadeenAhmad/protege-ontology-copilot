package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CompetencyQuestion;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.MissingImportHandlingStrategy;
import org.semanticweb.owlapi.model.OWLOntologyIRIMapper;
import org.semanticweb.owlapi.model.OWLOntologyLoaderConfiguration;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.util.List;
import java.util.Map;

/**
 * Runs the approved generation method: builds its prompt, and parses the Turtle the
 * model returns.
 *
 * The prompt is assembled from the method's own card - its procedure and output
 * rules are what distinguishes NeOn-GPT from Ontogenia, so they belong in the prompt
 * rather than being flattened into one generic "make me an ontology" instruction.
 *
 * Parsing happens in a private manager, so a syntactically broken generation cannot
 * damage the ontology the user has open.
 */
public final class OntologyGenerator {

    private OntologyGenerator() {
    }

    /**
     * Builds the system prompt for a method.
     *
     * Assembled from the method's own card, because its granularity, reuse stance and
     * validation approach are exactly what distinguish the four - flattening them into
     * one generic "make me an ontology" instruction would make the choice meaningless.
     *
     * <p><b>This is a single-prompt approximation.</b> The published methods are
     * multi-stage pipelines (NeOn-GPT's staged workflow, RIGOR's table-by-table
     * traversal in foreign-key order, OntoExtend's per-CQ retrieval). What runs here
     * is one call shaped by the method's card, which is a useful first draft and not
     * a reimplementation. The UI says so too.
     */
    public static String systemPrompt(Methodology method) {
        StringBuilder out = new StringBuilder();
        out.append("You are an expert ontology engineer working in the style of the ")
           .append(method.name()).append(" method.\n\n");
        out.append(method.name()).append(": ").append(method.oneLiner()).append("\n\n");

        out.append("Characteristics of this method that your output must respect:\n");
        for (String field : new String[]{"Best suited for", "Generation/extension",
                "Generation granularity", "Reuse / ODP support", "Output"}) {
            String value = method.card().get(field);
            if (value != null && !value.isEmpty()) {
                out.append("- ").append(field).append(": ").append(value).append('\n');
            }
        }

        out.append("\nProcedure:\n");
        out.append("1. Identify the key entities and relationships in the supplied material.\n");
        out.append("2. Fix the scope and domain from the stated requirements.\n");
        out.append("3. Decompose each competency question into subject, predicate and object, "
                + "and map those onto ontological constructs.\n");
        out.append("4. Determine subclass relationships using rdfs:subClassOf.\n");
        out.append("5. Add restrictions where justified: owl:someValuesFrom, owl:allValuesFrom, "
                + "owl:hasValue, owl:minCardinality.\n");
        out.append("6. Add owl:equivalentClass and owl:disjointWith where they apply.\n");
        out.append("7. Review for logical consistency and completeness.\n");
        out.append("8. Check that every competency question is answerable from the result.\n");

        out.append("\nSTRICT OUTPUT RULES:\n");
        out.append("- Output ONLY valid Turtle. No prose before or after, no markdown fences.\n");
        out.append("- Declare every prefix you use exactly once, including owl:, rdf:, rdfs:\n");
        out.append("  and xsd:. Declare a prefix for the base IRI too.\n");
        // Spelled out because models otherwise emit a bare `owl:Ontology .`, which is a
        // subject with no predicate and fails the whole parse on line one.
        out.append("- Write the ontology header as a real triple:\n");
        out.append("      <BASE_IRI> a owl:Ontology .\n");
        out.append("  Never write a bare `owl:Ontology .` — that is not a valid triple.\n");
        // Without explicit typing the output parses but contains no classes at all,
        // because an entity asserted only via rdfs:label is not an owl:Class.
        out.append("- TYPE EVERY ENTITY EXPLICITLY. An entity that only has an rdfs:label is\n");
        out.append("  not a class and will be silently ignored:\n");
        out.append("      ex:Thing    a owl:Class .\n");
        out.append("      ex:relates  a owl:ObjectProperty .\n");
        out.append("      ex:value    a owl:DatatypeProperty .\n");
        out.append("- Every class and property carries rdfs:label and rdfs:comment.\n");
        out.append("- Every object property declares rdfs:domain and rdfs:range.\n");
        out.append("- Every IRI you reference is either a declared prefix name or in <angle\n");
        out.append("  brackets>. End every statement with a period.\n");
        out.append("- Do not invent domain facts the supplied material does not support.\n");
        return out.toString();
    }

    public static String userPrompt(CopilotProject project, String baseIri) {
        StringBuilder out = new StringBuilder();
        out.append("Base IRI for new entities: ").append(baseIri).append("\n\n");
        out.append("PROJECT REQUIREMENTS\n")
           .append(project.requirements().toPromptBlock()).append('\n');

        List<CompetencyQuestion> questions = project.competencyQuestions();
        if (!questions.isEmpty()) {
            out.append("COMPETENCY QUESTIONS\n");
            for (int i = 0; i < questions.size(); i++) {
                CompetencyQuestion question = questions.get(i);
                out.append(i + 1).append(". ").append(question.text());
                if (question.inference() == CompetencyQuestion.Inference.REASONING) {
                    out.append("   [needs entailment — axiomatise so a reasoner can answer it]");
                }
                out.append('\n');
            }
            out.append('\n');
        }

        for (InputArtifact artifact : project.inputs()) {
            if (!artifact.hasContent() || artifact.type() == InputType.COMPETENCY_QUESTIONS
                    || artifact.type() == InputType.DESIGN_PATTERNS) {
                continue;
            }
            out.append("--- ").append(artifact.type().label());
            if (!artifact.name().isEmpty()) {
                out.append(" · ").append(artifact.name());
            }
            out.append(" ---\n");
            if (!artifact.userExplanation().trim().isEmpty()) {
                out.append("The engineer says: ").append(artifact.userExplanation().trim())
                   .append('\n');
            }
            out.append(clip(artifact.content(), 10000)).append("\n\n");
        }

        out.append("Produce the ontology now, as Turtle only.");
        return out.toString();
    }

    /**
     * Prompt that asks the model to repair Turtle the OWL API rejected.
     *
     * Worth a round trip rather than making the user start over: small local models
     * routinely get the content roughly right and the syntax wrong (emitting
     * function-call forms like {@code owl:Ontology("X")}, or re-declaring a prefix),
     * and the parser error names the problem precisely enough to fix. Two of the four
     * methods list validation and repair as part of the method, so this belongs here.
     */
    public static String repairSystemPrompt() {
        return "You fix broken Turtle.\n\n"
                + "You are given a Turtle document that the OWL API refused to parse, and the "
                + "parser's error.\n\n"
                + "Rules:\n"
                + "- Return the corrected Turtle and nothing else. No prose, no fences.\n"
                + "- Preserve every class, property and axiom the author intended.\n"
                + "- Do not add new domain content; this is a syntax repair, not a rewrite.\n"
                + "- Declare each prefix exactly once.\n"
                + "- Use real triples: `subject predicate object .` — never function-call\n"
                + "  syntax such as owl:Ontology(\"Name\").\n"
                + "- `a` is rdf:type. `x a rdfs:label \"y\"` is wrong; write\n"
                + "  `x rdfs:label \"y\"` and give the type separately.\n"
                + "- Every literal is quoted; every statement ends with a period.";
    }

    public static String repairUserPrompt(String brokenTurtle, String parserError) {
        if (brokenTurtle == null || brokenTurtle.trim().isEmpty()) {
            throw new IllegalArgumentException("There is no Turtle text to repair.");
        }
        if (brokenTurtle.length() > 52000) {
            throw new IllegalArgumentException("Turtle is too large for a safe single repair "
                    + "request (over 52,000 characters). The plugin will not silently "
                    + "truncate it; use the saved original for manual repair.");
        }
        return "TURTLE-SPECIFIC PARSER ERROR\n" + TurtleParseDiagnostic.summarize(parserError)
                + "\n\nCOMPLETE TURTLE TO FIX\n" + brokenTurtle
                + "\n\nReturn the complete corrected Turtle only.";
    }

    /**
     * NeOn-GPT repair prompt: preserve generated CQ coverage and the requested
     * target namespace during syntax-only repair. Do not rewrite the ontology.
     */
    public static String repairUserPrompt(String brokenTurtle, String parserError,
                                          String expectedNamespace, String generatedCqs) {
        return repairUserPrompt(brokenTurtle, parserError)
                + "\n\nNON-NEGOTIABLE STRUCTURAL PRESERVATION:\n"
                + "- Keep all existing classes, object properties, datatype properties, "
                + "and structural axioms present in the raw Turtle.\n"
                + "- New entity IRIs must use the active Protégé namespace: "
                + expectedNamespace + "\n"
                + "- Do not replace new entity IRIs with http://example.org/ placeholders.\n"
                + "- Preserve the exact IRI of a genuine reused ontology term.\n"
                + "- Preserve coverage of these automatically generated CQs "
                + "without inventing unrelated content:\n"
                + clip(generatedCqs, 3600);
    }

    /** Marker note when the document only parsed after automatic syntax repair. */
    public static final String SYNTAX_REPAIRED =
            "The model's Turtle needed automatic repair before it would parse: missing "
            + "standard @prefix declarations were supplied, a stray \"a\" was removed "
            + "from in front of a property, and/or a missing \"a\" was added in front of a property "
            + "characteristic such as owl:FunctionalProperty. Check the result against what you expected.";

    /** What came back from a generation attempt. */
    public static final class Result {
        private final OWLOntology ontology;
        private final String turtle;
        private final String error;

        private Result(OWLOntology ontology, String turtle, String error) {
            this.ontology = ontology;
            this.turtle = turtle;
            this.error = error;
        }

        public boolean isParsed() {
            return ontology != null;
        }

        /** True when parsing only succeeded after automatic repair. */
        public boolean neededPrefixRepair() {
            return ontology != null && SYNTAX_REPAIRED.equals(error);
        }

        public OWLOntology ontology() {
            return ontology;
        }

        /** The raw Turtle, kept so the user can salvage it when parsing fails. */
        public String turtle() {
            return turtle;
        }

        public String error() {
            return error;
        }
    }

    /** Namespaces we are willing to supply when a model forgets to declare them. */
    private static final Map<String, String> WELL_KNOWN_PREFIXES = wellKnownPrefixes();

    private static Map<String, String> wellKnownPrefixes() {
        Map<String, String> known = new java.util.LinkedHashMap<>();
        known.put("owl", "http://www.w3.org/2002/07/owl#");
        known.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        known.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        known.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        known.put("skos", "http://www.w3.org/2004/02/skos/core#");
        known.put("dc", "http://purl.org/dc/elements/1.1/");
        known.put("dcterms", "http://purl.org/dc/terms/");
        known.put("foaf", "http://xmlns.com/foaf/0.1/");
        return known;
    }

    /**
     * Prepends declarations for standard prefixes the document uses but never declared.
     *
     * Models reliably get the ontology content right and then forget the boilerplate:
     * a document full of correct `a owl:Class` triples fails entirely because `owl:`
     * was never bound. That is a deterministic, safe repair - we only ever supply
     * namespaces for prefixes whose meaning is fixed by standards, never guess one for
     * an unknown prefix.
     *
     * @return the Turtle, with any missing standard declarations prepended
     */
    static String declareMissingPrefixes(String turtle) {
        // Ignore anything inside <IRIs> or "literals" when looking for prefix usage,
        // so a URL's scheme is not mistaken for a prefix.
        String scannable;
        try {
            // Possessive (since 0.9.21): "(?:[^"\\]|\\.)*" recursed once per character, and one long run between
            // quotes in a large draft overflowed the stack (StackOverflowError). Same matches, no recursion per character.
            scannable = turtle
                    .replaceAll("<[^>]*>", " ")
                    .replaceAll("\"\"\"(?s).*?\"\"\"", " ")
                    .replaceAll("\"(?:[^\"\\\\]++|\\\\.)*+\"", " ");
        } catch (StackOverflowError e) {
            return turtle;   // this repair is optional: without it the Turtle is parsed as written
        }

        java.util.Set<String> declared = new java.util.HashSet<>();
        java.util.regex.Matcher declarations = java.util.regex.Pattern
                .compile("@prefix\\s+([A-Za-z][\\w.\\-]*)?\\s*:")
                .matcher(turtle);
        while (declarations.find()) {
            declared.add(declarations.group(1) == null ? "" : declarations.group(1));
        }

        java.util.Set<String> used = new java.util.LinkedHashSet<>();
        java.util.regex.Matcher usages = java.util.regex.Pattern
                .compile("(?<![\\w:/#.-])([A-Za-z][\\w.\\-]*):[A-Za-z_]")
                .matcher(scannable);
        while (usages.find()) {
            used.add(usages.group(1));
        }

        StringBuilder missing = new StringBuilder();
        for (String prefix : used) {
            if (!declared.contains(prefix) && WELL_KNOWN_PREFIXES.containsKey(prefix)) {
                missing.append("@prefix ").append(prefix).append(": <")
                       .append(WELL_KNOWN_PREFIXES.get(prefix)).append("> .\n");
            }
        }
        return missing.length() == 0 ? turtle : missing + turtle;
    }

    /**
     * Properties that models keep writing as {@code X a rdfs:subClassOf Y}.
     *
     * In Turtle {@code a} is {@code rdf:type} and must be followed by a <em>class</em>.
     * Every name here is a property, so {@code a} in front of one is unambiguously
     * wrong - it produces a four-term statement that fails to parse, and there is no
     * reading of it that was ever valid. Both local models tested made this mistake,
     * so it is worth repairing rather than merely rejecting.
     */
    private static final java.util.regex.Pattern TYPE_BEFORE_PROPERTY =
            java.util.regex.Pattern.compile(
                    "(?<=[\\s;,\\[])a\\s+(?=(?:rdfs:(?:subClassOf|subPropertyOf|domain|range"
                    + "|label|comment|seeAlso|isDefinedBy)"
                    + "|owl:(?:equivalentClass|equivalentProperty|disjointWith|inverseOf"
                    + "|onProperty|someValuesFrom|allValuesFrom|hasValue|onClass"
                    + "|minCardinality|maxCardinality|cardinality"
                    + "|minQualifiedCardinality|maxQualifiedCardinality))\\b)");

    /**
     * Removes {@code a} where it precedes a property rather than a class.
     *
     * @return the Turtle, with the bogus type markers stripped
     */
    public static String stripTypeBeforeProperty(String turtle) {
        return TYPE_BEFORE_PROPERTY.matcher(turtle).replaceAll("");
    }

    /** The owl: property characteristics, which are classes: {@code :p a owl:FunctionalProperty}. */
    private static final List<String> CHARACTERISTICS = java.util.Arrays.asList(
            "Functional", "InverseFunctional", "Transitive", "Symmetric", "Asymmetric", "Reflexive", "Irreflexive");

    private static final String OWL_NS = "http://www.w3.org/2002/07/owl#";

    /** A statement that opens with a subject and a characteristic, with nothing in between. */
    private static final java.util.regex.Pattern CHARACTERISTIC_WITHOUT_TYPE = java.util.regex.Pattern.compile(
            "^(\\s*(?:<[^<>\\s]+>|[A-Za-z_][\\w.-]*:[\\w.-]*|:[\\w.-]*)\\s+)(owl:(?:"
            + String.join("|", CHARACTERISTICS) + ")Property)(?=\\s*[.;]\\s*$)");

    /**
     * Since 0.9.22. Adds the {@code a} a model dropped in {@code :p owl:FunctionalProperty .}: a subject and a
     * class with no predicate. The OWL API's Turtle parser accepted it as an annotation with an empty number and
     * then wrote {@code owl:FunctionalProperty .}, which no other Turtle parser reads (the evaluation's NeOn-GPT
     * EnvMicro draft). Only at the start of a statement (the previous line ends a statement with ".").
     */
    static String addTypeBeforeCharacteristic(String turtle) {
        if (!turtle.contains("owl:") || !turtle.contains("Property")) return turtle;
        String[] lines = turtle.split("\n", -1);
        boolean statementStart = true;
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (statementStart) {
                java.util.regex.Matcher m = CHARACTERISTIC_WITHOUT_TYPE.matcher(lines[i]);
                if (m.find()) {
                    lines[i] = m.replaceFirst("$1a $2");
                    changed = true;
                }
            }
            statementStart = trimmed.endsWith(".");
        }
        return changed ? String.join("\n", lines) : turtle;
    }

    /**
     * Since 0.9.22. Where the parser still made an annotation {@code owl:FunctionalProperty p ""} (empty value) out
     * of a characteristic written without {@code a}, it becomes the characteristic axiom when p is an object property
     * (for Functional also a data property); otherwise it is removed. The OWL API writes such an annotation as
     * invalid Turtle.
     *
     * @return how many annotations were repaired or removed
     */
    public static int repairCharacteristicAnnotations(OWLOntology ontology) {
        org.semanticweb.owlapi.model.OWLDataFactory df = ontology.getOWLOntologyManager().getOWLDataFactory();
        List<org.semanticweb.owlapi.model.OWLOntologyChange> changes = new java.util.ArrayList<>();
        int repaired = 0;
        for (org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom ax : StableOntologies.sorted(
                ontology.getAxioms(org.semanticweb.owlapi.model.AxiomType.ANNOTATION_ASSERTION))) {
            String property = ax.getProperty().getIRI().toString();
            if (!property.startsWith(OWL_NS) || !property.endsWith("Property")) continue;
            String kind = property.substring(OWL_NS.length(), property.length() - "Property".length());
            if (!CHARACTERISTICS.contains(kind)) continue;
            if (!(ax.getValue() instanceof org.semanticweb.owlapi.model.OWLLiteral)
                    || !((org.semanticweb.owlapi.model.OWLLiteral) ax.getValue()).getLiteral().isEmpty()
                    || !(ax.getSubject() instanceof IRI)) continue;
            IRI subject = (IRI) ax.getSubject();
            changes.add(new org.semanticweb.owlapi.model.RemoveAxiom(ontology, ax));
            org.semanticweb.owlapi.model.OWLAxiom replacement = null;
            if (ontology.containsObjectPropertyInSignature(subject)) {
                org.semanticweb.owlapi.model.OWLObjectProperty p = df.getOWLObjectProperty(subject);
                switch (kind) {
                    case "Functional": replacement = df.getOWLFunctionalObjectPropertyAxiom(p); break;
                    case "InverseFunctional": replacement = df.getOWLInverseFunctionalObjectPropertyAxiom(p); break;
                    case "Transitive": replacement = df.getOWLTransitiveObjectPropertyAxiom(p); break;
                    case "Symmetric": replacement = df.getOWLSymmetricObjectPropertyAxiom(p); break;
                    case "Asymmetric": replacement = df.getOWLAsymmetricObjectPropertyAxiom(p); break;
                    case "Reflexive": replacement = df.getOWLReflexiveObjectPropertyAxiom(p); break;
                    default: replacement = df.getOWLIrreflexiveObjectPropertyAxiom(p); break;
                }
            } else if ("Functional".equals(kind) && ontology.containsDataPropertyInSignature(subject)) {
                replacement = df.getOWLFunctionalDataPropertyAxiom(df.getOWLDataProperty(subject));
            }
            if (replacement != null) changes.add(new org.semanticweb.owlapi.model.AddAxiom(ontology, replacement));
            repaired++;
        }
        if (!changes.isEmpty()) ontology.getOWLOntologyManager().applyChanges(changes);
        return repaired;
    }

    /**
     * Since 0.9.22: null when the text is strict Turtle, else the complaint (first line). The OWL API's own Turtle
     * parser accepts some text that rdflib and OOPS! reject (e.g. a predicate without an object). This uses rdflib
     * when the plugin's Python has it (Verification tab); otherwise RDF4J's parser through the OWL API, which catches
     * gross errors only (as the OWL API runs it, it also accepts a predicate without an object). Imports are never
     * fetched. Null as well when neither check can run.
     */
    public static String strictTurtleProblem(String turtle) {
        return strictTurtleProblem(turtle, com.example.protege.copilot.verification.RdflibSyntaxValidator.validate(turtle));
    }

    /** Since 0.9.23: the same with RDFLib's result already at hand, so the caller can tell whether it ran. */
    public static String strictTurtleProblem(String turtle,
            com.example.protege.copilot.verification.RdflibSyntaxValidator.Result rdflib) {
        if (rdflib.passed()) return null;
        if (rdflib.status() == com.example.protege.copilot.verification.RdflibSyntaxValidator.Status.INVALID_TURTLE) {
            String detail = String.valueOf(rdflib.detail()).trim();
            int newline = detail.indexOf('\n');
            return "rdflib: " + (newline > 0 ? detail.substring(0, newline) : detail);
        }
        try {
            offlineManager().loadOntologyFromOntologyDocument(new StringDocumentSource(turtle,
                    IRI.create("urn:ontology-copilot:strict-turtle-check"),
                    new org.semanticweb.owlapi.formats.RioTurtleDocumentFormat(), null), OFFLINE_CONFIGURATION);
            return null;
        } catch (org.semanticweb.owlapi.io.UnparsableOntologyException e) {
            if (e.getExceptions().isEmpty()) return null;  // no strict parser in this runtime
            String message = String.valueOf(e.getExceptions().values().iterator().next().getMessage()).trim();
            int newline = message.indexOf('\n');
            return newline > 0 ? message.substring(0, newline) : message;
        } catch (OWLOntologyCreationException | RuntimeException e) {
            return null;  // not a verdict on the syntax
        }
    }

    /**
     * Parses generated Turtle in a private manager without throwing for malformed
     * model output. Like {@link #parse(String)}, but never fetches {@code owl:imports}.
     *
     * Ontogenia's patterns import ODP IRIs and its outputs copy those imports, so a
     * normal load would reach out to ontologydesignpatterns.org for every step - an
     * unreviewed network call, and a failed parse whenever the site is slow or the
     * machine is offline. The import declarations stay in the parsed ontology.
     */
    public static Result parseOffline(String modelOutput) {
        return parse(modelOutput, true);
    }

    /** Loads an OWL document of any syntax without fetching its imports. */
    static OWLOntology loadOffline(String document) throws OWLOntologyCreationException {
        return offlineManager().loadOntologyFromOntologyDocument(
                new StringDocumentSource(document), OFFLINE_CONFIGURATION);
    }

    private static final OWLOntologyLoaderConfiguration OFFLINE_CONFIGURATION =
            new OWLOntologyLoaderConfiguration()
                    .setMissingImportHandlingStrategy(MissingImportHandlingStrategy.SILENT);

    /** A manager whose only IRI mapper sends every import to a document that cannot exist. */
    private static OWLOntologyManager offlineManager() {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        manager.setIRIMappers(java.util.Collections.<OWLOntologyIRIMapper>singleton(
                new UnreachableImports()));
        return manager;
    }

    /**
     * Since 0.9.28: model output is Turtle, so its parse leaves out the OBO-format parser. Without a
     * format the OWL API tries every parser in turn, and when a draft is not valid Turtle the OBO
     * parser logged a warning for nearly every line, which Protégé shows as a "!" in its status bar.
     * Files the user loads (patterns, ontologies to reuse) still get every parser.
     */
    static OWLOntologyManager withoutOboFormatParser(OWLOntologyManager manager) {
        java.util.List<org.semanticweb.owlapi.io.OWLParserFactory> obo = new java.util.ArrayList<>();
        for (org.semanticweb.owlapi.io.OWLParserFactory factory : manager.getOntologyParsers()) {
            if (factory.getClass().getName().endsWith(".OBOFormatOWLAPIParserFactory")) {
                obo.add(factory);
            }
        }
        for (org.semanticweb.owlapi.io.OWLParserFactory factory : obo) {
            manager.getOntologyParsers().remove(factory);
        }
        return manager;
    }

    private static final class UnreachableImports implements OWLOntologyIRIMapper {
        private static final long serialVersionUID = 1L;
        private static final IRI NOWHERE = IRI.create("file:/dev/null/import-not-fetched.owl");

        @Override
        public IRI getDocumentIRI(IRI ontologyIRI) {
            return NOWHERE;
        }
    }

    public static Result parse(String modelOutput) {
        return parse(modelOutput, false);
    }

    private static Result parse(String modelOutput, boolean offline) {
        String turtle = stripFence(modelOutput);
        if (turtle.trim().isEmpty()) {
            return new Result(null, modelOutput, "The model returned nothing usable.");
        }
        String repaired = declareMissingPrefixes(addTypeBeforeCharacteristic(stripTypeBeforeProperty(turtle)));
        boolean autoRepaired = !repaired.equals(turtle);
        turtle = repaired;
        try {
            OWLOntology parsed = offline
                    ? withoutOboFormatParser(offlineManager()).loadOntologyFromOntologyDocument(
                            new StringDocumentSource(turtle), OFFLINE_CONFIGURATION)
                    : withoutOboFormatParser(OWLManager.createOWLOntologyManager())
                            .loadOntologyFromOntologyDocument(new StringDocumentSource(turtle));
            // Since 0.9.20: the OWL API numbers its placeholders with a process-wide counter, and they go into
            // later prompts (Ontogenia sends the draft so far) and into saved drafts.
            StableOntologies.renumberParseErrors(parsed, turtle);
            // Since 0.9.22: blank-node labels (time and counter) as entity names; empty annotations the parser
            // makes from a characteristic written without "a".
            StableOntologies.renameBlankNodeEntities(parsed, turtle);
            if (repairCharacteristicAnnotations(parsed) > 0) autoRepaired = true;
            return new Result(parsed, turtle,
                    autoRepaired ? SYNTAX_REPAIRED : null);
        } catch (OWLOntologyCreationException e) {
            return new Result(null, turtle,
                    "The generated Turtle did not parse:\n\n"
                    + TurtleParseDiagnostic.summarize(e.getMessage()));
        } catch (OutOfMemoryError e) {
            // Not ours to swallow: the JVM is in trouble, not the document.
            throw e;
        } catch (Throwable e) {
            // Deliberately Throwable, not Exception. The OWL API's Turtle lexer signals
            // malformed input by throwing TokenMgrError, which extends Error - so a
            // catch on RuntimeException lets a merely broken document escape as an
            // unhandled error. This method's contract is that it never throws.
            return new Result(null, turtle,
                    "The generated Turtle did not parse:\n\n"
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * The Turtle parser's own complaint, e.g. {@code Encountered " <PN_CHARS> "- "" at line
     * 106, column 1.}, out of the OWL API's report of every parser it tried; otherwise the
     * error's first line.
     */
    public static String turtleProblem(String error) {
        if (error == null) {
            return "";
        }
        for (String line : error.split("\\R")) {
            int at = line.indexOf("turtle.parser.ParseException:");
            if (at >= 0) {
                return line.substring(at + "turtle.parser.ParseException:".length()).trim();
            }
        }
        for (String line : error.split("\\R")) {
            if (!line.trim().isEmpty() && !line.contains("did not parse")) {
                return line.trim();
            }
        }
        return error.trim();
    }

    /** Removes a markdown fence if the model added one despite being told not to. */
    static String stripFence(String output) {
        String trimmed = output == null ? "" : output.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        int firstNewline = trimmed.indexOf('\n');
        if (firstNewline > 0) {
            trimmed = trimmed.substring(firstNewline + 1);
        }
        int closing = trimmed.lastIndexOf("```");
        if (closing >= 0) {
            trimmed = trimmed.substring(0, closing);
        }
        return trimmed.trim();
    }

    /** Short description of what a parsed ontology contains. */
    public static String describe(OWLOntology ontology) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("axioms", ontology.getAxiomCount());
        counts.put("classes", ontology.getClassesInSignature().size());
        counts.put("object properties", ontology.getObjectPropertiesInSignature().size());
        counts.put("data properties", ontology.getDataPropertiesInSignature().size());
        counts.put("individuals", ontology.getIndividualsInSignature().size());
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(entry.getValue()).append(' ').append(entry.getKey());
        }
        return out.toString();
    }

    private static String clip(String text, int limit) {
        return text.length() <= limit
                ? text
                : text.substring(0, limit) + "\n[…truncated]";
    }
}
