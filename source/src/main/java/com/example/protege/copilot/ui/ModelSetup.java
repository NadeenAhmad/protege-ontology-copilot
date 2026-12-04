package com.example.protege.copilot.ui;

import javax.swing.JOptionPane;
import java.awt.Component;

/**
 * Since 0.9.30: nobody should start without a model. The same short words appear in the amber bar at
 * the top of the Copilot tab and when a button that needs the model is clicked before one is set up, always with
 * "Open Settings" right there.
 */
final class ModelSetup {
    /** The bar and the message say exactly this. */
    static final String MESSAGE = "Set up your AI model first. The Copilot can't do anything without it.";
    /** Since 0.9.31: at every start, also when a model is set up, the bar asks to check it. */
    static final String CHECK_PREFIX = "Before you start, check your AI model: ";
    static final String OPEN = "Open Model & Settings";
    static final String TITLE = "Set up your AI model";
    /** The tutorial's last button while no model is set up. */
    static final String TOUR_FINISH = "Set up my model ›";

    private ModelSetup() {
    }

    /** How readiness is found out; the tests replace it, so they never look in the user's Keychain. */
    static java.util.function.Predicate<CopilotContext> readyCheck = context -> context.llm().isConfigured();

    /** True when a request could be sent now: a key is found for the chosen provider, or it needs none (Ollama). */
    static boolean ready(CopilotContext context) {
        return context != null && readyCheck.test(context);
    }

    /**
     * For a button that needs the model: true when it may go on; otherwise shows the message with Open Settings and
     * returns false.
     */
    static boolean check(Component parent, CopilotContext context) {
        if (ready(context)) return true;
        ask(parent, context);
        return false;
    }

    /** The message with Open Settings and Not now; Open Settings opens the Settings window. */
    static void ask(Component parent, CopilotContext context) {
        if (context != null) context.log("model_setup_asked", "provider", context.llm().settings().provider().label());
        Object[] options = {OPEN, "Not now"};
        int answer = UiUtils.showOptionDialog(parent, MESSAGE, TITLE, JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (answer == 0 && context != null) context.openSettings();
    }
}
