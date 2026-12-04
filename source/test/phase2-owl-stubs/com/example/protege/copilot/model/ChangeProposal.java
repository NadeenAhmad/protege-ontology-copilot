package com.example.protege.copilot.model;
import org.semanticweb.owlapi.model.*;
import java.util.*;
public final class ChangeProposal {
 private final OWLOntology ontology;
 private final List<OWLOntologyChange> selected;
 public ChangeProposal(OWLOntology ontology, OWLOntologyChange... selected){
    this.ontology=ontology;this.selected=Arrays.asList(selected);
 }
 public OWLOntology targetOntology(){return ontology;}
 public List<OWLOntologyChange> selectedOntologyChanges(){return selected;}
}
