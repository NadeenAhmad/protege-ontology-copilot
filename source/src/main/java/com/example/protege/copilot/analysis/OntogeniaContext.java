package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the open ontology already holds, as the revised Ontogenia prompt's "previous
 * output" for the first call: new competency questions then build on its classes
 * instead of starting a parallel hierarchy. A compact list, not the whole ontology.
 */
public final class OntogeniaContext {

    private static final int MAX_LINES = 300;

    private OntogeniaContext() { }

    /** Empty when the ontology is empty or absent. */
    public static String existingSummary(OWLOntology ontology) {
        if (ontology == null || ontology.getAxiomCount() == 0) return "";
        Map<String, List<String>> parents = new LinkedHashMap<>();
        Map<String, String> domains = new LinkedHashMap<>();
        Map<String, String> ranges = new LinkedHashMap<>();
        Map<IRI, String> labels = new LinkedHashMap<>();
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                    parents.computeIfAbsent(sub.getSubClass().asOWLClass().getIRI().toString(), k -> new ArrayList<>())
                            .add(sub.getSuperClass().asOWLClass().getIRI().toString());
                }
            } else if (axiom instanceof OWLObjectPropertyDomainAxiom) {
                OWLObjectPropertyDomainAxiom d = (OWLObjectPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous() && !d.getDomain().isAnonymous())
                    domains.put(d.getProperty().asOWLObjectProperty().getIRI().toString(), d.getDomain().asOWLClass().getIRI().toString());
            } else if (axiom instanceof OWLObjectPropertyRangeAxiom) {
                OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) axiom;
                if (!r.getProperty().isAnonymous() && !r.getRange().isAnonymous())
                    ranges.put(r.getProperty().asOWLObjectProperty().getIRI().toString(), r.getRange().asOWLClass().getIRI().toString());
            } else if (axiom instanceof OWLDataPropertyDomainAxiom) {
                OWLDataPropertyDomainAxiom d = (OWLDataPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous() && !d.getDomain().isAnonymous())
                    domains.put(d.getProperty().asOWLDataProperty().getIRI().toString(), d.getDomain().asOWLClass().getIRI().toString());
            } else if (axiom instanceof OWLAnnotationAssertionAxiom) {
                OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
                if (a.getProperty().isLabel() && a.getSubject() instanceof IRI && a.getValue() instanceof OWLLiteral)
                    labels.putIfAbsent((IRI) a.getSubject(), ((OWLLiteral) a.getValue()).getLiteral());
            }
        }
        StringBuilder out = new StringBuilder("The ontology being extended already has these classes "
                + "and properties; reuse them and attach new classes under them:\n");
        int lines = 0;
        for (OWLClass cls : ontology.getClassesInSignature()) {
            if (cls.isBuiltIn()) continue;
            if (lines++ == MAX_LINES) { out.append("…\n"); break; }
            String iri = cls.getIRI().toString();
            out.append("<").append(iri).append(">");
            String label = labels.get(cls.getIRI());
            if (label != null) out.append(" \"").append(label).append('"');
            List<String> up = parents.get(iri);
            if (up != null) out.append(" subClassOf ").append(String.join(", ", wrap(up)));
            out.append('\n');
        }
        for (org.semanticweb.owlapi.model.OWLEntity property : properties(ontology)) {
            if (lines++ == MAX_LINES) { out.append("…\n"); break; }
            String iri = property.getIRI().toString();
            out.append("<").append(iri).append("> ")
                    .append(property.isOWLObjectProperty() ? "object property" : "data property");
            if (domains.containsKey(iri)) out.append(" domain <").append(domains.get(iri)).append('>');
            if (ranges.containsKey(iri)) out.append(" range <").append(ranges.get(iri)).append('>');
            out.append('\n');
        }
        return out.toString();
    }

    /**
     * The draft's classes with no named superclass, in the draft or in the ontology it
     * extends: the places where a hierarchy may be missing (Horse under Herbivore but
     * Herbivore under nothing).
     */
    public static List<String> topLevelClasses(OWLOntology draft, OWLOntology existing) {
        List<String> out = new ArrayList<>();
        if (draft == null) return out;
        java.util.Set<OWLClass> placed = new java.util.HashSet<>();
        for (OWLOntology ontology : existing == null ? java.util.Collections.singletonList(draft)
                : java.util.Arrays.asList(draft, existing)) {
            for (OWLSubClassOfAxiom sub : ontology.getAxioms(org.semanticweb.owlapi.model.AxiomType.SUBCLASS_OF)) {
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isOWLThing()
                        && hasNamedPart(sub.getSuperClass())) {
                    placed.add(sub.getSubClass().asOWLClass());
                }
            }
            for (org.semanticweb.owlapi.model.OWLEquivalentClassesAxiom eq
                    : ontology.getAxioms(org.semanticweb.owlapi.model.AxiomType.EQUIVALENT_CLASSES)) {
                for (OWLClass named : eq.getNamedClasses()) {
                    for (org.semanticweb.owlapi.model.OWLClassExpression other : eq.getClassExpressions()) {
                        if (other.isAnonymous() && hasNamedPart(other)) placed.add(named);
                    }
                }
            }
        }
        for (OWLClass cls : draft.getClassesInSignature()) {
            if (!cls.isBuiltIn() && !placed.contains(cls)) out.add(ChangeExplainer.shortName(cls.getIRI()));
        }
        return out;
    }

    /** A named class, or an intersection with one (Animal and eats only Plant). */
    private static boolean hasNamedPart(org.semanticweb.owlapi.model.OWLClassExpression expression) {
        if (!expression.isAnonymous()) return !expression.isOWLThing();
        if (expression instanceof org.semanticweb.owlapi.model.OWLObjectIntersectionOf) {
            for (org.semanticweb.owlapi.model.OWLClassExpression part
                    : ((org.semanticweb.owlapi.model.OWLObjectIntersectionOf) expression).getOperands()) {
                if (!part.isAnonymous() && !part.isOWLThing()) return true;
            }
        }
        return false;
    }

    private static List<org.semanticweb.owlapi.model.OWLEntity> properties(OWLOntology ontology) {
        List<org.semanticweb.owlapi.model.OWLEntity> all = new ArrayList<>(ontology.getObjectPropertiesInSignature());
        all.addAll(ontology.getDataPropertiesInSignature());
        all.removeIf(org.semanticweb.owlapi.model.OWLEntity::isBuiltIn);
        return all;
    }

    private static List<String> wrap(List<String> iris) {
        List<String> out = new ArrayList<>();
        for (String iri : iris) out.add("<" + iri + ">");
        return out;
    }
}
