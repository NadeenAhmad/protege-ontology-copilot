package com.example.protege.copilot.ui;

import com.example.protege.copilot.verification.OopsDraftScan;
import com.example.protege.copilot.verification.OopsPitfall;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Since 0.9.28: the "Pitfalls (OOPS!)" tab of the review (NeOn-GPT and Ontogenia drafts). One line says where the
 * check is; the list shows the pitfalls about the draft, critical first, minor ones behind a tick box; the box below
 * explains the selected one in OOPS!'s words and names the classes and properties it is about.
 */
final class OopsPanel extends JPanel {
    private static final int SHOWN_GROUPS = 40;

    private final OopsCheck check;
    private final JTextArea line = UiUtils.hint(" ");
    private final JButton skip = new JButton("Skip");
    private final JButton checkNow = new JButton("Check now");
    private final JCheckBox showMinor = new JCheckBox("Show minor ones");
    private final Rows rows = new Rows();
    private final JTable table = new JTable(rows);
    private final JTextArea detail = UiUtils.reportArea(8);
    /** The list and its details: shown only once OOPS! has answered (an empty table looked broken). */
    private JSplitPane split;
    /** Since 0.9.28: NeOn-GPT can fix the critical content pitfalls in one request, when the user asks. */
    private final JButton repair = new JButton("Ask NeOn-GPT to fix the critical ones");
    private final JButton stopRepair = new JButton("Stop");
    private final JButton firstDraft = new JButton("Back to the first draft");
    private final JTextArea repairLine = UiUtils.hint(" ");
    private final JPanel repairBox = new JPanel(new BorderLayout(0, 3));
    private RepairHost host;
    /** Since 0.9.28 shown inside the Checks tab: its line already shows the state, Skip, Check now and the repair. */
    private boolean embedded;
    private JLabel heading;

    /** What the review offers for repairing critical pitfalls (NeOn-GPT drafts only). */
    interface RepairHost {
        /** Critical content pitfalls NeOn-GPT can fix now; 0 hides the button. */
        int repairable();
        boolean repairing();
        long repairSeconds();
        /** A repaired draft is under review (Back to the first draft is offered). */
        boolean showingRepaired();
        /** What the last repair did, in one sentence; "" when there was none. */
        String note();
        void repair();
        void stop();
        void backToFirst();
    }

    OopsPanel(OopsCheck check) {
        super(new BorderLayout(5, 5));
        this.check = check;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JLabel title = UiUtils.heading("Modeling mistakes check (OOPS!)  ⓘ");
        heading = title;
        title.setToolTipText("<html><p style='width:320px'>OOPS! (OntOlogy Pitfall Scanner!) is a free service of the "
                + "Universidad Politécnica de Madrid that looks for about 40 common modeling mistakes. The plugin sends "
                + "it the draft with your ontology (without imported ontologies). A pitfall is a hint to look at, not "
                + "always a mistake.</p></html>");
        // Since 0.9.33: a click on the ⓘ opens this text (it was hover only).
        UiUtils.infoOnClick(title, "Modeling mistakes check (OOPS!)");
        skip.setToolTipText("Stop the check; you can apply without it");
        checkNow.setToolTipText("Send this draft to the OOPS! service (oops.linkeddata.es) and check it");
        skip.addActionListener(event -> check.skip());
        checkNow.addActionListener(event -> check.checkNow());
        showMinor.setOpaque(false);
        showMinor.addActionListener(event -> refresh());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        buttons.setOpaque(false);
        buttons.add(skip);
        buttons.add(checkNow);
        buttons.add(showMinor);
        repair.setToolTipText("One request to the model: it fixes only these pitfalls; you review the result before "
                + "anything changes");
        stopRepair.setToolTipText("Stop the request; the first draft stays");
        firstDraft.setToolTipText("Show the draft as NeOn-GPT first generated it");
        repair.addActionListener(event -> { if (host != null) host.repair(); });
        stopRepair.addActionListener(event -> { if (host != null) host.stop(); });
        firstDraft.addActionListener(event -> { if (host != null) host.backToFirst(); });
        JPanel repairButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        repairButtons.setOpaque(false);
        repairButtons.add(repair);
        repairButtons.add(stopRepair);
        repairButtons.add(firstDraft);
        repairBox.setOpaque(false);
        repairBox.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        repairBox.add(repairButtons, BorderLayout.NORTH);
        repairBox.add(repairLine, BorderLayout.CENTER);
        JPanel controls = new JPanel(new BorderLayout(0, 2));
        controls.setOpaque(false);
        controls.add(buttons, BorderLayout.NORTH);
        controls.add(repairBox, BorderLayout.CENTER);
        JPanel header = new JPanel(new BorderLayout(0, 4));
        header.setOpaque(false);
        header.add(title, BorderLayout.NORTH);
        header.add(line, BorderLayout.CENTER);
        header.add(controls, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(80);
        table.getColumnModel().getColumn(0).setMaxWidth(110);
        table.getColumnModel().getColumn(1).setPreferredWidth(260);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showSelected();
        });
        detail.setEditable(false);
        // Plain text, not the typewriter font of reports (since 0.9.28).
        java.awt.Font plain = javax.swing.UIManager.getFont("Label.font");
        if (plain != null) detail.setFont(plain);
        split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, UiUtils.scroll(table), UiUtils.scroll(detail));
        split.setResizeWeight(0.55);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
        refresh();
    }

    /** Inside the Checks tab: no heading, status line, Skip, Check now or repair button (the line has them). */
    void setEmbedded(boolean value) {
        embedded = value;
        heading.setVisible(!value);
        line.setVisible(!value);
        refresh();
    }

    void setRepairHost(RepairHost repairHost) {
        host = repairHost;
        refresh();
    }

    /** Called whenever the check changes (and every second while it runs). */
    void refresh() {
        refreshRepair();
        OopsCheck.State state = check.state();
        line.setText(check.summary());
        line.setForeground(state == OopsCheck.State.FAILED || state == OopsCheck.State.TOO_LARGE
                ? UiUtils.WARN_FG : UiUtils.MUTED);
        skip.setVisible(check.running() && !embedded);
        checkNow.setVisible(!embedded && (state == OopsCheck.State.OFF || state == OopsCheck.State.SKIPPED
                || state == OopsCheck.State.FAILED));
        checkNow.setText(state == OopsCheck.State.FAILED ? "Try again" : "Check now");
        int minor = state == OopsCheck.State.DONE ? check.counts()[2] : 0;
        // Since 0.9.28: with nothing more serious, the minor ones are simply shown (an empty list looked like nothing).
        showMinor.setVisible(minor > 0 && !onlyMinor());
        showMinor.setText("Show minor ones (" + minor + ")");
        int selected = table.getSelectedRow();
        Row before = selected >= 0 && selected < rows.items.size() ? rows.items.get(selected) : null;
        rows.set(state == OopsCheck.State.DONE ? rowsToShow() : new ArrayList<>());
        if (split != null && split.isVisible() != (state == OopsCheck.State.DONE)) {
            split.setVisible(state == OopsCheck.State.DONE);
            revalidate();
            repaint();
        }
        int again = before == null ? -1 : rows.indexOf(before);
        if (again >= 0) table.getSelectionModel().setSelectionInterval(again, again);
        showSelected();
    }

    private void refreshRepair() {
        int n = host == null ? 0 : host.repairable();
        boolean running = host != null && host.repairing();
        boolean repaired = host != null && host.showingRepaired();
        String note = host == null ? "" : host.note();
        repair.setVisible(n > 0 && !running && !repaired && !embedded);
        repair.setText("Ask NeOn-GPT to fix the critical ones (" + n + ")");
        stopRepair.setVisible(running);
        firstDraft.setVisible(repaired && !running);
        String text;
        if (running) {
            long s = host.repairSeconds();
            text = "NeOn-GPT is fixing the critical pitfalls…" + (s > 0 ? " " + s + " s." : "")
                    + " One model call; you can stop it.";
        } else if (!note.isEmpty() && !repaired) {
            // What the last repair did ("Stopped. The first draft stays.") comes first; the button stays for a retry.
            text = note;
        } else if (repair.isVisible()) {
            text = "One model call, about a minute; you can stop it. Nothing changes until you apply.";
        } else if (repaired) {
            text = note;
            if (check.state() == OopsCheck.State.DONE) {
                List<OopsPitfall> left = com.example.protege.copilot.analysis.NeonPitfallRepair.repairable(check.pitfalls());
                if (left.isEmpty()) {
                    text += (text.isEmpty() ? "" : " ") + "✓ No critical pitfall is left.";
                } else {
                    List<String> names = new ArrayList<>();
                    for (OopsPitfall p : left) names.add(p.title());
                    text += (text.isEmpty() ? "" : " ") + "Still there after the repair: " + String.join(", ", names) + ".";
                }
            }
        } else {
            text = note;
        }
        repairLine.setText(text);
        repairLine.setForeground(text.startsWith("✓") || text.contains("✓ No critical") ? new java.awt.Color(35, 110, 55)
                : UiUtils.MUTED);
        repairBox.setVisible(repair.isVisible() || running || repaired || !text.isEmpty());
    }

    private List<Row> rowsToShow() {
        List<Row> out = new ArrayList<>();
        boolean minorToo = showMinor.isSelected() || onlyMinor();
        for (String loop : check.loops()) out.add(new Row(loop));
        for (OopsPitfall p : check.pitfalls()) {
            if (p.importance() != OopsPitfall.Importance.MINOR || minorToo) out.add(new Row(p));
        }
        return out;
    }

    /** OOPS! found minor pitfalls only (no loop, nothing critical or important). */
    private boolean onlyMinor() {
        if (!check.loops().isEmpty()) return false;
        for (OopsPitfall p : check.pitfalls()) if (p.importance() != OopsPitfall.Importance.MINOR) return false;
        return true;
    }

    private void showSelected() {
        int index = table.getSelectedRow();
        if (index < 0 || index >= rows.items.size()) {
            OopsCheck.State state = check.state();
            String text;
            if (state == OopsCheck.State.DONE && rows.items.isEmpty()) {
                text = check.pitfalls().isEmpty() && check.loops().isEmpty()
                        ? "Nothing to look at here."
                        : "Only minor pitfalls: tick \"Show minor ones\" to see them.";
            } else if (state == OopsCheck.State.DONE) {
                text = "Select a pitfall to see what it means and which classes or properties it is about.";
            } else {
                text = "";
            }
            if (state == OopsCheck.State.DONE && check.elsewhere() > 0) {
                text += (text.isEmpty() ? "" : "\n\n") + check.elsewhere() + " more pitfall"
                        + (check.elsewhere() == 1 ? " is" : "s are") + " about the rest of your ontology, "
                        + "not this draft, so " + (check.elsewhere() == 1 ? "it is" : "they are") + " not listed.";
            }
            detail.setText(text);
            detail.setCaretPosition(0);
            return;
        }
        detail.setText(rows.items.get(index).explain());
        detail.setCaretPosition(0);
    }

    /** One line of the list: an OOPS! pitfall, or a sub-property loop the plugin found itself. */
    private static final class Row {
        final OopsPitfall pitfall;
        final String loop;

        Row(OopsPitfall pitfall) {
            this.pitfall = pitfall;
            this.loop = null;
        }

        Row(String loop) {
            this.pitfall = null;
            this.loop = loop;
        }

        String importance() {
            return pitfall == null ? "Important" : pitfall.importance().label();
        }

        String title() {
            return pitfall == null ? "Sub-property loop" : pitfall.title();
        }

        String where() {
            if (pitfall == null) return loop;
            List<String> names = new ArrayList<>();
            for (List<String> group : pitfall.groups()) {
                List<String> shortNames = new ArrayList<>();
                for (String iri : group) shortNames.add(OopsDraftScan.shortName(iri));
                names.add(String.join(" / ", shortNames));
                if (names.size() == 4) break;
            }
            if (names.isEmpty()) return "the whole ontology";
            return String.join(", ", names) + (pitfall.groups().size() > names.size()
                    ? ", … (" + pitfall.groups().size() + " in all)" : "");
        }

        String explain() {
            if (pitfall == null) {
                return "Sub-property loop: " + loop + "\n\n"
                        + "Each of these properties is a sub-property of the next, so together they say the properties "
                        + "mean the same. Usually one sub-property link is the wrong way round.\n\n"
                        + "The plugin found this itself: OOPS! cannot check such loops, so these links were left out of "
                        + "the copy sent to it.";
            }
            StringBuilder text = new StringBuilder();
            text.append(pitfall.title()).append(" · ").append(pitfall.importance().label()).append("\n\n");
            String description = plainDescription(pitfall.description());
            if (!description.isEmpty()) text.append(description).append("\n\n");
            if (pitfall.groups().isEmpty()) {
                text.append("This is about the whole ontology.\n");
            } else {
                text.append("Where:\n");
                int shown = 0;
                for (List<String> group : pitfall.groups()) {
                    if (shown++ == SHOWN_GROUPS) {
                        text.append("  … and ").append(pitfall.groups().size() - SHOWN_GROUPS).append(" more\n");
                        break;
                    }
                    List<String> shortNames = new ArrayList<>();
                    for (String iri : group) shortNames.add(OopsDraftScan.shortName(iri));
                    text.append("  • ").append(String.join("  and  ", shortNames)).append('\n');
                }
            }
            text.append("\nA pitfall is a hint to look at, not always a mistake. To change something, untick rows in "
                    + "Change Preview, ask the chat, or edit the ontology in Protégé after Apply.");
            // The code stays for people who look it up in the OOPS! catalogue, but last, not in the heading.
            if (!pitfall.code().isEmpty()) text.append("\n\nOOPS! code: ").append(pitfall.code());
            return text.toString();
        }

        boolean same(Row other) {
            return other != null && title().equals(other.title()) && where().equals(other.where());
        }
    }

    /**
     * OOPS!'s description without its pointer into OOPS!'s own catalogue ("This pitfall is related with the guidelines
     * provided in [6], [2] and [7]."): the numbers mean nothing here.
     */
    static String plainDescription(String description) {
        return description.replaceAll("\\s*This pitfall is related (?:with|to) [^.]*?\\[\\d+\\][^.]*\\.", "")
                .replaceAll("\\s*\\[\\d+\\](?:\\s*(?:,|and)\\s*\\[\\d+\\])*", "").trim();
    }

    private static final class Rows extends AbstractTableModel {
        private final List<Row> items = new ArrayList<>();
        private final String[] columns = {"Importance", "Pitfall", "Where"};

        void set(List<Row> next) {
            items.clear();
            items.addAll(next);
            fireTableDataChanged();
        }

        int indexOf(Row row) {
            for (int i = 0; i < items.size(); i++) if (items.get(i).same(row)) return i;
            return -1;
        }

        @Override public int getRowCount() { return items.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }

        @Override
        public Object getValueAt(int row, int column) {
            Row r = items.get(row);
            return column == 0 ? r.importance() : column == 1 ? r.title() : r.where();
        }
    }
}
