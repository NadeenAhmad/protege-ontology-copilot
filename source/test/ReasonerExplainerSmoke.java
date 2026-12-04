import com.example.protege.copilot.verification.AxiomText;
import com.example.protege.copilot.verification.DetachedReasonerVerifier;
import com.example.protege.copilot.verification.ReasonerExplainer;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import java.util.*;

/**
 * v0.9.5: the reasoner says WHY. Real OWLAPI and the HermiT reasoner shipped with Protégé:
 * the explanation of an unsatisfiable class and of an inconsistency must be exactly the
 * minimal set of axioms that causes it, with unrelated axioms left out.
 */
public final class ReasonerExplainerSmoke {
    private static int count;
    private static void check(boolean ok, String message) {
        count++;
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        Object hermit = Class.forName("org.semanticweb.HermiT.ReasonerFactory").getDeclaredConstructor().newInstance();
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        String ns = "http://example.org/zoo#";
        OWLClass animal = df.getOWLClass(IRI.create(ns + "Animal"));
        OWLClass plant = df.getOWLClass(IRI.create(ns + "Plant"));
        OWLClass herbivore = df.getOWLClass(IRI.create(ns + "Herbivore"));
        OWLClass horse = df.getOWLClass(IRI.create(ns + "Horse"));
        OWLClass stable = df.getOWLClass(IRI.create(ns + "Stable"));
        OWLClass building = df.getOWLClass(IRI.create(ns + "Building"));
        OWLObjectProperty eats = df.getOWLObjectProperty(IRI.create(ns + "eats"));

        OWLAxiom horseHerbivore = df.getOWLSubClassOfAxiom(horse, herbivore);
        OWLAxiom herbivoreAnimal = df.getOWLSubClassOfAxiom(herbivore, animal);
        OWLAxiom disjoint = df.getOWLDisjointClassesAxiom(animal, plant);
        OWLAxiom horsePlant = df.getOWLSubClassOfAxiom(horse, plant);   // the mistake
        Set<OWLAxiom> noise = new LinkedHashSet<>(Arrays.asList(
                df.getOWLSubClassOfAxiom(stable, building),
                df.getOWLSubClassOfAxiom(herbivore, df.getOWLObjectAllValuesFrom(eats, plant)),
                df.getOWLObjectPropertyDomainAxiom(eats, animal),
                df.getOWLAnnotationAssertionAxiom(horse.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(), df.getOWLLiteral("Horse")))));
        for (int i = 0; i < 40; i++) {
            OWLClass c = df.getOWLClass(IRI.create(ns + "Filler" + i));
            noise.add(df.getOWLSubClassOfAxiom(c, building));
            noise.add(df.getOWLDeclarationAxiom(c));
        }
        Set<OWLAxiom> all = new LinkedHashSet<>(noise);
        all.addAll(Arrays.asList(horseHerbivore, herbivoreAnimal, disjoint, horsePlant));
        OWLOntology unsatOntology = manager.createOntology(all);

        DetachedReasonerVerifier.Result unsat = DetachedReasonerVerifier.check(hermit, unsatOntology);
        check(unsat.status() == DetachedReasonerVerifier.Status.UNSATISFIABLE, "Horse should be unsatisfiable: " + unsat.message());
        check(unsat.unsatisfiableClasses().contains(horse), "Unsatisfiable class objects not kept");
        check(unsat.message().contains("Horse"), "The message should name the class: " + unsat.message());

        List<ReasonerExplainer.Explanation> why = ReasonerExplainer.explain(hermit, unsatOntology, false,
                unsat.unsatisfiableClasses(), ReasonerExplainer.DEFAULT_BUDGET_MILLIS, 3);
        check(why.size() == 1, "One explanation expected, got " + why.size());
        ReasonerExplainer.Explanation horseWhy = why.get(0);
        Set<OWLAxiom> expected = new HashSet<>(Arrays.asList(horseHerbivore, herbivoreAnimal, disjoint, horsePlant));
        check(horseWhy.minimal(), "Explanation should be minimal: " + horseWhy.note());
        check(new HashSet<>(horseWhy.axioms()).equals(expected),
                "Explanation should be exactly the four causing axioms, got " + horseWhy.axioms());
        check(horseWhy.subject().equals(horse), "Explanation subject should be Horse");
        String rendered = AxiomText.render(horsePlant);
        check(rendered.contains("Horse") && rendered.contains("SubClassOf") && !rendered.contains("http://"),
                "Manchester rendering with short names expected: " + rendered);

        // An inconsistency: an individual of the unsatisfiable class.
        OWLNamedIndividual blackBeauty = df.getOWLNamedIndividual(IRI.create(ns + "blackBeauty"));
        OWLAxiom assertion = df.getOWLClassAssertionAxiom(horse, blackBeauty);
        Set<OWLAxiom> withIndividual = new LinkedHashSet<>(all);
        withIndividual.add(assertion);
        OWLOntology inconsistent = manager.createOntology(withIndividual);
        DetachedReasonerVerifier.Result bad = DetachedReasonerVerifier.check(hermit, inconsistent);
        check(bad.status() == DetachedReasonerVerifier.Status.INCONSISTENT, "Ontology should be inconsistent");
        List<ReasonerExplainer.Explanation> whyBad = ReasonerExplainer.explain(hermit, inconsistent, true,
                Collections.emptyList(), ReasonerExplainer.DEFAULT_BUDGET_MILLIS, 3);
        check(whyBad.size() == 1 && whyBad.get(0).inconsistency(), "Inconsistency explanation expected");
        Set<OWLAxiom> expectedBad = new HashSet<>(expected);
        expectedBad.add(assertion);
        check(whyBad.get(0).minimal() && new HashSet<>(whyBad.get(0).axioms()).equals(expectedBad),
                "Inconsistency should be explained by the five causing axioms, got " + whyBad.get(0).axioms());

        // A spent budget falls back to the axioms that mention the class, marked incomplete.
        List<ReasonerExplainer.Explanation> rushed = ReasonerExplainer.explain(hermit, unsatOntology, false,
                unsat.unsatisfiableClasses(), 1, 3);
        check(rushed.size() == 1, "Rushed explanation still reported");
        check(!rushed.get(0).minimal() || new HashSet<>(rushed.get(0).axioms()).equals(expected),
                "A non-minimal explanation must say so");
        check(rushed.get(0).minimal() || !rushed.get(0).note().isEmpty(), "Incomplete explanation needs a note");

        // No explanation without a reasoner, and nothing is changed in the judged ontology.
        check(ReasonerExplainer.explain(null, unsatOntology, false, unsat.unsatisfiableClasses(), 1000, 3).isEmpty(),
                "No reasoner, no explanation");
        check(unsatOntology.getAxioms().equals(all), "The judged ontology must not change");
        // v0.9.17: the Ontogenia run's check of its draft: what is unsatisfiable, and the axioms behind it.
        String finding = com.example.protege.copilot.analysis.OntogeniaChecks.reasonerFinding(
                com.example.protege.copilot.analysis.ProposalReasonerValidator.validateDraftWith(hermit, unsatOntology));
        check(finding != null && finding.startsWith("The reasoner finds 1 class unsatisfiable, so nothing can be one: Horse.")
                        && finding.contains("caused by these") && finding.contains("Horse"),
                "the run's finding names the unsatisfiable class and the clashing axioms: " + finding);
        OWLOntology fine = manager.createOntology(new LinkedHashSet<>(Arrays.asList(horseHerbivore, herbivoreAnimal, disjoint)));
        check(com.example.protege.copilot.analysis.OntogeniaChecks.reasonerFinding(
                        com.example.protege.copilot.analysis.ProposalReasonerValidator.validateDraftWith(hermit, fine)) == null,
                "a satisfiable draft gives no finding");
        check(com.example.protege.copilot.analysis.OntogeniaChecks.reasonerFinding(
                        com.example.protege.copilot.analysis.ProposalReasonerValidator.validateDraft(null, fine)) == null,
                "no reasoner, no finding");
        withoutBrokenProperty(hermit);
        System.out.println("REASONER EXPLANATIONS (real OWLAPI + HermiT): " + count + " assertions passed");
    }

    /** Since 0.9.28: a property used both as a link and as a value is left out; the rest is still checked. */
    private static void withoutBrokenProperty(Object hermit) throws Exception {
        String ttl = "@prefix : <http://example.org/bikes#> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n"
                + ":DockingStation a owl:Class .\n:Bike a owl:Class .\n:EBike a owl:Class ; rdfs:subClassOf :Bike .\n"
                + ":hasLocation a owl:ObjectProperty ; rdfs:domain :DockingStation ; rdfs:range xsd:string .\n";
        String clash = ":Station a owl:Class ; owl:disjointWith :Bike .\n:EBike rdfs:subClassOf :Station .\n";
        org.protege.editor.owl.model.OWLModelManager protege = (org.protege.editor.owl.model.OWLModelManager)
                java.lang.reflect.Proxy.newProxyInstance(org.protege.editor.owl.model.OWLModelManager.class.getClassLoader(),
                        new Class<?>[]{org.protege.editor.owl.model.OWLModelManager.class},
                        (proxy, method, args) -> method.getName().equals("getOWLReasonerManager")
                                ? reasonerManager(hermit)
                                : method.getName().equals("hashCode") ? 1 : null);
        Set<IRI> leaveOut = Collections.singleton(IRI.create("http://example.org/bikes#hasLocation"));
        for (String extra : new String[]{"", clash}) {
            OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
            com.example.protege.copilot.analysis.OntologyGenerator.Result draft =
                    com.example.protege.copilot.analysis.OntologyGenerator.parseOffline(ttl + extra);
            com.example.protege.copilot.model.ChangeProposal proposal = new com.example.protege.copilot.model.ChangeProposal(
                    "draft", "", "", "NEON_GPT", "m", target,
                    com.example.protege.copilot.analysis.GeneratedProposalBuilder.build(draft.ontology(), target));
            com.example.protege.copilot.analysis.ProposalReasonerValidator.Result without =
                    com.example.protege.copilot.analysis.ProposalReasonerWithout.validateWithout(protege, proposal, leaveOut);
            if (extra.isEmpty()) {
                check(without.status() == com.example.protege.copilot.analysis.ProposalReasonerValidator.Status.CONSISTENT,
                        "without hasLocation's rows HermiT checks the rest: " + without.status() + " " + without.message());
            } else {
                check(without.status() == com.example.protege.copilot.analysis.ProposalReasonerValidator.Status.UNSATISFIABLE
                                && without.message().contains("EBike"),
                        "and still finds a real problem in the rest: " + without.status() + " " + without.message());
            }
            check(target.getAxiomCount() == 0, "the open ontology is not changed");
        }
    }

    /** Protégé's reasoner manager with HermiT selected (proxies of Protégé's own interfaces). */
    private static Object reasonerManager(Object hermit) throws Exception {
        Class<?> infoType = Class.forName("org.protege.editor.owl.model.inference.ProtegeOWLReasonerInfo");
        Object info = java.lang.reflect.Proxy.newProxyInstance(infoType.getClassLoader(), new Class<?>[]{infoType},
                (proxy, method, args) -> method.getName().equals("getReasonerFactory") ? hermit
                        : method.getName().equals("getReasonerName") ? "HermiT"
                        : method.getName().equals("hashCode") ? 2 : null);
        Class<?> managerType = Class.forName("org.protege.editor.owl.model.inference.OWLReasonerManager");
        return java.lang.reflect.Proxy.newProxyInstance(managerType.getClassLoader(), new Class<?>[]{managerType},
                (proxy, method, args) -> method.getName().equals("getCurrentReasonerFactory") ? info
                        : method.getName().equals("getInstalledReasonerFactories") ? Collections.singleton(info)
                        : method.getName().equals("hashCode") ? 3 : null);
    }

}
