package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.GeneratedDraftStore;
import com.example.protege.copilot.analysis.OntogeniaDocumentation;
import com.example.protege.copilot.analysis.OntogeniaGenerator;
import com.example.protege.copilot.analysis.OntogeniaRun;
import com.example.protege.copilot.analysis.PatternAlignment;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.llm.LlmProvider;
import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.llm.OllamaClient;
import com.example.protege.copilot.model.CopilotProject;

import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Drives one Ontogenia run from the Analysis panel.
 *
 * <p>Order of events: check every required input (and refuse to start if any is
 * missing), let the user pick the prompt variant, show the first request plus the
 * run plan in the payload gate, then make one call per CQ or thematic group,
 * sequentially. Each answer is saved to a run folder before it is parsed, so the
 * model's reasoning and any unparseable answer survive. A transport error stops the
 * run rather than repeating a failing call; an answer cut off by the output limit
 * counts as that CQ's failed answer and the run goes on (0.9.19). Stop takes effect
 * after the call in flight. Whatever parsed is merged and handed back for the usual
 * review.</p>
 */
final class OntogeniaRunner {

    /** What the runner needs from the panel that owns it. */
    interface Host {
        void progress(String text);

        void running(boolean running);

        /** Namespace the draft is reviewed against, for the namespace report. */
        String activeNamespace();

        boolean hasActiveOntology();

        /** The open ontology, for the revised prompt's context; null when there is none. */
        org.semanticweb.owlapi.model.OWLOntology activeOntology();

        /**
         * @param documented the merged draft with labels and comments completed
         *                   ({@link OntogeniaDocumentation}); null when nothing parsed
         * @param origins which step produced each axiom, for the Explanation tab
         */
        void finished(OntologyGenerator.Result merged, org.semanticweb.owlapi.model.OWLOntology documented,
                      String provenance, List<String> warnings,
                      java.util.Map<org.semanticweb.owlapi.model.OWLAxiom, String> origins);
    }

    private final JComponent parent;
    private final CopilotContext context;
    private final Host host;

    private boolean running;
    private boolean stopRequested;

    private OntogeniaGenerator.Readiness readiness;
    private OntogeniaGenerator.Mode mode;
    private List<OntogeniaGenerator.Step> steps;
    /**
     * Since 0.9.35 (user's question: "does Ontogenia have the time and steps like NeOn-GPT?"): a board like NeOn-GPT's
     * and RIGOR-Lite's: one line per call with how long it took, the call running now with its seconds counting, the
     * extra steps after the calls (checks, the final call, comments), and the total time. It redraws every second.
     */
    private long runStart;
    private long[] stepStart = new long[0];
    private long[] stepTook = new long[0];
    private int currentStep = -1;
    /** The step after the calls that runs now ("Checking the draft…"), or null, and when it started. */
    private String phase;
    private long phaseStart;
    /** Finished steps after the calls, with their time. */
    private final List<String> phasesDone = new ArrayList<>();
    private final javax.swing.Timer clock = new javax.swing.Timer(1000, event -> tickClock());
    private OntogeniaRun run;
    private Path runFolder;
    private String model;
    private String projectNamespace;
    private String stopReason;
    private LocalDateTime startedAt;
    /** The extra call for rdfs:comments is made at most once per run. */
    private boolean commentsRequested;
    private java.util.Map<org.semanticweb.owlapi.model.IRI, String> writtenComments = java.util.Collections.emptyMap();
    private String commentsError;
    /** Revised (default) or published, chosen in the run dialog. */
    private OntogeniaGenerator.Prompt prompt = OntogeniaGenerator.Prompt.REVISED;
    /** What the open ontology already has, carried into every revised call. */
    private String existingContext = "";
    /** The revised prompt's final call, made at most once per run. */
    private boolean integrationRequested;
    private String integrationProblem;
    /** The reasoner's check of the final draft, made once just before the review. */
    private boolean finalReasonerDone;
    private String finalReasonerFinding;
    private boolean reasonerUnavailable;
    /** The merged draft with pattern duplicates reused or linked, computed once per run. */
    private PatternAlignment.Result alignment;

    OntogeniaRunner(JComponent parent, CopilotContext context, Host host) {
        this.parent = parent;
        this.context = context;
        this.host = host;
    }

    boolean isRunning() {
        return running;
    }

    void requestStop() {
        if (running) {
            stopRequested = true;
            context.llm().cancelCurrent();
            host.progress("Stopping…\n\n" + progressText(-1));
            context.reportStatus("Stopping Ontogenia; answers that already arrived are kept.");
        }
    }

    void start() {
        if (running) {
            return;
        }
        CopilotProject project = context.project();
        project.syncCompetencyQuestionsFromInputs();
        OntogeniaGenerator.Readiness checked = OntogeniaGenerator.check(project);

        List<String> blockers = new ArrayList<>(checked.blockers());
        if (!host.hasActiveOntology()) {
            blockers.add("Protégé has no ontology open to review the draft against. Create one "
                    + "with File ▸ New (or open one) before running, so the calls are not wasted.");
        }
        if (!blockers.isEmpty()) {
            showBlockers(blockers, checked.warnings());
            return;
        }

        OntogeniaGenerator.Mode chosen = chooseMode(checked);
        if (chosen == null) {
            context.reportStatus("Ontogenia run cancelled — nothing was sent.");
            return;
        }

        List<OntogeniaGenerator.Step> planned = OntogeniaGenerator.plan(checked, chosen);
        planned = skipAnswered(planned);
        if (planned == null) {
            context.reportStatus("Ontogenia run cancelled — nothing was sent.");
            return;
        }
        OntogeniaGenerator.Prompt wording = OntogeniaGenerator.Prompt.REVISED;
        String existing = wording == OntogeniaGenerator.Prompt.REVISED
                ? com.example.protege.copilot.analysis.OntogeniaContext.existingSummary(host.activeOntology()) : "";
        String firstPrompt = OntogeniaGenerator.userPrompt(checked, chosen, planned.get(0), existing, wording);
        if (!PayloadGate.confirmAndCheck(parent, context, systemPrompt(context),
                firstPrompt, runNote(checked, chosen, planned, wording))) {
            return;
        }

        readiness = checked;
        mode = chosen;
        steps = planned;
        prompt = wording;
        existingContext = existing;
        integrationRequested = false;
        integrationProblem = null;
        finalReasonerDone = false;
        finalReasonerFinding = null;
        reasonerUnavailable = false;
        // One CQ per call means one invented namespace per answer; map each onto the
        // active ontology's namespace so the steps share classes and properties.
        projectNamespace = host.activeNamespace();
        run = new OntogeniaRun(projectNamespace, readiness.patternNamespaces(), readiness.patternEntities());
        run.usePrefixesOf(readiness.patterns());
        model = context.llm().settings().provider().label() + " · "
                + context.llm().settings().model();
        stopRequested = false;
        stopReason = null;
        commentsRequested = false;
        writtenComments = java.util.Collections.emptyMap();
        commentsError = null;
        alignment = null;
        startedAt = LocalDateTime.now();
        runFolder = null;
        try {
            runFolder = GeneratedDraftStore.createRunDirectory("Ontogenia",
                    project.requirements().title());
            GeneratedDraftStore.writeText(runFolder, "scenario.txt", readiness.scenario());
            GeneratedDraftStore.writeText(runFolder, "patterns.json", readiness.patternsJson());
        } catch (IOException e) {
            context.reportStatus("Could not create the Ontogenia run folder: " + e.getMessage()
                    + " — answers will not be saved per step.");
        }

        running = true;
        host.running(true);
        runStart = System.currentTimeMillis();
        stepStart = new long[steps.size()];
        stepTook = new long[steps.size()];
        currentStep = -1;
        phase = null;
        phasesDone.clear();
        clock.start();
        runStep(0);
    }

    // -------------------------------------------------------------- execution

    private void runStep(int index) {
        if (stopRequested && index < steps.size()) {
            stopReason = "Stopped by the user after " + index + " of " + steps.size() + " call(s).";
        }
        if (stopRequested || index >= steps.size()) {
            finish();
            return;
        }
        OntogeniaGenerator.Step step = steps.get(index);
        // Revised: every call sees the ontology so far, so the answers build one hierarchy.
        String previous = prompt == OntogeniaGenerator.Prompt.REVISED
                ? (existingContext + "\n" + run.cumulativeTurtle()).trim()
                : mode == OntogeniaGenerator.Mode.THEMATIC_GROUPS ? run.cumulativeTurtle() : "";
        String request = OntogeniaGenerator.userPrompt(readiness, mode, step, previous, prompt);

        currentStep = index;
        stepStart[index] = System.currentTimeMillis();
        host.progress(progressText(index));
        context.reportStatus("Ontogenia call " + step.number() + " of " + steps.size()
                + " on " + context.llm().settings().model() + "…");

        context.llm().completeAsync(systemPrompt(context), request,
                answer -> {
                    save(String.format(Locale.ROOT, "step-%02d.answer.md", step.number()),
                            "<!-- Ontogenia step " + step.number() + ": " + step.label()
                                    + " -->\n\n" + answer);
                    run.accept(step, answer);
                    stepFinished(index);
                    runStep(index + 1);
                },
                error -> {
                    // Connection, key, quota and timeout failures repeat; do not spend
                    // the remaining calls discovering that.
                    stopReason = stopRequested
                            ? "Stopped by you during call " + step.number() + " of " + steps.size() + "."
                            : "Call " + step.number() + " of " + steps.size()
                              + " failed, so the run stopped: " + error;
                    save(String.format(Locale.ROOT, "step-%02d.error.txt", step.number()), error);
                    stepFinished(index);
                    finish();
                },
                cutOff -> {
                    // A cut-off answer (often a model repeating itself) belongs to this CQ alone and
                    // does not repeat like a connection or key problem: record it and go on.
                    save(String.format(Locale.ROOT, "step-%02d.error.txt", step.number()), cutOff);
                    run.cutOff(step, cutOff);
                    stepFinished(index);
                    runStep(index + 1);
                });
    }

    /**
     * CQs answered by an earlier run whose draft was applied are not sent again unless the
     * user asks. Returns the steps to run, or null when the user cancels.
     */
    private List<OntogeniaGenerator.Step> skipAnswered(List<OntogeniaGenerator.Step> planned) {
        CopilotProject project = context.project();
        List<OntogeniaGenerator.Step> fresh = OntogeniaGenerator.withoutAnswered(planned, project::isCqAnswered);
        int all = 0;
        int open = 0;
        for (OntogeniaGenerator.Step step : planned) all += step.questions().size();
        for (OntogeniaGenerator.Step step : fresh) open += step.questions().size();
        if (open == all) {
            return planned;
        }
        String message = open == 0
                ? "All " + all + " competency questions were already answered by an Ontogenia draft you "
                  + "applied. Run them all again?"
                : (all - open) + " of " + all + " competency questions were already answered by an "
                  + "Ontogenia draft you applied. Run only the " + open + " new one" + (open == 1 ? "" : "s") + "?";
        Object[] options = open == 0
                ? new Object[]{"Run all again", "Cancel"}
                : new Object[]{"Run the new " + open, "Run all " + all + " again", "Cancel"};
        int choice = UiUtils.showOptionDialog(parent, message, "Competency questions already answered",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (open == 0) {
            return choice == 0 ? planned : null;
        }
        if (choice == 0) {
            context.log("ontogenia_skip_answered", "skipped", all - open, "run", open);
            return fresh;
        }
        return choice == 1 ? planned : null;
    }

    /** The CQs of the last run's steps that parsed: answered once its draft is applied. */
    List<String> answeredInLastRun() {
        List<String> answered = new ArrayList<>();
        if (run == null) return answered;
        for (OntogeniaRun.StepOutcome outcome : run.outcomes()) {
            if (outcome.parsed()) answered.addAll(outcome.step().questions());
        }
        return answered;
    }

    /**
     * After the last step: if some classes or properties have no rdfs:comment (Ontogenia's
     * guideline asks only for labels), one extra call writes them; then the run concludes.
     */
    private void finish() {
        if (prompt == OntogeniaGenerator.Prompt.REVISED && !integrationRequested && stopReason == null
                && !stopRequested && run.hasParsedSteps() && (steps.size() > 1 || !existingContext.isEmpty())) {
            integrationRequested = true;
            integrate();
            return;
        }
        if (!commentsRequested && stopReason == null && !stopRequested && run.hasParsedSteps()) {
            commentsRequested = true;
            OntologyGenerator.Result merged = run.merged();
            if (merged.isParsed()) {
                try {
                    org.semanticweb.owlapi.model.OWLOntology draft = aligned(merged).ontology();
                    List<org.semanticweb.owlapi.model.OWLEntity> missing = OntogeniaDocumentation
                            .complete(draft, java.util.Collections.emptyMap()).withoutComment();
                    if (!missing.isEmpty()) {
                        writeComments(draft, missing);
                        return;
                    }
                } catch (org.semanticweb.owlapi.model.OWLOntologyCreationException e) {
                    commentsError = e.getMessage();
                }
            }
        }
        if (!finalReasonerDone && run.hasParsedSteps()) {
            finalReasonerDone = true;
            OntologyGenerator.Result merged = run.merged();
            if (merged.isParsed()) {
                startPhase("Checking the draft with Protégé's reasoner");
                background(() -> {
                    com.example.protege.copilot.analysis.ProposalReasonerValidator.Result checked =
                            com.example.protege.copilot.analysis.ProposalReasonerValidator.validateDraft(
                                    context.modelManager(), merged.ontology());
                    String finding = com.example.protege.copilot.analysis.OntogeniaChecks.reasonerFinding(checked);
                    boolean unavailable = checked.status()
                            == com.example.protege.copilot.analysis.ProposalReasonerValidator.Status.UNAVAILABLE;
                    javax.swing.SwingUtilities.invokeLater(() -> {
                        finalReasonerFinding = finding;
                        reasonerUnavailable = unavailable;
                        if (finding != null) save("reasoner.md", "# Reasoner, final draft\n\n" + finding + "\n");
                        conclude();
                    });
                });
                return;
            }
        }
        conclude();
    }

    private static void background(Runnable work) {
        Thread worker = new Thread(work, "ontology-copilot-ontogenia-checks");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Pattern entities the answers duplicated (an :Animal next to the pattern's Animal) are
     * replaced by the pattern's own; close names are linked with skos:closeMatch.
     */
    private PatternAlignment.Result aligned(OntologyGenerator.Result merged)
            throws org.semanticweb.owlapi.model.OWLOntologyCreationException {
        if (alignment == null) {
            alignment = PatternAlignment.align(merged.ontology(), readiness.patterns());
        }
        return alignment;
    }

    /** One call checks the draft against all CQs together and adjusts it (revised prompt). */
    private void integrate() {
        // Local checks first, the reasoner among them: what they find is put to the final call to fix.
        OntologyGenerator.Result before = run.merged();
        org.semanticweb.owlapi.model.OWLOntology existing = host.activeOntology();
        List<String> questions = allQuestions();
        startPhase("Checking the draft (structure and reasoner) before the final call");
        background(() -> {
            List<String> found = new ArrayList<>();
            if (before.isParsed()) {
                found.addAll(com.example.protege.copilot.analysis.OntogeniaChecks.texts(
                        com.example.protege.copilot.analysis.OntogeniaChecks.check(before.ontology(),
                                existing, readiness.patterns(), questions), false));
                String reasoner = com.example.protege.copilot.analysis.OntogeniaChecks.reasonerFinding(
                        com.example.protege.copilot.analysis.ProposalReasonerValidator.validateDraft(
                                context.modelManager(), before.ontology()));
                if (reasoner != null) found.add(0, reasoner);
            }
            // The final call stays short: the first findings, each cut to a few lines.
            List<String> kept = new ArrayList<>();
            for (String finding : found) {
                if (kept.size() == 6) break;
                kept.add(finding.length() > 700 ? finding.substring(0, 700) + "…" : finding);
            }
            javax.swing.SwingUtilities.invokeLater(() -> sendIntegration(kept));
        });
    }

    private void sendIntegration(List<String> findings) {
        if (stopRequested) {
            integrationProblem = "you stopped it";
            finish();
            return;
        }
        if (!findings.isEmpty()) {
            save("checks-before-final.md", "# Local checks before the final call\n\n- "
                    + String.join("\n- ", findings) + "\n");
        }
        String request = OntogeniaGenerator.integrationPrompt(readiness, run.cumulativeTurtle(), existingContext,
                findings);
        startPhase("Final call: the draft against all " + readiness.cqCount() + " competency questions together");
        context.reportStatus("Ontogenia: checking the whole draft against all CQs on "
                + context.llm().settings().model() + "…");
        context.llm().completeAsync(systemPrompt(context), request,
                answer -> {
                    save("integration.answer.md", answer);
                    integrationProblem = run.acceptIntegration(answer);
                    alignment = null;
                    finish();
                },
                error -> {
                    integrationProblem = stopRequested ? "you stopped it" : "the call failed: " + error;
                    save("integration.error.txt", error);
                    finish();
                });
    }

    private void writeComments(org.semanticweb.owlapi.model.OWLOntology draft,
                               List<org.semanticweb.owlapi.model.OWLEntity> missing) {
        String prompt = OntogeniaDocumentation.commentPrompt(draft, missing, readiness.scenario());
        startPhase("Writing comments for " + missing.size() + " class(es) and propert(ies) that have none");
        context.reportStatus("Ontogenia: writing " + missing.size() + " missing comment(s) on "
                + context.llm().settings().model() + "…");
        context.llm().completeAsync(com.example.protege.copilot.llm.LabelLanguage.withRule(
                OntogeniaDocumentation.COMMENT_SYSTEM_PROMPT,
                com.example.protege.copilot.llm.LabelLanguage.code(context.project().requirements().languages())), prompt,
                answer -> {
                    save("comments.answer.md", answer);
                    writtenComments = OntogeniaDocumentation.parseComments(answer, missing);
                    conclude();
                },
                error -> {
                    commentsError = error;
                    save("comments.error.txt", error);
                    conclude();
                });
    }

    private void conclude() {
        running = false;
        endPhase();
        clock.stop();
        host.running(false);
        writeRunLog();

        if (!run.hasParsedSteps()) {
            String folder = runFolder == null ? "" : "\n\nRaw answers: " + runFolder;
            String reason = stopReason == null ? "" : "\n\n" + stopReason;
            host.progress("Ontogenia produced no Turtle that parsed, so there is nothing to "
                    + "review." + reason + "\n\n" + outcomeLines() + folder);
            context.reportStatus("Ontogenia run finished with no parseable output.");
            return;
        }

        OntologyGenerator.Result merged = run.merged();
        List<String> warnings = new ArrayList<>();
        if (stopReason != null) {
            warnings.add(stopReason + " The draft holds only the steps that completed.");
        }
        for (OntogeniaRun.StepOutcome outcome : run.outcomes()) {
            if (!outcome.parsed()) {
                warnings.add("Step " + outcome.step().number() + " (" + shorten(outcome.step().label())
                        + ") did not parse and is not in the draft"
                        + (runFolder == null ? "." : "; its raw answer is in "
                        + runFolder.resolve(String.format(Locale.ROOT, "step-%02d.answer.md",
                                outcome.step().number()))) + ".");
            }
        }
        if (!run.declaredImports().isEmpty()) {
            warnings.add("The answers declare owl:imports of " + String.join(", ",
                    run.declaredImports()) + ". Imports were not fetched and are not part of "
                    + "this proposal; add them under Active ontology ▸ Imports if you want them.");
        }
        if (merged.isParsed()) {
            String namespaces = OntogeniaRun.namespaceReport(merged.ontology(),
                    host.activeNamespace());
            if (namespaces != null) {
                warnings.add(namespaces);
            }
        }

        org.semanticweb.owlapi.model.OWLOntology documented = merged.isParsed() ? merged.ontology() : null;
        String documentation = "";
        java.util.Map<org.semanticweb.owlapi.model.OWLAxiom, String> origins = run.origins();
        if (merged.isParsed()) {
            try {
                PatternAlignment.Result reuse = aligned(merged);
                documented = reuse.ontology();
                origins = PatternAlignment.followOrigins(origins, reuse);
                if (!reuse.summary().isEmpty()) documentation += "\n" + reuse.summary();
            } catch (org.semanticweb.owlapi.model.OWLOntologyCreationException e) {
                warnings.add("Duplicates of pattern entities could not be checked: " + e.getMessage());
            }
            if (finalReasonerFinding != null) {
                warnings.add("Reasoner: " + finalReasonerFinding);
            } else if (reasonerUnavailable) {
                warnings.add("No reasoner is selected in Protégé (Reasoner menu), so unsatisfiable classes "
                        + "were not checked.");
            }
            if (integrationRequested && integrationProblem != null) {
                warnings.add("The final check of all competency questions together was not used: "
                        + integrationProblem + ". The draft is the merged answers.");
            }
            try {
                OntogeniaDocumentation.Result doc = OntogeniaDocumentation.complete(documented, writtenComments);
                documented = doc.ontology();
                documentation += "\n" + doc.summary();
                List<String> roots = com.example.protege.copilot.analysis.OntogeniaContext.topLevelClasses(
                        documented, host.activeOntology());
                if (roots.size() > 1) {
                    String shown = String.join(", ", roots.subList(0, Math.min(12, roots.size())))
                            + (roots.size() > 12 ? " and " + (roots.size() - 12) + " more" : "");
                    warnings.add(roots.size() + " classes have no superclass: " + shown
                            + ". Check that each is really one of the most general.");
                }
                for (String finding : com.example.protege.copilot.analysis.OntogeniaChecks.texts(
                        com.example.protege.copilot.analysis.OntogeniaChecks.check(documented,
                                host.activeOntology(), readiness.patterns(), allQuestions()), true)) {
                    warnings.add("Check: " + finding);
                }
                if (!doc.withoutComment().isEmpty()) {
                    warnings.add(doc.withoutComment().size() + " class(es)/propert(ies) still have no rdfs:comment"
                            + (commentsError == null ? "." : ": the extra call failed (" + commentsError + ")."));
                }
            } catch (org.semanticweb.owlapi.model.OWLOntologyCreationException e) {
                warnings.add("Labels and comments could not be completed: " + e.getMessage());
            }
        }

        String wordingLine = "\nPrompt: revised (ontology so far in every call; subclass test \"is every A a B?\"; "
                + "every class needs a superclass" + (integrationRequested && integrationProblem == null
                        ? "; all CQs checked together in a final call)" : ")");
        String provenance = "Ontogenia (" + mode.label().toLowerCase(Locale.ROOT) + ") · "
                + model + "\n"
                + readiness.cqCount() + " competency question(s) in " + steps.size() + " call(s); "
                + (steps.size() - run.failedSteps() - notRun()) + " answer(s) parsed"
                + (run.failedSteps() > 0 ? ", " + run.failedSteps() + " did not"
                        + (run.cutOffSteps() > 0 ? " (" + run.cutOffSteps() + " cut off by the output limit)" : "") : "")
                + (notRun() > 0 ? ", " + notRun() + " not run" : "") + ".\n"
                + "Patterns: " + String.join(", ", readiness.patternNames())
                + " · scenario from " + readiness.scenarioSource() + "\n"
                + "Namespaces: answers mapped to the active ontology's; pattern IRIs kept."
                + wordingLine + documentation
                + (runFolder == null ? "" : "\nRun folder: " + runFolder);
        context.log("ontogenia_run", "mode", mode.label(), "prompt", prompt.name(), "model", model, "calls", steps.size(),
                "final_check", integrationRequested ? (integrationProblem == null ? "used" : integrationProblem) : "no",
                "failed", run.failedSteps(), "cut_off", run.cutOffSteps(), "not_run", notRun(),
                "patterns", readiness.patterns().size(),
                "stopped", stopReason == null ? "" : stopReason);
        host.finished(merged, documented, provenance, warnings, origins);
    }

    private int notRun() {
        return steps.size() - run.outcomes().size();
    }

    // ----------------------------------------------------------------- dialogs

    private void showBlockers(List<String> blockers, List<String> warnings) {
        StringBuilder text = new StringBuilder("Ontogenia cannot run until these inputs are "
                + "supplied:\n\n");
        for (int i = 0; i < blockers.size(); i++) {
            text.append(i + 1).append(". ").append(blockers.get(i)).append("\n\n");
        }
        if (!warnings.isEmpty()) {
            text.append("Also noted:\n");
            for (String warning : warnings) {
                text.append("• ").append(warning).append('\n');
            }
        }
        text.append("\nNothing was sent to the model.");
        UiUtils.showMessageDialog(parent, scrollingText(text.toString(), 640, 340),
                "Ontogenia inputs missing", JOptionPane.WARNING_MESSAGE);
        host.progress(text.toString());
        context.reportStatus("Ontogenia needs more input — nothing was sent.");
    }

    /** A missing or title-only scenario, said at the top of the run dialog; null when there is a real one. */
    static String scenarioNotice(OntogeniaGenerator.Readiness checked) {
        if (checked.scenarioSource().equals("none")) {
            return "No scenario: there is no user story and Purpose & scope has no description, so the "
                    + "model sees only the competency questions. Add a user story in step 2, or a description "
                    + "in step 1, for a better ontology.";
        }
        if (checked.scenarioSource().equals("project title")) {
            return "The scenario is only the project title (\"" + checked.scenario() + "\"): there is no user "
                    + "story and no description. Add a user story in step 2, or a description in step 1, "
                    + "for a better ontology.";
        }
        return null;
    }

    private List<String> allQuestions() {
        List<String> out = new ArrayList<>();
        for (OntogeniaGenerator.CqGroup group : readiness.groups()) out.addAll(group.questions());
        return out;
    }

    private OntogeniaGenerator.Mode chooseMode(OntogeniaGenerator.Readiness checked) {
        int singleCalls = OntogeniaGenerator.plan(checked, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME).size();
        int groupCalls = OntogeniaGenerator.plan(checked, OntogeniaGenerator.Mode.THEMATIC_GROUPS).size();

        JRadioButton single = new JRadioButton(OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME.label()
                + " — " + singleCalls + " call(s)", true);
        single.setToolTipText(OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME.description());
        JRadioButton grouped = new JRadioButton(OntogeniaGenerator.Mode.THEMATIC_GROUPS.label()
                + " — " + groupCalls + " call(s), one per Competency-questions input");
        grouped.setToolTipText(OntogeniaGenerator.Mode.THEMATIC_GROUPS.description());
        ButtonGroup choice = new ButtonGroup();
        choice.add(single);
        choice.add(grouped);

        JPanel modes = new JPanel();
        modes.setLayout(new BoxLayout(modes, BoxLayout.Y_AXIS));
        modes.add(single);
        modes.add(grouped);

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        String thin = scenarioNotice(checked);
        if (thin != null) {
            JPanel top = new JPanel(new BorderLayout(0, 8));
            javax.swing.JTextArea notice = UiUtils.hint(thin);
            notice.setOpaque(true);
            notice.setBackground(UiUtils.WARN_BG);
            notice.setForeground(UiUtils.WARN_FG);
            notice.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 8, 6, 8));
            top.add(notice, BorderLayout.NORTH);
            top.add(modes, BorderLayout.CENTER);
            panel.add(top, BorderLayout.NORTH);
        } else {
            panel.add(modes, BorderLayout.NORTH);
        }
        panel.add(scrollingText(inputReport(checked), 680, 330), BorderLayout.CENTER);
        // Since 0.9.28 the Ontogenia window, like NeOn-GPT's, says whether OOPS! will check the draft (since 0.9.32
        // always, with Turn on or Turn off).
        JPanel notes = new JPanel();
        notes.setLayout(new BoxLayout(notes, BoxLayout.Y_AXIS));
        NeonRunView.oopsNotice(notes, panel, context);
        panel.add(notes, BorderLayout.SOUTH);

        int reply = UiUtils.showConfirmDialog(parent, panel, "Run Ontogenia",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (reply != JOptionPane.OK_OPTION) {
            return null;
        }
        return grouped.isSelected()
                ? OntogeniaGenerator.Mode.THEMATIC_GROUPS : OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME;
    }

    private String inputReport(OntogeniaGenerator.Readiness checked) {
        LlmSettings settings = context.llm().settings();
        StringBuilder out = new StringBuilder();
        out.append("All required Ontogenia inputs are present.\n\n");
        out.append("Scenario (from ").append(checked.scenarioSource()).append("): ")
           .append(checked.scenario().length())
           .append(" characters\n");
        out.append("Competency questions: ").append(checked.cqCount()).append(" in ")
           .append(checked.groups().size()).append(" group(s)\n");
        for (OntogeniaGenerator.CqGroup group : checked.groups()) {
            out.append("  ▸ ").append(group.label()).append(" (").append(group.questions().size())
               .append(")\n");
        }
        out.append("Design patterns sent (").append(checked.patterns().size()).append("): ")
           .append(String.join(", ", checked.patternNames())).append('\n');
        out.append("Procedure and ontology elements: built in, verbatim from the Ontogenia "
                + "repository\n\n");

        out.append("Model: ").append(settings.provider().label()).append(" · ")
           .append(settings.model()).append('\n');
        int perCall = OntogeniaGenerator.estimateTokensPerCall(checked,
                OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
        out.append("Each call is about ").append(perCall).append(" tokens before any previous "
                + "output; nearly all of it is the design patterns.\n");
        if (settings.provider() == LlmProvider.OLLAMA) {
            String sample = OntogeniaGenerator.userPrompt(checked,
                    OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,
                    OntogeniaGenerator.plan(checked, OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME).get(0), "");
            int window = OllamaClient.contextWindowFor(OntogeniaGenerator.SYSTEM_PROMPT, sample,
                    settings.maxOutputTokens());
            if (window > 0) {
                out.append("Ollama will be asked for a ").append(window).append("-token context "
                        + "window so the prompt is not silently truncated. That needs much more "
                        + "memory than the default; grouped mode grows further with each group.\n");
            }
        }
        if (settings.maxOutputTokens() < OntogeniaGenerator.REFERENCE_MAX_OUTPUT_TOKENS) {
            out.append("Max output tokens is ").append(settings.maxOutputTokens())
               .append("; the published runs used ")
               .append(OntogeniaGenerator.REFERENCE_MAX_OUTPUT_TOKENS)
               .append(". A whole ontology in Turtle may be cut off — raise it on the "
                       + "Settings tab.\n");
        }
        if (settings.temperature() != 0d) {
            out.append("Temperature is ").append(settings.temperature())
               .append("; the published runs used 0.\n");
        }
        if (!checked.warnings().isEmpty()) {
            out.append("\nNoted:\n");
            for (String warning : checked.warnings()) {
                out.append("• ").append(warning).append('\n');
            }
        }
        return out.toString();
    }

    private static String runNote(OntogeniaGenerator.Readiness checked,
                                  OntogeniaGenerator.Mode mode,
                                  List<OntogeniaGenerator.Step> planned,
                                  OntogeniaGenerator.Prompt wording) {
        StringBuilder out = new StringBuilder();
        out.append("Every call also carries the ontology so far, so calls grow as the draft grows; then 1 "
                + "extra call checks the draft against all CQs together.\n");
        out.append("Ontogenia · ").append(mode.label()).append(" · ").append(planned.size())
           .append(" call(s), one after another, approved together here.\n");
        out.append("Every call repeats this system prompt, the procedure, the user story, the "
                + "ontology-element guidelines and the same ").append(checked.patterns().size())
           .append(" design pattern(s); only the competency question changes");
        out.append(mode == OntogeniaGenerator.Mode.THEMATIC_GROUPS
                ? ", and from the second group on the Turtle generated so far is included as "
                  + "previous output.\n"
                : ".\n");
        out.append("If some classes or properties end up without an rdfs:comment, one extra call "
                + "at the end writes them (the published guideline asks only for labels).\n");
        out.append("Calls:\n");
        for (OntogeniaGenerator.Step step : planned) {
            out.append("  ").append(step.number()).append(". ").append(shorten(step.label()));
            if (step.questions().size() > 1) {
                out.append(" (").append(step.questions().size()).append(" CQs)");
            }
            out.append('\n');
        }
        int perCall = OntogeniaGenerator.estimateTokensPerCall(checked, mode);
        out.append("Roughly ").append(perCall).append(" tokens per call, ")
           .append((long) perCall * planned.size()).append(" in total before previous output.");
        return out.toString();
    }

    private static JComponent scrollingText(String text, int width, int height) {
        JTextArea area = UiUtils.reportArea(12);
        area.setText(text);
        area.setCaretPosition(0);
        JComponent scroll = UiUtils.scroll(area);
        scroll.setPreferredSize(new Dimension(width, height));
        return scroll;
    }

    // ----------------------------------------------------------------- records

    /** Since 0.9.35: a call has its answer (or failed): remember how long it took. */
    private void stepFinished(int index) {
        if (index >= 0 && index < stepTook.length && stepStart[index] > 0) {
            stepTook[index] = System.currentTimeMillis() - stepStart[index];
        }
        if (currentStep == index) currentStep = -1;
    }

    /** Since 0.9.35: a step after the calls starts; the one before it is finished. */
    private void startPhase(String name) {
        endPhase();
        phase = name;
        phaseStart = System.currentTimeMillis();
        host.progress(progressText(-1));
    }

    private void endPhase() {
        if (phase != null) {
            phasesDone.add("✓ " + phase + pad(phase, 58) + NeonRunView.clock(System.currentTimeMillis() - phaseStart));
            phase = null;
        }
    }

    /** Redraws the board every second while something runs, so the clock moves. */
    private void tickClock() {
        if (!running) {
            clock.stop();
            return;
        }
        if (currentStep >= 0 || phase != null) host.progress(progressText(currentStep));
    }

    private static String pad(String text, int width) {
        StringBuilder out = new StringBuilder("  ");
        for (int i = text.length(); i < width; i++) out.append(' ');
        return out.toString();
    }

    /**
     * Since 0.9.35 the board (as NeOn-GPT's and RIGOR-Lite's): a header with the calls done and the total time, one
     * line per call (✓ done in m:ss, ✗ failed, ▶ running with its clock, ○ waiting), the steps after the calls, then
     * the notes.
     */
    String progressText(int current) {
        long now = System.currentTimeMillis();
        java.util.Map<Integer, OntogeniaRun.StepOutcome> outcomes = new java.util.HashMap<>();
        if (run != null) for (OntogeniaRun.StepOutcome outcome : run.outcomes()) outcomes.put(outcome.step().number(), outcome);
        int total = steps == null ? 0 : steps.size();
        StringBuilder out = new StringBuilder();
        out.append("Ontogenia (").append(mode.label().toLowerCase(Locale.ROOT)).append(") · ").append(model).append(" · ")
           .append(outcomes.size()).append(" of ").append(total).append(" calls done");
        if (runStart > 0) out.append(" · ").append(NeonRunView.clock(now - runStart));
        out.append("\n\n");
        for (int i = 0; i < total; i++) {
            OntogeniaGenerator.Step step = steps.get(i);
            OntogeniaRun.StepOutcome outcome = outcomes.get(step.number());
            String label;
            String time = "";
            if (outcome != null) {
                label = (outcome.parsed() ? "✓ " : "✗ ") + step.number() + ". " + shorten(step.label());
                if (i < stepTook.length && stepTook[i] > 0) time = NeonRunView.clock(stepTook[i]);
            } else if (i == currentStep && running) {
                label = "▶ " + step.number() + ". " + shorten(step.label());
                time = "running " + NeonRunView.clock(now - stepStart[i]);
            } else {
                label = "○ " + step.number() + ". " + shorten(step.label());
            }
            out.append(label).append(pad(label, 60)).append(time).append('\n');
            if (outcome != null) {
                out.append("     ").append(outcome.parsed() ? outcome.detail() : firstLine(outcome.detail())).append('\n');
            }
        }
        if (!phasesDone.isEmpty() || phase != null) out.append('\n');
        for (String done : phasesDone) out.append(done).append('\n');
        if (phase != null) {
            String label = "▶ " + phase;
            out.append(label).append(pad(label, 60)).append("running ").append(NeonRunView.clock(now - phaseStart)).append('\n');
        }
        out.append("\nNothing is written to Protégé until the merged draft reaches Change "
                + "Preview and you apply it. Click \"■ Stop\" to stop; answers that already "
                + "arrived are kept.");
        if (runFolder != null) {
            out.append("\n\nAnswers are saved as they arrive in:\n").append(runFolder);
        }
        return out.toString();
    }

    private String outcomeLines() {
        StringBuilder out = new StringBuilder();
        for (OntogeniaRun.StepOutcome outcome : run.outcomes()) {
            out.append(outcome.parsed() ? "✓ " : "✗ ").append(outcome.step().number()).append(". ")
               .append(shorten(outcome.step().label())).append(" — ")
               .append(outcome.parsed() ? outcome.detail() : firstLine(outcome.detail()))
               .append('\n');
        }
        return out.toString();
    }

    private void writeRunLog() {
        if (runFolder == null) {
            return;
        }
        LlmSettings settings = context.llm().settings();
        StringBuilder log = new StringBuilder("# Ontogenia run\n\n");
        log.append("- Started: ").append(startedAt).append('\n');
        log.append("- Finished: ").append(LocalDateTime.now()).append('\n');
        log.append("- Model: ").append(model).append('\n');
        log.append("- Temperature: ").append(settings.temperature())
           .append(" · max output tokens: ").append(settings.maxOutputTokens()).append('\n');
        log.append("- Mode: ").append(mode.label()).append('\n');
        log.append("- Design patterns: ").append(String.join(", ", readiness.patternNames()))
           .append('\n');
        for (String skipped : readiness.skippedPatterns()) {
            log.append("- Skipped pattern ").append(skipped).append('\n');
        }
        if (stopReason != null) {
            log.append("- ").append(stopReason).append('\n');
        }
        log.append("\n| Step | Competency question(s) | Parsed | Detail |\n|---|---|---|---|\n");
        for (OntogeniaRun.StepOutcome outcome : run.outcomes()) {
            log.append("| ").append(outcome.step().number()).append(" | ")
               .append(cell(String.join(" / ", outcome.step().questions()))).append(" | ")
               .append(outcome.parsed() ? "yes" : "no").append(" | ")
               .append(cell(firstLine(outcome.detail()))).append(" |\n");
        }
        if (!run.declaredImports().isEmpty()) {
            log.append("\nDeclared owl:imports (not fetched): ")
               .append(String.join(", ", run.declaredImports())).append('\n');
        }
        log.append("\nFiles: `scenario.txt` and `patterns.json` are the prompt inputs; "
                + "`step-NN.answer.md` is each raw answer; `merged.ttl` is the union of the "
                + "answers that parsed.\n");
        save("run.md", log.toString());
        if (run.hasParsedSteps()) {
            save("merged.ttl", run.cumulativeTurtle());
        }
    }

    private void save(String fileName, String text) {
        if (runFolder == null) {
            return;
        }
        try {
            GeneratedDraftStore.writeText(runFolder, fileName, text);
        } catch (IOException e) {
            context.reportStatus("Could not save " + fileName + ": " + e.getMessage());
        }
    }

    private static String cell(String text) {
        return text.replace("|", "\\|").replace("\n", " ");
    }

    private static String firstLine(String text) {
        // Parse failures start with a fixed header; the parser's reason is what helps.
        String value = text == null ? "" : text.replace("The generated Turtle did not parse:", "").trim();
        for (String line : value.split("\\R")) {
            if (!line.trim().isEmpty()) {
                return shorten(line.trim());
            }
        }
        return "";
    }

    private static String shorten(String text) {
        return text.length() <= 120 ? text : text.substring(0, 117) + "…";
    }

    /** Since 0.9.33: Ontogenia's system prompt with step 1's label language rule (unchanged without one). */
    static String systemPrompt(CopilotContext context) {
        return com.example.protege.copilot.llm.LabelLanguage.withRule(OntogeniaGenerator.SYSTEM_PROMPT,
                com.example.protege.copilot.llm.LabelLanguage.code(context.project().requirements().languages()));
    }
}
