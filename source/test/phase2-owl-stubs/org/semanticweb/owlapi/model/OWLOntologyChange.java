package org.semanticweb.owlapi.model;
public class OWLOntologyChange {
 private final OWLOntology ontology;
 public OWLOntologyChange(OWLOntology ontology) { this.ontology=ontology; }
 public OWLOntology getOntology() { return ontology; }
}
