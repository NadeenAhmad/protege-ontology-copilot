package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.ChangeExplainer;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The Explanation tab: the model explains one proposed change, from context the
 * Copilot builds locally ({@link ChangeExplainer}).
 *
 * <p>Picking a change here, or clicking one in Change Preview while this tab is open,
 * is the request; nothing is sent while the tab is hidden. Answers are kept for the
 * proposal, so returning to a change does not ask again ("Explain again" does).</p>
 *
 * <p>"This session" lists every change applied since the session began, batch by batch,
 * and every explanation given, across proposals. Changes applied from earlier proposals
 * stay in the change list above, so any of them can still be explained. Explanations,
 * and at the end the list of applied changes, go to the session's explanations file in
 * the activity folder. Saving the ontology or closing the view ends the session.</p>
 */
final class ExplanationPanel extends JPanel {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private final CopilotContext context;
    private final JComboBox<ProposedChange> changes = new JComboBox<>();
    private final JButton again = new JButton("Explain again");
    private final JButton stop = new JButton("Stop");
    private final JButton sessionButton = new JButton("This session (0)");
    /** Every explanation since the session began, oldest first (Markdown). */
    private final java.util.List<String> session = new java.util.ArrayList<>();
    /** Every Apply since the session began, oldest first. */
    private final java.util.List<Applied> applied = new java.util.ArrayList<>();
    /** The latest explanation of each change explained this session, in the order first explained. */
    private final Map<ProposedChange, Explained> explained = new java.util.LinkedHashMap<>();
    /** The proposal each applied change came from, so it can be explained after the next proposal. */
    private final Map<ProposedChange, ChangeProposal> origin = new HashMap<>();
    private LocalTime sessionStart = LocalTime.now();
    private boolean showingSession;
    private final JLabel status = new JLabel(" ");
    private final MarkdownPane page = new MarkdownPane();

    private final Map<ProposedChange, String> answers = new HashMap<>();
    /** Changes whose request the user cancelled in the payload dialog: not re-asked automatically. */
    private final Set<ProposedChange> declined = new HashSet<>();
    private ChangeProposal proposal;
    private boolean updating;
    private ProposedChange inFlight;
    /** Since 0.9.31: this panel's own request, so Stop stops it and nothing else (a draft running meanwhile). */
    private java.util.concurrent.Future<?> request;
    private ProposedChange waiting;
    private int requestId;

    /** One Apply: when, from which proposal, and the rows it applied. */
    private static final class Applied {
        final String time;
        final ChangeProposal proposal;
        final java.util.List<ProposedChange> rows;

        Applied(String time, ChangeProposal proposal, java.util.List<ProposedChange> rows) {
            this.time = time;
            this.proposal = proposal;
            this.rows = rows;
        }
    }

    /** One explanation: when, of which proposal, by which model. */
    private static final class Explained {
        final String time;
        final String proposalTitle;
        final String model;
        final String text;

        Explained(String time, String proposalTitle, String model, String text) {
            this.time = time;
            this.proposalTitle = proposalTitle;
            this.model = model;
            this.text = text;
        }
    }

    ExplanationPanel(CopilotContext context) {
        super(new BorderLayout());
        this.context = context;

        changes.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                setText(value instanceof ProposedChange ? label((ProposedChange) value)
                        : "Pick a change to explain…");
                return this;
            }
        });
        changes.setToolTipText("The change to explain; clicking a row in Change Preview picks it too");
        changes.addActionListener(event -> {
            if (!updating) {
                explain(selected(), false);
            }
        });
        again.setToolTipText("Ask the model again, e.g. after changing the model in Model & Settings");
        again.addActionListener(event -> explain(selected(), true));
        stop.addActionListener(event -> stopRequest());
        sessionButton.setToolTipText("Every change applied and every explanation of this session; saving "
                + "the ontology or closing the view starts a new session");
        sessionButton.addActionListener(event -> toggleSession());
        stop.setEnabled(false);
        status.setForeground(UiUtils.MUTED);
        status.setFont(status.getFont().deriveFont(status.getFont().getSize2D() - 1f));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        buttons.setOpaque(false);
        buttons.add(again);
        buttons.add(stop);
        buttons.add(sessionButton);
        JPanel controls = new JPanel(new BorderLayout(6, 3));
        controls.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiUtils.HAIRLINE),
                new EmptyBorder(6, 8, 5, 8)));
        controls.add(changes, BorderLayout.CENTER);
        controls.add(buttons, BorderLayout.EAST);
        controls.add(status, BorderLayout.SOUTH);

        add(controls, BorderLayout.NORTH);
        add(UiUtils.scroll(page), BorderLayout.CENTER);
        setProposal(null);
    }

    void setProposal(ChangeProposal next) {
        if (inFlight != null) {
            stopRequest();
        }
        proposal = next;
        // Answers about changes applied this session stay: those changes stay in the list.
        answers.keySet().retainAll(origin.keySet());
        declined.clear();
        waiting = null;
        refreshChanges();
        again.setEnabled(false);
        status.setText(changes.getItemCount() > 1 ? "Pick a change, or click one in Change Preview." : " ");
        showOverview();
    }

    /** The current proposal's changes, then those applied earlier in the session, newest first. */
    private void refreshChanges() {
        ProposedChange keep = selected();
        updating = true;
        try {
            changes.removeAllItems();
            changes.addItem(null);
            Set<ProposedChange> listed = new HashSet<>();
            if (proposal != null) {
                for (ProposedChange change : proposal.changes()) {
                    changes.addItem(change);
                    listed.add(change);
                }
            }
            for (int i = applied.size() - 1; i >= 0; i--) {
                for (ProposedChange change : applied.get(i).rows) {
                    if (listed.add(change)) changes.addItem(change);
                }
            }
            changes.setSelectedItem(keep != null && listed.contains(keep) ? keep : null);
            if (changes.getSelectedIndex() < 0) changes.setSelectedIndex(0);
        } finally {
            updating = false;
        }
        changes.setEnabled(changes.getItemCount() > 1);
    }

    /** The proposal a change belongs to: the current one, or the earlier one it was applied from. */
    private ChangeProposal proposalOf(ProposedChange change) {
        if (proposal != null && proposal.changes().contains(change)) return proposal;
        ChangeProposal earlier = origin.get(change);
        return earlier != null ? earlier : proposal;
    }

    /** The ticked rows of {@code applied} were just applied to the ontology. */
    void applied(ChangeProposal source) {
        java.util.List<ProposedChange> rows = new java.util.ArrayList<>();
        for (ProposedChange change : source.changes()) {
            if (change.isSelected()) rows.add(change);
        }
        if (rows.isEmpty()) return;
        applied.add(new Applied(LocalTime.now().format(CLOCK), source, rows));
        for (ProposedChange change : rows) origin.put(change, source);
        refreshChanges();
        refreshSessionButton();
        if (showingSession) showSession();
    }

    /** A row clicked in Change Preview: explained now if this tab is showing, else when it is opened. */
    void focus(ProposedChange change) {
        if (change == null || change == selected()) {
            return;
        }
        updating = true;
        try {
            changes.setSelectedItem(change);
        } finally {
            updating = false;
        }
        if (isShowing()) {
            explain(change, false);
        } else {
            again.setEnabled(true);
            showChange(change, answers.get(change));
        }
    }

    /** The tab was opened. */
    void shown() {
        ProposedChange change = selected();
        if (change != null && !answers.containsKey(change) && change != inFlight) {
            explain(change, false);
        }
    }

    private ProposedChange selected() {
        Object item = changes.getSelectedItem();
        return item instanceof ProposedChange ? (ProposedChange) item : null;
    }

    private void explain(ProposedChange change, boolean force) {
        if (change == null || proposalOf(change) == null) {
            again.setEnabled(false);
            showOverview();
            return;
        }
        again.setEnabled(true);
        if (!force && answers.containsKey(change)) {
            status.setText("Explained earlier · Explain again asks the model once more.");
            showChange(change, answers.get(change));
            return;
        }
        if (!force && declined.contains(change)) {
            status.setText("Not sent · Explain again to send it.");
            showChange(change, null);
            return;
        }
        if (inFlight != null) {
            waiting = change;
            status.setText("Waiting for the previous explanation to finish…");
            showChange(change, null);
            return;
        }
        String contextBlock = ChangeExplainer.context(proposalOf(change), change, context.project());
        String userPrompt = ChangeExplainer.userPrompt(contextBlock);
        if (!PayloadGate.confirmAndCheck(this, context, ChangeExplainer.SYSTEM_PROMPT, userPrompt)) {
            declined.add(change);
            status.setText("Not sent · Explain again to send it.");
            showChange(change, null);
            return;
        }
        declined.remove(change);
        final int id = ++requestId;
        final String model = context.llm().settings().model();
        inFlight = change;
        stop.setEnabled(true);
        // Since 0.9.29 the line keeps changing while the model writes (it said "· waiting" until the answer came).
        if (working != null) working.stop();
        working = Working.on(status, Working.MODEL);
        showChange(change, null);
        request = context.llm().completeAsync(ChangeExplainer.SYSTEM_PROMPT, userPrompt,
                answer -> {
                    if (id != requestId) return;
                    done();
                    answers.put(change, answer == null ? "" : answer.trim());
                    remember(change, model, answers.get(change));
                    status.setText("Explained by " + model + " at " + LocalTime.now().format(CLOCK) + ".");
                    if (selected() == change) showChange(change, answers.get(change));
                    next();
                },
                error -> {
                    if (id != requestId) return;
                    done();
                    status.setText("Explanation failed: " + error);
                    if (selected() == change) showChange(change, null);
                    next();
                });
    }

    /** Adds an explanation to the session (and its file in the activity folder). */
    private void remember(ProposedChange change, String model, String answer) {
        String time = LocalTime.now().format(CLOCK);
        String title = title(proposalOf(change));
        String entry = "## " + time + " · " + label(change) + "\n\n*" + title + " · " + model + "*\n\n" + answer;
        session.add(entry);
        explained.put(change, new Explained(time, title, model, answer));
        refreshSessionButton();
        context.activity().explanation(entry);
        context.log("explanation", "change", label(change), "model", model, "text", answer);
        if (showingSession) showSession();
    }

    private void toggleSession() {
        showingSession = !showingSession;
        if (showingSession) {
            showSession();
        } else {
            refreshSessionButton();
            ProposedChange change = selected();
            if (change != null) showChange(change, answers.get(change)); else showOverview();
        }
    }

    private void showSession() {
        sessionButton.setText("Back to the change");
        page.setMarkdown(sessionMarkdown());
    }

    private int appliedCount() {
        int count = 0;
        for (Applied batch : applied) count += batch.rows.size();
        return count;
    }

    private void refreshSessionButton() {
        if (showingSession) return;
        int count = appliedCount();
        sessionButton.setText("This session (" + count + ")");
        sessionButton.setToolTipText(count + " change" + (count == 1 ? "" : "s") + " applied and "
                + explained.size() + " explained this session; saving the ontology or closing the view "
                + "starts a new session");
    }

    /** Every change applied this session, batch by batch, then every explanation. */
    String sessionMarkdown() {
        int count = appliedCount();
        StringBuilder md = new StringBuilder("# This session\n\n");
        md.append("Since ").append(sessionStart.format(CLOCK)).append(": ")
                .append(count == 0 ? "no changes applied" : count + " change" + (count == 1 ? "" : "s")
                        + " applied" + (applied.size() > 1 ? " in " + applied.size() + " batches" : ""))
                .append(", ").append(explained.size()).append(" explained. Saving the ontology or closing "
                        + "the view starts a new session.\n\n");
        if (!applied.isEmpty()) {
            md.append(appliedMarkdown());
            md.append("Pick any of these in the list above to explain it.\n\n");
        }
        if (!explained.isEmpty()) {
            md.append("## Explanations\n\n");
            for (Map.Entry<ProposedChange, Explained> entry : explained.entrySet()) {
                Explained e = entry.getValue();
                md.append("### ").append(plainLabel(entry.getKey()))
                        .append(origin.containsKey(entry.getKey()) ? "" : " (not applied)").append("\n\n*")
                        .append(e.time).append(" · ").append(e.proposalTitle).append(" · ").append(e.model)
                        .append("*\n\n").append(demoteHeadings(e.text)).append("\n\n");
            }
        }
        if (context.activity().isEnabled()) {
            md.append("---\n\n*Saved as you go to ").append(context.activity().explanationsFile()).append("*");
        }
        return md.toString();
    }

    /** The applied changes, batch by batch: on the page and, at the end, in the explanations file. */
    private String appliedMarkdown() {
        StringBuilder md = new StringBuilder("## Changes applied\n\n");
        for (Applied batch : applied) {
            md.append("### ").append(batch.time).append(" · ").append(title(batch.proposal));
            if (!batch.proposal.method().isEmpty()) md.append(" · ").append(batch.proposal.method());
            md.append(" (").append(batch.rows.size()).append(")\n\n");
            for (ProposedChange change : batch.rows) {
                md.append("- ").append(label(change, true))
                        .append(explained.containsKey(change) ? " · *explained below*" : "").append('\n');
            }
            md.append('\n');
        }
        md.append("*An Undo in Protégé is not tracked here: an undone change stays in this list.*\n\n");
        return md.toString();
    }

    /** The ontology was saved or the view closed: the next explanations start a new session. */
    void endSession() {
        if (!applied.isEmpty()) {
            context.activity().explanation(appliedMarkdown());
        }
        session.clear();
        applied.clear();
        explained.clear();
        origin.clear();
        if (proposal != null) answers.keySet().retainAll(proposal.changes());
        else answers.clear();
        sessionStart = LocalTime.now();
        showingSession = false;
        refreshChanges();
        refreshSessionButton();
    }

    private void stopRequest() {
        requestId++;
        context.llm().cancel(request);
        request = null;
        done();
        waiting = null;
        status.setText("Stopped · Explain again to retry.");
        ProposedChange change = selected();
        if (change != null) showChange(change, answers.get(change));
    }

    private void done() {
        inFlight = null;
        stop.setEnabled(false);
        if (working != null) working.stop();
        working = null;
    }

    /** Since 0.9.29: "Working on your request…" with the mark, while an explanation is written. */
    private Working working;

    /** A change picked while another was being explained. */
    private void next() {
        ProposedChange pending = waiting;
        waiting = null;
        if (pending != null && pending == selected() && isShowing()) {
            explain(pending, false);
        }
    }

    private void showOverview() {
        StringBuilder md = new StringBuilder();
        if (proposal == null) {
            md.append("No proposal yet: generate one in step 3.");
            if (!applied.isEmpty()) {
                md.append("\n\nThis session: ").append(appliedCount()).append(" change(s) applied. Click "
                        + "This session for the list, or pick one above to explain it.");
            }
        } else {
            md.append("## ").append(proposal.title().isEmpty() ? "Proposal" : proposal.title()).append("\n\n");
            md.append("Pick a change above, or click one in Change Preview, and ")
                    .append(context.llm().settings().model())
                    .append(" explains it: what it means in this ontology, its level (lexical, "
                            + "structural, semantic, epistemological), why it was proposed and the assumptions "
                            + "behind it.\n\n");
            if (!proposal.explanation().isEmpty()) {
                md.append(proposal.explanation()).append("\n\n");
            }
            for (String issue : proposal.blockingIssues()) {
                md.append("- Draft issue: ").append(issue).append('\n');
            }
            for (String warning : proposal.validationWarnings()) {
                md.append("- Warning: ").append(warning).append('\n');
            }
        }
        page.setMarkdown(md.toString());
    }

    private void showChange(ProposedChange change, String answer) {
        if (showingSession) {
            showingSession = false;
            refreshSessionButton();
        }
        StringBuilder md = new StringBuilder("## ").append(label(change)).append("\n\n");
        if (origin.containsKey(change) && proposalOf(change) != proposal) {
            md.append("*Applied earlier in this session, from ").append(title(origin.get(change))).append(".*\n\n");
        }
        if (answer != null && !answer.isEmpty()) {
            md.append(answer).append("\n\n");
        } else if (change == inFlight) {
            md.append("*").append(context.llm().settings().model()).append(" is writing the explanation; the line above "
                    + "shows how it goes.*\n\n");
        } else {
            md.append("*Not explained yet.*\n\n");
        }
        md.append("---\n\n#### Context given to the model\n\n")
                .append(contextMarkdown(ChangeExplainer.context(proposalOf(change), change, context.project())));
        page.setMarkdown(md.toString());
    }

    /** Section titles become headings; indented lines join the bullet above them. */
    private static String contextMarkdown(String block) {
        StringBuilder md = new StringBuilder();
        boolean code = false;
        for (String line : block.split("\n")) {
            if (line.trim().isEmpty()) {
                md.append('\n');
            } else if (line.startsWith("    ")) {
                String text = line.trim();
                md.append("<br>").append(code ? "`" + text + "`" : text);
            } else if (line.startsWith("- ")) {
                if (md.length() > 0 && md.charAt(md.length() - 1) != '\n') md.append('\n');
                md.append(line);
                code = line.startsWith("- Manchester syntax");
            } else {
                if (md.length() > 0 && md.charAt(md.length() - 1) != '\n') md.append('\n');
                md.append("\n##### ").append(line.charAt(0)).append(line.substring(1).toLowerCase())
                        .append("\n\n");
                code = false;
            }
        }
        return md.toString();
    }

    private String label(ProposedChange change) {
        if (origin.containsKey(change)) {
            return plainLabel(change) + (proposalOf(change) == proposal ? " (applied)" : " (applied earlier)");
        }
        return plainLabel(change) + (change.isSelected() ? "" : " (unticked)");
    }

    private static String plainLabel(ProposedChange change) {
        return label(change, false);
    }

    /**
     * "+ Class Plant", or for an axiom row, whose summary only names the axiom type ("Add
     * SubClassOf"), the axiom itself: "+ Add SubClassOf: Horse SubClassOf Herbivore".
     */
    private static String label(ProposedChange change, boolean markdown) {
        String prefix = change.kind() == ProposedChange.Kind.ADD ? "+ "
                : change.kind() == ProposedChange.Kind.REMOVE ? "− " : "~ ";
        String summary = change.summary();
        if (summary.matches("(Add|Remove|Modify) [A-Z][A-Za-z]*")) {
            String text = change.kind() == ProposedChange.Kind.REMOVE ? change.currentOntology()
                    : change.proposedOntology();
            String axiom = text.trim().isEmpty() ? "" : text.trim().split("\\R", 2)[0].trim();
            if (axiom.length() > 140) axiom = axiom.substring(0, 140) + "…";
            if (!axiom.isEmpty()) {
                summary += ": " + (markdown ? "`" + axiom.replace("`", "'") + "`" : axiom);
            }
        }
        return prefix + summary;
    }

    private static String title(ChangeProposal proposal) {
        return proposal == null || proposal.title().isEmpty() ? "Proposal" : proposal.title();
    }

    /** An explanation's own ### headings sit one level below its change on the session page. */
    private static String demoteHeadings(String markdown) {
        return markdown.replaceAll("(?m)^(#{1,3}) ", "#$1 ");
    }
}
