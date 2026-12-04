import com.example.protege.copilot.llm.LlmService;
import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.model.CopilotProject;
import com.example.protege.copilot.model.ProposedChange;
import com.example.protege.copilot.ui.CopilotWorkspace;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AddAxiom;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChange;

import javax.swing.SwingUtilities;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;

/** Focused Phase-2 checks. Run with test/run-tests.sh against a Protégé install. */
public final class Phase2SmokeTest {
    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        testProposalSelection();
        testWorkspaceConstructs();
        testProposalCanBeShownWithoutModelManager();
        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  ok   " + name);
        } else {
            failed++;
            System.out.println("  FAIL " + name);
        }
    }

    private static OWLOntology ontology() throws Exception {
        return OWLManager.createOWLOntologyManager().createOntology(
                IRI.create("http://example.org/phase2-test"));
    }

    private static void testProposalSelection() throws Exception {
        System.out.println("== proposal selection ==");
        OWLOntology ontology = ontology();
        var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        var a = factory.getOWLClass(IRI.create("http://example.org/phase2-test#A"));
        var b = factory.getOWLClass(IRI.create("http://example.org/phase2-test#B"));
        OWLOntologyChange opA = new AddAxiom(ontology, factory.getOWLDeclarationAxiom(a));
        OWLOntologyChange opB = new AddAxiom(ontology, factory.getOWLDeclarationAxiom(b));
        OWLOntologyChange opSub = new AddAxiom(ontology, factory.getOWLSubClassOfAxiom(b, a));

        ProposedChange row1 = new ProposedChange(ProposedChange.Kind.ADD, "Class A", "",
                "Class: A", "Class: A", Arrays.asList(opA, opB));
        ProposedChange row2 = new ProposedChange(ProposedChange.Kind.ADD, "B SubClassOf A", "",
                "B SubClassOf A", "Class: B\n  SubClassOf: A",
                Collections.singletonList(opSub));
        ChangeProposal proposal = new ChangeProposal("test", "explain", "source", "method",
                "model", ontology, Arrays.asList(row1, row2));

        check("all rows selected by default", proposal.selectedRowCount() == 2);
        check("logical rows flatten to three OWL ops", proposal.selectedOntologyChanges().size() == 3);
        row2.setSelected(false);
        check("deselecting a row updates count", proposal.selectedRowCount() == 1);
        check("deselecting removes its low-level OWL op", proposal.selectedOntologyChanges().size() == 2);
        check("formal syntax follows selected rows",
                proposal.selectedFormalSyntax().contains("Class: A")
                        && !proposal.selectedFormalSyntax().contains("SubClassOf"));
    }

    private static void testWorkspaceConstructs() throws Exception {
        System.out.println("== workspace construction ==");
        SwingUtilities.invokeAndWait(() -> {
            LlmService llm = new LlmService();
            try {
                CopilotWorkspace workspace = new CopilotWorkspace(
                        new CopilotProject(), llm, null, null);
                workspace.setSize(1200, 760);
                workspace.doLayout();
                workspace.refreshOntologyState();
                workspace.dispose();
                check("workspace constructs/layouts with no ontology", true);
            } catch (Throwable error) {
                error.printStackTrace();
                check("workspace constructs/layouts with no ontology", false);
            } finally {
                llm.dispose();
            }
        });
    }

    private static void testProposalCanBeShownWithoutModelManager() throws Exception {
        System.out.println("== review without mutation backend ==");
        final OWLOntology ontology = ontology();
        final var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        final var cls = factory.getOWLClass(IRI.create("http://example.org/phase2-test#ResearchProject"));
        final OWLOntologyChange op = new AddAxiom(ontology, factory.getOWLDeclarationAxiom(cls));

        SwingUtilities.invokeAndWait(() -> {
            LlmService llm = new LlmService();
            try {
                CopilotWorkspace workspace = new CopilotWorkspace(
                        new CopilotProject(), llm, null, null);
                ProposedChange row = new ProposedChange(ProposedChange.Kind.ADD,
                        "Class ResearchProject", "—", "Class: ResearchProject",
                        "Class: ResearchProject", Collections.singletonList(op));
                ChangeProposal proposal = new ChangeProposal("Demo proposal",
                        "Review before apply", "unit test", "Direct", "none",
                        ontology, Collections.singletonList(row));
                Method show = CopilotWorkspace.class.getDeclaredMethod(
                        "showProposal", ChangeProposal.class);
                show.setAccessible(true);
                show.invoke(workspace, proposal);
                workspace.setSize(1200, 760);
                workspace.doLayout();
                check("proposal can enter review UI with no model manager", true);
                workspace.dispose();
            } catch (Throwable error) {
                error.printStackTrace();
                check("proposal can enter review UI with no model manager", false);
            } finally {
                llm.dispose();
            }
        });
    }
}
