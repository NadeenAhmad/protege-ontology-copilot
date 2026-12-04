package org.semanticweb.owlapi.model;
public final class AddAxiom extends OWLOntologyChange {
 private final OWLAxiom axiom;
 public AddAxiom(OWLOntology o, OWLAxiom axiom) { super(o); this.axiom=axiom; }
 public OWLAxiom getAxiom() { return axiom; }
}
