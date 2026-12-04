package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.OwlApiCompat;
import com.example.protege.copilot.analysis.DirectNlOwlGenerator;
import com.example.protege.copilot.analysis.LexicalRetriever;
import com.example.protege.copilot.analysis.NeonGptGenerator;
import com.example.protege.copilot.analysis.NeonAutoRepair;
import com.example.protege.copilot.analysis.NeonDraftIntegrity;
import com.example.protege.copilot.analysis.DraftQualityReport;
import com.example.protege.copilot.analysis.DraftQualityValidator;
import com.example.protege.copilot.analysis.ChangeExplainer;
import com.example.protege.copilot.analysis.GeneratedProposalBuilder;
import com.example.protege.copilot.analysis.GeneratedDraftStore;
import com.example.protege.copilot.analysis.HeuristicExtractor;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.OntologyEntityLoader;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.analysis.OntogeniaRun;
import com.example.protege.copilot.analysis.LlmAnalyst;
import com.example.protege.copilot.model.CandidateConcept;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CandidateRelationship;
import com.example.protege.copilot.model.DomainNote;
import com.example.protege.copilot.model.ExtractionResult;
import com.example.protege.copilot.model.ProposedChange;

import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.RemoveAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shows what the analysis found and converts ticked items into reviewable change
 * proposals.
 *
 * Phase 2 deliberately removes direct mutation from this panel. It creates
 * {@link ChangeProposal}s; the workspace is the single place that applies reviewed
 * changes through Protégé's {@code OWLModelManager}.
 */
final class AnalysisPanel extends JPanel {

    private final CopilotContext context;
    private final Consumer<ChangeProposal> proposalSink;
    private final Consumer<String> generatedCqsSink;
    private final Consumer<String> generatedTurtleSink;

    private final JTextArea summaryArea = UiUtils.reportArea(5);

    private final JButton generateButton = new JButton("Generate ontology");

    /** v0.9.16: a target for the guided tour. */
    JButton generateButton() { return generateButton; }
    private final OntogeniaRunner ontogeniaRunner;
    /** Incremented by every start and every stop; callbacks from older runs are ignored. */
    private int generationRun;
    private boolean generationRunning;
    private final JLabel runHint = new JLabel();
    /** Since 0.9.26: the concept-extraction tables and buttons, hidden until asked for. */
    private JPanel body;
    private javax.swing.JScrollPane summaryScroll;
    private NeonGptGenerator.Result pendingNeonResult;
    private GeneratedDraftStore.NeonRunFiles pendingNeonFiles;
    private String pendingNeonArchiveWarning;
    private String pendingNeonIntegrityNote = "";
    /** Since 0.9.27: what the review says about the run in plain words (the note above stays in the record). */
    private NeonDraftIntegrity.Choice pendingNeonChoice;
    private boolean pendingNeonRecovered;
    private String pendingNeonServiceError;
    private NeonAutoRepair.Outcome pendingNeonRepair;
    /** v0.9.5: the live stage board, finished stages kept for a resume, and the report sink. */
    private NeonRunView.Board neonBoard;
    private final javax.swing.Timer neonTimer = new javax.swing.Timer(1000, event -> {
        if (generationRunning && neonBoard != null) showNeonBoard();
    });
    private final java.util.Map<String, String> neonSaved = new java.util.LinkedHashMap<>();
    private String neonSavedFingerprint = "";
    private String neonSavedWhen = "";
    private java.nio.file.Path neonProgressFile;
    private boolean neonResumed;
    private boolean neonStoppedAtReview;
    private boolean neonShowingOriginal;
    private java.util.function.BiConsumer<String, Object[]> neonReportSink = (a, b) -> { };
    /** Since 0.9.28 step 4 says a draft is on its way while a run is going. */
    private java.util.function.Consumer<Boolean> runStateSink = running -> { };
    /** The last Direct NL→OWL run, for its Run report; null before one. */
    private NeonRunView.DirectRun directRun;
    /** Which Ontogenia step produced each axiom of the draft being shown. */
    private java.util.Map<org.semanticweb.owlapi.model.OWLAxiom, String> ontogeniaOrigins =
            java.util.Collections.emptyMap();
    /** The last generated draft, and the Ontogenia one with the CQs its steps answered. */
    private ChangeProposal lastDraft;
    private ChangeProposal ontogeniaProposal;
    private java.util.List<String> ontogeniaAnswered = java.util.Collections.emptyList();

    AnalysisPanel(CopilotContext context, Consumer<ChangeProposal> proposalSink,
                  Consumer<String> generatedCqsSink, Consumer<String> generatedTurtleSink) {
        this.context = context;
        this.proposalSink = proposalSink;
        this.generatedCqsSink = generatedCqsSink;
        this.generatedTurtleSink = generatedTurtleSink;
        this.ontogeniaRunner = new OntogeniaRunner(this, context, new OntogeniaRunner.Host() {
            @Override
            public void progress(String text) {
                // Since 0.9.27 a growing log keeps the reader's place and follows new lines.
                UiUtils.setTextKeepingPlace(summaryArea, text, true);
            }

            @Override
            public void running(boolean running) {
                refreshFromModel();
            }

            @Override
            public String activeNamespace() {
                return resolveNamespaceForGeneration();
            }

            @Override
            public boolean hasActiveOntology() {
                return context.activeOntologyOrNull() != null;
            }

            @Override
            public OWLOntology activeOntology() {
                return context.activeOntologyOrNull();
            }

            @Override
            public void finished(OntologyGenerator.Result merged, OWLOntology documented,
                                 String provenance, List<String> warnings,
                                 java.util.Map<org.semanticweb.owlapi.model.OWLAxiom, String> origins) {
                ontogeniaOrigins = origins;
                showGeneratedTurtle(Methodology.ONTOGENIA, merged, documented, provenance, warnings);
                ontogeniaProposal = lastDraft;
                ontogeniaAnswered = ontogeniaRunner.answeredInLastRun();
            }
        });
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(4, 10, 4, 10));
        JPanel body = new JPanel(new BorderLayout());

        // The approved method's Run button is this step's main action, so it sits on top,
        // filled and bold; while a generation runs it turns into a red Stop button.
        runHint.setForeground(UiUtils.MUTED);
        // Button left, one-line hint beside it that truncates rather than wrapping under
        // the heading in a narrow view.
        JPanel runRow = new JPanel(new BorderLayout(10, 0));
        runRow.add(generateButton, BorderLayout.WEST);
        runRow.add(runHint, BorderLayout.CENTER);
        runRow.setBorder(new EmptyBorder(6, 0, 8, 0));
        JPanel top = new JPanel(new BorderLayout());
        top.add(runRow, BorderLayout.NORTH);
        body.add(top, BorderLayout.NORTH);

        summaryArea.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                openNeonStageAt(event.getPoint());
            }
        });
        // Since 0.9.30, as the tutorial says it: it said "click Run here", but the button reads "▶ Generate ontology"
        // before a method is approved and "▶ Run <method>" after.
        summaryArea.setText("Click the blue ▶ button above to run the method you approved in step 1. "
                + "Nothing changes in your ontology until step 4.");

        summaryScroll = UiUtils.scroll(summaryArea);
        // Since 0.9.29 the step is the run and its progress only: the old concept-extraction panel ("Show concept
        // extraction tools") is gone (NeOn-GPT's stage 3 does the same, and it was hard to understand).
        body.add(summaryScroll, BorderLayout.CENTER);

        generateButton.addActionListener(event -> generateOntology());
        generateButton.setToolTipText("Run the approved generation method over your "
                + "requirements and inputs, then review the generated axioms before applying");

        this.body = body;
        // In a short Protégé view the whole step scrolls instead of the tables vanishing.
        add(UiUtils.pageScroll(body, 360), BorderLayout.CENTER);

        refreshFromModel();
    }

    // ------------------------------------------------------------------ RIGOR-Lite (v0.9.7)

    private com.example.protege.copilot.analysis.RigorLiteGenerator.Result pendingRigorResult;
    private final java.util.Map<String, String> rigorSaved = new java.util.LinkedHashMap<>();
    private String rigorSavedFingerprint = "";
    private boolean rigorRunning;

    /** The first relational-schema input, read as RIGOR JSON or SQL DDL. */
    com.example.protege.copilot.analysis.RigorSchema rigorSchema() {
        for (com.example.protege.copilot.model.InputArtifact input
                : context.project().inputsOfType(com.example.protege.copilot.model.InputType.DB_SCHEMA)) {
            if (input.hasContent()) return com.example.protege.copilot.analysis.RigorSchema.parse(input.content());
        }
        throw new IllegalArgumentException("Add a relational schema in step 2: RIGOR's JSON or SQL DDL "
                + "(CREATE TABLE statements), as an input of kind \"Relational schema\".");
    }

    /** What RIGOR-Lite will work with, from the same reader that gates the run. */
    String rigorInputSummary() {
        StringBuilder out = new StringBuilder("RIGOR-Lite inputs\n\n");
        com.example.protege.copilot.analysis.RigorSchema schema = null;
        try {
            schema = rigorSchema();
            out.append("✓ Relational schema (").append(schema.format()).append("): ").append(schema.tables().size())
               .append(" tables, ").append(schema.columnCount()).append(" columns, ").append(schema.foreignKeyCount())
               .append(" foreign keys\n");
            out.append("     Order: ").append(String.join(" → ",
                    com.example.protege.copilot.analysis.RigorDirectMapping.order(schema))).append('\n');
            for (String warning : schema.warnings()) out.append("     ! ").append(warning).append('\n');
        } catch (IllegalArgumentException e) {
            out.append("✗ Relational schema: ").append(e.getMessage()).append('\n');
        }
        int documents = context.project().inputsOfType(com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT).size();
        int reuse = context.project().inputsOfType(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT).size();
        out.append(documents > 0 ? "✓ " : "○ ").append("Schema documentation: ").append(documents > 0 ? documents + "" : "none (optional)").append('\n');
        out.append(reuse > 0 ? "✓ " : "○ ").append("Ontologies to reuse: ").append(reuse > 0 ? reuse + "" : "none (optional)").append('\n');
        OWLOntology seed = context.activeOntologyOrNull();
        out.append(seed == null ? "○ " : "✓ ").append("Seed: ").append(seed == null ? "no ontology open"
                : "the open ontology (" + seed.getAxiomCount() + " axioms); new terms go in "
                  + resolveNamespaceForGeneration()).append("\n\n");
        if (schema != null) {
            int tables = schema.tables().size();
            out.append("Ready. Click \"▶ Run RIGOR-Lite\": per table, a deterministic direct mapping, then an "
                    + "LLM enrichment checked by RIGOR's rules and the Judge-LLM. About ").append(2 * tables)
               .append(" model calls (at most ").append(6 * tables).append(").");
            if (!rigorSaved.isEmpty()) out.append("\nA stopped run left ").append(rigorSaved.size())
                    .append(" finished table(s): Run offers to resume.");
        } else {
            out.append("Not ready: add the schema in step 2.");
        }
        return out.toString();
    }

    private String rigorFingerprint(com.example.protege.copilot.analysis.RigorSchema schema, String namespace,
                                    java.util.List<String> documents, java.util.List<String> external) {
        StringBuilder all = new StringBuilder(namespace);
        for (com.example.protege.copilot.model.InputArtifact input
                : context.project().inputsOfType(com.example.protege.copilot.model.InputType.DB_SCHEMA)) {
            all.append('\u0000').append(input.content());
        }
        all.append('\u0000').append(String.join("\u0000", documents)).append('\u0000').append(String.join("\u0000", external));
        return Integer.toHexString(all.toString().hashCode()) + ":" + all.length();
    }

    private void runRigorLite(Methodology method) {
        final com.example.protege.copilot.analysis.RigorSchema schema;
        try {
            schema = rigorSchema();
        } catch (IllegalArgumentException e) {
            UiUtils.showMessageDialog(this, e.getMessage(), "RIGOR-Lite input required", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String namespace = resolveNamespaceForGeneration();
        final String ontologyIri = namespace.replaceAll("[#/]$", "");
        final java.util.List<String> documents = new java.util.ArrayList<>();
        for (com.example.protege.copilot.model.InputArtifact input : context.project().inputs()) {
            if (input.hasContent() && (input.type() == com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT
                    || input.type() == com.example.protege.copilot.model.InputType.USER_STORIES)) {
                documents.add(input.name() + ":\n" + input.content());
            }
        }
        final java.util.List<String> external = new java.util.ArrayList<>();
        for (com.example.protege.copilot.model.InputArtifact input
                : context.project().inputsOfType(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT)) {
            com.example.protege.copilot.analysis.ReuseModuleExtractor.Loaded loaded =
                    com.example.protege.copilot.analysis.ReuseModuleExtractor.load(input.content());
            if (loaded.ok()) external.addAll(LexicalRetriever.cards(loaded.ontology(), input.name()));
        }
        java.util.List<String> order = com.example.protege.copilot.analysis.RigorDirectMapping.order(schema);
        String preview = com.example.protege.copilot.analysis.RigorLiteGenerator.genPromptPreview(schema, order.get(0), namespace);
        if (!PayloadGate.confirmAndCheck(this, context,
                com.example.protege.copilot.llm.LabelLanguage.withRule(
                        com.example.protege.copilot.analysis.RigorLiteGenerator.genSystemPrompt(), labelLanguage()), preview)) {
            return;
        }
        String fingerprint = rigorFingerprint(schema, namespace, documents, external);
        boolean canResume = !rigorSaved.isEmpty() && fingerprint.equals(rigorSavedFingerprint);
        javax.swing.JCheckBox judge = new javax.swing.JCheckBox("Judge each table's enrichment with a second model "
                + "call (RIGOR's Judge-LLM, recommended)", true);
        javax.swing.JRadioButton resume = new javax.swing.JRadioButton("Resume: keep the " + rigorSaved.size()
                + " finished table(s) of the stopped run", true);
        javax.swing.JRadioButton fresh = new javax.swing.JRadioButton("Start over");
        javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
        group.add(resume);
        group.add(fresh);
        JTextArea planText = UiUtils.reportArea(12);
        StringBuilder plan = new StringBuilder("RIGOR-Lite processes ").append(order.size())
                .append(" tables in foreign-key order:\n   ").append(String.join(" → ", order)).append("\n\n")
                .append("For each table: a deterministic direct mapping (no model call); context retrieved from your "
                + "documents, ontologies to reuse and the growing ontology (BM25, no embedding model); one Gen-LLM "
                + "call for the enrichment in Turtle; RIGOR's rules check it; then the Judge-LLM approves, corrects "
                + "or rejects it. At most three attempts per table; otherwise the table keeps its direct mapping.\n\n")
                .append("Model calls: about ").append(2 * order.size()).append(" with the Judge (at most ")
                .append(6 * order.size()).append("), about ").append(order.size()).append(" without.\n")
                .append("Provider: ").append(context.llm().settings().provider().label()).append(" · model ")
                .append(context.llm().settings().model())
                .append(context.llm().settings().isLocalEndpoint() ? "" : "\nA hosted provider receives the schema and "
                        + "retrieved context and may charge for the tokens.")
                .append("\nNothing changes in Protégé until you apply the changes in step 4.");
        planText.setText(plan.toString());
        planText.setCaretPosition(0);
        JPanel options = new JPanel(new java.awt.GridLayout(0, 1, 0, 2));
        options.add(judge);
        if (canResume) {
            options.add(resume);
            options.add(fresh);
        }
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(UiUtils.scroll(planText), BorderLayout.CENTER);
        panel.add(options, BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(620, 380));
        Object[] buttons = {"▶ Run RIGOR-Lite", "Cancel"};
        if (UiUtils.showOptionDialog(this, panel, "Run RIGOR-Lite", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]) != 0) {
            return;
        }
        final boolean useJudge = judge.isSelected();
        final boolean resumed = canResume && resume.isSelected();
        final java.util.Map<String, String> kept = resumed ? new java.util.LinkedHashMap<>(rigorSaved)
                : new java.util.LinkedHashMap<String, String>();
        if (!resumed) rigorSaved.clear();
        rigorSavedFingerprint = fingerprint;
        pendingRigorResult = null;
        pendingNeonResult = null;
        pendingNeonRepair = null;
        final String model = context.llm().settings().model();
        final OWLOntology seed = context.activeOntologyOrNull();
        generatedCqsSink.accept("");
        final int run = startGeneration();
        rigorRunning = true;
        neonBoard = new NeonRunView.Board(order, model, "RIGOR-Lite");
        neonTimer.restart();
        showNeonBoard();
        context.log("rigor_run", "model", model, "tables", order.size(), "judge", useJudge, "resumed", resumed);
        com.example.protege.copilot.analysis.RigorLiteGenerator.Progress progress =
                new com.example.protege.copilot.analysis.RigorLiteGenerator.Progress() {
            @Override
            public void onTable(int index, int total, String table, String step) {
                SwingUtilities.invokeLater(() -> {
                    if (run != generationRun || neonBoard == null) return;
                    neonBoard.started(table);
                    showNeonBoard();
                    context.reportStatus("RIGOR-Lite " + index + "/" + total + ": " + table + " · " + step);
                });
            }

            @Override
            public void onTableDone(int index, int total,
                                    com.example.protege.copilot.analysis.RigorLiteGenerator.TableRecord record,
                                    String acceptedDelta, boolean reused) {
                SwingUtilities.invokeLater(() -> {
                    rigorSaved.put(record.table(), acceptedDelta);
                    if (run != generationRun || neonBoard == null) return;
                    neonBoard.done(record.table(), NeonRunView.rigorTable(index, record), reused);
                    showNeonBoard();
                });
            }
        };
        final String language = labelLanguage();
        generationRequest = context.llm().runWorkflowAsync(client -> com.example.protege.copilot.analysis.RigorLiteGenerator.run(
                    schema, namespace, ontologyIri, seed, documents, external,
                    com.example.protege.copilot.llm.LabelLanguage.wrap(client, language), progress,
                    new com.example.protege.copilot.analysis.RigorLiteGenerator.Options(useJudge, kept)),
                result -> {
                    if (!finishGeneration(run)) return;
                    rigorRunning = false;
                    neonTimer.stop();
                    showNeonBoard();
                    rigorSaved.clear();
                    pendingRigorResult = result;
                    String turtle = com.example.protege.copilot.analysis.RigorLiteGenerator.turtle(result.axioms(), namespace);
                    OntologyGenerator.Result parsed = OntologyGenerator.parse(turtle);
                    String provenance = "RIGOR-Lite (" + schema.format() + " schema, " + order.size() + " tables, Judge "
                            + (useJudge ? "on" : "off") + ", " + result.calls() + " model calls" + (resumed ? ", resumed" : "")
                            + "). Each row's origin names its table; see the Run report tab.";
                    List<String> warnings = new ArrayList<>(schema.warnings());
                    for (com.example.protege.copilot.analysis.RigorLiteGenerator.TableRecord t : result.tables()) {
                        if (t.outcome().startsWith("direct mapping only")) warnings.add("Table " + t.table() + ": " + t.outcome());
                    }
                    showGeneratedTurtle(method, parsed, parsed.isParsed() ? parsed.ontology() : null, provenance, warnings);
                    neonReportSink.accept(NeonRunView.rigorReport(result, schema, model, useJudge, resumed), null);
                },
                error -> {
                    if (!finishGeneration(run)) return;
                    rigorRunning = false;
                    neonTimer.stop();
                    int done = rigorSaved.size();
                    summaryArea.setText((neonBoard == null ? "" : neonBoard.render(System.currentTimeMillis(), false) + "\n")
                            + "RIGOR-Lite stopped. No ontology changes were applied.\n\n" + error
                            + (done == 0 ? "" : "\n\n" + done + " finished table(s) are saved: click \"▶ Run RIGOR-Lite\" "
                               + "to resume from table " + (done + 1) + ", or start over."));
                    summaryArea.setCaretPosition(0);
                    context.reportStatus("RIGOR-Lite stopped; nothing applied.");
                });
    }

    /** What NeOn-GPT will work with, from the same check that gates the run (prepare). */
    String neonInputSummary() {
        com.example.protege.copilot.model.CopilotProject project = context.project();
        com.example.protege.copilot.model.ProjectRequirements r = project.requirements();
        StringBuilder out = new StringBuilder("NeOn-GPT inputs\n\n");
        String description = (r.description() + " " + r.domain()).trim();
        out.append(description.isEmpty() ? "✗ " : "✓ ").append("Domain description (Purpose & scope): ")
           .append(description.isEmpty() ? "missing (required)"
                   : description.split("\\s+").length + " words").append('\n');
        out.append("✓ Namespace for new terms: ").append(resolveNamespaceForGeneration())
           .append(context.activeOntologyOrNull() == null ? " (no ontology open: create or open one before reviewing)" : "")
           .append('\n');
        int keywords = 0;
        for (String keyword : project.neonKeywords().split("[,;\n]")) if (!keyword.trim().isEmpty()) keywords++;
        out.append(project.neonPersona().trim().isEmpty() ? "○ " : "✓ ").append("Persona: ")
           .append(project.neonPersona().trim().isEmpty() ? "none (optional)" : "set").append('\n');
        out.append(keywords == 0 ? "○ " : "✓ ").append("Domain keywords: ")
           .append(keywords == 0 ? "none (optional; 10-15 recommended)"
                   : keywords + (keywords < 10 || keywords > 15 ? " (10-15 recommended)" : "")).append('\n');
        out.append(project.neonFewShot().trim().isEmpty() ? "○ " : "✓ ").append("Few-shot examples: ")
           .append(project.neonFewShot().trim().isEmpty() ? "none (optional)" : "set").append('\n');
        int reuseInputs = 0;
        int reuseChars = 0;
        for (com.example.protege.copilot.model.InputArtifact input
                : project.inputsOfType(com.example.protege.copilot.model.InputType.ONTOLOGY_FRAGMENT)) {
            if (input.hasContent()) { reuseInputs++; reuseChars += input.content().length(); }
        }
        out.append(reuseInputs > 0 ? "✓ " : "○ ").append("Ontology to reuse: ")
           .append(reuseInputs == 0 ? "none (optional)"
                   : reuseInputs + " input(s), " + reuseChars + " characters"
                     + (reuseChars > 12000 ? "; only about 12,000 are sent, the rest is cut off "
                        + "(\"Keep only the terms I need…\" in Inputs makes it smaller)" : ""))
           .append('\n');
        int documents = project.inputsOfType(com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT).size()
                + project.inputsOfType(com.example.protege.copilot.model.InputType.USER_STORIES).size();
        out.append(documents > 0 ? "✓ " : "○ ").append("Supporting documents: ")
           .append(documents > 0 ? documents + "" : "none (optional)").append('\n');
        out.append("○ Competency questions: NeOn-GPT writes them in stage 2; you review them at the checkpoint");
        if (!project.inputsOfType(com.example.protege.copilot.model.InputType.COMPETENCY_QUESTIONS).isEmpty()) {
            out.append(" (your own CQ inputs are for the other methods and are not sent)");
        }
        out.append("\n\n");
        try {
            NeonGptGenerator.Request request = NeonGptGenerator.prepare(project, resolveNamespaceForGeneration());
            out.append("Ready. Click \"▶ Run NeOn-GPT\": ").append(request.stageCount())
               .append(" model calls, with a pause to review the CQs after stage 2.");
            if (!neonSaved.isEmpty() && request.fingerprint().equals(neonSavedFingerprint)) {
                out.append("\nA stopped run left ").append(savedModelStages(request))
                   .append(" finished stage(s): Run offers to resume.");
            }
        } catch (IllegalArgumentException e) {
            out.append("Not ready: ").append(e.getMessage());
        }
        return out.toString();
    }

    /** What Ontogenia has to work with right now, from the same check that gates the run. */
    private String ontogeniaInputSummary() {
        context.project().syncCompetencyQuestionsFromInputs();
        com.example.protege.copilot.analysis.OntogeniaGenerator.Readiness r =
                com.example.protege.copilot.analysis.OntogeniaGenerator.check(context.project());
        StringBuilder out = new StringBuilder("Ontogenia inputs\n\n");
        out.append(r.cqCount() > 0 ? "✓ " : "✗ ").append("Competency questions: ")
           .append(r.cqCount() == 0 ? "none yet (required)" : r.cqCount() + " in "
                   + r.groups().size() + " input(s)").append('\n');
        for (com.example.protege.copilot.analysis.OntogeniaGenerator.CqGroup group : r.groups()) {
            for (String question : group.questions()) {
                out.append("     · ").append(question).append('\n');
            }
        }
        out.append(r.patterns().isEmpty() ? "✗ " : "✓ ").append("Design patterns: ")
           .append(r.patterns().isEmpty() ? "none yet (required)"
                   : String.join(", ", r.patternNames())).append('\n');
        out.append(r.scenario().isEmpty() ? "○ " : "✓ ").append("Scenario: ")
           .append(r.scenario().isEmpty() ? "none (optional: add a user story or a description)"
                   : "from " + r.scenarioSource()).append("\n\n");
        if (r.ready()) {
            out.append("Ready. Click \"Run Ontogenia\": one model call per competency question.");
        } else {
            out.append("Not ready. Add the missing inputs in step 2.");
        }
        for (String warning : r.warnings()) {
            out.append("\n• ").append(warning);
        }
        return out.toString();
    }

    // ----------------------------------------------------------------- analysis

    /** Re-reads the extraction result into the tables. */
    void refreshFromModel() {
        ExtractionResult result = context.project().extraction();
        if (!result.isEmpty() || !result.summary().isEmpty()) {
            summaryArea.setText(result.summary());
            summaryArea.setCaretPosition(0);
        } else if (Methodology.ONTOGENIA.name().equals(context.project().approvedMethod())
                && !ontogeniaRunner.isRunning()) {
            // Say what the run would send, so the user can see what has been added.
            summaryArea.setText(ontogeniaInputSummary());
            summaryArea.setCaretPosition(0);
        } else if (Methodology.NEON_GPT.name().equals(context.project().approvedMethod())
                && !generationRunning && neonBoard == null) {
            summaryArea.setText(neonInputSummary());
            summaryArea.setCaretPosition(0);
        } else if (Methodology.RIGOR.name().equals(context.project().approvedMethod())
                && !generationRunning && neonBoard == null) {
            summaryArea.setText(rigorInputSummary());
            summaryArea.setCaretPosition(0);
        }
        refreshGenerateButton();
    }

    /** Run button text, colour and hint for the approved method and the current state. */
    private void refreshGenerateButton() {
        String approved = context.project().approvedMethod();
        boolean running = ontogeniaRunner.isRunning() || generationRunning;
        if (running) {
            generateButton.setText("■ Stop");
            generateButton.setEnabled(true);
            runHint.setText("Generation running… Stop keeps nothing in Protégé.");
        } else if (Methodology.DIRECT_NL_OWL.name().equals(approved)) {
            generateButton.setText("▶ Run Direct NL→OWL");
            generateButton.setEnabled(true);
        } else if (Methodology.NEON_GPT.name().equals(approved)) {
            generateButton.setText("▶ Run NeOn-GPT");
            generateButton.setEnabled(true);
        } else if (Methodology.RIGOR.name().equals(approved)) {
            generateButton.setText("▶ Run RIGOR-Lite");
            generateButton.setEnabled(true);
        } else if (Methodology.ONTOGENIA.name().equals(approved)) {
            generateButton.setText("▶ Run Ontogenia");
            generateButton.setEnabled(true);
        } else if (approved.isEmpty()) {
            generateButton.setText("▶ Generate ontology");
            generateButton.setEnabled(true);
        } else {
            Methodology approvedMethod = Methodology.findByName(approved);
            generateButton.setText(approvedMethod != null && !approvedMethod.executable()
                    ? "Generation planned" : "▶ Generate ontology");
            generateButton.setEnabled(approvedMethod == null || approvedMethod.executable());
        }
        if (!running) {
            runHint.setText(approved.isEmpty() ? "Approve a method in step 1 (Purpose & scope) first."
                    : "Nothing changes in Protégé until step 4.");
        }
        UiUtils.stylePrimary(generateButton, running ? UiUtils.STOP : UiUtils.PRIMARY);
        runStateSink.accept(running);
    }

    /**
     * Since 0.9.29: a run that is one model call (Direct NL→OWL, the Turtle repair) has no stage board, so its first
     * line keeps changing ("Working on your request…", "The model is writing its answer…", … with the seconds).
     */
    private Working singleCallWorking;

    private void showSingleCallWorking(String rest) {
        stopSingleCallWorking();
        singleCallWorking = Working.start(text -> {
            summaryArea.setText(text + "\n\n" + rest);
            summaryArea.setCaretPosition(0);
        }, Working.MODEL);
    }

    private void stopSingleCallWorking() {
        if (singleCallWorking != null) singleCallWorking.stop();
        singleCallWorking = null;
    }

    /** Since 0.9.31: the request this step started (the draft, a run, or the Turtle repair). */
    private java.util.concurrent.Future<?> generationRequest;

    private int startGeneration() {
        generationRunning = true;
        generationRun++;
        refreshGenerateButton();
        return generationRun;
    }

    /** True for callbacks of the run still in progress; false once stopped or superseded. */
    private boolean finishGeneration(int run) {
        if (run != generationRun) {
            return false;
        }
        stopSingleCallWorking();
        generationRunning = false;
        refreshGenerateButton();
        return true;
    }

    private void stopGeneration() {
        if (ontogeniaRunner.isRunning()) {
            ontogeniaRunner.requestStop();
            return;
        }
        generationRun++;          // late replies from the stopped run are ignored
        stopSingleCallWorking();
        generationRunning = false;
        // Since 0.9.31 only this step's own request (cancelCurrent could hit another panel's).
        context.llm().cancel(generationRequest);
        generationRequest = null;
        refreshGenerateButton();
        if (neonTimer.isRunning() && neonBoard != null) {
            neonTimer.stop();
            int kept = neonBoard.finishedCount();
            String unit = rigorRunning ? "table" : "stage";
            summaryArea.setText(neonBoard.render(System.currentTimeMillis(), false)
                    + "\nStopped. Nothing was applied to Protégé."
                    + (kept == 0 ? "" : "\n" + kept + " finished " + unit + "(s) are saved: click the Run button "
                       + "again to resume from " + unit + " " + (kept + 1) + ", or start over."));
            rigorRunning = false;
            summaryArea.setCaretPosition(0);
        } else {
            summaryArea.setText("Stopped. Nothing was applied to Protégé.");
        }
        context.reportStatus("Generation stopped by you.");
    }

    /** Since 0.9.33: asked before a run; false when something is missing (the workspace marks it red). */
    private java.util.function.BooleanSupplier beforeRun = () -> true;

    void setBeforeRun(java.util.function.BooleanSupplier check) {
        beforeRun = check == null ? () -> true : check;
    }

    private void generateOntology() {
        if (ontogeniaRunner.isRunning() || generationRunning) {
            stopGeneration();
            return;
        }
        if (!beforeRun.getAsBoolean()) return;
        String approved = context.project().approvedMethod();
        if (approved.isEmpty()) {
            UiUtils.showMessageDialog(this,
                    "No generation method has been approved yet.\n\n"
                    + "Go to Purpose & scope, click \"Recommend a method\", then approve "
                    + "an available method.",
                    "No method approved", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Methodology method = Methodology.findByName(approved);
        if (method == null) {
            return;
        }
        if (!method.executable()) {
            UiUtils.showMessageDialog(this,
                    method.name() + " is profiled for recommendation/comparison, but its full "
                    + "research pipeline is planned for the next phase.\n\n"
                    + "This build executes Direct NL→OWL, NeOn-GPT, Ontogenia and RIGOR-Lite.",
                    "Method integration planned", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // Since 0.9.30: no model yet? Say so before any run window opens.
        if (!ModelSetup.check(this, context)) {
            return;
        }
        if (Methodology.NEON_GPT.name().equals(method.name())) {
            runNeonGpt(method);
            return;
        }
        if (Methodology.RIGOR.name().equals(method.name())) {
            runRigorLite(method);
            return;
        }
        if (Methodology.ONTOGENIA.name().equals(method.name())) {
            ontogeniaRunner.start();
            return;
        }
        if (!Methodology.DIRECT_NL_OWL.name().equals(method.name())) {
            UiUtils.showMessageDialog(this,
                    "This build has no execution adapter for " + method.name() + ".",
                    "Method unavailable", JOptionPane.WARNING_MESSAGE);
            return;
        }

        pendingNeonResult = null;
        pendingNeonFiles = null;
        pendingNeonIntegrityNote = "";
        pendingNeonChoice = null;
        pendingNeonRecovered = false;
        pendingNeonServiceError = null;
        pendingNeonRepair = null;
        pendingNeonArchiveWarning = null;
        context.project().syncCompetencyQuestionsFromInputs();
        String baseIri = resolveNamespaceForGeneration();
        // Since 0.9.33: step 1's label language, as one added rule (none for no language or English).
        String systemPrompt = com.example.protege.copilot.llm.LabelLanguage.withRule(
                DirectNlOwlGenerator.systemPrompt(), labelLanguage());
        String userPrompt = DirectNlOwlGenerator.userPrompt(context.project(), baseIri);
        if (!PayloadGate.confirmAndCheck(this, context, systemPrompt, userPrompt)) {
            return;
        }

        final int run = startGeneration();
        String model = context.llm().settings().model();
        directRun = new NeonRunView.DirectRun(model, baseIri, systemPrompt.length(), userPrompt.length(),
                directInputsSent(context.project()));
        // Since 0.9.24: Direct NL→OWL runs are logged like the other methods' runs.
        context.log("direct_run", "model", model, "prompt_chars", systemPrompt.length() + userPrompt.length());
        publishDirectReport();
        showSingleCallWorking("Direct NL→OWL with " + model + ": one model call writes a Turtle draft. Nothing is "
                + "written to Protégé until the axioms reach Change Preview and you press Apply.");
        context.reportStatus("Direct NL→OWL generation running on " + model + "…");

        final Methodology chosen = method;
        generationRequest = context.llm().completeAsync(systemPrompt, userPrompt,
                answer -> {
                    if (!finishGeneration(run)) return;
                    OntologyGenerator.Result result = OntologyGenerator.parse(answer);
                    if (!result.isParsed()) {
                        directRun.unparsed(result);
                        publishDirectReport();
                        showGeneratedTurtle(chosen, result, null);
                        context.reportStatus("Direct NL→OWL returned Turtle that did not parse.");
                        return;
                    }
                    directRun.parsed(result.ontology());
                    publishDirectReport();
                    showGeneratedTurtle(chosen, result, result.ontology());
                },
                error -> {
                    if (!finishGeneration(run)) return;
                    directRun.failed(String.valueOf(error));
                    publishDirectReport();
                    summaryArea.setText("Direct NL→OWL generation failed.\n\n" + error);
                    context.reportStatus("Direct NL→OWL generation failed.");
                });
    }

    /** Runs the staged NeOn-GPT adapter; keeps the existing review and validation. */
    private void runNeonGpt(Methodology method) {
        // NeOn-GPT creates its own CQs. Other methods may consume user CQ inputs.
        NeonGptGenerator.Request request;
        try {
            request = NeonGptGenerator.prepare(context.project(), resolveNamespaceForGeneration());
        } catch (IllegalArgumentException e) {
            UiUtils.showMessageDialog(this, e.getMessage(),
                    "NeOn-GPT input required", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (!PayloadGate.confirmAndCheck(this, context,
                com.example.protege.copilot.llm.LabelLanguage.withRule(NeonGptGenerator.firstSystemPrompt(request),
                        labelLanguage()), NeonGptGenerator.firstUserPrompt(request))) {
            return;
        }
        // One dialog: the plan, the CQ checkpoint and, after a stopped run, resume.
        boolean canResume = !neonSaved.isEmpty() && request.fingerprint().equals(neonSavedFingerprint);
        NeonRunView.Plan plan = NeonRunView.askRunPlan(this, request, context.llm().settings(),
                canResume ? savedModelStages(request) : 0, neonSavedWhen, context);
        if (plan == null) return;
        final java.util.Map<String, String> resume = plan.resume
                ? NeonRunView.copy(neonSaved) : java.util.Collections.<String, String>emptyMap();
        if (!plan.resume) {
            neonSaved.clear();
            neonProgressFile = null;
        }
        neonSavedFingerprint = request.fingerprint();
        neonSavedWhen = java.time.LocalTime.now().withNano(0).toString();
        neonResumed = plan.resume;
        neonStoppedAtReview = false;
        neonShowingOriginal = false;

        pendingNeonResult = null;
        pendingNeonFiles = null;
        pendingNeonIntegrityNote = "";
        pendingNeonChoice = null;
        pendingNeonRecovered = false;
        pendingNeonServiceError = null;
        pendingNeonRepair = null;
        pendingNeonArchiveWarning = null;
        final String model = context.llm().settings().model();
        generatedCqsSink.accept("");
        final int run = startGeneration();
        neonBoard = new NeonRunView.Board(NeonGptGenerator.stageNames(request.hasReuse()), model);
        neonTimer.restart();
        showNeonBoard();
        context.reportStatus("NeOn-GPT staged generation started on " + model + ".");
        context.log("neon_run", "model", model, "resumed", plan.resume, "cq_review", plan.reviewCqs,
                "reused_stages", resume.size());

        NeonGptGenerator.CqReviewer reviewer = plan.reviewCqs ? cqs -> reviewCqsOnEdt(run, cqs) : null;
        NeonGptGenerator.Progress progress = new NeonGptGenerator.Progress() {
            @Override
            public void onStep(int step, int total, String name) {
                SwingUtilities.invokeLater(() -> {
                    if (run != generationRun || neonBoard == null) return;
                    neonBoard.started(name);
                    showNeonBoard();
                    context.reportStatus("NeOn-GPT " + step + "/" + total + ": " + name);
                });
            }

            @Override
            public void onStageDone(int step, int total, String name, String output, boolean reused) {
                SwingUtilities.invokeLater(() -> {
                    // Saved even after Stop: a finished stage is worth keeping for a resume.
                    neonSaved.put(name, output);
                    writeNeonProgress();
                    if (run != generationRun || neonBoard == null) return;
                    neonBoard.done(name, output, reused);
                    showNeonBoard();
                });
            }
        };
        final String neonLanguage = labelLanguage();
        generationRequest = context.llm().runWorkflowAsync(client -> NeonGptGenerator.run(request,
                    com.example.protege.copilot.llm.LabelLanguage.wrap(client, neonLanguage), progress,
                    new NeonGptGenerator.Options(reviewer, resume)),
                result -> {
                    if (!finishGeneration(run)) return;
                    neonTimer.stop();
                    showNeonBoard();
                    generatedCqsSink.accept(result.generatedCompetencyQuestions());
                    // The run is complete: nothing left to resume.
                    neonSaved.clear();
                    deleteNeonProgress();
                    // Archive BEFORE any parse/repair branch. Keep run provenance alive
                    // through the later asynchronous syntax-repair callback.
                    pendingNeonResult = result;
                    try {
                        pendingNeonFiles = GeneratedDraftStore.archiveNeonRun(
                                result.turtle(), result.auditMarkdown(),
                                context.project().requirements().title());
                    } catch (java.io.IOException e) {
                        pendingNeonArchiveWarning = "Could not archive NeOn-GPT stage trace: "
                                + e.getMessage() + ". The run remains in memory for review.";
                    }
                    NeonDraftIntegrity.Choice safe = NeonDraftIntegrity.choose(result);
                    pendingNeonIntegrityNote = safe.note();
                    pendingNeonChoice = safe;
                    pendingNeonRecovered = !result.recoveryNotes().isEmpty();
                    pendingNeonServiceError = null;
                    if (!result.recoveryNotes().isEmpty()) {
                        pendingNeonIntegrityNote += (pendingNeonIntegrityNote.isEmpty() ? "" : "\n")
                                + String.join("\n", result.recoveryNotes());
                    }
                    OntologyGenerator.Result parsed = safe.result();
                    final OntologyGenerator.Result originalDraft = parsed;
                    final OWLOntology targetAtGeneration = context.activeOntologyOrNull();
                    final String domainContext = context.project().requirements().toPromptBlock();
                    generateButton.setEnabled(false);
                    summaryArea.setText(neonBoard.render(System.currentTimeMillis(), false)
                            + "\nAll stages finished. Checking the draft (Turtle syntax, OWL 2 DL, reasoner); "
                            + "if a check fails, up to two repair requests follow, with the reasons…");
                    generationRequest = context.llm().runWorkflowAsync(client -> NeonAutoRepair.run(originalDraft,
                            targetAtGeneration, context.modelManager(), request.baseIri(), domainContext,
                            com.example.protege.copilot.llm.LabelLanguage.wrap(client, neonLanguage)), outcome -> {
                        pendingNeonRepair = outcome;
                        generateButton.setEnabled(true);
                        pendingNeonIntegrityNote += "\n" + outcome.summary();
                        if (pendingNeonFiles != null) {
                            try { pendingNeonFiles.record("Automatic verification/repair: "
                                    + outcome.summary() + "\n" + String.join("\n", outcome.trace())); }
                            catch (java.io.IOException ex) { pendingNeonArchiveWarning = ex.getMessage(); }
                        }
                        OntologyGenerator.Result best = outcome.draft();
                        showGeneratedTurtle(method, best, best.isParsed() ? best.ontology() : null);
                        publishNeonReport(method);
                        // Since 0.9.27 a short line; the full summary is in the Run report and the record.
                        context.reportStatus("NeOn-GPT finished. The draft is in step 4, Review & apply.");
                    }, error -> {
                        // Never lose a parseable original draft because the correction provider failed.
                        generateButton.setEnabled(true);
                        pendingNeonIntegrityNote += "\nVerification/repair service failure: " + error;
                        pendingNeonServiceError = String.valueOf(error);
                        showGeneratedTurtle(method, originalDraft,
                                originalDraft.isParsed() ? originalDraft.ontology() : null);
                        publishNeonReport(method);
                    });
                },
                error -> {
                    if (!finishGeneration(run)) return;
                    neonTimer.stop();
                    int kept = savedModelStages(request);
                    String resumeNote = kept == 0 ? "" : "\n\n" + kept + " finished stage(s) are saved"
                            + (neonProgressFile == null ? "" : " (" + neonProgressFile + ")")
                            + ". Click \"Run NeOn-GPT\" to resume from stage " + (kept + 1)
                            + ", or start over.";
                    summaryArea.setText((neonBoard == null ? "" : neonBoard.render(System.currentTimeMillis(), false) + "\n")
                            + (neonStoppedAtReview
                                ? "Stopped at the competency-question review. No ontology changes were applied."
                                : "NeOn-GPT generation stopped. No ontology changes were applied.\n\n" + error)
                            + resumeNote);
                    summaryArea.setCaretPosition(0);
                    context.reportStatus(neonStoppedAtReview ? "NeOn-GPT stopped at the CQ review; nothing applied."
                            : "NeOn-GPT generation failed; nothing applied.");
                });
    }

    /** Model stages already saved for this request (the reviewed-CQ record is not a call). */
    private int savedModelStages(NeonGptGenerator.Request request) {
        int count = 0;
        for (String name : NeonGptGenerator.stageNames(request.hasReuse())) {
            if (neonSaved.containsKey(name)) count++; else break;
        }
        return count;
    }

    /** Runs on the worker thread: shows the CQ checkpoint on the EDT and waits for the answer. */
    private String reviewCqsOnEdt(int run, String cqs) {
        final String[] answer = new String[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                if (run != generationRun) return;
                if (neonBoard != null) {
                    neonBoard.review("waiting for you");
                    showNeonBoard();
                }
                context.reportStatus("NeOn-GPT is waiting for your review of the competency questions.");
                answer[0] = NeonRunView.reviewCqs(this, neonSaved.get("Requirements specification"), cqs);
                if (answer[0] == null) {
                    neonStoppedAtReview = true;
                } else if (neonBoard != null) {
                    neonBoard.review(answer[0].trim().equals(cqs.trim()) ? "accepted as generated"
                            : "you edited the CQs; later stages use your version");
                    showNeonBoard();
                }
                context.log("neon_cq_review", "decision", answer[0] == null ? "stopped"
                        : answer[0].trim().equals(cqs.trim()) ? "accepted" : "edited");
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.lang.reflect.InvocationTargetException e) {
            return null;
        }
        return answer[0];
    }

    private void showNeonBoard() {
        if (neonBoard == null) return;
        // Since 0.9.27 the board, redrawn every second, no longer jumps: it stays where the reader is.
        UiUtils.setTextKeepingPlace(summaryArea, neonBoard.render(System.currentTimeMillis(), generationRunning), false);
    }

    /** Opens a finished stage's output when its line on the board is clicked. */
    private void openNeonStageAt(java.awt.Point point) {
        if (neonBoard == null) return;
        try {
            int offset = summaryArea.viewToModel2D(point);
            int line = summaryArea.getLineOfOffset(offset);
            String text = summaryArea.getText(summaryArea.getLineStartOffset(line),
                    summaryArea.getLineEndOffset(line) - summaryArea.getLineStartOffset(line));
            java.util.regex.Matcher finished = java.util.regex.Pattern.compile("^✓ (\\d+)\\. ").matcher(text);
            if (!finished.find()) return;
            int stage = Integer.parseInt(finished.group(1)) - 1;
            String output = neonBoard.output(stage);
            if (output == null) return;
            JTextArea area = UiUtils.reportArea(22);
            area.setText(output);
            area.setCaretPosition(0);
            javax.swing.JScrollPane scroll = UiUtils.scroll(area);
            scroll.setPreferredSize(new Dimension(700, 460));
            UiUtils.showMessageDialog(this, scroll, (stage + 1) + ". " + neonBoard.name(stage),
                    JOptionPane.PLAIN_MESSAGE);
        } catch (javax.swing.text.BadLocationException ignored) {
            // A click outside the text opens nothing.
        }
    }

    /** Saves the finished stages as they arrive, so a crash or Stop loses nothing. */
    private void writeNeonProgress() {
        try {
            if (neonProgressFile == null) {
                neonProgressFile = GeneratedDraftStore.newNeonProgressFile(context.project().requirements().title());
            }
            StringBuilder out = new StringBuilder("# NeOn-GPT run in progress (finished stages)\n\n");
            for (java.util.Map.Entry<String, String> stage : neonSaved.entrySet()) {
                out.append("## ").append(stage.getKey()).append("\n\n```text\n")
                   .append(stage.getValue().replace("```", "` ` `")).append("\n```\n\n");
            }
            java.nio.file.Files.write(neonProgressFile, out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException | RuntimeException e) {
            context.reportStatus("Could not save NeOn-GPT progress: " + e.getMessage()
                    + ". The finished stages are kept in memory for a resume.");
        }
    }

    private void deleteNeonProgress() {
        if (neonProgressFile == null) return;
        try { java.nio.file.Files.deleteIfExists(neonProgressFile); } catch (java.io.IOException ignored) { }
        neonProgressFile = null;
    }

    /** Sends the run report (stages, checks, repairs) to the step-4 "NeOn-GPT run" tab. */
    private void publishNeonReport(Methodology method) {
        if (pendingNeonResult == null) return;
        boolean canSwitch = pendingNeonRepair != null && pendingNeonRepair.repaired()
                && pendingNeonRepair.original() != null && pendingNeonRepair.original().isParsed();
        OntologyGenerator.Result shown = pendingNeonRepair == null ? null
                : neonShowingOriginal ? pendingNeonRepair.original() : pendingNeonRepair.draft();
        String coverage = com.example.protege.copilot.analysis.NeonProvenance.coverage(pendingNeonResult,
                shown != null && shown.isParsed() ? shown.ontology() : null);
        String report = NeonRunView.report(pendingNeonResult, pendingNeonRepair, context.llm().settings().model(),
                neonResumed, pendingNeonFiles == null ? null : pendingNeonFiles.trace(),
                pendingNeonFiles == null ? null : pendingNeonFiles.original(), pendingNeonIntegrityNote,
                neonShowingOriginal, coverage);
        String label = !canSwitch ? null
                : neonShowingOriginal ? "Review the repaired draft instead" : "Review the original draft instead";
        neonReportSink.accept(report, label == null ? null : new Object[]{label, (Runnable) () -> {
            neonShowingOriginal = !neonShowingOriginal;
            OntologyGenerator.Result chosen = neonShowingOriginal ? pendingNeonRepair.original() : pendingNeonRepair.draft();
            context.log("neon_draft_choice", "shown", neonShowingOriginal ? "original" : "repaired");
            showGeneratedTurtle(method, chosen, chosen.ontology());
            publishNeonReport(method);
        }});
    }

    /** Sends the Direct NL→OWL run report to the step-4 "Run report" tab. */
    private void publishDirectReport() {
        if (directRun != null) neonReportSink.accept(directRun.report(), null);
    }

    /** What a Direct NL→OWL prompt carries, one line each, as DirectNlOwlGenerator.userPrompt builds it. */
    static List<String> directInputsSent(com.example.protege.copilot.model.CopilotProject project) {
        List<String> out = new ArrayList<>();
        com.example.protege.copilot.model.ProjectRequirements r = project.requirements();
        List<String> brief = new ArrayList<>();
        if (!r.title().trim().isEmpty()) brief.add("title");
        if (!r.domain().trim().isEmpty()) brief.add("domain");
        if (!r.description().trim().isEmpty()) brief.add("description");
        if (!r.intendedPurpose().trim().isEmpty()) brief.add("intended purpose");
        out.add("Purpose & scope: " + (brief.isEmpty() ? "nothing filled in" : String.join(", ", brief))
                + " (plus any size, reuse, methodology, language and constraint choices)");
        int cqs = project.competencyQuestions().size();
        out.add(cqs == 0 ? "Competency questions: none" : "Competency questions: " + cqs);
        for (com.example.protege.copilot.model.InputArtifact artifact : project.inputs()) {
            if (!artifact.hasContent()) continue;
            if (artifact.type() != com.example.protege.copilot.model.InputType.DOMAIN_DOCUMENT
                    && artifact.type() != com.example.protege.copilot.model.InputType.USER_STORIES) continue;
            String name = artifact.name().trim().isEmpty() ? "" : " \"" + artifact.name().trim() + "\"";
            out.add(artifact.type().label() + name + (artifact.content().length() > 9000
                    ? " (clipped to its first 9,000 characters)" : ""));
        }
        out.add("Not sent: ontologies to reuse, schemas and patterns (Direct NL→OWL does not use them)");
        return out;
    }

    /** Told true while a generation runs and false when it ends. */
    void setRunStateSink(java.util.function.Consumer<Boolean> sink) {
        runStateSink = sink == null ? running -> { } : sink;
    }

    /** The step-4 tab receives the report text, and an optional {label, action} switch. */
    void setNeonReportSink(java.util.function.BiConsumer<String, Object[]> sink) {
        neonReportSink = sink == null ? (a, b) -> { } : sink;
    }

    /** Shows what came back and, when it parsed, offers to merge it. */
    private void showGeneratedTurtle(Methodology method, OntologyGenerator.Result result,
                                     OWLOntology generated) {
        showGeneratedTurtle(method, result, generated, null, new ArrayList<>());
    }

    /** Shared review pipeline, with method-specific provenance and safety warnings. */
    private void showGeneratedTurtle(Methodology method, OntologyGenerator.Result result,
                                     OWLOntology generated, String runProvenance,
                                     List<String> runWarnings) {
        boolean ontogenia = Methodology.ONTOGENIA.name().equals(method.name());
        boolean neonRun = Methodology.NEON_GPT.name().equals(method.name());
        if (generated == null) {
            JTextArea area = UiUtils.reportArea(24);
            area.setText(result.turtle());
            area.setCaretPosition(0);
            // Say where it failed, and put the caret on that line so the user sees it at once.
            com.example.protege.copilot.verification.SyntaxErrorLocation at =
                    com.example.protege.copilot.verification.SyntaxErrorLocation.find(result.error(), result.turtle());
            if (at.located()) {
                try {
                    int start = area.getLineStartOffset(Math.min(at.line(), area.getLineCount()) - 1);
                    int end = area.getLineEndOffset(Math.min(at.line(), area.getLineCount()) - 1);
                    area.getHighlighter().addHighlight(start, end,
                            new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(new Color(255, 214, 214)));
                    area.setCaretPosition(start);
                } catch (javax.swing.text.BadLocationException ignored) {
                    // The highlight is a convenience; the location is also stated above the text.
                }
            }

            JPanel panel = new JPanel(new BorderLayout(0, 8));
            panel.setPreferredSize(new Dimension(760, 560));
            panel.add(UiUtils.hint(method.name() + " · " + context.llm().settings().model()
                    + "\nDid not parse at " + at.where() + "."
                    + (at.plainExplanation().isEmpty() ? "" : " " + at.plainExplanation())
                    + "\nParser: " + result.error()
                    + (!neonRun || pendingNeonFiles == null ? "" : "\nFull stage trace saved to: "
                    + pendingNeonFiles.trace())
                    + (!neonRun || pendingNeonArchiveWarning == null ? "" : "\n"
                    + pendingNeonArchiveWarning)), BorderLayout.NORTH);
            panel.add(UiUtils.scroll(area), BorderLayout.CENTER);

            // A malformed Turtle string has no OWLAPI changes to apply. Keep it archived;
            // the user must not be tricked into thinking an unparseable draft was imported.
            if (neonRun && pendingNeonRepair != null) {
                UiUtils.showMessageDialog(this, panel,
                        "Two correction attempts could not produce usable OWL", JOptionPane.WARNING_MESSAGE);
                summaryArea.setText("Auto-repair exhausted: no parseable OWL can be applied.\n"
                        + pendingNeonRepair.summary() + "\nOriginal Turtle retained on disk.");
            } else {
                Object[] options = {"Ask the model to fix it", "Close"};
                int reply = UiUtils.showOptionDialog(this, panel,
                        "Generated Turtle did not parse",
                        JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                        options, options[0]);
                summaryArea.setText("The model's Turtle did not parse.\n\n" + result.error());
                if (reply == 0) repairGenerated(method, result);
            }
            return;
        }

        Path savedDraft = null;
        boolean neon = Methodology.NEON_GPT.name().equals(method.name())
                && pendingNeonResult != null;
        Path stageTrace = neon && pendingNeonFiles != null
                ? pendingNeonFiles.trace() : null;
        String saveWarning = neon ? pendingNeonArchiveWarning : null;
        String passedNote = null;
        try {
            // NeOn-GPT keeps the original failed output separately from the
            // final parsed Turtle; both share one durable stage trace.
            if (neon && pendingNeonFiles != null) {
                savedDraft = pendingNeonFiles.saveParsed(result.turtle());
            } else {
                savedDraft = GeneratedDraftStore.saveTurtle(
                        result.turtle(), context.project().requirements().title());
                // Fall back to an adjacent trace if archive creation failed.
                if (neon && pendingNeonResult != null) {
                    stageTrace = savedDraft.resolveSibling(
                            savedDraft.getFileName().toString() + ".neon-stages.md");
                    java.nio.file.Files.write(stageTrace,
                            pendingNeonResult.auditMarkdown().getBytes(
                                    java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        } catch (java.io.IOException e) {
            saveWarning = "Autosave or stage trace failed in "
                    + GeneratedDraftStore.defaultDirectory() + ": " + e.getMessage();
        }
        if (savedDraft != null) {
            // Since 0.9.22: the saved text must also be read by strict tools (rdflib, OOPS!), not only the OWL API.
            com.example.protege.copilot.verification.RdflibSyntaxValidator.Result rdf =
                    com.example.protege.copilot.verification.RdflibSyntaxValidator.validate(result.turtle());
            String strict = OntologyGenerator.strictTurtleProblem(result.turtle(), rdf);
            String note = savedDraftSyntaxNote(strict, rdf, neon && pendingNeonIntegrityNote != null
                    && pendingNeonIntegrityNote.contains(NeonAutoRepair.RDFLIB_MISSING));
            if (!note.isEmpty()) saveWarning = saveWarning == null ? note : saveWarning + " " + note;
        }
        if (directRun != null && savedDraft != null && Methodology.DIRECT_NL_OWL.name().equals(method.name())) {
            directRun.saved = savedDraft;
            publishDirectReport();
        }
        if (neon) {
            // Since 0.9.27 the review gets the run notes in plain words; the technical note is in the
            // Run report, the provenance and the saved record.
            String plain = neonPlainNote();
            if (!plain.isEmpty()) saveWarning = saveWarning == null ? plain : saveWarning + " " + plain;
            String passed = neonPassedNote();
            if (!passed.isEmpty()) passedNote = DraftFixes.PASSED_PREFIX + passed;
        }

        OWLOntology target = context.activeOntologyOrNull();
        if (target == null) {
            String saved = savedDraft == null ? ""
                    : "\n\nThe generated Turtle was saved to:\n" + savedDraft;
            UiUtils.showMessageDialog(this,
                    "Protégé has no ontology open to review this draft against.\n\n"
                    + "Create one with File ▸ New, then generate again." + saved,
                    "No ontology open", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String expectedNamespace = resolveNamespaceForGeneration();
        // Ontogenia intentionally incorporates external ODP IRIs; don't impose NeOn's
        // target-namespace policy on its intermediate pattern reuse.
        DraftQualityReport quality = DraftQualityValidator.evaluate(
                generated, ontogenia ? "" : expectedNamespace, result.neededPrefixRepair());
        List<ProposedChange> proposed = GeneratedProposalBuilder.build(generated, target);
        List<String> methodWarnings = runWarnings == null
                ? new ArrayList<>() : new ArrayList<>(runWarnings);
        if (ontogenia && runProvenance == null) {
            String report = OntogeniaRun.namespaceReport(generated, expectedNamespace);
            if (report != null) methodWarnings.add(report);
        }

        if (proposed.isEmpty()) {
            UiUtils.showMessageDialog(this,
                    "The generated ontology parsed, but it contains no new axioms to review.\n\n"
                            + "It may be empty or duplicate axioms that are already present in the active ontology.",
                    "No new generated changes", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        StringBuilder explanation = new StringBuilder();
        if (pendingNeonResult != null && Methodology.NEON_GPT.name().equals(method.name())) {
            explanation.append("NeOn-GPT wrote its own competency questions (the questions the ontology "
                    + "should answer) from Purpose & scope and built the draft from them. See the CQs tab "
                    + "and the saved stage trace.\n\n");
        }
        explanation.append("The approved generation method produced a draft that parsed successfully. ")
                .append("Nothing has been merged yet. Review each logical change, untick anything ")
                .append("you do not want, then use Apply selected changes.\n\n")
                .append("Deterministic draft validation: ").append(quality.countsLine()).append('.');
        if (quality.blocked()) {
            explanation.append("\n\nApply is blocked because the draft failed structural validation. ")
                    .append("Regenerate or revise the proposal rather than applying it blindly.");
        } else if (quality.hasWarnings()) {
            explanation.append("\n\nThe draft has validation warnings. Review them before applying.");
        }

        java.util.List<String> reviewWarnings = new java.util.ArrayList<>(methodWarnings);
        reviewWarnings.addAll(quality.warnings());
        if (saveWarning != null) {
            reviewWarnings.add(saveWarning);
        }
        if (passedNote != null) reviewWarnings.add(passedNote);

        String provenance = (runProvenance == null
                ? "Generated from Purpose & scope and the inputs."
                : runProvenance) + "\n"
                + "Parsed draft: " + quality.countsLine()
                + (ontogenia ? "" : "\nExpected namespace: " + expectedNamespace)
                + (savedDraft == null ? "" : "\nAutosaved draft: " + savedDraft.getFileName()
                        + " (in " + savedDraft.getParent() + ")")
                + (stageTrace == null ? "" : "\nNeOn-GPT stage trace: " + stageTrace)
                + (neon && pendingNeonFiles != null
                    ? "\nOriginal raw output: " + pendingNeonFiles.original() : "")
                + (neon && !pendingNeonIntegrityNote.isEmpty()
                    ? "\nIntegrity note: " + pendingNeonIntegrityNote : "")
                + (neon && neonShowingOriginal
                    ? "\nDraft shown: the original NeOn-GPT draft, before automatic repair (your choice)." : "");
        // RDFLib receives the EXACT generated Turtle before Change Preview.
        // No ontology mutation is performed by the validation bridge.
        generatedTurtleSink.accept(result.turtle());
        ChangeProposal draft = new ChangeProposal(
                method.name() + " generated ontology draft",
                explanation.toString(),
                provenance,
                method.name(),
                context.llm().settings().model(),
                target,
                proposed,
                reviewWarnings,
                quality.blockers(),
                neon && pendingNeonRepair != null && pendingNeonRepair.exhausted());
        if (ontogenia && runProvenance != null) {
            ChangeExplainer.attachOrigins(proposed, ontogeniaOrigins);
        } else if (Methodology.RIGOR.name().equals(method.name()) && pendingRigorResult != null) {
            // v0.9.7: each axiom's table, and whether it is direct mapping or judged enrichment.
            ChangeExplainer.attachOrigins(proposed, pendingRigorResult.origins());
        } else if (neon && pendingNeonResult != null) {
            // v0.9.6: where each NeOn-GPT axiom came from (stage, CQs, reused IRIs).
            ChangeExplainer.attachOrigins(proposed, com.example.protege.copilot.analysis.NeonProvenance
                    .origins(pendingNeonResult, generated, expectedNamespace));
        }
        ontogeniaOrigins = java.util.Collections.emptyMap();
        lastDraft = draft;
        proposalSink.accept(draft);

        // Since 0.9.26 no verdict here: step 4 shows the checks, and a "passed" line here
        // contradicted a blocked Apply there.
        summaryArea.setText("Done. " + proposed.size()
                + " change(s) are waiting in step 4, Review & apply. Your ontology has not changed yet."
                + (savedDraft == null
                    ? "\n\nAutosave warning: the generated draft could not be written to disk."
                    : "\n\nGenerated Turtle saved to:\n" + savedDraft)
                + (stageTrace == null ? "" : "\nNeOn-GPT stage trace:\n" + stageTrace)
                + bulletList("\n\n" + method.name() + " review notes:", methodWarnings)
                + "\n\nThe active ontology has not been modified.");
        summaryArea.setCaretPosition(0);
        context.reportStatus("Generated draft ready for review — ontology unchanged.");
    }

    private static String bulletList(String heading, List<String> items) {
        if (items == null || items.isEmpty()) return "";
        StringBuilder out = new StringBuilder(heading);
        for (String item : items) out.append("\n• ").append(item);
        return out.toString();
    }

    private String summariseAxiom(String formal) {
        String text = formal == null ? "" : formal.trim();
        if (text.isEmpty()) {
            return "Add generated axiom";
        }
        int open = text.indexOf('(');
        String kind = open > 0 ? text.substring(0, open).trim() : "axiom";
        if (kind.isEmpty()) {
            kind = "axiom";
        }
        return "Add " + kind;
    }

    /**
     * Since 0.9.23: the review's note on the saved draft file. A strict-Turtle problem is reported as in 0.9.22; when
     * RDFLib could not run, the note says that only a basic check was made and how to fix it, instead of nothing.
     * For NeOn-GPT the repair summary already explains it (with the fix), so the note here stays short.
     */
    static String savedDraftSyntaxNote(String strictProblem,
            com.example.protege.copilot.verification.RdflibSyntaxValidator.Result rdf, boolean neon) {
        if (strictProblem != null) {
            return "The saved draft file is not strict Turtle, so tools such as rdflib or OOPS! may "
                    + "reject it (" + strictProblem + "). The draft offered for review here is not affected.";
        }
        String missing = com.example.protege.copilot.verification.RdflibSyntaxValidator.notRunNote(rdf);
        if (missing.isEmpty()) return "";
        // Since 0.9.27 in plain words. For NeOn-GPT the run note already says the file check was skipped.
        if (neon) return "";
        if (rdf != null && rdf.status() == com.example.protege.copilot.verification.RdflibSyntaxValidator.Status.UNAVAILABLE) {
            return DraftFixes.FILE_CHECK_SKIPPED;
        }
        return "The file check couldn't run, so the draft's file wasn't checked for small typos.";
    }

    /**
     * Since 0.9.29: the good news of a NeOn-GPT run ("The checks passed."), shown as a green line next to the note box
     * instead of inside it; "" when there is none.
     */
    String neonPassedNote() {
        if (pendingNeonServiceError != null || pendingNeonRepair == null || !pendingNeonRepair.verified()) return "";
        int attempts = pendingNeonRepair.attempts();
        if (pendingNeonRepair.fileCheckSkipped()) {
            return attempts == 0 ? "The other checks passed." : "NeOn-GPT fixed what the other checks found ("
                    + attempts + " repair" + (attempts == 1 ? ")." : "s).");
        }
        return attempts == 0 ? "The checks passed." : "The checks passed after " + attempts + " repair"
                + (attempts == 1 ? "." : "s.");
    }

    /** Since 0.9.27: the NeOn-GPT run in a few plain sentences, for the review. */
    String neonPlainNote() {
        List<String> out = new ArrayList<>();
        if (pendingNeonChoice != null && !pendingNeonChoice.plainNote().isEmpty()) out.add(pendingNeonChoice.plainNote());
        if (pendingNeonRecovered) out.add("One stage hit the output limit and was asked again in a shorter form.");
        if (pendingNeonServiceError != null) {
            out.add("The automatic check and repair could not run. Apply lists what the checks found.");
        } else if (pendingNeonRepair != null) {
            int attempts = pendingNeonRepair.attempts();
            boolean skipped = pendingNeonRepair.fileCheckSkipped();
            if (pendingNeonRepair.verified()) {
                // Since 0.9.29 good news is not a note: see neonPassedNote(), shown as a green line.
            } else {
                out.add((attempts == 0 ? "" : "NeOn-GPT tried " + attempts + " repair" + (attempts == 1 ? ". " : "s. "))
                        + "Apply lists what the checks found.");
            }
            if (skipped) {
                out.add(DraftFixes.FILE_CHECK_SKIPPED);
            } else if (pendingNeonRepair.summary().contains(NeonAutoRepair.RDFLIB_MISSING)) {
                out.add("The file check couldn't run, so the draft's file wasn't checked for small typos.");
            }
        }
        return String.join(" ", out);
    }

    /**
     * Sends the broken Turtle and the parser's complaint back for one repair pass.
     *
     * Deliberately a single attempt, not a loop: a model that cannot fix it once is
     * unlikely to fix it on the third try, and an automatic retry loop would quietly
     * burn tokens (or minutes of local compute) with nothing to show.
     */
    private void repairGenerated(Methodology method, OntologyGenerator.Result broken) {
        String systemPrompt = com.example.protege.copilot.llm.LabelLanguage.withRule(
                OntologyGenerator.repairSystemPrompt(), labelLanguage());
        String userPrompt;
        try {
            userPrompt = Methodology.NEON_GPT.name().equals(method.name())
                && pendingNeonResult != null
                ? OntologyGenerator.repairUserPrompt(broken.turtle(), broken.error(),
                    resolveNamespaceForGeneration(),
                    pendingNeonResult.generatedCompetencyQuestions())
                : OntologyGenerator.repairUserPrompt(broken.turtle(), broken.error());
        } catch (IllegalArgumentException e) {
            UiUtils.showMessageDialog(this, e.getMessage(),
                    "Turtle repair cannot start", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!PayloadGate.confirmAndCheck(this, context, systemPrompt, userPrompt)) {
            return;
        }
        final int run = startGeneration();
        showSingleCallWorking(context.llm().settings().model() + " is asked to repair the Turtle (one request).");
        context.reportStatus("Repairing generated Turtle…");
        generationRequest = context.llm().completeAsync(systemPrompt, userPrompt,
                answer -> {
                    if (!finishGeneration(run)) return;
                    OntologyGenerator.Result repaired = OntologyGenerator.parse(answer);
                    if (directRun != null && Methodology.DIRECT_NL_OWL.name().equals(method.name())) {
                        directRun.repaired(repaired, null);
                        publishDirectReport();
                    }
                    if (pendingNeonFiles != null
                            && Methodology.NEON_GPT.name().equals(method.name())) {
                        try {
                            pendingNeonFiles.record("Syntax repair requested. Parsed: "
                                    + repaired.isParsed() + ". Raw original is preserved in "
                                    + pendingNeonFiles.original() + ".");
                        } catch (java.io.IOException e) {
                            pendingNeonArchiveWarning = "Could not append repair status: "
                                    + e.getMessage();
                        }
                    }
                    if (repaired.isParsed()) {
                        // Never accept a repaired draft that loses class/property
                        // entities from an earlier parseable NeOn-GPT stage.
                        if (pendingNeonResult != null
                                && Methodology.NEON_GPT.name().equals(method.name())) {
                            NeonDraftIntegrity.Choice baseline =
                                    NeonDraftIntegrity.choose(pendingNeonResult);
                            if (baseline.result().isParsed()
                                    && !NeonDraftIntegrity.retainsStructuralEntities(
                                        baseline.result().ontology(), repaired.ontology())) {
                                summaryArea.setText("Repair rejected: it removed OWL classes "
                                        + "or properties present in an earlier NeOn-GPT stage. "
                                        + "Original output and full trace were preserved.\n\n"
                                        + (pendingNeonFiles == null ? "" :
                                          "Stage trace: " + pendingNeonFiles.trace()));
                                context.reportStatus("Repair rejected: structural content lost.");
                                return;
                            }
                        }
                        context.reportStatus("Repair parsed; validating before review.");
                        showGeneratedTurtle(method, repaired, repaired.ontology());
                    } else {
                        summaryArea.setText("The repair attempt also failed to parse.\n\n"
                                + repaired.error()
                                + "\n\nThe original and repaired Turtle were rejected. "
                                + "Review the Turtle-specific error and the saved NeOn-GPT "
                                + "stage trace. A syntax failure alone does not establish "
                                + "that the selected model cannot generate Turtle.");
                        summaryArea.setCaretPosition(0);
                        context.reportStatus("Repair failed — inspect Turtle-specific error and saved trace.");
                    }
                },
                error -> {
                    if (!finishGeneration(run)) return;
                    if (directRun != null && Methodology.DIRECT_NL_OWL.name().equals(method.name())) {
                        directRun.repaired(null, String.valueOf(error));
                        publishDirectReport();
                    }
                    summaryArea.setText("Repair request failed.\n\n" + error);
                    context.reportStatus("Repair request failed.");
                });
    }

    /** Namespace for generated entities: the open ontology's, else one from the title. */
    private String resolveNamespaceForGeneration() {
        OWLOntology ontology = context.activeOntologyOrNull();
        if (ontology != null) {
            return resolveNamespace(ontology);
        }
        String title = context.project().requirements().title().trim();
        String slug = title.isEmpty() ? "ontology-copilot"
                : title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                       .replaceAll("(^-|-$)", "");
        return "http://example.org/" + (slug.isEmpty() ? "ontology-copilot" : slug) + "#";
    }

    // ------------------------------------------------------- write to ontology

    /** The workspace applied {@code proposal}: an Ontogenia draft's CQs now count as answered. */
    void proposalApplied(ChangeProposal proposal) {
        if (proposal != null && proposal == ontogeniaProposal && !ontogeniaAnswered.isEmpty()) {
            context.project().markCqsAnswered(ontogeniaAnswered);
            context.log("cqs_answered", "count", ontogeniaAnswered.size());
            context.reportStatus(ontogeniaAnswered.size() + " competency question(s) marked as answered: "
                    + "the next Ontogenia run offers to skip them.");
            ontogeniaProposal = null;
        }
    }

    /**
     * Picks the IRI namespace for new entities: the active ontology's own IRI where
     * there is one, so new terms sit alongside the existing ones.
     */
    private String resolveNamespace(OWLOntology ontology) {
        var ontologyIri = ontology.getOntologyID().getOntologyIRI();
        if (ontologyIri.isPresent()) {
            String iri = ontologyIri.get().toString();
            if (iri.endsWith("#") || iri.endsWith("/")) {
                return iri;
            }
            return iri + "#";
        }
        String title = context.project().requirements().title().trim();
        String slug = title.isEmpty() ? "ontology-copilot"
                : title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                       .replaceAll("(^-|-$)", "");
        return "http://example.org/" + (slug.isEmpty() ? "ontology-copilot" : slug) + "#";
    }

    // ------------------------------------------------------------ table models


    /** Since 0.9.33: step 1's label language as an ISO code ("de"), or "" (none recognised). */
    private String labelLanguage() {
        return com.example.protege.copilot.llm.LabelLanguage.code(context.project().requirements().languages());
    }
}
