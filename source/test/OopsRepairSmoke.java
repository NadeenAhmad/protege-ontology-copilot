import com.example.protege.copilot.analysis.NeonPitfallRepair;
import com.example.protege.copilot.analysis.OntologyGenerator;
import com.example.protege.copilot.llm.LlmClient;
import com.example.protege.copilot.llm.LlmException;
import com.example.protege.copilot.verification.OopsPitfall;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Since 0.9.28, offline with a fake model: the one-call repair of critical OOPS! pitfalls. Only content pitfalls go
 * in the request; the answer must parse, keep every class and property, change something and bring no new problem.
 */
public final class OopsRepairSmoke {
    private static int passed;

    private static void ok(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
        passed++;
    }

    static final String NS = "http://example.org/bikes#";
    static final String HEAD = "@prefix : <" + NS + "> .\n@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
            + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
            + ":Member a owl:Class .\n:Staff a owl:Class .\n:Rental a owl:Class .\n";
    /** P19: two domains, which OWL reads as Member AND Staff. */
    static final String DRAFT = HEAD + ":makesRental a owl:ObjectProperty ; rdfs:domain :Member ; rdfs:domain :Staff ; "
            + "rdfs:range :Rental .\n";
    static final String FIXED = HEAD + ":makesRental a owl:ObjectProperty ; rdfs:domain [ a owl:Class ; owl:unionOf "
            + "( :Member :Staff ) ] ; rdfs:range :Rental .\n";

    static OopsPitfall pitfall(String code, OopsPitfall.Importance importance, String... where) {
        List<List<String>> groups = new ArrayList<>();
        for (String w : where) groups.add(Collections.singletonList(w));
        return new OopsPitfall(code, code.equals("P19") ? "Defining multiple domains or ranges in properties" : "Pitfall " + code,
                "", importance, groups);
    }

    static LlmClient fake(AtomicInteger calls, AtomicReference<String> prompt, String reply, boolean fail) {
        return new LlmClient() {
            @Override public String complete(String systemPrompt, String userPrompt) throws LlmException {
                calls.incrementAndGet();
                prompt.set(systemPrompt + "\n" + userPrompt);
                if (fail) throw new LlmException("quota");
                return reply;
            }
            @Override public String previewRequestBody(String systemPrompt, String userPrompt) { return ""; }
            @Override public String describeDestination() { return "fake model"; }
        };
    }

    public static void main(String[] args) throws Exception {
        List<OopsPitfall> found = Arrays.asList(
                pitfall("P19", OopsPitfall.Importance.CRITICAL, NS + "makesRental"),
                pitfall("P37", OopsPitfall.Importance.CRITICAL),
                pitfall("P11", OopsPitfall.Importance.IMPORTANT, NS + "makesRental"),
                pitfall("P05-X", OopsPitfall.Importance.CRITICAL, NS + "a", NS + "b"));
        List<OopsPitfall> fix = NeonPitfallRepair.repairable(found);
        ok(fix.size() == 2 && fix.get(0).code().equals("P19") && fix.get(1).code().equals("P05-X"),
                "only critical content pitfalls are repaired (not P37, not important ones): " + fix.size());
        ok(NeonPitfallRepair.fixHint("P19").contains("owl:unionOf") && NeonPitfallRepair.fixHint("P37").isEmpty(),
                "each repaired pitfall has a plain hint; web pitfalls have none");
        ok(NeonPitfallRepair.namespaceOf(Arrays.asList(NS + "A", NS + "B", "http://other/x#C")).equals(NS),
                "the draft's namespace is the one most of its entities use");

        OWLOntology target = OWLManager.createOWLOntologyManager().createOntology(IRI.create("http://example.org/bikes"));
        OntologyGenerator.Result parsed = OntologyGenerator.parse(DRAFT);
        List<OWLOntologyChange> ticked = new ArrayList<>();
        for (OWLAxiom ax : parsed.ontology().getAxioms()) ticked.add(new AddAxiom(target, ax));
        String turtle = NeonPitfallRepair.tickedTurtle(ticked, NS);
        OntologyGenerator.Result draft = OntologyGenerator.parse(turtle);
        ok(draft.isParsed() && draft.ontology().getAxiomCount() == parsed.ontology().getAxiomCount(),
                "the ticked rows as Turtle read back with every axiom");
        ok(turtle.contains("@prefix : <" + NS + ">"), "written with the draft's namespace as ':'");

        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> prompt = new AtomicReference<>("");
        NeonPitfallRepair.PitfallRepair good = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "Bike sharing.",
                found, fake(calls, prompt, "```turtle\n" + FIXED + "```", false));
        ok(good.accepted() && calls.get() == 1, "a correct fix is accepted, after exactly one request: " + good.outcome());
        ok(good.draft().ontology().getAxioms().toString().contains("ObjectUnionOf"), "the repaired draft is the model's");
        String sent = prompt.get();
        ok(sent.contains("P19 Defining multiple domains or ranges in properties (critical)")
                        && sent.contains("Where: " + NS + "makesRental") && sent.contains("owl:unionOf")
                        && sent.contains("TARGET NAMESPACE: " + NS) && sent.contains("Bike sharing."),
                "the request lists the pitfall, where it is, how to fix it, the namespace and the brief");
        ok(!sent.contains("P37") && !sent.contains("P11"), "web and important pitfalls are not sent");
        ok(sent.contains(":makesRental") && sent.contains("Fix only the listed OOPS! pitfalls"),
                "the draft goes in, with the instruction to fix only these");

        String outcome = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "", found,
                fake(calls, prompt, "not turtle at all {", false)).outcome();
        ok(outcome.equals("NeOn-GPT's answer could not be read as Turtle, so the first draft stays."), outcome);
        outcome = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "", found,
                fake(calls, prompt, FIXED.replace(":Staff a owl:Class .\n", "").replace(":Staff ", ""), false)).outcome();
        ok(outcome.contains("left out classes or properties"), "a fix that drops a class is rejected: " + outcome);
        outcome = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "", found, fake(calls, prompt, DRAFT, false)).outcome();
        ok(outcome.equals("NeOn-GPT returned the draft unchanged."), outcome);
        String punned = FIXED + ":makesRental a owl:DatatypeProperty .\n";
        NeonPitfallRepair.PitfallRepair worse = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "", found,
                fake(calls, prompt, punned, false));
        ok(!worse.accepted() && worse.outcome().startsWith("The repaired draft had a new problem"),
                "a fix that brings a new problem is rejected: " + worse.outcome());
        outcome = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "", found, fake(calls, prompt, "", true)).outcome();
        ok(outcome.startsWith("The request failed"), "a failed request keeps the first draft: " + outcome);
        int before = calls.get();
        outcome = NeonPitfallRepair.repairPitfalls(draft, target, null, NS, "",
                Collections.singletonList(pitfall("P37", OopsPitfall.Importance.CRITICAL)), fake(calls, prompt, FIXED, false)).outcome();
        ok(calls.get() == before && outcome.startsWith("There is no critical pitfall"), "nothing to fix: nothing is sent");
        System.out.println("OOPS! REPAIR: " + passed + " assertions passed");
    }
}
