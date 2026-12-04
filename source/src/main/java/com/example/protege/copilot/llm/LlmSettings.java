package com.example.protege.copilot.llm;

/**
 * Non-secret LLM configuration.
 *
 * Note what is absent: the API key. Keys live in {@link SecretStore} and are read
 * at the moment of the request, so a settings object can be freely logged, copied
 * or shown in a dialog without leaking anything.
 */
public final class LlmSettings {

    private LlmProvider provider = LlmProvider.OLLAMA;
    private String model = LlmProvider.OLLAMA.defaultModel();
    private String endpoint = LlmProvider.OLLAMA.defaultEndpoint();
    private double temperature = 0.2d;
    // Long, complete OWL/Turtle ontologies routinely exceed 2,000 output tokens.
    private int maxOutputTokens = 8192;
    // Generating a whole ontology on a local model routinely takes minutes, and slower hosted models
    // (Qwen3-235B via OpenRouter in the evaluation) can need more than 5 minutes for one NeOn-GPT stage. Was 300 until 0.9.19.
    private int timeoutSeconds = 600;
    // Off by default: no pop-up of the prompts. Settings can switch it on.
    private boolean confirmBeforeSending = false;

    public LlmProvider provider() {
        return provider;
    }

    /** Switching provider resets model and endpoint to that provider's defaults. */
    public void setProvider(LlmProvider provider) {
        if (provider == null || provider == this.provider) {
            return;
        }
        this.provider = provider;
        this.model = provider.defaultModel();
        this.endpoint = provider.defaultEndpoint();
        // Claude and Gemini think before answering, and those tokens count against the
        // output limit; a whole Turtle ontology then needs more room and more time.
        if (provider == LlmProvider.ANTHROPIC || provider == LlmProvider.GEMINI) {
            maxOutputTokens = Math.max(maxOutputTokens, 16000);
            timeoutSeconds = Math.max(timeoutSeconds, 600);
        }
    }

    public String model() {
        return model;
    }

    public void setModel(String model) {
        if (model != null && !model.trim().isEmpty()) {
            this.model = model.trim();
        }
    }

    public String endpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        if (endpoint != null && !endpoint.trim().isEmpty()) {
            this.endpoint = endpoint.trim();
        }
    }

    public double temperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = Math.max(0d, Math.min(2d, temperature));
    }

    public int maxOutputTokens() {
        return maxOutputTokens;
    }

    public void setMaxOutputTokens(int maxOutputTokens) {
        this.maxOutputTokens = Math.max(64, Math.min(32000, maxOutputTokens));
    }

    /** A copy with another output limit, for one call that needs more room (0.9.19). */
    public LlmSettings withMaxOutputTokens(int tokens) {
        LlmSettings copy = new LlmSettings();
        copy.provider = provider;
        copy.model = model;
        copy.endpoint = endpoint;
        copy.temperature = temperature;
        copy.timeoutSeconds = timeoutSeconds;
        copy.confirmBeforeSending = confirmBeforeSending;
        copy.setMaxOutputTokens(tokens);
        return copy;
    }

    public int timeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = Math.max(10, Math.min(1800, timeoutSeconds));
    }

    /** When true, the user sees the exact payload before it leaves the machine. */
    public boolean confirmBeforeSending() {
        return confirmBeforeSending;
    }

    public void setConfirmBeforeSending(boolean confirmBeforeSending) {
        this.confirmBeforeSending = confirmBeforeSending;
    }

    /** The small-model warning for these settings, or "" (see {@link #smallModelWarning(String, boolean)}). */
    public String smallModelWarning() {
        return smallModelWarning(model, runsLocally(provider, endpoint));
    }

    /**
     * Since 0.9.29: a model runs on this machine only with Ollama on a local address. A local address with a hosted
     * provider (OpenRouter, OpenAI, …) is a relay or proxy to a hosted model, which is not "small local".
     */
    public static boolean runsLocally(LlmProvider provider, String endpoint) {
        return provider == LlmProvider.OLLAMA && Endpoints.isLoopback(endpoint);
    }

    /** Ollama tags whose default (":latest") download is 8B parameters or fewer. */
    private static final java.util.Set<String> SMALL_BY_DEFAULT = new java.util.HashSet<>(java.util.Arrays.asList(
            "llama3.2", "llama3.1", "llama3", "llama2", "qwen2.5", "qwen2", "qwen3", "mistral",
            "gemma", "gemma3", "phi3", "phi3.5", "phi4-mini", "tinyllama", "smollm", "smollm2",
            "deepseek-r1", "granite3.1-dense", "granite3.3"));

    /**
     * A one-line warning when a local model is small (8B parameters or fewer), which testing
     * found unreliable in the chat: it may refer to things not in the ontology.
     * The size comes from the tag ("qwen2.5:7b", "phi3:3.8b"), else from words such as "mini" or
     * "tiny", else from Ollama's default size for an untagged family. Hosted models: never.
     */
    public static String smallModelWarning(String model, boolean local) {
        String name = model == null ? "" : model.trim().toLowerCase(java.util.Locale.ROOT);
        if (!local || name.isEmpty()) return "";
        java.util.regex.Matcher size = java.util.regex.Pattern
                .compile("(?<![a-z0-9.])(\\d+(?:\\.\\d+)?)b(?![a-z0-9])").matcher(name);
        boolean small;
        if (size.find()) {
            small = Double.parseDouble(size.group(1)) <= 8.0;
        } else {
            String family = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
            String tag = name.contains(":") ? name.substring(name.indexOf(':') + 1) : "latest";
            small = name.matches(".*(mini|tiny|small|smol).*")
                    || ("latest".equals(tag) && SMALL_BY_DEFAULT.contains(family));
        }
        return small ? "Small local model (" + model.trim() + "): it may refer to classes or properties "
                + "that are not in your ontology, or misread a request. Check each change in Change Preview, "
                + "or choose a larger model (14B or more) or a hosted one for better results." : "";
    }

    /** True when the endpoint points at this machine, so nothing crosses the network. */
    public boolean isLocalEndpoint() {
        return Endpoints.isLoopback(endpoint);
    }
}
