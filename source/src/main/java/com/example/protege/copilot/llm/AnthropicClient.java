package com.example.protege.copilot.llm;

import java.net.http.HttpRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Claude through Anthropic's Messages API ({@code POST /v1/messages}).
 *
 * <p>Called over plain HTTPS like the other providers: the plugin is an OSGi bundle with
 * a hand-written manifest, and every provider shares this module's key handling,
 * endpoint checks and redaction.</p>
 *
 * <ul>
 *   <li>The system prompt is marked for prompt caching: Ontogenia sends the same long
 *       procedure and patterns with every competency question.</li>
 *   <li>No temperature is sent: current Claude models reject sampling parameters.</li>
 *   <li>On models that support it, a safety decline is re-run server-side on the model
 *       Anthropic recommends for that category ({@code fallbacks: "default"}).</li>
 * </ul>
 */
public final class AnthropicClient extends HttpLlmClient {

    static final String API_VERSION = "2023-06-01";
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final SecretStore secrets;

    @Override
    protected HttpLlmClient copyWith(LlmSettings settings) {
        return new AnthropicClient(settings, secrets);
    }

    public AnthropicClient(LlmSettings settings, SecretStore secrets) {
        super(settings);
        this.secrets = secrets;
    }

    /** Server-side fallback exists for the Opus 5, Fable 5 and Sonnet 5.5 lines only. */
    static boolean supportsFallback(String model) {
        String id = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        return id.startsWith("claude-opus-5") || id.startsWith("claude-fable-5")
                || id.startsWith("claude-sonnet-5-5");
    }

    @Override
    protected void decorate(HttpRequest.Builder builder) throws LlmException {
        LlmProvider provider = settings.provider();
        try (SecretStore.Resolved key = secrets.resolve(provider.envVarName(), provider.keychainAccount())) {
            if (!key.isPresent()) {
                throw new LlmException("No Anthropic API key is configured. Set one in the Settings "
                        + "tab, or export " + provider.envVarName() + " before launching Protégé.");
            }
            // As in OpenAiClient: the header needs a String, built as late as possible
            // and never stored or logged; the char[] copy is zeroed on close.
            builder.header("x-api-key", new String(key.secret()));
        }
        builder.header("anthropic-version", API_VERSION);
        if (supportsFallback(settings.model())) {
            builder.header("anthropic-beta", FALLBACK_BETA);
        }
    }

    @Override
    public String previewRequestBody(String systemPrompt, String userPrompt) {
        StringBuilder body = new StringBuilder();
        body.append('{');
        body.append("\"model\":").append(Json.quote(settings.model())).append(',');
        body.append("\"max_tokens\":").append(settings.maxOutputTokens()).append(',');
        body.append("\"system\":[{\"type\":\"text\",\"text\":").append(Json.quote(systemPrompt))
                .append(",\"cache_control\":{\"type\":\"ephemeral\"}}],");
        body.append("\"messages\":[{\"role\":\"user\",\"content\":").append(Json.quote(userPrompt)).append("}]");
        if (supportsFallback(settings.model())) {
            body.append(",\"fallbacks\":\"default\"");
        }
        body.append('}');
        return body.toString();
    }

    @Override
    @SuppressWarnings("unchecked")
    protected String extractContent(Object parsed) throws LlmException {
        String apiError = Json.digString(parsed, "error", "message");
        if (apiError != null) {
            throw new LlmException("Anthropic error: " + apiError);
        }
        // Check why it stopped before reading the content.
        String stop = Json.digString(parsed, "stop_reason");
        if ("refusal".equals(stop)) {
            String category = Json.digString(parsed, "stop_details", "category");
            throw new LlmException("Claude declined this request"
                    + (category == null ? "" : " (category: " + category + ")")
                    + ". Nothing was applied. Rephrase the request or choose another model in Model & Settings.");
        }
        if ("max_tokens".equals(stop)) {
            throw new OutputLimitException("Claude stopped because the output limit was reached "
                    + "(stop_reason=max_tokens). The incomplete answer was rejected before parsing. "
                    + "Increase Max output tokens in Model & Settings (Claude's thinking counts towards it), "
                    + "then rerun.");
        }
        StringBuilder text = new StringBuilder();
        Object content = Json.dig(parsed, "content");
        if (content instanceof List) {
            for (Object block : (List<Object>) content) {
                if (block instanceof Map && "text".equals(Json.digString(block, "type"))) {
                    String part = Json.digString(block, "text");
                    if (part != null) text.append(part);
                }
            }
        }
        if (text.toString().trim().isEmpty()) {
            throw new LlmException("Claude returned no text (stop_reason=" + stop + ").");
        }
        return text.toString();
    }
}
