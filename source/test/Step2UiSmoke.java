package com.example.protege.copilot.ui;

import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.lang.reflect.Field;

/** Headless test of what Step 2 actually presents, independently of Protégé. */
public final class Step2UiSmoke {
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        SwingUtilities.invokeAndWait(() -> {
            try {
                CopilotContext ctx = new CopilotContext();
                InputsPanel panel = new InputsPanel(ctx, () -> { });
                JTabbedPane sections = get(panel, "step2Tabs", JTabbedPane.class);
                JTabbedPane editor = get(panel, "editorTabs", JTabbedPane.class);
                JList<?> list = get(panel, "artifactList", JList.class);

                check(sections.getTabCount() == 1, "Non-NeOn view should only show supporting material");
                check(editor.getTabCount() == 1, "No CQ tab should be shown without manual CQs");
                check(editor.getTitleAt(0).equals("Input content"), "Editor should label per-artifact content");

                panel.showNeonSetup();
                check(sections.getTabCount() == 2, "NeOn-GPT should show two distinct sections");
                check(sections.getTitleAt(0).contains("NeOn-GPT generation setup"), "Global setup should be separate");
                check(sections.getTitleAt(1).contains("ontology reuse"), "Supporting/reuse section should be separate");
                check(sections.getSelectedIndex() == 0, "Step 2 should open global method settings");

                InputArtifact reuse = new InputArtifact(InputType.ONTOLOGY_FRAGMENT,
                        "Research Core Vocabulary", "@prefix core: <http://example.org/> .");
                ctx.project().addInput(reuse);
                panel.syncListFromProject();
                list.setSelectedValue(reuse, true);
                check(editor.getTabCount() == 1, "An ontology reuse input must not show Classification");
                JTextArea content = get(panel, "contentArea", JTextArea.class);
                content.setText("core:ResearchProject a owl:Class .");
                panel.commitCurrent();
                check(reuse.content().contains("ResearchProject"), "Reuse content editor must be saved");

                InputArtifact cqs = new InputArtifact(InputType.COMPETENCY_QUESTIONS,
                        "Manual questions", "");
                ctx.project().addInput(cqs);
                panel.syncListFromProject();
                list.setSelectedValue(cqs, true);
                check(editor.getTabCount() == 1, "Manual CQ without text must not display classification");
                javax.swing.JLabel banner = get(panel, "listBanner", javax.swing.JLabel.class);
                content.setText("Who is the project lead?\nWhich grant funds the project?");
                check(banner.getText().contains("2 questions"),
                        "the banner follows the typed CQs, not 'added an empty input': " + banner.getText());
                check(editor.getTabCount() == 1, "NeOn-GPT must not classify manually supplied CQs");

                panel.setNeonMode(false);
                panel.setOntogeniaMode(true);
                check(sections.getTabCount() == 1, "Ontogenia must open supporting-input editor");
                javax.swing.JComboBox<?> kinds = get(panel, "typeBox", javax.swing.JComboBox.class);
                java.util.Set<Object> offered = new java.util.HashSet<>();
                for (int i = 0; i < kinds.getItemCount(); i++) offered.add(kinds.getItemAt(i));
                // Since 0.9.31 only what Ontogenia reads: its prompts never used documentation.
                check(offered.contains(InputType.COMPETENCY_QUESTIONS) && offered.contains(InputType.USER_STORIES)
                        && offered.contains(InputType.DESIGN_PATTERNS) && !offered.contains(InputType.DOMAIN_DOCUMENT)
                        && !offered.contains(InputType.DB_SCHEMA), "Ontogenia kinds: CQs, user stories, patterns");
                javax.swing.JTextArea hint = get(panel, "methodHint", javax.swing.JTextArea.class);
                check(hint.getText().contains("User story is optional"),
                        "Ontogenia Step 2 must say the user story is optional");
                panel.setOntogeniaMode(false);
                check(hint.getText().startsWith("Supporting material"),
                        "Switching methods must restore the generic supporting-input hint");
                panel.setNeonMode(false);
                check(sections.getTabCount() == 1, "Direct NL->OWL hides global NeOn-GPT settings");
                check(editor.getTabCount() == 1, "No CQ classification tab, for any method");
                list.setSelectedValue(reuse, true);
                check(editor.getTabCount() == 1, "Ontology input: content only");

                panel.setNeonMode(true);
                list.setSelectedValue(cqs, true);
                check(editor.getTabCount() == 1, "Re-enabling NeOn-GPT hides manual-CQ classification");
                check(ctx.project().neonPersona().isEmpty(), "The setup is optional and separate from reuse");
                System.out.println("STEP 2 UI SEPARATION / CLASSIFICATION SMOKE PASSED");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static <T> T get(Object object, String name, Class<T> type) throws Exception {
        Field f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return type.cast(f.get(object));
    }
}
