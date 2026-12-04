package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.SelectionDependencies;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.ProposedChange;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.ListSelectionModel;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The central review surface from the agreed UI mockup.
 *
 * <p>It owns no ontology mutation. Its only job is to show the current proposal,
 * let the user include/exclude logical changes, and expose the selection state to
 * the workspace's Apply/Discard controls.</p>
 */
final class ChangePreviewPanel extends JPanel {

    // Soft, high-contrast-on-white tints: the action type is also written as + / − / ~.
    // Color is never the only cue for what will be applied.
    private static final Color ADDED_BG = new Color(231, 247, 235);
    private static final Color REMOVED_BG = new Color(255, 235, 235);
    private static final Color MODIFIED_BG = new Color(255, 248, 222);
    private static final Color EXCLUDED_BG = new Color(246, 247, 249);
    private static final Color SELECTED_ADD_BG = new Color(211, 237, 219);
    private static final Color SELECTED_REMOVE_BG = new Color(250, 217, 219);
    private static final Color SELECTED_MODIFY_BG = new Color(250, 237, 197);
    private static final Color SELECTED_EXCLUDED_BG = new Color(230, 233, 238);
    private static final Color ACTIVE_TEXT = new Color(32, 42, 52);
    private static final Color EXCLUDED_TEXT = new Color(106, 113, 122);

    private final ProposalTableModel tableModel = new ProposalTableModel();
    private final JTable table = new JTable(tableModel) {
        @Override
        public String getToolTipText(MouseEvent event) {
            int viewRow = rowAtPoint(event.getPoint());
            if (viewRow < 0) return null;
            ProposedChange change = tableModel.changeAt(convertRowIndexToModel(viewRow));
            String action = change.kind() == ProposedChange.Kind.ADD ? "Addition" :
                    change.kind() == ProposedChange.Kind.REMOVE ? "Deletion" : "Modification";
            int operations = change.owlChangeCount();
            return action + " · " + operations + " OWL operation" + (operations == 1 ? "" : "s")
                    + (change.isSelected() ? " · included in Apply" : " · excluded from Apply");
        }
    };
    private final JCheckBox selectAll = new JCheckBox();
    private final JLabel countLabel = new JLabel("No proposal");
    private final JTextArea provenanceArea = UiUtils.reportArea(4);
    private final JTextArea qualityArea = UiUtils.hint("");
    private final JLabel qualityHeadline = new JLabel();
    private final JPanel qualityPanel = new JPanel(new BorderLayout());
    /** Since 0.9.29: "✓ The checks passed." in green, next to the box instead of inside it. */
    private final JLabel passedLine = new JLabel();
    /** Since 0.9.28: under the problems, one row per property used as both a link and a value, with its two fixes. */
    private final JPanel fixRows = new JPanel();
    private JScrollPane qualityScroll;
    private FixHost fixHost;

    /**
     * What the review shows and does for the yellow box's problems (the workspace, with DraftFixes). Without a host
     * the box shows the problems as the checks word them.
     */
    interface FixHost {
        /** The draft's problems in plain words. */
        List<String> plainProblems(ChangeProposal value);
        /** The draft's notes in plain words. */
        List<String> plainNotes(ChangeProposal value);
        /** One entry per property used both as a link and as a value. */
        List<Fix> fixes(ChangeProposal value);
        /** "Fixed: …" after a fix, "" otherwise. */
        String fixNote();
        /** Back to the draft before the fix. */
        void undoFix();
        /** Since 0.9.29: good news ("The checks passed."), shown as a green line, not in the ⚠ box. */
        default List<String> passedNotes(ChangeProposal value) { return java.util.Collections.emptyList(); }
        /** Since 0.9.29: true when the draft's notes say the file check couldn't run because RDFLib isn't installed. */
        default boolean offersRdflibInstall(ChangeProposal value) { return false; }
        /** Since 0.9.29: installs RDFLib; the host calls {@link #rdflibInstallDone()} when it has finished. */
        default void installRdflib() { }
    }

    /**
     * Since 0.9.32 (users did not know what this check is): the plain sentence wherever a draft's file
     * check couldn't run, and what RDFLib is, for the ⓘ next to Install RDFLib. Here so this panel compiles on its own.
     */
    static final String FILE_CHECK_SKIPPED = "The plugin couldn't check this draft's file for small typos, because a "
            + "free helper called RDFLib isn't installed yet. Your draft is still usable.";
    static final String RDFLIB_INFO = "RDFLib is a free Python library that reads the draft's Turtle file strictly. It "
            + "catches small typing mistakes, such as a missing dot, that Protégé's own reader quietly accepts. "
            + "Installing it takes about a minute, needs internet and Python 3, and installs only for this plugin.";

    /** Since 0.9.29: "Install RDFLib" in the note box is running. */
    private boolean rdflibInstalling;
    /** Since 0.9.29: the changing words on that button while it runs. */
    private Working rdflibWorking;

    /** Since 0.9.29: the install from the note box finished (or failed): show the box as it is now. */
    private void showInstalling(javax.swing.JButton install) {
        if (rdflibWorking != null) rdflibWorking.stop();
        rdflibWorking = Working.on(install, Working.INSTALL);
    }

    void rdflibInstallDone() {
        rdflibInstalling = false;
        if (rdflibWorking != null) rdflibWorking.stop();
        rdflibWorking = null;
        if (proposal != null) refreshQuality(proposal);
    }

    /** "hasLocation:  [Keep as link] [Keep as value]". */
    static final class Fix {
        final String name;
        final Runnable asLink;
        final Runnable asValue;

        Fix(String name, Runnable asLink, Runnable asValue) {
            this.name = name;
            this.asLink = asLink;
            this.asValue = asValue;
        }
    }
    /**
     * Since 0.9.28 the draft's problems and notes are amber with ⚠, not the pale yellow of a modified row (they looked
     * like the same thing). "⛔" is gone: Protégé's font has no such sign, so it showed as a blank.
     */
    static final Color PROBLEM_BG = new Color(255, 231, 196);
    static final Color PROBLEM_BORDER = new Color(222, 150, 62);
    static final Color PROBLEM_FG = new Color(122, 62, 0);
    /** Since 0.9.28 "Source / provenance" is folded away: one click shows where the draft comes from. */
    private final javax.swing.JButton provenanceToggle = new javax.swing.JButton("Where this draft comes from ▸");
    private JScrollPane provenanceScroll;
    private final JPanel emptyState = new JPanel();
    private static final String EMPTY_TITLE = "Nothing to review";
    private static final String EMPTY_HINT = "Generate a draft in step 3, or ask the chat on the right for a change. "
            + "Every change waits here before Protégé is changed. The Graph tab shows your ontology.";
    private final JLabel emptyTitle = UiUtils.heading(EMPTY_TITLE);
    private final JTextArea emptyHint = UiUtils.hint(EMPTY_HINT);
    private final JPanel proposalState = new JPanel(new BorderLayout(0, 10));
    private javax.swing.JScrollPane proposalScroll;

    private final JPanel actionsSlot = new JPanel(new BorderLayout());

    private ChangeProposal proposal;
    private Runnable selectionChanged = () -> { };
    private Consumer<String> notice = message -> { };
    private Consumer<ProposedChange> rowFocused = change -> { };
    private boolean updatingSelectAll;

    ChangePreviewPanel() {
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(12, 12, 12, 12));

        buildEmptyState();
        buildProposalState();
        add(emptyState, BorderLayout.CENTER);
    }

    private final JLabel emptyMark = new JLabel();
    private int markFrame;
    private final javax.swing.Timer markTimer = new javax.swing.Timer(450,
            event -> emptyMark.setIcon(CopilotMark.working(48, markFrame++)));

    private void buildEmptyState() {
        emptyState.setLayout(new BoxLayout(emptyState, BoxLayout.Y_AXIS));
        emptyState.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiUtils.HAIRLINE),
                new EmptyBorder(20, 22, 20, 22)));
        emptyState.setBackground(Color.WHITE);
        emptyState.setOpaque(true);

        emptyTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        // Since 0.9.28 step 4 without a draft is this one page (the other tabs go); the Graph tab shows the ontology.
        emptyHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        // Since 0.9.29 the Copilot mark: faded when there is nothing to review, its dots lighting up while a draft
        // is on its way.
        emptyMark.setAlignmentX(Component.LEFT_ALIGNMENT);
        emptyMark.setBorder(new EmptyBorder(0, 0, 10, 0));
        showWaiting(false);
        emptyState.add(emptyMark);
        emptyState.add(emptyTitle);
        emptyState.add(Box.createVerticalStrut(7));
        emptyState.add(emptyHint);
    }

    /**
     * While a run is going, the empty page says the draft is on its way instead of "Nothing to
     * review", so nobody thinks the run was lost and starts it again (since 0.9.28).
     */
    void showWaiting(boolean waiting) {
        if (waiting) {
            if (!markTimer.isRunning()) markTimer.start();
        } else {
            markTimer.stop();
            emptyMark.setIcon(CopilotMark.faded(48, 0.25f));
        }
        emptyTitle.setText(waiting ? "Your draft is on its way" : EMPTY_TITLE);
        emptyHint.setText(waiting
                ? "The model is still writing it. It appears here when it is ready. Step 3 shows the progress."
                : EMPTY_HINT);
    }

    private void buildProposalState() {
        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setOpaque(false);

        JPanel copy = new JPanel();
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.setOpaque(false);
        // One line: in a short Protégé view every line of prose costs a table row.
        JLabel title = UiUtils.heading("Change Preview  ⓘ");
        title.setToolTipText("Review the proposed changes to your ontology. Untick anything "
                + "you do not want to apply.");
        // Since 0.9.33: a click on the ⓘ opens this text (it was hover only).
        UiUtils.infoOnClick(title, "Change Preview");
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        copy.add(title);

        JPanel selectionSummary = new JPanel(new BorderLayout(5, 0));
        selectionSummary.setOpaque(false);
        selectAll.setToolTipText("Select or clear every proposed change");
        countLabel.setFont(countLabel.getFont().deriveFont(Font.BOLD));
        selectionSummary.add(selectAll, BorderLayout.WEST);
        selectionSummary.add(countLabel, BorderLayout.CENTER);

        header.add(copy, BorderLayout.CENTER);
        header.add(selectionSummary, BorderLayout.EAST);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                rowFocused.accept(focusedChange());
            }
        });
        table.setDefaultRenderer(Boolean.class, new ChangeCheckboxRenderer());
        table.setGridColor(new Color(222, 226, 230));
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        // Keep review accessibility cues in visible symbols and tooltips.
        // Avoid a direct javax.accessibility reference here: the Java desktop
        // package is not exposed to this plugin by Protégé 5.6.7's OSGi wiring.
        // Rows are sized to their own content (see fitRowHeights); a fixed 84-pixel
        // row showed only two or three changes at a time in a short Protégé view.
        table.setRowHeight(26);
        table.setFillsViewportHeight(true);
        table.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                fitRowHeights();
            }
        });
        // Share the width proportionally, so the Change column never shrinks to a sliver.
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.getColumnModel().getColumn(0).setMaxWidth(42);
        table.getColumnModel().getColumn(0).setPreferredWidth(36);
        table.getColumnModel().getColumn(1).setPreferredWidth(260);
        table.getColumnModel().getColumn(2).setPreferredWidth(180);
        table.getColumnModel().getColumn(3).setPreferredWidth(250);

        MultilineRenderer renderer = new MultilineRenderer();
        table.getColumnModel().getColumn(1).setCellRenderer(renderer);
        table.getColumnModel().getColumn(2).setCellRenderer(renderer);
        table.getColumnModel().getColumn(3).setCellRenderer(renderer);
        table.getTableHeader().setReorderingAllowed(false);

        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setBorder(BorderFactory.createLineBorder(UiUtils.HAIRLINE));
        tableScroll.setPreferredSize(new Dimension(650, 280));

        JPanel provenance = new JPanel(new BorderLayout(0, 5));
        provenance.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiUtils.HAIRLINE),
                new EmptyBorder(8, 9, 8, 9)));
        provenanceToggle.setBorderPainted(false);
        provenanceToggle.setContentAreaFilled(false);
        provenanceToggle.setForeground(UiUtils.MUTED);
        provenanceToggle.setHorizontalAlignment(SwingConstants.LEFT);
        provenanceToggle.setToolTipText("The method, the model and the files behind this draft");
        provenanceToggle.addActionListener(event -> {
            boolean show = !provenanceScroll.isVisible();
            provenanceScroll.setVisible(show);
            provenanceToggle.setText(show ? "Where this draft comes from ▾" : "Where this draft comes from ▸");
            revalidate();
            repaint();
        });
        JPanel toggleRow = new JPanel(new BorderLayout());
        toggleRow.setOpaque(false);
        toggleRow.add(provenanceToggle, BorderLayout.WEST);
        provenance.add(toggleRow, BorderLayout.NORTH);
        provenanceArea.setRows(4);
        provenanceArea.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        provenanceArea.setLineWrap(true);
        provenanceArea.setWrapStyleWord(true);
        // A few lines with its own scrollbar: long paths must not push the table away.
        provenanceScroll = UiUtils.scroll(provenanceArea);
        provenanceScroll.setPreferredSize(new java.awt.Dimension(300, 84));
        provenanceScroll.setVisible(false);
        provenance.add(provenanceScroll, BorderLayout.CENTER);

        qualityPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 4, 1, 1, PROBLEM_BORDER),
                new EmptyBorder(6, 8, 6, 8)));
        qualityPanel.setBackground(PROBLEM_BG);
        qualityPanel.setOpaque(true);
        qualityArea.setBackground(PROBLEM_BG);
        qualityArea.setForeground(PROBLEM_FG);
        // A one-line headline plus a three-line box with its own scrollbar: a wrapping
        // text area in a stacked layout cannot report its height, and long warnings
        // either got cut or pushed the table out of a short view.
        qualityHeadline.setForeground(PROBLEM_FG);
        qualityHeadline.setFont(qualityHeadline.getFont().deriveFont(java.awt.Font.BOLD));
        qualityPanel.add(qualityHeadline, BorderLayout.NORTH);
        qualityArea.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
        qualityScroll = new JScrollPane(qualityArea,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        qualityScroll.setBorder(BorderFactory.createEmptyBorder());
        qualityScroll.getViewport().setBackground(PROBLEM_BG);
        qualityScroll.setPreferredSize(new Dimension(200, 52));
        qualityPanel.add(qualityScroll, BorderLayout.CENTER);
        fixRows.setLayout(new BoxLayout(fixRows, BoxLayout.Y_AXIS));
        fixRows.setOpaque(false);
        qualityPanel.add(fixRows, BorderLayout.SOUTH);
        qualityPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90));
        qualityPanel.setVisible(false);

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        qualityPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        actionsSlot.setOpaque(false);
        actionsSlot.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(header);
        top.add(Box.createVerticalStrut(6));
        top.add(actionsSlot);
        top.add(Box.createVerticalStrut(7));
        top.add(buildLegend());
        top.add(Box.createVerticalStrut(7));
        passedLine.setForeground(new Color(35, 110, 55));
        passedLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        passedLine.setBorder(new EmptyBorder(0, 2, 4, 0));
        passedLine.setVisible(false);
        top.add(passedLine);
        top.add(qualityPanel);

        proposalState.add(top, BorderLayout.NORTH);
        proposalState.add(tableScroll, BorderLayout.CENTER);
        proposalState.add(provenance, BorderLayout.SOUTH);
        // In a short Protégé view the header and provenance alone exceed the height,
        // the table gets no room and the transparent provenance paints over the
        // header. Scrolling the whole review keeps every part readable.
        provenanceArea.setOpaque(true);
        tableScroll.setPreferredSize(new java.awt.Dimension(300, 220));
        proposalScroll = UiUtils.pageScroll(proposalState, 560);

        selectAll.addActionListener(event -> {
            if (updatingSelectAll || proposal == null) {
                return;
            }
            boolean selected = selectAll.isSelected();
            for (ProposedChange change : proposal.changes()) {
                change.setSelected(selected);
            }
            tableModel.fireTableDataChanged();
            refreshSelectionSummary();
            selectionChanged.run();
        });
    }

    private JPanel buildLegend() {
        JPanel legend = UiUtils.row(
                legendLabel("+ Addition", ADDED_BG),
                legendLabel("− Deletion", REMOVED_BG),
                legendLabel("~ Modification", MODIFIED_BG),
                legendLabel("Unchecked = not applied", EXCLUDED_BG));
        legend.setAlignmentX(Component.LEFT_ALIGNMENT);
        return legend;
    }

    private JLabel legendLabel(String title, Color background) {
        JLabel label = new JLabel(title);
        label.setFont(label.getFont().deriveFont(Font.PLAIN, 11f));
        label.setOpaque(true);
        label.setBackground(background);
        label.setForeground(ACTIVE_TEXT);
        label.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(221, 225, 229)),
                new EmptyBorder(3, 6, 3, 6)));
        return label;
    }

    private static ProposedChange changeAt(JTable table, int viewRow) {
        int modelRow = table.convertRowIndexToModel(viewRow);
        return ((ProposalTableModel) table.getModel()).changeAt(modelRow);
    }

    private static Color backgroundFor(ProposedChange change, boolean selected) {
        if (!change.isSelected()) return selected ? SELECTED_EXCLUDED_BG : EXCLUDED_BG;
        switch (change.kind()) {
            case ADD: return selected ? SELECTED_ADD_BG : ADDED_BG;
            case REMOVE: return selected ? SELECTED_REMOVE_BG : REMOVED_BG;
            case MODIFY: return selected ? SELECTED_MODIFY_BG : MODIFIED_BG;
            default: return EXCLUDED_BG;
        }
    }

    void setSelectionChanged(Runnable listener) {
        selectionChanged = listener == null ? () -> { } : listener;
    }

    /** Apply/Discard, shown first under the heading so they are on screen in a short view. */
    void setActions(JComponent actions) {
        actionsSlot.removeAll();
        actionsSlot.add(actions, BorderLayout.CENTER);
    }

    /** Status-bar messages, e.g. which linked rows were ticked or unticked as well. */
    void setNotice(Consumer<String> listener) {
        notice = listener == null ? message -> { } : listener;
    }

    /** The row the user clicked (not ticked), or null; feeds the Explanation tab. */
    void setRowFocused(Consumer<ProposedChange> listener) {
        rowFocused = listener == null ? change -> { } : listener;
    }

    ProposedChange focusedChange() {
        int viewRow = table.getSelectedRow();
        return viewRow < 0 || proposal == null ? null : changeAt(table, viewRow);
    }

    private static String names(java.util.Set<org.semanticweb.owlapi.model.OWLEntity> entities) {
        StringBuilder out = new StringBuilder();
        int shown = 0;
        for (org.semanticweb.owlapi.model.OWLEntity entity : entities) {
            if (shown == 3) {
                out.append(", …");
                break;
            }
            if (shown++ > 0) out.append(", ");
            String iri = entity.getIRI().toString();
            int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
            out.append(cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri);
        }
        return out.toString();
    }

    /** Each row as tall as its tallest cell at the current column widths, 1 line to 200 px. */
    private void fitRowHeights() {
        for (int row = 0; row < table.getRowCount(); row++) {
            int height = 22;
            for (int column = 1; column < table.getColumnCount(); column++) {
                java.awt.Component cell = table.prepareRenderer(
                        table.getCellRenderer(row, column), row, column);
                cell.setSize(table.getColumnModel().getColumn(column).getWidth(), Short.MAX_VALUE);
                height = Math.max(height, cell.getPreferredSize().height);
            }
            height = Math.min(height + 6, 200);
            if (table.getRowHeight(row) != height) {
                table.setRowHeight(row, height);
            }
        }
    }


    void setProposal(ChangeProposal newProposal) {
        proposal = newProposal;
        tableModel.setProposal(newProposal);
        SwingUtilities.invokeLater(this::fitRowHeights);
        removeAll();
        if (newProposal == null || newProposal.changes().isEmpty()) {
            provenanceArea.setText("");
            qualityPanel.setVisible(false);
            add(emptyState, BorderLayout.CENTER);
        } else {
            provenanceArea.setText(buildProvenance(newProposal));
            provenanceArea.setCaretPosition(0);
            refreshQuality(newProposal);
            add(proposalScroll, BorderLayout.CENTER);
        }
        refreshSelectionSummary();
        revalidate();
        repaint();
    }

    /**
     * Unticks these rows as if the user had clicked each checkbox, so rows that use an
     * entity they declare are unticked too and the usual notices and listeners run.
     */
    void untick(java.util.List<ProposedChange> changes) {
        if (proposal == null || changes == null) return;
        for (ProposedChange change : changes) {
            int index = proposal.changes().indexOf(change);
            if (index >= 0 && change.isSelected()) tableModel.setValueAt(Boolean.FALSE, index, 0);
        }
    }

    ChangeProposal proposal() {
        return proposal;
    }

    void setFixHost(FixHost host) {
        fixHost = host;
        if (proposal != null) refreshQuality(proposal);
    }

    private void refreshQuality(ChangeProposal value) {
        StringBuilder message = new StringBuilder();
        List<String> problems = fixHost == null ? value.blockingIssues() : fixHost.plainProblems(value);
        int blocking = problems.size();
        List<String> notes = fixHost == null ? value.validationWarnings() : fixHost.plainNotes(value);
        int warnings = notes.size();
        for (String issue : problems) {
            message.append("• ").append(issue).append('\n');
        }
        for (String warning : notes) {
            message.append("• ").append(warning).append('\n');
        }
        qualityHeadline.setText(blocking > 0
                ? "⚠ " + blocking + " problem" + (blocking == 1 ? "" : "s") + " in this draft (Apply lists "
                  + (blocking == 1 ? "it" : "them") + ")"
                  + (warnings > 0 ? " · " + warnings + " note" + (warnings == 1 ? "" : "s") : "")
                : warnings == 1 && notes.get(0).equals(FILE_CHECK_SKIPPED)
                  // Since 0.9.32: what happened, in plain words (was "A note on this draft").
                  ? "⚠ One check was skipped"
                  : "⚠ " + (warnings == 1 ? "A note on this draft" : warnings + " notes on this draft"));
        qualityArea.setText(message.toString().trim());
        qualityArea.setCaretPosition(0);
        List<String> passed = fixHost == null ? java.util.Collections.<String>emptyList() : fixHost.passedNotes(value);
        passedLine.setText(passed.isEmpty() ? "" : "✓ " + String.join(" ", passed));
        passedLine.setVisible(!passed.isEmpty());
        // Since 0.9.29 the text gets the lines it needs (up to three, then it scrolls): a one-line note left two
        // empty lines in the box.
        java.awt.FontMetrics metrics = qualityArea.getFontMetrics(qualityArea.getFont());
        int width = Math.max(200, (qualityPanel.getWidth() > 0 ? qualityPanel.getWidth() : 640) - 30);
        int lines = 0;
        for (String line : message.toString().trim().split("\n")) {
            lines += Math.max(1, (int) Math.ceil(metrics.stringWidth(line) / (double) width));
        }
        qualityScroll.setPreferredSize(new Dimension(200, Math.min(3, Math.max(1, lines)) * metrics.getHeight() + 6));
        // After a fix that leaves no problem or note, only "Fixed: … [Undo the fix]" is shown.
        qualityHeadline.setVisible(message.length() > 0);
        qualityScroll.setVisible(message.length() > 0);
        refreshFixRows(value);
        qualityPanel.setVisible(message.length() > 0 || fixRows.getComponentCount() > 0);
        // Exactly its own height: when the stacked layout squeezed the box below it, the headline was drawn over
        // the first line of the problems.
        qualityPanel.setMaximumSize(null);
        qualityPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, qualityPanel.getPreferredSize().height));
    }

    /** One row per property used both ways: "hasLocation:  [Keep as link] [Keep as value]"; after a fix, Undo. */
    private void refreshFixRows(ChangeProposal value) {
        fixRows.removeAll();
        if (fixHost != null && !fixHost.fixNote().isEmpty()) {
            javax.swing.JButton undo = new javax.swing.JButton("Undo the fix");
            undo.setToolTipText("Back to the draft as it was before the fix");
            undo.addActionListener(event -> fixHost.undoFix());
            fixRows.add(fixRow(fixHost.fixNote(), undo));
        }
        if (fixHost != null && value.hasBlockingIssues()) {
            int shown = 0;
            for (Fix fix : fixHost.fixes(value)) {
                if (shown++ == 3) break;
                javax.swing.JButton link = new javax.swing.JButton("Keep as link");
                link.setToolTipText(fix.name + " stays a link to another thing; its value-side parts go");
                link.addActionListener(event -> fix.asLink.run());
                javax.swing.JButton valueButton = new javax.swing.JButton("Keep as value");
                valueButton.setToolTipText(fix.name + " becomes a value (text, number or date); its link-side parts go");
                valueButton.addActionListener(event -> fix.asValue.run());
                fixRows.add(fixRow(fix.name + ":", link, valueButton));
            }
        }
        // Since 0.9.29: the note says the file check couldn't run; the way to add it sits right next to it.
        if (fixHost != null && fixHost.offersRdflibInstall(value)) {
            javax.swing.JButton install = new javax.swing.JButton("Install RDFLib");
            install.setToolTipText("Installs RDFLib for the plugin (needs internet, about a minute). Then the file "
                    + "check runs on this draft by itself.");
            install.addActionListener(event -> {
                rdflibInstalling = true;
                showInstalling(install);
                fixHost.installRdflib();
            });
            // The box is rebuilt on every refresh: the running install moves to the new button.
            if (rdflibInstalling) showInstalling(install);
            // Since 0.9.32: what the click does, right there, and an ⓘ for what RDFLib is.
            JPanel row = fixRow("To add this check:", install);
            JLabel cost = new JLabel("about a minute · needs internet and Python 3 · only for this plugin");
            cost.setForeground(UiUtils.MUTED);
            cost.setFont(cost.getFont().deriveFont(cost.getFont().getSize2D() - 1f));
            row.add(cost);
            row.add(UiUtils.infoIcon("What is RDFLib?", RDFLIB_INFO));
            fixRows.add(row);
        }
        fixRows.revalidate();
        fixRows.repaint();
    }

    private static JPanel fixRow(String text, javax.swing.JButton... buttons) {
        JPanel row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 2));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel label = new JLabel(text);
        label.setForeground(PROBLEM_FG);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        row.add(label);
        for (javax.swing.JButton b : buttons) row.add(b);
        return row;
    }

    private String buildProvenance(ChangeProposal value) {
        StringBuilder text = new StringBuilder();
        if (!value.provenance().isEmpty()) {
            text.append(value.provenance());
        }
        if (!value.method().isEmpty() && !text.toString().contains(value.method())) {
            if (text.length() > 0) text.append('\n');
            text.append("Method: ").append(value.method());
        }
        if (!value.model().isEmpty() && !text.toString().contains(value.model())) {
            if (text.length() > 0) text.append('\n');
            text.append("Model: ").append(value.model());
        }
        if (text.length() == 0) {
            text.append("Generated inside the Ontology Copilot from the current project and "
                    + "active ontology context.");
        }
        return text.toString();
    }

    private void refreshSelectionSummary() {
        updatingSelectAll = true;
        try {
            if (proposal == null || proposal.changes().isEmpty()) {
                selectAll.setSelected(false);
                selectAll.setEnabled(false);
                countLabel.setText("No proposal");
                return;
            }
            int selected = proposal.selectedRowCount();
            int total = proposal.changes().size();
            selectAll.setEnabled(true);
            selectAll.setSelected(selected == total);
            countLabel.setText(total + " change" + (total == 1 ? "" : "s")
                    + " (" + selected + " selected)");
        } finally {
            updatingSelectAll = false;
        }
    }

    private final class ProposalTableModel extends AbstractTableModel {
        private final String[] COLUMNS = {
                "✓", "Change", "Current ontology", "Proposed ontology"
        };
        private List<ProposedChange> rows = new ArrayList<>();

        ProposedChange changeAt(int row) {
            return rows.get(row);
        }

        void setProposal(ChangeProposal value) {
            rows = value == null ? new ArrayList<>() : new ArrayList<>(value.changes());
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 0;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ProposedChange change = rows.get(row);
            switch (column) {
                case 0: return change.isSelected();
                case 1:
                    String prefix = change.kind() == ProposedChange.Kind.ADD ? "+ "
                            : change.kind() == ProposedChange.Kind.REMOVE ? "− " : "~ ";
                    return prefix + change.summary();
                case 2: return change.currentOntology().isEmpty() ? "—" : change.currentOntology();
                case 3: return change.proposedOntology().isEmpty() ? "—" : change.proposedOntology();
                default: return "";
            }
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (column != 0) {
                return;
            }
            ProposedChange change = rows.get(row);
            boolean selected = Boolean.TRUE.equals(value);
            change.setSelected(selected);
            SelectionDependencies.Linked linked = selected
                    ? SelectionDependencies.prerequisites(proposal, change)
                    : SelectionDependencies.dependents(proposal, change);
            for (ProposedChange other : linked.rows()) {
                other.setSelected(selected);
                int index = rows.indexOf(other);
                fireTableRowsUpdated(index, index);
            }
            fireTableRowsUpdated(row, row);
            refreshSelectionSummary();
            if (!linked.isEmpty()) {
                int n = linked.rows().size();
                notice.accept(selected
                        ? "Also ticked " + n + " declaration row" + (n == 1 ? "" : "s")
                          + " this change needs: " + names(linked.entities()) + "."
                        : "Also unticked " + n + " change" + (n == 1 ? "" : "s") + " that use "
                          + names(linked.entities()) + ", so nothing refers to an undeclared entity.");
            }
            selectionChanged.run();
        }
    }

    /** Match the Boolean/checkbox column to the proposal's action color. */
    private static final class ChangeCheckboxRenderer extends JCheckBox implements TableCellRenderer {
        ChangeCheckboxRenderer() {
            setHorizontalAlignment(SwingConstants.CENTER);
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean selected, boolean focused,
                                                       int row, int column) {
            ProposedChange change = changeAt(table, row);
            setSelected(Boolean.TRUE.equals(value));
            setBackground(backgroundFor(change, selected));
            setToolTipText(change.isSelected() ? "Included in Apply (untick to exclude)"
                    : "Excluded from Apply (tick to include)");
            return this;
        }
    }

    /** Wraps long proposal descriptions instead of clipping them in table cells. */
    private static final class MultilineRenderer extends JTextArea implements TableCellRenderer {
        private final DefaultTableCellRenderer defaultRenderer = new DefaultTableCellRenderer();

        MultilineRenderer() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setOpaque(true);
            setBorder(new EmptyBorder(5, 7, 5, 7));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean selected, boolean focused,
                                                       int row, int column) {
            Component reference = defaultRenderer.getTableCellRendererComponent(
                    table, value, selected, focused, row, column);
            setText(value == null ? "" : value.toString());
            setFont(reference.getFont());
            ProposedChange change = changeAt(table, row);
            setForeground(change.isSelected() ? ACTIVE_TEXT : EXCLUDED_TEXT);
            setBackground(backgroundFor(change, selected));
            return this;
        }
    }
}
