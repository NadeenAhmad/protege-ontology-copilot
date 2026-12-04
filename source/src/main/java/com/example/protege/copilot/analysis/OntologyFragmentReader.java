package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotation;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads an ontology the user wants to reuse, <b>without</b> touching their active
 * ontology.
 *
 * Everything happens in a private {@link OWLOntologyManager}, so loading a 50k-axiom
 * upper ontology to look at it cannot accidentally merge it into the work in
 * progress. Importing is a separate, explicit decision the user makes later.
 */
public final class OntologyFragmentReader {

    /** What we learned about a supplied ontology. */
    public static final class Report {
        private final boolean loaded;
        private final String message;
        private final List<String> classLabels = new ArrayList<>();
        private final List<String> objectPropertyLabels = new ArrayList<>();
        private final List<String> dataPropertyLabels = new ArrayList<>();
        private int axiomCount;
        private String ontologyIri = "";

        Report(boolean loaded, String message) {
            this.loaded = loaded;
            this.message = message;
        }

        public boolean isLoaded() {
            return loaded;
        }

        public String message() {
            return message;
        }

        public List<String> classLabels() {
            return classLabels;
        }

        public List<String> objectPropertyLabels() {
            return objectPropertyLabels;
        }

        public List<String> dataPropertyLabels() {
            return dataPropertyLabels;
        }

        public int axiomCount() {
            return axiomCount;
        }

        public String ontologyIri() {
            return ontologyIri;
        }

        /** Multi-line description for the Inputs tab. */
        public String render() {
            if (!loaded) {
                return message;
            }
            StringBuilder out = new StringBuilder();
            out.append("Loaded read-only into a private manager — your active ontology is untouched.\n\n");
            if (!ontologyIri.isEmpty()) {
                out.append("Ontology IRI: ").append(ontologyIri).append('\n');
            }
            out.append("Axioms: ").append(axiomCount).append('\n');
            out.append("Classes: ").append(classLabels.size())
               .append("   Object properties: ").append(objectPropertyLabels.size())
               .append("   Data properties: ").append(dataPropertyLabels.size())
               .append("\n\n");
            appendSample(out, "Classes", classLabels);
            appendSample(out, "Object properties", objectPropertyLabels);
            appendSample(out, "Data properties", dataPropertyLabels);
            return out.toString();
        }

        private static void appendSample(StringBuilder out, String heading, List<String> values) {
            if (values.isEmpty()) {
                return;
            }
            out.append(heading).append(":\n");
            int limit = Math.min(values.size(), 40);
            for (int i = 0; i < limit; i++) {
                out.append("  • ").append(values.get(i)).append('\n');
            }
            if (values.size() > limit) {
                out.append("  … and ").append(values.size() - limit).append(" more\n");
            }
            out.append('\n');
        }
    }

    private OntologyFragmentReader() {
    }

    /** Loads and summarises an ontology file. Never throws. */
    public static Report read(File file) {
        if (file == null || !file.isFile()) {
            return new Report(false, "No readable file at that path.");
        }
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        try {
            OWLOntology ontology = manager.loadOntologyFromOntologyDocument(file);
            Report report = new Report(true, "Loaded.");
            report.axiomCount = ontology.getAxiomCount();
            // OWL API 4 returns Guava's Optional here, not java.util.Optional.
            // `var` sidesteps having to name which one and keeps this source
            // compiling against either.
            var iri = ontology.getOntologyID().getOntologyIRI();
            report.ontologyIri = iri.isPresent() ? iri.get().toString() : "(anonymous)";

            for (OWLClass entity : ontology.getClassesInSignature()) {
                if (!entity.isOWLThing() && !entity.isOWLNothing()) {
                    report.classLabels.add(describe(entity, ontology, manager));
                }
            }
            for (OWLObjectProperty entity : ontology.getObjectPropertiesInSignature()) {
                report.objectPropertyLabels.add(describe(entity, ontology, manager));
            }
            for (OWLDataProperty entity : ontology.getDataPropertiesInSignature()) {
                report.dataPropertyLabels.add(describe(entity, ontology, manager));
            }
            report.classLabels.sort(String.CASE_INSENSITIVE_ORDER);
            report.objectPropertyLabels.sort(String.CASE_INSENSITIVE_ORDER);
            report.dataPropertyLabels.sort(String.CASE_INSENSITIVE_ORDER);
            return report;
        } catch (OWLOntologyCreationException e) {
            return new Report(false, "Could not parse that file as OWL/RDF.\n\n"
                    + String.valueOf(e.getMessage()));
        } catch (RuntimeException e) {
            return new Report(false, "Unexpected problem reading that ontology: "
                    + String.valueOf(e.getMessage()));
        }
    }

    /** Prefers rdfs:label, falling back to the IRI fragment. */
    private static String describe(OWLEntity entity, OWLOntology ontology,
                                   OWLOntologyManager manager) {
        OWLAnnotationProperty label = manager.getOWLDataFactory().getRDFSLabel();
        for (OWLAnnotation annotation : org.semanticweb.owlapi.search.EntitySearcher
                .getAnnotations(entity, ontology, label)) {
            if (annotation.getValue() instanceof OWLLiteral) {
                String literal = ((OWLLiteral) annotation.getValue()).getLiteral().trim();
                if (!literal.isEmpty()) {
                    return literal;
                }
            }
        }
        String iri = entity.getIRI().toString();
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }
}
