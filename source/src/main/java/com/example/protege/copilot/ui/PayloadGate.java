package com.example.protege.copilot.ui;

import com.example.protege.copilot.llm.Endpoints;
import com.example.protege.copilot.llm.LlmClient;
import com.example.protege.copilot.llm.LlmSettings;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Dimension;

/**
 * The checkpoint every outbound model request passes through.
 *
 * Ontology work routinely involves unpublished research, client data or material
 * under embargo, and "which bytes just left my machine?" should never be a
 * guess. So before anything is sent to a remote provider the user sees the exact
 * request: where it is going, and the full text of both prompts.
 *
 * The confirmation is skippable (a checkbox in the dialog, or the Settings tab),
 * but it defaults to on, and it is never skipped for a remote endpoint the first
 * time in a session.
 */
final class PayloadGate {

    private PayloadGate() {
    }

    /**
     * Validates configuration and, if required, asks the user to approve the payload.
     *
     * @return true if the caller should proceed with the request
     */
    static boolean confirmAndCheck(JComponent parent, CopilotContext context,
                                   String systemPrompt, String userPrompt) {
        return confirmAndCheck(parent, context, systemPrompt, userPrompt, null);
    }

    /**
     * As above, for a run of several calls: the first request is shown in full and
     * {@code runNote} states what the remaining calls will send, so one approval
     * covers the run without hiding any of it.
     */
    static boolean confirmAndCheck(JComponent parent, CopilotContext context,
                                   String systemPrompt, String userPrompt, String runNote) {
        LlmSettings settings = context.llm().settings();

        // Since 0.9.30 the same short message as the bar at the top, with Open Settings (it said "Open the Settings
        // tab", which is a window).
        if (!ModelSetup.check(parent, context)) {
            return false;
        }

        String refusal = Endpoints.validate(settings.endpoint(),
                settings.provider().requiresApiKey());
        if (refusal != null) {
            UiUtils.showMessageDialog(parent, refusal, "Unsafe endpoint",
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }

        if (!settings.confirmBeforeSending()) {
            return true;
        }

        LlmClient client = context.llm().client();
        boolean local = settings.isLocalEndpoint();

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setPreferredSize(new Dimension(720, 460));

        JLabel destination = new JLabel(local
                ? "This request stays on your machine."
                : "This request will be sent over the network.");
        destination.setFont(destination.getFont().deriveFont(java.awt.Font.BOLD));
        JPanel header = new JPanel(new BorderLayout());
        header.add(destination, BorderLayout.NORTH);
        header.add(UiUtils.hint(client.describeDestination()), BorderLayout.CENTER);
        panel.add(header, BorderLayout.NORTH);

        JTextArea payload = new JTextArea();
        payload.setEditable(false);
        payload.setLineWrap(true);
        payload.setWrapStyleWord(true);
        payload.setFont(UiUtils.monospace(payload.getFont()));
        payload.setBorder(new EmptyBorder(8, 8, 8, 8));
        payload.setText(
                (runNote == null || runNote.isEmpty() ? ""
                        : "RUN PLAN\n"
                        + "────────\n" + runNote + "\n\n"
                        + "The first request of the run follows.\n\n")
                + "SYSTEM PROMPT\n"
                + "─────────────\n" + systemPrompt + "\n\n"
                + "USER PROMPT\n"
                + "───────────\n" + userPrompt
                + "\n\n─────────────\n"
                + "Approximate size: " + approximateTokens(systemPrompt, userPrompt)
                + " tokens (" + (systemPrompt.length() + userPrompt.length()) + " characters).\n"
                + (settings.provider().requiresApiKey()
                   ? "Your API key is sent as an Authorization header and is not shown here."
                   : "No credential is attached to this request."));
        payload.setCaretPosition(0);
        panel.add(UiUtils.scroll(payload), BorderLayout.CENTER);

        JCheckBox dontAskAgain = new JCheckBox("Don't ask again this session");
        dontAskAgain.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        panel.add(dontAskAgain, BorderLayout.SOUTH);

        int choice = UiUtils.showConfirmDialog(parent, panel,
                local ? "Send to local model?" : "Send this off your machine?",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (choice != JOptionPane.OK_OPTION) {
            context.reportStatus("Request cancelled — nothing was sent.");
            return false;
        }
        if (dontAskAgain.isSelected()) {
            settings.setConfirmBeforeSending(false);
        }
        return true;
    }

    /** Rough token estimate: ~4 characters per token is close enough to warn on. */
    private static int approximateTokens(String systemPrompt, String userPrompt) {
        return (systemPrompt.length() + userPrompt.length()) / 4;
    }
}
