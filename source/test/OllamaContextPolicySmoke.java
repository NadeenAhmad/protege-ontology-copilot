import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.llm.OllamaClient;

/** Regression tests for preserving both Ontogenia context safety and NeOn defaults. */
public final class OllamaContextPolicySmoke {
    private static int checks;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] ignored) {
        LlmSettings defaults = new LlmSettings();
        check(defaults.maxOutputTokens() == 8192, "NeOn's 8192 token default must stay intact");
        check(OllamaClient.contextWindowFor("s", "u", 8192) == 16384,
                "a tiny request plus 8192 potential response tokens needs 16384 context");
        check(new OllamaClient(defaults).previewRequestBody("s", "u")
                .contains("\"num_ctx\":16384"), "request must reserve context");
        check(new OllamaClient(defaults).previewRequestBody("s", "u")
                .contains("\"num_predict\":8192"), "NeOn max output budget must remain unchanged");
        LlmSettings compact = new LlmSettings();
        compact.setMaxOutputTokens(2000);
        check(OllamaClient.contextWindowFor("s", "u", 2000) == 0,
                "a small request with small output should use Ollama's defaults");
        check(!new OllamaClient(compact).previewRequestBody("s", "u").contains("num_ctx"),
                "small 2000-token request must not set num_ctx");
        check(OllamaClient.contextWindowFor("s", "u", 4096) == 8192,
                "context window increases when response cannot fit in 4096");
        check(OllamaClient.contextWindowFor("s", "u", 32000) == 32768,
                "respect user-selected output budget at the upper limit");
        String large = "x".repeat(10000);
        check(OllamaClient.contextWindowFor("sys", large, 4096) == 8192,
                "large Ontogenia input must reserve additional space");
        boolean rejected = false;
        try {
            OllamaClient.contextWindowFor("s", "x".repeat(400000), 8192);
        } catch (IllegalArgumentException expected) {
            rejected = expected.getMessage().contains("maximum Ollama context");
        }
        check(rejected, "overlong requests must fail instead of silently clipping instructions");
        System.out.println("OLLAMA CONTEXT POLICY REGRESSION PASSED (" + checks + " assertions)");
    }
}
