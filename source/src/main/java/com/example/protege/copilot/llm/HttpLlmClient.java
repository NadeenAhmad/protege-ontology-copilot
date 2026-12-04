package com.example.protege.copilot.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Shared HTTP plumbing for the provider clients.
 *
 * Two deliberate choices here:
 * <ul>
 *   <li>Redirects are <b>never</b> followed. A 3xx from a provider could otherwise
 *       hand our Authorization header to a host we never agreed to talk to.</li>
 *   <li>Every endpoint is re-validated at send time, not just when it was typed,
 *       so a settings change cannot sneak a key onto a plaintext connection.</li>
 * </ul>
 */
abstract class HttpLlmClient implements LlmClient {

    protected final LlmSettings settings;

    protected HttpLlmClient(LlmSettings settings) {
        this.settings = settings;
    }

    /** A client for the same provider with these settings. */
    protected abstract HttpLlmClient copyWith(LlmSettings settings);

    @Override
    public LlmClient withLargerOutputBudget() {
        return copyWith(settings.withMaxOutputTokens(Math.min(32000, settings.maxOutputTokens() * 2)));
    }

    /** Adds provider-specific headers, e.g. Authorization. */
    protected abstract void decorate(HttpRequest.Builder builder) throws LlmException;

    /** Pulls the assistant text out of a parsed provider response. */
    protected abstract String extractContent(Object parsedResponse) throws LlmException;

    /** The URL to POST to; Gemini puts the model in the path. */
    protected String requestUri() throws LlmException {
        return settings.endpoint();
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) throws LlmException {
        String endpoint = requestUri();
        String refusal = Endpoints.validate(endpoint, carriesSecret());
        if (refusal != null) {
            throw new LlmException(refusal);
        }

        String body = previewRequestBody(systemPrompt, userPrompt);

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(30, settings.timeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(settings.timeoutSeconds()))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));

        decorate(builder);

        HttpResponse<String> response;
        try {
            response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new LlmException(friendlyTransportError(e), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("The request was interrupted.", e);
        }

        int status = response.statusCode();
        if (status / 100 == 3) {
            throw new LlmException("The endpoint redirected (HTTP " + status + "). "
                    + "Refusing to follow it, because that could forward your credentials "
                    + "to a different host. Check the endpoint URL.");
        }
        if (status / 100 != 2) {
            throw new LlmException("Provider returned HTTP " + status + ": "
                    + Redaction.scrub(truncate(response.body(), 600)));
        }

        Object parsed;
        try {
            parsed = Json.parse(response.body());
        } catch (IllegalArgumentException e) {
            throw new LlmException("Could not parse the provider response as JSON: "
                    + Redaction.scrub(truncate(response.body(), 300)), e);
        }
        return extractContent(parsed);
    }

    /** Whether this client attaches a credential, which tightens endpoint validation. */
    protected boolean carriesSecret() {
        return settings.provider().requiresApiKey();
    }

    @Override
    public String describeDestination() {
        String endpoint = settings.endpoint();
        String locality = Endpoints.isLoopback(endpoint)
                ? "this machine (nothing leaves your computer)"
                : "a remote server";
        return settings.provider().label() + " · model " + settings.model()
                + " · " + endpoint + " · " + locality;
    }

    private String friendlyTransportError(IOException e) {
        String message = String.valueOf(e.getMessage());

        // A timeout means we reached the server and it was still thinking. Saying
        // "is it running?" there sends the user to debug the wrong thing entirely.
        if (e instanceof java.net.http.HttpTimeoutException) {
            return "The model did not finish within " + settings.timeoutSeconds()
                    + " seconds.\n\n"
                    + (settings.isLocalEndpoint()
                       ? "A local model generating a long answer can easily exceed this, "
                         + "especially the first call while the model loads into memory.\n\n"
                         + "Raise \"Timeout (seconds)\" on the Settings tab, or pick a smaller "
                         + "model."
                       : "Raise \"Timeout (seconds)\" on the Settings tab, or reduce how much "
                         + "material you are sending.");
        }
        if (settings.isLocalEndpoint()) {
            return "Could not reach the local model server at " + settings.endpoint()
                    + ". Is Ollama running? Start it with `ollama serve`. (" + message + ")";
        }
        return "Network error talking to " + settings.provider().label() + ": " + message;
    }

    protected static String truncate(String text, int limit) {
        if (text == null) {
            return "";
        }
        return text.length() <= limit ? text : text.substring(0, limit) + "…";
    }
}
