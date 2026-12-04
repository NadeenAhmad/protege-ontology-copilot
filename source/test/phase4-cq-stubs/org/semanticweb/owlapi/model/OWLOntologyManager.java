package org.semanticweb.owlapi.model;
import java.io.OutputStream;
public interface OWLOntologyManager {
    void saveOntology(OWLOntology ontology, OutputStream stream) throws Exception;
}
