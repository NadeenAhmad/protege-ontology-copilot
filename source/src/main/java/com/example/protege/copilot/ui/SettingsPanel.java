package com.example.protege.copilot.ui;

import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.llm.LlmProvider;
import com.example.protege.copilot.llm.ModelCatalog;
import com.example.protege.copilot.llm.LlmSettings;
import com.example.protege.copilot.llm.Redaction;
import com.example.protege.copilot.llm.SecretStore;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.util.Arrays;
import java.util.List;

/**
 * Provider configuration and credential handling.
 *
 * The security posture, stated plainly for the user in the panel itself:
 * the plugin never writes an API key to its own settings, only ever to the
 * macOS Keychain, and always prefers an environment variable if one is set.
 */
final class SettingsPanel extends JPanel {

    private final CopilotContext context;

    private final JComboBox<LlmProvider> providerBox = new JComboBox<>(LlmProvider.values());
    private final JTextField modelField = new JTextField();
    private final JTextField endpointField = new JTextField();
    private final JSpinner temperatureSpinner =
            new JSpinner(new SpinnerNumberModel(0.2d, 0d, 2d, 0.1d));
    private final JSpinner maxTokensSpinner =
            new JSpinner(new SpinnerNumberModel(8192, 64, 32000, 100));
    private final JSpinner timeoutSpinner =
            new JSpinner(new SpinnerNumberModel(600, 10, 1800, 30));
    /** Since 0.9.32: plainer, with an ⓘ (was "Show me the exact payload before each request leaves this machine"). */
    private final JCheckBox confirmBox =
            new JCheckBox("Show me what is sent to the model, and ask before each request");
    static final String CONFIRM_INFO = "Before every request to the model, a window shows where it goes (for example "
            + "OpenRouter) and the full text that is sent: the instructions and your ontology or inputs. You click Send "
            + "or Cancel. Off by default; useful for confidential ontologies.";

    private final JLabel keyStatus = new JLabel();
    private final JPasswordField keyField = new JPasswordField();
    private final JButton saveToKeychain = new JButton("Save to Keychain");
    private final JButton useForSession = new JButton("Use for this session only");
    private final JButton removeFromKeychain = new JButton("Remove from Keychain");
    private final JButton detectButton = new JButton("Detect available models");
    private final JButton suggestButton = new JButton("Suggested ▾");
    private final JButton testButton = new JButton("Test connection");
    private final JTextArea testOutput = UiUtils.reportArea(6);

    private final RdflibSetup rdflib;
    /** Since 0.9.32: headings and boxes the tutorial points at. */
    private final JLabel qualityHeading = UiUtils.heading("Ontology draft quality check");
    private final JLabel privacyHeading = UiUtils.heading("Privacy");
    private javax.swing.JCheckBox activityBox;
    private final javax.swing.JCheckBox oopsBox =
            new javax.swing.JCheckBox("Modeling mistakes check (OOPS!)");

    SettingsPanel(CopilotContext context) {
        this.context = context;
        rdflib = new RdflibSetup(context, "The file check (RDFLib) isn't installed, so it is skipped and a small "
                + "syntax mistake may stay in a draft. Every method still runs.", "The file check is skipped.");
        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(10, 10, 10, 10));
        oopsBox.setSelected(OopsConsent.allowed());
        oopsBox.addActionListener(event -> {
            OopsConsent.set(oopsBox.isSelected());
            context.log("oops_consent", "answer", oopsBox.isSelected() ? "yes" : "no", "where", "settings");
        });

        LlmSettings settings = context.llm().settings();
        providerBox.setSelectedItem(settings.provider());
        modelField.setText(settings.model());
        endpointField.setText(settings.endpoint());
        confirmBox.setSelected(settings.confirmBeforeSending());
        maxTokensSpinner.setValue(settings.maxOutputTokens());
        temperatureSpinner.setValue(settings.temperature());
        timeoutSpinner.setValue(settings.timeoutSeconds());

        UiUtils.FormBuilder builder = new UiUtils.FormBuilder();
        builder.addWide(UiUtils.heading("Model provider"));
        builder.addWide(UiUtils.hint(
                "Ollama runs a model on this machine: free, no API key, and nothing leaves your "
                + "computer — the right choice for unpublished or confidential material. "
                + "OpenAI, OpenRouter, Anthropic (Claude) and Google Gemini are paid hosted APIs "
                + "and need a key; \"Detect models\" lists what your key can use. Claude "
                + "ignores Temperature."));
        builder.add("Provider", providerBox, false);
        builder.add("Model", modelField, false);
        javax.swing.JLabel smallModelHint = new javax.swing.JLabel();
        smallModelHint.setForeground(UiUtils.WARN_FG);
        Runnable checkSize = () -> {
            String warning = com.example.protege.copilot.llm.LlmSettings.smallModelWarning(modelField.getText(),
                    com.example.protege.copilot.llm.LlmSettings.runsLocally(
                            (LlmProvider) providerBox.getSelectedItem(), endpointField.getText()));
            smallModelHint.setText(warning.isEmpty() ? "" : "<html><p style='width:420px'>⚠ " + warning + "</p></html>");
            smallModelHint.setVisible(!warning.isEmpty());
        };
        javax.swing.event.DocumentListener sizeListener = new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { checkSize.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { checkSize.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { checkSize.run(); }
        };
        modelField.getDocument().addDocumentListener(sizeListener);
        endpointField.getDocument().addDocumentListener(sizeListener);
        providerBox.addActionListener(event -> checkSize.run());
        checkSize.run();
        builder.addWide(smallModelHint);
        builder.addWide(UiUtils.row(detectButton, suggestButton));
        // Since 0.9.32 (tutorial in Settings): what you need first is together at the top: provider, model, key.
        // The Ontogenia pattern choice moved to step 2's "Suggested design patterns" (Suggest by).
        builder.addWide(new JLabel(" "));
        builder.addWide(UiUtils.heading("API key"));
        builder.addWide(UiUtils.hint(
                "Resolved in this order: the provider's environment variable, then the macOS "
                + "Keychain, then a session-only value you type here. The key is never written "
                + "to Protégé's preferences or to any file this plugin controls, never logged, "
                + "and never sent over a plain http connection."));
        builder.addWide(keyStatus);
        builder.add("Key", keyField, false);
        builder.addWide(UiUtils.row(saveToKeychain, useForSession, removeFromKeychain));
        builder.addWide(UiUtils.row(testButton));
        // Since 0.9.27: the file check (RDFLib) and an Install button, for every method.
        builder.addWide(new JLabel(" "));
        // Since 0.9.32 (user's name): "Ontology draft quality check", was "Quality check".
        builder.addWide(qualityHeading);
        builder.addWide(UiUtils.hint("Checks each draft the model writes before you apply it."));
        builder.addWide(rdflib);
        // Since 0.9.28: OOPS! for NeOn-GPT and Ontogenia drafts (asked once; changed here).
        builder.addWide(oopsBox);
        builder.addWide(UiUtils.hint("Checks each NeOn-GPT and Ontogenia draft for common modeling mistakes: it sends the "
                + "draft, with your ontology, to the OOPS! service (oops.linkeddata.es). It takes a few seconds; for a "
                + "large ontology a few minutes, and you can skip it while it runs."));
        builder.addWide(new JLabel(" "));
        // Since 0.9.32: its own heading, so the tutorial can show it.
        builder.addWide(privacyHeading);
        // Since 0.9.32: the option with an ⓘ that says what it does.
        JPanel confirmRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
        confirmRow.setOpaque(false);
        confirmRow.add(confirmBox);
        confirmRow.add(UiUtils.infoIcon("Show me what is sent to the model", CONFIRM_INFO));
        builder.addWide(confirmRow);
        activityBox = new javax.swing.JCheckBox(
                "Keep a local activity log (for research you may share; nothing is sent)",
                context.activity().isEnabled());
        activityBox.setToolTipText("<html>What you do with the Copilot, one event per line, plus every "
                + "explanation, in " + context.activity().folder() + ".<br>API keys are never written.</html>");
        activityBox.addActionListener(event -> context.activity().setEnabled(activityBox.isSelected()));
        javax.swing.JButton openActivity = new javax.swing.JButton("Open activity folder");
        openActivity.addActionListener(event -> openActivityFolder());
        builder.addWide(activityBox);
        builder.addWide(UiUtils.row(openActivity));
        builder.addWide(new JLabel(" "));
        builder.addWide(UiUtils.heading("Request options"));
        builder.add("Endpoint", endpointField, false);
        builder.add("Temperature", temperatureSpinner, false);
        builder.add("Max output tokens", maxTokensSpinner, false);
        builder.add("Timeout (seconds)", timeoutSpinner, false);

        JPanel form = builder.build();
        formScroll = UiUtils.formScroll(form);
        add(formScroll, BorderLayout.CENTER);

        // Since 0.9.28 the box says what it is about: under the "Checks" heading it read like the checks.
        testOutput.setText("Connection to the model: not tested yet (Test connection).");
        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(new EmptyBorder(8, 0, 0, 0));
        south.add(UiUtils.scroll(testOutput), BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        wireActions();
        refreshKeyStatus();
        autoPickInstalledModel();
    }

    private javax.swing.JScrollPane formScroll;

    // Since 0.9.32: what the tutorial points at, inside Model & Settings.
    java.awt.Component providerField() { return providerBox; }
    java.awt.Component modelField() { return modelField; }
    java.awt.Component keyField() { return keyField; }
    java.awt.Component testButton() { return testButton; }
    java.awt.Component qualityHeading() { return qualityHeading; }
    java.awt.Component oopsBox() { return oopsBox; }
    java.awt.Component privacyHeading() { return privacyHeading; }
    java.awt.Component confirmBox() { return confirmBox; }
    java.awt.Component activityBox() { return activityBox; }

    /**
     * Since 0.9.29: Settings opens at the top. Focus went to the first field and the page scrolled past the "Model
     * provider" heading and its explanation.
     */
    void scrollToTop() {
        if (formScroll == null) return;
        javax.swing.SwingUtilities.invokeLater(() -> {
            formScroll.getViewport().setViewPosition(new java.awt.Point(0, 0));
            formScroll.getVerticalScrollBar().setValue(0);
        });
    }

    /** Since 0.9.27: looks again whether RDFLib is installed (called when the Settings window opens). */
    void refreshChecks() {
        rdflib.refresh();
        oopsBox.setSelected(OopsConsent.allowed());
    }

    private void wireActions() {
        providerBox.addActionListener(event -> {
            LlmSettings settings = context.llm().settings();
            settings.setProvider((LlmProvider) providerBox.getSelectedItem());
            modelField.setText(settings.model());
            endpointField.setText(settings.endpoint());
            maxTokensSpinner.setValue(settings.maxOutputTokens());
            timeoutSpinner.setValue(settings.timeoutSeconds());
            refreshKeyStatus();
            autoPickInstalledModel();
        });
        confirmBox.addActionListener(event ->
                context.llm().settings().setConfirmBeforeSending(confirmBox.isSelected()));
        saveToKeychain.addActionListener(event -> { storeKey(true); context.llm().forgetKeyOrigin(); });
        useForSession.addActionListener(event -> { storeKey(false); context.llm().forgetKeyOrigin(); });
        removeFromKeychain.addActionListener(event -> { removeKey(); context.llm().forgetKeyOrigin(); });
        detectButton.addActionListener(event -> detectModels());
        suggestButton.setToolTipText("Examples for this provider; Detect lists what your key can use");
        suggestButton.addActionListener(event -> {
            javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
            for (String model : context.llm().settings().provider().suggestedModels()) {
                javax.swing.JMenuItem item = new javax.swing.JMenuItem(model);
                item.addActionListener(pick -> {
                    modelField.setText(model);
                    commit();
                    context.reportStatus("Model set to " + model + ".");
                });
                menu.add(item);
            }
            menu.show(suggestButton, 0, suggestButton.getHeight());
        });
        testButton.addActionListener(event -> testConnection());
    }

    /** Pushes the editable fields into the settings object. */
    private void openActivityFolder() {
        java.nio.file.Path folder = context.activity().folder();
        try {
            java.nio.file.Files.createDirectories(folder);
            java.awt.Desktop.getDesktop().open(folder.toFile());
        } catch (Exception e) {
            UiUtils.showMessageDialog(this, "The activity log is in\n" + folder, "Activity folder",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    void commit() {
        LlmSettings settings = context.llm().settings();
        settings.setModel(modelField.getText());
        settings.setEndpoint(endpointField.getText());
        settings.setTemperature(((Number) temperatureSpinner.getValue()).doubleValue());
        settings.setMaxOutputTokens(((Number) maxTokensSpinner.getValue()).intValue());
        settings.setTimeoutSeconds(((Number) timeoutSpinner.getValue()).intValue());
        settings.setConfirmBeforeSending(confirmBox.isSelected());
        // Provider and model only, and only when they change: keys are never logged.
        String chosen = settings.provider().label() + " · " + settings.model();
        if (!chosen.equals(loggedSettings)) {
            loggedSettings = chosen;
            context.log("settings", "provider", settings.provider().label(), "model", settings.model());
        }
    }

    private String loggedSettings = "";

    private void storeKey(boolean persistToKeychain) {
        LlmProvider provider = (LlmProvider) providerBox.getSelectedItem();
        if (provider == null || !provider.requiresApiKey()) {
            UiUtils.showMessageDialog(this,
                    provider == null ? "Pick a provider first."
                            : provider.label() + " runs locally and needs no API key.",
                    "No key needed", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        char[] entered = keyField.getPassword();
        try {
            if (entered.length == 0) {
                UiUtils.showMessageDialog(this, "Type the key into the Key field first.",
                        "Nothing to store", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (persistToKeychain) {
                String error = context.llm().secrets()
                        .writeKeychain(provider.keychainAccount(), entered);
                if (error != null) {
                    UiUtils.showMessageDialog(this, error, "Keychain write failed",
                            JOptionPane.ERROR_MESSAGE);
                    return;
                }
                context.reportStatus("API key saved to the macOS Keychain.");
            } else {
                context.llm().secrets().setSessionSecret(provider.keychainAccount(), entered);
                context.reportStatus("API key held in memory for this session only.");
            }
        } finally {
            // Wipe our copy and the widget's buffer either way.
            Arrays.fill(entered, '\0');
            keyField.setText("");
        }
        refreshKeyStatus();
    }

    private void removeKey() {
        LlmProvider provider = (LlmProvider) providerBox.getSelectedItem();
        if (provider == null || !provider.requiresApiKey()) {
            return;
        }
        context.llm().secrets().clearSession(provider.keychainAccount());
        String error = context.llm().secrets().deleteKeychain(provider.keychainAccount());
        refreshKeyStatus();
        context.reportStatus(error == null
                ? "API key removed from the Keychain."
                : "Session key cleared. " + error);
    }

    /** Updates the status line without ever printing the key. */
    private void refreshKeyStatus() {
        LlmProvider provider = (LlmProvider) providerBox.getSelectedItem();
        if (provider == null) {
            return;
        }
        boolean keyControlsUseful = provider.requiresApiKey();
        keyField.setEnabled(keyControlsUseful);
        saveToKeychain.setEnabled(keyControlsUseful && SecretStore.isMac());
        useForSession.setEnabled(keyControlsUseful);
        removeFromKeychain.setEnabled(keyControlsUseful);

        // Both Ollama and OpenRouter publish a catalogue; OpenAI does not without a key.
        detectButton.setEnabled(ModelCatalog.isSupported(provider));
        suggestButton.setEnabled(!provider.suggestedModels().isEmpty());
        detectButton.setToolTipText(ModelCatalog.isSupported(provider)
                ? "Ask " + provider.label() + " which models are available"
                : provider.label() + " does not publish a model list");

        if (!keyControlsUseful) {
            keyStatus.setText("No API key required — " + provider.label()
                    + " runs on this machine.");
            keyStatus.setForeground(UiUtils.MUTED);
            return;
        }

        try (SecretStore.Resolved resolved = context.llm().secrets()
                .resolve(provider.envVarName(), provider.keychainAccount())) {
            if (!resolved.isPresent()) {
                keyStatus.setText("No key found. Checked $" + provider.envVarName()
                        + (SecretStore.isMac() ? " and the Keychain." : "."));
                keyStatus.setForeground(UiUtils.WARN_FG);
            } else {
                keyStatus.setText("Key loaded from " + resolved.origin().label()
                        + " — " + Redaction.fingerprint(resolved.secret()));
                keyStatus.setForeground(new java.awt.Color(30, 110, 60));
            }
        }
    }

    /**
     * Quietly replaces the default model name with one the provider actually has.
     *
     * The shipped default is a guess, and a near-miss ("llama3.2" when you have
     * "llama3.2:3b") fails only later, as an opaque not-found at the moment the user
     * tries to do real work. This checks up front and says nothing unless it changed
     * something.
     */
    private void autoPickInstalledModel() {
        LlmSettings settings = context.llm().settings();
        if (!ModelCatalog.isSupported(settings.provider())
                || settings.provider() != LlmProvider.OLLAMA) {
            // Only done for Ollama: OpenRouter's catalogue is huge and picking from
            // it for the user would be presumptuous.
            return;
        }
        String configured = settings.model();
        Thread worker = new Thread(() -> {
            final List<String> installed;
            try {
                installed = ModelCatalog.list(settings);
            } catch (LlmException e) {
                return;   // Server not up; the error surfaces when they actually use it.
            }
            if (installed.contains(configured)) {
                return;
            }
            // Prefer a tag that starts with what was configured, else the first.
            String replacement = installed.get(0);
            for (String candidate : installed) {
                if (candidate.startsWith(configured + ":")) {
                    replacement = candidate;
                    break;
                }
            }
            final String chosen = replacement;
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (!context.llm().settings().model().equals(configured)) {
                    return;   // The user changed it meanwhile; leave their choice alone.
                }
                context.llm().settings().setModel(chosen);
                modelField.setText(chosen);
                context.reportStatus("Ollama has no \"" + configured + "\" — using \""
                        + chosen + "\" instead.");
            });
        }, "ontology-copilot-model-autopick");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Asks the local Ollama server what it actually has pulled.
     *
     * The provider default is only a guess, and a wrong tag otherwise surfaces as
     * an opaque 404 at the moment the user tries to do real work.
     */
    private void detectModels() {
        commit();
        detectButton.setEnabled(false);
        // Since 0.9.29 the box keeps changing while the provider answers.
        Working working = Working.on(testOutput, "Asking " + context.llm().settings().provider().label()
                + " which models are available…", "Waiting for the list…", "Still waiting; a slow network can take a while…");
        LlmSettings settingsSnapshot = context.llm().settings();
        Thread worker = new Thread(() -> {
            String failure = null;
            List<String> names = null;
            try {
                names = ModelCatalog.list(settingsSnapshot, context.llm().secrets());
            } catch (LlmException e) {
                failure = e.getMessage();
            }
            final String error = failure;
            final List<String> found = names;
            javax.swing.SwingUtilities.invokeLater(() -> {
                working.stop();
                detectButton.setEnabled(true);
                if (error != null) {
                    testOutput.setText(error);
                    return;
                }
                testOutput.setText(settingsSnapshot.provider().label() + " offers "
                        + found.size() + " model(s):\n  " + String.join("\n  ", found));
                Object choice = UiUtils.showInputDialog(this,
                        "Which model should the Copilot use?", "Available models",
                        JOptionPane.PLAIN_MESSAGE, null,
                        found.toArray(new String[0]), found.get(0));
                if (choice != null) {
                    modelField.setText(String.valueOf(choice));
                    context.llm().settings().setModel(String.valueOf(choice));
                    context.reportStatus("Model set to " + choice + ".");
                }
            });
        }, "ontology-copilot-model-list");
        worker.setDaemon(true);
        worker.start();
    }

    private void testConnection() {
        commit();
        refreshKeyStatus();
        LlmSettings settings = context.llm().settings();
        if (!context.llm().isConfigured()) {
            testOutput.setText("No API key configured for " + settings.provider().label() + ".");
            return;
        }
        testButton.setEnabled(false);
        Working working = Working.on(testOutput, Working.NETWORK);
        // A trivial prompt: enough to prove auth and routing without burning tokens.
        context.llm().completeAsync(
                "You are a connectivity check. Reply with exactly: OK",
                "Reply with exactly: OK",
                answer -> {
                    working.stop();
                    testButton.setEnabled(true);
                    testOutput.setText("Connection works.\n\nProvider: "
                            + context.llm().statusLine()
                            + "\nModel replied: " + answer.trim());
                    context.reportStatus("Model connection verified.");
                },
                error -> {
                    working.stop();
                    testButton.setEnabled(true);
                    testOutput.setText("Connection failed.\n\n" + error);
                    context.reportStatus("Model connection failed.");
                });
    }
}
