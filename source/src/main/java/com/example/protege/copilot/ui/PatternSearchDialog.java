package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.PatternCatalogue;
import com.example.protege.copilot.analysis.PatternFiles;

import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Search the ODPA content patterns by name, intent, domain or competency question, and
 * add the picked ones as Ontogenia design-pattern inputs. A list rather than a drop-down:
 * there are over 130.
 */
final class PatternSearchDialog extends JDialog {

    /** A downloaded pattern, ready to become an input. */
    static final class Picked {
        final String name;
        final String owl;
        final String note;

        Picked(String name, String owl, String note) {
            this.name = name;
            this.owl = owl;
            this.note = note;
        }
    }

    private PatternCatalogue catalogue;
    private final JLabel source = new JLabel(" ");
    private final Consumer<List<Picked>> onAdd;
    private final JTextField query = new JTextField();
    private final DefaultListModel<PatternCatalogue.Entry> results = new DefaultListModel<>();
    private final JList<PatternCatalogue.Entry> list = new JList<>(results);
    private final JTextArea detail = UiUtils.hint("");
    private final JLabel count = new JLabel(" ");
    private final JButton add = new JButton("Add selected");
    private final JButton cancel = new JButton("Close");

    private PatternSearchDialog(Window owner, PatternCatalogue catalogue, List<String> words,
                                Consumer<List<Picked>> onAdd) {
        super(owner, "Search ODP patterns", ModalityType.APPLICATION_MODAL);
        this.catalogue = catalogue;
        this.onAdd = onAdd;

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(UiUtils.hint("Type part of a name, intent, domain or competency question, e.g. "
                + "\"role\", \"time\", \"water\". Select one or more (⌘-click), then Add selected. "
                + "Every pattern you add is sent in every Ontogenia call, so mind the sizes."),
                BorderLayout.NORTH);
        if (words.isEmpty()) {
            top.add(query, BorderLayout.CENTER);
        } else {
            // The CQs' own words, one click each: the search starts from the questions.
            JPanel field = new JPanel(new BorderLayout(0, 4));
            field.add(query, BorderLayout.NORTH);
            List<java.awt.Component> chips = new ArrayList<>();
            JLabel from = new JLabel("Words from your CQs:");
            from.setForeground(UiUtils.MUTED);
            chips.add(from);
            for (String word : words) {
                JButton chip = new JButton(word);
                chip.setBorder(new EmptyBorder(2, 4, 2, 4));
                chip.setContentAreaFilled(false);
                chip.setForeground(UiUtils.PRIMARY);
                chip.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
                chip.setToolTipText("Search for \"" + word + "\"");
                chip.addActionListener(event -> query.setText(word));
                chips.add(chip);
            }
            field.add(UiUtils.row(chips.toArray(new java.awt.Component[0])), BorderLayout.CENTER);
            top.add(field, BorderLayout.CENTER);
        }
        count.setForeground(UiUtils.MUTED);
        source.setForeground(UiUtils.MUTED);
        JPanel status = new JPanel(new BorderLayout());
        status.add(count, BorderLayout.NORTH);
        status.add(source, BorderLayout.SOUTH);
        top.add(status, BorderLayout.SOUTH);

        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                                                          boolean selected, boolean focused) {
                super.getListCellRendererComponent(l, value, index, selected, focused);
                PatternCatalogue.Entry entry = (PatternCatalogue.Entry) value;
                String intent = entry.intent().isEmpty() ? "" : " — " + entry.intent();
                setText("<html><b>" + escape(entry.folder()) + "</b> <font color='#6a7178'>("
                        + kilobytes(entry.size()) + ")</font>" + escape(shorten(intent, 90)) + "</html>");
                return this;
            }
        });
        list.addListSelectionListener(event -> showDetail());

        detail.setForeground(new java.awt.Color(50, 56, 64));
        detail.setBorder(new EmptyBorder(6, 6, 6, 6));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, UiUtils.scroll(list), UiUtils.scroll(detail));
        split.setResizeWeight(0.62);
        split.setBorder(null);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(cancel);
        buttons.add(add);
        add.addActionListener(event -> addSelected());
        cancel.addActionListener(event -> dispose());

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));
        content.add(top, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(new Dimension(620, 520));
        setLocationRelativeTo(owner);

        query.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refresh(); }
            @Override public void removeUpdate(DocumentEvent e) { refresh(); }
            @Override public void changedUpdate(DocumentEvent e) { refresh(); }
        });
        refresh();
        showSource(null);
        loadLatest();
    }

    /** The bundled list is shown at once; the repository's current list replaces it when it arrives. */
    private void loadLatest() {
        // Since 0.9.29 the line keeps changing while GitHub answers (the bundled list works meanwhile).
        Working checking = Working.on(source, "Checking github.com/odpa/patterns-repository for the current patterns…",
                "Still checking GitHub; the list above already works…", "Still waiting for GitHub…");
        new SwingWorker<PatternCatalogue, Void>() {
            @Override
            protected PatternCatalogue doInBackground() throws Exception {
                return PatternCatalogue.latestForSession();
            }

            @Override
            protected void done() {
                checking.stop();
                try {
                    catalogue = get();
                    refresh();
                    showSource(null);
                } catch (Exception e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    showSource(cause.getMessage());
                }
            }
        }.execute();
    }

    private void showSource(String problem) {
        String version = "commit " + catalogue.commit().substring(0, 7)
                + (catalogue.date().isEmpty() ? "" : " of " + catalogue.date());
        source.setText(catalogue.isLive()
                ? "Current patterns of github.com/odpa/patterns-repository (" + version + ")."
                : problem == null ? "Copy bundled with the plugin (" + version + ")."
                : "GitHub could not be reached (" + problem + "): showing the copy bundled with the "
                  + "plugin (" + version + ").");
    }

    /** Opens the search; {@code onAdd} receives the downloaded patterns on the event thread. */
    static void open(JComponent parent, PatternCatalogue catalogue, Consumer<List<Picked>> onAdd) {
        open(parent, catalogue, new ArrayList<>(), onAdd);
    }

    /** @param words search terms offered one click each, e.g. the CQs' content words */
    static void open(JComponent parent, PatternCatalogue catalogue, List<String> words, Consumer<List<Picked>> onAdd) {
        PatternCatalogue known = PatternCatalogue.known();
        new PatternSearchDialog(SwingUtilities.getWindowAncestor(parent), known != null ? known : catalogue,
                words, onAdd).setVisible(true);
    }

    private void refresh() {
        results.clear();
        for (PatternCatalogue.Entry entry : catalogue.search(query.getText())) {
            results.addElement(entry);
        }
        count.setText(results.size() + " of " + catalogue.entries().size() + " patterns");
        if (!results.isEmpty()) list.setSelectedIndex(0);
        showDetail();
    }

    private void showDetail() {
        List<PatternCatalogue.Entry> chosen = list.getSelectedValuesList();
        add.setText(chosen.size() > 1 ? "Add " + chosen.size() + " patterns" : "Add selected");
        add.setEnabled(!chosen.isEmpty());
        if (chosen.isEmpty()) {
            detail.setText("");
            return;
        }
        PatternCatalogue.Entry entry = chosen.get(chosen.size() - 1);
        StringBuilder text = new StringBuilder(entry.folder());
        if (!entry.name().equalsIgnoreCase(entry.folder())) text.append(" (").append(entry.name()).append(')');
        text.append("\n\n").append(entry.intent().isEmpty() ? "No intent given." : entry.intent());
        if (!entry.domains().isEmpty()) text.append("\n\nDomains: ").append(entry.domains());
        if (!entry.questions().isEmpty()) text.append("\n\nCompetency questions: ").append(entry.questions());
        text.append("\n\nFile: ").append(entry.fileName()).append(", ").append(kilobytes(entry.size()));
        detail.setText(text.toString());
        detail.setCaretPosition(0);
    }

    private void addSelected() {
        List<PatternCatalogue.Entry> chosen = new ArrayList<>(list.getSelectedValuesList());
        if (chosen.isEmpty()) return;
        add.setEnabled(false);
        query.setEnabled(false);
        Working downloading = Working.start(count::setText, "Downloading " + chosen.size() + " pattern file"
                + (chosen.size() == 1 ? "" : "s") + " from GitHub…", "Still downloading…",
                "Still downloading; a slow network can take a while…");
        download(catalogue, chosen, (picked, failures) -> {
            downloading.stop();
            if (!picked.isEmpty()) onAdd.accept(picked);
            if (failures.isEmpty()) {
                dispose();
                return;
            }
            query.setEnabled(true);
            add.setEnabled(true);
            count.setText("Added " + picked.size() + "; not added: " + String.join("; ", failures));
            count.setForeground(UiUtils.WARN_FG);
        });
    }

    /**
     * Downloads the chosen patterns at {@code from}'s commit, off the event thread. Each is
     * checked against the git checksum and must read as OWL. {@code done} receives the
     * patterns and the failures on the event thread.
     */
    static void download(PatternCatalogue from, List<PatternCatalogue.Entry> chosen,
                         java.util.function.BiConsumer<List<Picked>, List<String>> done) {
        new SwingWorker<List<Picked>, Void>() {
            private final List<String> failures = new ArrayList<>();

            @Override
            protected List<Picked> doInBackground() {
                List<Picked> picked = new ArrayList<>();
                for (PatternCatalogue.Entry entry : chosen) {
                    try {
                        picked.add(new Picked(entry.folder(),
                                from.fetch(entry, PatternFiles::readable), from.sourceNote(entry)));
                    } catch (java.io.IOException e) {
                        failures.add(entry.folder() + ": " + e.getMessage());
                    }
                }
                return picked;
            }

            @Override
            protected void done() {
                List<Picked> picked;
                try {
                    picked = get();
                } catch (Exception e) {
                    picked = new ArrayList<>();
                    failures.add(String.valueOf(e.getMessage()));
                }
                done.accept(picked, failures);
            }
        }.execute();
    }

    static String kilobytes(long bytes) {
        return bytes < 1024 ? bytes + " B" : String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
    }

    private static String shorten(String text, int max) {
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

}
