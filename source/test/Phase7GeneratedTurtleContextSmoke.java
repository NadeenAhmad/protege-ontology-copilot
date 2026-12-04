import com.example.protege.copilot.verification.GeneratedTurtleReviewContext;

public class Phase7GeneratedTurtleContextSmoke {
    private static int assertions;
    private static void check(boolean ok, String message) {
        assertions++;
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        GeneratedTurtleReviewContext ctx = new GeneratedTurtleReviewContext();
        check(ctx.active().isEmpty(), "empty state");
        ctx.stage("@prefix : <urn:a#>. :A a :Concept.");
        check(ctx.active().isEmpty(), "staging is not activating");
        check(ctx.activateNewProposal().contains(":A"), "new proposal keeps its generated input");
        check(ctx.retainForCorrection().contains(":A"), "correction preserves original generation");
        check(ctx.retainForCorrection().contains(":A"), "subsequent corrections preserve original");
        ctx.stage("@prefix : <urn:b#>. :B a :Concept.");
        check(ctx.retainForCorrection().contains(":A"), "pending unrelated generation cannot replace active source");
        check(ctx.activateNewProposal().contains(":B"), "new unrelated proposal receives new input");
        check(!ctx.active().contains(":A"), "new proposal does not inherit former input");
        check(ctx.activateNewProposal().isEmpty(), "new non-generated proposal does not inherit Turtle");
        ctx.stage(null);
        check(ctx.activateNewProposal().isEmpty(), "null generation treated as absent");
        ctx.stage("Turtle");
        ctx.activateNewProposal();
        ctx.clear();
        check(ctx.active().isEmpty(), "discard clears original");
        check(ctx.retainForCorrection().isEmpty(), "discard prevents stale correction context");
        System.out.println("PHASE 7 GENERATED TURTLE REVIEW CONTEXT PASSED: " + assertions + " assertions");
    }
}
