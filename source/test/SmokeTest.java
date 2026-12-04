import com.example.protege.copilot.analysis.*;
import com.example.protege.copilot.llm.*;
import com.example.protege.copilot.model.*;
import com.example.protege.copilot.ui.CopilotWorkspace;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.util.List;

/** Exercises the plugin's logic and builds the whole UI tree with no Protege running. */
public class SmokeTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        testJson();
        testRedaction();
        testEndpoints();
        testCqClassifier();
        testCqParsing();
        testHeuristicExtractor();
        testSchemaExtraction();
        testMethodRecommender();
        testInputCounts();
        testOntologyEntityLoader();
        testOntologyGenerator();
        testStripFence();
        testLlmResponseParsing();
        testProviders();
        testRequestBodies();
        testHttpClientClassResolves();
        testUiConstructsWithNoOntology();

        System.out.println();
        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ checks

    static void check(String name, boolean condition) {
        if (condition) { passed++; System.out.println("  ok   " + name); }
        else { failed++; System.out.println("  FAIL " + name); }
    }

    static void section(String name) { System.out.println("\n== " + name + " =="); }

    // ------------------------------------------------------------------- tests

    static void testJson() {
        section("Json");
        Object parsed = Json.parse("{\"a\":[1,2,{\"b\":\"c\\u00e9\\n\"}],\"d\":true,\"e\":null}");
        check("nested dig", "cé\n".equals(Json.digString(parsed, "a", 2, "b")));
        check("bool", Boolean.TRUE.equals(Json.dig(parsed, "d")));
        check("null", Json.dig(parsed, "e") == null);
        check("missing key is null", Json.dig(parsed, "zzz") == null);
        check("index out of range", Json.dig(parsed, "a", 99) == null);
        String round = Json.quote("he said \"hi\"\n\ttab\\slash");
        Object back = Json.parse("{\"k\":" + round + "}");
        check("quote round-trips", "he said \"hi\"\n\ttab\\slash".equals(Json.digString(back, "k")));
        boolean threw = false;
        try { Json.parse("{bad}"); } catch (IllegalArgumentException e) { threw = true; }
        check("malformed rejected", threw);
    }

    static void testRedaction() {
        section("Redaction");
        String scrubbed = Redaction.scrub("error with sk-abc123def456ghi789jkl and more");
        check("openai key scrubbed", !scrubbed.contains("abc123def456"));
        check("bearer scrubbed",
                !Redaction.scrub("Authorization: Bearer abcdefghijklmnop").contains("abcdefghijklmnop"));
        check("json api_key scrubbed",
                !Redaction.scrub("{\"api_key\": \"supersecretvalue123\"}").contains("supersecretvalue123"));
        check("plain text untouched", "hello world".equals(Redaction.scrub("hello world")));
        check("fingerprint hides middle",
                Redaction.fingerprint("sk-abcdefghijklmnopqrstuv".toCharArray()).contains("…"));
        check("short secret not partially shown",
                !Redaction.fingerprint("short".toCharArray()).contains("sho"));
    }

    static void testEndpoints() {
        section("Endpoints");
        check("https ok", Endpoints.validate("https://api.openai.com/v1/chat/completions", true) == null);
        check("http+loopback ok", Endpoints.validate("http://127.0.0.1:11434/api/chat", false) == null);
        check("http+localhost ok", Endpoints.validate("http://localhost:11434/api/chat", false) == null);
        check("http+remote+secret REFUSED",
                Endpoints.validate("http://evil.example.com/v1", true) != null);
        check("http+remote+no-secret REFUSED",
                Endpoints.validate("http://evil.example.com/v1", false) != null);
        check("ftp refused", Endpoints.validate("ftp://x.com/a", false) != null);
        check("garbage refused", Endpoints.validate("not a url", false) != null);
        check("loopback detected", Endpoints.isLoopback("http://127.0.0.1:11434"));
        check("remote not loopback", !Endpoints.isLoopback("https://api.openai.com"));
    }

    static void testCqClassifier() {
        section("CqClassifier");
        CompetencyQuestion reasoning = new CompetencyQuestion("Which pizzas are not vegetarian?");
        CqClassifier.classify(reasoning);
        check("negation -> reasoning",
                reasoning.inference() == CompetencyQuestion.Inference.REASONING);

        CompetencyQuestion retrieval = new CompetencyQuestion("How many orders were placed in June?");
        CqClassifier.classify(retrieval);
        check("count -> retrieval",
                retrieval.inference() == CompetencyQuestion.Inference.RETRIEVAL);
        check("count -> verified", retrieval.role() == CompetencyQuestion.Role.VERIFIED);

        CompetencyQuestion scoping = new CompetencyQuestion(
                "What information should the ontology cover about suppliers?");
        CqClassifier.classify(scoping);
        check("should-cover -> scoping", scoping.role() == CompetencyQuestion.Role.SCOPING);

        CompetencyQuestion sub = new CompetencyQuestion("Is every espresso a kind of coffee?");
        CqClassifier.classify(sub);
        check("subsumption -> reasoning",
                sub.inference() == CompetencyQuestion.Inference.REASONING);
        check("rationale populated", !sub.rationale().isEmpty());
        check("marked as heuristic", "heuristic".equals(sub.classifiedBy()));

        // Regression: substring matching used to make "many" hit the "any" cue and
        // "small" hit "all", labelling plain lookups as needing a reasoner.
        CompetencyQuestion many = new CompetencyQuestion("How many loaves are there?");
        CqClassifier.classify(many);
        check("'many' does not trigger the 'any' cue",
                many.inference() == CompetencyQuestion.Inference.RETRIEVAL);
        CompetencyQuestion small = new CompetencyQuestion("Which bakeries are small?");
        CqClassifier.classify(small);
        check("'small' does not trigger the 'all' cue",
                small.inference() == CompetencyQuestion.Inference.RETRIEVAL);
        CompetencyQuestion note = new CompetencyQuestion("Who is the notary for this contract?");
        CqClassifier.classify(note);
        check("'notary' does not trigger the 'not' cue",
                note.inference() == CompetencyQuestion.Inference.RETRIEVAL);
    }

    static void testCqParsing() {
        section("CQ list parsing");
        CopilotProject project = new CopilotProject();
        InputArtifact cqs = new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs.txt",
                "1. What is a recipe?\n"
                + "- Which ingredients are vegetarian?\n"
                + "CQ3) How long does proving take?\n"
                + "\n"
                + "   \n"
                + "* Who wrote this recipe?");
        project.addInput(cqs);
        project.syncCompetencyQuestionsFromInputs();
        List<CompetencyQuestion> questions = project.competencyQuestions();
        check("4 questions parsed", questions.size() == 4);
        check("numeric marker stripped", questions.get(0).text().equals("What is a recipe?"));
        check("dash marker stripped",
                questions.get(1).text().equals("Which ingredients are vegetarian?"));
        check("CQ-prefix stripped", questions.get(2).text().equals("How long does proving take?"));
        check("asterisk marker stripped", questions.get(3).text().equals("Who wrote this recipe?"));

        // Classification must survive a re-sync.
        CqClassifier.classify(questions.get(0));
        project.syncCompetencyQuestionsFromInputs();
        check("classification preserved across re-sync",
                project.competencyQuestions().get(0).isClassified());
    }

    static void testHeuristicExtractor() {
        section("HeuristicExtractor (prose)");
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("artisan bread baking");
        InputArtifact doc = new InputArtifact(InputType.DOMAIN_DOCUMENT, "notes.txt",
                "A sourdough starter contains flour and water. "
                + "The baker feeds the starter every day. "
                + "Every loaf must prove for at least four hours. "
                + "A sourdough starter produces carbon dioxide.");
        doc.setUserExplanation("Background notes from my own kitchen.");
        project.addInput(doc);
        HeuristicExtractor.extract(project);
        ExtractionResult result = project.extraction();
        check("found concepts", !result.concepts().isEmpty());
        check("found a relationship", !result.relationships().isEmpty());
        check("constraint sentence captured",
                result.domainNotes().stream().anyMatch(n -> n.detail().contains("at least four hours")));
        check("user explanation retained",
                result.domainNotes().stream().anyMatch(n -> n.detail().contains("own kitchen")));
        check("producedBy set", "heuristic".equals(result.producedBy()));
        check("domain seeded a concept",
                result.concepts().stream().anyMatch(c -> c.label().toLowerCase().contains("bread")
                        || c.label().toLowerCase().contains("baking")));
    }

    static void testSchemaExtraction() {
        section("HeuristicExtractor (schema)");
        CopilotProject project = new CopilotProject();
        InputArtifact schema = new InputArtifact(InputType.DB_SCHEMA, "schema.sql",
                "CREATE TABLE customers (id INT PRIMARY KEY, name TEXT);\n"
                + "CREATE TABLE orders (id INT PRIMARY KEY, customer_id INT REFERENCES customers(id));\n");
        project.addInput(schema);
        HeuristicExtractor.extract(project);
        ExtractionResult result = project.extraction();
        check("customer concept (singularised)",
                result.concepts().stream().anyMatch(c -> c.label().equalsIgnoreCase("Customer")));
        check("order concept (singularised)",
                result.concepts().stream().anyMatch(c -> c.label().equalsIgnoreCase("Order")));
        check("FK became a relationship",
                result.relationships().stream().anyMatch(r ->
                        r.subject().equalsIgnoreCase("Order") && r.object().equalsIgnoreCase("Customer")));
        check("FK caveat noted",
                result.domainNotes().stream().anyMatch(n -> n.heading().contains("Foreign keys")));
    }

    static void testMethodRecommender() {
        section("MethodRecommender (4 cards, requirement groups, Markdown)");

        check("four methodologies registered", Methodology.all().size() == 4);

        // Selection follows each card's required inputs, including "A and (B or C)".
        check("domain info only -> NeOn-GPT", "NeOn-GPT".equals(pick(proj("marine biology"))));
        check("schema only -> RIGOR-Lite", "RIGOR-Lite".equals(pick(proj(null, InputType.DB_SCHEMA))));
        check("ontology + CQs -> OntoExtend", "OntoExtend".equals(
                pick(proj(null, InputType.ONTOLOGY_FRAGMENT, InputType.COMPETENCY_QUESTIONS))));
        check("ontology + domain info -> OntoExtend", "OntoExtend".equals(
                pick(proj("marine biology", InputType.ONTOLOGY_FRAGMENT))));
        check("CQs + domain info -> Ontogenia", "Ontogenia".equals(
                pick(proj("marine biology", InputType.COMPETENCY_QUESTIONS))));

        // Partial requirements must NOT yield a recommendation.
        check("ontology alone is not enough", pick(proj(null, InputType.ONTOLOGY_FRAGMENT)) == null);
        check("CQs alone are not enough", pick(proj(null, InputType.COMPETENCY_QUESTIONS)) == null);
        check("nothing at all", pick(proj(null)) == null);

        // A specialised method beats a general one when both are runnable.
        check("schema + domain info -> RIGOR-Lite over NeOn-GPT",
                "RIGOR-Lite".equals(pick(proj("marine biology", InputType.DB_SCHEMA))));

        check("requirement description spells out the alternatives",
                Methodology.ONTOEXTEND.describeRequirements().contains(" or ")
                && Methodology.ONTOEXTEND.describeRequirements().contains("plus"));
        check("Ontogenia requires CQs and design patterns; the user story is optional",
                Methodology.ONTOGENIA.requirementGroups().size() == 2
                && Methodology.ONTOGENIA.optionalInputs().contains(Methodology.Signal.USER_STORIES));

        CopilotProject ready = proj("artisan bread baking", InputType.COMPETENCY_QUESTIONS);
        String md = MethodRecommender.recommend(ready);
        check("nothing-runnable banner absent when runnable",
                !md.startsWith("# Not enough input yet"));
        check("emits a markdown table", md.contains("| Field | Ontogenia |"));
        check("comparison table states each method's needs",
                md.contains("| Method | Needs | Can you run it? |"));
        check("cites the paper", md.contains("Lippolis") && md.contains("ESWC 2024"));

        // Approval: recommended is only a suggestion until the user accepts it.
        check("starts unapproved", ready.approvedMethod().isEmpty());
        check("report says so", md.contains("Not yet approved"));
        ready.setApprovedMethod("Ontogenia");
        check("approval is recorded", "Ontogenia".equals(ready.approvedMethod()));
        check("report reflects approval",
                MethodRecommender.recommend(ready).contains("**Approved:** Ontogenia"));
        ready.setApprovedMethod("RIGOR-Lite");
        check("overriding the recommendation is flagged",
                MethodRecommender.recommend(ready)
                        .contains("you chose this over the recommendation"));

        String none = MethodRecommender.recommend(proj(null));
        check("nothing supplied -> says so", none.startsWith("# Not enough input yet"));
        check("still lists every card", none.contains("NeOn-GPT") && none.contains("RIGOR")
                && none.contains("OntoExtend") && none.contains("Ontogenia"));
    }

    static String pick(CopilotProject project) {
        return MethodRecommender.recommendedMethodName(project);
    }

    static CopilotProject proj(String domain, InputType... types) {
        CopilotProject p = new CopilotProject();
        if (domain != null) {
            p.requirements().setDomain(domain);
        }
        for (InputType type : types) {
            p.addInput(new InputArtifact(type, "x", type == InputType.DB_SCHEMA
                    ? "CREATE TABLE a (id INT);" : "Which loaves contain rye flour?"));
        }
        p.syncCompetencyQuestionsFromInputs();
        for (CompetencyQuestion q : p.competencyQuestions()) {
            CqClassifier.classify(q);
        }
        return p;
    }

    static void testInputCounts() {
        section("Input counts (questions, not words)");
        InputArtifact cqs = new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cq.txt",
                "1. Which loaves contain rye?\n- How many hours?\n\n  \n* Who baked it?");
        check("counts questions not words", cqs.lineItemCount() == 3);
        check("label says questions", cqs.sizeLabel().equals("3 questions"));
        check("summary shows the count", cqs.summary().contains("3 questions"));
        check("singular reads correctly",
                new InputArtifact(InputType.COMPETENCY_QUESTIONS, "x", "Only one?")
                        .sizeLabel().equals("1 question"));
        check("empty CQ input says zero",
                new InputArtifact(InputType.COMPETENCY_QUESTIONS, "x", "").sizeLabel()
                        .equals("0 questions"));
        check("documents still counted in words",
                new InputArtifact(InputType.DOMAIN_DOCUMENT, "d", "one two three")
                        .sizeLabel().equals("3 words"));
        // The count and the parse must agree, or the tab label lies.
        CopilotProject project = new CopilotProject();
        project.addInput(cqs);
        project.syncCompetencyQuestionsFromInputs();
        check("count matches parsed questions",
                project.competencyQuestions().size() == cqs.lineItemCount());
    }

    static void testOntologyEntityLoader() throws Exception {
        section("Loading existing entities");
        var manager = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager();
        var factory = manager.getOWLDataFactory();
        var ontology = manager.createOntology(
                org.semanticweb.owlapi.model.IRI.create("http://example.org/bakery"));
        var loaf = factory.getOWLClass(
                org.semanticweb.owlapi.model.IRI.create("http://example.org/bakery#Loaf"));
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(loaf));
        manager.addAxiom(ontology, factory.getOWLAnnotationAssertionAxiom(
                factory.getRDFSLabel(), loaf.getIRI(), factory.getOWLLiteral("Loaf")));
        var bakes = factory.getOWLObjectProperty(
                org.semanticweb.owlapi.model.IRI.create("http://example.org/bakery#bakes"));
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(bakes));
        manager.addAxiom(ontology, factory.getOWLObjectPropertyRangeAxiom(bakes, loaf));

        ExtractionResult result = new ExtractionResult();
        OntologyEntityLoader.load(ontology, factory, result);
        check("class loaded", result.concepts().size() == 1);
        check("label used", result.concepts().get(0).label().equals("Loaf"));
        check("IRI retained so rename can target it",
                result.concepts().get(0).isExisting());
        check("property loaded", result.relationships().size() == 1);
        check("range resolved to a label",
                result.relationships().get(0).object().equals("Loaf"));

        CandidateConcept concept = result.concepts().get(0);
        check("not renamed yet", !concept.isRenamed());
        concept.setLabel("Bread");
        check("rename detected", concept.isRenamed());
        check("original kept for comparison", concept.originalLabel().equals("Loaf"));
    }

    static void testOntologyGenerator() {
        section("Ontology generation parsing");
        String turtle = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "@prefix ex: <http://example.org/b#> .\n"
                + "ex: a owl:Ontology .\n"
                + "ex:Loaf a owl:Class ; rdfs:label \"Loaf\" .\n";
        var ok = OntologyGenerator.parse(turtle);
        check("valid turtle parses", ok.isParsed());
        check("describes what it contains",
                OntologyGenerator.describe(ok.ontology()).contains("classes"));

        var fenced = OntologyGenerator.parse("```turtle\n" + turtle + "```");
        check("markdown fence tolerated", fenced.isParsed());

        var broken = OntologyGenerator.parse("this is not turtle at all {{{");
        check("broken turtle reports an error", !broken.isParsed());
        check("raw text kept for salvage", broken.turtle().contains("not turtle"));
        check("error is descriptive", broken.error() != null && !broken.error().isEmpty());

        var empty = OntologyGenerator.parse("   ");
        check("empty reply handled", !empty.isParsed());

        // Exactly what qwen2.5:7b-instruct produced: correct triples and explicit
        // typing, but only the local prefix declared. owl:/rdfs: were never bound.
        String missingPrefixes =
                "@prefix ex: <http://example.org/bakery#> .\n"
                + "ex:Ontology a owl:Ontology .\n"
                + "ex:Flour a owl:Class ; rdfs:label \"Flour\" ;\n"
                + "    rdfs:comment \"Flour used in baking.\" .\n"
                + "ex:contains a owl:ObjectProperty ; rdfs:label \"contains\" ;\n"
                + "    rdfs:domain ex:Flour ; rdfs:range ex:Flour .\n";
        var repaired = OntologyGenerator.parse(missingPrefixes);
        check("missing standard prefixes are supplied", repaired.isParsed());
        check("repair is reported, not silent", repaired.neededPrefixRepair());
        check("the classes actually survive",
                repaired.ontology().getClassesInSignature().size() == 1);
        check("the object property survives",
                repaired.ontology().getObjectPropertiesInSignature().size() == 1);

        // `a` must be followed by a class. Both local models tested wrote it in front
        // of properties, producing four-term statements that cannot parse.
        String typeBeforeProperty =
                "@prefix ex: <http://example.org/b#> .\n"
                + "ex:O a owl:Ontology .\n"
                + "ex:Flour a owl:Class ; rdfs:label \"Flour\" .\n"
                + "ex:Rye a owl:Class ; rdfs:label \"Rye\" .\n"
                + "ex:Rye a rdfs:subClassOf ex:Flour .\n";
        var fixedType = OntologyGenerator.parse(typeBeforeProperty);
        check("stray 'a' before a property is removed", fixedType.isParsed());
        check("the subclass axiom survives the repair",
                fixedType.ontology().getAxiomCount() > 4);
        check("repair is reported", fixedType.neededPrefixRepair());

        // A legitimate `a owl:Class` must be left alone.
        check("genuine type assertions are untouched",
                OntologyGenerator.stripTypeBeforeProperty("ex:X a owl:Class .")
                        .equals("ex:X a owl:Class ."));
        check("only the listed properties are affected",
                OntologyGenerator.stripTypeBeforeProperty("ex:X a ex:Whatever .")
                        .equals("ex:X a ex:Whatever ."));

        // We must never invent a namespace for a prefix we do not know.
        var unknown = OntologyGenerator.parse(
                "@prefix ex: <http://example.org/b#> .\nex:A a wibble:Thing .\n");
        check("unknown prefixes are not invented", !unknown.isParsed());

        // A URL inside angle brackets must not be mistaken for a prefix usage.
        String noRepairNeeded =
                "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "<http://example.org/x> a owl:Ontology .\n";
        var untouched = OntologyGenerator.parse(noRepairNeeded);
        check("well-formed input is left alone",
                untouched.isParsed() && !untouched.neededPrefixRepair());

        // The OWL API lexer signals malformed input with TokenMgrError, an Error -
        // a catch on RuntimeException would let it escape as an unhandled crash.
        var lexicalError = OntologyGenerator.parse(
                "@prefix ex: <http://example.org/b#> .\nex:A rdfs:label \"unterminated");
        check("lexer Errors are caught, not thrown", !lexicalError.isParsed());
        check("lexer error is described",
                lexicalError.error() != null && lexicalError.error().contains("did not parse"));

        // Repair round trip: prompts must carry both the error and the broken text.
        String repairSys = OntologyGenerator.repairSystemPrompt();
        check("repair prompt forbids prose", repairSys.contains("nothing else"));
        check("repair prompt warns off function-call syntax",
                repairSys.contains("owl:Ontology"));
        check("repair prompt explains the 'a' keyword", repairSys.contains("rdf:type"));
        check("repair prompt forbids new content",
                repairSys.contains("not a rewrite"));
        String repairUsr = OntologyGenerator.repairUserPrompt(
                "owl:Ontology(\"X\") .", "Could not parse ontology");
        check("repair prompt includes the parser error",
                repairUsr.contains("Could not parse ontology"));
        check("repair prompt includes the broken turtle",
                repairUsr.contains("owl:Ontology"));

        // Prompts must differ per method, or approving one would be meaningless.
        String ontogenia = OntologyGenerator.systemPrompt(Methodology.ONTOGENIA);
        String rigor = OntologyGenerator.systemPrompt(Methodology.RIGOR);
        check("prompts are method-specific", !ontogenia.equals(rigor));
        check("prompt names the method", ontogenia.contains("Ontogenia"));
        check("prompt carries the card's stance", ontogenia.contains("ODP"));
        check("prompt demands turtle only", rigor.contains("ONLY valid Turtle"));

        // Both of these were learned from a real generation failure, so they are
        // pinned: a bare `owl:Ontology .` broke the parse on line one, and entities
        // declared with only an rdfs:label produced an ontology with zero classes.
        check("prompt shows the ontology header as a real triple",
                rigor.contains("a owl:Ontology ."));
        check("prompt forbids a bare owl:Ontology",
                rigor.contains("Never write a bare"));
        check("prompt demands explicit typing",
                rigor.contains("TYPE EVERY ENTITY EXPLICITLY"));
        check("prompt gives the owl:Class example", rigor.contains("a owl:Class ."));
        check("prompt gives the ObjectProperty example",
                rigor.contains("a owl:ObjectProperty ."));
    }

    static void testStripFence() {
        section("LlmAnalyst fence handling");
        CopilotProject project = new CopilotProject();
        ExtractionResult result = new ExtractionResult();
        LlmAnalyst.applyExtraction("```json\n{\"summary\":\"s\",\"concepts\":[{\"label\":\"Loaf\"}]}\n```",
                result, "test-model");
        check("markdown fence stripped", result.concepts().size() == 1);
        ExtractionResult r2 = new ExtractionResult();
        LlmAnalyst.applyExtraction("Sure! Here you go: {\"summary\":\"s\",\"concepts\":[{\"label\":\"X\"}]} Hope that helps!",
                r2, "test-model");
        check("preamble/postamble tolerated", r2.concepts().size() == 1);

        // Regression: a real 7B model appended a literal backslash-n after the
        // closing brace, which a first-brace/last-brace trim left in place.
        ExtractionResult r3 = new ExtractionResult();
        LlmAnalyst.applyExtraction("{\"summary\":\"s\",\"concepts\":[{\"label\":\"Y\"}]}\\n",
                r3, "test-model");
        check("trailing literal backslash-n tolerated", r3.concepts().size() == 1);

        ExtractionResult r4 = new ExtractionResult();
        LlmAnalyst.applyExtraction(
                "{\"summary\":\"s\",\"concepts\":[{\"label\":\"Z\"}]}\nNote: {\"extra\":1}",
                r4, "test-model");
        check("second JSON object after the first is ignored", r4.concepts().size() == 1);

        ExtractionResult r5 = new ExtractionResult();
        LlmAnalyst.applyExtraction(
                "{\"summary\":\"has a } brace and a \\\" quote\",\"concepts\":[{\"label\":\"W\"}]}",
                r5, "test-model");
        check("brace inside a string does not end the object early",
                r5.concepts().size() == 1 && r5.summary().contains("brace"));
    }

    static void testLlmResponseParsing() {
        section("LlmAnalyst response parsing");
        CopilotProject project = new CopilotProject();
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "c",
                "Which loaves are sourdough?\nWhat should we cover?"));
        project.syncCompetencyQuestionsFromInputs();
        List<CompetencyQuestion> questions = project.competencyQuestions();
        int applied = LlmAnalyst.applyClassification(
                "{\"classifications\":["
                + "{\"index\":0,\"inference\":\"reasoning\",\"role\":\"verified\",\"confidence\":\"high\",\"rationale\":\"needs subsumption\"},"
                + "{\"index\":1,\"inference\":\"retrieval\",\"role\":\"scoping\",\"confidence\":\"low\",\"rationale\":\"scope question\"}"
                + "]}", questions, "test-model");
        check("both applied", applied == 2);
        check("reasoning parsed",
                questions.get(0).inference() == CompetencyQuestion.Inference.REASONING);
        check("verified parsed", questions.get(0).role() == CompetencyQuestion.Role.VERIFIED);
        check("low confidence flagged", questions.get(1).isLowConfidence());
        check("model recorded", "test-model".equals(questions.get(0).classifiedBy()));

        // Out-of-range and malformed entries must be skipped, not crash.
        int partial = LlmAnalyst.applyClassification(
                "{\"classifications\":[{\"index\":99,\"inference\":\"retrieval\",\"role\":\"verified\"},"
                + "{\"nope\":1}]}", questions, "test-model");
        check("bad indices skipped safely", partial == 0);

        // Regression: a real 7B model put "scoping" in the inference field. Rather
        // than leaving the axis unclassified, local rules fill it and flag the row.
        CopilotProject axisProject = new CopilotProject();
        axisProject.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "c",
                "How many loaves are there?"));
        axisProject.syncCompetencyQuestionsFromInputs();
        List<CompetencyQuestion> axisQuestions = axisProject.competencyQuestions();
        LlmAnalyst.applyClassification(
                "{\"classifications\":[{\"index\":0,\"inference\":\"scoping\",\"role\":\"scoping\"}]}",
                axisQuestions, "test-model");
        check("axis confusion falls back to local rules, not Unclassified",
                axisQuestions.get(0).inference() == CompetencyQuestion.Inference.RETRIEVAL);
        check("patched row flagged for review", axisQuestions.get(0).isLowConfidence());
        check("patched row credits both sources",
                axisQuestions.get(0).classifiedBy().contains("local rules"));

        ExtractionResult extraction = new ExtractionResult();
        LlmAnalyst.applyExtraction("{\"summary\":\"About bread.\","
                + "\"concepts\":[{\"label\":\"Sourdough\",\"note\":\"n\",\"evidence\":\"e\"},{\"label\":\"\"}],"
                + "\"relationships\":[{\"subject\":\"Baker\",\"predicate\":\"feeds\",\"object\":\"Starter\"},{\"subject\":\"\"}],"
                + "\"domainNotes\":[{\"heading\":\"h\",\"detail\":\"d\",\"evidence\":\"ev\"}]}",
                extraction, "test-model");
        check("concepts parsed, blanks dropped", extraction.concepts().size() == 1);
        check("relationships parsed, blanks dropped", extraction.relationships().size() == 1);
        check("notes parsed", extraction.domainNotes().size() == 1);
        check("evidence folded into note",
                extraction.domainNotes().get(0).detail().contains("ev"));
        check("summary kept", extraction.summary().contains("About bread"));
    }

    static void testProviders() {
        section("Providers");
        check("five providers", LlmProvider.values().length == 5);
        check("Claude and Gemini need keys", LlmProvider.ANTHROPIC.requiresApiKey()
                && LlmProvider.GEMINI.requiresApiKey());
        check("OpenRouter is OpenAI-compatible", LlmProvider.OPENROUTER.isOpenAiCompatible());
        check("Ollama is not", !LlmProvider.OLLAMA.isOpenAiCompatible());
        check("OpenRouter needs a key", LlmProvider.OPENROUTER.requiresApiKey());
        check("OpenRouter uses its own env var",
                "OPENROUTER_API_KEY".equals(LlmProvider.OPENROUTER.envVarName()));
        check("OpenRouter keychain account is separate from OpenAI's",
                !LlmProvider.OPENROUTER.keychainAccount()
                        .equals(LlmProvider.OPENAI.keychainAccount()));
        check("OpenRouter endpoint is https",
                LlmProvider.OPENROUTER.defaultEndpoint().startsWith("https://"));
        check("OpenRouter publishes a catalogue",
                ModelCatalog.isSupported(LlmProvider.OPENROUTER));
        check("Ollama publishes a catalogue", ModelCatalog.isSupported(LlmProvider.OLLAMA));
        check("OpenAI does not", !ModelCatalog.isSupported(LlmProvider.OPENAI));

        LlmSettings s = new LlmSettings();
        s.setProvider(LlmProvider.OPENROUTER);
        check("switching provider resets endpoint",
                s.endpoint().contains("openrouter.ai"));
        check("OpenRouter endpoint passes the secret-carrying guard",
                Endpoints.validate(s.endpoint(), true) == null);
    }

    static void testRequestBodies() {
        section("Request bodies");
        LlmSettings settings = new LlmSettings();
        settings.setProvider(LlmProvider.OPENAI);
        settings.setModel("gpt-4o");
        OpenAiClient openai = new OpenAiClient(settings, new SecretStore());
        String body = openai.previewRequestBody("sys", "usr");
        Object parsed = Json.parse(body);
        check("openai body is valid json", parsed != null);
        check("openai model set", "gpt-4o".equals(Json.digString(parsed, "model")));
        check("openai system message", "sys".equals(Json.digString(parsed, "messages", 0, "content")));
        check("no key in body", !body.toLowerCase().contains("authorization"));

        LlmSettings local = new LlmSettings();
        local.setProvider(LlmProvider.OLLAMA);
        local.setModel("llama3.1");
        String ollamaBody = new OllamaClient(local).previewRequestBody("sys", "usr");
        Object ollamaParsed = Json.parse(ollamaBody);
        check("ollama body is valid json", ollamaParsed != null);
        check("ollama stream disabled", Boolean.FALSE.equals(Json.dig(ollamaParsed, "stream")));
        check("ollama defaults to loopback", local.isLocalEndpoint());

        // Content with quotes/newlines must survive encoding.
        String tricky = openai.previewRequestBody("a\"b", "c\nd\\e");
        check("tricky content encodes",
                "c\nd\\e".equals(Json.digString(Json.parse(tricky), "messages", 1, "content")));
    }

    static void testHttpClientClassResolves() {
        section("java.net.http availability");
        try {
            Class<?> c = Class.forName("java.net.http.HttpClient");
            check("HttpClient class loads", c != null);
        } catch (ClassNotFoundException e) {
            check("HttpClient class loads", false);
        }
    }

    static void testUiConstructsWithNoOntology() throws Exception {
        section("UI construction with NO ontology and NO model manager");
        final Exception[] error = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                // Both OWL handles null: exactly the "no ontology open" case.
                CopilotWorkspace tabs = new CopilotWorkspace(
                        new CopilotProject(), new LlmService(), null, null);
                JFrame frame = new JFrame("smoke");
                frame.getContentPane().add(tabs);
                frame.pack();   // forces a full layout pass over every tab
                frame.dispose();
            } catch (Exception e) {
                error[0] = e;
            } catch (Error e) {
                error[0] = new Exception(e);
            }
        });
        if (error[0] != null) {
            error[0].printStackTrace();
        }
        check("Phase 1 workspace constructs and lays out with null OWL handles", error[0] == null);
    }
}
