package com.example.protege.copilot.llm;

import java.net.http.HttpRequest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Chat completions against OpenAI's HTTP API. */
public final class OpenAiClient extends HttpLlmClient {

    private final SecretStore secrets;

    @Override
    protected HttpLlmClient copyWith(LlmSettings settings) {
        return new OpenAiClient(settings, secrets);
    }

    public OpenAiClient(LlmSettings settings, SecretStore secrets) {
        super(settings);
        this.secrets = secrets;
    }

    @Override
    protected void decorate(HttpRequest.Builder builder) throws LlmException {
        LlmProvider provider = settings.provider();
        try (SecretStore.Resolved key = secrets.resolve(provider.envVarName(), provider.keychainAccount())) {
            if (!key.isPresent()) {
                throw new LlmException(
                        "No OpenAI API key is configured. Set one in the Settings tab, or export "
                        + provider.envVarName() + " before launching Protégé.");
            }
            // The JDK's HttpRequest API takes header values as String, so a String
            // copy of the key is unavoidable at exactly this point. We build it as
            // late as possible, hand it straight to the builder, and never store,
            // log or intern it. The char[] copy is zeroed by the try-with-resources.
            char[] secret = key.secret();
            StringBuilder header = new StringBuilder(secret.length + 7).append("Bearer ").append(secret);
            builder.header("Authorization", header.toString());
            if (provider == LlmProvider.OPENROUTER) {
                // OpenRouter uses this to label the request in your dashboard. It is
                // the app name only - no URL, no identifying detail about you.
                builder.header("X-Title", "Protege Ontology Copilot");
            }
            // Best-effort wipe of our own StringBuilder buffer.
            header.setLength(0);
        }
    }

    /**
     * GPT-5 (and later) and the o-series reason before answering: they accept only the
     * default temperature, and OpenAI takes their limit as max_completion_tokens, with the
     * reasoning counted in it.
     */
    static boolean isReasoningModel(String model) {
        String id = model == null ? "" : model.trim().toLowerCase(java.util.Locale.ROOT);
        if (id.startsWith("openai/")) id = id.substring("openai/".length());
        return id.matches("o\\d.*") || id.matches("gpt-(?:[5-9]|\\d{2}).*");
    }

    @Override
    public String previewRequestBody(String systemPrompt, String userPrompt) {
        boolean reasoning = isReasoningModel(settings.model());
        StringBuilder body = new StringBuilder();
        body.append('{');
        body.append("\"model\":").append(Json.quote(settings.model())).append(',');
        if (!reasoning) {
            body.append("\"temperature\":").append(settings.temperature()).append(',');
        }
        // A reasoning model given less than this spends it all thinking and returns nothing.
        int limit = reasoning ? Math.max(settings.maxOutputTokens(), 16000) : settings.maxOutputTokens();
        body.append(reasoning && settings.provider() == LlmProvider.OPENAI
                ? "\"max_completion_tokens\":" : "\"max_tokens\":").append(limit).append(',');
        body.append("\"messages\":[");
        body.append("{\"role\":\"system\",\"content\":").append(Json.quote(systemPrompt)).append("},");
        body.append("{\"role\":\"user\",\"content\":").append(Json.quote(userPrompt)).append('}');
        body.append("]}");
        return body.toString();
    }

    @Override
    @SuppressWarnings("unchecked")
    protected String extractContent(Object parsed) throws LlmException {
        // A cut-off completion may look like valid Turtle until the final
        // unfinished triple. Do not forward it as a complete ontology or send
        // it to later NeOn-GPT stages. OpenRouter also supplies a native
        // finish reason for some upstream providers (including Gemini).
        String reason = Json.digString(parsed, "choices", 0, "finish_reason");
        String nativeReason = Json.digString(parsed, "choices", 0, "native_finish_reason");
        if (CompletionStatus.truncated(reason) || CompletionStatus.truncated(nativeReason)) {
            throw new OutputLimitException("The provider stopped generating because the output "
                    + "limit was reached (finish_reason="
                    + CompletionStatus.describe(reason, nativeReason) + "). "
                    + "The incomplete Turtle was rejected BEFORE parsing or forwarding "
                    + "to another NeOn-GPT stage. Increase Max output tokens in Model & Settings "
                    + "(8192 or more, subject to the model's limits), then rerun.");
        }
        if (CompletionStatus.blocked(reason) || CompletionStatus.blocked(nativeReason)) {
            throw new LlmException("The provider stopped without a complete answer "
                    + "(finish_reason=" + CompletionStatus.describe(reason, nativeReason)
                    + "). Nothing was applied. Inspect provider safety/status settings.");
        }
        String content = Json.digString(parsed, "choices", 0, "message", "content");
        if (content != null && !content.trim().isEmpty()) {
            return content;
        }
        // Surface the provider's own error message when there is one.
        String apiError = Json.digString(parsed, "error", "message");
        if (apiError != null) {
            throw new LlmException("OpenAI error: " + apiError);
        }
        Object root = parsed;
        if (root instanceof Map) {
            List<String> keys = Arrays.asList(((Map<String, Object>) root).keySet().toArray(new String[0]));
            throw new LlmException("Unexpected OpenAI response shape; top-level keys were " + keys);
        }
        throw new LlmException("Unexpected OpenAI response.");
    }
}
