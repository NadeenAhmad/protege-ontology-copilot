import com.example.protege.copilot.verification.VerificationFinding;
import com.example.protege.copilot.verification.OopsXmlParser;
import java.util.List;

public class Phase4OopsVerificationSmoke {
    public static void main(String[] args) throws Exception {
        String xml = "<?xml version=\"1.0\"?><oops:OOPSResponse "
                + "xmlns:oops=\"http://www.oeg-upm.net/oops\">"
                + "<oops:Pitfall><oops:Code>P10</oops:Code>"
                + "<oops:Name>Missing disjointness</oops:Name>"
                + "<oops:Description>Domain judgement needed</oops:Description>"
                + "<oops:Affects><oops:AffectedElement>http://example.org/Class1</oops:AffectedElement>"
                + "</oops:Affects></oops:Pitfall>"
                + "<oops:Warning><oops:Name>Warning X</oops:Name></oops:Warning>"
                + "</oops:OOPSResponse>";
        List<VerificationFinding> findings = OopsXmlParser.parse(xml);
        if (findings.size() != 2 || !"P10".equals(findings.get(0).code())) throw new AssertionError("OOPS parse");
        if (!findings.get(0).detail().contains("http://example.org/Class1")) throw new AssertionError("IRI lost");
        if (!findings.get(0).blocksApproval()) throw new AssertionError("Must ask domain expert");
        try {
            findings.get(0).decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "");
            throw new AssertionError("Missing justification must fail");
        } catch (IllegalArgumentException expected) { }
        findings.get(0).decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON,
                "Classes intentionally overlap according to requirements");
        if (findings.get(0).blocksApproval()) throw new AssertionError("Accepted with reason");
        findings.get(0).decide(VerificationFinding.Decision.NEEDS_CORRECTION, "Review the class hierarchy");
        if (!findings.get(0).blocksApproval()) throw new AssertionError("Needs correction blocks");
        findings.get(0).decide(VerificationFinding.Decision.NOT_APPLICABLE, "Not relevant to scope");
        if (findings.get(0).blocksApproval()) throw new AssertionError("N/A releases block");
        VerificationFinding hard = new VerificationFinding("OWL 2 DL profile", "OWL2DL-1",
                "Profile violation", "Illegal property punning", false, true);
        if (!hard.blocksApproval()) throw new AssertionError("OWL 2 DL must block Apply");
        try {
            hard.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "I choose to ignore it");
            throw new AssertionError("OWL 2 DL errors cannot be waived");
        } catch (IllegalArgumentException expected) { }
        try { OopsXmlParser.parse("<!DOCTYPE x [ <!ENTITY a SYSTEM 'file:///etc/passwd'> ]><x>&a;</x>");
            throw new AssertionError("XXE was not refused");
        } catch (Exception expected) { }
        try { OopsXmlParser.parse("<html><body>service outage</body></html>");
            throw new AssertionError("Unrecognized response must not look clean");
        } catch (IllegalArgumentException expected) { }
        System.out.println("VERIFICATION: 9 smoke assertions passed");
    }
}
