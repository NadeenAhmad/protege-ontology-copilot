import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.MethodRecommender;
import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProjectRequirements;

/** Dependency-free integration checks for methodology availability and inputs. */
public final class IntegratedMethodSmoke {
    private static int checks;
    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError(msg);
    }
    public static void main(String[] ignored) {
        check(Methodology.DIRECT_NL_OWL.executable(), "Direct NL->OWL must be executable");
        check(Methodology.NEON_GPT.executable(), "NeOn-GPT must be executable");
        check(Methodology.ONTOGENIA.executable(), "Ontogenia must be executable");
        check(Methodology.RIGOR.executable() && Methodology.RIGOR.name().equals("RIGOR-Lite"), "RIGOR-Lite is executable (v0.9.7)");
        check(!Methodology.ONTOEXTEND.executable(), "OntoExtend must remain planned");
        check(Methodology.findByName("NeOn-GPT") == Methodology.NEON_GPT,
                "NeOn lookup must resolve to runnable method");
        check(Methodology.findByName("Ontogenia") == Methodology.ONTOGENIA,
                "Ontogenia lookup must resolve to runnable method");
        check(Methodology.NEON_GPT.workflowSteps().size() == 4,
                "NeOn must retain its 4-step workflow");
        check(Methodology.ONTOGENIA.workflowSteps().size() == 4,
                "Ontogenia must retain its 4-step workflow");
        check(!Methodology.NEON_GPT.optionalInputs().contains(Methodology.Signal.COMPETENCY_QUESTIONS),
                "NeOn must generate its own CQs");
        check(Methodology.ONTOGENIA.requirementGroups().stream().anyMatch(
                group -> group.contains(Methodology.Signal.DESIGN_PATTERNS)),
                "Ontogenia must require design patterns");

        CopilotProject brief = new CopilotProject();
        brief.requirements().setDomain("research projects");
        brief.requirements().setDescription("Projects are funded by grants");
        check(Methodology.NEON_GPT.name().equals(
                MethodRecommender.recommendedMethodName(brief)),
                "v0.9.11: a domain-only brief recommends NeOn-GPT");
        check(MethodRecommender.recommend(brief).contains("**Other methods you can run now:** **Direct NL→OWL** (a quick one-call draft)"),
                "Direct NL→OWL is offered as the quick alternative");

        CopilotProject ontogenia = new CopilotProject();
        ontogenia.addInput(new InputArtifact(InputType.USER_STORIES,
                "scenario", "As a researcher, I study project funding."));
        ontogenia.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS,
                "CQs", "Which grant funds a project?"));
        ontogenia.addInput(new InputArtifact(InputType.DESIGN_PATTERNS,
                "pattern.owl", "<rdf:RDF><owl:Class rdf:about=\"http://example.org/Pattern\"/></rdf:RDF>"));
        check(ontogenia.hasInputOfType(InputType.DESIGN_PATTERNS),
                "Ontogenia patterns should be represented as their own input kind");
        check(Methodology.ONTOGENIA.name().equals(
                MethodRecommender.recommendedMethodName(ontogenia)),
                "Story + CQs + patterns should recommend executable Ontogenia");
        check(MethodRecommender.recommend(ontogenia).contains("Available in this build"),
                "Ontogenia must be described as available, not planned");
        CopilotProject neon = new CopilotProject();
        neon.requirements().setDomain("marine biology");
        neon.requirements().setMethodology(ProjectRequirements.Methodology.NEON);
        String neonReport = MethodRecommender.recommend(neon);
        check(Methodology.NEON_GPT.name().equals(MethodRecommender.recommendedMethodName(neon)),
                "Choosing NeOn must recommend executable NeOn-GPT");
        check(neonReport.contains("# Recommended now: NeOn-GPT"),
                "Recommendation heading must name NeOn-GPT, not a planned method");
        check(neonReport.contains("**Available in this build.**"),
                "NeOn-GPT is integrated and must not be labelled planned");
        check(neonReport.contains("you chose the NeOn methodology, which it follows"),
                "NeOn methodology preference must appear in the recommendation");
        // Reusing an existing ontology must surface BOTH reuse-capable methods.
        CopilotProject reusePreferred = new CopilotProject();
        reusePreferred.requirements().setDomain("university teaching");
        reusePreferred.requirements().setReusePolicy(
                ProjectRequirements.ReusePolicy.REUSE_PREFERRED);
        String reuseWithoutFile = MethodRecommender.recommend(reusePreferred);
        check(Methodology.NEON_GPT.name().equals(
                MethodRecommender.recommendedMethodName(reusePreferred)),
                "Reuse preference should favour runnable NeOn-GPT over the general baseline");
        check(reuseWithoutFile.contains("## Methods supporting ontology reuse")
                && reuseWithoutFile.contains("NeOn-GPT — available now")
                && !reuseWithoutFile.contains("OntoExtend"),
                "v0.9.11: the reuse report presents NeOn-GPT; OntoExtend is out for now");
        check(reuseWithoutFile.contains("Without one, the reuse stage is skipped"),
                "A reuse preference alone must not imply actual ontology reuse");
        check(reuseWithoutFile.contains("your reuse policy favours reusing existing ontologies"),
                "NeOn-GPT should receive the same reuse preference as OntoExtend");

        reusePreferred.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT,
                "course.ttl", "@prefix : <https://example.org/> . :Course a <http://www.w3.org/2002/07/owl#Class> ."));
        String reuseWithFile = MethodRecommender.recommend(reusePreferred);
        check(Methodology.NEON_GPT.name().equals(
                MethodRecommender.recommendedMethodName(reusePreferred)),
                "Curated ontology reuse should select executable NeOn-GPT");
        check(reuseWithFile.contains("Your current inputs:** NeOn-GPT can use the supplied ontology"),
                "Report should describe NeOn-GPT's actual reuse stage when given a fragment");
        check(!reuseWithFile.contains("OntoExtend"),
                "v0.9.11: OntoExtend is not recommended, compared or profiled while it cannot run");

        // Since 0.9.33 there is no "must align": ontologies to reuse is a tick in step 1.
        CopilotProject ticked = new CopilotProject();
        ticked.requirements().setDomain("university teaching");
        ticked.requirements().setHave(java.util.Collections.singleton(InputType.ONTOLOGY_FRAGMENT));
        check(Methodology.NEON_GPT.name().equals(MethodRecommender.recommendedMethodName(ticked)),
                "Ticked ontologies to reuse recommend NeOn-GPT before any is added");
        check(ticked.requirements().reusePolicy() == ProjectRequirements.ReusePolicy.REUSE_PREFERRED
                        && ticked.requirements().toPromptBlock().contains("Reuse policy: Reuse existing ontologies where possible"),
                "The tick gives the model the same reuse line as before");

        CopilotProject fragmentWithoutBrief = new CopilotProject();
        fragmentWithoutBrief.requirements().setReusePolicy(
                ProjectRequirements.ReusePolicy.REUSE_PREFERRED);
        fragmentWithoutBrief.addInput(new InputArtifact(InputType.ONTOLOGY_FRAGMENT,
                "course.ttl", "existing course ontology"));
        // Reuse points to NeOn-GPT; it is pre-selected, but the
        // report says the domain is still missing and NeOn-GPT itself refuses to start.
        check(Methodology.NEON_GPT.name().equals(
                        MethodRecommender.recommendedMethodName(fragmentWithoutBrief))
                && MethodRecommender.recommend(fragmentWithoutBrief).contains(
                        "Still to add before running:** domain info"),
                "NeOn-GPT still requires domain information when supplied only an ontology");
        check(MethodRecommender.recommend(fragmentWithoutBrief).contains(
                "To run NeOn-GPT:** add a domain"),
                "Reuse report must explain missing domain information");

        check(Methodology.RIGOR.optionalInputs().contains(Methodology.Signal.DOMAIN_DOCUMENT)
                && !Methodology.RIGOR.optionalInputs().contains(Methodology.Signal.COMPETENCY_QUESTIONS),
                "RIGOR uses schema/document context, not competency questions");
        check(new LlmSettings().maxOutputTokens() == 8192,
                "NeOn output budget must be preserved");
        System.out.println("INTEGRATED METHOD SMOKE TEST PASSED (" + checks + " assertions)");
    }
}
