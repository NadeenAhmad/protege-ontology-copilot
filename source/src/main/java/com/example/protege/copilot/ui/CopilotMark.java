package com.example.protege.copilot.ui;

import javax.swing.Icon;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Since 0.9.29: the Ontology Copilot mark (the logo without its words), drawn in code so it is sharp at every size and
 * on Retina screens. From 32 px it is the full mark with the small hierarchy sign in the middle; below that a simpler
 * one (speech bubble, the four dots and their lines, a plain centre), so nothing turns to mush. The geometry and
 * colours were measured from images/logo-icon.png (512 × 530).
 *
 * <p>Uses: the chat (before "Ontology Copilot" on each reply), the top bar, empty screens (faded) and the
 * "Working on your request…" indicator, where the dots light up one after another.</p>
 */
final class CopilotMark implements Icon {
    static final Color RING = new Color(0x022F68);
    static final Color TEAL = new Color(0x009D99);
    static final Color BLUE = new Color(0x004A9A);
    static final Color PURPLE = new Color(0x7252D9);
    static final Color DISC = new Color(0x014896);
    static final Color LINES = new Color(0x0A3570);

    /** Dot centres in the 512-unit design: top, right, bottom, left (clockwise, the order they light up). */
    private static final double[][] DOTS = {{258, 95}, {415, 262}, {258, 410}, {100, 258}};
    private static final Color[] DOT_COLORS = {TEAL, PURPLE, TEAL, BLUE};

    private final int size;
    private final float alpha;
    /** -1: all dots lit; 0..3: only that dot is bright (the "working" frames). */
    private final int lit;
    /** Since 0.9.32: -1, or 0..1 for a breathing pulse (it gently grows and fades, as in common chat assistants). */
    private final float pulse;

    private CopilotMark(int size, float alpha, int lit) {
        this(size, alpha, lit, -1f);
    }

    private CopilotMark(int size, float alpha, int lit, float pulse) {
        this.size = size;
        this.alpha = alpha;
        this.lit = lit;
        this.pulse = pulse;
    }

    /** Since 0.9.32: one frame of the breathing pulse; {@code phase} 0..1 is one breath. */
    static CopilotMark pulse(int size, float phase) {
        return new CopilotMark(size, 1f, -1, phase - (float) Math.floor(phase));
    }

    /** How far into the breath, 0 (small, faint) to 1 (full); -1 when not pulsing. */
    float breath() {
        return pulse < 0 ? -1f : (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * pulse));
    }

    /** The mark at {@code size} px. */
    static CopilotMark icon(int size) {
        return new CopilotMark(size, 1f, -1);
    }

    /** A faded mark for empty screens. */
    static CopilotMark faded(int size, float alpha) {
        return new CopilotMark(size, alpha, -1);
    }

    /** One "working" frame: dot {@code frame % 4} is bright, the others are dim. */
    static CopilotMark working(int size, int frame) {
        return new CopilotMark(size, 1f, Math.floorMod(frame, 4));
    }

    /** True when this size gets the simpler mark (below 32 px). */
    boolean simplified() {
        return size < 32;
    }

    @Override
    public int getIconWidth() {
        return size;
    }

    @Override
    public int getIconHeight() {
        // The design is 512 × 530 (the bubble's tail); keep the proportion.
        return (int) Math.round(size * 530.0 / 512.0);
    }

    @Override
    public void paintIcon(Component c, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            float shown = alpha;
            double scale = 1.0;
            if (pulse >= 0) {
                float b = breath();
                shown = alpha * (0.55f + 0.45f * b);
                scale = 0.86 + 0.14 * b;
            }
            if (shown < 1f) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, shown));
            g.translate(x, y);
            if (scale != 1.0) {
                double middle = size / 2.0;
                g.translate(middle, middle);
                g.scale(scale, scale);
                g.translate(-middle, -middle);
            }
            double u = size / 512.0;
            boolean small = simplified();
            // Strokes and dots keep a minimum size in pixels, so the small mark stays readable.
            float ring = (float) Math.max(22 * u, small ? 1.4 : 1.0);
            float lines = (float) Math.max(14 * u, small ? 0.9 : 0.8);
            double dotR = Math.max(42 * u, small ? Math.max(1.6, size * 0.11) : 0);
            double discR = small ? Math.max(70 * u, 1.5) : 85 * u;

            // Speech bubble: white inside, navy ring that runs into the tail at the bottom right (one outline, as in
            // the logo: the ring opens between -54° and -74° and the tail closes it).
            double cx = 256 * u;
            double cy = 255 * u;
            double r = 240 * u;
            GeneralPath bubble = new GeneralPath();
            bubble.append(new java.awt.geom.Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, -54, 340,
                    java.awt.geom.Arc2D.OPEN), false);
            bubble.lineTo(418 * u, 522 * u);
            bubble.closePath();
            g.setColor(Color.WHITE);
            g.fill(bubble);
            g.setColor(RING);
            g.setStroke(new BasicStroke(ring, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(bubble);

            // The four lines between the dots (a diamond), and a spoke from each dot to the centre.
            g.setColor(LINES);
            g.setStroke(new BasicStroke(lines, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < 4; i++) {
                double[] a = DOTS[i];
                double[] b = DOTS[(i + 1) % 4];
                g.draw(new Line2D.Double(a[0] * u, a[1] * u, b[0] * u, b[1] * u));
                g.draw(new Line2D.Double(a[0] * u, a[1] * u, 258 * u, 258 * u));
            }

            // Centre disc, with the hierarchy sign from 32 px.
            g.setColor(DISC);
            double dcx = 258 * u;
            double dcy = 258 * u;
            g.fill(new Ellipse2D.Double(dcx - discR, dcy - discR, 2 * discR, 2 * discR));
            if (!small) paintHierarchy(g, u);

            // The dots. In a "working" frame one is bright and slightly larger, the others are dim.
            for (int i = 0; i < 4; i++) {
                double[] d = DOTS[i];
                double rr = dotR;
                Color color = DOT_COLORS[i];
                if (lit >= 0) {
                    if (i == lit) {
                        rr = dotR * 1.18;
                    } else {
                        color = blend(color, Color.WHITE, 0.62);
                    }
                }
                g.setColor(color);
                g.fill(new Ellipse2D.Double(d[0] * u - rr, d[1] * u - rr, 2 * rr, 2 * rr));
            }
        } finally {
            g.dispose();
        }
    }

    /** The small white org chart in the centre: one box, a stem, a bar and three boxes. */
    private static void paintHierarchy(Graphics2D g, double u) {
        g.setColor(Color.WHITE);
        double arc = 6 * u;
        g.fill(new RoundRectangle2D.Double(236 * u, 196 * u, 44 * u, 30 * u, arc, arc));
        g.setStroke(new BasicStroke((float) Math.max(6 * u, 0.8), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        g.draw(new Line2D.Double(258 * u, 226 * u, 258 * u, 250 * u));
        g.draw(new Line2D.Double(214 * u, 250 * u, 302 * u, 250 * u));
        for (double bx : new double[]{214, 258, 302}) {
            g.draw(new Line2D.Double(bx * u, 250 * u, bx * u, 266 * u));
            g.fill(new RoundRectangle2D.Double((bx - 18) * u, 266 * u, 36 * u, 28 * u, arc, arc));
        }
    }

    private static Color blend(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
