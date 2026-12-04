package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.ChangeExplainer;
import com.example.protege.copilot.analysis.DirectEditPlanner;
import com.example.protege.copilot.analysis.DirectEditProposalBuilder;
import com.example.protege.copilot.analysis.GeneratedProposalBuilder;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.OntogeniaGenerator;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.analysis.OntogeniaRun;
import com.example.protege.copilot.analysis.SelectionDependencies;
import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import com.example.protege.copilot.verification.Owl2DlProfileVerifier;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JComboBox;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * v0.9.3 review screen: Apply is on screen in a 640×300 view and enabled for methods
 * without verification; Verification is NeOn-GPT only; unticking a declaration keeps
 * the selection OWL 2 DL-valid; the Explanation context carries levels, similar
 * entities and the Ontogenia step a change came from. Headless; no model is called.
 */
public final class ReviewApplyExplainSmoke {
    private static int passed;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        String fixture = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        conversationalEdits();
        patternCatalogue();
        patternRecommender();
        labelsAndComments();
        patternReuse();
        activityLog();
        com.example.protege.copilot.model.CopilotProject briefProject = new com.example.protege.copilot.model.CopilotProject();
        briefProject.requirements().setDomain("Wildlife");
        String brief = com.example.protege.copilot.analysis.MethodRecommender.brief(briefProject);
        check(!brief.contains("\n## ") && brief.contains("Method details"), "the recommendation page is brief");
        check(com.example.protege.copilot.analysis.MethodRecommender.recommend(briefProject).contains("## All method profiles"),
                "the full report is still there for the details window");
        selectionStaysValid(fixture);
        explainerContext(fixture);
        SwingUtilities.invokeAndWait(() -> {
            try {
                reviewScreen(fixture);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        // Since 0.9.26, off the event thread: they wait for background checks to finish.
        applyUndo026(fixture);
        hermitFallback026();
        smallModelNote026();
        windows027(fixture);
        phase2027();
        problemDraft027(fixture);
        propertyLabels027();
        oops028();
        oopsRepair028();
        oopsRepairAfterApply029();
        draftFix028();
        rdflibNote029();
        reasonerAfterApply029();
        wording029();
        declareMissing029();
        markAndWorking029();
        modelSetup030();
        methodChoiceText030();
        ontogeniaInputsRoom030();
        directRunKeepsGoing031();
        ownRequestCancel031();
        startOverSaves031();
        inputsAndNames031();
        chat032();
        layoutRepair032();
        whatYouHave033();
        languageRedAndWindows033();
        recommendation034();
        board035();
        thing036();
        move037();
        scroll038();
        checks028();
        step4028();
        System.out.println("REVIEW / APPLY / EXPLANATION: " + passed + " assertions passed");
        System.exit(0);
    }

    /** Pattern suggestions for the CQs: keyword match as in eXtreme Design, and the LLM's answer read back. */
    private static void patternRecommender() throws Exception {
        com.example.protege.copilot.analysis.PatternCatalogue catalogue =
                com.example.protege.copilot.analysis.PatternCatalogue.bundled();
        List<String> org = java.util.Arrays.asList("Which role does a person play in an organization?",
                "Who is working for which company?", "When did a person join the organization?");
        List<com.example.protege.copilot.analysis.PatternRecommender.Suggestion> found =
                com.example.protege.copilot.analysis.PatternRecommender.byKeywords(catalogue, org, 8);
        List<String> names = new java.util.ArrayList<>();
        for (com.example.protege.copilot.analysis.PatternRecommender.Suggestion f : found) names.add(f.entry().folder());
        check(names.contains("AgentRole") && names.contains("Time_indexed_person_role") && names.contains("ActingFor"),
                "roles in organisations suggest AgentRole, Time_indexed_person_role, ActingFor: " + names);
        check(names.size() <= 8, "at most the asked number of suggestions");
        com.example.protege.copilot.analysis.PatternRecommender.Suggestion actingFor = found.get(names.indexOf("ActingFor"));
        check(actingFor.cqs().contains(2) && actingFor.why().contains("company") && actingFor.why().contains("working"),
                "a suggestion says which CQs and which of their words it matched: " + actingFor.cqs() + " " + actingFor.why());
        List<com.example.protege.copilot.analysis.PatternRecommender.Suggestion> events =
                com.example.protege.copilot.analysis.PatternRecommender.byKeywords(catalogue, java.util.Arrays.asList(
                        "Which events happened in a certain place?", "Who participated in the event?"), 8);
        List<String> eventNames = new java.util.ArrayList<>();
        for (com.example.protege.copilot.analysis.PatternRecommender.Suggestion f : events) eventNames.add(f.entry().folder());
        check(eventNames.contains("EventCore") && eventNames.contains("Participation"),
                "events and participants suggest EventCore and Participation (participated ~ participation): " + eventNames);
        check(com.example.protege.copilot.analysis.PatternRecommender.byKeywords(catalogue,
                java.util.Collections.emptyList(), 8).isEmpty(), "no CQs, no suggestions");
        check(com.example.protege.copilot.analysis.PatternRecommender.byKeywords(catalogue,
                java.util.Arrays.asList("Which zzqqxx is there?", "What is it?"), 8).isEmpty(),
                "question words alone suggest nothing");

        String prompt = com.example.protege.copilot.analysis.PatternRecommender.llmPrompt(catalogue, org, "A HR story.");
        check(prompt.startsWith("Scenario: 'A HR story.'") && prompt.contains("1. Which role does a person play")
                        && prompt.contains("3. When did a person join"), "the LLM sees the scenario and the numbered CQs");
        boolean everyPattern = true;
        for (com.example.protege.copilot.analysis.PatternCatalogue.Entry e : catalogue.entries()) {
            everyPattern &= prompt.contains("\n" + e.folder());
        }
        check(everyPattern && prompt.contains("AgentRole: To represent agents and the roles they play."),
                "the LLM sees every pattern's name and intent");
        check(prompt.contains("Answer with JSON only") && prompt.contains("at most 8"), "the LLM is asked for a short JSON list");

        String answer = "Here you go:\n```json\n[{\"pattern\": \"agentrole\", \"cqs\": [1, 3], \"why\": \"Persons play roles.\"},"
                + " {\"pattern\": \"NotAPattern\", \"cqs\": [2], \"why\": \"made up\"},"
                + " {\"pattern\": \"AgentRole\", \"cqs\": [1], \"why\": \"again\"},"
                + " {\"pattern\": \"ActingFor\", \"cqs\": [2], \"why\": \"Working for a company.\"}]\n```";
        List<com.example.protege.copilot.analysis.PatternRecommender.Suggestion> picked =
                com.example.protege.copilot.analysis.PatternRecommender.fromLlmAnswer(catalogue, answer, 8);
        check(picked.size() == 2 && picked.get(0).entry().folder().equals("AgentRole")
                        && picked.get(1).entry().folder().equals("ActingFor"),
                "the model's picks in its order; unknown names and repeats dropped; names matched ignoring case");
        check(picked.get(0).cqs().equals(java.util.Arrays.asList(1, 3)) && picked.get(0).why().equals("Persons play roles."),
                "the model's CQ numbers and reason are kept");
        check(com.example.protege.copilot.analysis.PatternRecommender.fromLlmAnswer(catalogue, "[]", 8).isEmpty(),
                "an empty list means no pattern fits");
        boolean refused = false;
        try {
            com.example.protege.copilot.analysis.PatternRecommender.fromLlmAnswer(catalogue, "I would use AgentRole.", 8);
        } catch (IllegalArgumentException e) {
            refused = e.getMessage().contains("JSON");
        }
        check(refused, "a prose answer is reported, not guessed at");
    }

    /** The bundled ODPA catalogue: loads, searches, and checks downloads by git blob SHA-1. */
    private static void patternCatalogue() throws Exception {
        com.example.protege.copilot.analysis.PatternCatalogue catalogue =
                com.example.protege.copilot.analysis.PatternCatalogue.bundled();
        check(catalogue.entries().size() >= 130, "130+ usable patterns: " + catalogue.entries().size());
        check(catalogue.commit().matches("[0-9a-f]{40}"), "pinned to a commit");
        List<com.example.protege.copilot.analysis.PatternCatalogue.Entry> roles = catalogue.search("role");
        check(!roles.isEmpty() && roles.get(0).folder().toLowerCase().contains("role"),
                "a name match comes first: " + (roles.isEmpty() ? "none" : roles.get(0).folder()));
        boolean agentRole = false;
        for (com.example.protege.copilot.analysis.PatternCatalogue.Entry e : roles) agentRole |= e.folder().equals("AgentRole");
        check(agentRole, "AgentRole found by 'role'");
        check(catalogue.search("zzqqxx").isEmpty(), "no match, no results");
        check(catalogue.search("").size() == catalogue.entries().size(), "empty query lists all");
        for (com.example.protege.copilot.analysis.PatternCatalogue.Entry e : catalogue.entries()) {
            check(e.path().matches("[^/]+/[^/]+\\.(owl|ttl|rdf|OWL)") , "a pattern file per entry: " + e.path());
        }
        check(!catalogue.isLive() && catalogue.date().equals("2026-09-09"), "the bundled copy says what it is");
        // A page from the repository, as the live catalogue reads it.
        Method entryFor = com.example.protege.copilot.analysis.PatternCatalogue.class.getDeclaredMethod(
                "entryFor", String.class, List.class, String.class);
        entryFor.setAccessible(true);
        String page = "|  Name: |  agent role |\n|  Intent: |  To represent agents and the roles they play. |\n"
                + "|  Domains: | [Management](../Community/Management.md \"x\"), Organization |\n"
                + "|  Competency Questions: | <li> which agent does play this role?</li><li> what role?</li> |\n"
                + "|  Reusable OWL Building Block: | [http://www.ontologydesignpatterns.org/cp/owl/agentrole.owl](http://x) (1355) |\n";
        List<String[]> files = java.util.Arrays.asList(new String[]{"AgentRole/DUL.owl", "a", "268942"},
                new String[]{"AgentRole/ex1.owl", "b", "900"}, new String[]{"AgentRole/agentrole.owl", "c", "5904"},
                new String[]{"AgentRole/AgentRole.md", "d", "4000"});
        com.example.protege.copilot.analysis.PatternCatalogue.Entry parsed =
                (com.example.protege.copilot.analysis.PatternCatalogue.Entry) entryFor.invoke(null, "AgentRole", files, page);
        check(parsed.path().equals("AgentRole/agentrole.owl"), "the building block named on the page is the pattern file");
        check(parsed.name().equals("agent role") && parsed.intent().startsWith("To represent agents"),
                "name and intent read from the page");
        check(parsed.domains().equals("Management, Organization"), "links reduced to text: " + parsed.domains());
        check(parsed.questions().equals("which agent does play this role?; what role?"), "CQs listed: " + parsed.questions());
        Method sha = com.example.protege.copilot.analysis.PatternCatalogue.class.getDeclaredMethod("gitBlobSha1", byte[].class);
        sha.setAccessible(true);
        check("ce013625030ba8dba906f756967f9e9ca394464a".equals(sha.invoke(null, (Object) "hello\n".getBytes("UTF-8"))),
                "git blob checksum, as `git hash-object` computes it");
    }

    /** A draft's :Animal next to the pattern's Animal becomes the pattern's; a near name is linked. */
    private static void patternReuse() throws Exception {
        String pattern = "@prefix fw: <http://www.ontologydesignpatterns.org/cp/owl/foodweb.owl#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "<http://www.ontologydesignpatterns.org/cp/owl/foodweb.owl> a owl:Ontology .\n"
                + "fw:Animal a owl:Class ; rdfs:label \"Animal\" .\nfw:Carnivore a owl:Class .\nfw:eats a owl:ObjectProperty .\n";
        String draftText = "@prefix : <http://example.org/awo#> .\n@prefix fw: <http://www.ontologydesignpatterns.org/cp/owl/foodweb.owl#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Animal a owl:Class ; rdfs:label \"Animal\" .\n:Lion a owl:Class ; rdfs:subClassOf :Animal .\n"
                + ":Carnivor a owl:Class .\n:eats a owl:ObjectProperty ; rdfs:domain :Animal .\n";
        OWLOntology draft = OntologyGenerator.parseOffline(draftText).ontology();
        java.lang.reflect.Constructor<OntogeniaGenerator.Pattern> make = OntogeniaGenerator.Pattern.class
                .getDeclaredConstructor(String.class, String.class, String.class, String.class);
        make.setAccessible(true);
        com.example.protege.copilot.analysis.PatternAlignment.Result aligned =
                com.example.protege.copilot.analysis.PatternAlignment.align(draft,
                        java.util.Collections.singletonList(make.newInstance("foodweb", "", pattern, "test")));
        String axioms = aligned.ontology().getAxioms().toString();
        check(!axioms.contains("http://example.org/awo#Animal>") && axioms.contains("foodweb.owl#Animal"),
                "the draft uses the pattern's Animal, no second Animal: " + aligned.reused());
        check(axioms.contains("<http://example.org/awo#Lion> <http://www.ontologydesignpatterns.org/cp/owl/foodweb.owl#Animal>"),
                "references follow: Lion is now under the pattern's Animal");
        check(aligned.reused().size() == 2, "Animal and eats reused: " + aligned.reused());
        check(axioms.contains("skos/core#closeMatch") && aligned.linked().size() == 1,
                "a near name is linked with skos:closeMatch: " + aligned.linked());
        check(!axioms.contains("sameAs"), "owl:sameAs is never used between classes");
        Map<OWLAxiom, String> origins = new HashMap<>();
        for (OWLAxiom axiom : draft.getAxioms()) origins.put(axiom, "step 1");
        Map<OWLAxiom, String> moved = com.example.protege.copilot.analysis.PatternAlignment.followOrigins(origins, aligned);
        int traced = 0;
        for (OWLAxiom axiom : aligned.ontology().getAxioms()) if (moved.containsKey(axiom)) traced++;
        check(traced >= draft.getAxiomCount() - 2, "origins follow the renamed axioms: " + traced);
    }

    /** One JSON object per line, explanations in Markdown, a new file after a session ends. */
    private static void activityLog() throws Exception {
        java.nio.file.Path folder = java.nio.file.Files.createTempDirectory("copilot-activity");
        com.example.protege.copilot.activity.ActivityLog log = new com.example.protege.copilot.activity.ActivityLog(folder);
        log.event("apply", "changes", 3, "title", "Draft \"one\"", "verified", true);
        log.explanation("## 10:00 · + Class Dog\n\nIt means a dog.");
        java.nio.file.Path events = log.eventsFile();
        List<String> lines = java.nio.file.Files.readAllLines(events);
        Object parsed = com.example.protege.copilot.llm.Json.parse(lines.get(0));
        check("apply".equals(com.example.protege.copilot.llm.Json.digString(parsed, "event"))
                && "Draft \"one\"".equals(com.example.protege.copilot.llm.Json.digString(parsed, "title")),
                "events are JSON lines: " + lines.get(0));
        check(new String(java.nio.file.Files.readAllBytes(log.explanationsFile()), "UTF-8").contains("It means a dog."),
                "explanations are kept in Markdown");
        log.endSession("ontology saved");
        check(!log.eventsFile().equals(events), "a new session starts a new file");
        check(new String(java.nio.file.Files.readAllBytes(events), "UTF-8").contains("\"session_end\""),
                "the old session records its end");
        com.example.protege.copilot.activity.ActivityLog off =
                new com.example.protege.copilot.activity.ActivityLog(folder.resolve("off"), false);
        off.event("x");
        check(!java.nio.file.Files.exists(folder.resolve("off")), "a disabled log writes nothing");
    }

    /** Ontogenia drafts get labels and comments: explanation labels become comments. */
    private static void labelsAndComments() throws Exception {
        String turtle = "@prefix : <http://example.org/w#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":WaterBody a owl:Class ; rdfs:label \"A natural or artificial body of water such as a lake or river.\" .\n"
                + ":Habitat a owl:Class .\n"
                + ":Animal a owl:Class ; rdfs:label \"Animal\" ; rdfs:comment \"A living organism.\" .\n"
                + ":livesIn a owl:ObjectProperty ; rdfs:domain :Animal ; rdfs:range :Habitat .\n";
        OWLOntology draft = OntologyGenerator.parseOffline(turtle).ontology();
        com.example.protege.copilot.analysis.OntogeniaDocumentation.Result doc =
                com.example.protege.copilot.analysis.OntogeniaDocumentation.complete(draft, java.util.Collections.emptyMap());
        String rendered = doc.ontology().getAxioms().toString();
        check(rendered.contains("\"Water body\"") && rendered.contains("rdfs:comment")
                && rendered.contains("body of water such as a lake"), "explanation moved to the comment, label from the name");
        check(!rendered.contains("rdfs:label> <http://example.org/w#WaterBody> \"A natural"), "the sentence is no longer the label");
        check(rendered.contains("\"Habitat\"") && rendered.contains("\"lives in\""), "labels from names");
        check(doc.withoutComment().size() == 2, "Habitat and livesIn still need comments: " + doc.withoutComment());
        String prompt = com.example.protege.copilot.analysis.OntogeniaDocumentation.commentPrompt(
                doc.ontology(), doc.withoutComment(), "Wildlife");
        check(prompt.contains("<http://example.org/w#Habitat>") && prompt.contains("domain Animal"),
                "the extra call says what each entity is");
        String answer = "```turtle\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "<http://example.org/w#Habitat> rdfs:comment \"The place where an animal lives.\" .\n"
                + "<http://example.org/w#Animal> rdfs:comment \"Not asked for.\" .\n```";
        Map<IRI, String> comments = com.example.protege.copilot.analysis.OntogeniaDocumentation.parseComments(
                answer, doc.withoutComment());
        check(comments.size() == 1 && comments.containsKey(IRI.create("http://example.org/w#Habitat")),
                "only requested comments are taken");
        com.example.protege.copilot.analysis.OntogeniaDocumentation.Result done =
                com.example.protege.copilot.analysis.OntogeniaDocumentation.complete(draft, comments);
        check(done.withoutComment().size() == 1 && done.commentsWritten() == 1, "the written comment is added");
    }

    /** Delete a class, translate a label, rename in one language: what the chat can now do. */
    private static void conversationalEdits() throws Exception {
        org.semanticweb.owlapi.model.OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        org.semanticweb.owlapi.model.OWLDataFactory df = manager.getOWLDataFactory();
        String ns = "http://example.org/pets#";
        OWLOntology ontology = manager.createOntology(IRI.create("http://example.org/pets"));
        org.semanticweb.owlapi.model.OWLClass animal = df.getOWLClass(IRI.create(ns + "Animal"));
        org.semanticweb.owlapi.model.OWLClass dog = df.getOWLClass(IRI.create(ns + "Dog"));
        org.semanticweb.owlapi.model.OWLClass puppy = df.getOWLClass(IRI.create(ns + "Puppy"));
        for (org.semanticweb.owlapi.model.OWLClass c : new org.semanticweb.owlapi.model.OWLClass[]{animal, dog, puppy}) {
            manager.addAxiom(ontology, df.getOWLDeclarationAxiom(c));
        }
        manager.addAxiom(ontology, df.getOWLSubClassOfAxiom(dog, animal));
        manager.addAxiom(ontology, df.getOWLSubClassOfAxiom(puppy, dog));
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSLabel(), dog.getIRI(),
                df.getOWLLiteral("Dog", "en")));

        DirectEditPlanner.Plan delete = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"Deleting Dog.\","
                + "\"operations\":[{\"type\":\"delete_entity\",\"entityIri\":\"" + ns + "Dog\"}]}");
        ChangeProposal deletion = DirectEditProposalBuilder.build(delete, ontology, df, ns, "m",
                "delete the class dog", "");
        check(deletion.changes().size() == 1, "one deletion row");
        ProposedChange row = deletion.changes().get(0);
        check(row.kind() == ProposedChange.Kind.REMOVE && row.summary().equals("Delete class Dog"),
                "deletion row: " + row.summary());
        check(row.ontologyChanges().size() == 4, "declaration, both links and the label go: " + row.ontologyChanges().size());
        check(row.proposedOntology().contains("Puppy"), "says Puppy loses its parent: " + row.proposedOntology());
        Method graphMethod = ProposalGraphPanel.class.getDeclaredMethod("collectGraph");
        graphMethod.setAccessible(true);
        ProposalGraphPanel graphPanel = new ProposalGraphPanel();
        graphPanel.setProposal(deletion);
        Object graph = graphMethod.invoke(graphPanel);
        java.lang.reflect.Field nodes = graph.getClass().getDeclaredField("nodes");
        nodes.setAccessible(true);
        Map<?, ?> graphNodes = (Map<?, ?>) nodes.get(graph);
        check(graphNodes.containsKey(dog) && graphNodes.containsKey(puppy) && graphNodes.containsKey(animal),
                "graph shows Dog with its parent and child");

        DirectEditPlanner.Plan translate = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"Italian.\","
                + "\"operations\":[{\"type\":\"add_label\",\"entityIri\":\"" + ns + "Dog\",\"label\":\"Cane\","
                + "\"lang\":\"it\"},{\"type\":\"set_label\",\"entityIri\":\"" + ns + "Puppy\",\"label\":"
                + "\"Young dog\",\"lang\":\"en\"}]}");
        ChangeProposal labels = DirectEditProposalBuilder.build(translate, ontology, df, ns, "m",
                "translate dog into italian and rename puppy", "");
        ProposedChange italian = labels.changes().get(0);
        check(italian.ontologyChanges().size() == 1 && italian.ontologyChanges().get(0) instanceof
                org.semanticweb.owlapi.model.AddAxiom, "translation adds a label and removes nothing");
        check(italian.formalSyntax().contains("\"Cane\"@it"), "Italian tag: " + italian.formalSyntax());
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSLabel(), dog.getIRI(),
                df.getOWLLiteral("Cane", "it")));
        DirectEditPlanner.Plan rename = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"r\","
                + "\"operations\":[{\"type\":\"set_label\",\"entityIri\":\"" + ns + "Dog\",\"label\":\"Hound\","
                + "\"lang\":\"en\"}]}");
        ProposedChange renamed = DirectEditProposalBuilder.build(rename, ontology, df, ns, "m", "rename dog", "")
                .changes().get(0);
        int removed = 0;
        for (OWLOntologyChange change : renamed.ontologyChanges()) {
            if (change instanceof org.semanticweb.owlapi.model.RemoveAxiom) {
                removed++;
                check(change.getAxiom().toString().contains("\"Dog\"@en"), "only the English label is replaced");
            }
        }
        check(removed == 1, "rename removes exactly the label in that language");
    }

    private static ChangeProposal proposal(String turtle, String method) throws Exception {
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(turtle);
        check(parsed.isParsed(), "fixture parses");
        OWLOntology target = OWLManager.createOWLOntologyManager()
                .createOntology(IRI.create("http://example.org/target"));
        List<ProposedChange> rows = GeneratedProposalBuilder.build(parsed.ontology(), target);
        return new ChangeProposal("draft", "", "", method, "test-model", target, rows);
    }

    private static boolean dlValid(ChangeProposal proposal) throws Exception {
        return Owl2DlProfileVerifier.check(DetachedOntologySnapshot.selectedProposal(proposal)).passed();
    }

    private static ProposedChange declarationRowWithUsers(ChangeProposal proposal) {
        for (ProposedChange row : proposal.changes()) {
            if (!SelectionDependencies.declared(row).isEmpty()
                    && !SelectionDependencies.dependents(proposal, row).isEmpty()) {
                return row;
            }
        }
        throw new AssertionError("fixture has a declaration used by other rows");
    }

    private static void selectionStaysValid(String turtle) throws Exception {
        ChangeProposal proposal = proposal(turtle, Methodology.ONTOGENIA.name());
        check(dlValid(proposal), "whole draft is OWL 2 DL");
        ProposedChange declaration = declarationRowWithUsers(proposal);

        declaration.setSelected(false);
        check(!dlValid(proposal), "unticking only the declaration leaves undeclared uses (the 0.9.2 bug)");
        SelectionDependencies.Linked dependents = SelectionDependencies.dependents(proposal, declaration);
        check(!dependents.isEmpty(), "rows using the entity are found");
        check(dependents.entities().containsAll(SelectionDependencies.declared(declaration)),
                "they are linked through the declared entity");
        for (ProposedChange row : dependents.rows()) row.setSelected(false);
        check(dlValid(proposal), "unticking the dependents too keeps the selection OWL 2 DL");

        ProposedChange user = dependents.rows().get(0);
        SelectionDependencies.Linked needed = SelectionDependencies.prerequisites(proposal, user);
        check(needed.rows().contains(declaration), "re-ticking a user re-ticks the declaration it needs");
        user.setSelected(true);
        for (ProposedChange row : needed.rows()) row.setSelected(true);
        check(dlValid(proposal), "re-ticked selection is OWL 2 DL");
        check(SelectionDependencies.prerequisites(proposal, declaration).isEmpty(),
                "a declaration needs nothing else");
    }

    private static void explainerContext(String turtle) throws Exception {
        ChangeProposal proposal = proposal(turtle, Methodology.ONTOGENIA.name());
        ProposedChange declaration = declarationRowWithUsers(proposal);
        Set<String> levels = ChangeExplainer.levels(declaration);
        check(levels.contains(ChangeExplainer.EPISTEMOLOGICAL), "a declaration is a modelling choice: " + levels);

        ProposedChange semantic = null;
        for (ProposedChange row : proposal.changes()) {
            Set<String> rowLevels = ChangeExplainer.levels(row);
            String types = row.ontologyChanges().get(0).getAxiom().getAxiomType().getName();
            if (types.equals("SubClassOf")) {
                check(!rowLevels.isEmpty(), "subclass rows get a level");
            }
            if (types.contains("Domain") || types.contains("Range")) {
                check(rowLevels.contains(ChangeExplainer.SEMANTIC), "domain/range is semantic");
                semantic = row;
            }
        }
        check(semantic != null, "fixture has a domain or range row");

        Map<OWLAxiom, String> origins = new HashMap<>();
        for (OWLOntologyChange change : declaration.ontologyChanges()) {
            origins.put(change.getAxiom(), "Ontogenia step 2, answering: Which species live in a habitat?"
                    + "\nThe model's own reasoning and confidence for that step: High confidence.");
        }
        ChangeExplainer.attachOrigins(proposal.changes(), origins);
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("Wildlife");
        String context = ChangeExplainer.context(proposal, declaration, project);
        for (String section : new String[]{"CHANGE UNDER REVIEW", "ENTITIES",
                "WHERE IT CAME FROM", "ONTOLOGY AND PROJECT", "Manchester syntax", "Levels the axiom types suggest"}) {
            check(context.contains(section), "context has " + section);
        }
        check(context.contains("Ontogenia step 2") && context.contains("High confidence"),
                "context carries the step's CQ and the model's reasoning");
        check(context.contains("Domain: Wildlife"), "context carries the project domain");
        check(ChangeExplainer.userPrompt(context).endsWith(context), "user prompt is the context");
        check(!context.contains("similarity") && !context.contains("<http"),
                "no similarity scores and no raw IRIs in the context");
        check(!ChangeExplainer.SYSTEM_PROMPT.contains("### Similar entities")
                && ChangeExplainer.SYSTEM_PROMPT.contains("do not mention similar entities"),
                "similar entities only when there are some");
        check(ChangeExplainer.SYSTEM_PROMPT.contains("### Assumptions"), "prompt asks for the assumptions");
        check(ChangeExplainer.SYSTEM_PROMPT.contains("### Level")
                && ChangeExplainer.SYSTEM_PROMPT.contains("Epistemological"), "prompt asks for the levels");

        check(ChangeExplainer.similarity("Water", "WaterBody") >= 0.6, "a contained name is a candidate");
        check(ChangeExplainer.similarity("WaterBody", "Water body") == 1.0, "label and camelCase match");
        check(ChangeExplainer.similarity("Habitat", "Country") < 0.6, "unrelated names are not");

        // An Ontogenia answer's reasoning reaches the rows its axioms became.
        java.lang.reflect.Constructor<OntogeniaGenerator.Step> stepConstructor =
                OntogeniaGenerator.Step.class.getDeclaredConstructor(int.class, String.class, List.class);
        stepConstructor.setAccessible(true);
        OntogeniaGenerator.Step step = stepConstructor.newInstance(1, "CQ 1",
                java.util.Collections.singletonList("Which species live in which habitat?"));
        CopilotProject answeredProject = new CopilotProject();
        answeredProject.markCqsAnswered(java.util.Collections.singletonList("Which species live in which habitat?"));
        check(answeredProject.isCqAnswered("which species  live in which habitat"), "case, spacing and ? do not matter");
        OntogeniaGenerator.Step other = stepConstructor.newInstance(2, "Where do lions hunt?",
                java.util.Collections.singletonList("Where do lions hunt?"));
        OntogeniaGenerator.Step group = stepConstructor.newInstance(3, "Theme", java.util.Arrays.asList(
                "Which species live in which habitat?", "What do lions eat?"));
        List<OntogeniaGenerator.Step> fresh = OntogeniaGenerator.withoutAnswered(
                java.util.Arrays.asList(step, other, group), answeredProject::isCqAnswered);
        check(fresh.size() == 2 && fresh.get(0).number() == 1 && fresh.get(0).questions().get(0).equals("Where do lions hunt?"),
                "an answered CQ is skipped and the steps are renumbered");
        check(fresh.get(1).questions().equals(java.util.Collections.singletonList("What do lions eat?")),
                "a thematic group keeps only its open questions");

        OntogeniaRun run = new OntogeniaRun();
        check(run.accept(step, "Reasoning: a Habitat class answers the CQ. Confidence: 0.8.\n```turtle\n"
                + turtle + "\n```").parsed(), "Ontogenia step accepted");
        OWLOntology runTarget = OWLManager.createOWLOntologyManager()
                .createOntology(IRI.create("http://example.org/run"));
        List<ProposedChange> runRows = GeneratedProposalBuilder.build(run.merged().ontology(), runTarget);
        ChangeExplainer.attachOrigins(runRows, run.origins());
        int traced = 0;
        for (ProposedChange row : runRows) {
            if (!row.origins().isEmpty()) {
                traced++;
                check(row.origins().get(0).contains("Which species live in which habitat?")
                        && row.origins().get(0).contains("Confidence: 0.8"), "origin has the CQ and the reasoning");
            }
        }
        check(traced > runRows.size() / 2, "most rows are traced to their step: " + traced + "/" + runRows.size());

        String answer = "Here is my reasoning: CQ 1 needs a Habitat class. Confidence: high.\n"
                + "```turtle\n@prefix : <http://e/#> .\n:Habitat a owl:Class .\n```\nDone.";
        String prose = OntogeniaGenerator.proseOutsideTurtle(answer);
        check(prose.contains("needs a Habitat class") && prose.contains("Done.") && !prose.contains("@prefix"),
                "Ontogenia's reasoning prose is kept without the Turtle: " + prose);
        check(OntogeniaGenerator.proseOutsideTurtle("@prefix : <http://e/#> .\n:A a owl:Class .").isEmpty(),
                "a Turtle-only answer has no prose");
    }

    private static void reviewScreen(String turtle) throws Exception {
        OWLModelManager manager = (OWLModelManager) Proxy.newProxyInstance(
                OWLModelManager.class.getClassLoader(), new Class<?>[]{OWLModelManager.class},
                (proxy, method, arguments) -> {
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) return false;
                    if (type == int.class) return 0;
                    if (type == long.class) return 0L;
                    if (method.getName().equals("toString")) return "model manager stub";
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == arguments[0];
                    return null;
                });
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.ONTOGENIA.name());
        CopilotWorkspace workspace = new CopilotWorkspace(project, new LlmService(), manager, null);
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);

        // Since 0.9.26 the chat is on the right from the start, on every step (it used to start folded away).
        javax.swing.JSplitPane mainSplit = field(workspace, "mainSplit", javax.swing.JSplitPane.class);
        Component chat = field(workspace, "chatPanel", Component.class);
        check(SwingUtilities.isDescendingFrom(chat, mainSplit.getRightComponent()), "the chat is on the right from the start");

        ChangeProposal ontogenia = proposal(turtle, Methodology.ONTOGENIA.name());
        show.invoke(workspace, ontogenia);
        workspace.setSize(640, 300);
        layout(workspace);

        ExplanationPanel explanation = field(workspace, "explanationPanel", ExplanationPanel.class);
        Method remember = ExplanationPanel.class.getDeclaredMethod("remember", ProposedChange.class, String.class, String.class);
        remember.setAccessible(true);
        remember.invoke(explanation, ontogenia.changes().get(0), "m", "first");
        remember.invoke(explanation, ontogenia.changes().get(1), "m", "second");
        check(((List<?>) field(explanation, "session", List.class)).size() == 2, "explanations accumulate in the session");
        show.invoke(workspace, proposal(turtle, Methodology.ONTOGENIA.name()));
        check(((List<?>) field(explanation, "session", List.class)).size() == 2, "a new proposal keeps the session");
        invoke(workspace, "onOntologySaved");
        check(((List<?>) field(explanation, "session", List.class)).isEmpty(), "saving the ontology ends the session");
        sessionChanges(workspace, explanation, remember, show, turtle);
        show.invoke(workspace, ontogenia);
        layout(workspace);

        CodeView code = new CodeView();
        code.setCode("<rdf:RDF xmlns:rdf=\"x\">\n  <!-- c -->\n</rdf:RDF>");
        java.awt.Color tag = javax.swing.text.StyleConstants.getForeground(
                code.getStyledDocument().getCharacterElement(1).getAttributes());
        check(!tag.equals(java.awt.Color.BLACK) && !tag.equals(new java.awt.Color(212, 212, 212)), "XML tags are highlighted");
        code.setCode("@prefix : <http://e/#> .\n:A a owl:Class . # note");
        check(code.getText().startsWith("@prefix"), "Turtle shows unchanged");

        JButton apply = field(workspace, "applySelected", JButton.class);
        JTabbedPane tabs = field(workspace, "resultTabs", JTabbedPane.class);
        Component verification = field(workspace, "verificationPanel", Component.class);
        check(apply.getText().startsWith("Apply selected changes ("), "Apply is labelled: " + apply.getText());
        check(apply.isEnabled(), "Ontogenia: Apply enabled once something is ticked, no verification gate");
        ChecksPanel checks = field(workspace, "checksPanel", ChecksPanel.class);
        // Since 0.9.28 one Checks tab; Ontogenia gets no file, OWL-rules or reasoner checks (only OOPS!).
        check(tabs.indexOfComponent(verification) < 0 && checkKeys(checks).equals(java.util.Arrays.asList("oops")),
                "Ontogenia: no file, OWL-rules or reasoner checks, only OOPS!: " + checkKeys(checks));
        Component neonRun = field(workspace, "neonRunPanel", Component.class);
        check(tabs.indexOfComponent(neonRun) < 0, "Ontogenia: no NeOn-GPT run tab");
        Rectangle visible = apply.getVisibleRect();
        check(visible.width == apply.getWidth() && visible.height == apply.getHeight() && apply.getHeight() > 0,
                "Apply fully on screen at 640×300 (visible " + visible + " of " + apply.getSize() + ")");
        Rectangle inWorkspace = SwingUtilities.convertRectangle(apply.getParent(), apply.getBounds(), workspace);
        check(inWorkspace.y + inWorkspace.height <= 300, "Apply above the bottom edge: " + inWorkspace);

        for (ProposedChange row : ontogenia.changes()) row.setSelected(false);
        invoke(workspace, "refreshReviewSelection");
        check(!apply.isEnabled(), "nothing ticked: Apply disabled");

        ChangeProposal neon = proposal(turtle, Methodology.NEON_GPT.name());
        show.invoke(workspace, neon);
        layout(workspace);
        check(tabs.indexOfComponent(checks) >= 0 && checkKeys(checks).containsAll(java.util.Arrays.asList("rules", "reasoner", "oops")),
                "NeOn-GPT: the Checks tab with OWL rules, the reasoner and OOPS!: " + checkKeys(checks));
        check(tabs.indexOfComponent(neonRun) >= 0, "NeOn-GPT: run report tab shown");
        check(!apply.isEnabled(), "NeOn-GPT: Apply waits for verification and a consistent reasoner");
        // Since 0.9.26: Back / Next under the page; when Next is off, the reason is written beside it.
        JButton next = field(workspace, "nextButton", JButton.class);
        JButton back = field(workspace, "backButton", JButton.class);
        javax.swing.JLabel hint = field(workspace, "navHint", javax.swing.JLabel.class);
        JComboBox<?> steps = field(workspace, "workflow", JComboBox.class);
        check(back.isVisible() && back.getText().contains("Generate") && !next.isVisible(),
                "step 4 offers the way back to Generate: " + back.getText());
        steps.setSelectedIndex(2);
        check(next.isVisible() && next.isEnabled() && next.getText().contains("Review") && back.isVisible(),
                "step 3 → 4 with a proposal to review: " + next.getText());
        steps.setSelectedIndex(1);
        check(next.isVisible() && next.getText().contains("Generate"), "step 2 → 3: " + next.getText());
        // Since 0.9.33: Next is never greyed out; a click with something missing stays, marks it in
        // red and says it in a few red words.
        InputsPanel inputsPanel = field(workspace, "inputsPanel", InputsPanel.class);
        PatternSuggestionsPanel patternPanel = field(workspace, "patternSuggestions", PatternSuggestionsPanel.class);
        check(next.isEnabled() && hint.getText().trim().isEmpty(), "Next is on, and nothing is red before a click");
        next.doClick();
        check(steps.getSelectedIndex() == 1 && hint.getText().equals("No CQ or pattern yet")
                        && UiUtils.STOP.equals(hint.getForeground())
                        && MissingMark.shown(inputsPanel.addButton()) && MissingMark.shown(patternPanel),
                "Ontogenia without a CQ and a pattern: Next stays, both places are red: " + hint.getText());
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, "CQs", "Which animals eat plants?"));
        invoke(workspace, "refreshNav");
        check(MissingMark.shownNow().isEmpty() && hint.getText().trim().isEmpty(), "the red goes when something is added");
        next.doClick();
        check(steps.getSelectedIndex() == 1 && hint.getText().equals("No pattern added yet") && MissingMark.shown(patternPanel)
                        && !MissingMark.shown(inputsPanel.addButton()),
                "a CQ alone is not enough: only the pattern box is red: " + hint.getText());
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.DESIGN_PATTERNS, "AgentRole", "<rdf:RDF/>"));
        invoke(workspace, "refreshNav");
        check(next.isEnabled() && hint.getText().trim().isEmpty() && MissingMark.shownNow().isEmpty(),
                "a CQ and a pattern: nothing red any more");
        steps.setSelectedIndex(0);
        check(next.isVisible() && next.getText().contains("Inputs") && !back.isVisible(),
                "step 1 → 2 once a method is approved, no Back on step 1");
        invoke(workspace, "discardProposal");
        check(tabs.indexOfComponent(verification) < 0, "discard hides Verification again");
        check(tabs.indexOfComponent(neonRun) < 0, "discard hides the NeOn-GPT run tab again");
        steps.setSelectedIndex(2);
        AnalysisPanel analysis = field(workspace, "analysisPanel", AnalysisPanel.class);
        next.doClick();
        check(next.isVisible() && next.isEnabled() && steps.getSelectedIndex() == 2 && hint.getText().equals("Run first")
                        && MissingMark.shown(analysis.generateButton()),
                "step 3 → 4 without a draft: the ▶ button is red, \"Run first\": " + hint.getText());
        steps.setSelectedIndex(0);
        invoke(workspace, "refreshNav");
        MissingMark.clearAll();
        patternSuggestions(workspace, project);
        layout026(workspace, turtle);
        settingsMemory026();
    }

    /** A model manager whose Apply really changes {@code target} (and fires its listeners). */
    private static OWLModelManager realApplyManager(OWLOntology target) {
        return (OWLModelManager) Proxy.newProxyInstance(
                OWLModelManager.class.getClassLoader(), new Class<?>[]{OWLModelManager.class},
                (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "getActiveOntology": return target;
                        case "applyChanges":
                            target.getOWLOntologyManager().applyChanges(
                                    new java.util.ArrayList<org.semanticweb.owlapi.model.OWLOntologyChange>(
                                            (java.util.Collection<org.semanticweb.owlapi.model.OWLOntologyChange>) arguments[0]));
                            return null;
                        case "toString": return "apply manager";
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == arguments[0];
                        default:
                            Class<?> type = method.getReturnType();
                            if (type == boolean.class) return false;
                            if (type == int.class) return 0;
                            if (type == long.class) return 0L;
                            return null;
                    }
                });
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    /** Since 0.9.26: Applied screen, Undo back to the review, Edit ▸ Undo / Redo noticed, gated Apply with warnings. */
    private static void applyUndo026(String turtle) throws Exception {
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/w"));
        OWLModelManager manager = realApplyManager(target);
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.ONTOGENIA.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), manager, null);
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(turtle);
        List<ProposedChange> rows = GeneratedProposalBuilder.build(parsed.ontology(), target);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.ONTOGENIA.name(), "m", target, rows);
        // One axiom of the draft is already in the ontology: Undo must leave it there.
        org.semanticweb.owlapi.model.OWLAxiom before = null;
        for (org.semanticweb.owlapi.model.OWLOntologyChange c : draft.selectedOntologyChanges()) {
            if (c instanceof org.semanticweb.owlapi.model.AddAxiom) { before = c.getAxiom(); break; }
        }
        target.getOWLOntologyManager().addAxiom(target, before);
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        JButton apply = field(ws, "applySelected", JButton.class);
        check(apply.isEnabled(), "the draft can be applied");
        int axiomsBefore = target.getAxiomCount();
        SwingUtilities.invokeAndWait(apply::doClick);
        flushEdt();
        check(target.getAxiomCount() > axiomsBefore, "Apply changed the ontology");
        javax.swing.JLabel title = field(ws, "doneTitle", javax.swing.JLabel.class);
        JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
        check(title.getText().startsWith("✓ Applied") && !tabs.isVisible(), "after Apply: the Applied screen, not the table: " + title.getText());
        int applied = target.getAxiomCount();

        JButton undo = field(ws, "undoButton", JButton.class);
        SwingUtilities.invokeAndWait(undo::doClick);
        flushEdt();
        check(target.getAxiomCount() == axiomsBefore && target.containsAxiom(before),
                "Undo takes the changes out again and leaves what was there before: " + target.getAxiomCount());
        check(!(Boolean) field(ws, "proposalApplied", Boolean.class) && apply.isEnabled() && tabs.isVisible(),
                "after Undo the same changes are back in the review and Apply works again");

        SwingUtilities.invokeAndWait(apply::doClick);
        flushEdt();
        check(target.getAxiomCount() == applied && !tabs.isVisible(), "applied again: the Applied screen again");
        // Protégé's Edit ▸ Undo is a plain change to the ontology, not made by the plugin.
        @SuppressWarnings("unchecked")
        List<org.semanticweb.owlapi.model.OWLOntologyChange> remembered =
                (List<org.semanticweb.owlapi.model.OWLOntologyChange>) field(ws, "lastAppliedChanges", List.class);
        Method inverse = CopilotWorkspace.class.getDeclaredMethod("inverseOf", List.class);
        inverse.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<org.semanticweb.owlapi.model.OWLOntologyChange> undoEdits =
                (List<org.semanticweb.owlapi.model.OWLOntologyChange>) inverse.invoke(null, remembered);
        target.getOWLOntologyManager().applyChanges(undoEdits);
        flushEdt();
        check(!(Boolean) field(ws, "proposalApplied", Boolean.class) && apply.isEnabled() && tabs.isVisible(),
                "Edit ▸ Undo of the Apply brings the review back with Apply on");
        target.getOWLOntologyManager().applyChanges(new java.util.ArrayList<>(remembered));
        flushEdt();
        check((Boolean) field(ws, "proposalApplied", Boolean.class) && !tabs.isVisible(),
                "Edit ▸ Redo shows Applied again");

        // Start over: the button shows only when the view can rebuild the workspace.
        JButton over = field(ws, "startOverButton", JButton.class);
        check(!over.isVisible(), "no Start over without the view");
        ws.setStartOver(() -> { });
        check(over.isVisible(), "Start over in the top bar once the view sets it");
        String panel = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/CopilotPanel.java")), StandardCharsets.UTF_8);
        check(panel.contains("created.setStartOver(this::startOver)") && panel.contains("old.dispose(\"start over\")")
                && panel.contains("new CopilotWorkspace(new CopilotProject(), llm,"),
                "Start over builds a fresh workspace with the same model settings");

        // NeOn-GPT: the checks run by themselves; without a reasoner Apply still works, with a warning.
        OWLOntology neonTarget = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/n"));
        CopilotProject neonProject = new CopilotProject();
        neonProject.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace neonWs = new CopilotWorkspace(neonProject, new LlmService(), realApplyManager(neonTarget), null);
        ChangeProposal neon = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", neonTarget,
                GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(turtle).ontology(), neonTarget));
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(neonWs, neon); } catch (Exception e) { throw new RuntimeException(e); } });
        JButton neonApply = field(neonWs, "applySelected", JButton.class);
        javax.swing.JLabel reason = field(neonWs, "applyReason", javax.swing.JLabel.class);
        for (int i = 0; i < 150 && !neonApply.isEnabled(); i++) { Thread.sleep(100); flushEdt(); }
        check(neonApply.isEnabled(), "NeOn-GPT: Apply comes on once the checks have run, with no reasoner selected: " + reason.getText());
        check(neonApply.getText().startsWith("Apply with warnings") && reason.getText().contains("warning"),
                "and says there are warnings to see first: " + neonApply.getText() + " / " + reason.getText());
        Method warnings = CopilotWorkspace.class.getDeclaredMethod("applyWarnings");
        warnings.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<String> listed = (List<String>) warnings.invoke(neonWs);
        check(listed.contains("Reasoner: no reasoner is installed (skipped)"), "the skipped reasoner is listed: " + listed);
        check(field(neonWs, "autoReasonerRevision", Integer.class) >= 0, "the reasoner check started by itself");
    }

    /** Since 0.9.27: resizable pop-ups, progress text that keeps the reader's place, graph zoom and window. */
    private static void windows027(String turtle) throws Exception {
        // Pop-ups: every plugin dialog goes through UiUtils, which makes the window resizable.
        java.nio.file.Path ui = Paths.get("src/main/java/com/example/protege/copilot/ui");
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.list(ui)) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) files::iterator) {
                String src = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                check(!src.matches("(?s).*JOptionPane\\.show(Message|Confirm|Option|Input)Dialog\\(.*"),
                        "no direct JOptionPane.show…Dialog in " + f.getFileName());
            }
        }
        String utils = new String(Files.readAllBytes(ui.resolve("UiUtils.java")), StandardCharsets.UTF_8);
        check(utils.contains("dialog.setResizable(true);"), "the dialogs can be resized");
        check(UiUtils.fit("short") instanceof String, "a short message stays a plain label");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 40; i++) longText.append("Line ").append(i).append(" of a long technical message.\n");
        check(UiUtils.fit(longText.toString()) instanceof JScrollPane, "a long message gets a scrolling, wrapped box");

        // Live text keeps the reader's place.
        JTextArea area = new JTextArea();
        JScrollPane pane = new JScrollPane(area);
        pane.setSize(300, 100);
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 60; i++) lines.append("stage ").append(i).append('\n');
        SwingUtilities.invokeAndWait(() -> { area.setText(lines.toString()); layout(pane); });
        javax.swing.JScrollBar bar = pane.getVerticalScrollBar();
        SwingUtilities.invokeAndWait(() -> { layout(pane); bar.setValue(bar.getMaximum() / 3); });
        int middle = bar.getValue();
        check(middle > 0, "the test text scrolls: " + bar.getMaximum());
        SwingUtilities.invokeAndWait(() -> { UiUtils.setTextKeepingPlace(area, lines + "stage 60\n", false); layout(pane); });
        flushEdt();
        check(bar.getValue() == middle, "an update keeps the place the reader scrolled to: " + bar.getValue() + " vs " + middle);
        SwingUtilities.invokeAndWait(() -> { bar.setValue(bar.getMaximum()); layout(pane); });
        SwingUtilities.invokeAndWait(() -> { UiUtils.setTextKeepingPlace(area, lines + "stage 60\nstage 61\nstage 62\n", false); layout(pane); });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layout(pane));
        check(bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 4, "at the bottom it follows the new lines");
        JTextArea log = new JTextArea();
        JScrollPane logPane = new JScrollPane(log);
        logPane.setSize(300, 100);
        SwingUtilities.invokeAndWait(() -> { UiUtils.setTextKeepingPlace(log, lines.toString(), true); layout(logPane); });
        flushEdt();
        javax.swing.JScrollBar logBar = logPane.getVerticalScrollBar();
        check(logBar.getValue() > 0, "a growing log (Ontogenia) follows by default");
        // A box that cannot scroll further hands the mouse wheel to the page around it.
        JTextArea small = new JTextArea("one line");
        JScrollPane inner = UiUtils.scroll(small);
        JPanel tall = new JPanel(new java.awt.BorderLayout());
        tall.setPreferredSize(new java.awt.Dimension(200, 900));
        tall.add(inner, java.awt.BorderLayout.NORTH);
        JScrollPane page = new JScrollPane(tall);
        page.setSize(220, 200);
        SwingUtilities.invokeAndWait(() -> { layout(page); layout(page); });
        javax.swing.JScrollBar pageBar = page.getVerticalScrollBar();
        int before = pageBar.getValue();
        SwingUtilities.invokeAndWait(() -> inner.dispatchEvent(new java.awt.event.MouseWheelEvent(inner,
                java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, 10, 10, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 2)));
        check(pageBar.getValue() > before, "the wheel over a box that cannot scroll scrolls the page: "
                + before + " → " + pageBar.getValue());
        String analysis = new String(Files.readAllBytes(ui.resolve("AnalysisPanel.java")), StandardCharsets.UTF_8);
        check(analysis.contains("UiUtils.setTextKeepingPlace(summaryArea, neonBoard.render(") 
                        && analysis.contains("UiUtils.setTextKeepingPlace(summaryArea, text, true);"),
                "the NeOn-GPT / RIGOR-Lite board and Ontogenia's progress use it");

        // Graph: zoom, its controls, and the window copy that follows the review.
        ProposalGraphPanel graph = new ProposalGraphPanel();
        ChangeProposal draft = proposal(turtle, Methodology.NEON_GPT.name());
        graph.setProposal(draft);
        JPanel controls = ProposalGraphPanel.withControls(graph, () -> { });
        controls.setSize(500, 300);
        layout(controls);
        layout(controls);
        int normal = graph.getPreferredSize().height;
        graph.setZoom(2.0);
        layout(controls);
        check(graph.getPreferredSize().height > normal, "zoomed in, the graph is taller: " + normal + " → " + graph.getPreferredSize().height);
        graph.setZoom(9);
        check(Math.abs(graph.zoom() - ProposalGraphPanel.MAX_ZOOM) < 0.001, "zoom stops at 250 %");
        graph.setZoom(0.01);
        check(Math.abs(graph.zoom() - ProposalGraphPanel.MIN_ZOOM) < 0.001, "and at 50 %");
        List<String> labels = new java.util.ArrayList<>();
        collectButtons(controls, labels);
        check(labels.containsAll(java.util.Arrays.asList("−", "+", "Fit", "Open in a window")), "zoom controls: " + labels);
        ProposalGraphPanel copy = new ProposalGraphPanel();
        graph.setMirror(copy);
        check(field(copy, "proposal", ChangeProposal.class) == draft, "the window copy shows the same draft");
        graph.setProposal(null);
        check(field(copy, "proposal", ChangeProposal.class) == null, "and follows when the draft changes");
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
        Component graphTab = tabs.getComponentAt(tabs.indexOfTab("Graph"));
        check(SwingUtilities.isDescendingFrom(field(ws, "graphPanel", Component.class), graphTab) && graphTab instanceof JPanel,
                "the Graph preview tab has the zoom controls");
    }

    /** Since 0.9.27 phase 2: graph lines clear of boxes, RDFLib install safety, inputs editor hidden until used. */
    private static void phase2027() throws Exception {
        // Graph: unlinked classes go to their own band, so no subclass line runs through a box.
        String bikes = "@prefix : <http://example.org/bikes#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Vehicle a owl:Class .\n:Bike a owl:Class ; rdfs:subClassOf :Vehicle .\n:EBike a owl:Class ; rdfs:subClassOf :Bike .\n"
                + ":CargoBike a owl:Class ; rdfs:subClassOf :Bike .\n:DockingStation a owl:Class .\n:Member a owl:Class .\n"
                + ":Rental a owl:Class .\n:Payment a owl:Class .\n:Maintenance a owl:Class .\n:Station a owl:Class .\n"
                + ":Dock a owl:Class ; rdfs:subClassOf :Station .\n";
        ProposalGraphPanel graph = new ProposalGraphPanel();
        graph.setProposal(proposal(bikes, Methodology.ONTOGENIA.name()));
        for (int width : new int[]{300, 420, 560, 850, 1200}) {
            check(graph.linksThroughBoxes(width) == 0, "no subclass line through a box at width " + width
                    + ": " + graph.linksThroughBoxes(width));
        }
        Object layout = field(graph, "layout", Object.class);
        java.lang.reflect.Field loose = layout.getClass().getDeclaredField("looseLabelY");
        loose.setAccessible(true);
        check((Integer) loose.get(layout) > 0, "the unlinked classes have their own labelled band");

        // RDFLib install: never touches a folder there that is not a Python environment.
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name");
        java.nio.file.Path temp = Files.createTempDirectory("copilot-home-");
        try {
            System.setProperty("user.home", temp.toString());
            java.nio.file.Path env = temp.resolve(".ontology-copilot").resolve("python");
            Files.createDirectories(env);
            Files.write(env.resolve("keep.txt"), "mine".getBytes(StandardCharsets.UTF_8));
            com.example.protege.copilot.verification.RdflibInstaller.Outcome outcome =
                    com.example.protege.copilot.verification.RdflibInstaller.install();
            check(!outcome.installed() && outcome.message().contains("is not a Python environment")
                            && Files.exists(env.resolve("keep.txt")),
                    "a folder that is not a Python environment is left alone: " + outcome.message());
            System.setProperty("os.name", "Windows 10");
            check(com.example.protege.copilot.verification.RdflibSyntaxValidator.privatePython()
                            .endsWith("\\.ontology-copilot\\python\\Scripts\\python.exe"),
                    "on Windows the plugin's Python is Scripts\\python.exe: "
                            + com.example.protege.copilot.verification.RdflibSyntaxValidator.privatePython());
        } finally {
            System.setProperty("user.home", home);
            System.setProperty("os.name", os);
        }
        String run = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/NeonRunView.java")), StandardCharsets.UTF_8);
        String settings = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/SettingsPanel.java")), StandardCharsets.UTF_8);
        String verification = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/VerificationPanel.java")), StandardCharsets.UTF_8);
        // Since 0.9.28 the RDFLib line shares one list of lines with the reasoner and OOPS! lines.
        check(run.contains("new RdflibSetup(context") && run.contains("notes.add(rdflib)")
                        && run.contains("panel.add(notes, BorderLayout.NORTH)")
                        && run.contains("so NeOn-GPT will run without it"),
                "the Run NeOn-GPT window says when RDFLib is missing, with Install, and still runs");
        check(settings.contains("builder.addWide(rdflib)") && verification.contains("RdflibInstaller.install()"),
                "Install RDFLib is also in Settings and the Verification tab");

        // Inputs: no greyed editor while nothing is selected.
        CopilotProject project = new CopilotProject();
        InputsPanel inputs = new InputsPanel(new CopilotContext(project, new LlmService(), null, null), () -> { });
        JPanel cards = field(inputs, "editorCards", JPanel.class);
        Component shown = null;
        for (Component c : cards.getComponents()) if (c.isVisible()) shown = c;
        check(shown != null && shown != cards.getComponent(0), "nothing selected: a one-line hint, not greyed fields");
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, "CQs", "Which bikes are electric?"));
        inputs.syncListFromProject();
        javax.swing.JList<?> list = field(inputs, "artifactList", javax.swing.JList.class);
        list.setSelectedIndex(0);
        check(cards.getComponent(0).isVisible(), "an input selected: its editor");
        check(!field(inputs, "moduleButton", JButton.class).isVisible(), "the ontology-only buttons stay hidden for CQs");
    }

    /** Since 0.9.27: a NeOn-GPT draft with a problem can be applied after Apply lists the problem (as other methods). */
    private static void problemDraft027(String turtle) throws Exception {
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/p"));
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        List<ProposedChange> rows = GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(turtle).ontology(), target);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target, rows,
                java.util.Collections.emptyList(),
                java.util.Collections.singletonList("The same IRI is used as both an object property and a data property: http://e/#p."),
                false);
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        JButton apply = field(ws, "applySelected", JButton.class);
        for (int i = 0; i < 150 && !apply.isEnabled(); i++) { Thread.sleep(100); flushEdt(); }
        check(apply.isEnabled() && apply.getText().startsWith("Apply with warnings"),
                "a draft with a problem is not a dead end: " + apply.getText());
        Method warnings = CopilotWorkspace.class.getDeclaredMethod("applyWarnings");
        warnings.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<String> listed = (List<String>) warnings.invoke(ws);
        // Since 0.9.28 the reasoner still runs on such a draft (without a broken property's rows); this test's
        // Protégé has no reasoner installed.
        check(listed.get(0).startsWith("Problem: The same IRI is used as both")
                        && listed.contains("Reasoner: no reasoner is installed (skipped)")
                        && !String.join("|", listed).contains("because of the problem above"),
                "the problem comes first, and the reasoner is no longer skipped because of it: " + listed);
    }

    /** A fake OOPS! answer about the shop draft below (and one pitfall elsewhere, which is not listed). */
    private static final String OOPS_ANSWER = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<oops:OOPSResponse xmlns:oops=\"http://www.oeg-upm.net/oops\">\n"
            + "<oops:Pitfall><oops:Code>P05</oops:Code><oops:Name>Defining wrong inverse relationships</oops:Name>"
            + "<oops:Description>Two relationships are defined as inverse relations when they are not necessarily inverse.\t"
            + "</oops:Description><oops:Importance>Critical</oops:Importance><oops:Affects><oops:MightNotBeInverseOf>"
            + "<oops:AffectedElement>http://example.org/shop#sells</oops:AffectedElement>"
            + "<oops:AffectedElement>http://example.org/shop#soldBy</oops:AffectedElement>"
            + "</oops:MightNotBeInverseOf></oops:Affects></oops:Pitfall>\n"
            + "<oops:Pitfall><oops:Code>P11</oops:Code><oops:Name>Missing domain or range in properties</oops:Name>"
            + "<oops:Description>Object and/or datatype properties without domain or range.</oops:Description>"
            + "<oops:Importance>Important</oops:Importance><oops:Affects>"
            + "<oops:AffectedElement>http://example.org/shop#hasPart</oops:AffectedElement></oops:Affects></oops:Pitfall>\n"
            + "<oops:Pitfall><oops:Code>P08</oops:Code><oops:Name>Missing annotations</oops:Name>"
            + "<oops:Description>No label or comment.</oops:Description><oops:Importance>Minor</oops:Importance>"
            + "<oops:Affects><oops:AffectedElement>http://example.org/shop#Shop</oops:AffectedElement></oops:Affects>"
            + "</oops:Pitfall>\n"
            + "<oops:Pitfall><oops:Code>P04</oops:Code><oops:Name>Creating unconnected ontology elements</oops:Name>"
            + "<oops:Importance>Minor</oops:Importance><oops:Affects>"
            + "<oops:AffectedElement>http://elsewhere.example/#Thing</oops:AffectedElement></oops:Affects></oops:Pitfall>\n"
            + "</oops:OOPSResponse>\n";

    private static final String SHOP = "@prefix : <http://example.org/shop#> .\n"
            + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
            + ":Shop a owl:Class .\n:Item a owl:Class .\n:Product a owl:Class ; rdfs:subClassOf :Item .\n"
            + ":sells a owl:ObjectProperty ; rdfs:domain :Shop ; rdfs:range :Product .\n"
            + ":soldBy a owl:ObjectProperty ; owl:inverseOf :sells .\n"
            + ":partOf a owl:ObjectProperty ; rdfs:subPropertyOf :hasPart .\n"
            + ":hasPart a owl:ObjectProperty ; rdfs:subPropertyOf :partOf .\n";

    private static boolean waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) { Thread.sleep(50); flushEdt(); }
        return condition.getAsBoolean();
    }

    /** Since 0.9.28: OOPS! in the review, with a fake service (nothing is sent to the real one). */
    private static void oops028() throws Exception {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch> gate =
                new java.util.concurrent.atomic.AtomicReference<>(new java.util.concurrent.CountDownLatch(1));
        java.util.concurrent.atomic.AtomicReference<String> sent = new java.util.concurrent.atomic.AtomicReference<>("");
        java.util.concurrent.atomic.AtomicReference<Exception> failWith = new java.util.concurrent.atomic.AtomicReference<>();
        OopsConsent.forTests = OopsConsent.Answer.YES;
        OopsCheck.transportForTests = () -> (url, body) -> {
            calls.incrementAndGet();
            sent.set(new String(body, StandardCharsets.UTF_8));
            gate.get().await(20, java.util.concurrent.TimeUnit.SECONDS);
            if (failWith.get() != null) throw failWith.get();
            return OOPS_ANSWER;
        };
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        Method warnings = CopilotWorkspace.class.getDeclaredMethod("applyWarnings");
        warnings.setAccessible(true);
        Method selection = CopilotWorkspace.class.getDeclaredMethod("onProposalSelectionChanged");
        selection.setAccessible(true);
        try {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/shop"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(Methodology.NEON_GPT.name());
            CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
            ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(SHOP).ontology(), target));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
            JButton apply = field(ws, "applySelected", JButton.class);
            javax.swing.JLabel reason = field(ws, "applyReason", javax.swing.JLabel.class);
            JButton skip = field(ws, "skipOops", JButton.class);
            OopsCheck oops = field(ws, "oopsCheck", OopsCheck.class);
            OopsPanel panel = field(ws, "oopsPanel", OopsPanel.class);
            JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
            ChecksPanel checksTab = field(ws, "checksPanel", ChecksPanel.class);
            check(tabs.indexOfComponent(checksTab) >= 0 && checkKeys(checksTab).contains("oops"),
                    "a NeOn-GPT draft's Checks tab has the OOPS! line");
            check(waitFor(() -> reason.getText().contains("OOPS!")),
                    "after the other checks, the line under Apply says OOPS! is checking: " + reason.getText());
            check(!apply.isEnabled() && skip.isVisible(), "Apply waits for OOPS!, with Skip OOPS! beside the line");
            check(!field(panel, "split", javax.swing.JSplitPane.class).isVisible(),
                    "while OOPS! is checking, no empty pitfall list or details box is shown");
            check(waitFor(() -> calls.get() == 1) && sent.get().contains("<OntologyContent><![CDATA[")
                            && sent.get().contains("rdf:RDF"),
                    "one request, with the draft as RDF/XML");
            check(!sent.get().contains("subPropertyOf"), "the sub-property loop is left out of what is sent");
            check(sent.get().contains("http://example.org/shop#Product"), "the draft is in what is sent");
            gate.get().countDown();
            check(waitFor(apply::isEnabled), "Apply comes on when OOPS! has answered");
            javax.swing.JSplitPane pitfallList = field(panel, "split", javax.swing.JSplitPane.class);
            check(waitFor(pitfallList::isVisible), "with OOPS!'s answer the pitfall list is shown");
            check(!skip.isVisible() && apply.getText().startsWith("Apply with warnings"),
                    "OOPS!'s findings make it Apply with warnings: " + apply.getText());
            check(tabs.getTitleAt(tabs.indexOfComponent(checksTab)).startsWith("Quality check · "),
                    "the tab's title counts the checks that found something: " + tabs.getTitleAt(tabs.indexOfComponent(checksTab)));
            check(OopsPanel.plainDescription("The ontology lacks disjoint axioms. This pitfall is related with the "
                            + "guidelines provided in [6], [2] and [7].").equals("The ontology lacks disjoint axioms."),
                    "OOPS!'s pointers into its own catalogue are left out");
            @SuppressWarnings("unchecked")
            List<String> listed = (List<String>) warnings.invoke(ws);
            check(listed.contains("OOPS!: Defining wrong inverse relationships (critical)")
                            && listed.contains("OOPS!: Missing domain or range in properties (important)")
                            && listed.contains("Sub-property loop: hasPart → partOf → hasPart"),
                    "Apply lists the loop, the critical and the important pitfall: " + listed);
            check(!String.join("|", listed).contains("Missing annotations"), "minor pitfalls are not in Apply's list");
            check(oops.elsewhere() == 1, "a pitfall about the rest of the ontology is not listed as the draft's");
            JTable table = field(panel, "table", JTable.class);
            javax.swing.JCheckBox minor = field(panel, "showMinor", javax.swing.JCheckBox.class);
            check(table.getRowCount() == 3 && "Critical".equals(table.getValueAt(1, 0))
                            && "Sub-property loop".equals(table.getValueAt(0, 1)),
                    "the tab lists the loop and the two pitfalls, critical first: " + table.getRowCount());
            check(minor.isVisible() && minor.getText().equals("Show minor ones (1)"), "minor ones behind a tick box");
            SwingUtilities.invokeAndWait(minor::doClick);
            check(table.getRowCount() == 4, "ticking it shows the minor one");
            SwingUtilities.invokeAndWait(() -> table.getSelectionModel().setSelectionInterval(1, 1));
            JTextArea detail = field(panel, "detail", JTextArea.class);
            check(detail.getText().contains("sells  and  soldBy") && detail.getText().contains("OOPS! code: P05")
                            && detail.getText().contains("not always a mistake"),
                    "the selected pitfall is explained with the classes or properties it is about: " + detail.getText());

            // Other ticks: sent again once; the same ticks again: the earlier answer, nothing sent.
            // A row whose removal changes what is sent (unticking a declaration does not: the OWL API still writes
            // the entity from its other axioms, so the earlier answer is reused, which is right).
            ProposedChange first = null;
            for (ProposedChange row : draft.changes()) {
                for (OWLOntologyChange c : row.ontologyChanges()) {
                    if (c.getAxiom() instanceof org.semanticweb.owlapi.model.OWLSubClassOfAxiom) first = row;
                }
            }
            check(first != null, "the shop draft has a subclass row");
            first.setSelected(false);
            SwingUtilities.invokeAndWait(() -> { try { selection.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE && calls.get() == 2), "other ticks: checked again: "
                    + oops.state() + " " + calls.get());
            first.setSelected(true);
            SwingUtilities.invokeAndWait(() -> { try { selection.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE) && calls.get() == 2,
                    "the same draft again: the earlier answer, nothing sent: " + calls.get());

            // Skip OOPS!: Apply goes on at once.
            gate.set(new java.util.concurrent.CountDownLatch(1));
            first.setSelected(false);
            SwingUtilities.invokeAndWait(() -> { try { selection.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            check(waitFor(skip::isVisible), "Skip OOPS! shows while it checks");
            SwingUtilities.invokeAndWait(skip::doClick);
            flushEdt();
            check(oops.state() == OopsCheck.State.SKIPPED && !skip.isVisible() && waitFor(apply::isEnabled),
                    "after Skip OOPS!, Apply works without it");
            @SuppressWarnings("unchecked")
            List<String> afterSkip = (List<String>) warnings.invoke(ws);
            check(!String.join("|", afterSkip).contains("OOPS!"), "a skipped OOPS! adds nothing to Apply's list");
            gate.get().countDown();
            Thread.sleep(200);
            flushEdt();
            check(oops.state() == OopsCheck.State.SKIPPED, "a late answer after Skip is ignored");

            // The service can't be reached: Apply works, and its list says OOPS! was skipped.
            failWith.set(new java.net.ConnectException("Connection refused"));
            first.setSelected(true);
            for (ProposedChange row : draft.changes()) {
                for (OWLOntologyChange c : row.ontologyChanges()) {
                    if (c.getAxiom() instanceof org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom) row.setSelected(false);
                }
            }
            SwingUtilities.invokeAndWait(() -> { try { selection.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            check(waitFor(() -> oops.state() == OopsCheck.State.FAILED) && waitFor(apply::isEnabled),
                    "no answer: Apply still works");
            @SuppressWarnings("unchecked")
            List<String> afterFail = (List<String>) warnings.invoke(ws);
            check(afterFail.contains("OOPS!: the OOPS! service can't be reached (no internet, or the service is down) (skipped)"),
                    "and Apply's list says it was skipped, in plain words: " + afterFail);
            checksTab.refresh();
            JButton checkNow = findButtonStarting(checksTab, "Try again");
            check(checkNow != null, "the OOPS! line offers Try again");
            failWith.set(null);
            SwingUtilities.invokeAndWait(checkNow::doClick);
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE), "Try again checks it");

            // Without a yes, nothing is sent; Check now sends this draft once.
            OopsConsent.forTests = OopsConsent.Answer.NO;
            int before = calls.get();
            OWLOntology other = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/shop"));
            CopilotWorkspace off = new CopilotWorkspace(project, new LlmService(), realApplyManager(other), null);
            ChangeProposal offDraft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", other,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(SHOP).ontology(), other));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(off, offDraft); } catch (Exception e) { throw new RuntimeException(e); } });
            JButton offApply = field(off, "applySelected", JButton.class);
            OopsCheck offCheck = field(off, "oopsCheck", OopsCheck.class);
            check(waitFor(offApply::isEnabled) && offCheck.state() == OopsCheck.State.OFF && calls.get() == before,
                    "OOPS! off: nothing is sent and Apply does not wait");
            @SuppressWarnings("unchecked")
            List<String> offList = (List<String>) warnings.invoke(off);
            check(!String.join("|", offList).contains("OOPS!"), "and Apply's list does not mention it");
            check(offCheck.summary().contains("is off") && offCheck.summary().contains("Model & Settings ▸ Ontology draft quality check"),
                    "the tab says it is off and where to turn it on: " + offCheck.summary());
            ChecksPanel offChecks = field(off, "checksPanel", ChecksPanel.class);
            offChecks.refresh();
            JButton offNow = findButtonStarting(offChecks, "Check now");
            check(offNow != null, "with Check now on the OOPS! line");
            SwingUtilities.invokeAndWait(offNow::doClick);
            check(waitFor(() -> offCheck.state() == OopsCheck.State.DONE) && calls.get() == before + 1,
                    "Check now sends this draft once");
            check(OopsConsent.get() == OopsConsent.Answer.NO, "Check now does not turn the check on for every draft");

            // Ontogenia: the same check; Apply waits for it and lists what it found with the draft's warnings.
            OopsConsent.forTests = OopsConsent.Answer.YES;
            gate.set(new java.util.concurrent.CountDownLatch(1));
            OWLOntology ontoTarget = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/shop"));
            CopilotProject ontoProject = new CopilotProject();
            ontoProject.setApprovedMethod(Methodology.ONTOGENIA.name());
            CopilotWorkspace onto = new CopilotWorkspace(ontoProject, new LlmService(), realApplyManager(ontoTarget), null);
            ChangeProposal ontoDraft = new ChangeProposal("draft", "", "", Methodology.ONTOGENIA.name(), "m", ontoTarget,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(SHOP + ":Kiosk a owl:Class .\n").ontology(), ontoTarget));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(onto, ontoDraft); } catch (Exception e) { throw new RuntimeException(e); } });
            JButton ontoApply = field(onto, "applySelected", JButton.class);
            javax.swing.JLabel ontoReason = field(onto, "applyReason", javax.swing.JLabel.class);
            JButton ontoSkip = field(onto, "skipOops", JButton.class);
            JTabbedPane ontoTabs = field(onto, "resultTabs", JTabbedPane.class);
            ChecksPanel ontoChecks = field(onto, "checksPanel", ChecksPanel.class);
            check(ontoTabs.indexOfComponent(ontoChecks) >= 0 && checkKeys(ontoChecks).equals(java.util.Arrays.asList("oops")),
                    "an Ontogenia draft's Checks tab has only the OOPS! line (no new checks)");
            check(waitFor(() -> ontoReason.getText().contains("OOPS!")) && !ontoApply.isEnabled() && ontoSkip.isVisible(),
                    "Ontogenia: Apply waits for OOPS!, with Skip OOPS!: " + ontoReason.getText());
            gate.get().countDown();
            check(waitFor(ontoApply::isEnabled) && ontoReason.getText().contains("listed before anything changes"),
                    "then Apply is on and says the findings are listed first: " + ontoReason.getText());
            Method ontoLines = CopilotWorkspace.class.getDeclaredMethod("oopsApplyLines");
            ontoLines.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<String> ontoList = (List<String>) ontoLines.invoke(onto);
            check(ontoList.contains("OOPS!: Defining wrong inverse relationships (critical)"),
                    "Ontogenia's Apply lists the critical pitfall: " + ontoList);

            // Other methods: no OOPS!.
            CopilotWorkspace direct = new CopilotWorkspace(new CopilotProject(), new LlmService(),
                    realApplyManager(ontoTarget), null);
            ChangeProposal edit = new ChangeProposal("edit", "", "", "Direct edit", "m", ontoTarget,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(SHOP).ontology(), ontoTarget));
            int callsBefore = calls.get();
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(direct, edit); } catch (Exception e) { throw new RuntimeException(e); } });
            flushEdt();
            Thread.sleep(OopsCheck.START_DELAY_MS + 300);
            flushEdt();
            check(field(direct, "resultTabs", JTabbedPane.class).indexOfComponent(field(direct, "checksPanel", ChecksPanel.class)) < 0
                            && field(direct, "oopsCheck", OopsCheck.class).state() == OopsCheck.State.IDLE
                            && calls.get() == callsBefore,
                    "a chat edit gets no OOPS! check");

            // Plain reasons, and the old dialogs are gone.
            check(OopsCheck.plainFailure(new java.net.SocketTimeoutException("Read timed out"))
                    .equals("OOPS! didn't answer within 5 minutes"), "a slow answer, in plain words");
            check(OopsCheck.plainFailure(new IllegalStateException("OOPS! HTTP 503 — Service Unavailable. Service scan NOT completed."))
                    .equals("the OOPS! service had a problem (HTTP 503)"), "a server error, in plain words");
            String verification = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/VerificationPanel.java")), StandardCharsets.UTF_8);
            String workspace = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
            String settings = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/SettingsPanel.java")), StandardCharsets.UTF_8);
            String run = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/NeonRunView.java")), StandardCharsets.UTF_8);
            check(!verification.contains("runOops") && !verification.contains("skipStaleOops")
                            && !workspace.contains("repairOopsFindings"),
                    "the old OOPS! dialogs (two permissions, a written reason to skip) are gone");
            check(workspace.contains("\"Check drafts\", \"Don't check\"") && workspace.contains("askOopsOnce(proposal)"),
                    "the first draft asks once whether drafts may be sent to OOPS!");
            check(settings.contains("Modeling mistakes check (OOPS!)")
                            && settings.contains("OopsConsent.set(oopsBox.isSelected())"),
                    "Settings ▸ Quality check has the switch");
            check(run.contains("oopsNotice(notes, panel, context)") && run.contains("reasonerAvailable(context.modelManager())"),
                    "the Run NeOn-GPT window says when OOPS! or the reasoner can't be used");
        } finally {
            OopsConsent.forTests = null;
            OopsCheck.transportForTests = null;
        }
    }

    /**
     * Since 0.9.29: after Apply the critical pitfall can still be fixed. The Applied screen offers the repair, and the
     * fix comes back as a follow-up change that also takes the wrong axioms out of the ontology.
     */
    private static void oopsRepairAfterApply029() throws Exception {
        String ns = "http://example.org/bikes#";
        String head = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Member a owl:Class .\n:Staff a owl:Class .\n:Rental a owl:Class .\n";
        String draftTtl = head + ":makesRental a owl:ObjectProperty ; rdfs:domain :Member ; rdfs:domain :Staff ; "
                + "rdfs:range :Rental .\n";
        String fixedTtl = head + ":makesRental a owl:ObjectProperty ; rdfs:domain [ a owl:Class ; owl:unionOf "
                + "( :Member :Staff ) ] ; rdfs:range :Rental .\n";
        String p19 = "<oops:Pitfall><oops:Code>P19</oops:Code><oops:Name>Defining multiple domains or ranges in properties"
                + "</oops:Name><oops:Importance>Critical</oops:Importance><oops:Affects><oops:AffectedElement>" + ns
                + "makesRental</oops:AffectedElement></oops:Affects></oops:Pitfall>";
        OopsConsent.forTests = OopsConsent.Answer.YES;
        OopsCheck.transportForTests = () -> (url, body) -> {
            boolean fixed = new String(body, StandardCharsets.UTF_8).contains("unionOf");
            return "<oops:OOPSResponse xmlns:oops=\"http://www.oeg-upm.net/oops\">" + (fixed ? "" : p19)
                    + "</oops:OOPSResponse>";
        };
        java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
        com.sun.net.httpserver.HttpServer model = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/api/chat", ex -> {
            modelCalls.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            String content = fixedTtl.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            byte[] reply = ("{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"" + content
                    + "\"},\"done\":true,\"done_reason\":\"stop\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, reply.length);
            ex.getResponseBody().write(reply);
            ex.close();
        });
        model.start();
        try {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(Methodology.NEON_GPT.name());
            project.requirements().setDomain("Bike sharing");
            LlmService llm = new LlmService();
            llm.settings().setEndpoint("http://127.0.0.1:" + model.getAddress().getPort() + "/api/chat");
            CopilotWorkspace ws = new CopilotWorkspace(project, llm, realApplyManager(target), null);
            ChangeProposal draft = new ChangeProposal("NeOn-GPT draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(draftTtl).ontology(), target));
            Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
            show.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
            OopsCheck oops = field(ws, "oopsCheck", OopsCheck.class);
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE), "OOPS! has checked the draft");
            // What Apply does (the "Apply with warnings" window cannot be clicked in a headless test).
            List<org.semanticweb.owlapi.model.OWLOntologyChange> changes = new java.util.ArrayList<>(draft.selectedOntologyChanges());
            SwingUtilities.invokeAndWait(() -> {
                try {
                    setField(ws, "applyingBatch", true);
                    target.getOWLOntologyManager().applyChanges(changes);
                    setField(ws, "applyingBatch", false);
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            org.semanticweb.owlapi.model.OWLDataFactory df = target.getOWLOntologyManager().getOWLDataFactory();
            org.semanticweb.owlapi.model.OWLAxiom staffDomain = df.getOWLObjectPropertyDomainAxiom(
                    df.getOWLObjectProperty(IRI.create(ns + "makesRental")), df.getOWLClass(IRI.create(ns + "Staff")));
            check(target.containsAxiom(staffDomain), "the draft with two domains is in the ontology");
            Method done = CopilotWorkspace.class.getDeclaredMethod("showDone", int.class);
            done.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    setField(ws, "proposalApplied", true);
                    setField(ws, "lastAppliedProposal", draft);
                    setField(ws, "lastAppliedChanges", changes);
                    done.invoke(ws, draft.selectedRowCount());
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            JPanel row = field(ws, "doneRepairRow", JPanel.class);
            JButton fix = field(ws, "doneRepairButton", JButton.class);
            javax.swing.JLabel text = field(ws, "doneRepairText", javax.swing.JLabel.class);
            check(row.isVisible() && fix.getText().equals("Ask NeOn-GPT to fix the critical ones (1)")
                            && text.getText().contains("1 critical mistake in what you applied"),
                    "the Applied screen offers the fix: " + text.getText() + " / " + fix.getText());
            check(modelCalls.get() == 0, "nothing is sent before the click");
            SwingUtilities.invokeAndWait(fix::doClick);
            check(waitFor(() -> field0(ws) != draft), "the fix comes back as a new change to review");
            check(modelCalls.get() == 1, "one request");
            ChangeProposal followUp = field0(ws);
            boolean removesStaff = false;
            boolean addsUnion = false;
            for (org.semanticweb.owlapi.model.OWLOntologyChange c : followUp.selectedOntologyChanges()) {
                if (c instanceof org.semanticweb.owlapi.model.RemoveAxiom && c.getAxiom().equals(staffDomain)) removesStaff = true;
                if (c instanceof org.semanticweb.owlapi.model.AddAxiom && c.getAxiom().toString().contains("ObjectUnionOf")) addsUnion = true;
            }
            check(removesStaff && addsUnion, "it takes the wrong domain out of the ontology and adds the fixed one: "
                    + followUp.selectedOntologyChanges());
            check(!(Boolean) field(ws, "proposalApplied", Boolean.class) && !(Boolean) field(ws, "repairShown", Boolean.class),
                    "it is a change under review (no \"back to the first draft\": that one is in the ontology)");
            target.getOWLOntologyManager().applyChanges(new java.util.ArrayList<>(followUp.selectedOntologyChanges()));
            check(!target.containsAxiom(staffDomain), "applied, the ontology no longer has the second domain");
        } finally {
            model.stop(0);
            OopsCheck.transportForTests = null;
            OopsConsent.forTests = null;
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    /** Since 0.9.28: "Ask NeOn-GPT to fix the critical ones", with a fake model server and a fake OOPS!. */
    private static void oopsRepair028() throws Exception {
        String ns = "http://example.org/bikes#";
        String head = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Member a owl:Class .\n:Staff a owl:Class .\n:Rental a owl:Class .\n";
        String draftTtl = head + ":makesRental a owl:ObjectProperty ; rdfs:domain :Member ; rdfs:domain :Staff ; "
                + "rdfs:range :Rental .\n";
        String fixedTtl = head + ":makesRental a owl:ObjectProperty ; rdfs:domain [ a owl:Class ; owl:unionOf "
                + "( :Member :Staff ) ] ; rdfs:range :Rental .\n";
        String p19 = "<oops:Pitfall><oops:Code>P19</oops:Code><oops:Name>Defining multiple domains or ranges in properties"
                + "</oops:Name><oops:Importance>Critical</oops:Importance><oops:Affects><oops:AffectedElement>" + ns
                + "makesRental</oops:AffectedElement></oops:Affects></oops:Pitfall>";
        java.util.concurrent.atomic.AtomicInteger oopsCalls = new java.util.concurrent.atomic.AtomicInteger();
        OopsConsent.forTests = OopsConsent.Answer.YES;
        // OOPS! reports P19 while the draft still has two domains (no owl:unionOf in what is sent).
        OopsCheck.transportForTests = () -> (url, body) -> {
            oopsCalls.incrementAndGet();
            boolean fixed = new String(body, StandardCharsets.UTF_8).contains("unionOf");
            return "<oops:OOPSResponse xmlns:oops=\"http://www.oeg-upm.net/oops\">" + (fixed ? "" : p19)
                    + "</oops:OOPSResponse>";
        };
        java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> asked = new java.util.concurrent.atomic.AtomicReference<>("");
        java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch> hold =
                new java.util.concurrent.atomic.AtomicReference<>(new java.util.concurrent.CountDownLatch(0));
        com.sun.net.httpserver.HttpServer model = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/api/chat", ex -> {
            modelCalls.incrementAndGet();
            asked.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try { hold.get().await(20, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            String content = fixedTtl.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            byte[] reply = ("{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"" + content
                    + "\"},\"done\":true,\"done_reason\":\"stop\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            try {
                ex.sendResponseHeaders(200, reply.length);
                ex.getResponseBody().write(reply);
            } catch (java.io.IOException ignored) {
                // Stopped: the plugin closed the connection.
            }
            ex.close();
        });
        model.start();
        try {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(Methodology.NEON_GPT.name());
            project.requirements().setDomain("Bike sharing");
            LlmService llm = new LlmService();
            llm.settings().setEndpoint("http://127.0.0.1:" + model.getAddress().getPort() + "/api/chat");
            CopilotWorkspace ws = new CopilotWorkspace(project, llm, realApplyManager(target), null);
            ChangeProposal draft = new ChangeProposal("NeOn-GPT draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(draftTtl).ontology(), target));
            Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
            show.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
            OopsCheck oops = field(ws, "oopsCheck", OopsCheck.class);
            OopsPanel panel = field(ws, "oopsPanel", OopsPanel.class);
            ChecksPanel checks = field(ws, "checksPanel", ChecksPanel.class);
            java.util.function.Supplier<JButton> repairButton = () -> {
                checks.refresh();
                return findButtonStarting(checks, "Ask NeOn-GPT to fix the critical ones");
            };
            JButton stop = field(panel, "stopRepair", JButton.class);
            JButton first = field(panel, "firstDraft", JButton.class);
            JTextArea line = field(panel, "repairLine", JTextArea.class);
            JButton apply = field(ws, "applySelected", JButton.class);
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE) && waitFor(() -> repairButton.get() != null),
                    "a critical content pitfall offers the repair button on the OOPS! line");
            JButton repair = repairButton.get();
            check(repair.getText().equals("Ask NeOn-GPT to fix the critical ones (1)")
                            && repair.getToolTipText().startsWith("One model call, about a minute; you can stop it."),
                    "with the count, and what it does: " + repair.getText() + " / " + repair.getToolTipText());
            check(modelCalls.get() == 0, "nothing goes to the model before the click");

            // Stop: the request is cancelled and the first draft stays.
            hold.set(new java.util.concurrent.CountDownLatch(1));
            SwingUtilities.invokeAndWait(repair::doClick);
            check(waitFor(() -> modelCalls.get() == 1) && waitFor(stop::isVisible) && repairButton.get() == null
                            && "oops".equals(checks.selectedKey()),
                    "the click sends one request; the OOPS! details show Stop while it runs");
            check(waitFor(() -> !apply.isEnabled()), "Apply waits while NeOn-GPT repairs");
            SwingUtilities.invokeAndWait(stop::doClick);
            flushEdt();
            check(field(ws, "activeProposal", ChangeProposal.class) == draft && line.getText().equals("Stopped. The first draft stays."),
                    "Stop keeps the first draft: " + line.getText());
            hold.get().countDown();
            Thread.sleep(300);
            flushEdt();
            check(field(ws, "activeProposal", ChangeProposal.class) == draft, "a late answer after Stop is ignored");
            check(waitFor(apply::isEnabled), "Apply works again after Stop");

            // The repair: one request; the repaired draft is shown, OOPS! checks it again and finds no P19.
            check(waitFor(() -> repairButton.get() != null), "the button is back after Stop");
            int before = modelCalls.get();
            int oopsBefore = oopsCalls.get();
            JButton again = repairButton.get();
            SwingUtilities.invokeAndWait(again::doClick);
            check(waitFor(() -> field0(ws) != draft), "an accepted repair replaces the draft under review");
            check(modelCalls.get() == before + 1, "exactly one request");
            String body = asked.get();
            check(body.contains("P19 Defining multiple domains or ranges in properties (critical)")
                            && body.contains("owl:unionOf") && body.contains("makesRental") && body.contains("Bike sharing"),
                    "the request names the pitfall, how to fix it, the draft and the brief");
            ChangeProposal repaired = field0(ws);
            check(repaired.method().equals(Methodology.NEON_GPT.name()) && repaired.explanation().contains("OOPS! repair")
                            && repaired.explanation().contains("taken out"),
                    "the repaired draft says what changed: " + repaired.explanation());
            check(waitFor(() -> oops.state() == OopsCheck.State.DONE && oopsCalls.get() > oopsBefore),
                    "OOPS! checks the repaired draft again");
            check(waitFor(() -> line.getText().contains("✓ No critical pitfall is left.")) && first.isVisible()
                            && repairButton.get() == null,
                    "the tab says no critical pitfall is left, with Back to the first draft: " + line.getText());
            JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
            check(tabs.getSelectedComponent() == checks && "oops".equals(checks.selectedKey()),
                    "the Checks tab stays in front with the OOPS! details");
            check(waitFor(apply::isEnabled), "the repaired draft can be applied");

            // Back to the first draft: the original with its ticks; OOPS!'s earlier answer is reused.
            int oopsAtBack = oopsCalls.get();
            SwingUtilities.invokeAndWait(first::doClick);
            check(waitFor(() -> field0(ws) == draft && oops.state() == OopsCheck.State.DONE),
                    "Back to the first draft shows the original again");
            check(oopsCalls.get() == oopsAtBack && line.getText().equals("Back to the first draft.")
                            && waitFor(() -> repairButton.get() != null),
                    "with OOPS!'s earlier answer (nothing sent) and the repair offered again: " + line.getText());

            // Ontogenia drafts are never repaired.
            CopilotProject ontoProject = new CopilotProject();
            ontoProject.setApprovedMethod(Methodology.ONTOGENIA.name());
            OWLOntology ontoTarget = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotWorkspace onto = new CopilotWorkspace(ontoProject, llm, realApplyManager(ontoTarget), null);
            ChangeProposal ontoDraft = new ChangeProposal("draft", "", "", Methodology.ONTOGENIA.name(), "m", ontoTarget,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(draftTtl).ontology(), ontoTarget));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(onto, ontoDraft); } catch (Exception e) { throw new RuntimeException(e); } });
            OopsCheck ontoOops = field(onto, "oopsCheck", OopsCheck.class);
            ChecksPanel ontoChecksTab = field(onto, "checksPanel", ChecksPanel.class);
            check(waitFor(() -> ontoOops.state() == OopsCheck.State.DONE) && !ontoOops.pitfalls().isEmpty()
                            && findButtonStarting(ontoChecksTab, "Ask NeOn-GPT") == null,
                    "an Ontogenia draft shows P19 but offers no repair (Ontogenia does not repair with OOPS!)");
            String source = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
            check(source.contains("PayloadGate.confirmAndCheck(this, context, prompts[0], prompts[1])"),
                    "the repair request passes \"confirm before sending\" and the key and endpoint checks");
        } finally {
            model.stop(0);
            OopsConsent.forTests = null;
            OopsCheck.transportForTests = null;
        }
    }

    private static ChangeProposal field0(CopilotWorkspace ws) {
        try {
            return field(ws, "activeProposal", ChangeProposal.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Since 0.9.29: the Copilot mark drawn in code, and "Working on your request…" that keeps changing. */
    /** Since 0.9.30: "CQs" and "Manchester Syntax", Gemini 3.7 Flash by default, and "Set up your AI model first". */
    private static void modelSetup030() throws Exception {
        check(CopilotWorkspace.CQS_TITLE.equals("CQs") && CopilotWorkspace.SYNTAX_TITLE.equals("Manchester Syntax"),
                "the tabs are \"CQs\" and \"Manchester Syntax\"");
        String workspace = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        check(workspace.contains("\"The competency questions (CQs) your ontology should answer: written by NeOn-GPT, including \"")
                        && workspace.contains("+ \"your edits from the review window\"")
                        && !workspace.contains("NeOn-GPT wrote in its second stage"),
                "the CQs tooltip says the user's edits are included");
        // Since 0.9.31 (user's choice): GPT-5.6 Luna.
        check(com.example.protege.copilot.llm.LlmProvider.OPENROUTER.defaultModel().equals("openai/gpt-5.6-luna"),
                "choosing OpenRouter starts with GPT-5.6 Luna");

        final boolean[] ready = {false};
        java.util.function.Predicate<CopilotContext> realCheck = ModelSetup.readyCheck;
        ModelSetup.readyCheck = context -> ready[0];
        try {
            CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
            javax.swing.JPanel bar = field(ws, "setupBar", javax.swing.JPanel.class);
            JButton plain = field(ws, "settingsButton", JButton.class);
            JButton blue = field(ws, "settingsSetupButton", JButton.class);
            JButton open = field(ws, "setupOpenButton", JButton.class);
            JButton close = field(ws, "setupCloseButton", JButton.class);
            javax.swing.JLabel text = field(ws, "setupText", javax.swing.JLabel.class);
            CopilotContext context = field(ws, "context", CopilotContext.class);
            GuidedTour tour = field(ws, "tour", GuidedTour.class);
            tour.setStore(GuidedTour.SeenStore.memory(true));
            int[] opened = {0};
            context.setSettingsOpener(() -> opened[0]++);
            Method start = CopilotWorkspace.class.getDeclaredMethod("startSetupBar");
            Method refresh = CopilotWorkspace.class.getDeclaredMethod("refreshSetupBar");
            start.setAccessible(true);
            refresh.setAccessible(true);
            Runnable doRefresh = () -> { try { refresh.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } };

            check(!bar.isVisible(), "the bar waits until the view is first on screen");
            SwingUtilities.invokeAndWait(() -> { try { start.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            check(bar.isVisible() && text.getText().equals("⚠  " + ModelSetup.MESSAGE)
                            && ModelSetup.MESSAGE.equals("Set up your AI model first. The Copilot can't do anything without it.")
                            && open.getText().equals("Open Model & Settings") && close.getText().equals("×"),
                    "no model: the amber bar says so, with Open Settings and ×");
            check(blue.isVisible() && !plain.isVisible() && blue.getText().equals("Model & Settings"),
                    "no model: the top bar's Settings… is the blue one");
            SwingUtilities.invokeAndWait(open::doClick);
            SwingUtilities.invokeAndWait(blue::doClick);
            check(opened[0] == 2, "Open Settings and the blue Settings… open Settings");

            setField(ws, "settingsShowing", true);
            SwingUtilities.invokeAndWait(doRefresh);
            check(!bar.isVisible(), "the bar goes while Settings is open");
            setField(ws, "settingsShowing", false);
            SwingUtilities.invokeAndWait(doRefresh);
            check(bar.isVisible(), "Settings closed and still no model: the bar comes back");

            // The tour: no bar while it runs. Since 0.9.32 its last card's Next opens Model & Settings, and the tour
            // goes on there (11 + 4 cards); with no model, the very last button is "Set up my model ›".
            SwingUtilities.invokeAndWait(tour::start);
            check(tour.isActive() && !bar.isVisible(), "no bar while the tour runs");
            int last = tour.steps().size() - 1;
            SwingUtilities.invokeAndWait(() -> tour.show(last));
            check(tour.nextButton().getText().equals("Next ▸") && tour.counterText().equals("11 of 15"),
                    "the workspace's last card goes on: " + tour.nextButton().getText() + ", " + tour.counterText());
            javax.swing.JButton skipButton = field(field(tour, "callout", Object.class), "skip", javax.swing.JButton.class);
            check(skipButton.isVisible(), "Skip is there, since more cards follow");
            check(tour.steps().get(last).text.startsWith("Set up your model here before anything else")
                            && tour.steps().get(last).text.contains("Next opens Model & Settings"),
                    "the last card says to set up the model first, and that Next opens Model & Settings");
            GuidedTour inSettings = field(ws, "settingsTour", GuidedTour.class);
            SwingUtilities.invokeAndWait(inSettings::start);
            check(inSettings.counterText().equals("12 of 15") && inSettings.steps().get(0).text.contains("GPT-5.6 Luna"),
                    "the Settings cards count on (" + inSettings.counterText() + ") and name the default model");
            int settingsLast = inSettings.steps().size() - 1;
            SwingUtilities.invokeAndWait(() -> inSettings.show(settingsLast));
            javax.swing.JButton settingsSkip = field(field(inSettings, "callout", Object.class), "skip", javax.swing.JButton.class);
            check(inSettings.counterText().equals("15 of 15") && inSettings.nextButton().getText().equals("Set up my model ›")
                            && !settingsSkip.isVisible(),
                    "no model: the very last button reads \"Set up my model ›\", without Skip: " + inSettings.nextButton().getText());
            SwingUtilities.invokeAndWait(inSettings::next);
            check(!inSettings.isActive(), "it ends the tour (Settings stays open at the model)");
            int before = opened[0];
            SwingUtilities.invokeAndWait(tour::next);
            check(!tour.isActive() && opened[0] == before + 1 && bar.isVisible(),
                    "Next on the workspace's last card ends that part and opens Model & Settings");
            SwingUtilities.invokeAndWait(tour::start);
            SwingUtilities.invokeAndWait(tour::skip);
            check(opened[0] == before + 1 && bar.isVisible(), "Skip ends the tour without opening Settings; the bar shows");

            // × hides it until Protégé starts again, also for a new workspace (Start over).
            SwingUtilities.invokeAndWait(close::doClick);
            check(!bar.isVisible(), "× hides the bar");
            SwingUtilities.invokeAndWait(doRefresh);
            CopilotWorkspace again = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
            SwingUtilities.invokeAndWait(() -> { try { start.invoke(again); } catch (Exception e) { throw new RuntimeException(e); } });
            check(!bar.isVisible() && !field(again, "setupBar", javax.swing.JPanel.class).isVisible()
                            && field(again, "settingsSetupButton", JButton.class).isVisible(),
                    "after ×, no bar until Protégé restarts (the blue Settings… stays)");
            setField(ws, "setupBarClosed", false);

            // A model is set up. Since 0.9.31 the bar still shows at every start, as a note to check
            // the model, until Settings has been opened once (or ×); Settings… is the plain one.
            ready[0] = true;
            setField(ws, "modelChecked", false);
            SwingUtilities.invokeAndWait(doRefresh);
            check(bar.isVisible() && plain.isVisible() && !blue.isVisible()
                            && text.getText().startsWith("ⓘ  " + ModelSetup.CHECK_PREFIX)
                            && text.getText().contains(context.llm().settings().provider().label())
                            && text.getText().contains(context.llm().settings().model()),
                    "with a model: at the start the bar asks to check it (" + text.getText() + "), Settings… is plain");
            SwingUtilities.invokeAndWait(() -> { try {
                Method mark = CopilotWorkspace.class.getDeclaredMethod("markModelChecked");
                mark.setAccessible(true);
                mark.invoke(ws);
                refresh.invoke(ws);
            } catch (Exception e) { throw new RuntimeException(e); } });
            check(!bar.isVisible(), "once Settings has been opened, the check note goes for this Protégé session");
            String ws031 = new String(Files.readAllBytes(Paths.get(
                    "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
            check(ws031.split("markModelChecked\\(\\);", -1).length - 1 == 2, "both ways of opening Settings count as checked");
            SwingUtilities.invokeAndWait(tour::start);
            SwingUtilities.invokeAndWait(() -> tour.show(last));
            check(tour.nextButton().getText().equals("Next ▸"), "with a model too, the workspace's last card goes on to Settings");
            int now = opened[0];
            SwingUtilities.invokeAndWait(tour::next);
            check(opened[0] == now + 1, "and its Next opens Model & Settings");
            // Not clicked: Finish closes Settings, which saves the model settings to this computer's preferences.
            SwingUtilities.invokeAndWait(inSettings::start);
            SwingUtilities.invokeAndWait(() -> inSettings.show(settingsLast));
            check(inSettings.nextButton().getText().equals("Finish"), "with a model the very last button says Finish");
            SwingUtilities.invokeAndWait(inSettings::skip);
        } finally {
            ModelSetup.readyCheck = realCheck;
        }

        // Every button that needs the model shows the same message with Open Settings, before anything else.
        String gate = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/PayloadGate.java")), StandardCharsets.UTF_8);
        String chat = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/ChatPanel.java")), StandardCharsets.UTF_8);
        String analysis = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java")), StandardCharsets.UTF_8);
        String requirements = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/RequirementsPanel.java")), StandardCharsets.UTF_8);
        check(gate.contains("if (!ModelSetup.check(parent, context))") && !gate.contains("Open the Settings tab"),
                "every model request passes the same check (no more \"Open the Settings tab\")");
        check(chat.contains("if (!ModelSetup.check(this, context))") && !chat.contains("No LLM provider is configured"),
                "chat Send asks the same way and keeps what was typed");
        int generate = analysis.indexOf("private void generateOntology()");
        int guard = analysis.indexOf("if (!ModelSetup.check(this, context))", generate);
        int neon = analysis.indexOf("runNeonGpt(method);", generate);
        check(generate > 0 && guard > generate && guard < neon, "Generate asks before any run window opens");
        int review = requirements.indexOf("private void runModelReview()");
        int recommend = requirements.indexOf("private void runRecommendation()");
        check(requirements.indexOf("PayloadGate.confirmAndCheck", review) > review
                        && requirements.substring(recommend, review).indexOf("PayloadGate") < 0,
                "Ask the model to review passes the check; Recommend a method uses local rules and needs no model");
    }

    /** Since 0.9.30: the page describes the method picked under "Method to use", with its paper. */
    private static void methodChoiceText030() throws Exception {
        CopilotProject project = new CopilotProject();
        project.requirements().setTitle("Bike rental");
        project.requirements().setDomain("Bicycle rental");
        project.requirements().setDescription("Customers rent bicycles from stations. Each rental has a start and an "
                + "end station, a bike and a price. Bikes need maintenance.");
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), null, null);
        RequirementsPanel panel = field(ws, "requirementsPanel", RequirementsPanel.class);
        MarkdownPane report = field(panel, "report", MarkdownPane.class);
        JComboBox<?> choice = panel.methodChoice();
        SwingUtilities.invokeAndWait(() -> panel.recommendButton().doClick());
        String recommended = com.example.protege.copilot.analysis.MethodRecommender.recommendedMethodName(project);
        check(recommended != null && report.markdown().startsWith("# Recommended now: " + recommended),
                "Recommend shows the recommended method: " + recommended);
        Methodology rec = Methodology.findByName(recommended);
        Methodology other = null;
        for (int i = 0; i < choice.getItemCount(); i++) {
            Methodology m = Methodology.findByName(String.valueOf(choice.getItemAt(i)));
            if (m != null && !m.name().equals(recommended) && !m.citations().isEmpty()
                    && !m.citations().get(0).equals(rec.citations().isEmpty() ? "" : rec.citations().get(0))) other = m;
        }
        final Methodology picked = other;
        check(picked != null, "another method with its own paper to pick");
        SwingUtilities.invokeAndWait(() -> choice.setSelectedItem(picked.name()));
        String page = report.markdown();
        check(page.startsWith("# Your choice: " + picked.name()) && page.contains(picked.citations().get(0))
                        && page.contains(picked.oneLiner()),
                "picking " + picked.name() + " shows its description and paper: " + page.substring(0, Math.min(160, page.length())));
        check(rec.citations().isEmpty() || !page.contains(rec.citations().get(0)),
                "the recommended method's paper is gone from the page");
        check(field(panel, "reportTitle", javax.swing.JLabel.class).getText().equals("Your choice"),
                "the heading above says \"Your choice\", not \"Recommendation\"");
        check(page.contains("**Recommended for your inputs:** " + recommended) && page.contains("Not yet approved"),
                "one line still names the recommendation; not approved yet");
        project.setApprovedMethod(picked.name());
        SwingUtilities.invokeAndWait(() -> choice.setSelectedItem(picked.name()));
        check(report.markdown().contains("> **Approved:** " + picked.name()), "after Approve the page says so");
        project.setApprovedMethod("");
        SwingUtilities.invokeAndWait(() -> choice.setSelectedItem(recommended));
        check(report.markdown().startsWith("# Recommended now: " + recommended)
                        && field(panel, "reportTitle", javax.swing.JLabel.class).getText().equals("Recommendation"),
                "picking the recommended method again shows the recommendation, under \"Recommendation\"");
        String analysis = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java")), StandardCharsets.UTF_8);
        check(analysis.contains("Click the blue ▶ button above to run the method you approved in step 1. ")
                        && !analysis.contains("then click Run here."),
                "step 3's empty page says it as the tutorial does (the button's name changes after Approve)");
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/RequirementsPanel.java")), StandardCharsets.UTF_8);
        int approve = source.indexOf("private void approveSelectedMethod()");
        check(source.indexOf("showRecommendation();", approve) > approve
                        && source.contains("MethodRecommender.briefFor(context.project(), String.valueOf(selected))"),
                "Approve refreshes the page for the approved method");
    }

    /**
     * Since 0.9.30: with Ontogenia's suggested patterns on a laptop-sized step 2, the
     * Content box was squeezed to nothing, so CQs were typed into Name and Ontogenia got none. Now the page scrolls.
     */
    private static void ontogeniaInputsRoom030() throws Exception {
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.ONTOGENIA.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), null, null);
        InputsPanel inputs = field(ws, "inputsPanel", InputsPanel.class);
        Method add = InputsPanel.class.getDeclaredMethod("addArtifact",
                com.example.protege.copilot.model.InputType.class, String.class, String.class);
        add.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try {
                inputs.setOntogeniaMode(true);
                add.invoke(inputs, com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, null, null);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        javax.swing.JPanel slot = field(inputs, "suggestionsSlot", javax.swing.JPanel.class);
        check(slot.isVisible(), "Ontogenia's suggested patterns are shown under the inputs");
        javax.swing.JPanel content = field(inputs, "contentHolder", javax.swing.JPanel.class);
        javax.swing.JTextArea typed = field(inputs, "contentArea", javax.swing.JTextArea.class);
        UiUtils.FillOrScrollPanel page = field(inputs, "page", UiUtils.FillOrScrollPanel.class);
        Method responsive = InputsPanel.class.getDeclaredMethod("applyResponsiveLayout");
        responsive.setAccessible(true);
        // As in the report: Protégé tall first, then shorter, with list and editor stacked (narrow), then wide.
        for (int[] size : new int[][]{{600, 1000}, {560, 560}, {520, 450}, {600, 650}, {1000, 600}, {1200, 1100}}) {
            SwingUtilities.invokeAndWait(() -> {
                inputs.setSize(size[0], size[1]);
                for (int pass = 0; pass < 3; pass++) {
                    layoutTree(inputs);
                    try { responsive.invoke(inputs); } catch (Exception e) { throw new RuntimeException(e); }
                }
            });
            java.awt.Container viewport = page.getParent();
            boolean scrolls = page.getHeight() > viewport.getHeight();
            check(content.getHeight() >= 120,
                    size[0] + " × " + size[1] + ": the Content box keeps room to type (" + content.getHeight() + " px; page "
                            + page.getHeight() + " in " + viewport.getHeight() + ", " + (scrolls ? "scrolls" : "fits") + ")");
            if (size[1] <= 520) check(scrolls, size[0] + " × " + size[1] + ": a short step 2 scrolls instead of squeezing");
        }
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/InputsPanel.java")), StandardCharsets.UTF_8);
        check(source.contains("if (presetContent == null || presetContent.isEmpty()) focusContent();")
                        && source.contains("box.requestFocusInWindow();"),
                "after Add… the cursor goes into the Content box, not Name");
        check(typed.isEditable() && typed.isEnabled(), "the Content box takes typing for a new CQ input");
    }

    /**
     * Since 0.9.31: a Direct NL→OWL draft stopped when the user went to step 2 (Inputs) and back while
     * it ran, and had to be run again. Now it keeps running and arrives in step 4.
     */
    private static void directRunKeepsGoing031() throws Exception {
        String ttl = "@prefix : <http://example.org/bikes#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Bike a owl:Class .\n:Station a owl:Class .\n";
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        com.sun.net.httpserver.HttpServer model = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/api/chat", ex -> {
            calls.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            try { Thread.sleep(2500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            String content = ttl.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
            byte[] reply = ("{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"" + content
                    + "\"},\"done\":true,\"done_reason\":\"stop\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, reply.length);
            ex.getResponseBody().write(reply);
            ex.close();
        });
        model.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        model.start();
        // The draft is saved under ~/Documents/OntologyCopilot/generated: a temporary home, not the user's.
        String realHome = System.getProperty("user.home");
        java.nio.file.Path home = Files.createTempDirectory("copilot-direct-run");
        System.setProperty("user.home", home.toString());
        try {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(Methodology.DIRECT_NL_OWL.name());
            project.requirements().setDomain("Bike rental");
            project.requirements().setDescription("Customers rent bikes at stations.");
            LlmService llm = new LlmService();
            llm.settings().setEndpoint("http://127.0.0.1:" + model.getAddress().getPort() + "/api/chat");
            CopilotWorkspace ws = new CopilotWorkspace(project, llm, realApplyManager(target), null);
            AnalysisPanel analysis = field(ws, "analysisPanel", AnalysisPanel.class);
            SwingUtilities.invokeAndWait(() -> ws.goToStep(2));
            SwingUtilities.invokeAndWait(() -> analysis.generateButton().doClick());
            check(waitFor(() -> calls.get() == 1), "the draft request went out");
            SwingUtilities.invokeAndWait(() -> ws.goToStep(1));
            Thread.sleep(400);
            SwingUtilities.invokeAndWait(() -> ws.goToStep(2));
            check(analysis.generateButton().getText().equals("■ Stop"), "back on step 3 while it runs: it shows ■ Stop");
            boolean arrived = waitFor(() -> {
                try { return field(ws, "activeProposal", ChangeProposal.class) != null; } catch (Exception e) { return false; }
            });
            check(arrived && calls.get() == 1,
                    "leaving step 3 and coming back while Direct NL→OWL runs: the draft still arrives (calls " + calls.get() + ")");
            JComboBox<?> steps = field(ws, "workflow", JComboBox.class);
            JTextArea summary = field(analysis, "summaryArea", JTextArea.class);
            check(steps.getSelectedIndex() == 3 && summary.getText().startsWith("Done. 2 change(s) are waiting in step 4"),
                    "when it arrives, step 4 opens and step 3 says the draft is waiting there");
        } finally {
            System.setProperty("user.home", realHome);
            model.stop(0);
        }
    }

    /**
     * Since 0.9.31: a panel stops only its own model request. cancelCurrent stopped whatever was submitted last, so a
     * Change Explanation stopping itself could stop a Direct NL→OWL draft queued after it.
     */
    private static void ownRequestCancel031() throws Exception {
        com.sun.net.httpserver.HttpServer model = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/api/chat", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("SLOW")) {
                try { Thread.sleep(4000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            byte[] reply = ("{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},"
                    + "\"done\":true,\"done_reason\":\"stop\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            try {
                ex.sendResponseHeaders(200, reply.length);
                ex.getResponseBody().write(reply);
            } catch (java.io.IOException ignored) {
                // The client gave up (cancelled).
            }
            ex.close();
        });
        model.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        model.start();
        try {
            LlmService llm = new LlmService();
            llm.settings().setEndpoint("http://127.0.0.1:" + model.getAddress().getPort() + "/api/chat");
            java.util.concurrent.atomic.AtomicReference<String> first = new java.util.concurrent.atomic.AtomicReference<>("");
            java.util.concurrent.atomic.AtomicReference<String> second = new java.util.concurrent.atomic.AtomicReference<>("");
            java.util.concurrent.Future<?> explanation = llm.completeAsync("s", "SLOW explanation",
                    first::set, error -> first.set("error"));
            Thread.sleep(300);
            llm.completeAsync("s", "the draft", second::set, error -> second.set("error: " + error));
            llm.cancel(explanation);
            check(waitFor(() -> "ok".equals(second.get())),
                    "stopping one request leaves the next one running (it answered: " + second.get() + ")");
            check(!"ok".equals(first.get()), "the stopped request gives no answer");
        } finally {
            model.stop(0);
        }
        String explanationSource = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/ExplanationPanel.java")), StandardCharsets.UTF_8);
        String analysisSource = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java")), StandardCharsets.UTF_8);
        check(explanationSource.contains("context.llm().cancel(request);")
                        && !explanationSource.contains("cancelCurrent()"),
                "Change Explanation stops only its own request");
        check(analysisSource.contains("context.llm().cancel(generationRequest);")
                        && !analysisSource.contains("cancelCurrent()"),
                "step 3 stops only its own request");
    }

    /** A model manager that records save / new / remove, for Start over (Protégé's own is not available headless). */
    private static OWLModelManager startOverManager(org.semanticweb.owlapi.model.OWLOntologyManager m,
            OWLOntology[] active, List<String> log, boolean failSave) {
        return (OWLModelManager) java.lang.reflect.Proxy.newProxyInstance(OWLModelManager.class.getClassLoader(),
                new Class<?>[]{OWLModelManager.class}, (proxy, method, a) -> {
                    switch (method.getName()) {
                        case "getActiveOntology": return active[0];
                        case "getOWLOntologyManager": return m;
                        case "save":
                            if (failSave) throw new org.semanticweb.owlapi.model.OWLOntologyStorageException("disk full");
                            m.saveOntology((OWLOntology) a[0]);
                            log.add("save");
                            return null;
                        case "createNewOntology":
                            OWLOntology fresh = m.createOntology((org.semanticweb.owlapi.model.OWLOntologyID) a[0]);
                            active[0] = fresh;
                            log.add("new " + fresh.getOntologyID().getOntologyIRI().get());
                            return fresh;
                        case "setActiveOntology": active[0] = (OWLOntology) a[0]; return null;
                        case "removeOntology": m.removeOntology((OWLOntology) a[0]); log.add("remove"); return true;
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == a[0];
                        case "toString": return "start-over manager";
                    }
                    Class<?> r = method.getReturnType();
                    return r == boolean.class ? false : r == int.class ? 0 : null;
                });
    }

    /**
     * Since 0.9.31: Start over saves the ontology (its own file, or a copy under
     * Documents/OntologyCopilot/ontologies), opens a new, empty one and says where the old one is.
     */
    private static void startOverSaves031() throws Exception {
        String realHome = System.getProperty("user.home");
        java.nio.file.Path home = Files.createTempDirectory("copilot-start-over");
        System.setProperty("user.home", home.toString());
        try {
            org.semanticweb.owlapi.model.OWLOntologyManager m = OWLManager.createOWLOntologyManager();
            org.semanticweb.owlapi.model.OWLDataFactory df = m.getOWLDataFactory();
            // 1. Never saved (an untitled ontology with a web IRI): a copy in Documents/OntologyCopilot/ontologies.
            OWLOntology bikes = m.createOntology(IRI.create("http://example.org/bike-rental"));
            m.addAxiom(bikes, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create("http://example.org/bike-rental#Bike"))));
            OWLOntology[] active = {bikes};
            List<String> log = new java.util.ArrayList<>();
            StartOverSaver.Result r = StartOverSaver.saveAndOpenNew(startOverManager(m, active, log, false));
            check(r.savedTo != null && !r.ownFile && r.savedTo.startsWith(home.resolve("Documents/OntologyCopilot/ontologies"))
                            && r.savedTo.getFileName().toString().matches("bike-rental-\\d{8}-\\d{6}\\.owl")
                            && Files.exists(r.savedTo),
                    "an ontology without a file is saved as Documents/OntologyCopilot/ontologies/bike-rental-<date-time>.owl: " + r.savedTo);
            OWLOntology reread = OWLManager.createOWLOntologyManager().loadOntologyFromOntologyDocument(r.savedTo.toFile());
            check(reread.getAxiomCount() == 1, "the saved copy holds the ontology (" + reread.getAxiomCount() + " axiom)");
            check(active[0] != bikes && active[0].getAxiomCount() == 0 && !m.contains(bikes.getOntologyID())
                            && log.size() == 2 && log.get(0).startsWith("new http://www.semanticweb.org/")
                            && log.get(0).contains("/untitled-ontology-") && log.get(1).equals("remove"),
                    "a new, empty ontology is active and the old one is unloaded: " + log);
            // 2. Already has a file: saved there, as File ▸ Save does.
            java.nio.file.Path own = home.resolve("mine.owl");
            OWLOntology mine = m.createOntology(IRI.create("http://example.org/mine"));
            m.addAxiom(mine, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create("http://example.org/mine#A"))));
            m.setOntologyDocumentIRI(mine, IRI.create(own.toUri()));
            active[0] = mine;
            log.clear();
            r = StartOverSaver.saveAndOpenNew(startOverManager(m, active, log, false));
            check(r.ownFile && r.savedTo.equals(own) && log.get(0).equals("save") && Files.exists(own),
                    "an ontology with a file is saved to that file: " + r.savedTo + " " + log);
            // 3. Empty: nothing saved, a new one opens.
            OWLOntology empty = active[0];
            log.clear();
            r = StartOverSaver.saveAndOpenNew(startOverManager(m, active, log, false));
            check(r.savedTo == null && active[0] != empty && !log.contains("save"),
                    "an empty ontology is not saved; a new one opens: " + log);
            // 4. Saving fails: nothing else happens.
            OWLOntology keep = m.createOntology(IRI.create("http://example.org/keep"));
            m.addAxiom(keep, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create("http://example.org/keep#K"))));
            m.setOntologyDocumentIRI(keep, IRI.create(home.resolve("keep.owl").toUri()));
            active[0] = keep;
            log.clear();
            boolean failed = false;
            try {
                StartOverSaver.saveAndOpenNew(startOverManager(m, active, log, true));
            } catch (Exception e) {
                failed = true;
            }
            check(failed && active[0] == keep && m.contains(keep.getOntologyID()) && log.isEmpty(),
                    "when saving fails, the ontology stays open and nothing new is created: " + log);
        } finally {
            System.setProperty("user.home", realHome);
        }
        String workspace = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        check(workspace.contains("Your ontology is saved first, then a new, empty ontology opens.")
                        && workspace.contains("\"Your previous ontology is saved in:\\n\" + saved.savedTo")
                        && workspace.contains("mac ? \"Show in Finder\" : \"Show the folder\"")
                        && !workspace.contains("Your ontology stays as it is (Edit ▸ Undo still works)"),
                "Start over says what happens first, and where the old ontology is after, with Show in Finder");
    }

    /**
     * Since 0.9.31: step 1's two fields read "Ontology engineering methodology (optional)" (with ⓘ)
     * and "LLM-based Ontology Generation Method"; step 2 offers only what the method reads; the CQ box is "CQs (one
     * per line)" right under Kind; there is no Name field (automatic names).
     */
    private static void inputsAndNames031() throws Exception {
        String requirements = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/RequirementsPanel.java")), StandardCharsets.UTF_8);
        check(RequirementsPanel.METHODOLOGY_LABEL.equals("Ontology engineering methodology (optional)")
                        && RequirementsPanel.METHODOLOGY_INFO.equals("Only used to recommend a generation method below.")
                        && RequirementsPanel.GENERATION_METHOD_LABEL.equals("LLM-based Ontology Generation Method")
                        && requirements.contains("builder.add(\"<html>Ontology engineering<br>methodology (optional)</html>\"")
                        && requirements.contains("UiUtils.infoIcon(METHODOLOGY_LABEL, METHODOLOGY_INFO)")
                        && !requirements.contains("builder.add(\"Methodology\"") && !requirements.contains("\"Method to use:\""),
                "step 1: \"Ontology engineering methodology (optional)\" with ⓘ, \"LLM-based Ontology Generation Method\"");
        java.util.Map<String, List<com.example.protege.copilot.model.InputType>> expected = new java.util.LinkedHashMap<>();
        expected.put(Methodology.DIRECT_NL_OWL.name(), java.util.Arrays.asList(com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS,
                com.example.protege.copilot.model.InputType.USER_STORIES, com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT));
        expected.put(Methodology.NEON_GPT.name(), java.util.Arrays.asList(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT,
                com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT, com.example.protege.copilot.model.InputType.USER_STORIES));
        expected.put(Methodology.RIGOR.name(), java.util.Arrays.asList(com.example.protege.copilot.model.InputType.DB_SCHEMA,
                com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT, com.example.protege.copilot.model.InputType.USER_STORIES,
                com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT));
        expected.put(Methodology.ONTOGENIA.name(), java.util.Arrays.asList(com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS,
                com.example.protege.copilot.model.InputType.DESIGN_PATTERNS, com.example.protege.copilot.model.InputType.USER_STORIES));
        for (java.util.Map.Entry<String, List<com.example.protege.copilot.model.InputType>> e : expected.entrySet()) {
            check(java.util.Arrays.asList(InputsPanel.kindsFor(e.getKey())).equals(e.getValue()),
                    e.getKey() + " is offered only what it reads: " + java.util.Arrays.toString(InputsPanel.kindsFor(e.getKey())));
        }
        // Direct NL→OWL: the tab title, the CQ box, automatic names, and an input it does not read.
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.DIRECT_NL_OWL.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), null, null);
        InputsPanel inputs = field(ws, "inputsPanel", InputsPanel.class);
        Method add = InputsPanel.class.getDeclaredMethod("addArtifact",
                com.example.protege.copilot.model.InputType.class, String.class, String.class);
        add.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try {
                ws.goToStep(1);
                add.invoke(inputs, com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, null, null);
                add.invoke(inputs, com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, null, null);
            } catch (Exception ex) { throw new RuntimeException(ex); }
        });
        JTabbedPane step2 = field(inputs, "step2Tabs", JTabbedPane.class);
        String title = step2.getTitleAt(step2.getTabCount() - 1);
        check(title.equals("Supporting inputs (optional)"), "Direct NL→OWL's step 2 tab no longer says \"ontology reuse\": " + title);
        List<String> names = new java.util.ArrayList<>();
        for (com.example.protege.copilot.model.InputArtifact a : project.inputs()) names.add(a.name());
        check(names.equals(java.util.Arrays.asList("Competency questions 1", "Competency questions 2")),
                "inputs are named automatically: " + names);
        javax.swing.JLabel boxLabel = field(inputs, "contentLabel", javax.swing.JLabel.class);
        check(boxLabel.getText().equals("CQs (one per line)"), "the CQ box is labelled \"CQs (one per line)\": " + boxLabel.getText());
        JTextArea kindHint = field(inputs, "typeHint", JTextArea.class);
        check(kindHint.getLineWrap() && kindHint.getText().startsWith("One question per line"),
                "the hint under Kind wraps instead of being cut off");
        String inputsSource = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/InputsPanel.java")), StandardCharsets.UTF_8);
        check(!inputsSource.contains("builder.add(\"Name\", nameField"), "there is no Name field in the editor");
        com.example.protege.copilot.model.InputArtifact reuse = new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT, "FOAF", "@prefix foaf: <http://xmlns.com/foaf/0.1/> .");
        check(inputs.notUsedNote(reuse).equals("not used by Direct NL→OWL"),
                "an ontology to reuse, kept from another method, is marked \"not used by Direct NL→OWL\"");
    }

    private static void layoutTree(java.awt.Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof java.awt.Container) layoutTree((java.awt.Container) child);
        }
    }

    private static void markAndWorking029() throws Exception {
        for (int size : new int[]{16, 18, 24, 32, 64, 96}) {
            CopilotMark mark = CopilotMark.icon(size);
            check(mark.simplified() == (size < 32), size + " px: the simple mark below 32 px, the full one from 32");
            for (int scale : new int[]{1, 2}) {
                java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size * scale, mark.getIconHeight() * scale,
                        java.awt.image.BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D g = img.createGraphics();
                g.scale(scale, scale);
                mark.paintIcon(null, g, 0, 0);
                g.dispose();
                int ring = 0;
                int teal = 0;
                int purple = 0;
                for (int y = 0; y < img.getHeight(); y++) {
                    for (int x = 0; x < img.getWidth(); x++) {
                        int rgb = img.getRGB(x, y);
                        if ((rgb >>> 24) < 200) continue;
                        java.awt.Color c = new java.awt.Color(rgb);
                        if (Math.abs(c.getRed() - 2) < 30 && Math.abs(c.getGreen() - 47) < 30 && Math.abs(c.getBlue() - 104) < 30) ring++;
                        if (Math.abs(c.getRed() - 0) < 30 && Math.abs(c.getGreen() - 157) < 30 && Math.abs(c.getBlue() - 153) < 30) teal++;
                        if (Math.abs(c.getRed() - 114) < 30 && Math.abs(c.getGreen() - 82) < 30 && Math.abs(c.getBlue() - 217) < 30) purple++;
                    }
                }
                check(ring > 0 && teal > 0 && purple > 0, size + " px @" + scale + "x: ring, teal and purple dots show (ring "
                        + ring + ", teal " + teal + ", purple " + purple + ")");
            }
        }
        String first = Working.textAt(Working.MODEL, 0);
        String later = Working.textAt(Working.MODEL, 4);
        String much = Working.textAt(Working.MODEL, 100);
        check(first.equals("Working on your request… (0 s)"), "it says at once that it works, counting from 0 s: " + first);
        check(!later.startsWith(first) && later.endsWith("(4 s)"), "after a few seconds the words change and count: " + later);
        check(much.endsWith("(100 s)") && (much.startsWith("Still working") || much.startsWith("Almost there")),
                "after the last phrase it keeps changing between the last two: " + much);
        check(!Working.textAt(Working.MODEL, 99).equals(Working.textAt(Working.MODEL, 102).replace("(102 s)", "(99 s)")),
                "never the same words for long");
        javax.swing.JButton button = new javax.swing.JButton("Suggest");
        Working on = Working.on(button, Working.MODEL);
        check(!button.isEnabled() && button.getText().startsWith("Working on your request"), "a button shows it and waits");
        on.stop();
        check(button.isEnabled() && button.getText().equals("Suggest"), "and gets its own text back");
        String chat = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/ChatPanel.java")),
                StandardCharsets.UTF_8);
        String workspace = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        check(chat.contains("who.setIcon(CopilotMark.icon(16))") && chat.contains("Working.onReply(pending, headers.get(pending), Working.MODEL)")
                        && !chat.contains("pending.setText(\"Thinking…\")"),
                "chat replies carry the mark, and the reply bubble keeps changing instead of \"Thinking…\"");
        check(workspace.contains("CopilotMark.icon(20)") && !workspace.contains("\"✦  Ontology Copilot"),
                "the top bar shows the mark instead of ✦");
        for (String file : new String[]{"ExplanationPanel", "InputsPanel", "RequirementsPanel", "PatternSuggestionsPanel",
                "SettingsPanel", "RdflibSetup", "ChangePreviewPanel", "AnalysisPanel", "PatternSearchDialog"}) {
            String code = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/" + file + ".java")),
                    StandardCharsets.UTF_8);
            check(code.contains("Working."), file + " uses the changing \"Working…\" text for its slow action");
        }
    }

    /** Since 0.9.33: step 1's "What do you already have?" and the recommendation rules. */
    private static void whatYouHave033() throws Exception {
        com.example.protege.copilot.model.InputType[] kinds = RequirementsPanel.HAVE_KINDS;
        com.example.protege.copilot.model.InputType SCHEMA = com.example.protege.copilot.model.InputType.DB_SCHEMA;
        com.example.protege.copilot.model.InputType PATTERNS = com.example.protege.copilot.model.InputType.DESIGN_PATTERNS;
        com.example.protege.copilot.model.InputType ONTOLOGIES = com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT;
        int combos = 0;
        for (int mask = 0; mask < 64; mask++) {
            java.util.List<com.example.protege.copilot.model.InputType> ticked = new java.util.ArrayList<>();
            for (int i = 0; i < 6; i++) if ((mask & (1 << i)) != 0) ticked.add(kinds[i]);
            if (ticked.contains(PATTERNS) && ticked.contains(ONTOLOGIES)) continue;
            combos++;
            for (com.example.protege.copilot.model.ProjectRequirements.Methodology way
                    : com.example.protege.copilot.model.ProjectRequirements.Methodology.values()) {
                CopilotProject project = new CopilotProject();
                project.requirements().setDomain("bike sharing");
                project.requirements().setMethodology(way);
                project.requirements().setHave(ticked);
                String name = com.example.protege.copilot.analysis.MethodRecommender.recommendedMethodName(project);
                String expected = ticked.contains(SCHEMA) ? "RIGOR-Lite" : ticked.contains(PATTERNS) ? "Ontogenia"
                        : ticked.contains(ONTOLOGIES) ? "NeOn-GPT" : null;
                String where = ticked + " + " + way;
                check(name != null, "one method is recommended for " + where);
                if (expected != null) check(expected.equals(name), "the rule order decides for " + where + ": " + name);
                if (expected == null && way == com.example.protege.copilot.model.ProjectRequirements.Methodology.NEON)
                    check("NeOn-GPT".equals(name), "with no deciding tick, NeOn methodology gives NeOn-GPT: " + where);
                if (expected == null && way == com.example.protege.copilot.model.ProjectRequirements.Methodology.QUICK_DRAFT
                        && !ticked.contains(com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS))
                    check("Direct NL→OWL".equals(name), "with no deciding tick, a quick draft gives Direct NL→OWL: " + where);
                com.example.protege.copilot.analysis.Methodology method =
                        com.example.protege.copilot.analysis.Methodology.findByName(name);
                java.util.EnumSet<com.example.protege.copilot.model.InputType> reads =
                        com.example.protege.copilot.analysis.MethodRecommender.reads(method);
                String report = com.example.protege.copilot.analysis.MethodRecommender.recommend(project);
                for (com.example.protege.copilot.model.InputType kind : ticked) {
                    String plain = com.example.protege.copilot.analysis.MethodRecommender.plainName(kind);
                    boolean said = report.contains(name + " doesn't use:**") && report.substring(report.indexOf(name + " doesn't use:**"))
                            .split("\n")[0].contains(plain);
                    check(said == !reads.contains(kind), "\"doesn't use\" names exactly what " + name + " leaves out (" + plain + ", " + where + ")");
                }
            }
        }
        check(combos == 48, "48 tick combinations are possible (patterns and ontologies never both): " + combos);

        // A ticked schema is still to add; RIGOR-Lite says it doesn't use design patterns, and Ontogenia does.
        CopilotProject schemaPatterns = new CopilotProject();
        schemaPatterns.requirements().setDomain("music");
        schemaPatterns.requirements().setHave(java.util.Arrays.asList(SCHEMA, PATTERNS));
        String report = com.example.protege.copilot.analysis.MethodRecommender.recommend(schemaPatterns);
        check(report.contains("# Recommended now: RIGOR-Lite") && report.contains("a relational schema (you have it: add it in step 2)")
                        && report.contains("RIGOR-Lite doesn't use:** design patterns (Ontogenia uses them)"),
                "schema + design patterns: RIGOR-Lite, the schema still to add, patterns not used (Ontogenia uses them)");
        check(report.contains("| Relational schema | you have it (ticked); add it in step 2 |"), "the table says it is ticked, not added");
        CopilotProject both = new CopilotProject();
        both.requirements().setHave(java.util.Arrays.asList(PATTERNS, ONTOLOGIES));
        check(both.requirements().has(PATTERNS) && !both.requirements().has(ONTOLOGIES),
                "the model never keeps both design patterns and ontologies to reuse");
        CopilotProject reuse = new CopilotProject();
        reuse.requirements().setHave(java.util.Collections.singleton(ONTOLOGIES));
        CopilotProject patterns = new CopilotProject();
        patterns.requirements().setHave(java.util.Collections.singleton(PATTERNS));
        check(reuse.requirements().toPromptBlock().contains("Reuse policy: Reuse existing ontologies where possible")
                        && patterns.requirements().toPromptBlock().contains("Reuse policy: Reuse ontology design patterns")
                        && !new CopilotProject().requirements().toPromptBlock().contains("Reuse policy"),
                "the model gets the same reuse line as before");

        // An unreadable schema doesn't count.
        CopilotProject unreadable = new CopilotProject();
        unreadable.requirements().setDomain("music");
        unreadable.addInput(new com.example.protege.copilot.model.InputArtifact(SCHEMA, "notes", "tables: artist, album"));
        check(com.example.protege.copilot.analysis.MethodRecommender.decidedByMaterial(unreadable) == null
                        && !"RIGOR-Lite".equals(com.example.protege.copilot.analysis.MethodRecommender.recommendedMethodName(unreadable))
                        && com.example.protege.copilot.analysis.MethodRecommender.recommend(unreadable).contains("added, but it can't be read"),
                "an unreadable schema doesn't make RIGOR-Lite the recommendation, and the table says why");
        check(com.example.protege.copilot.model.InputType.DB_SCHEMA.hint().startsWith("SQL: CREATE TABLE statements")
                        && !com.example.protege.copilot.model.InputType.DB_SCHEMA.hint().contains("plain description"),
                "the schema hint no longer promises a plain description");

        // What each method reads is the same in the recommendation and on the Inputs step.
        for (String m : new String[]{"Direct NL→OWL", "NeOn-GPT", "RIGOR-Lite", "Ontogenia"}) {
            check(new java.util.HashSet<>(java.util.Arrays.asList(InputsPanel.kindsFor(m))).equals(
                    com.example.protege.copilot.analysis.MethodRecommender.reads(
                            com.example.protege.copilot.analysis.Methodology.findByName(m))),
                    m + " reads the same kinds in the recommendation and in step 2");
        }

        // NeOn-GPT runs with only an intended purpose, as the recommendation says.
        CopilotProject purposeOnly = new CopilotProject();
        purposeOnly.requirements().setIntendedPurpose("answer questions about bike rentals");
        com.example.protege.copilot.analysis.NeonGptGenerator.prepare(purposeOnly, "http://example.org/bikes#");

        // The form: ticks, the warning, "(optional)" on every optional field, the ⓘ.
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        RequirementsPanel step1 = field(ws, "requirementsPanel", RequirementsPanel.class);
        javax.swing.JCheckBox ontologies = step1.haveBox(ONTOLOGIES);
        javax.swing.JCheckBox designPatterns = step1.haveBox(PATTERNS);
        SwingUtilities.invokeAndWait(ontologies::doClick);
        SwingUtilities.invokeAndWait(designPatterns::doClick);
        check(ontologies.isSelected() && !designPatterns.isSelected() && step1.haveWarning().isVisible()
                        && step1.haveWarning().getText().equals(RequirementsPanel.BOTH_WARNING)
                        && MissingMark.shown(ontologies) && MissingMark.shown(designPatterns),
                "ticking design patterns after ontologies is refused, with the warning: " + step1.haveWarning().getText());
        SwingUtilities.invokeAndWait(ontologies::doClick);
        SwingUtilities.invokeAndWait(designPatterns::doClick);
        check(!ontologies.isSelected() && designPatterns.isSelected() && !step1.haveWarning().isVisible(),
                "after unticking ontologies, design patterns can be ticked and the warning goes");
        SwingUtilities.invokeAndWait(ontologies::doClick);
        check(!ontologies.isSelected() && step1.haveWarning().getText().equals(RequirementsPanel.BOTH_WARNING)
                        && RequirementsPanel.BOTH_WARNING.equals("⚠ Choose one: Ontologies to reuse or Design patterns. "
                        + "The plugin can't use both together.") && UiUtils.STOP.equals(step1.haveWarning().getForeground()),
                "and the other way round: the same plain warning, in red, without method names");
        SwingUtilities.invokeAndWait(step1::commit);
        CopilotContext context = field(ws, "context", CopilotContext.class);
        check(context.project().requirements().has(PATTERNS) && !context.project().requirements().has(ONTOLOGIES),
                "the ticks are what the recommendation reads");
        List<String> labels = new java.util.ArrayList<>();
        for (Component c : all(step1)) {
            if (c instanceof javax.swing.JLabel && c.getParent() != null && c.getParent().getLayout() instanceof java.awt.GridBagLayout) {
                String text = ((javax.swing.JLabel) c).getText();
                if (text != null && !text.trim().isEmpty()) labels.add(text.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim());
            }
        }
        check(labels.contains("Domain") && labels.contains("Intended purpose (optional)")
                        && labels.contains("What do you already have? (optional)") && !String.join("|", labels).contains("Reuse"),
                "step 1: Intended purpose, the ticks, no Reuse dropdown: " + labels);
        for (String label : labels) {
            if (label.equals("Domain") || label.startsWith("Ontology engineering")) continue;
            check(label.endsWith("(optional)"), "every optional field in step 1 says so: " + label);
        }
        check(RequirementsPanel.PURPOSE_INFO.equals("What the ontology should be used for, e.g. answering questions about "
                + "bike rentals. Files, questions and database schemas are added in step 2."), "the ⓘ, in the user's words");

        // Step 2: ticked kinds first, and what is ticked but not added yet.
        InputsPanel step2 = field(ws, "inputsPanel", InputsPanel.class);
        context.project().requirements().setHave(java.util.Arrays.asList(com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT,
                com.example.protege.copilot.model.InputType.USER_STORIES));
        SwingUtilities.invokeAndWait(() -> step2.setMethod("NeOn-GPT"));
        check(java.util.Arrays.asList(step2.offeredKinds()).equals(java.util.Arrays.asList(
                        com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT, com.example.protege.copilot.model.InputType.USER_STORIES,
                        ONTOLOGIES)),
                "step 2 lists the ticked kinds first: " + java.util.Arrays.asList(step2.offeredKinds()));
        check(ws.tickedNotAdded(com.example.protege.copilot.analysis.Methodology.NEON_GPT).equals("documents about the domain, user stories")
                        || ws.tickedNotAdded(com.example.protege.copilot.analysis.Methodology.NEON_GPT).equals("user stories, documents about the domain"),
                "step 2 says what was ticked but not added: " + ws.tickedNotAdded(com.example.protege.copilot.analysis.Methodology.NEON_GPT));
        String tour = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")),
                StandardCharsets.UTF_8);
        check(tour.contains("\"Say what the ontology is for and tick what you already have, then click \""), "the Step 1 card mentions the ticks");

        // Optional fields elsewhere say so too (since 0.9.33).
        com.example.protege.copilot.model.InputType STORIES = com.example.protege.copilot.model.InputType.USER_STORIES;
        com.example.protege.copilot.model.InputType CQS = com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS;
        com.example.protege.copilot.model.InputType DOCS = com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT;
        check(InputsPanel.kindText(STORIES, "Ontogenia").equals("User stories (optional)")
                        && InputsPanel.kindText(CQS, "Ontogenia").equals("Competency questions")
                        && InputsPanel.kindText(PATTERNS, "Ontogenia").equals("Ontology design patterns")
                        && InputsPanel.kindText(SCHEMA, "RIGOR-Lite").equals("Relational schema")
                        && InputsPanel.kindText(DOCS, "RIGOR-Lite").equals("Domain documentation (optional)")
                        && InputsPanel.kindText(CQS, "Direct NL→OWL").equals("Competency questions (optional)")
                        && InputsPanel.kindText(ONTOLOGIES, "NeOn-GPT").equals("Ontology to reuse (optional)")
                        && InputsPanel.kindText(CQS, "").equals("Competency questions"),
                "step 2's kinds say \"(optional)\" when the approved method can do without them");
        String inputs = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/InputsPanel.java")),
                StandardCharsets.UTF_8);
        for (String label : new String[]{"What this is, and how the Copilot should use it (optional)", "Domain expert persona (optional)",
                "Domain keywords or key phrases, comma-separated (optional)", "Few-shot examples (optional; illustrations, not required CQs)"}) {
            check(inputs.contains("\"" + label + "\""), "step 2 marks it: " + label);
        }
    }

    /** Since 0.9.33: the label language (B), red gaps (A), Find terms to reuse (C), info windows (D, E). */
    private static void languageRedAndWindows033() throws Exception {
        // B: the language is recognised, and the prompts change only when one other than English is chosen.
        check("de".equals(com.example.protege.copilot.llm.LabelLanguage.code("German"))
                        && "de".equals(com.example.protege.copilot.llm.LabelLanguage.code("german, English"))
                        && "de".equals(com.example.protege.copilot.llm.LabelLanguage.code("de"))
                        && "de".equals(com.example.protege.copilot.llm.LabelLanguage.code("Deutsch"))
                        && "it".equals(com.example.protege.copilot.llm.LabelLanguage.code("Italian"))
                        && com.example.protege.copilot.llm.LabelLanguage.code("Elvish").isEmpty()
                        && com.example.protege.copilot.llm.LabelLanguage.code("").isEmpty(),
                "German, german, de and Deutsch are German; an unknown name is nothing");
        String rule = com.example.protege.copilot.llm.LabelLanguage.rule("de");
        check(rule.contains("German") && rule.contains("@de") && rule.contains("rdfs:label") && rule.contains("rdfs:comment")
                        && com.example.protege.copilot.llm.LabelLanguage.rule("en").isEmpty()
                        && com.example.protege.copilot.llm.LabelLanguage.rule("").isEmpty()
                        && "SYS".equals(com.example.protege.copilot.llm.LabelLanguage.withRule("SYS", ""))
                        && "SYS".equals(com.example.protege.copilot.llm.LabelLanguage.withRule("SYS", "en")),
                "the rule names the language and its tag; with none or English the prompt is unchanged: " + rule);
        List<String> sentSystem = new java.util.ArrayList<>();
        com.example.protege.copilot.llm.LlmClient fake = new com.example.protege.copilot.llm.LlmClient() {
            @Override public String complete(String systemPrompt, String userPrompt) { sentSystem.add(systemPrompt); return "ok"; }
            @Override public String previewRequestBody(String systemPrompt, String userPrompt) { return systemPrompt; }
            @Override public String describeDestination() { return "fake"; }
        };
        com.example.protege.copilot.llm.LlmClient german = com.example.protege.copilot.llm.LabelLanguage.wrap(fake, "de");
        german.complete("SYS", "USER");
        german.withLargerOutputBudget().complete("SYS2", "USER");
        check(sentSystem.size() == 2 && sentSystem.get(0).equals("SYS\n\n" + rule) && sentSystem.get(1).startsWith("SYS2\n\n")
                        && com.example.protege.copilot.llm.LabelLanguage.wrap(fake, "") == fake,
                "multi-call methods send the rule with every request (also with a larger budget); none: the same client");
        String analysis = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java")),
                StandardCharsets.UTF_8);
        check(analysis.contains("LabelLanguage.wrap(client, language)") && analysis.contains("LabelLanguage.wrap(client, neonLanguage), progress")
                        && analysis.contains("LabelLanguage.wrap(client, neonLanguage)), outcome")
                        && analysis.contains("DirectNlOwlGenerator.systemPrompt(), labelLanguage())")
                        && analysis.contains("OntologyGenerator.repairSystemPrompt(), labelLanguage())"),
                "RIGOR-Lite, NeOn-GPT (and its repairs) and Direct NL→OWL (and its repair) all get the rule");
        CopilotProject germanProject = new CopilotProject();
        germanProject.requirements().setLanguages("German");
        CopilotContext germanContext = new CopilotContext(germanProject, new LlmService(), null, null);
        CopilotContext plainContext = new CopilotContext(new CopilotProject(), new LlmService(), null, null);
        check(OntogeniaRunner.systemPrompt(germanContext).endsWith(rule)
                        && OntogeniaRunner.systemPrompt(plainContext).equals(OntogeniaGenerator.SYSTEM_PROMPT),
                "Ontogenia gets the rule too, and its published prompt is unchanged without a language");
        OWLOntology bikes = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        org.semanticweb.owlapi.model.OWLDataFactory df = bikes.getOWLOntologyManager().getOWLDataFactory();
        DirectEditPlanner.Plan addBike = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":["
                + "{\"type\":\"add_class\",\"name\":\"Fahrrad\",\"label\":\"Fahrrad\",\"comment\":\"Ein Rad\",\"parentIri\":\"\"}]}");
        ChangeProposal tagged = DirectEditProposalBuilder.build(addBike, bikes, df, "http://example.org/bikes#", "m", "Add Fahrrad", "", "de");
        ChangeProposal untagged = DirectEditProposalBuilder.build(addBike, bikes, df, "http://example.org/bikes#", "m", "Add Fahrrad", "");
        check("de".equals(ChatPanel.firstLabelLanguage(tagged)) && ChatPanel.firstLabelLanguage(untagged) == null
                        && CopilotWorkspace.labelsIn(tagged.selectedOntologyChanges(), "de")
                        && !CopilotWorkspace.labelsIn(untagged.selectedOntologyChanges(), "de"),
                "the chat tags a new class's label with the language (and not without one); Apply sees German labels");
        String chat = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/ChatPanel.java")),
                StandardCharsets.UTF_8);
        check(chat.contains("LabelLanguage.chatRule(labelLanguage())"), "the chat tells the model the language");

        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        RequirementsPanel step1 = field(ws, "requirementsPanel", RequirementsPanel.class);
        javax.swing.JComboBox<String> languages = step1.languageBox();
        check(languages.isEditable() && ((javax.swing.DefaultComboBoxModel<String>) languages.getModel()).getIndexOf("German") > 0,
                "the language is a list you can also type in");
        SwingUtilities.invokeAndWait(() -> languages.getEditor().setItem("Elvish"));
        SwingUtilities.invokeAndWait(() -> languages.setSelectedItem("Elvish"));
        check(step1.languageProblem().isVisible() && step1.languageProblem().getText().equals("Unknown language")
                        && UiUtils.STOP.equals(step1.languageProblem().getForeground()),
                "an unknown language says so, in red");
        SwingUtilities.invokeAndWait(() -> languages.setSelectedItem("German"));
        check(!step1.languageProblem().isVisible(), "German is fine");

        // A: what blocks going on is marked in red, in every case.
        CopilotProject project = new CopilotProject();
        CopilotWorkspace red = new CopilotWorkspace(project, new LlmService(), null, null);
        RequirementsPanel form = field(red, "requirementsPanel", RequirementsPanel.class);
        InputsPanel inputs = field(red, "inputsPanel", InputsPanel.class);
        javax.swing.JLabel hint = field(red, "navHint", javax.swing.JLabel.class);
        JComboBox<?> steps = field(red, "workflow", JComboBox.class);
        SwingUtilities.invokeAndWait(() -> red.tryStep(1));
        check(steps.getSelectedIndex() == 0 && hint.getText().equals("Method not approved") && UiUtils.STOP.equals(hint.getForeground())
                        && MissingMark.shown(form.methodChoice()) && MissingMark.shown(form.approveButton()),
                "no method approved: the method box and Approve are red: " + hint.getText());
        for (String[] each : new String[][]{{"NeOn-GPT", "Domain missing"}, {"Direct NL→OWL", "Domain missing"},
                {"RIGOR-Lite", "Schema missing"}, {"Ontogenia", "No CQ or pattern yet"}}) {
            project.setApprovedMethod(each[0]);
            SwingUtilities.invokeAndWait(() -> { MissingMark.clearAll(); steps.setSelectedIndex(1); red.tryStep(2); });
            check(hint.getText().equals(each[1]), each[0] + " with nothing yet: \"" + each[1] + "\": " + hint.getText());
            if (each[1].equals("Domain missing")) {
                check(steps.getSelectedIndex() == 0 && MissingMark.shown(form.domainField()),
                        each[0] + ": back to Purpose & scope, the Domain field in red");
            }
        }
        project.setApprovedMethod("RIGOR-Lite");
        project.addInput(new com.example.protege.copilot.model.InputArtifact(com.example.protege.copilot.model.InputType.DB_SCHEMA,
                "notes", "tables: artist, album"));
        SwingUtilities.invokeAndWait(() -> { MissingMark.clearAll(); steps.setSelectedIndex(1); red.tryStep(2); });
        check(hint.getText().equals("Schema can't be read") && MissingMark.shown(inputs.inputList()),
                "an unreadable schema: the input list is red, \"Schema can't be read\"");
        SwingUtilities.invokeAndWait(() -> { MissingMark.clearAll(); form.domainField().setText("bikes"); });
        check(!MissingMark.shown(form.domainField()), "typing in a red field takes the red away");

        // C: Find terms to reuse sits with Add… and Load file…, only where ontologies to reuse are read.
        for (String m : new String[]{"NeOn-GPT", "RIGOR-Lite", "Direct NL→OWL", "Ontogenia"}) {
            SwingUtilities.invokeAndWait(() -> inputs.setMethod(m));
            boolean shown = inputs.reuseSearchButton().isVisible();
            check(shown == (m.equals("NeOn-GPT") || m.equals("RIGOR-Lite")), "Find terms to reuse… for " + m + ": " + shown);
        }
        check(inputs.reuseSearchButton().getParent() == inputs.addButton().getParent(),
                "it sits in the row with Add… (it adds an input), not under the selected input");

        // D: every ⓘ window opens big enough for its whole text.
        String[][] infos = {{"What is RDFLib?", ChangePreviewPanel.RDFLIB_INFO},
            {"Ontogenia inputs and pattern formats", InputsPanel.ONTOGENIA_FORMATS},
            {"How patterns are suggested", PatternSuggestionsPanel.SUGGEST_BY_INFO},
            {"Intended purpose", RequirementsPanel.PURPOSE_INFO},
            {"Show me what is sent to the model", SettingsPanel.CONFIRM_INFO}};
        for (String[] info : infos) {
            // Headless here: the same steps as the window (lay out, fit the wrapped text, lay out again) on a panel.
            JTextArea body = UiUtils.hint(info[1]);
            body.setColumns(40);
            JPanel host = new JPanel(new java.awt.BorderLayout());
            host.add(new javax.swing.JOptionPane(body, javax.swing.JOptionPane.INFORMATION_MESSAGE));
            host.setSize(host.getPreferredSize());
            layoutTree(host);
            int before = body.getHeight();
            UiUtils.fitWrappedAreas(host);
            host.setSize(host.getPreferredSize());
            layoutTree(host);
            JTextArea probe = UiUtils.hint(info[1]);
            probe.setSize(body.getWidth(), Short.MAX_VALUE);
            int needed = probe.getPreferredSize().height;
            check(body.getHeight() + 2 >= needed, "\"" + info[0] + "\" opens with all its text: " + body.getHeight() + " of "
                    + needed + " px (was " + before + ")");
        }
        // E: the ⓘ in headings open on click.
        ChecksPanel checks = field(ws, "checksPanel", ChecksPanel.class);
        javax.swing.JLabel checksTitle = field(checks, "title", javax.swing.JLabel.class);
        check(checksTitle.getMouseListeners().length > 0 && checksTitle.getCursor().getType() == java.awt.Cursor.HAND_CURSOR,
                "the ⓘ in a heading opens on click");
        check(UiUtils.plainText("<html><p style='width:320px'>A &amp; B<br>C</p></html>").equals("A & B\nC"),
                "its text is shown without the tooltip's markup");
        for (String file : new String[]{"ChangePreviewPanel", "OopsPanel", "NeonRunView", "ChecksPanel"}) {
            String code = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/" + file + ".java")),
                    StandardCharsets.UTF_8);
            check(code.contains("UiUtils.infoOnClick(title, "), file + ": the heading's ⓘ opens on click");
        }
    }

    /** Since 0.9.34: the recommendation says when the methodology isn't followed, and follows the page. */
    private static void recommendation034() throws Exception {
        com.example.protege.copilot.model.InputType SCHEMA = com.example.protege.copilot.model.InputType.DB_SCHEMA;
        com.example.protege.copilot.model.InputType CQS = com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS;
        com.example.protege.copilot.model.InputType PATTERNS = com.example.protege.copilot.model.InputType.DESIGN_PATTERNS;
        CopilotProject bikes = new CopilotProject();
        bikes.requirements().setDomain("Bike rental company");
        bikes.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.EXTREME_DESIGN);
        bikes.requirements().setHave(java.util.Arrays.asList(CQS, SCHEMA));
        String report = com.example.protege.copilot.analysis.MethodRecommender.recommend(bikes);
        check(report.contains("# Recommended now: RIGOR-Lite") && report.contains("> ⚠ **Not your methodology:** you chose eXtreme "
                        + "Design, which points to Ontogenia; your database schema decides here."),
                "eXtreme Design with a schema: RIGOR-Lite, and it says the methodology is not followed");
        check(com.example.protege.copilot.analysis.MethodRecommender.brief(bikes).contains("Not your methodology"),
                "the line is on the page, not only in the details");
        check(report.contains("Why it fits:** you have a relational schema") && !report.contains("you supplied a relational schema"),
                "a ticked schema is \"you have\", not \"you supplied\"");
        check(report.contains("| Competency questions | you have it (ticked); add it in step 2 |"),
                "the table knows ticked competency questions too");
        bikes.addInput(new com.example.protege.copilot.model.InputArtifact(SCHEMA, "s.sql", "CREATE TABLE bike (id INT PRIMARY KEY);"));
        check(com.example.protege.copilot.analysis.MethodRecommender.recommend(bikes).contains("Why it fits:** you supplied a relational schema"),
                "an added schema is \"you supplied\"");
        CopilotProject plain = new CopilotProject();
        plain.requirements().setDomain("recipes");
        plain.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.EXTREME_DESIGN);
        check(!com.example.protege.copilot.analysis.MethodRecommender.recommend(plain).contains("Not your methodology"),
                "no such line when the methodology is followed");
        CopilotProject neon = new CopilotProject();
        neon.requirements().setDomain("recipes");
        neon.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.NEON);
        neon.requirements().setHave(java.util.Collections.singleton(PATTERNS));
        check(com.example.protege.copilot.analysis.MethodRecommender.recommend(neon).contains(
                        "you chose the NeOn methodology, which points to NeOn-GPT; your design patterns decide here."),
                "NeOn with design patterns says why it is Ontogenia");
        CopilotProject reuse = new CopilotProject();
        reuse.requirements().setDomain("library");
        reuse.requirements().setHave(java.util.Collections.singleton(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT));
        String reuseReport = com.example.protege.copilot.analysis.MethodRecommender.recommend(reuse);
        check(reuseReport.contains("**RIGOR-Lite — available now:** when you start from a database schema, it also uses ontologies to reuse")
                        && !reuseReport.contains("It is the method in this build that reuses existing ontologies"),
                "the reuse section names RIGOR-Lite too");

        // The page follows changes once a recommendation was made (point 2).
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        RequirementsPanel step1 = field(ws, "requirementsPanel", RequirementsPanel.class);
        JComboBox<?> choice = step1.methodChoice();
        SwingUtilities.invokeAndWait(() -> {
            step1.domainField().setText("Bike rental company");
            step1.recommendButton().doClick();
        });
        Object first = choice.getSelectedItem();
        SwingUtilities.invokeAndWait(() -> { step1.haveBox(SCHEMA).doClick(); step1.refreshLive(); });
        check("RIGOR-Lite".equals(choice.getSelectedItem()) && step1.reportText().contains("RIGOR-Lite"),
                "ticking the schema after Recommend updates the page by itself: " + first + " → " + choice.getSelectedItem());
        SwingUtilities.invokeAndWait(() -> choice.setSelectedItem("Direct NL→OWL"));
        SwingUtilities.invokeAndWait(() -> { step1.haveBox(SCHEMA).doClick(); step1.refreshLive(); });
        check("Direct NL→OWL".equals(choice.getSelectedItem()), "a method the user picked stays picked");
        javax.swing.Timer timer = field(step1, "liveRefresh", javax.swing.Timer.class);
        SwingUtilities.invokeAndWait(() -> step1.domainField().setText("Bike rental"));
        check(timer.isRunning() || !timer.isRepeats(), "typing schedules the update (a moment after typing stops)");
    }

    /** Since 0.9.35: Ontogenia's timed board, and the file check again after RDFLib is installed. */
    private static void board035() throws Exception {
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("recipes");
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, "CQs",
                "Which ingredients does a recipe use?\nWhich ingredient can replace another?\nWhich recipes are vegetarian?"));
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.DESIGN_PATTERNS, "AgentRole", "<rdf:RDF/>"));
        project.syncCompetencyQuestionsFromInputs();
        OntogeniaGenerator.Readiness readiness = OntogeniaGenerator.check(project);
        List<OntogeniaGenerator.Step> planned = OntogeniaGenerator.plan(readiness, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        OntogeniaRunner.Host host = (OntogeniaRunner.Host) Proxy.newProxyInstance(OntogeniaRunner.Host.class.getClassLoader(),
                new Class<?>[]{OntogeniaRunner.Host.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? Boolean.FALSE : null);
        OntogeniaRunner runner = new OntogeniaRunner(new JPanel(), new CopilotContext(project, new LlmService(), null, null), host);
        long now = System.currentTimeMillis();
        setField(runner, "steps", planned);
        setField(runner, "mode", OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        setField(runner, "model", "openai/gpt-5.6-luna");
        setField(runner, "run", new com.example.protege.copilot.analysis.OntogeniaRun());
        setField(runner, "running", true);
        setField(runner, "runStart", now - 30_000L);
        setField(runner, "stepStart", new long[]{now - 25_000L, now - 7_000L, 0L});
        setField(runner, "stepTook", new long[]{18_000L, 0L, 0L});
        setField(runner, "currentStep", 1);
        String board = runner.progressText(1);
        check(board.startsWith("Ontogenia (one cq at a time) · openai/gpt-5.6-luna · 0 of 3 calls done · 0:30"),
                "the board's header: calls done and the total time: " + board.split("\n")[0]);
        check(board.contains("▶ 2. ") && board.contains("running 0:07") && board.contains("○ 3. "),
                "the call running now counts its seconds; the next one waits:\n" + board);
        setField(runner, "currentStep", -1);
        setField(runner, "phase", "Final call: the draft against all 3 competency questions together");
        setField(runner, "phaseStart", now - 5_000L);
        board = runner.progressText(-1);
        check(board.contains("▶ Final call: the draft against all 3 competency questions together") && board.contains("running 0:05"),
                "the steps after the calls show on the board with their clock too:\n" + board);
        String code = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/OntogeniaRunner.java")),
                StandardCharsets.UTF_8);
        check(code.split("startPhase\\(\"", -1).length - 1 == 4 && code.contains("new javax.swing.Timer(1000, event -> tickClock())"),
                "the four steps after the calls are on the board, and it redraws every second");

        // The file check again after RDFLib is installed.
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/r"));
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.DIRECT_NL_OWL.name(), "m", target,
                new java.util.ArrayList<>());
        List<String> notes = java.util.Arrays.asList("Another note.", "NeOn-GPT tried 1 repair. " + DraftFixes.FILE_CHECK_SKIPPED);
        check(ws.afterFileRecheck(draft, notes).equals(notes), "before the install nothing changes");
        setField(ws, "fileRecheckProposal", draft);
        setField(ws, "fileRecheckRunning", true);
        check(ws.afterFileRecheck(draft, notes).equals(java.util.Arrays.asList("Another note.", "NeOn-GPT tried 1 repair.",
                CopilotWorkspace.FILE_RECHECK_RUNNING)), "while it checks, the note says so: " + ws.afterFileRecheck(draft, notes));
        setField(ws, "fileRecheckRunning", false);
        setField(ws, "fileRecheckPassed", true);
        check(ws.afterFileRecheck(draft, notes).equals(java.util.Arrays.asList("Another note.", "NeOn-GPT tried 1 repair.")),
                "passed: the \"skipped\" sentence is gone (a green line says it passed)");
        setField(ws, "fileRecheckPassed", false);
        setField(ws, "fileRecheckProblem", "File check: the draft's file has a mistake at line 3: missing dot.");
        check(ws.afterFileRecheck(draft, notes).contains("File check: the draft's file has a mistake at line 3: missing dot."),
                "a mistake found replaces the note");
        String workspace = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")),
                StandardCharsets.UTF_8);
        check(workspace.contains("if (installed) recheckFileAfterInstall();")
                        && workspace.contains("passed.add(FILE_RECHECK_PASSED)"),
                "after a successful install the draft under review is checked, for every method, and a pass shows in green");
    }

    /** Since 0.9.36: a new class under Thing, in an empty ontology, from the chat. */
    private static void thing036() throws Exception {
        OWLOntology empty = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/kitchen"));
        org.semanticweb.owlapi.model.OWLDataFactory df = empty.getOWLOntologyManager().getOWLDataFactory();
        String thing = "http://www.w3.org/2002/07/owl#Thing";
        for (String plan : new String[]{
            "{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":[{\"type\":\"add_class\",\"name\":\"Chef\",\"label\":\"Chef\",\"parentIri\":\"" + thing + "\"}]}",
            "{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":[{\"type\":\"add_subclass\",\"subClassIri\":\"http://example.org/kitchen#Chef\",\"superClassIri\":\"" + thing + "\"}]}"}) {
            ChangeProposal made = DirectEditProposalBuilder.build(DirectEditPlanner.parse(plan), empty, df,
                    "http://example.org/kitchen#", "m", "Add subclass chef to the selected class", thing);
            boolean declared = false;
            boolean underThing = false;
            for (OWLOntologyChange change : made.selectedOntologyChanges()) {
                if (change.getAxiom() instanceof org.semanticweb.owlapi.model.OWLDeclarationAxiom) declared = true;
                if (change.getAxiom() instanceof org.semanticweb.owlapi.model.OWLSubClassOfAxiom) underThing = true;
            }
            check(declared && !underThing, "a class under Thing in an empty ontology is added (top level, no SubClassOf Thing): " + plan);
        }
        // A real parent still has to exist.
        boolean refused = false;
        try {
            DirectEditProposalBuilder.build(DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":["
                    + "{\"type\":\"add_class\",\"name\":\"Chef\",\"label\":\"Chef\",\"parentIri\":\"http://example.org/kitchen#Staff\"}]}"),
                    empty, df, "http://example.org/kitchen#", "m", "Add Chef under Staff", "");
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        check(refused, "a parent that doesn't exist is still refused");
    }

    /** Since 0.9.37 (user's live test): "put Supplier under Kitchen staff" moves it (it kept its old parent too). */
    private static void move037() throws Exception {
        String ns = "http://example.org/k#";
        OWLOntology o = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/k"));
        org.semanticweb.owlapi.model.OWLDataFactory df = o.getOWLOntologyManager().getOWLDataFactory();
        java.util.function.Function<String, org.semanticweb.owlapi.model.OWLClass> c = n -> df.getOWLClass(IRI.create(ns + n));
        String[][] labels = {{"CulinaryEntity", "Culinary entity"}, {"KitchenStaff", "Kitchen staff"}, {"Supplier", "Supplier"}, {"Chef", "Chef"}};
        for (String[] l : labels) {
            o.getOWLOntologyManager().addAxiom(o, df.getOWLDeclarationAxiom(c.apply(l[0])));
            o.getOWLOntologyManager().addAxiom(o, df.getOWLAnnotationAssertionAxiom(df.getRDFSLabel(), IRI.create(ns + l[0]), df.getOWLLiteral(l[1])));
        }
        o.getOWLOntologyManager().addAxiom(o, df.getOWLSubClassOfAxiom(c.apply("KitchenStaff"), c.apply("CulinaryEntity")));
        o.getOWLOntologyManager().addAxiom(o, df.getOWLSubClassOfAxiom(c.apply("Supplier"), c.apply("CulinaryEntity")));
        o.getOWLOntologyManager().addAxiom(o, df.getOWLSubClassOfAxiom(c.apply("Chef"), c.apply("KitchenStaff")));
        java.util.function.BiFunction<String, String, String> move = (child, parent) ->
                "{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":[{\"type\":\"move_class\",\"subClassIri\":\"" + child
                        + "\",\"superClassIri\":\"" + parent + "\"}]}";
        check(DirectEditPlanner.systemPrompt().contains("\"type\":\"move_class\"")
                        && DirectEditPlanner.systemPrompt().contains("'Move X under Y', 'put X under Y'"),
                "the model knows the move, and when to use it");
        ChangeProposal moved = DirectEditProposalBuilder.build(DirectEditPlanner.parse(move.apply(ns + "Supplier", ns + "KitchenStaff")),
                o, df, ns, "m", "Put Supplier under Kitchen staff", "");
        int removes = 0, adds = 0;
        for (OWLOntologyChange ch : moved.selectedOntologyChanges()) { if (ch.isRemoveAxiom()) removes++; if (ch.isAddAxiom()) adds++; }
        check(removes == 1 && adds == 1 && moved.changes().get(0).summary().equals("Move Supplier under KitchenStaff"),
                "the move takes Supplier from Culinary entity and puts it under Kitchen staff: -" + removes + " +" + adds);
        o.getOWLOntologyManager().applyChanges(moved.selectedOntologyChanges());
        Set<org.semanticweb.owlapi.model.OWLClassExpression> parents = new java.util.HashSet<>();
        for (org.semanticweb.owlapi.model.OWLSubClassOfAxiom ax : o.getSubClassAxiomsForSubClass(c.apply("Supplier"))) parents.add(ax.getSuperClass());
        check(parents.equals(java.util.Collections.singleton(c.apply("KitchenStaff"))), "after Apply Supplier is only under Kitchen staff: " + parents);
        ChangeProposal again = DirectEditProposalBuilder.build(DirectEditPlanner.parse(move.apply(ns + "Supplier", ns + "CulinaryEntity")),
                o, df, ns, "m", "The supplier is not under kitchen staff\nNo, put supplier back under culinary entity only", "");
        check(again.changes().size() == 1, "a follow-up in other words, with earlier messages, works too");
        String[][] refused = {
            {move.apply(ns + "CulinaryEntity", ns + "Chef"), "Move Culinary entity under Chef", "loop"},
            {move.apply(ns + "Chef", ns + "KitchenStaff"), "Move Chef under Kitchen staff", "already only under"},
            {move.apply(ns + "Chef", ns + "Supplier"), "Put Supplier under Kitchen staff", "Name both"},
            {move.apply("http://www.w3.org/2002/07/owl#Thing", ns + "Chef"), "move Thing under Chef", "can't be moved"}};
        for (String[] r : refused) {
            String said = "";
            try {
                DirectEditProposalBuilder.build(DirectEditPlanner.parse(r[0]), o, df, ns, "m", r[1], "");
            } catch (IllegalArgumentException expected) {
                said = expected.getMessage();
            }
            check(said.contains(r[2]), "refused (" + r[2] + "): " + said);
        }
        ChangeProposal top = DirectEditProposalBuilder.build(DirectEditPlanner.parse(move.apply(ns + "Chef", "http://www.w3.org/2002/07/owl#Thing")),
                o, df, ns, "m", "move Chef to the top level", "");
        boolean anyAdd = false;
        for (OWLOntologyChange ch : top.selectedOntologyChanges()) anyAdd |= ch.isAddAxiom();
        check(!anyAdd && top.selectedOntologyChanges().size() == 1, "moving to Thing only removes the old parent (top level)");
        String chat = new String(Files.readAllBytes(Paths.get("src/main/java/com/example/protege/copilot/ui/ChatPanel.java")), StandardCharsets.UTF_8);
        check(chat.contains("context.log(\"chat_reply\", \"mode\", \"rejected\""), "a refusal is in the activity log now");
    }

    /** Since 0.9.38: every text box people type into can scroll. */
    private static void scroll038() throws Exception {
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        RequirementsPanel step1 = field(ws, "requirementsPanel", RequirementsPanel.class);
        StringBuilder longText = new StringBuilder();
        for (int i = 1; i <= 30; i++) longText.append("Line ").append(i).append(" of a long description\n");
        for (String name : new String[]{"descriptionArea", "purposeArea", "constraintsArea"}) {
            JTextArea area = field(step1, name, JTextArea.class);
            JScrollPane pane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
            check(area.getParent() instanceof javax.swing.JViewport && pane != null
                            && pane.getVerticalScrollBarPolicy() == JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                    name + " sits in a scrolling box");
            area.setText(longText.toString());
        }
        for (String name : new String[]{"descriptionArea", "purposeArea", "constraintsArea"}) {
            JTextArea area = field(step1, name, JTextArea.class);
            JScrollPane pane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
            area.setSize(200, Short.MAX_VALUE);
            int box = pane.getPreferredSize().height;
            check(box == pane.getMinimumSize().height && box < 6 * area.getFontMetrics(area.getFont()).getHeight()
                            && area.getPreferredSize().height > box * 3,
                    name + ": the box stays " + box + " px tall (four lines) and 30 lines of text ("
                            + area.getPreferredSize().height + " px) scroll inside it");
        }
        // Guard: no text box people type into is outside a scrolling box, anywhere in the plugin's window.
        List<String> loose = new java.util.ArrayList<>();
        for (Component c : all(ws)) {
            if (c instanceof JTextArea && ((JTextArea) c).isEditable() && !(c.getParent() instanceof javax.swing.JViewport)) {
                loose.add(c.getClass().getSimpleName() + " in " + c.getParent().getClass().getSimpleName());
            }
        }
        check(loose.isEmpty(), "every editable text box scrolls: " + loose);
    }

    /** A preferences node kept in memory, so the test never touches this computer's Protégé preferences. */
    static final class TreePrefs extends java.util.prefs.AbstractPreferences {
        private final Map<String, String> values = new java.util.TreeMap<>();
        private final Map<String, TreePrefs> children = new java.util.TreeMap<>();

        TreePrefs(TreePrefs parent, String name) {
            super(parent, name);
        }

        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { }
        @Override protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
        @Override protected String[] childrenNamesSpi() { return children.keySet().toArray(new String[0]); }
        @Override protected java.util.prefs.AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, n -> new TreePrefs(this, n));
        }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }

    /** Since 0.9.32 (point 8): a layout from a very old Copilot (empty plugin id) is removed, with a copy kept. */
    private static void layoutRepair032() throws Exception {
        String old = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<layout><VSNode splits=\"1.0\"><CNode>"
                + "<Component label=\"Class hierarchy\"><Property id=\"pluginId\" value=\"org.protege.editor.owl.OWLAssertedClassHierarchy\"/></Component>"
                + "</CNode><CNode><Component label=\"Ontology Copilot Phase 4 0.7.0\"><Property id=\"pluginId\" value=\"\"/></Component>"
                + "</CNode></VSNode></layout>";
        String noId = old.replace("<Property id=\"pluginId\" value=\"\"/>", "");
        String good = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<layout><CNode><Component label=\"Ontology Copilot (0.9.31)\">"
                + "<Property id=\"pluginId\" value=\"protege-ontology-copilot-integrated-090.OntologyCopilotIntegratedView090\"/>"
                + "</Component></CNode></layout>";
        String other = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<layout><CNode><Component label=\"Usage\">"
                + "<Property id=\"pluginId\" value=\"\"/></Component></CNode></layout>";
        check(LayoutRepair.broken(old) && LayoutRepair.broken(noId), "an old Copilot view with an empty or missing plugin id is found");
        check(!LayoutRepair.broken(good) && !LayoutRepair.broken(other) && !LayoutRepair.broken("<layout") && !LayoutRepair.broken(null),
                "today's Copilot view, other plugins' views and unreadable text are left alone");
        TreePrefs root = new TreePrefs(null, "");
        java.util.prefs.Preferences layouts = root.node("layouts");
        java.util.prefs.Preferences backup = root.node("backup");
        String entities = "protege-4.1.org.protege.editor.owl.ui.view.selectedentityview.classes";
        layouts.put(entities, old);
        layouts.put("protege-4.1.org.protege.editor.owl.OWLOntologyTab", good);
        layouts.put("protege-4.1.usage", other);
        List<String> fixed = LayoutRepair.repair(layouts, backup, "20261109-190000");
        check(fixed.equals(java.util.Collections.singletonList(entities)) && layouts.get(entities, null) == null
                        && good.equals(layouts.get("protege-4.1.org.protege.editor.owl.OWLOntologyTab", null))
                        && other.equals(layouts.get("protege-4.1.usage", null)),
                "only the broken layout is removed (Protégé uses the tab's default then): " + fixed);
        check(old.equals(backup.node("20261109-190000").get(entities, null)), "and a copy of it is kept");
        check(LayoutRepair.repair(layouts, backup, "20261109-190001").isEmpty(), "a second run finds nothing more");
        check(LayoutRepair.LAYOUTS.equals("PROTEGE_PREFERENCES/application_preferences/ViewLayoutPreferences")
                        && LayoutRepair.MESSAGE.contains("quit Protégé and start it again"),
                "it looks where Protégé keeps layouts, and says what to do if a tab still looks empty");
        String view = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/OntologyCopilotView.java")), StandardCharsets.UTF_8);
        check(view.contains("LayoutRepair.atStart(this)") && view.contains("isHeadless()"),
                "the view repairs layouts when Protégé shows it (never in tests)");
    }

    /** All components under {@code root}, depth first. */
    private static List<Component> all(Container root) {
        List<Component> out = new java.util.ArrayList<>();
        java.util.ArrayDeque<Component> todo = new java.util.ArrayDeque<>(java.util.Arrays.asList(root.getComponents()));
        while (!todo.isEmpty()) {
            Component c = todo.poll();
            out.add(c);
            if (c instanceof Container) todo.addAll(java.util.Arrays.asList(((Container) c).getComponents()));
        }
        return out;
    }

    private static JTextArea linkWithText(Container root, String text) {
        for (Component c : all(root)) {
            if (c instanceof JTextArea && ((JTextArea) c).getClientProperty(ChatPanel.LINK_ACTION) != null
                    && ((JTextArea) c).getText().equals(text)) return (JTextArea) c;
        }
        return null;
    }

    /** Since 0.9.32: the chat (points 1, 4, 5, 6, 10, 11, 19 of the 0.9.32 list). */
    private static void chat032() throws Exception {
        // The help answer lists exactly the planner's operations, starting with the quick draft (point 19).
        java.util.regex.Matcher op = java.util.regex.Pattern.compile("\"type\":\"(\\w+)\"")
                .matcher(DirectEditPlanner.systemPrompt());
        Set<String> ops = new java.util.LinkedHashSet<>();
        while (op.find()) ops.add(op.group(1));
        check(ops.size() == 12 && ops.equals(ChatPanel.CHANGES.keySet()),
                "the help answer covers exactly the planner's 12 operations (move since 0.9.37): " + ops + " vs " + ChatPanel.CHANGES.keySet());
        String help = ChatPanel.helpText();
        check(help.startsWith("Every change waits for Apply, and Undo takes it back.")
                        && help.contains("I can change this ontology:\n  • " + ChatPanel.QUICK_DRAFT)
                        && help.contains("I can answer questions") && help.contains("I can't do this yet (do it in Protégé)")
                        && help.contains("Individuals by class") && help.contains("SPARQL Query tab"),
                "the help answer: changes (quick draft first), answers, and what to do in Protégé instead:\n" + help);
        check(ChatPanel.QUICK_DRAFT.equals("draft a first small ontology from a description: the quickest start. "
                + "For a more thorough draft with quality checks, use the steps 1–3."), "the quick-draft line, user's wording");
        String prompt = DirectEditPlanner.systemPrompt();
        check(prompt.contains("can't make this change yet and how to do it in Protégé") && prompt.contains("Never make a different change instead")
                        && prompt.contains("I can only help with this ontology"),
                "the model answers plainly for changes it can't make, and for other topics");
        String[] none = ChatPanel.exampleTexts("", null);
        String[] some = ChatPanel.exampleTexts("  Electric bikes ", "Bike");
        check(none[0].equals("Draft a small ontology about city bike sharing") && some[0].equals("Draft a small ontology about Electric bikes"),
                "the first example drafts an ontology about the Purpose & scope domain (else a fallback): " + some[0]);
        check(none[1].equals("Add three subclasses of the selected class") && some[1].equals("Add three subclasses of Bike")
                        && none[3].equals("Describe this ontology") && some[3].equals("Explain what Bike means here")
                        && none[2].equals("Translate all labels into German"), "the other examples follow the selection");

        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/b"));
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("Electric bikes");
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        ChatPanel chat = field(ws, "chatPanel", ChatPanel.class);
        flushEdt();
        List<Component> parts = all(chat);
        check(parts.stream().noneMatch(c -> c instanceof JButton && ((JButton) c).getText().startsWith("More")),
                "no \"More ▾\" button (point 5)");
        check(parts.stream().anyMatch(c -> c instanceof JTextArea && ChatPanel.ENTER_HINT.equals(((JTextArea) c).getText())),
                "the hint \"" + ChatPanel.ENTER_HINT + "\" is under the box");
        JTextArea helpLink = linkWithText(chat, ChatPanel.HELP_LINK);
        JTextArea example = linkWithText(chat, "Draft a small ontology about Electric bikes");
        check(helpLink != null && example != null && linkWithText(chat, ChatPanel.SEE_ALL) != null
                        && parts.stream().anyMatch(c -> c instanceof javax.swing.JLabel && "For example:".equals(((javax.swing.JLabel) c).getText())),
                "the first message has \"For example:\", clickable examples and \"" + ChatPanel.SEE_ALL + "\"; the link is under the box");
        JTextArea input = chat.inputArea();
        SwingUtilities.invokeAndWait(() -> ((Runnable) example.getClientProperty(ChatPanel.LINK_ACTION)).run());
        check(input.getText().equals("Draft a small ontology about Electric bikes"), "an example fills the box (it doesn't send): " + input.getText());
        int before = all(field(chat, "conversation", JPanel.class)).size();
        SwingUtilities.invokeAndWait(() -> ((Runnable) helpLink.getClientProperty(ChatPanel.LINK_ACTION)).run());
        JPanel conversation = field(chat, "conversation", JPanel.class);
        List<Component> after = all(conversation);
        Set<String> shownTexts = new java.util.HashSet<>();
        for (Component c : after) if (c instanceof JTextArea) shownTexts.add(((JTextArea) c).getText());
        List<String> expected = new java.util.ArrayList<>(ChatPanel.changeList());
        expected.addAll(java.util.Arrays.asList(ChatPanel.ANSWERS));
        expected.addAll(java.util.Arrays.asList(ChatPanel.NOT_YET));
        expected.add(ChatPanel.HELP_FIRST);
        check(after.size() > before && after.stream().anyMatch(c -> c instanceof ChatPanel.UserRow)
                        && shownTexts.containsAll(expected) && ChatPanel.changeList().get(0).equals(ChatPanel.QUICK_DRAFT)
                        && linkWithText(conversation, "Describe this ontology") != null,
                "the help link answers in the chat, with no model call: every item on its own line, quick draft first, "
                        + "and things to try");

        // Enter sends, Shift+Enter is a new line; empty box, pending reply and IME composing: nothing (point 6).
        javax.swing.InputMap keys = input.getInputMap(javax.swing.JComponent.WHEN_FOCUSED);
        check("copilot-send".equals(keys.get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0)))
                        && javax.swing.text.DefaultEditorKit.insertBreakAction.equals(keys.get(javax.swing.KeyStroke.getKeyStroke(
                        java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.SHIFT_DOWN_MASK))),
                "Enter sends, Shift+Enter adds a line");
        JButton send = chat.sendButton();
        for (java.awt.event.ActionListener l : send.getActionListeners()) send.removeActionListener(l);
        java.util.concurrent.atomic.AtomicInteger sends = new java.util.concurrent.atomic.AtomicInteger();
        send.addActionListener(e -> sends.incrementAndGet());
        javax.swing.Action enter = input.getActionMap().get("copilot-send");
        java.awt.event.ActionEvent press = new java.awt.event.ActionEvent(input, 0, "");
        SwingUtilities.invokeAndWait(() -> { input.setText("   "); enter.actionPerformed(press); });
        check(sends.get() == 0, "Enter in an empty box does nothing");
        SwingUtilities.invokeAndWait(() -> { input.setText("Add a class Dock"); send.setEnabled(false); enter.actionPerformed(press); });
        check(sends.get() == 0, "Enter while a reply is pending does what the disabled Send does: nothing");
        java.lang.reflect.Field composing = ChatPanel.class.getDeclaredField("composing");
        composing.setAccessible(true);
        composing.set(chat, true);
        SwingUtilities.invokeAndWait(() -> { send.setEnabled(true); enter.actionPerformed(press); });
        check(sends.get() == 0, "an input method's Enter (picking a word) never sends");
        composing.set(chat, false);
        SwingUtilities.invokeAndWait(() -> enter.actionPerformed(press));
        check(sends.get() == 1, "Enter with text sends once");

        // Your messages: light blue, on the right, as wide as the text (point 11).
        JPanel shortBubble = new JPanel();
        JTextArea shortBody = new JTextArea("Add a class Dock");
        shortBubble.setBorder(new javax.swing.border.EmptyBorder(7, 9, 7, 9));
        shortBubble.add(shortBody);
        ChatPanel.UserRow shortRow = new ChatPanel.UserRow(shortBubble, shortBody);
        JTextArea longBody = new JTextArea("Please add a class for charging stations under Infrastructure, with a comment that "
                + "explains what a charging station is and which bikes can use it, and translate its label into German");
        longBody.setLineWrap(true);
        longBody.setWrapStyleWord(true);
        JPanel longBubble = new JPanel(new BorderLayout());
        longBubble.setBorder(new javax.swing.border.EmptyBorder(7, 9, 7, 9));
        longBubble.add(longBody);
        ChatPanel.UserRow longRow = new ChatPanel.UserRow(longBubble, longBody);
        for (ChatPanel.UserRow row : new ChatPanel.UserRow[]{shortRow, longRow}) {
            row.setSize(400, row.getPreferredSize().height);
            row.doLayout();
        }
        check(shortBubble.getX() + shortBubble.getWidth() == 400 && shortBubble.getWidth() < 200,
                "a short message is a small bubble on the right: x " + shortBubble.getX() + ", width " + shortBubble.getWidth());
        check(longBubble.getX() == ChatPanel.USER_INDENT && longBubble.getWidth() == 400 - ChatPanel.USER_INDENT
                        && longBubble.getHeight() > shortBubble.getHeight() * 2,
                "a long one wraps, keeping the left indent: " + longBubble.getBounds());
        ChatPanel.UserRow shown = (ChatPanel.UserRow) after.stream().filter(c -> c instanceof ChatPanel.UserRow).findFirst().get();
        Component bubble = shown.getComponent(0);
        check(ChatPanel.USER_BUBBLE.equals(bubble.getBackground()) && new java.awt.Color(0xE8, 0xF0, 0xFE).equals(ChatPanel.USER_BUBBLE),
                "your messages are very light blue");

        // After a translation is applied: "Show the German labels" (point 1).
        OWLOntology bikes = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        org.semanticweb.owlapi.model.OWLDataFactory df = bikes.getOWLOntologyManager().getOWLDataFactory();
        bikes.getOWLOntologyManager().addAxiom(bikes, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create("http://example.org/bikes#Bike"))));
        DirectEditPlanner.Plan plan = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"Translate\",\"operations\":["
                + "{\"type\":\"add_label\",\"entityIri\":\"http://example.org/bikes#Bike\",\"label\":\"Fahrrad\",\"lang\":\"de\"}]}");
        ChangeProposal translation = DirectEditProposalBuilder.build(plan, bikes, df, "http://example.org/bikes#", "m",
                "Translate all labels into German", "");
        check("de".equals(ChatPanel.firstLabelLanguage(translation)) && "German".equals(ChatPanel.languageName("de")),
                "a translation's language is found: " + ChatPanel.firstLabelLanguage(translation));
        List<String> calls = new java.util.ArrayList<>();
        ChatPanel.ProposalActions actions = new ChatPanel.ProposalActions() {
            @Override public ChatPanel.Outcome apply(ChangeProposal p) { calls.add("apply"); return new ChatPanel.Outcome(true, "Applied.", true); }
            @Override public ChatPanel.Outcome discard(ChangeProposal p) { calls.add("discard"); return new ChatPanel.Outcome(true, "Discarded"); }
            @Override public ChatPanel.Outcome review(ChangeProposal p) { return null; }
            @Override public ChatPanel.Outcome undo(ChangeProposal p) { calls.add("undo"); return new ChatPanel.Outcome(false, "Undone"); }
            @Override public ChatPanel.Outcome showLanguage(String lang) { calls.add("show " + lang); return new ChatPanel.Outcome(false, "Shown"); }
        };
        JPanel under = ChatPanel.proposalButtons(translation, actions);
        List<JButton> buttons = new java.util.ArrayList<>();
        for (Component c : all(under)) if (c instanceof JButton) buttons.add((JButton) c);
        check(buttons.size() == 3 && buttons.get(2).getText().equals("Show the German labels") && !buttons.get(2).isVisible(),
                "the language button is there but hidden until the translation is applied");
        buttons.get(0).doClick();
        check(buttons.get(2).isVisible(), "after Apply: \"Show the German labels\"");
        buttons.get(2).doClick();
        check(calls.equals(java.util.Arrays.asList("apply", "show de")), "it asks the workspace to show German first: " + calls);
        buttons.get(0).doClick();
        check(!buttons.get(2).isVisible(), "after Undo it is gone again");
        check(RendererLanguage.withFirst(java.util.Arrays.asList("en", ""), "de").equals(java.util.Arrays.asList("de", "en", ""))
                        && RendererLanguage.withFirst(java.util.Arrays.asList("en", "de"), "de").equals(java.util.Arrays.asList("de", "en")),
                "German goes first, the other languages stay in their order");
        JPanel plain = ChatPanel.proposalButtons(DirectEditProposalBuilder.build(DirectEditPlanner.parse(
                "{\"mode\":\"edit\",\"summary\":\"x\",\"operations\":[{\"type\":\"set_comment\",\"entityIri\":"
                + "\"http://example.org/bikes#Bike\",\"comment\":\"A bike\",\"lang\":\"en\"}]}"), bikes, df,
                "http://example.org/bikes#", "m", "comment", ""), actions);
        check(all(plain).stream().filter(c -> c instanceof JButton).count() == 2, "no language button when no label is translated");

        // The working sign: words count from 0 s and shimmer, the mark breathes (point 10).
        check(CopilotMark.pulse(16, 0f).breath() < 0.01f && CopilotMark.pulse(16, 0.5f).breath() > 0.99f
                        && CopilotMark.icon(16).breath() < 0, "the pulse grows and fades over one breath");
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        CopilotMark.pulse(16, 0.25f).paintIcon(null, g, 0, 0);
        g.dispose();
        int painted = 0;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) if ((img.getRGB(x, y) >>> 24) > 40) painted++;
        check(painted > 20, "a pulse frame paints the mark: " + painted + " pixels");
        Working.ShimmerArea area = new Working.ShimmerArea();
        javax.swing.JLabel header = new javax.swing.JLabel("Ontology Copilot", CopilotMark.icon(16), javax.swing.SwingConstants.LEFT);
        javax.swing.Icon original = header.getIcon();
        java.util.concurrent.atomic.AtomicReference<Working> on = new java.util.concurrent.atomic.AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> on.set(Working.onReply(area, header, Working.MODEL)));
        check(waitFor(() -> header.getIcon() != original && area.phase >= 0), "while waiting, the mark breathes and the words shimmer");
        check(area.getText().startsWith("Working on your request… (") && area.getText().endsWith(" s)"),
                "the seconds show from the start: " + area.getText());
        SwingUtilities.invokeAndWait(() -> on.get().stop());
        flushEdt();
        check(header.getIcon() == original && area.phase < 0, "when the reply comes, the mark is still again");
    }

    /** Since 0.9.29: "a class is used but never declared" has a one-click fix on the OWL rules line. */
    private static void declareMissing029() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":locatedAt a owl:ObjectProperty ; rdfs:domain :Station ; rdfs:range :Place .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                GeneratedProposalBuilder.build(parsed.ontology(), target));
        check(DraftFixes.undeclared(draft).size() == 2, "Station and Place are used but never declared: "
                + DraftFixes.undeclared(draft));
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        JButton apply = field(ws, "applySelected", JButton.class);
        check(waitFor(apply::isEnabled), "the checks finish");
        ChecksPanel checks = field(ws, "checksPanel", ChecksPanel.class);
        SwingUtilities.invokeAndWait(checks::refresh);
        ChecksPanel.Line rules = null;
        for (ChecksPanel.Line l : checks.lines()) if (l.key.equals("rules")) rules = l;
        JButton declare = null;
        if (rules != null) for (JButton b : rules.buttons) if (b.getText().startsWith("Declare them")) declare = b;
        check(rules != null && rules.status == ChecksPanel.Status.BAD && declare != null
                        && declare.getText().equals("Declare them (2)") && rules.detail.contains("click \"Declare them\""),
                "the OWL rules line offers \"Declare them (2)\" and says what it does: "
                        + (rules == null ? "no line" : rules.sentence + " / " + rules.detail));
        final JButton click = declare;
        SwingUtilities.invokeAndWait(click::doClick);
        check(waitFor(() -> field0(ws) != draft), "the fix shows a revised draft");
        ChangeProposal fixed = field0(ws);
        check(DraftFixes.undeclared(fixed).isEmpty(), "in it nothing is used without a declaration");
        check(String.valueOf(field(ws, "draftFixNote", String.class)).startsWith("Fixed: Station, Place are now declared")
                        || String.valueOf(field(ws, "draftFixNote", String.class)).startsWith("Fixed: Place, Station are now declared"),
                "the note says what was fixed: " + field(ws, "draftFixNote", String.class));
    }

    /** Since 0.9.29: Purpose & scope, step 2 marked optional where nothing is needed, plain tour card and CQ window. */
    private static void wording029() throws Exception {
        for (String method : new String[]{Methodology.NEON_GPT.name(), Methodology.DIRECT_NL_OWL.name(),
                Methodology.RIGOR.name(), Methodology.ONTOGENIA.name()}) {
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(method);
            CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), null, null);
            JComboBox<?> steps = field(ws, "workflow", JComboBox.class);
            SwingUtilities.invokeAndWait(() -> steps.setSelectedIndex(1));
            javax.swing.JPanel stepper = field(ws, "stepper", javax.swing.JPanel.class);
            List<String> names = new java.util.ArrayList<>();
            for (Component c : stepper.getComponents()) if (c instanceof JButton) names.add(((JButton) c).getText());
            boolean optional = method.equals(Methodology.NEON_GPT.name()) || method.equals(Methodology.DIRECT_NL_OWL.name());
            check(names.get(0).equals("1  Purpose & scope") && names.get(1).equals(optional ? "2  Inputs (optional)" : "2  Inputs"),
                    method + ": step 1 is Purpose & scope, step 2 says (optional) only when nothing is needed: " + names);
            InputsPanel inputs = field(ws, "inputsPanel", InputsPanel.class);
            JTabbedPane step2 = field(inputs, "step2Tabs", JTabbedPane.class);
            String supporting = step2.getTitleAt(step2.getTabCount() - 1);
            check(supporting.endsWith("(optional)") == optional,
                    method + ": the step-2 tab says (optional) when it is: " + supporting);
        }
        String workspace = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        check(workspace.contains("Click the blue ▶ button: it runs the method you approved in step 1.")
                        && !workspace.contains("\"Click Run. "),
                "the tour's Generate card matches every button name (\"Generate ontology\" before approval)");
        String run = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/NeonRunView.java")), StandardCharsets.UTF_8);
        check(run.contains("MarkdownPane spec = new MarkdownPane()") && !run.contains("hint(\"NeOn methodology checkpoint")
                        && run.contains("hint(\"Below are the questions your ontology should be able to answer"),
                "the CQ review shows the requirements formatted, with a plain intro");
        String settings = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/SettingsPanel.java")), StandardCharsets.UTF_8);
        check(settings.contains("void scrollToTop()") && workspace.contains("settingsPanel.scrollToTop();"),
                "Settings opens at the top");
        // The Apply window: what was found first, then apart what could not be checked; plain words, no codes.
        String window = CopilotWorkspace.applyWindowText(java.util.Arrays.asList(
                "OWL rules: A class is used but never declared (4 times)",
                "File check: couldn't run (RDFLib isn't installed), so the draft's file wasn't checked for small typos",
                "OOPS!: Defining multiple domains or ranges in properties (critical)",
                "Reasoner: no reasoner is installed (skipped)"), 58);
        int found = window.indexOf("⚠ The quality check found:");
        int notChecked = window.indexOf("Not checked:");
        check(found >= 0 && notChecked > found && window.indexOf("RDFLib") > notChecked
                        && window.indexOf("no reasoner is installed") > notChecked && !window.contains("(skipped)")
                        && window.indexOf("never declared") < notChecked && window.endsWith("Edit ▸ Undo takes them out again."),
                "the Apply window: found first, then what could not be checked: " + window);
        check(CopilotWorkspace.applyWindowText(java.util.Collections.singletonList(
                        "Reasoner: no reasoner is installed (skipped)"), 1).startsWith("Everything that could be checked passed."),
                "only skipped checks: it says everything that ran passed");
    }

    /** Since 0.9.29: after Apply the reasoner checks the applied ontology by itself (0.9.28 waited for ever). */
    private static void reasonerAfterApply029() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n:Bike a owl:Class .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                GeneratedProposalBuilder.build(parsed.ontology(), target));
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        JButton apply = field(ws, "applySelected", JButton.class);
        check(waitFor(apply::isEnabled), "the draft's checks finish first");
        java.lang.reflect.Field applied = CopilotWorkspace.class.getDeclaredField("proposalApplied");
        applied.setAccessible(true);
        java.lang.reflect.Field result = CopilotWorkspace.class.getDeclaredField("reasonerResult");
        result.setAccessible(true);
        java.lang.reflect.Field stale = CopilotWorkspace.class.getDeclaredField("reasonerReviewStale");
        stale.setAccessible(true);
        Method after = CopilotWorkspace.class.getDeclaredMethod("checkAppliedOntology");
        after.setAccessible(true);
        // What Apply does to the reasoner state, then the new automatic check.
        SwingUtilities.invokeAndWait(() -> {
            try {
                applied.set(ws, true);
                result.set(ws, null);
                stale.set(ws, true);
                after.invoke(ws);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        java.lang.reflect.Field running = CopilotWorkspace.class.getDeclaredField("reasonerRunning");
        running.setAccessible(true);
        check(waitFor(() -> { try { return !(Boolean) running.get(ws); } catch (Exception e) { return false; } }),
                "the check of the applied ontology finishes");
        flushEdt();
        ChecksPanel checks = field(ws, "checksPanel", ChecksPanel.class);
        SwingUtilities.invokeAndWait(checks::refresh);
        ChecksPanel.Line reasoner = null;
        for (ChecksPanel.Line l : checks.lines()) if (l.key.equals("reasoner")) reasoner = l;
        check(reasoner != null && !reasoner.sentence.startsWith("Waits for the other checks")
                        && reasoner.status != ChecksPanel.Status.NONE,
                "after Apply the Reasoner line has a result (here: no reasoner installed): "
                        + (reasoner == null ? "none" : reasoner.sentence));
    }

    /** Since 0.9.29: without RDFLib the note box says what that means and offers "Install RDFLib" right there. */
    private static void rdflibNote029() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n:Bike a owl:Class .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                GeneratedProposalBuilder.build(parsed.ontology(), target),
                java.util.Arrays.asList(DraftFixes.FILE_CHECK_SKIPPED, DraftFixes.PASSED_PREFIX + "The other checks passed."),
                java.util.Collections.emptyList(), false);
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        ChangePreviewPanel preview = field(ws, "changePreviewPanel", ChangePreviewPanel.class);
        JTextArea box = field(preview, "qualityArea", JTextArea.class);
        // Since 0.9.32 (point 3): plain words, a plain headline, what the click does, and an ⓘ.
        javax.swing.JLabel headline = field(preview, "qualityHeadline", javax.swing.JLabel.class);
        check(box.getText().contains("couldn't check this draft's file for small typos")
                        && box.getText().contains("RDFLib isn't installed yet") && box.getText().contains("still usable")
                        && headline.getText().equals("⚠ One check was skipped"),
                "the note box says, in plain words, what was skipped and that the draft is usable: "
                        + headline.getText() + " / " + box.getText());
        StringBuilder rowText = new StringBuilder();
        java.util.ArrayDeque<Component> walk = new java.util.ArrayDeque<>(java.util.Arrays.asList(field(preview, "fixRows", JPanel.class).getComponents()));
        while (!walk.isEmpty()) {
            Component c = walk.poll();
            if (c instanceof javax.swing.JLabel) rowText.append(((javax.swing.JLabel) c).getText()).append(" | ");
            if (c instanceof java.awt.Container) walk.addAll(java.util.Arrays.asList(((java.awt.Container) c).getComponents()));
        }
        check(rowText.toString().contains("To add this check:") && rowText.toString().contains("needs internet and Python 3")
                        && rowText.toString().contains("ⓘ"),
                "next to Install RDFLib: what the click costs, and an ⓘ for what RDFLib is: " + rowText);
        JPanel rows = field(preview, "fixRows", JPanel.class);
        List<String> buttons = new java.util.ArrayList<>();
        collectButtons(rows, buttons);
        check(buttons.contains("Install RDFLib"), "Install RDFLib sits right next to the note: " + buttons);
        javax.swing.JLabel passed = field(preview, "passedLine", javax.swing.JLabel.class);
        check(passed.isVisible() && passed.getText().equals("✓ The other checks passed.") && !box.getText().contains("passed"),
                "good news is a green line next to the box, not inside it: " + passed.getText() + " / " + box.getText());
        java.lang.reflect.Field installed = CopilotWorkspace.class.getDeclaredField("rdflibInstalled");
        installed.setAccessible(true);
        installed.set(ws, true);
        SwingUtilities.invokeAndWait(preview::rdflibInstallDone);
        List<String> after = new java.util.ArrayList<>();
        collectButtons(rows, after);
        check(!after.contains("Install RDFLib"), "after the install the button is gone: " + after);
        // Only good news: no ⚠ box at all, just the green line.
        ChangeProposal clean = new ChangeProposal("clean", "", "", Methodology.NEON_GPT.name(), "m", target,
                GeneratedProposalBuilder.build(parsed.ontology(), target),
                java.util.Collections.singletonList(DraftFixes.PASSED_PREFIX + "The checks passed."),
                java.util.Collections.emptyList(), false);
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, clean); } catch (Exception e) { throw new RuntimeException(e); } });
        JPanel boxPanel = field(preview, "qualityPanel", JPanel.class);
        check(!boxPanel.isVisible() && passed.isVisible() && passed.getText().equals("✓ The checks passed."),
                "when the checks passed there is no warning box, only the green line");
    }

    /** Since 0.9.28: "used as both a link and a value" in plain words, Keep as link / Keep as value, and Undo. */
    private static void draftFix028() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
                + ":DockingStation a owl:Class .\n:Bike a owl:Class .\n"
                + ":hasLocation a owl:ObjectProperty ; rdfs:domain :DockingStation ; rdfs:range xsd:string .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        Method warnings = CopilotWorkspace.class.getDeclaredMethod("applyWarnings");
        warnings.setAccessible(true);
        for (String method : new String[]{Methodology.NEON_GPT.name(), Methodology.ONTOGENIA.name(),
                Methodology.DIRECT_NL_OWL.name()}) {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(method);
            CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
            OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
            ChangeProposal draft = new ChangeProposal("draft", "", "", method, "m", target,
                    GeneratedProposalBuilder.build(parsed.ontology(), target), java.util.Collections.emptyList(),
                    com.example.protege.copilot.analysis.DraftQualityValidator.evaluate(parsed.ontology(), ns, false).blockers(),
                    false);
            check(draft.hasBlockingIssues(), method + ": the basic check flags the draft");
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
            ChangePreviewPanel preview = field(ws, "changePreviewPanel", ChangePreviewPanel.class);
            JTextArea box = field(preview, "qualityArea", JTextArea.class);
            check(box.getText().contains("hasLocation is a link to another thing, but its range xsd:string is a value")
                            && !box.getText().contains("The same IRI is used"),
                    method + ": the yellow box names the cause in plain words: " + box.getText());
            JPanel rows = field(preview, "fixRows", JPanel.class);
            List<String> buttons = new java.util.ArrayList<>();
            collectButtons(rows, buttons);
            check(buttons.contains("Keep as link") && buttons.contains("Keep as value"), method + ": with the two fixes: " + buttons);
            if (method.equals(Methodology.NEON_GPT.name())) {
                JButton apply = field(ws, "applySelected", JButton.class);
                waitFor(apply::isEnabled);
                @SuppressWarnings("unchecked")
                List<String> listed = (List<String>) warnings.invoke(ws);
                check(listed.get(0).startsWith("Problem: hasLocation is a link to another thing"),
                        "Apply lists the problem in the same plain words: " + listed);
            }
            JButton keepValue = findButton(rows, "Keep as value");
            SwingUtilities.invokeAndWait(keepValue::doClick);
            flushEdt();
            ChangeProposal fixed = field(ws, "activeProposal", ChangeProposal.class);
            check(fixed != draft && !fixed.hasBlockingIssues(), method + ": Keep as value gives a draft without the problem");
            boolean dataDomain = false;
            for (ProposedChange row : fixed.changes()) {
                for (OWLOntologyChange c : row.ontologyChanges()) {
                    if (c.getAxiom() instanceof org.semanticweb.owlapi.model.OWLDataPropertyDomainAxiom) dataDomain = true;
                }
            }
            check(dataDomain && fixed.method().equals(method), method + ": hasLocation is now a value with its domain");
            List<String> after = new java.util.ArrayList<>();
            collectButtons(rows, after);
            check(after.contains("Undo the fix") && !after.contains("Keep as link"), method + ": then Undo the fix shows: " + after);
            JButton undo = findButton(rows, "Undo the fix");
            SwingUtilities.invokeAndWait(undo::doClick);
            flushEdt();
            check(field(ws, "activeProposal", ChangeProposal.class) == draft, method + ": Undo brings the first draft back");
            JButton keepLink = findButton(rows, "Keep as link");
            SwingUtilities.invokeAndWait(keepLink::doClick);
            flushEdt();
            ChangeProposal linked = field(ws, "activeProposal", ChangeProposal.class);
            check(!linked.hasBlockingIssues() && linked.explanation().contains("Kept hasLocation as a link"),
                    method + ": Keep as link works too, and the explanation says what changed");
        }
    }

    private static JButton findButtonStarting(Component c, String prefix) {
        if (c instanceof JButton && ((JButton) c).getText().startsWith(prefix) && c.isVisible()) return (JButton) c;
        if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                JButton b = findButtonStarting(child, prefix);
                if (b != null) return b;
            }
        }
        return null;
    }

    private static List<String> checkKeys(ChecksPanel checks) {
        checks.refresh();
        List<String> keys = new java.util.ArrayList<>();
        for (ChecksPanel.Line line : checks.lines()) keys.add(line.key);
        return keys;
    }

    private static JButton findButton(Component c, String text) {
        if (c instanceof JButton && text.equals(((JButton) c).getText())) return (JButton) c;
        if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                JButton b = findButton(child, text);
                if (b != null) return b;
            }
        }
        return null;
    }

    /** Since 0.9.28: the Checks tab replaces Verification and Pitfalls; plain lines, fix buttons, no expert controls. */
    private static void checks028() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
                + ":DockingStation a owl:Class .\n:Bike a owl:Class .\n"
                + ":hasLocation a owl:ObjectProperty ; rdfs:domain :DockingStation ; rdfs:range xsd:string .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        Method warnings = CopilotWorkspace.class.getDeclaredMethod("applyWarnings");
        warnings.setAccessible(true);
        OopsConsent.forTests = OopsConsent.Answer.YES;
        OopsCheck.transportForTests = () -> (url, body) -> "<oops:OOPSResponse xmlns:oops=\"http://www.oeg-upm.net/oops\">"
                + "<oops:Pitfall><oops:Code>P08</oops:Code><oops:Name>Missing annotations</oops:Name>"
                + "<oops:Importance>Minor</oops:Importance><oops:Affects><oops:AffectedElement>" + ns
                + "Bike</oops:AffectedElement></oops:Affects></oops:Pitfall></oops:OOPSResponse>";
        try {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject project = new CopilotProject();
            project.setApprovedMethod(Methodology.NEON_GPT.name());
            CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
            OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
            ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                    GeneratedProposalBuilder.build(parsed.ontology(), target), java.util.Collections.emptyList(),
                    com.example.protege.copilot.analysis.DraftQualityValidator.evaluate(parsed.ontology(), ns, false).blockers(),
                    false);
            field(ws, "generatedTurtleContext", com.example.protege.copilot.verification.GeneratedTurtleReviewContext.class).stage(ttl);
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
            ChecksPanel checks = field(ws, "checksPanel", ChecksPanel.class);
            JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
            JButton apply = field(ws, "applySelected", JButton.class);
            check(waitFor(apply::isEnabled), "the checks finish by themselves and Apply comes on");
            OopsCheck oops = field(ws, "oopsCheck", OopsCheck.class);
            waitFor(() -> oops.state() == OopsCheck.State.DONE);
            flushEdt();
            check(checkKeys(checks).equals(java.util.Arrays.asList("file", "rules", "reasoner", "oops")),
                    "NeOn-GPT: file, OWL rules, reasoner and OOPS!, one line each: " + checkKeys(checks));
            check(tabs.indexOfComponent(field(ws, "verificationPanel", Component.class)) < 0
                            && tabs.getTitleAt(tabs.indexOfComponent(checks)).startsWith("Quality check"),
                    "one Quality check tab; the old Verification tab is gone");
            ChecksPanel.Line rules = null;
            ChecksPanel.Line reasoner = null;
            ChecksPanel.Line oopsLine = null;
            for (ChecksPanel.Line l : checks.lines()) {
                if (l.key.equals("rules")) rules = l;
                if (l.key.equals("reasoner")) reasoner = l;
                if (l.key.equals("oops")) oopsLine = l;
            }
            check(rules.status == ChecksPanel.Status.BAD && rules.sentence.startsWith("hasLocation is a link to another thing"),
                    "OWL rules: ✗ and the cause in plain words: " + rules.sentence);
            List<String> ruleButtons = new java.util.ArrayList<>();
            for (JButton b : rules.buttons) ruleButtons.add(b.getText());
            check(ruleButtons.contains("Keep hasLocation as link") && ruleButtons.contains("Keep hasLocation as value"),
                    "with the two fixes on the line: " + ruleButtons);
            check(reasoner.status == ChecksPanel.Status.WARN && reasoner.sentence.startsWith("No reasoner is installed"),
                    "the reasoner is not skipped because of the problem (here no reasoner is installed): " + reasoner.sentence);
            check(oopsLine.status == ChecksPanel.Status.OK && oopsLine.sentence.contains("1 minor one"),
                    "OOPS!: only a minor pitfall: " + oopsLine.sentence);
            OopsPanel embedded = field(ws, "oopsPanel", OopsPanel.class);
            check(field(embedded, "table", JTable.class).getRowCount() == 1
                            && !field(embedded, "showMinor", javax.swing.JCheckBox.class).isVisible(),
                    "with nothing more serious, the minor pitfall is listed without ticking anything");
            List<String> all = new java.util.ArrayList<>();
            collectButtons(checks, all);
            check(!all.contains("Review finding…") && !all.contains("Propose correction…")
                            && !all.contains("Check syntax + OWL 2 DL") && !all.contains("Check with Protégé reasoner")
                            && !all.contains("Untick rows involved"),
                    "no expert controls: no decisions, no corrections, no manual re-checks: " + all);
            @SuppressWarnings("unchecked")
            List<String> listed = (List<String>) warnings.invoke(ws);
            check(listed.get(0).startsWith("Problem: hasLocation is a link to another thing"), "Apply lists the cause first: " + listed);
            boolean repeats = false;
            for (String w : listed) if (w.startsWith("OWL 2 DL profile") || w.startsWith("OWL rules")) repeats = true;
            check(!repeats, "and not the four OWL 2 DL lines that repeat the same mistake: " + listed);
            checks.select("rules");
            JTextArea detail = field(checks, "detail", JTextArea.class);
            JButton technical = field(checks, "technicalToggle", JButton.class);
            check(!detail.getText().contains("UseOfUndeclaredDataProperty") && technical.isVisible(),
                    "the details are plain; the checkers' words are behind Show technical details");
            SwingUtilities.invokeAndWait(technical::doClick);
            check(detail.getText().contains("— Technical details —"), "which shows them");

            // The fix on the line: the draft is rewritten and checked again.
            JButton keepValue = rules.buttons.get(1);
            SwingUtilities.invokeAndWait(keepValue::doClick);
            flushEdt();
            check(waitFor(() -> {
                for (ChecksPanel.Line l : checks.lines()) if (l.key.equals("rules")) return l.status == ChecksPanel.Status.OK;
                return false;
            }), "after Keep as value, OWL rules: ✓");

            // The details keep room at laptop size; no checker codes in the sentence.
            checks.setSize(760, 420);
            layoutAll(checks);
            Component linesArea = checks.getComponent(0);
            check(linesArea.getHeight() <= (int) (420 * 0.6) + 2, "the lines take at most 60 % of the height: "
                    + linesArea.getHeight());
            check(ChecksPanel.withoutCode("A data property is used but never declared (UseOfUndeclaredDataProperty)")
                            .equals("A data property is used but never declared"),
                    "the checker's code is left out of the sentence");

            // Leave out these rows: unticked, and Change Preview shows them.
            ChangeProposal now = field(ws, "activeProposal", ChangeProposal.class);
            Method leave = CopilotWorkspace.class.getDeclaredMethod("leaveOutRows", List.class);
            leave.setAccessible(true);
            ProposedChange row = now.changes().get(0);
            SwingUtilities.invokeAndWait(() -> { try { leave.invoke(ws, java.util.Collections.singletonList(row)); } catch (Exception e) { throw new RuntimeException(e); } });
            check(!row.isSelected() && tabs.getSelectedComponent() == field(ws, "changePreviewPanel", ChangePreviewPanel.class),
                    "Leave out these rows unticks them and shows Change Preview");
            javax.swing.JLabel statusLine = field(ws, "status", javax.swing.JLabel.class);
            check(statusLine.getText().equals("Left out 1 row. Tick it again in Change Preview to bring it back."),
                    "one row: \"it\", not \"them\": " + statusLine.getText());

            // Nothing ticked: every check says so (the reasoner said "Checking…" for ever).
            for (ProposedChange r : now.changes()) r.setSelected(false);
            Method selectionChanged = CopilotWorkspace.class.getDeclaredMethod("onProposalSelectionChanged");
            selectionChanged.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> { try { selectionChanged.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
            Thread.sleep(OopsCheck.START_DELAY_MS + 200);
            flushEdt();
            checks.refresh();
            boolean running = false;
            boolean said = true;
            for (ChecksPanel.Line l : checks.lines()) {
                if (l.status == ChecksPanel.Status.RUNNING) running = true;
                if (!l.key.equals("oops") && !l.sentence.startsWith("Nothing is ticked")) said = false;
            }
            check(!running && said, "with nothing ticked no line says Checking…, and each says nothing is ticked");
            for (ProposedChange r : now.changes()) r.setSelected(true);
            SwingUtilities.invokeAndWait(() -> { try { selectionChanged.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });

            // The basic check's technical note, in plain words.
            ChangeProposal noted = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(ttl).ontology(), target),
                    java.util.Collections.singletonList("The model output required deterministic Turtle syntax repair before "
                            + "OWLAPI could parse it."), java.util.Collections.emptyList(), false);
            check(DraftFixes.plainNotes(noted).get(0).equals("The model's Turtle had small syntax slips; the plugin fixed "
                    + "them before reading it."), "the syntax-repair note in plain words");

            // RIGOR-Lite: the same three checks, no OOPS!; Direct NL→OWL: no Checks tab.
            OWLOntology rigorTarget = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            CopilotProject rigorProject = new CopilotProject();
            rigorProject.setApprovedMethod(Methodology.RIGOR.name());
            CopilotWorkspace rigor = new CopilotWorkspace(rigorProject, new LlmService(), realApplyManager(rigorTarget), null);
            ChangeProposal rigorDraft = new ChangeProposal("draft", "", "", Methodology.RIGOR.name(), "m", rigorTarget,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(ttl).ontology(), rigorTarget));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(rigor, rigorDraft); } catch (Exception e) { throw new RuntimeException(e); } });
            check(checkKeys(field(rigor, "checksPanel", ChecksPanel.class)).equals(java.util.Arrays.asList("rules", "reasoner")),
                    "RIGOR-Lite: OWL rules and the reasoner (no generated file here), no OOPS!");
            CopilotWorkspace direct = new CopilotWorkspace(new CopilotProject(), new LlmService(), realApplyManager(rigorTarget), null);
            ChangeProposal directDraft = new ChangeProposal("draft", "", "", Methodology.DIRECT_NL_OWL.name(), "m", rigorTarget,
                    GeneratedProposalBuilder.build(OntologyGenerator.parseOffline(ttl).ontology(), rigorTarget));
            SwingUtilities.invokeAndWait(() -> { try { show.invoke(direct, directDraft); } catch (Exception e) { throw new RuntimeException(e); } });
            check(field(direct, "resultTabs", JTabbedPane.class).indexOfComponent(field(direct, "checksPanel", ChecksPanel.class)) < 0,
                    "Direct NL→OWL: no checks, as before");
        } finally {
            OopsConsent.forTests = null;
            OopsCheck.transportForTests = null;
        }
    }

    /** Since 0.9.28 (phase 3): the warning box, the folded Source, tabs on one row, and step 4 without a draft. */
    private static void step4028() throws Exception {
        String ns = "http://example.org/bikes#";
        String ttl = "@prefix : <" + ns + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
                + ":DockingStation a owl:Class .\n:Bike a owl:Class .\n:EBike a owl:Class ; rdfs:subClassOf :Bike .\n"
                + ":hasLocation a owl:ObjectProperty ; rdfs:domain :DockingStation ; rdfs:range xsd:string .\n";
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        CopilotProject project = new CopilotProject();
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        CopilotWorkspace ws = new CopilotWorkspace(project, new LlmService(), realApplyManager(target), null);
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(ttl);
        ChangeProposal draft = new ChangeProposal("draft", "", "", Methodology.NEON_GPT.name(), "m", target,
                GeneratedProposalBuilder.build(parsed.ontology(), target), java.util.Collections.singletonList("A note."),
                com.example.protege.copilot.analysis.DraftQualityValidator.evaluate(parsed.ontology(), ns, false).blockers(),
                false);
        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        Method cqs = CopilotWorkspace.class.getDeclaredMethod("showGeneratedCqs", String.class);
        cqs.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { cqs.invoke(ws, "1. Where is a bike?"); } catch (Exception e) { throw new RuntimeException(e); } });
        flushEdt();
        ChangePreviewPanel preview = field(ws, "changePreviewPanel", ChangePreviewPanel.class);
        JPanel box = field(preview, "qualityPanel", JPanel.class);
        javax.swing.JLabel headline = field(preview, "qualityHeadline", javax.swing.JLabel.class);
        check(box.getBackground().equals(ChangePreviewPanel.PROBLEM_BG)
                        && !ChangePreviewPanel.PROBLEM_BG.equals(new java.awt.Color(255, 248, 222)),
                "the problem box is amber, not the pale yellow of a modified row");
        check(headline.getText().startsWith("⚠ 1 problem in this draft") && !field(preview, "qualityArea", JTextArea.class).getText().contains("⛔"),
                "with ⚠, which Protégé's font has (no ⛔): " + headline.getText());
        preview.setSize(760, 520);
        layoutAll(preview);
        JScrollPane text = field(preview, "qualityScroll", JScrollPane.class);
        check(headline.getY() + headline.getHeight() <= text.getY(), "the headline is not drawn over the first line: headline ends at "
                + (headline.getY() + headline.getHeight()) + ", text starts at " + text.getY());
        check(box.getHeight() >= box.getPreferredSize().height, "the box gets its whole height");
        JScrollPane source = field(preview, "provenanceScroll", JScrollPane.class);
        JButton sourceToggle = field(preview, "provenanceToggle", JButton.class);
        check(!source.isVisible() && sourceToggle.getText().startsWith("Where this draft comes from"),
                "\"Source / provenance\" is folded away");
        SwingUtilities.invokeAndWait(sourceToggle::doClick);
        check(source.isVisible(), "one click shows it");

        JTabbedPane tabs = field(ws, "resultTabs", JTabbedPane.class);
        List<String> titles = new java.util.ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) titles.add(tabs.getTitleAt(i).replaceAll(" · \\d+$", ""));
        check(titles.equals(java.util.Arrays.asList("Change Preview", "Change Explanation", "Graph", "CQs",
                "Manchester Syntax", "Quality check", "Run report")), "NeOn-GPT's seven tabs, Change Explanation second: " + titles);
        // Since 0.9.29 with the longer names the user chose: about 750 px are free at laptop width (1366).
        tabs.setSize(740, 400);
        tabs.doLayout();
        check(tabs.getUI().getTabRunCount(tabs) == 1, "they fit on one row at 740 px: " + tabs.getUI().getTabRunCount(tabs) + " rows");

        Method discard = CopilotWorkspace.class.getDeclaredMethod("discardProposal");
        discard.setAccessible(true);
        target.getOWLOntologyManager().addAxiom(target, target.getOWLOntologyManager().getOWLDataFactory().getOWLDeclarationAxiom(
                target.getOWLOntologyManager().getOWLDataFactory().getOWLClass(IRI.create(ns + "Station"))));
        SwingUtilities.invokeAndWait(() -> { try { discard.invoke(ws); } catch (Exception e) { throw new RuntimeException(e); } });
        flushEdt();
        List<String> left = new java.util.ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) left.add(tabs.getTitleAt(i));
        check(left.equals(java.util.Arrays.asList("Change Preview", "Graph")),
                "without a draft only Change Preview and Graph stay (no empty tabs): " + left);
        check(tabs.getSelectedIndex() == 0, "and Change Preview's page, which says what to do next, is in front");
        ProposalGraphPanel graph = field(ws, "graphPanel", ProposalGraphPanel.class);
        check(graph.showsOntology() && graph.getPreferredSize().height > 120, "the Graph shows the open ontology");
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(700, 400, java.awt.image.BufferedImage.TYPE_INT_RGB);
        graph.setSize(700, 400);
        graph.paint(image.getGraphics());
        javax.swing.JLabel status = field(ws, "status", javax.swing.JLabel.class);
        check(status.getText().equals("Draft discarded. The ontology did not change."), "plain status: " + status.getText());
        // While a run is going, the empty page says the draft is on its way (it used to say "Nothing to review").
        AnalysisPanel analysis = field(ws, "analysisPanel", AnalysisPanel.class);
        @SuppressWarnings("unchecked")
        java.util.function.Consumer<Boolean> runState = field(analysis, "runStateSink", java.util.function.Consumer.class);
        javax.swing.JLabel emptyTitle = field(preview, "emptyTitle", javax.swing.JLabel.class);
        SwingUtilities.invokeAndWait(() -> runState.accept(true));
        check(emptyTitle.getText().equals("Your draft is on its way")
                        && field(preview, "emptyHint", JTextArea.class).getText().contains("still writing"),
                "during a run step 4 says the draft is on its way: " + emptyTitle.getText());
        SwingUtilities.invokeAndWait(() -> runState.accept(false));
        check(emptyTitle.getText().equals("Nothing to review"), "and after it, Nothing to review again");

        SwingUtilities.invokeAndWait(() -> { try { show.invoke(ws, draft); } catch (Exception e) { throw new RuntimeException(e); } });
        List<String> back = new java.util.ArrayList<>();
        for (int i = 0; i < tabs.getTabCount(); i++) back.add(tabs.getTitleAt(i).replaceAll(" · \\d+$", ""));
        check(back.subList(0, 4).equals(java.util.Arrays.asList("Change Preview", "Change Explanation", "Graph", "Manchester Syntax"))
                        && !graph.showsOntology(), "a new draft brings the tabs back in order: " + back);
        String run = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/NeonRunView.java")), StandardCharsets.UTF_8);
        check(run.contains("In step 4, OOPS! also looks for common modeling mistakes, if you agreed"),
                "the Run NeOn-GPT window names OOPS! among the checks");
    }

    private static void layoutAll(Component c) {
        if (c instanceof java.awt.Container) {
            ((java.awt.Container) c).doLayout();
            for (Component child : ((java.awt.Container) c).getComponents()) layoutAll(child);
        }
    }

    /** Since 0.9.27 (phase 3b): property labels cover neither boxes nor each other; parallel lines part. */
    private static void propertyLabels027() throws Exception {
        StringBuilder t = new StringBuilder("@prefix : <http://example.org/bikes#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
        for (String c : new String[]{"Member", "Rental", "DockingStation", "Bike", "Payment", "Repair"}) {
            t.append(':').append(c).append(" a owl:Class .\n");
        }
        String[][] props = {{"hasRental", "Member", "Rental"}, {"startStation", "Rental", "DockingStation"},
                {"endStation", "Rental", "DockingStation"}, {"rentedBike", "Rental", "Bike"},
                {"locatedAt", "Bike", "DockingStation"}, {"forRental", "Payment", "Rental"},
                {"hasPayment", "Rental", "Payment"}, {"hasRepair", "Bike", "Repair"}, {"refersFriend", "Member", "Member"}};
        for (String[] p : props) {
            t.append(':').append(p[0]).append(" a owl:ObjectProperty ; rdfs:domain :").append(p[1])
                    .append(" ; rdfs:range :").append(p[2]).append(" .\n");
        }
        ProposalGraphPanel graph = new ProposalGraphPanel();
        graph.setProposal(proposal(t.toString(), Methodology.NEON_GPT.name()));
        for (int width : new int[]{560, 850, 1200}) {
            check(graph.overlappingLabels(width) == 0, "no property label covers a box or another label at width "
                    + width + ": " + graph.overlappingLabels(width));
            check(graph.propertyLinesThroughBoxes(width) == 0, "no property line runs through another box at width "
                    + width + ": " + graph.propertyLinesThroughBoxes(width));
        }
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/ProposalGraphPanel.java")), StandardCharsets.UTF_8);
        int lines = source.indexOf("for (PropertyDraw draw : properties) paintPropertyLine(g, draw);");
        int boxes = source.indexOf("if (box != null) paintNode(g, entry.getKey(), entry.getValue(), box);");
        int labels = source.indexOf("for (PropertyDraw draw : properties) paintPropertyLabel(g, draw);");
        check(lines > 0 && boxes > lines && labels > boxes, "property lines under the boxes, labels on top");
        check(source.contains("QuadCurve2D") && source.contains("PARALLEL_GAP"),
                "several properties between two classes are drawn as separate curves");
    }

    private static void collectButtons(Component c, List<String> out) {
        if (c instanceof JButton) out.add(((JButton) c).getText());
        if (c instanceof java.awt.Container) for (Component child : ((java.awt.Container) c).getComponents()) collectButtons(child, out);
    }

    /** Since 0.9.26 the small-model note in the chat can be closed with ×, until the model changes. */
    private static void smallModelNote026() throws Exception {
        LlmService llm = new LlmService();
        llm.settings().setModel("qwen2.5:7b");
        // A local endpoint where no Ollama answers: Settings otherwise swaps in whichever model this
        // machine's Ollama has installed, and the test would depend on the machine.
        llm.settings().setEndpoint("http://127.0.0.1:9/api/chat");
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), llm, null, null);
        ChatPanel chat = field(ws, "chatPanel", ChatPanel.class);
        javax.swing.JPanel note = field(chat, "smallModelBox", javax.swing.JPanel.class);
        JButton close = field(chat, "closeSmallModel", JButton.class);
        SwingUtilities.invokeAndWait(chat::refreshContext);
        check(note.isVisible() && close.getText().equals("×"), "a small local model shows the note, with ×");
        SwingUtilities.invokeAndWait(close::doClick);
        check(!note.isVisible(), "× closes it");
        SwingUtilities.invokeAndWait(chat::refreshContext);
        check(!note.isVisible(), "and it stays closed when the chat refreshes");
        llm.settings().setModel("phi3:3.8b");
        SwingUtilities.invokeAndWait(chat::refreshContext);
        check(note.isVisible(), "another small model shows it again");
        llm.settings().setModel("qwen2.5:14b");
        SwingUtilities.invokeAndWait(chat::refreshContext);
        check(!note.isVisible(), "a larger model: no note");
    }

    /** Since 0.9.26: with no reasoner chosen in Protégé, the installed HermiT is used (Pellet otherwise). */
    private static void hermitFallback026() throws Exception {
        Method pick = Class.forName("com.example.protege.copilot.analysis.ProposalReasonerValidator")
                .getDeclaredMethod("installedHermit", Object.class);
        pick.setAccessible(true);
        Object hermit = new FakeInfo("HermiT 1.4.3.456");
        Object chosen = pick.invoke(null, new FakeManager(new FakeInfo("ELK 0.6.0"), new FakeInfo("Pellet"), hermit));
        check(chosen == hermit, "HermiT is chosen when installed");
        Object pellet = new FakeInfo("Pellet");
        check(pick.invoke(null, new FakeManager(new FakeInfo("ELK 0.6.0"), pellet)) == pellet, "else Pellet");
        check(pick.invoke(null, new FakeManager(new FakeInfo("ELK 0.6.0"))) == null, "ELK alone is not used: it cannot say whether a draft is consistent");
    }

    public static final class FakeInfo {
        private final String name;
        FakeInfo(String name) { this.name = name; }
        public String getReasonerName() { return name; }
    }

    public static final class FakeManager {
        private final java.util.Set<Object> installed = new java.util.LinkedHashSet<>();
        FakeManager(Object... infos) { installed.addAll(java.util.Arrays.asList(infos)); }
        public java.util.Set<Object> getInstalledReasonerFactories() { return installed; }
    }

    /** Since 0.9.26: named steps, the chat always there, no greyed tab, a short step 3, pinned Approve. */
    private static void layout026(CopilotWorkspace workspace, String turtle) throws Exception {
        JComboBox<?> steps = field(workspace, "workflow", JComboBox.class);
        javax.swing.JPanel stepper = field(workspace, "stepper", javax.swing.JPanel.class);
        steps.setSelectedIndex(1);
        List<JButton> named = new java.util.ArrayList<>();
        for (Component c : stepper.getComponents()) if (c instanceof JButton) named.add((JButton) c);
        check(named.size() == 4, "four steps in the step row: " + named.size());
        String[] expected = {"1  Purpose & scope", "2  Inputs", "3  Generate", "4  Review & apply"};
        for (int i = 0; i < 4; i++) {
            check(named.get(i).getText().equals(expected[i]), "step " + (i + 1) + " is called " + expected[i] + ": " + named.get(i).getText());
            check((named.get(i).getUI() instanceof UiUtils.PrimaryButtonUI) == (i == 1), "only the current step is filled: " + i);
        }
        named.get(0).doClick();
        check(steps.getSelectedIndex() == 0, "clicking an earlier step goes there");
        named.get(3).doClick();
        // Since 0.9.33: going on from the step row stops at the first gap, marked in red.
        check(steps.getSelectedIndex() == 2 && MissingMark.shown(field(workspace, "analysisPanel", AnalysisPanel.class).generateButton()),
                "clicking a later step with no draft yet stops at Generate, ▶ in red");
        MissingMark.clearAll();

        // No greyed tab: Generated CQs is there only when NeOn-GPT wrote some.
        JTabbedPane tabs = field(workspace, "resultTabs", JTabbedPane.class);
        Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
        show.setAccessible(true);
        show.invoke(workspace, proposal(turtle, Methodology.ONTOGENIA.name()));
        check(tabs.indexOfTab(CopilotWorkspace.CQS_TITLE) < 0, "no Generated CQs tab for Ontogenia");
        for (int i = 0; i < tabs.getTabCount(); i++) check(tabs.isEnabledAt(i), "no greyed tab: " + tabs.getTitleAt(i));
        Method cqs = CopilotWorkspace.class.getDeclaredMethod("showGeneratedCqs", String.class);
        cqs.setAccessible(true);
        cqs.invoke(workspace, "Which bikes are electric?");
        check(tabs.indexOfTab(CopilotWorkspace.CQS_TITLE) == tabs.indexOfTab("Graph") + 1,
                "the CQ tab appears right after the Graph once there are CQs (since 0.9.29 after Change Explanation too)");
        cqs.invoke(workspace, "");
        check(tabs.indexOfTab(CopilotWorkspace.CQS_TITLE) < 0, "and goes again when there are none");

        // A status message belongs to its step.
        CopilotContext context = field(workspace, "context", CopilotContext.class);
        context.reportStatus("Approved NeOn-GPT. Click Next to go on.");
        steps.setSelectedIndex(2);
        javax.swing.JLabel status = field(workspace, "status", javax.swing.JLabel.class);
        check(status.getText().trim().isEmpty(), "changing step clears the old status line: " + status.getText());

        // Step 3 shows the run only; since 0.9.29 the old concept-extraction panel is gone.
        AnalysisPanel analysis = field(workspace, "analysisPanel", AnalysisPanel.class);
        Component summary = field(analysis, "summaryScroll", Component.class);
        check(summary.getParent() == field(analysis, "body", Component.class), "step 3: the run's progress");
        List<String> stepButtons = new java.util.ArrayList<>();
        collectButtons(analysis, stepButtons);
        boolean noTools = true;
        for (String b : stepButtons) {
            if (b.contains("concept extraction") || b.startsWith("Analyse with") || b.equals("Review ticked changes")
                    || b.equals("Load from ontology")) noTools = false;
        }
        check(noTools, "no concept-extraction panel or its buttons on step 3: " + stepButtons);
        boolean noField = true;
        for (java.lang.reflect.Field f : AnalysisPanel.class.getDeclaredFields()) {
            if (f.getName().equals("toolsToggle") || f.getName().equals("conceptTable")) noField = false;
        }
        check(noField, "and its code is gone too");

        // Step 1: Approve is never scrolled out of reach.
        RequirementsPanel brief = field(workspace, "requirementsPanel", RequirementsPanel.class);
        check(SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, brief.approveButton()) == null
                        && SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, brief.recommendButton()) == null,
                "Recommend and Approve are pinned under the brief, not inside its scrolling page");
    }

    /** Since 0.9.26 the model settings (never the key) come back in the next session. */
    private static void settingsMemory026() throws Exception {
        java.util.prefs.Preferences prefs = new MemoryPrefs();
        com.example.protege.copilot.llm.LlmSettings chosen = new com.example.protege.copilot.llm.LlmSettings();
        chosen.setProvider(com.example.protege.copilot.llm.LlmProvider.OPENROUTER);
        chosen.setModel("openai/gpt-4o-mini");
        chosen.setTimeoutSeconds(321);
        Method save = com.example.protege.copilot.llm.SettingsMemory.class.getDeclaredMethod("save",
                com.example.protege.copilot.llm.LlmSettings.class, java.util.prefs.Preferences.class);
        Method load = com.example.protege.copilot.llm.SettingsMemory.class.getDeclaredMethod("load",
                com.example.protege.copilot.llm.LlmSettings.class, java.util.prefs.Preferences.class);
        save.setAccessible(true);
        load.setAccessible(true);
        save.invoke(null, chosen, prefs);
        com.example.protege.copilot.llm.LlmSettings next = new com.example.protege.copilot.llm.LlmSettings();
        load.invoke(null, next, prefs);
        check(next.provider() == com.example.protege.copilot.llm.LlmProvider.OPENROUTER
                        && next.model().equals("openai/gpt-4o-mini") && next.endpoint().equals(chosen.endpoint())
                        && next.timeoutSeconds() == 321,
                "settings come back: " + next.provider() + " " + next.model() + " " + next.timeoutSeconds());
        for (String key : prefs.keys()) check(!key.toLowerCase(java.util.Locale.ROOT).contains("key"), "no key is stored: " + key);
        com.example.protege.copilot.llm.LlmSettings fresh = new com.example.protege.copilot.llm.LlmSettings();
        load.invoke(null, fresh, new MemoryPrefs());
        // Since 0.9.30 a first start is OpenRouter (was Ollama); since 0.9.31 (user's choice) with GPT-5.6 Luna.
        check(fresh.provider() == com.example.protege.copilot.llm.LlmProvider.OPENROUTER
                        && fresh.model().equals("openai/gpt-5.6-luna")
                        && fresh.endpoint().equals("https://openrouter.ai/api/v1/chat/completions"),
                "nothing saved: OpenRouter with GPT-5.6 Luna: " + fresh.provider() + " " + fresh.model());
        check(fresh.maxOutputTokens() >= 16000 && fresh.timeoutSeconds() >= 600,
                "Gemini thinks before answering: the first start gets 16,000 output tokens: " + fresh.maxOutputTokens());
        prefs.put("provider", "NO_SUCH_PROVIDER");
        com.example.protege.copilot.llm.LlmSettings broken = new com.example.protege.copilot.llm.LlmSettings();
        load.invoke(null, broken, prefs);
        check(broken.provider() == com.example.protege.copilot.llm.LlmProvider.OPENROUTER
                        && broken.model().equals("openai/gpt-5.6-luna"), "an unknown provider: the first-start default");
        check(new com.example.protege.copilot.llm.LlmSettings().provider() == com.example.protege.copilot.llm.LlmProvider.OLLAMA,
                "the built-in defaults (tests, evaluation harness) stay Ollama");
        String view = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/CopilotPanel.java")), StandardCharsets.UTF_8);
        String workspace = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        check(view.contains("SettingsMemory.load(llm.settings())"), "the Protégé view loads them");
        check(workspace.contains("SettingsMemory.save(context.llm().settings())")
                        && !workspace.contains("SettingsMemory.load"), "only closing Settings saves them");
    }

    /** Preferences kept in memory, so the test never touches the user's own. */
    private static final class MemoryPrefs extends java.util.prefs.AbstractPreferences {
        private final java.util.Map<String, String> values = new java.util.HashMap<>();
        MemoryPrefs() { super(null, ""); }
        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { values.clear(); }
        @Override protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
        @Override protected String[] childrenNamesSpi() { return new String[0]; }
        @Override protected java.util.prefs.AbstractPreferences childSpi(String name) { return new MemoryPrefs(); }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }

    /** The Explanation tab's session: every change applied, batch by batch, and every explanation. */
    private static void sessionChanges(CopilotWorkspace workspace, ExplanationPanel explanation, Method remember,
                                       Method show, String turtle) throws Exception {
        String source = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java")), StandardCharsets.UTF_8);
        int applyAt = source.indexOf("context.modelManager().applyChanges(changes)");
        check(applyAt > 0 && source.indexOf("explanationPanel.applied(activeProposal)") > applyAt,
                "Apply records the applied rows in the Explanation tab's session");
        check(source.contains("\"rows\", String.join(\" | \", appliedRows)"), "the activity log names the applied rows");

        ChangeProposal first = proposal(turtle, Methodology.ONTOGENIA.name());
        show.invoke(workspace, first);
        ProposedChange unticked = first.changes().get(first.changes().size() - 1);
        unticked.setSelected(false);
        explanation.applied(first);
        int appliedRows = first.changes().size() - 1;
        JButton sessionButton = field(explanation, "sessionButton", JButton.class);
        check(sessionButton.getText().equals("This session (" + appliedRows + ")"),
                "the session counts the applied changes: " + sessionButton.getText());
        ProposedChange explainedRow = first.changes().get(0);
        remember.invoke(explanation, explainedRow, "m", "### What it means here\nA horse is a herbivore.");

        ChangeProposal second = proposal(turtle, Methodology.NEON_GPT.name());
        show.invoke(workspace, second);
        JComboBox<?> picker = field(explanation, "changes", JComboBox.class);
        java.util.List<Object> items = new java.util.ArrayList<>();
        for (int i = 0; i < picker.getItemCount(); i++) items.add(picker.getItemAt(i));
        check(items.containsAll(second.changes()) && items.contains(explainedRow) && !items.contains(unticked),
                "after a new proposal, the changes applied earlier can still be picked and explained");
        Method label = ExplanationPanel.class.getDeclaredMethod("label", ProposedChange.class);
        label.setAccessible(true);
        check(((String) label.invoke(explanation, explainedRow)).endsWith("(applied earlier)"),
                "an earlier change says it was applied earlier");
        Method proposalOf = ExplanationPanel.class.getDeclaredMethod("proposalOf", ProposedChange.class);
        proposalOf.setAccessible(true);
        check(proposalOf.invoke(explanation, explainedRow) == first,
                "an earlier change is explained with its own proposal's context");
        remember.invoke(explanation, second.changes().get(0), "m", "Not applied yet.");

        String page = explanation.sessionMarkdown();
        check(page.contains("## Changes applied") && page.contains(first.title()) && page.contains("(" + appliedRows + ")"),
                "the session lists each Apply with its proposal and size");
        boolean allListed = true;
        String list = page.substring(page.indexOf("## Changes applied"), page.indexOf("## Explanations"));
        for (int i = 0; i < appliedRows; i++) allListed &= list.contains(first.changes().get(i).summary());
        check(allListed && !list.contains("- + " + unticked.summary() + "\n"),
                "every applied change is listed, the unticked one is not");
        check(list.contains(explainedRow.summary() + " · *explained below*"), "explained changes are marked in the list");
        check(page.contains("#### What it means here") && page.contains("A horse is a herbivore."),
                "explanations follow, their headings one level down");
        check(page.contains(second.changes().get(0).summary() + " (not applied)"),
                "an explanation of a change that was not applied says so");
        check(page.contains("2 explained") && page.contains("change") && page.contains("applied"),
                "the session page sums up: " + page.substring(0, Math.min(160, page.length())));

        invoke(workspace, "onOntologySaved");
        String fresh = explanation.sessionMarkdown();
        check(fresh.contains("no changes applied, 0 explained") && sessionButton.getText().equals("This session (0)"),
                "saving the ontology starts a new list");
        items.clear();
        for (int i = 0; i < picker.getItemCount(); i++) items.add(picker.getItemAt(i));
        check(!items.contains(explainedRow) && items.containsAll(second.changes()),
                "a new session keeps the open proposal and drops the earlier changes");
        for (ProposedChange row : first.changes()) row.setSelected(true);
    }

    /** Ontogenia's inputs step: suggested patterns to tick and add, beside search and load. */
    private static void patternSuggestions(CopilotWorkspace workspace, CopilotProject project) throws Exception {
        JComboBox<?> steps = field(workspace, "workflow", JComboBox.class);
        steps.setSelectedIndex(1);
        InputsPanel inputs = field(workspace, "inputsPanel", InputsPanel.class);
        PatternSuggestionsPanel panel = field(workspace, "patternSuggestions", PatternSuggestionsPanel.class);
        CopilotContext context = field(workspace, "context", CopilotContext.class);
        check(panel.getParent() != null && panel.getParent().isVisible(), "Ontogenia: the suggestions are on the inputs step");
        java.awt.Container slot = panel.getParent();
        java.awt.LayoutManager around = slot.getParent().getLayout();
        check(around instanceof java.awt.BorderLayout
                        && java.awt.BorderLayout.SOUTH.equals(((java.awt.BorderLayout) around).getConstraints(slot))
                        && ((java.awt.BorderLayout) around).getLayoutComponent(java.awt.BorderLayout.CENTER)
                                == field(inputs, "split", javax.swing.JSplitPane.class),
                "Ontogenia: the suggestions are under the inputs and editor, so typing CQs does not push the editor away");
        check(!field(inputs, "patternSearchButton", JButton.class).isVisible()
                        && !field(inputs, "patternButton", JButton.class).isVisible(),
                "one place for patterns: the suggestions' own Search and Load buttons");
        check(field(panel, "search", JButton.class).isVisible() && field(panel, "load", JButton.class).isVisible(),
                "Search ODP patterns… and Load pattern files… beside the suggestions");

        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, "Roles",
                "1. Which role does a person play in an organization?\n2. Who is working for which company?"));
        invoke(panel, "refreshKeywords");
        Method visibleMethod = PatternSuggestionsPanel.class.getDeclaredMethod("visible");
        visibleMethod.setAccessible(true);
        List<?> shown = (List<?>) visibleMethod.invoke(panel);
        List<String> shownNames = new java.util.ArrayList<>();
        for (Object o : shown) {
            shownNames.add(((com.example.protege.copilot.analysis.PatternRecommender.Suggestion) o).entry().folder());
        }
        check(shownNames.contains("Time_indexed_person_role") && shownNames.contains("ActingFor"),
                "suggestions follow the CQs: " + shownNames);
        check(!shownNames.contains("AgentRole"), "a pattern already added is not suggested again");
        javax.swing.JTextArea status = field(panel, "status", javax.swing.JTextArea.class);
        check(status.getText().contains("Keyword match") && status.getText().contains("eXtreme Design")
                        && status.getText().contains("already added"),
                "the suggestions say how they were made and what is already added: " + status.getText());
        JButton addTicked = field(panel, "addTicked", JButton.class);
        check(addTicked.isVisible() && !addTicked.isEnabled(), "nothing ticked: Add ticked waits");
        @SuppressWarnings("unchecked")
        java.util.Set<String> ticked = field(panel, "ticked", java.util.Set.class);
        ticked.add("ActingFor");
        ticked.add("Time_indexed_person_role");
        invoke(panel, "render");
        check(addTicked.isEnabled() && addTicked.getText().equals("Add 2 ticked"), "ticking enables Add: " + addTicked.getText());

        JButton suggest = field(panel, "suggest", JButton.class);
        check(!suggest.isVisible(), "keyword mode needs no Suggest button: it follows the CQs");
        context.setPatternRecommender(com.example.protege.copilot.analysis.PatternRecommender.Mode.LLM);
        check(suggest.isVisible() && suggest.isEnabled() && ((List<?>) visibleMethod.invoke(panel)).isEmpty(),
                "LLM mode: nothing is sent until Suggest is clicked");
        check(status.getText().contains("Click Suggest") && status.getText().contains("(1 call)"),
                "LLM mode says what one click costs: " + status.getText());
        context.setPatternRecommender(com.example.protege.copilot.analysis.PatternRecommender.Mode.KEYWORDS);
        check(!suggest.isVisible() && !((List<?>) visibleMethod.invoke(panel)).isEmpty(),
                "back to keyword match");
        // Since 0.9.32 (point 16) the choice is made here, next to the suggestions: "Suggest by" (no longer in Settings).
        javax.swing.JRadioButton byKeywords = field(panel, "byKeywords", javax.swing.JRadioButton.class);
        javax.swing.JRadioButton byModel = field(panel, "byModel", javax.swing.JRadioButton.class);
        check(byKeywords.isSelected() && !byModel.isSelected()
                        && byKeywords.getText().equals("Keywords (instant, free)")
                        && byModel.getText().equals("The model (better matches, one request)"),
                "the panel says how patterns are suggested: Keywords is on");
        byModel.doClick();
        check(context.patternRecommender() == com.example.protege.copilot.analysis.PatternRecommender.Mode.LLM
                && suggest.isVisible(), "choosing The model switches to it, with Suggest");
        context.setPatternRecommender(com.example.protege.copilot.analysis.PatternRecommender.Mode.KEYWORDS);
        check(byKeywords.isSelected() && !byModel.isSelected() && !suggest.isVisible(), "and the buttons follow a change from elsewhere");
        String settingsCode = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/SettingsPanel.java")), StandardCharsets.UTF_8);
        check(!settingsCode.contains("recommenderBox") && !settingsCode.contains("\"Ontogenia pattern suggestions\"")
                        && !status.getText().contains("Settings"),
                "Settings no longer has the pattern choice, and nothing points there");

        // v0.9.17: a CQ no pattern fits is named, with a search from its words and the LLM for it.
        for (com.example.protege.copilot.model.InputArtifact input
                : new java.util.ArrayList<>(project.inputsOfType(com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS))) {
            project.removeInput(input);
        }
        project.addInput(new com.example.protege.copilot.model.InputArtifact(
                com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS, "Diet",
                "What do species eat?\nAre horses carnivore?"));
        invoke(panel, "refreshKeywords");
        javax.swing.JPanel gaps = field(panel, "gaps", javax.swing.JPanel.class);
        javax.swing.JTextArea gapText = field(panel, "gapText", javax.swing.JTextArea.class);
        JButton askGaps = field(panel, "askGaps", JButton.class);
        JButton searchGaps = field(panel, "searchGaps", JButton.class);
        check(gaps.isVisible() && gapText.getText().startsWith("No suggestion for CQ 2 'Are horses carnivore?'.")
                        && !gapText.getText().contains("CQ 1"),
                "the CQ no pattern fits is named: " + gapText.getText());
        check(searchGaps.getText().equals("Search with its words…") && askGaps.isVisible()
                        && askGaps.getText().equals("Ask the LLM for it (1 call)"),
                "with a search from its words and one LLM call for it: " + askGaps.getText());
        Method gapWords = PatternSuggestionsPanel.class.getDeclaredMethod("gapWords");
        gapWords.setAccessible(true);
        check(gapWords.invoke(panel).equals(java.util.Arrays.asList("horses", "carnivore", "species", "eat")),
                "the search offers that CQ's words first, then the others: " + gapWords.invoke(panel));
        check(com.example.protege.copilot.analysis.PatternRecommender.keywords(java.util.Arrays.asList(
                        "What do species eat?", "Which species eats plants?"), 12)
                        .equals(java.util.Arrays.asList("species", "eat", "plants")),
                "one search term per word, as first written");

        // What the LLM answered for that CQ joins the suggestions, first, and covers it.
        com.example.protege.copilot.analysis.PatternCatalogue bundled =
                com.example.protege.copilot.analysis.PatternCatalogue.bundled();
        @SuppressWarnings("unchecked")
        java.util.Map<String, List<com.example.protege.copilot.analysis.PatternRecommender.Suggestion>> asked =
                field(panel, "askedFor", java.util.Map.class);
        asked.put("Are horses carnivore?", com.example.protege.copilot.analysis.PatternRecommender.fromLlmAnswer(
                bundled, "[{\"pattern\": \"Classification\", \"cqs\": [1], \"why\": \"Diet classes classify species.\"}]", 8));
        invoke(panel, "refreshKeywords");
        List<?> after = (List<?>) visibleMethod.invoke(panel);
        com.example.protege.copilot.analysis.PatternRecommender.Suggestion first =
                (com.example.protege.copilot.analysis.PatternRecommender.Suggestion) after.get(0);
        check(first.entry().folder().equals("Classification") && first.cqs().equals(java.util.Arrays.asList(2))
                        && first.why().equals("Suggested by the LLM: Diet classes classify species."),
                "the LLM's pattern for CQ 2 comes first, numbered for CQ 2: " + first.cqs() + " " + first.why());
        check(!gaps.isVisible(), "CQ 2 is covered now");
        asked.put("Are horses carnivore?", new java.util.ArrayList<>());
        invoke(panel, "refreshKeywords");
        check(gaps.isVisible() && gapText.getText().contains("The LLM found none either") && !askGaps.isVisible(),
                "when the LLM found nothing either, it says so and does not offer the same call again");

        // v0.9.17: Ontogenia runs the revised prompt, with no tick and no setting to choose another.
        String runner = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/OntogeniaRunner.java")), StandardCharsets.UTF_8);
        String settings = new String(Files.readAllBytes(Paths.get(
                "src/main/java/com/example/protege/copilot/ui/SettingsPanel.java")), StandardCharsets.UTF_8);
        check(runner.contains("OntogeniaGenerator.Prompt wording = OntogeniaGenerator.Prompt.REVISED;")
                        && !runner.contains("JCheckBox") && !runner.contains("Prompt.PUBLISHED"),
                "every Ontogenia run uses the revised prompt; the run dialog has no prompt tick");
        check(!settings.contains("Published, word for word") && !settings.contains("OntogeniaGenerator.Prompt"),
                "Settings offers no other Ontogenia prompt");
    }

    private static void layout(Component component) {
        if (component instanceof Container) {
            Container container = (Container) component;
            container.doLayout();
            for (Component child : container.getComponents()) {
                layout(child);
            }
        }
    }

    private static void invoke(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private static <T> T field(Object target, String name, Class<T> type) throws Exception {
        java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(target));
    }
}
