package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.LlmAnalyst;
import com.example.protege.copilot.analysis.MethodRecommender;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.OntogeniaGenerator;
import com.example.protege.copilot.model.ProjectRequirements;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;

/**
 * The first thing the user sees, and the reason the plugin no longer needs an
 * ontology to be open: a plain requirements form.
 *
 * Every field is optional. The recommendation runs on whatever is filled in and
 * says explicitly what it would need to do better.
 */
final class RequirementsPanel extends JPanel {

    private final CopilotContext context;
    private final Runnable methodStateChanged;

    private final JTextField titleField = new JTextField();
    private final JTextField domainField = new JTextField();
    private final JTextArea descriptionArea = UiUtils.textArea(3);
    private final JTextArea purposeArea = UiUtils.textArea(3);
    private final JComboBox<ProjectRequirements.Size> sizeBox =
            new JComboBox<>(ProjectRequirements.Size.values());
    /**
     * Since 0.9.33: "Intended purpose" (was "Intended purpose & input": "input" read
     * like step 2's Inputs), with an ⓘ; and "What do you already have?", which replaces the Reuse dropdown and steers
     * the recommendation (a database schema → RIGOR-Lite, design patterns → Ontogenia, ontologies to reuse →
     * NeOn-GPT). Every optional field says "(optional)"; Domain is the one field to fill.
     */
    static final String PURPOSE_LABEL = "Intended purpose (optional)";
    static final String PURPOSE_INFO = "What the ontology should be used for, e.g. answering questions about bike "
            + "rentals. Files, questions and database schemas are added in step 2.";
    static final String HAVE_LABEL = "What do you already have? (optional)";
    /** The ticks, in the order they are shown. */
    static final com.example.protege.copilot.model.InputType[] HAVE_KINDS = {
        com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS,
        com.example.protege.copilot.model.InputType.USER_STORIES,
        com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT,
        com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT,
        com.example.protege.copilot.model.InputType.DESIGN_PATTERNS,
        com.example.protege.copilot.model.InputType.DB_SCHEMA
    };
    /**
     * No method uses both: the second tick shows this and stays off. Since 0.9.35 (the method
     * names in it weren't understandable at this point) it says what to do, and both boxes are outlined in red.
     */
    static final String BOTH_WARNING = "⚠ Choose one: Ontologies to reuse or Design patterns. The plugin can't use "
            + "both together.";
    private final java.util.Map<com.example.protege.copilot.model.InputType, javax.swing.JCheckBox> haveBoxes =
            new java.util.LinkedHashMap<>();
    private final JTextArea haveWarning = UiUtils.hint("");

    /** The tick's text for a kind. */
    static String haveText(com.example.protege.copilot.model.InputType kind) {
        switch (kind) {
            case COMPETENCY_QUESTIONS: return "Competency questions";
            case USER_STORIES: return "User stories";
            case DOMAIN_DOCUMENT: return "Documents about the domain";
            case ONTOLOGY_FRAGMENT: return "Ontologies to reuse";
            case DESIGN_PATTERNS: return "Design patterns";
            case DB_SCHEMA: return "A database schema (SQL)";
            default: return kind.label();
        }
    }
    /** Since 0.9.31 (user's choices). */
    static final String METHODOLOGY_LABEL = "Ontology engineering methodology (optional)";
    static final String METHODOLOGY_INFO = "Only used to recommend a generation method below.";
    static final String GENERATION_METHOD_LABEL = "LLM-based Ontology Generation Method";

    private final JComboBox<ProjectRequirements.Methodology> methodologyBox =
            new JComboBox<>(ProjectRequirements.Methodology.values());
    /**
     * Since 0.9.33 (a chosen label language was ignored): a list of languages, and any other can be typed. Every method
     * then writes labels and comments in it (llm.LabelLanguage); an unknown one says so in red.
     */
    private final JComboBox<String> languageBox = new JComboBox<>(withBlank(com.example.protege.copilot.llm.LabelLanguage.COMMON));
    static final String UNKNOWN_LANGUAGE = "Unknown language";
    private final JLabel languageProblem = new JLabel(UNKNOWN_LANGUAGE);

    private static String[] withBlank(String[] names) {
        String[] all = new String[names.length + 1];
        all[0] = "";
        System.arraycopy(names, 0, all, 1, names.length);
        return all;
    }

    /** What is in the language box, typed or picked. */
    String languageText() {
        Object item = languageBox.isEditable() ? languageBox.getEditor().getItem() : languageBox.getSelectedItem();
        return item == null ? "" : item.toString().trim();
    }

    /** Package-private for tests. */
    JComboBox<String> languageBox() { return languageBox; }
    String reportText() { return report.getText(); }
    JLabel languageProblem() { return languageProblem; }

    private void checkLanguage() {
        String typed = languageText();
        boolean unknown = !typed.isEmpty() && com.example.protege.copilot.llm.LabelLanguage.code(typed).isEmpty();
        if (languageProblem.isVisible() != unknown) {
            languageProblem.setVisible(unknown);
            revalidate();
        }
    }
    private final JTextArea constraintsArea = UiUtils.textArea(3);

    private final MarkdownPane report = new MarkdownPane();
    /** Since 0.9.30 it follows the page: "Recommendation", "Your choice" (another method picked) or "Model review". */
    private final JLabel reportTitle = UiUtils.heading("Recommendation");
    /** The recommendation under the form; since 0.9.26 the page scrolls to it after Recommend. */
    private JPanel reportBox;
    /** The whole recommendation (tables and method profiles); the page shows only its summary. */
    private String fullReport = "";
    private final javax.swing.JButton detailsButton = new javax.swing.JButton("Method details…");
    private final JLabel completeness = new JLabel();
    private final JButton recommendButton = new JButton("Recommend a method");
    private final JButton reviewButton = new JButton("Ask the model to review these requirements");
    private final JButton copyButton = new JButton("Copy as Markdown");
    private final JComboBox<String> methodChoice = new JComboBox<>();
    private final JButton approveButton = new JButton("Approve method");
    private final JLabel approvalState = new JLabel();

    /** v0.9.16: targets for the guided tour. */
    JButton recommendButton() { return recommendButton; }
    JComboBox<String> methodChoice() { return methodChoice; }
    JButton approveButton() { return approveButton; }
    /** Since 0.9.33: marked red when NeOn-GPT or Direct NL→OWL has no domain to work from. */
    JTextField domainField() { return domainField; }

    RequirementsPanel(CopilotContext context, Runnable methodStateChanged) {
        this.context = context;
        this.methodStateChanged = methodStateChanged == null ? () -> { } : methodStateChanged;
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(4, 10, 4, 10));

        JPanel form = buildForm();
        // Since 0.9.33: the domain is the one field without "(optional)".
        report.setMarkdown("Fill in the domain and anything else you know, then click "
                + "**Recommend a method**.\n\n"
                + "Four methods run in this build: **Direct NL→OWL**, **NeOn-GPT**, "
                + "**RIGOR-Lite** and **Ontogenia**.");

        // One plain page: the form, then the recommendation under it. No split pane
        // and no nested scrolling, so the fields always get the room they need and
        // the wheel scrolls the page wherever the pointer is.
        JScrollPane reportScroll = UiUtils.scroll(report);
        reportScroll.setPreferredSize(new Dimension(200, 230));
        reportScroll.setWheelScrollingEnabled(false);
        reportBox = new JPanel(new BorderLayout(0, 4));
        reportBox.setBorder(new EmptyBorder(10, 2, 4, 2));
        reportBox.add(reportTitle, BorderLayout.NORTH);
        reportBox.add(reportScroll, BorderLayout.CENTER);
        JPanel page = new UiUtils.WidthTrackingPanel(new BorderLayout());
        page.add(form, BorderLayout.NORTH);
        page.add(reportBox, BorderLayout.CENTER);

        recommendButton.addActionListener(event -> runRecommendation());
        reviewButton.addActionListener(event -> runModelReview());
        // Since 0.9.26 hidden, not greyed, until there is a report to copy or a comparison to show.
        copyButton.setVisible(false);
        copyButton.setToolTipText("Copy the report source, ready to paste into a document");
        copyButton.addActionListener(event -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(fullReport.isEmpty() ? report.markdown() : fullReport), null);
            context.reportStatus("Markdown copied to the clipboard.");
        });
        detailsButton.setVisible(false);
        detailsButton.setToolTipText("The comparison of all methods and every method profile, in a scrollable window");
        detailsButton.addActionListener(event -> showDetails());

        for (Methodology method : Methodology.all()) {
            // Only methods that run in this build can be chosen (OntoExtend is out for now).
            if (!method.executable()) continue;
            methodChoice.addItem(method.name());
        }
        // Pick a method yourself at any time; "Recommend a method" only pre-selects one.
        methodChoice.setEnabled(true);
        // Since 0.9.30: the page follows the method picked here; it kept describing the
        // recommended method, with its paper, after another one was chosen.
        methodChoice.addActionListener(event -> {
            // The preselection (Recommend, or the live update) shows the page itself, without scrolling.
            if (settingChoice) return;
            userPicked = true;
            showChosenMethod();
        });
        // Since 0.9.34 (a recommendation made before some ticks stayed as it was): once recommended,
        // it follows every change on this page by itself, a moment after typing stops.
        liveRefresh.setRepeats(false);
        methodologyBox.addActionListener(event -> pageChanged());
        sizeBox.addActionListener(event -> pageChanged());
        for (javax.swing.text.JTextComponent text : new javax.swing.text.JTextComponent[]{domainField, descriptionArea,
                purposeArea, titleField}) {
            text.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { pageChanged(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { pageChanged(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
        }
        approveButton.setEnabled(true);
        approveButton.setToolTipText(
                "Record the method you have decided to use. The recommendation is only a "
                + "suggestion until you approve one.");
        approveButton.addActionListener(event -> approveSelectedMethod());
        approvalState.setForeground(UiUtils.MUTED);

        reviewButton.setText("Ask the model to review");
        JPanel actions = new JPanel(new BorderLayout());
        actions.setBorder(new EmptyBorder(6, 0, 0, 0));
        actions.add(UiUtils.row(recommendButton, detailsButton, reviewButton, copyButton), BorderLayout.NORTH);
        // Since 0.9.31 (user's choice), was "Method to use".
        actions.add(UiUtils.row(new JLabel(GENERATION_METHOD_LABEL + ":"), methodChoice, approveButton),
                BorderLayout.CENTER);
        JPanel footer = UiUtils.row(approvalState);
        actions.add(footer, BorderLayout.SOUTH);
        // Since 0.9.26 the buttons are pinned under the page: when they scrolled with it, a
        // laptop-sized Protégé window cut them off and a method could not be approved.
        actions.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiUtils.HAIRLINE),
                new EmptyBorder(6, 0, 2, 0)));
        add(UiUtils.formScroll(page), BorderLayout.CENTER);
        add(actions, BorderLayout.SOUTH);
        loadFromProject();
        refreshApprovalState();

        refreshCompleteness();
    }

    private JPanel buildForm() {
        UiUtils.FormBuilder builder = new UiUtils.FormBuilder();
        // No heading or explanation here: the screen header already says "Project
        // brief", and in a short Protégé view every line of prose costs a field.

        builder.add("Project title (optional)", titleField, false);
        builder.add("Domain", domainField, false);
        builder.add("Description (optional)", boxed(descriptionArea), false);
        JPanel purposeRow = new JPanel(new BorderLayout(6, 0));
        purposeRow.setOpaque(false);
        purposeRow.add(boxed(purposeArea), BorderLayout.CENTER);
        JPanel purposeInfo = new JPanel(new BorderLayout());
        purposeInfo.setOpaque(false);
        purposeInfo.add(UiUtils.infoIcon("Intended purpose", PURPOSE_INFO), BorderLayout.NORTH);
        purposeRow.add(purposeInfo, BorderLayout.EAST);
        builder.add("<html>Intended purpose<br>(optional)</html>", purposeRow, false);
        builder.add("<html>What do you already<br>have? (optional)</html>", buildHave(), false);
        builder.add("Expected size (optional)", sizeBox, false);
        // Since 0.9.31 (user's choice): "Methodology" next to "Method to use" read as the same thing. This one is the
        // way of working the user follows; it only steers the recommendation.
        JPanel methodologyRow = new JPanel(new BorderLayout(6, 0));
        methodologyRow.setOpaque(false);
        methodologyRow.add(methodologyBox, BorderLayout.CENTER);
        methodologyRow.add(UiUtils.infoIcon(METHODOLOGY_LABEL, METHODOLOGY_INFO), BorderLayout.EAST);
        builder.add("<html>Ontology engineering<br>methodology (optional)</html>", methodologyRow, false);
        languageBox.setEditable(true);
        languageProblem.setForeground(UiUtils.STOP);
        languageProblem.setVisible(false);
        languageBox.addActionListener(event -> checkLanguage());
        if (languageBox.getEditor().getEditorComponent() instanceof javax.swing.text.JTextComponent) {
            ((javax.swing.text.JTextComponent) languageBox.getEditor().getEditorComponent()).getDocument()
                    .addDocumentListener(new javax.swing.event.DocumentListener() {
                        @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { checkLanguage(); }
                        @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { checkLanguage(); }
                        @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { checkLanguage(); }
                    });
        }
        JPanel languageRow = new JPanel(new BorderLayout(0, 2));
        languageRow.setOpaque(false);
        languageRow.add(languageBox, BorderLayout.NORTH);
        languageRow.add(languageProblem, BorderLayout.CENTER);
        builder.add("<html>Label language<br>(optional)</html>", languageRow, false);
        builder.add("Constraints (optional)", boxed(constraintsArea), false);

        JPanel form = builder.build();
        form.setBorder(new EmptyBorder(2, 2, 8, 2));
        for (JTextField field : new JTextField[]{titleField, domainField}) {
            field.setColumns(12);
        }
        return form;
    }

    /** Lines a step 1 text box shows before it scrolls. */
    static final int BOX_LINES = 4;

    /**
     * Since 0.9.38 (the text boxes people fill in did not scroll): Description, Intended purpose and
     * Constraints sit in a scrolling box, as every other text box in the plugin does. They were meant to grow as you
     * type, but in a narrow view the form falls back to minimum sizes, so they stayed three lines tall and longer text
     * was cut off with no way to reach it. Four lines tall; the wheel passes on to the page at the ends.
     */
    private static javax.swing.JScrollPane boxed(JTextArea area) {
        area.setColumns(12);
        area.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
        javax.swing.JScrollPane pane = UiUtils.scroll(area);
        int height = BOX_LINES * area.getFontMetrics(area.getFont()).getHeight() + 6 + 2;
        pane.setPreferredSize(new Dimension(100, height));
        pane.setMinimumSize(new Dimension(80, height));
        return pane;
    }

    /** Since 0.9.33: the six ticks, two per row, and the warning under them. */
    private JPanel buildHave() {
        // One column: two columns asked for so much width that the form squeezed every label (seen at 560 px).
        JPanel grid = new JPanel(new java.awt.GridLayout(0, 1, 0, 0));
        grid.setOpaque(false);
        for (com.example.protege.copilot.model.InputType kind : HAVE_KINDS) {
            javax.swing.JCheckBox box = new javax.swing.JCheckBox(haveText(kind));
            box.setOpaque(false);
            box.addActionListener(event -> haveChanged(kind, box));
            haveBoxes.put(kind, box);
            grid.add(box);
        }
        haveWarning.setForeground(UiUtils.STOP);
        haveWarning.setVisible(false);
        JPanel panel = new JPanel(new BorderLayout(0, 2));
        panel.setOpaque(false);
        panel.add(grid, BorderLayout.CENTER);
        panel.add(haveWarning, BorderLayout.SOUTH);
        return panel;
    }

    /** A tick changed: design patterns and ontologies to reuse can't both be on (no method uses both yet). */
    private void haveChanged(com.example.protege.copilot.model.InputType kind, javax.swing.JCheckBox box) {
        com.example.protege.copilot.model.InputType other =
                kind == com.example.protege.copilot.model.InputType.DESIGN_PATTERNS
                        ? com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT
                        : kind == com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT
                        ? com.example.protege.copilot.model.InputType.DESIGN_PATTERNS : null;
        if (box.isSelected() && other != null && haveBoxes.get(other).isSelected()) {
            box.setSelected(false);
            haveWarning.setText(BOTH_WARNING);
            haveWarning.setVisible(true);
            MissingMark.show(haveBoxes.get(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT));
            MissingMark.show(haveBoxes.get(com.example.protege.copilot.model.InputType.DESIGN_PATTERNS));
            context.log("have_both_refused", "kept", other.name());
        } else {
            haveWarning.setVisible(false);
            MissingMark.clear(haveBoxes.get(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT));
            MissingMark.clear(haveBoxes.get(com.example.protege.copilot.model.InputType.DESIGN_PATTERNS));
            context.log("have_tick", "kind", kind.name(), "ticked", box.isSelected());
            pageChanged();
        }
        revalidate();
        repaint();
    }

    /** Package-private for tests: the tick for a kind, and the warning. */
    javax.swing.JCheckBox haveBox(com.example.protege.copilot.model.InputType kind) { return haveBoxes.get(kind); }
    JTextArea haveWarning() { return haveWarning; }

    /**
     * Copies the model into the form.
     *
     * Needed because {@link #commit()} is the only writer: without an initial load,
     * a project that already has requirements would show an empty form, and the
     * first commit would overwrite the real values with blanks.
     */
    void loadFromProject() {
        ProjectRequirements requirements = context.project().requirements();
        titleField.setText(requirements.title());
        domainField.setText(requirements.domain());
        descriptionArea.setText(requirements.description());
        purposeArea.setText(requirements.intendedPurpose());
        sizeBox.setSelectedItem(requirements.expectedSize());
        for (java.util.Map.Entry<com.example.protege.copilot.model.InputType, javax.swing.JCheckBox> tick
                : haveBoxes.entrySet()) {
            tick.getValue().setSelected(requirements.has(tick.getKey()));
        }
        haveWarning.setVisible(false);
        methodologyBox.setSelectedItem(requirements.methodology());
        languageBox.setSelectedItem(requirements.languages());
        checkLanguage();
        constraintsArea.setText(requirements.constraints());
        refreshCompleteness();
    }

    /** Copies the form into the model. Called before anything reads requirements. */
    void commit() {
        ProjectRequirements requirements = context.project().requirements();
        requirements.setTitle(titleField.getText());
        requirements.setDomain(domainField.getText());
        requirements.setDescription(descriptionArea.getText());
        requirements.setIntendedPurpose(purposeArea.getText());
        requirements.setExpectedSize((ProjectRequirements.Size) sizeBox.getSelectedItem());
        java.util.List<com.example.protege.copilot.model.InputType> ticked = new java.util.ArrayList<>();
        for (java.util.Map.Entry<com.example.protege.copilot.model.InputType, javax.swing.JCheckBox> tick
                : haveBoxes.entrySet()) {
            if (tick.getValue().isSelected()) ticked.add(tick.getKey());
        }
        requirements.setHave(ticked);
        requirements.setMethodology(
                (ProjectRequirements.Methodology) methodologyBox.getSelectedItem());
        requirements.setLanguages(languageText());
        requirements.setConstraints(constraintsArea.getText());
        refreshCompleteness();
    }

    private void refreshCompleteness() {
        int filled = context.project().requirements().completedFieldCount();
        completeness.setText(filled + " of " + ProjectRequirements.TOTAL_FIELDS + " fields filled");
        completeness.setForeground(UiUtils.MUTED);
    }

    /** Since 0.9.34: a recommendation was made, so it now follows the page. */
    private boolean recommendedOnce;
    /** The user picked a method themselves (not the preselection): the live update leaves their pick alone. */
    private boolean userPicked;
    private boolean settingChoice;
    private final javax.swing.Timer liveRefresh = new javax.swing.Timer(400, event -> refreshLive());

    /** Something on the page changed: refresh the recommendation shortly (only once there is one). */
    void pageChanged() {
        if (recommendedOnce) liveRefresh.restart();
    }

    /**
     * Since 0.9.34: the recommendation again, without scrolling. Before approval the preselected method follows it
     * (unless the user picked one); after approval the page shows the new recommendation next to "Approved: …".
     */
    void refreshLive() {
        if (!recommendedOnce) return;
        commit();
        context.project().syncCompetencyQuestionsFromInputs();
        String recommended = MethodRecommender.recommendedMethodName(context.project());
        if (recommended != null && context.project().approvedMethod().isEmpty() && !userPicked) {
            settingChoice = true;
            try {
                methodChoice.setSelectedItem(recommended);
            } finally {
                settingChoice = false;
            }
        }
        showRecommendation();
    }

    private void runRecommendation() {
        recommendedOnce = true;
        userPicked = false;
        commit();
        context.project().syncCompetencyQuestionsFromInputs();
        showRecommendation();
        copyButton.setVisible(true);

        // The user decides; we only preselect what the rules pointed at.
        String recommended = MethodRecommender.recommendedMethodName(context.project());
        methodChoice.setEnabled(true);
        approveButton.setEnabled(true);
        if (recommended != null) {
            settingChoice = true;
            try {
                methodChoice.setSelectedItem(recommended);
            } finally {
                settingChoice = false;
            }
            showRecommendation();
        }
        refreshApprovalState();
        scrollToReport();
        context.reportStatus("Method recommendation updated (local rules).");
    }

    private void runModelReview() {
        commit();
        if (!PayloadGate.confirmAndCheck(this, context,
                LlmAnalyst.chatSystemPrompt(), buildReviewPrompt())) {
            return;
        }
        // Since 0.9.29 the page keeps changing while the model reviews (it showed one line until the answer came).
        reportTitle.setText("Model review");
        Working working = Working.start(text -> report.setMarkdown("*" + text + "*"), Working.MODEL);
        Working button = Working.on(reviewButton, "Reviewing…", "Still reviewing…");
        context.llm().completeAsync(
                LlmAnalyst.chatSystemPrompt(),
                buildReviewPrompt(),
                answer -> {
                    working.stop();
                    button.stop();
                    report.setMarkdown("# Model review of requirements\n\n" + answer
                            + "\n\n---\n\n*" + context.llm().settings().model()
                            + ". Judgement is yours.*");
                    copyButton.setVisible(true);
                    context.reportStatus("Requirements review complete.");
                },
                error -> {
                    working.stop();
                    button.stop();
                    report.setMarkdown("## The review failed\n\n" + error);
                    context.reportStatus("Requirements review failed.");
                });
    }

    /** Records the user's decision. Only integrated methods can be approved for execution. */
    private void approveSelectedMethod() {
        Object selected = methodChoice.getSelectedItem();
        if (selected == null) {
            return;
        }
        String chosen = String.valueOf(selected);
        Methodology method = Methodology.findByName(chosen);
        if (method == null) {
            return;
        }
        if (!method.executable()) {
            UiUtils.showMessageDialog(this,
                    chosen + " is included as a recommendation/comparison profile, but its full "
                            + "execution pipeline is planned for the next phase.\n\n"
                            + "Choose Direct NL→OWL, NeOn-GPT, RIGOR-Lite or Ontogenia to generate now.",
                    "Method integration planned",
                    javax.swing.JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        String recommended = context.project().methodRecommendation().isEmpty()
                ? null : MethodRecommender.recommendedMethodName(context.project());
        if (recommended != null && !chosen.equals(recommended)) {
            int confirm = UiUtils.showConfirmDialog(this,
                    chosen + " is not the available method currently recommended by your inputs "
                            + "(" + recommended + " is).\n\nApprove " + chosen + " anyway?",
                    "Approve a different method",
                    javax.swing.JOptionPane.OK_CANCEL_OPTION,
                    javax.swing.JOptionPane.WARNING_MESSAGE);
            if (confirm != javax.swing.JOptionPane.OK_OPTION) {
                return;
            }
        }

        if (Methodology.ONTOGENIA.name().equals(chosen)) {
            // Approval is allowed before the inputs exist (step 2 adds them), but say
            // plainly what the run will refuse to start without.
            context.project().syncCompetencyQuestionsFromInputs();
            java.util.List<String> missing =
                    OntogeniaGenerator.check(context.project()).blockers();
            if (!missing.isEmpty()) {
                StringBuilder text = new StringBuilder("You can approve Ontogenia now, but it "
                        + "cannot run until you add these in step 2 (Inputs):\n\n");
                for (String item : missing) {
                    text.append("• ").append(item).append("\n\n");
                }
                text.append("Approve Ontogenia?");
                javax.swing.JTextArea area = UiUtils.reportArea(10);
                area.setText(text.toString());
                area.setCaretPosition(0);
                javax.swing.JScrollPane scroll = UiUtils.scroll(area);
                scroll.setPreferredSize(new java.awt.Dimension(600, 280));
                int confirm = UiUtils.showConfirmDialog(this, scroll,
                        "Ontogenia inputs still missing",
                        javax.swing.JOptionPane.OK_CANCEL_OPTION,
                        javax.swing.JOptionPane.INFORMATION_MESSAGE);
                if (confirm != javax.swing.JOptionPane.OK_OPTION) {
                    return;
                }
            }
        }

        context.project().setApprovedMethod(chosen);
        context.log("method_approved", "method", chosen);
        refreshApprovalState();
        showRecommendation();
        methodStateChanged.run();
        context.reportStatus("Approved " + chosen + ". Click Next to go on.");
    }

    /** Since 0.9.26: the recommendation was below the form, out of sight, after Recommend. */
    private void scrollToReport() {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (reportBox != null) reportBox.scrollRectToVisible(new java.awt.Rectangle(0, 0, reportBox.getWidth(), reportBox.getHeight()));
        });
    }

    /**
     * A short summary on the page; the full report behind "Method details…". Since 0.9.30 it describes the method
     * picked under "Method to use" (the recommendation when that is the one picked).
     */
    private void showRecommendation() {
        fullReport = MethodRecommender.recommend(context.project());
        Object selected = methodChoice.getSelectedItem();
        String page = selected == null ? MethodRecommender.brief(context.project())
                : MethodRecommender.briefFor(context.project(), String.valueOf(selected));
        report.setMarkdown(page);
        reportTitle.setText(page.startsWith("# Your choice") ? "Your choice" : "Recommendation");
        detailsButton.setVisible(true);
    }

    /** Since 0.9.30: another method picked under "Method to use": the page describes it at once. */
    private void showChosenMethod() {
        commit();
        context.project().syncCompetencyQuestionsFromInputs();
        showRecommendation();
        copyButton.setVisible(true);
        scrollToReport();
    }

    private void showDetails() {
        MarkdownPane full = new MarkdownPane();
        full.setMarkdown(fullReport);
        javax.swing.JScrollPane scroll = UiUtils.scroll(full);
        javax.swing.JDialog dialog = new javax.swing.JDialog(
                javax.swing.SwingUtilities.getWindowAncestor(this), "Method details",
                java.awt.Dialog.ModalityType.MODELESS);
        javax.swing.JButton close = new javax.swing.JButton("Close");
        close.addActionListener(event -> dialog.dispose());
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));
        content.add(scroll, BorderLayout.CENTER);
        content.add(UiUtils.row(close), BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(760, 600);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private void refreshApprovalState() {
        String approved = context.project().approvedMethod();
        if (approved.isEmpty()) {
            approvalState.setText("No method approved yet.");
            approvalState.setForeground(UiUtils.MUTED);
        } else {
            Methodology method = Methodology.findByName(approved);
            approvalState.setText("Approved: " + approved
                    + (method != null && method.executable() ? " · next: step 2" : " · planned"));
            approvalState.setForeground(new java.awt.Color(30, 110, 60));
        }
    }

    private String buildReviewPrompt() {
        return "Review these ontology project requirements as an experienced ontology engineer.\n\n"
                + context.project().requirements().toPromptBlock()
                + "\nTell me, briefly:\n"
                + "1. What is underspecified, and what specific question should I answer next?\n"
                + "2. What scoping risk do you see — where is this likely to sprawl?\n"
                + "3. Which existing ontologies would you check for reuse, and why?\n"
                + "4. Three to five competency questions that would sharpen the scope.\n";
    }
}
