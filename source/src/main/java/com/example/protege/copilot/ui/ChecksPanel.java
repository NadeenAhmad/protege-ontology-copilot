package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.ProposalReasonerValidator;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.verification.DetachedReasonerVerifier;
import com.example.protege.copilot.verification.Owl2DlProfileVerifier;
import com.example.protege.copilot.verification.RdflibSyntaxValidator;
import com.example.protege.copilot.verification.SyntaxErrorLocation;
import com.example.protege.copilot.verification.VerificationFinding;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Since 0.9.28: the review's "Checks" tab, replacing Verification and Pitfalls (OOPS!). One line per check, each with
 * ✓ / ⚠ / ✗, one plain sentence and the buttons that fix it; selecting a line shows what it means below, with the
 * technical text behind a toggle. No decisions, written reasons or manual re-check buttons: the checks run by
 * themselves.
 *
 * <p>Which lines: NeOn-GPT and RIGOR-Lite (as their papers have them): the file check, OWL's rules and the reasoner;
 * NeOn-GPT and Ontogenia: OOPS!. The checks themselves are unchanged (VerificationPanel is the engine).</p>
 */
final class ChecksPanel extends JPanel {
    static final Color OK = new Color(35, 110, 55);
    static final Color BAD = new Color(165, 35, 35);
    static final Color WARN = new Color(150, 90, 0);
    private static final Color SELECTED = new Color(225, 236, 252);

    enum Status {
        OK("✓", ChecksPanel.OK), WARN("⚠", ChecksPanel.WARN), BAD("✗", ChecksPanel.BAD),
        RUNNING("…", UiUtils.MUTED), NONE("○", UiUtils.MUTED);

        final String mark;
        final Color color;

        Status(String mark, Color color) {
            this.mark = mark;
            this.color = color;
        }
    }

    /** One check: its state in one sentence, what it means, the technical text, and its buttons. */
    /**
     * Since 0.9.32 (point 18): every line starts with the same result words: "Passed", "Found problems", "Couldn't run"
     * (the sentence then says why or what). OOPS!'s "important or minor pitfalls" are found problems, not a failed run.
     */
    static String resultWord(Line line) {
        switch (line.status) {
            case OK: return "Passed";
            case BAD: return "Found problems";
            case WARN: return "oops".equals(line.key) && line.sentence.matches("(?s).*\\d.*(mistake|pitfall).*")
                    ? "Found problems" : "Couldn't run";
            default: return "";
        }
    }

    /** The sentence with its result word in front, unless it already starts with it. */
    static String withResult(Line line) {
        String word = resultWord(line);
        if (word.isEmpty() || line.sentence.startsWith(word)) return line.sentence;
        return word + ": " + line.sentence;
    }

    static final class Line {
        final String key;
        final Status status;
        final String title;
        final String sentence;
        final String detail;
        final String technical;
        final List<JButton> buttons = new ArrayList<>();

        Line(String key, Status status, String title, String sentence, String detail, String technical) {
            this.key = key;
            this.status = status;
            this.title = title;
            this.sentence = sentence;
            this.detail = detail == null ? "" : detail;
            this.technical = technical == null ? "" : technical;
        }

        Line button(String text, String tip, Runnable action) {
            JButton b = new JButton(text);
            b.setToolTipText(tip);
            b.addActionListener(event -> action.run());
            buttons.add(b);
            return this;
        }

        boolean problem() {
            return status == Status.BAD || status == Status.WARN;
        }

        String signature() {
            StringBuilder s = new StringBuilder(key).append('|').append(status).append('|').append(sentence);
            for (JButton b : buttons) s.append('|').append(b.getText());
            return s.toString();
        }

        /** "OWL rules: hasLocation is a link …" for Apply's list. */
        String asWarning() {
            return title + ": " + sentence;
        }
    }

    /** What the Checks tab reads and does (the workspace). */
    interface Source {
        ChangeProposal proposal();
        boolean applied();
        /** NeOn-GPT and RIGOR-Lite: the file check, OWL's rules and the reasoner. */
        boolean coreChecks();
        VerificationPanel engine();
        boolean reasonerRunning();
        /** The reasoner check will start by itself in a moment. */
        boolean reasonerPending();
        ProposalReasonerValidator.Result reasonerResult();
        /** "hasLocation" when the reasoner checked the draft without that property's rows, "" otherwise. */
        String reasonerLeftOut();
        boolean oopsApplies();
        OopsCheck oops();
        /** Critical OOPS! pitfalls NeOn-GPT can fix now (0: no button). */
        int repairable();
        void repair();
        List<String> plainProblems();
        List<ChangePreviewPanel.Fix> fixes();
        /** IRIs of properties used both as a link and as a value (their OWL 2 DL findings repeat the problem). */
        Set<String> brokenProperties();
        /** Untick these rows and show Change Preview. */
        void leaveOut(List<ProposedChange> rows);
        /** Since 0.9.29: how long the reasoner has been running, for changing words on its line. */
        default long reasonerSeconds() { return 0; }
        /** Since 0.9.29: classes and properties the draft uses but never declares (0: no "Declare them"). */
        default int undeclared() { return 0; }
        /** Since 0.9.29: adds the missing declarations to the draft (Undo the fix takes them out again). */
        default void declareUndeclared() { }
    }

    private final Source source;
    private final OopsPanel oopsPanel;
    private final JPanel rowsBox = new JPanel();
    private final JTextArea detail = UiUtils.reportArea(8);
    private final JButton technicalToggle = new JButton("Show technical details");
    private final JButton saveReport = new JButton("Save report…");
    private final CardLayout detailCards = new CardLayout();
    private final JPanel detailPanel = new JPanel(detailCards);
    private final JLabel title = UiUtils.heading("Ontology draft quality check  ⓘ"); // Since 0.9.32 (user's name); was "Quality check of the draft"
    private List<Line> lines = new ArrayList<>();
    private String shownSignature = "";
    private String selectedKey = "";
    private boolean technicalShown;

    ChecksPanel(Source source, OopsPanel oopsPanel) {
        super(new BorderLayout(5, 5));
        this.source = source;
        this.oopsPanel = oopsPanel;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        title.setToolTipText("<html><p style='width:320px'>The checks run by themselves when the draft arrives and "
                + "whenever you tick or untick rows. Apply lists what they found before anything changes.</p></html>");
        // Since 0.9.33: a click on the ⓘ opens this text (it was hover only).
        UiUtils.infoOnClick(title, "Ontology draft quality check");
        rowsBox.setLayout(new BoxLayout(rowsBox, BoxLayout.Y_AXIS));
        rowsBox.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.setOpaque(false);
        top.add(title, BorderLayout.NORTH);
        top.add(rowsBox, BorderLayout.CENTER);

        technicalToggle.setToolTipText("The checkers' own words, for experts");
        technicalToggle.addActionListener(event -> {
            technicalShown = !technicalShown;
            showDetail();
        });
        saveReport.setToolTipText("Save these checks as a text file");
        saveReport.addActionListener(event -> source.engine().saveReportNow());
        JPanel textCard = new JPanel(new BorderLayout(0, 4));
        JPanel textButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        textButtons.add(technicalToggle);
        textButtons.add(saveReport);
        textCard.add(textButtons, BorderLayout.NORTH);
        detail.setEditable(false);
        textCard.add(UiUtils.scroll(detail), BorderLayout.CENTER);
        detailPanel.add(textCard, "text");
        detailPanel.add(oopsPanel, "oops");

        // The lines take what they need, but at most 60 % of the height (then they scroll), so the details below
        // always keep room: at laptop size, two lines with buttons left the details only three lines.
        JScrollPane linesScroll = new JScrollPane(top, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getPreferredSize() {
                Dimension wanted = super.getPreferredSize();
                int cap = Math.max(170, (int) (ChecksPanel.this.getHeight() * 0.6));
                return new Dimension(wanted.width, Math.min(wanted.height, cap));
            }
        };
        linesScroll.setBorder(null);
        linesScroll.getVerticalScrollBar().setUnitIncrement(16);
        add(linesScroll, BorderLayout.NORTH);
        add(detailPanel, BorderLayout.CENTER);
        refresh();
    }

    /** Rebuilds the lines when something changed (cheap when nothing did: every second while OOPS! runs). */
    void refresh() {
        lines = build();
        StringBuilder sig = new StringBuilder();
        for (Line l : lines) sig.append(l.signature()).append('\n');
        if (!sig.toString().equals(shownSignature)) {
            shownSignature = sig.toString();
            if (find(selectedKey) == null) selectedKey = defaultKey();
            rowsBox.removeAll();
            for (Line line : lines) rowsBox.add(row(line));
            rowsBox.add(Box.createVerticalGlue());
            rowsBox.revalidate();
            rowsBox.repaint();
        }
        saveReport.setVisible(source.coreChecks());
        showDetail();
        oopsPanel.refresh();
    }

    /** The lines Apply lists: every check that found something or could not run. */
    List<Line> problems() {
        List<Line> out = new ArrayList<>();
        for (Line l : build()) if (l.problem()) out.add(l);
        return out;
    }

    int problemCount() {
        int n = 0;
        for (Line l : lines) if (l.problem()) n++;
        return n;
    }

    /** Shows one check's details (e.g. "oops" after a repair). */
    void select(String key) {
        if (find(key) != null) {
            selectedKey = key;
            shownSignature = "";
            refresh();
        }
    }

    String selectedKey() { return selectedKey; }

    List<Line> lines() { return lines; }

    private String defaultKey() {
        for (Line l : lines) if (l.status == Status.BAD) return l.key;
        for (Line l : lines) if (l.status == Status.WARN) return l.key;
        return lines.isEmpty() ? "" : lines.get(0).key;
    }

    private Line find(String key) {
        for (Line l : lines) if (l.key.equals(key)) return l;
        return null;
    }

    private void showDetail() {
        Line line = find(selectedKey);
        if (line != null && "oops".equals(line.key)) {
            detailCards.show(detailPanel, "oops");
            return;
        }
        detailCards.show(detailPanel, "text");
        if (line == null) {
            detail.setText(source.proposal() == null ? "No draft to check." : "");
            technicalToggle.setVisible(false);
            return;
        }
        technicalToggle.setVisible(!line.technical.isEmpty());
        technicalToggle.setText(technicalShown ? "Hide technical details" : "Show technical details");
        String text = line.title + ": " + withResult(line) + (line.detail.isEmpty() ? "" : "\n\n" + line.detail);
        if (technicalShown && !line.technical.isEmpty()) text += "\n\n— Technical details —\n" + line.technical;
        detail.setText(text);
        detail.setCaretPosition(0);
    }

    private JPanel row(Line line) {
        JPanel row = new JPanel(new BorderLayout(8, 2));
        boolean selected = line.key.equals(selectedKey);
        row.setBackground(selected ? SELECTED : Color.WHITE);
        row.setOpaque(true);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiUtils.HAIRLINE),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel mark = new JLabel(line.status.mark);
        mark.setForeground(line.status.color);
        mark.setFont(mark.getFont().deriveFont(Font.BOLD, mark.getFont().getSize2D() + 2f));
        mark.setPreferredSize(new Dimension(18, mark.getPreferredSize().height));
        mark.setVerticalAlignment(JLabel.TOP);
        JPanel words = new JPanel(new BorderLayout(0, 1));
        words.setOpaque(false);
        JLabel name = new JLabel(line.title);
        name.setFont(name.getFont().deriveFont(Font.BOLD));
        JTextArea sentence = UiUtils.hint(withResult(line));
        sentence.setForeground(line.problem() ? line.status.color : new Color(40, 44, 48));
        sentence.setOpaque(false);
        words.add(name, BorderLayout.NORTH);
        words.add(sentence, BorderLayout.CENTER);
        if (!line.buttons.isEmpty()) {
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 1));
            buttons.setOpaque(false);
            for (JButton b : line.buttons) {
                b.setMargin(new java.awt.Insets(1, 8, 1, 8));
                buttons.add(b);
            }
            words.add(buttons, BorderLayout.SOUTH);
        }
        row.add(mark, BorderLayout.WEST);
        row.add(words, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height + 40));
        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                select(line.key);
            }
        };
        row.addMouseListener(click);
        sentence.addMouseListener(click);
        name.addMouseListener(click);
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return row;
    }

    // ------------------------------------------------------------------ the lines

    private List<Line> build() {
        List<Line> out = new ArrayList<>();
        ChangeProposal proposal = source.proposal();
        if (proposal == null) return out;
        if (source.coreChecks()) {
            VerificationPanel engine = source.engine();
            if (proposal.selectedOwlChangeCount() == 0 && !source.applied()) {
                // Nothing to check: say so (the reasoner said "Checking…" for ever here).
                String none = "Nothing is ticked: tick rows in Change Preview to check them.";
                if (engine.hasGeneratedTurtle()) out.add(new Line("file", Status.NONE, "File check", none, "", ""));
                out.add(new Line("rules", Status.NONE, "OWL rules check", none, "", ""));
                out.add(new Line("reasoner", Status.NONE, "Reasoner check", none, "", ""));
            } else {
                if (engine.hasGeneratedTurtle()) out.add(fileLine(engine));
                out.add(rulesLine(engine));
                out.add(reasonerLine(engine));
            }
        }
        if (source.oopsApplies()) out.add(oopsLine(source.oops()));
        return out;
    }

    private Line fileLine(VerificationPanel engine) {
        String name = "File check";
        RdflibSyntaxValidator.Result rdf = engine.rdfResult();
        if (engine.localRunning()) return new Line("file", Status.RUNNING, name, "Checking…", "", "");
        if (rdf == null) return new Line("file", Status.NONE, name, "Not checked yet.", "", "");
        if (rdf.passed()) {
            return new Line("file", Status.OK, name, "The file reads correctly.",
                    "RDFLib, a strict reader of Turtle files, read the generated file (" + rdf.triples() + " triples).",
                    rdf.detail());
        }
        if (rdf.status() == RdflibSyntaxValidator.Status.INVALID_TURTLE) {
            SyntaxErrorLocation at = rdf.location(engine.generatedTurtle());
            String why = !at.reason().isEmpty() ? at.reason() : at.plainExplanation().isEmpty() ? at.message() : at.plainExplanation();
            return new Line("file", Status.BAD, name, "The file has a mistake at " + at.where() + ": " + why + ".",
                    "Protégé read the draft, but RDFLib, a stricter reader, does not, so other tools may reject the saved "
                            + "file too.\n\n" + at.describe(), rdf.detail());
        }
        // Since 0.9.29 the line counts along while RDFLib installs (the button only said "Installing…").
        if (!engine.installingText().isEmpty()) {
            return new Line("file", Status.RUNNING, name, engine.installingText(), "", "");
        }
        if (rdf.status() == RdflibSyntaxValidator.Status.UNAVAILABLE) {
            return new Line("file", Status.WARN, name,
                    "RDFLib isn't installed, so the draft's file wasn't checked for small typos.",
                    ChangePreviewPanel.RDFLIB_INFO + " Without it this check is skipped; you can still apply the draft.",
                    "Python used: " + RdflibSyntaxValidator.pythonInUse() + "\n" + rdf.detail())
                    .button("Install RDFLib", "Installs RDFLib for the plugin (needs internet)", engine::installRdflibNow);
        }
        return new Line("file", Status.WARN, name, "Couldn't run.", "", rdf.detail());
    }

    private Line rulesLine(VerificationPanel engine) {
        String name = "OWL rules check"; // Since 0.9.32: one name per check (point 18)
        Owl2DlProfileVerifier.Result profile = engine.profileResult();
        if (engine.localRunning()) return new Line("rules", Status.RUNNING, name, "Checking…", "", "");
        List<String> problems = source.plainProblems();
        if (profile == null && problems.isEmpty()) return new Line("rules", Status.NONE, name, "Not checked yet.", "", "");
        if (profile != null && profile.status() == Owl2DlProfileVerifier.Status.ERROR && problems.isEmpty()) {
            return new Line("rules", Status.WARN, name, "Couldn't run.", "", profile.detail());
        }
        Set<String> broken = source.brokenProperties();
        List<VerificationFinding> other = new ArrayList<>();
        if (profile != null) {
            for (VerificationFinding f : profile.findings()) {
                boolean repeat = false;
                for (String iri : broken) {
                    if (f.detail().contains(iri)) {
                        repeat = true;
                        break;
                    }
                }
                if (!repeat) other.add(f);
            }
        }
        if (problems.isEmpty() && other.isEmpty()) {
            return new Line("rules", Status.OK, name, "The draft follows OWL's rules (OWL 2 DL).", "", "");
        }
        int count = problems.size() + other.size();
        String sentence = !problems.isEmpty() ? problems.get(0)
                : (other.size() == 1 ? "One part breaks OWL's rules: " : other.size() + " parts break OWL's rules, e.g. ")
                  + lowerFirst(withoutCode(other.get(0).title())) + ".";
        if (count > 1 && !problems.isEmpty()) sentence += " (" + (count - 1) + " more below)";
        StringBuilder meaning = new StringBuilder();
        StringBuilder technical = new StringBuilder();
        for (int i = 1; i < problems.size(); i++) meaning.append("• ").append(problems.get(i)).append('\n');
        List<ChangePreviewPanel.Fix> fixList = source.applied() ? new ArrayList<>() : source.fixes();
        if (!fixList.isEmpty()) {
            String n = fixList.get(0).name;
            meaning.insert(0, "What to do: click \"Keep " + n + " as link\" if it should point to another thing (its "
                    + "value range is taken out), or \"Keep " + n + " as value\" if it holds text, a number or a date. "
                    + "The draft is checked again; Undo the fix (in Change Preview) brings it back.\n\n");
        }
        List<ProposedChange> rows = new ArrayList<>();
        for (VerificationFinding f : other) {
            meaning.append("• ").append(withoutCode(f.title())).append(firstParagraph(f.detail())).append('\n');
            technical.append(f.code()).append(": ").append(f.title()).append('\n').append(f.detail()).append("\n\n");
            for (ProposedChange r : engine.rowsFor(f)) if (!rows.contains(r)) rows.add(r);
        }
        if (profile != null && profile.status() == Owl2DlProfileVerifier.Status.VIOLATIONS && other.isEmpty()) {
            technical.append(profile.violationCount()).append(" OWL 2 DL violation(s), all from the problem above:\n");
            for (VerificationFinding f : profile.findings()) technical.append(f.title()).append('\n').append(f.detail()).append("\n\n");
        }
        int undeclared = source.applied() ? 0 : source.undeclared();
        if (undeclared > 0) {
            // Since 0.9.29: the most common OWL 2 DL slip of the models has a one-click fix.
            meaning.insert(0, "What to do: click \"Declare them\". The draft uses " + undeclared + " name"
                    + (undeclared == 1 ? "" : "s") + " (a class or a property) without saying what "
                    + (undeclared == 1 ? "it is" : "they are") + "; OWL requires that. The draft is checked again, and "
                    + "Undo the fix (in Change Preview) takes it back.\n\n");
        }
        if (!rows.isEmpty()) {
            meaning.append("\nWhat to do: decide which part is wrong. \"Leave out these rows\" unticks the rows it is "
                    + "about; Change Preview shows them, and ticking them again brings them back.");
        }
        Line line = new Line("rules", Status.BAD, name, sentence, meaning.toString().trim(), technical.toString().trim());
        if (undeclared > 0) {
            line.button("Declare them (" + undeclared + ")", "Says in the draft what each name is (a class or a property), "
                    + "as OWL requires", source::declareUndeclared);
        }
        List<ChangePreviewPanel.Fix> fixes = fixList;
        if (!fixes.isEmpty()) {
            ChangePreviewPanel.Fix fix = fixes.get(0);
            line.button("Keep " + fix.name + " as link", fix.name + " stays a link to another thing; its value-side parts go",
                    fix.asLink);
            line.button("Keep " + fix.name + " as value", fix.name + " becomes a value (text, number or date)", fix.asValue);
        }
        if (!rows.isEmpty() && !source.applied()) {
            line.button("Leave out these rows", "Untick the " + rows.size() + " row(s) this is about; Change Preview shows them",
                    () -> source.leaveOut(rows));
        }
        return line;
    }

    private Line reasonerLine(VerificationPanel engine) {
        String name = "Reasoner check";
        String leftOut = source.reasonerLeftOut();
        String without = leftOut.isEmpty() ? "" : " Checked without the rows about " + leftOut + " (see OWL rules).";
        if (source.reasonerRunning()) {
            return new Line("reasoner", Status.RUNNING, name, Working.textAt(Working.CHECK, source.reasonerSeconds()), "", "");
        }
        ProposalReasonerValidator.Result result = source.reasonerResult();
        if (result == null) {
            if (source.reasonerPending()) return new Line("reasoner", Status.RUNNING, name, "Checking…", "", "");
            // Since 0.9.29 the applied ontology is checked by itself; this shows only if that check could not run.
            return source.applied() ? new Line("reasoner", Status.NONE, name, "Not checked after Apply.", "", "")
                    : new Line("reasoner", Status.NONE, name, "Waits for the other checks.", "", "");
        }
        switch (result.status()) {
            case CONSISTENT:
                return new Line("reasoner", Status.OK, name, "No contradictions, and every class can have members." + without,
                        source.applied() ? "The reasoner (HermiT, or the one chosen in Protégé) checked your ontology "
                                + "after Apply."
                                : "The reasoner (HermiT, or the one chosen in Protégé) checked the draft with your ontology.",
                        "");
            case INCONSISTENT:
            case UNSATISFIABLE: {
                List<ProposedChange> rows = new ArrayList<>();
                StringBuilder meaning = new StringBuilder();
                for (VerificationFinding f : engine.reasonerProblemFindings()) {
                    meaning.append(f.title()).append("\n").append(f.detail()).append("\n\n");
                    for (ProposedChange r : engine.rowsFor(f)) if (!rows.contains(r)) rows.add(r);
                }
                String sentence;
                if (result.status() == ProposalReasonerValidator.Status.INCONSISTENT) {
                    sentence = "The draft contradicts itself.";
                } else {
                    List<String> names = new ArrayList<>();
                    for (Object cls : result.unsatisfiableClasses()) {
                        if (names.size() < 3) names.add(DetachedReasonerVerifier.shortName(String.valueOf(cls)));
                    }
                    int n = result.unsatisfiableClassCount();
                    sentence = (n == 1 ? "1 class can" : n + " classes can") + " never have members: "
                            + String.join(", ", names) + (n > names.size() ? ", …" : "") + ".";
                }
                Line line = new Line("reasoner", Status.BAD, name, sentence + without, meaning.toString().trim(),
                        result.message());
                if (!rows.isEmpty() && !source.applied()) {
                    line.button("Leave out these rows", "Untick the " + rows.size()
                            + " row(s) behind it; Change Preview shows them", () -> source.leaveOut(rows));
                }
                return line;
            }
            case UNAVAILABLE:
                return new Line("reasoner", Status.WARN, name, "No reasoner is installed in Protégé, so this check was skipped.",
                        "", result.message());
            default:
                return new Line("reasoner", Status.WARN, name, "The check failed, so it was skipped." + without,
                        "", result.message());
        }
    }

    private Line oopsLine(OopsCheck oops) {
        String name = "Modeling mistakes check (OOPS!)";
        switch (oops.state()) {
            case OFF:
                return new Line("oops", Status.NONE, name, "Off: drafts are not sent to the OOPS! service. Check now "
                        + "checks this draft once; Model & Settings ▸ Ontology draft quality check turns it on for every draft.", "", "")
                        .button("Check now", "Send this draft to the OOPS! service (oops.linkeddata.es) once", oops::checkNow);
            case WAITING:
            case RUNNING: {
                long s = oops.state() == OopsCheck.State.RUNNING ? oops.seconds() : 0;
                // Since 0.9.29 the words change too, not only the seconds.
                return new Line("oops", Status.RUNNING, name, Working.textAt(OopsCheck.RUNNING_WORDS, s)
                        + (oops.large() ? " Your ontology is large, so this can take a few minutes." : ""),
                        "", "").button("Skip", "Stop the check; you can apply without it", oops::skip);
            }
            case FAILED:
                return new Line("oops", Status.WARN, name, "Couldn't check this draft: " + oops.failure() + ".", "", "")
                        .button("Try again", "Send the draft to OOPS! again", oops::checkNow);
            case SKIPPED:
                return new Line("oops", Status.NONE, name, "Skipped.", "", "")
                        .button("Check now", "Check this draft with OOPS!", oops::checkNow);
            case TOO_LARGE:
                return new Line("oops", Status.WARN, name, "Your ontology is too large for OOPS! (over 3 MB), so it was "
                        + "not sent.", "", "");
            case DONE: {
                int[] n = oops.counts();
                int loops = oops.loops().size();
                Status status = n[0] > 0 ? Status.BAD : n[1] + loops > 0 ? Status.WARN : Status.OK;
                String sentence;
                if (status == Status.OK) {
                    sentence = n[2] == 0 ? "No common mistakes found."
                            : "No serious mistakes; " + n[2] + " minor " + (n[2] == 1 ? "one" : "ones") + " to look at.";
                } else {
                    List<String> parts = new ArrayList<>();
                    if (n[0] > 0) parts.add(n[0] + " critical");
                    if (n[1] + loops > 0) parts.add((n[1] + loops) + " important");
                    if (n[2] > 0) parts.add(n[2] + " minor");
                    sentence = String.join(", ", parts) + " pitfall" + (n[0] + n[1] + n[2] + loops == 1 ? "" : "s")
                            + " (a hint to look at, not always a mistake).";
                }
                Line line = new Line("oops", status, name, sentence, "", "");
                int fixable = source.repairable();
                if (fixable > 0) {
                    line.button("Ask NeOn-GPT to fix the critical ones (" + fixable + ")",
                            "One model call, about a minute; you can stop it. Nothing changes until you apply.",
                            source::repair);
                }
                return line;
            }
            default:
                return new Line("oops", Status.NONE, name, "Nothing to check.", "", "");
        }
    }

    /** "A data property is used but never declared" from "… declared (UseOfUndeclaredDataProperty)": the code is technical. */
    static String withoutCode(String title) {
        return title == null ? "" : title.replaceAll("\\s*\\([A-Z][A-Za-z0-9]+\\)\\s*$", "");
    }

    private static String lowerFirst(String s) {
        return s == null || s.isEmpty() ? "" : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** ": An axiom uses a data property that has no declaration." from "What it means: …" in a finding's detail. */
    private static String firstParagraph(String detail) {
        if (detail == null) return "";
        int at = detail.indexOf("What it means:");
        if (at < 0) return "";
        String rest = detail.substring(at + "What it means:".length()).trim();
        int end = rest.indexOf('\n');
        return " — " + (end < 0 ? rest : rest.substring(0, end));
    }
}
