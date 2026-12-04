package com.example.protege.copilot.verification;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a Turtle parse error is, and what it means, for a person and for a repair prompt.
 *
 * <p>RDFLib ("at line 12 of &lt;…&gt;"), OWLAPI's Turtle parser ("at line 12, column 5") and
 * RDF4J ("[line 12, column 5]") all report the line. This finds it, quotes the lines around
 * it with the failing one marked, and adds a plain explanation for the common mistakes.
 * Pure Java: no parser runs here, and nothing is changed.</p>
 */
public final class SyntaxErrorLocation {

    /** Lines shown before and after the failing line. */
    static final int CONTEXT_LINES = 3;
    private static final int MAX_LINE_CHARS = 160;

    private static final Pattern STRUCTURED_LINE = Pattern.compile("(?m)^line=(\\d+)\\s*$");
    private static final Pattern STRUCTURED_COLUMN = Pattern.compile("(?m)^column=(\\d+)\\s*$");
    private static final Pattern LINE = Pattern.compile("(?i)\\bline\\s*[:=]?\\s*(\\d+)");
    private static final Pattern COLUMN = Pattern.compile("(?i)\\bcol(?:umn)?\\s*[:=]?\\s*(\\d+)");

    private final int line;
    private final int column;
    private final String message;
    private final String reason;
    private final String plain;
    private final String excerpt;

    private SyntaxErrorLocation(int line, int column, String message, String reason, String plain, String excerpt) {
        this.line = line;
        this.column = column;
        this.message = message;
        this.reason = reason;
        this.plain = plain;
        this.excerpt = excerpt;
    }

    /** 1-based line of the error, or -1 when the message names none. */
    public int line() { return line; }

    /** 1-based column, or -1 when unknown. */
    public int column() { return column; }

    public boolean located() { return line > 0; }

    /** The tool's own message, without stack traces. */
    public String message() { return message; }

    /**
     * The parser's own short reason, such as "objectList expected" or "unexpected 'owl:Class'";
     * empty when the message has none.
     */
    public String reason() { return reason; }

    /** What the error usually means, in plain words; empty when there is no known hint. */
    public String plainExplanation() { return plain; }

    /** The lines around the error, numbered, with the failing line marked; empty when unknown. */
    public String excerpt() { return excerpt; }

    /** "line 12, column 5", "line 12", or "an unknown line". */
    public String where() {
        if (!located()) return "an unknown line";
        return "line " + line + (column > 0 ? ", column " + column : "");
    }

    /** One readable block: where, what it means, and the excerpt. */
    public String describe() {
        StringBuilder out = new StringBuilder();
        out.append("Where: ").append(where()).append('\n');
        if (!reason.isEmpty()) out.append("Parser says: ").append(reason).append('\n');
        if (!plain.isEmpty()) out.append("What it usually means: ").append(plain).append('\n');
        out.append("Parser message: ").append(message.isEmpty() ? "(none)" : message).append('\n');
        if (!excerpt.isEmpty()) out.append('\n').append(excerpt);
        return out.toString().trim();
    }

    /**
     * @param toolMessage the parser's message, possibly with RDFLib's "line=" / "column="
     *                    lines appended by the bundled validator script
     * @param source      the Turtle that failed; may be null when only the message is known
     */
    public static SyntaxErrorLocation find(String toolMessage, String source) {
        String text = toolMessage == null ? "" : toolMessage;
        int line = firstNumber(STRUCTURED_LINE, text);
        int column = firstNumber(STRUCTURED_COLUMN, text);
        String message = text.replaceAll("(?m)^(line|column|why)=.*$", "").trim();
        if (line < 0) line = firstNumber(LINE, message);
        if (column < 0) column = firstNumber(COLUMN, message);
        String[] lines = source == null || source.isEmpty() ? new String[0] : source.split("\r?\n", -1);
        if (line > lines.length && lines.length > 0) line = lines.length;
        String excerpt = line > 0 && lines.length > 0 ? excerpt(lines, line, column) : "";
        return new SyntaxErrorLocation(line, column, shorten(message, 900), reason(text), hint(message), excerpt);
    }

    private static final Pattern WHY = Pattern.compile("(?m)^why=(.+)$");
    private static final Pattern BAD_SYNTAX = Pattern.compile("Bad syntax \\((.+?)\\) at \\^");
    private static final Pattern ENCOUNTERED = Pattern.compile("Encountered\\s+(?:\"\\s*)?(.{1,60}?)\\s*(?:\"\\s*)?at line");

    /** The short reason in RDFLib's why=, its "Bad syntax (…)", or OWLAPI's "Encountered …". */
    static String reason(String text) {
        Matcher why = WHY.matcher(text);
        if (why.find()) return shorten(why.group(1), 160);
        Matcher bad = BAD_SYNTAX.matcher(text);
        if (bad.find()) return shorten(bad.group(1), 160);
        Matcher met = ENCOUNTERED.matcher(text);
        if (met.find()) return "unexpected " + shorten(met.group(1).replaceAll("\"+", "").trim(), 80);
        return "";
    }

    static String excerpt(String[] lines, int line, int column) {
        int first = Math.max(1, line - CONTEXT_LINES);
        int last = Math.min(lines.length, line + CONTEXT_LINES);
        int width = String.valueOf(last).length();
        StringBuilder out = new StringBuilder();
        for (int n = first; n <= last; n++) {
            String content = lines[n - 1];
            if (content.length() > MAX_LINE_CHARS) content = content.substring(0, MAX_LINE_CHARS) + " …";
            String number = String.format(Locale.ROOT, "%" + width + "d", n);
            out.append(n == line ? "→ " : "  ").append(number).append(" | ").append(content).append('\n');
            if (n == line && column > 0 && column <= MAX_LINE_CHARS + 1) {
                StringBuilder pad = new StringBuilder("  ");
                for (int i = 0; i < width; i++) pad.append(' ');
                pad.append(" | ");
                for (int i = 1; i < column; i++) pad.append(i - 1 < content.length() && content.charAt(i - 1) == '\t' ? '\t' : ' ');
                out.append(pad).append("^\n");
            }
        }
        return out.toString();
    }

    /** Plain explanations for the mistakes LLM-written Turtle makes most often. */
    static String hint(String message) {
        String m = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if (m.contains("prefix") && (m.contains("not bound") || m.contains("undefined")
                || m.contains("unknown") || m.contains("not declared") || m.contains("undeclared"))) {
            return "A prefixed name uses a prefix that has no @prefix declaration at the top.";
        }
        if (m.contains("expected '.'") || m.contains("expected \".\"") || m.contains("at end of statement")
                || m.contains("\".\"") && m.contains("expecting")) {
            return "A statement is not closed correctly: usually a missing period (.) at the end "
                    + "of a block, or a ';' or ',' with nothing after it.";
        }
        if (m.contains("eof") || m.contains("end of file") || m.contains("unexpected end")) {
            return "The file ends too early: a bracket, quote or statement is left open, often "
                    + "because the model's answer was cut off.";
        }
        if (m.contains("unterminated") || m.contains("string") && m.contains("not closed")) {
            return "A quoted string is not closed.";
        }
        if (m.contains("bad syntax") && m.contains("prefix")) {
            return "A @prefix line is malformed: it needs the form @prefix name: <IRI> .";
        }
        if (m.contains("iri") && (m.contains("illegal") || m.contains("invalid") || m.contains("bad"))) {
            return "An IRI contains a character that is not allowed (for example a space) "
                    + "or is not enclosed in < >.";
        }
        if (m.contains("```") || m.contains("`")) {
            return "Markdown code fences (```) were left in the Turtle.";
        }
        if (m.contains("encountered") || m.contains("bad syntax") || m.contains("unexpected")) {
            return "The parser met something it does not expect at this point: often prose, "
                    + "a stray character, or a missing ';' between two predicate-object pairs.";
        }
        return "";
    }

    private static int firstNumber(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) return -1;
        try {
            int value = Integer.parseInt(matcher.group(1));
            return value > 0 ? value : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String shorten(String text, int max) {
        String clean = text.trim();
        return clean.length() <= max ? clean : clean.substring(0, max) + " …";
    }
}
