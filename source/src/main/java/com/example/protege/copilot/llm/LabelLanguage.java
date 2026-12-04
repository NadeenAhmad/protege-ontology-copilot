package com.example.protege.copilot.llm;

import java.util.Locale;

/**
 * Since 0.9.33 (a label language chosen in step 1 was ignored). Step 1's label language
 * reached only part of some prompts (Direct NL→OWL's brief, NeOn-GPT's first stage) and none of Ontogenia's or
 * RIGOR-Lite's, and no prompt said which language the labels should be in. Now one rule is added to the system prompt
 * of every request a method sends, and only when a language other than English is chosen: with the field empty (or
 * English) every prompt is exactly as before.
 */
public final class LabelLanguage {
    /** The languages the step 1 list offers (anything else can be typed). */
    public static final String[] COMMON = {"English", "German", "French", "Italian", "Spanish", "Portuguese",
        "Dutch", "Polish", "Greek", "Turkish", "Arabic", "Chinese", "Japanese", "Korean", "Russian", "Hindi"};

    private LabelLanguage() {
    }

    /**
     * The ISO 639-1 code of the first language named in {@code typed} ("German", "german, English", "de",
     * "Deutsch"), or "" when none is recognised.
     */
    public static String code(String typed) {
        if (typed == null) return "";
        for (String part : typed.split("[,;/]| and ")) {
            String word = part.trim().replaceAll("\\s*\\(.*\\)$", "").trim();
            if (word.isEmpty()) continue;
            String lower = word.toLowerCase(Locale.ROOT);
            for (String iso : Locale.getISOLanguages()) {
                Locale locale = new Locale(iso);
                if (iso.equals(lower) || locale.getDisplayLanguage(Locale.ENGLISH).equalsIgnoreCase(word)
                        || locale.getDisplayLanguage(locale).equalsIgnoreCase(word)) {
                    return iso;
                }
            }
            return "";
        }
        return "";
    }

    /** "German" for "de". */
    public static String name(String code) {
        if (code == null || code.isEmpty()) return "";
        String name = new Locale(code).getDisplayLanguage(Locale.ENGLISH);
        return name.isEmpty() ? code : name;
    }

    /** The rule for the model, or "" for no language or English (then the prompts don't change). */
    public static String rule(String code) {
        if (code == null || code.isEmpty() || "en".equals(code)) return "";
        return "Label language: write every rdfs:label and rdfs:comment in " + name(code) + ", with the language tag @"
                + code + " (for example rdfs:label \"...\"@" + code + "). Keep entity names (IRIs) as they are.";
    }

    /** The chat's version: its edits are JSON operations, some with a "lang" field. "" as for {@link #rule}. */
    public static String chatRule(String code) {
        if (code == null || code.isEmpty() || "en".equals(code)) return "";
        return "Label language: write the labels and comments of new entities in " + name(code) + " (\"lang\":\""
                + code + "\" where an operation has a lang field). A translation the user asks for keeps its own "
                + "language.";
    }

    /** {@code systemPrompt} with the rule added, or unchanged when there is no rule. */
    public static String withRule(String systemPrompt, String code) {
        String rule = rule(code);
        return rule.isEmpty() ? systemPrompt : systemPrompt + "\n\n" + rule;
    }

    /** A client that adds the rule to every system prompt it sends (multi-call methods: NeOn-GPT, RIGOR-Lite). */
    public static LlmClient wrap(LlmClient client, String code) {
        if (client == null || rule(code).isEmpty()) return client;
        return new LlmClient() {
            @Override
            public String complete(String systemPrompt, String userPrompt) throws LlmException {
                return client.complete(withRule(systemPrompt, code), userPrompt);
            }

            @Override
            public String previewRequestBody(String systemPrompt, String userPrompt) {
                return client.previewRequestBody(withRule(systemPrompt, code), userPrompt);
            }

            @Override
            public String describeDestination() {
                return client.describeDestination();
            }

            @Override
            public LlmClient withLargerOutputBudget() {
                return wrap(client.withLargerOutputBudget(), code);
            }
        };
    }
}
