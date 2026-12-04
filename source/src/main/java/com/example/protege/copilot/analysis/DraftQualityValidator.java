package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLNamedIndividual;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Phase-5 quality gate for generated drafts.
 *
 * <p>This does not try to decide whether the ontology is scientifically correct.
 * It catches deterministic failure modes that a review UI should never present as
 * a healthy generation: annotation-only output, object/data-property IRI collisions,
 * missing structural relations, or ignoring the requested namespace.</p>
 */
public final class DraftQualityValidator {

    private DraftQualityValidator() {
    }

    public static DraftQualityReport evaluate(OWLOntology ontology,
                                              String expectedBaseIri,
                                              boolean syntaxWasRepaired) {
        List<String> warnings = new ArrayList<>();
        List<String> blockers = new ArrayList<>();
        if (ontology == null) {
            blockers.add("No parsed ontology is available to validate.");
            return new DraftQualityReport(0, 0, 0, 0, 0, 0, 0, warnings, blockers);
        }

        int axioms = ontology.getAxiomCount();
        int classes = countDomainClasses(ontology);
        int objectProperties = countObjectProperties(ontology);
        int dataProperties = countDataProperties(ontology);
        int individuals = countIndividuals(ontology);
        int logicalAxioms = ontology.getLogicalAxiomCount();
        int annotationAssertions = ontology.getAxioms(AxiomType.ANNOTATION_ASSERTION).size();
        int structuralEntities = classes + objectProperties + dataProperties;

        if (axioms == 0) {
            blockers.add("The generated draft contains no OWL axioms.");
        }
        if (structuralEntities == 0) {
            blockers.add("The draft contains 0 classes and 0 object/data properties. "
                    + "It parsed, but it is not a usable generated ontology structure.");
        }
        if (structuralEntities > 0 && logicalAxioms == 0) {
            warnings.add("The draft declares entities but contains no logical relationships or "
                    + "restrictions (for example SubClassOf, domain/range, or equivalence axioms).");
        }
        if (axioms > 0 && annotationAssertions * 100 >= axioms * 70) {
            warnings.add("Most generated axioms are annotations (" + annotationAssertions + " of "
                    + axioms + "). Check that the model generated actual OWL structure, not only labels/comments.");
        }
        if (syntaxWasRepaired) {
            warnings.add("The model output required deterministic Turtle syntax repair before OWLAPI could parse it.");
        }

        Set<IRI> objectIris = new HashSet<>();
        for (OWLObjectProperty property : ontology.getObjectPropertiesInSignature()) {
            if (!property.isOWLTopObjectProperty() && !property.isOWLBottomObjectProperty()) {
                objectIris.add(property.getIRI());
            }
        }
        Set<IRI> dataIris = new HashSet<>();
        for (OWLDataProperty property : ontology.getDataPropertiesInSignature()) {
            if (!property.isOWLTopDataProperty() && !property.isOWLBottomDataProperty()) {
                dataIris.add(property.getIRI());
            }
        }
        Set<IRI> collisions = new HashSet<>(objectIris);
        collisions.retainAll(dataIris);
        if (!collisions.isEmpty()) {
            blockers.add("The same IRI is used as both an object property and a data property: "
                    + joinIris(collisions) + ". OWL 2 DL does not permit that property punning.");
        }

        // A class or property minted in a W3C namespace (rdfs:Animal) is reserved
        // vocabulary in OWL 2 DL; it almost always means a prefix such as ":" was bound
        // to the RDFS or OWL namespace.
        List<String> reserved = new ArrayList<>();
        for (OWLEntity entity : domainEntities(ontology)) {
            String iri = entity.getIRI().toString();
            if (isReservedIri(iri)) {
                reserved.add(iri);
            }
        }
        if (!reserved.isEmpty()) {
            blockers.add(reserved.size() + " generated class(es)/propert(ies) are minted in a "
                    + "reserved W3C namespace, e.g. " + reserved.get(0) + ". A prefix was "
                    + "probably bound to the RDF, RDFS, OWL or XSD namespace.");
        }

        // The OWL API names class expressions it cannot read Error1, Error2, ...;
        // GeneratedProposalBuilder never offers axioms that mention them.
        int placeholderAxioms = placeholderAxiomCount(ontology);
        if (placeholderAxioms > 0) {
            warnings.add(placeholderAxioms + " axiom(s) refer to a class expression the OWL API "
                    + "could not interpret (placeholders in " + PLACEHOLDER_NAMESPACE
                    + ", often an owl:unionOf over undeclared classes). They are left out of the "
                    + "review.");
        }

        String base = expectedBaseIri == null ? "" : expectedBaseIri.trim();
        if (!base.isEmpty() && structuralEntities > 0) {
            int local = 0;
            int external = 0;
            List<String> examples = new ArrayList<>();
            for (OWLEntity entity : domainEntities(ontology)) {
                String iri = entity.getIRI().toString();
                if (iri.startsWith(base)) {
                    local++;
                } else {
                    external++;
                    if (examples.size() < 4) {
                        examples.add(iri);
                    }
                }
            }
            if (local == 0 && external > 0) {
                blockers.add("The generated structural entities ignore the requested active-ontology namespace "
                        + base + ". Example: " + examples.get(0));
            } else if (external > 0) {
                warnings.add(external + " generated structural entity/entities use an external namespace. "
                        + "Review whether reuse was intentional. Example: " + examples.get(0));
            }
        }

        return new DraftQualityReport(axioms, classes, objectProperties, dataProperties,
                individuals, logicalAxioms, annotationAssertions, warnings, blockers);
    }

    /** Where the OWL API puts placeholders for class expressions it could not read. */
    public static final String PLACEHOLDER_NAMESPACE = "http://org.semanticweb.owlapi/error#";

    private static final String[] RESERVED_NAMESPACES = {
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "http://www.w3.org/2000/01/rdf-schema#",
            "http://www.w3.org/2002/07/owl#",
            "http://www.w3.org/2001/XMLSchema#"
    };

    /** True when the IRI is in the RDF, RDFS, OWL or XSD namespace. */
    public static boolean isReservedIri(String iri) {
        for (String namespace : RESERVED_NAMESPACES) {
            if (iri.startsWith(namespace)) {
                return true;
            }
        }
        return false;
    }

    /** True when the axiom mentions an OWL API parse placeholder. */
    public static boolean mentionsPlaceholder(org.semanticweb.owlapi.model.OWLAxiom axiom) {
        for (OWLEntity entity : axiom.getSignature()) {
            if (entity.getIRI().toString().startsWith(PLACEHOLDER_NAMESPACE)) {
                return true;
            }
        }
        return false;
    }

    private static int placeholderAxiomCount(OWLOntology ontology) {
        int count = 0;
        for (org.semanticweb.owlapi.model.OWLAxiom axiom : ontology.getAxioms()) {
            if (mentionsPlaceholder(axiom)) {
                count++;
            }
        }
        return count;
    }

    private static int countDomainClasses(OWLOntology ontology) {
        int count = 0;
        for (OWLClass entity : ontology.getClassesInSignature()) {
            if (!entity.isOWLThing() && !entity.isOWLNothing()) count++;
        }
        return count;
    }

    private static int countObjectProperties(OWLOntology ontology) {
        int count = 0;
        for (OWLObjectProperty entity : ontology.getObjectPropertiesInSignature()) {
            if (!entity.isOWLTopObjectProperty() && !entity.isOWLBottomObjectProperty()) count++;
        }
        return count;
    }

    private static int countDataProperties(OWLOntology ontology) {
        int count = 0;
        for (OWLDataProperty entity : ontology.getDataPropertiesInSignature()) {
            if (!entity.isOWLTopDataProperty() && !entity.isOWLBottomDataProperty()) count++;
        }
        return count;
    }

    private static int countIndividuals(OWLOntology ontology) {
        int count = 0;
        for (OWLNamedIndividual ignored : ontology.getIndividualsInSignature()) count++;
        return count;
    }

    private static List<OWLEntity> domainEntities(OWLOntology ontology) {
        List<OWLEntity> entities = new ArrayList<>();
        for (OWLClass entity : ontology.getClassesInSignature()) {
            if (!entity.isOWLThing() && !entity.isOWLNothing()) entities.add(entity);
        }
        for (OWLObjectProperty entity : ontology.getObjectPropertiesInSignature()) {
            if (!entity.isOWLTopObjectProperty() && !entity.isOWLBottomObjectProperty()) entities.add(entity);
        }
        for (OWLDataProperty entity : ontology.getDataPropertiesInSignature()) {
            if (!entity.isOWLTopDataProperty() && !entity.isOWLBottomDataProperty()) entities.add(entity);
        }
        return entities;
    }

    private static String joinIris(Set<IRI> iris) {
        StringBuilder out = new StringBuilder();
        for (IRI iri : iris) {
            if (out.length() > 0) out.append(", ");
            out.append(iri);
        }
        return out.toString();
    }
}
