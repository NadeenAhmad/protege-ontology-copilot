package com.example.protege.copilot.ui;

/**
 * Small pure-Java helper for mapping the displayed Step 2 workflow label
 * to the shared Inputs editor. Keeping the labels here prevents the staged
 * method workflows (including Ontogenia) from silently reopening Project brief.
 */
final class WorkflowStepRouting {
    private WorkflowStepRouting() { }

    static boolean isInputsStep(String label) {
        if (label == null) {
            return false;
        }
        String step = label.trim();
        return "2. Inputs".equals(step)
                || "2. Add optional context".equals(step)
                || "2. Add optional context and reuse".equals(step)
                || "2. Add curated reuse/context".equals(step)
                || "2. Add CQs and design patterns".equals(step)
                || "2. Add schema and context".equals(step);
    }
}
