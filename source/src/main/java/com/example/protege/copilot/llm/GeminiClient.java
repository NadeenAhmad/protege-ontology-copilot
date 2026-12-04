package com.example.protege.copilot.llm;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Gemini through Google's Generative Language API ({@code models/{model}:generateContent}). */
public final class GeminiClient extends HttpLlmClient {

    private final SecretStore secrets;

    @Override
    protected HttpLlmClient copyWith(LlmSettings settings) {
        return new GeminiClient(settings, secrets);
    }

    public GeminiClient(LlmSettings settings, SecretStore secrets) {
        super(settings);
        this.secrets = secrets;
    }

    /** The model sits in the path; the model list returns names as "models/…". */
    @Override
    protected String requestUri() throws LlmException {
        String model = settings.model() == null ? "" : settings.model().trim();
        if (model.startsWith("models/")) {
            model = model.substring("models/".length());
        }
        if (model.isEmpty()) {
            throw new LlmException("Choose a Gemini model in Model & Settings first.");
        }
        return settings.endpoint().replace("{model}", URLEncoder.encode(model, StandardCharsets.UTF_8));
    }

    @Override
    protected void decorate(HttpRequest.Builder builder) throws LlmException {
        LlmProvider provider = settings.provider();
        try (SecretStore.Resolved key = secrets.resolve(provider.envVarName(), provider.keychainAccount())) {
            if (!key.isPresent()) {
                throw new LlmException("No Gemini API key is configured. Set one in the Settings tab, "
                        + "or export " + provider.envVarName() + " before launching Protégé.");
            }
            // A header, never a ?key= query parameter: URLs end up in logs and error text.
            builder.header("x-goog-api-key", new String(key.secret()));
        }
    }

    @Override
    public String previewRequestBody(String systemPrompt, String userPrompt) {
        StringBuilder body = new StringBuilder();
        body.append('{');
        body.append("\"systemInstruction\":{\"parts\":[{\"text\":").append(Json.quote(systemPrompt)).append("}]},");
        body.append("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":").append(Json.quote(userPrompt))
                .append("}]}],");
        body.append("\"generationConfig\":{\"temperature\":").append(settings.temperature())
                .append(",\"maxOutputTokens\":").append(settings.maxOutputTokens()).append('}');
        body.append('}');
        return body.toString();
    }

    @Override
    @SuppressWarnings("unchecked")
    protected String extractContent(Object parsed) throws LlmException {
        String apiError = Json.digString(parsed, "error", "message");
        if (apiError != null) {
            throw new LlmException("Gemini error: " + apiError);
        }
        String blocked = Json.digString(parsed, "promptFeedback", "blockReason");
        if (blocked != null) {
            throw new LlmException("Gemini blocked the request (" + blocked + "). Nothing was applied.");
        }
        String finish = Json.digString(parsed, "candidates", 0, "finishReason");
        if ("MAX_TOKENS".equals(finish)) {
            throw new OutputLimitException("Gemini stopped because the output limit was reached "
                    + "(finishReason=MAX_TOKENS). The incomplete answer was rejected before parsing. "
                    + "Increase Max output tokens in Model & Settings, then rerun.");
        }
        if (finish != null && !"STOP".equals(finish)) {
            throw new LlmException("Gemini stopped without a complete answer (finishReason=" + finish
                    + "). Nothing was applied.");
        }
        StringBuilder text = new StringBuilder();
        Object parts = Json.dig(parsed, "candidates", 0, "content", "parts");
        if (parts instanceof List) {
            for (Object part : (List<Object>) parts) {
                // Thought summaries (if a model returns them) are not the answer.
                if (part instanceof Map && !Boolean.TRUE.equals(((Map<String, Object>) part).get("thought"))) {
                    String value = Json.digString(part, "text");
                    if (value != null) text.append(value);
                }
            }
        }
        if (text.toString().trim().isEmpty()) {
            throw new LlmException("Gemini returned no text (finishReason=" + finish + ").");
        }
        return text.toString();
    }
}
