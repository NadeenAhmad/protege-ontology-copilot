package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.ui.ManchesterRenderer;

import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Turns a parsed generated ontology into human-level review rows. */
public final class GeneratedProposalBuilder {

    private GeneratedProposalBuilder() {
    }

    public static List<ProposedChange> build(OWLOntology generated, OWLOntology target) {
        List<ProposedChange> rows = new ArrayList<>();
        if (generated == null || target == null) {
            return rows;
        }

        Set<OWLAxiom> consumed = new HashSet<>();
        Map<IRI, List<OWLAnnotationAssertionAxiom>> annotationsBySubject = annotations(generated);

        // First make one logical row per declared entity, grouping its labels/comments.
        for (OWLDeclarationAxiom declaration : generated.getAxioms(org.semanticweb.owlapi.model.AxiomType.DECLARATION)) {
            OWLEntity entity = declaration.getEntity();
            List<OWLAxiom> grouped = new ArrayList<>();
            grouped.add(declaration);
            consumed.add(declaration);
            List<OWLAnnotationAssertionAxiom> annotations = annotationsBySubject.get(entity.getIRI());
            if (annotations != null) {
                grouped.addAll(annotations);
                consumed.addAll(annotations);
            }
            ProposedChange row = rowForAxioms(entitySummary(entity), grouped, target);
            if (row != null) {
                rows.add(row);
            }
        }

        // Then show structural axioms (subclass, domain/range, restrictions, etc.) individually.
        for (OWLAxiom axiom : generated.getAxioms()) {
            if (consumed.contains(axiom) || existsInTargetOrImports(target, axiom)) {
                continue;
            }
            List<OWLAxiom> singleton = new ArrayList<>();
            singleton.add(axiom);
            ProposedChange row = rowForAxioms(summariseAxiom(axiom), singleton, target);
            if (row != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    /**
     * Since 0.9.29: a revised draft (the OOPS! repair, a Keep fix) after the first one was applied. The ontology already
     * holds the applied draft, so add-rows alone could not take out the wrong axiom (e.g. a second domain): the rows add
     * what the revision adds and remove what it dropped from {@code applied}, if it is still in the ontology.
     */
    public static List<ProposedChange> buildRevisionOfApplied(OWLOntology revised, Set<OWLAxiom> applied,
                                                              OWLOntology target) {
        List<ProposedChange> rows = build(revised, target);
        if (revised == null || target == null || applied == null) return rows;
        Set<OWLAxiom> kept = new HashSet<>();
        for (OWLAxiom axiom : revised.getAxioms()) kept.add(axiom.getAxiomWithoutAnnotations());
        for (OWLAxiom axiom : applied) {
            if (kept.contains(axiom.getAxiomWithoutAnnotations()) || !target.containsAxiom(axiom)) continue;
            String rendered = ManchesterRenderer.render(axiom);
            List<OWLOntologyChange> removal = new ArrayList<>();
            removal.add(new org.semanticweb.owlapi.model.RemoveAxiom(target, axiom));
            rows.add(new ProposedChange(ProposedChange.Kind.REMOVE, "Take out: " + summariseAxiom(axiom), rendered,
                    "", "Remove axiom:\n" + rendered, removal));
        }
        return rows;
    }

    private static ProposedChange rowForAxioms(String summary,
                                               List<? extends OWLAxiom> axioms,
                                               OWLOntology target) {
        List<OWLOntologyChange> lowLevel = new ArrayList<>();
        StringBuilder formal = new StringBuilder();
        StringBuilder proposed = new StringBuilder();
        for (OWLAxiom axiom : axioms) {
            // Never offer an OWL API parse placeholder (Error1, ...) for the user's ontology.
            if (existsInTargetOrImports(target, axiom)
                    || DraftQualityValidator.mentionsPlaceholder(axiom)) {
                continue;
            }
            lowLevel.add(new AddAxiom(target, axiom));
            String rendered = ManchesterRenderer.render(axiom);
            if (formal.length() > 0) formal.append('\n');
            formal.append(rendered);
            if (proposed.length() > 0) proposed.append('\n');
            proposed.append(rendered);
        }
        if (lowLevel.isEmpty()) {
            return null;
        }
        return new ProposedChange(ProposedChange.Kind.ADD, summary, "",
                proposed.toString(), formal.toString(), lowLevel);
    }

    private static Map<IRI, List<OWLAnnotationAssertionAxiom>> annotations(OWLOntology ontology) {
        Map<IRI, List<OWLAnnotationAssertionAxiom>> result = new LinkedHashMap<>();
        for (OWLAnnotationAssertionAxiom axiom : ontology.getAxioms(
                org.semanticweb.owlapi.model.AxiomType.ANNOTATION_ASSERTION)) {
            if (!(axiom.getSubject() instanceof IRI)) {
                continue;
            }
            IRI subject = (IRI) axiom.getSubject();
            result.computeIfAbsent(subject, key -> new ArrayList<>()).add(axiom);
        }
        return result;
    }

    private static boolean existsInTargetOrImports(OWLOntology target, OWLAxiom axiom) {
        for (OWLOntology ontology : target.getImportsClosure()) {
            if (ontology.containsAxiom(axiom)) {
                return true;
            }
        }
        return false;
    }

    private static String entitySummary(OWLEntity entity) {
        String type;
        if (entity.isOWLClass()) type = "Class";
        else if (entity.isOWLObjectProperty()) type = "Object property";
        else if (entity.isOWLDataProperty()) type = "Data property";
        else if (entity.isOWLNamedIndividual()) type = "Individual";
        else if (entity.isOWLAnnotationProperty()) type = "Annotation property";
        else type = "Entity";
        return type + " " + shortForm(entity.getIRI());
    }

    private static String summariseAxiom(OWLAxiom axiom) {
        String rendered = ManchesterRenderer.render(axiom);
        String text = rendered == null ? "" : rendered.trim();
        if (text.isEmpty()) return "Add generated axiom";
        int open = text.indexOf('(');
        String kind = open > 0 ? text.substring(0, open).trim() : String.valueOf(axiom.getAxiomType());
        return "Add " + (kind.isEmpty() ? "axiom" : kind);
    }

    private static String shortForm(IRI iri) {
        String value = iri == null ? "" : iri.toString();
        int cut = Math.max(value.lastIndexOf('#'), value.lastIndexOf('/'));
        return cut >= 0 && cut < value.length() - 1 ? value.substring(cut + 1) : value;
    }
}
