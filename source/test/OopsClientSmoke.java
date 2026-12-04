import com.example.protege.copilot.verification.OopsDraftScan;
import com.example.protege.copilot.verification.OopsPitfall;
import com.example.protege.copilot.verification.OopsVerificationClient;
import com.example.protege.copilot.verification.OopsXmlParser;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.AddOntologyAnnotation;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CancellationException;

/**
 * Since 0.9.28, offline: the OOPS! reader on a real OOPS! answer, the copy that is sent (loops left out, the
 * ontology's IRI and licence kept, RDF/XML that reads back), and a request that can be stopped. No request goes
 * to the OOPS! service: the stopped and timed-out requests go to a silent server on this computer.
 */
public final class OopsClientSmoke {
    private static int passed;

    private static void ok(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        reader(new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8));
        payload();
        stoppable();
        System.out.println("OOPS! CLIENT: " + passed + " assertions passed");
    }

    private static void reader(String answer) throws Exception {
        List<OopsPitfall> pitfalls = OopsXmlParser.parsePitfalls(answer);
        ok(pitfalls.size() == 11, "11 items in the sample answer: " + pitfalls.size());
        OopsPitfall p05 = pitfalls.get(1);
        ok("P05".equals(p05.code()) && p05.importance() == OopsPitfall.Importance.CRITICAL, "P05 is critical");
        ok("Defining wrong inverse relationships".equals(p05.name()), "P05 name as OOPS! words it");
        ok(p05.groups().size() == 3 && p05.groups().get(0).size() == 2, "inverse pairs stay pairs");
        ok(p05.description().endsWith("necessarily inverse."), "trailing tab trimmed");
        ok(pitfalls.get(0).importance() == OopsPitfall.Importance.MINOR, "P04 is minor");
        ok(pitfalls.get(4).importance() == OopsPitfall.Importance.IMPORTANT, "P11 is important");
        OopsPitfall suggestion = pitfalls.get(10);
        ok(suggestion.importance() == OopsPitfall.Importance.MINOR && suggestion.title().startsWith("SUGGESTION"),
                "a suggestion counts as minor");
        OopsPitfall touching = p05.onlyTouching(new HashSet<>(Arrays.asList("http://example.org/ontology#isLocatedIn")));
        ok(touching != null && touching.groups().size() == 1, "only the pair that names a draft element is kept");
        ok(p05.onlyTouching(new HashSet<>(Arrays.asList("http://other#x"))) == null, "a pitfall elsewhere is dropped");
        OopsPitfall whole = new OopsPitfall("P41", "No license declared", "", OopsPitfall.Importance.IMPORTANT, null);
        ok(whole.onlyTouching(new HashSet<>()) == whole, "a pitfall about the whole ontology is kept");
        try {
            OopsXmlParser.parsePitfalls("<html><body>Service unavailable</body></html>");
            throw new AssertionError("an HTML page must not read as no pitfalls");
        } catch (IllegalArgumentException expected) {
            passed++;
        }
        try {
            OopsXmlParser.parsePitfalls("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><OOPSResponse>&x;</OOPSResponse>");
            throw new AssertionError("XXE must be refused");
        } catch (Exception expected) {
            passed++;
        }
        ok(OopsXmlParser.parsePitfalls("<OOPSResponse></OOPSResponse>").isEmpty(), "an empty answer is no pitfalls");
        // From a real answer: P13's NoInverseSuggestion only lists properties; MightBeInverse holds pairs.
        OopsPitfall p13 = OopsXmlParser.parsePitfalls("<oops:OOPSResponse xmlns:oops=\"http://www.oeg-upm.net/oops\">"
                + "<oops:Pitfall><oops:Code>P13</oops:Code><oops:Name>Inverse relationships not explicitly declared</oops:Name>"
                + "<oops:Importance>Minor</oops:Importance><oops:Affects><oops:MightBeInverse>"
                + "<oops:AffectedElement>http://e#a</oops:AffectedElement><oops:AffectedElement>http://e#b</oops:AffectedElement>"
                + "</oops:MightBeInverse><oops:NoInverseSuggestion>"
                + "<oops:AffectedElement>http://e#startStation</oops:AffectedElement>"
                + "<oops:AffectedElement>http://e#rentedBike</oops:AffectedElement>"
                + "<oops:AffectedElement>http://e#partOf</oops:AffectedElement>"
                + "</oops:NoInverseSuggestion></oops:Affects></oops:Pitfall></oops:OOPSResponse>").get(0);
        ok(p13.groups().size() == 4 && p13.groups().get(0).size() == 2 && p13.groups().get(1).size() == 1,
                "a MightBeInverse pair stays a pair, a NoInverseSuggestion list is split: " + p13.groups());
        List<OopsPitfall> viaClient = OopsVerificationClient.scanPitfalls("<rdf:RDF/>", (url, body) -> {
            String request = new String(body, StandardCharsets.UTF_8);
            ok(OopsVerificationClient.SERVICE_URL.equals(url), "the public service address");
            ok(request.contains("<OutputFormat>XML</OutputFormat>") && request.contains("<![CDATA[<rdf:RDF/>]]>"),
                    "the ontology goes inline");
            return answer;
        });
        ok(viaClient.size() == 11, "the client reads the answer");
        try {
            OopsVerificationClient.scanPitfalls(repeat('x', OopsVerificationClient.MAX_ONTOLOGY_BYTES + 1),
                    (url, body) -> { throw new AssertionError("must not be sent"); });
            throw new AssertionError("over 3 MB must not be sent");
        } catch (IllegalArgumentException expected) {
            passed++;
        }
    }

    private static void payload() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        String ns = "http://example.org/shop#";
        OWLOntology target = manager.createOntology(IRI.create("http://example.org/shop"));
        manager.applyChange(new AddOntologyAnnotation(target, df.getOWLAnnotation(
                df.getOWLAnnotationProperty(IRI.create("http://purl.org/dc/terms/license")),
                IRI.create("https://creativecommons.org/licenses/by/4.0/"))));
        manager.addAxiom(target, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(ns + "Shop"))));
        OWLObjectProperty a = df.getOWLObjectProperty(IRI.create(ns + "partOf"));
        OWLObjectProperty b = df.getOWLObjectProperty(IRI.create(ns + "hasPart"));
        OWLObjectProperty c = df.getOWLObjectProperty(IRI.create(ns + "within"));
        OWLObjectProperty d = df.getOWLObjectProperty(IRI.create(ns + "sells"));
        OWLObjectProperty e = df.getOWLObjectProperty(IRI.create(ns + "offers"));
        OWLObjectProperty self = df.getOWLObjectProperty(IRI.create(ns + "relatedTo"));
        List<OWLOntologyChange> draft = new ArrayList<>();
        draft.add(new AddAxiom(target, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(ns + "Product")))));
        draft.add(new AddAxiom(target, df.getOWLSubObjectPropertyOfAxiom(a, b)));
        draft.add(new AddAxiom(target, df.getOWLSubObjectPropertyOfAxiom(b, c)));
        draft.add(new AddAxiom(target, df.getOWLSubObjectPropertyOfAxiom(c, a)));
        draft.add(new AddAxiom(target, df.getOWLSubObjectPropertyOfAxiom(self, self)));
        draft.add(new AddAxiom(target, df.getOWLSubObjectPropertyOfAxiom(d, e)));
        OopsDraftScan.Payload p = OopsDraftScan.build(target, draft);
        ok(p.loops().size() == 2, "two loops reported: " + p.loops());
        ok(p.loops().contains("hasPart → partOf → within → hasPart"), "the three-property loop in one line: " + p.loops());
        ok(p.loops().contains("relatedTo → relatedTo"), "the self-loop");
        OWLOntology back = OWLManager.createOWLOntologyManager()
                .loadOntologyFromOntologyDocument(new StringDocumentSource(p.rdfXml()));
        ok(back.getOntologyID().getOntologyIRI().get().toString().equals("http://example.org/shop"), "IRI kept");
        ok(back.getAnnotations().size() == 1, "licence kept");
        ok(back.getAxioms(org.semanticweb.owlapi.model.AxiomType.SUB_OBJECT_PROPERTY).size() == 1,
                "only the sub-property link outside a loop is sent");
        ok(back.containsClassInSignature(IRI.create(ns + "Product")) && back.containsClassInSignature(IRI.create(ns + "Shop")),
                "the draft and the ontology are sent together");
        ok(p.draftElements().contains(ns + "Product") && !p.draftElements().contains(ns + "Shop"),
                "draft elements are the ticked changes' entities");
        manager.addAxiom(target, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(ns + "Store"))));
        List<OWLOntologyChange> under = Arrays.asList(
                new AddAxiom(target, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(ns + "Kiosk")))),
                new AddAxiom(target, df.getOWLSubClassOfAxiom(df.getOWLClass(IRI.create(ns + "Kiosk")),
                        df.getOWLClass(IRI.create(ns + "Store")))));
        ok(OopsDraftScan.build(target, under).draftElements().equals(new HashSet<>(Arrays.asList(ns + "Kiosk"))),
                "the parent that was already there is not the draft's");
        List<OWLOntologyChange> edit = Arrays.asList(new AddAxiom(target, df.getOWLSubClassOfAxiom(
                df.getOWLClass(IRI.create(ns + "Store")), df.getOWLClass(IRI.create(ns + "Shop")))));
        ok(OopsDraftScan.build(target, edit).draftElements().size() == 2, "an edit of existing classes keeps both");
        manager.removeAxiom(target, df.getOWLDeclarationAxiom(df.getOWLClass(IRI.create(ns + "Store"))));
        ok(p.key().equals(OopsDraftScan.build(target, draft).key()), "the same draft gives the same key");
        ok(!p.key().equals(OopsDraftScan.build(target, draft.subList(0, 1)).key()), "another draft gives another key");
        ok(!p.large() && !p.tooLarge(), "a small draft is not large");
        ok(target.getAxiomCount() == 1, "the open ontology is not changed");
    }

    private static void stoppable() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            Thread acceptor = new Thread(() -> {
                List<Socket> held = new ArrayList<>();
                try {
                    while (true) {
                        Socket s = silent.accept();
                        held.add(s);
                        InputStream in = s.getInputStream();
                        new Thread(() -> { try { while (in.read() >= 0) { } } catch (Exception ignored) { } }).start();
                    }
                } catch (Exception ignored) { }
            });
            acceptor.setDaemon(true);
            acceptor.start();
            String url = "http://127.0.0.1:" + silent.getLocalPort() + "/rest";
            OopsVerificationClient.Call call = new OopsVerificationClient.Call(300_000);
            new Thread(() -> {
                try { Thread.sleep(400); } catch (InterruptedException ignored) { }
                call.cancel();
            }).start();
            long start = System.nanoTime();
            try {
                call.postXml(url, "<x/>".getBytes(StandardCharsets.UTF_8));
                throw new AssertionError("a silent server cannot answer");
            } catch (CancellationException expected) {
                passed++;
            }
            ok((System.nanoTime() - start) / 1_000_000 < 5_000, "Skip stops the request at once");
            OopsVerificationClient.Call shortCall = new OopsVerificationClient.Call(600);
            start = System.nanoTime();
            try {
                shortCall.postXml(url, "<x/>".getBytes(StandardCharsets.UTF_8));
                throw new AssertionError("a silent server cannot answer");
            } catch (java.net.SocketTimeoutException expected) {
                passed++;
            }
            ok((System.nanoTime() - start) / 1_000_000 < 5_000, "the answer time limit holds");
        }
    }

    private static String repeat(char ch, int n) {
        char[] chars = new char[n];
        Arrays.fill(chars, ch);
        return new String(chars);
    }
}
