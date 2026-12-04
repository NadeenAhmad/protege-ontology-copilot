import com.example.protege.copilot.analysis.NeonGptGenerator;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.MethodRecommender;
import com.example.protege.copilot.llm.LlmClient;
import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProjectRequirements;
import java.util.ArrayList;
import java.util.List;

public final class NeonGptStageSmoke {
    static final String GENERATED = "1. Who leads each research project?\n"
            + "2. Which grant funds each project?\n"
            + "3. Which organization manages a project?\n"
            + "4. Which researchers participate in a project?\n"
            + "5. What is a project's start date?\n"
            + "6. What is a project's end date?";
    static class Model implements LlmClient {
        private int calls = 0;
        private final List<String> seen = new ArrayList<>();
        @Override public String complete(String system, String user) throws LlmException {
            calls++;
            seen.add(user);
            if (user.startsWith("Stage 1")) return "KEYWORD_ALPHA: requirement specification";
            if (user.startsWith("Produce 6-12")) return GENERATED;
            if (user.startsWith("NeOn-GPT conceptualization 1/3")) return "EXTRACTION_RELEVANT: Project, Researcher, hasLead";
            if (user.startsWith("NeOn-GPT conceptualization 2/3")) return "HIERARCHY_RELEVANT: Project, Researcher, no unjustified subclassing";
            if (user.startsWith("NeOn-GPT conceptualization 3/3")) return "CONCEPTUAL_RELEVANT: CQ-1 ResearchProject hasLead Researcher";
            if (user.startsWith("NeOn-GPT reuse of ontological resources")) return "REUSE_RELEVANT: selected <http://reuse.example/Class> for CQ-1";
            String turtle = "@prefix : <http://example.org/proj#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":ResearchProject a owl:Class .\n";
            if (user.startsWith("Serialize")) return "```turtle\n" + turtle + "```";
            if (user.startsWith("Improve")) return turtle;
            if (user.startsWith("Finalize")) return turtle;
            throw new IllegalStateException("Unexpected stage: " + user.substring(0, Math.min(70, user.length())));
        }
        @Override public String previewRequestBody(String a, String b) {return b;}
        @Override public String describeDestination() {return "mock provider";}
    }
    static void check(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        check(Methodology.NEON_GPT.executable(), "NeOn-GPT must be executable");
        check(Methodology.DIRECT_NL_OWL.executable(), "Direct NL→OWL remains executable");
        check(Methodology.ONTOGENIA.executable(), "Ontogenia must be executable in the integrated plugin");
        check(Methodology.RIGOR.executable() && !Methodology.ONTOEXTEND.executable(),
                "RIGOR-Lite is executable (v0.9.7); OntoExtend remains planned");
        check(!Methodology.NEON_GPT.optionalInputs().contains(Methodology.Signal.COMPETENCY_QUESTIONS),
                "NeOn-GPT must not request user CQs as optional context");
        check(Methodology.NEON_GPT.workflowSteps().size() == 4, "Four user-facing steps");
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("research");
        project.requirements().setDescription("Research projects have researchers and grants.");
        // This CQ is for OTHER methods, not NeOn-GPT. It must never leak into NeOn prompts.
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "external user CQs",
                "SHOULD_NOT_APPEAR_AS_NEON_INPUT?"));
        project.syncCompetencyQuestionsFromInputs();
        NeonGptGenerator.Request req = NeonGptGenerator.prepare(project,"http://example.org/proj#");
        check(Methodology.NEON_GPT.name().equals(MethodRecommender.recommendedMethodName(project)),
                "v0.9.11: NeOn-GPT is the default for a simple domain brief");
        Model model = new Model();
        List<String> progress = new ArrayList<>();
        NeonGptGenerator.Result result = NeonGptGenerator.run(req,model,
                (step,total,name) -> progress.add(step+"/"+total+":"+name));
        check(model.calls == 8, "Without reuse should make eight calls");
        check(result.stages().size() == 8, "Preserve eight stage outputs");
        check(progress.get(0).contains("Requirements"), "Requirements first");
        check(progress.get(1).contains("Competency questions"), "CQs generated second");
        check(progress.get(3).contains("hierarchy"), "Hierarchy construction fourth");
        check(progress.get(4).contains("Subject-predicate-object"), "SPO modeling fifth");
        check(progress.get(7).contains("Documentation"), "Documentation last");
        check(model.seen.get(1).contains("KEYWORD_ALPHA"), "Requirements feed CQ generation");
        check(model.seen.get(2).contains("Who leads each research project?"), "Generated CQs feed extraction");
        check(model.seen.get(3).contains("EXTRACTION_RELEVANT"), "Extraction feeds hierarchy");
        check(model.seen.get(4).contains("HIERARCHY_RELEVANT"), "Hierarchy feeds SPO");
        check(model.seen.get(5).contains("CONCEPTUAL_RELEVANT"), "SPO feeds OWL generation");
        check(result.cqToAxiomDesignTrace().contains("CQ-1"), "CQ-to-axiom audit evidence exposed");
        check(model.seen.get(5).contains("coverage checklist"), "Serialization must cover every CQ");
        check(result.generatedCompetencyQuestions().equals(GENERATED), "Generated CQs accessible as output");
        check(result.auditMarkdown().contains(GENERATED), "Generated CQ stage saved in audit trace");
        check(result.turtle().contains(":ResearchProject a owl:Class"), "Turtle returned");
        for (String sent : model.seen) {
            check(!sent.contains("SHOULD_NOT_APPEAR_AS_NEON_INPUT"),
                "User-provided CQ artifacts must not enter NeOn-GPT prompts");
        }
        project.setNeonKeywords("Project, Researcher, Grant");
        project.setNeonPersona("You are an expert research-domain ontology engineer.");
        project.setNeonFewShot("EXAMPLE_ONLY: Which researcher leads a project? -> hasLead");
        NeonGptGenerator.Request curated = NeonGptGenerator.prepare(project, "http://example.org/proj#");
        check(NeonGptGenerator.firstUserPrompt(curated).contains("Project, Researcher, Grant"),
                "Curated domain keywords passed to requirements");
        check(NeonGptGenerator.firstSystemPrompt(curated).contains("expert research-domain"),
                "Curated role persona passed to model");
        // Since 0.9.33 there is no "must align": ticked reuse without an ontology still runs (the stage is skipped).
        project.requirements().setReusePolicy(ProjectRequirements.ReusePolicy.REUSE_PREFERRED);
        boolean prepared = true;
        try { NeonGptGenerator.prepare(project, "http://example.org/proj#"); }
        catch (IllegalArgumentException ex) { prepared = false; }
        check(prepared, "Reuse without an ontology to reuse still prepares a run");
        project.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT, "curated vocabulary",
                "CURATED_REUSE_UNIQUE_IRI <http://reuse.example/Class> ."));
        NeonGptGenerator.Request reuseReq=NeonGptGenerator.prepare(project,"http://example.org/proj#");
        Model withReuse = new Model();
        NeonGptGenerator.Result reused=NeonGptGenerator.run(reuseReq,withReuse,null);
        check(withReuse.calls == 9, "With reuse should make nine calls");
        // v0.9.6, NeOn methodology: reuse follows the specification and its CQs and
        // precedes conceptualization.
        check(reused.stages().get(1).name().contains("Competency questions"), "CQs BEFORE reuse");
        check(reused.stages().get(2).name().contains("reuse"), "Reuse right after the specification and CQs");
        check(reused.stages().get(3).name().contains("extraction"), "Conceptualization AFTER reuse");
        check(reused.stages().get(5).name().contains("Subject-predicate-object"), "SPO after reuse");
        check(!withReuse.seen.get(1).contains("CURATED_REUSE_UNIQUE_IRI"),
                "Reuse fragment must not influence CQ generation before conceptualization");
        check(withReuse.seen.get(2).contains("CURATED_REUSE_UNIQUE_IRI"),
                "Curated material is assessed at the reuse stage");
        check(withReuse.seen.get(2).contains("Which grant funds each project?"),
                "Reuse is assessed against the generated CQs");
        check(withReuse.seen.get(3).contains("REUSE_RELEVANT") && withReuse.seen.get(4).contains("REUSE_RELEVANT")
                && withReuse.seen.get(5).contains("REUSE_RELEVANT"), "The reuse plan guides every conceptualization stage");
        check(withReuse.seen.get(6).contains("REUSE_RELEVANT"), "The reuse plan reaches OWL serialization");
        for (String prompt : model.seen) check(!prompt.contains("REUSE PLAN"), "Without reuse material, prompts are unchanged");
        check(withReuse.seen.get(1).contains("EXAMPLE_ONLY"),
                "Few-shot examples inform generated CQs without supplying required CQs");
        check(reused.generatedCompetencyQuestions().equals(GENERATED),
                "Reuse must not replace generated CQs");
        check(NeonGptGenerator.turtleOnly("###start_turtle###\n:Test a owl:Class .\n###end_turtle###")
                .equals(":Test a owl:Class ."), "Turtle markers extraction");
        // No valid model-generated CQs -> fail clearly instead of silently proceeding.
        Model broken = new Model() {
            @Override public String complete(String system, String user) throws LlmException {
                if (user.startsWith("Produce 6-12")) return "No relevant content found.";
                return super.complete(system,user);
            }
        };
        boolean cqRejected = false;
        try { NeonGptGenerator.run(req,broken,null); }
        catch (IllegalStateException ex) { cqRejected=ex.getMessage().contains("CQ generation"); }
        check(cqRejected, "Malformed generated CQ step rejected before conceptualization");

        // v0.9.5 CQ checkpoint: the user sees the generated CQs before conceptualization.
        Model reviewModel = new Model();
        List<String> shown = new ArrayList<>();
        NeonGptGenerator.Result edited = NeonGptGenerator.run(req, reviewModel, null,
                new NeonGptGenerator.Options(g -> { shown.add(g); return g + "\n7. EDITED_BY_EXPERT Which lab hosts a project?"; }, null));
        check(shown.size() == 1 && shown.get(0).equals(GENERATED), "Reviewer must see the generated CQs");
        check(reviewModel.calls == 8, "The checkpoint makes no extra model call");
        check(edited.stages().size() == 9 && edited.cqsEditedByUser(), "Edited CQs are kept as their own stage");
        check(edited.stages().get(1).output().equals(GENERATED), "The model's CQs stay in the trace");
        check(edited.generatedCompetencyQuestions().contains("EDITED_BY_EXPERT"), "Edited CQs are reported");
        check(reviewModel.seen.get(2).contains("EDITED_BY_EXPERT"), "Conceptualization uses the edited CQs");
        check(!reviewModel.seen.get(0).contains("EDITED_BY_EXPERT"), "Requirements stage precedes the review");
        Model unchanged = new Model();
        NeonGptGenerator.Result same = NeonGptGenerator.run(req, unchanged, null, new NeonGptGenerator.Options(g -> g, null));
        check(same.stages().size() == 8 && !same.cqsEditedByUser(), "Accepting CQs as they are adds nothing");
        Model stopModel = new Model();
        boolean stopped = false;
        try { NeonGptGenerator.run(req, stopModel, null, new NeonGptGenerator.Options(g -> null, null)); }
        catch (NeonGptGenerator.StoppedAtReview e) { stopped = true; }
        check(stopped && stopModel.calls == 2, "Stopping at the checkpoint makes no further call");
        boolean badEdit = false;
        try { NeonGptGenerator.run(req, new Model(), null, new NeonGptGenerator.Options(g -> "no questions left", null)); }
        catch (IllegalStateException e) { badEdit = e.getMessage().contains("CQ"); }
        check(badEdit, "Edited CQs without questions are refused");

        // Resume: a failed run's finished stages are reused, only the rest is called.
        java.util.Map<String, String> saved = new java.util.LinkedHashMap<>();
        NeonGptGenerator.Progress collect = new NeonGptGenerator.Progress() {
            @Override public void onStep(int step, int total, String name) { }
            @Override public void onStageDone(int step, int total, String name, String output, boolean reused) {
                saved.put(name, output);
            }
        };
        Model failing = new Model() {
            @Override public String complete(String system, String user) throws LlmException {
                if (user.startsWith("NeOn-GPT conceptualization 3/3")) throw new IllegalStateException("provider down");
                return super.complete(system, user);
            }
        };
        boolean failed = false;
        try { NeonGptGenerator.run(req, failing, collect, new NeonGptGenerator.Options(g -> g + "\n7. RESUMED_EDIT Who funds it?", null)); }
        catch (NeonGptGenerator.StageFailure e) { failed = e.stage().contains("Subject-predicate-object"); }
        check(failed, "Stage failure names the failing stage");
        check(saved.size() == 5 && saved.containsKey(NeonGptGenerator.CQ_REVIEWED_STAGE),
                "Finished stages reported for saving, including reviewed CQs: " + saved.keySet());
        Model resumed = new Model();
        NeonGptGenerator.Result resumedResult = NeonGptGenerator.run(req, resumed, null,
                new NeonGptGenerator.Options(g -> { throw new AssertionError("Reviewed CQs must not be asked again"); }, saved));
        check(resumed.calls == 4, "Resume calls only the four remaining stages, made " + resumed.calls);
        check(resumed.seen.get(0).startsWith("NeOn-GPT conceptualization 3/3")
                && resumed.seen.get(0).contains("RESUMED_EDIT"), "Resumed stage gets the saved, reviewed CQs");
        check(resumedResult.stages().size() == 9 && resumedResult.cqsEditedByUser(), "Resumed trace is complete");
        check(reuseReq.fingerprint().equals(NeonGptGenerator.prepare(project, "http://example.org/proj#").fingerprint()),
                "Same inputs, same fingerprint");
        check(!reuseReq.fingerprint().equals(NeonGptGenerator.prepare(project, "http://example.org/other#").fingerprint()),
                "Different inputs, different fingerprint");
        List<String> traceNames = new ArrayList<>();
        for (NeonGptGenerator.StageRecord stage : reused.stages()) traceNames.add(stage.name());
        check(traceNames.equals(NeonGptGenerator.stageNames(true)), "Stage list matches the trace: " + traceNames);
        traceNames.clear();
        for (NeonGptGenerator.StageRecord stage : same.stages()) traceNames.add(stage.name());
        check(traceNames.equals(NeonGptGenerator.stageNames(false)), "Stage list without reuse matches the trace");
        System.out.println("NEON-GPT CQ CHECKPOINT + RESUME: passed");
        System.out.println("NEON-GPT CQ + REUSE STAGE SMOKE TEST PASSED");
    }
}
