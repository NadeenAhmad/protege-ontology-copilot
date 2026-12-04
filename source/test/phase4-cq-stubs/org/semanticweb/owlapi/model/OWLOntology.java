package org.semanticweb.owlapi.model;
import java.util.Set; public interface OWLOntology { Set<OWLClass> getClassesInSignature(); Set<OWLObjectProperty> getObjectPropertiesInSignature(); Set<OWLDataProperty> getDataPropertiesInSignature(); Set<OWLAxiom> getAxioms(); default OWLOntologyManager getOWLOntologyManager() { throw new UnsupportedOperationException("test-only"); } }
