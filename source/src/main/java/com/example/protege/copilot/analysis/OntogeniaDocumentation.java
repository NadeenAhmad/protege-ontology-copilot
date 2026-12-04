package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Labels and comments for an Ontogenia draft.
 *
 * <p>Ontogenia's published guideline asks for "an explanation in the rdfs:label", so models
 * write a sentence as the label and seldom add rdfs:comment. The prompt stays verbatim;
 * the draft is completed here instead:</p>
 * <ul>
 *   <li>a label that reads like an explanation becomes the rdfs:comment, and the label
 *       becomes the entity's name;</li>
 *   <li>an entity without a label gets one from its name;</li>
 *   <li>entities still without a comment get one from a single extra call at the end of
 *       the run ({@link #commentPrompt}), whose rdfs:comment triples are the only thing
 *       taken from its answer.</li>
 * </ul>
 * <p>The draft is rebuilt as a new detached ontology from its axioms; no ontology manager
 * is mutated.</p>
 */
public final class OntogeniaDocumentation {

    public static final String COMMENT_SYSTEM_PROMPT =
            "You write rdfs:comment definitions for the entities of an OWL ontology. "
            + "Return only Turtle, no prose.";

    /** What {@link #complete} changed, and what still has no comment. */
    public static final class Result {
        private final OWLOntology ontology;
        private final List<OWLEntity> withoutComment;
        private final int labelsFromNames;
        private final int explanationsMoved;
        private final int commentsWritten;

        Result(OWLOntology ontology, List<OWLEntity> withoutComment, int labelsFromNames,
               int explanationsMoved, int commentsWritten) {
            this.ontology = ontology;
            this.withoutComment = Collections.unmodifiableList(withoutComment);
            this.labelsFromNames = labelsFromNames;
            this.explanationsMoved = explanationsMoved;
            this.commentsWritten = commentsWritten;
        }

        public OWLOntology ontology() { return ontology; }
        public List<OWLEntity> withoutComment() { return withoutComment; }
        public int labelsFromNames() { return labelsFromNames; }
        public int explanationsMoved() { return explanationsMoved; }
        public int commentsWritten() { return commentsWritten; }

        /** One line for the proposal's provenance. */
        public String summary() {
            return "Labels and comments: " + labelsFromNames + " label(s) from entity names, "
                    + explanationsMoved + " explanation(s) moved from rdfs:label to rdfs:comment, "
                    + commentsWritten + " comment(s) written by an extra call"
                    + (withoutComment.isEmpty() ? "." : "; " + withoutComment.size() + " still without a comment.");
        }
    }

    private OntogeniaDocumentation() { }

    /** The draft's own classes and properties: those it declares, in a fixed order (since 0.9.20). */
    static List<OWLEntity> documentedEntities(OWLOntology draft) {
        List<OWLEntity> entities = new ArrayList<>();
        for (OWLDeclarationAxiom declaration : StableOntologies.sorted(draft.getAxioms(AxiomType.DECLARATION))) {
            OWLEntity entity = declaration.getEntity();
            if (!entity.isBuiltIn() && (entity.isOWLClass() || entity.isOWLObjectProperty()
                    || entity.isOWLDataProperty())) {
                entities.add(entity);
            }
        }
        return entities;
    }

    /** A sentence rather than a name: more than six words, or sentence punctuation. */
    static boolean readsLikeExplanation(String label) {
        String text = label.trim();
        int words = text.isEmpty() ? 0 : text.split("\\s+").length;
        return words > 6 || text.length() > 60 || (words > 3 && text.matches(".*[.;:!?]$"))
                || text.matches(".*[.;:]\\s+\\S.*");
    }

    /** "WaterBody" → "Water body", "hasHabitat" → "has habitat". */
    static String nameToLabel(String localName) {
        String spaced = localName.replaceAll("[_-]+", " ")
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2").trim();
        if (spaced.isEmpty()) return localName;
        String[] words = spaced.split("\\s+");
        StringBuilder out = new StringBuilder(words[0]);
        for (int i = 1; i < words.length; i++) {
            String word = words[i];
            boolean acronym = word.length() > 1 && word.equals(word.toUpperCase(Locale.ROOT));
            out.append(' ').append(acronym ? word : word.toLowerCase(Locale.ROOT));
        }
        return out.toString();
    }

    /**
     * Fixes the labels, adds {@code extraComments} (from the extra call) and reports which
     * entities still have no comment.
     */
    public static Result complete(OWLOntology draft, Map<IRI, String> extraComments)
            throws OWLOntologyCreationException {
        OWLDataFactory df = draft.getOWLOntologyManager().getOWLDataFactory();
        OWLAnnotationProperty label = df.getRDFSLabel();
        OWLAnnotationProperty comment = df.getRDFSComment();
        Set<OWLAxiom> axioms = new LinkedHashSet<>(StableOntologies.sorted(draft.getAxioms()));
        Map<IRI, List<OWLAnnotationAssertionAxiom>> annotations = annotationsBySubject(draft);
        List<OWLEntity> withoutComment = new ArrayList<>();
        int fromNames = 0;
        int moved = 0;
        int written = 0;

        for (OWLEntity entity : documentedEntities(draft)) {
            IRI iri = entity.getIRI();
            List<OWLAnnotationAssertionAxiom> own = annotations.getOrDefault(iri, Collections.emptyList());
            List<OWLAnnotationAssertionAxiom> labels = new ArrayList<>();
            boolean hasComment = false;
            for (OWLAnnotationAssertionAxiom axiom : own) {
                if (axiom.getProperty().equals(label) && axiom.getValue() instanceof OWLLiteral) labels.add(axiom);
                if (axiom.getProperty().equals(comment)) hasComment = true;
            }
            boolean hasShortLabel = false;
            String explanation = null;
            for (OWLAnnotationAssertionAxiom axiom : labels) {
                String text = ((OWLLiteral) axiom.getValue()).getLiteral();
                if (readsLikeExplanation(text)) {
                    axioms.remove(axiom);
                    if (explanation == null) explanation = text.trim();
                    moved++;
                } else {
                    hasShortLabel = true;
                }
            }
            if (!hasShortLabel) {
                axioms.add(df.getOWLAnnotationAssertionAxiom(label, iri,
                        df.getOWLLiteral(nameToLabel(ChangeExplainer.shortName(iri)))));
                if (explanation == null) fromNames++;
            }
            if (!hasComment && explanation != null) {
                axioms.add(df.getOWLAnnotationAssertionAxiom(comment, iri, df.getOWLLiteral(explanation)));
                hasComment = true;
            }
            String extra = extraComments == null ? null : extraComments.get(iri);
            if (!hasComment && extra != null && !extra.trim().isEmpty()) {
                axioms.add(df.getOWLAnnotationAssertionAxiom(comment, iri, df.getOWLLiteral(extra.trim())));
                hasComment = true;
                written++;
            }
            if (!hasComment) {
                withoutComment.add(entity);
            }
        }
        // Named (since 0.9.20): unnamed, the OWL API's counter name ends up in the saved draft.
        OWLOntology documented = StableOntologies.create(OWLManager.createOWLOntologyManager(), axioms,
                StableOntologies.iriFor(draft, axioms));
        return new Result(documented, withoutComment, fromNames, moved, written);
    }

    /** The extra call's user prompt: what each entity is, so its comment can define it. */
    public static String commentPrompt(OWLOntology draft, List<OWLEntity> entities, String scenario) {
        Map<IRI, String> labels = new LinkedHashMap<>();
        Map<IRI, List<String>> facts = new LinkedHashMap<>();
        for (OWLAxiom axiom : StableOntologies.sorted(draft.getAxioms())) {  // fixed order (since 0.9.20)
            if (axiom instanceof OWLAnnotationAssertionAxiom) {
                OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
                if (a.getProperty().isLabel() && a.getSubject() instanceof IRI && a.getValue() instanceof OWLLiteral) {
                    labels.putIfAbsent((IRI) a.getSubject(), ((OWLLiteral) a.getValue()).getLiteral());
                }
            } else if (axiom instanceof OWLSubClassOfAxiom) {
                OWLSubClassOfAxiom sub = (OWLSubClassOfAxiom) axiom;
                if (!sub.getSubClass().isAnonymous() && !sub.getSuperClass().isAnonymous()) {
                    fact(facts, sub.getSubClass().asOWLClass().getIRI(),
                            "subclass of " + ChangeExplainer.shortName(sub.getSuperClass().asOWLClass().getIRI()));
                }
            } else if (axiom instanceof OWLObjectPropertyDomainAxiom) {
                OWLObjectPropertyDomainAxiom d = (OWLObjectPropertyDomainAxiom) axiom;
                if (!d.getProperty().isAnonymous()) {
                    fact(facts, d.getProperty().asOWLObjectProperty().getIRI(), "domain " + render(d.getDomain()));
                }
            } else if (axiom instanceof OWLObjectPropertyRangeAxiom) {
                OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) axiom;
                if (!r.getProperty().isAnonymous()) {
                    fact(facts, r.getProperty().asOWLObjectProperty().getIRI(), "range " + render(r.getRange()));
                }
            }
        }
        StringBuilder out = new StringBuilder();
        if (scenario != null && !scenario.trim().isEmpty()) {
            out.append("Scenario: ").append(ChangeExplainer.shorten(scenario, 800)).append("\n\n");
        }
        out.append("Write one rdfs:comment for each entity below: one or two sentences that define "
                + "it in the context of this ontology and scenario. Use the full IRIs exactly as given. "
                + "Return only Turtle that declares the rdfs prefix and has one triple per entity, "
                + "<IRI> rdfs:comment \"...\" .\n\nEntities:\n");
        for (OWLEntity entity : entities) {
            IRI iri = entity.getIRI();
            out.append("- <").append(iri).append("> ")
                    .append(entity.getEntityType().getPrintName().toLowerCase(Locale.ROOT));
            String name = labels.get(iri);
            if (name != null) out.append(", label \"").append(name).append('"');
            for (String fact : facts.getOrDefault(iri, Collections.emptyList())) out.append(", ").append(fact);
            out.append('\n');
        }
        return out.toString();
    }

    /** The rdfs:comment triples of the extra call's answer, for the requested entities only. */
    public static Map<IRI, String> parseComments(String answer, List<OWLEntity> requested) {
        Map<IRI, String> comments = new LinkedHashMap<>();
        Set<IRI> wanted = new LinkedHashSet<>();
        for (OWLEntity entity : requested) wanted.add(entity.getIRI());
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(OntogeniaGenerator.extractTurtle(answer));
        if (!parsed.isParsed()) return comments;
        for (OWLAxiom axiom : parsed.ontology().getAxioms()) {
            if (!(axiom instanceof OWLAnnotationAssertionAxiom)) continue;
            OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
            if (a.getProperty().isComment() && a.getSubject() instanceof IRI && wanted.contains((IRI) a.getSubject())
                    && a.getValue() instanceof OWLLiteral) {
                comments.putIfAbsent((IRI) a.getSubject(), ((OWLLiteral) a.getValue()).getLiteral());
            }
        }
        return comments;
    }

    private static void fact(Map<IRI, List<String>> facts, IRI iri, String fact) {
        facts.computeIfAbsent(iri, k -> new ArrayList<>()).add(fact);
    }

    private static String render(OWLClassExpression expression) {
        return expression.isAnonymous() ? "a class expression" : ChangeExplainer.shortName(expression.asOWLClass().getIRI());
    }

    private static Map<IRI, List<OWLAnnotationAssertionAxiom>> annotationsBySubject(OWLOntology draft) {
        Map<IRI, List<OWLAnnotationAssertionAxiom>> out = new LinkedHashMap<>();
        for (OWLAxiom axiom : StableOntologies.sorted(draft.getAxioms())) {  // fixed order (since 0.9.20)
            if (axiom instanceof OWLAnnotationAssertionAxiom
                    && ((OWLAnnotationAssertionAxiom) axiom).getSubject() instanceof IRI) {
                OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
                out.computeIfAbsent((IRI) a.getSubject(), k -> new ArrayList<>()).add(a);
            }
        }
        return out;
    }
}
