package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLObject;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ontologies the plugin creates itself, made the same in every run (since 0.9.20).
 *
 * <p>An ontology created without a name gets one from a counter inside the OWL API
 * ({@code urn:unnamed:ontology#ont42}) that depends on how many ontologies the Java process made
 * before. That name reached RIGOR-Lite's prompts, NeOn-GPT's repair messages and the saved
 * Ontogenia and RIGOR-Lite drafts, so two identical runs could send different requests. Here
 * such ontologies are named after their namespace instead, and the places that build prompt
 * text or choose between equal candidates read axioms and entities in a fixed order.</p>
 */
public final class StableOntologies {

    /** Used only when nothing better is known. */
    public static final String FALLBACK = "urn:ontology-copilot:draft";

    private StableOntologies() { }

    /** The namespace without its trailing '#' or '/', as an ontology IRI. */
    public static IRI iriFor(String namespace) {
        String ns = namespace == null ? "" : namespace.trim();
        while (ns.endsWith("#") || ns.endsWith("/")) ns = ns.substring(0, ns.length() - 1);
        return IRI.create(ns.isEmpty() ? FALLBACK : ns);
    }

    /**
     * The source's own ontology IRI when it has a real one; otherwise the namespace most of the
     * declared entities use (ties: alphabetical); otherwise {@link #FALLBACK}.
     */
    public static IRI iriFor(OWLOntology source, Collection<? extends OWLAxiom> axioms) {
        if (source != null && source.getOntologyID().getOntologyIRI().isPresent()) {
            IRI own = source.getOntologyID().getOntologyIRI().get();
            if (!generated(own)) return own;
        }
        Map<String, Integer> counts = new TreeMap<>();
        for (OWLAxiom axiom : axioms) {
            if (axiom instanceof OWLDeclarationAxiom) {
                OWLEntity entity = ((OWLDeclarationAxiom) axiom).getEntity();
                if (!entity.isBuiltIn()) counts.merge(entity.getIRI().getNamespace(), 1, Integer::sum);
            }
        }
        String best = null;
        int most = 0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > most) {
                best = entry.getKey();
                most = entry.getValue();
            }
        }
        return best == null ? IRI.create(FALLBACK) : iriFor(best);
    }

    /** A name the OWL API made up for an unnamed ontology. */
    public static boolean generated(IRI iri) {
        return iri.toString().startsWith("urn:unnamed:ontology");
    }

    /** A new ontology with these axioms and this IRI. */
    public static OWLOntology create(OWLOntologyManager manager, Collection<? extends OWLAxiom> axioms, IRI iri)
            throws OWLOntologyCreationException {
        return manager.createOntology(new LinkedHashSet<OWLAxiom>(axioms), iri);
    }

    /** Prefix of the OWL API's placeholders for class expressions it could not read. */
    public static final String PARSE_ERROR_PREFIX = "http://org.semanticweb.owlapi/error#Error";

    /**
     * Renames the OWL API's parse-error placeholders ({@code error#Error17}: a process-wide counter) to
     * {@code error#Error-<hash of the parsed text>-<n>}, n counting in the order the parser made them. The same
     * text gets the same names in every run; placeholders from different texts stay distinct when merged.
     */
    public static void renumberParseErrors(OWLOntology ontology, String parsedText) {
        java.util.TreeMap<Long, OWLEntity> errors = new java.util.TreeMap<>();
        for (OWLEntity entity : ontology.getSignature()) {
            String iri = entity.getIRI().toString();
            if (iri.startsWith(PARSE_ERROR_PREFIX) && iri.substring(PARSE_ERROR_PREFIX.length()).matches("\\d+")) {
                errors.put(Long.parseLong(iri.substring(PARSE_ERROR_PREFIX.length())), entity);
            }
        }
        if (errors.isEmpty()) return;
        String hash = shortHash(parsedText);
        OWLOntologyManager manager = ontology.getOWLOntologyManager();
        org.semanticweb.owlapi.util.OWLEntityRenamer renamer =
                new org.semanticweb.owlapi.util.OWLEntityRenamer(manager, Collections.singleton(ontology));
        int n = 0;
        for (OWLEntity entity : errors.values()) {
            manager.applyChanges(renamer.changeIRI(entity.getIRI(), IRI.create(PARSE_ERROR_PREFIX + "-" + hash + "-" + (++n))));
        }
    }

    /** Since 0.9.22: the name a blank-node entity gets, followed by the text's hash and a number. */
    public static final String BLANK_NODE_ENTITY_PREFIX = "_:genid-nodeid-anon-";

    private static final java.util.regex.Pattern TRAILING_NUMBER = java.util.regex.Pattern.compile("(\\d+)$");

    /**
     * Since 0.9.22. Renames entities whose IRI is a parser's blank-node label to
     * {@code _:genid-nodeid-anon-<hash of the parsed text>-<n>}, n counting in the parser's order. They arise when a
     * model writes an anonymous node where a named property or class belongs (e.g. {@code [ owl:inverseOf [ ... ] ]}
     * in a property chain), and the label holds the time and a process-wide counter
     * ({@code _:genid-nodeid-node1k6kdh0e7x13}). It reaches the OWL 2 DL profile report, so NeOn-GPT's repair prompt
     * differed on every run; now the same text gives the same names, report and prompt.
     */
    public static void renameBlankNodeEntities(OWLOntology ontology, String parsedText) {
        java.util.TreeMap<String, IRI> found = new java.util.TreeMap<>();
        for (OWLEntity entity : ontology.getSignature()) {
            String iri = entity.getIRI().toString();
            if (iri.startsWith("_:") && !iri.startsWith(BLANK_NODE_ENTITY_PREFIX)) {
                java.util.regex.Matcher m = TRAILING_NUMBER.matcher(iri);
                String number = m.find() ? m.group(1) : "";
                found.put(String.format(java.util.Locale.ROOT, "%20s|%s", number, iri), entity.getIRI());
            }
        }
        if (found.isEmpty()) return;
        String hash = shortHash(parsedText);
        OWLOntologyManager manager = ontology.getOWLOntologyManager();
        org.semanticweb.owlapi.util.OWLEntityRenamer renamer =
                new org.semanticweb.owlapi.util.OWLEntityRenamer(manager, Collections.singleton(ontology));
        int n = 0;
        for (IRI iri : found.values()) {
            manager.applyChanges(renamer.changeIRI(iri, IRI.create(BLANK_NODE_ENTITY_PREFIX + hash + "-" + (++n))));
        }
    }

    /** The first 8 hex digits of the text's SHA-256. */
    private static String shortHash(String text) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 4; i++) hex.append(String.format(java.util.Locale.ROOT, "%02x", digest[i]));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** In the OWL API's own order (by kind, then by content), which is the same in every Java process. */
    public static <T extends OWLObject> List<T> sorted(Collection<T> objects) {
        List<T> out = new ArrayList<>(objects);
        Collections.sort(out);
        return out;
    }
}
