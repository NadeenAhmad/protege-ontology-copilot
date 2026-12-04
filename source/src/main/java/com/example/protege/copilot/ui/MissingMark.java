package com.example.protege.copilot.ui;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import javax.swing.text.JTextComponent;
import java.awt.BasicStroke;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Since 0.9.33 (like a login form that marks a missing password in red): a red outline around what stops the
 * user going on (a field, a button, a box). It is drawn on a layer above the plugin, so the component keeps its own
 * look (a red border would flatten a Mac button). It goes when the user acts on the component (types, clicks) or when
 * the workspace sees the gap filled.
 */
final class MissingMark {
    /** Client property set while a component is marked (tests read it; it works without a window too). */
    static final String FLAG = "copilot.missing";
    private static final Map<JComponent, Outline> SHOWN = new WeakHashMap<>();

    private MissingMark() {
    }

    static boolean shown(JComponent component) {
        return component != null && Boolean.TRUE.equals(component.getClientProperty(FLAG));
    }

    static List<JComponent> shownNow() {
        return new ArrayList<>(SHOWN.keySet());
    }

    /** Outlines {@code target} in red until the user acts on it or {@link #clear} is called. */
    static void show(JComponent target) {
        if (target == null || shown(target)) return;
        target.putClientProperty(FLAG, Boolean.TRUE);
        Outline outline = new Outline(target);
        SHOWN.put(target, outline);
        outline.attach();
        if (target instanceof JTextComponent) {
            ((JTextComponent) target).getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { done(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { done(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
                private void done() {
                    ((JTextComponent) target).getDocument().removeDocumentListener(this);
                    clear(target);
                }
            });
        } else if (target instanceof AbstractButton) {
            ((AbstractButton) target).addActionListener(new java.awt.event.ActionListener() {
                @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                    ((AbstractButton) target).removeActionListener(this);
                    clear(target);
                }
            });
        } else if (target instanceof JComboBox) {
            ((JComboBox<?>) target).addActionListener(new java.awt.event.ActionListener() {
                @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                    ((JComboBox<?>) target).removeActionListener(this);
                    clear(target);
                }
            });
        }
    }

    static void clear(JComponent target) {
        if (target == null) return;
        target.putClientProperty(FLAG, null);
        Outline outline = SHOWN.remove(target);
        if (outline != null) outline.detach();
    }

    static void clearAll() {
        for (JComponent component : shownNow()) clear(component);
    }

    /** The red rounded rectangle, on the window's layered pane, following the component as it moves or scrolls. */
    private static final class Outline extends JComponent implements AncestorListener {
        private final JComponent target;
        private JLayeredPane layered;
        private final ComponentAdapter follow = new ComponentAdapter() {
            @Override public void componentMoved(ComponentEvent e) { place(); }
            @Override public void componentResized(ComponentEvent e) { place(); }
            @Override public void componentShown(ComponentEvent e) { place(); }
            @Override public void componentHidden(ComponentEvent e) { setVisible(false); }
        };

        Outline(JComponent target) {
            this.target = target;
            setOpaque(false);
        }

        void attach() {
            target.addAncestorListener(this);
            target.addComponentListener(follow);
            place();
        }

        void detach() {
            target.removeAncestorListener(this);
            target.removeComponentListener(follow);
            if (layered != null) {
                Rectangle was = getBounds();
                layered.remove(this);
                layered.repaint(was);
                layered = null;
            }
        }

        void place() {
            JRootPane root = SwingUtilities.getRootPane(target);
            if (root == null || !target.isShowing()) {
                setVisible(false);
                return;
            }
            if (layered != root.getLayeredPane()) {
                if (layered != null) layered.remove(this);
                layered = root.getLayeredPane();
                layered.add(this, JLayeredPane.PALETTE_LAYER);
            }
            Rectangle visible = target.getVisibleRect();
            if (visible.isEmpty()) {
                setVisible(false);
                return;
            }
            Rectangle at = SwingUtilities.convertRectangle(target, visible, layered);
            at.grow(3, 3);
            Rectangle was = getBounds();
            setBounds(at);
            setVisible(true);
            layered.repaint(was);
            repaint();
        }

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(UiUtils.STOP);
                g.setStroke(new BasicStroke(2f));
                g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 9, 9);
            } finally {
                g.dispose();
            }
        }

        @Override public void ancestorAdded(AncestorEvent event) { place(); }
        @Override public void ancestorRemoved(AncestorEvent event) { setVisible(false); }
        @Override public void ancestorMoved(AncestorEvent event) { place(); }
    }
}
