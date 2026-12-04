package com.example.protege.copilot.verification;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/** Parses the documented OOPS! XML response, without enabling XML external entities. */
public final class OopsXmlParser {
    private OopsXmlParser() { }

    /** A safe DOM of an OOPS! answer: no DOCTYPE, no external entities; the root must be OOPSResponse. */
    private static Document document(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        javax.xml.parsers.DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setErrorHandler(new DefaultHandler() {
            @Override public void fatalError(SAXParseException error) throws SAXParseException {
                throw error;
            }
        });
        if (xml == null || xml.length() > 2_000_000) {
            throw new IllegalArgumentException("Missing or oversized OOPS! XML response.");
        }
        Document doc = builder.parse(new InputSource(new StringReader(xml)));
        if (doc.getDocumentElement() == null
                || !"OOPSResponse".equalsIgnoreCase(local(doc.getDocumentElement()))) {
            throw new IllegalArgumentException("Unrecognized OOPS! response root; scan unavailable.");
        }
        return doc;
    }

    public static List<VerificationFinding> parse(String xml) throws Exception {
        Document doc = document(xml);
        List<VerificationFinding> findings = new ArrayList<>();
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            String kind = local(element);
            if (!"Pitfall".equalsIgnoreCase(kind) && !"Pitall".equalsIgnoreCase(kind)
                    && !"Warning".equalsIgnoreCase(kind)
                    && !"Suggestion".equalsIgnoreCase(kind)) continue;
            String code = first(element, "Code", "hasCode");
            String title = first(element, "Name", "hasName");
            String description = first(element, "Description", "hasDescription");
            StringBuilder affected = new StringBuilder();
            NodeList children = element.getElementsByTagName("*");
            for (int j = 0; j < children.getLength(); j++) {
                Element child = (Element) children.item(j);
                if (local(child).equalsIgnoreCase("AffectedElement")
                        || local(child).equalsIgnoreCase("hasAffectedElement")) {
                    if (affected.length() > 0) affected.append("; ");
                    affected.append(child.getTextContent().trim());
                }
            }
            if (affected.length() > 0) description += "\nAffected: " + affected;
            if (title.isEmpty()) title = kind + " " + code;
            findings.add(new VerificationFinding("OOPS! " + kind, code, title,
                    description + "\nExpert decision required. This is a candidate pitfall, not automatic proof of an error.", true));
        }
        // Never silently turn an unrecognized response into a clean bill of health.
        if (findings.isEmpty() && (xml.contains("hasPitfall") || xml.contains("<Pitfall")
                || xml.contains(":Pitfall") || xml.contains("<Warning")
                || xml.contains("<Suggestion"))) {
            throw new IllegalArgumentException("Unrecognized OOPS! response; scan result unavailable.");
        }
        return findings;
    }

    /**
     * Since 0.9.28: the pitfalls with their importance and their affected elements kept in the groups OOPS!
     * gives (a pair for "might not be inverse of"). Warnings and suggestions count as minor. Throws when the
     * answer is not an OOPS! answer, so a broken reply never looks like "no pitfalls".
     */
    public static List<OopsPitfall> parsePitfalls(String xml) throws Exception {
        Document doc = document(xml);
        List<OopsPitfall> out = new ArrayList<>();
        for (Element item : children(doc.getDocumentElement())) {
            String kind = local(item);
            boolean pitfall = "Pitfall".equalsIgnoreCase(kind) || "Pitall".equalsIgnoreCase(kind);
            if (!pitfall && !"Warning".equalsIgnoreCase(kind) && !"Suggestion".equalsIgnoreCase(kind)) continue;
            String code = "";
            String name = "";
            String description = "";
            String importance = "";
            List<List<String>> groups = new ArrayList<>();
            for (Element field : children(item)) {
                String f = local(field);
                if (f.equalsIgnoreCase("Code") || f.equalsIgnoreCase("hasCode")) code = field.getTextContent().trim();
                else if (f.equalsIgnoreCase("Name") || f.equalsIgnoreCase("hasName")) name = field.getTextContent().trim();
                else if (f.equalsIgnoreCase("Description") || f.equalsIgnoreCase("hasDescription"))
                    description = field.getTextContent().trim();
                else if (f.equalsIgnoreCase("Importance") || f.equalsIgnoreCase("hasImportanceLevel"))
                    importance = field.getTextContent().trim();
                else if (f.equalsIgnoreCase("Affects") || f.equalsIgnoreCase("hasAffectedElement")) {
                    for (Element part : children(field)) {
                        if (isElementName(part)) {
                            String iri = part.getTextContent().trim();
                            if (!iri.isEmpty()) groups.add(java.util.Collections.singletonList(iri));
                        } else {
                            // "MightBeInverse", "MightNotBeInverseOf", "MightBeEquivalentClass": the elements belong
                            // together (a pair). Other wrappers, such as P13's "NoInverseSuggestion", only list
                            // separate elements, so each one is its own group.
                            boolean together = local(part).toLowerCase(java.util.Locale.ROOT).startsWith("might");
                            List<String> group = new ArrayList<>();
                            for (Element member : descendants(part)) {
                                if (isElementName(member)) {
                                    String iri = member.getTextContent().trim();
                                    if (iri.isEmpty()) continue;
                                    if (!together) groups.add(java.util.Collections.singletonList(iri));
                                    else if (!group.contains(iri)) group.add(iri);
                                }
                            }
                            if (!group.isEmpty()) groups.add(group);
                        }
                    }
                    if (children(field).isEmpty() && !field.getTextContent().trim().isEmpty()) {
                        groups.add(java.util.Collections.singletonList(field.getTextContent().trim()));
                    }
                }
            }
            if (name.isEmpty() && code.isEmpty()) name = kind;
            out.add(new OopsPitfall(code, name, description,
                    pitfall ? OopsPitfall.Importance.of(importance) : OopsPitfall.Importance.MINOR, groups));
        }
        if (out.isEmpty() && (xml.contains("Pitfall>") || xml.contains("<Warning") || xml.contains(":Warning>")
                || xml.contains("<Suggestion") || xml.contains(":Suggestion>"))) {
            throw new IllegalArgumentException("Unrecognized OOPS! response; scan result unavailable.");
        }
        return out;
    }

    private static boolean isElementName(Element e) {
        String n = local(e);
        return n.equalsIgnoreCase("AffectedElement") || n.equalsIgnoreCase("hasAffectedElement");
    }

    private static List<Element> children(Element parent) {
        List<Element> out = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) out.add((Element) n);
        }
        return out;
    }

    private static List<Element> descendants(Element parent) {
        List<Element> out = new ArrayList<>();
        NodeList all = parent.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) out.add((Element) all.item(i));
        return out;
    }

    private static String first(Element parent, String... names) {
        NodeList all = parent.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            for (String name : names) {
                if (local(element).equalsIgnoreCase(name)) {
                    return element.getTextContent().trim();
                }
            }
        }
        return "";
    }

    private static String local(Node node) {
        String name = node.getLocalName();
        if (name == null) name = node.getNodeName();
        int colon = name.indexOf(':');
        return colon < 0 ? name : name.substring(colon + 1);
    }
}
