package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.NeonAutoRepair;
import com.example.protege.copilot.analysis.NeonGptGenerator;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.llm.LlmClient;
import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.llm.LlmProvider;
import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.model.CopilotProject;
import org.semanticweb.owlapi.model.OWLOntology;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import java.util.List;

/**
 * v0.9.5 NeOn-GPT run experience, headless and without a model: the live stage board,
 * the run plan, the CQ checkpoint helpers, the run report with its repair log, and the
 * step-3 readiness summary. Real OWLAPI parses the drafts.
 */
public final class NeonRunUxSmoke {
    private static int count;
    private static void check(boolean ok, String what) {
        count++;
        if (!ok) throw new AssertionError(what);
    }

    static final String NS = "http://example.org/proj#";
    static final String GOOD = "@prefix : <" + NS + "> .\n"
            + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
            + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
            + "<http://example.org/proj> a owl:Ontology .\n"
            + ":Project a owl:Class ; rdfs:label \"Project\" .\n"
            + ":ResearchProject a owl:Class ; rdfs:subClassOf :Project ; rdfs:label \"Research project\" .\n"
            + ":Researcher a owl:Class ; rdfs:label \"Researcher\" .\n"
            + ":leads a owl:ObjectProperty ; rdfs:domain :Researcher ; rdfs:range :Project ; rdfs:label \"leads\" .\n";

    static final class Model implements LlmClient {
        @Override public String complete(String system, String user) throws LlmException {
            if (user.startsWith("Produce 6-12")) return "1. Who leads a project?\n2. Which projects exist?";
            if (user.startsWith("Serialize") || user.startsWith("Improve") || user.startsWith("Finalize")
                    || user.startsWith("NeOn-GPT verification")) return GOOD;
            return "stage output for: " + user.substring(0, Math.min(40, user.length()));
        }
        @Override public String previewRequestBody(String a, String b) { return b; }
        @Override public String describeDestination() { return "mock"; }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("rdflib-missing")) { rdflibMissing(); return; }
        // Live board: done, running, waiting; finished stages are clickable lines.
        List<String> names = NeonGptGenerator.stageNames(false);
        NeonRunView.Board board = new NeonRunView.Board(names, "test-model");
        board.started(names.get(0));
        board.done(names.get(0), "REQUIREMENTS TEXT", false);
        board.started(names.get(1));
        String text = board.render(System.currentTimeMillis(), true);
        check(text.contains("✓ 1. Requirements specification"), "finished stage marked: " + text);
        check(text.contains("▶ 2. Competency questions (generated)"), "running stage marked");
        check(text.contains("○ 3. Domain entity and property extraction"), "waiting stage marked");
        check(text.contains("1 of 8 stages done"), "progress counted");
        check(board.output(0).equals("REQUIREMENTS TEXT") && board.output(2) == null, "outputs kept per stage");
        int line = java.util.Arrays.asList(text.split("\n")).indexOf(
                java.util.Arrays.stream(text.split("\n")).filter(l -> l.startsWith("✓ 1.")).findFirst().get());
        check(board.stageAtLine(line) == 0, "board line maps to its stage");
        board.done(names.get(1), "1. Who?", false);
        board.done(NeonGptGenerator.CQ_REVIEWED_STAGE, "1. Who? 2. Why?", false);
        check(board.render(System.currentTimeMillis(), true).contains("↳ CQ review: you edited the CQs"),
                "the CQ review shows on the board");
        NeonRunView.Board resumed = new NeonRunView.Board(names, "m");
        resumed.done(names.get(0), "x", true);
        check(resumed.render(System.currentTimeMillis(), true).contains("kept from the stopped run"),
                "resumed stages say so");

        // Since 0.9.28: Turn on changes the same OOPS! line, so a run window without a fixed height (Ontogenia's)
        // does not grow and push OK and Cancel out of sight.
        OopsConsent.Answer consentBefore = OopsConsent.forTests;
        OopsConsent.forTests = OopsConsent.Answer.NO;
        javax.swing.JPanel oopsNotes = new javax.swing.JPanel();
        oopsNotes.setLayout(new javax.swing.BoxLayout(oopsNotes, javax.swing.BoxLayout.Y_AXIS));
        javax.swing.JPanel oopsHost = new javax.swing.JPanel(new java.awt.BorderLayout());
        NeonRunView.oopsNotice(oopsNotes, oopsHost, new CopilotContext(new CopilotProject(), new LlmService(), null, null));
        oopsHost.add(oopsNotes, java.awt.BorderLayout.SOUTH);
        javax.swing.JButton turnOn = null;
        javax.swing.JTextArea oopsWords = null;
        java.util.ArrayDeque<java.awt.Component> oopsQueue = new java.util.ArrayDeque<>();
        oopsQueue.add(oopsNotes);
        while (!oopsQueue.isEmpty()) {
            java.awt.Component c = oopsQueue.poll();
            if (c instanceof javax.swing.JButton && "Turn on".equals(((javax.swing.JButton) c).getText())) turnOn = (javax.swing.JButton) c;
            if (c instanceof javax.swing.JTextArea) oopsWords = (javax.swing.JTextArea) c;
            if (c instanceof java.awt.Container) for (java.awt.Component k : ((java.awt.Container) c).getComponents()) oopsQueue.add(k);
        }
        check(turnOn != null && oopsWords != null && oopsWords.getText().equals(NeonRunView.OOPS_OFF),
                "with OOPS! off the run window says \"OOPS! is off\", with Turn on");
        oopsHost.setSize(620, 200);
        oopsHost.doLayout();
        oopsNotes.doLayout();
        int heightBefore = oopsNotes.getPreferredSize().height;
        turnOn.doClick();
        oopsNotes.doLayout();
        check(OopsConsent.allowed() && oopsNotes.getComponentCount() == 1 && turnOn.isVisible() && turnOn.getText().equals("Turn off")
                        && oopsWords.getText().equals(NeonRunView.OOPS_ON)
                        && oopsWords.getText().equals("✓ OOPS! will check the draft (sends it to oops.linkeddata.es)"),
                "Turn on changes the same line, and offers Turn off: " + oopsWords.getText());
        check(oopsNotes.getPreferredSize().height <= heightBefore,
                "and the line does not get taller: " + heightBefore + " → " + oopsNotes.getPreferredSize().height);
        turnOn.doClick();
        check(!OopsConsent.allowed() && oopsWords.getText().equals(NeonRunView.OOPS_OFF) && turnOn.getText().equals("Turn on"),
                "Turn off switches it back: " + oopsWords.getText());
        // Since 0.9.32 the line is there in every state (on, off, not asked yet). Nothing goes to the real service.
        NeonRunView.reachableForTests = () -> true;
        for (OopsConsent.Answer state : OopsConsent.Answer.values()) {
            OopsConsent.forTests = state;
            javax.swing.JPanel each = new javax.swing.JPanel();
            each.setLayout(new javax.swing.BoxLayout(each, javax.swing.BoxLayout.Y_AXIS));
            NeonRunView.oopsNotice(each, new javax.swing.JPanel(), new CopilotContext(new CopilotProject(), new LlmService(), null, null));
            check(each.getComponentCount() == 1, "the OOPS! line is shown when the answer is " + state);
        }
        check(RdflibSetup.READY.equals("✓ The file check runs on this computer.")
                        && NeonRunView.FILE_CHECK_MISSING.startsWith("The file check isn't installed"),
                "the file-check line in both states");
        OopsConsent.forTests = consentBefore;

        // Run plan: stages, extra calls, checks, provider and token warning.
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("research");
        project.requirements().setDescription("Research projects have researchers who lead them.");
        NeonGptGenerator.Request request = NeonGptGenerator.prepare(project, NS);
        LlmSettings settings = new LlmSettings();
        String plan = NeonRunView.planText(request, settings);
        check(plan.contains("8 model calls") && plan.contains("8. Documentation and grounded population"),
                "plan lists the stages: " + plan);
        check(plan.contains("up to two repair calls"), "plan states the repair calls");
        check(!plan.contains("may charge"), "local Ollama: no cost notice");
        settings.setProvider(LlmProvider.OPENROUTER);
        settings.setMaxOutputTokens(2000);
        plan = NeonRunView.planText(request, settings);
        check(plan.contains("may charge") && plan.contains("8,192 or more is recommended"),
                "hosted provider and low token budget are flagged");
        check(NeonRunView.countQuestions("1. Who?\nnote\n2. What?") == 2, "CQ counting for the checkpoint");
        check(NeonRunView.clock(125_000).equals("2:05"), "elapsed time format");

        // Report: run summary, checks and repair log with what changed, stage outputs.
        NeonGptGenerator.Result result = NeonGptGenerator.run(request, new Model(), null,
                new NeonGptGenerator.Options(cqs -> cqs + "\n3. EDITED Who funds a project?", null));
        OntologyGenerator.Result broken = OntologyGenerator.parse("@prefix : <" + NS + "> .\n:Project a [ :x :y ;\n:Other :z .");
        check(!broken.isParsed(), "broken draft does not parse");
        NeonAutoRepair.Outcome repair = NeonAutoRepair.run(broken, null, null, NS, "scope", new Model());
        String report = NeonRunView.report(result, repair, "test-model", true, null, null, "integrity ok", false,
                "1 of 2 CQs have entities");
        check(report.contains("resumed after a stop"), "report says the run was resumed");
        check(report.contains("edited by you at the checkpoint"), "report says the CQs were edited");
        check(report.contains("Repair attempt 1") && report.contains("Problems sent to the model:"),
                "report shows the repair attempt and what was sent");
        check(report.contains("OWLAPI could not parse Turtle"), "report shows the original problem");
        check(report.contains("== 1. Requirements specification =="), "report includes stage outputs");
        check(report.contains("Competency questions (reviewed by you)"), "report includes the reviewed CQs");

        OntologyGenerator.Result before = OntologyGenerator.parse(GOOD);
        OntologyGenerator.Result after = OntologyGenerator.parse(GOOD.replace(
                ":ResearchProject a owl:Class ; rdfs:subClassOf :Project ;", ":ResearchProject a owl:Class ;")
                + ":Grant a owl:Class .\n");
        String diff = NeonRunView.diff(before, after);
        check(diff.contains("+1 axiom(s), −1 axiom(s)"), "diff counts added and removed axioms: " + diff);
        check(diff.contains("+ Class: Grant"), "added axiom listed in Manchester syntax");
        check(diff.contains("− ResearchProject SubClassOf Project"), "removed axiom listed in Manchester syntax: " + diff);
        check(NeonRunView.diff(broken, after).contains("not comparable"), "unparsed drafts are not diffed");

        NeonRunView.ReportPanel panel = new NeonRunView.ReportPanel();
        boolean[] toggled = {false};
        panel.show(report, "Review the original draft instead", () -> toggled[0] = true);
        check(panel.reportText().equals(report), "report shown in the tab");

        // Step-3 readiness summary, from the same check that gates the run.
        project.setApprovedMethod(Methodology.NEON_GPT.name());
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "mine", "Who?"));
        CopilotContext context = new CopilotContext(project, new LlmService(), null, null);
        AnalysisPanel analysis = new AnalysisPanel(context, p -> { }, cqs -> { }, t -> { });
        String summary = analysis.neonInputSummary();
        check(summary.contains("✓ Domain description"), "domain present: " + summary);
        check(summary.contains("Ready. Click \"▶ Run NeOn-GPT\": 8 model calls"), "ready line with the call count");
        check(summary.contains("not sent"), "user CQ inputs are said not to be sent to NeOn-GPT");
        project.requirements().setDescription("");
        project.requirements().setDomain("");
        summary = analysis.neonInputSummary();
        check(summary.contains("✗ Domain description") && summary.contains("Not ready:"), "missing domain blocks");
        project.requirements().setDescription("Projects.");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 1300; i++) big.append(":C").append(i).append(" a owl:Class .\n");
        project.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "big.ttl", big.toString()));
        summary = analysis.neonInputSummary();
        check(summary.contains("only about 12,000 are sent"), "oversized reuse material is flagged: " + summary);
        check(summary.contains("9 model calls"), "reuse adds a stage");

        // Phase 3: "Suggest from brief…" parsing, and the reuse module.
        com.example.protege.copilot.analysis.NeonSetupSuggester.Suggestion suggestion =
                com.example.protege.copilot.analysis.NeonSetupSuggester.parse(
                "**PERSONA:** You are a research-information manager.\n\n"
                + "**KEYWORDS:**\n- Project\n- Researcher\n- Grant\n\n"
                + "**EXAMPLES:** Which researcher leads a project? → Researcher – leads – Project");
        check(suggestion.persona().equals("You are a research-information manager."), "persona parsed: " + suggestion.persona());
        check(suggestion.keywords().equals("Project, Researcher, Grant"), "bulleted keywords become a list: " + suggestion.keywords());
        check(suggestion.examples().startsWith("Which researcher leads"), "examples parsed");
        check(com.example.protege.copilot.analysis.NeonSetupSuggester.parse("nothing useful").isEmpty(),
                "an answer without sections fills nothing");
        check(com.example.protege.copilot.analysis.NeonSetupSuggester.keywordCount("a, b; c\nd") == 4, "keyword count");
        check(com.example.protege.copilot.analysis.NeonSetupSuggester.userPrompt(project).contains("10 to 15")
                && com.example.protege.copilot.analysis.NeonSetupSuggester.userPrompt(project).contains("Projects."),
                "suggestion prompt carries the brief");

        StringBuilder reuse = new StringBuilder("@prefix : <http://example.org/reuse#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "<http://example.org/reuse> a owl:Ontology ; owl:imports <http://example.invalid/never-downloaded> .\n"
                + ":Agent a owl:Class ; rdfs:label \"Agent\" .\n"
                + ":Person a owl:Class ; rdfs:subClassOf :Agent ; rdfs:label \"Person\" ; rdfs:comment \"A human being.\" .\n"
                + ":Researcher a owl:Class ; rdfs:subClassOf :Person ; rdfs:label \"Researcher\" .\n"
                + ":Project a owl:Class ; rdfs:label \"Project\" .\n"
                + ":leads a owl:ObjectProperty ; rdfs:domain :Researcher ; rdfs:range :Project .\n");
        for (int i = 0; i < 60; i++) {
            reuse.append(":Mineral").append(i).append(" a owl:Class ; rdfs:label \"Mineral ").append(i)
                 .append("\" ; rdfs:comment \"An unrelated class that only makes the file large.\" .\n");
        }
        long started = System.currentTimeMillis();
        com.example.protege.copilot.analysis.ReuseModuleExtractor.Loaded loaded =
                com.example.protege.copilot.analysis.ReuseModuleExtractor.load(reuse.toString());
        check(loaded.ok(), "reuse ontology read: " + loaded.error());
        check(System.currentTimeMillis() - started < 20_000, "owl:imports is not downloaded");
        check(loaded.terms().size() == 65, "all classes and properties offered: " + loaded.terms().size());
        List<com.example.protege.copilot.analysis.ReuseModuleExtractor.Term> picked =
                com.example.protege.copilot.analysis.ReuseModuleExtractor.suggested(loaded.terms(),
                        "Research projects: a researcher leads each one.");
        java.util.Set<String> pickedLabels = new java.util.HashSet<>();
        for (com.example.protege.copilot.analysis.ReuseModuleExtractor.Term term : picked) pickedLabels.add(term.label());
        check(pickedLabels.contains("Researcher") && pickedLabels.contains("Project") && pickedLabels.contains("leads")
                && !pickedLabels.contains("Mineral 3"), "terms matching the brief are suggested: " + pickedLabels);
        java.util.List<org.semanticweb.owlapi.model.OWLEntity> seeds = new java.util.ArrayList<>();
        for (com.example.protege.copilot.analysis.ReuseModuleExtractor.Term term : loaded.terms()) {
            if (term.label().equals("Researcher")) seeds.add(term.entity());
        }
        com.example.protege.copilot.analysis.ReuseModuleExtractor.Module module =
                com.example.protege.copilot.analysis.ReuseModuleExtractor.extract(loaded, seeds);
        String moduleText = module.turtle();
        check(moduleText.contains("Person") && moduleText.contains("Agent"), "superclasses kept in the module");
        check(moduleText.contains("A human being."), "labels and comments kept");
        check(!moduleText.contains("Mineral"), "unrelated classes left out");
        check(moduleText.length() < reuse.length() / 3, "the module is much smaller than the input");
        check(OntologyGenerator.parse(moduleText).isParsed(), "the module is valid Turtle");
        boolean refused = false;
        try { com.example.protege.copilot.analysis.ReuseModuleExtractor.extract(loaded, new java.util.ArrayList<>()); }
        catch (IllegalArgumentException e) { refused = true; }
        check(refused, "no terms, no module");
        check(!com.example.protege.copilot.analysis.ReuseModuleExtractor.load("not an ontology at all {").ok(),
                "unreadable text is reported");
        StringBuilder huge = new StringBuilder();
        while (huge.length() < 15_000) huge.append(reuse);
        CopilotProject sized = new CopilotProject();
        sized.requirements().setDescription("Projects.");
        sized.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "big", huge.toString()));
        int sent = NeonGptGenerator.prepare(sized, NS).reuseLength();
        check(sent > InputsPanel.REUSE_LIMIT && sent < InputsPanel.REUSE_LIMIT + 400,
                "the warning's limit matches what NeOn-GPT sends: " + sent);

        // v0.9.6 Phase 4: reuse search (LOV, OLS, common vocabularies).
        String lovJson = "{\"total_results\":2,\"results\":[{\"prefixedName\":[\"foaf:Person\"],"
                + "\"vocabulary.prefix\":[\"foaf\"],\"uri\":[\"http://xmlns.com/foaf/0.1/Person\"],\"type\":\"class\","
                + "\"score\":2.1,\"highlight\":{\"http://www.w3.org/2000/01/rdf-schema#label@en\":[\"<b>Person</b>\"],"
                + "\"http://www.w3.org/2000/01/rdf-schema#comment@en\":[\"A person.\"]}},"
                + "{\"uri\":[\"http://purl.org/dc/terms/creator\"],\"vocabulary.prefix\":[\"dcterms\"],\"type\":\"property\"}]}";
        List<com.example.protege.copilot.analysis.ReuseSearch.Hit> lov =
                com.example.protege.copilot.analysis.ReuseSearch.parseLov(lovJson);
        check(lov.size() == 2 && lov.get(0).label().equals("Person") && lov.get(0).definition().equals("A person.")
                && lov.get(0).vocabulary().equals("foaf") && lov.get(0).kind().equals("class"), "LOV result read");
        check(lov.get(1).label().equals("creator") && lov.get(1).kind().equals("property"), "LOV label falls back to the local name");
        String olsJson = "{\"response\":{\"numFound\":2,\"docs\":[{\"iri\":\"http://purl.obolibrary.org/obo/ENVO_01000017\","
                + "\"label\":\"aquifer\",\"ontology_name\":\"envo\",\"description\":[\"A body of permeable rock.\"],\"type\":\"class\"},"
                + "{\"iri\":\"http://purl.obolibrary.org/obo/envo.owl\",\"label\":\"ENVO\",\"type\":\"ontology\"}]}}";
        List<com.example.protege.copilot.analysis.ReuseSearch.Hit> ols =
                com.example.protege.copilot.analysis.ReuseSearch.parseOls(olsJson);
        check(ols.size() == 1 && ols.get(0).label().equals("aquifer") && ols.get(0).vocabulary().equals("envo")
                && ols.get(0).definition().startsWith("A body"), "OLS result read; ontology records skipped");
        check(com.example.protege.copilot.analysis.ReuseSearch.bundled("person").stream()
                .anyMatch(h -> h.iri().equals("http://xmlns.com/foaf/0.1/Person")), "bundled list works offline");
        check(com.example.protege.copilot.analysis.ReuseSearch.queries("Project, Researcher", "").size() == 2
                && !com.example.protege.copilot.analysis.ReuseSearch.queries("", "Groundwater monitoring wells").isEmpty(),
                "search words from keywords, else from the brief");
        List<String> asked = new java.util.ArrayList<>();
        com.example.protege.copilot.analysis.ReuseSearch.Results found = com.example.protege.copilot.analysis.ReuseSearch.search(
                java.util.Arrays.asList("person"), true, true, true, url -> {
                    asked.add(url);
                    if (url.contains("ebi.ac.uk")) throw new java.io.IOException("unreachable");
                    return lovJson;
                });
        check(asked.size() == 2 && asked.get(0).startsWith("https://lov.linkeddata.es/") && asked.get(0).contains("q=person"),
                "only the search word goes to LOV and OLS");
        check(found.problems().size() == 1 && found.problems().get(0).startsWith("OLS could not be reached"),
                "an unreachable source is reported, not fatal");
        check(found.hits().stream().filter(h -> h.iri().equals("http://xmlns.com/foaf/0.1/Person")).count() == 1,
                "the same term from two sources is listed once");
        String excerpt = com.example.protege.copilot.analysis.ReuseSearch.excerpt(java.util.Arrays.asList(lov.get(0),
                new com.example.protege.copilot.analysis.ReuseSearch.Hit("http://ex.org/q#T", "say \"hi\"", "property", "OLS", "x", "")));
        OntologyGenerator.Result excerptParsed = OntologyGenerator.parse(excerpt);
        check(excerptParsed.isParsed() && excerpt.contains("<http://xmlns.com/foaf/0.1/Person> a owl:Class")
                && excerpt.contains("\\\"hi\\\""), "ticked terms become valid Turtle with exact IRIs: " + excerpt);

        // v0.9.6 Phase 5: provenance of NeOn-GPT axioms and CQ coverage.
        OWLOntology finalDraft = OntologyGenerator.parse(GOOD).ontology();
        java.util.Map<org.semanticweb.owlapi.model.OWLAxiom, String> origins =
                com.example.protege.copilot.analysis.NeonProvenance.origins(result, finalDraft, NS);
        String leadsOrigin = "";
        for (java.util.Map.Entry<org.semanticweb.owlapi.model.OWLAxiom, String> e : origins.entrySet()) {
            if (e.getKey().toString().contains("leads") && e.getKey().getAxiomType() == org.semanticweb.owlapi.model.AxiomType.OBJECT_PROPERTY_DOMAIN) {
                leadsOrigin = e.getValue();
            }
        }
        check(leadsOrigin.contains("stage 6, OWL implementation (Turtle)"), "origin names the stage: " + leadsOrigin);
        check(leadsOrigin.contains("serves CQ 1: Who leads a project?"), "origin names the CQ it serves: " + leadsOrigin);
        check(!leadsOrigin.contains("reuses"), "own-namespace terms are not called reused");
        check(com.example.protege.copilot.analysis.NeonProvenance.origins(result, finalDraft, "http://other.org/x#")
                .values().stream().anyMatch(v -> v.contains("reuses http://example.org/proj#")), "foreign IRIs are marked reused");
        String coverage = com.example.protege.copilot.analysis.NeonProvenance.coverage(result, finalDraft);
        check(coverage.contains("✓ CQ 1: Who leads a project?") && coverage.contains("of 3 CQs"),
                "coverage lists each CQ with its entities: " + coverage);
        check(coverage.contains("advisory"), "coverage says it is advisory");
        check(report.contains("CQ COVERAGE (advisory)"), "run report includes coverage");

        // v0.9.7 RIGOR-Lite: readiness summary, board and report.
        CopilotProject rigorProject = new CopilotProject();
        rigorProject.setApprovedMethod(Methodology.RIGOR.name());
        AnalysisPanel rigorPanel = new AnalysisPanel(new CopilotContext(rigorProject, new LlmService(), null, null),
                q -> { }, cqs -> { }, t -> { });
        check(rigorPanel.rigorInputSummary().contains("✗ Relational schema"), "no schema: not ready");
        rigorProject.addInput(new InputArtifact(InputType.DB_SCHEMA, "music.sql",
                "CREATE TABLE Artist (ArtistId INT PRIMARY KEY, Name VARCHAR(120));\n"
                + "CREATE TABLE Album (AlbumId INT PRIMARY KEY, Title VARCHAR(160) NOT NULL, ArtistId INT REFERENCES Artist(ArtistId));"));
        String rigorSummary = rigorPanel.rigorInputSummary();
        check(rigorSummary.contains("✓ Relational schema (SQL DDL): 2 tables, 5 columns, 1 foreign keys")
                && rigorSummary.contains("Order: Artist → Album") && rigorSummary.contains("Ready. Click \"▶ Run RIGOR-Lite\""),
                "schema summary with FK order: " + rigorSummary);
        check(Methodology.findByName("RIGOR") == Methodology.RIGOR, "projects saved as RIGOR still find RIGOR-Lite");
        NeonRunView.Board tables = new NeonRunView.Board(java.util.Arrays.asList("Artist", "Album"), "m", "RIGOR-Lite");
        tables.done("Artist", "record", false);
        check(tables.render(System.currentTimeMillis(), true).startsWith("RIGOR-Lite · m · 1 of 2 tables done"), "table board");
        com.example.protege.copilot.analysis.RigorSchema rigorSchema = rigorPanel.rigorSchema();
        LlmClient rigorModel = new LlmClient() {
            @Override public String complete(String system, String user) {
                if (system.contains("validation expert")) return "Decision: APPROVED\nCritical issues: none\nImportant issues: none\nMinor issues: none\nCorrected fragment: N/A";
                return ":Artist rdfs:comment \"A person or band that releases albums.\"@en .";
            }
            @Override public String previewRequestBody(String a, String b) { return b; }
            @Override public String describeDestination() { return "mock"; }
        };
        com.example.protege.copilot.analysis.RigorLiteGenerator.Result rigorResult =
                com.example.protege.copilot.analysis.RigorLiteGenerator.run(rigorSchema, NS, "http://example.org/proj", null,
                        java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList(), rigorModel, null,
                        new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(true, null));
        String rigorReport = NeonRunView.rigorReport(rigorResult, rigorSchema, "m", true, false);
        check(rigorReport.contains("RIGOR-Lite run · m · 2 tables (SQL DDL) · 2 enriched · 4 model calls · Judge on")
                && rigorReport.contains("== 2. Album ==") && rigorReport.contains("Attempt 1: Judge APPROVED"),
                "run report per table: " + rigorReport);
        String rigorTurtle = com.example.protege.copilot.analysis.RigorLiteGenerator.turtle(rigorResult.axioms(), NS);
        check(OntologyGenerator.parse(rigorTurtle).isParsed() && rigorTurtle.contains("Album_hasArtist"),
                "the result goes to review as valid Turtle");

        // v0.9.9: Ontogenia takes patterns, not ontologies to reuse, so its tab hides the reuse tools.
        InputsPanel inputs = new InputsPanel(new CopilotContext(new CopilotProject(), new LlmService(), null, null), () -> { });
        java.lang.reflect.Field searchField = InputsPanel.class.getDeclaredField("reuseSearchButton");
        java.lang.reflect.Field moduleField = InputsPanel.class.getDeclaredField("moduleButton");
        searchField.setAccessible(true);
        moduleField.setAccessible(true);
        inputs.setOntogeniaMode(true);
        check(!((javax.swing.JButton) searchField.get(inputs)).isVisible()
                && !((javax.swing.JButton) moduleField.get(inputs)).isVisible(), "reuse tools hidden for Ontogenia");
        inputs.setOntogeniaMode(false);
        // Since 0.9.27 "Find classes I need…" shows only while an ontology to reuse is selected (not greyed out).
        // Since 0.9.33 "Find terms to reuse…" shows only for the methods that read ontologies to reuse.
        inputs.setMethod("NeOn-GPT");
        check(((javax.swing.JButton) searchField.get(inputs)).isVisible()
                && !((javax.swing.JButton) moduleField.get(inputs)).isVisible(),
                "reuse search back for NeOn-GPT; the module button waits for an ontology input");
        inputs.setMethod("Direct NL→OWL");
        check(!((javax.swing.JButton) searchField.get(inputs)).isVisible(), "no reuse search for Direct NL→OWL, which ignores it");
        check(Methodology.NEON_GPT.oneLiner().contains("review"), "NeOn-GPT card describes the CQ review");

        // v0.9.10: Direct NL→OWL run report, and each method's paper(s) under its description.
        CopilotProject direct = new CopilotProject();
        direct.requirements().setDomain("Research projects");
        direct.requirements().setDescription("Projects and the researchers who lead them.");
        direct.addInput(new InputArtifact(InputType.DOMAIN_DOCUMENT, "notes", "Projects have leaders."));
        direct.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "foaf", GOOD));
        List<String> sentLines = AnalysisPanel.directInputsSent(direct);
        check(sentLines.get(0).contains("domain, description"), "brief fields listed: " + sentLines);
        check(sentLines.stream().anyMatch(l -> l.contains("\"notes\"")), "documents listed by name");
        check(sentLines.stream().noneMatch(l -> l.contains("\"foaf\"")), "ontologies to reuse are not said to be sent");
        NeonRunView.DirectRun directRun = new NeonRunView.DirectRun("m", NS, 1200, 3400, sentLines);
        check(directRun.report().contains("Waiting for the model"), "report before the answer");
        directRun.unparsed(OntologyGenerator.parse("@prefix : <" + NS + "> .\n:A a owl:Class ."));
        String directText = directRun.report();
        check(directText.startsWith("Direct NL→OWL run · m · 1 model call · ") && directText.contains("Did not parse. At "),
                "failed parse reported with its line: " + directText);
        check(directText.contains("about 1,150 tokens") && directText.contains("Namespace for new entities: " + NS),
                "prompt size and namespace reported");
        directRun.repaired(OntologyGenerator.parse(GOOD), null);
        directText = directRun.report();
        check(directText.contains("2 model calls (1 generation, 1 repair)") && directText.contains("The repaired Turtle parsed: ")
                && directText.contains("3 classes"), "repair reported: " + directText);
        check(Methodology.NEON_GPT.citations().size() == 2
                && Methodology.NEON_GPT.citations().get(0).contains("NeOn-GPT: A Large Language Model-Powered Pipeline")
                && Methodology.NEON_GPT.citations().get(1).contains("Extended NeOn-GPT"), "NeOn-GPT cites both papers");
        for (Methodology m : Methodology.all()) check(!m.citations().isEmpty(), "every method has a paper: " + m.name());
        check(Methodology.DIRECT_NL_OWL.citations().get(0).contains("doi.org/10.1109/ETFA61755.2024.10710775"), "da Silva et al. DOI");
        String recommended = com.example.protege.copilot.analysis.MethodRecommender.brief(direct);
        check(recommended.contains("**Paper"),
                "the recommendation shows the paper under the description: " + recommended);
        check(com.example.protege.copilot.analysis.MethodRecommender.papers(Methodology.NEON_GPT).startsWith("**Papers:**\n\n- "),
                "two papers as a list");

        // v0.9.11: recommendation rules.
        java.util.function.Function<CopilotProject, String> pick =
                com.example.protege.copilot.analysis.MethodRecommender::recommendedMethodName;
        CopilotProject schemaNeon = new CopilotProject();
        schemaNeon.requirements().setDomain("Music store");
        schemaNeon.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.NEON);
        schemaNeon.addInput(new InputArtifact(InputType.DB_SCHEMA, "chinook.sql", "CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY);"));
        check("RIGOR-Lite".equals(pick.apply(schemaNeon)), "a schema decides over the NeOn choice: " + pick.apply(schemaNeon));
        String schemaReport = com.example.protege.copilot.analysis.MethodRecommender.recommend(schemaNeon);
        check(schemaReport.contains("**Other methods you can run now:** **NeOn-GPT**"), "NeOn-GPT is the alternative");
        CopilotProject schemaReuse = new CopilotProject();
        schemaReuse.requirements().setDomain("Music store");
        schemaReuse.addInput(new InputArtifact(InputType.DB_SCHEMA, "chinook.sql", "CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY);"));
        schemaReuse.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "foaf", GOOD));
        check("RIGOR-Lite".equals(pick.apply(schemaReuse)), "an ontology to reuse does not outweigh a schema");
        // Since 0.9.33: a schema with ontologies to reuse is RIGOR-Lite, which reads both.
        schemaReuse.requirements().setReusePolicy(com.example.protege.copilot.model.ProjectRequirements.ReusePolicy.REUSE_PREFERRED);
        check("RIGOR-Lite".equals(pick.apply(schemaReuse)), "a schema and ontologies to reuse: RIGOR-Lite");
        CopilotProject cqsOnly = new CopilotProject();
        cqsOnly.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs", "Which artist made which album?"));
        check("Ontogenia".equals(pick.apply(cqsOnly)), "CQs without patterns: Ontogenia, patterns still to add");
        String cqsReport = com.example.protege.copilot.analysis.MethodRecommender.recommend(cqsOnly);
        check(cqsReport.contains("Still to add before running:** ontology design patterns (find them with Search ODP patterns"),
                "missing patterns are one click away, not a blocker: " + cqsReport);
        CopilotProject xd = new CopilotProject();
        xd.requirements().setDomain("Music");
        xd.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.EXTREME_DESIGN);
        xd.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs", "Which artist made which album?"));
        check("Ontogenia".equals(pick.apply(xd)), "eXtreme Design points to Ontogenia");
        CopilotProject cqsDomain = new CopilotProject();
        cqsDomain.requirements().setDomain("Music");
        cqsDomain.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs", "Which artist made which album?"));
        check("NeOn-GPT".equals(pick.apply(cqsDomain)), "CQs steer no method: domain + CQs is NeOn-GPT");
        check(com.example.protege.copilot.analysis.MethodRecommender.recommend(cqsDomain)
                .contains("**Ontogenia** (pattern-based, one competency question at a time; add design patterns first)"),
                "Ontogenia offered with its patterns to add");
        check(!com.example.protege.copilot.analysis.MethodRecommender.recommend(new CopilotProject()).contains("OntoExtend"),
                "OntoExtend is out for now");

        // v0.9.12: "None — quick first draft" puts Direct NL→OWL first.
        CopilotProject quick = new CopilotProject();
        quick.requirements().setDomain("Music");
        quick.requirements().setMethodology(com.example.protege.copilot.model.ProjectRequirements.Methodology.QUICK_DRAFT);
        check("Direct NL→OWL".equals(pick.apply(quick)), "a quick first draft recommends Direct NL→OWL: " + pick.apply(quick));
        String quickReport = com.example.protege.copilot.analysis.MethodRecommender.recommend(quick);
        check(quickReport.contains("you asked for a quick first draft, which it gives in one model call")
                && quickReport.contains("**Other methods you can run now:** **NeOn-GPT**"), "NeOn-GPT is the alternative: " + quickReport);
        check(!quick.requirements().toPromptBlock().contains("quick first draft"), "the choice is not sent to the model");
        quick.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs", "Which artist made which album?"));
        quick.addInput(new InputArtifact(InputType.DESIGN_PATTERNS, "p.owl", GOOD));
        // Since 0.9.33: what the user has decides before the methodology field: patterns → Ontogenia.
        check("Ontogenia".equals(pick.apply(quick)), "design patterns outweigh the quick-draft choice: " + pick.apply(quick));
        check(com.example.protege.copilot.analysis.MethodRecommender.recommend(quick).contains("**Direct NL→OWL**"),
                "Direct NL→OWL stays the alternative");
        quick.addInput(new InputArtifact(InputType.DB_SCHEMA, "chinook.sql", "CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY);"));
        check("RIGOR-Lite".equals(pick.apply(quick)), "a schema still decides");

        // v0.9.11: Apply and Discard under a chat proposal (since 0.9.32 no "Review first": Change Preview opens anyway).
        List<String> pressed = new java.util.ArrayList<>();
        ChatPanel.ProposalActions actions = new ChatPanel.ProposalActions() {
            @Override public ChatPanel.Outcome apply(com.example.protege.copilot.model.ChangeProposal p) {
                pressed.add("apply"); return new ChatPanel.Outcome(true, "Applied · Undo reverses it.", true);
            }
            @Override public ChatPanel.Outcome discard(com.example.protege.copilot.model.ChangeProposal p) {
                pressed.add("discard"); return new ChatPanel.Outcome(true, "Discarded");
            }
            @Override public ChatPanel.Outcome review(com.example.protege.copilot.model.ChangeProposal p) {
                pressed.add("review"); return new ChatPanel.Outcome(false, "Shown in Change Preview (step 4).");
            }
            @Override public ChatPanel.Outcome undo(com.example.protege.copilot.model.ChangeProposal p) {
                pressed.add("undo"); return new ChatPanel.Outcome(true, "Undone");
            }
        };
        javax.swing.JPanel chatButtons = ChatPanel.proposalButtons(null, actions);
        List<javax.swing.JButton> chatFound = new java.util.ArrayList<>();
        java.util.ArrayDeque<java.awt.Component> todo = new java.util.ArrayDeque<>(java.util.Arrays.asList(chatButtons.getComponents()));
        javax.swing.JLabel chatResult = null;
        while (!todo.isEmpty()) {
            java.awt.Component c = todo.poll();
            if (c instanceof javax.swing.JButton) chatFound.add((javax.swing.JButton) c);
            else if (c instanceof javax.swing.JLabel) chatResult = (javax.swing.JLabel) c;
            if (c instanceof java.awt.Container) todo.addAll(java.util.Arrays.asList(((java.awt.Container) c).getComponents()));
        }
        check(chatFound.size() == 2 && chatFound.get(0).getText().equals("Apply") && chatFound.get(1).getText().equals("Discard"),
                "two buttons under the reply, no \"Review first\"");
        chatFound.get(0).doClick();
        check(pressed.equals(java.util.Arrays.asList("apply")), "buttons call the workspace: " + pressed);
        check(chatFound.get(0).isEnabled() && chatFound.get(0).getText().equals("Undo") && !chatFound.get(1).isEnabled()
                && chatResult != null && chatResult.getText().startsWith("Applied"), "after Apply, Apply becomes Undo and Discard is off");
        chatFound.get(0).doClick();
        check(pressed.equals(java.util.Arrays.asList("apply", "undo")) && !chatFound.get(0).isEnabled()
                && chatResult.getText().equals("Undone"), "Undo calls the workspace once: " + pressed);
        // v0.9.29: the bubble follows what happens in Change Preview (applied there, undone, discarded).
        org.semanticweb.owlapi.model.OWLOntology chatTarget = org.semanticweb.owlapi.apibinding.OWLManager
                .createOWLOntologyManager().createOntology();
        com.example.protege.copilot.model.ChangeProposal chatProposal = new com.example.protege.copilot.model.ChangeProposal(
                "chat", "", "", "chat", "m", chatTarget, new java.util.ArrayList<>());
        javax.swing.JPanel followed = ChatPanel.proposalButtons(chatProposal, actions);
        List<javax.swing.JButton> fb = new java.util.ArrayList<>();
        javax.swing.JLabel fr = null;
        java.util.ArrayDeque<java.awt.Component> walk = new java.util.ArrayDeque<>(java.util.Arrays.asList(followed.getComponents()));
        while (!walk.isEmpty()) {
            java.awt.Component c = walk.poll();
            if (c instanceof javax.swing.JButton) fb.add((javax.swing.JButton) c);
            else if (c instanceof javax.swing.JLabel) fr = (javax.swing.JLabel) c;
            if (c instanceof java.awt.Container) walk.addAll(java.util.Arrays.asList(((java.awt.Container) c).getComponents()));
        }
        ChatPanel.proposalApplied(chatProposal, 2, 3);
        check(fb.get(0).getText().equals("Undo") && !fb.get(1).isEnabled() && fr.getText().startsWith("Applied 2 of 3 changes"),
                "applied from Change Preview, the bubble says so and offers Undo: " + fr.getText());
        ChatPanel.proposalUndone(chatProposal);
        check(fb.get(0).getText().equals("Apply") && fb.get(0).isEnabled() && fb.get(1).isEnabled()
                && fr.getText().startsWith("Undone"), "undone elsewhere, Apply is offered again");
        ChatPanel.proposalDiscarded(chatProposal);
        check(!fb.get(0).isEnabled() && !fb.get(1).isEnabled() && fr.getText().startsWith("Discarded"),
                "discarded in Change Preview, the bubble's buttons are off");
        // v0.9.29: in a narrow bubble the last button wraps and is not cut off (since 0.9.32 the second: Discard).
        javax.swing.JPanel narrow = new javax.swing.JPanel();
        narrow.setLayout(new javax.swing.BoxLayout(narrow, javax.swing.BoxLayout.Y_AXIS));
        javax.swing.JPanel wrapped = ChatPanel.proposalButtons(null, actions);
        narrow.add(wrapped);
        narrow.setSize(110, 300);
        for (int pass = 0; pass < 3; pass++) {
            narrow.validate();
            narrow.doLayout();
            for (java.awt.Component c : narrow.getComponents()) { c.invalidate(); ((java.awt.Container) c).doLayout(); }
            javax.swing.SwingUtilities.invokeAndWait(() -> { });
            narrow.invalidate();
            narrow.validate();
        }
        java.awt.Container buttonRow = (java.awt.Container) wrapped.getComponent(0);
        java.awt.Component discardButton = buttonRow.getComponent(1);
        check(discardButton.getY() + discardButton.getHeight() <= buttonRow.getHeight(),
                "Discard fits in the wrapped row: ends at " + (discardButton.getY() + discardButton.getHeight())
                        + ", row height " + buttonRow.getHeight());

        // v0.9.13: the chat can insert a superclass and change a property's domain or range.
        String chatNs = "http://example.org/pubs#";
        OntologyGenerator.Result pubs = OntologyGenerator.parse("@prefix : <" + chatNs + "> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
                + "<http://example.org/pubs> a owl:Ontology .\n"
                + ":Paper a owl:Class ; rdfs:label \"Paper\" .\n:ConferencePaper a owl:Class ; rdfs:subClassOf :Paper ; rdfs:label \"Conference paper\" .\n"
                + ":JournalPaper a owl:Class ; rdfs:subClassOf :Paper .\n:Person a owl:Class .\n"
                + ":hasAuthor a owl:ObjectProperty ; rdfs:domain :Paper ; rdfs:range :Paper .\n"
                + ":title a owl:DatatypeProperty ; rdfs:domain :Paper ; rdfs:range xsd:integer .\n");
        org.semanticweb.owlapi.model.OWLOntology pubOnt = pubs.ontology();
        org.semanticweb.owlapi.model.OWLDataFactory pdf = pubOnt.getOWLOntologyManager().getOWLDataFactory();
        com.example.protege.copilot.analysis.DirectEditPlanner.Plan superPlan = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                "{\"mode\":\"edit\",\"summary\":\"I'll add Peer-reviewed paper above both.\",\"operations\":[{\"type\":\"add_class\","
                + "\"name\":\"PeerReviewedPaper\",\"label\":\"Peer-reviewed paper\",\"parentIri\":\"" + chatNs + "Paper\","
                + "\"childIris\":[\"" + chatNs + "ConferencePaper\",\"" + chatNs + "JournalPaper\"]}]}");
        check(superPlan.operations().get(0).childIris().size() == 2, "childIris read from the plan");
        com.example.protege.copilot.model.ChangeProposal superProposal = com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(
                superPlan, pubOnt, pdf, chatNs, "m", "Add a superclass for ConferencePaper and JournalPaper", "");
        check(superProposal.changes().size() == 1
                && superProposal.changes().get(0).kind() == com.example.protege.copilot.model.ProposedChange.Kind.MODIFY,
                "one row, a modification (it moves the children)");
        pubOnt.getOWLOntologyManager().applyChanges(superProposal.selectedOntologyChanges());
        org.semanticweb.owlapi.model.OWLClass peer = pdf.getOWLClass(org.semanticweb.owlapi.model.IRI.create(chatNs + "PeerReviewedPaper"));
        org.semanticweb.owlapi.model.OWLClass paper = pdf.getOWLClass(org.semanticweb.owlapi.model.IRI.create(chatNs + "Paper"));
        org.semanticweb.owlapi.model.OWLClass conf = pdf.getOWLClass(org.semanticweb.owlapi.model.IRI.create(chatNs + "ConferencePaper"));
        check(pubOnt.containsAxiom(pdf.getOWLSubClassOfAxiom(conf, peer)) && pubOnt.containsAxiom(pdf.getOWLSubClassOfAxiom(peer, paper))
                && !pubOnt.containsAxiom(pdf.getOWLSubClassOfAxiom(conf, paper)), "the new class sits between ConferencePaper and Paper");

        com.example.protege.copilot.analysis.DirectEditPlanner.Plan rangePlan = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                "{\"mode\":\"edit\",\"summary\":\"ok\",\"operations\":[{\"type\":\"set_domain_range\",\"entityIri\":\"" + chatNs + "hasAuthor\","
                + "\"rangeIri\":\"" + chatNs + "Person\"},{\"type\":\"set_domain_range\",\"entityIri\":\"" + chatNs + "title\","
                + "\"datatypeIri\":\"http://www.w3.org/2001/XMLSchema#string\"}]}");
        com.example.protege.copilot.model.ChangeProposal rangeProposal = com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(
                rangePlan, pubOnt, pdf, chatNs, "m", "the range of hasAuthor should be Person and title a string", "");
        check(rangeProposal.changes().size() == 2 && rangeProposal.changes().get(0).summary().equals("Domain/range of hasAuthor"),
                "one row per property");
        pubOnt.getOWLOntologyManager().applyChanges(rangeProposal.selectedOntologyChanges());
        org.semanticweb.owlapi.model.OWLObjectProperty hasAuthor = pdf.getOWLObjectProperty(org.semanticweb.owlapi.model.IRI.create(chatNs + "hasAuthor"));
        org.semanticweb.owlapi.model.OWLDataProperty titleProp = pdf.getOWLDataProperty(org.semanticweb.owlapi.model.IRI.create(chatNs + "title"));
        check(pubOnt.getObjectPropertyRangeAxioms(hasAuthor).size() == 1
                && pubOnt.containsAxiom(pdf.getOWLObjectPropertyRangeAxiom(hasAuthor,
                        pdf.getOWLClass(org.semanticweb.owlapi.model.IRI.create(chatNs + "Person"))))
                && pubOnt.getObjectPropertyDomainAxioms(hasAuthor).size() == 1, "range replaced, domain kept");
        check(pubOnt.getDataPropertyRangeAxioms(titleProp).size() == 1
                && pubOnt.containsAxiom(pdf.getOWLDataPropertyRangeAxiom(titleProp, pdf.getOWLDatatype(org.semanticweb.owlapi.model.IRI.create("http://www.w3.org/2001/XMLSchema#string")))), "datatype replaced");
        boolean badRange = false;
        try {
            com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"mode\":\"edit\",\"operations\":[{\"type\":\"set_domain_range\",\"entityIri\":\"" + chatNs + "Paper\","
                    + "\"rangeIri\":\"" + chatNs + "Person\"}]}"), pubOnt, pdf, chatNs, "m", "x", "");
        } catch (IllegalArgumentException e) { badRange = e.getMessage().contains("existing object or data property"); }
        check(badRange, "a class is not a property");
        check(com.example.protege.copilot.analysis.DirectEditPlanner.systemPrompt().contains("CURRENTLY SELECTED PROPERTY")
                && com.example.protege.copilot.analysis.DirectEditPlanner.systemPrompt().contains("set_domain_range"),
                "the prompt knows the selected property and the new operation");

        // v0.9.14: small local models get a warning; hosted and larger ones do not.
        java.util.function.BiFunction<String, Boolean, Boolean> warns =
                (m, local) -> !LlmSettings.smallModelWarning(m, local).isEmpty();
        for (String small : new String[]{"qwen2.5:7b", "llama3.2:3b", "phi3:3.8b", "llama3.1:8b-instruct-q4_K_M",
                "gemma3:1b", "qwen2.5", "llama3.2:latest", "phi4-mini", "deepseek-r1:1.5b"}) {
            check(warns.apply(small, true), "small local model warned: " + small);
        }
        for (String large : new String[]{"qwen2.5:14b", "qwen2.5:32b", "llama3.3", "llama3.3:70b", "mistral-nemo:12b",
                "qwen3:30b-a3b", "gpt-oss:20b", "phi4", "qwen2.5-coder:14b"}) {
            check(!warns.apply(large, true), "larger model not warned: " + large);
        }
        check(!warns.apply("qwen2.5:7b", false) && !warns.apply("gpt-4o-mini", false),
                "hosted models are never warned about");
        // v0.9.29: a local relay to a hosted model (OpenRouter on 127.0.0.1) is not a "small local model".
        LlmSettings relay = new LlmSettings();
        relay.setProvider(com.example.protege.copilot.llm.LlmProvider.OPENROUTER);
        relay.setModel("openai/gpt-4o-mini");
        relay.setEndpoint("http://127.0.0.1:8796/t/demo/api/v1/chat/completions");
        check(relay.smallModelWarning().isEmpty(), "a hosted model behind a local relay is not called small local");
        LlmSettings ollamaSmall = new LlmSettings();
        ollamaSmall.setModel("qwen2.5:7b");
        check(!ollamaSmall.smallModelWarning().isEmpty(), "a small Ollama model is still warned about");
        check(LlmSettings.smallModelWarning("qwen2.5:7b", true).contains("Check each change in Change Preview"),
                "the warning says what to do");
        // v0.9.15: the default Ollama model is large enough not to be warned about.
        check(new LlmSettings().model().equals("qwen2.5:14b") && new LlmSettings().isLocalEndpoint()
                && new LlmSettings().smallModelWarning().isEmpty(), "default model qwen2.5:14b, no warning");

        // v0.9.18: the three chat problems the automatic evaluation found.
        {
            String fx = "http://example.org/fix#";
            org.semanticweb.owlapi.model.OWLOntology fo = OntologyGenerator.parse("@prefix : <" + fx + "> .\n"
                    + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                    + "<http://example.org/fix> a owl:Ontology .\n:Topping a owl:Class .\n"
                    + ":ChickenTopping a owl:Class ; rdfs:subClassOf :Topping .\n:HamTopping a owl:Class ; rdfs:subClassOf :Topping .\n"
                    + ":VegTopping a owl:Class ; rdfs:subClassOf :Topping ; rdfs:label \"Veg topping\" .\n").ontology();
            org.semanticweb.owlapi.model.OWLDataFactory fdf = fo.getOWLOntologyManager().getOWLDataFactory();
            java.util.function.Function<String, org.semanticweb.owlapi.model.OWLClass> cls =
                    n -> fdf.getOWLClass(org.semanticweb.owlapi.model.IRI.create(fx + n));
            // 1. One operation written flat, with its type in the mode slot or as a bare operation.
            com.example.protege.copilot.analysis.DirectEditPlanner.Plan flat = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"mode\":\"add_subclass\",\"subClassIri\":\"" + fx + "HamTopping\",\"superClassIri\":\"" + fx + "VegTopping\"}");
            check(flat.mode() == com.example.protege.copilot.analysis.DirectEditPlanner.Plan.Mode.EDIT && flat.operations().size() == 1
                    && flat.operations().get(0).type().equals("add_subclass"), "a flat operation is read as a one-operation edit");
            com.example.protege.copilot.analysis.DirectEditPlanner.Plan bare = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"type\":\"delete_entity\",\"entityIri\":\"" + fx + "HamTopping\"}");
            check(bare.mode() == com.example.protege.copilot.analysis.DirectEditPlanner.Plan.Mode.EDIT
                    && bare.operations().get(0).type().equals("delete_entity"), "a bare operation is read as an edit too");
            check(com.example.protege.copilot.analysis.DirectEditPlanner.parse("{\"mode\":\"rename_everything\"}").mode()
                    == com.example.protege.copilot.analysis.DirectEditPlanner.Plan.Mode.ERROR, "an unknown mode is still an error");
            check(com.example.protege.copilot.analysis.DirectEditPlanner.parse("{\"mode\":\"answer\",\"answer\":\"Hi.\"}").mode()
                    == com.example.protege.copilot.analysis.DirectEditPlanner.Plan.Mode.ANSWER, "answers are unchanged");
            // 2. A new superclass, then children attached to it in the same plan (one by plain name), plus the
            //    explicit removal of an old link: folded into "insert between".
            com.example.protege.copilot.analysis.DirectEditPlanner.Plan ins = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"mode\":\"edit\",\"summary\":\"group\",\"operations\":["
                    + "{\"type\":\"add_class\",\"name\":\"ProteinTopping\",\"parentIri\":\"" + fx + "Topping\"},"
                    + "{\"type\":\"add_subclass\",\"subClassIri\":\"" + fx + "ChickenTopping\",\"superClassIri\":\"" + fx + "ProteinTopping\"},"
                    + "{\"type\":\"add_subclass\",\"subClassIri\":\"HamTopping\",\"superClassIri\":\"ProteinTopping\"},"
                    + "{\"type\":\"remove_subclass\",\"subClassIri\":\"" + fx + "ChickenTopping\",\"superClassIri\":\"" + fx + "Topping\"}]}");
            ChangeProposalHolder.apply(com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(ins, fo, fdf, fx, "m",
                    "Group ChickenTopping and HamTopping under a new class ProteinTopping", ""), fo);
            org.semanticweb.owlapi.model.OWLClass protein = cls.apply("ProteinTopping");
            check(fo.containsAxiom(fdf.getOWLSubClassOfAxiom(cls.apply("ChickenTopping"), protein))
                    && fo.containsAxiom(fdf.getOWLSubClassOfAxiom(cls.apply("HamTopping"), protein))
                    && fo.containsAxiom(fdf.getOWLSubClassOfAxiom(protein, cls.apply("Topping"))), "both children go under the new superclass");
            check(!fo.containsAxiom(fdf.getOWLSubClassOfAxiom(cls.apply("ChickenTopping"), cls.apply("Topping")))
                    && !fo.containsAxiom(fdf.getOWLSubClassOfAxiom(cls.apply("HamTopping"), cls.apply("Topping"))),
                    "their old direct links to the parent are moved, not duplicated");
            // 3. The label language comes from the request when the model leaves it out; quoted text is ignored.
            com.example.protege.copilot.analysis.DirectEditPlanner.Plan lab = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"mode\":\"edit\",\"operations\":[{\"type\":\"add_label\",\"entityIri\":\"" + fx + "VegTopping\",\"label\":\"vegetable topping\"}]}");
            ChangeProposalHolder.apply(com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(lab, fo, fdf, fx, "m",
                    "Add the English label \"vegetable topping\" to VegTopping", ""), fo);
            check(fo.containsAxiom(fdf.getOWLAnnotationAssertionAxiom(fdf.getRDFSLabel(), cls.apply("VegTopping").getIRI(),
                    fdf.getOWLLiteral("vegetable topping", "en"))), "\"English label\" gives the label the tag @en");
            com.example.protege.copilot.analysis.DirectEditPlanner.Plan fries = com.example.protege.copilot.analysis.DirectEditPlanner.parse(
                    "{\"mode\":\"edit\",\"operations\":[{\"type\":\"add_label\",\"entityIri\":\"" + fx + "HamTopping\",\"label\":\"French Fries\"}]}");
            ChangeProposalHolder.apply(com.example.protege.copilot.analysis.DirectEditProposalBuilder.build(fries, fo, fdf, fx, "m",
                    "Add the label \"French Fries\" to HamTopping", ""), fo);
            check(fo.containsAxiom(fdf.getOWLAnnotationAssertionAxiom(fdf.getRDFSLabel(), cls.apply("HamTopping").getIRI(),
                    fdf.getOWLLiteral("French Fries"))), "a language word inside the quoted label does not set a language");
        }

        // v0.9.19: the limits the automatic evaluation ran into.
        {
            // 1. Timeout default.
            check(new LlmSettings().timeoutSeconds() == 600, "default timeout is 600 s");

            // 2. RIGOR-Lite: one compact retry after an output-limit cut-off; a second cut-off stops the run.
            final java.util.List<String> genPrompts = new java.util.ArrayList<>();
            final java.util.List<Boolean> viaLarger = new java.util.ArrayList<>();
            final boolean[] larger = {false};
            LlmClient cutOnce = new LlmClient() {
                @Override public String complete(String system, String user) throws LlmException {
                    if (system.contains("validation expert")) return "Decision: APPROVED\nCritical issues: none\nImportant issues: none\nMinor issues: none\nCorrected fragment: N/A";
                    genPrompts.add(user);
                    viaLarger.add(larger[0]);
                    if (genPrompts.size() == 1) throw new com.example.protege.copilot.llm.OutputLimitException("cut off (test)");
                    return ":Artist rdfs:comment \"A person or band that releases albums.\"@en .";
                }
                @Override public String previewRequestBody(String a, String b) { return b; }
                @Override public String describeDestination() { return "mock"; }
                @Override public LlmClient withLargerOutputBudget() {
                    LlmClient self = this;
                    return new LlmClient() {
                        @Override public String complete(String system, String user) throws LlmException {
                            larger[0] = true;
                            try { return self.complete(system, user); } finally { larger[0] = false; }
                        }
                        @Override public String previewRequestBody(String a, String b) { return b; }
                        @Override public String describeDestination() { return "mock, larger budget"; }
                    };
                }
            };
            com.example.protege.copilot.analysis.RigorLiteGenerator.Result cutResult =
                    com.example.protege.copilot.analysis.RigorLiteGenerator.run(rigorSchema, NS, "http://example.org/proj", null,
                            java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList(), cutOnce, null,
                            new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(true, null));
            String cutReport = NeonRunView.rigorReport(cutResult, rigorSchema, "m", true, false);
            check(cutResult.calls() == 5 && genPrompts.size() == 3, "cut-off table retried once: " + cutResult.calls() + " calls");
            check(genPrompts.get(1).startsWith(genPrompts.get(0)) && genPrompts.get(1).contains("OUTPUT-LIMIT RECOVERY")
                    && !genPrompts.get(0).contains("OUTPUT-LIMIT RECOVERY"), "the retry is the same prompt plus the compact instruction");
            check(viaLarger.equals(java.util.Arrays.asList(false, true, false)), "only the retry uses the larger output budget: " + viaLarger);
            check(cutReport.contains("2 enriched") && cutReport.contains("cut off by the output limit; asked once more, for compact Turtle with twice the output limit")
                    && cutReport.contains("Judge APPROVED"), "the report shows the retry and the table is enriched: " + cutReport);
            final int[] cuts19 = {0};
            LlmClient alwaysCut = new LlmClient() {
                @Override public String complete(String system, String user) throws LlmException {
                    cuts19[0]++;
                    throw new com.example.protege.copilot.llm.OutputLimitException("cut off again (test)");
                }
                @Override public String previewRequestBody(String a, String b) { return b; }
                @Override public String describeDestination() { return "mock"; }
            };
            String stopped19 = "";
            try {
                com.example.protege.copilot.analysis.RigorLiteGenerator.run(rigorSchema, NS, "http://example.org/proj", null,
                        java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList(), alwaysCut, null,
                        new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(true, null));
            } catch (com.example.protege.copilot.analysis.RigorLiteGenerator.TableFailure e) {
                stopped19 = e.getMessage();
            }
            // Since 0.9.22 a second cut-off asks for column groups; a single column that is still cut off stops the run.
            check(cuts19[0] == 3 && stopped19.contains("stopped at table 'Artist'") && stopped19.contains("cut off again"),
                    "a single column cut off after the retry stops the run (3 calls): " + cuts19[0] + " " + stopped19);

            // The larger budget: twice the limit in each provider's request, at most 32,000; the original is unchanged.
            LlmSettings budget = new LlmSettings();
            check(budget.maxOutputTokens() == 8192, "default output limit unchanged");
            check(new com.example.protege.copilot.llm.OllamaClient(budget).withLargerOutputBudget().previewRequestBody("s", "u").contains("\"num_predict\":16384")
                    && new com.example.protege.copilot.llm.OllamaClient(budget).previewRequestBody("s", "u").contains("\"num_predict\":8192"),
                    "Ollama retry asks for 16,384 tokens; the normal request still 8,192");
            budget.setProvider(LlmProvider.OPENROUTER);
            budget.setModel("openai/gpt-4o-mini");
            String orBody = new com.example.protege.copilot.llm.OpenAiClient(budget, new com.example.protege.copilot.llm.SecretStore())
                    .withLargerOutputBudget().previewRequestBody("s", "u");
            check(orBody.contains("\"max_tokens\":16384") && orBody.contains("openai/gpt-4o-mini")
                    && budget.maxOutputTokens() == 8192 && budget.timeoutSeconds() == 600,
                    "OpenRouter retry body: same model, max_tokens 16384; the settings themselves unchanged: " + orBody);
            LlmSettings claudeBudget = new LlmSettings();
            claudeBudget.setProvider(LlmProvider.ANTHROPIC);
            check(new com.example.protege.copilot.llm.AnthropicClient(claudeBudget, new com.example.protege.copilot.llm.SecretStore())
                    .withLargerOutputBudget().previewRequestBody("s", "u").contains("\"max_tokens\":32000"), "Claude: 16,000 doubled, capped at 32,000");
            LlmSettings geminiBudget = new LlmSettings();
            geminiBudget.setProvider(LlmProvider.GEMINI);
            check(new com.example.protege.copilot.llm.GeminiClient(geminiBudget, new com.example.protege.copilot.llm.SecretStore())
                    .withLargerOutputBudget().previewRequestBody("s", "u").contains("\"maxOutputTokens\":32000"), "Gemini: 32,000");

            // 3. Ontogenia: a cut-off answer is recorded as that CQ's failed answer.
            java.lang.reflect.Constructor<com.example.protege.copilot.analysis.OntogeniaGenerator.Step> stepMaker =
                    com.example.protege.copilot.analysis.OntogeniaGenerator.Step.class.getDeclaredConstructor(int.class, String.class, List.class);
            stepMaker.setAccessible(true);
            com.example.protege.copilot.analysis.OntogeniaGenerator.Step s1 = stepMaker.newInstance(1, "CQ 1", java.util.Arrays.asList("Who leads a project?"));
            com.example.protege.copilot.analysis.OntogeniaGenerator.Step s2 = stepMaker.newInstance(2, "CQ 2", java.util.Arrays.asList("Which projects exist?"));
            com.example.protege.copilot.analysis.OntogeniaRun orun = new com.example.protege.copilot.analysis.OntogeniaRun(NS, java.util.Collections.<String>emptySet());
            orun.accept(s1, "```turtle\n" + GOOD + "```");
            orun.cutOff(s2, "The provider stopped generating because the output limit was reached (test).");
            check(orun.outcomes().size() == 2 && orun.outcomes().get(0).parsed() && orun.failedSteps() == 1 && orun.cutOffSteps() == 1
                    && orun.outcomes().get(1).detail().startsWith("Cut off by the output limit, so not used: ")
                    && orun.hasParsedSteps(), "a cut-off CQ counts as failed and the parsed one stands");

            // ... and LlmService hands a cut-off to its own callback (real HTTP, a fake Ollama answering done_reason=length).
            com.sun.net.httpserver.HttpServer fake19 = com.sun.net.httpserver.HttpServer.create(
                    new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            fake19.createContext("/api/chat", ex -> {
                byte[] body = "{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":\"partial\"},\"done\":true,\"done_reason\":\"length\"}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
                ex.close();
            });
            fake19.start();
            try {
                LlmService cutService = new LlmService();
                cutService.settings().setEndpoint("http://127.0.0.1:" + fake19.getAddress().getPort() + "/api/chat");
                final String[] got19 = new String[2];
                final java.util.concurrent.CountDownLatch both19 = new java.util.concurrent.CountDownLatch(2);
                cutService.completeAsync("s", "u", ok -> { got19[0] = "success"; both19.countDown(); },
                        err -> { got19[0] = "error"; both19.countDown(); }, cut -> { got19[0] = "cut:" + cut; both19.countDown(); });
                cutService.completeAsync("s", "u", ok -> { got19[1] = "success"; both19.countDown(); },
                        err -> { got19[1] = "error:" + err; both19.countDown(); });
                check(both19.await(30, java.util.concurrent.TimeUnit.SECONDS), "both requests answered");
                check(got19[0] != null && got19[0].startsWith("cut:") && got19[0].contains("done_reason=length"),
                        "with an output-limit callback, the cut-off goes there: " + got19[0]);
                check(got19[1] != null && got19[1].startsWith("error:") && got19[1].contains("done_reason=length"),
                        "the four-argument call reports it as an error, as before: " + got19[1]);
            } finally {
                fake19.stop(0);
            }

            // 4. Chat catalogue: unchanged within the limit; request-first beyond it.
            java.util.function.Function<org.semanticweb.owlapi.model.OWLObject, String> shortName19 =
                    o -> ((org.semanticweb.owlapi.model.OWLEntity) o).getIRI().getShortForm();
            OWLOntology small19 = OntologyGenerator.parse(GOOD).ontology();
            StringBuilder before19 = new StringBuilder();
            int n19 = 0;
            for (org.semanticweb.owlapi.model.OWLClass c : small19.getClassesInSignature()) {   // the 0.9.18 loop
                if (n19++ >= 180) { before19.append("... catalogue truncated\n"); break; }
                before19.append(shortName19.apply(c)).append(" | ").append(c.getIRI()).append('\n');
            }
            StringBuilder now19 = new StringBuilder();
            ChatPanel.appendCatalogue(now19, small19.getClassesInSignature(), ChatPanel.CLASS_CATALOGUE_LIMIT, "Add a Grant class", shortName19);
            check(now19.toString().equals(before19.toString()) && now19.toString().contains("ResearchProject | " + NS + "ResearchProject"),
                    "within the limit the catalogue is exactly the 0.9.18 text");
            StringBuilder cat19 = new StringBuilder("@prefix : <http://example.org/cat#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                    + "<http://example.org/cat> a owl:Ontology .\n");
            for (int i = 0; i < 1300; i++) cat19.append(":C").append(String.format(java.util.Locale.ROOT, "%04d", i)).append(" a owl:Class .\n");
            cat19.append(":MedicalClinic a owl:Class .\n:DentalClinic a owl:Class .\n:VeterinaryCare a owl:Class .\n");
            OWLOntology big19 = OntologyGenerator.parse(cat19.toString()).ontology();
            String ask19 = "Add a class called AnimalClinic under the existing class it fits best.";
            for (int limit19 : new int[]{ChatPanel.CLASS_CATALOGUE_LIMIT, ChatPanel.LOCAL_CLASS_CATALOGUE_LIMIT}) {
                StringBuilder out19 = new StringBuilder();
                ChatPanel.appendCatalogue(out19, big19.getClassesInSignature(), limit19, ask19, shortName19);
                String[] lines19 = out19.toString().split("\n");
                check(lines19.length == limit19 + 1 && lines19[limit19].equals("... catalogue truncated: " + limit19 + " of 1303 shown, those named in the request first")
                        && out19.toString().contains("MedicalClinic | http://example.org/cat#MedicalClinic\n")
                        && out19.toString().contains("DentalClinic | http://example.org/cat#DentalClinic\n"),
                        "limit " + limit19 + ": the classes the request names are listed, and the cut is said");
            }
            java.util.List<org.semanticweb.owlapi.model.OWLClass> ordered19 = new java.util.ArrayList<>(big19.getClassesInSignature());
            StringBuilder noRequest19 = new StringBuilder();
            ChatPanel.appendCatalogue(noRequest19, big19.getClassesInSignature(), 180, "", shortName19);
            check(noRequest19.toString().startsWith(shortName19.apply(ordered19.get(0)) + " | ")
                    && noRequest19.toString().contains(shortName19.apply(ordered19.get(179)) + " | ")
                    && !noRequest19.toString().contains(shortName19.apply(ordered19.get(180)) + " | "),
                    "without a request, the first entities in the ontology's order are kept");
            StringBuilder exact19 = new StringBuilder();
            ChatPanel.appendCatalogue(exact19, ordered19.subList(0, 180), 180, ask19, shortName19);
            check(exact19.toString().split("\n").length == 180 && !exact19.toString().contains("truncated"), "exactly the limit: no cut");
            check(ChatPanel.catalogueWords("Add the MedicalClinics and Pizzas, please").equals(
                    new java.util.HashSet<>(java.util.Arrays.asList("medical", "clinic", "pizza"))), "request words");
        }

        // v0.9.20: the same requests and drafts on every run.
        {
            java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> ax20 = OntologyGenerator.parse(GOOD).ontology().getAxioms();
            String turtle20a = com.example.protege.copilot.analysis.RigorLiteGenerator.turtle(ax20, NS);
            for (int i = 0; i < 7; i++) org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology();
            String turtle20b = com.example.protege.copilot.analysis.RigorLiteGenerator.turtle(ax20, NS);
            check(turtle20a.equals(turtle20b) && !turtle20a.contains("urn:unnamed")
                    && turtle20a.contains("<http://example.org/proj>"),
                    "RIGOR-Lite's Turtle names the ontology after its namespace, the same after other ontologies were made");
            check(com.example.protege.copilot.analysis.StableOntologies.iriFor("http://example.org/a#").toString().equals("http://example.org/a")
                    && com.example.protege.copilot.analysis.StableOntologies.iriFor("http://example.org/b/").toString().equals("http://example.org/b")
                    && com.example.protege.copilot.analysis.StableOntologies.iriFor("").toString().equals(com.example.protege.copilot.analysis.StableOntologies.FALLBACK),
                    "ontology IRI from a namespace");

            // OWL 2 DL reports (which NeOn-GPT's repair step passes on) quote no counter.
            org.semanticweb.owlapi.model.OWLOntologyManager m20 = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager();
            org.semanticweb.owlapi.model.OWLDataFactory df20 = m20.getOWLDataFactory();
            java.util.function.Supplier<String> report20 = () -> {
                try {
                    OWLOntology t = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology();
                    t.getOWLOntologyManager().addAxiom(t, df20.getOWLSubClassOfAxiom(df20.getOWLClass(org.semanticweb.owlapi.model.IRI.create(NS + "A")),
                            df20.getOWLClass(org.semanticweb.owlapi.model.IRI.create(NS + "B"))));   // undeclared classes: OWL 2 DL violations
                    StringBuilder r = new StringBuilder();
                    for (com.example.protege.copilot.verification.VerificationFinding f : com.example.protege.copilot.verification.Owl2DlProfileVerifier
                            .check(com.example.protege.copilot.verification.DetachedOntologySnapshot.currentOntology(t)).findings())
                        r.append(f.title()).append('\n').append(f.detail()).append('\n');
                    return r.toString();
                } catch (Exception e) { return "ERROR " + e; }
            };
            String rep20a = report20.get();
            for (int i = 0; i < 5; i++) org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology();
            String rep20b = report20.get();
            check(rep20a.contains("OWLAPI report:") && rep20a.equals(rep20b) && !rep20a.matches("(?s).*urn:unnamed:ontology#ont\\d.*"),
                    "OWL 2 DL reports are the same text after other ontologies were made (no counter)");
            check(com.example.protege.copilot.verification.Owl2DlProfileVerifier.stable("x in OntologyID(OntologyIRI(<urn:unnamed:ontology#ont42>) VersionIRI(<null>))")
                    .equals("x in OntologyID(OntologyIRI(<urn:unnamed:ontology#ont>) VersionIRI(<null>))"), "counter removed from a report");

            // Ontogenia: the comment prompt and the documented draft do not depend on the order of the axioms.
            java.util.List<org.semanticweb.owlapi.model.OWLAxiom> list20 = new java.util.ArrayList<>(ax20);
            java.util.List<org.semanticweb.owlapi.model.OWLAxiom> reversed20 = new java.util.ArrayList<>(list20);
            java.util.Collections.reverse(reversed20);
            OWLOntology d1 = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology(new java.util.LinkedHashSet<>(list20));
            OWLOntology d2 = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology(new java.util.LinkedHashSet<>(reversed20));
            com.example.protege.copilot.analysis.OntogeniaDocumentation.Result r1 = com.example.protege.copilot.analysis.OntogeniaDocumentation.complete(d1, null);
            com.example.protege.copilot.analysis.OntogeniaDocumentation.Result r2 = com.example.protege.copilot.analysis.OntogeniaDocumentation.complete(d2, null);
            String p1 = com.example.protege.copilot.analysis.OntogeniaDocumentation.commentPrompt(r1.ontology(), r1.withoutComment(), "Projects.");
            String p2 = com.example.protege.copilot.analysis.OntogeniaDocumentation.commentPrompt(r2.ontology(), r2.withoutComment(), "Projects.");
            check(p1.equals(p2) && r1.withoutComment().equals(r2.withoutComment())
                    && r1.ontology().getAxioms().equals(r2.ontology().getAxioms()), "Ontogenia's comment prompt is the same in any axiom order");
            check(r1.ontology().getOntologyID().getOntologyIRI().get().toString().equals("http://example.org/proj")
                    && r1.ontology().getOntologyID().equals(r2.ontology().getOntologyID()),
                    "the documented Ontogenia draft is named after its namespace, not the OWL API's counter");

            // OWL API parse-error placeholders: named after the parsed text, not the process-wide counter.
            String broken20 = "@prefix : <http://example.org/e#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                    + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n<http://example.org/e> a owl:Ontology .\n"
                    + ":A a owl:Class ; rdfs:subClassOf [ a owl:Restriction ; owl:onProperty :p ] .\n";   // no filler: a placeholder
            java.util.function.Function<String, java.util.TreeSet<String>> errs20 = text20 -> {
                java.util.TreeSet<String> out = new java.util.TreeSet<>();
                for (org.semanticweb.owlapi.model.OWLEntity e : OntologyGenerator.parse(text20).ontology().getSignature())
                    if (e.getIRI().toString().startsWith(com.example.protege.copilot.analysis.StableOntologies.PARSE_ERROR_PREFIX)) out.add(e.getIRI().toString());
                return out;
            };
            java.util.TreeSet<String> e20a = errs20.apply(broken20);
            errs20.apply(broken20.replace("onProperty :p", "onProperty :q"));   // more placeholders made in between
            java.util.TreeSet<String> e20b = errs20.apply(broken20);
            java.util.TreeSet<String> e20c = errs20.apply(broken20.replace("onProperty :p", "onProperty :q"));
            check(!e20a.isEmpty() && e20a.equals(e20b) && java.util.Collections.disjoint(e20a, e20c)
                    && e20a.first().matches(java.util.regex.Pattern.quote(com.example.protege.copilot.analysis.StableOntologies.PARSE_ERROR_PREFIX) + "-[0-9a-f]{8}-1"),
                    "parse-error placeholders: the same names for the same text, distinct for another text");

        }

        // v0.9.21: a long run between quotes no longer overflows the stack when the Turtle is checked for prefixes.
        {
            StringBuilder long21 = new StringBuilder("@prefix : <http://example.org/l#> .\n"
                    + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n:A a owl:Class ; rdfs:comment \"");
            for (int i = 0; i < 20000; i++) long21.append("long text ");
            long21.append("\" .\n");   // owl: is used but not declared: the repair must still add it
            OntologyGenerator.Result r21 = OntologyGenerator.parse(long21.toString());
            check(r21.isParsed() && r21.ontology().getClassesInSignature().size() == 1,
                    "a 200,000-character literal: no stack overflow, and the missing owl: prefix is still declared");
            java.util.regex.Pattern old21 = java.util.regex.Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\"");
            java.util.regex.Pattern new21 = java.util.regex.Pattern.compile("\"(?:[^\"\\\\]++|\\\\.)*+\"");
            String[] samples21 = {"a \"b\" c", "x \"with \\\"escaped\\\" quotes\" y", "\"ends with backslash\\\\\" z",
                    "\"unclosed", "\"\" \"\"", "p \"a\\nb\" q \"c\"", "\"\"\"triple\"\"\"", "no quotes", "\"\\\\\"\\\\\"\""};
            boolean same21 = true;
            for (String x : samples21) same21 &= old21.matcher(x).replaceAll(" ").equals(new21.matcher(x).replaceAll(" "));
            check(same21, "the possessive pattern removes exactly what the old one did");
        }

        // v0.9.22: the three fixes found by the automatic evaluation.
        {
            String h22 = "@prefix : <http://example.org/b#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                    + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n";
            // 1. A blank node where a property belongs gets a stable name; the profile report is the same on every parse.
            String chain22 = h22 + ":R a owl:Class .\n:p a owl:ObjectProperty .\n:q a owl:ObjectProperty .\n"
                    + ":q owl:propertyChainAxiom ( :p [ owl:someValuesFrom :R ] ) .\n";
            String[] names22 = new String[2];
            String[] reports22 = new String[2];
            for (int i = 0; i < 2; i++) {
                OWLOntology o22 = OntologyGenerator.parse(chain22).ontology();
                java.util.TreeSet<String> n22 = new java.util.TreeSet<>();
                for (org.semanticweb.owlapi.model.OWLEntity e : o22.getSignature()) {
                    if (e.getIRI().toString().startsWith("_:")) n22.add(e.getIRI().toString());
                }
                names22[i] = n22.toString();
                StringBuilder r22 = new StringBuilder();
                for (com.example.protege.copilot.verification.VerificationFinding f
                        : com.example.protege.copilot.verification.Owl2DlProfileVerifier.check(o22).findings()) {
                    r22.append(f.title()).append('\n').append(f.detail()).append('\n');
                }
                reports22[i] = r22.toString();
            }
            check(names22[0].startsWith("[" + com.example.protege.copilot.analysis.StableOntologies.BLANK_NODE_ENTITY_PREFIX)
                    && names22[0].equals(names22[1]), "a blank-node property gets the same stable name on every parse: " + names22[0]);
            check(!reports22[0].isEmpty() && reports22[0].equals(reports22[1])
                    && !java.util.regex.Pattern.compile("Anonymous-\\d|genid-nodeid-node[0-9a-z]+x\\d").matcher(reports22[0]).find(),
                    "the OWL 2 DL report (and so the repair prompt) is the same on every parse");
            check(com.example.protege.copilot.verification.Owl2DlProfileVerifier.stable(
                    "in OntologyID(Anonymous-12) <_:genid-nodeid-node1k6kdh0e7x13>")
                    .equals("in OntologyID(Anonymous) <_:genid-nodeid-nodex13>"), "report text without process counters and times");

            // 2. ":p owl:FunctionalProperty ." (the model dropped the "a") becomes the characteristic.
            String fp22 = h22 + ":p a owl:ObjectProperty ;\n    rdfs:label \"p\" .\n:p owl:FunctionalProperty .\n"
                    + ":d a owl:DatatypeProperty .\n:d owl:FunctionalProperty .\n"
                    + ":r a owl:ObjectProperty ;\n    rdfs:seeAlso owl:TransitiveProperty .\n";
            OntologyGenerator.Result f22 = OntologyGenerator.parse(fp22);
            String fpAxioms = f22.isParsed() ? f22.ontology().getAxioms().toString() : "";
            check(f22.isParsed() && f22.neededPrefixRepair()
                    && fpAxioms.contains("FunctionalObjectProperty(<http://example.org/b#p>)")
                    && fpAxioms.contains("FunctionalDataProperty(<http://example.org/b#d>)")
                    && !fpAxioms.contains("AnnotationAssertion(owl:FunctionalProperty"),
                    "a characteristic written without \"a\" is repaired: " + fpAxioms);
            check(f22.turtle().contains("rdfs:seeAlso owl:TransitiveProperty") && f22.turtle().contains(":p a owl:FunctionalProperty ."),
                    "only statements that open with the subject are changed");
            OWLOntology g22 = org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager().createOntology();
            org.semanticweb.owlapi.model.OWLDataFactory df22 = g22.getOWLOntologyManager().getOWLDataFactory();
            org.semanticweb.owlapi.model.OWLObjectProperty gp22 = df22.getOWLObjectProperty(org.semanticweb.owlapi.model.IRI.create("http://example.org/b#t"));
            g22.getOWLOntologyManager().addAxiom(g22, df22.getOWLDeclarationAxiom(gp22));
            g22.getOWLOntologyManager().addAxiom(g22, df22.getOWLAnnotationAssertionAxiom(
                    df22.getOWLAnnotationProperty(org.semanticweb.owlapi.model.IRI.create("http://www.w3.org/2002/07/owl#TransitiveProperty")),
                    gp22.getIRI(), df22.getOWLLiteral("", df22.getIntegerOWLDatatype())));
            check(OntologyGenerator.repairCharacteristicAnnotations(g22) == 1
                    && g22.getAxioms().toString().contains("TransitiveObjectProperty(<http://example.org/b#t>)")
                    && g22.getAxiomCount(org.semanticweb.owlapi.model.AxiomType.ANNOTATION_ASSERTION) == 0,
                    "an empty characteristic annotation (written as invalid Turtle) becomes the axiom");
            check(OntologyGenerator.strictTurtleProblem(h22 + ":A a owl:Class .\n") == null, "valid Turtle passes the saved-draft check");
            boolean rdflib22 = com.example.protege.copilot.verification.RdflibSyntaxValidator.validate(h22 + ":A a owl:Class .\n").passed();
            String dangling22 = OntologyGenerator.strictTurtleProblem(h22 + ":p a owl:ObjectProperty ;\n    owl:FunctionalProperty .\n");
            check(!rdflib22 || (dangling22 != null && dangling22.startsWith("rdflib:")),
                    "with rdflib, a predicate without an object fails the saved-draft check: " + dangling22);
            System.out.println("v0.9.22 saved-draft check with rdflib: " + rdflib22);

            // 3. RIGOR-Lite: a table whose answer is cut off twice is asked for in column groups, halved until each fits.
            final java.util.List<String> groups22 = new java.util.ArrayList<>();
            final java.util.regex.Pattern only22 = java.util.regex.Pattern.compile("covers ONLY these columns of '[^']+': ([^.]*)\\.");
            LlmClient groupsOnly = new LlmClient() {
                @Override public String complete(String system, String user) throws LlmException {
                    if (system.contains("validation expert")) return "Decision: APPROVED\nCritical issues: none\nImportant issues: none\nMinor issues: none\nCorrected fragment: N/A";
                    java.util.regex.Matcher m = only22.matcher(user);
                    if (!m.find() || m.group(1).split(", ").length > 1) throw new com.example.protege.copilot.llm.OutputLimitException("cut off (test 0.9.22)");
                    groups22.add(user);
                    return ":Artist rdfs:comment \"A person or band that releases albums.\"@en .";
                }
                @Override public String previewRequestBody(String a, String b) { return b; }
                @Override public String describeDestination() { return "mock"; }
            };
            com.example.protege.copilot.analysis.RigorLiteGenerator.Result g22r =
                    com.example.protege.copilot.analysis.RigorLiteGenerator.run(rigorSchema, NS, "http://example.org/proj", null,
                            java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList(), groupsOnly, null,
                            new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(true, null));
            String g22report = NeonRunView.rigorReport(g22r, rigorSchema, "m", true, false);
            check(g22r.calls() == 12 && groups22.size() == 5, "Artist in 2 and Album in 3 column groups, 12 calls: "
                    + g22r.calls() + " calls, " + groups22.size() + " groups");
            check(g22report.contains("generated in 2 column groups") && g22report.contains("generated in 3 column groups")
                    && g22report.contains("2 enriched"), "the report shows the column groups and both tables are enriched: " + g22report);
            String titleGroup = null, idGroup = null;
            for (String g : groups22) {
                if (g.contains("covers ONLY these columns of 'Album': Title.")) titleGroup = g;
                if (g.contains("covers ONLY these columns of 'Album': AlbumId.")) idGroup = g;
            }
            java.util.function.Function<String, String> schema22 = g -> g.substring(g.indexOf("[CLEANED DATABASE SCHEMA"), g.indexOf("[FOREIGN KEY CONSTRAINTS"));
            check(titleGroup != null && idGroup != null && schema22.apply(titleGroup).contains("\"Title\"")
                    && !schema22.apply(idGroup).contains("\"Title\"") && idGroup.contains("and for the class of table 'Album'")
                    && !titleGroup.contains("and for the class of table"),
                    "each group's schema lists only its columns of the table; the first group also covers the table's class");
            final int[] judge22 = {0};
            LlmClient judgeCut = new LlmClient() {
                @Override public String complete(String system, String user) throws LlmException {
                    if (system.contains("validation expert")) { judge22[0]++; throw new com.example.protege.copilot.llm.OutputLimitException("judge cut off (test)"); }
                    return ":Artist rdfs:comment \"A person or band that releases albums.\"@en .";
                }
                @Override public String previewRequestBody(String a, String b) { return b; }
                @Override public String describeDestination() { return "mock"; }
            };
            com.example.protege.copilot.analysis.RigorLiteGenerator.Result j22 =
                    com.example.protege.copilot.analysis.RigorLiteGenerator.run(rigorSchema, NS, "http://example.org/proj", null,
                            java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList(), judgeCut, null,
                            new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(true, null));
            String j22report = NeonRunView.rigorReport(j22, rigorSchema, "m", true, false);
            check(j22.calls() == 6 && judge22[0] == 4 && j22report.contains("Judge's answer was cut off by the output limit twice")
                    && j22report.contains("the Judge's answer did not fit the output limit"),
                    "a Judge answer cut off twice keeps the direct mapping and the run goes on: " + j22.calls() + " calls");
        }

        // v0.9.16: the guided tour. Headless, no window; the "seen" flag store is injected.
        int tourBefore = count;
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                guidedTour();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        System.out.println("GUIDED TOUR: " + (count - tourBefore) + " assertions passed");

        // v0.9.23: the plugin's private Python environment (set up by install.sh) comes first; with RDFLib there,
        // the saved-draft check adds no note.
        if (System.getenv("COPILOT_PYTHON") == null
                && com.example.protege.copilot.verification.RdflibSyntaxValidator.chosenPython().isEmpty()) {
            String realHome = System.getProperty("user.home");
            java.nio.file.Path fakeHome = java.nio.file.Files.createTempDirectory("copilot-home-");
            java.nio.file.Path fakePython = fakeHome.resolve(".ontology-copilot/python/bin/python3");
            java.nio.file.Files.createDirectories(fakePython.getParent());
            java.nio.file.Files.write(fakePython, new byte[0]);
            fakePython.toFile().setExecutable(true);
            System.setProperty("user.home", fakeHome.toString());
            try {
                check(com.example.protege.copilot.verification.RdflibSyntaxValidator.pythonInUse().equals(fakePython.toString()),
                        "the private environment from install.sh is the first Python the plugin tries");
            } finally {
                System.setProperty("user.home", realHome);
                java.nio.file.Files.delete(fakePython);
            }
        }
        com.example.protege.copilot.verification.RdflibSyntaxValidator.Result ran23 =
                com.example.protege.copilot.verification.RdflibSyntaxValidator.validate("@prefix : <http://e.org/> .\n:a :b :c .\n");
        if (ran23.passed()) {
            check(AnalysisPanel.savedDraftSyntaxNote(null, ran23, false).isEmpty()
                    && com.example.protege.copilot.verification.RdflibSyntaxValidator.notRunNote(ran23).isEmpty(),
                    "with RDFLib, a valid saved draft gets no note");
        }
        check(AnalysisPanel.savedDraftSyntaxNote("rdflib: bad", ran23, false).startsWith("The saved draft file is not strict Turtle"),
                "a strict-Turtle problem is still reported as in 0.9.22");

        // v0.9.25: the blue buttons are blue on every look-and-feel (Protégé uses JGoodies Plastic on Windows/Linux).
        int buttonsBefore = count;
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                primaryButtons();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        javax.swing.SwingUtilities.invokeAndWait(() -> { });  // let the re-installed button UI settle
        javax.swing.SwingUtilities.invokeAndWait(NeonRunUxSmoke::primaryButtonsAfterLafChange);
        System.out.println("PRIMARY BUTTONS: " + (count - buttonsBefore) + " assertions passed");

        System.out.println("NEON-GPT RUN UX: " + count + " assertions passed");
        System.exit(0);
    }

    private static javax.swing.JButton lafButton;
    private static javax.swing.LookAndFeel lafBefore;

    /** The button's fill, sampled at its left edge (inside the padding, away from the text). */
    private static int fillOf(javax.swing.JButton b) {
        b.setSize(b.getPreferredSize());
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(b.getWidth(), b.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(0xEE, 0xEE, 0xEE));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        b.paint(g);
        g.dispose();
        return img.getRGB(5, img.getHeight() / 2) & 0xFFFFFF;
    }

    private static void primaryButtons() throws Exception {
        lafBefore = javax.swing.UIManager.getLookAndFeel();
        int blue = UiUtils.PRIMARY.getRGB() & 0xFFFFFF;
        int grey = UiUtils.PRIMARY_DISABLED.getRGB() & 0xFFFFFF;
        for (String laf : new String[]{"com.jgoodies.looks.plastic.PlasticLookAndFeel",
                "com.jgoodies.looks.plastic.Plastic3DLookAndFeel", "com.jgoodies.looks.plastic.PlasticXPLookAndFeel"}) {
            javax.swing.UIManager.setLookAndFeel(laf);
            String name = laf.substring(laf.lastIndexOf('.') + 1);
            javax.swing.JButton b = new javax.swing.JButton("▶ Run NeOn-GPT");
            float size = b.getFont().getSize2D();
            UiUtils.stylePrimary(b, UiUtils.PRIMARY);
            check(fillOf(b) == blue, name + ": the enabled button is filled blue: " + Integer.toHexString(fillOf(b)));
            b.setEnabled(false);
            check(fillOf(b) == grey, name + ": the disabled button is grey: " + Integer.toHexString(fillOf(b)));
            b.setEnabled(true);
            check(fillOf(b) == blue, name + ": enabled again, it is blue again");
            UiUtils.stylePrimary(b, UiUtils.PRIMARY);
            UiUtils.stylePrimary(b, UiUtils.PRIMARY);
            check(Math.abs(b.getFont().getSize2D() - (size + 1f)) < 0.01f && b.getFont().isBold(),
                    name + ": restyling does not grow the font: " + b.getFont().getSize2D());
            UiUtils.stylePrimary(b, UiUtils.STOP);
            check(fillOf(b) == (UiUtils.STOP.getRGB() & 0xFFFFFF), name + ": the Stop colour is painted too");
        }
        lafButton = new javax.swing.JButton("Next ▸");
        UiUtils.stylePrimary(lafButton, UiUtils.PRIMARY);
        javax.swing.UIManager.setLookAndFeel("com.jgoodies.looks.plastic.Plastic3DLookAndFeel");
        javax.swing.SwingUtilities.updateComponentTreeUI(lafButton);  // what Window ▸ Look & Feel does
    }

    private static void primaryButtonsAfterLafChange() {
        check(lafButton.getUI() instanceof UiUtils.PrimaryButtonUI && fillOf(lafButton) == (UiUtils.PRIMARY.getRGB() & 0xFFFFFF),
                "after a look-and-feel change the button is still filled blue");
        try {
            javax.swing.UIManager.setLookAndFeel(lafBefore);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** v0.9.23, run with COPILOT_PYTHON pointing nowhere: the plugin says the RDFLib check could not run. */
    private static void rdflibMissing() throws Exception {
        String hint = com.example.protege.copilot.verification.RdflibSyntaxValidator.SETUP_HINT;
        com.example.protege.copilot.verification.RdflibSyntaxValidator.Result missing =
                com.example.protege.copilot.verification.RdflibSyntaxValidator.validate("@prefix : <http://e.org/> .\n:a :b :c .\n");
        check(missing.status() == com.example.protege.copilot.verification.RdflibSyntaxValidator.Status.UNAVAILABLE,
                "without RDFLib the check is unavailable: " + missing.status());
        String note = com.example.protege.copilot.verification.RdflibSyntaxValidator.notRunNote(missing);
        check(note.startsWith("RDFLib was not found for " + System.getenv("COPILOT_PYTHON")) && note.endsWith(hint),
                "the note names the Python used and how to set RDFLib up: " + note);
        // Since 0.9.27 in plain words, pointing at the Install button.
        String saved = AnalysisPanel.savedDraftSyntaxNote(null, missing, false);
        // Since 0.9.29 one sentence everywhere: why it couldn't run and what that means (the button sits next to it).
        check(saved.equals(DraftFixes.FILE_CHECK_SKIPPED) && saved.contains("RDFLib isn't installed")
                && saved.contains("small typos") && !saved.contains(System.getenv("COPILOT_PYTHON")),
                "the saved-draft note says, in plain words, that the file check couldn't run and what that means: " + saved);
        String savedNeon = AnalysisPanel.savedDraftSyntaxNote(null, missing, true);
        check(savedNeon.isEmpty(), "for NeOn-GPT nothing extra: the run note says the file check was skipped");
        check(hint.contains("Install RDFLib") && hint.contains("Settings"), "the setup hint names the Install button");
        NeonAutoRepair.Outcome outcome = NeonAutoRepair.run(OntologyGenerator.parse(GOOD), null, null, NS, "scope",
                new Model());
        check(outcome.summary().contains(NeonAutoRepair.RDFLIB_MISSING) && outcome.summary().endsWith(hint),
                "NeOn-GPT's verification summary says the syntax check and repair could not run: " + outcome.summary());
        check(!outcome.initialFindings().contains(NeonAutoRepair.RDFLIB_MISSING)
                && outcome.initialFindings().contains("RDFLib check unavailable: "),
                "the findings sent in repair prompts keep their 0.9.22 text");
        check(outcome.attempts() == 0 && outcome.attemptLog().isEmpty(),
                "no repair request is sent because of the missing RDFLib alone");
        check(outcome.verified() && outcome.fileCheckSkipped(),
                "since 0.9.29 a missing RDFLib is a skipped check, not a failed one");
        // Since 0.9.27: what the review says about such a run, in plain words.
        AnalysisPanel panel = new AnalysisPanel(new CopilotContext(new CopilotProject(), new LlmService(), null, null),
                proposal -> { }, cqs -> { }, turtle -> { });
        java.lang.reflect.Field repair = AnalysisPanel.class.getDeclaredField("pendingNeonRepair");
        repair.setAccessible(true);
        repair.set(panel, outcome);
        String plain = panel.neonPlainNote();
        check(panel.neonPassedNote().equals("The other checks passed.") && !plain.contains("passed"),
                "since 0.9.29 the good news is a green line of its own, not part of the ⚠ note: " + panel.neonPassedNote());
        check(plain.contains(DraftFixes.FILE_CHECK_SKIPPED)
                && !plain.contains("Python used") && !plain.contains("Verification incomplete"),
                "the review's run note is plain and says what the skipped check means: " + plain);
        System.out.println("NEON-GPT RDFLIB MISSING: " + count + " assertions passed");
        System.exit(0);
    }

    // ------------------------------------------------------------------ v0.9.16 guided tour

    private static void guidedTour() throws Exception {
        // Eleven steps (since 0.9.28 with Checks), each with a title and a short plain text.
        CopilotWorkspace ws = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        GuidedTour wt = ws.tour();
        List<GuidedTour.Step> steps = wt.steps();
        check(steps.size() == 11, "the tour has 11 steps: " + steps.size());
        for (GuidedTour.Step s : steps) {
            check(s.title != null && !s.title.trim().isEmpty(), "every step has a title");
            check(s.text != null && !s.text.trim().isEmpty() && s.text.length() <= 200,
                    "step text non-empty and at most 200 characters: " + s.title + " (" + s.text.length() + ")");
        }
        check(steps.get(0).target == null, "the welcome has no spotlight");
        // Since 0.9.32 the tour goes on inside Model & Settings: three more cards, same rules.
        GuidedTour st = field(ws, "settingsTour", GuidedTour.class);
        check(st.steps().size() == 4 && st.steps().get(0).title.equals("Your AI model") && st.steps().get(1).title.equals("Your API key")
                        && st.steps().get(2).title.equals("Ontology draft quality check") && st.steps().get(3).title.equals("Privacy"),
                "Model & Settings has its own cards: model, key, quality check, privacy");
        for (GuidedTour.Step s : st.steps()) {
            check(s.target != null && s.text != null && s.text.length() <= 200,
                    "a Settings card points at something and is at most 200 characters: " + s.title + " (" + s.text.length() + ")");
        }
        check(!wt.isActive(), "a view that is not on screen does not start the tour");
        // v0.9.17: the quickstart's wording.
        // Since 0.9.26 the button is called Tutorial and sits in the top bar.
        check(field(ws, "tourButton", javax.swing.JButton.class).getText().equals("Tutorial"),
                "the button is called Tutorial");
        check(steps.get(0).text.contains("LLM assistant") && steps.get(0).text.contains("peer-reviewed research"),
                "the welcome: an LLM assistant based on peer-reviewed research");
        check(steps.get(1).text.contains("1 Purpose & scope, 2 Inputs, 3 Generate, 4 Review & apply"),
                "the second card names the four steps as the step row does");
        for (int i = 4; i < steps.size(); i++) {
            check(!steps.get(i).text.contains("NL→OWL"), "from step 5 on no method is named: " + steps.get(i).title);
        }
        check(steps.get(9).title.equals("Chat") && steps.get(9).text.contains("on any step"),
                "the chat is there on any step");
        check(!steps.get(10).text.toLowerCase(java.util.Locale.ROOT).contains("warning")
                        // Since 0.9.30: set up the model first (since 0.9.31 the default is GPT-5.6 Luna through OpenRouter).
                        && steps.get(10).text.contains("Set up your model here before anything else")
                        && steps.get(10).text.contains("Tutorial"),
                "Settings: set up your model first, no word about the warning, Tutorial shows the guide again");

        // Since 0.9.28 a card for the Checks tab, after Review & apply.
        check(steps.get(7).title.equals("Quality check") && steps.get(7).text.contains("each check on one line")
                        && steps.get(7).text.contains("Apply lists the same"),
                "the Checks card: one line per check, and Apply lists the same");

        // Placement: always inside the view; beside the target when there is room.
        java.awt.Dimension box = new java.awt.Dimension(340, 150);
        java.awt.Dimension view = new java.awt.Dimension(1000, 700);
        java.awt.Rectangle[] edges = {
                new java.awt.Rectangle(0, 0, 120, 30), new java.awt.Rectangle(440, 0, 120, 30),
                new java.awt.Rectangle(880, 300, 120, 30), new java.awt.Rectangle(0, 300, 120, 30),
                new java.awt.Rectangle(440, 670, 120, 30), new java.awt.Rectangle(880, 670, 120, 30),
                new java.awt.Rectangle(0, 670, 120, 30), new java.awt.Rectangle(880, 0, 120, 30)};
        for (java.awt.Rectangle t : edges) {
            java.awt.Rectangle at = GuidedTour.place(view, t, box);
            check(inside(at, view) && !at.intersects(t), "callout inside the view, off the target " + t + ": " + at);
        }
        java.awt.Rectangle top = new java.awt.Rectangle(440, 0, 120, 30);
        check(GuidedTour.place(view, top, box).y >= top.y + top.height, "below a target at the top");
        java.awt.Rectangle bottomLeft = new java.awt.Rectangle(0, 640, 120, 50);
        check(GuidedTour.place(view, bottomLeft, box).x >= 120, "right of a target at the bottom left");
        java.awt.Rectangle bottomRight = new java.awt.Rectangle(880, 640, 120, 50);
        java.awt.Rectangle leftOf = GuidedTour.place(view, bottomRight, box);
        check(leftOf.x + leftOf.width <= 880, "left of a target at the bottom right: " + leftOf);
        java.awt.Rectangle wide = new java.awt.Rectangle(0, 600, 1000, 90);
        java.awt.Rectangle aboveIt = GuidedTour.place(view, wide, box);
        check(aboveIt.y + aboveIt.height <= 600, "above a wide target at the bottom: " + aboveIt);
        for (java.awt.Rectangle huge : new java.awt.Rectangle[]{new java.awt.Rectangle(0, 0, 1000, 700),
                new java.awt.Rectangle(-50, -50, 1200, 900)}) {
            java.awt.Rectangle at = GuidedTour.place(view, huge, box);
            check(inside(at, view) && centred(at, view), "a target as large as the view: centred, inside: " + at);
        }
        java.awt.Dimension docked = new java.awt.Dimension(640, 300);
        for (java.awt.Rectangle t : new java.awt.Rectangle[]{new java.awt.Rectangle(420, 30, 210, 26),
                new java.awt.Rectangle(424, 240, 210, 50), new java.awt.Rectangle(10, 50, 160, 30),
                new java.awt.Rectangle(0, 280, 640, 20)}) {
            java.awt.Rectangle at = GuidedTour.place(docked, t, box);
            check(inside(at, docked) && !at.intersects(t), "docked 640×300: beside " + t + ": " + at);
        }
        for (java.awt.Dimension tiny : new java.awt.Dimension[]{new java.awt.Dimension(200, 90),
                new java.awt.Dimension(30, 20), new java.awt.Dimension(0, 0)}) {
            check(inside(GuidedTour.place(tiny, new java.awt.Rectangle(5, 5, 20, 10), box), tiny)
                    && inside(GuidedTour.place(tiny, null, box), tiny), "tiny view " + tiny + ": callout inside");
        }

        // A plain view: missing, throwing and hidden targets get a centred callout; Finish and Skip set "seen".
        javax.swing.JPanel plain = new javax.swing.JPanel();
        plain.setBackground(java.awt.Color.WHITE);
        javax.swing.JButton hidden = new javax.swing.JButton("hidden");
        hidden.setBounds(10, 10, 80, 20);
        hidden.setVisible(false);
        plain.setLayout(null);
        plain.add(hidden);
        GuidedTour t = new GuidedTour(plain);
        int[] hooks = {0, 0};
        t.setHooks(() -> hooks[0]++, () -> hooks[1]++);
        // v0.9.24: start, finish and skip go to the activity log.
        final java.util.List<String> tourLog = new java.util.ArrayList<>();
        t.setLog((name, fields) -> tourLog.add(name + java.util.Arrays.toString(fields)));
        GuidedTour.SeenStore store = GuidedTour.SeenStore.memory(false);
        t.setStore(store);
        java.awt.Rectangle spot = new java.awt.Rectangle(40, 40, 120, 50);
        t.setSteps(java.util.Arrays.asList(
                new GuidedTour.Step("No target", "Centred.", null, null),
                new GuidedTour.Step("Throws", "Still centred.", () -> { throw new IllegalStateException("prepare"); },
                        l -> { throw new IllegalStateException("target"); }),
                new GuidedTour.Step("Hidden", "Centred again.", null, GuidedTour.components(() -> hidden, () -> null)),
                new GuidedTour.Step("Spot", "Bright.", null, l -> new java.awt.Rectangle(spot))));
        javax.swing.JComponent layer = t.layer();
        layer.setSize(640, 300);
        layout(layer);
        t.startIfUnseen();
        check(t.isActive() && t.stepIndex() == 0 && hooks[0] == 1, "not seen yet: the tour starts");
        check(t.spotlight() == null && centred(t.calloutBounds(), docked) && inside(t.calloutBounds(), docked),
                "no target: centred callout, no spotlight: " + t.calloutBounds());
        check(t.counterText().equals("1 of 4") && !t.backButton().isEnabled()
                && t.nextButton().getText().startsWith("Next"), "1 of 4, Back off, Next on the first step");
        java.awt.Component glass = ((javax.swing.JLayer<?>) layer).getGlassPane();
        check(glass.isVisible() && javax.swing.SwingUtilities.getDeepestComponentAt(layer, 600, 20) == glass,
                "clicks outside the callout land on the veil, not the view");
        t.nextButton().doClick();
        check(t.stepIndex() == 1 && t.spotlight() == null && centred(t.calloutBounds(), docked),
                "a target that throws: centred, no exception");
        t.nextButton().doClick();
        check(t.stepIndex() == 2 && t.spotlight() == null && centred(t.calloutBounds(), docked),
                "a hidden target: centred, no spotlight");
        t.backButton().doClick();
        check(t.stepIndex() == 1 && t.counterText().equals("2 of 4"), "Back goes one step back");
        t.next();
        t.next();
        java.awt.Rectangle lit = t.spotlight();
        check(lit != null && lit.equals(new java.awt.Rectangle(34, 34, 132, 62)), "spotlight = target + 6 px: " + lit);
        check(t.nextButton().getText().equals("Finish") && !t.calloutBounds().intersects(lit),
                "Finish on the last step; callout beside the spotlight");
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(640, 300,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        layer.paint(g);
        g.dispose();
        int bright = brightness(img.getRGB(100, 65));
        int veiled = brightness(img.getRGB(620, 15));
        check(bright > 240 && veiled < 140 && bright > veiled + 80,
                "the spotlight stays bright, the rest is veiled: " + bright + " vs " + veiled);
        java.awt.Rectangle card = t.calloutBounds();
        check(brightness(img.getRGB(card.x + card.width / 2, card.y + 4)) > 240, "the callout is not veiled");
        t.nextButton().doClick();
        check(!t.isActive() && store.seen() && hooks[1] == 1 && !glass.isVisible(), "Finish ends the tour and sets seen");
        check(tourLog.equals(java.util.Arrays.asList("tour_start[automatic, true, steps, 4]", "tour_finish[steps, 4]")),
                "v0.9.24: the automatic start and Finish are logged: " + tourLog);
        t.startIfUnseen();
        check(!t.isActive(), "once seen it does not start by itself");
        GuidedTour.SeenStore skipped = GuidedTour.SeenStore.memory(false);
        t.setStore(skipped);
        t.start();
        t.next();
        t.skipButton().doClick();
        check(!t.isActive() && skipped.seen() && hooks[1] == 2, "Skip ends the tour and sets seen");
        check(tourLog.subList(2, tourLog.size()).equals(java.util.Arrays.asList("tour_start[automatic, false, steps, 4]",
                "tour_skip[at_step, 2, of, 4]")), "v0.9.24: a tour start and Skip on step 2 are logged: " + tourLog);
        GuidedTour.SeenStore escaped = GuidedTour.SeenStore.memory(false);
        t.setStore(escaped);
        t.start();
        java.awt.event.KeyEvent letter = new java.awt.event.KeyEvent(plain, java.awt.event.KeyEvent.KEY_PRESSED,
                0L, 0, java.awt.event.KeyEvent.VK_A, 'a');
        check(t.handleKey(letter) && letter.isConsumed(), "keys outside the callout are swallowed");
        java.awt.event.KeyEvent space = new java.awt.event.KeyEvent(t.nextButton(),
                java.awt.event.KeyEvent.KEY_PRESSED, 0L, 0, java.awt.event.KeyEvent.VK_SPACE, ' ');
        check(!t.handleKey(space) && !space.isConsumed(), "keys on the callout's buttons still work");
        java.awt.event.KeyEvent esc = new java.awt.event.KeyEvent(plain, java.awt.event.KeyEvent.KEY_PRESSED,
                0L, 0, java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.CHAR_UNDEFINED);
        check(t.handleKey(esc) && !t.isActive() && escaped.seen(), "Esc = Skip");
        check(tourLog.get(tourLog.size() - 1).equals("tour_skip[at_step, 1, of, 4]"), "v0.9.24: Esc is logged as Skip: " + tourLog);

        // The real workspace: each step shows; the user is put back on their step.
        GuidedTour.SeenStore wsStore = GuidedTour.SeenStore.memory(false);
        wt.setStore(wsStore);
        ws.setSize(1000, 700);
        layout(ws);
        javax.swing.JComboBox<?> workflow = field(ws, "workflow", javax.swing.JComboBox.class);
        workflow.setSelectedIndex(1);
        field(ws, "tourButton", javax.swing.JButton.class).doClick();
        check(wt.isActive() && wt.stepIndex() == 0, "the Tutorial button starts the tour");
        java.awt.Dimension wsSize = ws.getSize();
        for (int i = 0; i < 11; i++) {
            layout(ws);
            wt.refresh();
            java.awt.Rectangle s = wt.spotlight();
            // Run report and (since 0.9.28) Checks appear with a draft; without one their card is centred.
            boolean runReport = steps.get(i).title.equals("Run report") || steps.get(i).title.equals("Quality check");
            if (i == 0 || runReport) {
                check(s == null && centred(wt.calloutBounds(), wsSize), "step " + (i + 1) + ": centred, no spotlight");
            } else {
                check(s != null && inside(s, wsSize), "step " + (i + 1) + " (" + steps.get(i).title + ") spotlights its target");
                check(!wt.calloutBounds().intersects(s), "step " + (i + 1) + ": callout beside the spotlight");
            }
            check(inside(wt.calloutBounds(), wsSize), "step " + (i + 1) + ": callout inside the view");
            wt.nextButton().doClick();
        }
        check(!wt.isActive() && wsStore.seen(), "Finish on the real workspace sets seen");
        check(workflow.getSelectedIndex() == 1, "back on step 2, as before the tour");

        // v0.9.24: the logo on the welcome card, and the activity log on the real workspace (into a temporary
        // folder; the headless default is off, so tests never write into the user's log).
        javax.swing.Icon logo = steps.get(0).image;
        check(logo != null && logo.getIconWidth() == 160 && logo.getIconHeight() == 112,
                "the welcome card shows the 160×112 logo: " + (logo == null ? null : logo.getIconWidth() + "×" + logo.getIconHeight()));
        for (int i = 1; i < steps.size(); i++) check(steps.get(i).image == null, "only the welcome card has an image");
        CopilotWorkspace logged = new CopilotWorkspace(new CopilotProject(), new LlmService(), null, null);
        CopilotContext loggedContext = field(logged, "context", CopilotContext.class);
        java.nio.file.Path activityDir = java.nio.file.Files.createTempDirectory("copilot-activity-");
        com.example.protege.copilot.activity.ActivityLog activity =
                new com.example.protege.copilot.activity.ActivityLog(activityDir, true);
        java.lang.reflect.Field activityField = CopilotContext.class.getDeclaredField("activity");
        activityField.setAccessible(true);
        activityField.set(loggedContext, activity);
        java.lang.reflect.Method showRun = CopilotWorkspace.class.getDeclaredMethod("showRunReportTab", boolean.class);
        showRun.setAccessible(true);
        showRun.invoke(logged, true);
        javax.swing.JTabbedPane loggedTabs = field(logged, "resultTabs", javax.swing.JTabbedPane.class);
        int runTab = loggedTabs.indexOfTab("Run report");
        GuidedTour loggedTour = logged.tour();
        loggedTour.setStore(GuidedTour.SeenStore.memory(false));
        logged.setSize(1000, 700);
        layout(logged);
        loggedTabs.setSelectedIndex(0);
        loggedTour.start();
        for (int i = 0; i < loggedTour.steps().size() && loggedTour.isActive(); i++) loggedTour.nextButton().doClick();
        loggedTabs.setSelectedIndex(0);
        loggedTabs.setSelectedIndex(runTab);
        String events = new String(java.nio.file.Files.readAllBytes(activity.eventsFile()), java.nio.charset.StandardCharsets.UTF_8);
        check(events.contains("\"event\":\"tour_start\",\"automatic\":false") && events.contains("\"event\":\"tour_finish\""),
                "the workspace's tour writes start and finish to the activity log");
        int opened = events.split("\"event\":\"run_report_opened\"", -1).length - 1;
        check(runTab >= 0 && opened == 1, "opening the Run report is logged once, and not when the tour opens it: " + opened);
    }

    /** Applies a chat proposal's ticked changes, as Apply does. */
    private static final class ChangeProposalHolder {
        static void apply(com.example.protege.copilot.model.ChangeProposal p, org.semanticweb.owlapi.model.OWLOntology o) {
            o.getOWLOntologyManager().applyChanges(p.selectedOntologyChanges());
        }
    }

    private static boolean inside(java.awt.Rectangle r, java.awt.Dimension view) {
        return r.x >= 0 && r.y >= 0 && r.x + r.width <= view.width && r.y + r.height <= view.height;
    }

    private static boolean centred(java.awt.Rectangle r, java.awt.Dimension view) {
        return Math.abs(r.x + r.width / 2 - view.width / 2) <= 1 && Math.abs(r.y + r.height / 2 - view.height / 2) <= 1;
    }

    private static int brightness(int rgb) {
        return (((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255)) / 3;
    }

    private static void layout(java.awt.Component component) {
        if (component instanceof java.awt.Container) {
            ((java.awt.Container) component).doLayout();
            for (java.awt.Component child : ((java.awt.Container) component).getComponents()) {
                layout(child);
            }
        }
    }

    private static <T> T field(Object target, String name, Class<T> type) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return type.cast(f.get(target));
    }
}
