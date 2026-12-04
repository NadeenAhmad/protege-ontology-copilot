package com.example.protege.copilot.verification;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Optional, syntax-only Turtle verification via a bundled Python script and RDFLib.
 * No shell invocation, downloads, network requests or mutations of live ontologies.
 * The Python environment must already contain RDFLib. Failures NEVER count as PASS.
 */
public final class RdflibSyntaxValidator {
    private static final int MAX_BYTES = 3_000_000;
    private static final long TIMEOUT_SECONDS = 20;
    private static final String SCRIPT_RESOURCE = "/verification/rdflib_validate.py";

    public enum Status { PASS, INVALID_TURTLE, UNAVAILABLE, TOOL_ERROR, INPUT_TOO_LARGE, TIMEOUT }

    public static final class Result {
        private final Status status;
        private final String detail;
        private final int triples;
        private final String diagnostic;
        private Result(Status status, String detail, int triples) {
            this(status, detail, triples, detail);
        }
        private Result(Status status, String detail, int triples, String diagnostic) {
            this.status = status;
            this.detail = detail;
            this.triples = triples;
            this.diagnostic = diagnostic == null ? "" : diagnostic;
        }
        public Status status() { return status; }
        public String detail() { return detail; }
        public int triples() { return triples; }
        public boolean passed() { return status == Status.PASS; }
        /** The message plus the validator's line=/column=/why= lines, for {@link SyntaxErrorLocation}. */
        public String diagnostic() { return diagnostic; }
        /** Where the error is in {@code turtle}, with the surrounding lines. */
        public SyntaxErrorLocation location(String turtle) {
            return SyntaxErrorLocation.find(diagnostic, turtle);
        }
    }

    private RdflibSyntaxValidator() { }

    /** Validate an RDF/Turtle document before OWLAPI parsing or use in a proposed ontology. */
    public static Result validate(String turtle) {
        if (turtle == null) return result(Status.INVALID_TURTLE, "Turtle input is null.");
        byte[] bytes = turtle.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) return result(Status.INPUT_TOO_LARGE, "Turtle input exceeds 3 MB.");
        Path script = null;
        Path input = null;
        Path log = null;
        Process process = null;
        try {
            script = Files.createTempFile("copilot-rdflib-", ".py");
            try (InputStream resource = RdflibSyntaxValidator.class.getResourceAsStream(SCRIPT_RESOURCE)) {
                if (resource == null) return result(Status.UNAVAILABLE, "Bundled RDFLib validator script is missing.");
                Files.copy(resource, script, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            input = Files.createTempFile("copilot-turtle-", ".ttl");
            Files.write(input, bytes);
            log = Files.createTempFile("copilot-rdflib-output-", ".log");
            String python = pythonInUse();
            process = new ProcessBuilder(python, "-I", script.toString(), input.toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                return result(Status.TIMEOUT, "RDFLib validation timed out after 20 seconds.");
            }
            String output;
            StringBuilder structured = new StringBuilder();
            try (BufferedReader reader = Files.newBufferedReader(log, StandardCharsets.UTF_8)) {
                String first = reader.readLine();
                output = first == null ? "" : first.substring(0, Math.min(first.length(), 1000));
                String next;
                int extra = 0;
                while ((next = reader.readLine()) != null && extra++ < 8) {
                    if (next.startsWith("line=") || next.startsWith("column=") || next.startsWith("why=")) {
                        structured.append('\n').append(next, 0, Math.min(next.length(), 320));
                    }
                }
            }
            int code = process.exitValue();
            if (code == 0) {
                if (output.startsWith("triples=")) {
                    try {
                        int count = Integer.parseInt(output.substring(8));
                        if (count >= 0) return new Result(Status.PASS, "Turtle syntax parsed with RDFLib.", count);
                    } catch (NumberFormatException ignored) { /* invalid protocol */ }
                }
                return result(Status.TOOL_ERROR, "RDFLib response is not a valid success record.");
            }
            if (code == 10) return new Result(Status.INVALID_TURTLE, output, -1, output + structured);
            if (code == 20) return result(Status.UNAVAILABLE, output + " (Python used: " + python + ")");
            if (code == 40) return result(Status.INPUT_TOO_LARGE, output);
            return result(Status.TOOL_ERROR, "RDFLib validator failed: " + output);
        } catch (IOException ex) {
            return result(Status.UNAVAILABLE, "Python/RDFLib validator could not start: " + ex.getMessage()
                    + " (Python used: " + pythonInUse() + ")");
        } catch (InterruptedException ex) {
            if (process != null) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return result(Status.TOOL_ERROR, "RDFLib validation interrupted.");
        } finally {
            deleteQuietly(input);
            deleteQuietly(script);
            deleteQuietly(log);
        }
    }

    private static Result result(Status status, String message) {
        return new Result(status, message == null ? "" : message, -1);
    }
    private static void deleteQuietly(Path file) {
        if (file != null) try { Files.deleteIfExists(file); } catch (IOException ignored) { }
    }

    private static final String PYTHON_PREFERENCE = "rdflib-python";
    /** The choice made in this session; null until the user chooses. */
    private static volatile String sessionPython;

    /**
     * The interpreter the check runs: {@code COPILOT_PYTHON} if set, else the one chosen in
     * Settings ("Choose Python…"), else the first Homebrew or python.org interpreter found.
     */
    public static String pythonInUse() {
        String python = System.getenv("COPILOT_PYTHON");
        if (python != null && !python.trim().isEmpty()) return python.trim();
        String chosen = chosenPython();
        if (!chosen.isEmpty()) return chosen;
        return defaultPython();
    }

    /** The interpreter chosen in Settings, or "" when none was chosen. */
    public static String chosenPython() {
        if (sessionPython != null) return sessionPython;
        try {
            return java.util.prefs.Preferences.userRoot().node("ontology-copilot")
                    .get(PYTHON_PREFERENCE, "").trim();
        } catch (RuntimeException | Error e) {
            return "";
        }
    }

    /** Remembers the interpreter for later sessions; an empty value goes back to automatic. */
    public static void setChosenPython(String path) {
        sessionPython = path == null ? "" : path.trim();
        forgetAvailability();
        try {
            java.util.prefs.Preferences node = java.util.prefs.Preferences.userRoot().node("ontology-copilot");
            if (path == null || path.trim().isEmpty()) node.remove(PYTHON_PREFERENCE);
            else node.put(PYTHON_PREFERENCE, path.trim());
            node.flush();
        } catch (Exception | Error ignored) {
            // A preference that cannot be stored only means the choice lasts for this session.
        }
    }

    /** The command to install RDFLib for {@link #pythonInUse()}. */
    public static String installCommand() {
        return quote(pythonInUse()) + " -m pip install rdflib";
    }

    private static String quote(String path) {
        return path.contains(" ") ? "\"" + path + "\"" : path;
    }

    /** Since 0.9.23: how a user gets RDFLib for the plugin; since 0.9.27 the button in Settings does it. */
    public static final String SETUP_HINT = "To set it up, click \"Install RDFLib\" in Model & Settings ▸ Ontology draft quality check "
            + "(or run install.sh again).";

    /** Since 0.9.23: the private environment install.sh (since 0.9.27 also the plugin) sets up, with RDFLib in it. */
    public static String privatePython() {
        String home = System.getProperty("user.home", ".");
        return RdflibInstaller.windows()
                ? home + "\\.ontology-copilot\\python\\Scripts\\python.exe"
                : home + "/.ontology-copilot/python/bin/python3";
    }

    /** Since 0.9.27: whether RDFLib loads for {@link #pythonInUse()}, remembered until something changes. */
    private static volatile String availableFor;
    private static volatile boolean available;

    /** True when the check can run. The first call starts Python (well under a second); later calls are free. */
    public static boolean isAvailable() {
        String python = pythonInUse();
        if (python.equals(availableFor)) return available;
        boolean loads;
        try {
            Process p = new ProcessBuilder(python, "-I", "-c", "import rdflib").redirectErrorStream(true).start();
            p.getInputStream().close();
            loads = p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
            if (p.isAlive()) p.destroyForcibly();
        } catch (java.io.IOException e) {
            loads = false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            loads = false;
        }
        available = loads;
        availableFor = python;
        return loads;
    }

    /** After an install or a new choice of Python, look again. */
    public static void forgetAvailability() {
        availableFor = null;
    }

    /**
     * Since 0.9.23: one or two sentences for the user when the RDFLib check could not run, with how to fix it;
     * "" when it ran (passed or found an error).
     */
    public static String notRunNote(Result result) {
        if (result == null || result.passed() || result.status() == Status.INVALID_TURTLE) return "";
        if (result.status() == Status.UNAVAILABLE) {
            return "RDFLib was not found for " + pythonInUse() + ". " + SETUP_HINT;
        }
        return "The RDFLib check could not run: " + result.detail();
    }

    /**
     * Protégé started from the Dock or Finder has no Homebrew directories on its PATH,
     * so plain "python3" is Apple's /usr/bin/python3, which normally lacks rdflib.
     * Prefer the plugin's private environment (since 0.9.23), then a Homebrew or python.org interpreter.
     */
    static String defaultPython() {
        for (String candidate : new String[]{privatePython(), "/opt/homebrew/bin/python3", "/usr/local/bin/python3",
                "/Library/Frameworks/Python.framework/Versions/Current/bin/python3"}) {
            if (new java.io.File(candidate).canExecute()) {
                return candidate;
            }
        }
        return "python3";
    }
}
