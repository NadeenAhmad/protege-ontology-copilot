package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.ChangeProposal;
import com.example.protege.copilot.verification.DetachedOntologySnapshot;
import com.example.protege.copilot.verification.AxiomText;
import com.example.protege.copilot.verification.DetachedReasonerVerifier;
import com.example.protege.copilot.verification.ReasonerExplainer;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.model.OWLOntology;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Protégé adapter for the detached verification reasoner. The verification
 * itself is implemented by DetachedReasonerVerifier on Phase 2's snapshot.
 * No change to the active ontology or the live reasoner is made here.
 */
public final class ProposalReasonerValidator {
    public enum Status { CONSISTENT, INCONSISTENT, UNSATISFIABLE, UNAVAILABLE, ERROR }

    public static final class Result {
        private final DetachedReasonerVerifier.Result delegate;
        private final List<ReasonerExplainer.Explanation> explanations;
        private Result(DetachedReasonerVerifier.Result value) {
            this(value, Collections.<ReasonerExplainer.Explanation>emptyList());
        }
        private Result(DetachedReasonerVerifier.Result value, List<ReasonerExplainer.Explanation> why) {
            delegate = value;
            explanations = Collections.unmodifiableList(new ArrayList<>(why));
        }
        public Status status() { return Status.valueOf(delegate.status().name()); }
        public String message() { return delegate.message(); }
        public int unsatisfiableClassCount() { return delegate.unsatisfiableClassCount(); }
        public boolean blocksApply() { return delegate.blocksApply(); }
        /** The unsatisfiable classes (OWLClass objects), sorted, at most 50. */
        public List<Object> unsatisfiableClasses() { return delegate.unsatisfiableClasses(); }
        /** Why: the axioms behind the inconsistency or each explained unsatisfiable class. */
        public List<ReasonerExplainer.Explanation> explanations() { return explanations; }

        /** Plain text of {@link #explanations()}, for the repair prompt and the saved report. */
        public String explanationText() {
            if (explanations.isEmpty()) return "";
            StringBuilder out = new StringBuilder();
            for (ReasonerExplainer.Explanation why : explanations) {
                out.append(why.inconsistency() ? "Inconsistency"
                        : "Unsatisfiable class " + DetachedReasonerVerifier.shortName(
                                String.valueOf(why.subject())));
                out.append(why.minimal() ? " is caused by these " + why.axioms().size()
                        + " axioms together (removing any one of them removes the problem):\n"
                        : ": " + why.note() + "\n");
                for (Object axiom : why.axioms()) out.append("  - ").append(AxiomText.render(axiom)).append('\n');
            }
            int unexplained = delegate.unsatisfiableClassCount() - explanations.size();
            if (!explanations.get(0).inconsistency() && unexplained > 0) {
                out.append("(").append(unexplained).append(" more unsatisfiable class(es) not explained; "
                        + "they often share a cause with the ones above.)\n");
            }
            return out.toString().trim();
        }
    }

    private ProposalReasonerValidator() { }

    public static Result validate(OWLModelManager modelManager, ChangeProposal proposal) {
        if (modelManager == null || proposal == null) {
            return new Result(DetachedReasonerVerifier.error("No active Protégé model/review proposal."));
        }
        if (proposal.selectedOntologyChanges().isEmpty()) {
            return new Result(DetachedReasonerVerifier.error("Select proposed changes before reasoner verification."));
        }
        try {
            return validateSnapshot(modelManager, DetachedOntologySnapshot.selectedProposal(proposal));
        } catch (Exception e) {
            return new Result(DetachedReasonerVerifier.error(
                    "Could not create detached proposal snapshot: " + e.getMessage()));
        }
    }

    /** Since 0.9.28: a failed check with this message. */
    public static Result failed(String message) {
        return new Result(DetachedReasonerVerifier.error(message));
    }

    /** Since 0.9.28: the check of a detached copy made elsewhere (ProposalReasonerWithout leaves rows out of it). */
    public static Result validateDetached(OWLModelManager modelManager, OWLOntology snapshot) {
        if (modelManager == null || snapshot == null) {
            return new Result(DetachedReasonerVerifier.error("No active Protégé model/review proposal."));
        }
        return validateSnapshot(modelManager, snapshot);
    }

    /** Check the CURRENT active ontology after Apply, never the old selected-proposal delta. */
    public static Result validateCurrent(OWLModelManager modelManager, OWLOntology activeOntology) {
        if (modelManager == null || activeOntology == null)
            return new Result(DetachedReasonerVerifier.error("No current Protégé ontology to check."));
        try {
            return validateSnapshot(modelManager, DetachedOntologySnapshot.currentOntology(activeOntology));
        } catch (Exception e) {
            return new Result(DetachedReasonerVerifier.error(
                    "Could not create detached current ontology snapshot: " + e.getMessage()));
        }
    }

    /**
     * Check a generated draft on its own (a detached copy) during an Ontogenia run: a short
     * budget for saying why, so the run does not wait long.
     */
    public static Result validateDraft(OWLModelManager modelManager, OWLOntology draft) {
        if (modelManager == null || draft == null)
            return new Result(DetachedReasonerVerifier.error("No Protégé model to take the reasoner from."));
        try {
            Object factory = reasonerFactory(modelManager);
            return factory instanceof Result ? (Result) factory : validateDraftWith(factory, draft);
        } catch (Exception e) {
            return new Result(DetachedReasonerVerifier.error("Could not copy the draft: " + e.getMessage()));
        }
    }

    /** As {@link #validateDraft}, with a given reasoner factory (tests pass HermiT's). */
    public static Result validateDraftWith(Object reasonerFactory, OWLOntology draft) throws Exception {
        return check(reasonerFactory, DetachedOntologySnapshot.currentOntology(draft), 4_000L, 2);
    }

    private static Result validateSnapshot(OWLModelManager modelManager, OWLOntology snapshot) {
        Object factory = reasonerFactory(modelManager);
        if (factory instanceof Result) return (Result) factory;
        return check(factory, snapshot, ReasonerExplainer.DEFAULT_BUDGET_MILLIS, ReasonerExplainer.DEFAULT_MAX_CLASSES);
    }

    /**
     * Protégé's selected reasoner factory, or the Result saying why there is none. Since 0.9.26,
     * when no real reasoner is selected (Protégé's default is none), the installed HermiT is used,
     * so the user does not have to choose one in the Reasoner menu first.
     */
    private static Object reasonerFactory(OWLModelManager modelManager) {
        Object factory;
        try {
            Object manager = modelManager.getOWLReasonerManager();
            if (manager == null) return new Result(DetachedReasonerVerifier.unavailable());
            Object info = manager.getClass().getMethod("getCurrentReasonerFactory").invoke(manager);
            if (info == null || isPlaceholder(info)) info = installedHermit(manager);
            if (info == null) return new Result(DetachedReasonerVerifier.unavailable());
            factory = info.getClass().getMethod("getReasonerFactory").invoke(info);
            if (factory == null) return new Result(DetachedReasonerVerifier.unavailable());
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            return new Result(DetachedReasonerVerifier.error(
                    "Could not read Protégé's selected reasoner factory: " + cause.getMessage()));
        }
        return factory;
    }

    /**
     * Since 0.9.28: whether the reasoner check can run at all (a reasoner is selected, or HermiT or Pellet is
     * installed). Unknown counts as yes, so the run window never warns without reason.
     */
    public static boolean reasonerAvailable(OWLModelManager modelManager) {
        if (modelManager == null) return true;
        Object factory = reasonerFactory(modelManager);
        return !(factory instanceof Result)
                || ((Result) factory).status() != Status.UNAVAILABLE;
    }

    /** Protégé's "None" (NoOp) and "told" reasoners answer nothing about consistency. */
    private static boolean isPlaceholder(Object info) {
        String name = info.getClass().getName();
        return name.contains("NoOpReasoner") || name.contains("ToldReasoner");
    }

    /** The installed HermiT (it ships with Protégé), else Pellet; null when neither is installed. */
    static Object installedHermit(Object manager) throws ReflectiveOperationException {
        Object installed = manager.getClass().getMethod("getInstalledReasonerFactories").invoke(manager);
        if (!(installed instanceof java.util.Collection)) return null;
        Object pellet = null;
        for (Object info : (java.util.Collection<?>) installed) {
            if (info == null || isPlaceholder(info)) continue;
            String name = String.valueOf(info.getClass().getMethod("getReasonerName").invoke(info))
                    .toLowerCase(java.util.Locale.ROOT);
            if (name.contains("hermit")) return info;
            if (name.contains("pellet") && pellet == null) pellet = info;
        }
        return pellet;
    }

    private static Result check(Object factory, OWLOntology snapshot, long explainMillis, int explainClasses) {
        DetachedReasonerVerifier.Result checked = DetachedReasonerVerifier.check(factory, snapshot);
        if (!checked.blocksApply()) return new Result(checked);
        // Say why: the axioms behind the inconsistency or each unsatisfiable class.
        List<ReasonerExplainer.Explanation> why = ReasonerExplainer.explain(factory, snapshot,
                checked.status() == DetachedReasonerVerifier.Status.INCONSISTENT,
                checked.unsatisfiableClasses(), explainMillis, explainClasses);
        return new Result(checked, why);
    }
}
