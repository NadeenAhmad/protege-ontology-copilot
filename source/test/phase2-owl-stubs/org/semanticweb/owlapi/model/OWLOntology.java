package org.semanticweb.owlapi.model;
import java.util.*;
public final class OWLOntology {
 private final Set<OWLAxiom> axioms = new LinkedHashSet<>();
 private final Set<OWLOntology> imported = new LinkedHashSet<>();
 public OWLOntology(OWLAxiom... axioms) { this.axioms.addAll(Arrays.asList(axioms)); }
 public void include(OWLOntology other) { imported.add(other); }
 public void assertAxiom(OWLAxiom axiom) { axioms.add(axiom); }
 public void removeAssertedAxiom(OWLAxiom axiom) { axioms.remove(axiom); }
 public Set<OWLAxiom> getAxioms() { return Collections.unmodifiableSet(axioms); }
 public Set<OWLOntology> getImportsClosure() {
    Set<OWLOntology> result = new LinkedHashSet<>(); collect(this,result); return result;
 }
 private static void collect(OWLOntology o, Set<OWLOntology> out) {
   if (out.add(o)) for (OWLOntology child : o.imported) collect(child,out);
 }
}
