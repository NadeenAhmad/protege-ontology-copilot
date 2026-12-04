package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.NeonSetupSuggester;
import com.example.protege.copilot.analysis.ReuseModuleExtractor;
import com.example.protege.copilot.analysis.ReuseSearch;
import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import com.example.protege.copilot.model.ProjectRequirements;
import org.semanticweb.owlapi.model.OWLEntity;

import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The step-2 actions for NeOn-GPT that call the model or OWLAPI: "Suggest from brief…"
 * for the optional setup, and "Keep only the terms I need…" for an ontology to reuse.
 * The Inputs editor shows the buttons; the workspace plugs these actions in.
 */
final class NeonInputActions {

    private final CopilotContext context;

    NeonInputActions(CopilotContext context) {
        this.context = context;
    }

    void install(InputsPanel inputs) {
        inputs.setNeonActions(this::suggestSetup, this::keepOnlyNeededTerms);
        inputs.setReuseSearchAction(this::findTermsToReuse);
    }

    // ------------------------------------------------------------ setup suggestion

    /** One model call drafts persona, keywords and examples; the user picks what to keep. */
    void suggestSetup(InputsPanel panel) {
        ProjectRequirements brief = context.project().requirements();
        if ((brief.description() + brief.domain()).trim().isEmpty()) {
            UiUtils.showMessageDialog(panel, "Describe the domain in Purpose & scope (step 1) first: the "
                    + "suggestion is drafted from it.", "Purpose & scope is empty", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String system = NeonSetupSuggester.systemPrompt();
        String user = NeonSetupSuggester.userPrompt(context.project());
        if (!PayloadGate.confirmAndCheck(panel, context, system, user)) return;
        panel.setSuggestBusy(true);
        context.reportStatus("Asking " + context.llm().settings().model() + " for a NeOn-GPT setup draft…");
        context.llm().runWorkflowAsync(client -> {
            try {
                return client.complete(system, user);
            } catch (LlmException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }, reply -> {
            panel.setSuggestBusy(false);
            NeonSetupSuggester.Suggestion draft = NeonSetupSuggester.parse(reply);
            if (draft.isEmpty()) {
                UiUtils.showMessageDialog(panel, "The model's answer had no PERSONA, KEYWORDS or EXAMPLES "
                        + "section, so nothing was filled in.", "No suggestion", JOptionPane.WARNING_MESSAGE);
                return;
            }
            chooseSuggestion(panel, draft);
        }, error -> {
            panel.setSuggestBusy(false);
            context.reportStatus("Suggestion failed: " + error);
        });
    }

    /** Shows the draft, editable; ticked fields replace the current ones. Empty fields start ticked. */
    private void chooseSuggestion(InputsPanel panel, NeonSetupSuggester.Suggestion draft) {
        String[] now = panel.neonSetup();
        JTextArea persona = UiUtils.textArea(3);
        JTextArea keywords = UiUtils.textArea(3);
        JTextArea examples = UiUtils.textArea(6);
        persona.setText(draft.persona());
        keywords.setText(draft.keywords());
        examples.setText(draft.examples());
        JCheckBox usePersona = new JCheckBox("Use this persona",
                !draft.persona().isEmpty() && now[0].trim().isEmpty());
        JCheckBox useKeywords = new JCheckBox("Use these keywords ("
                + NeonSetupSuggester.keywordCount(draft.keywords()) + ")",
                !draft.keywords().isEmpty() && now[1].trim().isEmpty());
        JCheckBox useExamples = new JCheckBox("Use these examples",
                !draft.examples().isEmpty() && now[2].trim().isEmpty());
        JPanel box = new JPanel();
        box.setLayout(new javax.swing.BoxLayout(box, javax.swing.BoxLayout.Y_AXIS));
        box.add(UiUtils.hint("Drafted from Purpose & scope. Edit anything; ticked fields replace "
                + "what is in the setup now (fields you already filled in start unticked)."));
        for (Object[] part : new Object[][]{{usePersona, persona}, {useKeywords, keywords}, {useExamples, examples}}) {
            JPanel block = new JPanel(new BorderLayout(0, 3));
            block.setBorder(new EmptyBorder(8, 0, 0, 0));
            block.add((Component) part[0], BorderLayout.NORTH);
            block.add(UiUtils.scroll((Component) part[1]), BorderLayout.CENTER);
            box.add(block);
        }
        box.setPreferredSize(new Dimension(600, 460));
        int answer = UiUtils.showConfirmDialog(panel, box, "NeOn-GPT setup suggestion",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        panel.applyNeonSetup(usePersona.isSelected() ? persona.getText() : null,
                useKeywords.isSelected() ? keywords.getText() : null,
                useExamples.isSelected() ? examples.getText() : null);
        int used = (usePersona.isSelected() ? 1 : 0) + (useKeywords.isSelected() ? 1 : 0)
                + (useExamples.isSelected() ? 1 : 0);
        context.log("neon_setup_suggestion", "fields_used", used);
        context.reportStatus(used == 0 ? "Suggestion discarded." : "Used " + used + " suggested field(s).");
    }

    // ------------------------------------------------------------ reuse search (v0.9.6)

    /**
     * NeOn methodology, reuse of ontological resources: search (LOV, OLS, common
     * vocabularies), assess (source, vocabulary, definition side by side), select (tick),
     * integrate (an "Ontology to reuse" input that NeOn-GPT's reuse stage assesses against the
     * requirements and CQs, right after the specification).
     */
    void findTermsToReuse(InputsPanel panel) {
        ProjectRequirements brief = context.project().requirements();
        List<String> initial = ReuseSearch.queries(context.project().neonKeywords(),
                brief.domain() + " " + brief.description());
        JTextField query = new JTextField(String.join(", ", initial));
        JCheckBox lov = new JCheckBox("Linked Open Vocabularies (LOV)", true);
        JCheckBox ols = new JCheckBox("EBI Ontology Lookup Service (OLS)", true);
        JCheckBox common = new JCheckBox("Common vocabularies (built in, offline)", true);
        javax.swing.JButton search = new javax.swing.JButton("Search");
        JLabel status = new JLabel("Search words are comma-separated. Only these words are sent, to "
                + "lov.linkeddata.es and www.ebi.ac.uk.");
        final List<ReuseSearch.Hit> hits = new ArrayList<>();
        final Set<ReuseSearch.Hit> ticked = new HashSet<>();
        final AbstractTableModel model = new AbstractTableModel() {
            private final String[] columns = {"✓", "Term", "Kind", "Source", "Vocabulary", "Definition", "IRI"};
            @Override public int getRowCount() { return hits.size(); }
            @Override public int getColumnCount() { return columns.length; }
            @Override public String getColumnName(int column) { return columns[column]; }
            @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int row, int column) { return column == 0; }
            @Override public Object getValueAt(int row, int column) {
                ReuseSearch.Hit hit = hits.get(row);
                switch (column) {
                    case 0: return ticked.contains(hit);
                    case 1: return hit.label();
                    case 2: return hit.kind();
                    case 3: return hit.source();
                    case 4: return hit.vocabulary();
                    case 5: return hit.definition();
                    default: return hit.iri();
                }
            }
            @Override public void setValueAt(Object value, int row, int column) {
                if (column != 0) return;
                if (Boolean.TRUE.equals(value)) ticked.add(hits.get(row)); else ticked.remove(hits.get(row));
                fireTableRowsUpdated(row, row);
            }
        };
        JTable table = new JTable(model);
        table.getColumnModel().getColumn(0).setMaxWidth(34);
        table.setToolTipText("Compare source, vocabulary and definition before ticking: reuse a term only "
                + "if its meaning fits your requirements.");
        search.addActionListener(event -> {
            List<String> words = new ArrayList<>();
            for (String word : query.getText().split(",")) if (!word.trim().isEmpty()) words.add(word.trim());
            if (words.isEmpty()) {
                status.setText("Type at least one search word.");
                return;
            }
            search.setEnabled(false);
            status.setText("Searching " + words.size() + " word(s)…");
            final boolean useLov = lov.isSelected();
            final boolean useOls = ols.isSelected();
            final boolean useCommon = common.isSelected();
            Thread worker = new Thread(() -> {
                ReuseSearch.Results results = ReuseSearch.search(words, useLov, useOls, useCommon, null);
                SwingUtilities.invokeLater(() -> {
                    search.setEnabled(true);
                    hits.clear();
                    hits.addAll(results.hits());
                    ticked.retainAll(hits);
                    model.fireTableDataChanged();
                    status.setText(results.hits().size() + " term(s) found."
                            + (results.problems().isEmpty() ? "" : " " + String.join(" ", results.problems())));
                    context.log("reuse_search", "words", words.size(), "found", results.hits().size(),
                            "problems", results.problems().size());
                });
            }, "ontology-copilot-reuse-search");
            worker.setDaemon(true);
            worker.start();
        });
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(UiUtils.hint("NeOn methodology, reuse of ontological resources: search existing "
                + "vocabularies, compare the candidates, tick the terms that fit your requirements. They "
                + "are added as an 'Ontology to reuse' input; NeOn-GPT assesses them against your "
                + "requirements and CQs right after the specification, before conceptualization. You can "
                + "still add your own excerpts with Add… or Load file…."), BorderLayout.NORTH);
        JPanel queryRow = new JPanel(new BorderLayout(6, 0));
        queryRow.add(new JLabel("Search for:"), BorderLayout.WEST);
        queryRow.add(query, BorderLayout.CENTER);
        queryRow.add(search, BorderLayout.EAST);
        JPanel sources = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        sources.add(lov);
        sources.add(ols);
        sources.add(common);
        JPanel controls = new JPanel(new BorderLayout(0, 3));
        controls.add(queryRow, BorderLayout.NORTH);
        controls.add(sources, BorderLayout.SOUTH);
        top.add(controls, BorderLayout.SOUTH);
        JPanel box = new JPanel(new BorderLayout(0, 6));
        box.add(top, BorderLayout.NORTH);
        box.add(UiUtils.scroll(table), BorderLayout.CENTER);
        box.add(status, BorderLayout.SOUTH);
        box.setPreferredSize(new Dimension(820, 520));
        Object[] buttons = {"Add ticked terms", "Cancel"};
        int answer = UiUtils.showOptionDialog(panel, box, "Find terms to reuse",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]);
        if (answer != 0 || ticked.isEmpty()) return;
        List<ReuseSearch.Hit> chosen = new ArrayList<>();
        for (ReuseSearch.Hit hit : hits) if (ticked.contains(hit)) chosen.add(hit);
        panel.addInput(InputType.ONTOLOGY_FRAGMENT, "Reuse: " + chosen.size() + " selected term"
                + (chosen.size() == 1 ? "" : "s"), ReuseSearch.excerpt(chosen));
        context.log("reuse_terms_added", "terms", chosen.size());
        context.reportStatus("Added " + chosen.size() + " term(s) to reuse; NeOn-GPT assesses them right "
                + "after the requirements specification.");
    }

    // ------------------------------------------------------------ reuse module

    /** Reads the reuse ontology, lets the user tick terms, and uses their ⊥-module. */
    void keepOnlyNeededTerms(InputsPanel panel, InputArtifact target) {
        final String content = target.content();
        if (content.trim().isEmpty()) {
            UiUtils.showMessageDialog(panel, "Load or paste the ontology to reuse first.",
                    "Nothing to read", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        panel.setModuleBusy(true);
        context.reportStatus("Reading " + target.name() + " as an ontology…");
        Thread reader = new Thread(() -> {
            ReuseModuleExtractor.Loaded loaded = ReuseModuleExtractor.load(content);
            SwingUtilities.invokeLater(() -> {
                panel.setModuleBusy(false);
                pickTerms(panel, target, loaded);
            });
        }, "ontology-copilot-reuse-module");
        reader.setDaemon(true);
        reader.start();
    }

    private void pickTerms(InputsPanel panel, InputArtifact target, ReuseModuleExtractor.Loaded loaded) {
        if (!loaded.ok()) {
            UiUtils.showMessageDialog(panel, loaded.error(), "Could not read the ontology",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        final List<ReuseModuleExtractor.Term> terms = loaded.terms();
        if (terms.isEmpty()) {
            UiUtils.showMessageDialog(panel, "The ontology declares no classes or properties to choose from.",
                    "No terms", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String projectText = context.project().requirements().toPromptBlock() + "\n" + context.project().neonKeywords();
        final Set<ReuseModuleExtractor.Term> ticked = new HashSet<>(ReuseModuleExtractor.suggested(terms, projectText));
        final int suggestedCount = ticked.size();
        final List<ReuseModuleExtractor.Term> shown = new ArrayList<>(terms);
        final JLabel status = new JLabel();
        final AbstractTableModel model = new AbstractTableModel() {
            private final String[] columns = {"✓", "Term", "Kind", "IRI"};
            @Override public int getRowCount() { return shown.size(); }
            @Override public int getColumnCount() { return columns.length; }
            @Override public String getColumnName(int column) { return columns[column]; }
            @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int row, int column) { return column == 0; }
            @Override public Object getValueAt(int row, int column) {
                ReuseModuleExtractor.Term term = shown.get(row);
                switch (column) {
                    case 0: return ticked.contains(term);
                    case 1: return term.label();
                    case 2: return term.kind();
                    default: return term.iri();
                }
            }
            @Override public void setValueAt(Object value, int row, int column) {
                if (column != 0) return;
                if (Boolean.TRUE.equals(value)) ticked.add(shown.get(row)); else ticked.remove(shown.get(row));
                status.setText(ticked.size() + " of " + terms.size() + " terms ticked");
                fireTableRowsUpdated(row, row);
            }
        };
        JTable table = new JTable(model);
        table.getColumnModel().getColumn(0).setMaxWidth(34);
        JTextField filter = new JTextField();
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void apply() {
                String needle = filter.getText().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (ReuseModuleExtractor.Term term : terms) {
                    if (needle.isEmpty() || term.label().toLowerCase(Locale.ROOT).contains(needle)
                            || term.iri().toLowerCase(Locale.ROOT).contains(needle)) shown.add(term);
                }
                model.fireTableDataChanged();
            }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { apply(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { apply(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { apply(); }
        });
        status.setText(ticked.size() + " of " + terms.size() + " terms ticked");
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(UiUtils.hint("Tick the terms NeOn-GPT should reuse. The Copilot keeps the part of the "
                + "ontology that defines them (an OWLAPI ⊥-module: the terms with all their "
                + "superclasses and the axioms that constrain them), with labels and comments. "
                + (suggestedCount > 0 ? suggestedCount + " term(s) that share a word with Purpose & scope or the "
                   + "keywords are ticked already." : "None matched the words in Purpose & scope; tick them yourself.")),
                BorderLayout.NORTH);
        JPanel filterRow = new JPanel(new BorderLayout(6, 0));
        filterRow.add(new JLabel("Filter:"), BorderLayout.WEST);
        filterRow.add(filter, BorderLayout.CENTER);
        top.add(filterRow, BorderLayout.SOUTH);
        JPanel box = new JPanel(new BorderLayout(0, 6));
        box.add(top, BorderLayout.NORTH);
        box.add(UiUtils.scroll(table), BorderLayout.CENTER);
        box.add(status, BorderLayout.SOUTH);
        box.setPreferredSize(new Dimension(680, 460));
        int answer = UiUtils.showConfirmDialog(panel, box, "Keep only the terms I need: " + target.name(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        if (ticked.isEmpty()) {
            UiUtils.showMessageDialog(panel, "No term ticked, so nothing was changed.",
                    "Nothing chosen", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final List<OWLEntity> seeds = new ArrayList<>();
        for (ReuseModuleExtractor.Term term : terms) if (ticked.contains(term)) seeds.add(term.entity());
        panel.setModuleBusy(true);
        context.reportStatus("Extracting the module for " + seeds.size() + " term(s)…");
        Thread worker = new Thread(() -> {
            Object outcome;
            try {
                outcome = ReuseModuleExtractor.extract(loaded, seeds);
            } catch (Exception e) {
                outcome = e;
            }
            final Object result = outcome;
            SwingUtilities.invokeLater(() -> {
                panel.setModuleBusy(false);
                if (result instanceof Exception) {
                    UiUtils.showMessageDialog(panel, "The module could not be built: "
                            + ((Exception) result).getMessage(), "Module failed", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                useModule(panel, target, seeds.size(), (ReuseModuleExtractor.Module) result);
            });
        }, "ontology-copilot-reuse-module");
        worker.setDaemon(true);
        worker.start();
    }

    private void useModule(InputsPanel panel, InputArtifact target, int seeds, ReuseModuleExtractor.Module module) {
        int size = module.turtle().length();
        int limit = InputsPanel.REUSE_LIMIT;
        String message = "Module for " + seeds + " ticked term(s): " + module.entities() + " entities, "
                + module.axioms() + " axioms, " + String.format(Locale.ROOT, "%,d", size)
                + " characters (the input has " + String.format(Locale.ROOT, "%,d", target.content().length()) + ")."
                + (size > limit ? "\n\nStill longer than the " + String.format(Locale.ROOT, "%,d", limit)
                   + " characters NeOn-GPT sends; tick fewer terms to fit." : "")
                + "\n\nThe original file on disk is not changed.";
        Object[] options = {"Replace this input with the module", "Add the module as a new input", "Cancel"};
        int choice = UiUtils.showOptionDialog(panel, message, "Use the module?",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        String name = target.name().replaceAll(" \\(module\\)$", "") + " (module)";
        if (choice == 0) {
            panel.replaceInput(target, name, module.turtle());
            context.log("reuse_module", "terms", seeds, "axioms", module.axioms(), "characters", size, "use", "replace");
            context.reportStatus("Replaced " + name + " with the module.");
        } else if (choice == 1) {
            panel.addInput(InputType.ONTOLOGY_FRAGMENT, name, module.turtle());
            context.log("reuse_module", "terms", seeds, "axioms", module.axioms(), "characters", size, "use", "add");
            UiUtils.showMessageDialog(panel, "Added. Both inputs are sent to NeOn-GPT; remove the "
                    + "original if the module is all you need.", "Module added", JOptionPane.INFORMATION_MESSAGE);
        }
    }
}
