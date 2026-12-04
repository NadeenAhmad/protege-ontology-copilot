package com.example.protege.copilot;

import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.model.selection.OWLSelectionModelListener;
import org.protege.editor.owl.ui.view.AbstractOWLViewComponent;

import java.awt.BorderLayout;

/**
 * Protégé contributes the frame and title bar for this view. The plugin only
 * provides the Copilot content; all ontology and editor functionality remains
 * owned by Protégé.
 *
 * The view registers listeners so the Copilot's context strip tracks Protégé's
 * selection - the original prototype only refreshed on a button press, which made
 * the header look stale after clicking a different class.
 */
public final class OntologyCopilotView extends AbstractOWLViewComponent {

    private CopilotPanel panel;
    private OWLSelectionModelListener selectionListener;
    private OWLModelManagerListener modelListener;

    @Override
    protected void initialiseOWLView() {
        setLayout(new BorderLayout());
        panel = new CopilotPanel(getOWLModelManager(), getOWLWorkspace());
        add(panel, BorderLayout.CENTER);
        // Since 0.9.32: a tab layout saved by a very old version can leave a whole tab empty; repair it.
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            com.example.protege.copilot.ui.LayoutRepair.atStart(this);
        }

        selectionListener = () -> {
            if (panel != null) {
                panel.onOntologyStateChanged();
            }
        };
        getOWLWorkspace().getOWLSelectionModel().addListener(selectionListener);

        modelListener = event -> {
            if (panel != null) {
                panel.onOntologyStateChanged();
                if (event.isType(org.protege.editor.owl.model.event.EventType.ONTOLOGY_SAVED)) {
                    panel.onOntologySaved();
                }
            }
        };
        getOWLModelManager().addListener(modelListener);
    }

    @Override
    protected void disposeOWLView() {
        // Unregister first: a listener firing into a half-disposed panel is a
        // classic source of exceptions when a Protégé view is closed.
        if (selectionListener != null) {
            try {
                getOWLWorkspace().getOWLSelectionModel().removeListener(selectionListener);
            } catch (RuntimeException ignored) {
                // Workspace already torn down; nothing to detach from.
            }
            selectionListener = null;
        }
        if (modelListener != null) {
            try {
                getOWLModelManager().removeListener(modelListener);
            } catch (RuntimeException ignored) {
                // Model manager already torn down.
            }
            modelListener = null;
        }
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
