package com.example.protege.copilot.ui;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.prefs.Preferences;

/**
 * Since 0.9.32 (the Entities tab could be empty): Protégé keeps each tab's layout in its preferences. A
 * layout saved by an old version of the plugin (0.7.0) holds an "Ontology Copilot …" view with an empty plugin id,
 * and Protégé then shows that whole tab empty. At start, and again when Protégé closes (it saves layouts then), such
 * layouts are removed, so the tab gets Protégé's default layout; each one is copied first to the preferences node
 * {@code ontology-copilot/layout-backup/<date-time>}.
 */
public final class LayoutRepair {
    static final String LAYOUTS = "PROTEGE_PREFERENCES/application_preferences/ViewLayoutPreferences";
    static final String BACKUP = "ontology-copilot/layout-backup";
    static final String MESSAGE = "Ontology Copilot found a tab layout saved by an old version of the plugin. Such a "
            + "layout can leave a tab empty, so it was reset to Protégé's default (a copy is kept).\n\n"
            + "If a tab still looks empty, quit Protégé and start it again.";
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    private LayoutRepair() {
    }

    /** True when the layout has an Ontology Copilot view whose plugin id is empty or missing. */
    static boolean broken(String xml) {
        if (xml == null || !xml.contains("Ontology Copilot")) return false;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setExpandEntityReferences(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document document = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeList components = document.getElementsByTagName("Component");
            for (int i = 0; i < components.getLength(); i++) {
                Element component = (Element) components.item(i);
                if (!component.getAttribute("label").trim().startsWith("Ontology Copilot")) continue;
                String pluginId = null;
                NodeList properties = component.getElementsByTagName("Property");
                for (int j = 0; j < properties.getLength(); j++) {
                    Element property = (Element) properties.item(j);
                    if ("pluginId".equals(property.getAttribute("id"))) pluginId = property.getAttribute("value");
                }
                if (pluginId == null || pluginId.trim().isEmpty()) return true;
            }
            return false;
        } catch (Exception unreadable) {
            // Not ours to judge: leave a layout we can't read alone.
            return false;
        }
    }

    /** Removes the broken layouts from {@code layouts}, after copying each into {@code backup/<stamp>}. */
    static List<String> repair(Preferences layouts, Preferences backup, String stamp) throws Exception {
        List<String> fixed = new ArrayList<>();
        for (String key : layouts.keys()) {
            String xml = layouts.get(key, null);
            if (!broken(xml)) continue;
            Preferences copy = backup.node(stamp);
            copy.put(key, xml);
            copy.flush();
            layouts.remove(key);
            fixed.add(key);
        }
        if (!fixed.isEmpty()) layouts.flush();
        return fixed;
    }

    /** Repairs Protégé's own layouts; never throws. */
    static List<String> repairNow() {
        try {
            Preferences root = Preferences.userRoot();
            if (!root.nodeExists(LAYOUTS)) return new ArrayList<>();
            return repair(root.node(LAYOUTS), root.node(BACKUP),
                    java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
        } catch (Throwable error) {
            return new ArrayList<>();
        }
    }

    /** Once per Protégé session: repair now, again when Protégé closes, and say so if something was repaired. */
    public static void atStart(java.awt.Component parent) {
        if (!STARTED.compareAndSet(false, true)) return;
        List<String> fixed = repairNow();
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(LayoutRepair::repairNow, "ontology-copilot-layout-repair"));
        } catch (RuntimeException ignored) {
            // Already shutting down.
        }
        if (!fixed.isEmpty()) {
            javax.swing.SwingUtilities.invokeLater(() -> UiUtils.showMessageDialog(parent, MESSAGE, "Ontology Copilot",
                    javax.swing.JOptionPane.INFORMATION_MESSAGE));
        }
    }
}
