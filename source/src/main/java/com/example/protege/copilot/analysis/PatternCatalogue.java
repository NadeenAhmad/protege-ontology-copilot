package com.example.protege.copilot.analysis;

import com.example.protege.copilot.llm.Json;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The content patterns of the ODPA repository (github.com/odpa/patterns-repository),
 * searchable by name, intent, domain and competency question.
 *
 * <p>{@link #latest()} reads the repository as it is now: one API call for the newest
 * commit, one for its file tree, and each pattern's description page from
 * raw.githubusercontent.com (which the API's hourly limit does not count). The result
 * is cached per commit, so a later search costs one API call. {@link #bundled()} is the
 * copy shipped with the plugin, for when GitHub cannot be reached.</p>
 *
 * <p>Everything goes over HTTPS (the ontologydesignpatterns.org portal serves plain http
 * only), redirects are refused, a downloaded file must match the git checksum the tree
 * lists, and a pattern is used only if its file reads as OWL. No project material is
 * sent.</p>
 */
public final class PatternCatalogue {

    static final String RESOURCE = "/patterns/odpa-catalogue.tsv";
    static final String API = "https://api.github.com/repos/odpa/patterns-repository";
    static final String RAW_BASE = "https://raw.githubusercontent.com/odpa/patterns-repository/";
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    /** Ontologies that pattern folders carry as imports, never the pattern itself. */
    private static final Set<String> IMPORTED = new HashSet<>(Arrays.asList(
            "dul.owl", "dolce-lite.owl", "cpannotationschema.owl", "time.owl"));

    /** One pattern of the catalogue. */
    public static final class Entry {
        private final String folder;
        private final String name;
        private final String intent;
        private final String domains;
        private final String questions;
        /** The pattern's OWL file first, then the folder's other OWL files: path, sha1, size. */
        private final List<String[]> files;

        Entry(String folder, String name, String intent, String domains, String questions,
              List<String[]> files) {
            this.folder = folder;
            this.name = name;
            this.intent = intent;
            this.domains = domains;
            this.questions = questions;
            this.files = Collections.unmodifiableList(files);
        }

        public String folder() { return folder; }
        public String name() { return name; }
        public String intent() { return intent; }
        public String domains() { return domains; }
        public String questions() { return questions; }
        public String path() { return files.get(0)[0]; }

        public long size() {
            try {
                return Long.parseLong(files.get(0)[2]);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        /** File name of the pattern's OWL file, e.g. agentrole.owl. */
        public String fileName() {
            return path().substring(path().lastIndexOf('/') + 1);
        }

        @Override
        public String toString() {
            return folder;
        }
    }

    /** The live catalogue of this session, and when it was read. */
    private static volatile PatternCatalogue session;
    private static volatile long sessionAt;
    /** How long the session's copy counts as current: a new ODPA commit appears within this. */
    private static final long FRESH_MILLIS = 30L * 60 * 1000;
    private static final java.util.concurrent.atomic.AtomicBoolean prefetching =
            new java.util.concurrent.atomic.AtomicBoolean();

    private final String commit;
    private final String date;
    private final boolean live;
    private final List<Entry> entries;

    private PatternCatalogue(String commit, String date, boolean live, List<Entry> entries) {
        this.commit = commit;
        this.date = date;
        this.live = live;
        this.entries = Collections.unmodifiableList(entries);
    }

    // ------------------------------------------------------------------ loading

    /** The copy shipped with the plugin. */
    public static PatternCatalogue bundled() throws IOException {
        try (InputStream in = PatternCatalogue.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("The pattern catalogue is missing from the plugin.");
            }
            return read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), false);
        }
    }

    /** The live catalogue already read in this session, or null. */
    public static PatternCatalogue known() {
        return session;
    }

    /** {@link #latest()}, remembered for half an hour so the search opens at once. */
    public static PatternCatalogue latestForSession() throws IOException {
        PatternCatalogue known = session;
        if (known != null && System.currentTimeMillis() - sessionAt < FRESH_MILLIS) {
            return known;
        }
        PatternCatalogue fresh = latest();
        session = fresh;
        sessionAt = System.currentTimeMillis();
        return fresh;
    }

    /** Starts reading the repository in the background (once at a time), e.g. when step 2 opens. */
    public static void prefetch() {
        PatternCatalogue known = session;
        if (known != null && System.currentTimeMillis() - sessionAt < FRESH_MILLIS) return;
        if (!prefetching.compareAndSet(false, true)) return;
        Thread worker = new Thread(() -> {
            try {
                latestForSession();
            } catch (IOException e) {
                // The search falls back to the bundled copy and says why.
            } finally {
                prefetching.set(false);
            }
        }, "ontology-copilot-odp-catalogue");
        worker.setDaemon(true);
        worker.start();
    }

    /** The repository as it is now on GitHub, from the cache when that commit was read before. */
    public static PatternCatalogue latest() throws IOException {
        Object head = getJson(API + "/commits/master");
        String sha = Json.digString(head, "sha");
        String date = Json.digString(head, "commit", "committer", "date");
        if (sha == null || !sha.matches("[0-9a-f]{40}")) {
            throw new IOException("GitHub did not name the repository's latest commit.");
        }
        Path cached = cacheDirectory().resolve(sha + ".tsv");
        if (Files.isRegularFile(cached)) {
            return read(Files.newBufferedReader(cached, StandardCharsets.UTF_8), true);
        }
        PatternCatalogue built = build(sha, date == null ? "" : date);
        try {
            Files.createDirectories(cached.getParent());
            Path partial = cached.resolveSibling(sha + ".tsv.part");
            Files.write(partial, built.toTsv().getBytes(StandardCharsets.UTF_8));
            Files.move(partial, cached, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            // Not cached: the next search reads GitHub again.
        }
        return built;
    }

    @SuppressWarnings("unchecked")
    private static PatternCatalogue build(String commit, String date) throws IOException {
        Object tree = getJson(API + "/git/trees/" + commit + "?recursive=1");
        if (Boolean.TRUE.equals(Json.dig(tree, "truncated"))) {
            throw new IOException("GitHub sent only part of the repository's file list.");
        }
        Map<String, List<String[]>> folders = new LinkedHashMap<>();
        Object items = Json.dig(tree, "tree");
        if (items instanceof List) {
            for (Object item : (List<Object>) items) {
                String path = Json.digString(item, "path");
                if (!"blob".equals(Json.digString(item, "type")) || path == null) continue;
                String[] parts = path.split("/");
                if (parts.length != 2) continue;
                Object size = Json.dig(item, "size");
                folders.computeIfAbsent(parts[0], k -> new ArrayList<>()).add(new String[]{
                        path, Json.digString(item, "sha"), size == null ? "0" : String.valueOf(((Number) size).longValue())});
            }
        }
        // The description pages, a few at a time, from the CDN rather than the API.
        Map<String, Future<String>> pages = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            for (Map.Entry<String, List<String[]>> folder : folders.entrySet()) {
                if (owlFiles(folder.getValue()).isEmpty()) continue;
                String page = descriptionPage(folder.getKey(), folder.getValue());
                pages.put(folder.getKey(), pool.submit(() -> page == null ? ""
                        : new String(download(rawUri(commit, page)), StandardCharsets.UTF_8)));
            }
            List<Entry> entries = new ArrayList<>();
            for (Map.Entry<String, Future<String>> page : pages.entrySet()) {
                String markdown;
                try {
                    markdown = page.getValue().get();
                } catch (Exception e) {
                    markdown = "";
                }
                Entry entry = entryFor(page.getKey(), folders.get(page.getKey()), markdown);
                if (entry != null) entries.add(entry);
            }
            entries.sort((a, b) -> a.folder.compareToIgnoreCase(b.folder));
            return new PatternCatalogue(commit, date, true, entries);
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<String[]> owlFiles(List<String[]> files) {
        List<String[]> owl = new ArrayList<>();
        for (String[] file : files) {
            String lower = file[0].toLowerCase(Locale.ROOT);
            if (lower.endsWith(".owl") || lower.endsWith(".ttl") || lower.endsWith(".rdf")) owl.add(file);
        }
        return owl;
    }

    private static String descriptionPage(String folder, List<String[]> files) {
        String fallback = null;
        for (String[] file : files) {
            String name = file[0].substring(file[0].indexOf('/') + 1);
            if (!name.endsWith(".md") || name.equals("index.md")) continue;
            if (name.equalsIgnoreCase(folder + ".md")) return file[0];
            if (fallback == null) fallback = file[0];
        }
        return fallback;
    }

    /** Name, intent, domains and CQs from the page's table; the pattern's own OWL file first. */
    static Entry entryFor(String folder, List<String[]> files, String markdown) {
        List<String[]> owl = owlFiles(files);
        List<String[]> ordered = new ArrayList<>();
        String block = blockUrl(markdown);
        if (!block.isEmpty()) {
            String base = block.substring(block.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            for (String[] file : owl) if (fileName(file).toLowerCase(Locale.ROOT).equals(base)) ordered.add(file);
        }
        for (String[] file : owl) {
            if (!ordered.contains(file) && normalise(stem(fileName(file))).equals(normalise(folder))) ordered.add(file);
        }
        List<String[]> rest = new ArrayList<>();
        for (String[] file : owl) {
            String lower = fileName(file).toLowerCase(Locale.ROOT);
            if (!ordered.contains(file) && !IMPORTED.contains(lower) && !lower.startsWith("ex")) rest.add(file);
        }
        rest.sort((a, b) -> Long.compare(parseLong(a[2]), parseLong(b[2])));
        ordered.addAll(rest);
        if (ordered.isEmpty()) return null;
        String name = field(markdown, "Name");
        String intent = field(markdown, "Intent");
        if (intent.equalsIgnoreCase("stub")) intent = "";
        return new Entry(folder, name.isEmpty() ? folder.replace('_', ' ') : name, intent,
                field(markdown, "Domains"), field(markdown, "Competency Questions"), ordered);
    }

    // ------------------------------------------------------------------ tsv

    static PatternCatalogue read(BufferedReader reader, boolean live) throws IOException {
        String commit = "";
        String date = "";
        List<Entry> entries = new ArrayList<>();
        try (BufferedReader in = reader) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("#")) {
                    Matcher c = Pattern.compile("commit ([0-9a-f]{40})").matcher(line);
                    if (c.find() && commit.isEmpty()) commit = c.group(1);
                    Matcher d = Pattern.compile("of (\\d{4}-\\d{2}-\\d{2})").matcher(line);
                    if (d.find() && date.isEmpty()) date = d.group(1);
                    continue;
                }
                String[] cells = line.split("\t", -1);
                if (cells.length < 8) continue;
                List<String[]> files = new ArrayList<>();
                files.add(new String[]{cells[5], cells[6], cells[7]});
                if (cells.length > 8 && !cells[8].isEmpty()) {
                    for (String other : cells[8].split(";")) {
                        String[] parts = other.split("\\|");
                        if (parts.length == 3) files.add(parts);
                    }
                }
                entries.add(new Entry(cells[0], cells[1], cells[2], cells[3], cells[4], files));
            }
        }
        if (commit.isEmpty()) {
            throw new IOException("The pattern catalogue does not name its repository commit.");
        }
        return new PatternCatalogue(commit, date, live, entries);
    }

    String toTsv() {
        StringBuilder out = new StringBuilder();
        out.append("# ODPA patterns repository, https://github.com/odpa/patterns-repository, commit ")
                .append(commit).append(date.isEmpty() ? "" : " of " + date).append('\n');
        out.append("# folder\tname\tintent\tdomains\tcompetency questions\tpath\tgit blob sha1\tsize\t")
                .append("other OWL files (path|sha1|size;…)\n");
        for (Entry entry : entries) {
            StringBuilder others = new StringBuilder();
            for (int i = 1; i < entry.files.size(); i++) {
                if (others.length() > 0) others.append(';');
                others.append(String.join("|", entry.files.get(i)));
            }
            String[] first = entry.files.get(0);
            out.append(String.join("\t", tidy(entry.folder), tidy(entry.name), tidy(entry.intent),
                    tidy(entry.domains), tidy(entry.questions), first[0], first[1], first[2], others))
                    .append('\n');
        }
        return out.toString();
    }

    private static String tidy(String text) {
        return text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    // ------------------------------------------------------------------ use

    public String commit() {
        return commit;
    }

    /** Date of the commit, yyyy-mm-dd, or empty when unknown. */
    public String date() {
        return date.length() >= 10 ? date.substring(0, 10) : date;
    }

    /** True when read from GitHub now, false for the copy bundled with the plugin. */
    public boolean isLive() {
        return live;
    }

    public List<Entry> entries() {
        return entries;
    }

    /**
     * Patterns matching every word of {@code query}, best first: a name match outranks an
     * intent match, which outranks domains and competency questions. Empty query: all.
     */
    public List<Entry> search(String query) {
        String[] words = query == null ? new String[0]
                : query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Entry> found = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (Entry entry : entries) {
            String name = (entry.folder + " " + entry.name).toLowerCase(Locale.ROOT);
            String intent = entry.intent.toLowerCase(Locale.ROOT);
            String rest = (entry.domains + " " + entry.questions).toLowerCase(Locale.ROOT);
            int score = 0;
            boolean all = true;
            for (String word : words) {
                if (word.isEmpty()) continue;
                if (name.contains(word)) score += 10;
                else if (intent.contains(word)) score += 4;
                else if (rest.contains(word)) score += 1;
                else all = false;
            }
            if (!all) continue;
            int at = 0;
            while (at < found.size() && scores.get(at) >= score) at++;
            found.add(at, entry);
            scores.add(at, score);
        }
        return found;
    }

    /**
     * Downloads the pattern's OWL file at this catalogue's commit, checks it against the
     * git checksum and with {@code readable}; if it does not read as OWL (some folders hold
     * a saved web page), the folder's other OWL files are tried in turn.
     */
    public String fetch(Entry entry, Predicate<String> readable) throws IOException {
        List<String> problems = new ArrayList<>();
        for (String[] file : entry.files) {
            byte[] body;
            try {
                body = download(rawUri(commit, file[0]));
            } catch (IOException e) {
                problems.add(fileName(file) + ": " + e.getMessage());
                continue;
            }
            if (!gitBlobSha1(body).equals(file[1])) {
                problems.add(fileName(file) + " does not match the repository's checksum");
                continue;
            }
            String text = new String(body, StandardCharsets.UTF_8);
            if (readable.test(text)) {
                return text;
            }
            problems.add(fileName(file) + " is not readable OWL");
        }
        throw new IOException("no usable OWL file (" + String.join("; ", problems) + ")");
    }

    /** Where a pattern came from, for the input's note. */
    public String sourceNote(Entry entry) {
        return "From the ODPA patterns repository, github.com/odpa/patterns-repository, " + entry.folder
                + " at commit " + commit.substring(0, Math.min(12, commit.length()))
                + (date().isEmpty() ? "" : " (" + date() + ")") + ".";
    }

    // ------------------------------------------------------------------ http

    private static Object getJson(String url) throws IOException {
        String body = new String(download(URI.create(url)), StandardCharsets.UTF_8);
        try {
            return Json.parse(body);
        } catch (IllegalArgumentException e) {
            throw new IOException("GitHub sent something that is not JSON.", e);
        }
    }

    private static URI rawUri(String commit, String path) {
        StringBuilder encoded = new StringBuilder();
        for (String segment : path.split("/")) {
            if (encoded.length() > 0) encoded.append('/');
            encoded.append(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return URI.create(RAW_BASE + commit + "/" + encoded);
    }

    private static byte[] download(URI uri) throws IOException {
        if (!"https".equals(uri.getScheme())) {
            throw new IOException("Patterns are only read over https.");
        }
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", uri.getHost().startsWith("api.") ? "application/vnd.github+json" : "*/*")
                .GET().build();
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted.", e);
        }
        int status = response.statusCode();
        if ((status == 403 || status == 429) && uri.getHost().startsWith("api.")) {
            throw new IOException("GitHub's hourly limit for anonymous requests is reached.");
        }
        if (status != 200) {
            throw new IOException("GitHub answered HTTP " + status);
        }
        if (response.body().length > MAX_BYTES) {
            throw new IOException("larger than 5 MB");
        }
        return response.body();
    }

    /** Git's object id for a file: SHA-1 of "blob <length>\0" followed by the bytes. */
    static String gitBlobSha1(byte[] content) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(("blob " + content.length + "\0").getBytes(StandardCharsets.US_ASCII));
            byte[] digest = sha1.digest(content);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is not available.", e);
        }
    }

    static Path cacheDirectory() {
        String home = System.getProperty("user.home", ".");
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        return mac ? Paths.get(home, "Library", "Caches", "OntologyCopilot", "odpa-patterns")
                : Paths.get(home, ".cache", "OntologyCopilot", "odpa-patterns");
    }

    // ------------------------------------------------------------------ markdown

    /** A row "|  Name: | value |" of the pattern page's table, as plain text. */
    static String field(String markdown, String name) {
        Matcher row = Pattern.compile("^\\|\\s*" + Pattern.quote(name) + ":?\\s*\\|(.*?)\\|\\s*$",
                Pattern.MULTILINE).matcher(markdown == null ? "" : markdown);
        return row.find() ? clean(row.group(1)) : "";
    }

    private static String blockUrl(String markdown) {
        Matcher row = Pattern.compile("Reusable OWL Building Block:?\\s*\\|(.*?)\\|\\s*$", Pattern.MULTILINE)
                .matcher(markdown == null ? "" : markdown);
        if (!row.find()) return "";
        Matcher url = Pattern.compile("https?://[^\\s)\\]\"&]+\\.(?:owl|ttl|rdf)").matcher(row.group(1));
        return url.find() ? url.group() : "";
    }

    private static String clean(String cell) {
        String text = cell.replaceAll("<li>\\s*", "").replace("</li>", "; ")
                .replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replaceAll("\\s+", " ").trim();
        return text.replaceAll("^[ ;]+|[ ;]+$", "");
    }

    private static String fileName(String[] file) {
        return file[0].substring(file[0].lastIndexOf('/') + 1);
    }

    private static String stem(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String normalise(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static long parseLong(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** For tests: a catalogue read from TSV text. */
    static PatternCatalogue fromTsv(String tsv) throws IOException {
        return read(new BufferedReader(new StringReader(tsv)), false);
    }
}
