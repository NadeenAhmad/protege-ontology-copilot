package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.Methodology;
import com.example.protege.copilot.llm.Json;
import com.example.protege.copilot.llm.LlmProvider;
import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.*;
import com.sun.net.httpserver.HttpServer;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * v0.9.8, optional (RIGOR_E2E_TEST=1): RIGOR-Lite end to end through the real workspace and the real
 * Ollama HTTP client, against a local stand-in model on a free port (never 11434, so a real Ollama is
 * untouched). Scripted answers: one table approved; one broken, then corrected by the Judge. Needs a
 * display (Xvfb on Linux). Saves a screenshot of each stage in the given folder.
 */
public final class RigorLiteE2E {
    static final List<String> log = Collections.synchronizedList(new ArrayList<>());
    static final AtomicInteger albumGen = new AtomicInteger();
    static String out;

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable e) {
            e.printStackTrace();
            System.out.println("RIGOR-LITE END TO END FAILED: " + e);
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception {
        out = args[0];
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/chat", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Object req = Json.parse(body);
            String system = Json.digString(req, "messages", 0, "content");
            String user = Json.digString(req, "messages", 1, "content");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("table '([^']+)'").matcher(user == null ? "" : user);
            String table = m.find() ? m.group(1) : "?";
            boolean judge = system != null && system.contains("validation expert");
            log.add((judge ? "judge:" : "gen:") + table);
            String answer;
            if (judge) {
                answer = table.equals("Album")
                        ? "Decision: APPROVED_WITH_CORRECTIONS\nCritical issues (must fix before merging): none\n"
                          + "Important issues (should fix before merging):\n- The comment should say an album belongs to one artist.\n"
                          + "Minor issues (can fix in a later pass): none\nCorrected fragment:\n```turtle\n"
                          + ":Album rdfs:comment \"A music album released by exactly one artist.\"@en ;\n"
                          + "    rdfs:subClassOf :MusicalWork .\n:MusicalWork a owl:Class ; rdfs:label \"Musical work\"@en ;\n"
                          + "    rdfs:comment \"A creative work of music.\"@en ; prov:wasDerivedFrom <http://example.org/music/provenance/Album> .\n```"
                        : "Decision: APPROVED\nCritical issues (must fix before merging): none\nImportant issues (should fix before merging): none\n"
                          + "Minor issues (can fix in a later pass): none\nCorrected fragment: N/A";
            } else if (table.equals("Album") && albumGen.incrementAndGet() == 1) {
                answer = ":Album rdfs:comment \"An album. ;\n :Album rdfs:label \"Album\"@en .";   // broken Turtle
            } else {
                answer = "@prefix : <http://example.org/music#> .\n:" + table + " rdfs:comment \"A " + table.toLowerCase()
                        + " in the music catalogue.\"@en .\n:" + table + "_Name rdfs:comment \"The name.\"@en .";
            }
            try { Thread.sleep(700); } catch (InterruptedException ignored) { }
            String json = "{\"model\":\"stand-in\",\"message\":{\"role\":\"assistant\",\"content\":" + Json.quote(answer)
                    + "},\"done\":true,\"done_reason\":\"stop\"}";
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();

        OWLOntologyManager owl = OWLManager.createOWLOntologyManager();
        OWLOntology active = owl.createOntology(IRI.create("http://example.org/music"));
        OWLModelManager manager = (OWLModelManager) Proxy.newProxyInstance(OWLModelManager.class.getClassLoader(),
                new Class<?>[]{OWLModelManager.class}, (proxy, method, a) -> {
                    switch (method.getName()) {
                        case "getActiveOntology": return active;
                        case "getOWLDataFactory": return owl.getOWLDataFactory();
                        case "getOWLOntologyManager": return owl;
                        case "getOntologies": case "getActiveOntologies": return Collections.singleton(active);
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
        project.requirements().setDomain("music catalogue");
        project.setApprovedMethod(Methodology.RIGOR.name());
        project.addInput(new InputArtifact(InputType.DB_SCHEMA, "music.sql",
                "CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY, Name NVARCHAR(120));\n"
                + "CREATE TABLE Album (AlbumId INTEGER PRIMARY KEY, Title NVARCHAR(160) NOT NULL,\n"
                + "  ArtistId INTEGER NOT NULL REFERENCES Artist(ArtistId), ReleaseDate VARCHAR(10));\n"
                + "CREATE INDEX idx ON Album(Title);"));
        LlmService llm = new LlmService();
        llm.settings().setProvider(LlmProvider.OLLAMA);
        llm.settings().setModel("stand-in-model");
        llm.settings().setEndpoint("http://localhost:" + server.getAddress().getPort() + "/api/chat");
        final CopilotWorkspace[] ws = new CopilotWorkspace[1];
        final JFrame frame = new JFrame("Ontology Copilot");
        SwingUtilities.invokeAndWait(() -> {
            ws[0] = new CopilotWorkspace(project, llm, manager, null);
            // v0.9.16: no guided tour over these screenshots, and real Preferences untouched.
            ws[0].tour().setStore(GuidedTour.SeenStore.memory(true));
            frame.getContentPane().add(ws[0]);
            frame.setSize(1100, 640);
            frame.setVisible(true);
        });
        CopilotWorkspace w = ws[0];
        invoke(w, "setSidebarClosed", new Class<?>[]{boolean.class, boolean.class}, false, true);
        JComboBox<?> workflow = field(w, "workflow", JComboBox.class);
        SwingUtilities.invokeAndWait(() -> workflow.setSelectedIndex(1));
        pause(500);
        shot(frame, "1-step2-inputs");
        SwingUtilities.invokeAndWait(() -> workflow.setSelectedIndex(2));
        pause(600);
        shot(frame, "2-step3-readiness");
        AnalysisPanel analysis = field(w, "analysisPanel", AnalysisPanel.class);
        JButton run = field(analysis, "generateButton", JButton.class);
        System.out.println("Run button: " + run.getText());
        SwingUtilities.invokeLater(run::doClick);
        JDialog plan = waitDialog("Run RIGOR-Lite");
        pause(400);
        shot(plan, "3-plan-dialog");
        SwingUtilities.invokeAndWait(() -> button(plan, "▶ Run RIGOR-Lite").doClick());
        pause(2600);
        shot(frame, "4-live-board");
        long until = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < until && field(analysis, "generationRunning", Boolean.class)) pause(300);
        pause(1500);
        System.out.println("Model calls: " + log);
        shot(frame, "5-change-preview");
        JTabbedPane tabs = field(w, "resultTabs", JTabbedPane.class);
        String[] titles = new String[tabs.getTabCount()];
        for (int i = 0; i < titles.length; i++) titles[i] = tabs.getTitleAt(i);
        System.out.println("Tabs: " + String.join(" | ", titles));
        selectTab(tabs, "Run report");
        pause(500);
        shot(frame, "6-run-report");
        Object report = field(w, "neonRunPanel", Object.class);
        System.out.println("REPORT:\n" + report.getClass().getDeclaredMethod("reportText").invoke(report));
        selectTab(tabs, "Quality check");
        pause(6000);
        shot(frame, "7-verification");
        selectTab(tabs, "Change Explanation");
        pause(500);
        Object proposal = field(w, "activeProposal", Object.class);
        List<?> rows = (List<?>) proposal.getClass().getMethod("changes").invoke(proposal);
        int traced = 0;
        for (Object row : rows) if (!((List<?>) row.getClass().getMethod("origins").invoke(row)).isEmpty()) traced++;
        System.out.println("Rows with origins: " + traced + " of " + rows.size());
        System.out.println("Status: " + field(w, "status", JLabel.class).getText());
        server.stop(0);
        String reportText = String.valueOf(report.getClass().getDeclaredMethod("reportText").invoke(report));
        boolean ok = log.equals(Arrays.asList("gen:Artist", "judge:Artist", "gen:Album", "gen:Album", "judge:Album"))
                && traced == rows.size() && rows.size() > 30
                && reportText.contains("did not parse (line 2, column 21)")
                && reportText.contains("Rejected fragment, Attempt 1")
                && reportText.contains("APPROVED_WITH_CORRECTIONS");
        System.out.println(ok ? "RIGOR-LITE END TO END PASSED (real UI, real Ollama client, stand-in model)"
                : "RIGOR-LITE END TO END FAILED");
        System.exit(ok ? 0 : 1);
    }

    static void selectTab(JTabbedPane tabs, String title) throws Exception {
        SwingUtilities.invokeAndWait(() -> { for (int i = 0; i < tabs.getTabCount(); i++) if (tabs.getTitleAt(i).equals(title) || tabs.getTitleAt(i).startsWith(title + " · ")) tabs.setSelectedIndex(i); });
    }
    static JDialog waitDialog(String title) throws Exception {
        for (int i = 0; i < 100; i++) {
            for (Window win : Window.getWindows()) if (win instanceof JDialog && win.isShowing() && title.equals(((JDialog) win).getTitle())) return (JDialog) win;
            pause(100);
        }
        throw new IllegalStateException("No dialog " + title);
    }
    static JButton button(Container c, String text) {
        for (Component k : c.getComponents()) {
            if (k instanceof JButton && text.equals(((JButton) k).getText())) return (JButton) k;
            if (k instanceof Container) { JButton b = button((Container) k, text); if (b != null) return b; }
        }
        return null;
    }
    static void shot(Window win, String name) throws Exception {
        final BufferedImage[] img = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            img[0] = new BufferedImage(win.getWidth(), win.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img[0].createGraphics(); win.paint(g); g.dispose();
        });
        ImageIO.write(img[0], "png", new File(out, name + ".png"));
    }
    static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }
    @SuppressWarnings("unchecked")
    static <T> T field(Object target, String name, Class<T> type) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) { try { Field f = c.getDeclaredField(name); f.setAccessible(true); return (T) f.get(target); } catch (NoSuchFieldException e) { c = c.getSuperclass(); } }
        throw new NoSuchFieldException(name);
    }
    static void invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name, types); m.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { m.invoke(target, args); } catch (Exception e) { throw new RuntimeException(e); } });
    }
}
