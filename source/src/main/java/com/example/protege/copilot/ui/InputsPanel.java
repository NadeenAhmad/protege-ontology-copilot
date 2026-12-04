package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.OntologyFragmentReader;
import com.example.protege.copilot.model.InputArtifact;
import com.example.protege.copilot.model.InputType;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.io.File;
import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Where the user supplies the material the Copilot reasons over: competency
 * questions, user stories, relational schemas, ontologies to reuse, and any
 * supporting documentation.
 *
 * Each artifact carries the user's own explanation of what it is and how it should
 * be used, which is passed through to the model verbatim. That field does real
 * work: the same schema could be the structure to mirror or the legacy shape to
 * escape, and only the user knows which.
 */
final class InputsPanel extends JPanel {

    /** Refuse to slurp a file large enough to wedge the UI or a prompt. */
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    /** Below this width the list stacks above the editor instead of beside it. */
    private static final int NARROW_WIDTH = 620;
    /** Since 0.9.30: the list's height when list and editor are stacked (its buttons and a few rows). */
    static final int STACKED_LIST_HEIGHT = 170;

    private final CopilotContext context;
    private final Runnable onInputsChanged;

    private final DefaultListModel<InputArtifact> listModel = new DefaultListModel<>();
    private final JList<InputArtifact> artifactList = new JList<>(listModel);

    private final JComboBox<InputType> typeBox = new JComboBox<>(InputType.values());
    private final JTextField nameField = new JTextField();
    private final JTextArea contentArea = UiUtils.textArea(12);
    /** Design patterns are OWL: shown dark and highlighted instead of in the plain text box. */
    private final CodeView codeView = new CodeView();
    private final java.awt.CardLayout contentCards = new java.awt.CardLayout();
    private final JPanel contentHolder = new JPanel(contentCards);
    private boolean codeShown;
    private final JTextArea explanationArea = UiUtils.textArea(4);
    private final JTextArea neonPersonaArea = UiUtils.textArea(4);
    private final JTextArea neonKeywordsArea = UiUtils.textArea(3);
    private final JTextArea neonExamplesArea = UiUtils.textArea(7);
    /** Since 0.9.31 it wraps (a label cut it off: "One question per line. These drive scope an..."). */
    private final JTextArea typeHint = UiUtils.hint(" ");
    /** Since 0.9.31 the content box says what goes in it ("CQs (one per line)"); it was "Content". */
    private final JLabel contentLabel = new JLabel("Content");
    private final JButton inspectButton = new JButton("Inspect ontology");
    /** v0.9.5: keep only the module of the terms NeOn-GPT needs from a large reuse ontology. */
    private final JButton moduleButton = new JButton("Keep only the terms I need…");
    private final JButton suggestSetupButton = new JButton("Suggest from Purpose & scope…");
    /** v0.9.6: search LOV, OLS and common vocabularies for terms to reuse. */
    private final JButton reuseSearchButton = new JButton("Find terms to reuse…");
    private java.util.function.Consumer<InputsPanel> reuseSearchAction = panel ->
            UiUtils.showMessageDialog(this, "Reuse search is not available here.");
    private final JLabel keywordCount = new JLabel(" ");

    private InputArtifact current;
    private boolean suppressSync;
    private final JSplitPane split;
    private final java.awt.CardLayout editorCardLayout = new java.awt.CardLayout();
    private final JPanel editorCards = new JPanel(editorCardLayout);
    private int appliedOrientation = -1;
    // Separate whole-run method settings from the editor for one selected input.
    // They are not three equal kinds of per-artifact content.
    private final javax.swing.JTabbedPane step2Tabs = new javax.swing.JTabbedPane();
    private final javax.swing.JTabbedPane editorTabs = new javax.swing.JTabbedPane();
    private JComponent neonSetupPanel;
    private boolean neonMode;
    private boolean ontogeniaMode;
    private JTextArea methodHint;
    private final JButton patternButton = new JButton("Load pattern files…");
    private final JButton patternSearchButton = new JButton("Search ODP patterns…");
    /** Click (not hover: a tooltip vanishes too soon) for the accepted pattern formats. */
    private final JLabel patternFormats = UiUtils.infoIcon("Ontogenia inputs and pattern formats",
            ONTOGENIA_FORMATS);
    /** Ontogenia's suggested patterns, installed by the workspace; empty in tests. */
    private final JPanel suggestionsSlot = new JPanel(new BorderLayout());
    /** The "Supporting inputs / ontology reuse" tab (hint, list and editor, Ontogenia's suggestions). */
    private JPanel supportingTab;
    private UiUtils.FillOrScrollPanel page;
    private final JButton addButton = new JButton("Add…");
    private static final String PICK_HINT = "Select an input on the left to edit it, or click Add… to add one.";
    private javax.swing.JTextArea pickHint;

    /** v0.9.16: a target for the guided tour. */
    JButton addButton() { return addButton; }
    /** Since 0.9.33: marked red when the schema in it can't be read. */
    JList<InputArtifact> inputList() { return artifactList; }
    private final JButton loadButton = new JButton("Load file…");
    /** "What this is, and how the Copilot should use it": not used by Ontogenia's prompts. */
    private JPanel explanationSection;
    private JTextArea emptyPrompt;

    private static final String SUPPORTING_HINT =
            "Supporting material (optional): select an input to edit its content and "
            + "reuse instructions. CQ classification is shown only for a selected "
            + "manually supplied CQ input in non-NeOn methods. NeOn-GPT generates "
            + "its own CQs; inspect those under Review changes.";

    private static final String ONTOGENIA_HINT =
            "Ontogenia: Competency questions and Design patterns are required; a User story is "
            + "optional. Patterns: tick suggested ones and Add, \"Search ODP patterns…\", or load "
            + "OWL / pattern-CSV files with \"Load pattern files…\". Click ⓘ for the accepted formats.";

    private static final String ONTOGENIA_DETAILS =
            "<html>Click the ⓘ next to the pattern buttons for the accepted formats.</html>";

    static final String ONTOGENIA_FORMATS =
            "Ontogenia fills its prompt from these inputs.\n\n"
            + "Competency questions (required): one question per line. One input per theme if you "
            + "want grouped generation.\n\n"
            + "Design patterns (required), in any of these forms:\n"
            + "• Suggested design patterns: patterns that fit your CQs, by keyword match (as in "
            + "eXtreme Design) or by the model, as chosen above them (Suggest by). Tick the ones you want and click "
            + "Add ticked.\n"
            + "• Search ODP patterns…: the 130+ readable content patterns of the ODPA repository "
            + "(github.com/odpa/patterns-repository), searchable by name, intent, domain or "
            + "competency question. A pattern is downloaded over HTTPS when you add it.\n"
            + "• Load pattern files…: OWL files in any syntax the OWL API reads: RDF/XML (.owl, "
            + ".rdf), Turtle (.ttl), OWL/XML or functional syntax. Each file is one pattern, named "
            + "after the file.\n"
            + "• Load pattern files… also reads a pattern table: a CSV with the columns Name, "
            + "Information and Pattern_owl, one pattern per row, the pattern's OWL in Pattern_owl. "
            + "Each row is one pattern.\n"
            + "Every pattern is sent in every call, so large patterns make every call larger.\n\n"
            + "User story (optional): the scenario. Without one, the description in Purpose & scope "
            + "is used.\n\n"
            + "Click \"Add CQ or user story…\" for CQs or a user story, then type or paste on the right.";
    private JPanel listSide;
    private JScrollPane listScroll;
    private JComponent emptyState;
    /** Under the list: "✓ Added …" right after an add, else how many inputs there are. */
    private final JLabel listBanner = new JLabel(" ");

    InputsPanel(CopilotContext context, Runnable onInputsChanged) {
        this.context = context;
        this.onInputsChanged = onInputsChanged == null ? () -> { } : onInputsChanged;

        setLayout(new BorderLayout());
        setBorder(new EmptyBorder(10, 10, 10, 10));

        // Since 0.9.27 the editor is hidden, not greyed out, until an input is selected.
        editorCards.add(buildEditorSide(), "editor");
        javax.swing.JTextArea pick = UiUtils.hint(PICK_HINT);
        pickHint = pick;
        JPanel empty = new JPanel(new BorderLayout());
        empty.setBorder(new EmptyBorder(12, 12, 12, 12));
        empty.add(pick, BorderLayout.NORTH);
        editorCards.add(empty, "empty");
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                buildListSide(), editorCards);
        split.setDividerSize(7);
        split.setBorder(null);

        JPanel supportingInputs = new JPanel(new BorderLayout(0, 6));
        supportingTab = supportingInputs;
        methodHint = UiUtils.hint(SUPPORTING_HINT);
        supportingInputs.add(methodHint, BorderLayout.NORTH);
        supportingInputs.add(split, BorderLayout.CENTER);
        // Since 0.9.28 Ontogenia's suggested patterns sit under the inputs, not above them: they
        // grow while CQs are typed, and above the editor they pushed the text out of sight.
        suggestionsSlot.setBorder(javax.swing.BorderFactory.createCompoundBorder(
                javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0,
                        javax.swing.UIManager.getColor("Separator.foreground") == null ? java.awt.Color.LIGHT_GRAY
                                : javax.swing.UIManager.getColor("Separator.foreground")),
                new EmptyBorder(8, 0, 0, 0)));
        suggestionsSlot.setVisible(false);
        supportingInputs.add(suggestionsSlot, BorderLayout.SOUTH);
        step2Tabs.addTab("Supporting inputs / ontology reuse", supportingInputs);
        step2Tabs.setToolTipTextAt(0,
                "Edit individual supporting documents, schemas or ontology fragments");
        neonSetupPanel = createNeonSetup();
        // Scroll the whole step in a short dock instead of crushing the list and editor.
        // Since 0.9.26 the page itself scrolls only below 260 px: above that each tab scrolls on its
        // own, so a laptop-sized window no longer shows two scroll bars side by side.
        javax.swing.JScrollPane pageScroll = UiUtils.pageScroll(step2Tabs, 260);
        page = (UiUtils.FillOrScrollPanel) pageScroll.getViewport().getView();
        page.setNeeded(this::neededHeight);
        step2Tabs.addChangeListener(event -> page.revalidate());
        add(pageScroll, BorderLayout.CENTER);

        // Protege views are frequently docked in a narrow column. Side-by-side needs
        // real width to work; below that threshold the list goes above the editor
        // instead, which is far more usable than a 20-character-wide list.
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                applyResponsiveLayout();
            }
        });

        syncListFromProject();
        setEditorEnabled(false);
        refreshTypeHint();
        configureNeonInputs();
    }


    /**
     * Since 0.9.29: with NeOn-GPT and Direct NL→OWL everything on this step is optional, and the tab titles say so
     * (the grey hint inside was the only place, and nobody read it).
     */
    private boolean optionalInputs;

    void setOptionalInputs(boolean optional) {
        optionalInputs = optional;
        if (!ontogeniaMode) {
            int supporting = step2Tabs.getTabCount() - 1;
            if (supporting >= 0) step2Tabs.setTitleAt(supporting, supportingTitle());
        }
    }

    /** Since 0.9.31 the title says what the method takes (it said "ontology reuse" for every method). */
    private String supportingTitle() {
        String title;
        switch (method) {
            case "Direct NL→OWL": title = "Supporting inputs"; break;
            case "NeOn-GPT": title = "Ontologies to reuse and documents"; break;
            case "RIGOR-Lite": title = "Schema and supporting inputs"; break;
            default: title = "Supporting inputs / ontology reuse";
        }
        return title + (optionalInputs ? " (optional)" : "");
    }

    /**
     * NeOn-specific settings apply to the entire generation run. A different
     * method sees only the supporting inputs editor; generated CQs are never
     * presented as manually supplied inputs.
     */
    void setNeonMode(boolean enabled) {
        neonMode = enabled;
        int index = step2Tabs.indexOfComponent(neonSetupPanel);
        if (enabled && index < 0) {
            step2Tabs.insertTab("NeOn-GPT generation setup (optional)", null, neonSetupPanel,
                    "Optional persona, keywords and examples for the entire NeOn-GPT run", 0);
        } else if (!enabled && index >= 0) {
            step2Tabs.remove(index);
            step2Tabs.setSelectedIndex(0);
        }
    }

    /**
     * Ontogenia needs CQs and design patterns, and patterns live in files: say which
     * input fills which part of its prompt, offer a multi-file pattern picker, and
     * read OWL files as patterns rather than as ontologies to reuse.
     */
    void setOntogeniaMode(boolean enabled) {
        ontogeniaMode = enabled;
        methodHint.setText(enabled ? ONTOGENIA_HINT : SUPPORTING_HINT);
        methodHint.setToolTipText(enabled ? ONTOGENIA_DETAILS : null);
        // With the suggestions panel, its own Search and Load buttons are the place for patterns.
        boolean suggested = suggestionsSlot.getComponentCount() > 0;
        suggestionsSlot.setVisible(enabled && suggested);
        page.setMinHeight(enabled && suggested ? 700 : 260);
        patternButton.setVisible(enabled && !suggested);
        patternSearchButton.setVisible(enabled && !suggested);
        patternFormats.setVisible(enabled && !suggested);
        if (enabled && !java.awt.GraphicsEnvironment.isHeadless()) {
            com.example.protege.copilot.analysis.PatternCatalogue.prefetch();
        }
        // Ontogenia: CQs and user stories are typed in, patterns come from "Load pattern
        // files…", and its prompts do not use the per-input note.
        addButton.setText(enabled ? "Add CQ or user story…" : "Add…");
        if (pickHint != null) {
            pickHint.setText(enabled ? "Select an input on the left to edit it, or click \"Add CQ or user story…\"."
                    : PICK_HINT);
        }
        refreshKinds();
        int supporting = step2Tabs.getTabCount() - 1;
        if (supporting >= 0) {
            step2Tabs.setTitleAt(supporting, enabled ? "Ontogenia inputs" : supportingTitle());
        }
        loadButton.setVisible(!enabled);
        refreshReuseSearch();
        refreshTypeHint();
        if (explanationSection != null) {
            explanationSection.setVisible(!enabled);
        }
        if (emptyPrompt != null) {
            emptyPrompt.setText(enabled ? ONTOGENIA_EMPTY : GENERIC_EMPTY);
        }
        revalidate();
    }

    /** The kinds Ontogenia uses; any other kind an existing input has is still shown for it. */
    private static final InputType[] ONTOGENIA_KINDS = {InputType.COMPETENCY_QUESTIONS,
            InputType.DESIGN_PATTERNS, InputType.USER_STORIES};

    /** The method approved in step 1 (its name, e.g. "Direct NL→OWL"), or "" before one is approved. */
    private String method = "";

    /**
     * Since 0.9.31: step 2 offers only what the approved method reads. Direct NL→OWL offered
     * ontologies to reuse, NeOn-GPT offered CQs (it writes its own) and Ontogenia offered documents, and none of them
     * used them.
     */
    void setMethod(String approvedMethod) {
        method = approvedMethod == null ? "" : approvedMethod;
        refreshKinds();
        refreshReuseSearch();
        if (!ontogeniaMode) {
            int supporting = step2Tabs.indexOfComponent(supportingTab);
            if (supporting >= 0) step2Tabs.setTitleAt(supporting, supportingTitle());
        }
        refreshListLabels();
    }

    /** The kinds of input each method reads (what its prompt or pipeline uses). */
    static InputType[] kindsFor(String method) {
        switch (method == null ? "" : method) {
            case "Direct NL→OWL":
                return new InputType[]{InputType.COMPETENCY_QUESTIONS, InputType.USER_STORIES,
                        InputType.DOMAIN_DOCUMENT};
            case "NeOn-GPT":
                return new InputType[]{InputType.ONTOLOGY_FRAGMENT, InputType.DOMAIN_DOCUMENT,
                        InputType.USER_STORIES};
            case "RIGOR-Lite":
                return new InputType[]{InputType.DB_SCHEMA, InputType.DOMAIN_DOCUMENT, InputType.USER_STORIES,
                        InputType.ONTOLOGY_FRAGMENT};
            case "Ontogenia":
                return ONTOGENIA_KINDS.clone();
            default:
                return InputType.values();
        }
    }

    /**
     * Since 0.9.33: "Find terms to reuse…" only where an ontology to reuse is read: NeOn-GPT and RIGOR-Lite (Direct
     * NL→OWL ignores ontologies to reuse; Ontogenia uses design patterns instead).
     */
    void refreshReuseSearch() {
        reuseSearchButton.setVisible(!ontogeniaMode && ("NeOn-GPT".equals(method) || "RIGOR-Lite".equals(method)));
    }

    /** Package-private for tests. */
    JButton reuseSearchButton() { return reuseSearchButton; }

    /** Since 0.9.33: the kinds offered now, with what the user ticked in step 1 first. */
    InputType[] offeredKinds() {
        java.util.List<InputType> first = new java.util.ArrayList<>();
        java.util.List<InputType> rest = new java.util.ArrayList<>();
        for (InputType kind : ontogeniaMode ? ONTOGENIA_KINDS : kindsFor(method)) {
            (context.project().requirements().has(kind) ? first : rest).add(kind);
        }
        first.addAll(rest);
        return first.toArray(new InputType[0]);
    }

    /** Since 0.9.33: the kinds the approved method can't run without; every other kind is optional for it. */
    static java.util.Set<InputType> requiredKinds(String method) {
        if ("RIGOR-Lite".equals(method)) return java.util.EnumSet.of(InputType.DB_SCHEMA);
        if ("Ontogenia".equals(method)) return java.util.EnumSet.of(InputType.COMPETENCY_QUESTIONS, InputType.DESIGN_PATTERNS);
        return java.util.EnumSet.noneOf(InputType.class);
    }

    /** Since 0.9.33: "User stories (optional)" when the approved method can do without it. */
    static String kindText(InputType kind, String method) {
        if (kind == null) return "";
        boolean optional = method != null && !method.isEmpty() && !requiredKinds(method).contains(kind);
        return kind.label() + (optional ? " (optional)" : "");
    }

    /** A kind with its text, for the Add… chooser. */
    static final class KindChoice {
        final InputType kind;
        final String text;

        KindChoice(InputType kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** True when the approved method reads this kind (always true before a method is approved). */
    boolean usedByMethod(InputType kind) {
        return java.util.Arrays.asList(kindsFor(method)).contains(kind);
    }

    /** What the content box is called for this kind. */
    static String contentLabelFor(InputType kind) {
        if (kind == null) return "Content";
        switch (kind) {
            case COMPETENCY_QUESTIONS: return "CQs (one per line)";
            case USER_STORIES: return "User stories";
            case DB_SCHEMA: return "Schema";
            case ONTOLOGY_FRAGMENT: return "Ontology";
            case DESIGN_PATTERNS: return "Pattern";
            default: return "Text";
        }
    }

    /** An automatic name: the kind and a number ("Competency questions 2"). */
    private String automaticName(InputType kind) {
        int same = 0;
        for (InputArtifact input : context.project().inputs()) if (input.type() == kind) same++;
        return kind.label() + " " + (same + 1);
    }

    private void refreshKinds() {
        boolean was = suppressSync;
        suppressSync = true;
        try {
            InputType selected = current != null ? current.type() : (InputType) typeBox.getSelectedItem();
            java.util.List<InputType> kinds = new java.util.ArrayList<>(java.util.Arrays.asList(offeredKinds()));
            if (selected != null && !kinds.contains(selected)) {
                kinds.add(selected);
            }
            typeBox.removeAllItems();
            for (InputType kind : kinds) {
                typeBox.addItem(kind);
            }
            if (selected != null) {
                typeBox.setSelectedItem(selected);
            }
        } finally {
            suppressSync = was;
        }
    }

    private static final String GENERIC_EMPTY = "No inputs yet.\n\n"
            + "Click Add… to type one in, or Load file… to read one from disk.";

    private static final String ONTOGENIA_EMPTY = "No inputs yet.\n\n"
            + "Click \"Add CQ or user story…\" to type competency questions or a user story. "
            + "For the design patterns, \"Search ODP patterns…\" or \"Load pattern files…\".";

    /** Ontogenia's typed inputs: competency questions or a user story. */
    private void addOntogeniaText() {
        // Since 0.9.33: "User stories (optional)": Ontogenia needs CQs, a user story only helps.
        KindChoice[] kinds = {new KindChoice(InputType.COMPETENCY_QUESTIONS, kindText(InputType.COMPETENCY_QUESTIONS, "Ontogenia")),
                new KindChoice(InputType.USER_STORIES, kindText(InputType.USER_STORIES, "Ontogenia"))};
        Object choice = UiUtils.showInputDialog(this,
                "Competency questions or a user story?", "Add CQ or user story",
                JOptionPane.PLAIN_MESSAGE, null, kinds, kinds[0]);
        if (choice != null) {
            addArtifact(((KindChoice) choice).kind, null, null);
        }
    }

    /** The method's own setup is distinct from input-specific content. */
    void showNeonSetup() {
        setNeonMode(true);
        step2Tabs.setSelectedComponent(neonSetupPanel);
    }

    /**
     * Rebuilds the list from the project.
     *
     * The list used to be populated only by {@link #addArtifact}, so any input the
     * project already held - restored state, or anything added while this panel was
     * not the one doing the adding - was invisible, and the editor beside it stayed
     * greyed out with nothing to select. That reads as "the inputs are not
     * clickable", because there is genuinely nothing to click.
     */
    void syncListFromProject() {
        InputArtifact previouslySelected = artifactList.getSelectedValue();
        listModel.clear();
        for (InputArtifact artifact : context.project().inputs()) {
            listModel.addElement(artifact);
        }
        if (previouslySelected != null && listModel.contains(previouslySelected)) {
            artifactList.setSelectedValue(previouslySelected, true);
        }
        updateEmptyState();
    }

    /** Swaps the list for a "click Add…" prompt when there is nothing in it. */
    private void updateEmptyState() {
        boolean empty = listModel.isEmpty();
        emptyState.setVisible(empty);
        listScroll.setVisible(!empty);
        listBanner.setText(empty ? " " : listModel.getSize() + " input"
                + (listModel.getSize() == 1 ? "" : "s") + " added · select one to view or remove it");
        if (empty) {
            current = null;
            clearEditor();
            setEditorEnabled(false);
        }
        listSide.revalidate();
        listSide.repaint();
    }

    /** Side-by-side when there is room, stacked when there is not. */
    private void applyResponsiveLayout() {
        int width = getWidth();
        if (width <= 0) {
            return;
        }
        int wanted = width < NARROW_WIDTH
                ? JSplitPane.VERTICAL_SPLIT : JSplitPane.HORIZONTAL_SPLIT;
        if (wanted == appliedOrientation) {
            return;   // Orientation unchanged; leave any divider the user has dragged.
        }
        appliedOrientation = wanted;
        split.setOrientation(wanted);
        // Absolute pixels, not the double form: setDividerLocation(double) is
        // silently ignored until the pane has been laid out, which left the list
        // column stuck at a sliver.
        if (wanted == JSplitPane.VERTICAL_SPLIT) {
            // Since 0.9.30: stacked, the list on top keeps a fixed, modest height and every extra
            // pixel goes to the editor below. It took 30% of the height measured when the layout switched, so on a
            // shorter dock the editor's Content box was squeezed to nothing and CQs could not be typed.
            split.setResizeWeight(0d);
            split.setDividerLocation(STACKED_LIST_HEIGHT);
        } else {
            split.setResizeWeight(0.3d);
            split.setDividerLocation(Math.max(260, (int) (width * 0.38d)));
        }
        split.revalidate();
    }

    // --------------------------------------------------------------- left side

    private JPanel buildListSide() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(new EmptyBorder(0, 0, 0, 8));

        artifactList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        artifactList.setCellRenderer(new AttachmentRenderer(this::notUsedNote));
        artifactList.setFixedCellHeight(-1);
        javax.swing.JPopupMenu rowMenu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem removeItem = new javax.swing.JMenuItem("Remove");
        removeItem.addActionListener(event -> removeSelected());
        rowMenu.add(removeItem);
        artifactList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent event) { menu(event); }
            @Override public void mouseReleased(java.awt.event.MouseEvent event) { menu(event); }
            private void menu(java.awt.event.MouseEvent event) {
                if (!event.isPopupTrigger()) return;
                int row = artifactList.locationToIndex(event.getPoint());
                if (row < 0 || !artifactList.getCellBounds(row, row).contains(event.getPoint())) return;
                artifactList.setSelectedIndex(row);
                rowMenu.show(artifactList, event.getX(), event.getY());
            }
        });
        artifactList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                loadSelected();
            }
        });
        listScroll = UiUtils.scroll(artifactList);

        JTextArea prompt = UiUtils.hint(GENERIC_EMPTY);
        emptyPrompt = prompt;
        emptyState = new JPanel(new BorderLayout());
        emptyState.setBorder(javax.swing.BorderFactory.createLineBorder(UiUtils.HAIRLINE));
        ((JPanel) emptyState).add(prompt, BorderLayout.NORTH);

        JPanel stack = new JPanel(new BorderLayout());
        stack.add(listScroll, BorderLayout.CENTER);
        stack.add(emptyState, BorderLayout.NORTH);
        listBanner.setBorder(new EmptyBorder(0, 0, 4, 0));
        listBanner.setForeground(new java.awt.Color(30, 110, 60));
        stack.add(listBanner, BorderLayout.SOUTH);
        panel.add(stack, BorderLayout.CENTER);

        JButton removeButton = new JButton("Remove selected");
        removeButton.setToolTipText("Remove the input selected in the list above");
        addButton.addActionListener(event -> {
            if (ontogeniaMode) {
                addOntogeniaText();
            } else {
                addArtifact(null, null, null);
            }
        });
        loadButton.addActionListener(event -> loadFromFile());
        removeButton.addActionListener(event -> removeSelected());
        patternButton.addActionListener(event -> addPatternFiles());
        patternButton.setToolTipText("OWL files (one pattern each) or a pattern CSV (Name, Information, Pattern_owl)");
        patternButton.setVisible(false);
        patternSearchButton.addActionListener(event -> searchPatterns());
        patternSearchButton.setToolTipText("Search the ODPA content patterns and add the ones you pick");
        patternSearchButton.setVisible(false);
        patternFormats.setVisible(false);

        JPanel buttons = new JPanel(new BorderLayout());
        // Since 0.9.33: "Find terms to reuse…" sits with Add… and Load file…, since it adds a new input
        // like them (it was under the selected input, under any kind, and looked like it acted on that input).
        buttons.add(UiUtils.row(addButton, loadButton, reuseSearchButton, removeButton), BorderLayout.CENTER);
        buttons.add(UiUtils.row(patternSearchButton, patternButton, patternFormats), BorderLayout.SOUTH);
        // Since 0.9.28 the buttons sit under the heading, above the list: below it, a laptop-sized window hid
        // "Add CQ or user story…" under the fold while the list told people to click it.
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(UiUtils.heading("Inputs"), BorderLayout.NORTH);
        top.add(buttons, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        panel.setMinimumSize(new Dimension(140, 160));
        listSide = panel;
        return panel;
    }

    // -------------------------------------------------------------- right side

    private JPanel buildEditorSide() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));

        UiUtils.FormBuilder builder = new UiUtils.FormBuilder();
        builder.add("Kind", typeBox, false);
        // Since 0.9.33: kinds the approved method can do without say "(optional)". The look and
        // feel's own renderer draws it, given the text instead of the kind.
        @SuppressWarnings({"unchecked", "rawtypes"})
        javax.swing.ListCellRenderer raw = typeBox.getRenderer();
        typeBox.setRenderer((list, value, index, selected, focused) -> raw.getListCellRendererComponent(
                list, value == null ? "" : kindText(value, method), index, selected, focused));
        builder.addWide(typeHint);
        // Since 0.9.31: no Name field. People typed their CQs into it, because it sat above the box
        // they belong in. Inputs are named automatically ("Competency questions 1", or the file or pattern name).

        JPanel top = builder.build();
        panel.add(top, BorderLayout.NORTH);

        JPanel middle = new JPanel(new BorderLayout(0, 4));
        middle.add(contentLabel, BorderLayout.NORTH);
        javax.swing.JScrollPane codeScroll = UiUtils.scroll(codeView);
        codeScroll.getViewport().setBackground(CodeView.BACKGROUND);
        // A pattern is long: show a good part of it, the rest scrolls.
        codeScroll.setPreferredSize(new Dimension(300, 280));
        contentHolder.setMinimumSize(new Dimension(120, 160));
        contentHolder.add(UiUtils.scroll(contentArea), "text");
        contentHolder.add(codeScroll, "code");
        middle.add(contentHolder, BorderLayout.CENTER);
        codeView.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { sync(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { sync(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { }
            private void sync() {
                if (!suppressSync && current != null && codeShown) {
                    commitCurrent();
                }
            }
        });

        JPanel explanation = new JPanel(new BorderLayout(0, 4));
        explanationSection = explanation;
        JPanel explanationHeader = new JPanel(new BorderLayout());
        // Since 0.9.33: every optional field says so.
        explanationHeader.add(new JLabel("What this is, and how the Copilot should use it (optional)"),
                BorderLayout.NORTH);
        explanationHeader.add(UiUtils.hint(
                "Passed to the model verbatim. Say whether this is authoritative, a draft, "
                + "something to migrate away from, or only background."), BorderLayout.CENTER);
        explanation.add(explanationHeader, BorderLayout.NORTH);
        explanation.add(UiUtils.scroll(explanationArea), BorderLayout.CENTER);
        explanation.setPreferredSize(new Dimension(400, 130));

        JSplitPane vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT, middle, explanation);
        vertical.setResizeWeight(0.66d);
        vertical.setDividerSize(7);
        vertical.setBorder(null);
        // Without minimums the Content box collapses to zero height in a narrow
        // Protege dock, leaving a form with nowhere to type.
        UiUtils.protectSplit(vertical, 110, 80);

        editorTabs.addTab("Input content", vertical);
        panel.add(editorTabs, BorderLayout.CENTER);

        inspectButton.addActionListener(event -> inspectOntology());
        moduleButton.addActionListener(event -> {
            commitCurrent();
            if (current != null && current.type() == InputType.ONTOLOGY_FRAGMENT) moduleAction.accept(this, current);
        });
        moduleButton.setToolTipText("<html><p style='width:320px'>NeOn-GPT sends at most 10,000 "
                + "characters of each ontology to reuse (12,000 in total) and cuts off the rest. Pick the "
                + "terms you need; the Copilot keeps the part of the ontology that defines them (an OWLAPI "
                + "⊥-module: the terms with their superclasses) with labels and comments.</p></html>");
        JPanel actions = new JPanel(new BorderLayout());
        reuseSearchButton.addActionListener(event -> reuseSearchAction.accept(this));
        reuseSearchButton.setToolTipText("<html><p style='width:320px'>Search Linked Open Vocabularies, "
                + "the EBI Ontology Lookup Service and a built-in list of common vocabularies for existing "
                + "terms, tick the ones that fit, and add them as an ontology to reuse. Only the search "
                + "words are sent. Your own excerpts (Add… / Load file…) work as before.</p></html>");
        actions.add(UiUtils.row(inspectButton, moduleButton), BorderLayout.CENTER);
        panel.add(actions, BorderLayout.SOUTH);

        typeBox.addActionListener(event -> {
            if (!suppressSync && current != null) {
                String text = contentText();
                current.setType((InputType) typeBox.getSelectedItem());
                suppressSync = true;
                showContent(text);
                suppressSync = false;
                refreshTypeHint();
                refreshListLabels();
                onInputsChanged.run();
            }
        });
        contentArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { syncContent(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { syncContent(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { syncContent(); }
            private void syncContent() {
                if (!suppressSync && current != null) {
                    commitCurrent();
                }
            }
        });
        return panel;
    }

    private JComponent createNeonSetup() {
        JPanel form = new JPanel();
        form.setLayout(new javax.swing.BoxLayout(form, javax.swing.BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(10, 10, 10, 10));
        form.add(UiUtils.heading("NeOn-GPT generation setup (optional)"));
        form.add(UiUtils.hint("All three fields are optional and apply to the whole run. Without "
                + "them NeOn-GPT uses a generic ontology-engineer role and takes its terms from the "
                + "Purpose & scope. NeOn-GPT writes its own competency questions (you review them during "
                + "the run). Ontologies to reuse go in the other tab, 'Ontologies to reuse and documents'."));
        suggestSetupButton.setToolTipText("<html><p style='width:300px'>One model call drafts a persona, "
                + "10-15 keywords and two or three examples from Purpose & scope. You see the draft "
                + "and choose what to keep; nothing is filled in without you.</p></html>");
        suggestSetupButton.addActionListener(event -> suggestAction.accept(this));
        JPanel suggestRow = UiUtils.row(suggestSetupButton);
        suggestRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        suggestRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        form.add(suggestRow);
        // Since 0.9.33: each field says "(optional)", not only the heading.
        addNeonField(form, "Domain expert persona (optional)",
                "Used in: the system prompt of every NeOn-GPT call. Example: \"You are a research-"
                + "information manager who has modelled projects, grants and researchers with CERIF.\"",
                neonPersonaArea, 95, null);
        addNeonField(form, "Domain keywords or key phrases, comma-separated (optional)",
                "Used in: stage 1 (requirements) and stage 2 (competency questions). 10-15 terms "
                + "from your domain, e.g. Project, Researcher, Grant, Funder, Publication.",
                neonKeywordsArea, 90, keywordCount);
        addNeonField(form, "Few-shot examples (optional; illustrations, not required CQs)",
                "Used in: stage 2 (CQs) and stage 3 (entity extraction), as illustrations only. "
                + "E.g. \"Which researcher leads a project? → Researcher – leads – Project\".",
                neonExamplesArea, 165, null);
        // BoxLayout lines children up by their alignment: give them all the left edge.
        for (Component child : form.getComponents()) {
            if (child instanceof JComponent) ((JComponent) child).setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        return UiUtils.scroll(form);
    }

    private static void addNeonField(JPanel form, String title, String usage, JTextArea area,
                                     int height, JLabel status) {
        JPanel block = new JPanel(new BorderLayout(0, 3));
        block.setBorder(new EmptyBorder(12, 0, 2, 0));
        JPanel head = new JPanel(new BorderLayout(0, 1));
        head.add(new JLabel(title), BorderLayout.NORTH);
        JTextArea note = UiUtils.hint(usage);
        head.add(note, BorderLayout.CENTER);
        block.add(head, BorderLayout.NORTH);
        JScrollPane scroll = UiUtils.scroll(area);
        scroll.setPreferredSize(new Dimension(380, height));
        block.add(scroll, BorderLayout.CENTER);
        if (status != null) {
            status.setForeground(UiUtils.MUTED);
            block.add(status, BorderLayout.SOUTH);
        }
        block.setAlignmentX(Component.LEFT_ALIGNMENT);
        block.setMaximumSize(new Dimension(Integer.MAX_VALUE, height + 90));
        form.add(block);
    }

    private void refreshKeywordCount() {
        int count = 0;
        for (String keyword : neonKeywordsArea.getText().split("[,;\n]")) if (!keyword.trim().isEmpty()) count++;
        keywordCount.setText(count == 0 ? "No keywords (optional)."
                : count + " keyword" + (count == 1 ? "" : "s")
                  + (count < 10 ? ": 10-15 are recommended." : count > 15 ? ": 10-15 are recommended; "
                     + "more dilute the requirements stage." : "."));
    }

    // ---------------------------------------------- v0.9.5 NeOn-GPT input actions
    // The actions themselves live in NeonInputActions (they call the model and OWLAPI);
    // the workspace plugs them in, so this editor stays free of those dependencies.

    private java.util.function.Consumer<InputsPanel> suggestAction = panel ->
            UiUtils.showMessageDialog(this, "Suggestions are not available here.");
    private java.util.function.BiConsumer<InputsPanel, InputArtifact> moduleAction = (panel, input) ->
            UiUtils.showMessageDialog(this, "Module extraction is not available here.");

    void setNeonActions(java.util.function.Consumer<InputsPanel> suggest,
                        java.util.function.BiConsumer<InputsPanel, InputArtifact> module) {
        if (suggest != null) suggestAction = suggest;
        if (module != null) moduleAction = module;
    }

    /** Persona, keywords and examples as they are now. */
    String[] neonSetup() {
        return new String[]{neonPersonaArea.getText(), neonKeywordsArea.getText(), neonExamplesArea.getText()};
    }

    /** Replaces the given setup fields; null leaves a field as it is. */
    void applyNeonSetup(String persona, String keywords, String examples) {
        if (persona != null) neonPersonaArea.setText(persona.trim());
        if (keywords != null) neonKeywordsArea.setText(keywords.trim());
        if (examples != null) neonExamplesArea.setText(examples.trim());
    }

    void setReuseSearchAction(java.util.function.Consumer<InputsPanel> action) {
        if (action != null) reuseSearchAction = action;
    }

    /** Since 0.9.29: the button keeps changing while the model drafts the setup (it said "Suggesting…" throughout). */
    private Working suggestWorking;

    void setSuggestBusy(boolean busy) {
        if (busy) {
            if (suggestWorking == null) suggestWorking = Working.on(suggestSetupButton, Working.MODEL);
        } else {
            if (suggestWorking != null) suggestWorking.stop();
            suggestWorking = null;
            suggestSetupButton.setText("Suggest from Purpose & scope…");
            suggestSetupButton.setEnabled(true);
        }
    }

    /** Since 0.9.29: the button keeps changing while a large ontology is read. */
    private Working moduleWorking;

    void setModuleBusy(boolean busy) {
        if (busy && moduleWorking == null) {
            moduleWorking = Working.on(moduleButton, "Reading the ontology…", "Still reading…",
                    "Still reading; large ontologies take longer…");
        } else if (!busy && moduleWorking != null) {
            moduleWorking.stop();
            moduleWorking = null;
        }
        moduleButton.setEnabled(!busy && current != null && current.type() == InputType.ONTOLOGY_FRAGMENT);
    }

    /** Replaces an input's content and name, keeping the editor in step when it is shown. */
    void replaceInput(InputArtifact target, String name, String content) {
        target.setContent(content);
        target.setName(name);
        if (target == current) {
            suppressSync = true;
            nameField.setText(name);
            showContent(content);
            suppressSync = false;
        }
        listBanner.setText("✓ " + describeState(target));
        refreshListLabels();
        onInputsChanged.run();
    }

    /** Adds an input as if the user had added it. */
    void addInput(InputType type, String name, String content) {
        addArtifact(type, name, content);
    }

    private void configureNeonInputs() {
        neonPersonaArea.setText(context.project().neonPersona());
        neonKeywordsArea.setText(context.project().neonKeywords());
        neonExamplesArea.setText(context.project().neonFewShot());
        installNeonListener(neonPersonaArea, text -> context.project().setNeonPersona(text));
        installNeonListener(neonKeywordsArea, text -> context.project().setNeonKeywords(text));
        installNeonListener(neonExamplesArea, text -> context.project().setNeonFewShot(text));
        installNeonListener(neonKeywordsArea, text -> refreshKeywordCount());
        refreshKeywordCount();
    }

    private static void installNeonListener(JTextArea area, java.util.function.Consumer<String> save) {
        area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { update(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { update(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { update(); }
            private void update() { save.accept(area.getText()); }
        });
    }

    // ------------------------------------------------------------------ actions

    /** Adds a new artifact, optionally pre-filled (used by the file loader). */
    private void addArtifact(InputType presetType, String presetName, String presetContent) {
        InputType type = presetType;
        if (type == null) {
            InputType[] offered = offeredKinds();
            KindChoice[] choices = new KindChoice[offered.length];
            for (int i = 0; i < offered.length; i++) choices[i] = new KindChoice(offered[i], kindText(offered[i], method));
            Object choice = UiUtils.showInputDialog(this,
                    "What kind of input is this?", "Add input",
                    JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
            if (choice == null) {
                return;
            }
            type = ((KindChoice) choice).kind;
            // Patterns are files: go straight to the picker. Cancelling it falls
            // through to an empty input for pasting OWL instead.
            if (type == InputType.DESIGN_PATTERNS && addPatternFiles()) {
                return;
            }
        }
        commitCurrent();
        InputArtifact artifact = new InputArtifact(type,
                presetName == null || presetName.trim().isEmpty() ? automaticName(type) : presetName,
                presetContent == null ? "" : presetContent);
        context.project().addInput(artifact);
        context.log("input_added", "kind", type.label(), "name", artifact.name(),
                "characters", artifact.content().length());
        listModel.addElement(artifact);
        updateEmptyState();
        artifactList.setSelectedValue(artifact, true);
        onInputsChanged.run();
        context.reportStatus(describeAddition(artifact));
        listBanner.setText("✓ " + describeAddition(artifact));
        // Since 0.9.30: the cursor goes where the questions or text are typed, not into Name.
        if (presetContent == null || presetContent.isEmpty()) focusContent();
    }

    /** Puts the cursor in the content box and scrolls it into view. */
    void focusContent() {
        javax.swing.SwingUtilities.invokeLater(() -> {
            JComponent box = codeShown ? codeView : contentArea;
            contentHolder.scrollRectToVisible(new java.awt.Rectangle(0, 0, contentHolder.getWidth(),
                    Math.min(contentHolder.getHeight(), 120)));
            box.requestFocusInWindow();
        });
    }

    /** What the selected input holds now, kept current while it is edited. */
    private static String describeState(InputArtifact artifact) {
        if (artifact.type() == InputType.COMPETENCY_QUESTIONS) {
            int count = artifact.lineItemCount();
            return count == 0
                    ? "Competency questions: empty — paste one question per line."
                    : "Competency questions: " + count + " question" + (count == 1 ? "" : "s") + ".";
        }
        if (artifact.type() == InputType.DB_SCHEMA && !artifact.content().trim().isEmpty()) {
            try {
                com.example.protege.copilot.analysis.RigorSchema schema =
                        com.example.protege.copilot.analysis.RigorSchema.parse(artifact.content());
                return "Relational schema (" + schema.format() + "): " + schema.tables().size() + " tables, "
                        + schema.columnCount() + " columns, " + schema.foreignKeyCount() + " foreign keys"
                        + (schema.warnings().isEmpty() ? "." : "; " + schema.warnings().size()
                           + " note(s), e.g. " + schema.warnings().get(0));
            } catch (IllegalArgumentException e) {
                return "Relational schema: not readable as RIGOR JSON or SQL DDL: " + e.getMessage();
            }
        }
        String state = artifact.type().label() + ": " + (artifact.content().trim().isEmpty()
                && artifact.sourcePath().trim().isEmpty() ? "empty." : artifact.sizeLabel() + ".");
        if (artifact.type() == InputType.ONTOLOGY_FRAGMENT && artifact.content().length() > REUSE_LIMIT) {
            state += " NeOn-GPT sends only the first " + String.format(java.util.Locale.ROOT, "%,d", REUSE_LIMIT)
                    + " of its " + String.format(java.util.Locale.ROOT, "%,d", artifact.content().length())
                    + " characters; \"Keep only the terms I need…\" sends a focused module instead.";
        }
        return state;
    }

    /** Characters of one reuse input that NeOn-GPT sends (NeonGptGenerator.prepare). */
    static final int REUSE_LIMIT = 10_000;

    /** Says what landed, in the unit that matters for that kind of input. */
    private static String describeAddition(InputArtifact artifact) {
        if (artifact.type() == InputType.COMPETENCY_QUESTIONS) {
            int count = artifact.lineItemCount();
            return count == 0
                    ? "Added an empty competency-questions input — paste one question per line."
                    : "Added " + count + " competency question" + (count == 1 ? "" : "s") + ".";
        }
        return "Added " + artifact.type().label().toLowerCase(java.util.Locale.ROOT)
                + " (" + artifact.sizeLabel() + ").";
    }

    /**
     * Adds each chosen file as one "Ontology design patterns" input, read as text so
     * its OWL goes into Ontogenia's prompt verbatim.
     *
     * @return true if at least one file was added
     */
    boolean addPatternFiles() {
        File[] chosen = pickFiles("Load ontology design patterns (OWL files or a pattern CSV)", true);
        if (chosen.length == 0) {
            return false;
        }
        int added = 0;
        for (File file : chosen) {
            if (file == null || !file.isFile()) {
                continue;
            }
            if (file.length() > MAX_FILE_BYTES) {
                UiUtils.showMessageDialog(this, file.getName() + " is larger than "
                        + (MAX_FILE_BYTES / (1024 * 1024)) + " MB and was skipped.",
                        "File too large", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            try {
                addArtifact(InputType.DESIGN_PATTERNS, file.getName(), readText(file));
                if (current != null) {
                    current.setSourcePath(file.getAbsolutePath());
                }
                added++;
            } catch (IOException e) {
                UiUtils.showMessageDialog(this, "Could not read " + file.getName() + ":\n"
                        + e.getMessage(), "Cannot read file", JOptionPane.ERROR_MESSAGE);
            }
        }
        if (added > 0) {
            context.reportStatus("Added " + added + " design-pattern file" + (added == 1 ? "" : "s")
                    + " for Ontogenia.");
        }
        return added > 0;
    }

    /**
     * Since 0.9.30: the height the inputs tab needs before the page scrolls: the hint as wrapped now, the list and the
     * editor at their smallest (the Content box keeps room to type), and Ontogenia's suggestions as tall as they are.
     */
    int neededHeight() {
        if (supportingTab == null || step2Tabs.getSelectedComponent() != supportingTab) return 0;
        int tabHeader = 36;
        int height = tabHeader + methodHint.getPreferredSize().height + 6 + split.getMinimumSize().height;
        if (suggestionsSlot.isVisible()) height += suggestionsSlot.getPreferredSize().height + 6;
        return height;
    }

    /** Shows Ontogenia's suggested patterns under the inputs. */
    void setPatternSuggestions(JComponent suggestions) {
        suggestionsSlot.removeAll();
        suggestionsSlot.add(suggestions, BorderLayout.CENTER);
        setOntogeniaMode(ontogeniaMode);
    }

    /** Each downloaded pattern becomes one design-pattern input, its source in the note. */
    void addPickedPatterns(List<PatternSearchDialog.Picked> picked) {
        for (PatternSearchDialog.Picked pattern : picked) {
            addArtifact(InputType.DESIGN_PATTERNS, pattern.name, pattern.owl);
            if (current != null) {
                current.setUserExplanation(pattern.note);
                explanationArea.setText(pattern.note);
            }
        }
        context.reportStatus("Added " + picked.size() + " ODP pattern" + (picked.size() == 1 ? "" : "s")
                + " for Ontogenia.");
    }

    /** Picks patterns from the ODPA catalogue; each becomes one design-pattern input. */
    void searchPatterns() {
        searchPatterns(new java.util.ArrayList<>());
    }

    /** As above, offering {@code words} (the CQs' content words) as one-click search terms. */
    void searchPatterns(List<String> words) {
        com.example.protege.copilot.analysis.PatternCatalogue catalogue;
        try {
            catalogue = com.example.protege.copilot.analysis.PatternCatalogue.bundled();
        } catch (IOException e) {
            UiUtils.showMessageDialog(this, e.getMessage(), "Pattern catalogue unavailable",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        PatternSearchDialog.open(this, catalogue, words, this::addPickedPatterns);
    }

    /** Folder the file dialogs open in: the last one used, else Downloads. */
    private static File lastFolder;

    /**
     * The system's own open dialog rather than Swing's: on macOS that is the Finder
     * sheet, with Recents, the sidebar and the user's own sort order (e.g. Date
     * Added), all of which Swing's JFileChooser lacks. Opens in Downloads first.
     */
    private File[] pickFiles(String title, boolean several) {
        java.awt.Window owner = SwingUtilities.getWindowAncestor(this);
        java.awt.FileDialog dialog = owner instanceof java.awt.Frame
                ? new java.awt.FileDialog((java.awt.Frame) owner, title, java.awt.FileDialog.LOAD)
                : new java.awt.FileDialog((java.awt.Dialog) null, title, java.awt.FileDialog.LOAD);
        dialog.setMultipleMode(several);
        File start = lastFolder != null && lastFolder.isDirectory() ? lastFolder
                : new File(System.getProperty("user.home"), "Downloads");
        if (start.isDirectory()) {
            dialog.setDirectory(start.getAbsolutePath());
        }
        dialog.setVisible(true);
        File[] files = dialog.getFiles();
        if (files != null && files.length > 0) {
            lastFolder = files[0].getParentFile();
        }
        return files == null ? new File[0] : files;
    }

    private void loadFromFile() {
        File[] chosen = pickFiles("Load input from file", false);
        File file = chosen.length == 0 ? null : chosen[0];
        if (file == null || !file.isFile()) {
            return;
        }
        if (file.length() > MAX_FILE_BYTES) {
            UiUtils.showMessageDialog(this,
                    "That file is " + (file.length() / (1024 * 1024)) + " MB, which is larger than "
                    + "this panel will load (" + (MAX_FILE_BYTES / (1024 * 1024)) + " MB).\n\n"
                    + "Extract the relevant section into a smaller file first.",
                    "File too large", JOptionPane.WARNING_MESSAGE);
            return;
        }

        InputType guessed = guessType(file, ontogeniaMode);
        String content;
        if (guessed == InputType.ONTOLOGY_FRAGMENT) {
            // Don't paste a whole serialised ontology into a text box; reference it
            // and let the OWL API read it on demand.
            content = "";
        } else {
            try {
                content = readText(file);
            } catch (MalformedInputException e) {
                UiUtils.showMessageDialog(this,
                        "That file is not UTF-8 text, so it cannot be read here.\n"
                        + "If it is a PDF or Word document, export it to plain text first.",
                        "Cannot read file", JOptionPane.WARNING_MESSAGE);
                return;
            } catch (IOException e) {
                UiUtils.showMessageDialog(this, "Could not read that file:\n"
                        + e.getMessage(), "Cannot read file", JOptionPane.ERROR_MESSAGE);
                return;
            }
        }

        addArtifact(guessed, file.getName(), content);
        if (current != null) {
            current.setSourcePath(file.getAbsolutePath());
            if (guessed == InputType.ONTOLOGY_FRAGMENT) {
                explanationArea.setText("Loaded from " + file.getAbsolutePath()
                        + "\nUse \"Inspect ontology\" to read it without importing it.");
                commitCurrent();
                inspectOntology();
            }
        }
    }

    /** Guesses the input kind from the file extension, to save the user a dialog. */
    static InputType guessType(File file, boolean ontogenia) {
        String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.contains("pattern")) {
            return InputType.DESIGN_PATTERNS;
        }
        if (name.endsWith(".owl") || name.endsWith(".rdf") || name.endsWith(".ttl")
                || name.endsWith(".nt") || name.endsWith(".n3") || name.endsWith(".omn")
                || name.endsWith(".ofn") || name.endsWith(".obo")) {
            // Under Ontogenia an OWL file is far more likely a pattern than a seed ontology.
            return ontogenia ? InputType.DESIGN_PATTERNS : InputType.ONTOLOGY_FRAGMENT;
        }
        if (name.endsWith(".sql") || name.endsWith(".ddl")) {
            return InputType.DB_SCHEMA;
        }
        if (name.contains("cq") || name.contains("competency") || name.contains("question")) {
            return InputType.COMPETENCY_QUESTIONS;
        }
        if (name.contains("story") || name.contains("stories")) {
            return InputType.USER_STORIES;
        }
        return InputType.DOMAIN_DOCUMENT;
    }

    private static String readText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private void removeSelected() {
        InputArtifact selected = artifactList.getSelectedValue();
        if (selected == null) {
            return;
        }
        int confirm = UiUtils.showConfirmDialog(this,
                "Remove \"" + selected.summary() + "\"?", "Remove input",
                JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        context.project().removeInput(selected);
        context.log("input_removed", "kind", selected.type().label(), "name", selected.name());
        listModel.removeElement(selected);
        current = null;
        clearEditor();
        setEditorEnabled(false);
        updateEmptyState();
        context.reportStatus("Removed " + selected.summary());
        onInputsChanged.run();
        context.reportStatus("Input removed.");
    }

    private void inspectOntology() {
        commitCurrent();
        if (current == null) {
            return;
        }
        if (current.type() != InputType.ONTOLOGY_FRAGMENT) {
            UiUtils.showMessageDialog(this,
                    "Set the kind to \"" + InputType.ONTOLOGY_FRAGMENT.label()
                    + "\" to inspect this as an ontology.",
                    "Not an ontology input", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        File file = current.sourcePath().isEmpty() ? null : new File(current.sourcePath());
        if (file == null || !file.isFile()) {
            UiUtils.showMessageDialog(this,
                    "This input has no file on disk to read.\n\n"
                    + "Use \"Load file…\" and pick the OWL/RDF file.",
                    "No file to inspect", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        inspectButton.setEnabled(false);
        context.reportStatus("Reading " + file.getName() + "…");
        // OWL parsing of a large file can take seconds; keep it off the EDT.
        Thread reader = new Thread(() -> {
            OntologyFragmentReader.Report report = OntologyFragmentReader.read(file);
            SwingUtilities.invokeLater(() -> {
                inspectButton.setEnabled(true);
                showReport(file.getName(), report);
            });
        }, "ontology-copilot-fragment-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void showReport(String fileName, OntologyFragmentReader.Report report) {
        JTextArea area = UiUtils.reportArea(24);
        area.setText(report.render());
        area.setCaretPosition(0);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setPreferredSize(new Dimension(660, 480));
        panel.add(UiUtils.scroll(area), BorderLayout.CENTER);

        if (report.isLoaded()) {
            // Record the entity names so the analysis pass can see them as context.
            StringBuilder summary = new StringBuilder();
            summary.append("Ontology: ").append(report.ontologyIri()).append('\n');
            summary.append("Classes: ").append(String.join(", ",
                    limit(report.classLabels(), 200))).append('\n');
            if (!report.objectPropertyLabels().isEmpty()) {
                summary.append("Object properties: ").append(String.join(", ",
                        limit(report.objectPropertyLabels(), 200))).append('\n');
            }
            if (!report.dataPropertyLabels().isEmpty()) {
                summary.append("Data properties: ").append(String.join(", ",
                        limit(report.dataPropertyLabels(), 200))).append('\n');
            }
            if (current != null) {
                current.setContent(summary.toString());
                suppressSync = true;
                showContent(summary.toString());
                suppressSync = false;
                refreshListLabels();
                onInputsChanged.run();
            }
            context.reportStatus("Read " + fileName + " — " + report.axiomCount() + " axioms.");
        } else {
            context.reportStatus("Could not read " + fileName + ".");
        }

        JDialog dialog = new JDialog(
                SwingUtilities.getWindowAncestor(this) instanceof java.awt.Frame
                        ? (java.awt.Frame) SwingUtilities.getWindowAncestor(this) : null,
                "Ontology: " + fileName, true);
        dialog.getContentPane().add(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private static List<String> limit(List<String> values, int max) {
        return values.size() <= max ? values : values.subList(0, max);
    }

    // -------------------------------------------------------------- editor sync

    private void loadSelected() {
        commitCurrent();
        InputArtifact selected = artifactList.getSelectedValue();
        current = selected;
        if (selected == null) {
            clearEditor();
            setEditorEnabled(false);
            return;
        }
        suppressSync = true;
        refreshKinds();
        typeBox.setSelectedItem(selected.type());
        nameField.setText(selected.name());
        showContent(selected.content());
        explanationArea.setText(selected.userExplanation());
        suppressSync = false;
        setEditorEnabled(true);
        refreshTypeHint();
    }

    /** Shows {@code text} in the code view for design patterns, in the plain box otherwise. */
    private void showContent(String text) {
        codeShown = current != null && current.type() == InputType.DESIGN_PATTERNS;
        if (codeShown) {
            codeView.setCode(text);
            contentArea.setText("");
        } else {
            contentArea.setText(text);
            contentArea.setCaretPosition(0);
            codeView.setText("");
        }
        contentCards.show(contentHolder, codeShown ? "code" : "text");
    }

    private String contentText() {
        return codeShown ? codeView.getText() : contentArea.getText();
    }

    /** Writes the editor fields back into the selected artifact. */
    void commitCurrent() {
        if (current == null || suppressSync) {
            return;
        }
        boolean changed = !Objects.equals(current.name(), nameField.getText())
                || !Objects.equals(current.content(), contentText())
                || !Objects.equals(current.userExplanation(), explanationArea.getText());
        current.setName(nameField.getText());
        current.setContent(contentText());
        current.setUserExplanation(explanationArea.getText());
        if (changed) {
            listBanner.setText("✓ " + describeState(current));
            refreshListLabels();
            onInputsChanged.run();
        }
    }

    private void clearEditor() {
        suppressSync = true;
        nameField.setText("");
        contentArea.setText("");
        codeView.setText("");
        explanationArea.setText("");
        suppressSync = false;
    }

    private void setEditorEnabled(boolean enabled) {
        editorCardLayout.show(editorCards, enabled ? "editor" : "empty");
        typeBox.setEnabled(enabled);
        nameField.setEnabled(enabled);
        contentArea.setEnabled(enabled);
        codeView.setEditable(enabled);
        explanationArea.setEnabled(enabled);
        boolean ontology = enabled && !ontogeniaMode && current != null && current.type() == InputType.ONTOLOGY_FRAGMENT;
        // Since 0.9.27 shown only for an ontology to reuse, instead of greyed out for every other kind.
        inspectButton.setVisible(ontology);
        moduleButton.setVisible(ontology);
        inspectButton.setEnabled(ontology);
        moduleButton.setEnabled(ontology);
    }

    private void refreshTypeHint() {
        InputType type = (InputType) typeBox.getSelectedItem();
        typeHint.setText(type == null ? " " : type.hint());
        typeHint.setForeground(UiUtils.MUTED);
        contentLabel.setText(contentLabelFor(type));
        boolean ontology = !ontogeniaMode && current != null && type == InputType.ONTOLOGY_FRAGMENT;
        inspectButton.setVisible(ontology);
        moduleButton.setVisible(ontology);
        inspectButton.setEnabled(ontology);
        moduleButton.setEnabled(ontology);
    }

    private void refreshListLabels() {
        artifactList.repaint();
    }

    // ------------------------------------------------------------ attachments

    /**
     * Renders each input like an attached file: an icon, the name in bold, then
     * kind, size and a one-line preview. The tooltip shows the first lines, so a
     * loaded pattern or CQ file can be checked without opening it.
     */
    /** Since 0.9.31: "not used by Direct NL→OWL" for an input the approved method does not read, else "". */
    String notUsedNote(InputArtifact input) {
        return method.isEmpty() || usedByMethod(input.type()) ? "" : "not used by " + method;
    }

    private static final class AttachmentRenderer extends JPanel
            implements javax.swing.ListCellRenderer<InputArtifact> {
        private final java.util.function.Function<InputArtifact, String> note;
        private final JLabel title = new JLabel();
        private final JLabel detail = new JLabel();
        private final JLabel preview = new JLabel();

        AttachmentRenderer(java.util.function.Function<InputArtifact, String> note) {
            super(new BorderLayout(8, 0));
            this.note = note;
            setBorder(new EmptyBorder(6, 8, 6, 8));
            JPanel lines = new JPanel();
            lines.setOpaque(false);
            lines.setLayout(new javax.swing.BoxLayout(lines, javax.swing.BoxLayout.Y_AXIS));
            title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
            detail.setFont(detail.getFont().deriveFont(detail.getFont().getSize2D() - 1f));
            preview.setFont(preview.getFont().deriveFont(java.awt.Font.ITALIC,
                    preview.getFont().getSize2D() - 1f));
            lines.add(title);
            lines.add(detail);
            lines.add(preview);
            add(lines, BorderLayout.CENTER);
        }

        @Override
        public java.awt.Component getListCellRendererComponent(
                JList<? extends InputArtifact> list, InputArtifact value, int index,
                boolean selected, boolean focused) {
            String name = value.name().trim().isEmpty() ? value.type().label() : value.name().trim();
            title.setText(name);
            title.setIcon(iconFor(value));
            String unused = note.apply(value);
            detail.setText(value.type().label() + "  ·  " + value.sizeLabel()
                    + (value.hasContent() ? "  ·  loaded ✓" : "  ·  empty")
                    + (unused.isEmpty() ? "" : "  ·  " + unused));
            preview.setText(previewOf(value));
            setToolTipText(tooltipOf(value));
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            java.awt.Color fg = selected ? list.getSelectionForeground() : list.getForeground();
            java.awt.Color muted = selected ? fg : UiUtils.MUTED;
            title.setForeground(fg);
            detail.setForeground(muted);
            preview.setForeground(muted);
            setOpaque(true);
            return this;
        }

        private static javax.swing.Icon iconFor(InputArtifact artifact) {
            String key = artifact.type() == InputType.DESIGN_PATTERNS
                    || artifact.type() == InputType.ONTOLOGY_FRAGMENT
                    ? "FileView.hardDriveIcon" : "FileView.fileIcon";
            javax.swing.Icon icon = javax.swing.UIManager.getIcon(key);
            return icon != null ? icon : javax.swing.UIManager.getIcon("FileView.fileIcon");
        }

        /** One line that says what is inside, by kind. */
        private static String previewOf(InputArtifact artifact) {
            String content = artifact.content();
            if (content.trim().isEmpty()) {
                return artifact.sourcePath().isEmpty() ? "nothing loaded yet"
                        : "from " + new File(artifact.sourcePath()).getName();
            }
            if (artifact.type() == InputType.DESIGN_PATTERNS
                    || artifact.type() == InputType.ONTOLOGY_FRAGMENT) {
                return owlSummary(content);
            }
            String first = "";
            for (String line : content.split("\\R")) {
                if (!line.trim().isEmpty()) {
                    first = line.trim();
                    break;
                }
            }
            return first.length() > 70 ? first.substring(0, 67) + "…" : first;
        }

        private static String owlSummary(String owl) {
            int classes = count(owl, "owl:Class\\b|owl#Class\\b|\\ba owl:Class");
            int object = count(owl, "owl:ObjectProperty\\b|owl#ObjectProperty\\b");
            int data = count(owl, "owl:DatatypeProperty\\b|owl#DatatypeProperty\\b");
            java.util.regex.Matcher iri = java.util.regex.Pattern
                    .compile("(?:xml:base|rdf:about|@prefix\\s*:)\\s*=?\\s*<?\"?([^\"> ]+)")
                    .matcher(owl);
            String base = iri.find() ? iri.group(1) : "";
            String counts = classes + " classes, " + object + " object properties"
                    + (data > 0 ? ", " + data + " data properties" : "");
            return base.isEmpty() ? counts : counts + "  ·  " + base;
        }

        private static int count(String text, String regex) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(text);
            int n = 0;
            while (m.find()) {
                n++;
            }
            return n;
        }

        private static String tooltipOf(InputArtifact artifact) {
            String content = artifact.content();
            if (content.trim().isEmpty()) {
                return null;
            }
            StringBuilder out = new StringBuilder("<html><pre style='font-size:10px'>");
            int lines = 0;
            for (String line : content.split("\\R")) {
                if (lines++ >= 18) {
                    out.append("…");
                    break;
                }
                String cut = line.length() > 90 ? line.substring(0, 87) + "…" : line;
                out.append(cut.replace("&", "&amp;").replace("<", "&lt;")).append('\n');
            }
            if (!artifact.sourcePath().isEmpty()) {
                out.append("\n").append(artifact.sourcePath());
            }
            return out.append("</pre></html>").toString();
        }
    }
}
