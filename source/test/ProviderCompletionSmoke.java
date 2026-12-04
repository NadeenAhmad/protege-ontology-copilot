package com.example.protege.copilot.llm;

/** Deterministic tests: no HTTP requests and no API keys used. */
public final class ProviderCompletionSmoke {
    private static void expectCutoff(LlmClient client, String json, String label) throws Exception {
        boolean stopped = false;
        try {
            if (client instanceof OpenAiClient) ((OpenAiClient) client).extractContent(Json.parse(json));
            else ((OllamaClient) client).extractContent(Json.parse(json));
        } catch (LlmException e) {
            stopped = e instanceof OutputLimitException &&
                    (e.getMessage().contains("output") || e.getMessage().contains("num_predict")
                    || e.getMessage().contains("provider stopped"));
        }
        if (!stopped) throw new AssertionError("Failed to block truncated response: " + label);
    }
    public static void main(String[] args) throws Exception {
        LlmSettings settings = new LlmSettings();
        if (settings.maxOutputTokens() != 8192) throw new AssertionError("Wrong output budget default");
        OpenAiClient hosted = new OpenAiClient(settings, new SecretStore());
        OllamaClient local = new OllamaClient(settings);
        if (!hosted.previewRequestBody("s", "u").contains("\"max_tokens\":8192"))
            throw new AssertionError("Wrong hosted output token payload");
        if (!local.previewRequestBody("s", "u").contains("\"num_predict\":8192"))
            throw new AssertionError("Wrong local output token payload");
        String turtle = "@prefix : <https://example.org/demo#> .\n:A a <http://www.w3.org/2002/07/owl#Class> .";
        String accepted = hosted.extractContent(Json.parse("{\"choices\":[{\"finish_reason\":\"stop\","
                + "\"message\":{\"content\":" + Json.quote(turtle) + "}}]}"));
        if (!accepted.equals(turtle)) throw new AssertionError("Complete hosted Turtle not returned");
        expectCutoff(hosted, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"@prefix x: <\"}}]}", "hosted length");
        expectCutoff(hosted, "{\"choices\":[{\"finish_reason\":\"stop\",\"native_finish_reason\":\"MAX_TOKENS\",\"message\":{\"content\":\"@prefix x: <\"}}]}", "OpenRouter native MAX_TOKENS");
        expectCutoff(local, "{\"done_reason\":\"length\",\"message\":{\"content\":\"@prefix x: <\"}}", "Ollama length");
        if (!local.extractContent(Json.parse("{\"done_reason\":\"stop\",\"message\":{\"content\":\"ok\"}}")).equals("ok"))
            throw new AssertionError("Complete Ollama output not returned");
        try {
            hosted.extractContent(Json.parse("{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":\"ok\"}}]}"));
            throw new AssertionError("Blocked completion passed");
        } catch (LlmException expected) { /* expected */ }
        System.out.println("PROVIDER OUTPUT-CUTOFF DETECTION PASSED");
    }
}
