package com.example.protege.copilot.ui;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.util.function.Consumer;

/**
 * Since 0.9.29: nobody waits more than a few seconds looking at the same words. Like common chat assistants,
 * a slow action says "Working on your request…" at once, then the words change every few seconds and the seconds
 * count up, so it never looks stuck. On a label the Copilot mark's dots also light up one after another.
 *
 * <p>Start it on the event thread when the action starts and {@link #stop()} it when the answer arrives (or fails).</p>
 */
final class Working {
    /** A model is asked something. */
    static final String[] MODEL = {
        "Working on your request…",
        "The model is reading your request…",
        "The model is writing its answer…",
        "Still working; models can take a minute…",
        "Almost there…"
    };
    /** A short connection check (Test connection, Detect models). */
    static final String[] NETWORK = {
        "Contacting the model…",
        "Waiting for the reply…",
        "Still waiting; a slow network can take a while…"
    };
    /** Installing RDFLib. */
    static final String[] INSTALL = {
        "Installing RDFLib…",
        "Downloading RDFLib (needs internet)…",
        "Setting up the file check…",
        "Still installing; this can take a minute…"
    };
    /** Local work on the ontology (reasoner, loading, searching). */
    static final String[] CHECK = {
        "Checking…",
        "Still checking…",
        "Still checking; large ontologies take longer…"
    };

    /** New words every this many seconds. */
    static final int PHRASE_SECONDS = 3;
    /** Since 0.9.32: smooth frames, about 30 a second (was one step every 300 ms); the words change only when needed. */
    static final int FRAME_MS = 33;
    /** One breath of the pulse, and one sweep of the shimmer. */
    static final int BREATH_MS = 1400, SWEEP_MS = 1600;

    /**
     * Since 0.9.32 (like common chat assistants): a text area whose words shimmer while it waits: a soft light
     * sweeps across them. {@code phase} 0..1 is one sweep; -1 is still.
     */
    static final class ShimmerArea extends JTextArea {
        float phase = -1f;

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (phase < 0 || getWidth() <= 0) return;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                int width = getWidth();
                float band = Math.max(50f, width / 3f);
                float start = -band + phase * (width + band);
                g2.setPaint(new LinearGradientPaint(start, 0, start + band, 0, new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(255, 255, 255, 0), new Color(255, 255, 255, 175), new Color(255, 255, 255, 0)}));
                g2.fillRect(0, 0, width, getHeight());
            } finally {
                g2.dispose();
            }
        }
    }

    private final Consumer<String> text;
    private final Consumer<javax.swing.Icon> icon;
    /** Since 0.9.32: a reply's header mark that breathes, and the area whose words shimmer (both may be null). */
    private JLabel pulseMark;
    private javax.swing.Icon pulseRestore;
    private ShimmerArea shimmer;
    private String lastText;
    private final String[] phrases;
    private final long started = System.currentTimeMillis();
    private final Timer timer;
    private int frame;
    private boolean stopped;
    /** What stop() puts back (a button's own text). */
    private Runnable restore = () -> { };

    private Working(Consumer<String> text, Consumer<javax.swing.Icon> icon, String[] phrases) {
        this.text = text;
        this.icon = icon;
        this.phrases = phrases == null || phrases.length == 0 ? MODEL : phrases;
        this.timer = new Timer(FRAME_MS, event -> tick());
    }

    /** Changing words for any text: a status line, a hint, a text area. */
    static Working start(Consumer<String> text, String... phrases) {
        Working working = new Working(text, null, phrases);
        working.begin();
        return working;
    }

    /** On a label: the words and the mark with its dots lighting up. */
    static Working on(JLabel label, String... phrases) {
        Working working = new Working(label::setText, label::setIcon, phrases);
        working.begin();
        return working;
    }

    /** On a button (disabled while it works; its own text comes back at the end). */
    static Working on(AbstractButton button, String... phrases) {
        String idle = button.getText();
        boolean enabled = button.isEnabled();
        button.setEnabled(false);
        Working working = new Working(button::setText, null, phrases);
        working.restore = () -> {
            button.setText(idle);
            button.setEnabled(enabled);
        };
        working.begin();
        return working;
    }

    /** On a text area or field. */
    static Working on(JTextComponent area, String... phrases) {
        return start(area::setText, phrases);
    }

    /**
     * Since 0.9.32 (like common chat assistants): a chat reply while it waits. The words change, the seconds
     * count from 0, the words shimmer, and the mark in the reply's header breathes. stop() puts the mark back.
     */
    static Working onReply(JTextComponent area, JLabel mark, String... phrases) {
        Working working = new Working(area::setText, null, phrases);
        if (area instanceof ShimmerArea) working.shimmer = (ShimmerArea) area;
        if (mark != null) {
            working.pulseMark = mark;
            working.pulseRestore = mark.getIcon();
        }
        working.begin();
        return working;
    }

    private void begin() {
        tick();
        timer.start();
    }

    private void tick() {
        if (stopped) return;
        long elapsed = System.currentTimeMillis() - started;
        String now = textAt(phrases, elapsed / 1000);
        if (!now.equals(lastText)) {
            lastText = now;
            text.accept(now);
        }
        // The dots step about every 600 ms, as before.
        if (icon != null && frame++ % 18 == 0) icon.accept(CopilotMark.working(16, frame / 18));
        if (pulseMark != null) pulseMark.setIcon(CopilotMark.pulse(16, (elapsed % BREATH_MS) / (float) BREATH_MS));
        if (shimmer != null) {
            shimmer.phase = (elapsed % SWEEP_MS) / (float) SWEEP_MS;
            shimmer.repaint();
        }
    }

    /** Ends it; the caller then shows the answer (labels lose the mark). */
    void stop() {
        if (stopped) return;
        stopped = true;
        timer.stop();
        if (icon != null) icon.accept(null);
        if (pulseMark != null) pulseMark.setIcon(pulseRestore);
        if (shimmer != null) {
            shimmer.phase = -1f;
            shimmer.repaint();
        }
        restore.run();
    }

    boolean running() {
        return !stopped;
    }

    /**
     * The words after {@code seconds}: a new phrase every {@link #PHRASE_SECONDS} seconds; after the last one the last
     * two take turns, so it keeps changing. Since 0.9.32 the seconds show from the start: "… (0 s)", "… (12 s)".
     */
    static String textAt(String[] phrases, long seconds) {
        int step = (int) (seconds / PHRASE_SECONDS);
        String phrase;
        if (step < phrases.length) {
            phrase = phrases[step];
        } else if (phrases.length >= 2) {
            phrase = phrases[phrases.length - 2 + (step - phrases.length) % 2];
        } else {
            phrase = phrases[0];
        }
        return phrase + " (" + seconds + " s)";
    }
}
