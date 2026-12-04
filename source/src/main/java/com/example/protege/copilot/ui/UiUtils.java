package com.example.protege.copilot.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.border.EmptyBorder;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/** Small Swing helpers shared by the tabs. */
final class UiUtils {

    // ------------------------------------------------------------------ dialogs (since 0.9.27)
    //
    // The same calls as JOptionPane's static methods, but every window can be resized (JOptionPane's
    // cannot), and a long plain-text message is shown in a scrolling, wrapped box instead of one label
    // per line running off the screen. The plugin calls these instead of JOptionPane.show…Dialog.

    /** Messages longer than this (characters or lines) go into a scrolling box. */
    private static final int LONG_TEXT = 600;
    private static final int LONG_LINES = 14;

    static Object fit(Object message) {
        if (!(message instanceof String)) return message;
        String text = (String) message;
        if (text.length() <= LONG_TEXT && text.split("\n", -1).length <= LONG_LINES) return message;
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        area.setBorder(new EmptyBorder(6, 6, 6, 6));
        JScrollPane pane = new JScrollPane(area);
        pane.setPreferredSize(new Dimension(560, Math.min(420, 60 + 18 * text.split("\n", -1).length + text.length() / 6)));
        return pane;
    }

    /** Shows {@code pane} in a resizable window and waits for the answer. */
    private static Object run(Component parent, javax.swing.JOptionPane pane, String title) {
        javax.swing.JDialog dialog = prepare(parent, pane, title);
        pane.selectInitialValue();
        dialog.setVisible(true);
        dialog.dispose();
        return pane.getValue();
    }

    /**
     * The window for {@code pane}, sized for its text. Since 0.9.33 (info windows opened too small, and people rarely resize
     * them): wrapped text was measured before the window's width was known, so it got too
     * few lines (one line of three for "What is RDFLib?"). Now each wrapped text is measured at its real width and the
     * window opens big enough for all of it, up to 80 % of the screen height.
     */
    static javax.swing.JDialog prepare(Component parent, javax.swing.JOptionPane pane, String title) {
        pane.setComponentOrientation((parent == null ? javax.swing.JOptionPane.getRootFrame() : parent).getComponentOrientation());
        javax.swing.JDialog dialog = pane.createDialog(parent, title);
        dialog.setResizable(true);
        fitWrappedText(dialog);
        return dialog;
    }

    /** Measures every wrapped text area (outside a scroll box) at its laid-out width, then sizes the window again. */
    static void fitWrappedText(java.awt.Window window) {
        window.pack();
        if (!fitWrappedAreas(window)) return;
        window.pack();
        java.awt.Rectangle screen = window.getGraphicsConfiguration() == null ? null
                : window.getGraphicsConfiguration().getBounds();
        if (screen != null && window.getHeight() > screen.height * 0.8) {
            window.setSize(window.getWidth(), (int) (screen.height * 0.8));
        }
        window.setLocationRelativeTo(window.getOwner());
    }

    /** Gives each wrapped text area (laid out, outside a scroll box) the height its text needs at its width. */
    static boolean fitWrappedAreas(java.awt.Container root) {
        boolean changed = false;
        java.util.ArrayDeque<Component> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            Component c = todo.poll();
            if (c instanceof JTextArea && ((JTextArea) c).getLineWrap()
                    && javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, c) == null && c.getWidth() > 0) {
                JTextArea area = (JTextArea) c;
                area.setSize(area.getWidth(), Short.MAX_VALUE);
                Dimension wanted = area.getPreferredSize();
                area.setPreferredSize(new Dimension(area.getWidth(), wanted.height));
                // Layouts above it (the message window's boxes) keep the old size cached until invalidated.
                for (java.awt.Container parent = area.getParent(); parent != null; parent = parent.getParent()) {
                    parent.invalidate();
                }
                changed = true;
            }
            if (c instanceof java.awt.Container) todo.addAll(java.util.Arrays.asList(((java.awt.Container) c).getComponents()));
        }
        return changed;
    }

    /**
     * Since 0.9.33: an ⓘ in a heading only showed a tooltip on hover; clicking it did nothing. Now a
     * click opens its text in a window, as the small ⓘ icons do. The text is read at click time (it can change).
     */
    static void infoOnClick(JLabel heading, String windowTitle) {
        heading.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        heading.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                String text = plainText(heading.getToolTipText());
                if (text.isEmpty()) return;
                JTextArea body = hint(text);
                body.setColumns(40);
                body.setForeground(java.awt.Color.DARK_GRAY);
                showMessageDialog(heading, body, windowTitle, javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    /** A tooltip's HTML as plain text: line breaks kept, tags and entities gone. */
    static String plainText(String html) {
        if (html == null) return "";
        return html.replaceAll("(?i)<br\\s*/?>|</p>\\s*<p[^>]*>", "\n").replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&amp;", "&").replaceAll("[ \t]+", " ").trim();
    }

    private static int choice(Object value, Object[] options) {
        if (value == null) return javax.swing.JOptionPane.CLOSED_OPTION;
        if (options == null) return value instanceof Integer ? (Integer) value : javax.swing.JOptionPane.CLOSED_OPTION;
        for (int i = 0; i < options.length; i++) if (options[i].equals(value)) return i;
        return javax.swing.JOptionPane.CLOSED_OPTION;
    }

    static void showMessageDialog(Component parent, Object message) {
        showMessageDialog(parent, message, javax.swing.UIManager.getString("OptionPane.messageDialogTitle"),
                javax.swing.JOptionPane.INFORMATION_MESSAGE);
    }

    static void showMessageDialog(Component parent, Object message, String title, int messageType) {
        showMessageDialog(parent, message, title, messageType, null);
    }

    static void showMessageDialog(Component parent, Object message, String title, int messageType, javax.swing.Icon icon) {
        showOptionDialog(parent, message, title, javax.swing.JOptionPane.DEFAULT_OPTION, messageType, icon, null, null);
    }

    static int showConfirmDialog(Component parent, Object message) {
        return showConfirmDialog(parent, message, javax.swing.UIManager.getString("OptionPane.titleText"),
                javax.swing.JOptionPane.YES_NO_CANCEL_OPTION);
    }

    static int showConfirmDialog(Component parent, Object message, String title, int optionType) {
        return showConfirmDialog(parent, message, title, optionType, javax.swing.JOptionPane.QUESTION_MESSAGE);
    }

    static int showConfirmDialog(Component parent, Object message, String title, int optionType, int messageType) {
        return showConfirmDialog(parent, message, title, optionType, messageType, null);
    }

    static int showConfirmDialog(Component parent, Object message, String title, int optionType, int messageType,
                                 javax.swing.Icon icon) {
        return showOptionDialog(parent, message, title, optionType, messageType, icon, null, null);
    }

    static int showOptionDialog(Component parent, Object message, String title, int optionType, int messageType,
                                javax.swing.Icon icon, Object[] options, Object initialValue) {
        javax.swing.JOptionPane pane = new javax.swing.JOptionPane(fit(message), messageType, optionType, icon,
                options, initialValue);
        pane.setInitialValue(initialValue);
        return choice(run(parent, pane, title), options);
    }

    static String showInputDialog(Object message) {
        return showInputDialog(null, message);
    }

    static String showInputDialog(Component parent, Object message) {
        return showInputDialog(parent, message, javax.swing.UIManager.getString("OptionPane.inputDialogTitle"),
                javax.swing.JOptionPane.QUESTION_MESSAGE);
    }

    static String showInputDialog(Component parent, Object message, Object initialSelectionValue) {
        Object value = showInputDialog(parent, message, javax.swing.UIManager.getString("OptionPane.inputDialogTitle"),
                javax.swing.JOptionPane.QUESTION_MESSAGE, null, null, initialSelectionValue);
        return value == null ? null : value.toString();
    }

    static String showInputDialog(Component parent, Object message, String title, int messageType) {
        Object value = showInputDialog(parent, message, title, messageType, null, null, null);
        return value == null ? null : value.toString();
    }

    static Object showInputDialog(Component parent, Object message, String title, int messageType,
                                  javax.swing.Icon icon, Object[] selectionValues, Object initialSelectionValue) {
        javax.swing.JOptionPane pane = new javax.swing.JOptionPane(fit(message), messageType,
                javax.swing.JOptionPane.OK_CANCEL_OPTION, icon, null, null);
        pane.setWantsInput(true);
        pane.setSelectionValues(selectionValues);
        pane.setInitialSelectionValue(initialSelectionValue);
        run(parent, pane, title);
        Object value = pane.getInputValue();
        return value == javax.swing.JOptionPane.UNINITIALIZED_VALUE ? null : value;
    }

    // ------------------------------------------------------------------ live text (since 0.9.27)

    /**
     * Replaces a live progress text without losing the reader's place: it never jumps to the top.
     * When the reader was at the bottom (or, with {@code followByDefault}, had not scrolled into the
     * middle), it stays at the bottom so new lines show; otherwise it stays where they scrolled.
     */
    static void setTextKeepingPlace(JTextArea area, String text, boolean followByDefault) {
        String next = text == null ? "" : text;
        if (next.equals(area.getText())) return;
        JScrollPane pane = (JScrollPane) javax.swing.SwingUtilities.getAncestorOfClass(JScrollPane.class, area);
        javax.swing.text.Caret caret = area.getCaret();
        int policy = caret instanceof javax.swing.text.DefaultCaret
                ? ((javax.swing.text.DefaultCaret) caret).getUpdatePolicy() : -1;
        if (policy >= 0) ((javax.swing.text.DefaultCaret) caret).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        try {
            if (pane == null) {
                area.setText(next);
                return;
            }
            javax.swing.JScrollBar bar = pane.getVerticalScrollBar();
            int value = bar.getValue();
            boolean atBottom = value + bar.getVisibleAmount() >= bar.getMaximum() - 4;
            boolean follow = atBottom ? (followByDefault || value > 0) : followByDefault && value == 0;
            area.setText(next);
            javax.swing.SwingUtilities.invokeLater(() -> bar.setValue(follow ? bar.getMaximum() : value));
        } finally {
            if (policy >= 0) ((javax.swing.text.DefaultCaret) caret).setUpdatePolicy(policy);
        }
    }

    static final Color MUTED = new Color(96, 104, 112);
    static final Color HAIRLINE = new Color(198, 202, 208);
    static final Color WARN_BG = new Color(255, 248, 225);
    static final Color WARN_FG = new Color(120, 84, 0);

    private UiUtils() {
    }

    /** A bold section heading. */
    static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 1f));
        return label;
    }

    /** Small muted explanatory text that wraps. */
    static JTextArea hint(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFocusable(false);
        area.setForeground(MUTED);
        area.setFont(area.getFont().deriveFont(area.getFont().getSize2D() - 1f));
        area.setBorder(new EmptyBorder(2, 0, 6, 0));
        return area;
    }

    /** A read-only monospaced report area inside a scroll pane. */
    static JTextArea reportArea(int rows) {
        JTextArea area = new JTextArea(rows, 40);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(monospace(area.getFont()));
        area.setBorder(new EmptyBorder(8, 8, 8, 8));
        return area;
    }

    static Font monospace(Font fallback) {
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, fallback.getSize());
        return mono == null ? fallback : mono;
    }

    /** Scrolls down, never sideways: every view inside wraps or fits to the width. */
    static JScrollPane scroll(Component view) {
        JScrollPane pane = new JScrollPane(view,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pane.getVerticalScrollBar().setUnitIncrement(16);
        pane.setBorder(BorderFactory.createLineBorder(HAIRLINE));
        passWheelOn(pane);
        return pane;
    }

    /**
     * Since 0.9.27: a box that cannot scroll further in the wheel's direction hands the wheel to the
     * page around it. Swing's nearest scroll pane otherwise swallows it, so in a short window the page
     * could not be scrolled with the mouse over the run's progress or a text box.
     */
    static void passWheelOn(JScrollPane pane) {
        pane.addMouseWheelListener(event -> {
            javax.swing.JScrollBar bar = pane.getVerticalScrollBar();
            boolean up = event.getWheelRotation() < 0;
            boolean canScroll = bar.isVisible() && (up ? bar.getValue() > bar.getMinimum()
                    : bar.getValue() + bar.getVisibleAmount() < bar.getMaximum());
            if (canScroll) return;
            java.awt.Container outer = javax.swing.SwingUtilities.getAncestorOfClass(JScrollPane.class, pane);
            if (outer != null) {
                outer.dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(pane, event, outer));
            }
        });
    }

    /**
     * A scroll pane for forms: vertical only.
     *
     * Horizontal scrolling in a settings form is a bug, not a feature - it hides
     * the right-hand half of every field behind a scrollbar the user has to find.
     * Paired with {@link FormBuilder}'s width-tracking panel, the fields compress
     * to fit instead.
     */
    static JScrollPane formScroll(Component view) {
        JScrollPane pane = new JScrollPane(view,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pane.getVerticalScrollBar().setUnitIncrement(16);
        pane.setBorder(BorderFactory.createEmptyBorder());
        return pane;
    }

    /**
     * Sets a split pane's divider as a proportion, once the pane actually has a size.
     *
     * {@code setDividerLocation(double)} is a no-op before the component is laid
     * out, and the default placement comes from child preferred sizes - which in a
     * narrow Protege dock squeezes one side down to a sliver.
     */
    static void setInitialDivider(javax.swing.JSplitPane split, double proportion) {
        split.addComponentListener(new java.awt.event.ComponentAdapter() {
            private boolean applied;

            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                if (applied || split.getWidth() <= 0 || split.getHeight() <= 0) {
                    return;
                }
                applied = true;
                split.setDividerLocation(proportion);
                split.removeComponentListener(this);
            }
        });
    }

    /** Stops a split pane child collapsing to nothing when the view is small. */
    static void protectSplit(javax.swing.JSplitPane split, int minFirst, int minSecond) {
        if (split.getTopComponent() != null) {
            split.getTopComponent().setMinimumSize(new Dimension(60, minFirst));
        }
        if (split.getBottomComponent() != null) {
            split.getBottomComponent().setMinimumSize(new Dimension(60, minSecond));
        }
    }

    /** An editable multi-line field of the given height. */
    static JTextArea textArea(int rows) {
        JTextArea area = new JTextArea(rows, 30);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    /**
     * A left-aligned row of components that <em>wraps</em> when the view is narrow.
     *
     * Protege views are often docked in a column a few hundred pixels wide. A
     * BoxLayout row silently clips whatever does not fit - which is how the
     * "Remove" button disappeared from the Inputs tab - so this uses a wrapping
     * FlowLayout and reports a height that accounts for the wrapped rows.
     */
    static JPanel row(Component... components) {
        JPanel panel = new WrapPanel();
        panel.setOpaque(false);
        for (Component component : components) {
            panel.add(component);
        }
        return panel;
    }

    /** FlowLayout wraps, but does not report the taller height it needs. This does. */
    private static final class WrapPanel extends JPanel {
        private int laidOutWidth = -1;

        WrapPanel() {
            super(new FlowLayout(FlowLayout.LEFT, 6, 4));
        }

        /**
         * Since 0.9.29: the height depends on the width, which is known only after the first layout. The parents asked
         * for the height before that and got one row, so a wrapped button (Discard in a narrow chat bubble) was cut off.
         * When the width changes, the parents lay out again with the right height.
         */
        @Override
        public void doLayout() {
            super.doLayout();
            int width = getWidth();
            if (width != laidOutWidth) {
                laidOutWidth = width;
                javax.swing.SwingUtilities.invokeLater(this::revalidate);
            }
        }

        @Override
        public Dimension getPreferredSize() {
            int width = getWidth();
            if (width == 0) {
                return super.getPreferredSize();
            }
            FlowLayout layout = (FlowLayout) getLayout();
            int gap = layout.getHgap();
            int rowWidth = gap;
            int rowHeight = 0;
            int total = layout.getVgap();
            boolean any = false;
            for (Component child : getComponents()) {
                // Hidden buttons take no room (FlowLayout skips them too); counting them left empty rows (0.9.28).
                if (!child.isVisible()) continue;
                any = true;
                Dimension size = child.getPreferredSize();
                if (rowWidth + size.width + gap > width && rowWidth > gap) {
                    total += rowHeight + layout.getVgap();
                    rowWidth = gap;
                    rowHeight = 0;
                }
                rowWidth += size.width + gap;
                rowHeight = Math.max(rowHeight, size.height);
            }
            if (!any) return new Dimension(width, 0);
            total += rowHeight + layout.getVgap();
            return new Dimension(width, total);
        }
    }

    /** A banner used for warnings the user should not miss. */
    static JPanel banner(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFocusable(false);
        area.setBackground(WARN_BG);
        area.setForeground(WARN_FG);
        area.setBorder(new EmptyBorder(7, 9, 7, 9));
        JPanel wrapper = new JPanel(new java.awt.BorderLayout());
        wrapper.setBorder(BorderFactory.createLineBorder(new Color(233, 214, 160)));
        wrapper.add(area, java.awt.BorderLayout.CENTER);
        wrapper.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90));
        return wrapper;
    }

    /** Builds a two-column label/field form. */
    static final class FormBuilder {
        private final JPanel panel = new WidthTrackingPanel(new GridBagLayout());
        private int gridY;
        private boolean hasStretch;

        FormBuilder() {
            panel.setBorder(new EmptyBorder(4, 0, 4, 0));
        }

        /** Adds a labelled field. Tall fields get the vertical stretch. */
        FormBuilder add(String label, JComponent field, boolean stretchVertically) {
            GridBagConstraints labelConstraints = new GridBagConstraints();
            labelConstraints.gridx = 0;
            labelConstraints.gridy = gridY;
            labelConstraints.anchor = GridBagConstraints.NORTHWEST;
            labelConstraints.insets = new Insets(6, 0, 2, 10);
            JLabel labelComponent = new JLabel(label);
            // Since 0.9.33: a two-line label keeps its width in a narrow view; the fields shrink instead (the label
            // column was squeezed, and its second line, often "(optional)", was cut off).
            labelComponent.setMinimumSize(labelComponent.getPreferredSize());
            panel.add(labelComponent, labelConstraints);

            GridBagConstraints fieldConstraints = new GridBagConstraints();
            fieldConstraints.gridx = 1;
            fieldConstraints.gridy = gridY;
            fieldConstraints.weightx = 1d;
            fieldConstraints.weighty = stretchVertically ? 1d : 0d;
            hasStretch |= stretchVertically;
            fieldConstraints.fill = stretchVertically
                    ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
            fieldConstraints.insets = new Insets(6, 0, 2, 0);
            panel.add(field, fieldConstraints);

            gridY++;
            return this;
        }

        /** Adds a full-width component spanning both columns. */
        FormBuilder addWide(JComponent component) {
            GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = 0;
            constraints.gridy = gridY++;
            constraints.gridwidth = 2;
            constraints.weightx = 1d;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            constraints.insets = new Insets(4, 0, 4, 0);
            panel.add(component, constraints);
            return this;
        }

        /**
         * Without a stretching row, GridBagLayout centres the rows vertically in any
         * spare height, which shows up as a blank band above the first field. A filler
         * row then takes the spare height and keeps the form at the top.
         */
        JPanel build() {
            if (!hasStretch) {
                GridBagConstraints filler = new GridBagConstraints();
                filler.gridx = 0;
                filler.gridy = gridY++;
                filler.gridwidth = 2;
                filler.weighty = 1d;
                filler.fill = GridBagConstraints.VERTICAL;
                panel.add(javax.swing.Box.createVerticalGlue(), filler);
                hasStretch = true;
            }
            return panel;
        }
    }

    /**
     * Puts a whole screen in a vertical scroll pane that fills the view when there is
     * room and scrolls when there is not. Protégé often docks views short; without
     * this, a screen's fixed parts (buttons, headers) keep their height and squeeze
     * the form or list beside them down to an unusable sliver.
     *
     * @param minHeight the height below which the screen scrolls instead of shrinking
     */
    static JScrollPane pageScroll(JComponent body, int minHeight) {
        FillOrScrollPanel page = new FillOrScrollPanel(minHeight);
        page.add(body, java.awt.BorderLayout.CENTER);
        return formScroll(page);
    }

    /** Tracks the viewport width always, and its height only when that is tall enough. */
    static final class FillOrScrollPanel extends JPanel implements javax.swing.Scrollable {
        private int minHeight;
        /**
         * Since 0.9.30: what the page needs right now (it grows with wrapped hints and Ontogenia's suggestions). A
         * fixed height was not enough on a laptop: the input editor was squeezed to nothing instead of the page
         * scrolling (Ontogenia then got no CQs, as there was nowhere to type them).
         */
        private java.util.function.IntSupplier needed = () -> 0;

        FillOrScrollPanel(int minHeight) {
            super(new java.awt.BorderLayout());
            this.minHeight = minHeight;
        }

        /** A screen that gained a section (Ontogenia's suggested patterns) needs more room. */
        void setMinHeight(int minHeight) {
            if (minHeight == this.minHeight) return;
            this.minHeight = minHeight;
            revalidate();
        }

        void setNeeded(java.util.function.IntSupplier needed) {
            this.needed = needed == null ? () -> 0 : needed;
            revalidate();
        }

        /** The height below which the page scrolls: minHeight, or more when the content needs more. */
        int scrollHeight() {
            int extra;
            try {
                extra = needed.getAsInt();
            } catch (RuntimeException e) {
                extra = 0;
            }
            return Math.max(minHeight, extra);
        }

        /** Exactly that tall: below it the page scrolls, above it it stretches. */
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(super.getPreferredSize().width, scrollHeight());
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return orientation == javax.swing.SwingConstants.VERTICAL ? visible.height : visible.width;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof javax.swing.JViewport
                    && getParent().getHeight() >= scrollHeight();
        }
    }

    /**
     * A panel that tells its scroll pane "I am exactly as wide as you are".
     *
     * Without this a GridBagLayout reports its natural preferred width, the scroll
     * pane honours it, and everything past the viewport edge is simply clipped.
     */
    static final class WidthTrackingPanel extends JPanel implements javax.swing.Scrollable {

        WidthTrackingPanel(java.awt.LayoutManager layout) {
            super(layout);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return orientation == javax.swing.SwingConstants.VERTICAL
                    ? visible.height : visible.width;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    static final java.awt.Color PRIMARY = new java.awt.Color(37, 99, 235);
    static final java.awt.Color STOP = new java.awt.Color(185, 45, 45);

    /** Paints a button as the screen's main action: filled, bold, white text. */
    static void stylePrimary(javax.swing.JButton button, java.awt.Color fill) {
        // Since 0.9.25: a plain button UI paints the fill on every look-and-feel. Protégé uses JGoodies Plastic on
        // Windows and Linux, which ignored the fill, so these buttons showed white text on grey and looked disabled.
        if (!(button.getUI() instanceof PrimaryButtonUI)) {
            button.setUI(new PrimaryButtonUI());
        }
        button.putClientProperty(PRIMARY_FILL, fill);
        if (button.getClientProperty(PRIMARY_BASE_FONT) == null) {
            // Restyling (the Run button is restyled on every refresh) no longer grows the font each time.
            button.putClientProperty(PRIMARY_BASE_FONT, button.getFont());
            // The fill follows the enabled state, and the plain UI comes back after a look-and-feel change.
            button.addPropertyChangeListener("enabled", event -> paintPrimary(button));
            button.addPropertyChangeListener("UI", event -> {
                if (!(button.getUI() instanceof PrimaryButtonUI)) {
                    javax.swing.SwingUtilities.invokeLater(() -> {
                        if (!(button.getUI() instanceof PrimaryButtonUI)) button.setUI(new PrimaryButtonUI());
                        paintPrimary(button);
                    });
                }
            });
        }
        java.awt.Font base = (java.awt.Font) button.getClientProperty(PRIMARY_BASE_FONT);
        button.setContentAreaFilled(false);
        button.setOpaque(true);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(8, 18, 8, 18));
        button.setFont(base.deriveFont(java.awt.Font.BOLD, base.getSize2D() + 1f));
        button.setForeground(java.awt.Color.WHITE);
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        paintPrimary(button);
    }

    private static final String PRIMARY_FILL = "ontologyCopilot.primaryFill";
    private static final String PRIMARY_BASE_FONT = "ontologyCopilot.primaryBaseFont";
    static final java.awt.Color PRIMARY_DISABLED = new java.awt.Color(170, 170, 175);

    private static void paintPrimary(javax.swing.JButton button) {
        Object fill = button.getClientProperty(PRIMARY_FILL);
        button.setBackground(button.isEnabled() && fill instanceof java.awt.Color ? (java.awt.Color) fill : PRIMARY_DISABLED);
    }

    /** Fills the button with its background colour and draws its text, whatever the look-and-feel. */
    static final class PrimaryButtonUI extends javax.swing.plaf.basic.BasicButtonUI {
        @Override
        protected void paintText(java.awt.Graphics g, javax.swing.AbstractButton b, java.awt.Rectangle textRect, String text) {
            // White text also when disabled: BasicButtonUI's etched grey would vanish on the grey fill.
            java.awt.FontMetrics fm = b.getFontMetrics(b.getFont());
            g.setColor(b.getForeground());
            javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(b, (java.awt.Graphics2D) g, text,
                    b.getDisplayedMnemonicIndex(), textRect.x + getTextShiftOffset(), textRect.y + fm.getAscent() + getTextShiftOffset());
        }
    }

    /**
     * A small "ⓘ" that shows its text on hover and in a dialog on click: explanations
     * people can open when they want them, instead of paragraphs that take the space.
     */
    static JLabel infoIcon(String title, String text) {
        JLabel icon = new JLabel("ⓘ");
        icon.setForeground(PRIMARY);
        icon.setFont(icon.getFont().deriveFont(icon.getFont().getSize2D() + 2f));
        icon.setBorder(new EmptyBorder(0, 6, 0, 0));
        icon.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        icon.setToolTipText("<html><p style='width:300px'>" + text + "</p></html>");
        icon.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                JTextArea body = hint(text);
                body.setColumns(40);
                body.setForeground(java.awt.Color.DARK_GRAY);
                showMessageDialog(icon, body, title, javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        });
        return icon;
    }
}
