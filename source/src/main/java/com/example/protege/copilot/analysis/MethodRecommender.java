package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CompetencyQuestion;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProjectRequirements;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Recommends an LLM-based ontology generation method, and emits the result as
 * Markdown.
 *
 * The selection rule is deliberately literal: each method's card states what it
 * <em>requires</em>, so a method whose required inputs you have not supplied is not
 * a recommendation, it is a shopping list. Methods are scored on how well their
 * required inputs are satisfied, then on optional inputs, and ties break toward the
 * more specialised method - RIGOR was built for a relational schema, so given one it
 * beats a general-purpose pipeline.
 *
 * Runs on local rules: no API key, no network, no ontology needed.
 */
public final class MethodRecommender {

    private MethodRecommender() {
    }

    /** One scored candidate. */
    private static final class Scored {
        final Methodology method;
        int score;
        final List<String> satisfied = new ArrayList<>();
        final List<String> missing = new ArrayList<>();
        /** Inputs the user can add with one click on step 2 (Ontogenia's patterns): not a blocker. */
        final List<String> addable = new ArrayList<>();
        /** The user's methodology or reuse choice points at this method. */
        boolean preferred;
        /** Since 0.9.33: required inputs the user ticked in step 1 but hasn't added in step 2 yet. */
        final List<String> pending = new ArrayList<>();

        /** What is still to add before it can run: missing, then ticked but not added, then one-click patterns. */
        List<String> toAdd() {
            List<String> all = new ArrayList<>(missing);
            for (String each : pending) all.add(each + " (you have it: add it in step 2)");
            all.addAll(addable);
            return all;
        }

        Scored(Methodology method) {
            this.method = method;
        }

        boolean isRunnable() {
            return missing.isEmpty();
        }
    }

    /**
     * The best method that is both compatible with the supplied inputs and actually
     * executable in this build. Phase 4 intentionally exposes future method profiles
     * without pretending their research pipelines are already integrated.
     */
    public static String recommendedMethodName(CopilotProject project) {
        List<Scored> ranked = sorted(project);
        Scored pick = preferredPick(ranked, project);
        Scored available = pick != null ? pick : bestAvailable(ranked);
        return available == null ? null : available.method.name();
    }

    /**
     * An explicit choice on the brief (methodology, or a reuse policy) is decisive:
     * the best executable method it points to is recommended even before all of its
     * inputs exist, and the report lists what is still missing. A +5 preference could
     * otherwise never outweigh a missing required input, so choosing eXtreme Design
     * with only a domain filled in still recommended Direct NL→OWL.
     */
    private static Scored preferredPick(List<Scored> ranked, CopilotProject project) {
        // Since 0.9.33: what the user has decides first, ticked in step 1 or added in
        // step 2, and it outweighs the methodology field (as a schema already did).
        Methodology decided = decidedByMaterial(project);
        if (decided != null) {
            for (Scored candidate : ranked) {
                if (candidate.method == decided) return candidate;
            }
        }
        for (Scored candidate : ranked) {
            if (candidate.preferred && candidate.method.executable() && candidate.isRunnable()) {
                return candidate;
            }
        }
        for (Scored candidate : ranked) {
            if (candidate.preferred && candidate.method.executable()) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Since 0.9.33: a database schema → RIGOR-Lite; otherwise design patterns → Ontogenia; otherwise
     * ontologies to reuse → NeOn-GPT; otherwise null (the methodology field and the scores decide, as before).
     */
    public static Methodology decidedByMaterial(CopilotProject project) {
        if (hasSignal(project, Methodology.Signal.DB_SCHEMA)) return Methodology.RIGOR;
        if (hasSignal(project, Methodology.Signal.DESIGN_PATTERNS)) return Methodology.ONTOGENIA;
        if (hasSignal(project, Methodology.Signal.ONTOLOGY_FRAGMENT)) return Methodology.NEON_GPT;
        return null;
    }

    private static List<Scored> sorted(CopilotProject project) {
        List<Scored> ranked = score(project);
        ranked.sort(Comparator
                .comparingInt((Scored s) -> -s.score)
                .thenComparingInt(s -> -s.method.specificity())
                .thenComparing(s -> s.method.name()));
        return ranked;
    }

    private static Scored bestRunnable(List<Scored> ranked) {
        for (Scored candidate : ranked) {
            if (candidate.isRunnable()) {
                return candidate;
            }
        }
        return null;
    }

    private static Scored bestAvailable(List<Scored> ranked) {
        for (Scored candidate : ranked) {
            if (candidate.isRunnable() && candidate.method.executable()) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * The first block of {@link #recommend}: the recommended method, what it still needs,
     * why it fits and whether it is approved. The tables and the method profiles are in
     * the full report.
     */
    public static String brief(CopilotProject project) {
        String full = recommend(project);
        int cut = full.indexOf("\n## ");
        String head = cut < 0 ? full : full.substring(0, cut);
        StringBuilder out = new StringBuilder();
        for (String line : head.split("\n", -1)) {
            if (!line.startsWith("> **Available in this build.**")) out.append(line).append('\n');
        }
        return out.toString().trim() + "\n\n*Method details… shows the comparison and every method profile.*\n";
    }

    /**
     * Since 0.9.30: the page describes the method picked under "Method to use", not always the
     * recommended one. For the recommended method (or when no method can be recommended) this is {@link #brief}; for
     * another method its name, description, paper(s), what it still needs, and one line naming the recommendation.
     */
    public static String briefFor(CopilotProject project, String chosenName) {
        List<Scored> ranked = sorted(project);
        Scored pick = preferredPick(ranked, project);
        Scored available = pick != null ? pick : bestAvailable(ranked);
        Scored chosen = null;
        for (Scored candidate : ranked) {
            if (candidate.method.name().equals(chosenName)) chosen = candidate;
        }
        if (chosen == null || available == null || chosen == available) return brief(project);

        StringBuilder out = new StringBuilder();
        out.append("# Your choice: ").append(chosen.method.name()).append("\n\n");
        out.append(chosen.method.oneLiner()).append("\n\n");
        out.append(papers(chosen.method));
        List<String> toAdd = chosen.toAdd();
        if (!toAdd.isEmpty()) {
            out.append("> **Still to add before running:** ").append(String.join("; ", toAdd))
               .append(". Add it on the Inputs step (or in Purpose & scope), then run.\n\n");
        }
        if (!chosen.satisfied.isEmpty()) {
            out.append("**What it already has:** ").append(String.join("; ", chosen.satisfied)).append(".\n\n");
        }
        out.append(notUsedLine(project, chosen.method));
        out.append("**Recommended for your inputs:** ").append(available.method.name()).append(" (")
           .append(tagline(available.method)).append("). Pick it under *LLM-based Ontology Generation Method* to see why.\n\n");
        String approved = project.approvedMethod();
        if (approved.isEmpty()) {
            out.append("> **Not yet approved.** Click *Approve method* to use ").append(chosen.method.name())
               .append(".\n\n");
        } else {
            out.append("> **Approved:** ").append(approved).append(".\n\n");
        }
        return out.toString().trim() + "\n\n*Method details… shows the comparison and every method profile.*\n";
    }

    /** Builds the full recommendation as a Markdown document. */
    public static String recommend(CopilotProject project) {
        ProjectRequirements requirements = project.requirements();
        List<Scored> ranked = sorted(project);
        Scored bestFit = bestRunnable(ranked);
        Scored pick = preferredPick(ranked, project);
        Scored available = pick != null ? pick : bestAvailable(ranked);

        StringBuilder out = new StringBuilder();

        if (available != null) {
            out.append("# Recommended now: ").append(available.method.name()).append("\n\n");
            out.append(available.method.oneLiner()).append("\n\n");
            out.append(papers(available.method));
            List<String> toAdd = available.toAdd();
            if (!toAdd.isEmpty()) {
                out.append("> **Still to add before running:** ")
                   .append(String.join("; ", toAdd))
                   .append(". Add it on the Inputs step (or in Purpose & scope), then run.\n\n");
            }
            if (!available.satisfied.isEmpty()) {
                out.append("**Why it fits:** ")
                   .append(String.join("; ", available.satisfied)).append(".\n\n");
            }
            out.append(notUsedLine(project, available.method));
            out.append(methodologyNotFollowed(project, available.method));
            out.append(alternatives(ranked, available));
            out.append("> **Available in this build.** The executable adapter runs "
                    + "generation → Change Preview → Apply/Discard.\n\n");

            String approved = project.approvedMethod();
            if (approved.isEmpty()) {
                out.append("> **Not yet approved.** Choose the available method below and click "
                        + "*Approve method* before generation.\n\n");
            } else {
                out.append("> **Approved:** ").append(approved).append(".\n\n");
            }
        } else if (bestFit != null) {
            out.append("# Best fit: ").append(bestFit.method.name()).append(" (planned)\n\n");
            out.append(bestFit.method.oneLiner()).append("\n\n");
            out.append(papers(bestFit.method));
            out.append("This method matches the supplied inputs, but its execution pipeline is "
                    + "not integrated yet. Supply the required input or select one of the "
                    + "executable methods when you want to generate now.\n\n");
        } else {
            out.append("# Not enough input yet\n\n");
            out.append("No generation method has all of its required inputs yet. The table below "
                    + "shows what each method needs. For the Phase-4 executable baseline, provide "
                    + "at least a domain description or intended purpose.\n\n");
        }

        out.append(reuseOptions(project, requirements));
        out.append(whatYouHave(project, requirements));
        out.append(comparison(ranked));

        Scored detail = available != null ? available : bestFit;
        if (detail != null) {
            out.append("\n## ").append(detail.method.name()).append(" in full\n\n");
            out.append(detail.method.toMarkdownCard());
            out.append('\n').append(notesFor(detail, project));
        }

        out.append("\n## All method profiles\n\n");
        for (Scored candidate : ranked) {
            if (detail != null && candidate == detail) {
                continue;
            }
            out.append("### ").append(candidate.method.name());
            out.append(candidate.method.executable() ? " — available" : " — planned");
            out.append("\n\n");
            out.append(candidate.method.toMarkdownCard()).append('\n');
        }

        out.append("\n---\n\n*Produced by local rules — no model call. Method profiles can be "
                + "compared now; Direct NL→OWL, NeOn-GPT, Ontogenia and RIGOR-Lite are executable.*\n");
        return out.toString();
    }

    /** One line on what each runnable method is good for, to show beside the recommendation. */
    private static String tagline(Methodology method) {
        if (method == Methodology.DIRECT_NL_OWL) return "a quick one-call draft";
        if (method == Methodology.NEON_GPT) return "a staged, methodology-guided draft from the domain description, with verification";
        if (method == Methodology.ONTOGENIA) return "pattern-based, one competency question at a time";
        if (method == Methodology.RIGOR) return "from your relational schema, table by table";
        return method.oneLiner();
    }

    /** The other methods that can run with what the user has, so the choice stays theirs. */
    private static String alternatives(List<Scored> ranked, Scored chosen) {
        List<String> others = new ArrayList<>();
        for (Scored candidate : ranked) {
            if (candidate == chosen || !candidate.isRunnable()) continue;
            others.add("**" + candidate.method.name() + "** (" + tagline(candidate.method)
                    + (candidate.addable.isEmpty() ? "" : "; add design patterns first") + ")");
        }
        if (others.isEmpty()) return "";
        return "**Other methods you can run now:** " + String.join("; ", others)
                + ". You can approve one of them instead.\n\n";
    }

    /** The method's paper(s), under its one-line description. */
    public static String papers(Methodology method) {
        List<String> citations = method.citations();
        if (citations.isEmpty()) return "";
        if (citations.size() == 1) return "**Paper:** " + citations.get(0) + "\n\n";
        StringBuilder out = new StringBuilder("**Papers:**\n\n");
        for (String citation : citations) out.append("- ").append(citation).append('\n');
        return out.append('\n').toString();
    }

    // ------------------------------------------------------------------ scoring

    private static List<Scored> score(CopilotProject project) {
        List<Scored> ranked = new ArrayList<>();
        for (Methodology method : Methodology.all()) {
            // Only methods that run in this build are recommended or compared (OntoExtend is out for now).
            if (!method.executable()) continue;
            Scored scored = new Scored(method);

            // Every group must be satisfied; within a group, any one alternative does.
            for (Set<Methodology.Signal> group : method.requirementGroups()) {
                List<String> met = new ArrayList<>();
                List<String> onlyTicked = new ArrayList<>();
                for (Methodology.Signal signal : group) {
                    if (hasSignal(project, signal)) {
                        met.add(signal.label());
                        if (!supplied(project, signal)) onlyTicked.add(signal.label());
                    }
                }
                // Since 0.9.33: ticked in step 1 counts, and is listed as still to add in step 2.
                if (!met.isEmpty() && onlyTicked.size() == met.size()) {
                    scored.pending.add(String.join(" or ", onlyTicked));
                }
                if (met.isEmpty() && group.equals(java.util.EnumSet.of(Methodology.Signal.DESIGN_PATTERNS))) {
                    // One click away (Search ODP patterns…), so not a blocker; a small cost keeps a
                    // method whose inputs are all there ahead of it.
                    scored.addable.add("ontology design patterns (find them with Search ODP patterns… on step 2)");
                    scored.score -= 5;
                    continue;
                }
                if (met.isEmpty()) {
                    List<String> wanted = new ArrayList<>();
                    for (Methodology.Signal signal : group) {
                        wanted.add(signal.label());
                    }
                    scored.missing.add(String.join(" or ", wanted));
                } else {
                    scored.score += 10;
                    // Since 0.9.34: "you have" when it is only ticked in step 1 ("supplied" read as already added).
                    scored.satisfied.add((onlyTicked.size() == met.size() ? "you have " : "you supplied ")
                            + String.join(" and ", met));
                }
            }

            for (Methodology.Signal optional : method.optionalInputs()) {
                if (hasSignal(project, optional)) {
                    // CQs and user stories suit every method, so they never steer the
                    // recommendation; only a method that requires them scores for them.
                    if (optional != Methodology.Signal.COMPETENCY_QUESTIONS
                            && optional != Methodology.Signal.USER_STORIES) {
                        scored.score += 3;
                    }
                    scored.satisfied.add(optional.label() + " can serve as extra context");
                }
            }

            // Stated methodology and reuse preferences: worth less than a required
            // input (+10), more than optional context (+3), and never make a method runnable.
            List<String> chosen = preferences(project, method);
            scored.preferred = !chosen.isEmpty();
            for (String reason : chosen) {
                scored.score += 5;
                scored.satisfied.add(reason);
            }

            // Since 0.9.33 there is no "must align": reuse is a tick, and it steers the pick in
            // preferredPick instead of ruling methods out.

            // A method missing a hard requirement must not tie with one that is runnable.
            if (!scored.missing.isEmpty()) {
                scored.score -= 20 * scored.missing.size();
            }
            ranked.add(scored);
        }
        return ranked;
    }

    /**
     * Preferences chosen on the project brief. Methodology: eXtreme Design favours
     * Ontogenia and OntoExtend, NeOn favours NeOn-GPT, "None — quick first draft" favours
     * Direct NL→OWL. Reuse policy: preferring or requiring
     * reuse of existing ontologies favours BOTH NeOn-GPT and OntoExtend; reusing
     * ontology design patterns favours Ontogenia.
     */
    static List<String> preferences(CopilotProject project, Methodology method) {
        ProjectRequirements r = project.requirements();
        ProjectRequirements.Methodology chosen = r.methodology();
        boolean extremeDesign = chosen == ProjectRequirements.Methodology.EXTREME_DESIGN;
        boolean neon = chosen == ProjectRequirements.Methodology.NEON;
        boolean quick = chosen == ProjectRequirements.Methodology.QUICK_DRAFT;
        boolean reuse = r.reusePolicy() == ProjectRequirements.ReusePolicy.REUSE_PREFERRED;
        boolean patterns = r.reusePolicy() == ProjectRequirements.ReusePolicy.REUSE_PATTERNS;

        List<String> reasons = new ArrayList<>();
        if (extremeDesign && (method == Methodology.ONTOGENIA || method == Methodology.ONTOEXTEND)) {
            reasons.add("you chose eXtreme Design, which it follows");
        }
        if (neon && method == Methodology.NEON_GPT) {
            reasons.add("you chose the NeOn methodology, which it follows");
        }
        if (quick && method == Methodology.DIRECT_NL_OWL) {
            reasons.add("you asked for a quick first draft, which it gives in one model call");
        }
        if (reuse && (method == Methodology.ONTOEXTEND || method == Methodology.NEON_GPT)) {
            reasons.add("your reuse policy favours reusing existing ontologies");
        }
        if (patterns && method == Methodology.ONTOGENIA) {
            reasons.add("your reuse policy is to reuse ontology design patterns");
        }
        return reasons;
    }

    /** Is this kind of material present in the project? */
    private static boolean hasSignal(CopilotProject project, Methodology.Signal signal) {
        if (signal == Methodology.Signal.DOMAIN_INFO) {
            ProjectRequirements requirements = project.requirements();
            return !requirements.domain().trim().isEmpty()
                    || !requirements.description().trim().isEmpty()
                    || !requirements.intendedPurpose().trim().isEmpty();
        }
        InputType type = signal.inputType();
        return type != null && (supplied(project, signal) || project.requirements().has(type));
    }

    /** Added in step 2 (a schema only when it can be read: since 0.9.33 an unreadable one doesn't count). */
    private static boolean supplied(CopilotProject project, Methodology.Signal signal) {
        if (signal == Methodology.Signal.DOMAIN_INFO) return hasSignal(project, signal);
        InputType type = signal.inputType();
        if (type == null) return false;
        if (type == InputType.DB_SCHEMA) return schemaState(project) == 1;
        return project.hasInputOfType(type);
    }

    /** 1: a schema that reads; -1: only schemas that don't read; 0: none added. */
    static int schemaState(CopilotProject project) {
        boolean any = false;
        for (com.example.protege.copilot.model.InputArtifact input : project.inputsOfType(InputType.DB_SCHEMA)) {
            if (!input.hasContent()) continue;
            any = true;
            try {
                RigorSchema.parse(input.content());
                return 1;
            } catch (IllegalArgumentException unreadable) {
                // Try the next one.
            }
        }
        return any ? -1 : 0;
    }

    /**
     * Since 0.9.33: what each method reads, as step 2 offers it (a test checks it against the Inputs step).
     * Used to say which of the user's material a method leaves out.
     */
    public static java.util.EnumSet<InputType> reads(Methodology method) {
        if (method == Methodology.DIRECT_NL_OWL) return java.util.EnumSet.of(InputType.COMPETENCY_QUESTIONS,
                InputType.USER_STORIES, InputType.DOMAIN_DOCUMENT);
        if (method == Methodology.NEON_GPT) return java.util.EnumSet.of(InputType.ONTOLOGY_FRAGMENT,
                InputType.DOMAIN_DOCUMENT, InputType.USER_STORIES);
        if (method == Methodology.RIGOR) return java.util.EnumSet.of(InputType.DB_SCHEMA, InputType.DOMAIN_DOCUMENT,
                InputType.USER_STORIES, InputType.ONTOLOGY_FRAGMENT);
        if (method == Methodology.ONTOGENIA) return java.util.EnumSet.of(InputType.COMPETENCY_QUESTIONS,
                InputType.DESIGN_PATTERNS, InputType.USER_STORIES);
        return java.util.EnumSet.allOf(InputType.class);
    }

    /**
     * Since 0.9.33: the material the user has (ticked or added) that this method doesn't use, with
     * which method does ("RIGOR-Lite doesn't use: design patterns (Ontogenia uses them)."). Empty when it uses all.
     */
    public static String notUsedLine(CopilotProject project, Methodology method) {
        java.util.EnumSet<InputType> reads = reads(method);
        List<String> parts = new ArrayList<>();
        for (InputType kind : InputType.values()) {
            boolean has = project.requirements().has(kind) || project.hasInputOfType(kind);
            if (!has || reads.contains(kind)) continue;
            parts.add(plainName(kind) + otherUser(kind, method));
        }
        if (parts.isEmpty()) return "";
        return "> **" + method.name() + " doesn't use:** " + String.join("; ", parts) + ".\n\n";
    }

    /**
     * Since 0.9.34: when the methodology chosen in step 1 points to another method than the one
     * recommended, say so and why ("You chose eXtreme Design, which points to Ontogenia; your database schema decides
     * here."). Empty when it points to the recommended method, or when none was chosen.
     */
    public static String methodologyNotFollowed(CopilotProject project, Methodology recommended) {
        ProjectRequirements.Methodology chosen = project.requirements().methodology();
        Methodology wanted = chosen == ProjectRequirements.Methodology.EXTREME_DESIGN ? Methodology.ONTOGENIA
                : chosen == ProjectRequirements.Methodology.NEON ? Methodology.NEON_GPT
                : chosen == ProjectRequirements.Methodology.QUICK_DRAFT ? Methodology.DIRECT_NL_OWL : null;
        if (wanted == null || wanted == recommended) return "";
        Methodology decided = decidedByMaterial(project);
        String why = decided == Methodology.RIGOR ? "your database schema decides here"
                : decided == Methodology.ONTOGENIA ? "your design patterns decide here"
                : decided == Methodology.NEON_GPT ? "your ontologies to reuse decide here"
                : "what you have decides here";
        String name = chosen == ProjectRequirements.Methodology.EXTREME_DESIGN ? "eXtreme Design"
                : chosen == ProjectRequirements.Methodology.NEON ? "the NeOn methodology" : "a quick first draft";
        return "> ⚠ **Not your methodology:** you chose " + name + ", which points to " + wanted.name() + "; " + why
                + ".\n\n";
    }

    /** The kind in plain words, as the ticks in step 1 name it. */
    public static String plainName(InputType kind) {
        switch (kind) {
            case COMPETENCY_QUESTIONS: return "competency questions";
            case USER_STORIES: return "user stories";
            case DOMAIN_DOCUMENT: return "documents about the domain";
            case ONTOLOGY_FRAGMENT: return "ontologies to reuse";
            case DESIGN_PATTERNS: return "design patterns";
            case DB_SCHEMA: return "the database schema";
            default: return kind.label().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** " (it writes its own)", " (Ontogenia uses them)" …: who does use it. */
    private static String otherUser(InputType kind, Methodology method) {
        if (kind == InputType.COMPETENCY_QUESTIONS && method == Methodology.NEON_GPT) return " (it writes its own)";
        List<String> users = new ArrayList<>();
        for (Methodology other : new Methodology[]{Methodology.DIRECT_NL_OWL, Methodology.NEON_GPT,
                Methodology.ONTOGENIA, Methodology.RIGOR}) {
            if (other != method && reads(other).contains(kind)) users.add(other.name());
        }
        if (users.isEmpty()) return "";
        String names = users.size() == 1 ? users.get(0)
                : String.join(", ", users.subList(0, users.size() - 1)) + " and " + users.get(users.size() - 1);
        return " (" + names + (kind == InputType.DB_SCHEMA ? " uses it)" : " use" + (users.size() == 1 ? "s" : "") + " them)");
    }

    // ----------------------------------------------------------------- sections

    /**
     * A reuse preference must visibly expose both reuse-capable options, while
     * saying which executable method reuses ontologies (NeOn-GPT).
     * Mention the actual input gate: a reuse policy alone is not an ontology.
     */
    private static String reuseOptions(CopilotProject project, ProjectRequirements requirements) {
        boolean reuseWanted = requirements.reusePolicy()
                == ProjectRequirements.ReusePolicy.REUSE_PREFERRED;
        boolean supplied = project.hasInputOfType(InputType.ONTOLOGY_FRAGMENT);
        if (!reuseWanted && !supplied) {
            return "";
        }

        StringBuilder out = new StringBuilder("## Methods supporting ontology reuse\n\n");
        out.append("- **NeOn-GPT — available now:** generates an ontology from domain "
                + "requirements and reuses a curated **Ontology to reuse** input right after the "
                + "requirements specification, as the NeOn methodology places it.\n\n");
        // Since 0.9.34: RIGOR-Lite uses them too (the text said NeOn-GPT was the only one).
        out.append("- **RIGOR-Lite — available now:** when you start from a database schema, it also uses ontologies "
                + "to reuse: for each table it looks up matching terms in them.\n\n");
        if (!supplied) {
            out.append("**To actually reuse ontology content with NeOn-GPT:** add an "
                    + "*Ontology to reuse* input in Step 2. Without one, the reuse stage "
                    + "is skipped; a reuse policy by itself is not reuse material.\n\n");
        } else if (!hasSignal(project, Methodology.Signal.DOMAIN_INFO)) {
            out.append("**To run NeOn-GPT:** add a domain, description, or intended "
                    + "purpose in Purpose & scope. NeOn-GPT generates its own competency "
                    + "questions.\n\n");
        } else {
            out.append("**Your current inputs:** NeOn-GPT can use the supplied ontology "
                    + "for its optional reuse stage. It generates its own competency "
                    + "questions.\n\n");
        }
        return out.toString();
    }

    private static String whatYouHave(CopilotProject project, ProjectRequirements requirements) {
        StringBuilder out = new StringBuilder("## What you have supplied\n\n");
        out.append("| Input | Present |\n| --- | --- |\n");
        out.append(row("Domain / description",
                !requirements.domain().trim().isEmpty()
                        || !requirements.description().trim().isEmpty()
                        || !requirements.intendedPurpose().trim().isEmpty()));

        int cqCount = project.competencyQuestions().size();
        // Since 0.9.34: like the other rows, a ticked kind says so (it said "no" although ticked).
        out.append("| Competency questions | ")
           .append(cqCount > 0 ? "yes — " + cqCount
                   : project.requirements().has(InputType.COMPETENCY_QUESTIONS) ? "you have it (ticked); add it in step 2"
                   : "no").append(" |\n");

        out.append(row(project, "Ontology to reuse", InputType.ONTOLOGY_FRAGMENT));
        int schema = schemaState(project);
        out.append(schema == -1 ? "| Relational schema | added, but it can't be read (CREATE TABLE statements needed) |\n"
                : row(project, "Relational schema", InputType.DB_SCHEMA));
        out.append(row(project, "Domain documentation", InputType.DOMAIN_DOCUMENT));
        out.append(row(project, "User stories", InputType.USER_STORIES));
        out.append(row(project, "Ontology design patterns", InputType.DESIGN_PATTERNS));
        out.append('\n');
        return out.toString();
    }

    /** Since 0.9.33: "yes" when added, "ticked in Purpose & scope, not added yet" when only ticked. */
    private static String row(CopilotProject project, String label, InputType kind) {
        boolean added = kind == InputType.DB_SCHEMA ? schemaState(project) == 1 : project.hasInputOfType(kind);
        if (added) return row(label, true);
        if (project.requirements().has(kind)) return "| " + label + " | you have it (ticked); add it in step 2 |\n";
        return row(label, false);
    }

    private static String row(String label, boolean present) {
        return "| " + label + " | " + (present ? "yes" : "no") + " |\n";
    }

    private static String comparison(List<Scored> ranked) {
        StringBuilder out = new StringBuilder("## Which method fits\n\n");
        out.append("| Method | Needs | Input fit | Integration |\n");
        out.append("| --- | --- | --- | --- |\n");
        for (Scored candidate : ranked) {
            out.append("| **").append(candidate.method.name()).append("** | ");
            out.append(candidate.method.describeRequirements()).append(" | ");
            out.append(!candidate.isRunnable()
                    ? "missing " + String.join(", ", candidate.missing)
                    : candidate.addable.isEmpty() ? "ready"
                    : "ready once you add design patterns");
            out.append(" | ")
               .append(candidate.method.executable() ? "**available now**" : "planned")
               .append(" |\n");
        }
        out.append('\n');
        return out.toString();
    }

    /** Method-specific advice given what is actually in the project. */
    private static String notesFor(Scored best, CopilotProject project) {
        List<String> notes = new ArrayList<>();
        String name = best.method.name();

        int reasoning = 0;
        int verified = 0;
        for (CompetencyQuestion question : project.competencyQuestions()) {
            if (question.inference() == CompetencyQuestion.Inference.REASONING) {
                reasoning++;
            }
            if (question.role() == CompetencyQuestion.Role.VERIFIED) {
                verified++;
            }
        }

        if ("Direct NL→OWL".equals(name)) {
            notes.add("This is the Phase-4 executable baseline: one generation call creates a "
                    + "draft, but nothing is written until you review and apply it.");
            notes.add("It is inspired by da Silva et al. (2024), who turn a natural-language "
                    + "description into an ontology with one prompt; here it works for any domain.");
            notes.add("A quick draft is a starting point: refine it with the chat, or run NeOn-GPT "
                    + "when you want a fuller ontology with verification.");
        } else if ("Ontogenia".equals(name)) {
            notes.add("ODP selection is manual in the published method — pick your Content "
                    + "Ontology Design Patterns before generating and add them as an "
                    + "\"Ontology design patterns\" input: \"Search ODP patterns…\" on the Inputs "
                    + "step, or \"Load pattern files…\" for OWL files or a pattern CSV. The run "
                    + "refuses to start without at least one non-empty pattern.");
            notes.add("A user story is optional: it becomes the prompt's scenario, and without one "
                    + "the description in Purpose & scope is used. Ontogenia handles one CQ "
                    + "at a time by default; for thematic groups, put each theme in its own "
                    + "Competency-questions input and choose grouped mode, so output from earlier "
                    + "groups feeds the later ones.");
            notes.add("Every call carries all the patterns, so prompts are large (tens of "
                    + "thousands of tokens for a handful of patterns). Prefer a hosted model or "
                    + "a local one with a large context window.");
        } else if ("OntoExtend".equals(name)) {
            notes.add("Fragment quality tracks CQ specificity closely. Tighten any vague CQ "
                    + "before running rather than after.");
            notes.add("Integration is deduplication and concatenation, not semantic merging — "
                    + "budget review time for naming and cross-fragment connections.");
        } else if (Methodology.RIGOR.name().equals(name)) {
            notes.add("Tables are processed in foreign-key order, so make sure the schema you "
                    + "supplied includes the FK constraints and not just the column lists.");
            notes.add("Keys stay: primary keys become HasKey axioms, as in RIGOR's direct mapping. "
                    + "Junction tables are kept and treated as relationships where appropriate; the "
                    + "Judge-LLM checks this for every table.");
            notes.add("With the Judge on (RIGOR's default) expect about two model calls per table; "
                    + "the run dialog can turn it off to halve them.");
        } else if ("NeOn-GPT".equals(name)) {
            notes.add("Output depth tracks input richness. Staged generation uses requirements, "
                    + "automatically generated CQs, conceptual modeling, optional curated "
                    + "reuse, OWL implementation and enrichment with multiple LLM calls.");
            notes.add("Verification runs RDFLib, the OWL 2 DL check and the reasoner, explains what "
                    + "they find, and sends the reasons to up to two repair calls. With your yes, OOPS! "
                    + "lists common modelling mistakes in the review; unlike the published pipeline, they "
                    + "are repaired only when you ask (the critical ones, in one call).");
        }

        if (reasoning > 0 && !"NeOn-GPT".equals(name)) {
            notes.add(reasoning + " of your CQs need entailment — keep a reasoner active when "
                    + "you check the result, because plain SPARQL will under-answer them.");
        }
        if (verified > 0 && !"NeOn-GPT".equals(name)) {
            notes.add("Your " + verified + " verified CQ(s) are the regression suite: each one "
                    + "should become a query you can re-run against the generated ontology.");
        }

        if (notes.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder("**Given what you have supplied:**\n\n");
        for (String note : notes) {
            out.append("- ").append(note).append('\n');
        }
        return out.toString();
    }

    private static String lower(String label) {
        return label.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + label.substring(1);
    }
}
