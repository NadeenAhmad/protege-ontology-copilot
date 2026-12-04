package com.example.protege.copilot.ui;

import com.example.protege.copilot.verification.RdflibInstaller;
import com.example.protege.copilot.verification.RdflibSyntaxValidator;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;

/**
 * Since 0.9.27: the file check's state ("RDFLib") in one line, with an Install button when it is missing.
 * Used in the Run NeOn-GPT window, in Settings and (as a button) in the Verification tab. Installing never
 * blocks anything: if it fails, the line says so and that the check is skipped.
 */
final class RdflibSetup extends JPanel {
    private final CopilotContext context;
    private final String missing;
    private final String skipped;
    private final JTextArea line = UiUtils.hint("");
    private final JButton install = new JButton("Install RDFLib");
    private Runnable onInstalled = () -> { };

    /**
     * @param missing what the line says while RDFLib is missing, e.g. "… so NeOn-GPT will run without it."
     * @param skipped what it adds after a failed install, e.g. "NeOn-GPT will run without this check."
     */
    RdflibSetup(CopilotContext context, String missing, String skipped) {
        super(new BorderLayout(10, 0));
        this.context = context;
        this.missing = missing;
        this.skipped = skipped;
        setOpaque(false);
        setBorder(new EmptyBorder(4, 0, 4, 0));
        line.setColumns(36);
        install.setToolTipText("Installs RDFLib for the plugin in " + RdflibInstaller.environment()
                + " (needs internet). Nothing else on your computer changes.");
        install.addActionListener(event -> startInstall());
        JPanel button = new JPanel(new BorderLayout());
        button.setOpaque(false);
        button.add(install, BorderLayout.NORTH);
        add(line, BorderLayout.CENTER);
        add(button, BorderLayout.EAST);
    }

    void setOnInstalled(Runnable action) {
        onInstalled = action == null ? () -> { } : action;
    }

    /** Since 0.9.32 (user's wording): the line when RDFLib is installed. */
    static final String READY = "✓ The file check runs on this computer.";

    /** True when RDFLib is missing (the caller decides whether to show this line then). */
    boolean refresh() {
        boolean ok = RdflibSyntaxValidator.isAvailable();
        show(ok ? READY : "⚠ " + missing, !ok, "Install RDFLib");
        return !ok;
    }

    private void show(String text, boolean button, String buttonText) {
        line.setText(text);
        line.setForeground(text.startsWith("✓") ? new java.awt.Color(35, 110, 55)
                : text.startsWith("⚠") || text.startsWith("Couldn't") ? UiUtils.WARN_FG : UiUtils.MUTED);
        install.setVisible(button);
        install.setText(buttonText);
        install.setEnabled(true);
        revalidate();
        repaint();
    }

    private Working installing;

    private void startInstall() {
        install.setEnabled(false);
        install.setText("Installing…");
        line.setForeground(UiUtils.MUTED);
        // Since 0.9.29 the line keeps changing while pip works (one fixed sentence for minutes looked stuck).
        installing = Working.start(line::setText, Working.INSTALL);
        context.log("rdflib_install", "started", true);
        new SwingWorker<RdflibInstaller.Outcome, Void>() {
            @Override
            protected RdflibInstaller.Outcome doInBackground() {
                return RdflibInstaller.install();
            }

            @Override
            protected void done() {
                if (installing != null) installing.stop();
                installing = null;
                RdflibInstaller.Outcome outcome;
                try {
                    outcome = get();
                } catch (Exception e) {
                    outcome = null;
                }
                boolean ok = outcome != null && outcome.installed();
                if (ok && !RdflibSyntaxValidator.isAvailable() && !RdflibSyntaxValidator.chosenPython().isEmpty()) {
                    // A Python chosen earlier without RDFLib would still be used: use the plugin's own instead.
                    RdflibSyntaxValidator.setChosenPython(RdflibSyntaxValidator.privatePython());
                }
                ok = ok && RdflibSyntaxValidator.isAvailable();
                String reason = outcome == null ? "the install stopped unexpectedly." : outcome.message();
                context.log("rdflib_install", "ok", ok, "message", reason);
                if (ok) {
                    show("✓ RDFLib is installed. The file check runs from now on.", false, "Install RDFLib");
                    onInstalled.run();
                } else {
                    // Since 0.9.32: the reason, then what to do next.
                    show("Couldn't install RDFLib: " + reason + nextStep(reason) + " " + skipped, true, "Try again");
                }
            }
        }.execute();
    }

    /** Since 0.9.32: the next step after a failed install, in plain words. */
    static String nextStep(String reason) {
        String r = reason == null ? "" : reason;
        if (r.contains("No Python 3")) return " Get Python 3 from python.org, then click Try again.";
        if (r.contains("could not be downloaded")) return " Check the internet connection, then click Try again.";
        return "";
    }
}
