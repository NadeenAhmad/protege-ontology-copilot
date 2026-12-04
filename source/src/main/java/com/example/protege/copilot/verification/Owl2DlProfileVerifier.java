package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.profiles.OWL2DLProfile;
import org.semanticweb.owlapi.profiles.OWLProfileReport;
import org.semanticweb.owlapi.profiles.OWLProfileViolation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Formal OWL 2 DL profile check, not a reasoner or an LLM judgement. */
public final class Owl2DlProfileVerifier {
    public enum Status { PASS, VIOLATIONS, ERROR }
    public static final class Result {
        private final Status status;
        private final int violationCount;
        private final List<VerificationFinding> findings;
        private final String detail;
        private Result(Status status, int count, List<VerificationFinding> findings, String detail) {
            this.status = status;
            this.violationCount = count;
            this.findings = Collections.unmodifiableList(new ArrayList<>(findings));
            this.detail = detail;
        }
        public Status status() { return status; }
        public int violationCount() { return violationCount; }
        public List<VerificationFinding> findings() { return findings; }
        public String detail() { return detail; }
        public boolean passed() { return status == Status.PASS; }
    }
    private Owl2DlProfileVerifier() { }

    /** The axiom a violation is about, when OWLAPI reports one. */
    static Object axiomOf(Object violation) {
        try {
            return violation.getClass().getMethod("getAxiom").invoke(violation);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Title and explanation for an OWLAPI OWL 2 DL violation type, in plain words.
     * Unknown types get a generic text; the OWLAPI report is always shown as well.
     */
    public static String[] plain(String type) {
        String t = type == null ? "" : type;
        if (t.startsWith("UseOfUndeclared") || t.equals("UndeclaredEntityViolation")) {
            String what = t.replace("UseOfUndeclared", "").replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(java.util.Locale.ROOT);
            if (what.isEmpty() || t.equals("UndeclaredEntityViolation")) what = "entity";
            String article = what.matches("^[aeiou].*") ? "an " : "a ";
            return new String[]{Character.toUpperCase(article.charAt(0)) + article.substring(1) + what
                    + " is used but never declared",
                    "An axiom uses " + article + what + " that has no declaration (for example no "
                    + "'a owl:Class' or 'a owl:ObjectProperty' triple). Declare it, or check for a "
                    + "typo in its name."};
        }
        if (t.startsWith("UseOfNonSimpleProperty")) {
            return new String[]{"A transitive or chained property is used where OWL 2 DL forbids it",
                    "Properties that are transitive, have sub-property chains, or have such "
                    + "sub-properties are 'non-simple'. OWL 2 DL does not allow them in cardinality "
                    + "restrictions, functional, inverse-functional, irreflexive, asymmetric or "
                    + "disjoint-property axioms, or self restrictions. Drop one of the two "
                    + "characteristics or use a separate property."};
        }
        if (t.startsWith("UseOfReservedVocabulary")) {
            return new String[]{"A built-in IRI is used as a new entity",
                    "An rdf:, rdfs:, owl: or xsd: IRI is used as if it were your own class, property "
                    + "or individual. Use an IRI in your own namespace."};
        }
        switch (t) {
            case "IllegalPunning":
                return new String[]{"The same name is used for two incompatible kinds of entity",
                        "One IRI is used both as an object property and a data property (or "
                        + "annotation property), or as a class and a datatype. OWL 2 DL forbids this. "
                        + "Rename one of them."};
            case "DatatypeIRIAlsoUsedAsClassIRI":
                return new String[]{"A datatype IRI is also used as a class",
                        "The same IRI is used as a datatype and as a class. Rename one of them."};
            case "UseOfUnknownDatatype":
                return new String[]{"An unknown datatype is used",
                        "A literal or range uses a datatype outside the OWL 2 datatype map, for "
                        + "example xsd:date. Use a supported one such as xsd:dateTime or xsd:string."};
            case "LexicalNotInLexicalSpace":
                return new String[]{"A literal value does not fit its datatype",
                        "A value such as \"abc\"^^xsd:integer cannot be read as its declared datatype."};
            case "UseOfAnonymousIndividual":
                return new String[]{"A blank node is used as an individual where OWL 2 DL forbids it",
                        "Give the individual an IRI."};
            case "UseOfPropertyInChainCausesCycle":
                return new String[]{"Property chains form a cycle",
                        "Sub-property chains refer to each other in a loop, which OWL 2 DL forbids."};
            case "InsufficientOperands":
            case "InsufficientPropertyExpressions":
            case "InsufficientIndividuals":
            case "EmptyOneOfAxiom":
                return new String[]{"An expression has too few parts",
                        "For example an intersection, union, disjointness or enumeration with only "
                        + "one member. Add the missing members or remove the expression."};
            case "UseOfNonAbsoluteIRI":
            case "OntologyIRINotAbsolute":
            case "OntologyVersionIRINotAbsolute":
                return new String[]{"An IRI is not absolute",
                        "An IRI lacks a scheme such as http://; a missing or wrong @prefix/@base is "
                        + "the usual cause."};
            case "UseOfTopDataPropertyAsSubPropertyInSubPropertyAxiom":
                return new String[]{"owl:topDataProperty is used as a sub-property",
                        "OWL 2 DL does not allow owl:topDataProperty as a sub-property."};
            case "UseOfIllegalAxiom":
            case "UseOfIllegalClassExpression":
            case "UseOfIllegalDataRange":
            case "UseOfIllegalFacetRestriction":
                return new String[]{"A construct outside OWL 2 DL is used",
                        "The axiom uses a construct that OWL 2 DL does not allow in this position."};
            case "CycleInDatatypeDefinition":
            case "UseOfBuiltInDatatypeInDatatypeDefinition":
            case "UseOfDefinedDatatypeInDatatypeRestriction":
            case "UseOfDefinedDatatypeInLiteral":
                return new String[]{"A datatype definition is not allowed",
                        "A custom datatype definition is cyclic or redefines or misuses a datatype."};
            default:
                return new String[]{"OWL 2 DL violation",
                        "The ontology is outside OWL 2 DL here, so DL reasoners may refuse or "
                        + "misread it. The OWLAPI report below names the problem."};
        }
    }

    /**
     * The report without the OWL API's counter in an unnamed ontology's name ("urn:unnamed:ontology#ont4"
     * becomes "urn:unnamed:ontology#ont"), since 0.9.20. The number depends on how many ontologies the Java
     * process made before; NeOn-GPT's repair step passes this text to the model. Since 0.9.22 also without the
     * counter in an anonymous ontology's ID ({@code OntologyID(Anonymous-5)}), and without the time in a parser's
     * blank-node label ({@code _:genid-nodeid-node1k6kdh0e7x13} becomes {@code _:genid-nodeid-nodex13}) for blank
     * nodes that are not entities (entities are renamed on parsing).
     */
    public static String stable(String report) {
        return report.replaceAll("urn:unnamed:ontology#ont\\d+", "urn:unnamed:ontology#ont")
                .replaceAll("OntologyID\\(Anonymous-\\d+\\)", "OntologyID(Anonymous)")
                .replaceAll("(_:genid-nodeid-node)[0-9a-z]+x(\\d+)", "$1x$2");
    }

    public static Result check(OWLOntology snapshot) {
        if (snapshot == null) return new Result(Status.ERROR, 0, Collections.emptyList(), "Snapshot is null.");
        try {
            OWLProfileReport report = new OWL2DLProfile().checkOntology(snapshot);
            List<VerificationFinding> findings = new ArrayList<>();
            int count = 0;
            for (OWLProfileViolation violation : report.getViolations()) {
                count++;
                if (findings.size() < 100) {
                    String type = violation.getClass().getSimpleName();
                    String[] plain = plain(type);
                    Object axiom = axiomOf(violation);
                    VerificationFinding finding = new VerificationFinding("OWL 2 DL profile", "OWL2DL-" + count,
                            plain[0] + " (" + type + ")",
                            "What it means: " + plain[1]
                            + (axiom == null ? "" : "\nAxiom: " + stable(AxiomText.render(axiom)))
                            + "\nOWLAPI report: " + stable(String.valueOf(violation))
                            + "\nFormal violations cannot be waived. "
                            + "Correct the ontology and rerun verification.", false, true);
                    if (axiom != null) finding.relate(axiom);
                    findings.add(finding);
                }
            }
            return new Result(count == 0 ? Status.PASS : Status.VIOLATIONS,
                    count, findings, count > 100 ? "Showing first 100 of " + count + " violations." : "");
        } catch (RuntimeException ex) {
            return new Result(Status.ERROR, 0, Collections.emptyList(),
                    "Formal profile check failed: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }
}
