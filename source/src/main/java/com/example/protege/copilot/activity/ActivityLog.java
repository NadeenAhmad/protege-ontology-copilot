package com.example.protege.copilot.activity;

import com.example.protege.copilot.llm.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * A local record of what is done with the Copilot, kept for research the user may choose
 * to share. Nothing here is sent anywhere.
 *
 * <p>A session starts when the view opens and ends when the ontology is saved or the view
 * closes. Each session writes, in {@code ~/Documents/OntologyCopilot/activity}:</p>
 * <ul>
 *   <li>{@code <session>-events.jsonl}: one JSON object per line: time, event and its
 *       details (steps, method choice, inputs, runs, chat, proposals, ticks, Apply,
 *       Discard, explanations, settings, saves);</li>
 *   <li>{@code <session>-explanations.md}: every explanation given in the session.</li>
 * </ul>
 * <p>API keys are never written; settings events name the provider and model only.</p>
 */
public final class ActivityLog {

    private static final DateTimeFormatter SESSION = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final Path folder;
    private volatile boolean enabled = true;
    private String session;
    private int explanations;

    public ActivityLog(Path folder) {
        this(folder, true);
    }

    public ActivityLog(Path folder, boolean enabled) {
        this.folder = folder;
        this.enabled = enabled;
        this.session = LocalDateTime.now().format(SESSION);
    }

    public static Path defaultFolder() {
        return Paths.get(System.getProperty("user.home", "."), "Documents", "OntologyCopilot", "activity")
                .toAbsolutePath().normalize();
    }

    public Path folder() {
        return folder;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled && !enabled) {
            event("logging_off");
        }
        this.enabled = enabled;
        if (enabled) {
            event("logging_on");
        }
    }

    public synchronized Path eventsFile() {
        return folder.resolve(session + "-events.jsonl");
    }

    public synchronized Path explanationsFile() {
        return folder.resolve(session + "-explanations.md");
    }

    /**
     * Records one event. {@code fields} alternate name and value; values are written as
     * JSON strings, numbers or booleans.
     */
    public synchronized void event(String type, Object... fields) {
        if (!enabled) {
            return;
        }
        StringBuilder line = new StringBuilder("{\"time\":").append(Json.quote(LocalDateTime.now().format(TIME)))
                .append(",\"session\":").append(Json.quote(session))
                .append(",\"event\":").append(Json.quote(type));
        for (int i = 0; i + 1 < fields.length; i += 2) {
            Object value = fields[i + 1];
            line.append(',').append(Json.quote(String.valueOf(fields[i]))).append(':');
            if (value instanceof Number || value instanceof Boolean) {
                line.append(value);
            } else {
                line.append(Json.quote(value == null ? "" : String.valueOf(value)));
            }
        }
        line.append("}\n");
        append(eventsFile(), line.toString());
    }

    /** Adds one explanation (Markdown) to the session's explanations file. */
    public synchronized void explanation(String markdown) {
        if (!enabled) {
            return;
        }
        if (explanations++ == 0) {
            append(explanationsFile(), "# Explanations, session " + session + "\n\n");
        }
        append(explanationsFile(), markdown.trim() + "\n\n---\n\n");
    }

    /** Ends this session (ontology saved, view closed) and starts the next one. */
    public synchronized void endSession(String reason) {
        event("session_end", "reason", reason);
        String next = LocalDateTime.now().format(SESSION);
        session = next.equals(session) ? next + "b" : next;
        explanations = 0;
    }

    private void append(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, text.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            // A full disk or a missing folder must never break the Copilot itself.
        }
    }
}
