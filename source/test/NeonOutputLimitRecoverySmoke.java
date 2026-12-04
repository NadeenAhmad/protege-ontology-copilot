import com.example.protege.copilot.analysis.NeonGptGenerator;
import com.example.protege.copilot.llm.LlmClient;
import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.llm.OutputLimitException;
import com.example.protege.copilot.model.CopilotProject;
import java.util.ArrayList;
import java.util.List;

/** No network/OWLAPI: verifies bounded, safe full-Turtle recovery after output cutoff. */
public final class NeonOutputLimitRecoverySmoke {
    private static final String TTL = "@prefix : <https://example.org/proj#> .\n"
            + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
            + ":ResearchProject a owl:Class .\n";

    static class Model implements LlmClient {
        int calls;
        int enrichmentCalls;
        int documentationCalls;
        int cutoffsForEnrichment;
        int cutoffsForDocumentation;
        boolean otherError;
        final List<String> prompts = new ArrayList<>();

        @Override public String complete(String sys, String user) throws LlmException {
            calls++;
            prompts.add(user);
            if (user.startsWith("Stage 1")) return "research requirements";
            if (user.startsWith("Produce 6-12")) return "1. Which projects have researchers?";
            if (user.startsWith("NeOn-GPT conceptualization 1/3")) return "Project Researcher hasResearcher";
            if (user.startsWith("NeOn-GPT conceptualization 2/3")) return "Project Researcher";
            if (user.startsWith("NeOn-GPT conceptualization 3/3")) return "Project hasResearcher Researcher";
            if (user.startsWith("Serialize")) return TTL;
            if (user.startsWith("Improve")) {
                enrichmentCalls++;
                if (otherError) throw new LlmException("HTTP 429 rate limited");
                if (enrichmentCalls <= cutoffsForEnrichment) {
                    throw new OutputLimitException("MAX_TOKENS partial payload rejected");
                }
                return TTL;
            }
            if (user.startsWith("Finalize")) {
                documentationCalls++;
                if (documentationCalls <= cutoffsForDocumentation) {
                    throw new OutputLimitException("MAX_TOKENS partial payload rejected");
                }
                return TTL;
            }
            throw new AssertionError("Unexpected prompt " + user);
        }

        @Override public String previewRequestBody(String a, String b) { return b; }
        @Override public String describeDestination() { return "offline mock"; }
    }

    static NeonGptGenerator.Request input() {
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("research");
        project.requirements().setDescription("Projects have researchers.");
        return NeonGptGenerator.prepare(project, "https://example.org/proj#");
    }

    static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        Model normal = new Model();
        NeonGptGenerator.Result baseline = NeonGptGenerator.run(input(), normal, null);
        check(normal.calls == 8 && baseline.recoveryNotes().isEmpty(),
                "Successful flow must remain exactly eight calls");

        Model recovered = new Model();
        recovered.cutoffsForEnrichment = 1;
        NeonGptGenerator.Result result = NeonGptGenerator.run(input(), recovered, null);
        check(recovered.calls == 9 && recovered.enrichmentCalls == 2,
                "One compact retry only at enrichment");
        check(recovered.prompts.get(7).contains("OUTPUT-LIMIT RECOVERY")
                && recovered.prompts.get(7).contains("EXISTING TURTLE:")
                && recovered.prompts.get(7).contains(TTL),
                "Retry receives original full ontology and compact constraints");
        check(result.stages().size() == 8
                && "Formal enrichment".equals(result.stages().get(6).name()),
                "Retry output must remain canonical full stage for integrity checks");
        check(result.recoveryNotes().size() == 1
                && result.auditMarkdown().contains("Output-limit recovery"),
                "User/audit trace must disclose retry");
        check(!result.auditMarkdown().contains("partial payload rejected"),
                "Rejected partial outputs must never enter audit as full stages");
        check(result.turtle().contains(":ResearchProject a owl:Class"),
                "Subsequent stage must only consume completed full Turtle");

        Model docs = new Model();
        docs.cutoffsForDocumentation = 1;
        NeonGptGenerator.Result completed = NeonGptGenerator.run(input(), docs, null);
        check(docs.calls == 9 && docs.documentationCalls == 2,
                "One compact retry only at documentation");
        check(completed.recoveryNotes().get(0).startsWith("Documentation"),
                "Retry provenance must name documentation stage");

        Model exhausted = new Model();
        exhausted.cutoffsForEnrichment = 2;
        try {
            NeonGptGenerator.run(input(), exhausted, null);
            throw new AssertionError("Failed twice, should stop safely");
        } catch (NeonGptGenerator.StageFailure e) {
            check(e.stage().equals("Formal enrichment")
                    && e.getMessage().contains("single compact retry"),
                    "Exhaustion must be explicit and stage-localized");
            check(exhausted.calls == 8 && exhausted.documentationCalls == 0,
                    "No downstream call after truncated output");
        }

        Model unrelated = new Model();
        unrelated.otherError = true;
        try {
            NeonGptGenerator.run(input(), unrelated, null);
            throw new AssertionError("Non-output-limit error should stop");
        } catch (NeonGptGenerator.StageFailure e) {
            check(e.getMessage().contains("429") && unrelated.calls == 7,
                    "Non-truncation error must not retry or be hidden");
        }
        System.out.println("NEON OUTPUT-LIMIT BOUNDED RECOVERY PASSED");
    }
}
