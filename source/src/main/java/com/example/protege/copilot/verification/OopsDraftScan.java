package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.RDFXMLDocumentFormat;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.AddOntologyAnnotation;
import org.semanticweb.owlapi.model.OWLAnnotation;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.semanticweb.owlapi.model.OWLSubAnnotationPropertyOfAxiom;
import org.semanticweb.owlapi.model.OWLSubDataPropertyOfAxiom;
import org.semanticweb.owlapi.model.OWLSubObjectPropertyOfAxiom;
import org.semanticweb.owlapi.model.RemoveAxiom;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Since 0.9.28: the copy of a draft that is sent to OOPS!, built off the Swing thread.
 *
 * <ul>
 *   <li>The open ontology (without its imports, which are large and slow to check) plus the ticked changes, with
 *       the ontology's IRI and annotations, so OOPS! does not report a missing declaration or licence that the
 *       real ontology has.</li>
 *   <li>Written as RDF/XML by the OWL API, which OOPS! reads reliably (strict Turtle problems cannot occur).</li>
 *   <li>Sub-property loops (a property that is, directly or through others, a sub-property of itself) are left out
 *       of the copy: OOPS! never finishes on them and stays busy for every user. The loops are reported by the
 *       plugin instead.</li>
 * </ul>
 */
public final class OopsDraftScan {
    private OopsDraftScan() { }

    /** OOPS! accepts up to about this much; larger ontologies are not sent. */
    public static final int MAX_BYTES = OopsVerificationClient.MAX_ONTOLOGY_BYTES;
    /** From this size on, OOPS! can take a minute or more (140 KB took 2-5 s, 640 KB took 53 s). */
    public static final int LARGE_BYTES = 250_000;

    /** What is sent, and what the plugin needs to read the answer. */
    public static final class Payload {
        private final String rdfXml;
        private final int axioms;
        private final List<String> loops;
        private final Set<String> draftElements;
        private final String key;

        Payload(String rdfXml, int axioms, List<String> loops, Set<String> draftElements, String key) {
            this.rdfXml = rdfXml;
            this.axioms = axioms;
            this.loops = Collections.unmodifiableList(loops);
            this.draftElements = Collections.unmodifiableSet(draftElements);
            this.key = key;
        }

        public String rdfXml() { return rdfXml; }
        public int axioms() { return axioms; }
        public int bytes() { return rdfXml.getBytes(StandardCharsets.UTF_8).length; }
        public boolean large() { return bytes() >= LARGE_BYTES; }
        public boolean tooLarge() { return bytes() > MAX_BYTES; }
        /** One line per sub-property loop that was left out, e.g. "partOf → hasPart → partOf". */
        public List<String> loops() { return loops; }
        /** IRIs of the entities the ticked changes add (or, when they add none, the ones they change). */
        public Set<String> draftElements() { return draftElements; }
        /** SHA-256 of what is sent: the same draft is never sent twice. */
        public String key() { return key; }
    }

    /** The open ontology plus the ticked changes ({@code selected}), ready to send. */
    public static Payload build(OWLOntology target, List<OWLOntologyChange> selected) throws Exception {
        if (target == null) throw new IllegalArgumentException("No open ontology.");
        Set<OWLAxiom> axioms = new LinkedHashSet<>(target.getAxioms());
        Set<String> draft = new LinkedHashSet<>();
        if (selected != null) {
            for (OWLOntologyChange change : selected) {
                if (change instanceof AddAxiom) {
                    axioms.add(change.getAxiom());
                } else if (change instanceof RemoveAxiom) {
                    axioms.remove(change.getAxiom());
                } else {
                    continue;
                }
                for (OWLEntity entity : change.getAxiom().getSignature()) {
                    if (!entity.isBuiltIn()) draft.add(entity.getIRI().toString());
                }
            }
        }
        // What counts as the draft's: the entities it adds. A pitfall about a class that was already there (say the
        // parent of a new subclass) is not the draft's. A draft that only edits existing entities keeps them all.
        Set<String> added = new LinkedHashSet<>();
        for (String iri : draft) {
            if (!target.containsEntityInSignature(org.semanticweb.owlapi.model.IRI.create(iri))) added.add(iri);
        }
        if (!added.isEmpty()) draft = added;
        List<String> loops = new ArrayList<>();
        axioms.removeAll(subPropertyLoops(axioms, loops));

        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLOntology copy = target.getOntologyID().getOntologyIRI().isPresent()
                ? manager.createOntology(axioms, target.getOntologyID().getOntologyIRI().get())
                : manager.createOntology(axioms);
        for (OWLAnnotation annotation : target.getAnnotations()) {
            manager.applyChange(new AddOntologyAnnotation(copy, annotation));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        manager.saveOntology(copy, new RDFXMLDocumentFormat(), bytes);
        String rdfXml = bytes.toString(StandardCharsets.UTF_8.name());
        return new Payload(rdfXml, axioms.size(), loops, draft, sha256(rdfXml));
    }

    /**
     * The sub-property axioms (object, data and annotation properties) that lie on a loop, so they can be left out;
     * {@code loops} gets one readable line per loop. Tarjan's strongly connected components over named properties.
     */
    static Set<OWLAxiom> subPropertyLoops(Set<OWLAxiom> axioms, List<String> loops) {
        Map<String, List<String>> edges = new LinkedHashMap<>();
        Map<String, List<OWLAxiom>> edgeAxioms = new HashMap<>();
        for (OWLAxiom axiom : axioms) {
            String sub = null;
            String sup = null;
            if (axiom instanceof OWLSubObjectPropertyOfAxiom) {
                OWLSubObjectPropertyOfAxiom a = (OWLSubObjectPropertyOfAxiom) axiom;
                if (!a.getSubProperty().isAnonymous() && !a.getSuperProperty().isAnonymous()) {
                    sub = a.getSubProperty().asOWLObjectProperty().getIRI().toString();
                    sup = a.getSuperProperty().asOWLObjectProperty().getIRI().toString();
                }
            } else if (axiom instanceof OWLSubDataPropertyOfAxiom) {
                OWLSubDataPropertyOfAxiom a = (OWLSubDataPropertyOfAxiom) axiom;
                if (!a.getSubProperty().isAnonymous() && !a.getSuperProperty().isAnonymous()) {
                    sub = a.getSubProperty().asOWLDataProperty().getIRI().toString();
                    sup = a.getSuperProperty().asOWLDataProperty().getIRI().toString();
                }
            } else if (axiom instanceof OWLSubAnnotationPropertyOfAxiom) {
                OWLSubAnnotationPropertyOfAxiom a = (OWLSubAnnotationPropertyOfAxiom) axiom;
                sub = a.getSubProperty().getIRI().toString();
                sup = a.getSuperProperty().getIRI().toString();
            }
            if (sub == null) continue;
            edges.computeIfAbsent(sub, k -> new ArrayList<>()).add(sup);
            edges.computeIfAbsent(sup, k -> new ArrayList<>());
            edgeAxioms.computeIfAbsent(sub + "\n" + sup, k -> new ArrayList<>()).add(axiom);
        }
        Map<String, Integer> component = components(edges);
        Map<Integer, List<String>> members = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : component.entrySet()) {
            members.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
        }
        Set<OWLAxiom> out = new LinkedHashSet<>();
        Set<Integer> reported = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> e : edges.entrySet()) {
            String sub = e.getKey();
            for (String sup : e.getValue()) {
                boolean self = sub.equals(sup);
                int c = component.get(sub);
                if (!self && (c != component.get(sup) || members.get(c).size() < 2)) continue;
                out.addAll(edgeAxioms.getOrDefault(sub + "\n" + sup, Collections.emptyList()));
                if (self) {
                    loops.add(shortName(sub) + " → " + shortName(sub));
                } else if (reported.add(c)) {
                    List<String> names = new ArrayList<>();
                    for (String m : members.get(c)) names.add(shortName(m));
                    Collections.sort(names);
                    loops.add(String.join(" → ", names) + " → " + names.get(0));
                }
            }
        }
        return out;
    }

    /** Component number per node (iterative Tarjan, so a long chain cannot overflow the stack). */
    private static Map<String, Integer> components(Map<String, List<String>> edges) {
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Map<String, Integer> component = new LinkedHashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> onStack = new java.util.HashSet<>();
        int[] counter = {0};
        int[] components = {0};
        for (String root : edges.keySet()) {
            if (index.containsKey(root)) continue;
            Deque<Object[]> work = new ArrayDeque<>();
            work.push(new Object[]{root, 0});
            index.put(root, counter[0]);
            low.put(root, counter[0]++);
            stack.push(root);
            onStack.add(root);
            while (!work.isEmpty()) {
                Object[] frame = work.peek();
                String node = (String) frame[0];
                int next = (Integer) frame[1];
                List<String> out = edges.getOrDefault(node, Collections.emptyList());
                if (next < out.size()) {
                    frame[1] = next + 1;
                    String to = out.get(next);
                    if (!index.containsKey(to)) {
                        index.put(to, counter[0]);
                        low.put(to, counter[0]++);
                        stack.push(to);
                        onStack.add(to);
                        work.push(new Object[]{to, 0});
                    } else if (onStack.contains(to)) {
                        low.put(node, Math.min(low.get(node), index.get(to)));
                    }
                } else {
                    work.pop();
                    if (!work.isEmpty()) {
                        String parent = (String) work.peek()[0];
                        low.put(parent, Math.min(low.get(parent), low.get(node)));
                    }
                    if (low.get(node).equals(index.get(node))) {
                        String member;
                        do {
                            member = stack.pop();
                            onStack.remove(member);
                            component.put(member, components[0]);
                        } while (!member.equals(node));
                        components[0]++;
                    }
                }
            }
        }
        return component;
    }

    /** "hasPart" from "http://example.org/onto#hasPart". */
    public static String shortName(String iri) {
        if (iri == null) return "";
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        String name = cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
        return name.isEmpty() ? iri : name;
    }

    private static String sha256(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        return hex.toString();
    }
}
