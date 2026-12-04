package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CandidateConcept;
import com.example.protege.copilot.model.CandidateRelationship;
import com.example.protege.copilot.model.ExtractionResult;

import org.semanticweb.owlapi.model.OWLAnnotation;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.search.EntitySearcher;

/**
 * Loads what is already in the active ontology into the candidate tables, so the
 * Analysis tab can edit existing entities rather than only proposing new ones.
 *
 * Entities loaded this way carry their IRI, which is what lets the apply step
 * rewrite an {@code rdfs:label} in place instead of minting a duplicate class.
 */
public final class OntologyEntityLoader {

    private OntologyEntityLoader() {
    }

    /** Replaces the extraction result with the ontology's own classes and properties. */
    public static void load(OWLOntology ontology, OWLDataFactory factory,
                            ExtractionResult result) {
        result.clear();
        result.setProducedBy("the open ontology");

        for (OWLClass owlClass : ontology.getClassesInSignature()) {
            if (owlClass.isOWLThing() || owlClass.isOWLNothing()) {
                continue;
            }
            CandidateConcept concept = new CandidateConcept(
                    label(owlClass, ontology, factory),
                    comment(owlClass, ontology, factory),
                    owlClass.getIRI().toString(),
                    "already in the ontology",
                    OwlApiCompat.referencingAxioms(ontology, owlClass).size());
            concept.setExistingIri(owlClass.getIRI().toString());
            result.addConcept(concept);
        }

        for (OWLObjectProperty property : ontology.getObjectPropertiesInSignature()) {
            String domain = firstClassLabel(
                    EntitySearcher.getDomains(property, ontology), ontology, factory);
            String range = firstClassLabel(
                    EntitySearcher.getRanges(property, ontology), ontology, factory);
            CandidateRelationship relationship = new CandidateRelationship(
                    domain.isEmpty() ? "(any)" : domain,
                    label(property, ontology, factory),
                    range.isEmpty() ? "(any)" : range,
                    property.getIRI().toString(),
                    "already in the ontology");
            relationship.setExistingIri(property.getIRI().toString());
            result.addRelationship(relationship);
        }

        result.sortConceptsBySupport();
        result.setSummary("Loaded " + result.concepts().size() + " class(es) and "
                + result.relationships().size() + " object propert"
                + (result.relationships().size() == 1 ? "y" : "ies")
                + " from the open ontology.\n\n"
                + "Edit the Concept or Predicate cells to rename an entity — that rewrites its "
                + "rdfs:label in place, it does not create a duplicate. Tick the rows you "
                + "changed, then apply. Untouched rows are skipped even if ticked.");
    }

    /** rdfs:label if there is one, else the IRI fragment. */
    private static String label(OWLEntity entity, OWLOntology ontology, OWLDataFactory factory) {
        for (OWLAnnotation annotation
                : EntitySearcher.getAnnotations(entity, ontology, factory.getRDFSLabel())) {
            if (annotation.getValue() instanceof OWLLiteral) {
                String literal = ((OWLLiteral) annotation.getValue()).getLiteral().trim();
                if (!literal.isEmpty()) {
                    return literal;
                }
            }
        }
        return fragment(entity.getIRI().toString());
    }

    private static String comment(OWLEntity entity, OWLOntology ontology, OWLDataFactory factory) {
        for (OWLAnnotation annotation
                : EntitySearcher.getAnnotations(entity, ontology, factory.getRDFSComment())) {
            if (annotation.getValue() instanceof OWLLiteral) {
                return ((OWLLiteral) annotation.getValue()).getLiteral().trim();
            }
        }
        return "";
    }

    /** Label of the first named class in a domain/range collection. */
    private static String firstClassLabel(Iterable<?> expressions, OWLOntology ontology,
                                          OWLDataFactory factory) {
        for (Object expression : expressions) {
            if (expression instanceof OWLClass) {
                return label((OWLClass) expression, ontology, factory);
            }
        }
        return "";
    }

    private static String fragment(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }
}
