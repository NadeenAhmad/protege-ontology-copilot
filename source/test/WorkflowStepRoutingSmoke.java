package com.example.protege.copilot.ui;

import com.example.protege.copilot.analysis.Methodology;

/** Runs without Protégé or network. */
public final class WorkflowStepRoutingSmoke {
    public static void main(String[] args) {
        expect(true, "2. Inputs");                       // generic workflow
        expect(true, "2. Add optional context");         // Direct NL->OWL
        expect(true, "2. Add optional context and reuse"); // NeOn-GPT
        expect(true, "2. Add curated reuse/context");     // old wording
        expect(true, "2. Add CQs and design patterns");   // Ontogenia
        expect(true, "2. Add schema and context");        // RIGOR-Lite (v0.9.7)
        expect(false, "1. Specify ontology requirements");
        expect(false, "3. Run staged NeOn-GPT generation");
        expect(false, "4. Review changes");
        expect(false, "");
        expect(false, null);
        // Contract: every executable method's Step 2 must route to InputsPanel.
        // This catches a new workflow label being added without updating the router.
        int executable = 0;
        for (Methodology method : Methodology.all()) {
            if (!method.executable()) continue;
            executable++;
            if (method.workflowSteps().size() < 2) {
                throw new AssertionError("Missing Step 2 for " + method.name());
            }
            expect(true, method.workflowSteps().get(1));
        }
        if (executable != 4) {
            throw new AssertionError("Expected four executable methods, got " + executable);
        }
        System.out.println("WORKFLOW STEP 2 NAVIGATION SMOKE PASSED (Direct NL→OWL, NeOn-GPT, Ontogenia, RIGOR-Lite)");
    }

    private static void expect(boolean want, String label) {
        boolean actual = WorkflowStepRouting.isInputsStep(label);
        if (actual != want) {
            throw new AssertionError("Step 2 route for " + label + ": " + actual + " != " + want);
        }
    }
}
