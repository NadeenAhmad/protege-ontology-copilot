package com.example.protege.copilot.llm;

/** Anthropic and Gemini request bodies and replies, offline: no HTTP request, no key. */
public final class ClaudeGeminiProviderSmoke {
    private static int passed;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        passed++;
    }

    private static void expectFailure(HttpLlmClient client, String json, Class<?> type, String text, String what)
            throws Exception {
        try {
            client.extractContent(Json.parse(json));
        } catch (LlmException e) {
            check(type.isInstance(e) && e.getMessage().contains(text), what + ": " + e.getMessage());
            return;
        }
        throw new AssertionError(what + ": no exception");
    }

    public static void main(String[] args) throws Exception {
        LlmSettings settings = new LlmSettings();
        settings.setProvider(LlmProvider.ANTHROPIC);
        check(settings.model().equals("claude-opus-5-5"), "Claude default model");
        check(settings.maxOutputTokens() >= 16000 && settings.timeoutSeconds() >= 600,
                "room and time for thinking");
        AnthropicClient claude = new AnthropicClient(settings, new SecretStore());
        String body = claude.previewRequestBody("SYSTEM", "USER");
        Object parsed = Json.parse(body);
        check("claude-opus-5-5".equals(Json.digString(parsed, "model")), "model in body");
        check(Json.digString(parsed, "system", 0, "text").equals("SYSTEM")
                && "ephemeral".equals(Json.digString(parsed, "system", 0, "cache_control", "type")),
                "system prompt cached");
        check("USER".equals(Json.digString(parsed, "messages", 0, "content")), "user message");
        check(!body.contains("temperature"), "no sampling parameters for Claude");
        check("default".equals(Json.digString(parsed, "fallbacks")), "server-side fallback on Opus 5.5");
        check(Json.dig(parsed, "max_tokens") != null, "max_tokens present");
        settings.setModel("claude-haiku-5-5");
        check(!claude.previewRequestBody("s", "u").contains("fallbacks"), "no fallback on Haiku");
        check(AnthropicClient.supportsFallback("claude-sonnet-5-5") && !AnthropicClient.supportsFallback("claude-sonnet-5"),
                "fallback only where supported");

        String reply = "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"thinking\",\"thinking\":\"\"},"
                + "{\"type\":\"text\",\"text\":\"@prefix : <http://e/#> .\"},{\"type\":\"text\",\"text\":\" :A a owl:Class .\"}]}";
        check(claude.extractContent(Json.parse(reply)).equals("@prefix : <http://e/#> . :A a owl:Class ."),
                "text blocks joined, thinking skipped");
        expectFailure(claude, "{\"stop_reason\":\"max_tokens\",\"content\":[{\"type\":\"text\",\"text\":\"@prefix\"}]}",
                OutputLimitException.class, "output limit", "max_tokens rejected");
        expectFailure(claude, "{\"stop_reason\":\"refusal\",\"stop_details\":{\"category\":\"cyber\"},\"content\":[]}",
                LlmException.class, "category: cyber", "refusal surfaced");
        expectFailure(claude, "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}",
                LlmException.class, "Overloaded", "API error surfaced");

        LlmSettings g = new LlmSettings();
        g.setProvider(LlmProvider.GEMINI);
        GeminiClient gemini = new GeminiClient(g, new SecretStore());
        check(gemini.requestUri().equals("https://generativelanguage.googleapis.com/v1beta/models/"
                + g.model() + ":generateContent"), "model in the URL path");
        g.setModel("models/gemini-2.5-pro");
        check(gemini.requestUri().contains("/models/gemini-2.5-pro:generateContent"), "models/ prefix dropped");
        Object gbody = Json.parse(gemini.previewRequestBody("SYSTEM", "USER"));
        check("SYSTEM".equals(Json.digString(gbody, "systemInstruction", "parts", 0, "text")), "system instruction");
        check("USER".equals(Json.digString(gbody, "contents", 0, "parts", 0, "text")), "user content");
        check(Json.dig(gbody, "generationConfig", "maxOutputTokens") != null, "output limit sent");
        String greply = "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":["
                + "{\"text\":\"thinking...\",\"thought\":true},{\"text\":\"answer\"}]}}]}";
        check(gemini.extractContent(Json.parse(greply)).equals("answer"), "thought parts skipped");
        expectFailure(gemini, "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"x\"}]}}]}",
                OutputLimitException.class, "output limit", "MAX_TOKENS rejected");
        expectFailure(gemini, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
                LlmException.class, "SAFETY", "blocked prompt surfaced");

        LlmSettings o = new LlmSettings();
        o.setProvider(LlmProvider.OPENAI);
        OpenAiClient openai = new OpenAiClient(o, new SecretStore());
        o.setModel("gpt-5-mini");
        String gpt5 = openai.previewRequestBody("s", "u");
        check(!gpt5.contains("temperature") && gpt5.contains("\"max_completion_tokens\":16000")
                && !gpt5.contains("\"max_tokens\""), "GPT-5: default temperature, max_completion_tokens: " + gpt5);
        o.setModel("o4-mini");
        check(openai.previewRequestBody("s", "u").contains("max_completion_tokens"), "o-series like GPT-5");
        o.setModel("gpt-4o");
        String gpt4 = openai.previewRequestBody("s", "u");
        check(gpt4.contains("\"temperature\"") && gpt4.contains("\"max_tokens\""), "gpt-4o keeps both: " + gpt4);
        LlmSettings router = new LlmSettings();
        router.setProvider(LlmProvider.OPENROUTER);
        router.setModel("openai/gpt-5");
        String routed = new OpenAiClient(router, new SecretStore()).previewRequestBody("s", "u");
        check(!routed.contains("temperature") && routed.contains("\"max_tokens\""), "OpenRouter GPT-5: max_tokens, no temperature");
        check(LlmProvider.ANTHROPIC.suggestedModels().contains("claude-opus-5-5")
                && LlmProvider.OPENAI.suggestedModels().contains("gpt-5")
                && !LlmProvider.GEMINI.suggestedModels().isEmpty(), "suggestions per provider");
        check(LlmProvider.OPENAI.modelListNeedsKey() && ModelCatalog.isSupported(LlmProvider.OPENAI),
                "OpenAI models can be detected with the key");

        SecretStore store = new SecretStore();
        store.setSessionSecret("openai", "sk-openai".toCharArray());
        try (SecretStore.Resolved key = store.resolve(null, "anthropic")) {
            check(!key.isPresent(), "an OpenAI session key is never sent to Anthropic");
        }
        try (SecretStore.Resolved key = store.resolve(null, "openai")) {
            check(key.isPresent() && new String(key.secret()).equals("sk-openai"), "OpenAI session key kept");
        }
        store.clearSession("openai");
        try (SecretStore.Resolved key = store.resolve(null, "openai")) {
            check(!key.isPresent(), "cleared per provider");
        }
        System.out.println("CLAUDE / GEMINI PROVIDERS: " + passed + " assertions passed");
    }
}
