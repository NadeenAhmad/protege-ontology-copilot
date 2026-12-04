package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.EntityType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.util.OWLObjectDuplicator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps an Ontogenia draft from duplicating its design patterns.
 *
 * <p>The answers sometimes mint {@code :Animal} in the project's namespace next to the
 * pattern's own Animal. After the run:</p>
 * <ul>
 *   <li>same kind and same name (local name or label, ignoring case, separators and a
 *       plural s): the draft reuses the pattern's entity; every reference is renamed to
 *       the pattern's IRI, so there is one Animal;</li>
 *   <li>same kind and a close name: both stay, linked with {@code skos:closeMatch}, an
 *       annotation that records the relation without a logical claim.</li>
 * </ul>
 * <p>{@code owl:sameAs} is not used: it relates individuals, and between classes it would
 * turn them into individuals (punning).</p>
 */
public final class PatternAlignment {

    static final String SKOS_CLOSE_MATCH = "http://www.w3.org/2004/02/skos/core#closeMatch";
    private static final double CLOSE = 0.85;

    /** The aligned draft, what was merged or linked, and how each axiom was rewritten. */
    public static final class Result {
        private final OWLOntology ontology;
        private final List<String> reused;
        private final List<String> linked;
        private final Map<OWLAxiom, OWLAxiom> rewritten;

        Result(OWLOntology ontology, List<String> reused, List<String> linked, Map<OWLAxiom, OWLAxiom> rewritten) {
            this.ontology = ontology;
            this.reused = Collections.unmodifiableList(reused);
            this.linked = Collections.unmodifiableList(linked);
            this.rewritten = Collections.unmodifiableMap(rewritten);
        }

        public OWLOntology ontology() { return ontology; }
        public List<String> reused() { return reused; }
        public List<String> linked() { return linked; }

        /** Old axiom → its renamed form, so per-axiom notes (origins) can follow. */
        public Map<OWLAxiom, OWLAxiom> rewritten() { return rewritten; }

        /** One line for the proposal's provenance, or empty when nothing was aligned. */
        public String summary() {
            if (reused.isEmpty() && linked.isEmpty()) return "";
            return "Pattern reuse: " + (reused.isEmpty() ? "" : reused.size() + " duplicate(s) replaced by the "
                    + "pattern's own entity (" + String.join(", ", reused) + ")")
                    + (reused.isEmpty() || linked.isEmpty() ? "" : "; ")
                    + (linked.isEmpty() ? "" : linked.size() + " close match(es) linked with skos:closeMatch ("
                    + String.join(", ", linked) + ")") + ".";
        }
    }

    private PatternAlignment() { }

    /** Name key: lower-case words, plural s dropped, separators removed (Water_Body = waterBody). */
    static String key(String name) {
        return String.join("", ChangeExplainer.words(name));
    }

    public static Result align(OWLOntology draft, List<OntogeniaGenerator.Pattern> patterns)
            throws OWLOntologyCreationException {
        // The patterns' own classes and properties, by kind and name.
        Map<EntityType<?>, Map<String, OWLEntity>> byName = new LinkedHashMap<>();
        Map<OWLEntity, List<String>> patternNames = new LinkedHashMap<>();
        Set<IRI> patternIris = new LinkedHashSet<>();
        for (OntogeniaGenerator.Pattern pattern : patterns) {
            OWLOntology parsed;
            try {
                parsed = OntologyGenerator.loadOffline(pattern.owl());
            } catch (Exception e) {
                continue;
            }
            Map<IRI, List<String>> labels = labels(parsed);
            for (OWLEntity entity : StableOntologies.sorted(parsed.getSignature())) {  // fixed order (0.9.20)
                if (entity.isBuiltIn() || !(entity.isOWLClass() || entity.isOWLObjectProperty()
                        || entity.isOWLDataProperty())) continue;
                patternIris.add(entity.getIRI());
                List<String> names = new ArrayList<>();
                names.add(ChangeExplainer.shortName(entity.getIRI()));
                names.addAll(labels.getOrDefault(entity.getIRI(), Collections.emptyList()));
                patternNames.put(entity, names);
                Map<String, OWLEntity> kind = byName.computeIfAbsent(entity.getEntityType(), k -> new LinkedHashMap<>());
                for (String name : names) kind.putIfAbsent(key(name), entity);
            }
        }

        OWLDataFactory df = draft.getOWLOntologyManager().getOWLDataFactory();
        Map<IRI, List<String>> draftLabels = labels(draft);
        Map<OWLEntity, IRI> renames = new LinkedHashMap<>();
        List<OWLAxiom> closeMatches = new ArrayList<>();
        List<String> reused = new ArrayList<>();
        List<String> linked = new ArrayList<>();
        for (OWLEntity entity : OntogeniaDocumentation.documentedEntities(draft)) {
            if (patternIris.contains(entity.getIRI())) continue;
            Map<String, OWLEntity> kind = byName.getOrDefault(entity.getEntityType(), Collections.emptyMap());
            List<String> names = new ArrayList<>();
            names.add(ChangeExplainer.shortName(entity.getIRI()));
            names.addAll(draftLabels.getOrDefault(entity.getIRI(), Collections.emptyList()));
            OWLEntity same = null;
            for (String name : names) {
                same = kind.get(key(name));
                if (same != null) break;
            }
            if (same != null) {
                renames.put(entity, same.getIRI());
                reused.add(ChangeExplainer.shortName(entity.getIRI()) + " → " + same.getIRI());
                continue;
            }
            OWLEntity close = null;
            double best = CLOSE;
            for (OWLEntity candidate : kind.values()) {
                for (String a : names) {
                    for (String b : patternNames.getOrDefault(candidate, Collections.emptyList())) {
                        double score = ChangeExplainer.similarity(a, b);
                        if (score >= best) {
                            best = score;
                            close = candidate;
                        }
                    }
                }
            }
            if (close != null) {
                OWLAnnotationProperty closeMatch = df.getOWLAnnotationProperty(IRI.create(SKOS_CLOSE_MATCH));
                closeMatches.add(df.getOWLDeclarationAxiom(closeMatch));
                closeMatches.add(df.getOWLAnnotationAssertionAxiom(closeMatch, entity.getIRI(), close.getIRI()));
                linked.add(ChangeExplainer.shortName(entity.getIRI()) + " ~ " + close.getIRI());
            }
        }

        Map<OWLAxiom, OWLAxiom> rewritten = new LinkedHashMap<>();
        Set<OWLAxiom> axioms = new LinkedHashSet<>();
        OWLObjectDuplicator duplicator = renames.isEmpty() ? null : new OWLObjectDuplicator(renames, df);
        for (OWLAxiom axiom : StableOntologies.sorted(draft.getAxioms())) {  // fixed order (0.9.20)
            OWLAxiom renamed = duplicator == null ? axiom : duplicator.duplicateObject(axiom);
            axioms.add(renamed);
            if (!renamed.equals(axiom)) rewritten.put(axiom, renamed);
        }
        axioms.addAll(closeMatches);
        if (renames.isEmpty() && closeMatches.isEmpty()) {
            return new Result(draft, reused, linked, rewritten);
        }
        // Named (since 0.9.20) instead of the OWL API's counter name.
        OWLOntology aligned = StableOntologies.create(OWLManager.createOWLOntologyManager(), axioms,
                StableOntologies.iriFor(draft, axioms));
        return new Result(aligned, reused, linked, rewritten);
    }

    /** Origin notes follow their axioms through the renaming. */
    public static Map<OWLAxiom, String> followOrigins(Map<OWLAxiom, String> origins, Result result) {
        if (result.rewritten().isEmpty()) return origins;
        Map<OWLAxiom, String> moved = new LinkedHashMap<>();
        for (Map.Entry<OWLAxiom, String> entry : origins.entrySet()) {
            OWLAxiom renamed = result.rewritten().get(entry.getKey());
            moved.putIfAbsent(renamed == null ? entry.getKey() : renamed, entry.getValue());
        }
        return moved;
    }

    private static Map<IRI, List<String>> labels(OWLOntology ontology) {
        Map<IRI, List<String>> out = new LinkedHashMap<>();
        for (OWLAxiom axiom : StableOntologies.sorted(ontology.getAxioms())) {  // fixed order (0.9.20)
            if (axiom instanceof OWLAnnotationAssertionAxiom) {
                OWLAnnotationAssertionAxiom a = (OWLAnnotationAssertionAxiom) axiom;
                if (a.getProperty().isLabel() && a.getSubject() instanceof IRI && a.getValue() instanceof OWLLiteral) {
                    out.computeIfAbsent((IRI) a.getSubject(), k -> new ArrayList<>())
                            .add(((OWLLiteral) a.getValue()).getLiteral());
                }
            }
        }
        return out;
    }
}
