import com.example.protege.copilot.analysis.TurtleParseDiagnostic;

public final class TurtleDiagnosticSmoke {
    public static void main(String[] args) {
        String owlapi = "Problem parsing string:ontology5\nThe following parsers were tried:\n"
                + "Parser: org.semanticweb.owlapi.rdf.rdfxml.parser.RDFXMLParser@42\n"
                + "    Stack trace:\norg.xml.sax.SAXParseException: Content is not allowed\n"
                + "Parser: org.semanticweb.owlapi.rio.RioParserImpl : org.semanticweb.owlapi.formats.RioTurtleDocumentFormatFactory@42\n"
                + "    Stack trace:\norg.eclipse.rdf4j.rio.RDFParseException: Unexpected end of file        org.semanticweb.foo.X.bar(X.java:1)\n"
                + "Parser: org.semanticweb.owlapi.rdf.turtle.parser.TurtleOntologyParser@42\n"
                + "    Stack trace:\norg.semanticweb.owlapi.rdf.turtle.parser.ParseException: Encountered \" <ERROR> \"< \"\" at line 3, column 14.\n"
                + "Was expecting:\n    <FULLIRI> ...\n        org.semanticweb.owlapi.rdf.turtle.parser.TurtleOntologyParser.parse(X.java:1)\n"
                + "Parser: org.semanticweb.owlapi.oboformat.OBOFormatOWLAPIParser@42\n";
        String summary = TurtleParseDiagnostic.summarize(owlapi);
        if (!summary.contains("line 3, column 14") || !summary.contains("<FULLIRI>"))
            throw new AssertionError("Turtle-specific parser detail was lost: " + summary);
        if (summary.contains("SAXParseException") || summary.contains("OBOFormatOWLAPIParser"))
            throw new AssertionError("Unrelated format errors leaked: " + summary);
        String again = TurtleParseDiagnostic.summarize(summary);
        if (!again.equals(summary)) throw new AssertionError("Compact error is not stable");
        String rio = TurtleParseDiagnostic.summarize("Parser: org.semanticweb.owlapi.rio.RioParserImpl : org.semanticweb.owlapi.formats.RioTurtleDocumentFormatFactory@42\n"
                + "    Stack trace:\norg.eclipse.rdf4j.rio.RDFParseException: Unexpected end of file        org.semanticweb.foo.X.bar(X.java:1)");
        if (!rio.contains("Unexpected end of file")) throw new AssertionError("Rio Turtle fallback failed: " + rio);
        System.out.println("TURTLE-SPECIFIC PARSER DIAGNOSTIC PASSED");
    }
}
