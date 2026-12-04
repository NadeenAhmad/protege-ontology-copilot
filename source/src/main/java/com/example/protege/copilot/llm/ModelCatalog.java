package com.example.protege.copilot.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Lists the models a provider actually offers.
 *
 * Without this the user has to know an exact tag, and a typo surfaces as an opaque
 * 404 at the moment they try to do real work. Both supported remote-capable
 * providers publish a list, so there is no reason to make anyone guess.
 *
 * Ollama (loopback) and OpenRouter (public catalogue) are asked without a credential.
 * Anthropic and Gemini list models only for a key, sent in a header over HTTPS.
 */
public final class ModelCatalog {

    private ModelCatalog() {
    }

    /** True when this provider can be asked what it offers. */
    public static boolean isSupported(LlmProvider provider) {
        return provider.modelsEndpoint() != null;
    }

    /**
     * Lists available model identifiers.
     *
     * @param settings the current settings; the Ollama host is taken from the
     *                 configured endpoint so a non-default port still works
     */
    public static List<String> list(LlmSettings settings) throws LlmException {
        return list(settings, null);
    }

    /** As above; {@code secrets} supplies the key for providers whose list needs one. */
    @SuppressWarnings("unchecked")
    public static List<String> list(LlmSettings settings, SecretStore secrets) throws LlmException {
        LlmProvider provider = settings.provider();
        String endpoint = provider.modelsEndpoint();
        if (endpoint == null) {
            throw new LlmException(provider.label() + " does not publish a model list.");
        }

        URI target = endpoint.startsWith("http")
                ? URI.create(endpoint)
                : deriveFromConfiguredHost(settings.endpoint(), endpoint);

        String refusal = Endpoints.validate(target.toString(), provider.modelListNeedsKey());
        if (refusal != null) {
            throw new LlmException(refusal);
        }

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .GET();
        if (provider.modelListNeedsKey()) {
            if (secrets == null) {
                throw new LlmException(provider.label() + " lists models only for an API key.");
            }
            try (SecretStore.Resolved key = secrets.resolve(provider.envVarName(), provider.keychainAccount())) {
                if (!key.isPresent()) {
                    throw new LlmException("Add a " + provider.label() + " API key first: its model "
                            + "list needs one.");
                }
                if (provider == LlmProvider.ANTHROPIC) {
                    builder.header("x-api-key", new String(key.secret()));
                    builder.header("anthropic-version", AnthropicClient.API_VERSION);
                } else if (provider == LlmProvider.OPENAI) {
                    builder.header("Authorization", "Bearer " + new String(key.secret()));
                } else {
                    builder.header("x-goog-api-key", new String(key.secret()));
                }
            }
        }
        HttpRequest request = builder.build();

        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new LlmException(provider == LlmProvider.OLLAMA
                    ? "Could not reach Ollama at " + target
                      + ". Is it running? Start it with `ollama serve`."
                    : "Could not reach " + provider.label() + " at " + target + ".", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Interrupted while listing models.", e);
        }
        if (response.statusCode() / 100 != 2) {
            throw new LlmException(provider.label() + " returned HTTP "
                    + response.statusCode() + " when listing models.");
        }

        Object parsed;
        try {
            parsed = Json.parse(response.body());
        } catch (IllegalArgumentException e) {
            throw new LlmException("Could not parse the model list from "
                    + provider.label() + ".", e);
        }

        // Ollama returns {"models":[{"name":…}]}; OpenRouter and Anthropic {"data":[{"id":…}]};
        // Gemini {"models":[{"name":"models/…","supportedGenerationMethods":[…]}]}.
        List<String> names = new ArrayList<>();
        if (provider == LlmProvider.GEMINI) {
            collectGemini(Json.dig(parsed, "models"), names);
        } else if (provider == LlmProvider.OPENAI) {
            // Only the chat models: the list also holds embeddings, speech, image and others.
            List<String> all = new ArrayList<>();
            collect(Json.dig(parsed, "data"), "id", all);
            for (String id : all) {
                String lower = id.toLowerCase(java.util.Locale.ROOT);
                if (lower.matches("(gpt-|o\\d|chatgpt-).*") && !lower.matches(
                        ".*(embedding|tts|whisper|dall-e|image|audio|realtime|transcribe|search|moderation|instruct).*")) {
                    names.add(id);
                }
            }
        } else {
            collect(Json.dig(parsed, "models"), "name", names);
            collect(Json.dig(parsed, "data"), "id", names);
        }

        if (names.isEmpty()) {
            throw new LlmException(provider == LlmProvider.OLLAMA
                    ? "Ollama is running but has no models pulled.\n\n"
                      + "Pull one first, for example:  ollama pull qwen2.5:14b"
                    : provider.label() + " returned an empty model list.");
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    @SuppressWarnings("unchecked")
    private static void collect(Object array, String field, List<String> into) {
        if (!(array instanceof List)) {
            return;
        }
        for (Object entry : (List<Object>) array) {
            if (entry instanceof Map) {
                String value = Json.digString(entry, field);
                if (value != null && !value.trim().isEmpty()) {
                    into.add(value.trim());
                }
            }
        }
    }

    /** Gemini models that can generate text, without the "models/" prefix. */
    @SuppressWarnings("unchecked")
    private static void collectGemini(Object array, List<String> into) {
        if (!(array instanceof List)) {
            return;
        }
        for (Object entry : (List<Object>) array) {
            Object methods = Json.dig(entry, "supportedGenerationMethods");
            String name = Json.digString(entry, "name");
            if (name != null && methods instanceof List && ((List<Object>) methods).contains("generateContent")) {
                into.add(name.startsWith("models/") ? name.substring("models/".length()) : name);
            }
        }
    }

    /** Rebuilds a same-host URL, so a custom Ollama port is respected. */
    private static URI deriveFromConfiguredHost(String configuredEndpoint, String path)
            throws LlmException {
        try {
            URI base = URI.create(configuredEndpoint);
            return new URI(base.getScheme(), null, base.getHost(), base.getPort(),
                    path, null, null);
        } catch (Exception e) {
            throw new LlmException("That endpoint is not a URL I can derive "
                    + path + " from.", e);
        }
    }
}
