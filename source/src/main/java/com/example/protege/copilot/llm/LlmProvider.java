package com.example.protege.copilot.llm;

/**
 * The supported back ends: paid hosted APIs (OpenAI, OpenRouter, Anthropic's Claude,
 * Google's Gemini), and a local model for users who do not want to pay or cannot send
 * their domain material off the machine.
 */
public enum LlmProvider {

    OPENAI(
            "OpenAI",
            "https://api.openai.com/v1/chat/completions",
            "gpt-4o",
            "OPENAI_API_KEY",
            "openai",
            true),

    OPENROUTER(
            "OpenRouter",
            "https://openrouter.ai/api/v1/chat/completions",
            // Since 0.9.31 (user's choice) GPT-5.6 Luna, also the first-start default (0.9.30: Gemini 3.7 Flash;
            // before: openai/gpt-4o).
            "openai/gpt-5.6-luna",
            "OPENROUTER_API_KEY",
            "openrouter",
            true),

    ANTHROPIC(
            "Anthropic (Claude)",
            "https://api.anthropic.com/v1/messages",
            "claude-opus-5-5",
            "ANTHROPIC_API_KEY",
            "anthropic",
            true),

    /** {model} in the endpoint is replaced with the configured model at send time. */
    GEMINI(
            "Google Gemini",
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
            "gemini-2.5-flash",
            "GEMINI_API_KEY",
            "gemini",
            true),

    OLLAMA(
            "Ollama (local)",
            "http://127.0.0.1:11434/api/chat",
            "qwen2.5:14b",
            null,
            null,
            false);

    private final String label;
    private final String defaultEndpoint;
    private final String defaultModel;
    private final String envVarName;
    private final String keychainAccount;
    private final boolean requiresApiKey;

    LlmProvider(String label, String defaultEndpoint, String defaultModel,
                String envVarName, String keychainAccount, boolean requiresApiKey) {
        this.label = label;
        this.defaultEndpoint = defaultEndpoint;
        this.defaultModel = defaultModel;
        this.envVarName = envVarName;
        this.keychainAccount = keychainAccount;
        this.requiresApiKey = requiresApiKey;
    }

    public String label() {
        return label;
    }

    public String defaultEndpoint() {
        return defaultEndpoint;
    }

    public String defaultModel() {
        return defaultModel;
    }

    /** Environment variable consulted first, or null if the provider needs no key. */
    public String envVarName() {
        return envVarName;
    }

    /** Keychain account name under the plugin's service, or null. */
    public String keychainAccount() {
        return keychainAccount;
    }

    public boolean requiresApiKey() {
        return requiresApiKey;
    }

    /**
     * True when this provider speaks the OpenAI chat-completions dialect, so the
     * same client can serve it. OpenRouter is deliberately API-compatible.
     */
    public boolean isOpenAiCompatible() {
        return this == OPENAI || this == OPENROUTER;
    }

    /** Endpoint that lists the models available to this provider, or null. */
    public String modelsEndpoint() {
        switch (this) {
            case OPENAI:     return "https://api.openai.com/v1/models";
            case OLLAMA:     return "/api/tags";
            case OPENROUTER: return "https://openrouter.ai/api/v1/models";
            case ANTHROPIC:  return "https://api.anthropic.com/v1/models?limit=1000";
            case GEMINI:     return "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000";
            default:         return null;
        }
    }

    /** Whether listing models needs the API key (OpenRouter's and Ollama's lists are open). */
    public boolean modelListNeedsKey() {
        return this == OPENAI || this == ANTHROPIC || this == GEMINI;
    }

    /**
     * A few model names to start from. Examples only: "Detect available models" lists what
     * the key can actually use, and any name can be typed.
     */
    public java.util.List<String> suggestedModels() {
        switch (this) {
            case OPENAI:
                return java.util.Arrays.asList("gpt-5", "gpt-5-mini", "gpt-5-nano", "gpt-4.1", "gpt-4.1-mini",
                        "gpt-4.1-nano", "gpt-4o", "gpt-4o-mini", "o3", "o4-mini");
            case ANTHROPIC:
                return java.util.Arrays.asList("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5",
                        "claude-fable-5-1", "claude-opus-5", "claude-sonnet-5", "claude-opus-4-8",
                        "claude-sonnet-4-6", "claude-haiku-4-5");
            case GEMINI:
                return java.util.Arrays.asList("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite");
            default:
                return java.util.Collections.emptyList();
        }
    }

    @Override
    public String toString() {
        return label;
    }
}
