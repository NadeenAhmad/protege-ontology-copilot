package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.NeonAutoRepair;
import com.example.protege.copilot.analysis.NeonGptGenerator;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.verification.AxiomText;
import org.semanticweb.owlapi.model.OWLAxiom;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a NeOn-GPT run looks like to the user: the plan before it starts, a live list of
 * stages while it runs, the competency-question checkpoint, and the report afterwards.
 * Presentation only; the stages and prompts are {@link NeonGptGenerator}'s.
 */
final class NeonRunView {

    private NeonRunView() { }

    // ------------------------------------------------------------------ live board

    /** The stages of one run, with their state, timing and output. Used on the EDT only. */
    static final class Board {
        private final List<String> names;
        private final String model;
        private final String title;
        private final long[] started;
        private final long[] took;
        private final String[] output;
        private final boolean[] reused;
        private final long runStart = System.currentTimeMillis();
        private int running = -1;
        private String reviewNote = "";
        private final List<Integer> lineToStage = new ArrayList<>();

        Board(List<String> names, String model) {
            this(names, model, "NeOn-GPT");
        }

        /** @param title the method shown in the header, e.g. "RIGOR-Lite"; its stages are then tables */
        Board(List<String> names, String model, String title) {
            this.names = new ArrayList<>(names);
            this.model = model == null ? "" : model;
            this.title = title;
            started = new long[names.size()];
            took = new long[names.size()];
            output = new String[names.size()];
            reused = new boolean[names.size()];
        }

        void started(String name) {
            int index = names.indexOf(name.replace(" (compact retry)", ""));
            if (index < 0) return;
            if (started[index] == 0) started[index] = System.currentTimeMillis();
            running = index;
        }

        void done(String name, String text, boolean fromStoppedRun) {
            if (NeonGptGenerator.CQ_REVIEWED_STAGE.equals(name)) {
                reviewNote = fromStoppedRun ? "your reviewed CQs, kept from the stopped run"
                        : "you edited the CQs; later stages use your version";
                return;
            }
            int index = names.indexOf(name);
            if (index < 0) return;
            output[index] = text;
            reused[index] = fromStoppedRun;
            took[index] = started[index] == 0 ? 0 : System.currentTimeMillis() - started[index];
            if (running == index) running = -1;
        }

        void review(String note) {
            reviewNote = note == null ? "" : note;
        }

        int finishedCount() {
            int count = 0;
            for (String text : output) if (text != null) count++;
            return count;
        }

        /** The stage a line of {@link #render} shows, or -1. */
        int stageAtLine(int line) {
            return line >= 0 && line < lineToStage.size() ? lineToStage.get(line) : -1;
        }

        String name(int index) { return names.get(index); }

        String output(int index) { return index >= 0 && index < output.length ? output[index] : null; }

        String render(long now, boolean active) {
            lineToStage.clear();
            StringBuilder out = new StringBuilder();
            boolean tables = !"NeOn-GPT".equals(title);
            line(out, -1, title + " · " + model + " · " + finishedCount() + " of " + names.size()
                    + (tables ? " tables done · " : " stages done · ") + clock(now - runStart));
            line(out, -1, "");
            for (int i = 0; i < names.size(); i++) {
                String mark;
                String time = "";
                if (output[i] != null) {
                    mark = "✓";
                    time = reused[i] ? "kept from the stopped run" : clock(took[i]);
                } else if (i == running && active) {
                    mark = "▶";
                    time = "running " + clock(now - started[i]);
                } else {
                    mark = "○";
                }
                String label = mark + " " + (i + 1) + ". " + names.get(i);
                line(out, i, label + pad(label, 50) + time);
                if (i == 1 && !reviewNote.isEmpty()) line(out, -1, "     ↳ CQ review: " + reviewNote);
            }
            line(out, -1, "");
            String unit = tables ? "table" : "stage";
            line(out, -1, active ? "Click a finished " + unit + " (✓) to read what happened. Stop keeps the finished "
                    + unit + "s; Run again offers to resume." : "Click a finished " + unit + " (✓) to read what happened.");
            return out.toString();
        }

        private void line(StringBuilder out, int stage, String text) {
            out.append(text).append('\n');
            lineToStage.add(stage);
        }
    }

    static String clock(long millis) {
        long seconds = Math.max(0, millis / 1000);
        return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
    }

    private static String pad(String text, int width) {
        StringBuilder out = new StringBuilder("  ");
        for (int i = text.length(); i < width; i++) out.append(' ');
        return out.toString();
    }

    // ------------------------------------------------------------------ run plan

    /** What the user chose in the run-plan dialog. */
    static final class Plan {
        final boolean reviewCqs;
        final boolean resume;

        Plan(boolean reviewCqs, boolean resume) {
            this.reviewCqs = reviewCqs;
            this.resume = resume;
        }
    }

    /** The text of the run plan: stages, calls, checks and cost notice. */
    static String planText(NeonGptGenerator.Request request, LlmSettings settings) {
        List<String> stages = NeonGptGenerator.stageNames(request.hasReuse());
        StringBuilder out = new StringBuilder();
        out.append("NeOn-GPT makes ").append(stages.size()).append(" model calls, one per stage, in order")
           .append(request.hasReuse() ? " (one of them integrates your ontology to reuse)" : "")
           .append(". Each stage receives the outputs of the earlier ones:\n");
        for (int i = 0; i < stages.size(); i++) {
            out.append("   ").append(i + 1).append(". ").append(stages.get(i)).append('\n');
        }
        out.append("\nUp to two more calls if a full-Turtle stage hits the output limit (one compact "
                + "retry for each of the last two stages).\n")
           .append("Afterwards the draft is checked (Turtle syntax, OWL 2 DL, reasoner). If a check "
                + "fails, up to two repair calls are made, with the reasons.\n")
           // Since 0.9.28: OOPS! is one of the checks (with the user's yes); it repairs nothing by itself.
           .append("In step 4, OOPS! also looks for common modeling mistakes, if you agreed (Model & Settings ▸ Ontology draft quality check).\n")
           .append("Nothing changes in Protégé until you apply the changes in step 4.\n\n")
           .append("Provider: ").append(settings.provider().label()).append(" · model ")
           .append(settings.model()).append(" · max output tokens ").append(settings.maxOutputTokens());
        if (!settings.isLocalEndpoint()) {
            out.append("\nA hosted provider receives your project text and may charge for the tokens.");
        }
        if (settings.maxOutputTokens() < 8192) {
            out.append("\n\nMax output tokens is ").append(settings.maxOutputTokens())
               .append(": full-Turtle stages may be cut off. 8,192 or more is recommended (Settings).");
        }
        return out.toString();
    }

    /**
     * One dialog before the run: the plan, the CQ checkpoint (on by default), and, after a
     * stopped run with the same inputs, resume or start over. Null when cancelled.
     */
    static Plan askRunPlan(Component parent, NeonGptGenerator.Request request, LlmSettings settings,
                           int savedStages, String savedWhen) {
        return askRunPlan(parent, request, settings, savedStages, savedWhen, null);
    }

    /** Since 0.9.27 with {@code context}: a missing RDFLib is said up front, with Install; Run always works. */
    static Plan askRunPlan(Component parent, NeonGptGenerator.Request request, LlmSettings settings,
                           int savedStages, String savedWhen, CopilotContext context) {
        JTextArea plan = UiUtils.reportArea(14);
        plan.setText(planText(request, settings));
        plan.setCaretPosition(0);
        JCheckBox review = new JCheckBox("Pause after the competency questions so I can review and edit "
                + "them (recommended)", true);
        review.setToolTipText("<html><p style='width:320px'>The NeOn methodology validates the "
                + "requirements and their competency questions with domain experts before "
                + "conceptualization. The run waits for you after stage 2.</p></html>");
        JPanel options = new JPanel(new GridLayout(0, 1, 0, 2));
        options.add(review);
        JRadioButton resume = new JRadioButton();
        JRadioButton fresh = new JRadioButton();
        if (savedStages > 0) {
            int total = request.stageCount();
            resume.setText("Resume: keep the " + savedStages + " finished stage(s) of the stopped run"
                    + (savedWhen == null || savedWhen.isEmpty() ? "" : " (" + savedWhen + ")")
                    + ", then make " + Math.max(0, total - savedStages) + " call(s)");
            fresh.setText("Start over: all " + total + " calls");
            resume.setSelected(true);
            ButtonGroup group = new ButtonGroup();
            group.add(resume);
            group.add(fresh);
            options.add(resume);
            options.add(fresh);
        }
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(UiUtils.scroll(plan), BorderLayout.CENTER);
        panel.add(options, BorderLayout.SOUTH);
        int height = savedStages > 0 ? 420 : 380;
        if (context != null) {
            // Since 0.9.32 the OOPS! and file-check lines are always here, on or off, each with
            // its button, so a check can be turned on (or off) right before the run. Run always works.
            JPanel notes = new JPanel();
            notes.setLayout(new javax.swing.BoxLayout(notes, javax.swing.BoxLayout.Y_AXIS));
            height += oopsNotice(notes, panel, context);
            RdflibSetup rdflib = new RdflibSetup(context, FILE_CHECK_MISSING, "NeOn-GPT will run without this check.");
            rdflib.refresh();
            notes.add(rdflib);
            height += 44;
            if (!com.example.protege.copilot.analysis.ProposalReasonerValidator.reasonerAvailable(context.modelManager())) {
                notes.add(notice("⚠ No reasoner is installed in Protégé, so NeOn-GPT will run without the reasoner "
                        + "check.", null));
                height += 34;
            }
            panel.add(notes, BorderLayout.NORTH);
        }
        panel.setPreferredSize(new Dimension(620, height));
        Object[] buttons = {"▶ Run NeOn-GPT", "Cancel"};
        int answer = UiUtils.showOptionDialog(parent, panel, "Run NeOn-GPT",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]);
        if (answer != 0) return null;
        return new Plan(review.isSelected(), savedStages > 0 && resume.isSelected());
    }

    private static final String WORDS = "notice.words";

    /** One warning line for the run window, with an optional button on its right. */
    static JPanel notice(String text, javax.swing.JButton button) {
        JPanel line = new JPanel(new BorderLayout(10, 0));
        line.setOpaque(false);
        line.setBorder(new javax.swing.border.EmptyBorder(4, 0, 4, 0));
        JTextArea words = UiUtils.hint(text);
        words.setColumns(36);
        words.setForeground(text.startsWith("⚠") ? UiUtils.WARN_FG : UiUtils.MUTED);
        line.add(words, BorderLayout.CENTER);
        line.putClientProperty(WORDS, words);
        if (button != null) {
            JPanel holder = new JPanel(new BorderLayout());
            holder.setOpaque(false);
            holder.add(button, BorderLayout.NORTH);
            line.add(holder, BorderLayout.EAST);
        }
        return line;
    }

    /** Since 0.9.32 (user's wording): the run window's OOPS! line in each state. */
    static final String OOPS_ON = "✓ OOPS! will check the draft (sends it to oops.linkeddata.es)";
    static final String OOPS_OFF = "OOPS! is off";
    static final String OOPS_NOT_ASKED = "OOPS! isn't on yet; you'll be asked when the draft is ready";
    /** Since 0.9.32 (user's wording): the file-check line when RDFLib is missing (installed: RdflibSetup.READY). */
    static final String FILE_CHECK_MISSING = "The file check isn't installed, so NeOn-GPT will run without it.";
    static final java.awt.Color OK_GREEN = new java.awt.Color(35, 110, 55);
    /** Tests: answers "does the OOPS! service answer?" instead of asking the real service. */
    static volatile java.util.function.BooleanSupplier reachableForTests;

    /**
     * The OOPS! line of the run windows (NeOn-GPT, Ontogenia). Since 0.9.32 it is always there and switches both
     * ways: "✓ OOPS! will check the draft … [Turn off]", "OOPS! is off [Turn on]", or not asked yet [Turn on]. The
     * same line changes its words, so the window doesn't grow (in 0.9.28, OK and Cancel were pushed out of
     * sight). When on, it also checks in the background whether the service answers and adds a line if not.
     * Returns the height it added now.
     */
    static int oopsNotice(JPanel notes, JPanel panel, CopilotContext context) {
        javax.swing.JButton toggle = new javax.swing.JButton("Turn on");
        JPanel line = notice(OOPS_OFF, toggle);
        JTextArea words = (JTextArea) line.getClientProperty(WORDS);
        Runnable show = () -> {
            OopsConsent.Answer answer = OopsConsent.get();
            boolean on = answer == OopsConsent.Answer.YES;
            words.setText(on ? OOPS_ON : answer == OopsConsent.Answer.NO ? OOPS_OFF : OOPS_NOT_ASKED);
            words.setForeground(on ? OK_GREEN : UiUtils.MUTED);
            toggle.setText(on ? "Turn off" : "Turn on");
            toggle.setToolTipText(on
                    ? "Don't send this draft to OOPS!; you can turn it on again here or in Model & Settings"
                    : "Check drafts with the OOPS! service (oops.linkeddata.es). It sends the draft with your "
                    + "ontology; you can turn it off again here or in Model & Settings ▸ Ontology draft quality check.");
            notes.revalidate();
            notes.repaint();
        };
        toggle.addActionListener(event -> {
            boolean turnOn = OopsConsent.get() != OopsConsent.Answer.YES;
            OopsConsent.set(turnOn);
            context.log("oops_consent", "answer", turnOn ? "yes" : "no", "where", "run window");
            show.run();
        });
        show.run();
        notes.add(line);
        if (OopsConsent.get() == OopsConsent.Answer.YES) {
            new javax.swing.SwingWorker<Boolean, Void>() {
                @Override
                protected Boolean doInBackground() {
                    java.util.function.BooleanSupplier fake = reachableForTests;
                    return fake != null ? fake.getAsBoolean()
                            : com.example.protege.copilot.verification.OopsVerificationClient.reachable(5000);
                }

                @Override
                protected void done() {
                    boolean up;
                    try {
                        up = get();
                    } catch (Exception e) {
                        up = false;
                    }
                    if (up) return;
                    notes.add(notice("⚠ The OOPS! service can't be reached right now, so the draft won't be checked "
                            + "for common modeling mistakes.", null));
                    if (notes.getParent() == null) panel.add(notes, BorderLayout.NORTH);
                    Dimension size = panel.getPreferredSize();
                    panel.setPreferredSize(new Dimension(size.width, size.height + 36));
                    java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(panel);
                    if (window != null) window.pack();
                    panel.revalidate();
                    panel.repaint();
                }
            }.execute();
        }
        return 40;
    }

    // ------------------------------------------------------------------ CQ checkpoint

    /**
     * The checkpoint after stage 2. Shows the requirements the model wrote and its CQs,
     * editable. Returns the CQs to continue with, or null to stop the run here.
     */
    static String reviewCqs(Component parent, String requirements, String cqs) {
        // Since 0.9.29 the model's requirements are shown formatted, not as raw Markdown ("**Purpose:**").
        MarkdownPane spec = new MarkdownPane();
        spec.setMarkdown(requirements == null || requirements.trim().isEmpty()
                ? "(requirements not available)" : requirements.trim());
        spec.setCaretPosition(0);
        JTextArea questions = UiUtils.textArea(10);
        questions.setText(cqs);
        questions.setCaretPosition(0);
        JLabel count = new JLabel();
        Runnable recount = () -> count.setText(countQuestions(questions.getText())
                + " question(s). Each must end with '?'; one per line.");
        recount.run();
        questions.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { recount.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { recount.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { recount.run(); }
        });
        JPanel top = new JPanel(new BorderLayout(0, 4));
        // Since 0.9.29 in plain words (was "NeOn methodology checkpoint: … validated before conceptualization").
        top.add(UiUtils.hint("Below are the questions your ontology should be able to answer, as the model wrote them. "
                + "Edit, delete or add questions, one per line; NeOn-GPT builds the ontology from exactly these. "
                + "Here first: what the model understood from Purpose & scope."), BorderLayout.NORTH);
        top.add(UiUtils.scroll(spec), BorderLayout.CENTER);
        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        JLabel title = UiUtils.heading("Competency questions (editable)");
        bottom.add(title, BorderLayout.NORTH);
        bottom.add(UiUtils.scroll(questions), BorderLayout.CENTER);
        bottom.add(count, BorderLayout.SOUTH);
        JPanel panel = new JPanel(new GridLayout(2, 1, 0, 8));
        panel.add(top);
        panel.add(bottom);
        panel.setPreferredSize(new Dimension(660, 520));
        Object[] buttons = {"Continue with these CQs", "Stop here"};
        while (true) {
            int answer = UiUtils.showOptionDialog(parent, panel, "Review the competency questions (stage 2 of NeOn-GPT)",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]);
            if (answer != 0) return null;
            if (countQuestions(questions.getText()) > 0) return questions.getText().trim();
            UiUtils.showMessageDialog(parent, "Keep at least one question ending with '?', or choose Stop here.",
                    "No competency questions", JOptionPane.WARNING_MESSAGE);
        }
    }

    static int countQuestions(String text) {
        int count = 0;
        for (String line : (text == null ? "" : text).split("\n")) if (line.trim().endsWith("?")) count++;
        return count;
    }

    // ------------------------------------------------------------------ report

    /** The step-4 report: run summary, checks and repair log, notes, and every stage's output. */
    static String report(NeonGptGenerator.Result result, NeonAutoRepair.Outcome repair, String model,
                         boolean resumed, Path trace, Path original, String integrityNote,
                         boolean showingOriginal, String coverage) {
        StringBuilder out = new StringBuilder();
        int reusedCount = 0;
        out.append("NeOn-GPT run · ").append(model).append(" · ").append(result.stages().size())
           .append(" stage outputs").append(resumed ? " (resumed after a stop: finished stages were kept)" : "")
           .append('\n');
        out.append("Competency questions: generated by the model")
           .append(result.cqsEditedByUser() ? ", then edited by you at the checkpoint" : "").append('\n');
        if (trace != null) out.append("Stage trace file: ").append(trace).append('\n');
        if (original != null) out.append("Raw model output: ").append(original).append('\n');

        out.append("\nAUTOMATIC CHECKS AND REPAIR\n");
        if (repair == null) {
            out.append("Not run.\n");
        } else {
            String found = repair.initialFindings().trim();
            out.append("Quality check of the generated draft: ")
               .append(found.isEmpty() || found.equals("All available checks passed.")
                       ? "all available checks passed.\n" : "\n" + indent(found, "   ") + "\n");
            for (NeonAutoRepair.Attempt attempt : repair.attemptLog()) {
                out.append("\nRepair attempt ").append(attempt.number()).append(": ").append(attempt.outcome()).append('\n');
                out.append("   Problems sent to the model:\n").append(indent(limit(attempt.diagnosticsSent(), 3000), "      ")).append('\n');
                out.append(diff(repair.original(), attempt.candidate()));
            }
            out.append('\n').append(showingOriginal
                    ? "Shown in Change Preview: the ORIGINAL draft, before repair (your choice)."
                    : repair.repaired()
                    ? "Shown in Change Preview: the repaired draft. \"Review the original draft instead\" switches."
                    : repair.attemptLog().isEmpty()
                    ? "Shown in Change Preview: the generated draft; no repair was needed or possible."
                    : "Shown in Change Preview: the original draft; no repair passed the checks.").append('\n');
        }
        if (coverage != null && !coverage.trim().isEmpty()) {
            out.append("\nCQ COVERAGE (advisory)\n").append(indent(coverage.trim(), "   ")).append('\n');
        }
        if (integrityNote != null && !integrityNote.trim().isEmpty()) {
            out.append("\nNOTES\n").append(indent(integrityNote.trim(), "   ")).append('\n');
        }
        out.append("\nSTAGE OUTPUTS\n");
        for (int i = 0; i < result.stages().size(); i++) {
            NeonGptGenerator.StageRecord stage = result.stages().get(i);
            out.append("\n== ").append(i + 1).append(". ").append(stage.name()).append(" ==\n")
               .append(stage.output().trim()).append('\n');
        }
        return out.toString();
    }

    /** The step-4 report of a RIGOR-Lite run: per table, what was mapped, retrieved, judged and kept. */
    static String rigorReport(com.example.protege.copilot.analysis.RigorLiteGenerator.Result result,
                              com.example.protege.copilot.analysis.RigorSchema schema, String model,
                              boolean judge, boolean resumed) {
        StringBuilder out = new StringBuilder();
        int enriched = 0;
        for (com.example.protege.copilot.analysis.RigorLiteGenerator.TableRecord t : result.tables()) {
            if (t.outcome().startsWith("enriched") || t.outcome().startsWith("kept")) enriched++;
        }
        out.append("RIGOR-Lite run · ").append(model).append(" · ").append(result.tables().size()).append(" tables (")
           .append(schema.format()).append(") · ").append(enriched).append(" enriched · ")
           .append(result.calls()).append(" model calls · Judge ").append(judge ? "on" : "off")
           .append(resumed ? " · resumed after a stop" : "").append('\n')
           .append("Each table: deterministic direct mapping, then a Gen-LLM enrichment checked by RIGOR's rules")
           .append(judge ? " and the Judge-LLM" : "")
           .append(". A table whose enrichment never passed keeps its direct mapping.\n");
        if (!schema.warnings().isEmpty()) {
            out.append("\nSCHEMA NOTES\n");
            for (String warning : schema.warnings()) out.append("   ").append(warning).append('\n');
        }
        out.append("\nTABLES (foreign-key order)\n");
        int n = 0;
        for (com.example.protege.copilot.analysis.RigorLiteGenerator.TableRecord t : result.tables()) {
            out.append('\n').append(rigorTable(++n, t));
        }
        return out.toString();
    }

    /** One table's record, for the report and for a click on the board. */
    static String rigorTable(int number, com.example.protege.copilot.analysis.RigorLiteGenerator.TableRecord t) {
        StringBuilder out = new StringBuilder("== ").append(number).append(". ").append(t.table()).append(" ==\n");
        out.append("   Outcome: ").append(t.outcome()).append('\n')
           .append("   Direct mapping: ").append(t.mappedAxioms()).append(" axioms; enrichment kept: ")
           .append(t.enrichmentAxioms()).append(" axioms\n");
        for (String context : t.context()) out.append("   Retrieved · ").append(context).append('\n');
        for (String attempt : t.attempts()) out.append("   ").append(attempt).append('\n');
        for (String fragment : t.rejectedFragments()) {
            String[] lines = fragment.split("\n", 2);
            out.append("   Rejected fragment, ").append(lines[0]).append(":\n");
            if (lines.length > 1) {
                for (String line : lines[1].split("\n")) out.append("      | ").append(line).append('\n');
            }
        }
        return out.toString();
    }

    /** "What changed": axioms the repair added and removed, compared with the original. */
    static String diff(OntologyGenerator.Result before, OntologyGenerator.Result after) {
        if (before == null || after == null || !before.isParsed() || !after.isParsed()) {
            return "   What changed: not comparable (one of the drafts did not parse).\n";
        }
        Set<OWLAxiom> a = new LinkedHashSet<>(before.ontology().getAxioms());
        Set<OWLAxiom> b = new LinkedHashSet<>(after.ontology().getAxioms());
        List<OWLAxiom> added = new ArrayList<>();
        List<OWLAxiom> removed = new ArrayList<>();
        for (OWLAxiom axiom : b) if (!a.contains(axiom)) added.add(axiom);
        for (OWLAxiom axiom : a) if (!b.contains(axiom)) removed.add(axiom);
        StringBuilder out = new StringBuilder("   What changed: +").append(added.size())
                .append(" axiom(s), −").append(removed.size()).append(" axiom(s)\n");
        appendAxioms(out, "+", added);
        appendAxioms(out, "−", removed);
        return out.toString();
    }

    private static void appendAxioms(StringBuilder out, String sign, List<OWLAxiom> axioms) {
        List<String> lines = new ArrayList<>();
        for (OWLAxiom axiom : axioms) lines.add(AxiomText.render(axiom));
        Collections.sort(lines);
        int shown = 0;
        for (String line : lines) {
            if (shown++ >= 12) {
                out.append("      … and ").append(lines.size() - 12).append(" more\n");
                break;
            }
            out.append("      ").append(sign).append(' ').append(line).append('\n');
        }
    }

    private static String indent(String text, String prefix) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n")) out.append(prefix).append(line).append('\n');
        return out.toString().replaceAll("\n$", "");
    }

    private static String limit(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "\n[…]";
    }

    /**
     * What one Direct NL→OWL run sent and got back, for the "Run report" tab. Direct NL→OWL is
     * the one-call baseline, so the report is short: the prompt, the answer, an optional repair.
     */
    static final class DirectRun {
        final String model;
        final String namespace;
        final int systemChars;
        final int userChars;
        final List<String> sent;
        final long started = System.currentTimeMillis();
        long seconds10 = -1;
        String answer = "";
        String failure = "";
        String repair = "";
        Path saved;

        DirectRun(String model, String namespace, int systemChars, int userChars, List<String> sent) {
            this.model = model;
            this.namespace = namespace;
            this.systemChars = systemChars;
            this.userChars = userChars;
            this.sent = new ArrayList<>(sent);
        }

        void finished() {
            seconds10 = (System.currentTimeMillis() - started) / 100;
        }

        /** The answer parsed into this ontology. */
        void parsed(org.semanticweb.owlapi.model.OWLOntology ontology) {
            finished();
            answer = "Parsed: " + OntologyGenerator.describe(ontology) + ".";
        }

        /** The answer did not parse. */
        void unparsed(OntologyGenerator.Result result) {
            finished();
            answer = "Did not parse. " + whereItFailed(result);
        }

        /** The model call itself failed. */
        void failed(String error) {
            finished();
            failure = error == null ? "unknown error" : error;
        }

        /** You asked the model to fix Turtle that did not parse; this is how it went. */
        void repaired(OntologyGenerator.Result result, String error) {
            if (error != null) repair = "The repair request failed: " + error;
            else if (result.isParsed()) repair = "The repaired Turtle parsed: " + OntologyGenerator.describe(result.ontology()) + ".";
            else repair = "The repaired Turtle did not parse either. " + whereItFailed(result);
        }

        private static String whereItFailed(OntologyGenerator.Result result) {
            com.example.protege.copilot.verification.SyntaxErrorLocation at =
                    com.example.protege.copilot.verification.SyntaxErrorLocation.find(result.error(), result.turtle());
            String plain = at.plainExplanation();
            String parser = result.error() == null ? "" : result.error().split("\n", 2)[0];
            return "At " + at.where() + "." + (plain.isEmpty() ? "" : " " + plain)
                    + (parser.isEmpty() ? "" : "\nParser: " + parser);
        }

        String report() {
            StringBuilder out = new StringBuilder();
            int calls = 1 + (repair.isEmpty() ? 0 : 1);
            out.append("Direct NL→OWL run · ").append(model).append(" · ").append(calls)
               .append(calls == 1 ? " model call" : " model calls (1 generation, 1 repair)");
            if (seconds10 >= 0) out.append(" · ").append(seconds10 / 10).append('.').append(seconds10 % 10).append(" s");
            out.append('\n');
            out.append("One prompt, one Turtle answer (a baseline inspired by da Silva et al.). There is no automatic "
                    + "verification or repair; review the draft in Change Preview.\n\n");
            out.append("== Sent ==\n");
            out.append("Namespace for new entities: ").append(namespace).append('\n');
            out.append("Prompt size: system ").append(String.format(Locale.ROOT, "%,d", systemChars))
               .append(" characters, user ").append(String.format(Locale.ROOT, "%,d", userChars))
               .append(" characters (about ").append(String.format(Locale.ROOT, "%,d", (systemChars + userChars) / 4))
               .append(" tokens)\n");
            for (String line : sent) out.append("• ").append(line).append('\n');
            out.append("\n== Answer ==\n");
            if (!failure.isEmpty()) {
                out.append("The model call failed: ").append(failure).append('\n');
            } else if (answer.isEmpty()) {
                out.append("Waiting for the model…\n");
            } else {
                out.append(answer).append('\n');
            }
            if (!repair.isEmpty()) out.append("\n== Repair (you asked the model to fix the Turtle) ==\n").append(repair).append('\n');
            if (saved != null) out.append("\nDraft saved to: ").append(saved).append('\n');
            return out.toString();
        }
    }

    /** Stage outputs worth keeping for a resume, by stage name, in order. */
    static Map<String, String> copy(Map<String, String> saved) {
        return new LinkedHashMap<>(saved);
    }

    /** The panel shown as the "Run report" tab in step 4. */
    static final class ReportPanel extends JPanel {
        private final JTextArea text = UiUtils.reportArea(20);
        private final javax.swing.JButton toggle = new javax.swing.JButton();
        private final javax.swing.JButton copy = new javax.swing.JButton("Copy report");
        private Runnable toggleAction = () -> { };

        ReportPanel() {
            super(new BorderLayout(0, 6));
            setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            JPanel top = new JPanel(new BorderLayout(8, 0));
            JLabel title = UiUtils.heading("Run report: what the run sent, produced and checked  ⓘ");
            title.setToolTipText("<html><p style='width:320px'>Everything the last run produced, in order. NeOn-GPT: what the "
                    + "automatic checks found, what each repair request sent and changed, and every stage's "
                    + "output (the same trace is saved next to the draft). RIGOR-Lite: each table's mapping, "
                    + "context and Judge verdicts. Direct NL→OWL: what the one prompt sent and what came "
                    + "back.</p></html>");
            // Since 0.9.33: a click on the ⓘ opens this text (it was hover only).
            UiUtils.infoOnClick(title, "Run report");
            top.add(title, BorderLayout.CENTER);
            top.add(UiUtils.row(toggle, copy), BorderLayout.EAST);
            add(top, BorderLayout.NORTH);
            add(UiUtils.scroll(text), BorderLayout.CENTER);
            toggle.setVisible(false);
            toggle.addActionListener(e -> toggleAction.run());
            copy.addActionListener(e -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text.getText()), null));
            text.setText("No run yet.");
        }

        /** @param toggleLabel button text, or null for no button */
        void show(String report, String toggleLabel, Runnable action) {
            String next = report == null ? "" : report;
            // Since 0.9.27 an update of the same report (same first line) keeps the reader's place;
            // a different report starts at the top.
            if (!next.isEmpty() && firstLine(next).equals(firstLine(text.getText()))) {
                UiUtils.setTextKeepingPlace(text, next, false);
            } else {
                text.setText(next);
                text.setCaretPosition(0);
            }
            toggle.setVisible(toggleLabel != null);
            if (toggleLabel != null) toggle.setText(toggleLabel);
            toggleAction = action == null ? () -> { } : action;
        }

        String reportText() { return text.getText(); }

        private static String firstLine(String value) {
            int end = value.indexOf('\n');
            return end < 0 ? value : value.substring(0, end);
        }
    }
}
