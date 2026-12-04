package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Small OWLAPI compatibility helpers for the OWLAPI bundled by Protégé 5.6.x.
 *
 * Avoid convenience methods that exist in some OWLAPI 4.x/5.x compile-time
 * artifacts but are missing from particular Protégé distributions.  The
 * primitive getAxioms() API is stable across the versions we support.
 */
public final class OwlApiCompat {
    private OwlApiCompat() {
    }

    /** Returns annotation assertion axioms whose subject is the supplied IRI. */
    public static Set<OWLAnnotationAssertionAxiom> annotationAssertions(
            OWLOntology ontology, IRI subject) {
        Set<OWLAnnotationAssertionAxiom> matches = new LinkedHashSet<>();
        if (ontology == null || subject == null) {
            return matches;
        }
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (!(axiom instanceof OWLAnnotationAssertionAxiom)) {
                continue;
            }
            OWLAnnotationAssertionAxiom annotation = (OWLAnnotationAssertionAxiom) axiom;
            if (subject.equals(annotation.getSubject())) {
                matches.add(annotation);
            }
        }
        return matches;
    }

    /**
     * Returns axioms whose OWL signature contains the supplied entity.
     *
     * Protégé 5.6.x distributions have shipped with slightly different OWLAPI
     * binaries.  In particular, OWLOntology#getReferencingAxioms(OWLObject) is
     * not available in every 5.6.x runtime even when it exists in the Maven
     * compile-time API.  Filtering the primitive getAxioms() result by each
     * axiom's signature is slower but binary-compatible and entirely adequate
     * for the bounded Copilot context we build here.
     */
    public static Set<OWLAxiom> referencingAxioms(
            OWLOntology ontology, OWLEntity entity) {
        Set<OWLAxiom> matches = new LinkedHashSet<>();
        if (ontology == null || entity == null) {
            return matches;
        }
        for (OWLAxiom axiom : ontology.getAxioms()) {
            if (axiom.getSignature().contains(entity)) {
                matches.add(axiom);
            }
        }
        return matches;
    }
}
