package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.PrefixDocumentFormat;
import org.semanticweb.owlapi.formats.TurtleDocumentFormat;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.io.StringDocumentTarget;
import org.semanticweb.owlapi.model.MissingImportHandlingStrategy;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDocumentFormat;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyLoaderConfiguration;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import uk.ac.manchester.cs.owlapi.modularity.ModuleType;
import uk.ac.manchester.cs.owlapi.modularity.SyntacticLocalityModuleExtractor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Makes a reuse ontology small enough for NeOn-GPT's prompt without cutting it at a random
 * character: the user picks the terms they need, and this keeps their locality-based ⊥-module
 * (OWLAPI ModuleType.BOT: the terms with all their superclasses and the axioms that constrain
 * them, the usual choice when reusing part of an ontology), plus the labels
 * and comments of the entities in it. Reads text only; never touches the active ontology
 * and never follows owl:imports over the network.
 */
public final class ReuseModuleExtractor {

    private ReuseModuleExtractor() { }

    /** One entity of the reuse ontology, as offered in the picker. */
    public static final class Term {
        private final OWLEntity entity;
        private final String label;
        private final String kind;

        Term(OWLEntity entity, String label, String kind) {
            this.entity = entity;
            this.label = label;
            this.kind = kind;
        }
        public OWLEntity entity() { return entity; }
        /** rdfs:label, or the IRI's local name. */
        public String label() { return label; }
        /** "class", "object property", "data property" or "individual". */
        public String kind() { return kind; }
        public String iri() { return entity.getIRI().toString(); }
    }

    /** A parsed reuse ontology and its terms, or why it could not be read. */
    public static final class Loaded {
        private final OWLOntology ontology;
        private final List<Term> terms;
        private final String error;

        Loaded(OWLOntology ontology, List<Term> terms, String error) {
            this.ontology = ontology;
            this.terms = terms;
            this.error = error;
        }
        public OWLOntology ontology() { return ontology; }
        public List<Term> terms() { return terms; }
        public String error() { return error; }
        public boolean ok() { return ontology != null; }
    }

    /** The module, serialized as Turtle. */
    public static final class Module {
        private final String turtle;
        private final int axioms;
        private final int entities;

        Module(String turtle, int axioms, int entities) {
            this.turtle = turtle;
            this.axioms = axioms;
            this.entities = entities;
        }
        public String turtle() { return turtle; }
        public int axioms() { return axioms; }
        public int entities() { return entities; }
    }

    /** Parses the text of a reuse input (any syntax OWLAPI reads). Imports are not fetched. */
    public static Loaded load(String content) {
        if (content == null || content.trim().isEmpty()) {
            return new Loaded(null, new ArrayList<Term>(), "The input is empty.");
        }
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLOntologyLoaderConfiguration config = new OWLOntologyLoaderConfiguration()
                .setMissingImportHandlingStrategy(MissingImportHandlingStrategy.SILENT)
                .setFollowRedirects(false);
        // Never download imported ontologies: the module is built from this text only. Every
        // import resolves to a local path that does not exist, and SILENT skips it.
        manager.getIRIMappers().clear();
        manager.getIRIMappers().add((org.semanticweb.owlapi.model.OWLOntologyIRIMapper) iri ->
                org.semanticweb.owlapi.model.IRI.create("file:///nonexistent-ontology-copilot-import/"
                        + Integer.toHexString(String.valueOf(iri).hashCode()) + ".owl"));
        try {
            OWLOntology ontology = manager.loadOntologyFromOntologyDocument(
                    new StringDocumentSource(content), config);
            return new Loaded(ontology, terms(ontology), null);
        } catch (Exception e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new Loaded(null, new ArrayList<Term>(), "Could not read it as an ontology: "
                    + TurtleParseDiagnostic.summarize(message));
        }
    }

    static List<Term> terms(OWLOntology ontology) {
        List<Term> out = new ArrayList<>();
        for (OWLEntity entity : ontology.getSignature()) {
            if (entity.isBuiltIn() || entity.isOWLDatatype() || entity.isOWLAnnotationProperty()) continue;
            String kind = entity.isOWLClass() ? "class" : entity.isOWLObjectProperty() ? "object property"
                    : entity.isOWLDataProperty() ? "data property" : entity.isOWLNamedIndividual() ? "individual" : "";
            if (kind.isEmpty()) continue;
            out.add(new Term(entity, label(ontology, entity), kind));
        }
        out.sort(Comparator.comparing((Term t) -> t.label().toLowerCase(Locale.ROOT)).thenComparing(Term::iri));
        return out;
    }

    private static String label(OWLOntology ontology, OWLEntity entity) {
        for (OWLAnnotationAssertionAxiom axiom : ontology.getAnnotationAssertionAxioms(entity.getIRI())) {
            if (axiom.getProperty().isLabel() && axiom.getValue() instanceof OWLLiteral) {
                String text = ((OWLLiteral) axiom.getValue()).getLiteral().trim();
                if (!text.isEmpty()) return text;
            }
        }
        String iri = entity.getIRI().toString();
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    /**
     * Terms that look relevant to the project: their label or local name shares a word of
     * four or more letters with the given text (the brief, keywords and CQs).
     */
    public static List<Term> suggested(List<Term> terms, String projectText) {
        Set<String> words = words(projectText);
        List<Term> out = new ArrayList<>();
        if (words.isEmpty()) return out;
        for (Term term : terms) {
            String iri = term.iri();
            String local = iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
            Set<String> own = words(term.label() + " " + local.replaceAll("([a-z])([A-Z])", "$1 $2"));
            for (String word : own) {
                if (words.contains(word)) {
                    out.add(term);
                    break;
                }
            }
        }
        return out;
    }

    static Set<String> words(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : (text == null ? "" : text).toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            String word = raw.endsWith("s") && raw.length() > 4 ? raw.substring(0, raw.length() - 1) : raw;
            if (word.length() >= 4) out.add(word);
        }
        return out;
    }

    /** The ⊥-module of the chosen terms, with labels and comments, as Turtle. */
    public static Module extract(Loaded loaded, Collection<OWLEntity> seeds) throws Exception {
        if (loaded == null || !loaded.ok()) throw new IllegalArgumentException("No ontology was read.");
        if (seeds == null || seeds.isEmpty()) throw new IllegalArgumentException("Choose at least one term.");
        OWLOntology source = loaded.ontology();
        SyntacticLocalityModuleExtractor extractor = new SyntacticLocalityModuleExtractor(
                source.getOWLOntologyManager(), source, ModuleType.BOT);
        Set<OWLAxiom> module = new LinkedHashSet<>(extractor.extract(new LinkedHashSet<>(seeds)));
        Set<OWLEntity> signature = new LinkedHashSet<>(seeds);
        for (OWLAxiom axiom : module) signature.addAll(axiom.getSignature());
        OWLDataFactory df = source.getOWLOntologyManager().getOWLDataFactory();
        Set<OWLAxiom> out = new LinkedHashSet<>(module);
        int entities = 0;
        for (OWLEntity entity : signature) {
            if (entity.isBuiltIn()) continue;
            entities++;
            out.add(df.getOWLDeclarationAxiom(entity));
            out.addAll(source.getAnnotationAssertionAxioms(entity.getIRI()));
        }
        OWLOntologyManager target = OWLManager.createOWLOntologyManager();
        OWLOntology result = source.getOntologyID().getOntologyIRI().isPresent()
                ? target.createOntology(out, source.getOntologyID().getOntologyIRI().get())
                : target.createOntology(out);
        TurtleDocumentFormat turtle = new TurtleDocumentFormat();
        OWLDocumentFormat original = source.getOWLOntologyManager().getOntologyFormat(source);
        if (original instanceof PrefixDocumentFormat) {
            turtle.copyPrefixesFrom((PrefixDocumentFormat) original);
        }
        StringDocumentTarget text = new StringDocumentTarget();
        target.saveOntology(result, turtle, text);
        return new Module(text.toString(), out.size(), entities);
    }
}
