import com.example.protege.copilot.analysis.DirectEditPlanner;

/** Offline parser/router checks for Phase 3's conversational edit plan. */
public final class Phase3PlannerTest {
    public static void main(String[] args) {
        DirectEditPlanner.Plan answer = DirectEditPlanner.parse(
                "{\"mode\":\"answer\",\"answer\":\"Use an object property.\"}");
        require(answer.mode() == DirectEditPlanner.Plan.Mode.ANSWER, "question stays answer");

        DirectEditPlanner.Plan edit = DirectEditPlanner.parse(
                "{\"mode\":\"edit\",\"summary\":\"Add child\",\"operations\":["
                + "{\"type\":\"add_class\",\"name\":\"ResearchProject\","
                + "\"label\":\"Research project\",\"parentIri\":\"http://example.org#Project\"}]}" );
        require(edit.mode() == DirectEditPlanner.Plan.Mode.EDIT, "edit recognised");
        require(edit.operations().size() == 1, "one operation parsed");
        require("add_class".equals(edit.operations().get(0).type()), "operation preserved");

        DirectEditPlanner.Plan invalid = DirectEditPlanner.parse("not JSON");
        require(invalid.mode() == DirectEditPlanner.Plan.Mode.ERROR, "invalid output rejected");
        System.out.println("Phase 3 planner smoke test passed.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
