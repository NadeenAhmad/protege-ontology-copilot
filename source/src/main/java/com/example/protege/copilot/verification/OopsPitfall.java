package com.example.protege.copilot.verification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Since 0.9.28: one pitfall from an OOPS! answer, as OOPS! words it, with its importance and the elements
 * it is about. Elements come in groups: one element (P04 "unconnected"), or a pair or more that belong together
 * (P05 "might not be inverse of"). A pitfall is a suggestion to look at, not proof of an error.
 */
public final class OopsPitfall {
    public enum Importance {
        CRITICAL("Critical"), IMPORTANT("Important"), MINOR("Minor");

        private final String label;

        Importance(String label) { this.label = label; }

        public String label() { return label; }

        static Importance of(String text) {
            String t = text == null ? "" : text.trim().toLowerCase(java.util.Locale.ROOT);
            if (t.startsWith("critical")) return CRITICAL;
            if (t.startsWith("important")) return IMPORTANT;
            return MINOR;
        }
    }

    private final String code;
    private final String name;
    private final String description;
    private final Importance importance;
    private final List<List<String>> groups;

    public OopsPitfall(String code, String name, String description, Importance importance,
                       List<List<String>> groups) {
        this.code = code == null ? "" : code.trim();
        this.name = name == null ? "" : name.trim();
        this.description = description == null ? "" : description.trim();
        this.importance = importance == null ? Importance.MINOR : importance;
        List<List<String>> copy = new ArrayList<>();
        if (groups != null) {
            for (List<String> group : groups) {
                if (group != null && !group.isEmpty()) copy.add(Collections.unmodifiableList(new ArrayList<>(group)));
            }
        }
        this.groups = Collections.unmodifiableList(copy);
    }

    public String code() { return code; }
    public String name() { return name; }
    public String description() { return description; }
    public Importance importance() { return importance; }
    /** The affected elements (IRIs), grouped as OOPS! groups them. Empty for a pitfall about the whole ontology. */
    public List<List<String>> groups() { return groups; }

    /** Every affected element once, in order. */
    public Set<String> elements() {
        Set<String> out = new LinkedHashSet<>();
        for (List<String> group : groups) out.addAll(group);
        return out;
    }

    /**
     * The same pitfall with only the groups that name one of {@code draft}'s elements, or null when none does.
     * A pitfall about the whole ontology (no elements) is kept as it is.
     */
    public OopsPitfall onlyTouching(Set<String> draft) {
        if (groups.isEmpty()) return this;
        List<List<String>> kept = new ArrayList<>();
        for (List<String> group : groups) {
            for (String element : group) {
                if (draft.contains(element)) {
                    kept.add(group);
                    break;
                }
            }
        }
        if (kept.isEmpty()) return null;
        return kept.size() == groups.size() ? this : new OopsPitfall(code, name, description, importance, kept);
    }

    /** "Defining wrong inverse relationships" or, without a name, the code. */
    public String title() {
        return name.isEmpty() ? (code.isEmpty() ? "Pitfall" : code) : name;
    }
}
