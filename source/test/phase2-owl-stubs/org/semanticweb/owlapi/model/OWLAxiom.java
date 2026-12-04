package org.semanticweb.owlapi.model;
public final class OWLAxiom {
 private final String id;
 public OWLAxiom(String id) { this.id=id; }
 public String id() { return id; }
 @Override public boolean equals(Object o) { return o instanceof OWLAxiom && id.equals(((OWLAxiom)o).id); }
 @Override public int hashCode() { return id.hashCode(); }
}
