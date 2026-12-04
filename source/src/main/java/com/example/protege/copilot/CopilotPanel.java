package com.example.protege.copilot;

import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.ui.CopilotWorkspace;

import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;

import javax.swing.JPanel;
import java.awt.BorderLayout;

/**
 * Thin shell around the Phase-1 Copilot workspace.
 *
 * <p>Protégé continues to own ontology browsing/editing, entity rendering,
 * reasoning, persistence, history and undo/redo.  The plugin contributes only
 * the Copilot interaction layer.</p>
 */
final class CopilotPanel extends JPanel {

    private final LlmService llm = new LlmService();
    private final OWLModelManager modelManager;
    private final OWLWorkspace owlWorkspace;
    private CopilotWorkspace workspaceView;

    CopilotPanel(OWLModelManager modelManager, OWLWorkspace workspace) {
        this.modelManager = modelManager;
        this.owlWorkspace = workspace;
        setLayout(new BorderLayout());
        // Since 0.9.26: the model settings chosen in an earlier session (never the key).
        com.example.protege.copilot.llm.SettingsMemory.load(llm.settings());
        workspaceView = newWorkspace();
        add(workspaceView, BorderLayout.CENTER);
    }

    private CopilotWorkspace newWorkspace() {
        CopilotWorkspace created = new CopilotWorkspace(new CopilotProject(), llm, modelManager, owlWorkspace);
        created.setStartOver(this::startOver);
        return created;
    }

    /**
     * Since 0.9.26 "Start over": a fresh workspace (brief, inputs, draft, chat), with the same model
     * settings and session key. The ontology is not touched.
     */
    private void startOver() {
        CopilotWorkspace old = workspaceView;
        remove(old);
        old.dispose("start over");
        workspaceView = newWorkspace();
        add(workspaceView, BorderLayout.CENTER);
        revalidate();
        repaint();
        workspaceView.refreshOntologyState();
    }

    /**
     * Since 0.9.26 one refresh after a burst: Protégé reports a change for every entity whose label
     * changes, so applying 80 changes called this hundreds of times in a row.
     */
    private final javax.swing.Timer refreshLater = new javax.swing.Timer(150, event -> {
        if (workspaceView != null) workspaceView.refreshOntologyState();
    });

    /** Called when Protégé's selection or active ontology changes. */
    void onOntologyStateChanged() {
        refreshLater.setRepeats(false);
        refreshLater.restart();
    }

    /** Protégé saved the ontology. */
    void onOntologySaved() {
        workspaceView.onOntologySaved();
    }

    void dispose() {
        refreshLater.stop();
        workspaceView.dispose();
        // Zeroes any session-held API key and stops the background worker.
        llm.dispose();
    }
}
