import com.example.protege.copilot.verification.CqCoverageAssessor;
import com.example.protege.copilot.verification.VerificationFinding;
import org.semanticweb.owlapi.model.*;
import java.util.*;

/** Test-only OWLAPI signature doubles; the real plugin compiles against Protégé jars. */
public class Phase4CqCoverageSmoke {
    static final class Entity implements OWLClass, OWLObjectProperty, OWLDataProperty {
        private final String local;
        Entity(String local) { this.local = local; }
        public IRI getIRI() { return new IRI() {
            public String getShortForm() { return local; }
            public String toString() { return "http://example.org/test#" + local; }
        }; }
    }
    static final class Ont implements OWLOntology {
        final Set<OWLClass> classes = new LinkedHashSet<>();
        final Set<OWLObjectProperty> object = new LinkedHashSet<>();
        final Set<OWLDataProperty> data = new LinkedHashSet<>();
        public Set<OWLClass> getClassesInSignature() { return classes; }
        public Set<OWLObjectProperty> getObjectPropertiesInSignature() { return object; }
        public Set<OWLDataProperty> getDataPropertiesInSignature() { return data; }
        public Set<OWLAxiom> getAxioms() { return Collections.emptySet(); }
    }
    public static void main(String[] args) {
        Ont o = new Ont();
        for (String c : new String[]{"ResearchProject", "Researcher", "Organization", "Grant"})
            o.classes.add(new Entity(c));
        for (String p : new String[]{"managedBy", "participatesIn", "hasProjectLeader", "fundsProject", "hasTopic", "managesProject", "isProjectLeaderOf"})
            o.object.add(new Entity(p));
        for (String p : new String[]{"startDate", "endDate"}) o.data.add(new Entity(p));
        String q = "1. Which organization manages a given research project?\n"
                + "2. Which researchers participate in a specific research project?\n"
                + "3. Who is the project leader of a given research project?\n"
                + "4. Which grants fund a given research project?\n"
                + "5. What are the start date and end date of a research project?\n"
                + "6. What is the research topic of a given project?";
        List<VerificationFinding> all = CqCoverageAssessor.assess(o, q);
        if (all.size() != 6) throw new AssertionError("Expected one finding per CQ");
        for (VerificationFinding f : all) {
            if (!f.detail().contains("POTENTIAL STRUCTURAL SUPPORT"))
                throw new AssertionError("Expected signature candidate: " + f.title() + " " + f.detail());
            if (f.blocksApproval() || !f.advisory() || !f.detail().contains("not a SPARQL execution"))
                throw new AssertionError("CQ must remain advisory and may be reviewed voluntarily");
        }
        o.data.clear();
        List<VerificationFinding> deficient = CqCoverageAssessor.assess(o, q);
        if (!deficient.get(4).detail().contains("REVIEW REQUIRED")
                || !deficient.get(4).detail().contains("No matching declared property for start date"))
            throw new AssertionError("Missing date props not recognized");
        System.out.println("CQ STRUCTURAL SCREENING: six examples and missing-property control PASSED");
    }
}
