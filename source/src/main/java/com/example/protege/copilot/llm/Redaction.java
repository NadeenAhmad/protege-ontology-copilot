package com.example.protege.copilot.llm;

import java.util.regex.Pattern;

/**
 * Scrubs anything that looks like a credential out of text before it reaches a
 * log file, an exception message, or the Copilot transcript.
 *
 * Deliberately pattern-based rather than value-based: a redactor that held the
 * live key in order to search for it would be one more long-lived copy of the
 * secret in the heap. These patterns catch the shapes we actually risk echoing
 * (provider error bodies frequently quote the offending Authorization header).
 */
public final class Redaction {

    private static final Pattern[] SECRET_SHAPES = {
            // OpenAI-style keys, including project/service-account variants.
            Pattern.compile("sk-[A-Za-z0-9_\\-]{12,}"),
            Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._\\-]{12,}"),
            // Generic "...key": "value" / "token": "value" pairs in JSON error bodies.
            Pattern.compile("(?i)(\"?(?:api[_-]?key|authorization|token|secret)\"?\\s*[:=]\\s*\"?)[^\"\\s,}]{8,}"),
    };

    private Redaction() {
    }

    /** Returns {@code text} with credential-shaped substrings replaced. */
    public static String scrub(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = text;
        out = SECRET_SHAPES[0].matcher(out).replaceAll("sk-***REDACTED***");
        out = SECRET_SHAPES[1].matcher(out).replaceAll("Bearer ***REDACTED***");
        out = SECRET_SHAPES[2].matcher(out).replaceAll("$1***REDACTED***");
        return out;
    }

    /**
     * A safe fingerprint for showing the user <em>which</em> key is loaded without
     * revealing it: first 3 and last 4 characters only, for keys long enough that
     * this leaks nothing useful.
     */
    public static String fingerprint(char[] secret) {
        if (secret == null || secret.length == 0) {
            return "(none)";
        }
        if (secret.length < 16) {
            // Too short to show any part of safely.
            return "(" + secret.length + " chars)";
        }
        return new String(secret, 0, 3) + "…" + new String(secret, secret.length - 4, 4)
                + " (" + secret.length + " chars)";
    }
}
