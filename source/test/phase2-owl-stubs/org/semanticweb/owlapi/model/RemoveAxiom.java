package org.semanticweb.owlapi.model;
public final class RemoveAxiom extends OWLOntologyChange {
 private final OWLAxiom axiom;
 public RemoveAxiom(OWLOntology o, OWLAxiom axiom) { super(o); this.axiom=axiom; }
 public OWLAxiom getAxiom() { return axiom; }
}
