package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.ProposalReasonerValidator;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.verification.*;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Review-only verification surface. Never applies a change. Results are revision-scoped;
 * slow local workers cannot overwrite later selections or ontology changes.
 */
final class VerificationPanel extends JPanel {
    private final VerificationReviewSession review = new VerificationReviewSession();
    private final Runnable stateChanged;
    private final Consumer<VerificationCorrectionPlanner.Plan> corrections;
    private final FindingsModel model = new FindingsModel();
    private final JTable table = new JTable(model);
    private final JTextArea detail = UiUtils.reportArea(10);
    private final JTextArea status = UiUtils.hint("No proposal: verification has not run.");
    private final JButton local = new JButton("Check syntax + OWL 2 DL");
    private final JButton reasoner;
    private String reasonerStatus = "Not run";
    private final JButton decide = new JButton("Review finding…");
    private final JButton correction = new JButton("Propose correction…");
    private final JButton save = new JButton("Save verification report…");
    private final JButton untick = new JButton("Untick rows involved");
    private final JButton choosePython = new JButton("Choose Python…");
    /** Since 0.9.27: installs RDFLib for the plugin (as install.sh does), then checks again. */
    private final JButton installRdflib = new JButton("Install RDFLib");
    /** One line per check, at the top: what passed, what failed and, in a word, why. */
    private final JPanel checklist = new JPanel(new GridLayout(0, 1, 0, 1));
    private final JLabel parseLine = checkLine("Parse");
    private final JLabel syntaxLine = checkLine("RDFLib");
    private final JLabel profileLine = checkLine("OWL 2 DL profile");
    private final JLabel reasonerLine = checkLine("Reasoner");
    private RdflibSyntaxValidator.Result rdfResult;
    private Owl2DlProfileVerifier.Result profileResult;
    private ProposalReasonerValidator.Result reasonerResult;
    private boolean reasonerRunning;
    private boolean reasonerStale;
    /** Why the reasoner said no, one row per explained problem; shown with the local findings. */
    private final List<VerificationFinding> reasonerFindings = new ArrayList<>();
    private Consumer<List<ProposedChange>> untickRows = rows -> { };
    private ChangeProposal proposal;
    private String cqs = "";
    private String generatedTurtle = "";
    private String rdflib = "Not run";
    private String profile = "Not run";
    private boolean localRunning;
    private boolean postApply;
    private int currentChecksRevision = -1;

    VerificationPanel(Runnable stateChanged, Consumer<VerificationCorrectionPlanner.Plan> corrections,
                      JButton reasonerButton) {
        this.reasoner = reasonerButton;
        this.stateChanged = stateChanged;
        this.corrections = corrections;
        setLayout(new BorderLayout(5, 5));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel header = new JPanel(new BorderLayout(4, 5));
        JLabel title = UiUtils.heading("Quality check of the selected changes  ⓘ");
        title.setToolTipText("<html><p style='width:320px'>Turtle syntax with RDFLib, the OWL 2 DL "
                + "profile with OWLAPI, and consistency with the reasoner selected in Protégé. Click a "
                + "line to see why it failed. NeOn-GPT's competency questions stay in the CQs tab; they are "
                + "not part of this check.</p></html>");
        checklist.setOpaque(false);
        for (JLabel line : new JLabel[]{parseLine, syntaxLine, profileLine, reasonerLine}) checklist.add(line);
        JPanel lines = new JPanel(new BorderLayout(0, 3));
        lines.add(title, BorderLayout.NORTH);
        lines.add(checklist, BorderLayout.CENTER);
        header.add(lines, BorderLayout.NORTH);
        // Wraps onto a second row in a narrow Protégé view instead of hiding buttons.
        JPanel buttons = new JPanel(new WrapLayout(FlowLayout.LEFT, 5, 3));
        for (JButton button : new JButton[]{local, reasoner, decide, correction, save}) buttons.add(button);

        untick.setToolTipText("Untick the proposed Change Preview rows this finding is about; "
                + "the checks then run again on what is left");
        choosePython.setToolTipText("Pick the Python interpreter that has RDFLib installed");
        choosePython.setVisible(false);
        installRdflib.setToolTipText("Install RDFLib for the plugin (needs internet), then run the checks again");
        installRdflib.setVisible(false);
        header.add(buttons, BorderLayout.CENTER);
        header.add(status, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);
        detail.setEditable(false);
        detail.setText("Select a finding to inspect its evidence and record a human decision.");
        // The actions for the selected finding sit right above its explanation.
        JPanel findingActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        findingActions.add(untick);
        findingActions.add(installRdflib);
        findingActions.add(choosePython);
        JPanel detailPane = new JPanel(new BorderLayout());
        detailPane.add(findingActions, BorderLayout.NORTH);
        detailPane.add(new JScrollPane(detail), BorderLayout.CENTER);
        JSplitPane panes = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), detailPane);
        panes.setResizeWeight(0.62);
        add(panes, BorderLayout.CENTER);
        table.setFillsViewportHeight(true);
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showSelected(); });
        local.addActionListener(e -> runLocal());
        // Since 0.9.28 OOPS! has its own tab (OopsPanel); this tab keeps the syntax, OWL 2 DL and reasoner checks.
        decide.addActionListener(e -> decideFinding());
        untick.addActionListener(e -> untickSelected());
        choosePython.addActionListener(e -> choosePython());
        installRdflib.addActionListener(e -> installRdflib());
        correction.addActionListener(e -> proposeCorrection());
        save.addActionListener(e -> saveReport());
        refresh();
    }

    VerificationReviewSession session() { return review; }

    // ------------------------------------------------------------------ since 0.9.28: read by the Checks tab

    boolean hasProposal() { return proposal != null; }
    boolean localRunning() { return localRunning; }
    /** The syntax / OWL 2 DL checks finished for the current selection. */
    boolean localDone() { return proposal != null && review.localCompleted() && currentChecksRevision == review.revision(); }
    boolean hasGeneratedTurtle() { return !generatedTurtle.trim().isEmpty(); }
    String generatedTurtle() { return generatedTurtle; }
    RdflibSyntaxValidator.Result rdfResult() { return rdfResult; }
    Owl2DlProfileVerifier.Result profileResult() { return profileResult; }
    /** Why the reasoner said no, one finding per explained problem (with the axioms involved). */
    List<VerificationFinding> reasonerProblemFindings() { return Collections.unmodifiableList(reasonerFindings); }
    /** The ticked Change Preview rows a finding is about. */
    List<ProposedChange> rowsFor(VerificationFinding finding) { return rowsInvolved(finding); }
    void saveReportNow() { saveReport(); }
    void installRdflibNow() { installRdflib(); }

    /** Since 0.9.29: told when an install has finished, true when RDFLib now loads. */
    private java.util.function.Consumer<Boolean> rdflibInstallSink = installed -> { };

    void setRdflibInstallSink(java.util.function.Consumer<Boolean> sink) {
        rdflibInstallSink = sink == null ? installed -> { } : sink;
    }

    /** The workspace unticks rows through Change Preview, so dependent rows follow. */
    void setUntickRows(Consumer<List<ProposedChange>> action) {
        untickRows = action == null ? rows -> { } : action;
    }

    /** The reasoner's verdict and its explanations, shown in the checklist and as findings. */
    void setReasonerResult(ProposalReasonerValidator.Result result, boolean running, boolean stale) {
        if (result == reasonerResult && running == reasonerRunning && stale == reasonerStale) return;
        reasonerResult = result;
        reasonerRunning = running;
        reasonerStale = stale;
        reasonerFindings.clear();
        if (result != null && !running && !stale && result.blocksApply()) {
            reasonerFindings.addAll(reasonerFindings(result));
        }
        model.fireTableDataChanged();
        refresh();
        showSelected();
    }

    private List<VerificationFinding> reasonerFindings(ProposalReasonerValidator.Result result) {
        List<VerificationFinding> out = new ArrayList<>();
        int n = 0;
        for (ReasonerExplainer.Explanation why : result.explanations()) {
            n++;
            String name = why.inconsistency() ? "" : DetachedReasonerVerifier.shortName(String.valueOf(why.subject()));
            String title = why.inconsistency() ? "The selected changes make the ontology inconsistent"
                    : "'" + name + "' can have no instances (unsatisfiable)";
            StringBuilder detail = new StringBuilder();
            detail.append("What it means: ").append(why.inconsistency()
                    ? "the axioms contradict each other, so no world can satisfy the ontology. A DL "
                      + "reasoner can infer nothing useful from an inconsistent ontology."
                    : "the axioms below together say that nothing can ever be a " + name + ". "
                      + "Usually one of them is a modeling mistake, such as a wrong superclass, a "
                      + "disjointness that is too strong, or a domain or range on the wrong class.").append("\n\n");
            if (why.axioms().isEmpty()) {
                detail.append(why.note()).append('\n');
            } else {
                detail.append(why.minimal()
                        ? "Why: these " + why.axioms().size() + " axioms together cause it. Remove or change "
                          + "any one of them and the problem disappears:\n"
                        : "Axioms involved (" + why.note() + "):\n");
                for (OWLAxiom axiom : why.axioms()) {
                    detail.append("  ").append(rowLabel(axiom)).append("  ")
                          .append(AxiomText.render(axiom)).append('\n');
                }
            }
            detail.append("\nWhat to do: decide which axiom is wrong. If it is a proposed row, click \"Leave out "
                    + "these rows\" (or untick the row in Change Preview); the checks run again. If it is already in "
                    + "the ontology, fix it in Protégé.");
            VerificationFinding finding = new VerificationFinding("Reasoner",
                    why.inconsistency() ? "REASONER-INCONSISTENT" : "REASONER-UNSAT-" + n,
                    title, detail.toString(), false, true);
            for (OWLAxiom axiom : why.axioms()) finding.relate(axiom);
            out.add(finding);
        }
        int unexplained = result.status() == ProposalReasonerValidator.Status.UNSATISFIABLE
                ? result.unsatisfiableClassCount() - result.explanations().size() : 0;
        if (out.isEmpty() || unexplained > 0) {
            List<String> names = new ArrayList<>();
            List<Object> classes = result.unsatisfiableClasses();
            for (int i = result.explanations().size(); i < classes.size() && names.size() < 30; i++) {
                names.add(DetachedReasonerVerifier.shortName(String.valueOf(classes.get(i))));
            }
            out.add(new VerificationFinding("Reasoner", out.isEmpty() ? "REASONER" : "REASONER-MORE",
                    out.isEmpty() ? result.message()
                            : unexplained + " more class(es) can have no instances",
                    (names.isEmpty() ? result.message() : "Also unsatisfiable: " + String.join(", ", names)
                            + (unexplained > names.size() ? ", …" : "") + ".")
                    + "\n\nThese are not explained one by one; they usually share a cause with the "
                    + "explained ones (for example a subclass of an unsatisfiable class). Fix those first "
                    + "and run the reasoner again.", false, true));
        }
        return out;
    }

    /** "[row 4 · proposed]" or "[already in the ontology]" for an axiom of an explanation. */
    private String rowLabel(OWLAxiom axiom) {
        List<Integer> rows = rowNumbers(axiom);
        return rows.isEmpty() ? "[already in the ontology]" : "[row " + rows.get(0) + " · proposed]";
    }

    /** 1-based Change Preview rows whose additions include this axiom. */
    private List<Integer> rowNumbers(Object axiom) {
        List<Integer> out = new ArrayList<>();
        if (proposal == null || !(axiom instanceof OWLAxiom)) return out;
        OWLAxiom plain = ((OWLAxiom) axiom).getAxiomWithoutAnnotations();
        List<ProposedChange> changes = proposal.changes();
        for (int i = 0; i < changes.size(); i++) {
            for (OWLOntologyChange change : changes.get(i).ontologyChanges()) {
                if (change.isAddAxiom() && change.getAxiom().getAxiomWithoutAnnotations().equals(plain)) {
                    out.add(i + 1);
                    break;
                }
            }
        }
        return out;
    }

    /** The ticked proposed rows a finding is about. */
    private List<ProposedChange> rowsInvolved(VerificationFinding finding) {
        List<ProposedChange> out = new ArrayList<>();
        if (finding == null || proposal == null || postApply) return out;
        for (Object axiom : finding.related()) {
            for (int row : rowNumbers(axiom)) {
                ProposedChange change = proposal.changes().get(row - 1);
                if (change.isSelected() && !out.contains(change)) out.add(change);
            }
        }
        return out;
    }

    private void untickSelected() {
        List<ProposedChange> rows = rowsInvolved(selectedFinding());
        if (rows.isEmpty()) return;
        List<Integer> numbers = new ArrayList<>();
        for (ProposedChange row : rows) numbers.add(proposal.changes().indexOf(row) + 1);
        int answer = UiUtils.showConfirmDialog(this, "Untick Change Preview row(s) " + numbers
                        + "?\n\nRows that use an entity these rows declare are unticked too. Nothing "
                        + "changes in Protégé; tick them again in Change Preview to bring them back.",
                "Untick rows involved", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) untickRows.accept(rows);
    }

    /** Since 0.9.29: the changing words while RDFLib installs, for the Quality check's file line; "" otherwise. */
    private long installStarted;
    private final javax.swing.Timer installTick = new javax.swing.Timer(1000, event -> installTicked());

    private void installTicked() {
        stateChanged.run();
    }

    String installingText() {
        return installStarted == 0 ? "" : Working.textAt(Working.INSTALL, (System.currentTimeMillis() - installStarted) / 1000);
    }

    private void installRdflib() {
        if (installStarted != 0) return;
        installRdflib.setEnabled(false);
        installRdflib.setText("Installing…");
        installStarted = System.currentTimeMillis();
        installTick.start();
        stateChanged.run();
        new javax.swing.SwingWorker<com.example.protege.copilot.verification.RdflibInstaller.Outcome, Void>() {
            @Override
            protected com.example.protege.copilot.verification.RdflibInstaller.Outcome doInBackground() {
                return com.example.protege.copilot.verification.RdflibInstaller.install();
            }

            @Override
            protected void done() {
                installStarted = 0;
                installTick.stop();
                installRdflib.setEnabled(true);
                installRdflib.setText("Install RDFLib");
                String message;
                boolean ok;
                try {
                    com.example.protege.copilot.verification.RdflibInstaller.Outcome outcome = get();
                    ok = outcome.installed();
                    message = outcome.message();
                } catch (Exception e) {
                    ok = false;
                    message = "the install stopped unexpectedly.";
                }
                if (ok && !RdflibSyntaxValidator.isAvailable() && !RdflibSyntaxValidator.chosenPython().isEmpty()) {
                    RdflibSyntaxValidator.setChosenPython(RdflibSyntaxValidator.privatePython());
                }
                boolean installed = ok && RdflibSyntaxValidator.isAvailable();
                if (installed) {
                    invalidateAndCheck();
                } else {
                    UiUtils.showMessageDialog(VerificationPanel.this, "Couldn't install RDFLib: " + message
                            + "\n\nThe draft is checked without it; Apply lists that this check was skipped.",
                            "Install RDFLib", JOptionPane.INFORMATION_MESSAGE);
                }
                rdflibInstallSink.accept(installed);
            }
        }.execute();
    }

    private void choosePython() {
        String current = RdflibSyntaxValidator.pythonInUse();
        Object[] options = {"Choose interpreter…", "Back to automatic", "Cancel"};
        int choice = UiUtils.showOptionDialog(this,
                "The RDFLib check runs: " + current + "\n\nPick a Python 3 that has RDFLib, for example "
                        + "/opt/homebrew/bin/python3 after\n  " + RdflibSyntaxValidator.installCommand()
                        + "\nThe choice is kept for later sessions. COPILOT_PYTHON, if set, still wins.",
                "Python for the RDFLib check", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, options, options[0]);
        if (choice == 1) {
            RdflibSyntaxValidator.setChosenPython("");
        } else if (choice == 0) {
            JFileChooser chooser = new JFileChooser(new java.io.File(current).getParentFile());
            chooser.setDialogTitle("Python 3 interpreter with RDFLib");
            chooser.setFileHidingEnabled(false);
            if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            RdflibSyntaxValidator.setChosenPython(chooser.getSelectedFile().getAbsolutePath());
        } else {
            return;
        }
        invalidateAndCheck();
    }

    /** The workspace owns the reasoner action, but its status appears beside the checks. */
    void setReasonerStatus(String message) {
        reasonerStatus = message == null ? "Not run" : message;
        if (table.getSelectedRow() < 0) showSelected();
    }

    void setProposal(ChangeProposal next, String generatedCqs, String turtle) {
        proposal = next;
        cqs = generatedCqs == null ? "" : generatedCqs;
        generatedTurtle = turtle == null ? "" : turtle;
        postApply = false;
        invalidateAndCheck();
    }

    void selectionChanged() { invalidateAndCheck(); }
    void ontologyChanged() { invalidateAndCheck(); }

    /** After Apply, do not reuse the old selected-proposal result or expert decisions. */
    void afterApply() {
        if (proposal == null) return;
        postApply = true;
        invalidateAndCheck();
    }

    boolean blocksApply() {
        if (proposal == null || localRunning || !review.localCompleted()
                || currentChecksRevision != review.revision()) return true;
        return review.pendingDecisions() > 0;
    }

    /** True while the syntax / OWL 2 DL checks are running. */
    boolean isChecking() {
        return localRunning;
    }

    /** The findings Apply lists before it changes anything: problems first, then checks that could not run. */
    List<VerificationFinding> warnings() {
        List<VerificationFinding> out = new ArrayList<>();
        for (VerificationFinding f : review.findings()) if (f.blocksApproval()) out.add(f);
        for (VerificationFinding f : review.findings()) {
            if (!f.blocksApproval() && f.advisory() && "RDFLib".equals(f.category())) out.add(f);
        }
        return out;
    }

    /** Only a current, completed local review may enable a warned fallback Apply. */
    boolean readyForInformedOverride() {
        return proposal != null && !postApply && !localRunning
                && review.localCompleted() && currentChecksRevision == review.revision();
    }

    String applyGateDetail() {
        if (localRunning) return "Local verification is still running.";
        if (!review.localCompleted() || currentChecksRevision != review.revision())
            return "Run and finish OWL 2 DL and RDFLib (for generated Turtle) checks.";
        if (review.pendingDecisions() != 0)
            return "Resolve blocking local verification findings.";
        return "Local verification is current.";
    }

    private void invalidateAndCheck() {
        review.invalidate();
        localRunning = false;
        currentChecksRevision = -1;
        rdflib = "Not run";
        profile = "Not run";
        rdfResult = null;
        profileResult = null;
        model.fireTableDataChanged();
        refresh();
        showSelected();
        stateChanged.run();
        if (proposal != null && proposal.selectedOwlChangeCount() > 0) runLocal();
    }

    private static final class LocalOutcome {
        private final List<VerificationFinding> findings = new ArrayList<>();
        private String owl = "NOT VERIFIED";
        private String rdf = "Not applicable (no generated Turtle)";
        private Owl2DlProfileVerifier.Result profile;
        private RdflibSyntaxValidator.Result rdfResult;
    }

    /** Asynchronous: OWLAPI profile, CQ matching and Python process never block the UI thread. */
    private void runLocal() {
        if (proposal == null || localRunning) return;
        final int revision = review.revision();
        final ChangeProposal checked = proposal;
        final String turtle = generatedTurtle;
        final boolean applied = postApply;
        localRunning = true;
        refresh(); stateChanged.run();
        new SwingWorker<LocalOutcome, Void>() {
            @Override protected LocalOutcome doInBackground() {
                LocalOutcome result = new LocalOutcome();
                try {
                    OWLOntology snapshot = applied
                            ? DetachedOntologySnapshot.currentOntology(checked.targetOntology())
                            : DetachedOntologySnapshot.selectedProposal(checked);
                    Owl2DlProfileVerifier.Result owl = Owl2DlProfileVerifier.check(snapshot);
                    result.profile = owl;
                    result.owl = owl.status() + ": " + owl.detail();
                    result.findings.addAll(owl.findings());
                    if (owl.status() == Owl2DlProfileVerifier.Status.ERROR)
                        result.findings.add(new VerificationFinding("OWL 2 DL profile", "PROFILE-ERROR",
                                "Formal verification did not complete", owl.detail(), false, true));
                    if (!turtle.trim().isEmpty()) {
                        RdflibSyntaxValidator.Result rdf = RdflibSyntaxValidator.validate(turtle);
                        result.rdfResult = rdf;
                        result.rdf = rdf.status() + ": " + rdf.detail();
                        if (!rdf.passed()) result.findings.add(rdflibFinding(rdf, turtle));
                    }
                } catch (Exception ex) {
                    result.findings.add(new VerificationFinding("Verification failure", "LOCAL-ERROR",
                            "Could not construct or verify detached ontology", String.valueOf(ex), false, true));
                    result.owl = "FAILED: " + ex;
                }
                return result;
            }
            @Override protected void done() {
                if (checked != proposal || revision != review.revision() || applied != postApply) return;
                localRunning = false;
                try {
                    LocalOutcome result = get();
                    profile = result.owl;
                    rdflib = result.rdf;
                    profileResult = result.profile;
                    rdfResult = result.rdfResult;
                    if (review.setLocalResults(revision, result.findings)) currentChecksRevision = revision;
                } catch (Exception ex) {
                    profile = "FAILED: " + ex;
                    review.setLocalResults(revision, Collections.singletonList(new VerificationFinding(
                            "Verification failure", "LOCAL-ERROR", "Local checks failed", String.valueOf(ex), false, true)));
                    currentChecksRevision = revision;
                }
                model.fireTableDataChanged();
                refresh(); showSelected(); stateChanged.run();
            }
        }.execute();
    }

    /** The RDFLib result as a finding that says where the error is and how to fix it. */
    static VerificationFinding rdflibFinding(RdflibSyntaxValidator.Result rdf, String turtle) {
        if (rdf.status() == RdflibSyntaxValidator.Status.INVALID_TURTLE) {
            SyntaxErrorLocation at = rdf.location(turtle);
            return new VerificationFinding("RDFLib", "RDFLIB-ERROR",
                    "Turtle syntax error at " + at.where(),
                    "RDFLib, a stricter Turtle reader than the one in Protégé, rejects the generated "
                    + "Turtle, so other tools may reject the saved file too.\n\n" + at.describe(),
                    false, true);
        }
        if (rdf.status() == RdflibSyntaxValidator.Status.UNAVAILABLE) {
            return new VerificationFinding("RDFLib", "RDFLIB-ERROR",
                    "The RDFLib syntax check could not run",
                    "Python used: " + RdflibSyntaxValidator.pythonInUse() + "\n" + rdf.detail()
                    + "\n\nHow to fix it: install RDFLib for that Python by running, in Terminal,\n  "
                    + RdflibSyntaxValidator.installCommand()
                    + "\nor click \"Choose Python…\" to pick an interpreter that already has it (Protégé "
                    + "started from the Dock does not see your shell's PATH). Then click \"Check syntax + "
                    + "OWL 2 DL\" again.", false, false, true);
        }
        // Since 0.9.26 a check that could not run is a note, not a blocker: it says nothing about the draft.
        return new VerificationFinding("RDFLib", "RDFLIB-ERROR",
                "Generated Turtle syntax was not verified",
                rdf.status() + ": " + rdf.detail(), false, false, true);
    }

    private VerificationFinding selectedFinding() {
        int index = table.getSelectedRow();
        return index < 0 ? null : findingAt(index);
    }

    /** Local findings first, then the reasoner's. */
    private VerificationFinding findingAt(int index) {
        int local = review.findings().size();
        if (index < local) return review.findings().get(index);
        index -= local;
        return index < reasonerFindings.size() ? reasonerFindings.get(index) : null;
    }

    private int findingCount() {
        return review.findings().size() + reasonerFindings.size();
    }

    /** Selects the first finding of a check, when the user clicks its checklist line. */
    private void selectCategory(String category) {
        for (int i = 0; i < findingCount(); i++) {
            if (category.equals(findingAt(i).category())) {
                table.getSelectionModel().setSelectionInterval(i, i);
                table.scrollRectToVisible(table.getCellRect(i, 0, true));
                return;
            }
        }
        table.clearSelection();
        showSelected();
    }

    private JLabel checkLine(String category) {
        JLabel label = new JLabel(" ");
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.setToolTipText("Click to show the details");
        label.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { selectCategory(category); }
        });
        return label;
    }

    private void showSelected() {
        VerificationFinding finding = selectedFinding();
        detail.setText(finding == null ? "Verification details\n\nOWL 2 DL: " + profile + "\nRDFLib: " + rdflib
                + "\n" + reasonerStatus
                + "\n\nClick a line above, or select a finding, to see why it failed and what to do." :
                (finding.advisory() ? "Advisory CQ — optional review (not an Apply blocker).\n\n" : "")
                + finding.category() + " / " + finding.code() + "\n" + finding.title()
                        + "\n\n" + finding.detail() + "\n\nDecision: " + finding.decision()
                        + "\nJustification: " + finding.justification());
        detail.setCaretPosition(0);
        // A table selection changes button availability; update controls immediately.
        refresh();
    }

    private void decideFinding() {
        VerificationFinding f = selectedFinding();
        if (f == null) return;
        if (f.hardBlock()) {
            UiUtils.showMessageDialog(this, "Formal/technical failures cannot be waived. Correct the ontology and rerun."
                    + (rowsInvolved(f).isEmpty() ? "" : "\n\"Untick rows involved\" excludes the proposed rows it is about."));
            return;
        }
        Object selected = UiUtils.showInputDialog(this, "Select an expert decision:", "Review " + f.code(),
                JOptionPane.QUESTION_MESSAGE, null,
                new Object[]{VerificationFinding.Decision.ACCEPTED_WITH_REASON,
                        VerificationFinding.Decision.NOT_APPLICABLE,
                        VerificationFinding.Decision.NEEDS_CORRECTION,
                        VerificationFinding.Decision.UNRESOLVED}, f.decision());
        if (!(selected instanceof VerificationFinding.Decision)) return;
        VerificationFinding.Decision choice = (VerificationFinding.Decision) selected;
        String reason = choice == VerificationFinding.Decision.UNRESOLVED ? "" : UiUtils.showInputDialog(
                this, "Explain your decision with modeling evidence:", "Expert justification", JOptionPane.QUESTION_MESSAGE);
        if (reason == null && choice != VerificationFinding.Decision.UNRESOLVED) return;
        try { f.decide(choice, reason); model.fireTableDataChanged(); showSelected(); refresh(); stateChanged.run(); }
        catch (IllegalArgumentException ex) { UiUtils.showMessageDialog(this, ex.getMessage()); }
    }

    /** Explicit expert-specified removal or named-class subclass axiom; never LLM auto-repair. */
    private void proposeCorrection() {
        VerificationFinding f = selectedFinding();
        if (proposal == null || f == null || postApply) return;
        if (reasonerFindings.contains(f)) {
            UiUtils.showMessageDialog(this, "Reasoner findings are corrected by unticking or editing the "
                    + "axioms the explanation lists (\"Untick rows involved\"), not by a correction row.");
            return;
        }
        if (!f.hardBlock() && f.decision() != VerificationFinding.Decision.NEEDS_CORRECTION) {
            UiUtils.showMessageDialog(this, "First mark this finding NEEDS_CORRECTION with justification.");
            return;
        }
        Object op = UiUtils.showInputDialog(this, "Choose a candidate correction:",
                "Correction to " + f.code(), JOptionPane.QUESTION_MESSAGE, null,
                new Object[]{"Remove an asserted axiom", "Add a subclass axiom"}, "Remove an asserted axiom");
        if (op == null) return;
        OWLAxiom axiom;
        VerificationCorrectionPlanner.Operation operation;
        try {
            if (String.valueOf(op).startsWith("Remove")) {
                List<OWLAxiom> asserted = new ArrayList<>(proposal.targetOntology().getAxioms());
                asserted.sort(Comparator.comparing(Object::toString));
                if (asserted.size() > 400) asserted = asserted.subList(0, 400);
                if (asserted.isEmpty()) throw new IllegalArgumentException("No locally asserted axioms to remove.");
                Object choice = UiUtils.showInputDialog(this, "Choose the exact asserted axiom:",
                        "Remove axiom", JOptionPane.QUESTION_MESSAGE, null, asserted.toArray(), asserted.get(0));
                if (!(choice instanceof OWLAxiom)) return;
                axiom = (OWLAxiom) choice;
                operation = VerificationCorrectionPlanner.Operation.REMOVE;
            } else {
                List<OWLClass> classes = new ArrayList<>(proposal.targetOntology().getClassesInSignature());
                classes.sort(Comparator.comparing(c -> c.getIRI().toString()));
                if (classes.size() < 2) throw new IllegalArgumentException("At least two declared classes are needed.");
                Object sub = UiUtils.showInputDialog(this, "Select subclass:", "Add subclass relationship",
                        JOptionPane.QUESTION_MESSAGE, null, classes.toArray(), classes.get(0));
                if (!(sub instanceof OWLClass)) return;
                Object sup = UiUtils.showInputDialog(this, "Select superclass:", "Add subclass relationship",
                        JOptionPane.QUESTION_MESSAGE, null, classes.toArray(), classes.get(1));
                if (!(sup instanceof OWLClass)) return;
                if (sub.equals(sup)) throw new IllegalArgumentException("Subclass and superclass must differ.");
                axiom = proposal.targetOntology().getOWLOntologyManager().getOWLDataFactory()
                        .getOWLSubClassOfAxiom((OWLClass) sub, (OWLClass) sup);
                operation = VerificationCorrectionPlanner.Operation.ADD;
            }
            String rationale = UiUtils.showInputDialog(this,
                    "Explain how this specific axiom change addresses " + f.code() + ":", "Correction rationale", JOptionPane.QUESTION_MESSAGE);
            if (rationale == null) return;
            VerificationCorrectionPlanner.Edit edit = new VerificationCorrectionPlanner.Edit(
                    operation, f.category(), f.code(), axiom, rationale);
            VerificationCorrectionPlanner.Plan plan = VerificationCorrectionPlanner.prepare(
                    proposal, review, review.revision(), Collections.singletonList(edit));
            corrections.accept(plan); // The review workspace shows UNCHECKED correction rows.
        } catch (Exception ex) {
            UiUtils.showMessageDialog(this, String.valueOf(ex.getMessage()), "Correction not prepared", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void saveReport() {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File("ontology-verification.txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try { Files.write(chooser.getSelectedFile().toPath(), reportText().getBytes(StandardCharsets.UTF_8)); }
        catch (Exception ex) { UiUtils.showMessageDialog(this, String.valueOf(ex), "Report save failed", JOptionPane.ERROR_MESSAGE); }
    }

    String reportText() {
        StringBuilder report = new StringBuilder("Verification report\n");
        report.append("Proposal: ").append(proposal == null ? "None" : proposal.title()).append('\n');
        report.append("Revision: ").append(review.revision()).append(" / Post-apply: ").append(postApply).append('\n');
        report.append("OWL 2 DL: ").append(profile).append("\nRDFLib: ").append(rdflib).append('\n');
        report.append("Reasoner: ").append(reasonerStatus).append('\n');
        if (reasonerResult != null && !reasonerStale && !reasonerResult.explanationText().isEmpty()) {
            report.append(reasonerResult.explanationText()).append('\n');
        }
        report.append("External pitfall scanning: deferred (not performed in this build).\n");
        report.append("Local completed: ").append(review.localCompleted()).append(" / Gate: ").append(applyGateDetail()).append("\n\n");
        List<VerificationFinding> all = new ArrayList<>(review.findings());
        all.addAll(reasonerFindings);
        for (VerificationFinding f : all) report.append(f.category()).append(" / ").append(f.code())
                .append("\n").append(f.title()).append("\nEvidence: ").append(f.detail())
                .append("\nDecision: ").append(f.decision()).append("\nJustification: ").append(f.justification()).append("\n\n");
        return report.toString();
    }

    private void refresh() {
        long blocking = review.pendingDecisions() + reasonerFindings.size();
        status.setText((postApply ? "After Apply (changes are in Protégé) · " : "")
                // Since 0.9.27 findings no longer block Apply (Apply lists them), so they are not called blocking.
                + (blocking == 0 ? "No findings." : "Findings: " + blocking
                   + ". Select one to see why and what to do."));
        boolean available = proposal != null;
        local.setEnabled(available && !localRunning);
        decide.setEnabled(available && table.getSelectedRow() >= 0);
        correction.setEnabled(available && !postApply && table.getSelectedRow() >= 0);
        save.setEnabled(available);
        untick.setVisible(available && !rowsInvolved(selectedFinding()).isEmpty());
        choosePython.setVisible(rdfResult != null && rdfResult.status() == RdflibSyntaxValidator.Status.UNAVAILABLE);
        installRdflib.setVisible(choosePython.isVisible());
        refreshChecklist();
    }

    private void refreshChecklist() {
        if (proposal == null) {
            parseLine.setText(line("○", UiUtils.MUTED, "Parse", "no proposal yet"));
            syntaxLine.setText(" ");
            profileLine.setText(" ");
            reasonerLine.setText(" ");
            return;
        }
        parseLine.setText(line("✓", OK, "Parse (OWLAPI)", generatedTurtle.trim().isEmpty()
                ? "changes built directly, no generated Turtle" : "the generated Turtle was read"));
        if (localRunning) {
            syntaxLine.setText(line("…", UiUtils.MUTED, "Turtle syntax (RDFLib)", "running"));
        } else if (generatedTurtle.trim().isEmpty()) {
            syntaxLine.setText(line("○", UiUtils.MUTED, "Turtle syntax (RDFLib)", "not applicable: no generated Turtle"));
        } else if (rdfResult == null) {
            syntaxLine.setText(line("○", UiUtils.MUTED, "Turtle syntax (RDFLib)", "not run yet"));
        } else if (rdfResult.passed()) {
            syntaxLine.setText(line("✓", OK, "Turtle syntax (RDFLib)", rdfResult.triples() + " triples read"));
        } else if (rdfResult.status() == RdflibSyntaxValidator.Status.INVALID_TURTLE) {
            SyntaxErrorLocation at = rdfResult.location(generatedTurtle);
            syntaxLine.setText(line("✗", BAD, "Turtle syntax (RDFLib)", "error at " + at.where() + ": "
                    + (!at.reason().isEmpty() ? at.reason()
                       + (at.plainExplanation().isEmpty() ? "" : ". " + at.plainExplanation())
                       : at.plainExplanation().isEmpty() ? at.message() : at.plainExplanation())));
        } else {
            syntaxLine.setText(line("!", WARN, "Turtle syntax (RDFLib)",
                    rdfResult.status() == RdflibSyntaxValidator.Status.UNAVAILABLE
                    ? "could not run: RDFLib not found for " + RdflibSyntaxValidator.pythonInUse() + "; click for how to fix"
                    : rdfResult.detail()));
        }
        if (localRunning) {
            profileLine.setText(line("…", UiUtils.MUTED, "OWL 2 DL profile", "running"));
        } else if (profileResult == null) {
            profileLine.setText(line("○", UiUtils.MUTED, "OWL 2 DL profile", "not run yet"));
        } else if (profileResult.passed()) {
            profileLine.setText(line("✓", OK, "OWL 2 DL profile", "no violations"));
        } else if (profileResult.status() == Owl2DlProfileVerifier.Status.VIOLATIONS) {
            String first = profileResult.findings().isEmpty() ? "" : profileResult.findings().get(0).title();
            profileLine.setText(line("✗", BAD, "OWL 2 DL profile", profileResult.violationCount()
                    + " violation(s)" + (first.isEmpty() ? "" : ", e.g. " + first)));
        } else {
            profileLine.setText(line("!", WARN, "OWL 2 DL profile", "could not run: " + profileResult.detail()));
        }
        reasonerLine.setText(reasonerLineText());
    }

    private String reasonerLineText() {
        String name = "Reasoner";
        if (reasonerRunning) return line("…", UiUtils.MUTED, name, "running, then explaining any problem it finds");
        if (reasonerStale) return line("○", WARN, name, "result outdated: run \"Check with Protégé reasoner\" again");
        if (reasonerResult == null) return line("○", UiUtils.MUTED, name, "not run yet: click \"Check with Protégé reasoner\"");
        switch (reasonerResult.status()) {
            case CONSISTENT:
                return line("✓", OK, name, "consistent, and every named class can have instances");
            case INCONSISTENT:
                return line("✗", BAD, name, "inconsistent: the axioms contradict each other; click to see which");
            case UNSATISFIABLE: {
                List<String> names = new ArrayList<>();
                for (Object cls : reasonerResult.unsatisfiableClasses()) {
                    if (names.size() < 3) names.add(DetachedReasonerVerifier.shortName(String.valueOf(cls)));
                }
                return line("✗", BAD, name, reasonerResult.unsatisfiableClassCount()
                        + " class(es) can have no instances: " + String.join(", ", names)
                        + (reasonerResult.unsatisfiableClassCount() > names.size() ? ", …" : "")
                        + "; click to see why");
            }
            case UNAVAILABLE:
                return line("!", WARN, name, "no reasoner selected: Reasoner ▸ HermiT in Protégé's menu, then check");
            default:
                return line("!", WARN, name, reasonerResult.message());
        }
    }

    /** A FlowLayout whose preferred height counts the rows it wraps into. */
    static final class WrapLayout extends FlowLayout {
        WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }

        @Override public Dimension preferredLayoutSize(Container target) { return size(target, true); }

        @Override public Dimension minimumLayoutSize(Container target) {
            Dimension minimum = size(target, false);
            minimum.width -= getHgap() + 1;
            return minimum;
        }

        private Dimension size(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                Container sized = target;
                while (sized.getSize().width == 0 && sized.getParent() != null) sized = sized.getParent();
                int width = sized.getSize().width == 0 ? Integer.MAX_VALUE : sized.getSize().width;
                Insets insets = target.getInsets();
                int maxWidth = width - (insets.left + insets.right + getHgap() * 2);
                int rowWidth = 0;
                int rowHeight = 0;
                int totalWidth = 0;
                int totalHeight = 0;
                for (Component component : target.getComponents()) {
                    if (!component.isVisible()) continue;
                    Dimension d = preferred ? component.getPreferredSize() : component.getMinimumSize();
                    if (rowWidth + d.width > maxWidth && rowWidth > 0) {
                        totalWidth = Math.max(totalWidth, rowWidth);
                        totalHeight += rowHeight + getVgap();
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    rowWidth += d.width + getHgap();
                    rowHeight = Math.max(rowHeight, d.height);
                }
                totalWidth = Math.max(totalWidth, rowWidth);
                totalHeight += rowHeight;
                return new Dimension(totalWidth + insets.left + insets.right + getHgap() * 2,
                        totalHeight + insets.top + insets.bottom + getVgap() * 2);
            }
        }
    }

    private static final Color OK = new Color(35, 110, 55);
    private static final Color BAD = new Color(150, 35, 35);
    private static final Color WARN = UiUtils.WARN_FG;

    private static String line(String mark, Color color, String check, String text) {
        String hex = String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
        String shown = text == null ? "" : text.replace('\n', ' ');
        if (shown.length() > 180) shown = shown.substring(0, 180) + "…";
        return "<html><font color='" + hex + "'><b>" + mark + "</b></font>&nbsp; <b>" + escape(check)
                + ":</b> " + escape(shown) + "</html>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private final class FindingsModel extends AbstractTableModel {
        // Since 0.9.26 no finding blocks Apply: Apply lists them once and asks.
        private final String[] columns = {"Category", "Code", "Finding", "Decision", "Warning"};
        @Override public int getRowCount() { return findingCount(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int col) { return columns[col]; }
        @Override public Object getValueAt(int row, int col) {
            VerificationFinding f = findingAt(row);
            switch (col) {
                case 0: return f.category();
                case 1: return f.code();
                case 2: return f.title();
                case 3: return f.advisory() && f.decision() == VerificationFinding.Decision.UNRESOLVED
                        ? "OPTIONAL (unreviewed)" : f.decision();
                default: return f.blocksApproval() ? "Yes" : "No (note)";
            }
        }
    }
}
