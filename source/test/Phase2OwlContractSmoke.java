import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import com.example.protege.copilot.verification.Owl2DlProfileVerifier;
import com.example.protege.copilot.verification.VerificationFinding;
import org.semanticweb.owlapi.model.*;

/** Runs with OWLAPI-shaped test doubles; it does NOT verify actual OWLAPI binary compatibility. */
public final class Phase2OwlContractSmoke {
 private static int checks;
 private static void check(boolean result, String reason) { checks++; if (!result) throw new AssertionError(reason); }
 public static void main(String[] args) throws Exception {
  OWLAxiom a = new OWLAxiom("base"), b = new OWLAxiom("import"), c = new OWLAxiom("selected");
  OWLOntology target = new OWLOntology(a);
  OWLOntology imported = new OWLOntology(b);
  target.include(imported);
  ChangeProposal proposal = new ChangeProposal(target, new AddAxiom(target,c),new RemoveAxiom(imported,b));
  OWLOntology snapshot = DetachedOntologySnapshot.selectedProposal(proposal);
  check(snapshot.getAxioms().contains(a), "base axiom missing");
  check(snapshot.getAxioms().contains(c), "selected addition missing");
  check(!snapshot.getAxioms().contains(b), "selected imported removal ignored");
  check(target.getAxioms().contains(a) && !target.getAxioms().contains(c),"target mutated");
  check(imported.getAxioms().contains(b),"imported ontology mutated");
  check(DetachedOntologySnapshot.currentOntology(target).getAxioms().contains(b),"import closure missing");
  OWLOntology other = new OWLOntology();
  boolean refused = false;
  try { DetachedOntologySnapshot.selectedProposal(new ChangeProposal(target,new AddAxiom(other,c))); }
  catch (IllegalArgumentException expected) { refused=true; }
  check(refused,"cross-closure edit accepted");
  refused=false;
  try { DetachedOntologySnapshot.selectedProposal(new ChangeProposal(target,new OWLOntologyChange(target))); }
  catch (IllegalArgumentException expected) { refused=true; }
  check(refused,"unsupported edit accepted");
  refused=false;
  try { DetachedOntologySnapshot.selectedProposal(new ChangeProposal(target)); }
  catch (IllegalArgumentException expected) { refused=true; }
  check(refused,"no selected changes accepted");
  OWLAxiom overlap = new OWLAxiom("shared");
  OWLOntology one = new OWLOntology(overlap), two = new OWLOntology(overlap);
  one.include(two);
  OWLOntology overlapping = DetachedOntologySnapshot.selectedProposal(new ChangeProposal(one,new RemoveAxiom(one,overlap)));
  check(overlapping.getAxioms().contains(overlap),"removed an axiom still asserted by another import");
  Owl2DlProfileVerifier.Result good = Owl2DlProfileVerifier.check(snapshot);
  check(good.passed() && good.violationCount()==0,"valid profile not passed");
  Owl2DlProfileVerifier.Result bad = Owl2DlProfileVerifier.check(new OWLOntology(new OWLAxiom("INVALID_punning")));
  check(bad.status()==Owl2DlProfileVerifier.Status.VIOLATIONS,"profile failure not returned");
  check(bad.violationCount()==1 && bad.findings().size()==1,"formal violations not reported");
  VerificationFinding finding=bad.findings().get(0);
  check(finding.hardBlock() && finding.blocksApproval(),"formal issues must block");
  refused=false;
  try { finding.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON,"accepted"); }
  catch (IllegalArgumentException expected) { refused=true; }
  check(refused,"formal issues were waived");
  check(Owl2DlProfileVerifier.check(null).status()==Owl2DlProfileVerifier.Status.ERROR,"null snapshot passed");
  System.out.println("PHASE 2 OWL SNAPSHOT/PROFILE CONTRACT (TEST DOUBLES) PASS: "+checks+" assertions");
 }
}
