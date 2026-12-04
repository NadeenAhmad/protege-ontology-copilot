package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.LlmClient;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Since 0.9.28, offline: the plain cause of "used as both a link and a value", the two one-click fixes, and the cause
 * in NeOn-GPT's repair request and RIGOR-Lite's retry message (unchanged when there is no such problem).
 */
public final class DraftProblemSmoke {
    private static int passed;

    private static void ok(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
        passed++;
    }

    static final String NS = "http://example.org/bikes#";
    static final String HEAD = "@prefix : <" + NS + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
            + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
            + ":DockingStation a owl:Class .\n:Location a owl:Class .\n";
    /** A line from a NeOn-GPT draft (gpt-4o-mini): a link whose range is xsd:string. */
    static final String LINK_TEXT = HEAD + ":hasLocation a owl:ObjectProperty ; rdfs:domain :DockingStation ; "
            + "rdfs:range xsd:string ; rdfs:label \"has location\" .\n";

    static Set<OWLAxiom> axioms(String turtle) {
        OntologyGenerator.Result r = OntologyGenerator.parseOffline(turtle);
        if (!r.isParsed()) throw new AssertionError("fixture must parse: " + r.error());
        return r.ontology().getAxioms();
    }

    static List<String> blockers(Set<OWLAxiom> axioms) throws Exception {
        OWLOntology o = OWLManager.createOWLOntologyManager().createOntology(axioms);
        return DraftQualityValidator.evaluate(o, NS, false).blockers();
    }

    public static void main(String[] args) throws Exception {
        Set<OWLAxiom> linkText = axioms(LINK_TEXT);
        ok(!blockers(linkText).isEmpty() && blockers(linkText).get(0).startsWith("The same IRI is used as both"),
                "the basic check finds it (and names only the effect)");
        List<DraftProblemExplainer.Problem> found = DraftProblemExplainer.explain(linkText);
        ok(found.size() == 1 && found.get(0).cause() == DraftProblemExplainer.Problem.Cause.LINK_WITH_VALUE_RANGE,
                "the cause: a link with a value range");
        ok(found.get(0).plain().equals("hasLocation is a link to another thing, but its range xsd:string is a value "
                + "(text, number or date). OWL allows only one of the two."), "in plain words: " + found.get(0).plain());
        ok(found.get(0).forModel().startsWith("Cause: <" + NS + "hasLocation> is declared as owl:ObjectProperty, but its "
                + "rdfs:range xsd:string is a datatype."), "for a repair request, with the exact terms");

        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        IRI hasLocation = IRI.create(NS + "hasLocation");
        Set<OWLAxiom> asLink = DraftProblemExplainer.keepAsLink(linkText, hasLocation, df);
        ok(blockers(asLink).isEmpty(), "Keep as link: the basic check finds no problem any more: " + blockers(asLink));
        ok(asLink.contains(df.getOWLObjectPropertyDomainAxiom(df.getOWLObjectProperty(hasLocation),
                df.getOWLClass(IRI.create(NS + "DockingStation")))), "the link keeps its domain");
        ok(countType(asLink, AxiomType.DATA_PROPERTY_RANGE) == 0, "and loses the text range");
        ok(asLink.stream().anyMatch(a -> a.getAxiomType() == AxiomType.ANNOTATION_ASSERTION), "its label stays");
        Set<OWLAxiom> asValue = DraftProblemExplainer.keepAsValue(linkText, hasLocation, df);
        ok(blockers(asValue).isEmpty(), "Keep as value: no problem any more: " + blockers(asValue));
        ok(asValue.contains(df.getOWLDataPropertyDomainAxiom(df.getOWLDataProperty(hasLocation),
                df.getOWLClass(IRI.create(NS + "DockingStation")))), "the value gets the domain");
        ok(asValue.contains(df.getOWLDataPropertyRangeAxiom(df.getOWLDataProperty(hasLocation),
                df.getOWLDatatype(IRI.create("http://www.w3.org/2001/XMLSchema#string")))), "and keeps xsd:string");
        ok(asValue.contains(df.getOWLDeclarationAxiom(df.getOWLDataProperty(hasLocation)))
                && countType(asValue, AxiomType.OBJECT_PROPERTY_DOMAIN) == 0, "declared as a value, no link parts");

        Set<OWLAxiom> valueClass = axioms(HEAD + ":address a owl:DatatypeProperty ; rdfs:range :Location .\n");
        List<DraftProblemExplainer.Problem> v = DraftProblemExplainer.explain(valueClass);
        ok(v.size() == 1 && v.get(0).cause() == DraftProblemExplainer.Problem.Cause.VALUE_WITH_CLASS_RANGE
                        && v.get(0).plain().startsWith("address is a value (text, number or date), but its range Location is a class"),
                "a value with a class range: " + (v.isEmpty() ? "none" : v.get(0).plain()));
        Set<OWLAxiom> both = axioms(HEAD + ":p a owl:ObjectProperty , owl:DatatypeProperty .\n");
        List<DraftProblemExplainer.Problem> b = DraftProblemExplainer.explain(both);
        ok(b.size() == 1 && b.get(0).cause() == DraftProblemExplainer.Problem.Cause.DECLARED_BOTH, "declared as both");
        Set<OWLAxiom> clean = axioms(HEAD + ":locatedAt a owl:ObjectProperty ; rdfs:range :Location .\n");
        ok(DraftProblemExplainer.explain(clean).isEmpty() && DraftProblemExplainer.causesForModel(clean).isEmpty(),
                "a clean draft has no cause line");

        // NeOn-GPT's repair request now names the cause.
        AtomicReference<String> asked = new AtomicReference<>("");
        LlmClient model = new LlmClient() {
            @Override public String complete(String system, String user) {
                asked.set(user);
                return LINK_TEXT;
            }
            @Override public String previewRequestBody(String system, String user) { return ""; }
            @Override public String describeDestination() { return "fake"; }
        };
        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        NeonAutoRepair.run(OntologyGenerator.parseOffline(LINK_TEXT), target, null, NS, "Bike sharing", model);
        ok(asked.get().contains("Cause: <" + NS + "hasLocation> is declared as owl:ObjectProperty, but its rdfs:range "
                + "xsd:string is a datatype."), "NeOn-GPT's repair request names the cause");
        ok(asked.get().contains("The same IRI is used as both"), "next to the checks' own words, which stay");

        // RIGOR-Lite's retry message: the same cause; without such a property, the same text as before.
        List<String> errors = Arrays.asList("Property " + NS + "hasLocation has 1 domains, 0 ranges, expected exactly 1");
        String hint = RigorLiteGenerator.validationHint(errors, linkText);
        ok(hint.contains("Fix ALL of these structural errors:\n- Property") && hint.contains("Cause: <" + NS + "hasLocation>")
                && hint.endsWith("\nReturn only corrected Turtle."), "RIGOR-Lite's retry message names the cause");
        ok(RigorLiteGenerator.validationHint(errors, clean).equals("The previous fragment failed RIGOR's deterministic "
                + "graph validation. Fix ALL of these structural errors:\n- " + errors.get(0) + "\nReturn only corrected Turtle."),
                "without such a property RIGOR-Lite's message is exactly as before");
        System.out.println("DRAFT PROBLEM CAUSES AND FIXES: " + passed + " assertions passed");
    }

    private static long countType(Set<OWLAxiom> axioms, AxiomType<?> type) {
        return axioms.stream().filter(a -> a.getAxiomType() == type).count();
    }
}
