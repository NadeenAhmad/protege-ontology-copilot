package com.example.protege.copilot.ui;

import javax.swing.JTextPane;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.awt.Font;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An editable code pane for OWL inputs: dark, monospaced, and highlighted as RDF/XML or
 * OWL/XML (tags, attributes, values, entities, comments) or as Turtle (prefixes, IRIs,
 * prefixed names, literals, comments). Highlighting only restyles the text; it never
 * changes it, and it is re-applied shortly after each edit.
 */
final class CodeView extends JTextPane {

    static final Color BACKGROUND = new Color(30, 30, 30);
    private static final Color TEXT = new Color(212, 212, 212);
    private static final Color TAG = new Color(86, 156, 214);
    private static final Color ATTRIBUTE = new Color(156, 220, 254);
    private static final Color STRING = new Color(206, 145, 120);
    private static final Color COMMENT = new Color(106, 153, 85);
    private static final Color KEYWORD = new Color(197, 134, 192);
    private static final Color IRI = new Color(78, 201, 176);
    private static final Color ENTITY = new Color(215, 186, 125);

    /** Above this, the text is shown plain: highlighting a huge file would stall typing. */
    private static final int MAX_HIGHLIGHT = 400_000;

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_DECLARATION = Pattern.compile("<[?!][^>]*>");
    private static final Pattern XML_TAG = Pattern.compile("</?[\\w:.-]+|/?>");
    private static final Pattern XML_ATTRIBUTE = Pattern.compile("\\s([\\w:.-]+)(?==)");
    private static final Pattern XML_VALUE = Pattern.compile("\"[^\"]*\"|'[^']*'");
    private static final Pattern XML_ENTITY = Pattern.compile("&[\\w.#-]+;");
    private static final Pattern TTL_KEYWORD = Pattern.compile("@prefix|@base|(?i:\\bPREFIX\\b|\\bBASE\\b)|(?<=\\s)a(?=\\s)");
    private static final Pattern TTL_IRI = Pattern.compile("<[^>\\s]*>");
    private static final Pattern TTL_NAME = Pattern.compile("(?<![\\w<\"])[A-Za-z][\\w-]*:[\\w.-]*|(?<![\\w<\"]):[\\w.-]+");
    private static final Pattern TTL_STRING = Pattern.compile("\"\"\".*?\"\"\"|\"(?:[^\"\\\\\\n]++|\\\\.)*+\"(?:@[\\w-]+|\\^\\^\\S+)?",   // possessive since 0.9.21
            Pattern.DOTALL);
    private static final Pattern TTL_COMMENT = Pattern.compile("(?m)(?<![<\\w])#.*$");

    private final Timer rehighlight = new Timer(350, event -> highlight());
    private boolean highlighting;

    CodeView() {
        setBackground(BACKGROUND);
        setForeground(TEXT);
        setCaretColor(Color.WHITE);
        setSelectionColor(new Color(38, 79, 120));
        setSelectedTextColor(Color.WHITE);
        setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        setMargin(new java.awt.Insets(8, 8, 8, 8));
        rehighlight.setRepeats(false);
        getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { rehighlight.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { rehighlight.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
    }

    /** Wrap long lines: an RDF/XML pattern should scroll down, never sideways. */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    void setCode(String text) {
        setText(text == null ? "" : text);
        setCaretPosition(0);
        highlight();
    }

    private void highlight() {
        if (highlighting) {
            return;
        }
        highlighting = true;
        try {
            StyledDocument document = getStyledDocument();
            String text = document.getText(0, document.getLength());
            document.setCharacterAttributes(0, text.length(), style(TEXT), true);
            if (text.length() > MAX_HIGHLIGHT) {
                return;
            }
            String head = text.substring(0, Math.min(2000, text.length())).trim();
            if (head.startsWith("<")) {
                paint(document, text, XML_TAG, TAG, 0);
                paint(document, text, XML_ATTRIBUTE, ATTRIBUTE, 1);
                paint(document, text, XML_VALUE, STRING, 0);
                paint(document, text, XML_ENTITY, ENTITY, 0);
                paint(document, text, XML_DECLARATION, KEYWORD, 0);
                paint(document, text, XML_COMMENT, COMMENT, 0);
            } else if (head.contains("@prefix") || head.matches("(?is).*\\bPREFIX\\s.*") || head.contains(":")) {
                paint(document, text, TTL_NAME, TAG, 0);
                paint(document, text, TTL_IRI, IRI, 0);
                paint(document, text, TTL_KEYWORD, KEYWORD, 0);
                paint(document, text, TTL_STRING, STRING, 0);
                paint(document, text, TTL_COMMENT, COMMENT, 0);
            }
        } catch (javax.swing.text.BadLocationException e) {
            // The text changed under us; the next edit highlights again.
        } finally {
            highlighting = false;
        }
    }

    private static void paint(StyledDocument document, String text, Pattern pattern, Color color, int group) {
        Matcher match = pattern.matcher(text);
        AttributeSet style = style(color);
        while (match.find()) {
            int start = match.start(group);
            int end = match.end(group);
            if (start >= 0 && end > start) {
                document.setCharacterAttributes(start, end - start, style, false);
            }
        }
    }

    private static AttributeSet style(Color color) {
        SimpleAttributeSet style = new SimpleAttributeSet();
        StyleConstants.setForeground(style, color);
        return style;
    }
}
