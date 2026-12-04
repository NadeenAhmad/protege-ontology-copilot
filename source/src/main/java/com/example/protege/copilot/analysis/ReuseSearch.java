package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Search for existing terms to reuse (NeOn methodology, reuse of ontological resources:
 * search, assess, select, then integrate). Sources: Linked Open Vocabularies (LOV), the EBI
 * Ontology Lookup Service (OLS), and a list of common vocabularies bundled with the plugin,
 * which also works offline. Only the search words are sent; nothing of the project is. HTTPS
 * to two fixed hosts, no redirects, bounded size and time. A source that cannot be reached is
 * reported and skipped; it never blocks anything.
 */
public final class ReuseSearch {

    static final String LOV = "https://lov.linkeddata.es/dataset/lov/api/v2/term/search";
    static final String OLS = "https://www.ebi.ac.uk/ols4/api/search";
    static final String BUNDLED = "/reuse/common-vocabularies.tsv";
    private static final int MAX_BYTES = 2_000_000;
    private static final int PER_QUERY = 6;

    private ReuseSearch() { }

    /** One term found. */
    public static final class Hit {
        private final String iri;
        private final String label;
        private final String kind;
        private final String source;
        private final String vocabulary;
        private final String definition;

        public Hit(String iri, String label, String kind, String source, String vocabulary, String definition) {
            this.iri = clean(iri);
            this.label = clean(label).isEmpty() ? localName(this.iri) : clean(label);
            this.kind = clean(kind);
            this.source = clean(source);
            this.vocabulary = clean(vocabulary);
            this.definition = clean(definition);
        }
        public String iri() { return iri; }
        public String label() { return label; }
        /** "class" or "property". */
        public String kind() { return kind; }
        /** "LOV", "OLS" or "Common vocabularies". */
        public String source() { return source; }
        /** Vocabulary prefix (LOV) or ontology name (OLS). */
        public String vocabulary() { return vocabulary; }
        public String definition() { return definition; }
    }

    /** What a search found, and which sources could not be used. */
    public static final class Results {
        private final List<Hit> hits;
        private final List<String> problems;

        Results(List<Hit> hits, List<String> problems) {
            this.hits = hits;
            this.problems = problems;
        }
        public List<Hit> hits() { return hits; }
        public List<String> problems() { return problems; }
    }

    /** Sends one HTTPS GET and returns the body; replaced in tests. */
    public interface Transport {
        String get(String url) throws Exception;
    }

    /** Search words: the NeOn-GPT keywords, else the longer words of the brief's domain. */
    public static List<String> queries(String keywords, String domainText) {
        Set<String> out = new LinkedHashSet<>();
        for (String keyword : (keywords == null ? "" : keywords).split("[,;\\n]")) {
            if (!keyword.trim().isEmpty() && out.size() < 10) out.add(keyword.trim());
        }
        if (out.isEmpty()) {
            for (String word : (domainText == null ? "" : domainText).split("[^\\p{L}\\p{N}]+")) {
                if (word.length() >= 5 && out.size() < 6) out.add(word.toLowerCase(Locale.ROOT));
            }
        }
        return new ArrayList<>(out);
    }

    public static Results search(List<String> queries, boolean lov, boolean ols, boolean bundled,
                                 Transport transport) {
        Map<String, Hit> found = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Transport http = transport == null ? ReuseSearch::httpsGet : transport;
        for (String query : queries) {
            if (bundled) for (Hit hit : bundled(query)) found.putIfAbsent(hit.iri(), hit);
            if (lov) {
                try {
                    for (Hit hit : parseLov(http.get(LOV + "?q=" + encode(query) + "&page_size=" + PER_QUERY))) {
                        found.putIfAbsent(hit.iri(), hit);
                    }
                } catch (Exception e) {
                    note(problems, "LOV could not be reached (" + reason(e) + "); its results are missing.");
                }
            }
            if (ols) {
                try {
                    for (Hit hit : parseOls(http.get(OLS + "?q=" + encode(query) + "&rows=" + PER_QUERY
                            + "&fieldList=iri,label,ontology_name,description,type"))) {
                        found.putIfAbsent(hit.iri(), hit);
                    }
                } catch (Exception e) {
                    note(problems, "OLS could not be reached (" + reason(e) + "); its results are missing.");
                }
            }
        }
        return new Results(new ArrayList<>(found.values()), problems);
    }

    /** LOV v2 term search: {"results":[{"uri":[...],"prefixedName":[...],"vocabulary.prefix":[...],"type":"class","highlight":{...}}]}. */
    public static List<Hit> parseLov(String json) {
        List<Hit> out = new ArrayList<>();
        Object results = Json.dig(Json.parse(json), "results");
        if (!(results instanceof List)) return out;
        for (Object item : (List<?>) results) {
            String iri = first(Json.dig(item, "uri"));
            if (!iri.startsWith("http")) continue;
            String label = "";
            String definition = "";
            Object highlight = Json.dig(item, "highlight");
            if (highlight instanceof Map) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) highlight).entrySet()) {
                    String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
                    String value = first(entry.getValue()).replaceAll("</?b>", "");
                    if (label.isEmpty() && key.contains("label")) label = value;
                    if (definition.isEmpty() && (key.contains("comment") || key.contains("definition"))) definition = value;
                }
            }
            String type = first(Json.dig(item, "type"));
            out.add(new Hit(iri, label, type.toLowerCase(Locale.ROOT).contains("class") ? "class" : "property",
                    "LOV", first(Json.dig(item, "vocabulary.prefix")), definition));
        }
        return out;
    }

    /** OLS4 search: {"response":{"docs":[{"iri","label","ontology_name","description":[...],"type"}]}}. */
    public static List<Hit> parseOls(String json) {
        List<Hit> out = new ArrayList<>();
        Object docs = Json.dig(Json.parse(json), "response", "docs");
        if (!(docs instanceof List)) return out;
        for (Object doc : (List<?>) docs) {
            String iri = first(Json.dig(doc, "iri"));
            String type = first(Json.dig(doc, "type")).toLowerCase(Locale.ROOT);
            if (!iri.startsWith("http") || type.contains("individual") || type.contains("ontology")) continue;
            out.add(new Hit(iri, first(Json.dig(doc, "label")), type.contains("property") ? "property" : "class",
                    "OLS", first(Json.dig(doc, "ontology_name")), first(Json.dig(doc, "description"))));
        }
        return out;
    }

    /** The bundled list: lines "iri<TAB>label<TAB>kind<TAB>vocabulary<TAB>definition". */
    public static List<Hit> bundled(String query) {
        List<Hit> out = new ArrayList<>();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (needle.length() < 3) return out;
        try (InputStream in = ReuseSearch.class.getResourceAsStream(BUNDLED)) {
            if (in == null) return out;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] cells = line.split("\t", -1);
                if (cells.length < 5 || line.startsWith("#")) continue;
                String haystack = (cells[1] + " " + cells[3] + " " + cells[4]).toLowerCase(Locale.ROOT);
                if (haystack.contains(needle) || cells[1].toLowerCase(Locale.ROOT).contains(needle)) {
                    out.add(new Hit(cells[0], cells[1], cells[2], "Common vocabularies", cells[3], cells[4]));
                }
            }
        } catch (Exception ignored) {
            // A damaged resource only means no offline suggestions.
        }
        return out;
    }

    /**
     * The ticked terms as a Turtle excerpt for an "Ontology to reuse" input: each term typed,
     * labelled, defined, and with its source, so NeOn-GPT's reuse stage can cite exact IRIs.
     */
    public static String excerpt(List<Hit> hits) {
        StringBuilder out = new StringBuilder();
        out.append("# Terms selected for reuse with the Ontology Copilot (LOV / OLS / common vocabularies).\n")
           .append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n")
           .append("@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n")
           .append("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n\n");
        for (Hit hit : hits) {
            out.append("# ").append(hit.source()).append(hit.vocabulary().isEmpty() ? "" : " · " + hit.vocabulary()).append('\n');
            out.append('<').append(hit.iri()).append("> a ")
               .append("class".equals(hit.kind()) ? "owl:Class" : "rdf:Property")
               .append(" ;\n    rdfs:label ").append(literal(hit.label()));
            if (!hit.definition().isEmpty()) out.append(" ;\n    rdfs:comment ").append(literal(hit.definition()));
            out.append(" .\n\n");
        }
        return out.toString();
    }

    static String literal(String text) {
        String value = text.length() > 600 ? text.substring(0, 600) + "…" : text;
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") + '"';
    }

    private static String httpsGet(String url) throws Exception {
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme())
                || !("lov.linkeddata.es".equals(uri.getHost()) || "www.ebi.ac.uk".equals(uri.getHost()))) {
            throw new IllegalArgumentException("Only LOV and OLS over HTTPS are allowed.");
        }
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10)).build();
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json").GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        try (InputStream body = response.body()) {
            byte[] bytes = body.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IllegalStateException("response too large");
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static String first(Object value) {
        if (value instanceof List) return ((List<?>) value).isEmpty() ? "" : first(((List<?>) value).get(0));
        return value == null ? "" : String.valueOf(value);
    }

    static String localName(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private static String encode(String query) {
        return URLEncoder.encode(query, StandardCharsets.UTF_8);
    }

    private static void note(List<String> problems, String message) {
        if (!problems.contains(message)) problems.add(message);
    }

    private static String reason(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() > 120 ? message.substring(0, 120) : message;
    }
}
