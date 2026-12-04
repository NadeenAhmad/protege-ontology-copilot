package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.OntogeniaGenerator;
import com.example.protege.copilot.analysis.PatternCatalogue;
import com.example.protege.copilot.analysis.PatternRecommender;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.HierarchyEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ontogenia's pattern suggestions on the inputs step: patterns that fit the competency
 * questions, each with why, for the user to tick and add. "Search ODP patterns…" and
 * "Load pattern files…" sit beside them for anything else.
 *
 * <p>Keyword suggestions follow the CQs as they are typed. LLM suggestions cost a call,
 * so they are made only when the user clicks Suggest.</p>
 */
final class PatternSuggestionsPanel extends JPanel {

    private static PatternCatalogue bundled;

    private final CopilotContext context;
    private final InputsPanel inputs;
    private final JTextArea status = UiUtils.hint("");
    private final JPanel rows = new UiUtils.WidthTrackingPanel(null);
    private final JScrollPane rowsScroll;
    private final JButton addTicked = new JButton("Add ticked");
    private final JButton suggest = new JButton("Suggest");
    private final JButton search = new JButton("Search ODP patterns…");
    private final JButton load = new JButton("Load pattern files…");
    private final Timer refresh = new Timer(600, event -> refreshKeywords());
    /** CQs no suggestion fits, with a search from their words and, in keyword mode, the LLM. */
    private final JPanel gaps = new JPanel(new BorderLayout(0, 2));
    private final JTextArea gapText = UiUtils.hint("");
    private final JButton searchGaps = new JButton("Search with their words…");
    private final JButton askGaps = new JButton("Ask the LLM");
    /** Keyword mode: what the LLM suggested for a CQ keywords did not cover, by CQ text; empty = none. */
    private final java.util.Map<String, List<PatternRecommender.Suggestion>> askedFor = new java.util.HashMap<>();
    private String gapProblem;

    /** The catalogue the shown suggestions came from: downloads use its commit. */
    private PatternCatalogue catalogue;
    private List<PatternRecommender.Suggestion> suggestions = new ArrayList<>();
    private final Set<String> ticked = new HashSet<>();
    /** The CQs the LLM's suggestions answer, to say when they have changed since. */
    private List<String> suggestedFor = Collections.emptyList();
    private String llmProblem;
    private boolean busy;
    private String logged = "";

    PatternSuggestionsPanel(CopilotContext context, InputsPanel inputs) {
        super(new BorderLayout(0, 4));
        this.context = context;
        this.inputs = inputs;
        setBorder(new EmptyBorder(4, 0, 8, 0));

        JPanel top = new JPanel(new BorderLayout());
        top.add(UiUtils.heading("Suggested design patterns"), BorderLayout.NORTH);
        // Since 0.9.32: how to suggest is chosen here, where the suggestions are; it was a setting
        // that nobody found, at a time Ontogenia hadn't been explained yet.
        JPanel middle = new JPanel(new BorderLayout());
        middle.add(buildModeRow(), BorderLayout.NORTH);
        middle.add(status, BorderLayout.CENTER);
        top.add(middle, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        // As tall as the suggestions, up to about four of them; the rest scroll.
        rowsScroll = new JScrollPane(rows, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(super.getPreferredSize().width,
                        Math.min(190, rows.getPreferredSize().height + 4));
            }
        };
        rowsScroll.getVerticalScrollBar().setUnitIncrement(16);
        rowsScroll.setBorder(javax.swing.BorderFactory.createLineBorder(UiUtils.HAIRLINE));
        add(rowsScroll, BorderLayout.CENTER);

        addTicked.addActionListener(event -> addTicked());
        suggest.addActionListener(event -> askModel());
        search.addActionListener(event -> inputs.searchPatterns(PatternRecommender.keywords(questions(), 12)));
        load.addActionListener(event -> inputs.addPatternFiles());
        search.setToolTipText("Search the ODPA content patterns, starting from your CQs' words");
        load.setToolTipText("OWL files (one pattern each) or a pattern CSV (Name, Information, Pattern_owl)");
        searchGaps.addActionListener(event -> inputs.searchPatterns(gapWords()));
        askGaps.addActionListener(event -> askModelForGaps());
        gapText.setForeground(UiUtils.WARN_FG);
        gaps.add(gapText, BorderLayout.NORTH);
        gaps.add(UiUtils.row(searchGaps, askGaps), BorderLayout.CENTER);
        gaps.setVisible(false);
        JPanel south = new JPanel(new BorderLayout(0, 4));
        south.add(gaps, BorderLayout.NORTH);
        south.add(UiUtils.row(addTicked, suggest, search, load,
                UiUtils.infoIcon("Ontogenia inputs and pattern formats", InputsPanel.ONTOGENIA_FORMATS)),
                BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);

        refresh.setRepeats(false);
        context.onPatternRecommenderChanged(this::modeChanged);
        // Shown again (back to the inputs step): catch up with CQs edited meanwhile.
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                inputsChanged();
            }
        });
        modeChanged();
    }

    /** The inputs changed: keyword suggestions follow shortly; LLM ones are marked stale. */
    void inputsChanged() {
        if (mode() == PatternRecommender.Mode.KEYWORDS) {
            refresh.restart();
        } else {
            render();
        }
    }

    private void modeChanged() {
        suggestions = new ArrayList<>();
        ticked.clear();
        suggestedFor = Collections.emptyList();
        llmProblem = null;
        askedFor.clear();
        gapProblem = null;
        suggest.setVisible(mode() == PatternRecommender.Mode.LLM);
        syncModeRow();
        if (mode() == PatternRecommender.Mode.KEYWORDS) {
            refreshKeywords();
        } else {
            render();
        }
    }

    private PatternRecommender.Mode mode() {
        return context.patternRecommender();
    }

    /** Since 0.9.33: "Add ticked", marked red when patterns are ticked but not added (ticking alone adds nothing). */
    JButton addTickedButton() { return addTicked; }

    boolean hasTickedNotAdded() {
        return !ticked.isEmpty();
    }

    static final String SUGGEST_BY = "Suggest by:";
    static final String BY_KEYWORDS = "Keywords (instant, free)";
    static final String BY_MODEL = "The model (better matches, one request)";
    static final String SUGGEST_BY_INFO = "Keywords: compares your CQs' words with each pattern's name, intent and own "
            + "CQs, as in eXtreme Design. It runs on this computer as you type and sends nothing.\n\n"
            + "The model: sends your CQs, the user story and the list of pattern intents to your AI model, in one "
            + "request when you click Suggest. It finds patterns that fit in meaning, not only in words.\n\n"
            + "Either way, you choose which patterns to add.";
    private final javax.swing.JRadioButton byKeywords = new javax.swing.JRadioButton(BY_KEYWORDS);
    private final javax.swing.JRadioButton byModel = new javax.swing.JRadioButton(BY_MODEL);

    private JPanel buildModeRow() {
        javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
        group.add(byKeywords);
        group.add(byModel);
        byKeywords.addActionListener(event -> context.setPatternRecommender(PatternRecommender.Mode.KEYWORDS));
        byModel.addActionListener(event -> context.setPatternRecommender(PatternRecommender.Mode.LLM));
        JPanel row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        row.add(new javax.swing.JLabel(SUGGEST_BY));
        row.add(byKeywords);
        row.add(byModel);
        row.add(UiUtils.infoIcon("How patterns are suggested", SUGGEST_BY_INFO));
        row.setBorder(new EmptyBorder(2, -6, 2, 0));
        syncModeRow();
        return row;
    }

    private void syncModeRow() {
        boolean keywords = mode() == PatternRecommender.Mode.KEYWORDS;
        if (byKeywords.isSelected() != keywords) byKeywords.setSelected(keywords);
        if (byModel.isSelected() == keywords) byModel.setSelected(!keywords);
    }

    // ----------------------------------------------------------------- suggesting

    private void refreshKeywords() {
        if (mode() != PatternRecommender.Mode.KEYWORDS || busy) return;
        List<String> questions = questions();
        PatternCatalogue from = currentCatalogue();
        if (from == null) {
            suggestions = new ArrayList<>();
        } else {
            catalogue = from;
            suggestions = withAsked(PatternRecommender.byKeywords(from, questions,
                    PatternRecommender.MAX + added().size()), questions);
        }
        render();
        logSuggestions(questions.size());
    }

    /**
     * The LLM's suggestions for CQs keywords did not cover, first (they fill a gap), each
     * numbered for the CQ's current place; a pattern keywords suggested too gains that CQ.
     */
    private List<PatternRecommender.Suggestion> withAsked(List<PatternRecommender.Suggestion> found,
                                                          List<String> questions) {
        java.util.Map<PatternCatalogue.Entry, PatternRecommender.Suggestion> byEntry = new java.util.LinkedHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            for (PatternRecommender.Suggestion asked : askedFor.getOrDefault(questions.get(i),
                    Collections.<PatternRecommender.Suggestion>emptyList())) {
                PatternRecommender.Suggestion known = byEntry.get(asked.entry());
                List<Integer> cqs = new ArrayList<>(known == null ? Collections.<Integer>emptyList() : known.cqs());
                cqs.add(i + 1);
                byEntry.put(asked.entry(), new PatternRecommender.Suggestion(asked.entry(), cqs,
                        known != null ? known.why() : "Suggested by the LLM: " + asked.why()));
            }
        }
        List<PatternRecommender.Suggestion> out = new ArrayList<>(byEntry.values());
        for (PatternRecommender.Suggestion suggestion : found) {
            PatternRecommender.Suggestion asked = byEntry.get(suggestion.entry());
            if (asked == null) {
                out.add(suggestion);
            } else {
                java.util.Set<Integer> cqs = new java.util.TreeSet<>(asked.cqs());
                cqs.addAll(suggestion.cqs());
                out.set(out.indexOf(asked), new PatternRecommender.Suggestion(suggestion.entry(),
                        new ArrayList<>(cqs), suggestion.why() + " " + asked.why()));
            }
        }
        return out;
    }

    /** Keyword mode: one call for the CQs no suggestion fits, which the LLM was not asked about yet. */
    private void askModelForGaps() {
        List<String> questions = questions();
        List<String> open = new ArrayList<>();
        for (int cq : PatternRecommender.uncovered(suggestions, questions.size())) {
            String question = questions.get(cq - 1);
            if (!askedFor.containsKey(question)) open.add(question);
        }
        PatternCatalogue from = currentCatalogue();
        if (open.isEmpty() || from == null) return;
        String scenario = OntogeniaGenerator.check(context.project()).scenario();
        String prompt = PatternRecommender.llmPrompt(from, open, scenario);
        if (!PayloadGate.confirmAndCheck(this, context, PatternRecommender.SYSTEM_PROMPT, prompt)) {
            return;
        }
        busy = true;
        gapProblem = null;
        render();
        String model = context.llm().settings().model();
        context.reportStatus("Asking " + model + " for patterns for " + open.size() + " CQ"
                + (open.size() == 1 ? "" : "s") + " without a suggestion…");
        working(Working.MODEL);
        context.llm().completeAsync(PatternRecommender.SYSTEM_PROMPT, prompt,
                answer -> {
                    busy = false;
                    stopWorking();
                    try {
                        List<PatternRecommender.Suggestion> picked =
                                PatternRecommender.fromLlmAnswer(from, answer, PatternRecommender.MAX);
                        for (String question : open) askedFor.put(question, new ArrayList<>());
                        for (PatternRecommender.Suggestion suggestion : picked) {
                            List<Integer> numbers = suggestion.cqs().isEmpty() ? allNumbers(open.size()) : suggestion.cqs();
                            for (int number : numbers) {
                                if (number >= 1 && number <= open.size()) {
                                    askedFor.get(open.get(number - 1)).add(suggestion);
                                }
                            }
                        }
                        List<String> names = new ArrayList<>();
                        for (PatternRecommender.Suggestion suggestion : picked) names.add(suggestion.entry().folder());
                        context.log("pattern_suggestions_llm_for_gaps", "cqs", open.size(), "model", model,
                                "patterns", String.join(", ", names));
                    } catch (IllegalArgumentException e) {
                        gapProblem = e.getMessage();
                    }
                    refreshKeywords();
                },
                error -> {
                    busy = false;
                    stopWorking();
                    gapProblem = "the call failed: " + error;
                    render();
                });
    }

    private static List<Integer> allNumbers(int count) {
        List<Integer> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) out.add(i);
        return out;
    }

    /** The words of the CQs no suggestion fits, then the other CQs' words. */
    private List<String> gapWords() {
        List<String> questions = questions();
        List<String> ordered = new ArrayList<>();
        for (int cq : PatternRecommender.uncovered(suggestions, questions.size())) ordered.add(questions.get(cq - 1));
        for (String question : questions) {
            if (!ordered.contains(question)) ordered.add(question);
        }
        return PatternRecommender.keywords(ordered, 12);
    }

    private void askModel() {
        List<String> questions = questions();
        PatternCatalogue from = currentCatalogue();
        if (questions.isEmpty() || from == null) {
            render();
            return;
        }
        String scenario = OntogeniaGenerator.check(context.project()).scenario();
        String prompt = PatternRecommender.llmPrompt(from, questions, scenario);
        if (!PayloadGate.confirmAndCheck(this, context, PatternRecommender.SYSTEM_PROMPT, prompt)) {
            return;
        }
        busy = true;
        llmProblem = null;
        render();
        String model = context.llm().settings().model();
        context.reportStatus("Asking " + model + " to suggest design patterns for " + questions.size()
                + " competency question" + (questions.size() == 1 ? "" : "s") + "…");
        working(Working.MODEL);
        context.llm().completeAsync(PatternRecommender.SYSTEM_PROMPT, prompt,
                answer -> {
                    busy = false;
                    stopWorking();
                    try {
                        catalogue = from;
                        suggestions = PatternRecommender.fromLlmAnswer(from, answer,
                                PatternRecommender.MAX + added().size());
                        suggestedFor = questions;
                        ticked.clear();
                        logSuggestions(questions.size());
                        context.reportStatus(model + " suggested " + visible().size() + " pattern(s).");
                    } catch (IllegalArgumentException e) {
                        llmProblem = e.getMessage();
                        context.reportStatus("No pattern suggestions: " + e.getMessage() + ".");
                    }
                    render();
                },
                error -> {
                    busy = false;
                    stopWorking();
                    llmProblem = "the call failed: " + error;
                    context.reportStatus("Pattern suggestions failed: " + error);
                    render();
                });
    }

    private void addTicked() {
        List<PatternCatalogue.Entry> chosen = new ArrayList<>();
        for (PatternRecommender.Suggestion suggestion : visible()) {
            if (ticked.contains(suggestion.entry().folder())) chosen.add(suggestion.entry());
        }
        if (chosen.isEmpty() || catalogue == null) return;
        busy = true;
        render();
        working("Downloading " + chosen.size() + " pattern file" + (chosen.size() == 1 ? "" : "s") + "…",
                "Still downloading…", "Still downloading; a slow network can take a while…");
        PatternSearchDialog.download(catalogue, chosen, (picked, failures) -> {
            busy = false;
                    stopWorking();
            List<String> names = new ArrayList<>();
            for (PatternSearchDialog.Picked pattern : picked) names.add(pattern.name);
            if (!picked.isEmpty()) {
                context.log("pattern_suggestions_added", "mode", mode().name(), "patterns", String.join(", ", names));
                inputs.addPickedPatterns(picked);
            }
            ticked.removeAll(names);
            render();
            if (!failures.isEmpty()) {
                status.setText(status.getText() + "\nNot added: " + String.join("; ", failures));
            }
        });
    }

    // -------------------------------------------------------------------- display

    private void render() {
        List<String> questions = questions();
        List<PatternRecommender.Suggestion> shown = visible();
        int alreadyAdded = suggestions.size() - shown.size();

        rows.removeAll();
        for (PatternRecommender.Suggestion suggestion : shown) {
            rows.add(row(suggestion));
        }
        rows.revalidate();
        rows.repaint();
        rowsScroll.setVisible(!shown.isEmpty());

        int count = 0;
        for (PatternRecommender.Suggestion suggestion : shown) {
            if (ticked.contains(suggestion.entry().folder())) count++;
        }
        addTicked.setText(count > 1 ? "Add " + count + " ticked" : "Add ticked");
        addTicked.setEnabled(count > 0 && !busy);
        addTicked.setVisible(!shown.isEmpty());
        suggest.setEnabled(!busy && !questions.isEmpty());
        suggest.setText(suggestedFor.isEmpty() ? "Suggest" : "Suggest again");
        search.setEnabled(!busy);
        load.setEnabled(!busy);

        status.setText(statusText(questions, shown.size(), alreadyAdded));
        renderGaps(questions);
        revalidate();
        repaint();
    }

    /** Which CQs no suggestion fits (counting patterns already added), and what can be done. */
    private void renderGaps(List<String> questions) {
        boolean llmMode = mode() == PatternRecommender.Mode.LLM;
        List<Integer> uncovered = questions.isEmpty() || (llmMode && suggestedFor.isEmpty())
                ? Collections.<Integer>emptyList() : PatternRecommender.uncovered(suggestions, questions.size());
        gaps.setVisible(!uncovered.isEmpty() || gapProblem != null);
        if (!gaps.isVisible()) return;
        List<String> quoted = new ArrayList<>();
        int notAsked = 0;
        boolean noneFromLlm = false;
        for (int cq : uncovered) {
            String question = questions.get(cq - 1);
            if (quoted.size() < 3) quoted.add("CQ " + cq + " '" + question + "'");
            if (askedFor.containsKey(question)) noneFromLlm = true;
            else notAsked++;
        }
        StringBuilder text = new StringBuilder();
        if (!uncovered.isEmpty()) {
            text.append("No suggestion for ").append(String.join(", ", quoted))
                    .append(uncovered.size() > 3 ? " and " + (uncovered.size() - 3) + " more" : "").append('.');
            if (noneFromLlm || llmMode) text.append(" The LLM found none either: search with other words, or load "
                    + "your own pattern files.");
        }
        if (gapProblem != null) text.append(text.length() > 0 ? " " : "").append("The LLM gave no answer: ")
                .append(gapProblem).append('.');
        gapText.setText(text.toString());
        searchGaps.setText(uncovered.size() == 1 ? "Search with its words…" : "Search with their words…");
        searchGaps.setEnabled(!busy);
        askGaps.setVisible(!llmMode && notAsked > 0);
        askGaps.setText("Ask the LLM for " + (notAsked == 1 ? "it" : "them") + " (1 call)");
        askGaps.setEnabled(!busy);
    }

    /** Since 0.9.29: changing words while the model or the download works (render() puts the status back after). */
    private Working working;

    private void working(String... phrases) {
        stopWorking();
        working = Working.on(status, phrases);
    }

    private void stopWorking() {
        if (working != null) working.stop();
        working = null;
    }

    private String statusText(List<String> questions, int shown, int alreadyAdded) {
        String added = alreadyAdded == 0 ? ""
                : " " + alreadyAdded + (alreadyAdded == 1 ? " suggestion is" : " suggestions are") + " already added.";
        if (questions.isEmpty()) {
            return "Add competency questions: patterns that fit them are suggested here. You can also "
                    + "search the ODP patterns or load pattern files.";
        }
        String cqs = questions.size() + " CQ" + (questions.size() == 1 ? "" : "s");
        if (mode() == PatternRecommender.Mode.KEYWORDS) {
            if (shown == 0) {
                return "Keyword match on your " + cqs + ", as in eXtreme Design: no other pattern shares "
                        + "their words." + added + " Search the ODP patterns or load pattern files.";
            }
            return "Keyword match on your " + cqs + ", as in eXtreme Design. Tick "
                    + "the patterns that fit and click Add ticked." + added;
        }
        String model = context.llm().settings().provider().label() + " · " + context.llm().settings().model();
        if (busy) {
            return "Asking " + model + " which patterns fit your " + cqs + "…";
        }
        if (llmProblem != null) {
            return "No suggestions: " + llmProblem + ". Click Suggest to try again.";
        }
        if (suggestedFor.isEmpty()) {
            return "Click Suggest: " + model + " reads your " + cqs + " and the intents of the "
                    + patternCount() + " ODPA patterns and picks the ones that fit (1 call).";
        }
        String stale = suggestedFor.equals(questions) ? "" : " Your CQs have changed since: Suggest again.";
        if (shown == 0) {
            return model + " found no other pattern for your " + cqs + "." + added + stale;
        }
        return "Suggested by " + model + " for your " + cqs + ". Tick the patterns that fit and click Add "
                + "ticked." + added + stale;
    }

    private JPanel row(PatternRecommender.Suggestion suggestion) {
        PatternCatalogue.Entry entry = suggestion.entry();
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(2, 4, 4, 4));
        JCheckBox box = new JCheckBox(entry.folder() + "  (" + PatternSearchDialog.kilobytes(entry.size()) + ")",
                ticked.contains(entry.folder()));
        box.setOpaque(false);
        box.setEnabled(!busy);
        box.addActionListener(event -> {
            if (box.isSelected()) ticked.add(entry.folder());
            else ticked.remove(entry.folder());
            render();
        });
        row.add(box, BorderLayout.NORTH);
        StringBuilder text = new StringBuilder();
        String intent = entry.intent().trim();
        if (!intent.isEmpty()) text.append(intent.length() > 150 ? intent.substring(0, 150) + "…" : intent);
        String why = suggestion.why();
        if (!why.isEmpty() || !suggestion.cqs().isEmpty()) {
            if (text.length() > 0) text.append('\n');
            text.append("Why: ").append(why);
            if (!suggestion.cqs().isEmpty()) {
                List<String> numbers = new ArrayList<>();
                for (int cq : suggestion.cqs()) numbers.add(String.valueOf(cq));
                text.append(why.isEmpty() ? "" : " ").append(suggestion.cqs().size() == 1 ? "CQ " : "CQs ")
                        .append(String.join(", ", numbers)).append('.');
            }
        }
        JTextArea detail = UiUtils.hint(text.toString());
        detail.setBorder(new EmptyBorder(0, 26, 2, 0));
        row.add(detail, BorderLayout.CENTER);
        return row;
    }

    // ---------------------------------------------------------------------- data

    /** Suggestions not already added as pattern inputs, at most {@link PatternRecommender#MAX}. */
    private List<PatternRecommender.Suggestion> visible() {
        Set<String> added = added();
        List<PatternRecommender.Suggestion> out = new ArrayList<>();
        for (PatternRecommender.Suggestion suggestion : suggestions) {
            PatternCatalogue.Entry entry = suggestion.entry();
            if (added.contains(entry.folder().toLowerCase(Locale.ROOT))
                    || added.contains(entry.fileName().toLowerCase(Locale.ROOT))) continue;
            if (out.size() == PatternRecommender.MAX) break;
            out.add(suggestion);
        }
        return out;
    }

    /** Names of the pattern inputs, lower case: a searched pattern's folder or a loaded file's name. */
    private Set<String> added() {
        Set<String> names = new HashSet<>();
        for (InputArtifact input : context.project().inputsOfType(InputType.DESIGN_PATTERNS)) {
            names.add(input.name().trim().toLowerCase(Locale.ROOT));
        }
        return names;
    }

    private List<String> questions() {
        List<String> out = new ArrayList<>();
        for (InputArtifact input : context.project().inputsOfType(InputType.COMPETENCY_QUESTIONS)) {
            for (String line : input.content().split("\\R")) {
                String question = InputArtifact.stripListMarker(line);
                if (!question.isEmpty()) out.add(question);
            }
        }
        return out;
    }

    /** The live catalogue once this session has read it, else the copy bundled with the plugin. */
    private static PatternCatalogue currentCatalogue() {
        PatternCatalogue live = PatternCatalogue.known();
        if (live != null) return live;
        if (bundled == null) {
            try {
                bundled = PatternCatalogue.bundled();
            } catch (IOException e) {
                return null;
            }
        }
        return bundled;
    }

    private int patternCount() {
        PatternCatalogue from = currentCatalogue();
        return from == null ? 0 : from.entries().size();
    }

    /** Logs what was suggested when it changes, not on every keystroke. */
    private void logSuggestions(int cqCount) {
        List<String> names = new ArrayList<>();
        for (PatternRecommender.Suggestion suggestion : visible()) names.add(suggestion.entry().folder());
        String key = mode() + ":" + names;
        if (key.equals(logged)) return;
        logged = key;
        context.log("pattern_suggestions", "mode", mode().name(), "cqs", cqCount,
                "patterns", String.join(", ", names));
    }
}
