package com.example.protege.copilot.ui;

import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.CopilotProject;

import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.function.Consumer;

/**
 * Shared state handed to every tab.
 *
 * The OWL handles are treated as <em>optional</em> throughout. The requirements,
 * input and analysis phases must work before the user has created or opened any
 * ontology, so nothing here may assume an ontology exists or that anything is
 * selected.
 */
public final class CopilotContext {

    private final CopilotProject project;
    private final LlmService llm;
    private final OWLModelManager modelManager;
    private final OWLWorkspace workspace;
    private Consumer<String> statusReporter = message -> { };
    /** Local record of what is done with the Copilot (research log, never sent). */
    private final com.example.protege.copilot.activity.ActivityLog activity =
            new com.example.protege.copilot.activity.ActivityLog(
                    com.example.protege.copilot.activity.ActivityLog.defaultFolder(),
                    // Off in headless test runs, so they never write into the user's log.
                    !java.awt.GraphicsEnvironment.isHeadless());

    public CopilotContext(CopilotProject project, LlmService llm,
                          OWLModelManager modelManager, OWLWorkspace workspace) {
        this.project = project;
        this.llm = llm;
        this.modelManager = modelManager;
        this.workspace = workspace;
    }

    public CopilotProject project() {
        return project;
    }

    public LlmService llm() {
        return llm;
    }

    public OWLModelManager modelManager() {
        return modelManager;
    }

    public OWLWorkspace workspace() {
        return workspace;
    }

    /** The active ontology, or null when Protégé has none. */
    public OWLOntology activeOntologyOrNull() {
        if (modelManager == null) {
            return null;
        }
        try {
            return modelManager.getActiveOntology();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The last selected class, or null. Never assume this is non-null. */
    public OWLClass selectedClassOrNull() {
        if (workspace == null) {
            return null;
        }
        try {
            return workspace.getOWLSelectionModel().getLastSelectedClass();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The property selected right now (object or data property), or null. */
    public org.semanticweb.owlapi.model.OWLEntity selectedPropertyOrNull() {
        if (workspace == null) {
            return null;
        }
        try {
            org.semanticweb.owlapi.model.OWLEntity entity = workspace.getOWLSelectionModel().getSelectedEntity();
            return entity != null && (entity.isOWLObjectProperty() || entity.isOWLDataProperty()) ? entity : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Renders an entity through Protégé's own renderer, with a safe fallback. */
    public String render(org.semanticweb.owlapi.model.OWLObject object) {
        if (object == null) {
            return "(none)";
        }
        if (modelManager != null) {
            try {
                return modelManager.getRendering(object);
            } catch (RuntimeException e) {
                // Fall through to the IRI-based rendering below.
            }
        }
        return String.valueOf(object);
    }

    /** True when there is an ontology with at least one axiom to talk about. */
    public boolean hasUsableOntology() {
        OWLOntology ontology = activeOntologyOrNull();
        return ontology != null && ontology.getAxiomCount() > 0;
    }

    /** Short description of Protégé's current state, for prompts and status lines. */
    public String describeOntologyContext() {
        OWLOntology ontology = activeOntologyOrNull();
        if (ontology == null) {
            return "No ontology is open in Protégé.";
        }
        StringBuilder out = new StringBuilder();
        out.append("Axioms: ").append(ontology.getAxiomCount())
           .append(", classes: ").append(ontology.getClassesInSignature().size())
           .append(", object properties: ").append(ontology.getObjectPropertiesInSignature().size());
        OWLClass selected = selectedClassOrNull();
        if (selected != null) {
            out.append("\nCurrently selected class: ").append(render(selected));
        }
        return out.toString();
    }

    public void setStatusReporter(Consumer<String> statusReporter) {
        this.statusReporter = statusReporter == null ? message -> { } : statusReporter;
    }

    /** Since 0.9.30: any panel can open the Settings window ("Set up your AI model first ▸ Open Settings"). */
    private Runnable settingsOpener = () -> { };

    public void setSettingsOpener(Runnable opener) {
        this.settingsOpener = opener == null ? () -> { } : opener;
    }

    public void openSettings() {
        settingsOpener.run();
    }

    public com.example.protege.copilot.activity.ActivityLog activity() {
        return activity;
    }

    /** Records an event in the activity log; {@code fields} alternate name and value. */
    public void log(String event, Object... fields) {
        activity.event(event, fields);
    }

    /** Status messages describe what just happened, so each one is also logged. */
    public void reportStatus(String message) {
        activity.event("status", "message", message);
        statusReporter.accept(message);
    }

    /** How Ontogenia's pattern suggestions are made (Settings); keyword match unless changed. */
    private com.example.protege.copilot.analysis.PatternRecommender.Mode patternRecommender =
            com.example.protege.copilot.analysis.PatternRecommender.Mode.KEYWORDS;
    private final java.util.List<Runnable> patternRecommenderListeners = new java.util.ArrayList<>();

    public com.example.protege.copilot.analysis.PatternRecommender.Mode patternRecommender() {
        return patternRecommender;
    }

    public void setPatternRecommender(com.example.protege.copilot.analysis.PatternRecommender.Mode mode) {
        if (mode == null || mode == patternRecommender) return;
        patternRecommender = mode;
        log("settings", "pattern_recommender", mode.name());
        for (Runnable listener : patternRecommenderListeners) listener.run();
    }

    public void onPatternRecommenderChanged(Runnable listener) {
        patternRecommenderListeners.add(listener);
    }
}
