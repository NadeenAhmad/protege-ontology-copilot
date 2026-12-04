package com.example.protege.copilot.ui;

import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.ui.renderer.OWLEntityAnnotationValueRenderer;
import org.protege.editor.owl.ui.renderer.OWLRendererPreferences;
import org.protege.editor.owl.ui.renderer.plugin.RendererPlugin;
import org.semanticweb.owlapi.model.IRI;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Since 0.9.32 (after "Translate all labels into German" was applied, Protégé still showed the
 * English labels): makes Protégé's views show the labels in one language first, as Protégé's own preferences
 * (Renderer tab) and View ▸ Render by label do.
 */
final class RendererLanguage {
    /** Where Protégé's preferences are (as in the README). */
    static final String PREFERENCES = "on a Mac: Protégé ▸ Settings…; on Windows and Linux: File ▸ Preferences…";

    private RendererLanguage() {
    }

    /** {@code lang} first, then the languages that were there, without it twice. */
    static List<String> withFirst(List<String> current, String lang) {
        List<String> order = new ArrayList<>();
        order.add(lang);
        if (current != null) {
            for (String each : current) {
                if (each != null && !each.equalsIgnoreCase(lang)) order.add(each);
            }
        }
        return order;
    }

    /** Switches the renderer and says what happened, in one or two sentences for the chat. */
    static String showFirst(OWLModelManager modelManager, String lang) {
        String name = ChatPanel.languageName(lang);
        try {
            OWLRendererPreferences prefs = OWLRendererPreferences.getInstance();
            prefs.setAnnotationLanguages(withFirst(prefs.getAnnotationLangs(), lang));
            boolean switched = false;
            RendererPlugin current = prefs.getRendererPlugin();
            String byLabel = OWLEntityAnnotationValueRenderer.class.getName();
            if (current == null || !byLabel.equals(current.getRendererClassName())) {
                // Views showed names (IRIs), not labels: show labels, as View ▸ Render by label (rdfs:label) does.
                for (RendererPlugin plugin : prefs.getRendererPlugins()) {
                    if (byLabel.equals(plugin.getRendererClassName())) {
                        prefs.setAnnotations(Collections.singletonList(IRI.create("http://www.w3.org/2000/01/rdf-schema#label")));
                        prefs.setRendererPlugin(plugin);
                        switched = true;
                        break;
                    }
                }
            }
            if (modelManager != null) modelManager.refreshRenderer();
            return "Protégé now shows the " + name + " labels first" + (switched ? ", and labels instead of names" : "")
                    + ". To change this back: Protégé's preferences, Renderer tab (" + PREFERENCES + ").";
        } catch (Throwable error) {
            return "I couldn't switch Protégé's labels. You can do it in Protégé's preferences, Renderer tab ("
                    + PREFERENCES + "): put \"" + lang + "\" first in the language list.";
        }
    }
}
