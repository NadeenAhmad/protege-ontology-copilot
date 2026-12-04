package com.example.protege.copilot.ui;

import javax.swing.JEditorPane;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.Color;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;

/**
 * Displays Markdown, and keeps the source so it can be copied out.
 *
 * Swing has no Markdown renderer and its HTML support is roughly HTML 3.2, so this
 * converts the subset we actually emit - headings, bold, italic, code, bullet
 * lists, tables, blockquotes, rules - rather than pretending to be a general
 * Markdown implementation. Anything it does not recognise is passed through as a
 * paragraph, so unsupported syntax degrades to plain text instead of vanishing.
 */
final class MarkdownPane extends JEditorPane {

    private String markdownSource = "";

    MarkdownPane() {
        setEditable(false);
        setContentType("text/html");
        HTMLEditorKit kit = new HTMLEditorKit();
        setEditorKit(kit);
        applyStyles(kit.getStyleSheet());
        setBackground(Color.WHITE);
    }

    private static void applyStyles(StyleSheet styles) {
        styles.addRule("body { font-family: sans-serif; font-size: 11px; margin: 10px; "
                + "color: #1f2328; }");
        styles.addRule("h1 { font-size: 15px; margin: 2px 0 8px 0; }");
        styles.addRule("h2 { font-size: 13px; margin: 14px 0 6px 0; }");
        styles.addRule("h3 { font-size: 12px; margin: 12px 0 4px 0; }");
        styles.addRule("p { margin: 4px 0 8px 0; }");
        styles.addRule("li { margin: 2px 0; }");
        styles.addRule("table { border: 1px solid #c6cad0; }");
        styles.addRule("th { background: #f0f2f4; text-align: left; padding: 4px 6px; "
                + "border: 1px solid #c6cad0; }");
        styles.addRule("td { padding: 4px 6px; border: 1px solid #c6cad0; "
                + "vertical-align: top; }");
        styles.addRule("code { font-family: monospace; background: #f2f3f5; }");
        styles.addRule("hr { color: #c6cad0; }");
    }

    /** Wrap to the viewport, never scroll sideways (long IRIs get break points in inline()). */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    /** Renders Markdown and remembers the source for {@link #copyMarkdown()}. */
    void setMarkdown(String markdown) {
        this.markdownSource = markdown == null ? "" : markdown;
        setText("<html><body>" + toHtml(markdownSource) + "</body></html>");
        setCaretPosition(0);
    }

    String markdown() {
        return markdownSource;
    }

    /** Puts the Markdown source on the system clipboard. */
    void copyMarkdown() {
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(markdownSource), null);
    }

    // -------------------------------------------------------------- conversion

    private static String toHtml(String markdown) {
        StringBuilder html = new StringBuilder();
        String[] lines = markdown.split("\n", -1);
        boolean inList = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();

            if (trimmed.isEmpty()) {
                inList = closeList(html, inList);
                continue;
            }

            // A table starts at a header row followed by a |---|---| separator.
            if (trimmed.startsWith("|") && i + 1 < lines.length
                    && isSeparatorRow(lines[i + 1])) {
                inList = closeList(html, inList);
                i = appendTable(html, lines, i);
                continue;
            }

            if (trimmed.startsWith("---") && trimmed.chars().allMatch(c -> c == '-')) {
                inList = closeList(html, inList);
                html.append("<hr>");
                continue;
            }

            if (trimmed.startsWith("#")) {
                inList = closeList(html, inList);
                int level = 0;
                while (level < trimmed.length() && trimmed.charAt(level) == '#') {
                    level++;
                }
                String text = trimmed.substring(level).trim();
                int tag = Math.min(level, 4);
                html.append("<h").append(tag).append('>').append(inline(text))
                    .append("</h").append(tag).append('>');
                continue;
            }

            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                if (!inList) {
                    html.append("<ul>");
                    inList = true;
                }
                html.append("<li>").append(inline(trimmed.substring(2).trim())).append("</li>");
                continue;
            }

            if (trimmed.startsWith("> ")) {
                inList = closeList(html, inList);
                html.append("<blockquote>").append(inline(trimmed.substring(2).trim()))
                    .append("</blockquote>");
                continue;
            }

            inList = closeList(html, inList);
            html.append("<p>").append(inline(trimmed)).append("</p>");
        }
        closeList(html, inList);
        return html.toString();
    }

    private static boolean closeList(StringBuilder html, boolean inList) {
        if (inList) {
            html.append("</ul>");
        }
        return false;
    }

    private static boolean isSeparatorRow(String line) {
        String trimmed = line.trim();
        if (!trimmed.startsWith("|")) {
            return false;
        }
        return trimmed.chars().allMatch(c -> c == '|' || c == '-' || c == ':' || c == ' ')
                && trimmed.indexOf('-') >= 0;
    }

    /** Emits a table; returns the index of its last consumed line. */
    private static int appendTable(StringBuilder html, String[] lines, int start) {
        html.append("<table cellspacing='0' cellpadding='0' width='100%'>");
        List<String> header = splitRow(lines[start]);
        html.append("<tr>");
        for (String cell : header) {
            html.append("<th>").append(inline(cell)).append("</th>");
        }
        html.append("</tr>");

        int index = start + 2;   // skip the separator row
        while (index < lines.length && lines[index].trim().startsWith("|")) {
            html.append("<tr>");
            for (String cell : splitRow(lines[index])) {
                html.append("<td>").append(inline(cell)).append("</td>");
            }
            html.append("</tr>");
            index++;
        }
        html.append("</table>");
        return index - 1;
    }

    /** Splits a table row, honouring the \| escape. */
    private static List<String> splitRow(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("|")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '\\' && i + 1 < trimmed.length() && trimmed.charAt(i + 1) == '|') {
                cell.append('|');
                i++;
            } else if (c == '|') {
                cells.add(cell.toString().trim());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().trim());
        return cells;
    }

    /** Inline spans: escape HTML first, then apply bold/italic/code. */
    private static String inline(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        // <br> is emitted deliberately by the card builder, so restore it.
        escaped = escaped.replace("&lt;br&gt;", "<br>");
        escaped = escaped.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        escaped = escaped.replaceAll("(?<!\\*)\\*(?!\\s)(.+?)(?<!\\s)\\*(?!\\*)", "<i>$1</i>");
        escaped = escaped.replaceAll("`(.+?)`", "<code>$1</code>");
        // Let long IRIs wrap: a zero-width space after each / and # in a 30+ character run.
        java.util.regex.Matcher longRun = java.util.regex.Pattern.compile("[^\\s<>]{30,}").matcher(escaped);
        StringBuffer broken = new StringBuffer();
        while (longRun.find()) {
            longRun.appendReplacement(broken, java.util.regex.Matcher.quoteReplacement(
                    longRun.group().replaceAll("([/#])", "$1\u200B")));
        }
        longRun.appendTail(broken);
        return broken.toString();
    }
}
