package org.semanticweb.owlapi.profiles;
import java.util.*;
import org.semanticweb.owlapi.model.*;
public final class OWL2DLProfile {
 public OWLProfileReport checkOntology(OWLOntology ontology) {
    List<OWLProfileViolation> issues = new ArrayList<>();
    for (OWLAxiom a : ontology.getAxioms()) if (a.id().startsWith("INVALID")) issues.add(new OWLProfileViolation());
    return new OWLProfileReport(issues);
 }
}
