package com.example.protege.copilot.analysis;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks the actionable Turtle parse failure out of OWLAPI's all-format report.
 * RDF/XML/Manchester/JSON-LD errors are expected when a Turtle document fails
 * and should never bury the actual line/column in a repair prompt.
 */
public final class TurtleParseDiagnostic {
    private TurtleParseDiagnostic() { }

    private static final Pattern TURTLE_EXCEPTION = Pattern.compile(
            "(?s)(?:org\\.semanticweb\\.owlapi\\.rdf\\.turtle\\.parser\\.ParseException"
            + "|org\\.eclipse\\.rdf4j\\.rio\\.RDFParseException): "
            + "(.*?)(?=\\s{5,}org\\.|\\n\\s*---|\\z)");

    public static String summarize(String full) {
        if (full == null || full.trim().isEmpty()) return "No parser details available.";
        String source = full;
        // Prefer the native OWLAPI Turtle parser's diagnostic over a generic
        // RDF4J result. The native message includes line and column.
        int nativeStart = source.indexOf("Parser: org.semanticweb.owlapi.rdf.turtle.parser.TurtleOntologyParser");
        if (nativeStart >= 0) {
            String tail = source.substring(nativeStart);
            Matcher nativeMatch = TURTLE_EXCEPTION.matcher(tail);
            if (nativeMatch.find() && nativeMatch.group(0).startsWith(
                    "org.semanticweb.owlapi.rdf.turtle.parser.ParseException")) {
                return "OWLAPI Turtle: " + clean(nativeMatch.group(1));
            }
            int exception = tail.indexOf("org.semanticweb.owlapi.rdf.turtle.parser.ParseException:");
            if (exception >= 0) {
                return "OWLAPI Turtle: " + clean(tail.substring(exception
                        + "org.semanticweb.owlapi.rdf.turtle.parser.ParseException:".length()));
            }
        }
        // RDF4J Rio Turtle parser is the next-best specific message.
        int rio = source.indexOf("RioTurtleDocumentFormatFactory");
        if (rio >= 0) {
            Matcher m = TURTLE_EXCEPTION.matcher(source.substring(rio));
            if (m.find()) return "RDF4J Turtle: " + clean(m.group(1));
        }
        // Already compacted, or parser internals not available: preserve the
        // beginning without handing dozens of unrelated parser stack traces over.
        return clean(source);
    }

    private static String clean(String text) {
        String normalized = text.replace('\r', ' ').trim();
        // Drop the remainder of the Java stack trace while preserving the
        // syntax error and its expected-token hints.
        int stack = normalized.indexOf("        org.semanticweb.");
        if (stack >= 0) normalized = normalized.substring(0, stack);
        stack = normalized.indexOf("        org.eclipse.");
        if (stack >= 0) normalized = normalized.substring(0, stack);
        if (normalized.length() > 900) normalized = normalized.substring(0, 900) + " ...";
        return normalized.trim();
    }
}
