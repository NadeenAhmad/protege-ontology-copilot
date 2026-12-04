package com.example.protege.copilot.analysis;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * Persists successfully parsed generated ontology drafts as Turtle files.
 *
 * <p>The Copilot's review/apply flow remains unchanged: saving a draft does not merge
 * anything into the active Protégé ontology. It simply gives the user a durable copy
 * of what the generation method produced.</p>
 */
public final class GeneratedDraftStore {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);

    private GeneratedDraftStore() {
    }

    /**
     * Saves the exact Turtle that successfully parsed.
     *
     * @return the absolute path of the saved draft
     */
    public static Path saveTurtle(String turtle, String projectTitle) throws IOException {
        String home = System.getProperty("user.home", ".");
        Path directory = Paths.get(home, "Documents", "OntologyCopilot", "generated");
        Files.createDirectories(directory);

        String stem = slug(projectTitle);
        String filename = stem + "-" + LocalDateTime.now().format(STAMP) + ".ttl";
        Path output = directory.resolve(filename).toAbsolutePath().normalize();
        Files.write(output, turtle.getBytes(StandardCharsets.UTF_8));
        return output;
    }

    /**
     * Durable trace for a complete NeOn-GPT run, created BEFORE Turtle parsing.
     * The raw model output is deliberately saved as .original.ttl.txt: it may be
     * invalid Turtle and must not masquerade as an importable ontology.
     */
    public static final class NeonRunFiles {
        private final Path stem;
        private final Path original;
        private final Path trace;

        private NeonRunFiles(Path stem, Path original, Path trace) {
            this.stem = stem;
            this.original = original;
            this.trace = trace;
        }

        public Path original() { return original; }
        public Path trace() { return trace; }

        /** Save ONLY a successfully parsed draft. Never overwrites raw output. */
        public Path saveParsed(String turtle) throws IOException {
            Path output = Paths.get(stem.toString() + ".ttl");
            Files.write(output, turtle.getBytes(StandardCharsets.UTF_8));
            return output;
        }

        /** Append a status record without changing any historical stage outputs. */
        public void record(String message) throws IOException {
            Files.write(trace, ("\n## Post-generation status\n\n" + message + "\n")
                    .getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.APPEND);
        }
    }

    /**
     * Archive the original NeOn-GPT output and ALL stage responses regardless of
     * parser success. Use a random suffix to avoid overwriting simultaneous runs.
     */
    public static NeonRunFiles archiveNeonRun(String originalTurtle,
                                                String stageMarkdown,
                                                String projectTitle) throws IOException {
        Path dir = defaultDirectory();
        Files.createDirectories(dir);
        String name = slug(projectTitle) + "-" + LocalDateTime.now().format(STAMP)
                + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path stem = dir.resolve(name).toAbsolutePath().normalize();
        Path original = Paths.get(stem.toString() + ".ttl.original.txt");
        Path trace = Paths.get(stem.toString() + ".ttl.neon-stages.md");
        Files.write(original, (originalTurtle == null ? "" : originalTurtle)
                .getBytes(StandardCharsets.UTF_8));
        Files.write(trace, stageMarkdown.getBytes(StandardCharsets.UTF_8));
        return new NeonRunFiles(stem, original, trace);
    }

    /**
     * A new file for the finished stages of a NeOn-GPT run in progress, so a Stop, a failure
     * or a crash loses nothing. Deleted when the run completes and the full trace is archived.
     */
    public static Path newNeonProgressFile(String projectTitle) throws IOException {
        Path dir = defaultDirectory();
        Files.createDirectories(dir);
        String name = slug(projectTitle) + "-" + LocalDateTime.now().format(STAMP)
                + "-" + UUID.randomUUID().toString().substring(0, 8) + ".neon-progress.md";
        return dir.resolve(name).toAbsolutePath().normalize();
    }

    /** A unique run directory for Ontogenia per-step answers; never reuses an existing folder. */
    public static Path createRunDirectory(String method, String projectTitle) throws IOException {
        Path directory = defaultDirectory().resolve(slug(method) + "-" + slug(projectTitle) + "-"
                + LocalDateTime.now().format(STAMP) + "-"
                + UUID.randomUUID().toString().substring(0, 8)).toAbsolutePath().normalize();
        Files.createDirectories(directory);
        return directory;
    }

    /** Write a single ordinary file within a run folder, not to arbitrary disk paths. */
    public static Path writeText(Path directory, String fileName, String text) throws IOException {
        Path canonical = directory.toAbsolutePath().normalize();
        Path output = canonical.resolve(fileName).normalize();
        if (!output.getParent().equals(canonical)) {
            throw new IOException("Refusing to write outside the run folder: " + fileName);
        }
        Files.write(output, (text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
        return output;
    }

    /** Default folder shown in documentation/UI. */
    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        return Paths.get(home, "Documents", "OntologyCopilot", "generated")
                .toAbsolutePath().normalize();
    }

    private static String slug(String title) {
        String text = title == null ? "" : title.trim().toLowerCase(Locale.ROOT);
        String slug = text.replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.isEmpty()) {
            slug = "generated-ontology";
        }
        return slug.length() <= 60 ? slug : slug.substring(0, 60).replaceAll("-+$", "");
    }
}
