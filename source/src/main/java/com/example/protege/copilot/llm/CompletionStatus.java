package com.example.protege.copilot.llm;

import java.util.Locale;

/** Classifies provider completion termination without logging response text. */
final class CompletionStatus {
    private CompletionStatus() { }

    static boolean truncated(String raw) {
        if (raw == null) return false;
        String reason = raw.trim().toLowerCase(Locale.ROOT);
        return reason.equals("length") || reason.equals("max_tokens")
                || reason.equals("max_output_tokens")
                || reason.equals("max_completion_tokens")
                || reason.equals("output_limit") || reason.equals("token_limit")
                || reason.equals("max_tokens_reached");
    }

    static boolean blocked(String raw) {
        if (raw == null) return false;
        String reason = raw.trim().toLowerCase(Locale.ROOT);
        return reason.equals("content_filter") || reason.equals("safety")
                || reason.equals("recitation") || reason.equals("blocked")
                || reason.equals("tool_calls") || reason.equals("error");
    }

    static String describe(String finish, String nativeFinish) {
        String a = finish == null ? "unspecified" : finish;
        if (nativeFinish == null || nativeFinish.isEmpty()) return a;
        return a + ", native=" + nativeFinish;
    }
}
