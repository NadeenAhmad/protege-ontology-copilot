package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLOntology;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Test double: same API as the real explainer; records calls, explains nothing. */
public final class ReasonerExplainer {
    public static final long DEFAULT_BUDGET_MILLIS = 12_000;
    public static final int DEFAULT_MAX_CLASSES = 3;
    public static int calls;
    public static final class Explanation {
        public boolean inconsistency() { return false; }
        public Object subject() { return null; }
        public List<OWLAxiom> axioms() { return Collections.emptyList(); }
        public boolean minimal() { return false; }
        public String note() { return ""; }
    }
    public static List<Explanation> explain(Object factory, OWLOntology snapshot, boolean inconsistent,
                                            List<?> unsatisfiable, long budget, int maxClasses) {
        calls++;
        return new ArrayList<>();
    }
}
