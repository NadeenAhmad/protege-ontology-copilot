package com.example.protege.copilot.ui;

import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.verification.VerificationFinding;
import com.example.protege.copilot.analysis.ProposalReasonerValidator;
import com.example.protege.copilot.verification.ReasonerResultFreshness;
import com.example.protege.copilot.verification.VerificationCorrectionPlanner;
import com.example.protege.copilot.verification.VerificationApplyPolicy;
import com.example.protege.copilot.verification.GeneratedTurtleReviewContext;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.ProposedChange;

import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.RemoveAxiom;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

/**
 * Shell for the Copilot interaction model.
 *
 * <p>Phase 1 replaced v3's top-level Requirements / Inputs / Analysis / Chat /
 * Settings tabs with a guided workspace and persistent Copilot. Phase 2 adds the
 * missing safety boundary: every ontology mutation produced by the existing
 * analysis/generation paths is represented as a {@link ChangeProposal}, reviewed
 * in the centre, and only then applied through Protégé.</p>
 */
public final class CopilotWorkspace extends JPanel {

    /** Shown in the top bar: Protégé keeps a view's old title in saved layouts. */
    static final String VERSION = "0.9.39";

    private static final String STEP_BRIEF = "1. Purpose & scope";
    private static final String STEP_INPUTS = "2. Inputs";
    private static final String STEP_ANALYSIS = "3. Analyse & recommend";
    private static final String STEP_REVIEW = "4. Review changes";

    private static final String CARD_BRIEF = "brief";
    private static final String CARD_INPUTS = "inputs";
    private static final String CARD_ANALYSIS = "analysis";
    private static final String CARD_RESULTS = "results";

    private final CopilotContext context;
    private final JLabel contextLine = new JLabel(" ");
    private final JLabel status = new JLabel(" ");

    private final CardLayout workCards = new CardLayout();
    private final JPanel workArea = new JPanel(workCards);
    /**
     * The step model (not shown): four steps for every method. Since 0.9.26 the user sees the
     * steps by name in {@link #stepper} and moves with Back / Next under the page.
     */
    private final JComboBox<String> workflow = new JComboBox<>();
    /** Since 0.9.26: the same four names everywhere; the method's own wording is each step's tooltip. */
    static final String[] STEP_NAMES = {"Purpose & scope", "Inputs", "Generate", "Review & apply"};
    /** Since 0.9.29 (user's choice): "Change Explanation", right after Change Preview. Was "Explanation", 4th. */
    static final String EXPLANATION_TITLE = "Change Explanation";
    /** Since 0.9.29 (user's choice): "Quality check", was "Checks" (and before 0.9.28 Verification + Pitfalls). */
    static final String QUALITY_TITLE = "Quality check";
    /**
     * Since 0.9.30 (user's choice): "CQs" (0.9.29 "Questions", before that "Generated CQs") and "Manchester Syntax"
     * (0.9.29 "Manchester"). NeOn-GPT's seven tabs still fit on one row at 740 px.
     */
    static final String CQS_TITLE = "CQs";
    static final String SYNTAX_TITLE = "Manchester Syntax";
    private final JPanel stepper = new JPanel();
    private final JButton backButton = new JButton("◂ Back");
    private final JButton nextButton = new JButton("Next ▸");
    /** Why Next is off, in a few words, beside it (never only in a tooltip). */
    private final JLabel navHint = new JLabel(" ");

    private JSplitPane mainSplit;
    private boolean updatingWorkflow;

    private final RequirementsPanel requirementsPanel;
    private final InputsPanel inputsPanel;
    /** Ontogenia's suggested patterns, shown on the inputs step. */
    private PatternSuggestionsPanel patternSuggestions;
    private final AnalysisPanel analysisPanel;
    private final ChatPanel chatPanel;
    private final SettingsPanel settingsPanel;

    private final JTabbedPane resultTabs = new JTabbedPane();
    private final ChangePreviewPanel changePreviewPanel = new ChangePreviewPanel();
    private final ExplanationPanel explanationPanel;
    private final JTextArea generatedCqsArea = UiUtils.reportArea(24);
    /** Since 0.9.26 the tab is there only when NeOn-GPT wrote CQs (a greyed tab looked broken). */
    private final JScrollPane generatedCqsScroll = UiUtils.scroll(generatedCqsArea);
    private boolean generatedCqsAvailable;
    private final JTextArea formalSyntaxArea = UiUtils.reportArea(24);
    private final ProposalGraphPanel graphPanel = new ProposalGraphPanel();
    private final VerificationPanel verificationPanel;

    /** What still stands between the user and Apply, refreshed with the review state. */
    private final JTextArea applyChecklist = UiUtils.hint("");
    private final JButton openVerification = new JButton("See the checks");
    /** Why Apply is disabled, under the button; the full checklist is its tooltip. */
    private final JLabel applyReason = new JLabel(" ");
    /** Since 0.9.28: beside the line under Apply while OOPS! runs. */
    private final JButton skipOops = new JButton("Skip OOPS!");
    /** Since 0.9.28: OOPS! for NeOn-GPT and Ontogenia drafts, and its tab. */
    private final OopsCheck oopsCheck;
    private final OopsPanel oopsPanel;
    private OopsCheck.State lastOopsState;
    /** The line under Apply is OOPS!'s, so its seconds may be updated every second. */
    private boolean applyReasonIsOops;
    /** Since 0.9.28: the NeOn-GPT draft before "Ask NeOn-GPT to fix the critical ones", while the repair is shown. */
    private ChangeProposal firstDraftProposal;
    private String firstDraftTurtle = "";
    private boolean repairing;
    private int repairRun;
    private long repairStarted;
    private String repairNote = "";
    /** showProposal is called by the repair itself (keep the first draft and the note). */
    private boolean repairTransition;
    /** A draft repaired by NeOn-GPT (OOPS! critical pitfalls) is under review. */
    private boolean repairShown;
    /** Since 0.9.28: "Fixed: …" after Keep as link / Keep as value, until Undo or a new draft. */
    private String draftFixNote = "";
    /** Since 0.9.28: the Checks tab (replaces Verification and Pitfalls); the Verification panel is its engine. */
    private ChecksPanel checksPanel;
    /** "hasLocation" when the reasoner checked the draft without that property's rows. */
    private String reasonerLeftOut = "";
    private Component graphTab;
    private Component formalSyntaxScroll;
    private final javax.swing.Timer repairClock = new javax.swing.Timer(1000, event -> repairTick());
    private final JLabel reviewSummary = new JLabel("No proposal ready");
    private final JTextArea validationSummary = UiUtils.hint("Draft validation: not evaluated");
    private final JTextArea reasonerSummary = UiUtils.hint("Reasoner check: not run yet");
    private final JButton reasonerCheck = new JButton("Check with Protégé reasoner");
    private final JButton applySelected = new JButton("Apply selected changes");
    private final JButton discard = new JButton("Discard all");

    private ChangeProposal activeProposal;
    private boolean proposalApplied;
    /** Since 0.9.29: RDFLib was installed from the note box in this session, so it no longer offers the install. */
    private boolean rdflibInstalled;
    private boolean reasonerRunning;
    private ProposalReasonerValidator.Result reasonerResult;
    private ReasonerResultFreshness.Stamp reasonerStamp;
    private boolean reasonerReviewStale;
    private int proposalSelectionRevision;
    private JDialog settingsDialog;
    /** Since 0.9.32: the tour's cards inside Model & Settings, with the same shading. */
    private GuidedTour settingsTour;
    private final GeneratedTurtleReviewContext generatedTurtleContext = new GeneratedTurtleReviewContext();
    /** v0.9.5: the NeOn-GPT run's stages, checks and repairs, beside Verification. */
    private final NeonRunView.ReportPanel neonRunPanel = new NeonRunView.ReportPanel();
    private OWLOntologyManager observedManager;
    private OWLOntologyChangeListener observedChanges;
    private boolean applyingBatch;
    /** The last applied proposal and its changes, so the chat can undo it. */
    private ChangeProposal lastAppliedProposal;
    private List<OWLOntologyChange> lastAppliedChanges;
    private OWLOntology lastAppliedOntology;

    /** v0.9.16: the guided tour; since 0.9.26 its button sits in the top bar, always visible. */
    private final GuidedTour tour;
    /** Since 0.9.32 (user's choice) "Model & Settings" (was "Settings…": the three dots confused). */
    private final JButton settingsButton = new JButton("Model & Settings");
    /**
     * Since 0.9.30: while no model is set up, a blue Settings… takes the place of the plain one, so it is clear where
     * to click. (A primary button can't be turned back into a plain one, hence two buttons.)
     */
    private final JButton settingsSetupButton = new JButton("Model & Settings");
    /** Since 0.9.30: "Set up your AI model first", under the top bar while no model is ready. */
    private final JPanel setupBar = new JPanel(new BorderLayout(10, 0));
    private final JLabel setupText = new JLabel("⚠  " + ModelSetup.MESSAGE);
    private final JButton setupOpenButton = new JButton(ModelSetup.OPEN);
    private final JButton setupCloseButton = new JButton("×");
    /** The bar starts once the view is first on screen (after the tour, if it runs). */
    private boolean setupBarStarted;
    /**
     * Since 0.9.31: the bar shows at every start, also when a model is set up ("Before you start,
     * check your AI model: …"), until Settings has been opened once in this Protégé session, or ×.
     */
    private static boolean modelChecked;
    private static final Color CHECK_BG = new Color(0xEAF2FD);
    private static final Color CHECK_FG = new Color(0x1E4E8C);
    private static final Color CHECK_EDGE = new Color(0x9DBDEB);
    /** True while the Settings window is open (set by showSettings and closeSettings). */
    private boolean settingsShowing;
    /** × hides the bar until Protégé starts again (also across Start over, which builds a new workspace). */
    private static boolean setupBarClosed;
    private static final Color SETUP_EDGE = new Color(0xE3B341);
    private final JButton tourButton = new JButton("Tutorial");
    /** Since 0.9.26: clears the brief, inputs, draft and chat (the view rebuilds the workspace). */
    private final JButton startOverButton = new JButton("Start over");
    private Runnable startOver;

    /** Since 0.9.26 step 4 has two faces: the review tabs, and "Applied" with what to do next. */
    private final CardLayout resultsCards = new CardLayout();
    private final JPanel results = new JPanel(resultsCards);
    private final JLabel doneTitle = new JLabel(" ");
    private final JTextArea doneText = UiUtils.hint("");
    private final JButton undoButton = new JButton("Undo");
    private final JButton doneStartOver = new JButton("Start over");
    private int tourReturnStep = -1;
    private int tourReturnTab = -1;

    public CopilotWorkspace(CopilotProject project, LlmService llm,
                            OWLModelManager modelManager, OWLWorkspace workspace) {
        context = new CopilotContext(project, llm, modelManager, workspace);
        context.setStatusReporter(this::setStatus);
        oopsCheck = new OopsCheck(context, this::oopsChanged);
        oopsPanel = new OopsPanel(oopsCheck);
        oopsPanel.setRepairHost(new OopsPanel.RepairHost() {
            @Override public int repairable() { return oopsRepairable(); }
            @Override public boolean repairing() { return repairing; }
            @Override public long repairSeconds() {
                return repairing ? (System.currentTimeMillis() - repairStarted) / 1000 : 0;
            }
            @Override public boolean showingRepaired() { return repairShown && !proposalApplied; }
            @Override public String note() { return repairNote; }
            @Override public void repair() { repairCriticalPitfalls(); }
            @Override public void stop() { stopRepair(); }
            @Override public void backToFirst() { backToFirstDraft(true); }
        });

        requirementsPanel = new RequirementsPanel(context, this::refreshMethodWorkflow);
        inputsPanel = new InputsPanel(context, this::inputsChanged);
        patternSuggestions = new PatternSuggestionsPanel(context, inputsPanel);
        inputsPanel.setPatternSuggestions(patternSuggestions);
        new NeonInputActions(context).install(inputsPanel);
        explanationPanel = new ExplanationPanel(context);
        verificationPanel = new VerificationPanel(this::refreshReviewSelection,
                this::acceptCorrectionPlan, reasonerCheck);
        oopsPanel.setEmbedded(true);
        checksPanel = new ChecksPanel(checksSource(), oopsPanel);
        analysisPanel = new AnalysisPanel(context, this::showProposal, this::showGeneratedCqs,
                generatedTurtleContext::stage);
        // Since 0.9.33: ▶ Run with something missing marks it in red, as Next does.
        analysisPanel.setBeforeRun(this::readyToRun);
        chatPanel = new ChatPanel(context, this::showProposal, this::mayReplaceDraft);
        chatPanel.setProposalActions(new ChatPanel.ProposalActions() {
            @Override public ChatPanel.Outcome apply(ChangeProposal proposal) {
                if (activeProposal != proposal) {
                    return new ChatPanel.Outcome(true, "A newer proposal replaced this one; nothing applied.");
                }
                if (proposalApplied) return new ChatPanel.Outcome(true, "Already applied.");
                applySelectedProposal();
                return proposalApplied
                        ? new ChatPanel.Outcome(true, ChatPanel.appliedText(proposal), true)
                        : new ChatPanel.Outcome(false, "Not applied. Review it in Change Preview.");
            }
            @Override public ChatPanel.Outcome undo(ChangeProposal proposal) {
                return undoApplied(proposal);
            }
            @Override public ChatPanel.Outcome discard(ChangeProposal proposal) {
                if (activeProposal != proposal) {
                    return new ChatPanel.Outcome(true, "Already replaced or discarded.");
                }
                discardProposal();
                return new ChatPanel.Outcome(true, "Discarded · the ontology is unchanged.");
            }
            @Override public ChatPanel.Outcome review(ChangeProposal proposal) {
                // Since 0.9.29 it always shows something and says so in the bubble (it did nothing visible after Apply).
                if (activeProposal != proposal) {
                    return new ChatPanel.Outcome(true, "A newer proposal replaced this one; it is no longer in Change Preview.");
                }
                goToStep(3);
                showResults("tabs");
                resultTabs.setSelectedIndex(0);
                return new ChatPanel.Outcome(false, proposalApplied
                        ? "Applied: Change Preview (step 4) shows what was applied."
                        : "Shown in Change Preview (step 4): untick what you don't want, then Apply.");
            }
            @Override public ChatPanel.Outcome showLanguage(String lang) {
                context.log("chat_show_language", "lang", lang);
                return new ChatPanel.Outcome(false, RendererLanguage.showFirst(context.modelManager(), lang));
            }
        });
        settingsPanel = new SettingsPanel(context);

        setLayout(new BorderLayout());
        // v0.9.16: the content sits in the tour's layer, so the tour veils this view only.
        // Since 0.9.26: top bar (Tutorial, Settings), the four steps by name, the page with
        // Back / Next under it, the chat always on the right, the status line.
        JPanel content = new JPanel(new BorderLayout());
        JPanel top = new JPanel(new BorderLayout());
        top.add(buildTopContextBar(), BorderLayout.NORTH);
        top.add(buildSetupBar(), BorderLayout.CENTER);
        top.add(buildStepper(), BorderLayout.SOUTH);
        content.add(top, BorderLayout.NORTH);
        content.add(buildMainSplit(), BorderLayout.CENTER);
        content.add(buildStatusBar(), BorderLayout.SOUTH);
        tour = new GuidedTour(content);
        add(tour.layer(), BorderLayout.CENTER);

        changePreviewPanel.setSelectionChanged(this::onProposalSelectionChanged);
        changePreviewPanel.setFixHost(new ChangePreviewPanel.FixHost() {
            @Override public List<String> plainProblems(ChangeProposal value) { return DraftFixes.plainProblems(value); }
            @Override public List<String> plainNotes(ChangeProposal value) { return afterFileRecheck(value, DraftFixes.plainNotes(value)); }
            @Override public List<String> passedNotes(ChangeProposal value) {
                List<String> passed = new ArrayList<>(DraftFixes.passedNotes(value));
                if (value != null && value == fileRecheckProposal && fileRecheckPassed) passed.add(FILE_RECHECK_PASSED);
                return passed;
            }
            @Override public List<ChangePreviewPanel.Fix> fixes(ChangeProposal value) {
                List<ChangePreviewPanel.Fix> out = new ArrayList<>();
                for (com.example.protege.copilot.analysis.DraftProblemExplainer.Problem p : DraftFixes.problems(value)) {
                    out.add(new ChangePreviewPanel.Fix(p.name(), () -> keepProperty(p.property(), true),
                            () -> keepProperty(p.property(), false)));
                }
                return out;
            }
            @Override public String fixNote() { return activeProposal == null || proposalApplied ? "" : draftFixNote; }
            @Override public void undoFix() { backToFirstDraft(false); }
            @Override public boolean offersRdflibInstall(ChangeProposal value) {
                if (value == null || proposalApplied || rdflibInstalled) return false;
                for (String note : DraftFixes.plainNotes(value)) {
                    if (note.contains(DraftFixes.FILE_CHECK_SKIPPED)) return true;
                }
                return false;
            }
            @Override public void installRdflib() { verificationPanel.installRdflibNow(); }
        });
        verificationPanel.setRdflibInstallSink(installed -> {
            if (installed) rdflibInstalled = true;
            changePreviewPanel.rdflibInstallDone();
            // Since 0.9.35: the draft under review is checked right away, for every method.
            if (installed) recheckFileAfterInstall();
        });
        changePreviewPanel.setNotice(context::reportStatus);
        changePreviewPanel.setRowFocused(explanationPanel::focus);
        verificationPanel.setUntickRows(changePreviewPanel::untick);
        analysisPanel.setRunStateSink(changePreviewPanel::showWaiting);
        analysisPanel.setNeonReportSink((report, toggle) -> neonRunPanel.show(report,
                toggle == null ? null : (String) toggle[0], toggle == null ? null : (Runnable) toggle[1]));
        resultTabs.addChangeListener(event -> {
            if (resultTabs.getSelectedComponent() == explanationPanel) {
                explanationPanel.shown();
            }
        });
        workflow.addActionListener(event -> {
            if (!updatingWorkflow) {
                showWorkflowStep();
            }
        });
        refreshMethodWorkflow();
        refreshOntologyState();
        context.log("session_start", "version", VERSION,
                "provider", context.llm().settings().provider().label(),
                "model", context.llm().settings().model(),
                "activity_folder", context.activity().folder().toString());

        tour.setSteps(tourSteps());
        tour.setHooks(this::rememberBeforeTour, () -> {
            restoreAfterTour();
            // Since 0.9.30: right after the tour, the bar asks for the model if none is set up.
            refreshSetupBar();
        });
        // Since 0.9.32 the tour goes on inside Model & Settings, with the same shading: its last
        // card's Next opens Settings, and the Settings cards follow (model, quality check, privacy).
        settingsTour = new GuidedTour(settingsPanel);
        settingsTour.setStore(GuidedTour.SeenStore.memory(true));
        settingsTour.setSteps(settingsTourSteps());
        tour.setCounting(0, tour.steps().size() + settingsTour.steps().size());
        settingsTour.setCounting(tour.steps().size(), tour.steps().size() + settingsTour.steps().size());
        tour.setFinish(() -> "Next ▸", this::continueTourInSettings);
        // With no model yet the last button reads "Set up my model ›" and leaves Settings open at the model;
        // otherwise Finish closes Settings.
        settingsTour.setFinish(() -> ModelSetup.ready(context) ? "Finish" : ModelSetup.TOUR_FINISH, () -> {
            if (ModelSetup.ready(context)) {
                closeSettings();
            } else {
                settingsPanel.scrollToTop();
                SwingUtilities.invokeLater(() -> settingsPanel.keyField().requestFocusInWindow());
            }
        });
        context.setSettingsOpener(this::showSettings);
        // Since 0.9.24: the activity log also records the tour and opening the Run report.
        tour.setLog(context::log);
        settingsTour.setLog((name, fields) -> context.log("settings_" + name, fields));
        resultTabs.addChangeListener(event -> {
            int selected = resultTabs.getSelectedIndex();
            if (selected >= 0 && !tour.isActive() && !restoringAfterTour
                    && resultTabs.getComponentAt(selected) == neonRunPanel) {
                context.log("run_report_opened");
            }
        });
        // The first time the view is on screen the tour starts by itself; Skip or Finish remembers it.
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                SwingUtilities.invokeLater(() -> {
                    if (!isShowing()) return;
                    tour.startIfUnseen();
                    startSetupBar();
                });
            }
        });
    }

    private Component buildTopContextBar() {
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiUtils.HAIRLINE),
                new EmptyBorder(5, 9, 5, 9)));

        // Since 0.9.29 the Copilot mark instead of "✦".
        JLabel title = new JLabel("Ontology Copilot " + VERSION, CopilotMark.icon(20), JLabel.LEFT);
        title.setIconTextGap(7);
        title.setFont(title.getFont().deriveFont(Font.BOLD,
                title.getFont().getSize2D() + 1f));

        contextLine.setForeground(UiUtils.MUTED);
        contextLine.setFont(contextLine.getFont().deriveFont(
                contextLine.getFont().getSize2D() - 1f));

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        contextLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(contextLine);

        // Since 0.9.26: Tutorial and Settings are always here (they were inside a side panel
        // that folded away after the tour).
        settingsButton.addActionListener(event -> showSettings());
        settingsButton.setToolTipText("Choose the model (provider, model, API key)");
        tourButton.setToolTipText("Show the short guided tour again");
        tourButton.addActionListener(event -> tour.start());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setOpaque(false);
        startOverButton.setToolTipText("Save your ontology, open a new, empty one, and clear Purpose & scope, the inputs, "
                + "the draft and the chat");
        startOverButton.addActionListener(event -> confirmStartOver());
        startOverButton.setVisible(false);
        settingsSetupButton.addActionListener(event -> context.openSettings());
        settingsSetupButton.setToolTipText("Set up your AI model first: provider, model and API key");
        UiUtils.stylePrimary(settingsSetupButton, UiUtils.PRIMARY);
        settingsSetupButton.setBorder(new EmptyBorder(5, 12, 5, 12));
        settingsSetupButton.setVisible(false);
        buttons.add(tourButton);
        buttons.add(settingsButton);
        buttons.add(settingsSetupButton);
        buttons.add(startOverButton);

        bar.add(left, BorderLayout.CENTER);
        bar.add(buttons, BorderLayout.EAST);
        return bar;
    }

    /** Since 0.9.30: the amber bar "⚠ Set up your AI model first. …  [Open Settings]  ×". */
    private Component buildSetupBar() {
        setupBar.setOpaque(true);
        setupBar.setBackground(UiUtils.WARN_BG);
        setupBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, SETUP_EDGE),
                new EmptyBorder(6, 12, 6, 6)));
        setupText.setForeground(UiUtils.WARN_FG);
        setupText.setFont(setupText.getFont().deriveFont(Font.BOLD));
        setupText.setToolTipText(ModelSetup.MESSAGE);
        setupOpenButton.addActionListener(event -> context.openSettings());
        UiUtils.stylePrimary(setupOpenButton, UiUtils.PRIMARY);
        setupOpenButton.setBorder(new EmptyBorder(5, 12, 5, 12));
        setupCloseButton.setToolTipText("Hide this until Protégé starts again");
        setupCloseButton.setForeground(UiUtils.WARN_FG);
        setupCloseButton.setFont(setupCloseButton.getFont().deriveFont(Font.BOLD,
                setupCloseButton.getFont().getSize2D() + 4f));
        setupCloseButton.setBorderPainted(false);
        setupCloseButton.setContentAreaFilled(false);
        setupCloseButton.setFocusPainted(false);
        setupCloseButton.setMargin(new java.awt.Insets(0, 6, 0, 6));
        setupCloseButton.addActionListener(event -> {
            setupBarClosed = true;
            context.log("model_setup_bar_closed");
            refreshSetupBar();
        });
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        right.add(setupOpenButton);
        right.add(setupCloseButton);
        setupBar.add(setupText, BorderLayout.CENTER);
        setupBar.add(right, BorderLayout.EAST);
        setupBar.setVisible(false);
        return setupBar;
    }

    /** The view is on screen for the first time: from now on the bar may show. */
    void startSetupBar() {
        if (setupBarStarted) return;
        setupBarStarted = true;
        refreshSetupBar();
    }

    /**
     * Since 0.9.30: the bar shows while no model is ready (no key for the chosen provider; Ollama needs none), except
     * during the tour, while Settings is open, or after ×. While no model is ready, Settings… is blue.
     */
    void refreshSetupBar() {
        boolean ready = ModelSetup.ready(context);
        settingsButton.setVisible(ready);
        settingsSetupButton.setVisible(!ready);
        boolean wanted = !ready || !modelChecked;
        boolean show = wanted && setupBarStarted && !setupBarClosed && !tour.isActive() && !settingsShowing;
        styleSetupBar(ready);
        if (setupBar.isVisible() != show) {
            setupBar.setVisible(show);
            if (show) context.log("model_setup_bar_shown", "model_ready", ready);
        }
        revalidate();
        repaint();
    }

    /** Amber "set up your model first" without a model; a blue "check your model" note with one. */
    private void styleSetupBar(boolean ready) {
        if (ready) {
            setupText.setText("ⓘ  " + ModelSetup.CHECK_PREFIX + context.llm().settings().provider().label() + " · "
                    + context.llm().settings().model() + ".");
            setupText.setForeground(CHECK_FG);
            setupBar.setBackground(CHECK_BG);
            setupCloseButton.setForeground(CHECK_FG);
            setupBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 1, 0, CHECK_EDGE), new EmptyBorder(6, 12, 6, 6)));
        } else {
            setupText.setText("⚠  " + ModelSetup.MESSAGE);
            setupText.setForeground(UiUtils.WARN_FG);
            setupBar.setBackground(UiUtils.WARN_BG);
            setupCloseButton.setForeground(UiUtils.WARN_FG);
            setupBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 1, 0, SETUP_EDGE), new EmptyBorder(6, 12, 6, 6)));
        }
        setupText.setToolTipText(setupText.getText().substring(3));
    }

    /** Settings has been opened: the "check your model" note has done its job for this Protégé session. */
    void markModelChecked() {
        modelChecked = true;
    }

    /** The Settings button the user sees now (the blue one while no model is set up). */
    private JButton visibleSettingsButton() {
        return settingsSetupButton.isVisible() ? settingsSetupButton : settingsButton;
    }

    /** Since 0.9.26: the four steps by name; the current one is filled. Each one can be clicked. */
    private Component buildStepper() {
        stepper.setLayout(new FlowLayout(FlowLayout.LEFT, 4, 0));
        stepper.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiUtils.HAIRLINE),
                new EmptyBorder(6, 6, 6, 6)));
        refreshStepper();
        return stepper;
    }

    /** Since 0.9.29: NeOn-GPT and Direct NL→OWL need nothing on step 2 (RIGOR-Lite needs a schema, Ontogenia CQs). */
    private boolean inputsOptional() {
        String method = context.project().approvedMethod();
        return Methodology.NEON_GPT.name().equals(method) || Methodology.DIRECT_NL_OWL.name().equals(method);
    }

    /** The step's name as the step row and Back / Next show it: "Inputs (optional)" when nothing is needed there. */
    private String stepName(int index) {
        return index == 1 && inputsOptional() ? STEP_NAMES[1] + " (optional)" : STEP_NAMES[index];
    }

    private void refreshStepper() {
        stepper.removeAll();
        int current = workflow.getSelectedIndex();
        for (int i = 0; i < STEP_NAMES.length; i++) {
            final int index = i;
            JButton step = new JButton((i + 1) + "  " + stepName(i));
            step.setFocusPainted(false);
            if (i < workflow.getItemCount()) {
                step.setToolTipText(String.valueOf(workflow.getItemAt(i)));
            }
            // Since 0.9.29: the step was "Brief"; for ontology engineers, the NeOn name of what it collects.
            if (i == 0) step.setToolTipText("What the ontology is for and what it covers. In NeOn terms: the ontology "
                    + "requirements specification.");
            step.addActionListener(event -> tryStep(index));
            if (i == current) {
                UiUtils.stylePrimary(step, UiUtils.PRIMARY);
                step.setBorder(new EmptyBorder(5, 12, 5, 12));
            }
            stepper.add(step);
            if (i < STEP_NAMES.length - 1) {
                JLabel arrow = new JLabel("›");
                arrow.setForeground(UiUtils.MUTED);
                stepper.add(arrow);
            }
        }
        stepper.revalidate();
        stepper.repaint();
    }

    /** The step model's index, 0 to 3. */
    void goToStep(int index) {
        if (index >= 0 && index < workflow.getItemCount() && workflow.getSelectedIndex() != index) {
            workflow.setSelectedIndex(index);
        }
    }

    private Component buildMainSplit() {
        buildWorkArea();

        // The page, with Back / Next under it in the same place on every step.
        JPanel nav = new JPanel(new BorderLayout(8, 0));
        nav.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiUtils.HAIRLINE),
                new EmptyBorder(6, 10, 6, 10)));
        backButton.addActionListener(event -> goToStep(workflow.getSelectedIndex() - 1));
        // Since 0.9.33: Next is always clickable; with something missing it stays and marks it red.
        nextButton.addActionListener(event -> tryStep(workflow.getSelectedIndex() + 1));
        UiUtils.stylePrimary(nextButton, UiUtils.PRIMARY);
        nextButton.setBorder(new EmptyBorder(6, 16, 6, 16));
        navHint.setForeground(UiUtils.MUTED);
        navHint.setHorizontalAlignment(JLabel.RIGHT);
        JPanel right = new JPanel(new BorderLayout(8, 0));
        right.setOpaque(false);
        right.add(navHint, BorderLayout.CENTER);
        right.add(nextButton, BorderLayout.EAST);
        nav.add(backButton, BorderLayout.WEST);
        nav.add(right, BorderLayout.CENTER);
        JPanel page = new JPanel(new BorderLayout());
        page.add(workArea, BorderLayout.CENTER);
        page.add(nav, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, page, buildChatColumn());
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);
        // The page takes extra width; the chat keeps a readable column.
        split.setResizeWeight(0.75);
        page.setMinimumSize(new Dimension(360, 200));
        UiUtils.setInitialDivider(split, 0.70);
        mainSplit = split;
        return split;
    }

    private void buildWorkArea() {
        workArea.setBorder(BorderFactory.createEmptyBorder());
        // Since 0.9.26 no page header: the step row above names the step.
        workArea.add(requirementsPanel, CARD_BRIEF);
        workArea.add(inputsPanel, CARD_INPUTS);
        workArea.add(analysisPanel, CARD_ANALYSIS);

        formalSyntaxArea.setText("No proposal selected yet.");

        changePreviewPanel.setActions(buildApplyActions());
        resultTabs.addTab("Change Preview", changePreviewPanel);
        resultTabs.addTab(EXPLANATION_TITLE, explanationPanel);
        // Since 0.9.27 with zoom and "Open in a window". Since 0.9.28 "Graph" (the tabs fit on one row at laptop
        // width) and, without a draft, the open ontology.
        graphTab = ProposalGraphPanel.withControls(graphPanel, this::openGraphWindow);
        resultTabs.addTab("Graph", graphTab);
        generatedCqsArea.setText("NeOn-GPT generates CQs automatically in its second LLM stage. "
                + "After generation, the questions appear here and in the stage trace.");
        formalSyntaxScroll = UiUtils.scroll(formalSyntaxArea);
        resultTabs.addTab(SYNTAX_TITLE, formalSyntaxScroll);
        results.add(resultTabs, "tabs");
        results.add(buildDonePanel(), "done");
        workArea.add(results, CARD_RESULTS);
    }

    /** Since 0.9.26: after Apply, what happened and what to do next, instead of the same table again. */
    private JPanel buildDonePanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(24, 24, 24, 24));
        doneTitle.setFont(doneTitle.getFont().deriveFont(Font.BOLD, doneTitle.getFont().getSize2D() + 5f));
        doneTitle.setForeground(new Color(35, 110, 55));
        doneText.setForeground(Color.DARK_GRAY);
        doneText.setFont(doneTitle.getFont().deriveFont(Font.PLAIN, doneTitle.getFont().getSize2D() - 4f));
        doneText.setColumns(40);
        JButton showChanges = new JButton("Show the applied changes");
        JButton again = new JButton("Generate again");
        JButton over = doneStartOver;
        undoButton.setToolTipText("Take the changes out of your ontology again; you can apply them again after");
        undoButton.addActionListener(event -> undoFromReview());
        showChanges.addActionListener(event -> showResults("tabs"));
        again.addActionListener(event -> goToStep(2));
        over.addActionListener(event -> confirmStartOver());
        over.setVisible(startOver != null);
        UiUtils.stylePrimary(undoButton, UiUtils.PRIMARY);
        JPanel buttons = UiUtils.row(undoButton, showChanges, again, over);
        // Since 0.9.29: a critical pitfall NeOn-GPT can fix is offered right here (after Apply it was nowhere).
        doneRepairButton.addActionListener(event -> repairCriticalPitfalls());
        doneRepairText.setForeground(ChangePreviewPanel.PROBLEM_FG);
        doneRepairRow.setOpaque(false);
        doneRepairRow.add(doneRepairText, BorderLayout.NORTH);
        doneRepairRow.add(UiUtils.row(doneRepairButton), BorderLayout.CENTER);
        doneRepairRow.setVisible(false);
        for (JComponent c : new JComponent[]{doneTitle, doneText, buttons, doneRepairRow}) c.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(doneTitle);
        panel.add(Box.createVerticalStrut(10));
        panel.add(doneText);
        panel.add(Box.createVerticalStrut(14));
        panel.add(buttons);
        panel.add(Box.createVerticalStrut(14));
        panel.add(doneRepairRow);
        panel.add(Box.createVerticalGlue());
        JPanel holder = new JPanel(new BorderLayout());
        holder.add(panel, BorderLayout.NORTH);
        return holder;
    }

    private void showResults(String card) {
        resultsCards.show(results, card);
    }

    private final JButton doneRepairButton = new JButton("Ask NeOn-GPT to fix the critical ones");
    private final JLabel doneRepairText = new JLabel();
    private final JPanel doneRepairRow = new JPanel(new BorderLayout(0, 6));

    /** Since 0.9.29: the Applied screen offers the OOPS! repair when NeOn-GPT can fix a critical pitfall. */
    private void refreshDoneRepair() {
        int n = oopsRepairable();
        doneRepairText.setText(n == 1 ? "⚠ OOPS! found 1 critical mistake in what you applied, which NeOn-GPT can fix:"
                : "⚠ OOPS! found " + n + " critical mistakes in what you applied, which NeOn-GPT can fix:");
        doneRepairButton.setText("Ask NeOn-GPT to fix the critical ones (" + n + ")");
        doneRepairButton.setToolTipText("One model call, about a minute. The fix comes back as changes to review; "
                + "nothing changes until you apply them.");
        doneRepairRow.setVisible(n > 0);
    }

    private void showDone(int rows) {
        OWLOntology ontology = context.activeOntologyOrNull();
        doneTitle.setText("✓ Applied " + rows + " change" + (rows == 1 ? "" : "s"));
        doneText.setText("Your ontology has changed" + (ontology == null ? "" : " (" + ontology.getClassesInSignature().size()
                + " classes now)") + ". Save it with File ▸ Save.\n\nNot what you wanted? Undo takes the changes out "
                + "again. For more changes, ask the chat on the right or generate again.");
        refreshDoneRepair();
        showResults("done");
    }

    /** Since 0.9.26 the view can rebuild the workspace for "Start over"; without it the button is hidden. */
    public void setStartOver(Runnable action) {
        startOver = action;
        startOverButton.setVisible(action != null);
        doneStartOver.setVisible(action != null);
    }

    private void confirmStartOver() {
        if (startOver == null) return;
        Object[] options = {"Start over", "Cancel"};
        // Since 0.9.31: the ontology is saved and a new, empty one opens, so the old one is not left
        // on screen; the message after says where it is.
        int choice = UiUtils.showOptionDialog(this,
                "Start over?\n\nYour ontology is saved first, then a new, empty ontology opens.\n"
                        + "Purpose & scope, the inputs, the draft and the chat are cleared.",
                "Start over", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
        if (choice != 0) return;
        context.log("start_over");
        context.llm().cancelCurrent();
        StartOverSaver.Result saved = null;
        if (context.modelManager() != null) {
            try {
                saved = StartOverSaver.saveAndOpenNew(context.modelManager());
            } catch (Exception e) {
                context.log("start_over_save_failed", "error", String.valueOf(e.getMessage()));
                UiUtils.showMessageDialog(this, "Your ontology could not be saved, so nothing was changed.\n\n"
                                + "Save it with File ▸ Save as…, then click Start over again.\n\n(" + e.getMessage() + ")",
                        "Start over", JOptionPane.WARNING_MESSAGE);
                return;
            }
            context.log("start_over_saved", "path", saved.savedTo == null ? "" : saved.savedTo.toString(),
                    "own_file", saved.ownFile);
        }
        // This workspace is replaced by a new one: the message belongs to the Protégé window.
        java.awt.Component owner = SwingUtilities.getWindowAncestor(this);
        startOver.run();
        if (saved != null) showStartOverSaved(owner, saved);
    }

    /** "Your previous ontology is saved in …" with Show in Finder. */
    private static void showStartOverSaved(java.awt.Component owner, StartOverSaver.Result saved) {
        if (saved.savedTo == null) {
            UiUtils.showMessageDialog(owner, "Your previous ontology was empty, so there was nothing to save.\n\n"
                    + "A new, empty ontology is open.", "Start over", JOptionPane.PLAIN_MESSAGE);
            return;
        }
        boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
        Object[] options = {mac ? "Show in Finder" : "Show the folder", "OK"};
        int answer = UiUtils.showOptionDialog(owner, "Your previous ontology is saved in:\n" + saved.savedTo
                        + "\n\nA new, empty ontology is open.", "Start over", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[1]);
        if (answer == 0) StartOverSaver.showInFolder(saved.savedTo);
    }

    /** Since 0.9.27: the graph in its own resizable window, following the review's draft and ticks. */
    private JDialog graphWindow;

    private void openGraphWindow() {
        if (graphWindow == null) {
            ProposalGraphPanel big = new ProposalGraphPanel();
            graphPanel.setMirror(big);
            Window owner = SwingUtilities.getWindowAncestor(this);
            graphWindow = new JDialog(owner, "Graph", JDialog.ModalityType.MODELESS);
            graphWindow.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            graphWindow.add(ProposalGraphPanel.withControls(big, null));
            graphWindow.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent event) {
                    graphPanel.setMirror(null);
                    graphWindow = null;
                }
            });
            graphWindow.setSize(1000, 700);
            graphWindow.setLocationRelativeTo(owner);
            graphWindow.setResizable(true);
            context.log("graph_window");
        }
        graphWindow.setVisible(true);
        graphWindow.toFront();
    }

    /** Since 0.9.26 the chat is always here, on every step (it was in a side panel that folded away). */
    private JPanel buildChatColumn() {
        JPanel column = new JPanel(new BorderLayout());
        column.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, UiUtils.HAIRLINE));
        JLabel heading = new JLabel("Chat with the Copilot");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        heading.setBorder(new EmptyBorder(8, 10, 4, 10));
        column.add(heading, BorderLayout.NORTH);
        column.add(chatPanel, BorderLayout.CENTER);
        column.setMinimumSize(new Dimension(240, 200));
        return column;
    }

    /**
     * Apply and Discard head the Change Preview page. Since 0.9.26 what still blocks Apply is
     * listed right under them (it was in a side panel).
     */
    private JPanel buildApplyActions() {
        applySelected.addActionListener(event -> applySelectedProposal());
        discard.addActionListener(event -> discardProposal());
        reasonerCheck.addActionListener(event -> {
            reasonerAuto = false;
            runReasonerCheck();
        });
        applyReason.setForeground(UiUtils.MUTED);
        applyReason.setFont(applyReason.getFont().deriveFont(applyReason.getFont().getSize2D() - 1f));
        applyChecklist.setForeground(UiUtils.WARN_FG);
        openVerification.addActionListener(event -> {
            if (resultTabs.indexOfComponent(checksPanel) >= 0) resultTabs.setSelectedComponent(checksPanel);
        });

        // Wraps: in a narrow work area "Discard all" goes under Apply instead of off-screen.
        JPanel buttons = UiUtils.row(applySelected, discard);

        JPanel blockers = new JPanel(new BorderLayout(8, 0));
        blockers.setOpaque(false);
        blockers.add(applyChecklist, BorderLayout.CENTER);
        JPanel open = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        open.setOpaque(false);
        open.add(openVerification);
        blockers.add(open, BorderLayout.SOUTH);

        // Since 0.9.28: "Skip OOPS!" sits right after the line that says OOPS! is checking.
        skipOops.setToolTipText("Stop the modeling mistakes check (OOPS!); you can apply without it");
        skipOops.setMargin(new java.awt.Insets(1, 8, 1, 8));
        skipOops.setFont(skipOops.getFont().deriveFont(skipOops.getFont().getSize2D() - 1f));
        skipOops.addActionListener(event -> oopsCheck.skip());
        skipOops.setVisible(false);
        JPanel reasonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        reasonRow.setOpaque(false);
        reasonRow.add(applyReason);
        reasonRow.add(skipOops);

        JPanel actions = new JPanel(new BorderLayout(0, 2));
        actions.setOpaque(false);
        actions.add(buttons, BorderLayout.NORTH);
        actions.add(reasonRow, BorderLayout.CENTER);
        actions.add(blockers, BorderLayout.SOUTH);
        refreshReviewSelection();
        return actions;
    }

    /** Apply is the review step's main action: filled like the Run button, a little more compact. */
    private void styleApply() {
        UiUtils.stylePrimary(applySelected, UiUtils.PRIMARY);
        applySelected.setBorder(new EmptyBorder(7, 14, 7, 14));
        applySelected.setFont(discard.getFont().deriveFont(Font.BOLD));
    }

    // ------------------------------------------------------------------ guided tour (v0.9.16)

    GuidedTour tour() {
        return tour;
    }

    /** The tutorial: the four steps, the review, the chat and the model. */
    private List<GuidedTour.Step> tourSteps() {
        List<GuidedTour.Step> steps = new ArrayList<>();
        steps.add(new GuidedTour.Step("Welcome to the Ontology Copilot",
                "The Copilot helps you draft or edit your ontology with an LLM assistant, using methods "
                        + "from peer-reviewed research. Nothing changes until you press Apply. Know it "
                        + "already? Press Skip.",
                null, null, GuidedTour.logo()));
        steps.add(new GuidedTour.Step("Four steps",
                // Since 0.9.32 (point 19): the chat is a quick start too.
                "1 Purpose & scope, 2 Inputs, 3 Generate, 4 Review & apply. Click a step to go there, "
                        + "or use Back and Next at the bottom. In a hurry? Skip the steps and ask the chat for a "
                        + "first draft.",
                () -> tourStep(0), GuidedTour.components(() -> stepper)));
        steps.add(new GuidedTour.Step("Step 1 · Purpose & scope",
                // Since 0.9.33: the ticks steer the recommendation.
                "Say what the ontology is for and tick what you already have, then click "
                        + "\"Recommend a method\".",
                () -> tourStep(0), GuidedTour.components(requirementsPanel::recommendButton)));
        steps.add(new GuidedTour.Step("Choose a method",
                "Pick a method, then click Approve method. For a fast start, set Ontology engineering methodology to "
                        + "\"None — quick first draft\": Direct NL→OWL drafts it in one call.",
                () -> tourStep(0), GuidedTour.components(requirementsPanel::methodChoice,
                        requirementsPanel::approveButton)));
        steps.add(new GuidedTour.Step("Step 2 · Inputs",
                "Click Add… to give the model what the ontology must cover: competency questions, "
                        + "user stories, documents. Each method asks only for what it uses.",
                () -> tourStep(1), GuidedTour.components(inputsPanel::addButton)));
        steps.add(new GuidedTour.Step("Step 3 · Generate",
                "Click the blue ▶ button: it runs the method you approved in step 1. The model returns a draft; "
                        + "your ontology does not change yet.",
                () -> tourStep(2), GuidedTour.components(analysisPanel::generateButton)));
        steps.add(new GuidedTour.Step("Step 4 · Review & apply",
                "Change Preview lists every proposed change. Untick what you don't want, then click "
                        + "\"Apply selected changes\". Edit ▸ Undo reverses it.",
                () -> {
                    tourStep(3);
                    resultTabs.setSelectedIndex(0);
                },
                GuidedTour.firstOf(GuidedTour.components(() -> applySelected),
                        GuidedTour.tab(() -> resultTabs, "Change Preview"))));
        steps.add(new GuidedTour.Step(QUALITY_TITLE,
                // Since 0.9.32 (points 17, 18): the check's full name.
                "Here the ontology draft quality check shows each check on one line (passed, found problems or "
                        + "couldn't run), with a fix button when there is one. Apply lists the same.",
                () -> {
                    tourStep(3);
                    if (checksPanel != null && resultTabs.indexOfComponent(checksPanel) >= 0) {
                        resultTabs.setSelectedComponent(checksPanel);
                    }
                },
                GuidedTour.tab(() -> resultTabs, QUALITY_TITLE)));
        steps.add(new GuidedTour.Step("Run report",
                "After a run, the Run report tab shows what was sent to the model and what came "
                        + "back. The tab appears once a method has run.",
                () -> {
                    tourStep(3);
                    // Selected, so it is not hidden behind the tab strip's scroll arrow.
                    int run = resultTabs.indexOfTab("Run report");
                    if (run >= 0) resultTabs.setSelectedIndex(run);
                },
                GuidedTour.tab(() -> resultTabs, "Run report")));
        steps.add(new GuidedTour.Step("Chat",
                // Since 0.9.32 (points 2, 4, 6): Enter sends, the help link, no "Review first".
                "Ask or tell the Copilot here, on any step; press Enter to send. Not sure what? Click \""
                        + ChatPanel.HELP_LINK + "\" below the box. Changes wait for Apply.",
                () -> tourStep(2),
                GuidedTour.components(chatPanel::inputArea, chatPanel::sendButton)));
        steps.add(new GuidedTour.Step("Model & Settings",
                // Since 0.9.30: what to do here, first. Since 0.9.32 Next opens it and the tour goes on inside.
                "Set up your model here before anything else. Next opens Model & Settings and shows what is inside. "
                        + "Tutorial, next to it, shows this guide again.",
                null, GuidedTour.components(this::visibleSettingsButton)));
        return steps;
    }

    /** Since 0.9.32: the tour's cards inside Model & Settings. */
    private List<GuidedTour.Step> settingsTourSteps() {
        List<GuidedTour.Step> steps = new ArrayList<>();
        // Model and key are two cards: one spotlight over both was so tall that the card covered the key field.
        steps.add(new GuidedTour.Step("Your AI model",
                "Choose a provider and a model. The default, GPT-5.6 Luna, runs through OpenRouter. "
                        + "\"Detect available models\" lists what your key can use.",
                null, GuidedTour.components(settingsPanel::providerField, settingsPanel::modelField)));
        steps.add(new GuidedTour.Step("Your API key",
                "Paste your key here (for the default model, an OpenRouter key) and save it. Test connection "
                        + "checks that the model answers.",
                null, GuidedTour.components(settingsPanel::keyField, settingsPanel::testButton)));
        steps.add(new GuidedTour.Step("Ontology draft quality check",
                "These checks look at each draft before you apply it. Install adds the file check; OOPS! sends the "
                        + "draft to oops.linkeddata.es. Turn them on or off here.",
                null, GuidedTour.components(settingsPanel::qualityHeading, settingsPanel::oopsBox)));
        steps.add(new GuidedTour.Step("Privacy",
                "Tick \"Show me what is sent…\" to see each request before it goes to the model. The activity log "
                        + "stays on this computer, for research you may share.",
                null, GuidedTour.components(settingsPanel::privacyHeading, settingsPanel::activityBox)));
        return steps;
    }

    /** Since 0.9.32: the tour's last card's Next: open Model & Settings and go on there. */
    private void continueTourInSettings() {
        context.openSettings();
        SwingUtilities.invokeLater(() -> {
            if (settingsDialog != null && settingsDialog.isShowing() && !settingsTour.isActive()) {
                settingsTour.start();
            }
        });
    }

    private void tourStep(int index) {
        goToStep(index);
    }

    /** Since 0.9.24: true while the tour puts the user back, so that is not logged as their own action. */
    private boolean restoringAfterTour;

    private void rememberBeforeTour() {
        // Since 0.9.30: the set-up bar waits until the tour ends (it would move what the tour points at).
        if (setupBar.isVisible()) {
            setupBar.setVisible(false);
            revalidate();
        }
        tourReturnStep = workflow.getSelectedIndex();
        tourReturnTab = resultTabs.getSelectedIndex();
    }

    /** Back on the step and result tab the user was on. */
    private void restoreAfterTour() {
        tourStep(tourReturnStep);
        if (tourReturnTab >= 0 && tourReturnTab < resultTabs.getTabCount()
                && resultTabs.isEnabledAt(tourReturnTab)) {
            restoringAfterTour = true;
            try {
                resultTabs.setSelectedIndex(tourReturnTab);
            } finally {
                restoringAfterTour = false;
            }
        }
    }

    /** An ontology with something in it: until then the chat has little to work on. */
    private boolean ontologyHasContent() {
        OWLOntology ontology = context.activeOntologyOrNull();
        return ontology != null && ontology.getAxiomCount() > 0;
    }

    /** The Verification tab, its checks and its Apply gate belong to NeOn-GPT proposals. */
    private void showVerificationTab(boolean visible) {
        // Since 0.9.28 one "Checks" tab: the file, OWL rules and reasoner for NeOn-GPT and RIGOR-Lite, OOPS! for
        // NeOn-GPT and Ontogenia. The Verification panel stays the engine, without a tab of its own.
        boolean checks = visible || OopsCheck.appliesTo(activeProposal);
        int index = resultTabs.indexOfComponent(checksPanel);
        if (checks && index < 0) {
            resultTabs.addTab(QUALITY_TITLE, checksPanel);
            resultTabs.setToolTipTextAt(resultTabs.indexOfComponent(checksPanel),
                    "What the quality check found; it runs by itself");
        } else if (!checks && index >= 0) {
            resultTabs.remove(index);
        }
        showRunReportTab(visible || (activeProposal != null
                && Methodology.DIRECT_NL_OWL.name().equals(activeProposal.method())));
    }

    /** The Run report tab: NeOn-GPT and RIGOR-Lite (with Verification) and Direct NL→OWL. */
    private void showRunReportTab(boolean visible) {
        int run = resultTabs.indexOfComponent(neonRunPanel);
        if (visible && run < 0) {
            resultTabs.addTab("Run report", neonRunPanel);
            resultTabs.setToolTipTextAt(resultTabs.indexOfComponent(neonRunPanel),
                    "NeOn-GPT: stages, checks and repairs. RIGOR-Lite: each table's mapping, context and Judge verdicts. "
                            + "Direct NL→OWL: what the one prompt sent and what came back");
        } else if (!visible && run >= 0) {
            resultTabs.remove(run);
        }
    }

    private Component buildStatusBar() {
        status.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiUtils.HAIRLINE),
                new EmptyBorder(4, 10, 5, 10)));
        status.setForeground(UiUtils.MUTED);
        return status;
    }

    private void refreshMethodWorkflow() {
        String approved = context.project().approvedMethod();
        Methodology method = Methodology.findByName(approved);

        updatingWorkflow = true;
        try {
            workflow.removeAllItems();
            if (method != null && method.executable() && method.workflowSteps().size() == STEP_NAMES.length) {
                // The method's own wording is each step's tooltip; the names stay the same.
                for (String step : method.workflowSteps()) {
                    workflow.addItem(step);
                }
            } else {
                workflow.addItem(STEP_BRIEF);
                workflow.addItem(STEP_INPUTS);
                workflow.addItem(STEP_ANALYSIS);
                workflow.addItem(STEP_REVIEW);
            }
            if (workflow.getItemCount() > 0) {
                workflow.setSelectedIndex(0);
            }
        } finally {
            updatingWorkflow = false;
        }
        if (analysisPanel != null) {
            analysisPanel.refreshFromModel();
        }
        showWorkflowStep();
    }

    /** Since 0.9.26 steps are routed by position (0 brief, 1 inputs, 2 generate, 3 review), not by label. */
    private void showWorkflowStep() {
        commitEditors();
        int index = workflow.getSelectedIndex();
        Object selected = workflow.getSelectedItem();
        String value = selected == null ? "" : String.valueOf(selected);
        context.log("step", "step", value);
        // A status message belongs to the step it was written on.
        setStatus(" ");
        if (index == 1) {
            inputsPanel.syncListFromProject();
            // Since 0.9.31: step 2 offers only what the approved method reads.
            inputsPanel.setMethod(context.project().approvedMethod());
            boolean neon = Methodology.NEON_GPT.name().equals(context.project().approvedMethod());
            inputsPanel.setNeonMode(neon);
            inputsPanel.setOptionalInputs(inputsOptional());
            inputsPanel.setOntogeniaMode(
                    Methodology.ONTOGENIA.name().equals(context.project().approvedMethod()));
            if (neon) {
                inputsPanel.showNeonSetup();
            }
            workCards.show(workArea, CARD_INPUTS);
        } else if (index == 2) {
            analysisPanel.refreshFromModel();
            workCards.show(workArea, CARD_ANALYSIS);
        } else if (index == 3) {
            resultTabs.setSelectedIndex(0);
            workCards.show(workArea, CARD_RESULTS);
        } else {
            workCards.show(workArea, CARD_BRIEF);
        }
        refreshReviewSelection();
        refreshContextLine();
        refreshNav();
        refreshStepper();
    }

    private void inputsChanged() {
        refreshNav();
        if (patternSuggestions != null) {
            patternSuggestions.inputsChanged();
        }
    }

    /**
     * Back / Next under the page. Next is on when the next step can do something; when it is
     * off, the reason is written beside it in a few words.
     */
    private void refreshNav() {
        int index = workflow.getSelectedIndex();
        int count = workflow.getItemCount();
        Methodology method = Methodology.findByName(context.project().approvedMethod());
        boolean approved = method != null && method.executable();
        backButton.setVisible(index > 0);
        backButton.setText(index > 0 && index - 1 < STEP_NAMES.length ? "◂ Back: " + stepName(index - 1) : "◂ Back");
        boolean hasNext = index >= 0 && index < count - 1;
        nextButton.setVisible(hasNext);
        String hint = " ";
        boolean ready = hasNext;
        // Since 0.9.33: Next is not greyed out any more. Clicking it with something missing marks
        // that in red (tryStep); the red words beside Next stay until it is filled.
        // The gap stays red while it is there, checked from the step the user tried to leave (a missing domain is
        // shown on step 1 although it stopped step 2).
        Missing still = shownMissing == null ? null : missingAt(shownFrom);
        if (still != null && still.words.equals(shownMissing.words)) {
            hint = shownMissing.words;
        } else {
            if (shownMissing != null) {
                shownMissing = null;
                MissingMark.clearAll();
            }
            if (index == 1 && missingAt(1) == null) {
                // Since 0.9.33: what was ticked in step 1 but not added yet (optional, so only a note).
                String notAdded = tickedNotAdded(method);
                if (!notAdded.isEmpty()) hint = "Not added yet: " + notAdded + " (ticked in step 1).";
            }
        }
        navHint.setForeground(shownMissing != null ? UiUtils.STOP : UiUtils.MUTED);
        if (hasNext) nextButton.setText("Next: " + stepName(index + 1) + " ▸");
        nextButton.setEnabled(ready);
        navHint.setText(hint);
        // Since 0.9.29 the step row says "Inputs (optional)" as soon as such a method is approved.
        refreshStepper();
    }

    /** Since 0.9.33: kinds ticked in step 1 that the approved method reads but that aren't in step 2 yet. */
    String tickedNotAdded(Methodology method) {
        if (method == null) return "";
        List<String> names = new ArrayList<>();
        for (com.example.protege.copilot.model.InputType kind
                : com.example.protege.copilot.analysis.MethodRecommender.reads(method)) {
            if (!context.project().requirements().has(kind)) continue;
            boolean added = false;
            for (com.example.protege.copilot.model.InputArtifact input : context.project().inputsOfType(kind)) {
                added |= input.hasContent() || !input.sourcePath().trim().isEmpty();
            }
            if (!added) names.add(com.example.protege.copilot.analysis.MethodRecommender.plainName(kind));
        }
        return String.join(", ", names);
    }

    /** Since 0.9.33: what stops the user leaving a step: where to go, what to mark red, and a few red words. */
    static final class Missing {
        final int step;
        final String words;
        final List<javax.swing.JComponent> where;

        Missing(int step, String words, javax.swing.JComponent... where) {
            this.step = step;
            this.words = words;
            this.where = new ArrayList<>();
            for (javax.swing.JComponent component : where) if (component != null) this.where.add(component);
        }
    }

    /** The gap shown in red right now, or null, and the step the user tried to leave. */
    private Missing shownMissing;
    private int shownFrom = -1;

    /** What stops the user going on from step {@code index} (0-3), or null. */
    Missing missingAt(int index) {
        Methodology method = Methodology.findByName(context.project().approvedMethod());
        boolean approved = method != null && method.executable();
        if (index == 0) {
            return approved ? null : new Missing(0, "Method not approved", requirementsPanel.methodChoice(),
                    requirementsPanel.approveButton());
        }
        if (index == 1) {
            if (!approved) return missingAt(0);
            boolean direct = Methodology.DIRECT_NL_OWL.name().equals(method.name());
            String described = (context.project().requirements().description() + context.project().requirements().domain()
                    + context.project().requirements().intendedPurpose()).trim();
            if (!neonMissing(method).isEmpty() || (direct && described.isEmpty())) {
                return new Missing(0, "Domain missing", requirementsPanel.domainField());
            }
            String rigor = rigorMissing(method);
            if (!rigor.isEmpty()) {
                return rigor.startsWith("a relational schema that reads")
                        ? new Missing(1, "Schema can't be read", inputsPanel.inputList())
                        : new Missing(1, "Schema missing", inputsPanel.addButton());
            }
            String ontogenia = ontogeniaMissing(method);
            if (!ontogenia.isEmpty()) {
                boolean cq = ontogenia.contains("competency question");
                boolean pattern = ontogenia.contains("design pattern");
                javax.swing.JComponent patternPlace = patternSuggestions == null ? null
                        : patternSuggestions.hasTickedNotAdded() ? patternSuggestions.addTickedButton() : patternSuggestions;
                String patternWords = patternSuggestions != null && patternSuggestions.hasTickedNotAdded()
                        ? "Click Add ticked" : "No pattern added yet";
                if (cq && pattern) return new Missing(1, "No CQ or pattern yet", inputsPanel.addButton(), patternPlace);
                if (cq) return new Missing(1, "No CQ yet", inputsPanel.addButton());
                return new Missing(1, patternWords, patternPlace);
            }
            return null;
        }
        if (index == 2) {
            if (!approved) return missingAt(0);
            Missing inputs = missingAt(1);
            if (inputs != null) return inputs;
            return activeProposal == null ? new Missing(2, "Run first", analysisPanel.generateButton()) : null;
        }
        return null;
    }

    /**
     * Since 0.9.33: Next, or a step in the step row. Going back is always possible; going on stops at the first step
     * with a gap, which is marked in red (as a login form marks a missing password).
     */
    void tryStep(int target) {
        commitEditors();
        int current = workflow.getSelectedIndex();
        if (target <= current) {
            goToStep(target);
            return;
        }
        for (int step = Math.max(0, current); step < target; step++) {
            Missing missing = missingAt(step);
            if (missing != null) {
                showMissing(missing, step);
                return;
            }
        }
        goToStep(target);
    }

    /** ▶ Run: false when step 1 or 2 still has a gap (shown in red). */
    private boolean readyToRun() {
        commitEditors();
        Missing missing = missingAt(1);
        if (missing == null) return true;
        showMissing(missing, 1);
        return false;
    }

    private void showMissing(Missing missing, int from) {
        MissingMark.clearAll();
        shownMissing = missing;
        shownFrom = from;
        if (workflow.getSelectedIndex() != missing.step) goToStep(missing.step);
        context.log("next_blocked", "step", missing.step + 1, "missing", missing.words);
        refreshNav();
        for (javax.swing.JComponent component : missing.where) MissingMark.show(component);
        SwingUtilities.invokeLater(() -> {
            for (javax.swing.JComponent component : missing.where) {
                component.scrollRectToVisible(new java.awt.Rectangle(0, 0, component.getWidth(), component.getHeight()));
            }
            if (!missing.where.isEmpty() && missing.where.get(0) instanceof javax.swing.text.JTextComponent) {
                missing.where.get(0).requestFocusInWindow();
            }
        });
    }

    /** For RIGOR-Lite, what step 3 still needs: a relational schema that reads. */
    private String rigorMissing(Methodology method) {
        if (method == null || !Methodology.RIGOR.name().equals(method.name())) return "";
        for (com.example.protege.copilot.model.InputArtifact input
                : context.project().inputsOfType(com.example.protege.copilot.model.InputType.DB_SCHEMA)) {
            if (!input.hasContent()) continue;
            try {
                com.example.protege.copilot.analysis.RigorSchema.parse(input.content());
                return "";
            } catch (IllegalArgumentException e) {
                return "a relational schema that reads (" + e.getMessage() + ")";
            }
        }
        return "a relational schema (RIGOR JSON or SQL DDL)";
    }

    /** For NeOn-GPT, what step 3 still needs: a domain description, and reuse material if required. */
    private String neonMissing(Methodology method) {
        if (method == null || !Methodology.NEON_GPT.name().equals(method.name())) {
            return "";
        }
        CopilotProject project = context.project();
        String described = (project.requirements().description() + project.requirements().domain()
                + project.requirements().intendedPurpose()).trim();
        if (described.isEmpty()) {
            return "a domain in Purpose & scope";
        }
        return "";
    }

    /** For Ontogenia, what step 3 still needs from step 2: at least one CQ and one pattern. */
    private String ontogeniaMissing(Methodology method) {
        if (method == null || !Methodology.ONTOGENIA.name().equals(method.name())) {
            return "";
        }
        CopilotProject project = context.project();
        project.syncCompetencyQuestionsFromInputs();
        boolean cq = !project.competencyQuestions().isEmpty();
        boolean pattern = false;
        for (com.example.protege.copilot.model.InputArtifact input
                : project.inputsOfType(com.example.protege.copilot.model.InputType.DESIGN_PATTERNS)) {
            pattern |= !input.content().trim().isEmpty() || !input.sourcePath().trim().isEmpty();
        }
        return cq && pattern ? "" : !cq && !pattern ? "a competency question and a design pattern"
                : !cq ? "a competency question" : "a design pattern";
    }

    private void commitEditors() {
        requirementsPanel.commit();
        inputsPanel.commitCurrent();
        settingsPanel.commit();
    }

    /** NeOn-GPT generated CQs are output, never a required input. */
    private void showGeneratedCqs(String generated) {
        boolean available = generated != null && !generated.trim().isEmpty();
        generatedCqsArea.setText(available ? generated : "No NeOn-GPT CQs generated for this proposal.");
        generatedCqsArea.setCaretPosition(0);
        generatedCqsAvailable = available;
        int tab = resultTabs.indexOfComponent(generatedCqsScroll);
        if (available && tab < 0) {
            int afterGraph = resultTabs.indexOfComponent(graphTab) + 1;
            resultTabs.insertTab(CQS_TITLE, null, generatedCqsScroll,
                    // Since 0.9.30: the tab shows the user's edits from the review window too.
                    "The competency questions (CQs) your ontology should answer: written by NeOn-GPT, including "
                            + "your edits from the review window",
                    afterGraph > 0 ? afterGraph : Math.min(2, resultTabs.getTabCount()));
        } else if (!available && tab >= 0) {
            resultTabs.remove(tab);
        }
        if (verificationApplies()) verificationPanel.setProposal(activeProposal,
                available ? generated : "", generatedTurtleContext.active());
    }

    /**
     * Since 0.9.26: a chat edit no longer silently throws away a generated draft that is not
     * applied yet. A draft from an earlier chat edit is replaced without asking, as before.
     */
    boolean mayReplaceDraft(ChangeProposal incoming) {
        if (activeProposal == null || proposalApplied || incoming == activeProposal) return true;
        if (CHAT_EDIT_METHOD.equals(activeProposal.method())) return true;
        String method = activeProposal.method().isEmpty() ? "generated" : activeProposal.method();
        Object[] options = {"Replace the draft", "Keep the draft"};
        int choice = UiUtils.showOptionDialog(this,
                "Your " + method + " draft (" + activeProposal.changes().size() + " changes) is not applied yet.\n"
                        + "This chat edit would replace it.",
                "Replace the draft?", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, options, options[1]);
        boolean replace = choice == 0;
        context.log("chat_replace_draft", "replaced", replace, "method", activeProposal.method());
        return replace;
    }

    /** The method a chat edit's proposal carries (see DirectEditProposalBuilder). */
    private static final String CHAT_EDIT_METHOD = "Direct edit";

    /** Receives a proposal from any existing v3 analysis/generation path. */
    private void showProposal(ChangeProposal proposal) {
        showProposal(proposal, false);
    }

    /** Correction proposals retain the original generated Turtle for independent RDFLib checking. */
    private void showProposal(ChangeProposal proposal, boolean correctionOfActiveProposal) {
        String turtleToCheck = correctionOfActiveProposal
                ? generatedTurtleContext.retainForCorrection()
                : generatedTurtleContext.activateNewProposal();
        if (proposal != null && !Methodology.NEON_GPT.name().equals(proposal.method())) {
            showGeneratedCqs("");
        }
        detachOntologyListener();
        if (!repairTransition) {
            // A new draft (not the repair's): the earlier first draft and its repair are gone.
            if (repairing) stopRepairQuietly();
            firstDraftProposal = null;
            firstDraftTurtle = "";
            repairNote = "";
            repairShown = false;
            draftFixNote = "";
        }
        activeProposal = proposal;
        attachOntologyListener(proposal);
        boolean verified = verificationApplies();
        showDraftTabs(true);
        showVerificationTab(verified);
        verificationPanel.setProposal(verified ? proposal : null,
                verified && generatedCqsAvailable ? generatedCqsArea.getText() : "", turtleToCheck);
        proposalApplied = false;
        reasonerRunning = false;
        reasonerResult = null;
        reasonerStamp = null;
        reasonerReviewStale = false;
        proposalSelectionRevision = 0;
        autoReasonerRevision = -1;
        showResults("tabs");
        changePreviewPanel.setProposal(proposal);
        graphPanel.setProposal(proposal);
        explanationPanel.setProposal(proposal);
        // Since 0.9.28: OOPS! for NeOn-GPT and Ontogenia drafts (asked once, the first time), in the Checks tab.
        oopsCheck.request(proposal);
        refreshReviewSelection();
        goToStep(3);
        refreshNav();
        resultTabs.setSelectedIndex(0);
        askOopsOnce(proposal);
        context.log("proposal", "title", proposal.title(), "method", proposal.method(),
                "model", proposal.model(), "changes", proposal.changes().size());
        context.reportStatus("Proposal ready — review " + proposal.changes().size()
                + " change(s) before applying anything to Protégé.");
    }

    private void onProposalSelectionChanged() {
        if (activeProposal != null) {
            context.log("selection", "selected", activeProposal.selectedRowCount(),
                    "of", activeProposal.changes().size());
        }
        proposalSelectionRevision++;
        reasonerResult = null;
        reasonerStamp = null;
        reasonerReviewStale = true;
        verificationPanel.selectionChanged();
        if (!proposalApplied) oopsCheck.request(activeProposal);
        graphPanel.refresh();
        refreshReviewSelection();
    }

    private void refreshReviewSelection() {
        applyReasonIsOops = false;
        skipOops.setVisible(false);
        if (activeProposal != null && reasonerStamp != null
                && !reasonerStamp.isCurrent(activeProposal, proposalSelectionRevision)) {
            reasonerResult = null;
            reasonerStamp = null;
            reasonerReviewStale = true;
        }
        if (activeProposal == null) {
            reviewSummary.setText("No proposal ready");
            validationSummary.setText("Draft validation: not evaluated");
            validationSummary.setForeground(UiUtils.MUTED);
            reasonerSummary.setText("Reasoner check: not run yet");
            reasonerSummary.setForeground(UiUtils.MUTED);
            reasonerCheck.setEnabled(false);
            verificationPanel.setReasonerResult(null, false, false);
            verificationPanel.setReasonerStatus(reasonerSummary.getText());
            applySelected.setText("Apply selected changes");
            applySelected.setEnabled(false);
            applyReason.setText(" ");
            applyReason.setToolTipText(null);
            reasonerSummary.setVisible(false);
            openVerification.setVisible(false);
            applyChecklist.setText("No proposal yet: generate one in step 3.");
            applyChecklist.setVisible(false);
            discard.setText("Discard all");
            discard.setEnabled(false);
            formalSyntaxArea.setText("No proposal selected yet.");
            graphPanel.setProposal(null);
            // Since 0.9.28: no empty tabs; the graph shows the open ontology instead of "No proposal yet".
            graphPanel.setOntology(context.activeOntologyOrNull());
            showDraftTabs(false);
            styleApply();
            return;
        }

        int selectedRows = activeProposal.selectedRowCount();
        int totalRows = activeProposal.changes().size();
        int owlChanges = activeProposal.selectedOwlChangeCount();
        boolean gated = verificationApplies();
        reasonerSummary.setVisible(gated);
        openVerification.setVisible(gated);
        reviewSummary.setText(selectedRows + " of " + totalRows + " selected");

        if (activeProposal.hasBlockingIssues()) {
            validationSummary.setText("Draft validation: BLOCKED — "
                    + activeProposal.blockingIssues().get(0));
            validationSummary.setForeground(new Color(150, 35, 35));
        } else if (activeProposal.hasValidationWarnings()) {
            validationSummary.setText("Draft validation: warning(s) — review before applying");
            validationSummary.setForeground(UiUtils.WARN_FG);
        } else {
            validationSummary.setText("Draft validation: passed basic structural checks");
            validationSummary.setForeground(new Color(35, 110, 55));
        }

        if (reasonerRunning) {
            reasonerSummary.setText("Reasoner check: running on the selected proposal…");
            reasonerSummary.setForeground(UiUtils.MUTED);
        } else if (reasonerReviewStale) {
            reasonerSummary.setText(proposalApplied
                    ? "Post-Apply reasoner: earlier result expired when changes were applied. Run a new check for current ontology."
                    : "Reasoner: previous result is outdated; rerun before Apply.");
            reasonerSummary.setForeground(proposalApplied ? UiUtils.MUTED : new Color(150, 35, 35));
        } else if (reasonerResult == null) {
            reasonerSummary.setText("Reasoner check: not run yet");
            reasonerSummary.setForeground(UiUtils.MUTED);
        } else {
            reasonerSummary.setText(reasonerResult.message());
            if (reasonerResult.status() == ProposalReasonerValidator.Status.CONSISTENT) {
                reasonerSummary.setForeground(new Color(35, 110, 55));
            } else if (reasonerResult.status() == ProposalReasonerValidator.Status.INCONSISTENT
                    || reasonerResult.status() == ProposalReasonerValidator.Status.UNSATISFIABLE) {
                reasonerSummary.setForeground(new Color(150, 35, 35));
            } else {
                reasonerSummary.setForeground(UiUtils.MUTED);
            }
        }

        if (proposalApplied) {
            validationSummary.setText("Applied through Protégé · use normal Undo to reverse it");
            validationSummary.setForeground(UiUtils.MUTED);
            applySelected.setText("Applied");
            applySelected.setEnabled(false);
            applyReason.setText("Applied · Edit ▸ Undo reverses it");
            applyReason.setToolTipText(null);
            applyChecklist.setText("Applied. See the new entities in Protégé's Entities tab; "
                    + "Edit ▸ Undo reverses it.");
            discard.setText("Clear review");
            discard.setEnabled(true);
            reasonerCheck.setEnabled(context.modelManager() != null && !reasonerRunning);
        } else if (gated) {
            // Since 0.9.26: the checks run by themselves (HermiT when Protégé has no reasoner
            // selected); Apply waits for them, then lists what they found once instead of blocking.
            // Since 0.9.27 a draft problem (e.g. a property used as both object and data property) no
            // longer blocks Apply, as for the other methods: it heads Apply's list, and the reasoner is
            // skipped for such a draft.
            // Since 0.9.28 the reasoner also checks a draft with a property used both ways, without that property's rows.
            boolean reasonerDone = !reasonerRunning && !reasonerReviewStale
                    && (reasonerResult != null || autoReasonerRevision == proposalSelectionRevision);
            boolean localDone = verificationPanel.readyForInformedOverride() && reasonerDone;
            // Since 0.9.28 Apply also waits for OOPS! (Skip OOPS! stops it; after 5 minutes it gives up).
            boolean checksFinished = localDone && !oopsPending() && !repairing;
            boolean allowed = VerificationApplyPolicy.canApplyAfterChecks(context.modelManager() != null,
                    proposalApplied, false, checksFinished, owlChanges);
            List<String> warnings = allowed ? applyWarnings() : java.util.Collections.emptyList();
            applySelected.setText(!warnings.isEmpty()
                    ? "Apply with warnings (" + selectedRows + ")"
                    : "Apply selected changes (" + selectedRows + ")");
            applySelected.setEnabled(allowed);
            String reason;
            if (context.modelManager() == null) reason = "Open an ontology in Protégé to apply.";
            else if (owlChanges == 0) reason = "Tick at least one change to apply.";
            else if (!localDone) reason = checkingText();
            else if (repairing) reason = repairLine();
            else if (!checksFinished) {
                reason = oopsCheck.runningLine();
                applyReasonIsOops = true;
            }
            else if (warnings.isEmpty()) reason = "All checks passed · Protégé's Undo reverses it";
            else reason = warnings.size() == 1 ? "1 warning: you see it before anything changes"
                    : warnings.size() + " warnings: you see them before anything changes";
            applyReason.setText(reason);
            applyReason.setToolTipText(null);
            applyChecklist.setText("");
            discard.setText("Discard all");
            discard.setEnabled(true);
            reasonerCheck.setEnabled(selectedRows > 0 && context.modelManager() != null && !reasonerRunning);
        } else {
            // No verification step outside NeOn-GPT: Apply needs only something to apply.
            boolean allowed = VerificationApplyPolicy.canApplyUnverified(
                    context.modelManager() != null, proposalApplied, owlChanges) && !oopsPending();
            boolean draftIssues = activeProposal.hasBlockingIssues()
                    || activeProposal.hasValidationWarnings() || !oopsApplyLines().isEmpty();
            applyReasonIsOops = context.modelManager() != null && owlChanges > 0 && oopsPending();
            applySelected.setText("Apply selected changes (" + selectedRows + ")");
            applySelected.setEnabled(allowed);
            String reason = context.modelManager() == null ? "Open an ontology in Protégé to apply."
                    : owlChanges == 0 ? "Tick at least one change to apply."
                    : applyReasonIsOops ? oopsCheck.runningLine()
                    : draftIssues ? "Draft warnings are listed before anything changes."
                    : "Protégé's Undo reverses it";
            applyChecklist.setText(allowed ? "Ready to apply. Protégé's Undo reverses it." : reason);
            applyReason.setText(reason);
            applyReason.setToolTipText(null);
            discard.setText("Discard all");
            discard.setEnabled(true);
        }

        // Since 0.9.26 the reason is the one line under Apply; the old checklist is not shown.
        applyChecklist.setVisible(false);
        skipOops.setVisible(applyReasonIsOops && !proposalApplied);
        styleApply();
        verificationPanel.setReasonerResult(reasonerResult, reasonerRunning, reasonerReviewStale);
        verificationPanel.setReasonerStatus(reasonerSummary.getText());
        String syntax = activeProposal.selectedFormalSyntax();
        if (syntax.isEmpty()) {
            syntax = "No selected change has a formal rendering.";
        }
        formalSyntaxArea.setText(syntax + "\n\n# Low-level OWLAPI operations selected: " + owlChanges);
        formalSyntaxArea.setCaretPosition(0);
        graphPanel.refresh();
        scheduleAutoReasoner();
        updateChecksTab();
    }

    /** Since 0.9.26 the reasoner check starts by itself, shortly after the draft or the ticks change. */
    private final javax.swing.Timer autoReasoner = new javax.swing.Timer(500, event -> runReasonerAutomatically());
    /** The selection revision the automatic check last ran for, so a failed check is not retried in a loop. */
    private int autoReasonerRevision = -1;
    /** The running check was started by the plugin, so its result goes under Apply, not into the status line. */
    private boolean reasonerAuto;

    private boolean needsAutoReasoner() {
        return activeProposal != null && verificationApplies() && !proposalApplied && !reasonerRunning
                && context.modelManager() != null
                && activeProposal.selectedOwlChangeCount() > 0
                && (reasonerResult == null || reasonerReviewStale)
                && autoReasonerRevision != proposalSelectionRevision;
    }

    private void scheduleAutoReasoner() {
        autoReasoner.setRepeats(false);
        if (needsAutoReasoner() && !autoReasoner.isRunning()) autoReasoner.restart();
    }

    private void runReasonerAutomatically() {
        if (!needsAutoReasoner()) return;
        autoReasonerRevision = proposalSelectionRevision;
        context.log("reasoner_auto");
        reasonerAuto = true;
        runReasonerCheck();
    }

    /** What Apply lists before it changes anything (NeOn-GPT / RIGOR-Lite), in plain words. */
    private List<String> applyWarnings() {
        List<String> out = new ArrayList<>();
        for (String problem : DraftFixes.plainProblems(activeProposal)) out.add("Problem: " + problem);
        // Since 0.9.26 identical findings are one line: "… (3 times)".
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        java.util.Set<String> broken = brokenPropertyIris();
        for (VerificationFinding f : verificationPanel.warnings()) {
            // Since 0.9.28 the OWL 2 DL findings about a property used both ways repeat the "Problem:" line above.
            boolean repeat = false;
            for (String iri : broken) if (f.detail().contains(iri)) repeat = true;
            if (repeat) continue;
            boolean rdflib = "RDFLib".equals(f.category()) && !f.blocksApproval();
            // Since 0.9.29 in the Quality check's words: "OWL rules", no checker codes such as "(UseOfUndeclaredClass)".
            String category = "OWL 2 DL profile".equals(f.category()) ? "OWL rules" : f.category();
            String text = rdflib
                    ? "File check: couldn't run (RDFLib isn't installed), so the draft's file wasn't checked for small "
                      + "typos"
                    : category + ": " + ChecksPanel.withoutCode(f.title()) + (f.blocksApproval() ? "" : " (skipped)");
            counts.merge(text, 1, Integer::sum);
        }
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            out.add(e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + " times)" : ""));
        }
        String without = reasonerLeftOut.isEmpty() ? "" : " (checked without the rows about " + reasonerLeftOut + ")";
        if (reasonerResult == null) {
            out.add("Reasoner: the check failed (skipped)");
        } else {
            switch (reasonerResult.status()) {
                case CONSISTENT:
                    break;
                case INCONSISTENT:
                    out.add("Reasoner: the draft contradicts itself" + without);
                    break;
                case UNSATISFIABLE: {
                    List<String> names = new ArrayList<>();
                    for (Object cls : reasonerResult.unsatisfiableClasses()) {
                        if (names.size() < 3) {
                            names.add(com.example.protege.copilot.verification.DetachedReasonerVerifier.shortName(String.valueOf(cls)));
                        }
                    }
                    int n = reasonerResult.unsatisfiableClassCount();
                    out.add("Reasoner: " + (n == 1 ? "1 class can" : n + " classes can") + " never have members"
                            + (names.isEmpty() ? "" : ": " + String.join(", ", names) + (n > names.size() ? ", …" : ""))
                            + without);
                    break;
                }
                case UNAVAILABLE:
                    out.add("Reasoner: no reasoner is installed (skipped)");
                    break;
                default:
                    out.add("Reasoner: the check failed (skipped)");
            }
        }
        out.addAll(oopsApplyLines());
        return out;
    }

    // ------------------------------------------------------------------ OOPS! (since 0.9.28)

    /** OOPS! is still checking the draft under review, so Apply waits (Skip OOPS! stops it). */
    private boolean oopsPending() {
        return activeProposal != null && !proposalApplied && OopsCheck.appliesTo(activeProposal)
                && oopsCheck.proposal() == activeProposal && oopsCheck.running();
    }

    /** What OOPS! adds to Apply's list for the draft under review. */
    private List<String> oopsApplyLines() {
        if (activeProposal == null || oopsCheck.proposal() != activeProposal) return java.util.Collections.emptyList();
        return oopsCheck.applyLines();
    }

    /** The check changed (or a second passed while it runs). */
    private void oopsChanged() {
        if (oopsPanel == null) return;
        updateChecksTab();
        OopsCheck.State now = oopsCheck.state();
        if (now != lastOopsState) {
            lastOopsState = now;
            if (activeProposal != null) refreshReviewSelection();
        } else if (applyReasonIsOops && oopsCheck.running()) {
            applyReason.setText(oopsCheck.runningLine());
        }
    }

    /**
     * Since 0.9.28: the tabs that only make sense for a draft (Generated CQs, Explanation, Manchester syntax; Checks
     * and Run report come and go with the method) leave when there is no draft, so step 4 is Change Preview's one page
     * and the Graph of the ontology, not a row of empty tabs.
     */
    private void showDraftTabs(boolean draft) {
        if (graphTab == null || formalSyntaxScroll == null) return;
        if (draft) {
            // Since 0.9.29 Change Explanation comes right after Change Preview; Manchester syntax after the Graph
            // (and NeOn-GPT's Generated CQs).
            if (resultTabs.indexOfComponent(explanationPanel) < 0) {
                resultTabs.insertTab(EXPLANATION_TITLE, null, explanationPanel, null,
                        Math.min(1, resultTabs.getTabCount()));
            }
            if (resultTabs.indexOfComponent(formalSyntaxScroll) < 0) {
                int after = resultTabs.indexOfComponent(generatedCqsScroll) >= 0
                        ? resultTabs.indexOfComponent(generatedCqsScroll) + 1 : resultTabs.indexOfComponent(graphTab) + 1;
                resultTabs.insertTab(SYNTAX_TITLE, null, formalSyntaxScroll, null, after);
            }
        } else {
            boolean onGraph = resultTabs.getSelectedComponent() == graphTab;
            for (Component c : new Component[]{generatedCqsScroll, explanationPanel, formalSyntaxScroll}) {
                int i = resultTabs.indexOfComponent(c);
                if (i >= 0) resultTabs.remove(i);
            }
            generatedCqsAvailable = false;
            // Change Preview's one page says what to do next; whoever was looking at the Graph keeps it.
            if (!onGraph && resultTabs.getTabCount() > 0) resultTabs.setSelectedIndex(0);
        }
    }

    /** The Quality check tab's lines and its title, "Quality check · 2" when two checks found something or could not run. */
    private void updateChecksTab() {
        if (checksPanel == null) return;
        checksPanel.refresh();
        int tab = resultTabs.indexOfComponent(checksPanel);
        if (tab >= 0) {
            int n = checksPanel.problemCount();
            resultTabs.setTitleAt(tab, n > 0 ? QUALITY_TITLE + " · " + n : QUALITY_TITLE);
        }
    }

    /** What the Checks tab reads and does. */
    private ChecksPanel.Source checksSource() {
        return new ChecksPanel.Source() {
            @Override public ChangeProposal proposal() { return activeProposal; }
            @Override public boolean applied() { return proposalApplied; }
            @Override public boolean coreChecks() { return verificationApplies(); }
            @Override public VerificationPanel engine() { return verificationPanel; }
            @Override public boolean reasonerRunning() { return reasonerRunning; }
            @Override public long reasonerSeconds() {
                return reasonerStarted == 0 ? 0 : (System.currentTimeMillis() - reasonerStarted) / 1000;
            }
            @Override public boolean reasonerPending() {
                return needsAutoReasoner() || (verificationApplies() && !proposalApplied && reasonerResult == null
                        && autoReasonerRevision != proposalSelectionRevision
                        && activeProposal.selectedOwlChangeCount() > 0);
            }
            @Override public ProposalReasonerValidator.Result reasonerResult() {
                return reasonerReviewStale ? null : reasonerResult;
            }
            @Override public String reasonerLeftOut() { return reasonerResult == null ? "" : reasonerLeftOut; }
            @Override public boolean oopsApplies() {
                return OopsCheck.appliesTo(activeProposal) && oopsCheck.proposal() == activeProposal;
            }
            @Override public OopsCheck oops() { return oopsCheck; }
            @Override public int repairable() { return oopsRepairable(); }
            @Override public void repair() { repairCriticalPitfalls(); }
            @Override public List<String> plainProblems() { return DraftFixes.plainProblems(activeProposal); }
            @Override public List<ChangePreviewPanel.Fix> fixes() {
                List<ChangePreviewPanel.Fix> out = new ArrayList<>();
                for (com.example.protege.copilot.analysis.DraftProblemExplainer.Problem p : DraftFixes.problems(activeProposal)) {
                    out.add(new ChangePreviewPanel.Fix(p.name(), () -> keepProperty(p.property(), true),
                            () -> keepProperty(p.property(), false)));
                }
                return out;
            }
            @Override public java.util.Set<String> brokenProperties() { return brokenPropertyIris(); }
            @Override public void leaveOut(List<ProposedChange> rows) { leaveOutRows(rows); }
            @Override public int undeclared() {
                return activeProposal == null || proposalApplied || repairing ? 0 : DraftFixes.undeclared(activeProposal).size();
            }
            @Override public void declareUndeclared() { declareMissing(); }
        };
    }

    /** IRIs of properties the draft uses both as a link and as a value. */
    private java.util.Set<String> brokenPropertyIris() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (activeProposal == null || !activeProposal.hasBlockingIssues()) return out;
        for (com.example.protege.copilot.analysis.DraftProblemExplainer.Problem p : DraftFixes.problems(activeProposal)) {
            out.add(p.property().toString());
        }
        return out;
    }

    /** "Leave out these rows": unticks them (rows that depend on them follow) and shows Change Preview. */
    private void leaveOutRows(List<ProposedChange> rows) {
        if (rows == null || rows.isEmpty() || activeProposal == null || proposalApplied) return;
        changePreviewPanel.untick(rows);
        resultTabs.setSelectedComponent(changePreviewPanel);
        context.log("leave_out_rows", "rows", rows.size());
        context.reportStatus(rows.size() == 1 ? "Left out 1 row. Tick it again in Change Preview to bring it back."
                : "Left out " + rows.size() + " rows. Tick them again in Change Preview to bring them back.");
    }

    // ------------------------------------------------------------------ OOPS! repair (NeOn-GPT, since 0.9.28)

    /** The critical content pitfalls NeOn-GPT can fix in the draft under review; 0 hides the button. */
    private int oopsRepairable() {
        // Since 0.9.29 also after Apply: the fix comes back as a follow-up change to review (the button used to vanish).
        if (activeProposal == null || repairing || repairShown
                || (proposalApplied && (lastAppliedProposal != activeProposal || lastAppliedChanges == null))
                || !Methodology.NEON_GPT.name().equals(activeProposal.method())
                || oopsCheck.proposal() != activeProposal || oopsCheck.state() != OopsCheck.State.DONE) return 0;
        return com.example.protege.copilot.analysis.NeonPitfallRepair.repairable(oopsCheck.pitfalls()).size();
    }

    /**
     * Since 0.9.28: shows a revised version of {@code source} (from the OOPS! repair or a Keep fix) for review. The
     * first draft is kept for "Back to the first draft" / "Undo the fix"; the explanation lists what changed against
     * the ticked rows of {@code source}. Returns {axioms taken out, axioms added}. Nothing is applied.
     */
    private int[] showRevised(ChangeProposal source, OWLOntology fixed, String turtle, String namespace,
                              boolean syntaxRepaired, String what) {
        return showRevised(source, fixed, turtle, namespace, syntaxRepaired, what, null);
    }

    /** {@code applied}: since 0.9.29, the axioms of the applied draft when the revision comes after Apply, else null. */
    private int[] showRevised(ChangeProposal source, OWLOntology fixed, String turtle, String namespace,
                              boolean syntaxRepaired, String what,
                              java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> applied) {
        OWLOntology target = source.targetOntology();
        com.example.protege.copilot.analysis.DraftQualityReport quality =
                com.example.protege.copilot.analysis.DraftQualityValidator.evaluate(fixed,
                        Methodology.ONTOGENIA.name().equals(source.method()) ? "" : namespace, syntaxRepaired);
        List<ProposedChange> rows = applied == null
                ? com.example.protege.copilot.analysis.GeneratedProposalBuilder.build(fixed, target)
                : com.example.protege.copilot.analysis.GeneratedProposalBuilder.buildRevisionOfApplied(fixed, applied, target);
        java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> before = new java.util.LinkedHashSet<>();
        for (OWLOntologyChange c : source.selectedOntologyChanges()) {
            if (c instanceof AddAxiom) before.add(c.getAxiom().getAxiomWithoutAnnotations());
        }
        java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> after = new java.util.LinkedHashSet<>();
        for (org.semanticweb.owlapi.model.OWLAxiom a : fixed.getAxioms()) after.add(a.getAxiomWithoutAnnotations());
        StringBuilder changed = new StringBuilder();
        int removed = 0;
        int added = 0;
        for (org.semanticweb.owlapi.model.OWLAxiom a : before) {
            if (!after.contains(a)) {
                removed++;
                if (removed <= 12) changed.append("  − ").append(com.example.protege.copilot.verification.AxiomText.render(a)).append('\n');
            }
        }
        for (org.semanticweb.owlapi.model.OWLAxiom a : after) {
            if (!before.contains(a)) {
                added++;
                if (added <= 12) changed.append("  + ").append(com.example.protege.copilot.verification.AxiomText.render(a)).append('\n');
            }
        }
        String summary = what + ": " + removed + " axiom(s) taken out, " + added + " added.";
        ChangeProposal revised = new ChangeProposal(source.title(),
                source.explanation() + "\n\n" + summary + "\n" + changed,
                source.provenance() + "\n" + summary,
                source.method(), source.model(), target, rows, source.validationWarnings(), quality.blockers(),
                false);
        if (firstDraftProposal == null && applied == null) {
            firstDraftProposal = source;
            firstDraftTurtle = generatedTurtleContext.active();
        }
        generatedTurtleContext.stage(turtle == null ? "" : turtle);
        repairTransition = true;
        try {
            showProposal(revised);
        } finally {
            repairTransition = false;
        }
        return new int[]{removed, added};
    }

    /**
     * Since 0.9.28, "Keep as link" / "Keep as value" in the yellow box: a property used both ways keeps one use. The
     * ticked rows are rewritten without the other use (DraftProblemExplainer), shown as a new draft and checked again;
     * "Undo the fix" brings the first draft back. Works for every method's draft; nothing is applied.
     */
    private void keepProperty(org.semanticweb.owlapi.model.IRI property, boolean asLink) {
        if (activeProposal == null || proposalApplied || repairing) return;
        ChangeProposal source = activeProposal;
        List<org.semanticweb.owlapi.model.OWLAxiom> ticked = new ArrayList<>();
        java.util.Set<String> iris = new java.util.LinkedHashSet<>();
        for (OWLOntologyChange c : source.selectedOntologyChanges()) {
            if (!(c instanceof AddAxiom)) continue;
            ticked.add(c.getAxiom());
            for (org.semanticweb.owlapi.model.OWLEntity e : c.getAxiom().getSignature()) {
                if (!e.isBuiltIn()) iris.add(e.getIRI().toString());
            }
        }
        try {
            org.semanticweb.owlapi.model.OWLOntologyManager m =
                    org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager();
            java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> fixedAxioms = asLink
                    ? com.example.protege.copilot.analysis.DraftProblemExplainer.keepAsLink(ticked, property, m.getOWLDataFactory())
                    : com.example.protege.copilot.analysis.DraftProblemExplainer.keepAsValue(ticked, property, m.getOWLDataFactory());
            OWLOntology fixed = m.createOntology(fixedAxioms);
            String namespace = com.example.protege.copilot.analysis.NeonPitfallRepair.namespaceOf(iris);
            String turtle = turtleOf(m, fixed, namespace);
            String name = com.example.protege.copilot.verification.OopsDraftScan.shortName(property.toString());
            showRevised(source, fixed, turtle, namespace, false,
                    "Kept " + name + " as " + (asLink ? "a link" : "a value"));
            draftFixNote = "Fixed: " + name + " is now only " + (asLink
                    ? "a link (its value range was taken out)."
                    : "a value (its link parts were taken out).");
            context.log("draft_fix", "property", name, "kept", asLink ? "link" : "value");
            context.reportStatus(draftFixNote + " Review the draft before you apply it.");
            changePreviewPanel.setProposal(activeProposal);
        } catch (Exception e) {
            context.reportStatus("The draft could not be fixed: " + e.getMessage());
        }
    }

    /**
     * Since 0.9.29: "Declare them" on the OWL rules line. The ticked rows plus a declaration for each class or property
     * they use but nobody declares, shown as a revised draft (Undo the fix brings the first one back).
     */
    private void declareMissing() {
        if (activeProposal == null || proposalApplied || repairing) return;
        ChangeProposal source = activeProposal;
        List<org.semanticweb.owlapi.model.OWLEntity> missing = DraftFixes.undeclared(source);
        if (missing.isEmpty()) return;
        java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> axioms = new java.util.LinkedHashSet<>();
        java.util.Set<String> iris = new java.util.LinkedHashSet<>();
        for (OWLOntologyChange c : source.selectedOntologyChanges()) {
            if (!(c instanceof AddAxiom)) continue;
            axioms.add(c.getAxiom());
            for (org.semanticweb.owlapi.model.OWLEntity e : c.getAxiom().getSignature()) {
                if (!e.isBuiltIn()) iris.add(e.getIRI().toString());
            }
        }
        try {
            org.semanticweb.owlapi.model.OWLOntologyManager m =
                    org.semanticweb.owlapi.apibinding.OWLManager.createOWLOntologyManager();
            List<String> names = new ArrayList<>();
            for (org.semanticweb.owlapi.model.OWLEntity e : missing) {
                axioms.add(m.getOWLDataFactory().getOWLDeclarationAxiom(e));
                names.add(com.example.protege.copilot.verification.OopsDraftScan.shortName(e.getIRI().toString()));
            }
            OWLOntology fixed = m.createOntology(axioms);
            String namespace = com.example.protege.copilot.analysis.NeonPitfallRepair.namespaceOf(iris);
            showRevised(source, fixed, turtleOf(m, fixed, namespace), namespace, false,
                    "Declared " + missing.size() + " name" + (missing.size() == 1 ? "" : "s"));
            String list = names.size() <= 4 ? String.join(", ", names)
                    : String.join(", ", names.subList(0, 4)) + " and " + (names.size() - 4) + " more";
            draftFixNote = "Fixed: " + list + (missing.size() == 1 ? " is" : " are") + " now declared.";
            context.log("draft_fix", "declared", missing.size());
            context.reportStatus(draftFixNote + " Review the draft before you apply it.");
            changePreviewPanel.setProposal(activeProposal);
        } catch (Exception e) {
            context.reportStatus("The draft could not be fixed: " + e.getMessage());
        }
    }

    private static String turtleOf(org.semanticweb.owlapi.model.OWLOntologyManager m, OWLOntology o, String namespace)
            throws Exception {
        org.semanticweb.owlapi.formats.TurtleDocumentFormat format = new org.semanticweb.owlapi.formats.TurtleDocumentFormat();
        if (namespace != null && !namespace.isEmpty()) format.setDefaultPrefix(namespace);
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        m.saveOntology(o, format, bytes);
        return bytes.toString(java.nio.charset.StandardCharsets.UTF_8.name());
    }

    /** The Checks tab in front, with one check's details shown ("oops" for the repair's state, Stop and Back). */
    private void showChecksLine(String key) {
        if (resultTabs.indexOfComponent(checksPanel) < 0) return;
        resultTabs.setSelectedComponent(checksPanel);
        updateChecksTab();
        checksPanel.select(key);
    }

    /** Every second while the repair runs: the seconds in the tab and under Apply. */
    private void repairTick() {
        if (oopsPanel != null) oopsPanel.refresh();
        if (repairing && activeProposal != null && !proposalApplied) applyReason.setText(repairLine());
    }

    private String repairLine() {
        long s = repairing ? (System.currentTimeMillis() - repairStarted) / 1000 : 0;
        return "NeOn-GPT is fixing the critical pitfalls…" + (s > 0 ? " " + s + " s" : "") + " (Stop: Quality check tab)";
    }

    /**
     * "Ask NeOn-GPT to fix the critical ones": ONE request with the ticked draft and its critical content pitfalls.
     * The answer is checked (NeonPitfallRepair.repairPitfalls); an accepted one replaces the draft under review, the
     * first draft stays one click away, and OOPS! checks the repaired draft again. Nothing is applied.
     */
    private void repairCriticalPitfalls() {
        if (oopsRepairable() == 0) return;
        final ChangeProposal source = activeProposal;
        // Since 0.9.29: started after Apply, the fix is a follow-up change to the ontology (adds and removals).
        final boolean afterApply = proposalApplied;
        if (afterApply) showResults("tabs");
        final List<com.example.protege.copilot.verification.OopsPitfall> pitfalls =
                com.example.protege.copilot.analysis.NeonPitfallRepair.repairable(oopsCheck.pitfalls());
        final List<OWLOntologyChange> ticked = new ArrayList<>(source.selectedOntologyChanges());
        java.util.Set<String> iris = new java.util.LinkedHashSet<>();
        for (OWLOntologyChange change : ticked) {
            if (!(change instanceof AddAxiom)) continue;
            for (org.semanticweb.owlapi.model.OWLEntity e : change.getAxiom().getSignature()) {
                if (!e.isBuiltIn()) iris.add(e.getIRI().toString());
            }
        }
        final String namespace = com.example.protege.copilot.analysis.NeonPitfallRepair.namespaceOf(iris);
        final String requirements = context.project().requirements().toPromptBlock();
        final OWLOntology target = source.targetOntology();
        final org.protege.editor.owl.model.OWLModelManager manager = context.modelManager();
        // The request is built here, so "confirm before sending" (and the key and endpoint checks) see it exactly.
        final com.example.protege.copilot.analysis.OntologyGenerator.Result draft;
        try {
            draft = OntologyGeneratorBridge.of(ticked, namespace).result;
        } catch (RuntimeException e) {
            repairNote = "The draft could not be prepared for the repair, so nothing was sent.";
            oopsPanel.refresh();
            return;
        }
        if (draft.turtle() != null && draft.turtle().length() > 47000) {
            repairNote = "The draft is too large to repair in one request, so nothing was sent.";
            oopsPanel.refresh();
            return;
        }
        String[] prompts = com.example.protege.copilot.analysis.NeonPitfallRepair.pitfallPrompts(draft, namespace,
                requirements, pitfalls);
        if (!PayloadGate.confirmAndCheck(this, context, prompts[0], prompts[1])) return;
        if (activeProposal != source || proposalApplied != afterApply) return;
        final int run = ++repairRun;
        List<String> codes = new ArrayList<>();
        for (com.example.protege.copilot.verification.OopsPitfall p : pitfalls) codes.add(p.code());
        repairing = true;
        repairNote = "";
        repairStarted = System.currentTimeMillis();
        repairClock.restart();
        context.log("oops_repair_start", "pitfalls", pitfalls.size(), "codes", String.join(",", codes),
                "rows", source.selectedRowCount());
        context.reportStatus("NeOn-GPT is fixing the critical pitfalls (one request)…");
        showChecksLine("oops");
        refreshReviewSelection();
        context.llm().runWorkflowAsync(client -> com.example.protege.copilot.analysis.NeonPitfallRepair.repairPitfalls(
                        draft, target, manager, namespace, requirements, pitfalls,
                        com.example.protege.copilot.llm.LabelLanguage.wrap(client, com.example.protege.copilot.llm.LabelLanguage
                                .code(context.project().requirements().languages()))),
                result -> finishRepair(run, source, result, namespace, codes, afterApply),
                error -> failRepair(run, source, error));
    }

    /** The ticked draft as a parsed Turtle draft, for the repair request (built on the model worker). */
    private static final class OntologyGeneratorBridge {
        final com.example.protege.copilot.analysis.OntologyGenerator.Result result;

        private OntologyGeneratorBridge(com.example.protege.copilot.analysis.OntologyGenerator.Result result) {
            this.result = result;
        }

        static OntologyGeneratorBridge of(List<OWLOntologyChange> ticked, String namespace) {
            try {
                return new OntologyGeneratorBridge(com.example.protege.copilot.analysis.OntologyGenerator.parse(
                        com.example.protege.copilot.analysis.NeonPitfallRepair.tickedTurtle(ticked, namespace)));
            } catch (Exception e) {
                throw new IllegalStateException("The draft could not be written as Turtle: " + e.getMessage(), e);
            }
        }
    }

    private void finishRepair(int run, ChangeProposal source,
                              com.example.protege.copilot.analysis.NeonPitfallRepair.PitfallRepair result,
                              String namespace, List<String> codes, boolean afterApply) {
        if (run != repairRun || activeProposal != source || proposalApplied != afterApply) return;
        repairing = false;
        repairClock.stop();
        context.log("oops_repair", "accepted", result.accepted(), "codes", String.join(",", codes),
                "outcome", result.outcome());
        if (!result.accepted()) {
            repairNote = result.outcome();
            context.reportStatus(result.outcome());
            oopsPanel.refresh();
            refreshReviewSelection();
            return;
        }
        com.example.protege.copilot.analysis.OntologyGenerator.Result fixed = result.draft();
        java.util.Set<org.semanticweb.owlapi.model.OWLAxiom> applied = null;
        if (afterApply) {
            applied = new java.util.LinkedHashSet<>();
            for (OWLOntologyChange c : lastAppliedChanges) if (c instanceof AddAxiom) applied.add(c.getAxiom());
        }
        int[] counts = showRevised(source, fixed.ontology(), fixed.turtle(), namespace, fixed.neededPrefixRepair(),
                "OOPS! repair (one request) of " + String.join(", ", codes), applied);
        int removed = counts[0];
        int added = counts[1];
        // After Apply there is no "first draft" to go back to: it is in the ontology; Discard keeps it as it is.
        repairShown = !afterApply;
        repairNote = afterApply
                ? "NeOn-GPT made a fix for what you applied: " + removed + " axiom" + (removed == 1 ? "" : "s")
                  + " to take out, " + added + " to add. Review it in Change Preview, then apply it. OOPS! checks it again."
                : "NeOn-GPT repaired the draft: " + removed + " axiom" + (removed == 1 ? "" : "s") + " taken out, "
                  + added + " added (see Change Preview). OOPS! checks it again.";
        if (!OopsConsent.allowed()) oopsCheck.checkNow();
        showChecksLine("oops");
        context.reportStatus("NeOn-GPT repaired the draft. Review it in Change Preview before you apply it.");
    }

    private void failRepair(int run, ChangeProposal source, String error) {
        if (run != repairRun || activeProposal != source) return;
        repairing = false;
        repairClock.stop();
        String reason = String.valueOf(error);
        String stays = proposalApplied ? "your ontology stays as it is" : "the first draft stays";
        repairNote = reason.toLowerCase(java.util.Locale.ROOT).contains("interrupt")
                ? "Stopped; " + stays + "."
                : "The request failed (" + (reason.length() > 120 ? reason.substring(0, 120) + "…" : reason)
                        + "), so " + stays + ".";
        context.log("oops_repair", "accepted", false, "outcome", repairNote);
        context.reportStatus(repairNote);
        oopsPanel.refresh();
        refreshReviewSelection();
    }

    /** Stop: the request is cancelled and a late answer is ignored; the first draft stays. */
    private void stopRepair() {
        if (!repairing) return;
        stopRepairQuietly();
        repairNote = proposalApplied ? "Stopped; your ontology stays as it is." : "Stopped. The first draft stays.";
        context.log("oops_repair_stop");
        context.reportStatus(repairNote);
        oopsPanel.refresh();
        refreshReviewSelection();
    }

    private void stopRepairQuietly() {
        repairRun++;
        repairing = false;
        repairClock.stop();
        context.llm().cancelCurrent();
    }

    /** Back to the draft as NeOn-GPT first generated it (with its ticks); OOPS!'s earlier answer is reused. */
    private void backToFirstDraft(boolean fromPitfalls) {
        if (firstDraftProposal == null || repairing) return;
        ChangeProposal first = firstDraftProposal;
        generatedTurtleContext.stage(firstDraftTurtle);
        repairTransition = true;
        try {
            showProposal(first);
        } finally {
            repairTransition = false;
        }
        firstDraftProposal = null;
        firstDraftTurtle = "";
        boolean wasRepair = repairShown;
        repairShown = false;
        draftFixNote = "";
        repairNote = wasRepair ? "Back to the first draft." : "";
        if (OopsCheck.appliesTo(activeProposal) && !OopsConsent.allowed() && oopsCheck.state() == OopsCheck.State.OFF
                && wasRepair) {
            oopsCheck.checkNow();
        }
        if (fromPitfalls) showChecksLine("oops");
        oopsPanel.refresh();
        changePreviewPanel.setProposal(activeProposal);
        context.log(fromPitfalls ? "oops_repair_back" : "draft_fix_undo");
        context.reportStatus("Back to the first draft.");
    }

    /**
     * The first NeOn-GPT or Ontogenia draft: asks once whether drafts may be sent to OOPS!. The answer is kept
     * (Settings ▸ Checks changes it). Closing the question without an answer leaves this draft unchecked and asks
     * again next time.
     */
    private void askOopsOnce(ChangeProposal proposal) {
        if (!OopsCheck.appliesTo(proposal) || OopsConsent.get() != OopsConsent.Answer.NOT_ASKED) return;
        SwingUtilities.invokeLater(() -> {
            if (activeProposal != proposal || proposalApplied
                    || OopsConsent.get() != OopsConsent.Answer.NOT_ASKED) return;
            Object[] options = {"Check drafts", "Don't check"};
            int choice = UiUtils.showOptionDialog(this, wrapped(
                    "The plugin can check each NeOn-GPT and Ontogenia draft for common modeling mistakes with OOPS!, "
                            + "a free online service of the Universidad Politécnica de Madrid.\n\n"
                            + "• It sends the draft, together with your ontology, to oops.linkeddata.es.\n"
                            + "• It takes a few seconds. For a large ontology it can take a few minutes; you can skip "
                            + "it while it runs.\n"
                            + "• You can change this later in Model & Settings ▸ Ontology draft quality check."),
                    "Check drafts for common mistakes?", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                    null, options, options[0]);
            if (choice == 0 || choice == 1) OopsConsent.set(choice == 0);
            context.log("oops_consent", "answer", choice == 0 ? "yes" : choice == 1 ? "no" : "closed",
                    "where", "first draft");
            if (activeProposal == proposal && !proposalApplied) oopsCheck.request(proposal);
        });
    }

    /** Since 0.9.29: when the reasoner started (0: not running), for the Quality check line's seconds. */
    private long reasonerStarted;
    /** Since 0.9.29: when the draft's checks started (0: not checking), for the line under Apply. */
    private long checkingStarted;
    /** Since 0.9.29: refreshes the waiting lines every second while something is checked. */
    private final javax.swing.Timer checkingTick = new javax.swing.Timer(1000, event -> checkingTick());

    private static final String[] CHECKING = {
        "Checking the draft (file, OWL rules, reasoner)…",
        "Still checking the draft…",
        "Still checking; large ontologies take longer…"
    };

    private String checkingText() {
        if (checkingStarted == 0) checkingStarted = System.currentTimeMillis();
        if (!checkingTick.isRunning()) checkingTick.start();
        return Working.textAt(CHECKING, (System.currentTimeMillis() - checkingStarted) / 1000);
    }

    private void checkingTick() {
        boolean localRunning = activeProposal != null && !proposalApplied && verificationApplies()
                && verificationPanel.localRunning();
        if (!localRunning) checkingStarted = 0;
        if (!localRunning && !reasonerRunning) {
            checkingTick.stop();
            return;
        }
        if (localRunning) applyReason.setText(checkingText());
        updateChecksTab();
    }

    private void runReasonerCheck() {
        if (activeProposal == null || reasonerRunning) {
            return;
        }
        reasonerRunning = true;
        reasonerStarted = System.currentTimeMillis();
        if (!checkingTick.isRunning()) checkingTick.start();
        reasonerResult = null;
        reasonerReviewStale = false;
        reasonerStamp = null;
        refreshReviewSelection();
        final boolean checkPostApply = proposalApplied;
        // The automatic check is shown under Apply ("Checking the draft…"), not in the status line.
        if (!reasonerAuto) {
            context.reportStatus(checkPostApply ? "Checking the applied ontology with the reasoner…"
                    : "Checking the draft with the reasoner…");
        }

        final ChangeProposal proposalToCheck = activeProposal;
        final int revisionToCheck = proposalSelectionRevision;
        // Since 0.9.28: a property used both as a link and as a value is left out, so the rest is still checked.
        final java.util.Set<org.semanticweb.owlapi.model.IRI> leaveOut = new java.util.LinkedHashSet<>();
        List<String> leftNames = new ArrayList<>();
        if (!checkPostApply && activeProposal.hasBlockingIssues()) {
            for (com.example.protege.copilot.analysis.DraftProblemExplainer.Problem p : DraftFixes.problems(activeProposal)) {
                leaveOut.add(p.property());
                leftNames.add(p.name());
            }
        }
        reasonerLeftOut = String.join(", ", leftNames);
        final ReasonerResultFreshness.Stamp stampToCheck =
                ReasonerResultFreshness.capture(proposalToCheck, revisionToCheck);
        new SwingWorker<ProposalReasonerValidator.Result, Void>() {
            @Override
            protected ProposalReasonerValidator.Result doInBackground() {
                return checkPostApply
                        ? ProposalReasonerValidator.validateCurrent(context.modelManager(), proposalToCheck.targetOntology())
                        : com.example.protege.copilot.analysis.ProposalReasonerWithout.validateWithout(context.modelManager(), proposalToCheck, leaveOut);
            }

            @Override
            protected void done() {
                if (proposalToCheck != activeProposal || checkPostApply != proposalApplied) return;
                reasonerRunning = false;
                reasonerStarted = 0;
                if (!stampToCheck.isCurrent(activeProposal, proposalSelectionRevision)) {
                    reasonerResult = null;
                    reasonerStamp = null;
                    reasonerReviewStale = true;
                    reasonerAuto = false;
                    refreshReviewSelection();
                    context.reportStatus("The draft changed during the reasoner check, so it is checked again.");
                    return;
                }
                try {
                    reasonerResult = get();
                    reasonerStamp = stampToCheck;
                } catch (Exception e) {
                    reasonerResult = null;
                    reasonerStamp = null;
                    context.reportStatus("Reasoner check failed: " + e.getMessage());
                }
                refreshReviewSelection();
                if (reasonerResult != null && !reasonerAuto) {
                    context.reportStatus(reasonerResult.message());
                }
                reasonerAuto = false;
            }
        }.execute();
    }

    /**
     * Since 0.9.29: after Apply the reasoner checks the ontology as it is now. 0.9.28 cleared the draft's result here
     * and had removed the manual re-check, so the Checks line said "Waits for the other checks." for good.
     */
    private void checkAppliedOntology() {
        if (!proposalApplied || !verificationApplies() || context.modelManager() == null || reasonerRunning) return;
        reasonerAuto = true;
        runReasonerCheck();
    }

    /** NeOn-GPT proposals keep the full verification gate; the other methods have none. */
    private boolean verificationApplies() {
        return activeProposal != null && (Methodology.NEON_GPT.name().equals(activeProposal.method())
                || Methodology.RIGOR.name().equals(activeProposal.method()));
    }

    /**
     * Since 0.9.26 (NeOn-GPT, RIGOR-Lite): the checks have finished (Apply is off until then); what
     * they found is listed once, and the user decides. Only a draft that failed to parse is refused.
     */
    private boolean passesNeonGate() {
        // An ontology edit or imported-ontology change invalidates any previous reasoner run.
        if (reasonerStamp != null && !reasonerStamp.isCurrent(activeProposal, proposalSelectionRevision)) {
            reasonerResult = null;
            reasonerStamp = null;
            reasonerReviewStale = true;
            refreshReviewSelection();
            context.reportStatus("The draft changed while it was checked: the checks run again, then click Apply.");
            return false;
        }
        List<String> warnings = applyWarnings();
        if (warnings.isEmpty()) return true;
        String text = applyWindowText(warnings, activeProposal.selectedRowCount());
        // Since 0.9.29: a critical pitfall NeOn-GPT can fix is offered here first; no Java mascot icon; a plain title.
        int fixable = oopsRepairable();
        Object[] options = fixable > 0
                ? new Object[]{fixable == 1 ? "Fix the critical one first" : "Fix the " + fixable + " critical ones first",
                        "Apply anyway", "Cancel"}
                : new Object[]{"Apply anyway", "Cancel"};
        int choice = UiUtils.showOptionDialog(this, wrapped(text), "Before you apply",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[options.length - 1]);
        boolean apply = fixable > 0 ? choice == 1 : choice == 0;
        boolean fixFirst = fixable > 0 && choice == 0;
        context.log("apply_with_warnings", "accepted", apply, "fix_first", fixFirst, "warnings", warnings.size(),
                "list", String.join(" | ", warnings));
        if (fixFirst) SwingUtilities.invokeLater(this::repairCriticalPitfalls);
        return apply;
    }

    /**
     * Since 0.9.29: what Apply shows before it changes anything. What the quality check found comes first, then, apart,
     * what could not be checked (that is not a problem with the draft).
     */
    static String applyWindowText(List<String> warnings, int rows) {
        List<String> found = new ArrayList<>();
        List<String> notChecked = new ArrayList<>();
        for (String w : warnings) {
            boolean skipped = w.endsWith("(skipped)") || w.startsWith("File check: couldn't run");
            (skipped ? notChecked : found).add(skipped ? w.replaceAll("\\s*\\(skipped\\)$", "") : w);
        }
        StringBuilder text = new StringBuilder();
        if (found.isEmpty()) {
            text.append("Everything that could be checked passed.\n");
        } else {
            text.append("⚠ The quality check found:\n");
            for (int i = 0; i < found.size() && i < 8; i++) text.append("• ").append(found.get(i)).append('\n');
            if (found.size() > 8) {
                text.append("• … and ").append(found.size() - 8).append(" more (see the Quality check tab)\n");
            }
        }
        if (!notChecked.isEmpty()) {
            text.append("\nNot checked:\n");
            for (String w : notChecked) text.append("• ").append(w).append('\n');
        }
        text.append("\nApply the ").append(rows).append(rows == 1 ? " selected change" : " selected changes")
                .append(" anyway? Edit ▸ Undo takes ").append(rows == 1 ? "it" : "them").append(" out again.");
        return text.toString();
    }

    /** A wrapped, read-only message 440 px wide for a confirmation dialog. */
    private static JTextArea wrapped(String text) {
        JTextArea message = new JTextArea(text);
        message.setEditable(false);
        message.setOpaque(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setSize(new Dimension(440, Short.MAX_VALUE));
        message.setPreferredSize(new Dimension(440, message.getPreferredSize().height));
        return message;
    }

    /**
     * Outside NeOn-GPT nothing blocks Apply: draft validation findings are listed once,
     * for confirmation, instead.
     */
    private boolean confirmDraftIssues() {
        List<String> issues = new ArrayList<>(DraftFixes.plainProblems(activeProposal));
        // Since 0.9.29 good news ("✓ The checks passed.") is not something to confirm.
        for (String note : activeProposal.validationWarnings()) {
            if (!note.startsWith(DraftFixes.PASSED_PREFIX)) issues.add(note);
        }
        // Since 0.9.28 (Ontogenia): what OOPS! found heads nothing but is listed with the draft's warnings.
        List<String> oops = oopsApplyLines();
        issues.addAll(oops);
        if (issues.isEmpty()) {
            return true;
        }
        // Since 0.9.29 the same plain window as for NeOn-GPT and RIGOR-Lite ("Before you apply", no Java mascot).
        Object[] options = {"Apply anyway", "Cancel"};
        int choice = UiUtils.showOptionDialog(this, wrapped(applyWindowText(issues, activeProposal.selectedRowCount())),
                "Before you apply", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[1]);
        return choice == 0;
    }

    private void applySelectedProposal() {
        if (activeProposal == null || proposalApplied) {
            return;
        }
        if (oopsPending()) {
            context.reportStatus("OOPS! is still checking the draft. Wait a moment, or click Skip OOPS!.");
            return;
        }
        if (repairing) {
            context.reportStatus("NeOn-GPT is still fixing the critical pitfalls. Wait, or click Stop in the Pitfalls tab.");
            return;
        }
        if (verificationApplies() ? !passesNeonGate() : !confirmDraftIssues()) {
            return;
        }
        OWLOntology current = context.activeOntologyOrNull();
        if (current == null || context.modelManager() == null) {
            UiUtils.showMessageDialog(this,
                    "Protégé has no active ontology to apply this proposal to.",
                    "No active ontology", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (current != activeProposal.targetOntology()) {
            UiUtils.showMessageDialog(this,
                    "The active ontology changed after this proposal was created.\n\n"
                            + "Discard this proposal and generate it again against the currently "
                            + "open ontology.",
                    "Ontology changed", JOptionPane.WARNING_MESSAGE);
            return;
        }

        List<OWLOntologyChange> changes = activeProposal.selectedOntologyChanges();
        if (changes.isEmpty()) {
            UiUtils.showMessageDialog(this,
                    "Select at least one proposed change first.",
                    "Nothing selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // Require an extra confirmation before applying selected deletions.
        // This is still Protégé's normal OWLAPI apply/undo path, not a second editor.
        long removalRows = activeProposal.changes().stream()
                .filter(row -> row.isSelected() && row.kind() == ProposedChange.Kind.REMOVE)
                .count();
        if (removalRows > 0) {
            int confirmed = UiUtils.showConfirmDialog(this,
                    "Remove " + removalRows + " selected asserted relationship(s)/axiom(s)?\n\n"
                            + "The affected classes themselves will remain. "
                            + "You can use Protégé Undo after applying.",
                    "Confirm ontology removal", JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (confirmed != JOptionPane.YES_OPTION) {
                context.reportStatus("Removal cancelled — ontology unchanged.");
                return;
            }
        }

        // Since 0.9.26 only the changes that actually change the ontology are remembered for Undo:
        // undoing an axiom that was there before would remove it.
        List<OWLOntologyChange> effective = new ArrayList<>();
        for (OWLOntologyChange change : changes) {
            if (change instanceof AddAxiom ? !current.containsAxiom(((AddAxiom) change).getAxiom())
                    : change instanceof RemoveAxiom && current.containsAxiom(((RemoveAxiom) change).getAxiom())) {
                effective.add(change);
            }
        }
        // The single mutation point. Protégé owns history, saving and UI refresh.
        applyingBatch = true;
        try {
            context.modelManager().applyChanges(changes);
        } finally {
            applyingBatch = false;
        }
        int verified = verifyAppliedChanges(current, changes);
        proposalApplied = true;
        // Since 0.9.29 the chat bubble of this proposal (if any) follows: "Applied 2 of 3 changes" and Undo.
        ChatPanel.proposalApplied(activeProposal, activeProposal.selectedRowCount(), activeProposal.changes().size());
        lastAppliedProposal = activeProposal;
        lastAppliedChanges = effective;
        lastAppliedOntology = current;
        // Since 0.9.33 (a chosen label language was ignored): with a label language set in step 1, Protégé shows the
        // applied labels in it, as "Show the German labels" does. Only inside Protégé (never in tests).
        String language = com.example.protege.copilot.llm.LabelLanguage.code(context.project().requirements().languages());
        if (!language.isEmpty() && !"en".equals(language) && context.workspace() != null
                && labelsIn(changes, language)) {
            RendererLanguage.showFirst(context.modelManager(), language);
            context.log("show_language", "lang", language, "after", "apply");
        }
        List<String> appliedRows = new java.util.ArrayList<>();
        for (ProposedChange row : activeProposal.changes()) {
            if (row.isSelected()) appliedRows.add(row.summary());
        }
        context.log("apply", "title", activeProposal.title(), "method", activeProposal.method(),
                "changes", activeProposal.selectedRowCount(), "operations", changes.size(), "verified", verified,
                "rows", String.join(" | ", appliedRows));
        explanationPanel.applied(activeProposal);
        reasonerResult = null;
        reasonerStamp = null;
        reasonerReviewStale = true;
        verificationPanel.afterApply();
        // Since 0.9.29 the applied ontology is checked by itself (the Applied screen shows first).
        SwingUtilities.invokeLater(this::checkAppliedOntology);
        analysisPanel.proposalApplied(activeProposal);
        analysisPanel.refreshFromModel();
        refreshReviewSelection();
        refreshOntologyState();
        showDone(activeProposal.selectedRowCount());
        if (verified == changes.size()) {
            context.reportStatus("Applied " + activeProposal.selectedRowCount() + " change(s).");
        } else {
            context.reportStatus("Applied through Protégé, but only " + verified + " of "
                    + changes.size() + " low-level operations could be verified in the active ontology.");
            UiUtils.showMessageDialog(this,
                    "Protégé accepted the change batch, but the Copilot could only verify "
                            + verified + " of " + changes.size() + " low-level operations.\n\n"
                            + "Review the ontology before saving. You can use normal Protégé Undo if needed.",
                    "Post-apply verification warning", JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Reverses the latest applied proposal by applying the inverse changes, newest first, through
     * Protégé (so Edit ▸ Undo can redo it). Only the latest one, and only on the same ontology.
     */
    private ChatPanel.Outcome undoApplied(ChangeProposal proposal) {
        if (proposal == null || proposal != lastAppliedProposal || lastAppliedChanges == null) {
            return new ChatPanel.Outcome(true, "Only the latest applied change can be undone here; use Edit ▸ Undo.");
        }
        if (proposal == activeProposal && !proposalApplied) {
            return new ChatPanel.Outcome(true, "Already undone.");
        }
        if (context.modelManager() == null || context.activeOntologyOrNull() != lastAppliedOntology) {
            return new ChatPanel.Outcome(true, "The active ontology changed; use Edit ▸ Undo in Protégé.");
        }
        List<OWLOntologyChange> inverse = inverseOf(lastAppliedChanges);
        if (activeProposal == proposal) discardProposal();
        applyingBatch = true;
        try {
            context.modelManager().applyChanges(inverse);
        } finally {
            applyingBatch = false;
        }
        lastAppliedProposal = null;
        lastAppliedChanges = null;
        lastAppliedOntology = null;
        context.log("chat_undo", "operations", inverse.size());
        refreshOntologyState();
        context.reportStatus("Undone: " + inverse.size() + " operation(s) reversed.");
        return new ChatPanel.Outcome(true, "Undone · the ontology is back as it was.");
    }

    /** The changes that reverse {@code changes}, newest first. */
    private static List<OWLOntologyChange> inverseOf(List<OWLOntologyChange> changes) {
        List<OWLOntologyChange> inverse = new ArrayList<>();
        for (int i = changes.size() - 1; i >= 0; i--) {
            OWLOntologyChange change = changes.get(i);
            if (change instanceof AddAxiom) {
                inverse.add(new RemoveAxiom(change.getOntology(), ((AddAxiom) change).getAxiom()));
            } else if (change instanceof RemoveAxiom) {
                inverse.add(new AddAxiom(change.getOntology(), ((RemoveAxiom) change).getAxiom()));
            }
        }
        return inverse;
    }

    /** True when every remembered applied change is in the ontology ({@code applied}) or out of it again. */
    private boolean appliedChangesAre(boolean applied) {
        if (lastAppliedChanges == null || lastAppliedChanges.isEmpty() || lastAppliedOntology == null) return false;
        for (OWLOntologyChange change : lastAppliedChanges) {
            boolean in;
            if (change instanceof AddAxiom) in = lastAppliedOntology.containsAxiom(((AddAxiom) change).getAxiom());
            else if (change instanceof RemoveAxiom) in = !lastAppliedOntology.containsAxiom(((RemoveAxiom) change).getAxiom());
            else return false;
            if (in != applied) return false;
        }
        return true;
    }

    /** Since 0.9.26: Undo on the Applied screen; the changes come back into the review, ready to apply again. */
    private void undoFromReview() {
        if (!proposalApplied || lastAppliedChanges == null || lastAppliedProposal != activeProposal) {
            context.reportStatus("Nothing to undo here; Edit ▸ Undo in Protégé reverses earlier edits.");
            return;
        }
        if (context.modelManager() == null || context.activeOntologyOrNull() != lastAppliedOntology) {
            UiUtils.showMessageDialog(this, "The open ontology changed. Use Edit ▸ Undo in Protégé.",
                    "Undo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<OWLOntologyChange> inverse = inverseOf(lastAppliedChanges);
        applyingBatch = true;
        try {
            context.modelManager().applyChanges(inverse);
        } finally {
            applyingBatch = false;
        }
        context.log("undo", "operations", inverse.size());
        backToReview("Undone. Your ontology is back as it was; the changes are here to apply again.");
    }

    /** After an undo (the plugin's or Protégé's): the same changes, not applied, Apply available again. */
    private void backToReview(String message) {
        ChatPanel.proposalUndone(activeProposal);
        proposalApplied = false;
        reasonerRunning = false;
        reasonerResult = null;
        reasonerStamp = null;
        reasonerReviewStale = false;
        proposalSelectionRevision++;
        autoReasonerRevision = -1;
        boolean verified = verificationApplies();
        verificationPanel.setProposal(verified ? activeProposal : null,
                verified && generatedCqsAvailable ? generatedCqsArea.getText() : "", generatedTurtleContext.active());
        // The ontology is as before Apply, so OOPS!'s earlier answer is reused (nothing is sent again).
        oopsCheck.request(activeProposal);
        showResults("tabs");
        resultTabs.setSelectedIndex(0);
        refreshReviewSelection();
        refreshOntologyState();
        context.reportStatus(message);
    }

    private int verifyAppliedChanges(OWLOntology ontology, List<OWLOntologyChange> changes) {
        int verified = 0;
        for (OWLOntologyChange change : changes) {
            if (change instanceof AddAxiom) {
                if (ontology.containsAxiom(((AddAxiom) change).getAxiom())) verified++;
            } else if (change instanceof RemoveAxiom) {
                if (!ontology.containsAxiom(((RemoveAxiom) change).getAxiom())) verified++;
            } else {
                // Phase 5 proposals are axiom changes. Unknown change types are not guessed.
            }
        }
        return verified;
    }

    private void discardProposal() {
        if (activeProposal == null) {
            return;
        }
        boolean wasApplied = proposalApplied;
        if (!wasApplied) ChatPanel.proposalDiscarded(activeProposal);
        context.log(wasApplied ? "review_cleared" : "discard", "title", activeProposal.title(),
                "changes", activeProposal.changes().size());
        detachOntologyListener();
        activeProposal = null;
        generatedTurtleContext.clear();
        verificationPanel.setProposal(null, "", "");
        showVerificationTab(false);
        oopsCheck.stop();
        if (repairing) stopRepairQuietly();
        firstDraftProposal = null;
        firstDraftTurtle = "";
        repairNote = "";
        repairShown = false;
        draftFixNote = "";
        proposalApplied = false;
        reasonerRunning = false;
        reasonerResult = null;
        reasonerStamp = null;
        reasonerReviewStale = false;
        proposalSelectionRevision = 0;
        autoReasonerRevision = -1;
        showResults("tabs");
        changePreviewPanel.setProposal(null);
        graphPanel.setProposal(null);
        explanationPanel.setProposal(null);
        formalSyntaxArea.setText("No proposal selected yet.");
        refreshReviewSelection();
        refreshNav();
        context.reportStatus(wasApplied
                ? "Cleared. Your changes stay in the ontology (Edit ▸ Undo takes them out)."
                : "Draft discarded. The ontology did not change.");
    }

    private void showSettings() {
        settingsPanel.refreshChecks();
        if (settingsDialog != null) {
            settingsDialog.setVisible(true);
            settingsDialog.toFront();
            settingsPanel.scrollToTop();
            settingsShowing = true;
            markModelChecked();
            refreshSetupBar();
            return;
        }

        Window owner = SwingUtilities.getWindowAncestor(this);
        settingsDialog = new JDialog(owner, "Model & Settings",
                JDialog.ModalityType.MODELESS);
        settingsDialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        // The window's own close button saves too, as Close does.
        settingsDialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent event) {
                closeSettings();
            }
        });
        settingsDialog.setLayout(new BorderLayout());
        settingsDialog.add(settingsTour.layer(), BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton("Close");
        close.addActionListener(event -> closeSettings());
        actions.add(close);
        settingsDialog.add(actions, BorderLayout.SOUTH);
        settingsDialog.setSize(720, 620);
        settingsDialog.setLocationRelativeTo(owner);
        settingsDialog.setVisible(true);
        settingsPanel.scrollToTop();
        // Since 0.9.30: the set-up bar goes while Settings is open.
        settingsShowing = true;
        markModelChecked();
        refreshSetupBar();
    }

    /** Since 0.9.26 closing Settings also remembers the model settings for the next session. */
    private void closeSettings() {
        if (settingsTour != null && settingsTour.isActive()) settingsTour.end();
        settingsPanel.commit();
        com.example.protege.copilot.llm.SettingsMemory.save(context.llm().settings());
        // Since 0.9.28: OOPS! turned on in Settings ▸ Checks checks the draft under review straight away.
        if (activeProposal != null && !proposalApplied && oopsCheck.state() == OopsCheck.State.OFF
                && OopsConsent.allowed()) {
            oopsCheck.request(activeProposal);
        }
        refreshOntologyState();
        if (settingsDialog != null) settingsDialog.setVisible(false);
        // Since 0.9.30: still no model? The bar comes back.
        settingsShowing = false;
        refreshSetupBar();
    }

    /** Corrections are unchecked proposal rows; this callback never applies axioms. */
    private void acceptCorrectionPlan(VerificationCorrectionPlanner.Plan plan) {
        if (plan == null || !plan.isCurrent()) {
            UiUtils.showMessageDialog(this, "The verification context changed. Rerun the checks.");
            return;
        }
        showProposal(plan.proposal(), true);
        resultTabs.setSelectedIndex(0);
        context.reportStatus("Correction candidate added as UNCHECKED Change Preview row. "
                + "Select it, rerun all checks, and explicitly approve before Apply.");
    }

    /** Observe all edits to the proposal target and its imports (including Protégé Undo/Redo). */
    private void attachOntologyListener(ChangeProposal proposal) {
        if (proposal == null) return;
        observedManager = proposal.targetOntology().getOWLOntologyManager();
        observedChanges = changes -> {
            if (applyingBatch) return; // checked once after the complete Copilot Apply batch
            boolean relevant = false;
            for (OWLOntologyChange change : changes) {
                if (change.getOntology() == proposal.targetOntology()
                        || proposal.targetOntology().getImportsClosure().contains(change.getOntology())) {
                    relevant = true;
                    break;
                }
            }
            if (!relevant) return;
            SwingUtilities.invokeLater(() -> {
                if (activeProposal != proposal || applyingBatch) return;
                // Since 0.9.26: Edit ▸ Undo of the Apply brings the review back; Redo shows Applied again.
                if (proposal == lastAppliedProposal) {
                    if (proposalApplied && appliedChangesAre(false)) {
                        context.log("undo", "with", "Edit menu");
                        backToReview("Undone with Edit ▸ Undo. The changes are here to apply again.");
                        return;
                    }
                    if (!proposalApplied && appliedChangesAre(true)) {
                        proposalApplied = true;
                        reasonerResult = null;
                        reasonerStamp = null;
                        reasonerReviewStale = true;
                        verificationPanel.afterApply();
                        refreshReviewSelection();
                        showDone(proposal.selectedRowCount());
                        context.log("redo", "with", "Edit menu");
                        context.reportStatus("The changes are in your ontology again (Edit menu).");
                        return;
                    }
                }
                proposalSelectionRevision++;
                reasonerReviewStale = true;
                reasonerResult = null;
                reasonerStamp = null;
                reasonerRunning = false;
                if (proposalApplied) verificationPanel.afterApply();
                else verificationPanel.ontologyChanged();
                if (!proposalApplied) oopsCheck.request(proposal);
                refreshReviewSelection();
                if (!proposalApplied) context.reportStatus("The ontology changed, so the draft is checked again.");
            });
        };
        observedManager.addOntologyChangeListener(observedChanges);
    }

    private void detachOntologyListener() {
        if (observedManager != null && observedChanges != null)
            observedManager.removeOntologyChangeListener(observedChanges);
        observedManager = null;
        observedChanges = null;
    }

    /** Refreshes the live Protégé state shown throughout the shell. */
    public void refreshOntologyState() {
        if (activeProposal == null) graphPanel.repaint();
        chatPanel.refreshContext();
        refreshContextLine();
        refreshReviewSelection();
    }

    private void refreshContextLine() {
        StringBuilder line = new StringBuilder();
        OWLOntology ontology = context.activeOntologyOrNull();
        if (ontology == null) {
            line.append("No ontology open");
        } else {
            line.append(ontology.getClassesInSignature().size()).append(" classes · ")
                    .append(ontology.getObjectPropertiesInSignature().size()).append(" obj props · ")
                    .append(ontology.getAxiomCount()).append(" axioms");
        }
        var selected = context.selectedClassOrNull();
        if (selected != null) {
            line.append("   |   selected: ").append(context.render(selected));
        }
        String approved = context.project().approvedMethod();
        if (!approved.isEmpty()) {
            line.append("   |   method: ").append(approved);
        }
        line.append("   |   ").append(context.llm().statusLine());
        contextLine.setText(line.toString());
    }

    private void setStatus(String message) {
        status.setText(message == null || message.isEmpty() ? " " : message);
    }

    /** Protégé saved the ontology: the session (explanations, activity file) ends here. */
    public void onOntologySaved() {
        context.log("ontology_saved");
        explanationPanel.endSession();
        context.activity().endSession("ontology saved");
        context.log("session_start", "version", VERSION, "after", "ontology saved");
    }

    public void dispose() {
        dispose("view closed");
    }

    /** @param reason written into the activity log ("view closed", "start over") */
    public void dispose(String reason) {
        autoReasoner.stop();
        oopsCheck.stop();
        repairClock.stop();
        tour.stop();
        explanationPanel.endSession();
        context.activity().endSession(reason);
        detachOntologyListener();
        commitEditors();
        if (settingsDialog != null) {
            settingsDialog.dispose();
            settingsDialog = null;
        }
        if (graphWindow != null) {
            graphWindow.dispose();
            graphWindow = null;
        }
    }

    /** Since 0.9.33: whether these changes add an rdfs:label in {@code language}. */
    static boolean labelsIn(List<OWLOntologyChange> changes, String language) {
        for (OWLOntologyChange change : changes) {
            if (!change.isAddAxiom() || !(change.getAxiom() instanceof org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom)) continue;
            org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom assertion =
                    (org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom) change.getAxiom();
            if (assertion.getProperty().isLabel() && assertion.getValue().asLiteral().isPresent()
                    && language.equalsIgnoreCase(assertion.getValue().asLiteral().get().getLang())) {
                return true;
            }
        }
        return false;
    }

    // Since 0.9.35 (installing RDFLib did not check the draft again): the note "One check was
    // skipped" was written once, when the draft arrived, and only NeOn-GPT and RIGOR-Lite drafts were checked again
    // after the install. Now the draft under review is checked right after a successful install, for every method,
    // and the note is replaced by the result.
    static final String FILE_RECHECK_RUNNING = "Checking the draft's file now that RDFLib is installed…";
    static final String FILE_RECHECK_PASSED = "File check passed: the draft's file reads correctly.";
    private ChangeProposal fileRecheckProposal;
    private boolean fileRecheckRunning;
    private boolean fileRecheckPassed;
    private String fileRecheckProblem = "";

    private void recheckFileAfterInstall() {
        final ChangeProposal checked = activeProposal;
        final String turtle = generatedTurtleContext.active();
        if (checked == null || proposalApplied || turtle == null || turtle.trim().isEmpty()) return;
        fileRecheckProposal = checked;
        fileRecheckRunning = true;
        fileRecheckPassed = false;
        fileRecheckProblem = "";
        changePreviewPanel.rdflibInstallDone();
        context.log("file_recheck_start");
        new javax.swing.SwingWorker<com.example.protege.copilot.verification.RdflibSyntaxValidator.Result, Void>() {
            @Override
            protected com.example.protege.copilot.verification.RdflibSyntaxValidator.Result doInBackground() {
                return com.example.protege.copilot.verification.RdflibSyntaxValidator.validate(turtle);
            }

            @Override
            protected void done() {
                if (checked != fileRecheckProposal) return;
                fileRecheckRunning = false;
                try {
                    fileRecheckDone(get(), turtle);
                } catch (Exception error) {
                    fileRecheckProblem = "The file check couldn't run: " + error.getMessage();
                }
                context.log("file_recheck_done", "passed", fileRecheckPassed);
                changePreviewPanel.rdflibInstallDone();
                refreshReviewSelection();
            }
        }.execute();
    }

    /** The result of the check, in the words of the Quality check tab's File check line. */
    void fileRecheckDone(com.example.protege.copilot.verification.RdflibSyntaxValidator.Result rdf, String turtle) {
        fileRecheckPassed = rdf.passed();
        if (rdf.passed()) {
            fileRecheckProblem = "";
        } else if (rdf.status() == com.example.protege.copilot.verification.RdflibSyntaxValidator.Status.INVALID_TURTLE) {
            com.example.protege.copilot.verification.SyntaxErrorLocation at = rdf.location(turtle);
            String why = !at.reason().isEmpty() ? at.reason() : at.plainExplanation().isEmpty() ? at.message() : at.plainExplanation();
            fileRecheckProblem = "File check: the draft's file has a mistake at " + at.where() + ": " + why
                    + ". Protégé read the draft, but stricter tools may reject the saved file.";
        } else {
            fileRecheckProblem = "The file check couldn't run: " + rdf.detail();
        }
    }

    /** The draft's notes, with "One check was skipped" replaced once the file check has run again. */
    List<String> afterFileRecheck(ChangeProposal value, List<String> notes) {
        if (value == null || value != fileRecheckProposal) return notes;
        List<String> out = new ArrayList<>();
        for (String note : notes) {
            if (!note.contains(DraftFixes.FILE_CHECK_SKIPPED)) {
                out.add(note);
                continue;
            }
            String rest = note.replace(DraftFixes.FILE_CHECK_SKIPPED, "").trim();
            if (!rest.isEmpty()) out.add(rest);
        }
        if (fileRecheckRunning) out.add(FILE_RECHECK_RUNNING);
        else if (!fileRecheckPassed && !fileRecheckProblem.isEmpty()) out.add(fileRecheckProblem);
        return out;
    }
}
