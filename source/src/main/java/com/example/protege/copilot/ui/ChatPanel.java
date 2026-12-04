package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.OwlApiCompat;
import com.example.protege.copilot.analysis.DirectEditPlanner;
import com.example.protege.copilot.analysis.DirectEditProposalBuilder;
import com.example.protege.copilot.model.ChangeProposal;

import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.util.function.Consumer;
import java.util.concurrent.ExecutionException;

/**
 * The conversational tab. Keeps the original prototype's three deterministic
 * actions - which work with no model configured - and adds real free-text chat
 * once a provider is set up.
 *
 * Everything that needs a selected class checks for one first and says so plainly
 * rather than failing, because the Copilot is now usable long before an ontology
 * exists.
 */
final class ChatPanel extends JPanel {

    private final CopilotContext context;
    private final Consumer<ChangeProposal> proposalSink;
    private final java.util.function.Predicate<ChangeProposal> mayReplace;
    /** Apply, Review and Discard under an edit proposal; null hides the buttons. */
    private ProposalActions proposalActions;

    /** What happened when a button under a proposal was pressed. */
    static final class Outcome {
        final boolean finished;
        final String text;
        /** Applied, and the chat may offer Undo for it. */
        final boolean undoable;
        Outcome(boolean finished, String text) {
            this(finished, text, false);
        }
        Outcome(boolean finished, String text, boolean undoable) {
            this.finished = finished;
            this.text = text;
            this.undoable = undoable;
        }
    }

    /** The workspace owns Apply and Discard; the chat only offers them next to the reply. */
    interface ProposalActions {
        /** Same path and checks as Apply in Change Preview. */
        Outcome apply(ChangeProposal proposal);
        Outcome discard(ChangeProposal proposal);
        /** Reverses this proposal's applied changes, if it is the latest one applied. */
        Outcome undo(ChangeProposal proposal);
        /**
         * Shows the proposal in Change Preview. Since 0.9.29 it returns what to say in the bubble (null: nothing),
         * e.g. that a newer proposal replaced this one; it used to say that only in the status line.
         */
        Outcome review(ChangeProposal proposal);
        /**
         * Since 0.9.32 (the active ontology kept showing English labels): after a translation is
         * applied, makes Protégé show the labels in {@code lang} first. Null: not offered.
         */
        default Outcome showLanguage(String lang) {
            return null;
        }
    }

    /**
     * Since 0.9.29: the buttons under each reply that proposed a change, so they follow what happens to the proposal
     * in Change Preview (applied there, undone, discarded). Before, a bubble still offered Apply after the changes had
     * been applied from Change Preview.
     */
    private static final java.util.Map<ChangeProposal, Runnable[]> BUBBLES = new java.util.WeakHashMap<>();
    private static final int APPLIED = 0, UNDONE = 1, DISCARDED = 2;
    private static final java.util.Map<ChangeProposal, String> APPLIED_TEXT = new java.util.WeakHashMap<>();

    /** The proposal was applied (from anywhere): "Applied 2 of 3 changes." and Undo. */
    static void proposalApplied(ChangeProposal proposal, int applied, int total) {
        if (proposal == null) return;
        APPLIED_TEXT.put(proposal, applied >= total ? "Applied. Undo takes it out again."
                : "Applied " + applied + " of " + total + " changes. Undo takes them out again.");
        Runnable[] bubble = BUBBLES.get(proposal);
        if (bubble != null) bubble[APPLIED].run();
    }

    /** What the bubble says once the proposal is applied. */
    static String appliedText(ChangeProposal proposal) {
        String text = proposal == null ? null : APPLIED_TEXT.get(proposal);
        return text == null ? "Applied. Undo takes it out again." : text;
    }

    /** Its changes were taken out again (Undo, Edit ▸ Undo): Apply is offered again. */
    static void proposalUndone(ChangeProposal proposal) {
        Runnable[] bubble = proposal == null ? null : BUBBLES.get(proposal);
        if (bubble != null) bubble[UNDONE].run();
    }

    /** It was discarded in Change Preview: nothing more to do here. */
    static void proposalDiscarded(ChangeProposal proposal) {
        Runnable[] bubble = proposal == null ? null : BUBBLES.get(proposal);
        if (bubble != null) bubble[DISCARDED].run();
    }

    void setProposalActions(ProposalActions actions) {
        proposalActions = actions;
    }

    /** Tracks the viewport width, so messages wrap and the panel never scrolls sideways. */
    private final JPanel conversation = new UiUtils.WidthTrackingPanel(null);
    /** Recent turns, "You: …" / "Copilot: …", sent with each request so replies can follow up. */
    private final java.util.List<String> history = new java.util.ArrayList<>();
    private static final int HISTORY_TURNS = 8;
    private final JScrollPane conversationScroll;
    private final JLabel contextLabel = new JLabel();
    /** Since 0.9.32 (user's wording): the link under the box that lists what the chat can do. */
    static final String HELP_LINK = "What can I ask Ontology Copilot?";
    /** Since 0.9.32: under the box, next to the link. */
    static final String ENTER_HINT = "Enter to send · Shift+Enter for a new line";
    /** Since 0.9.32: the last line of the examples in the first message. */
    static final String SEE_ALL = "See everything the Copilot can do ›";
    /** Since 0.9.32 (point 19): the first example when Purpose & scope names no domain yet. */
    static final String FALLBACK_DOMAIN = "city bike sharing";
    static final String HELLO = "Hi! Ask me about this ontology, or tell me what to change. "
            + "Every change waits for Apply, and Undo takes it back.";
    /** Since 0.9.32 (point 19, user's wording): the first line of what the chat can change. */
    static final String QUICK_DRAFT = "draft a first small ontology from a description: the quickest start. "
            + "For a more thorough draft with quality checks, use the steps 1–3.";
    /**
     * Since 0.9.32: each change the chat can make, in plain words, keyed by the planner's operation
     * (DirectEditPlanner's "Allowed operations"). A test checks that the keys are exactly the planner's operations,
     * so the help answer never promises more, or less, than the chat does.
     */
    static final java.util.Map<String, String> CHANGES = new java.util.LinkedHashMap<>();
    static {
        CHANGES.put("add_class", "add classes, under a parent or as a new parent of existing classes");
        CHANGES.put("add_subclass", "put an existing class under another one, as an extra parent");
        // Since 0.9.37: a real move (it leaves its old place).
        CHANGES.put("move_class", "move a class under another one (it leaves its old place)");
        CHANGES.put("add_object_property", "add object properties (links between classes)");
        CHANGES.put("add_data_property", "add data properties (values such as a date or a number)");
        CHANGES.put("delete_entity", "delete a class, property or individual");
        CHANGES.put("remove_subclass", "take a class out from under its parent");
        CHANGES.put("set_label", "rename a class or property (change its label)");
        CHANGES.put("add_label", "translate labels into another language");
        CHANGES.put("set_comment", "write or change comments");
        CHANGES.put("add_comment", "write or change comments");
        CHANGES.put("set_domain_range", "change a property's domain or range");
    }
    /** Questions the model answers (answers are free text, so this list gives typical ones). */
    static final String[] ANSWERS = {
        "what a class or property means here, and why it is modeled this way",
        "describe this ontology, or what a class is connected to",
        "suggest missing classes or other improvements",
        "write a SPARQL query, to run in Protégé's SPARQL Query tab"
    };
    /** Changes outside the planner's operations: where to make them in Protégé. */
    static final String[] NOT_YET = {
        "add individuals: use Protégé's Individuals by class tab",
        "add restrictions (some, only), equivalent or disjoint classes: use the class's Description view",
        "make a property functional, transitive and so on: use the property's Characteristics view",
        "anything that is not about this ontology"
    };

    private final JTextArea input = UiUtils.textArea(2);
    private final JButton sendButton = new JButton("Send");

    /** v0.9.16: targets for the guided tour. */
    JTextArea inputArea() { return input; }
    JButton sendButton() { return sendButton; }
    private final javax.swing.JLabel sendState = new javax.swing.JLabel(" ");
    /** Shown above the composer while a small local model is chosen. */
    private final JTextArea smallModel = UiUtils.textArea(2);
    /** Since 0.9.26 the note can be closed with ×; it stays closed for that model until Protégé restarts. */
    private final JPanel smallModelBox = new JPanel(new BorderLayout());
    private final JButton closeSmallModel = new JButton("×");
    private static volatile String dismissedWarning = "";

    ChatPanel(CopilotContext context, Consumer<ChangeProposal> proposalSink) {
        this(context, proposalSink, proposal -> true);
    }

    /** @param mayReplace asked before an edit takes the place of a draft that is not applied (0.9.26) */
    ChatPanel(CopilotContext context, Consumer<ChangeProposal> proposalSink,
              java.util.function.Predicate<ChangeProposal> mayReplace) {
        this.context = context;
        this.proposalSink = proposalSink;
        this.mayReplace = mayReplace == null ? proposal -> true : mayReplace;
        setLayout(new BorderLayout());

        conversation.setLayout(new BoxLayout(conversation, BoxLayout.Y_AXIS));
        conversation.setBorder(new EmptyBorder(10, 10, 10, 10));

        conversationScroll = new JScrollPane(conversation,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        conversationScroll.setBorder(BorderFactory.createEmptyBorder());
        conversationScroll.getVerticalScrollBar().setUnitIncrement(14);
        // Since 0.9.32: the empty space under the last message has the conversation's colour (it was a white strip).
        conversationScroll.getViewport().setBackground(conversation.getBackground());

        add(buildHeader(), BorderLayout.NORTH);
        add(conversationScroll, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        smallModel.setEditable(false);
        smallModel.setFocusable(false);
        smallModel.setOpaque(true);
        smallModel.setBackground(UiUtils.WARN_BG);
        smallModel.setForeground(UiUtils.WARN_FG);
        smallModel.setBorder(new EmptyBorder(4, 8, 4, 2));
        closeSmallModel.setToolTipText("Hide this note");
        closeSmallModel.setFocusPainted(false);
        closeSmallModel.setContentAreaFilled(false);
        closeSmallModel.setBorder(new EmptyBorder(2, 8, 2, 8));
        closeSmallModel.setForeground(UiUtils.WARN_FG);
        closeSmallModel.setFont(closeSmallModel.getFont().deriveFont(java.awt.Font.BOLD,
                closeSmallModel.getFont().getSize2D() + 3f));
        closeSmallModel.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        closeSmallModel.addActionListener(event -> {
            dismissedWarning = context.llm().settings().smallModelWarning();
            smallModelBox.setVisible(false);
            context.log("small_model_note_closed", "model", context.llm().settings().model());
            revalidate();
        });
        JPanel closeHolder = new JPanel(new BorderLayout());
        closeHolder.setOpaque(false);
        closeHolder.add(closeSmallModel, BorderLayout.NORTH);
        smallModelBox.setBackground(UiUtils.WARN_BG);
        smallModelBox.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiUtils.HAIRLINE));
        smallModelBox.add(smallModel, BorderLayout.CENTER);
        smallModelBox.add(closeHolder, BorderLayout.EAST);
        smallModelBox.setVisible(false);
        south.add(smallModelBox, BorderLayout.NORTH);
        south.add(buildComposer(), BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        // Since 0.9.32: a short hello and four examples you can click (they fill the box), instead
        // of a long list at the top that scrolled away. Everything else is one click away under the box.
        JTextArea hello = addAssistantMessage(HELLO);
        if (hello.getParent() instanceof JPanel) ((JPanel) hello.getParent()).add(buildExamples());
        refreshContext();
    }

    private Component buildHeader() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UiUtils.HAIRLINE));
        contextLabel.setBorder(new EmptyBorder(3, 9, 3, 9));
        contextLabel.setForeground(UiUtils.MUTED);
        wrapper.add(contextLabel, BorderLayout.CENTER);
        return wrapper;
    }

    private Component buildComposer() {
        JPanel outer = new JPanel(new BorderLayout(0, 3));
        outer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiUtils.HAIRLINE),
                new EmptyBorder(5, 6, 4, 6)));

        // Since 0.9.32 no "More ▾": its three answers made no model call and read as naive. The
        // same questions are examples now and go to the model like anything else typed here.
        JScrollPane inputScroll = new JScrollPane(input);
        inputScroll.setPreferredSize(new Dimension(160, 46));
        inputScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sendButton.addActionListener(event -> sendFreeText());
        bindEnter();

        JPanel side = new JPanel(new BorderLayout());
        side.add(sendButton, BorderLayout.NORTH);
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(inputScroll, BorderLayout.CENTER);
        row.add(side, BorderLayout.EAST);

        sendState.setForeground(UiUtils.MUTED);
        sendState.setFont(sendState.getFont().deriveFont(sendState.getFont().getSize2D() - 1f));
        sendState.setBorder(new EmptyBorder(3, 2, 0, 0));

        JTextArea help = link(HELP_LINK, this::showHelp);
        JTextArea hint = UiUtils.hint(ENTER_HINT);
        hint.setFont(sendState.getFont());
        JPanel under = new JPanel();
        under.setLayout(new BoxLayout(under, BoxLayout.Y_AXIS));
        help.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        sendState.setAlignmentX(Component.LEFT_ALIGNMENT);
        under.add(help);
        under.add(hint);
        under.add(sendState);

        outer.add(row, BorderLayout.CENTER);
        outer.add(under, BorderLayout.SOUTH);
        return outer;
    }

    /** True while an input method (Chinese, Japanese, …) is still composing: its Enter picks a word, never sends. */
    private boolean composing;

    /**
     * Since 0.9.32: Enter sends, Shift+Enter starts a new line, in the chat box only. An empty box
     * does nothing; while a reply is pending, Enter does what the (disabled) Send button does: nothing.
     */
    private void bindEnter() {
        input.addInputMethodListener(new java.awt.event.InputMethodListener() {
            @Override
            public void inputMethodTextChanged(java.awt.event.InputMethodEvent event) {
                java.text.AttributedCharacterIterator text = event.getText();
                int length = text == null ? 0 : text.getEndIndex() - text.getBeginIndex();
                composing = event.getCommittedCharacterCount() < length;
            }

            @Override
            public void caretPositionChanged(java.awt.event.InputMethodEvent event) {
            }
        });
        javax.swing.InputMap keys = input.getInputMap(JComponent.WHEN_FOCUSED);
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "copilot-send");
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER,
                java.awt.event.InputEvent.SHIFT_DOWN_MASK), javax.swing.text.DefaultEditorKit.insertBreakAction);
        input.getActionMap().put("copilot-send", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (composing || input.getText().trim().isEmpty() || !sendButton.isEnabled()) return;
                sendButton.doClick(0);
            }
        });
    }

    /** The four examples and the examples' texts, refreshed with the selection and Purpose & scope. */
    private final JTextArea[] examples = new JTextArea[4];

    private JPanel buildExamples() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(new EmptyBorder(6, 0, 0, 0));
        JLabel title = new JLabel("For example:");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(title);
        for (int i = 0; i < examples.length; i++) {
            final int index = i;
            examples[i] = link("", () -> fillInput(examples[index].getText()));
            examples[i].setBorder(new EmptyBorder(3, 10, 0, 0));
            panel.add(examples[i]);
        }
        JTextArea all = link(SEE_ALL, this::showHelp);
        all.setBorder(new EmptyBorder(7, 0, 0, 0));
        panel.add(all);
        refreshExamples();
        return panel;
    }

    /** Since 0.9.32: the examples, from what is selected and what Purpose & scope says. */
    static String[] exampleTexts(String domain, String selectedClass) {
        String about = domain == null || domain.trim().isEmpty() ? FALLBACK_DOMAIN : domain.trim();
        boolean selected = selectedClass != null && !selectedClass.trim().isEmpty();
        return new String[]{
            "Draft a small ontology about " + about,
            "Add three subclasses of " + (selected ? selectedClass : "the selected class"),
            "Translate all labels into German",
            selected ? "Explain what " + selectedClass + " means here" : "Describe this ontology"
        };
    }

    private void refreshExamples() {
        if (examples[0] == null) return;
        OWLClass selected = context.selectedClassOrNull();
        String domain = context.project() == null ? "" : context.project().requirements().domain();
        String[] texts = exampleTexts(domain, selected == null || selected.isOWLThing() ? null : context.render(selected));
        for (int i = 0; i < examples.length; i++) {
            if (!texts[i].equals(examples[i].getText())) examples[i].setText(texts[i]);
        }
    }

    /** An example was clicked: it goes into the box, ready to edit or send. */
    private void fillInput(String text) {
        input.setText(text);
        input.setCaretPosition(input.getDocument().getLength());
        input.requestFocusInWindow();
        context.log("chat_example", "text", text);
    }

    /**
     * Since 0.9.32: clickable text that wraps in a narrow sidebar (a button would cut it off). Mouse, Enter and
     * Space all run it; the action is kept as a client property so tests can run it too.
     */
    static JTextArea link(String text, Runnable action) {
        JTextArea area = new JTextArea(text) {
            @Override
            public java.awt.Dimension getMaximumSize() {
                return new java.awt.Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setForeground(UiUtils.PRIMARY);
        area.setBorder(new EmptyBorder(2, 0, 0, 0));
        area.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        area.setFocusable(true);
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        area.putClientProperty(LINK_ACTION, action);
        area.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(event)) action.run();
            }

            @Override
            public void mouseEntered(java.awt.event.MouseEvent event) {
                area.setForeground(UiUtils.PRIMARY.darker());
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent event) {
                area.setForeground(UiUtils.PRIMARY);
            }
        });
        javax.swing.AbstractAction run = new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                action.run();
            }
        };
        area.getInputMap(JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("ENTER"), "copilot-link");
        area.getInputMap(JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke("SPACE"), "copilot-link");
        area.getActionMap().put("copilot-link", run);
        return area;
    }

    static final String LINK_ACTION = "copilot.link.action";

    /**
     * Since 0.9.32: "What can I ask Ontology Copilot?" answers here, with no model call: what the
     * chat can change (exactly the planner's operations), what it can answer, and what it can't do yet.
     */
    private void showHelp() {
        addUserMessage(HELP_LINK);
        JTextArea answer = addAssistantMessage(HELP_FIRST);
        context.log("chat_help");
        if (answer.getParent() instanceof JPanel) {
            JPanel bubble = (JPanel) answer.getParent();
            // Each list item is its own row, so a long item wraps under its text, not under the bullet.
            bubble.add(bullets(HELP_CHANGES, changeList()));
            bubble.add(bullets(HELP_ANSWERS, java.util.Arrays.asList(ANSWERS)));
            bubble.add(bullets(HELP_NOT_YET, java.util.Arrays.asList(NOT_YET)));
            JLabel tryLabel = new JLabel("Try:");
            tryLabel.setFont(getFont().deriveFont(Font.BOLD));
            tryLabel.setBorder(new EmptyBorder(9, 0, 0, 0));
            tryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            bubble.add(tryLabel);
            OWLClass selected = context.selectedClassOrNull();
            String domain = context.project() == null ? "" : context.project().requirements().domain();
            String first = exampleTexts(domain, null)[0];
            bubble.add(indented(link(first, () -> fillInput(first))));
            bubble.add(indented(link("Describe this ontology", () -> fillInput("Describe this ontology"))));
            if (selected != null && !selected.isOWLThing()) {
                String connected = "What is " + context.render(selected) + " connected to?";
                bubble.add(indented(link(connected, () -> fillInput(connected))));
            }
            bubble.revalidate();
        }
        scrollToBottom();
    }

    private static JTextArea indented(JTextArea link) {
        link.setBorder(new EmptyBorder(3, 10, 0, 0));
        return link;
    }

    static final String HELP_FIRST = "Every change waits for Apply, and Undo takes it back.";
    static final String HELP_CHANGES = "I can change this ontology:";
    static final String HELP_ANSWERS = "I can answer questions, for example:";
    static final String HELP_NOT_YET = "I can't do this yet (do it in Protégé):";

    /** What the chat can change: the quick draft first (point 19), then each planner operation once. */
    static java.util.List<String> changeList() {
        java.util.List<String> list = new java.util.ArrayList<>();
        list.add(QUICK_DRAFT);
        list.addAll(new java.util.LinkedHashSet<>(CHANGES.values()));
        return list;
    }

    /** The help answer as plain text (the activity log, and tests). */
    static String helpText() {
        StringBuilder text = new StringBuilder(HELP_FIRST).append("\n\n").append(HELP_CHANGES).append('\n');
        for (String change : changeList()) text.append("  • ").append(change).append('\n');
        text.append('\n').append(HELP_ANSWERS).append('\n');
        for (String answer : ANSWERS) text.append("  • ").append(answer).append('\n');
        text.append('\n').append(HELP_NOT_YET).append('\n');
        for (String no : NOT_YET) text.append("  • ").append(no).append('\n');
        return text.toString().trim();
    }

    /** A heading and its items, each item wrapping under its own text. */
    private JPanel bullets(String heading, java.util.List<String> items) {
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        list.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel(heading);
        title.setFont(getFont().deriveFont(Font.BOLD));
        title.setBorder(new EmptyBorder(9, 0, 2, 0));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        list.add(title);
        for (String item : items) {
            JLabel dot = new JLabel("•");
            dot.setFont(getFont());
            dot.setVerticalAlignment(javax.swing.SwingConstants.TOP);
            dot.setBorder(new EmptyBorder(1, 6, 0, 6));
            JTextArea text = new JTextArea(item) {
                @Override
                public Dimension getMaximumSize() {
                    return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
                }
            };
            text.setEditable(false);
            text.setOpaque(false);
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
            text.setFont(getFont());
            text.setBorder(new EmptyBorder(1, 0, 1, 0));
            JPanel row = new JPanel(new BorderLayout());
            row.setOpaque(false);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.add(dot, BorderLayout.WEST);
            row.add(text, BorderLayout.CENTER);
            list.add(row);
        }
        return list;
    }

    /** Updates the context strip. Safe to call when nothing is open or selected. */
    void refreshContext() {
        OWLOntology ontology = context.activeOntologyOrNull();
        OWLClass selected = context.selectedClassOrNull();
        org.semanticweb.owlapi.model.OWLEntity property = context.selectedPropertyOrNull();
        StringBuilder line = new StringBuilder();
        line.append(property != null
                ? "Selected property: " + context.render(property)
                : selected == null
                ? "No class selected"
                : "Selected: " + context.render(selected));
        line.append("  ·  ");
        line.append(ontology == null
                ? "no ontology open"
                : ontology.getAxiomCount() + " axioms in the active ontology");
        line.append("  ·  ").append(context.llm().statusLine());
        contextLabel.setText(line.toString());
        String warning = context.llm().settings().smallModelWarning();
        smallModel.setText("⚠ " + warning);
        smallModelBox.setVisible(!warning.isEmpty() && !warning.equals(dismissedWarning));
        refreshExamples();
    }

    private String activeNamespace() {
        OWLOntology ontology = context.activeOntologyOrNull();
        if (ontology != null) {
            try {
                com.google.common.base.Optional<org.semanticweb.owlapi.model.IRI> iri =
                        ontology.getOntologyID().getOntologyIRI();
                if (iri.isPresent()) {
                    String value = iri.get().toString();
                    return value.endsWith("#") || value.endsWith("/") ? value : value + "#";
                }
            } catch (RuntimeException e) {
                // fall through to a project-based namespace
            }
        }
        String title = context.project().requirements().title().trim()
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (title.isEmpty()) {
            title = "ontology-copilot";
        }
        return "http://example.org/" + title + "#";
    }

    /** Classes listed to a hosted model: every class of an ontology up to this size (0.9.19; was 180). */
    static final int CLASS_CATALOGUE_LIMIT = 1200;
    /** A local (Ollama) model reads the whole prompt on this machine, so it keeps the shorter list. */
    static final int LOCAL_CLASS_CATALOGUE_LIMIT = 180;
    static final int PROPERTY_CATALOGUE_LIMIT = 100;

    private String describeEditContext() {
        return describeEditContext("");
    }

    /** @param request the user's message and earlier turns; in a larger ontology, entities it names are listed first */
    private String describeEditContext(String request) {
        OWLOntology ontology = context.activeOntologyOrNull();
        if (ontology == null) {
            return "No ontology is open in Protégé.";
        }
        StringBuilder out = new StringBuilder();
        out.append("Active ontology namespace for NEW entities: ")
                .append(activeNamespace()).append('\n');
        OWLClass selected = context.selectedClassOrNull();
        if (selected != null) {
            out.append("CURRENTLY SELECTED CLASS: ").append(context.render(selected))
                    .append(" | ").append(selected.getIRI()).append('\n');
            out.append("\nSELECTED CLASS DETAILS\n");
            out.append("Display: ").append(context.render(selected)).append('\n');
            out.append("IRI: ").append(selected.getIRI()).append('\n');

            out.append("Annotation assertions:\n");
            int annotationCount = 0;
            for (org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom axiom
                    : OwlApiCompat.annotationAssertions(ontology, selected.getIRI())) {
                if (annotationCount++ >= 12) {
                    out.append("  ... more annotations omitted\n");
                    break;
                }
                out.append("  - ").append(axiom.toString()).append('\n');
            }
            if (annotationCount == 0) {
                out.append("  - none in the active ontology\n");
            }

            out.append("Relevant axioms (superclasses, subclasses, restrictions, property usage, etc.):\n");
            int axiomCount = 0;
            for (org.semanticweb.owlapi.model.OWLAxiom axiom
                    : OwlApiCompat.referencingAxioms(ontology, selected)) {
                if (axiomCount++ >= 30) {
                    out.append("  ... more referencing axioms omitted\n");
                    break;
                }
                out.append("  - ").append(axiom.toString()).append('\n');
            }
            if (axiomCount == 0) {
                out.append("  - none in the active ontology\n");
            }
        } else {
            out.append("CURRENTLY SELECTED CLASS: none\n");
        }
        org.semanticweb.owlapi.model.OWLEntity selectedProperty = context.selectedPropertyOrNull();
        if (selectedProperty != null) {
            out.append("\nCURRENTLY SELECTED PROPERTY: ").append(context.render(selectedProperty)).append(" | ")
                    .append(selectedProperty.getIRI()).append(selectedProperty.isOWLObjectProperty()
                            ? " (object property)" : " (data property)").append('\n');
            out.append("Its axioms (domain, range, labels, usage):\n");
            int propertyAxioms = 0;
            for (org.semanticweb.owlapi.model.OWLAxiom axiom : OwlApiCompat.referencingAxioms(ontology, selectedProperty)) {
                if (propertyAxioms++ >= 20) {
                    out.append("  ... more omitted\n");
                    break;
                }
                out.append("  - ").append(axiom.toString()).append('\n');
            }
            for (org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom axiom
                    : OwlApiCompat.annotationAssertions(ontology, selectedProperty.getIRI())) {
                out.append("  - ").append(axiom.toString()).append('\n');
            }
        } else {
            out.append("CURRENTLY SELECTED PROPERTY: none\n");
        }
        int classLimit = context.llm().settings().provider() == com.example.protege.copilot.llm.LlmProvider.OLLAMA
                ? LOCAL_CLASS_CATALOGUE_LIMIT : CLASS_CATALOGUE_LIMIT;
        out.append("\nKNOWN CLASSES (display | IRI)\n");
        appendCatalogue(out, ontology.getClassesInSignature(), classLimit, request, context::render);
        out.append("\nKNOWN OBJECT PROPERTIES (display | IRI)\n");
        appendCatalogue(out, ontology.getObjectPropertiesInSignature(), PROPERTY_CATALOGUE_LIMIT, request, context::render);
        out.append("\nKNOWN DATA PROPERTIES (display | IRI)\n");
        appendCatalogue(out, ontology.getDataPropertiesInSignature(), PROPERTY_CATALOGUE_LIMIT, request, context::render);
        return out.toString();
    }

    /**
     * One "display | IRI" line per entity, in the ontology's own order. Up to {@code limit} entities this is
     * the whole list, exactly as before 0.9.19. A larger signature keeps {@code limit} entities: first those
     * whose name shares words with the request (most shared words first), then the rest in order.
     */
    static void appendCatalogue(StringBuilder out,
                                java.util.Collection<? extends org.semanticweb.owlapi.model.OWLEntity> entities,
                                int limit, String request,
                                java.util.function.Function<org.semanticweb.owlapi.model.OWLObject, String> render) {
        java.util.List<org.semanticweb.owlapi.model.OWLEntity> all = new java.util.ArrayList<>(entities);
        java.util.List<org.semanticweb.owlapi.model.OWLEntity> shown = all;
        if (all.size() > limit) {
            java.util.Set<String> wanted = catalogueWords(request);
            java.util.List<Integer> ranked = new java.util.ArrayList<>();
            int[] score = new int[all.size()];
            for (int i = 0; i < all.size(); i++) {
                org.semanticweb.owlapi.model.OWLEntity entity = all.get(i);
                for (String word : catalogueWords(render.apply(entity) + " " + entity.getIRI().getShortForm())) {
                    if (wanted.contains(word)) score[i]++;
                }
                ranked.add(i);
            }
            ranked.sort((a, b) -> score[b] != score[a] ? Integer.compare(score[b], score[a]) : Integer.compare(a, b));
            java.util.Set<Integer> kept = new java.util.TreeSet<>(ranked.subList(0, limit));
            shown = new java.util.ArrayList<>();
            for (int i : kept) shown.add(all.get(i));
        }
        for (org.semanticweb.owlapi.model.OWLEntity entity : shown) {
            out.append(render.apply(entity)).append(" | ").append(entity.getIRI()).append('\n');
        }
        if (all.size() > limit) {
            out.append("... catalogue truncated: ").append(limit).append(" of ").append(all.size())
                    .append(" shown, those named in the request first\n");
        }
    }

    private static final java.util.Set<String> CATALOGUE_STOP_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "and", "for", "with", "into", "from", "that", "this", "under", "called", "named", "add", "new",
            "class", "classe", "existing", "best", "fit", "make", "put", "subclass", "superclass", "please"));

    /** Lower-case words of at least 3 letters, camelCase split, a plural "s"/"ies" folded, stop words dropped. */
    static java.util.Set<String> catalogueWords(String text) {
        java.util.Set<String> words = new java.util.HashSet<>();
        if (text == null) return words;
        String split = text.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        for (String word : split.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) {
            if (word.length() > 4 && word.endsWith("ies")) word = word.substring(0, word.length() - 3) + "y";
            else if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) word = word.substring(0, word.length() - 1);
            if (word.length() >= 3 && !CATALOGUE_STOP_WORDS.contains(word)) words.add(word);
        }
        return words;
    }

    // ------------------------------------------------------------- free text

    private void sendFreeText() {
        final String text = input.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        // Since 0.9.30 the same message as everywhere, with Open Settings; what was typed stays in the box.
        if (!ModelSetup.check(this, context)) {
            return;
        }

        // Acknowledge the click immediately.  The tightened Phase-3 context can be
        // substantially richer than before, so preparing it on the Swing event thread
        // made Send appear unresponsive on larger ontologies.
        input.setText("");
        addUserMessage(text);
        final java.util.List<String> earlier = new java.util.ArrayList<>(history);
        remember("You: " + text);
        context.log("chat_user", "text", text);
        setSending(true, "Sent · preparing the ontology context…");
        final JTextArea pending = addAssistantMessage("Getting your ontology ready for the model…");
        stopReplyWorking();
        replyWorking = Working.onReply(pending, headers.get(pending), "Getting your ontology ready for the model…",
                "Still getting it ready; large ontologies take longer…");
        scrollToBottom();
        context.reportStatus("Preparing ontology context for "
                + context.llm().settings().model() + "…");

        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() {
                // Since 0.9.33: step 1's label language for new labels and comments (no rule: unchanged prompt).
                String chatRule = com.example.protege.copilot.llm.LabelLanguage.chatRule(labelLanguage());
                String systemPrompt = chatRule.isEmpty() ? DirectEditPlanner.systemPrompt()
                        : DirectEditPlanner.systemPrompt() + "\n" + chatRule + "\n";
                String userPrompt = DirectEditPlanner.userPrompt(
                        context.project(), describeEditContext(text + "\n" + String.join("\n", earlier)), earlier, text);
                return new String[] {systemPrompt, userPrompt};
            }

            @Override
            protected void done() {
                stopReplyWorking();
                final String[] prompts;
                try {
                    prompts = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    setSending(false, "Interrupted — nothing was sent to the model.");
                    pending.setText("Preparing the ontology context was interrupted. Please try again.");
                    context.reportStatus("Copilot context preparation interrupted.");
                    scrollToBottom();
                    return;
                } catch (ExecutionException e) {
                    setSending(false, "Failed before sending — nothing went to the model.");
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    String detail = cause.getMessage() == null
                            ? cause.getClass().getSimpleName()
                            : cause.getMessage();
                    pending.setText("I could not prepare the ontology context for this request.\n\n"
                            + detail);
                    context.reportStatus("Could not prepare conversational edit context.");
                    scrollToBottom();
                    return;
                }

                String systemPrompt = prompts[0];
                String userPrompt = prompts[1];
                if (!PayloadGate.confirmAndCheck(ChatPanel.this, context,
                        systemPrompt, userPrompt)) {
                    setSending(false, "Cancelled — nothing was sent to the model.");
                    pending.setText("Request cancelled. Nothing was sent to the model.");
                    scrollToBottom();
                    return;
                }

                // Since 0.9.29 the reply bubble says "Working on your request…" and keeps changing (it said
                // "Thinking…" until the answer came, which looked stuck after a few seconds).
                replyWorking = Working.onReply(pending, headers.get(pending), Working.MODEL);
                setSending(true, "Sent to " + context.llm().settings().model() + " at "
                        + clock() + " · waiting for the reply…");
                context.reportStatus("Asking " + context.llm().settings().model()
                        + " whether this is a question or an ontology edit…");

                context.llm().completeAsync(systemPrompt, userPrompt,
                        answer -> handleModelResponse(answer, text, earlier, pending),
                        error -> {
                            stopReplyWorking();
                            setSending(false, "Request failed at " + clock() + ".");
                            pending.setText("That failed.\n\n" + error);
                            context.reportStatus("Copilot request failed.");
                            scrollToBottom();
                        });
            }
        }.execute();
    }

    /** Since 0.9.29: the changing "Working on your request…" in the reply bubble. */
    private Working replyWorking;

    private void stopReplyWorking() {
        if (replyWorking != null) replyWorking.stop();
        replyWorking = null;
    }

    /** Shows where a request is: the button reads "Sending…" and the line below says what happened. */
    private void setSending(boolean sending, String state) {
        sendButton.setEnabled(!sending);
        sendButton.setText(sending ? "Sending…" : "Send");
        sendState.setText(state);
    }

    private static String clock() {
        return java.time.LocalTime.now().withNano(0).toString();
    }

    private void handleModelResponse(String answer, String originalRequest,
                                     java.util.List<String> earlier, JTextArea pending) {
        stopReplyWorking();
        setSending(false, "Reply received at " + clock() + ".");
        DirectEditPlanner.Plan plan = DirectEditPlanner.parse(answer);
        if (plan.mode() == DirectEditPlanner.Plan.Mode.ANSWER) {
            pending.setText(plan.answer());
            remember("Copilot: " + plan.answer());
            context.log("chat_reply", "mode", "answer", "text", plan.answer());
            context.reportStatus("Copilot answered without proposing ontology changes.");
        } else if (plan.mode() == DirectEditPlanner.Plan.Mode.EDIT) {
            if (context.activeOntologyOrNull() == null || context.modelManager() == null) {
                pending.setText("I understood this as an edit request, but Protégé has "
                        + "no active ontology to build the proposal against.");
                context.reportStatus("Edit request needs an active ontology.");
            } else {
                try {
                    ChangeProposal proposal = DirectEditProposalBuilder.build(
                            plan,
                            context.activeOntologyOrNull(),
                            context.modelManager().getOWLDataFactory(),
                            activeNamespace(),
                            context.llm().settings().model(),
                            groundingText(earlier, originalRequest),
                            context.selectedClassOrNull() == null
                                    ? "" : context.selectedClassOrNull().getIRI().toString(),
                            labelLanguage());
                    String said = plan.summary().isEmpty() ? "Here is the change." : plan.summary();
                    if (!mayReplace.test(proposal)) {
                        pending.setText(said + "\n\nNot added: you kept the draft in step 4. "
                                + "Apply or discard it, then ask again.");
                        remember("Copilot: " + said + " (not added: the user kept the earlier draft)");
                        context.log("chat_reply", "mode", "edit", "text", said, "kept_draft", true);
                        context.reportStatus("You kept the draft; the chat edit was not added.");
                        scrollToBottom();
                        refreshContext();
                        return;
                    }
                    pending.setText(said + "\n\n" + proposal.changes().size() + " change(s) are in "
                            + "Change Preview; nothing is applied until you press Apply.");
                    remember("Copilot: " + said + " (proposed, not applied yet)");
                    context.log("chat_reply", "mode", "edit", "text", said, "changes", proposal.changes().size());
                    proposalSink.accept(proposal);
                    if (proposalActions != null && pending.getParent() instanceof JPanel) {
                        JPanel bubble = (JPanel) pending.getParent();
                        bubble.add(proposalButtons(proposal, proposalActions));
                        bubble.revalidate();
                    }
                    context.reportStatus("Conversational edit proposal ready for review.");
                } catch (IllegalArgumentException e) {
                    pending.setText(e.getMessage());
                    remember("Copilot: " + e.getMessage());
                    // Since 0.9.37: the reason is in the activity log too (it wasn't, so a refusal couldn't be traced).
                    context.log("chat_reply", "mode", "rejected", "text", e.getMessage());
                    context.reportStatus("Conversational edit plan was rejected.");
                }
            }
        } else {
            pending.setText("I could not understand the model's planning response.\n\n"
                    + plan.error());
            context.reportStatus("Could not parse conversational edit plan.");
        }
        scrollToBottom();
        refreshContext();
    }

    /**
     * Apply and Discard, under the reply that proposed the change, so an edit
     * can be accepted where it was asked for (there was no Apply button there before).
     * Apply goes through the workspace's own Apply, with its confirmations and Undo.
     */
    static JPanel proposalButtons(ChangeProposal proposal, ProposalActions actions) {
        JButton apply = new JButton("Apply");
        // Since 0.9.32: no "Review first ▸". Every proposal already opens Change Preview when the
        // reply arrives, so the button showed a page that was open already and looked broken.
        JButton discard = new JButton("Discard");
        // Since 0.9.32: after a translation is applied, one click makes Protégé show those labels (it kept showing
        // English ones). Hidden until applied, hidden again after Undo or Discard.
        String language = proposal == null ? null : firstLabelLanguage(proposal);
        JButton showLabels = new JButton(language == null ? "" : "Show the " + languageName(language) + " labels");
        showLabels.setVisible(false);
        showLabels.setToolTipText("Make Protégé's views show these labels first");
        JLabel result = new JLabel(" ");
        result.setForeground(UiUtils.MUTED);
        apply.setToolTipText("Apply the ticked changes to the open ontology, as Apply in Change Preview does. "
                + "Edit ▸ Undo reverses it.");
        discard.setToolTipText("Drop this proposal; the ontology stays as it is");
        apply.addActionListener(e -> {
            if ("Undo".equals(apply.getText())) {
                Outcome outcome = actions.undo(proposal);
                if (outcome != null) result.setText(outcome.text);
                if (outcome == null || outcome.finished) apply.setEnabled(false);
                showLabels.setVisible(false);
                return;
            }
            Outcome outcome = actions.apply(proposal);
            done(outcome, apply, discard, result);
            if (outcome != null && outcome.undoable) {
                apply.setText("Undo");
                apply.setToolTipText("Reverse these changes in the ontology (F15: \"undo the previous change\")");
                apply.setEnabled(true);
                showLabels.setVisible(language != null);
            }
        });
        showLabels.addActionListener(e -> {
            Outcome outcome = actions.showLanguage(language);
            if (outcome != null) result.setText(outcome.text);
        });
        discard.addActionListener(e -> done(actions.discard(proposal), apply, discard, result));
        if (proposal != null) {
            BUBBLES.put(proposal, new Runnable[]{
                () -> {
                    apply.setText("Undo");
                    apply.setToolTipText("Reverse these changes in the ontology");
                    apply.setEnabled(true);
                    discard.setEnabled(false);
                    showLabels.setVisible(language != null);
                    result.setText(APPLIED_TEXT.getOrDefault(proposal, "Applied."));
                },
                () -> {
                    apply.setText("Apply");
                    apply.setEnabled(true);
                    discard.setEnabled(true);
                    showLabels.setVisible(false);
                    result.setText("Undone: your ontology is as before. You can apply again.");
                },
                () -> {
                    apply.setEnabled(false);
                    discard.setEnabled(false);
                    showLabels.setVisible(false);
                    result.setText("Discarded: the ontology stays as it is.");
                }
            });
        }
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel buttons = language == null ? UiUtils.row(apply, discard) : UiUtils.row(apply, discard, showLabels);
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        result.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(buttons);
        panel.add(result);
        return panel;
    }

    /** The language of the first added label with one ("de"), or null when the proposal adds no such label. */
    static String firstLabelLanguage(ChangeProposal proposal) {
        for (com.example.protege.copilot.model.ProposedChange change : proposal.changes()) {
            for (org.semanticweb.owlapi.model.OWLOntologyChange owl : change.ontologyChanges()) {
                if (!owl.isAddAxiom() || !(owl.getAxiom() instanceof org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom)) continue;
                org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom assertion =
                        (org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom) owl.getAxiom();
                if (!assertion.getProperty().isLabel() || !assertion.getValue().asLiteral().isPresent()) continue;
                String lang = assertion.getValue().asLiteral().get().getLang();
                if (lang != null && !lang.isEmpty()) return lang;
            }
        }
        return null;
    }

    /** "German" for "de"; the code itself when Java doesn't know it. */
    static String languageName(String lang) {
        String name = java.util.Locale.forLanguageTag(lang).getDisplayLanguage(java.util.Locale.ENGLISH);
        return name == null || name.isEmpty() ? lang : name;
    }

    private static void done(Outcome outcome, JButton apply, JButton discard, JLabel result) {
        if (outcome == null) return;
        result.setText(outcome.text);
        if (outcome.finished) {
            apply.setEnabled(false);
            discard.setEnabled(false);
        }
    }

    // ------------------------------------------------------------- transcript

    private void addUserMessage(String text) {
        addMessage("You", text, true);
    }

    private JTextArea addAssistantMessage(String text) {
        return addMessage("Ontology Copilot", text, false);
    }

    /** Since 0.9.32: each reply's header, so the mark in it can breathe while the reply is pending. */
    private final java.util.Map<JTextArea, JLabel> headers = new java.util.WeakHashMap<>();
    /** Since 0.9.32 (user's choice): your messages are very light blue, on the right; replies white, on the left. */
    static final Color USER_BUBBLE = new Color(0xE8, 0xF0, 0xFE);
    static final Color USER_BORDER = new Color(0xC7, 0xD7, 0xEE);
    /** Room kept free on the other side of a bubble. */
    static final int USER_INDENT = 48, REPLY_INDENT = 24;

    private JTextArea addMessage(String label, String text, boolean fromUser) {
        JPanel bubble = new JPanel();
        bubble.setLayout(new BoxLayout(bubble, BoxLayout.Y_AXIS));
        bubble.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(fromUser ? USER_BORDER : UiUtils.HAIRLINE),
                new EmptyBorder(7, 9, 7, 9)));
        bubble.setBackground(fromUser ? USER_BUBBLE : Color.WHITE);
        bubble.setOpaque(true);

        JTextArea body = fromUser ? new JTextArea(text) : new Working.ShimmerArea();
        if (!fromUser) body.setText(text);
        body.setEditable(false);
        body.setOpaque(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setFont(getFont());
        body.setAlignmentX(Component.LEFT_ALIGNMENT);

        JComponent row;
        if (fromUser) {
            // No "You" header: the side and the colour say who wrote it, as in every chat app.
            body.setBorder(new EmptyBorder(0, 0, 0, 0));
            bubble.add(body);
            row = new UserRow(bubble, body);
        } else {
            JLabel who = new JLabel(label);
            who.setFont(who.getFont().deriveFont(Font.BOLD, 11f));
            // Since 0.9.29 each reply carries the Copilot mark, as replies in common chat assistants carry theirs.
            who.setIcon(CopilotMark.icon(16));
            who.setIconTextGap(5);
            who.setForeground(UiUtils.MUTED);
            who.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.setBorder(new EmptyBorder(3, 0, 0, 0));
            bubble.add(who);
            bubble.add(body);
            headers.put(body, who);
            JPanel left = new JPanel(new BorderLayout());
            left.setBorder(new EmptyBorder(0, 0, 0, REPLY_INDENT));
            left.add(bubble, BorderLayout.CENTER);
            row = left;
        }
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        conversation.add(row);
        conversation.add(Box.createVerticalStrut(8));
        conversation.revalidate();
        conversation.repaint();
        scrollToBottom();
        return body;
    }

    /**
     * Since 0.9.32: a message you sent sits on the right and is only as wide as its text needs, up to the row's
     * width minus {@link #USER_INDENT}; longer text wraps.
     */
    static final class UserRow extends JPanel {
        private final JComponent bubble;
        private final JTextArea body;

        UserRow(JComponent bubble, JTextArea body) {
            super(null);
            this.bubble = bubble;
            this.body = body;
            add(bubble);
        }

        int bubbleWidth(int rowWidth) {
            java.awt.Insets outer = bubble.getInsets();
            int available = Math.max(60, rowWidth - USER_INDENT);
            java.awt.FontMetrics metrics = body.getFontMetrics(body.getFont());
            int longest = 0;
            for (String line : body.getText().split("\n", -1)) longest = Math.max(longest, metrics.stringWidth(line));
            return Math.min(available, longest + outer.left + outer.right + 6);
        }

        private int heightFor(int width) {
            java.awt.Insets outer = bubble.getInsets();
            body.setSize(Math.max(1, width - outer.left - outer.right), Short.MAX_VALUE);
            return body.getPreferredSize().height + outer.top + outer.bottom;
        }

        private int rowWidth() {
            if (getWidth() > 0) return getWidth();
            return getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : 300;
        }

        @Override
        public void doLayout() {
            int width = bubbleWidth(getWidth());
            bubble.setBounds(getWidth() - width, 0, width, heightFor(width));
        }

        @Override
        public Dimension getPreferredSize() {
            int row = rowWidth();
            return new Dimension(row, heightFor(bubbleWidth(row)));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private void remember(String turn) {
        history.add(turn.length() > 600 ? turn.substring(0, 600) + "…" : turn);
        while (history.size() > HISTORY_TURNS) {
            history.remove(0);
        }
    }

    /**
     * What the user said in this exchange, including earlier turns: a follow-up such as
     * "the one under Animal" names the entity only in the earlier message.
     */
    private static String groundingText(java.util.List<String> earlier, String request) {
        StringBuilder text = new StringBuilder(request);
        for (String turn : earlier) {
            if (turn.startsWith("You: ")) {
                text.append('\n').append(turn.substring(5));
            }
        }
        return text.toString();
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> conversationScroll.getVerticalScrollBar()
                .setValue(conversationScroll.getVerticalScrollBar().getMaximum()));
    }

    /** Since 0.9.33: step 1's label language ("de"), or "". */
    private String labelLanguage() {
        return context.project() == null ? ""
                : com.example.protege.copilot.llm.LabelLanguage.code(context.project().requirements().languages());
    }
}
