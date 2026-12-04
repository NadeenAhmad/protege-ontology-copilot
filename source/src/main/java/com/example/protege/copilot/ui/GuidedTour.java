package com.example.protege.copilot.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JLayer;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JViewport;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.LayerUI;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * v0.9.16: a short guided tour ("coach marks") of the Copilot view.
 *
 * <p>A {@link JLayer} wraps the view's content, so the tour covers the Copilot view only, not
 * Protégé's frame. While it runs, the layer paints a translucent veil with one rounded hole (the
 * spotlight) over the step's target, and a callout on the layer's glass pane explains it. The
 * visible glass pane takes every mouse event, and the layer swallows keys outside the callout, so
 * nothing underneath can be clicked or typed into. Esc skips.</p>
 *
 * <p>A step whose target is missing, hidden or zero-sized gets a centred callout and no spotlight.
 * Nothing here throws into the caller.</p>
 */
final class GuidedTour {

    static final int PADDING = 6;
    static final int GAP = 8;
    static final int MARGIN = 8;
    static final int ARC = 14;
    static final int CALLOUT_WIDTH = 340;
    static final Color VEIL = new Color(0, 0, 0, 140);
    private static final Color INK = new Color(28, 32, 38);

    /** Where "the tour was seen" is kept. Tests pass their own; nothing else is stored. */
    interface SeenStore {
        boolean seen();

        void markSeen();

        /** Preferences node "ontology-copilot", key "tourSeen", like the Python path in Verification. */
        static SeenStore preferences() {
            return new SeenStore() {
                @Override
                public boolean seen() {
                    try {
                        return java.util.prefs.Preferences.userRoot().node("ontology-copilot")
                                .getBoolean("tourSeen", false);
                    } catch (RuntimeException | Error e) {
                        return false;
                    }
                }

                @Override
                public void markSeen() {
                    try {
                        java.util.prefs.Preferences node =
                                java.util.prefs.Preferences.userRoot().node("ontology-copilot");
                        node.putBoolean("tourSeen", true);
                        node.flush();
                    } catch (Exception | Error ignored) {
                        // Not stored: the tour shows again next time, which is harmless.
                    }
                }
            };
        }

        static SeenStore memory(boolean initiallySeen) {
            boolean[] seen = {initiallySeen};
            return new SeenStore() {
                @Override public boolean seen() { return seen[0]; }
                @Override public void markSeen() { seen[0] = true; }
            };
        }
    }

    /** The area a step spotlights, in the layer's coordinates, or null for none. */
    interface Target {
        Rectangle bounds(JComponent layer);

        /** Scrolls the target into view before it is measured. */
        default void reveal() {
        }
    }

    static final class Step {
        final String title;
        final String text;
        final Runnable prepare;
        final Target target;
        /** Since 0.9.24: an optional image above the title (the logo on the welcome card). */
        final javax.swing.Icon image;

        Step(String title, String text, Runnable prepare, Target target) {
            this(title, text, prepare, target, null);
        }

        Step(String title, String text, Runnable prepare, Target target, javax.swing.Icon image) {
            this.title = title;
            this.text = text;
            this.prepare = prepare;
            this.target = target;
            this.image = image;
        }
    }

    /** Since 0.9.24: where the tour reports start, finish and skip (the activity log). */
    interface Log {
        void event(String name, Object... fields);
    }

    /** The Ontology Copilot logo, sharp on high-resolution screens; null if the image is missing. */
    static javax.swing.Icon logo() {
        try {
            java.net.URL one = GuidedTour.class.getResource("/images/ontology-copilot-logo.png");
            java.net.URL two = GuidedTour.class.getResource("/images/ontology-copilot-logo@2x.png");
            if (one == null) return null;
            java.awt.Image base = new javax.swing.ImageIcon(one).getImage();
            if (two == null) return new javax.swing.ImageIcon(base);
            java.awt.Image sharp = new javax.swing.ImageIcon(two).getImage();
            return new javax.swing.ImageIcon(new java.awt.image.BaseMultiResolutionImage(base, sharp));
        } catch (Exception | Error e) {
            return null;
        }
    }

    private final JLayer<JComponent> layer;
    private final JPanel glass = new JPanel(null) {
        @Override
        public boolean contains(int x, int y) {
            return active && super.contains(x, y);
        }
    };
    private final Callout callout = new Callout();
    private List<Step> steps = Collections.emptyList();
    private SeenStore store = SeenStore.preferences();
    private Runnable onStart = () -> { };
    private Runnable onEnd = () -> { };
    /** Since 0.9.30: the last card's button can say what comes next ("Set up my model ›") and do it. */
    private java.util.function.Supplier<String> finishLabel = () -> "Finish";
    private Runnable afterFinish = () -> { };
    private Log log = (name, fields) -> { };
    /** Since 0.9.32: a tour that continues in another one (Settings) counts on: "12 of 14". */
    private int countFrom = 0;
    private int countTotal = 0;
    private boolean active;
    private int index = -1;
    private Rectangle spotlight;
    /** Scroll positions when the tour started: steps scroll their target into view, the end scrolls back. */
    private final Map<JViewport, Point> scrollBefore = new IdentityHashMap<>();

    GuidedTour(JComponent view) {
        layer = new JLayer<>(view, new Veil());
        glass.setOpaque(false);
        MouseAdapter swallow = new MouseAdapter() { };
        glass.addMouseListener(swallow);
        glass.addMouseMotionListener(swallow);
        glass.addMouseWheelListener(swallow);
        glass.add(callout);
        layer.setGlassPane(glass);
        // After setGlassPane, which copies the old glass pane's visibility.
        glass.setVisible(false);
        layer.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                refresh();
            }
        });
    }

    JComponent layer() {
        return layer;
    }

    void setSteps(List<Step> steps) {
        this.steps = steps == null ? Collections.emptyList() : new ArrayList<>(steps);
    }

    List<Step> steps() {
        return Collections.unmodifiableList(steps);
    }

    void setStore(SeenStore store) {
        this.store = store == null ? SeenStore.memory(true) : store;
    }

    /** Called before the first step (remember where the user is) and after the last (put them back). */
    void setHooks(Runnable onStart, Runnable onEnd) {
        this.onStart = onStart == null ? () -> { } : onStart;
        this.onEnd = onEnd == null ? () -> { } : onEnd;
    }

    /**
     * The last card's button text (asked each time that card shows) and what Finish does after the tour ends; Skip
     * and Esc never do it.
     */
    void setFinish(java.util.function.Supplier<String> label, Runnable after) {
        this.finishLabel = label == null ? () -> "Finish" : label;
        this.afterFinish = after == null ? () -> { } : after;
    }

    /**
     * Since 0.9.32: the counter starts after {@code before} cards of an earlier tour and counts to {@code total}
     * (0: this tour's own length). The last card hides Skip only when it is the last of all.
     */
    void setCounting(int before, int total) {
        this.countFrom = Math.max(0, before);
        this.countTotal = Math.max(0, total);
    }

    void setLog(Log log) {
        this.log = log == null ? (name, fields) -> { } : log;
    }

    boolean isActive() {
        return active;
    }

    int stepIndex() {
        return index;
    }

    Rectangle spotlight() {
        return spotlight == null ? null : new Rectangle(spotlight);
    }

    Rectangle calloutBounds() {
        return callout.getBounds();
    }

    /** The first time the view is shown. */
    void startIfUnseen() {
        if (!active && !steps.isEmpty() && !store.seen()) {
            start(true);
        }
    }

    void start() {
        start(false);
    }

    private void start(boolean automatic) {
        if (steps.isEmpty()) {
            return;
        }
        if (!active) {
            safely(() -> log.event("tour_start", "automatic", automatic, "steps", steps.size()));
            scrollBefore.clear();
            rememberScroll(layer.getView());
            safely(onStart);
            active = true;
            glass.setVisible(true);
            layer.setLayerEventMask(AWTEvent.KEY_EVENT_MASK);
        }
        show(0);
        callout.next.requestFocusInWindow();
    }

    void next() {
        if (!active) return;
        if (index >= steps.size() - 1) {
            safely(() -> log.event("tour_finish", "steps", steps.size()));
            end();
            safely(afterFinish);
        } else {
            show(index + 1);
        }
    }

    void back() {
        if (active && index > 0) {
            show(index - 1);
        }
    }

    /** Skip (the button or Esc): logged with the step it was on, then ended like Finish. */
    void skip() {
        if (!active) {
            return;
        }
        final int at = index + 1;
        safely(() -> log.event("tour_skip", "at_step", at, "of", steps.size()));
        end();
    }

    /** Skip and Finish both mean "seen". */
    void end() {
        if (!active) {
            return;
        }
        store.markSeen();
        stop();
        safely(onEnd);
        restoreScroll();
    }

    /** The view is closing: stop without changing anything. */
    void stop() {
        active = false;
        index = -1;
        spotlight = null;
        glass.setVisible(false);
        layer.setLayerEventMask(0);
        layer.repaint();
    }

    void show(int at) {
        if (!active || at < 0 || at >= steps.size()) {
            return;
        }
        index = at;
        Step step = steps.get(at);
        safely(step.prepare);
        settle();
        if (step.target != null) {
            safely(step.target::reveal);
            settle();
        }
        callout.show(step, at, steps.size());
        refresh();
        // Some layouts (split dividers, scroll panes) finish on the next turn of the event queue.
        SwingUtilities.invokeLater(this::refresh);
    }

    /** Recomputes the spotlight and the callout's place: after each step and on every resize. */
    void refresh() {
        if (!active || index < 0 || index >= steps.size()) {
            return;
        }
        Dimension size = layer.getSize();
        spotlight = spotlightFor(steps.get(index).target, layer);
        int width = Math.max(1, Math.min(CALLOUT_WIDTH, size.width - 2 * MARGIN));
        Rectangle at = place(size, spotlight, callout.sizeFor(width));
        callout.setBounds(at);
        callout.doLayout();
        callout.validate();
        layer.repaint();
    }

    /** Package-private for tests: what the layer does with a key while the tour runs. */
    boolean handleKey(KeyEvent event) {
        if (!active) {
            return false;
        }
        if (event.getID() == KeyEvent.KEY_PRESSED && event.getKeyCode() == KeyEvent.VK_ESCAPE) {
            event.consume();
            skip();
            return true;
        }
        Component source = event.getComponent();
        if (source == null || !SwingUtilities.isDescendingFrom(source, callout)) {
            event.consume();
            return true;
        }
        return false;
    }

    /** Package-private for tests: the callout's buttons. */
    JButton nextButton() { return callout.next; }
    JButton backButton() { return callout.back; }
    JButton skipButton() { return callout.skip; }
    String counterText() { return callout.counter.getText(); }

    // ------------------------------------------------------------------ geometry

    /**
     * Where the callout goes: fully inside the view, next to the target if there is room (below,
     * then right, left, above), else centred. Never overlaps the target unless it has to be centred.
     */
    static Rectangle place(Dimension view, Rectangle target, Dimension callout) {
        int vw = Math.max(0, view.width);
        int vh = Math.max(0, view.height);
        int mx = vw >= 2 * MARGIN + 40 ? MARGIN : 0;
        int my = vh >= 2 * MARGIN + 40 ? MARGIN : 0;
        int w = Math.max(0, Math.min(callout.width, vw - 2 * mx));
        int h = Math.max(0, Math.min(callout.height, vh - 2 * my));
        int minX = mx;
        int maxX = vw - mx - w;
        int minY = my;
        int maxY = vh - my - h;
        if (target != null && !target.isEmpty()) {
            int alignedX = clamp(target.x + target.width / 2 - w / 2, minX, maxX);
            int alignedY = clamp(target.y + target.height / 2 - h / 2, minY, maxY);
            int below = target.y + target.height + GAP;
            if (below <= maxY) return new Rectangle(alignedX, below, w, h);
            int right = target.x + target.width + GAP;
            if (right <= maxX) return new Rectangle(right, alignedY, w, h);
            int left = target.x - GAP - w;
            if (left >= minX) return new Rectangle(left, alignedY, w, h);
            int above = target.y - GAP - h;
            if (above >= minY) return new Rectangle(alignedX, above, w, h);
        }
        return new Rectangle(clamp((vw - w) / 2, minX, maxX), clamp((vh - h) / 2, minY, maxY), w, h);
    }

    private static int clamp(int value, int min, int max) {
        return max < min ? min : Math.max(min, Math.min(max, value));
    }

    /** The veil: the whole area minus the rounded spotlight and the callout. */
    static void paintVeil(Graphics2D g, Rectangle area, Rectangle spotlight, Rectangle callout) {
        Area veil = new Area(area);
        if (spotlight != null && !spotlight.isEmpty()) {
            veil.subtract(new Area(new RoundRectangle2D.Double(spotlight.x, spotlight.y,
                    spotlight.width, spotlight.height, ARC, ARC)));
        }
        if (callout != null && !callout.isEmpty()) {
            veil.subtract(new Area(new RoundRectangle2D.Double(callout.x, callout.y,
                    callout.width, callout.height, ARC, ARC)));
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(VEIL);
        g.fill(veil);
    }

    /** The padded spotlight for a target, or null when it is missing, hidden or has no size. */
    static Rectangle spotlightFor(Target target, JComponent layer) {
        if (target == null) {
            return null;
        }
        Rectangle r;
        try {
            r = target.bounds(layer);
        } catch (RuntimeException e) {
            return null;
        }
        if (r == null || r.isEmpty()) {
            return null;
        }
        Rectangle padded = new Rectangle(r.x - PADDING, r.y - PADDING,
                r.width + 2 * PADDING, r.height + 2 * PADDING);
        Rectangle clipped = padded.intersection(new Rectangle(0, 0, layer.getWidth(), layer.getHeight()));
        return clipped.isEmpty() ? null : clipped;
    }

    /** A target made of one or more components: the union of the parts that are on screen. */
    @SafeVarargs
    static Target components(Supplier<? extends Component>... parts) {
        return new Target() {
            @Override
            public Rectangle bounds(JComponent layer) {
                Rectangle union = null;
                for (Supplier<? extends Component> part : parts) {
                    Rectangle r = visibleBounds(enclosing(part.get()), layer);
                    if (r != null) union = union == null ? r : union.union(r);
                }
                return union;
            }

            @Override
            public void reveal() {
                for (Supplier<? extends Component> part : parts) {
                    Component c = enclosing(part.get());
                    if (c instanceof JComponent && c.getWidth() > 0) {
                        ((JComponent) c).scrollRectToVisible(new Rectangle(0, 0, c.getWidth(), c.getHeight()));
                    }
                }
            }
        };
    }

    /** The first of these targets that is on screen, e.g. Apply, or its tab while there is no proposal. */
    static Target firstOf(Target... targets) {
        return new Target() {
            @Override
            public Rectangle bounds(JComponent layer) {
                for (Target target : targets) {
                    Rectangle r = target.bounds(layer);
                    if (r != null && !r.isEmpty()) return r;
                }
                return null;
            }

            @Override
            public void reveal() {
                for (Target target : targets) target.reveal();
            }
        };
    }

    /** A target that is one tab's header, or null while that tab does not exist. */
    static Target tab(Supplier<JTabbedPane> tabs, String title) {
        return layer -> {
            JTabbedPane pane = tabs.get();
            if (pane == null) return null;
            int i = pane.indexOfTab(title);
            // Since 0.9.28 a tab's title may carry a count ("Checks · 2").
            for (int t = 0; i < 0 && t < pane.getTabCount(); t++) {
                if (pane.getTitleAt(t).startsWith(title + " · ")) i = t;
            }
            if (i < 0 || visibleBounds(pane, layer) == null) return null;
            Rectangle header = pane.getBoundsAt(i);
            return header == null ? null : SwingUtilities.convertRectangle(pane, header, layer);
        };
    }

    /** A text area's scroll pane rather than the text inside it. */
    private static Component enclosing(Component c) {
        if (c != null && c.getParent() instanceof JViewport
                && c.getParent().getParent() instanceof JScrollPane) {
            return c.getParent().getParent();
        }
        return c;
    }

    /** The on-screen part of a component inside the layer, or null if hidden, clipped away or zero-sized. */
    static Rectangle visibleBounds(Component c, JComponent layer) {
        if (c == null || c.getWidth() <= 0 || c.getHeight() <= 0
                || !SwingUtilities.isDescendingFrom(c, layer)) {
            return null;
        }
        for (Component k = c; k != null && k != layer; k = k.getParent()) {
            if (!k.isVisible()) return null;
        }
        Rectangle r = c instanceof JComponent ? ((JComponent) c).getVisibleRect()
                : new Rectangle(0, 0, c.getWidth(), c.getHeight());
        if (r.isEmpty()) return null;
        Rectangle inLayer = SwingUtilities.convertRectangle(c, r, layer);
        Rectangle clipped = inLayer.intersection(new Rectangle(0, 0, layer.getWidth(), layer.getHeight()));
        return clipped.isEmpty() ? null : clipped;
    }

    // ------------------------------------------------------------------ internals

    private void rememberScroll(Component c) {
        if (c instanceof JViewport) {
            scrollBefore.put((JViewport) c, ((JViewport) c).getViewPosition());
        }
        if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                rememberScroll(child);
            }
        }
    }

    private void restoreScroll() {
        for (Map.Entry<JViewport, Point> entry : scrollBefore.entrySet()) {
            JViewport viewport = entry.getKey();
            if (viewport.getView() == null) continue;
            Dimension view = viewport.getViewSize();
            Dimension extent = viewport.getExtentSize();
            Point p = new Point(clamp(entry.getValue().x, 0, view.width - extent.width),
                    clamp(entry.getValue().y, 0, view.height - extent.height));
            if (!p.equals(viewport.getViewPosition())) {
                viewport.setViewPosition(p);
            }
        }
        scrollBefore.clear();
    }

    /** Lays out what a step's prepare action changed, so the target is measured where it now is. */
    private void settle() {
        try {
            RepaintManager.currentManager(layer).validateInvalidComponents();
            // A second pass: rows that wrap (UiUtils.row) take their height from the width the
            // first pass gave them, e.g. Approve method after the sidebar opens.
            invalidateTree(layer.getView());
            layer.validate();
        } catch (RuntimeException ignored) {
            // Measured on the next refresh instead.
        }
    }

    private static void invalidateTree(Component c) {
        c.invalidate();
        if (c instanceof java.awt.Container) {
            for (Component child : ((java.awt.Container) c).getComponents()) {
                invalidateTree(child);
            }
        }
    }

    private static void safely(Runnable action) {
        if (action == null) return;
        try {
            action.run();
        } catch (RuntimeException ignored) {
            // A step that cannot prepare still shows its callout.
        }
    }

    /** Paints the view, then the veil around the spotlight; blocks keys outside the callout. */
    private final class Veil extends LayerUI<JComponent> {
        @Override
        public void paint(Graphics g, JComponent c) {
            super.paint(g, c);
            if (!active) return;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                paintVeil(g2, new Rectangle(0, 0, c.getWidth(), c.getHeight()), spotlight,
                        callout.isVisible() ? callout.getBounds() : null);
            } finally {
                g2.dispose();
            }
        }

        @Override
        protected void processKeyEvent(KeyEvent event, JLayer<? extends JComponent> l) {
            handleKey(event);
        }
    }

    /** Title, text, "3 of 10", Skip, Back, Next / Finish, on a rounded white card. */
    private final class Callout extends JPanel {
        final JLabel logo = new JLabel();
        final JLabel title = new JLabel();
        final JPanel header = new JPanel(new BorderLayout(0, 8));
        final JTextArea text = new JTextArea();
        final JLabel counter = new JLabel();
        final JButton skip = new JButton("Skip");
        final JButton back = new JButton("◂ Back");
        final JButton next = new JButton("Next ▸");

        Callout() {
            super(new BorderLayout(0, 6));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 10, 14));
            setFocusCycleRoot(true);
            Font base = UIManager.getFont("Label.font");
            if (base == null) base = title.getFont();
            title.setFont(base.deriveFont(Font.BOLD, base.getSize2D() + 1f));
            title.setForeground(INK);
            text.setFont(base);
            text.setForeground(INK);
            text.setEditable(false);
            text.setFocusable(false);
            text.setOpaque(false);
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
            text.setBorder(BorderFactory.createEmptyBorder());
            counter.setForeground(UiUtils.MUTED);
            counter.setFont(base.deriveFont(base.getSize2D() - 1f));
            skip.setToolTipText("End the quickstart (Esc). Start it again with the Tutorial button.");
            skip.addActionListener(event -> skip());
            back.addActionListener(event -> back());
            next.addActionListener(event -> next());

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            buttons.setOpaque(false);
            buttons.add(skip);
            buttons.add(back);
            buttons.add(next);
            JPanel footer = new JPanel(new BorderLayout(8, 0));
            footer.setOpaque(false);
            footer.add(counter, BorderLayout.WEST);
            footer.add(buttons, BorderLayout.EAST);
            header.setOpaque(false);
            logo.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
            logo.setVisible(false);
            header.add(logo, BorderLayout.NORTH);
            header.add(title, BorderLayout.CENTER);
            add(header, BorderLayout.NORTH);
            add(text, BorderLayout.CENTER);
            add(footer, BorderLayout.SOUTH);
        }

        void show(Step step, int at, int count) {
            logo.setIcon(step.image);
            logo.setVisible(step.image != null);
            title.setText(step.title);
            text.setText(step.text);
            int total = countTotal > 0 ? countTotal : countFrom + count;
            counter.setText((countFrom + at + 1) + " of " + total);
            back.setEnabled(at > 0);
            boolean last = at == count - 1;
            String finish = "Finish";
            if (last) {
                try {
                    String label = finishLabel.get();
                    if (label != null && !label.trim().isEmpty()) finish = label;
                } catch (RuntimeException ignored) {
                    // "Finish" it is.
                }
            }
            next.setText(last ? finish : "Next ▸");
            // Since 0.9.30: on the last card Skip would do what its own button does; without it "Set up my model ›"
            // has room (the counter ran into Skip).
            skip.setVisible(!last || countFrom + count < total);
            UiUtils.stylePrimary(next, UiUtils.PRIMARY);
            next.setBorder(new EmptyBorder(5, 12, 5, 12));
            next.setFont(skip.getFont().deriveFont(Font.BOLD));
        }

        /** The height the text needs when wrapped at this width. */
        Dimension sizeFor(int width) {
            java.awt.Insets in = getInsets();
            int inner = Math.max(1, width - in.left - in.right);
            text.setSize(inner, Short.MAX_VALUE);
            int height = in.top + in.bottom + header.getPreferredSize().height + 6
                    + text.getPreferredSize().height + 6
                    + ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.SOUTH).getPreferredSize().height;
            return new Dimension(width, height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
                g2.setColor(UiUtils.HAIRLINE);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
            } finally {
                g2.dispose();
            }
        }
    }
}
