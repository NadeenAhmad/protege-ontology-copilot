package com.example.protege.copilot.verification;

import org.semanticweb.owlapi.model.OWLOntology;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Runs the configured OWL reasoner against an already detached snapshot.
 * Never calls the active Protégé ontology manager and always disposes its reasoner.
 * An unknown or incomplete result is never labelled CONSISTENT.
 */
public final class DetachedReasonerVerifier {
    public enum Status { CONSISTENT, INCONSISTENT, UNSATISFIABLE, UNAVAILABLE, ERROR }

    public static final class Result {
        private final Status status;
        private final String message;
        private final int unsatisfiableClassCount;
        private final List<String> examples;
        private final List<Object> classes;
        private Result(Status status, String message, int count, List<String> examples) {
            this(status, message, count, examples, Collections.emptyList());
        }
        private Result(Status status, String message, int count, List<String> examples, List<?> classes) {
            this.status = status;
            this.message = message;
            this.unsatisfiableClassCount = count;
            this.examples = Collections.unmodifiableList(new ArrayList<>(examples));
            this.classes = Collections.unmodifiableList(new ArrayList<Object>(classes));
        }
        public Status status() { return status; }
        public String message() { return message; }
        public int unsatisfiableClassCount() { return unsatisfiableClassCount; }
        public List<String> unsatisfiableClassExamples() { return examples; }
        /** The unsatisfiable classes themselves (OWLClass objects), at most 50, for explanations. */
        public List<Object> unsatisfiableClasses() { return classes; }
        public boolean blocksApply() {
            return status == Status.INCONSISTENT || status == Status.UNSATISFIABLE;
        }
        public boolean verified() { return status == Status.CONSISTENT; }
    }

    private DetachedReasonerVerifier() { }

    public static Result check(Object reasonerFactory, OWLOntology snapshot) {
        if (snapshot == null) return outcome(Status.ERROR, "Reasoner snapshot is missing.");
        if (reasonerFactory == null) return unavailable();
        String factoryName = reasonerFactory.getClass().getName();
        if (factoryName.contains("NoOpReasoner") || factoryName.contains("ToldReasoner")) return unavailable();
        Object reasoner = null;
        try {
            reasoner = createReasoner(reasonerFactory, snapshot);
            if (reasoner == null) return unavailable();
            Object value = invokeNoArg(reasoner, "isConsistent");
            if (!(value instanceof Boolean)) {
                return outcome(Status.ERROR, "Reasoner returned no definite boolean consistency result.");
            }
            if (Boolean.FALSE.equals(value)) {
                return outcome(Status.INCONSISTENT,
                        "Reasoner check: inconsistent: the axioms contradict each other, so the "
                        + "ontology can have no model. See the Quality check tab for why; resolve it before Apply.");
            }
            Object unsatisfiableNode = invokeNoArg(reasoner, "getUnsatisfiableClasses");
            Object entities = invokeNoArg(unsatisfiableNode, "getEntitiesMinusBottom");
            if (!(entities instanceof Set)) {
                return outcome(Status.ERROR, "Reasoner did not return a valid unsatisfiable-class set.");
            }
            Set<?> classes = (Set<?>) entities;
            if (!classes.isEmpty()) {
                List<String> examples = new ArrayList<>();
                List<Object> objects = new ArrayList<>();
                for (Object cls : classes) {
                    if (examples.size() < 20) examples.add(String.valueOf(cls));
                    if (objects.size() < 50) objects.add(cls);
                }
                Collections.sort(examples);
                objects.sort((a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
                List<String> names = new ArrayList<>();
                for (String example : examples) if (names.size() < 6) names.add(shortName(example));
                return new Result(Status.UNSATISFIABLE,
                        "Reasoner check: ontology is consistent, but " + classes.size()
                                + " named class(es) are unsatisfiable (can have no instances): "
                                + String.join(", ", names) + (classes.size() > names.size() ? ", …" : "")
                                + ". See the Quality check tab for why.",
                        classes.size(), examples, objects);
            }
            return outcome(Status.CONSISTENT,
                    "Reasoner check: consistent. No unsatisfiable named classes reported.");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return outcome(Status.ERROR, "Reasoner check failed: " + rootMessage(e));
        } finally {
            if (reasoner != null) {
                try { invokeNoArg(reasoner, "dispose"); }
                catch (ReflectiveOperationException | RuntimeException ignored) {
                    // The disposed reasoner is always a temporary instance, not Protégé's live reasoner.
                }
            }
        }
    }

    public static Result unavailable() {
        return outcome(Status.UNAVAILABLE,
                "Reasoner check unavailable. Select and configure a real reasoner in Protégé's Reasoner menu.");
    }

    public static Result error(String detail) { return outcome(Status.ERROR, detail); }

    private static Result outcome(Status status, String message) {
        return new Result(status, message, 0, Collections.emptyList());
    }

    /** "http://x.org/onto#Herbivore" or "<…/Herbivore>" → "Herbivore". */
    public static String shortName(String iri) {
        String text = iri == null ? "" : iri.trim();
        if (text.startsWith("<") && text.endsWith(">")) text = text.substring(1, text.length() - 1);
        int cut = Math.max(text.lastIndexOf('#'), text.lastIndexOf('/'));
        String local = cut >= 0 && cut < text.length() - 1 ? text.substring(cut + 1) : text;
        return local.isEmpty() ? text : local;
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

    private static Object invokeNoArg(Object target, String name) throws ReflectiveOperationException {
        if (target == null) throw new NoSuchMethodException("Missing object for " + name);
        try { return target.getClass().getMethod(name).invoke(target); }
        catch (InvocationTargetException e) { throw unwrap(e); }
    }

    private static ReflectiveOperationException unwrap(InvocationTargetException ex) {
        Throwable cause = ex.getCause();
        return new ReflectiveOperationException(cause == null ? ex.toString() : cause.toString(), cause);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        String msg = current.getMessage();
        return msg == null || msg.trim().isEmpty() ? current.getClass().getSimpleName() : msg.trim();
    }
}
