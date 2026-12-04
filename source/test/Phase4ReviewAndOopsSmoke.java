import com.example.protege.copilot.verification.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class Phase4ReviewAndOopsSmoke {
    private static int checks;
    static void ok(boolean result, String label) { checks++; if (!result) throw new AssertionError(label); }
    static void throwsError(Runnable run, String label) {
        checks++;
        try { run.run(); throw new AssertionError(label); }
        catch (IllegalArgumentException | IllegalStateException expected) { }
    }
    public static void main(String[] args) throws Exception {
        String oops = "<?xml version=\"1.0\"?><OOPSResponse><Pitfall><Code>P10</Code>"
                + "<Name>Missing disjointness</Name><Description>Review domains</Description>"
                + "</Pitfall></OOPSResponse>";
        AtomicInteger calls = new AtomicInteger();
        OopsVerificationClient.Transport fake = (u, xml) -> {
            calls.incrementAndGet();
            ok(OopsVerificationClient.SERVICE_URL.equals(u), "service URL");
            String body = new String(xml, java.nio.charset.StandardCharsets.UTF_8);
            ok(body.contains("<OOPSRequest>") && body.contains("XML"), "proper request XML");
            return oops;
        };
        throwsError(() -> {
            try { OopsVerificationClient.scanSerialized("<rdf/>", false, fake); }
            catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        }, "explicit consent");
        ok(calls.get() == 0, "never upload without consent");
        List<VerificationFinding> pitfalls = OopsVerificationClient.scanSerialized("<rdf/>", true, fake);
        ok(calls.get() == 1 && pitfalls.size() == 1, "online response parsed");
        ok(pitfalls.get(0).blocksApproval(), "OOPS findings require expert review");
        String tricky = "<rdf>]]>hello</rdf>";
        OopsVerificationClient.scanSerialized(tricky, true, (u, body) -> {
            String xml = new String(body, java.nio.charset.StandardCharsets.UTF_8);
            ok(xml.contains("]]]]><![CDATA[>"), "CDATA safely segmented");
            return "<OOPSResponse/>";
        });
        throwsError(() -> {
            try { OopsVerificationClient.scanSerialized("x".repeat(3_000_001), true, fake); }
            catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        }, "oversized source rejected");
        throwsError(() -> {
            try { OopsVerificationClient.scanSerialized("<rdf/>", true, (u,b)->"<html>404</html>"); }
            catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        }, "service failure cannot look like success");
        throwsError(() -> {
            try { OopsXmlParser.parse("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><OOPSResponse>&x;</OOPSResponse>"); }
            catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalArgumentException(e); }
        }, "XML external entities denied");
        VerificationReviewSession s = new VerificationReviewSession();
        int token = s.revision();
        ok(s.setLocalResults(token, Collections.singletonList(new VerificationFinding(
                "CQ screening", "CQ-1", "Who teaches?", "Vocabulary candidate only", true))), "local results accepted");
        ok(s.localCompleted() && s.pendingDecisions() == 1, "CQ decision required");
        throwsError(() -> s.beginOops(token, false), "no silent upload");
        ok(s.beginOops(token, true), "explicit upload permission recorded");
        ok(s.completeOops(token, pitfalls), "OOPS response accepted");
        ok(s.pendingDecisions() == 2, "two independent review findings");
        VerificationFinding cq = s.findings().get(0);
        throwsError(() -> cq.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, ""), "decision requires reason");
        cq.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "Vocabulary matches the proposed competency question");
        ok(s.pendingDecisions() == 1, "accepted CQ unblocks only its own finding");
        int fresh = s.invalidate();
        ok(fresh == token+1 && s.findings().isEmpty(), "edit clears stale decisions");
        ok(s.oopsStatus() == VerificationReviewSession.OopsStatus.STALE, "OOPS stale after edit");
        ok(!s.completeOops(token, Collections.emptyList()), "old async scan cannot replace results");
        throwsError(() -> s.skipStaleOops(fresh, ""), "skip requires recorded rationale");
        ok(s.skipStaleOops(fresh, "Confidential draft; remote scan deferred"), "stale scan skipped explicitly");
        ok(s.oopsDetail().contains("not verified"), "skip must not look like OOPS pass");
        ok(s.beginOops(fresh, true), "new consent permits rescan");
        ok(s.failOops(fresh, "network error"), "service failure recorded");
        ok(s.oopsStatus() == VerificationReviewSession.OopsStatus.UNAVAILABLE, "error not pass");
        VerificationFinding hard = new VerificationFinding("OWL 2 DL", "OWL2DL-1", "Invalid OWL", "punning", false, true);
        throwsError(() -> hard.decide(VerificationFinding.Decision.ACCEPTED_WITH_REASON, "Accept"), "formal hard block unwaivable");
        ok(s.setLocalResults(fresh, Collections.singletonList(hard)) && s.pendingDecisions() == 1, "formal blocker preserved");
        throwsError(() -> s.setLocalResults(fresh, Collections.singletonList(cq)), "old decision cannot be imported");
        System.out.println("PHASE 4 OOPS / CONSENT / REVIEW: " + checks + " assertions passed");
    }
}
