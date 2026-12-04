package org.semanticweb.owlapi.profiles;
import java.util.*;
public final class OWLProfileReport {
 private final List<OWLProfileViolation> violations;
 public OWLProfileReport(List<OWLProfileViolation> v) { this.violations=v; }
 public List<OWLProfileViolation> getViolations() { return violations; }
}
