package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.GeneratedProposalBuilder;
import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.ProposedChange;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * v0.9.16, optional: the guided tour in the real workspace, outside Protégé, at 1000×700 (an
 * ontology open, Direct NL→OWL approved, a draft to review) and at a docked 640×300 (nothing open,
 * as it is since 0.9.26: chat on the right). Saves one PNG per step. Needs a display. The "seen" flag lives in memory only:
 * real Preferences are never read or written.
 */
public final class TourScreens {
    static File out;
    static final List<String> problems = new ArrayList<>();

    public static void main(String[] args) {
        try {
            out = new File(args[0]);
            out.mkdirs();
            int shots = tour(1000, 700, true) + tour(640, 300, false);
            System.out.println("TOUR SCREENS: " + shots + " PNGs in " + out);
            for (String p : problems) System.out.println("PROBLEM: " + p);
            System.out.println(problems.isEmpty() ? "TOUR SCREENS PASSED" : "TOUR SCREENS FAILED");
            System.exit(problems.isEmpty() ? 0 : 1);
        } catch (Throwable e) {
            e.printStackTrace();
            System.out.println("TOUR SCREENS FAILED: " + e);
            System.exit(1);
        }
    }

    static int tour(int width, int height, boolean withDraft) throws Exception {
        OWLOntologyManager owl = OWLManager.createOWLOntologyManager();
        OWLOntology active = owl.createOntology(IRI.create("http://example.org/library"));
        if (withDraft) {
            OWLDataFactory df = owl.getOWLDataFactory();
            String ns = "http://example.org/library#";
            for (String[] pair : new String[][]{{"Book", "Publication"}, {"Journal", "Publication"}, {"Publication", "Thing"}}) {
                owl.addAxiom(active, df.getOWLSubClassOfAxiom(df.getOWLClass(IRI.create(ns + pair[0])),
                        pair[1].equals("Thing") ? df.getOWLThing() : df.getOWLClass(IRI.create(ns + pair[1]))));
            }
        }
        OWLModelManager manager = (OWLModelManager) Proxy.newProxyInstance(OWLModelManager.class.getClassLoader(),
                new Class<?>[]{OWLModelManager.class}, (proxy, method, a) -> {
                    switch (method.getName()) {
                        case "getActiveOntology": return withDraft ? active : null;
                        case "getOWLDataFactory": return owl.getOWLDataFactory();
                        case "getOWLOntologyManager": return owl;
                        case "getOntologies": case "getActiveOntologies":
                            return withDraft ? Collections.singleton(active) : Collections.emptySet();
                        case "toString": return "stub";
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == a[0];
                    }
                    Class<?> t = method.getReturnType();
                    if (t == boolean.class) return false;
                    if (t == int.class) return 0;
                    if (t == long.class) return 0L;
                    return null;
                });
        CopilotProject project = new CopilotProject();
        if (withDraft) {
            project.requirements().setDomain("library catalogue");
            project.requirements().setDescription("Books and journals, their authors and publishers.");
            project.setApprovedMethod(Methodology.DIRECT_NL_OWL.name());
        }
        LlmService llm = new LlmService();
        final CopilotWorkspace[] holder = new CopilotWorkspace[1];
        final JFrame frame = new JFrame("Ontology Copilot tour " + width + "×" + height);
        GuidedTour.SeenStore store = GuidedTour.SeenStore.memory(false);
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new CopilotWorkspace(project, llm, manager, null);
            holder[0].tour().setStore(store);
            holder[0].setPreferredSize(new Dimension(width, height));
            frame.getContentPane().add(holder[0]);
            frame.pack();
            frame.setLocation(40, 40);
        });
        CopilotWorkspace ws = holder[0];
        JComboBox<?> workflow = field(ws, "workflow", JComboBox.class);
        int startStep = withDraft ? 2 : 0;
        if (withDraft) {
            ChangeProposal draft = draft(active);
            Method show = CopilotWorkspace.class.getDeclaredMethod("showProposal", ChangeProposal.class);
            show.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    show.invoke(ws, draft);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                workflow.setSelectedIndex(startStep);
            });
        }
        javax.swing.JViewport brief = viewport(field(ws, "requirementsPanel", java.awt.Container.class));
        java.awt.Point briefBefore = brief.getViewPosition();
        // Shown on screen for the first time with "seen" unset: the tour starts by itself.
        SwingUtilities.invokeAndWait(() -> frame.setVisible(true));
        GuidedTour tour = ws.tour();
        for (int i = 0; i < 50 && !tour.isActive(); i++) pause(100);
        if (!tour.isActive()) problems.add(width + "×" + height + ": the tour did not start when first shown");
        int shots = 0;
        List<GuidedTour.Step> steps = tour.steps();
        for (int i = 0; i < steps.size() && tour.isActive(); i++) {
            pause(450);
            String name = String.format("%dx%d-%02d-%s", width, height, i + 1, slug(steps.get(i).title));
            Rectangle[] state = new Rectangle[2];
            SwingUtilities.invokeAndWait(() -> {
                state[0] = tour.spotlight();
                state[1] = tour.calloutBounds();
            });
            Dimension size = ws.getSize();
            Rectangle view = new Rectangle(0, 0, size.width, size.height);
            if (!view.contains(state[1])) problems.add(name + ": callout outside the view " + state[1]);
            if (state[0] != null && state[1].intersects(state[0])) problems.add(name + ": callout covers the spotlight");
            boolean expectSpot = i != 0 && !(steps.get(i).title.equals("Run report") && !withDraft);
            if (expectSpot && state[0] == null) problems.add(name + ": no spotlight");
            System.out.println(name + "  spotlight=" + fmt(state[0]) + "  callout=" + fmt(state[1]));
            shot(ws, name);
            shots++;
            SwingUtilities.invokeAndWait(() -> tour.nextButton().doClick());
        }
        pause(300);
        if (tour.isActive()) problems.add(width + "×" + height + ": still running after Finish");
        if (!store.seen()) problems.add(width + "×" + height + ": Finish did not set seen");
        if (workflow.getSelectedIndex() != startStep) problems.add(width + "×" + height + ": not back on step " + (startStep + 1));
        if (!brief.getViewPosition().equals(briefBefore)) {
            problems.add(width + "×" + height + ": brief page left scrolled at " + brief.getViewPosition());
        }
        shot(ws, String.format("%dx%d-%02d-after-finish", width, height, steps.size() + 1));
        SwingUtilities.invokeAndWait(frame::dispose);
        return shots + 1;
    }

    /** A small Direct NL→OWL draft, so Change Preview has rows and the Run report tab exists. */
    static ChangeProposal draft(OWLOntology target) {
        String turtle = "@prefix : <http://example.org/library#> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + ":Author a owl:Class ; rdfs:label \"Author\" .\n"
                + ":Publisher a owl:Class ; rdfs:label \"Publisher\" .\n"
                + ":writtenBy a owl:ObjectProperty ; rdfs:domain :Book ; rdfs:range :Author .\n";
        OntologyGenerator.Result parsed = OntologyGenerator.parseOffline(turtle);
        List<ProposedChange> rows = GeneratedProposalBuilder.build(parsed.ontology(), target);
        return new ChangeProposal("Direct NL→OWL draft", "", "", Methodology.DIRECT_NL_OWL.name(),
                "qwen2.5:14b", target, rows);
    }

    static void shot(java.awt.Component c, String name) throws Exception {
        final BufferedImage[] img = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            img[0] = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img[0].createGraphics();
            c.paint(g);
            g.dispose();
        });
        ImageIO.write(img[0], "png", new File(out, name + ".png"));
    }

    static javax.swing.JViewport viewport(java.awt.Container c) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.JViewport) return (javax.swing.JViewport) k;
            if (k instanceof java.awt.Container) {
                javax.swing.JViewport v = viewport((java.awt.Container) k);
                if (v != null) return v;
            }
        }
        return null;
    }

    static String slug(String title) {
        return title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    static String fmt(Rectangle r) {
        return r == null ? "none" : r.x + "," + r.y + " " + r.width + "×" + r.height;
    }

    static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T field(Object target, String name, Class<T> type) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return (T) f.get(target);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
