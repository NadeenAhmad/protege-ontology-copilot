package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import uk.ac.manchester.cs.owlapi.modularity.ModuleType;
import uk.ac.manchester.cs.owlapi.modularity.SyntacticLocalityModuleExtractor;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Why the reasoner said no: for an inconsistent ontology, or for each unsatisfiable class,
 * one minimal set of axioms that together cause it (a justification).
 *
 * <p>Black-box and read-only. It runs the reasoner the user selected in Protégé on small
 * temporary ontologies built from the detached snapshot: first the locality-based module of
 * the class (which contains every justification), then QuickXplain (Junker, 2004) to shrink
 * that to a minimal set. Nothing here touches the active ontology or Protégé's live reasoner,
 * and every temporary reasoner is disposed. A time budget bounds the whole explanation; when
 * it runs out, the axioms that mention the class are returned instead, marked incomplete.</p>
 */
public final class ReasonerExplainer {

    /** Default time for all explanations of one reasoner result. */
    public static final long DEFAULT_BUDGET_MILLIS = 12_000;
    /** How many unsatisfiable classes are explained; the rest are only named. */
    public static final int DEFAULT_MAX_CLASSES = 3;
    private static final int FALLBACK_AXIOMS = 15;

    /** One explained problem. */
    public static final class Explanation {
        private final boolean inconsistency;
        private final Object subject;
        private final List<OWLAxiom> axioms;
        private final boolean minimal;
        private final String note;

        Explanation(boolean inconsistency, Object subject, List<OWLAxiom> axioms,
                    boolean minimal, String note) {
            this.inconsistency = inconsistency;
            this.subject = subject;
            this.axioms = Collections.unmodifiableList(new ArrayList<>(axioms));
            this.minimal = minimal;
            this.note = note == null ? "" : note;
        }

        /** True when the whole ontology is inconsistent; false for one unsatisfiable class. */
        public boolean inconsistency() { return inconsistency; }

        /** The unsatisfiable class, or null for an inconsistency. */
        public Object subject() { return subject; }

        /** The axioms that together cause the problem. */
        public List<OWLAxiom> axioms() { return axioms; }

        /** True when removing any one of {@link #axioms()} removes the problem. */
        public boolean minimal() { return minimal; }

        /** Why the explanation is not minimal, when it is not. */
        public String note() { return note; }
    }

    /** Raised inside the search when the budget is spent. */
    private static final class OutOfTime extends RuntimeException {
        OutOfTime() { super("explanation time budget spent", null, false, false); }
    }

    private final Object factory;
    private final OWLOntologyManager scratch = OWLManager.createOWLOntologyManager();
    private final long deadline;
    private int reasonerCalls;

    private ReasonerExplainer(Object factory, long budgetMillis) {
        this.factory = factory;
        this.deadline = System.currentTimeMillis() + Math.max(500, budgetMillis);
    }

    /**
     * @param reasonerFactory the factory of the reasoner selected in Protégé
     * @param snapshot        the detached ontology the reasoner judged
     * @param inconsistent    true when the reasoner found the ontology inconsistent
     * @param unsatisfiable   the unsatisfiable classes it reported (OWLClass objects)
     */
    public static List<Explanation> explain(Object reasonerFactory, OWLOntology snapshot,
                                            boolean inconsistent, List<?> unsatisfiable,
                                            long budgetMillis, int maxClasses) {
        List<Explanation> out = new ArrayList<>();
        if (reasonerFactory == null || snapshot == null) return out;
        ReasonerExplainer explainer = new ReasonerExplainer(reasonerFactory, budgetMillis);
        if (inconsistent) {
            out.add(explainer.explainInconsistency(snapshot));
            return out;
        }
        if (unsatisfiable == null) return out;
        for (Object candidate : unsatisfiable) {
            if (out.size() >= Math.max(0, maxClasses)) break;
            if (!(candidate instanceof OWLClass)) continue;
            out.add(explainer.explainClass(snapshot, (OWLClass) candidate));
        }
        return out;
    }

    private Explanation explainInconsistency(OWLOntology snapshot) {
        List<OWLAxiom> candidates = logical(snapshot.getAxioms());
        try {
            if (!holds(candidates, null)) {
                return new Explanation(true, null, Collections.<OWLAxiom>emptyList(), false,
                        "The inconsistency could not be reproduced on the logical axioms alone.");
            }
            List<OWLAxiom> minimal = quickXplain(new ArrayList<OWLAxiom>(), false, candidates, null);
            return new Explanation(true, null, minimal, true, "");
        } catch (OutOfTime e) {
            return new Explanation(true, null, Collections.<OWLAxiom>emptyList(), false,
                    "Not narrowed down within the time limit. Untick recent rows one at a time, "
                    + "or use Protégé's own explanation (Reasoner ▸ Explain inconsistent ontology).");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new Explanation(true, null, Collections.<OWLAxiom>emptyList(), false,
                    "Explanation failed: " + rootMessage(e));
        }
    }

    private Explanation explainClass(OWLOntology snapshot, OWLClass cls) {
        List<OWLAxiom> candidates;
        try {
            Set<OWLEntity> signature = Collections.<OWLEntity>singleton(cls);
            SyntacticLocalityModuleExtractor extractor = new SyntacticLocalityModuleExtractor(
                    snapshot.getOWLOntologyManager(), snapshot, ModuleType.STAR);
            candidates = logical(extractor.extract(signature));
        } catch (RuntimeException e) {
            candidates = logical(snapshot.getAxioms());
        }
        try {
            if (!holds(candidates, cls)) {
                return new Explanation(false, cls, mentioning(candidates, cls), false,
                        "The reasoner did not reproduce the problem on this part of the ontology.");
            }
            List<OWLAxiom> minimal = quickXplain(new ArrayList<OWLAxiom>(), false, candidates, cls);
            return new Explanation(false, cls, minimal, true, "");
        } catch (OutOfTime e) {
            return new Explanation(false, cls, mentioning(candidates, cls), false,
                    "Not narrowed down within the time limit; these are the axioms that mention it.");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new Explanation(false, cls, mentioning(candidates, cls), false,
                    "Explanation failed (" + rootMessage(e) + "); these are the axioms that mention it.");
        }
    }

    /**
     * QuickXplain: a minimal subset X of {@code candidates} such that background ∪ X still
     * shows the problem, given that background ∪ candidates does and background alone does
     * not. About k·log(n/k) reasoner calls for a justification of k axioms out of n.
     */
    private List<OWLAxiom> quickXplain(List<OWLAxiom> background, boolean backgroundChanged,
                                       List<OWLAxiom> candidates, OWLClass cls)
            throws ReflectiveOperationException {
        if (backgroundChanged && holds(background, cls)) return new ArrayList<>();
        if (candidates.size() <= 1) return new ArrayList<>(candidates);
        int half = candidates.size() / 2;
        List<OWLAxiom> first = new ArrayList<>(candidates.subList(0, half));
        List<OWLAxiom> second = new ArrayList<>(candidates.subList(half, candidates.size()));
        List<OWLAxiom> withFirst = new ArrayList<>(background);
        withFirst.addAll(first);
        List<OWLAxiom> fromSecond = quickXplain(withFirst, !first.isEmpty(), second, cls);
        List<OWLAxiom> withSecond = new ArrayList<>(background);
        withSecond.addAll(fromSecond);
        List<OWLAxiom> fromFirst = quickXplain(withSecond, !fromSecond.isEmpty(), first, cls);
        List<OWLAxiom> result = new ArrayList<>(fromFirst);
        result.addAll(fromSecond);
        return result;
    }

    /** Does this set of axioms still show the problem? (Inconsistent, or {@code cls} unsatisfiable.) */
    private boolean holds(List<OWLAxiom> axioms, OWLClass cls) throws ReflectiveOperationException {
        if (System.currentTimeMillis() > deadline) throw new OutOfTime();
        reasonerCalls++;
        Set<OWLAxiom> content = new LinkedHashSet<>(axioms);
        if (cls != null) content.add(scratch.getOWLDataFactory().getOWLDeclarationAxiom(cls));
        OWLOntology ontology;
        try {
            ontology = scratch.createOntology(content);
        } catch (Exception e) {
            throw new ReflectiveOperationException("Could not build a temporary ontology: " + e.getMessage(), e);
        }
        Object reasoner = null;
        try {
            reasoner = createReasoner(factory, ontology);
            Object consistent = invoke(reasoner, "isConsistent");
            if (!(consistent instanceof Boolean)) {
                throw new ReflectiveOperationException("Reasoner gave no consistency answer.");
            }
            if (!((Boolean) consistent)) return true;
            if (cls == null) return false;
            Object satisfiable = invokeWith(reasoner, "isSatisfiable", cls);
            if (!(satisfiable instanceof Boolean)) {
                throw new ReflectiveOperationException("Reasoner gave no satisfiability answer.");
            }
            return !((Boolean) satisfiable);
        } finally {
            if (reasoner != null) {
                try { invoke(reasoner, "dispose"); } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            scratch.removeOntology(ontology);
        }
    }

    int reasonerCalls() { return reasonerCalls; }

    private static List<OWLAxiom> logical(Set<OWLAxiom> axioms) {
        List<OWLAxiom> out = new ArrayList<>();
        for (OWLAxiom axiom : axioms) {
            if (axiom.isLogicalAxiom()) {
                out.add(axiom);
            }
        }
        return out;
    }

    private static List<OWLAxiom> mentioning(List<OWLAxiom> axioms, OWLClass cls) {
        List<OWLAxiom> out = new ArrayList<>();
        for (OWLAxiom axiom : axioms) {
            if (out.size() >= FALLBACK_AXIOMS) break;
            if (axiom.getClassesInSignature().contains(cls)) out.add(axiom);
        }
        return out;
    }

    private static Object createReasoner(Object factory, OWLOntology ontology)
            throws ReflectiveOperationException {
        for (Method method : factory.getClass().getMethods()) {
            if (!method.getName().equals("createReasoner") || method.getParameterCount() != 1) continue;
            if (!method.getParameterTypes()[0].isAssignableFrom(ontology.getClass())) continue;
            try { return method.invoke(factory, ontology); }
            catch (InvocationTargetException e) { throw unwrap(e); }
        }
        throw new NoSuchMethodException("Selected factory has no createReasoner(OWLOntology) method.");
    }

    private static Object invoke(Object target, String name) throws ReflectiveOperationException {
        try { return target.getClass().getMethod(name).invoke(target); }
        catch (InvocationTargetException e) { throw unwrap(e); }
    }

    private static Object invokeWith(Object target, String name, Object argument)
            throws ReflectiveOperationException {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != 1) continue;
            if (!method.getParameterTypes()[0].isInstance(argument)) continue;
            try { return method.invoke(target, argument); }
            catch (InvocationTargetException e) { throw unwrap(e); }
        }
        throw new NoSuchMethodException("Reasoner has no " + name + " method for " + argument.getClass().getSimpleName());
    }

    private static ReflectiveOperationException unwrap(InvocationTargetException ex) {
        Throwable cause = ex.getCause();
        return new ReflectiveOperationException(cause == null ? ex.toString() : cause.toString(), cause);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.trim().isEmpty() ? current.getClass().getSimpleName() : message.trim();
    }
}
