package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLEquivalentClassesAxiom;
import org.semanticweb.owlapi.model.OWLObjectAllValuesFrom;
import org.semanticweb.owlapi.model.OWLObjectIntersectionOf;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyExpression;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLObjectSomeValuesFrom;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLSubClassOfAxiom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Local checks of an Ontogenia draft, before the revised prompt's final call. What they
 * find goes into that call's prompt; the findings that are certain from the axioms alone
 * are also shown as review warnings.
 * <ul>
 *   <li>a pattern property whose domain or range the draft changed;</li>
 *   <li>yes-or-no CQs, but no disjoint classes to answer "no" with;</li>
 *   <li>a definition "p some R" where R is p's own range: anything with any p qualifies;</li>
 *   <li>a definition with only "p only R": members with no p at all qualify too;</li>
 *   <li>for the prompt only: a range class whose subclasses have no other superclass (a
 *       role used as a kind?), and classes with no superclass.</li>
 * </ul>
 * The wording names the draft's own classes and properties, never domain examples.
 */
public final class OntogeniaChecks {

    /** One finding; {@code review} when it is also shown as a warning in the review. */
    public static final class Finding {
        private final String text;
        private final boolean review;

        Finding(String text, boolean review) {
            this.text = text;
            this.review = review;
        }

        public String text() { return text; }
        public boolean review() { return review; }
    }

    private static final Pattern YES_NO = Pattern.compile(
            "(?i)^\\s*(is|are|was|were|does|do|did|can|could|has|have|had|should|will|would|must|may)\\b.*");

    private OntogeniaChecks() { }

    /**
     * @param existing the open ontology the draft extends, or null; its superclasses count
     */
    public static List<Finding> check(OWLOntology draft, OWLOntology existing,
                                      List<OntogeniaGenerator.Pattern> patterns, List<String> questions) {
        List<Finding> out = new ArrayList<>();
        if (draft == null) return out;
        changedPatternProperties(draft, patterns, out);
        yesNoWithoutDisjointness(draft, questions, out);
        definitions(draft, out);
        roleLikeRanges(draft, out);
        List<String> roots = OntogeniaContext.topLevelClasses(draft, existing);
        if (roots.size() > 1) {
            out.add(new Finding(roots.size() + " classes have no superclass: " + String.join(", ", roots)
                    + "; place each one that is not among the most general.", false));
        }
        return out;
    }

    /**
     * What Protégé's reasoner found wrong with the draft, with the axioms that cause it;
     * null when it is consistent with every class satisfiable, or no reasoner could run.
     */
    public static String reasonerFinding(ProposalReasonerValidator.Result result) {
        if (result == null) return null;
        String why = result.explanationText();
        if (result.status() == ProposalReasonerValidator.Status.INCONSISTENT) {
            return "The reasoner finds the draft inconsistent: it contradicts itself."
                    + (why.isEmpty() ? "" : "\n" + why);
        }
        if (result.status() != ProposalReasonerValidator.Status.UNSATISFIABLE) return null;
        List<String> names = new ArrayList<>();
        for (Object owlClass : result.unsatisfiableClasses()) {
            if (names.size() == 8) break;
            names.add(com.example.protege.copilot.verification.DetachedReasonerVerifier.shortName(String.valueOf(owlClass)));
        }
        int count = result.unsatisfiableClassCount();
        return "The reasoner finds " + count + (count == 1 ? " class" : " classes") + " unsatisfiable, so nothing "
                + "can be one: " + String.join(", ", names) + (count > names.size() ? " and more" : "")
                + ". Change the axioms that contradict each other."
                + (why.isEmpty() ? "" : "\n" + why);
    }

    public static List<String> texts(List<Finding> findings, boolean reviewOnly) {
        List<String> out = new ArrayList<>();
        for (Finding finding : findings) {
            if (!reviewOnly || finding.review()) out.add(finding.text());
        }
        return out;
    }

    // ------------------------------------------------------------------ checks

    private static void changedPatternProperties(OWLOntology draft, List<OntogeniaGenerator.Pattern> patterns,
                                                 List<Finding> out) {
        for (OntogeniaGenerator.Pattern pattern : patterns) {
            OWLOntology parsed;
            try {
                parsed = OntologyGenerator.loadOffline(pattern.owl());
            } catch (Exception e) {
                continue;
            }
            List<String> changes = new ArrayList<>();
            changes(domains(parsed), domains(draft), "domain", changes);
            changes(ranges(parsed), ranges(draft), "range", changes);
            if (changes.isEmpty()) continue;
            out.add(new Finding("The draft gives the pattern " + pattern.name() + "'s properties other domains or "
                    + "ranges: " + String.join("; ", changes) + ". Check that each new class really includes what "
                    + "the property relates, and is not a class added only to fit it.", true));
        }
    }

    /** "feedsUpon range AquaticSpecies → Food", one per property whose domain or range changed. */
    private static void changes(Map<IRI, Set<IRI>> own, Map<IRI, Set<IRI>> draft, String what, List<String> out) {
        for (Map.Entry<IRI, Set<IRI>> entry : own.entrySet()) {
            Set<IRI> changed = new LinkedHashSet<>(draft.getOrDefault(entry.getKey(), Collections.emptySet()));
            changed.removeAll(entry.getValue());
            if (entry.getValue().isEmpty() || changed.isEmpty()) continue;
            out.add(name(entry.getKey()) + " " + what + " " + names(entry.getValue()) + " → " + names(changed));
        }
    }

    private static void yesNoWithoutDisjointness(OWLOntology draft, List<String> questions, List<Finding> out) {
        List<String> yesNo = new ArrayList<>();
        for (String question : questions) {
            if (YES_NO.matcher(question).matches()) yesNo.add("'" + question.trim() + "'");
        }
        if (yesNo.isEmpty() || !draft.getAxioms(AxiomType.DISJOINT_CLASSES).isEmpty()) return;
        out.add(new Finding((yesNo.size() == 1 ? "The competency question " : "The competency questions ")
                + String.join(", ", yesNo) + " can be answered yes or no, but the draft has no disjoint "
                + "classes, so a reasoner can never conclude \"no\". Add the disjointness the answer needs.", true));
    }

    private static void definitions(OWLOntology draft, List<Finding> out) {
        Map<IRI, Set<IRI>> ranges = ranges(draft);
        for (OWLEquivalentClassesAxiom axiom : StableOntologies.sorted(draft.getAxioms(AxiomType.EQUIVALENT_CLASSES))) {
            Set<OWLClass> named = axiom.getNamedClasses();
            if (named.isEmpty()) continue;
            String defined = names(iris(named));
            for (OWLClassExpression expression : axiom.getClassExpressions()) {
                if (!expression.isAnonymous()) continue;
                List<OWLClassExpression> parts = expression instanceof OWLObjectIntersectionOf
                        ? new ArrayList<>(((OWLObjectIntersectionOf) expression).getOperands())
                        : Collections.singletonList(expression);
                Set<OWLObjectPropertyExpression> some = new LinkedHashSet<>();
                List<OWLObjectAllValuesFrom> only = new ArrayList<>();
                for (OWLClassExpression part : parts) {
                    if (part instanceof OWLObjectSomeValuesFrom) {
                        OWLObjectSomeValuesFrom restriction = (OWLObjectSomeValuesFrom) part;
                        some.add(restriction.getProperty());
                        OWLClassExpression filler = restriction.getFiller();
                        if (restriction.getProperty().isAnonymous()) continue;
                        IRI property = restriction.getProperty().asOWLObjectProperty().getIRI();
                        boolean ownRange = filler.isOWLThing() || (!filler.isAnonymous()
                                && ranges.getOrDefault(property, Collections.emptySet())
                                        .contains(filler.asOWLClass().getIRI()));
                        if (ownRange) {
                            out.add(new Finding(defined + " is defined with \"" + name(property) + " some "
                                    + (filler.isOWLThing() ? "Thing" : name(filler.asOWLClass().getIRI()))
                                    + "\", which is " + name(property) + "'s own range: anything with any "
                                    + name(property) + " at all qualifies. Use a narrower class.", true));
                        }
                    } else if (part instanceof OWLObjectAllValuesFrom) {
                        only.add((OWLObjectAllValuesFrom) part);
                    }
                }
                for (OWLObjectAllValuesFrom restriction : only) {
                    if (some.contains(restriction.getProperty()) || restriction.getProperty().isAnonymous()) continue;
                    String property = name(restriction.getProperty().asOWLObjectProperty().getIRI());
                    String filler = restriction.getFiller().isAnonymous() ? "…"
                            : name(restriction.getFiller().asOWLClass().getIRI());
                    out.add(new Finding(defined + " is defined with \"" + property + " only " + filler
                            + "\" alone, so members with no " + property + " at all qualify too. Add \""
                            + property + " some " + filler + "\" if every member must have one.", true));
                }
            }
        }
    }

    /**
     * A class that only one property (with its inverse) uses, as its range or domain, and
     * whose plain subclasses sit only under it may be a role, or a class made to fit that
     * property, used as a kind. Subclasses with a definition of their own are categories
     * made by a property, and fine; a class many properties use is a kind.
     */
    private static void roleLikeRanges(OWLOntology draft, List<Finding> out) {
        Map<IRI, IRI> pairOf = new LinkedHashMap<>();
        for (org.semanticweb.owlapi.model.OWLInverseObjectPropertiesAxiom inverse
                : StableOntologies.sorted(draft.getAxioms(AxiomType.INVERSE_OBJECT_PROPERTIES))) {
            if (inverse.getFirstProperty().isAnonymous() || inverse.getSecondProperty().isAnonymous()) continue;
            IRI first = inverse.getFirstProperty().asOWLObjectProperty().getIRI();
            IRI second = inverse.getSecondProperty().asOWLObjectProperty().getIRI();
            pairOf.put(second, pairOf.getOrDefault(first, first));
        }
        Map<IRI, Set<IRI>> usedBy = new LinkedHashMap<>();
        for (Map<IRI, Set<IRI>> side : java.util.Arrays.asList(domains(draft), ranges(draft))) {
            for (Map.Entry<IRI, Set<IRI>> entry : side.entrySet()) {
                for (IRI owlClass : entry.getValue()) {
                    usedBy.computeIfAbsent(owlClass, k -> new LinkedHashSet<>())
                            .add(pairOf.getOrDefault(entry.getKey(), entry.getKey()));
                }
            }
        }
        Set<IRI> defined = new LinkedHashSet<>();
        for (OWLEquivalentClassesAxiom axiom : StableOntologies.sorted(draft.getAxioms(AxiomType.EQUIVALENT_CLASSES))) {
            defined.addAll(iris(axiom.getNamedClasses()));
        }
        Map<IRI, Set<IRI>> parents = new LinkedHashMap<>();
        for (OWLSubClassOfAxiom sub : StableOntologies.sorted(draft.getAxioms(AxiomType.SUBCLASS_OF))) {
            if (sub.getSubClass().isAnonymous() || sub.getSuperClass().isAnonymous()) continue;
            parents.computeIfAbsent(sub.getSubClass().asOWLClass().getIRI(), k -> new LinkedHashSet<>())
                    .add(sub.getSuperClass().asOWLClass().getIRI());
        }
        Map<IRI, Set<IRI>> ranges = ranges(draft);
        Set<IRI> reported = new LinkedHashSet<>();
        for (Map.Entry<IRI, Set<IRI>> range : ranges.entrySet()) {
            for (IRI candidate : range.getValue()) {
                if (reported.contains(candidate) || parents.containsKey(candidate)
                        || usedBy.getOrDefault(candidate, Collections.emptySet()).size() != 1) continue;
                List<IRI> only = new ArrayList<>();
                for (Map.Entry<IRI, Set<IRI>> child : parents.entrySet()) {
                    if (child.getValue().size() == 1 && child.getValue().contains(candidate)
                            && !defined.contains(child.getKey())) only.add(child.getKey());
                }
                if (only.isEmpty()) continue;
                reported.add(candidate);
                out.add(new Finding("Check whether " + name(candidate) + " names a role, something is only "
                        + "in relation to something else, rather than a kind: it is the range of "
                        + name(range.getKey()) + ", and " + names(only) + " sit only under it. If it is a "
                        + "role, give " + names(only) + " their own superclass and model the role with a "
                        + "role pattern or a property.", false));
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Map<IRI, Set<IRI>> domains(OWLOntology ontology) {
        Map<IRI, Set<IRI>> out = new LinkedHashMap<>();
        for (OWLObjectPropertyDomainAxiom a : StableOntologies.sorted(ontology.getAxioms(AxiomType.OBJECT_PROPERTY_DOMAIN))) {
            if (!a.getProperty().isAnonymous() && !a.getDomain().isAnonymous()) {
                out.computeIfAbsent(a.getProperty().asOWLObjectProperty().getIRI(), k -> new LinkedHashSet<>())
                        .add(a.getDomain().asOWLClass().getIRI());
            }
        }
        for (OWLDataPropertyDomainAxiom a : StableOntologies.sorted(ontology.getAxioms(AxiomType.DATA_PROPERTY_DOMAIN))) {
            if (!a.getProperty().isAnonymous() && !a.getDomain().isAnonymous()) {
                out.computeIfAbsent(a.getProperty().asOWLDataProperty().getIRI(), k -> new LinkedHashSet<>())
                        .add(a.getDomain().asOWLClass().getIRI());
            }
        }
        return out;
    }

    private static Map<IRI, Set<IRI>> ranges(OWLOntology ontology) {
        Map<IRI, Set<IRI>> out = new LinkedHashMap<>();
        for (OWLObjectPropertyRangeAxiom a : StableOntologies.sorted(ontology.getAxioms(AxiomType.OBJECT_PROPERTY_RANGE))) {
            if (!a.getProperty().isAnonymous() && !a.getRange().isAnonymous()) {
                out.computeIfAbsent(a.getProperty().asOWLObjectProperty().getIRI(), k -> new LinkedHashSet<>())
                        .add(a.getRange().asOWLClass().getIRI());
            }
        }
        return out;
    }

    private static Set<IRI> iris(Set<OWLClass> classes) {
        Set<IRI> out = new LinkedHashSet<>();
        for (OWLClass c : classes) out.add(c.getIRI());
        return out;
    }

    private static String name(IRI iri) {
        return ChangeExplainer.shortName(iri);
    }

    private static String names(java.util.Collection<IRI> iris) {
        List<String> out = new ArrayList<>();
        for (IRI iri : iris) out.add(name(iri));
        return String.join(", ", out);
    }
}
