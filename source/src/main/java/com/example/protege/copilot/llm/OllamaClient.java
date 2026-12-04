package com.example.protege.copilot.llm;

import java.net.http.HttpRequest;

/**
 * Chat completions against a local Ollama server.
 *
 * No credential is involved: the server is on loopback, so there is nothing to
 * authenticate and nothing to intercept. This is the option to use when the domain
 * material must not leave the machine.
 */
public final class OllamaClient extends HttpLlmClient {

    @Override
    protected HttpLlmClient copyWith(LlmSettings settings) {
        return new OllamaClient(settings);
    }

    public OllamaClient(LlmSettings settings) {
        super(settings);
    }

    @Override
    protected void decorate(HttpRequest.Builder builder) {
        // Intentionally empty: no Authorization header for a local server.
    }

    @Override
    protected boolean carriesSecret() {
        return false;
    }

    @Override
    public String previewRequestBody(String systemPrompt, String userPrompt) {
        StringBuilder body = new StringBuilder();
        body.append('{');
        body.append("\"model\":").append(Json.quote(settings.model())).append(',');
        body.append("\"stream\":false,");
        body.append("\"options\":{")
            .append("\"temperature\":").append(settings.temperature()).append(',')
            .append("\"num_predict\":").append(settings.maxOutputTokens());
        int contextWindow = contextWindowFor(systemPrompt, userPrompt, settings.maxOutputTokens());
        if (contextWindow > 0) {
            body.append(",\"num_ctx\":").append(contextWindow);
        }
        body.append("},");
        body.append("\"messages\":[");
        body.append("{\"role\":\"system\",\"content\":").append(Json.quote(systemPrompt)).append("},");
        body.append("{\"role\":\"user\",\"content\":").append(Json.quote(userPrompt)).append('}');
        body.append("]}");
        return body.toString();
    }

    /** Ollama's smallest default context; prompts that fit it are left alone. */
    static final int DEFAULT_CONTEXT = 4096;
    static final int MAX_CONTEXT = 131072;

    /**
     * The num_ctx to request, or 0 to keep Ollama's default.
     *
     * Ollama does not reject an over-long prompt: it silently drops the beginning to
     * fit its context window. For Ontogenia the beginning is the procedure itself, so
     * a large request must ask for a window that holds the prompt plus the answer.
     * Estimated at ~3 characters per token, which over-counts prose but is about right
     * for the RDF/XML inside design patterns.
     */
    public static int contextWindowFor(String systemPrompt, String userPrompt, int maxOutputTokens) {
        long needed = (systemPrompt.length() + (long) userPrompt.length()) / 3
                + maxOutputTokens + 256;
        if (needed <= DEFAULT_CONTEXT) {
            return 0;
        }
        int window = DEFAULT_CONTEXT;
        while (window < needed && window < MAX_CONTEXT) {
            window *= 2;
        }
        if (needed > MAX_CONTEXT) {
            throw new IllegalArgumentException("Estimated prompt plus response exceeds the "
                    + "maximum Ollama context size (" + MAX_CONTEXT + " tokens). "
                    + "Shorten the input or use a model with larger context support.");
        }
        return window;
    }

    @Override
    protected String extractContent(Object parsed) throws LlmException {
        String doneReason = Json.digString(parsed, "done_reason");
        if (CompletionStatus.truncated(doneReason)) {
            throw new OutputLimitException("Ollama stopped because its num_predict output budget "
                    + "was reached (done_reason=" + doneReason + "). "
                    + "The incomplete result will not be forwarded. Increase Max output "
                    + "tokens in Model & Settings or use a model with adequate output capacity.");
        }
        String content = Json.digString(parsed, "message", "content");
        if (content != null && !content.trim().isEmpty()) {
            return content;
        }
        // /api/generate shape, in case the user points at that endpoint instead.
        String legacy = Json.digString(parsed, "response");
        if (legacy != null && !legacy.trim().isEmpty()) {
            return legacy;
        }
        String error = Json.digString(parsed, "error");
        if (error != null) {
            if (error.toLowerCase().contains("not found")) {
                // The commonest failure by far: the tag is close but not exact
                // (llama3.2 vs llama3.2:3b). Point at the fix that needs no typing.
                throw new LlmException("Ollama has no model called \"" + settings.model()
                        + "\".\n\nClick \"Detect available models\" on the Settings tab to pick "
                        + "one you already have, or pull it first:\n"
                        + "    ollama pull " + settings.model());
            }
            throw new LlmException("Ollama error: " + error);
        }
        throw new LlmException("Unexpected Ollama response.");
    }
}
