package com.example.protege.copilot.analysis;

/**
 * Conversational edits: the plan format for deletions, renames, translations and
 * comments, and the prompt rules that keep them conversational. Standalone: no OWLAPI
 * manager, Caffeine, Protégé or network needed.
 */
public final class ControlledRemovalSmokeTest {
    public static void main(String[] args) {
        DirectEditPlanner.Plan delete = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"I'll delete Dog.\","
                + "\"operations\":[{\"type\":\"delete_entity\",\"entityIri\":\"http://example.org/test#Dog\"}]}");
        must(delete.mode() == DirectEditPlanner.Plan.Mode.EDIT, "deletion JSON recognized as edit");
        must("delete_entity".equals(delete.operations().get(0).type()), "delete_entity preserved");
        must("http://example.org/test#Dog".equals(delete.operations().get(0).entityIri()), "entity IRI preserved");
        must("I'll delete Dog.".equals(delete.summary()), "summary kept for the reply");

        String unlink = "{\"mode\":\"edit\",\"summary\":\"Unlink only\",\"operations\":["
                + "{\"type\":\"remove_subclass\",\"subClassIri\":\"http://example.org/test#Subsection\","
                + "\"superClassIri\":\"http://example.org/test#Section\"}]}";
        DirectEditPlanner.Plan plan = DirectEditPlanner.parse(unlink);
        must("remove_subclass".equals(plan.operations().get(0).type()), "remove_subclass preserved");
        must("http://example.org/test#Section".equals(plan.operations().get(0).superClassIri()),
                "parent IRI preserved");

        DirectEditPlanner.Plan translate = DirectEditPlanner.parse("{\"mode\":\"edit\",\"summary\":\"Italian labels\","
                + "\"operations\":[{\"type\":\"add_label\",\"entityIri\":\"http://example.org/test#Dog\","
                + "\"label\":\"Cane\",\"lang\":\"IT\"},{\"type\":\"add_comment\",\"entityIri\":"
                + "\"http://example.org/test#Dog\",\"comment\":\"A domestic dog.\",\"lang\":\"en\"}]}");
        must(translate.operations().size() == 2, "two operations");
        must("it".equals(translate.operations().get(0).lang()), "language tag normalised");
        must("Cane".equals(translate.operations().get(0).label()), "translated label kept");
        must("add_comment".equals(translate.operations().get(1).type()), "add_comment preserved");

        String prompt = DirectEditPlanner.systemPrompt();
        for (String operation : new String[]{"add_class", "delete_entity", "remove_subclass",
                "set_label", "add_label", "set_comment", "add_comment"}) {
            must(prompt.contains(operation), "prompt offers " + operation);
        }
        must(prompt.contains("NEVER use remove_subclass to delete a class"), "model warned about class deletion");
        must(prompt.contains("Never ask for X's parent"), "deleting a class never asks for its parent");
        must(prompt.contains("CONVERSATION SO FAR"), "prompt uses the conversation");
        String user = DirectEditPlanner.userPrompt(new com.example.protege.copilot.model.CopilotProject(), "ctx",
                java.util.Arrays.asList("You: delete dog", "Copilot: Which Dog?"), "the one under Animal");
        must(user.contains("CONVERSATION SO FAR\nYou: delete dog\nCopilot: Which Dog?"), "history sent in order");
        must(user.endsWith("USER MESSAGE\nthe one under Animal"), "current message last");
        System.out.println("CONVERSATIONAL EDIT PLANNER SMOKE TEST PASSED");
    }

    private static void must(boolean good, String message) {
        if (!good) throw new AssertionError(message);
    }
}
