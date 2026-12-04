import com.example.protege.copilot.analysis.*;
import com.example.protege.copilot.llm.*;
import com.example.protege.copilot.model.*;
import java.util.List;

/** Real end-to-end request against the local Ollama server. */
public class LiveTest {
    public static void main(String[] args) throws Exception {
        String model = args.length > 0 ? args[0] : "llama3.2:3b";

        LlmSettings settings = new LlmSettings();
        settings.setProvider(LlmProvider.OLLAMA);
        settings.setModel(model);
        settings.setTimeoutSeconds(180);
        OllamaClient client = new OllamaClient(settings);

        System.out.println("destination: " + client.describeDestination());

        System.out.println("\n--- 1. connectivity ---");
        String pong = client.complete("You are a connectivity check. Reply with exactly: OK",
                                      "Reply with exactly: OK");
        System.out.println("reply: " + pong.trim());

        System.out.println("\n--- 2. CQ classification (real model, real parsing) ---");
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("artisan bread baking");
        project.requirements().setTitle("Bakery KG");
        project.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS, "cqs.txt",
                "Which loaves contain rye flour?\n"
                + "Is every sourdough loaf a kind of leavened bread?\n"
                + "What information should the ontology cover about fermentation?\n"
                + "How many hours does the bulk ferment take?"));
        project.syncCompetencyQuestionsFromInputs();
        List<CompetencyQuestion> questions = project.competencyQuestions();

        String raw = client.complete(
                LlmAnalyst.classificationSystemPrompt(),
                LlmAnalyst.classificationUserPrompt(project, questions));
        int applied = LlmAnalyst.applyClassification(raw, questions, model);
        System.out.println("classified " + applied + " of " + questions.size());
        for (CompetencyQuestion q : questions) {
            System.out.printf("  [%s / %s]%s %s%n",
                    q.inference().label(), q.role().label(),
                    q.isLowConfidence() ? " (low)" : "", q.text());
        }

        System.out.println("\n--- 3. extraction (real model, real parsing) ---");
        project.addInput(new InputArtifact(InputType.DOMAIN_DOCUMENT, "notes.txt",
                "A sourdough starter contains flour and water and must be fed daily. "
                + "The baker shapes the dough after the bulk ferment. "
                + "Every loaf must prove for at least four hours before baking."));
        String rawExtraction = client.complete(
                LlmAnalyst.extractionSystemPrompt(),
                LlmAnalyst.extractionUserPrompt(project));
        LlmAnalyst.applyExtraction(rawExtraction, project.extraction(), model);
        ExtractionResult r = project.extraction();
        System.out.println("concepts: " + r.concepts().size()
                + ", relationships: " + r.relationships().size()
                + ", notes: " + r.domainNotes().size());
        r.concepts().stream().limit(8).forEach(c -> System.out.println("  concept: " + c.label()));
        r.relationships().stream().limit(6).forEach(x -> System.out.println("  rel: " + x.render()));

        System.out.println("\n--- 4. endpoint guard actually blocks a remote http leak ---");
        LlmSettings bad = new LlmSettings();
        bad.setProvider(LlmProvider.OPENAI);
        bad.setEndpoint("http://not-https.example.com/v1/chat/completions");
        try {
            new OpenAiClient(bad, new SecretStore()).complete("s", "u");
            System.out.println("  UNEXPECTED: the request was allowed");
        } catch (LlmException e) {
            System.out.println("  blocked as expected: " + e.getMessage());
        }

        System.out.println("\nLIVE TEST DONE");
    }
}
