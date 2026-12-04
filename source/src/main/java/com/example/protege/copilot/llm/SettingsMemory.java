package com.example.protege.copilot.llm;

import java.util.prefs.Preferences;

/**
 * Since 0.9.26: the model settings (never the API key) are kept between Protégé sessions, so
 * a user does not start every session on the default local model again.
 *
 * <p>Only the Protégé view loads them and only the Settings window saves them: the tests and
 * the evaluation harness build their own settings and never read or write these.</p>
 */
public final class SettingsMemory {
    private static final String NODE = "ontology-copilot/model-settings";

    /**
     * Someone with no saved settings starts with OpenRouter (since 0.9.30; before, Ollama on this computer) and, since
     * 0.9.31 (user's choice), GPT-5.6 Luna (0.9.30: Gemini 3.7 Flash). The built-in {@link LlmSettings} defaults stay
     * Ollama, for the tests and the evaluation harness, which never load these.
     */
    public static final LlmProvider FIRST_RUN_PROVIDER = LlmProvider.OPENROUTER;
    public static final String FIRST_RUN_MODEL = "openai/gpt-5.6-luna";
    public static final int FIRST_RUN_MAX_OUTPUT_TOKENS = 16000;

    private SettingsMemory() { }

    /**
     * The default for a first start: OpenRouter with GPT-5.6 Luna and 16,000 output tokens. Both defaults (0.9.30's
     * Gemini 3.7 Flash, 0.9.31's GPT-5.6 Luna) think before they answer, and through OpenRouter those tokens count
     * against the limit: in a NeOn-GPT run (Wine brief) Gemini's largest answer used 6,528 of 8,192 tokens, 2,313 of
     * them thinking. Only here, not for every OpenRouter model: some have small context windows, where 16,000 would
     * not fit.
     */
    static void useFirstRunDefault(LlmSettings settings) {
        settings.setProvider(FIRST_RUN_PROVIDER);
        settings.setModel(FIRST_RUN_MODEL);
        settings.setEndpoint(FIRST_RUN_PROVIDER.defaultEndpoint());
        settings.setMaxOutputTokens(Math.max(settings.maxOutputTokens(), FIRST_RUN_MAX_OUTPUT_TOKENS));
    }

    static Preferences node() {
        return Preferences.userRoot().node(NODE);
    }

    /**
     * Copies the saved settings into {@code settings}. Nothing saved, or a provider this build doesn't have: the
     * first-start default. Other unreadable values are skipped.
     */
    public static void load(LlmSettings settings) {
        load(settings, node());
    }

    static void load(LlmSettings settings, Preferences prefs) {
        try {
            String provider = prefs.get("provider", "");
            LlmProvider saved = null;
            for (LlmProvider candidate : LlmProvider.values()) {
                if (candidate.name().equals(provider)) saved = candidate;
            }
            if (saved == null) {
                useFirstRunDefault(settings);
                return;
            }
            settings.setProvider(saved);
            settings.setModel(prefs.get("model", settings.model()));
            settings.setEndpoint(prefs.get("endpoint", settings.endpoint()));
            settings.setTemperature(prefs.getDouble("temperature", settings.temperature()));
            settings.setMaxOutputTokens(prefs.getInt("maxOutputTokens", settings.maxOutputTokens()));
            settings.setTimeoutSeconds(prefs.getInt("timeoutSeconds", settings.timeoutSeconds()));
            settings.setConfirmBeforeSending(prefs.getBoolean("confirmBeforeSending", settings.confirmBeforeSending()));
        } catch (RuntimeException ignored) {
            // A provider this build no longer has, or unreadable preferences: keep the defaults.
        }
    }

    /** Saves the settings (not the key). */
    public static void save(LlmSettings settings) {
        save(settings, node());
    }

    static void save(LlmSettings settings, Preferences prefs) {
        try {
            prefs.put("provider", settings.provider().name());
            prefs.put("model", settings.model());
            prefs.put("endpoint", settings.endpoint());
            prefs.putDouble("temperature", settings.temperature());
            prefs.putInt("maxOutputTokens", settings.maxOutputTokens());
            prefs.putInt("timeoutSeconds", settings.timeoutSeconds());
            prefs.putBoolean("confirmBeforeSending", settings.confirmBeforeSending());
            prefs.flush();
        } catch (RuntimeException | java.util.prefs.BackingStoreException ignored) {
            // Not saved: the settings still hold for this session.
        }
    }
}
