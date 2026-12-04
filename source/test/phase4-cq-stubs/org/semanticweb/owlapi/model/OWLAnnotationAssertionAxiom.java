package org.semanticweb.owlapi.model;
public interface OWLAnnotationAssertionAxiom extends OWLAxiom { Object getSubject(); OWLAnnotationProperty getProperty(); Object getValue(); }
