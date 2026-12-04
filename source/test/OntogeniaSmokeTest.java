package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.llm.OllamaClient;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProposedChange;
import com.sun.net.httpserver.HttpServer;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Offline checks for the Ontogenia integration. No model is called.
 *
 * Usage: java OntogeniaSmokeTest <fixtures dir> <python reference output dir>
 */
public final class OntogeniaSmokeTest {

    private static int checks;

    public static void main(String[] args) throws Exception {
        Path fixtures = Paths.get(args[0]);
        Path reference = Paths.get(args[1]);
        String csv = read(fixtures.resolve("ontogenia-patterns.csv"));

        procedureIsVerbatim(fixtures);
        patternsCsvIsReadLikePandas(csv, reference);
        missingInputsBlockTheRun(csv);
        promptsMatchThePublishedTemplates(csv, reference);
        stepsFollowTheMode(csv);
        answersAreExtractedMergedAndReviewable();
        realAnswersFromALiveRun(fixtures);
        namespacesAreUnifiedAcrossSteps(fixtures, csv);
        revisedPromptBuildsOneHierarchy(csv);
        horsesRunFromTheField(fixtures);
        importsAreNeverFetched();
        ollamaGetsAContextWindowForLargePrompts(csv);
        recommenderAndOtherConsumers(csv);

        System.out.println("ONTOGENIA SMOKE TEST PASSED (" + checks + " checks)");
    }

    // ------------------------------------------------------------------ inputs

    private static void procedureIsVerbatim(Path fixtures) throws Exception {
        String python = read(fixtures.resolve("ontogenia-procedure.txt")).replace("\r\n", "\n");
        check(OntogeniaGenerator.PROCEDURE.equals(python),
                "PROCEDURE differs from data/procedure.txt as Python reads it");
    }

    private static void patternsCsvIsReadLikePandas(String csv, Path reference) throws Exception {
        List<String> skipped = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        InputArtifact artifact = new InputArtifact(InputType.DESIGN_PATTERNS, "patterns.csv", csv);
        List<OntogeniaGenerator.Pattern> patterns =
                OntogeniaGenerator.readPatterns(artifact, skipped, warnings);

        List<String> expectedNames = Arrays.asList(
                read(reference.resolve("expected-pattern-names.txt")).split("\n"));
        List<String> names = new ArrayList<>();
        for (OntogeniaGenerator.Pattern pattern : patterns) {
            names.add(pattern.name());
        }
        check(names.equals(expectedNames), "pattern names " + names + " != " + expectedNames);
        check(names.size() == 7, "expected 7 usable patterns, got " + names.size());
        check(skipped.size() == 1 && skipped.get(0).contains("Classification"),
                "the empty Classification pattern must be skipped, got " + skipped);
        check(patterns.get(0).owl().contains(
                "rdf:resource=\"http://www.ontologydesignpatterns.org/schemas/cpannotationschema.owl\""),
                "CSV doubled quotes were not unescaped");

        String expectedJson = read(reference.resolve("expected-patterns.json"));
        check(OntogeniaGenerator.patternsJson(patterns).equals(expectedJson),
                "patterns_json differs from Python json.dumps (" + firstDifference(
                        OntogeniaGenerator.patternsJson(patterns), expectedJson) + ")");

        InputArtifact single = new InputArtifact(InputType.DESIGN_PATTERNS, "partof.owl",
                patterns.get(4).owl());
        List<OntogeniaGenerator.Pattern> one =
                OntogeniaGenerator.readPatterns(single, new ArrayList<>(), new ArrayList<>());
        check(one.size() == 1 && one.get(0).name().equals("partof"),
                "a plain OWL input should become one pattern named after the file");
    }

    private static void missingInputsBlockTheRun(String csv) {
        OntogeniaGenerator.Readiness empty = OntogeniaGenerator.check(new CopilotProject());
        check(!empty.ready() && empty.blockers().size() == 2,
                "empty project must report 2 blockers (CQs, patterns), got " + empty.blockers());

        CopilotProject noPatterns = project("As a zoologist I study food webs.",
                "Which animal eats which other animal?", null);
        OntogeniaGenerator.Readiness r = OntogeniaGenerator.check(noPatterns);
        check(!r.ready() && r.blockers().size() == 1
                        && r.blockers().get(0).startsWith("Ontogenia needs at least one design pattern"),
                "missing patterns must be the single blocker, got " + r.blockers());

        noPatterns.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "agentrole.owl", ""));
        check(OntogeniaGenerator.check(noPatterns).blockers().get(0).contains("change its kind"),
                "an 'Ontology to reuse' input should prompt re-kinding it as a pattern");

        String emptyOnly = "Name,Information,Pattern_owl\nClassification,Some info,\n";
        CopilotProject hollow = project("story", "cq?", emptyOnly);
        OntogeniaGenerator.Readiness h = OntogeniaGenerator.check(hollow);
        check(!h.ready() && h.blockers().get(0).startsWith("No usable ontology design pattern"),
                "a CSV with only empty patterns must block, got " + h.blockers());

        // The user story is optional: the brief's description stands in as the scenario.
        CopilotProject noStory = project("", "cq?", csv);
        OntogeniaGenerator.Readiness bare = OntogeniaGenerator.check(noStory);
        check(bare.ready() && bare.scenario().isEmpty() && "none".equals(bare.scenarioSource())
                        && bare.warnings().toString().contains("scenario is empty"),
                "no story and no brief: ready, with an empty scenario and a warning");
        noStory.requirements().setDescription("Wildlife researchers record who eats whom.");
        OntogeniaGenerator.Readiness fromBrief = OntogeniaGenerator.check(noStory);
        check(fromBrief.ready() && "Purpose & scope".equals(fromBrief.scenarioSource())
                        && fromBrief.scenario().equals("Wildlife researchers record who eats whom.")
                        && OntogeniaGenerator.userPrompt(fromBrief,
                                OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,
                                OntogeniaGenerator.plan(fromBrief, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME).get(0), "")
                           .contains("Based on the scenario: 'Wildlife researchers record who eats whom.'"),
                "without a user story the brief's description must fill the scenario slot");
        check("user story".equals(OntogeniaGenerator.check(project("story", "cq?", csv)).scenarioSource()),
                "a user story, when given, is the scenario");

        // 0.9.28: drafts are parsed without the OBO-format parser (its warnings were Protégé's orange "!");
        // every other parser stays, and loaded files (patterns) keep all of them.
        java.util.List<String> all = new java.util.ArrayList<>();
        for (Object f : OWLManager.createOWLOntologyManager().getOntologyParsers()) all.add(f.getClass().getSimpleName());
        java.util.List<String> draft = new java.util.ArrayList<>();
        for (Object f : OntologyGenerator.withoutOboFormatParser(OWLManager.createOWLOntologyManager()).getOntologyParsers()) {
            draft.add(f.getClass().getSimpleName());
        }
        // Parsers of equal priority come in a different order in every new manager, so compare the sets.
        java.util.Set<String> expected = new java.util.TreeSet<>(all);
        expected.remove("OBOFormatOWLAPIParserFactory");
        check(all.contains("OBOFormatOWLAPIParserFactory") && draft.size() == all.size() - 1
                        && new java.util.TreeSet<>(draft).equals(expected),
                "draft parsing drops only the OBO-format parser: " + draft);
        check(OntologyGenerator.parseOffline("@prefix : <http://example.org/x#> .\n"
                        + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n:A a owl:Class .").isParsed()
                        && !OntologyGenerator.parseOffline("this is :not turtle ;; at all").isParsed(),
                "Turtle still parses without the OBO parser, and broken text still fails");

        CopilotProject noCq = project("story", "", csv);
        check(OntogeniaGenerator.check(noCq).blockers().get(0).startsWith("Ontogenia needs at least one competency question"),
                "missing CQs must block");

        OntogeniaGenerator.Readiness ok = OntogeniaGenerator.check(project("story", "cq?", csv));
        check(ok.ready(), "complete inputs must be ready, got " + ok.blockers());
        check(ok.warnings().toString().contains("Classification"),
                "skipped pattern must be reported as a warning");
        check(!ok.warnings().toString().contains("does not parse"),
                "all seven fixture patterns should parse as OWL: " + ok.warnings());

        CopilotProject garbled = project("story", "cq?", null);
        garbled.addInput(new InputArtifact(InputType.DESIGN_PATTERNS, "broken.owl",
                "<rdf:RDF this is not closed"));
        OntogeniaGenerator.Readiness g = OntogeniaGenerator.check(garbled);
        check(g.ready() && g.warnings().toString().contains("does not parse as OWL"),
                "an unparseable pattern is sent as written but must be warned about");
    }

    private static void promptsMatchThePublishedTemplates(String csv, Path reference) throws Exception {
        String scenario = "As a zoologist I want to know which animals eat which, so that I can "
                + "study food webs. Café test.";
        CopilotProject project = project(scenario, "Which animal eats which other animal?", csv);
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "Distribution",
                "Are there [these animals] in [this country]?\nWhich animals are endangered?"));
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project);

        List<OntogeniaGenerator.Step> single =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        String singlePrompt = OntogeniaGenerator.userPrompt(readiness,
                OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME, single.get(0), "ignored in single mode");
        String expectedSingle = read(reference.resolve("expected-single.txt"));
        check(singlePrompt.equals(expectedSingle),
                "single-CQ prompt differs from the template (" + firstDifference(singlePrompt,
                        expectedSingle) + ")");

        List<OntogeniaGenerator.Step> grouped =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.THEMATIC_GROUPS);
        String previous = "@prefix ex: <http://example.org/awo#> .\n"
                + "ex:Animal a <http://www.w3.org/2002/07/owl#Class> .";
        String groupedPrompt = OntogeniaGenerator.userPrompt(readiness,
                OntogeniaGenerator.Mode.THEMATIC_GROUPS, grouped.get(1), previous);
        String expectedGrouped = read(reference.resolve("expected-grouped.txt"));
        check(groupedPrompt.equals(expectedGrouped),
                "grouped prompt differs from the template (" + firstDifference(groupedPrompt,
                        expectedGrouped) + ")");
        check(OntogeniaGenerator.SYSTEM_PROMPT.equals(
                "Follow the given examples and instructions and design the ontology"),
                "system prompt must match the repository code");
    }

    private static void stepsFollowTheMode(String csv) {
        CopilotProject project = project("story", "1. First?\n2. Second?", csv);
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "Habitat", "- Third?"));
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project);
        List<OntogeniaGenerator.Step> single =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        List<OntogeniaGenerator.Step> grouped =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.THEMATIC_GROUPS);
        check(single.size() == 3 && single.get(2).questions().get(0).equals("Third?"),
                "one call per CQ expected, list markers stripped");
        check(grouped.size() == 2 && grouped.get(1).label().equals("Habitat")
                        && grouped.get(0).questions().size() == 2,
                "one call per Competency-questions input expected");
        check(OntogeniaGenerator.userPrompt(readiness, OntogeniaGenerator.Mode.THEMATIC_GROUPS,
                grouped.get(0), "").startsWith("Following the previous output: '' Read the"),
                "first group must carry an empty previous output, as Python's default does");
        check(OntogeniaGenerator.estimateTokensPerCall(readiness,
                OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME) > 15000,
                "seven RDF/XML patterns should make each call large");
    }

    // ------------------------------------------------------------------ output

    private static void answersAreExtractedMergedAndReviewable() throws Exception {
        String prose = "Here is my reasoning: Animal is the subject...\n\n```turtle\n"
                + "@prefix ex: <http://example.org/awo#> .\nex:A a owl:Class .\n```\n"
                + "Confidence: high.";
        check(OntogeniaGenerator.extractTurtle(prose).startsWith("@prefix ex:"),
                "the fenced Turtle block must be extracted from a reasoned answer");
        check(OntogeniaGenerator.extractTurtle("ex:A a owl:Class .").equals("ex:A a owl:Class ."),
                "an unfenced answer must pass through unchanged");

        String relabelled = OntogeniaRun.relabelBlankNodes(
                "_:r1 a owl:Restriction . <http://x.org/_:a> rdfs:comment \"_:b\" . # _:c\n_:r2 ex:p _:r1 .",
                "s2_");
        check(relabelled.equals("_:s2_r1 a owl:Restriction . <http://x.org/_:a> rdfs:comment \"_:b\" . "
                        + "# _:c\n_:s2_r2 ex:p _:s2_r1 ."),
                "blank-node relabelling touched an IRI, literal or comment: " + relabelled);

        CopilotProject project = new CopilotProject();
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "", "Q1?\nQ2?\nQ3?"));
        List<OntogeniaGenerator.Step> steps = OntogeniaGenerator.plan(
                OntogeniaGenerator.check(project), OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);

        OntogeniaRun run = new OntogeniaRun();
        run.accept(steps.get(0), "```ttl\n" + stepTurtle("eats", "Animal", "") + "\n```");
        run.accept(steps.get(1), "Reasoning first.\n```turtle\n"
                + stepTurtle("livesIn", "Habitat", "") + "\n```\nConfidence: 0.8");
        OntogeniaRun.StepOutcome broken = run.accept(steps.get(2), "I cannot do that.");
        check(!broken.parsed() && run.failedSteps() == 1, "a prose-only answer must fail its step");
        check(run.outcomes().get(0).parsed() && run.outcomes().get(1).parsed(),
                "Turtle answers must be recognised as Turtle: " + run.outcomes().get(0).detail());

        OntogeniaRun xmlRun = new OntogeniaRun();
        String rdfXml = "<?xml version=\"1.0\"?>\n<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"\n"
                + "  xmlns:owl=\"http://www.w3.org/2002/07/owl#\">\n"
                + "  <owl:Class rdf:about=\"http://example.org/awo#Plant\"/>\n</rdf:RDF>";
        OntogeniaRun.StepOutcome xml = xmlRun.accept(steps.get(0), rdfXml);
        check(!xml.parsed() && xml.detail().contains("not the Turtle") && !xmlRun.hasParsedSteps(),
                "an RDF/XML answer must be kept out of the Turtle merge: " + xml.detail());

        OntologyGenerator.Result merged = run.merged();
        check(merged.isParsed(), "merged draft must parse: " + merged.error());
        OWLOntology ontology = merged.ontology();
        int restrictions = 0;
        for (OWLSubClassOfAxiom axiom : ontology.getAxioms(AxiomType.SUBCLASS_OF)) {
            if (axiom.getSuperClass().isAnonymous()) {
                restrictions++;
            }
        }
        check(restrictions == 2,
                "both steps' _:r1 restrictions must survive as two axioms, got " + restrictions);

        OWLOntology target = OWLManager.createOWLOntologyManager()
                .createOntology(IRI.create("http://example.org/target"));
        List<ProposedChange> rows = GeneratedProposalBuilder.build(ontology, target);
        check(!rows.isEmpty(), "merged draft must produce Change Preview rows");
        check(!DraftQualityValidator.evaluate(ontology, "", false).blocked(),
                "merged draft should pass structural validation when the namespace is not enforced");
        check(DraftQualityValidator.evaluate(ontology, "http://example.org/target#", false).blocked(),
                "control: the generic namespace check would block an Ontogenia draft");
        String note = OntogeniaRun.namespaceReport(ontology, "http://example.org/target#");
        check(note != null && note.contains("http://example.org/awo# (")
                        && note.contains("from outside your ontology") && !note.contains("model's IRIs"),
                "namespace report must say, in plain words, where entities land: " + note);
        check(OntogeniaRun.namespaceReport(ontology, "http://example.org/awo#") == null,
                "no namespace note when everything is in the active namespace");
    }

    private static String stepTurtle(String property, String range, String imports) {
        return "@prefix ex: <http://example.org/awo#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "<http://example.org/awo> a owl:Ontology" + imports + " .\n"
                + "ex:Animal a owl:Class ; rdfs:label \"Animal\" ;\n"
                + "    rdfs:subClassOf _:r1 .\n"
                + "ex:" + range + " a owl:Class ; rdfs:label \"" + range + "\" .\n"
                + "ex:" + property + " a owl:ObjectProperty ; rdfs:domain ex:Animal ; rdfs:range ex:"
                + range + " ; rdfs:label \"" + property + "\" .\n"
                + "_:r1 a owl:Restriction ; owl:onProperty ex:" + property
                + " ; owl:someValuesFrom ex:" + range + " .\n";
    }

    /** Three answers gpt-4.1-nano gave in a live AWO run. */
    private static void realAnswersFromALiveRun(Path fixtures) throws Exception {
        CopilotProject project = new CopilotProject();
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "", "Q1?\nQ2?\nQ3?"));
        List<OntogeniaGenerator.Step> steps = OntogeniaGenerator.plan(
                OntogeniaGenerator.check(project), OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);

        // Unfenced Turtle followed by "### Final notes" and bullet points (procedure steps 8-9).
        String prose = read(fixtures.resolve("gpt-4.1-nano-answer-trailing-prose.md"));
        check(!OntologyGenerator.parseOffline(OntogeniaGenerator.extractTurtle(prose)).isParsed(),
                "fixture precondition: the raw answer must not parse");
        OntogeniaRun run = new OntogeniaRun();
        OntogeniaRun.StepOutcome salvaged = run.accept(steps.get(0), prose);
        check(salvaged.parsed() && salvaged.detail().contains("4 line(s) of prose"),
                "trailing prose must be cut and the step kept: " + salvaged.detail());
        check(run.cumulativeTurtle().contains(":isEndangered a owl:ObjectProperty")
                        && !run.cumulativeTurtle().contains("The class hierarchy includes"),
                "the Turtle must survive and the notes must not");

        // The model bound ":" to the RDFS namespace, minting rdfs:Animal and friends.
        String rdfs = read(fixtures.resolve("gpt-4.1-nano-answer-rdfs-default-prefix.md"));
        OntogeniaRun.StepOutcome reserved = run.accept(steps.get(1), rdfs);
        check(!reserved.parsed() && reserved.detail().contains("reserved W3C namespace"),
                "an answer minting entities in rdfs: must be left out: " + reserved.detail());

        // owl:unionOf over undeclared classes: the OWL API inserts Error1... placeholders.
        String union = read(fixtures.resolve("gpt-4.1-nano-answer-unreadable-union.md"));
        OntogeniaRun.StepOutcome withPlaceholders = run.accept(steps.get(2), union);
        check(withPlaceholders.parsed(), "placeholders alone must not drop the step");
        OntologyGenerator.Result merged = run.merged();
        check(merged.isParsed(), "merged draft must parse: " + merged.error());
        check(DraftQualityValidator.evaluate(merged.ontology(), "", false).warnings().toString()
                        .contains("could not interpret"),
                "placeholder axioms must be reported");
        OWLOntology target = OWLManager.createOWLOntologyManager()
                .createOntology(IRI.create("http://example.org/target-live"));
        for (ProposedChange row : GeneratedProposalBuilder.build(merged.ontology(), target)) {
            check(!row.formalSyntax().contains("owlapi/error") && !row.summary().contains("Error"),
                    "a placeholder reached Change Preview: " + row.summary());
        }

        // Prose detection itself.
        check(OntogeniaGenerator.withoutTrailingProse(
                ":A\na owl:Class ;\nrdfs:label \"A\" .\n1. The class A is...").equals(
                ":A\na owl:Class ;\nrdfs:label \"A\" ."),
                "unindented continuation lines are Turtle; a numbered note is prose");
        check(OntogeniaGenerator.withoutTrailingProse(
                ":A rdfs:comment \"\"\"Notes:\n- not prose, inside a literal\"\"\" .").contains("not prose"),
                "text inside a long string literal must never be cut");
        check(OntogeniaGenerator.withoutTrailingProse(":A a owl:Class .\nConfidence: high").equals(
                ":A a owl:Class ."), "\"Confidence: high\" is prose, not a prefixed name");
        check(OntogeniaGenerator.extractTurtle("Here is the ontology:\n\n@prefix : <http://x#> .\n:A a :B .")
                .startsWith("@prefix"), "prose before the first prefix must be dropped");
        check(OntologyGenerator.turtleProblem(OntologyGenerator.parseOffline(
                OntogeniaGenerator.extractTurtle(prose)).error()).contains("line 106"),
                "the Turtle parser's line number must be surfaced");
    }

    private static void namespacesAreUnifiedAcrossSteps(Path fixtures, String csv) throws Exception {
        String project = "http://example.org/awo#";
        java.util.Set<String> patternNamespaces =
                OntogeniaGenerator.check(project("story", "cq?", csv)).patternNamespaces();
        String speciesEat = null;
        for (String namespace : patternNamespaces) {
            if (namespace.contains("specieseat")) {
                speciesEat = namespace;
            }
        }
        check(speciesEat != null, "pattern namespaces must include Species Eat: " + patternNamespaces);
        check(!patternNamespaces.contains("http://www.w3.org/2002/07/owl#"),
                "W3C namespaces are not pattern namespaces");

        CopilotProject cqs = new CopilotProject();
        cqs.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "", "A?\nB?\nC?\nD?\nE?\nF?"));
        List<OntogeniaGenerator.Step> steps = OntogeniaGenerator.plan(
                OntogeniaGenerator.check(cqs), OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        String prefixes = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n";
        String zoo = "@prefix : <http://x.org/zoo#> .\n" + prefixes
                + "<http://x.org/zoo> a owl:Ontology .\n"
                + ":Animal a owl:Class .\n:hasName a owl:DatatypeProperty ; rdfs:range xsd:string .\n"
                + ":eats a owl:ObjectProperty ; rdfs:domain :Animal .\n";
        String wild = "@prefix : <http://y.org/wild#> .\n" + prefixes
                + "@prefix se: <" + speciesEat + "> .\n"
                + ":Animal a owl:Class .\n:Plant a owl:Class .\n"
                + ":eats a owl:ObjectProperty ; rdfs:range :Plant .\n"
                + "<http://y.org/wild#Lion> a owl:Class ; rdfs:subClassOf :Animal, se:Species .\n";
        String reuse = "@prefix : <" + speciesEat + "> .\n" + prefixes + ":Species a owl:Class .\n";
        String clash = "@prefix : <http://z.org/other#> .\n" + prefixes
                + ":Animal a owl:Class .\n:hasName a owl:ObjectProperty ; rdfs:range :Animal .\n";

        OntogeniaRun run = new OntogeniaRun(project, patternNamespaces);
        OntogeniaRun.StepOutcome first = run.accept(steps.get(0), zoo);
        OntogeniaRun.StepOutcome second = run.accept(steps.get(1), wild);
        check(first.parsed() && first.detail().contains("namespace http://x.org/zoo# mapped to " + project),
                "first answer's namespace must be mapped: " + first.detail());
        check(second.parsed() && second.detail().contains("http://y.org/wild# mapped"),
                "second answer's namespace must be mapped: " + second.detail());
        OntogeniaRun.StepOutcome kept = run.accept(steps.get(2), reuse);
        check(kept.parsed() && !kept.detail().contains("mapped"),
                "a pattern namespace bound to ':' is reuse and must not be rewritten: " + kept.detail());
        OntogeniaRun.StepOutcome conflict = run.accept(steps.get(3), clash);
        check(!conflict.parsed() && conflict.detail().startsWith("Conflicts with the earlier steps")
                        && conflict.detail().contains("hasName"),
                "a later step redefining hasName as an object property must be left out: "
                        + conflict.detail());

        OWLOntology merged = run.merged().ontology();
        IRI animal = IRI.create(project + "Animal");
        int animals = 0;
        for (org.semanticweb.owlapi.model.OWLClass owlClass : merged.getClassesInSignature()) {
            if (owlClass.getIRI().toString().endsWith("#Animal")) {
                animals++;
            }
        }
        check(animals == 1 && merged.containsClassInSignature(animal),
                "Animal from both answers must be one class in the project namespace, got " + animals);
        org.semanticweb.owlapi.model.OWLObjectProperty eats = merged.getOWLOntologyManager()
                .getOWLDataFactory().getOWLObjectProperty(IRI.create(project + "eats"));
        check(!merged.getObjectPropertyDomainAxioms(eats).isEmpty()
                        && !merged.getObjectPropertyRangeAxioms(eats).isEmpty(),
                "eats must carry the domain from one answer and the range from the other");
        check(merged.containsClassInSignature(IRI.create(speciesEat + "Species")),
                "the reused pattern class must keep its pattern IRI");
        check(merged.containsClassInSignature(IRI.create(project + "Lion")),
                "full IRIs in the answer's own namespace must be mapped too");
        String outsideNote = OntogeniaRun.namespaceReport(merged, project);
        check(outsideNote.contains(speciesEat) && !outsideNote.contains(project + " ("),
                "the namespace note names the pattern namespace, not the user's own: " + outsideNote);

        // The real answer that bound ":" to RDFS is repaired when a project namespace is set ...
        OntogeniaRun live = new OntogeniaRun(project, patternNamespaces);
        OntogeniaRun.StepOutcome rdfs = live.accept(steps.get(0),
                read(fixtures.resolve("gpt-4.1-nano-answer-rdfs-default-prefix.md")));
        check(rdfs.parsed() && rdfs.detail().contains(
                "namespace http://www.w3.org/2000/01/rdf-schema# mapped to " + project),
                "':' bound to RDFS must be rebound to the project namespace: " + rdfs.detail());
        check(live.merged().ontology().containsClassInSignature(animal),
                "rdfs:Animal must become the project's Animal");
        // ... but not when ":" names a real RDFS term, where ":" really meant RDFS.
        String meantRdfs = "@prefix : <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "<http://ex.org/a#Cat> a owl:Class ; :label \"Cat\" .\n";
        check(OntogeniaRun.unifyNamespace(meantRdfs, project, patternNamespaces) == null,
                "':label' means ':' really is RDFS, so it must not be rebound");
        check(OntogeniaRun.unifyNamespace(zoo, "", patternNamespaces) == null,
                "no project namespace means no rewriting");
    }

    /** Horse under Herbivore but Herbivore under nothing: the revised prompt and its final check. */
    private static void revisedPromptBuildsOneHierarchy(String csv) throws Exception {
        CopilotProject project = project("As a zoologist I want to study food webs.",
                "Which animals eat only plants?\nWhich herbivores live in Kenya?", csv);
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project);
        List<OntogeniaGenerator.Step> single =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        List<OntogeniaGenerator.Step> grouped =
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.THEMATIC_GROUPS);

        // The published wording stays reachable, word for word.
        for (OntogeniaGenerator.Mode mode : OntogeniaGenerator.Mode.values()) {
            OntogeniaGenerator.Step step = mode == OntogeniaGenerator.Mode.THEMATIC_GROUPS ? grouped.get(0) : single.get(0);
            check(OntogeniaGenerator.userPrompt(readiness, mode, step, "prev").equals(OntogeniaGenerator.userPrompt(
                    readiness, mode, step, "prev", OntogeniaGenerator.Prompt.PUBLISHED)),
                    "the 4-argument prompt must be the published one (" + mode + ")");
        }
        check(OntogeniaGenerator.PROCEDURE.contains(OntogeniaGenerator.PUBLISHED_STEP_4),
                "the published step 4 must be found to be replaced");
        check(!OntogeniaGenerator.PROCEDURE_REVISED.contains(OntogeniaGenerator.PUBLISHED_STEP_4)
                        && OntogeniaGenerator.PROCEDURE_REVISED.contains("is every A a B?")
                        && OntogeniaGenerator.PROCEDURE_REVISED.contains("If not sure, try to reassess."),
                "revised step 4 must ask \"is every A a B?\" and keep the rest of the procedure");
        check(OntogeniaGenerator.PROCEDURE_REVISED.replace(OntogeniaGenerator.REVISED_STEP_4,
                OntogeniaGenerator.PUBLISHED_STEP_4).equals(OntogeniaGenerator.PROCEDURE),
                "step 4 must be the only change to the procedure");

        // Revised: the previous output reaches one-CQ calls too, with the new guidelines.
        String previous = "ex:Animal a owl:Class .";
        String revised = OntogeniaGenerator.userPrompt(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,
                single.get(1), previous, OntogeniaGenerator.Prompt.REVISED);
        check(revised.startsWith("Following the previous output: '" + previous + "' Read the"),
                "revised one-CQ prompt must carry the ontology so far");
        check(revised.contains("is every A a B?") && revised.contains("must have a superclass")
                        && revised.contains("only so that it fits the domain or range of a property")
                        && revised.contains("AgentRole or ObjectRole") && revised.contains("Classification pattern")
                        && revised.contains("disjoint classes its answer needs"),
                "revised prompt must have the subclass test and the superclass rule");
        check(revised.contains(readiness.patternsJson()) && revised.contains("Which herbivores live in Kenya?"),
                "revised prompt must keep the patterns and its own CQ");
        String first = OntogeniaGenerator.userPrompt(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,
                single.get(0), "", OntogeniaGenerator.Prompt.REVISED);
        check(first.startsWith("Read the following instructions:"),
                "the first revised call on an empty ontology has no previous output");

        String integration = OntogeniaGenerator.integrationPrompt(readiness, "ex:Horse a owl:Class .",
                "<http://ex.org/Animal> \"Animal\"");
        check(integration.contains("Which animals eat only plants?") && integration.contains("Which herbivores live in Kenya?")
                        && integration.contains("ex:Horse a owl:Class .") && integration.contains("<http://ex.org/Animal>")
                        && integration.contains("must have a superclass") && integration.contains("keep the IRIs"),
                "the final check must see every CQ, the draft and the existing ontology");
        check(!OntogeniaGenerator.integrationPrompt(readiness, "x").contains("It extends an existing ontology"),
                "no existing-ontology sentence when there is none");

        // The draft the one-CQ calls produced: Horse under Herbivore, Herbivore under nothing.
        String ns = "http://example.org/awo#";
        OntogeniaRun run = new OntogeniaRun(ns, java.util.Collections.emptySet());
        run.accept(single.get(0), "```turtle\n" + zoo("ex:Herbivore a owl:Class .\n"
                + "ex:Plant a owl:Class .\nex:eats a owl:ObjectProperty ; rdfs:domain ex:Herbivore ; rdfs:range ex:Plant .\n") + "```");
        run.accept(single.get(1), "```turtle\n" + zoo("ex:Horse a owl:Class ; rdfs:subClassOf ex:Herbivore .\n"
                + "ex:Animal a owl:Class .\nex:Country a owl:Class .\n"
                + "ex:livesIn a owl:ObjectProperty ; rdfs:domain ex:Herbivore ; rdfs:range ex:Country .\n") + "```");
        OWLOntology before = run.merged().ontology();
        List<String> roots = OntogeniaContext.topLevelClasses(before, null);
        check(roots.contains("Herbivore") && roots.contains("Animal") && !roots.contains("Horse"),
                "Herbivore and Animal must be reported without a superclass: " + roots);

        String fixed = zoo("ex:Animal a owl:Class .\nex:Plant a owl:Class .\nex:Country a owl:Class .\n"
                + "ex:eats a owl:ObjectProperty ; rdfs:domain ex:Animal ; rdfs:range ex:Plant .\n"
                + "ex:livesIn a owl:ObjectProperty ; rdfs:domain ex:Animal ; rdfs:range ex:Country .\n"
                + "ex:Herbivore a owl:Class ; owl:equivalentClass [ a owl:Class ; owl:intersectionOf ( ex:Animal\n"
                + "    [ a owl:Restriction ; owl:onProperty ex:eats ; owl:allValuesFrom ex:Plant ] ) ] .\n"
                + "ex:Horse a owl:Class ; rdfs:subClassOf ex:Herbivore .\n");
        check(run.acceptIntegration("I checked every CQ.\n```turtle\n" + fixed + "```\nConfidence: high") == null,
                "a parsed final check that keeps every entity must be taken");
        OWLOntology after = run.merged().ontology();
        List<String> rootsAfter = OntogeniaContext.topLevelClasses(after, null);
        check(!rootsAfter.contains("Herbivore") && rootsAfter.contains("Animal"),
                "Herbivore = Animal and eats only Plant places Herbivore under Animal: " + rootsAfter);
        boolean marked = false;
        for (java.util.Map.Entry<org.semanticweb.owlapi.model.OWLAxiom, String> origin : run.origins().entrySet()) {
            if (origin.getKey().isOfType(AxiomType.EQUIVALENT_CLASSES) && origin.getValue().startsWith("Integration:")) marked = true;
        }
        check(marked, "axioms the final check added must say they came from it");
        check(run.cumulativeTurtle().contains("owl:intersectionOf"), "the draft must now be the checked one");

        OntogeniaRun lossy = new OntogeniaRun(ns, java.util.Collections.emptySet());
        lossy.accept(single.get(0), "```turtle\n" + fixed + "```");
        String keptTurtle = lossy.cumulativeTurtle();
        String dropped = lossy.acceptIntegration("```turtle\n" + zoo("ex:Animal a owl:Class .\n") + "```");
        check(dropped != null && dropped.contains("dropped"), "a final check that loses most classes must be refused: " + dropped);
        check(lossy.cumulativeTurtle().equals(keptTurtle), "a refused final check must leave the draft as it was");
        String prose = lossy.acceptIntegration("The ontology looks fine to me.");
        check(prose != null && prose.contains("did not parse"), "a prose-only final check must be refused: " + prose);

        // What the open ontology already has, for the first call.
        check(OntogeniaContext.existingSummary(null).isEmpty()
                        && OntogeniaContext.existingSummary(OWLManager.createOWLOntologyManager().createOntology()).isEmpty(),
                "no context for an empty ontology");
        String summary = OntogeniaContext.existingSummary(after);
        check(summary.startsWith("The ontology being extended already has")
                        && summary.contains("<" + ns + "Horse> subClassOf <" + ns + "Herbivore>")
                        && summary.contains("<" + ns + "eats> object property domain <" + ns + "Animal> range <" + ns + "Plant>"),
                "existing summary must list classes with parents and properties with domain and range:\n" + summary);
        OWLOntology herbivores = OntologyGenerator.parseOffline(zoo(
                "ex:Herbivore a owl:Class ; rdfs:subClassOf ex:Animal .\n")).ontology();
        OWLOntology open = OntologyGenerator.parseOffline(zoo(
                "ex:Animal a owl:Class ; rdfs:subClassOf ex:Organism .\n")).ontology();
        check(OntogeniaContext.topLevelClasses(herbivores, null).equals(java.util.Collections.singletonList("Animal")),
                "on its own, the draft's Animal has no superclass");
        check(OntogeniaContext.topLevelClasses(herbivores, open).isEmpty(),
                "a parent in the open ontology counts, and its own Organism is not listed");
    }

    /**
     * The 3.11 test run (gpt-4o, SpeciesEat, "What do species eat?" / "Are horses carnivore?"):
     * new classes in the pattern's namespace, a changed range, Food above Animal, no disjointness.
     */
    private static void horsesRunFromTheField(Path fixtures) throws Exception {
        String owl = read(fixtures.resolve("specieseat-pattern.owl"));
        String ns = "http://www.ontologydesignpatterns.org/cp/owl/fsdas/specieseat.owl#";
        String mine = "http://example.org/animals#";

        // The guidelines name patterns, never domain examples that could steer a test domain.
        for (String text : new String[]{OntogeniaGenerator.ONTOLOGY_ELEMENTS_REVISED,
                OntogeniaGenerator.PROCEDURE_REVISED.replace(OntogeniaGenerator.PROCEDURE, "")}) {
            check(!text.matches("(?s).*\\b(Herbivore|Animal|Plant|Horse|Food)\\b.*"),
                    "no domain examples in the revised guidelines");
        }

        CopilotProject project = new CopilotProject();
        project.requirements().setTitle("animals");
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "",
                "What do species eat?\nAre horses carnivore?"));
        project.addInput(new InputArtifact(InputType.DESIGN_PATTERNS, "SpeciesEat", owl));
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project);
        check(readiness.scenario().equals("An ontology about animals.") && readiness.scenarioSource().equals("project title"),
                "no user story and no description: the title is the scenario: " + readiness.scenario());
        boolean said = false;
        for (String w : readiness.warnings()) said |= w.contains("only \"An ontology about animals.\"");
        check(said, "and the warning says the scenario is only the title");
        check(readiness.patternEntities().contains(ns + "feedsUpon") && readiness.patternEntities().contains(ns + "AquaticSpecies")
                        && !readiness.patternEntities().contains(ns + "Horse"),
                "the pattern's own classes and properties are known");
        String integration = OntogeniaGenerator.integrationPrompt(readiness, "x", "",
                java.util.Arrays.asList("first finding.", "second finding."));
        check(integration.contains("A check of the draft found: '1. first finding. 2. second finding.'. Fix each")
                        && !integration.contains("Herbivore"),
                "the final call gets the local findings, and no domain example");

        // Names the pattern does not define leave its namespace; its own stay.
        List<OntogeniaGenerator.Step> steps = OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        OntogeniaRun run = new OntogeniaRun(mine, readiness.patternNamespaces(), readiness.patternEntities());
        OntogeniaRun.StepOutcome outcome = run.accept(steps.get(1), read(fixtures.resolve("gpt-4o-ontogenia-horses-step2.md")));
        check(outcome.parsed() && outcome.detail().contains("moved from a pattern's namespace"),
                "the step parses and says what moved: " + outcome.detail());
        OWLOntology draft = run.merged().ontology();
        java.util.Set<String> iris = new java.util.HashSet<>();
        for (org.semanticweb.owlapi.model.OWLEntity e : draft.getSignature()) iris.add(e.getIRI().toString());
        check(iris.contains(mine + "Horse") && iris.contains(mine + "Food") && iris.contains(mine + "Species")
                        && !iris.contains(ns + "Horse") && !iris.contains(ns + "Food"),
                "Horse, Food, Species are the project's classes now");
        check(iris.contains(ns + "feedsUpon") && iris.contains(ns + "isFoodOf") && !iris.contains(mine + "feedsUpon"),
                "the pattern's own properties keep the pattern's IRIs");
        check(run.cumulativeTurtle().contains("?x :feedsUpon :Animal."), "strings are not rewritten");
        OntogeniaRun legacy = new OntogeniaRun(mine, readiness.patternNamespaces());
        legacy.accept(steps.get(1), read(fixtures.resolve("gpt-4o-ontogenia-horses-step2.md")));
        check(legacy.cumulativeTurtle().contains(":Horse a owl:Class"), "control: without the pattern's names nothing moves");

        String turtle = "@prefix p: <" + ns + "> .\n@prefix : <" + ns + "> .\n"
                + "# :Comment stays\n:Horse a <" + ns + "Food> ; p:feedsUpon p:Plant.\n"
                + "_:b1 :isFoodOf :Horse . <" + ns + "feedsUpon> rdfs:label \"p:Horse and :Horse\"@en .\n"
                + "p:Plant rdfs:comment '''multi :Food\nline''' .";
        OntogeniaRun.Moved moved = OntogeniaRun.moveNewEntities(turtle, mine, readiness.patternNamespaces(),
                readiness.patternEntities());
        check(moved != null && moved.names.equals(java.util.Arrays.asList("Horse", "Food", "Plant")),
                "moved, in order of use: " + (moved == null ? null : moved.names));
        check(moved.turtle.contains("<" + mine + "Horse> a <" + mine + "Food> ; p:feedsUpon <" + mine + "Plant>.")
                        && moved.turtle.contains("_:b1 :isFoodOf <" + mine + "Horse>")
                        && moved.turtle.contains("<" + ns + "feedsUpon> rdfs:label \"p:Horse and :Horse\"@en")
                        && moved.turtle.contains("# :Comment stays") && moved.turtle.contains("'''multi :Food\nline'''")
                        && moved.turtle.contains("@prefix p: <" + ns + "> ."),
                "prefixed names and IRIs move; the statement's dot, blank nodes, strings, comments and prefixes stay:\n"
                        + moved.turtle);
        check(OntogeniaRun.moveNewEntities(turtle, ns, readiness.patternNamespaces(), readiness.patternEntities()) == null,
                "a project in the pattern's own namespace moves nothing");

        // An answer that copies the pattern's annotations without its prefix line still parses.
        String undeclared = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "<" + ns.substring(0, ns.length() - 1) + "> a owl:Ontology ;\n"
                + "    cpannotationschema:hasIntent \"Species eat species.\" .\n:Horse a owl:Class .\n";
        OntogeniaRun bare = new OntogeniaRun(mine, readiness.patternNamespaces(), readiness.patternEntities());
        check(!bare.accept(steps.get(0), undeclared).parsed(), "control: an undeclared prefix does not parse");
        OntogeniaRun helped = new OntogeniaRun(mine, readiness.patternNamespaces(), readiness.patternEntities());
        helped.usePrefixesOf(readiness.patterns());
        OntogeniaRun.StepOutcome rescued = helped.accept(steps.get(0), undeclared);
        check(rescued.parsed() && rescued.detail().contains("prefix the answer used without declaring it"),
                "with the pattern's prefixes it parses, and says so: " + rescued.detail());
        check(helped.withPatternPrefixes("@prefix cpannotationschema: <x#> .\n:a cpannotationschema:b 1 .")
                        .startsWith("@prefix cpannotationschema: <x#>"),
                "a prefix the answer declares itself is left as it is");

        // The local checks, on the draft the final call returned.
        OWLOntology last = OntologyGenerator.parseOffline(OntogeniaGenerator.extractTurtle(
                read(fixtures.resolve("gpt-4o-ontogenia-horses-final.md")))).ontology();
        List<OntogeniaChecks.Finding> found = OntogeniaChecks.check(last, null, readiness.patterns(),
                java.util.Arrays.asList("What do species eat?", "Are horses carnivore?"));
        List<String> review = OntogeniaChecks.texts(found, true);
        List<String> all = OntogeniaChecks.texts(found, false);
        String joined = String.join("\n", all);
        check(joined.contains("The draft gives the pattern SpeciesEat's properties other domains or ranges: ")
                        && joined.contains("feedsUpon range AquaticSpecies → Food")
                        && joined.contains("feedsUpon domain AquaticSpecies → Species"),
                "the changed domains and ranges of the pattern's properties are found, in one finding:\n" + joined);
        check(!joined.contains("Check whether Species names a role"),
                "subclasses defined by a property (Carnivore, Herbivore, Omnivore) are not taken for a misplaced kind");
        check(joined.contains("'Are horses carnivore?' can be answered yes or no, but the draft has no disjoint classes"),
                "the yes-or-no CQ without disjointness is found");
        check(joined.contains("Omnivore is defined with \"feedsUpon some Food\", which is feedsUpon's own range"),
                "a definition met by anything that feeds at all is found");
        check(joined.contains("Herbivore is defined with \"feedsUpon only Plant\" alone"),
                "an only-restriction without some is found");
        check(joined.contains("Check whether Food names a role") && joined.contains("Animal, Plant sit only under it"),   // sorted since 0.9.20
                "Food above Plant and Animal is questioned:\n" + joined);
        check(joined.contains("2 classes have no superclass: ") && joined.contains("Species") && joined.contains("Food;"),
                "the classes with no superclass are named:\n" + joined);
        check(review.size() == all.size() - 2 && !String.join(" ", review).contains("names a role")
                        && !String.join(" ", review).contains("no superclass"),
                "the role question and the classes without a superclass go to the final call only (the review "
                        + "has its own superclass warning); the certain findings are review warnings too");
        OWLOntology fine = OntologyGenerator.parseOffline(zoo("ex:A a owl:Class .\nex:B a owl:Class ; rdfs:subClassOf ex:A .\n"))
                .ontology();
        check(OntogeniaChecks.check(fine, null, readiness.patterns(), java.util.Arrays.asList("Which B?")).isEmpty(),
                "a plain draft gives no findings");
    }

    private static String zoo(String body) {
        return "@prefix ex: <http://example.org/awo#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n" + body;
    }

    private static void importsAreNeverFetched() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String importIri = "http://127.0.0.1:" + server.getAddress().getPort() + "/agentrole.owl";
            String turtle = stepTurtle("eats", "Animal", " ; owl:imports <" + importIri + ">");

            OntologyGenerator.Result offline = OntologyGenerator.parseOffline(turtle);
            check(offline.isParsed(), "offline parse failed: " + offline.error());
            check(requests.get() == 0, "parseOffline fetched an import");

            CopilotProject project = new CopilotProject();
            project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "", "Q?"));
            OntogeniaRun run = new OntogeniaRun();
            run.accept(OntogeniaGenerator.plan(OntogeniaGenerator.check(project),
                    OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME).get(0), turtle);
            check(run.merged().isParsed() && requests.get() == 0, "merging fetched an import");
            check(run.declaredImports().contains(importIri), "declared import must be reported");

            OntologyGenerator.parse(turtle);
            check(requests.get() > 0,
                    "control: the ordinary parser should have fetched the import, or this test "
                    + "proves nothing");
        } finally {
            server.stop(0);
        }
    }

    // ------------------------------------------------------------------ others

    private static void ollamaGetsAContextWindowForLargePrompts(String csv) {
        check(OllamaClient.contextWindowFor("sys", "short prompt", 2000) == 0,
                "small prompts must keep Ollama's default context");
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project("story", "cq?", csv));
        String prompt = OntogeniaGenerator.userPrompt(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,
                OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME).get(0), "");
        int window = OllamaClient.contextWindowFor(OntogeniaGenerator.SYSTEM_PROMPT, prompt, 4096);
        check(window >= (prompt.length() / 3 + 4096) && Integer.bitCount(window) == 1,
                "context window " + window + " too small for a " + prompt.length() + "-char prompt");
        String body = new OllamaClient(new LlmSettings())
                .previewRequestBody(OntogeniaGenerator.SYSTEM_PROMPT, prompt);
        check(body.contains("\"num_ctx\":" + OllamaClient.contextWindowFor(
                OntogeniaGenerator.SYSTEM_PROMPT, prompt, new LlmSettings().maxOutputTokens())),
                "Ollama request body must carry num_ctx");
        // The integrated NeOn reliability default reserves 8,192 output tokens.
        // A short input still needs a larger-than-default context to fit that answer.
        LlmSettings integrated = new LlmSettings();
        int tinyWindow = OllamaClient.contextWindowFor("s", "u", integrated.maxOutputTokens());
        check(tinyWindow == 16384,
                "8,192 output tokens plus safety margin need a 16,384-token Ollama context");
        check(new OllamaClient(integrated).previewRequestBody("s", "u")
                        .contains("\"num_ctx\":" + tinyWindow),
                "small requests must preserve the integrated output budget");
        LlmSettings compact = new LlmSettings();
        compact.setMaxOutputTokens(2000);
        check(!new OllamaClient(compact).previewRequestBody("s", "u").contains("num_ctx"),
                "a genuinely small request should retain Ollama's default context");
    }

    private static void recommenderAndOtherConsumers(String csv) {
        CopilotProject ready = project("As a zoologist I study food webs.", "Which animal eats which?", csv);
        check("Ontogenia".equals(MethodRecommender.recommendedMethodName(ready)),
                "story + CQs + patterns should recommend Ontogenia, got "
                        + MethodRecommender.recommendedMethodName(ready));
        check(MethodRecommender.recommend(ready).contains("| Ontology design patterns | yes |"),
                "recommendation must list design patterns as supplied");

        CopilotProject briefOnly = new CopilotProject();
        briefOnly.requirements().setDomain("wildlife");
        check(Methodology.NEON_GPT.name().equals(MethodRecommender.recommendedMethodName(briefOnly)),
                "v0.9.11: a bare brief recommends NeOn-GPT");

        // Methodology and reuse preferences from the brief.
        CopilotProject neon = new CopilotProject();
        neon.requirements().setDomain("marine biology");
        neon.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.NEON);
        String neonRecommendation = MethodRecommender.recommend(neon);
        check(Methodology.NEON_GPT.name().equals(MethodRecommender.recommendedMethodName(neon))
                        && neonRecommendation.contains("# Recommended now: NeOn-GPT")
                        && neonRecommendation.contains("**Available in this build.**")
                        && neonRecommendation.contains("you chose the NeOn methodology, which it follows"),
                "choosing NeOn should recommend the executable NeOn-GPT workflow");
        check(MethodRecommender.preferences(briefOnly, Methodology.NEON_GPT).isEmpty(),
                "no preference unless one is chosen");
        ready.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.EXTREME_DESIGN);
        check(MethodRecommender.preferences(ready, Methodology.ONTOGENIA).size() == 1
                        && MethodRecommender.preferences(ready, Methodology.ONTOEXTEND).size() == 1
                        && MethodRecommender.preferences(ready, Methodology.NEON_GPT).isEmpty(),
                "eXtreme Design favours Ontogenia and OntoExtend only");
        ready.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.UNSPECIFIED);
        ready.requirements().setReusePolicy(com.example.protege.copilot.model.ProjectRequirements.ReusePolicy.REUSE_PATTERNS);
        check(MethodRecommender.preferences(ready, Methodology.ONTOGENIA).size() == 1
                        && MethodRecommender.preferences(ready, Methodology.ONTOEXTEND).isEmpty(),
                "pattern reuse favours Ontogenia only");
        check(MethodRecommender.recommend(ready).contains("reuse ontology design patterns"),
                "the reason must appear in the recommendation");
        ready.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.EXTREME_DESIGN);
        check(MethodRecommender.preferences(ready, Methodology.ONTOGENIA).size() == 2
                        && ready.requirements().toPromptBlock().contains("Methodology: eXtreme Design")
                        && !ready.requirements().toPromptBlock().contains("Prompting technique"),
                "eXtreme Design and pattern reuse both count; there is no prompting-technique field");
        CopilotProject reuse = new CopilotProject();
        reuse.requirements().setReusePolicy(
                com.example.protege.copilot.model.ProjectRequirements.ReusePolicy.REUSE_PREFERRED);
        check(MethodRecommender.preferences(reuse, Methodology.ONTOEXTEND).size() == 1,
                "a reuse-preferring policy favours OntoExtend");
        check(Methodology.RIGOR.optionalInputs().contains(Methodology.Signal.DOMAIN_DOCUMENT)
                        && !Methodology.RIGOR.optionalInputs().contains(Methodology.Signal.COMPETENCY_QUESTIONS)
                        && Methodology.NEON_GPT.optionalInputs().contains(Methodology.Signal.USER_STORIES)
                        && !Methodology.NEON_GPT.optionalInputs().contains(Methodology.Signal.COMPETENCY_QUESTIONS),
                "RIGOR uses schema context and NeOn-GPT generates rather than imports its CQs");

        check(!LlmAnalyst.extractionUserPrompt(ready).contains("<?xml"),
                "design-pattern OWL must not be pasted into the analysis prompt");
        HeuristicExtractor.extract(ready);
        for (com.example.protege.copilot.model.CandidateConcept concept : ready.extraction().concepts()) {
            check(!concept.label().toLowerCase(java.util.Locale.ROOT).contains("rdf"),
                    "local rules mined pattern XML: " + concept.label());
        }
        check(new InputArtifact(InputType.DESIGN_PATTERNS, "p", csv).sizeLabel().endsWith(" KB"),
                "pattern inputs are sized in KB");
    }

    // ----------------------------------------------------------------- helpers

    private static CopilotProject project(String story, String cqs, String patternsCsv) {
        CopilotProject project = new CopilotProject();
        if (story != null && !story.isEmpty()) {
            project.addInput(new InputArtifact(InputType.USER_STORIES, "Story", story));
        }
        if (cqs != null && !cqs.isEmpty()) {
            project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "Diet", cqs));
        }
        if (patternsCsv != null) {
            project.addInput(new InputArtifact(InputType.DESIGN_PATTERNS, "patterns.csv", patternsCsv));
        }
        project.syncCompetencyQuestionsFromInputs();
        return project;
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String firstDifference(String actual, String expected) {
        int n = Math.min(actual.length(), expected.length());
        for (int i = 0; i < n; i++) {
            if (actual.charAt(i) != expected.charAt(i)) {
                int from = Math.max(0, i - 30);
                return "at " + i + ": got …" + actual.substring(from, Math.min(actual.length(), i + 30))
                        + "… expected …" + expected.substring(from, Math.min(expected.length(), i + 30)) + "…";
            }
        }
        return "lengths " + actual.length() + " vs " + expected.length();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
