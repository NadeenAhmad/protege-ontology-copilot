package org.semanticweb.owlapi.apibinding;
import java.util.*;
import org.semanticweb.owlapi.model.*;
public final class OWLManager {
 private OWLManager() {}
 public static FakeManager createOWLOntologyManager() { return new FakeManager(); }
 public static final class FakeManager {
   public OWLOntology createOntology(Set<OWLAxiom> axioms) { return new OWLOntology(axioms.toArray(new OWLAxiom[0])); }
 }
}
