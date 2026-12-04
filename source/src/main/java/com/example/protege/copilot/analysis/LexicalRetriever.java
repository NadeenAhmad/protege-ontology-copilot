package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLDataPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * RIGOR-Lite's retrieval: the part of RIGOR that needed an embedding model (all-MiniLM-L6-v2)
 * and FAISS, done with BM25 over words instead. Same sources (documents, external ontologies,
 * the growing core), same chunking (1,200 characters, 150 overlap), same query (table name,
 * columns, FK targets), same top-k. Pure Java, milliseconds, no model to download.
 */
public final class LexicalRetriever {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    private final List<String> chunks;
    private final List<Map<String, Integer>> termCounts = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private final double averageLength;

    public LexicalRetriever(List<String> chunks) {
        this.chunks = new ArrayList<>(chunks);
        long total = 0;
        for (String chunk : this.chunks) {
            Map<String, Integer> counts = new HashMap<>();
            List<String> tokens = tokens(chunk);
            for (String token : tokens) counts.merge(token, 1, Integer::sum);
            for (String token : counts.keySet()) documentFrequency.merge(token, 1, Integer::sum);
            termCounts.add(counts);
            total += tokens.size();
        }
        averageLength = this.chunks.isEmpty() ? 1 : Math.max(1, (double) total / this.chunks.size());
    }

    public int size() { return chunks.size(); }

    /** The k best chunks for the query, best first; chunks sharing no word with it are left out. */
    public List<String> top(String query, int k) {
        List<String> words = tokens(query);
        List<double[]> scored = new ArrayList<>();
        int n = chunks.size();
        for (int i = 0; i < n; i++) {
            Map<String, Integer> counts = termCounts.get(i);
            int length = 0;
            for (int c : counts.values()) length += c;
            double score = 0;
            for (String word : new java.util.LinkedHashSet<>(words)) {
                Integer tf = counts.get(word);
                if (tf == null) continue;
                int df = documentFrequency.get(word);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                score += idf * tf * (K1 + 1) / (tf + K1 * (1 - B + B * length / averageLength));
            }
            if (score > 0) scored.add(new double[]{score, i});
        }
        scored.sort((a, b) -> a[0] != b[0] ? Double.compare(b[0], a[0]) : Double.compare(a[1], b[1]));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(k, scored.size()); i++) out.add(chunks.get((int) scored.get(i)[1]));
        return out;
    }

    /** Lower-case words, camelCase and snake_case split, a plural s dropped. */
    static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        String split = (text == null ? "" : text).replaceAll("([a-z])([A-Z])", "$1 $2");
        for (String raw : split.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (raw.length() < 2) continue;
            out.add(raw.length() > 3 && raw.endsWith("s") && !raw.endsWith("ss") ? raw.substring(0, raw.length() - 1) : raw);
        }
        return out;
    }

    /** RIGOR chunk_text: 1,200-character windows overlapping by 150. */
    public static List<String> chunk(String text, int maxChars, int overlap) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        int start = 0;
        int n = text.length();
        while (start < n) {
            int end = Math.min(start + maxChars, n);
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) out.add(piece);
            if (end == n) break;
            start = Math.max(end - overlap, start + 1);
        }
        return out;
    }

    /** RIGOR build_retrieval_query: table name, class name, columns and FK targets. */
    public static String query(String tableName, RigorSchema schema) {
        RigorSchema.Table table = schema.tables().get(tableName);
        StringBuilder out = new StringBuilder(tableName).append(' ').append(RigorDirectMapping.toClassName(tableName));
        for (String column : table.columns().keySet()) out.append(' ').append(column);
        for (RigorSchema.ForeignKey fk : table.foreignKeys()) out.append(' ').append(fk.referencesTable());
        return out.toString().trim();
    }

    /**
     * RIGOR build_core_ontology_chunks / load_external_ontologies: one card per named class and
     * property, "Class: Name IRI: … Label: … Comment: …" (properties with their range).
     *
     * @param source shown in front of each card ("[bibo.owl] "), or "" for the core
     */
    public static List<String> cards(OWLOntology ontology, String source) {
        List<String> out = new ArrayList<>();
        if (ontology == null) return out;
        String prefix = source == null || source.isEmpty() ? "" : "[" + source + "] ";
        for (OWLClass cls : sorted(ontology.getClassesInSignature())) {
            if (cls.isBuiltIn()) continue;
            out.add(prefix + "Class: " + local(cls.getIRI()) + " IRI: " + cls.getIRI() + annotations(ontology, cls));
        }
        for (OWLObjectProperty p : sorted(ontology.getObjectPropertiesInSignature())) {
            if (p.isBuiltIn()) continue;
            String range = "";
            for (OWLObjectPropertyRangeAxiom r : StableOntologies.sorted(ontology.getObjectPropertyRangeAxioms(p))) {
                if (!r.getRange().isAnonymous()) { range = " Range: " + r.getRange().asOWLClass().getIRI(); break; }
            }
            out.add(prefix + "Property: " + local(p.getIRI()) + " IRI: " + p.getIRI() + annotations(ontology, p) + range);
        }
        for (OWLDataProperty p : sorted(ontology.getDataPropertiesInSignature())) {
            if (p.isBuiltIn()) continue;
            String range = "";
            for (OWLDataPropertyRangeAxiom r : StableOntologies.sorted(ontology.getDataPropertyRangeAxioms(p))) {
                if (r.getRange().isDatatype()) { range = " Range: " + r.getRange().asOWLDatatype().getIRI(); break; }
            }
            out.add(prefix + "Property: " + local(p.getIRI()) + " IRI: " + p.getIRI() + annotations(ontology, p) + range);
        }
        return out;
    }

    private static String annotations(OWLOntology ontology, OWLEntity entity) {
        String label = "";
        String comment = "";
        // Sorted (since 0.9.20): with two labels or comments, the first one read wins, and the card text ranks the card.
        for (OWLAnnotationAssertionAxiom a : StableOntologies.sorted(ontology.getAnnotationAssertionAxioms(entity.getIRI()))) {
            if (!(a.getValue() instanceof OWLLiteral)) continue;
            String text = ((OWLLiteral) a.getValue()).getLiteral();
            if (a.getProperty().isLabel() && label.isEmpty()) label = text;
            if (a.getProperty().isComment() && comment.isEmpty()) comment = text.length() > 200 ? text.substring(0, 200) : text;
        }
        return (label.isEmpty() ? "" : " Label: " + label) + (comment.isEmpty() ? "" : " Comment: " + comment);
    }

    private static <T extends OWLEntity> List<T> sorted(java.util.Set<T> entities) {
        List<T> out = new ArrayList<>(entities);
        Collections.sort(out, (a, b) -> a.getIRI().toString().compareTo(b.getIRI().toString()));
        return out;
    }

    private static String local(IRI iri) {
        String s = iri.toString();
        int cut = Math.max(s.lastIndexOf('#'), s.lastIndexOf('/'));
        return cut >= 0 && cut < s.length() - 1 ? s.substring(cut + 1) : s;
    }
}
