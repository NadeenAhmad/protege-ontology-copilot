package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLDataPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLDataPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLDataRange;
import org.semanticweb.owlapi.model.OWLDeclarationAxiom;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLFunctionalDataPropertyAxiom;
import org.semanticweb.owlapi.model.OWLFunctionalObjectPropertyAxiom;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Since 0.9.28: names the CAUSE of a draft problem in one plain sentence, so a user (and a repair request) knows what
 * to change, and offers the two one-click fixes for a property that is used both as a link and as a value.
 *
 * <p>The basic draft check says "The same IRI is used as both an object property and a data property"; RIGOR's rules
 * may only say "has 0 ranges". Both describe the effect. The usual cause is one wrong word, for example
 * {@code :hasLocation a owl:ObjectProperty ; rdfs:range xsd:string}: a link whose range is a text type.</p>
 *
 * <p>This only explains problems the existing checks already find; it adds no check of its own.</p>
 */
public final class DraftProblemExplainer {
    private DraftProblemExplainer() { }

    /** One property used as both a link (object property) and a value (data property), with its cause. */
    public static final class Problem {
        public enum Cause {
            /** Declared or used as a link, but its range is a datatype such as xsd:string. */
            LINK_WITH_VALUE_RANGE,
            /** Declared or used as a value, but its range is a class. */
            VALUE_WITH_CLASS_RANGE,
            /** Declared both as owl:ObjectProperty and as owl:DatatypeProperty. */
            DECLARED_BOTH
        }

        private final IRI property;
        private final Cause cause;
        private final String range;

        Problem(IRI property, Cause cause, String range) {
            this.property = property;
            this.cause = cause;
            this.range = range == null ? "" : range;
        }

        public IRI property() { return property; }
        public Cause cause() { return cause; }
        public String name() { return shortName(property.toString()); }

        /** One plain sentence for the user, e.g. "hasLocation is a link, but its range xsd:string is text." */
        public String plain() {
            switch (cause) {
                case LINK_WITH_VALUE_RANGE:
                    return name() + " is a link to another thing, but its range " + range
                            + " is a value (text, number or date). OWL allows only one of the two.";
                case VALUE_WITH_CLASS_RANGE:
                    return name() + " is a value (text, number or date), but its range " + range
                            + " is a class. OWL allows only one of the two.";
                default:
                    return name() + " is declared both as a link and as a value. OWL allows only one of the two.";
            }
        }

        /** The same for a repair request: what is wrong and the two ways to fix it, with the exact terms. */
        public String forModel() {
            String p = "<" + property + ">";
            switch (cause) {
                case LINK_WITH_VALUE_RANGE:
                    return "Cause: " + p + " is declared as owl:ObjectProperty, but its rdfs:range " + range
                            + " is a datatype. Either keep it an owl:ObjectProperty and give it a class as rdfs:range, "
                            + "or make it an owl:DatatypeProperty (with rdfs:domain and the datatype range). Do not "
                            + "keep both.";
                case VALUE_WITH_CLASS_RANGE:
                    return "Cause: " + p + " is declared as owl:DatatypeProperty, but its rdfs:range " + range
                            + " is a class. Either make it an owl:ObjectProperty with that class as range, or keep it an "
                            + "owl:DatatypeProperty with a datatype range such as xsd:string. Do not keep both.";
                default:
                    return "Cause: " + p + " is declared both as owl:ObjectProperty and as owl:DatatypeProperty. Keep "
                            + "exactly one declaration and the domain and range that fit it.";
            }
        }
    }

    /** The properties of {@code axioms} that are both a link and a value, each with its cause, sorted by IRI. */
    public static List<Problem> explain(Collection<? extends OWLAxiom> axioms) {
        Set<IRI> asObject = new TreeSet<>();
        Set<IRI> asData = new TreeSet<>();
        Set<IRI> declaredObject = new LinkedHashSet<>();
        Set<IRI> declaredData = new LinkedHashSet<>();
        for (OWLAxiom axiom : axioms) {
            for (OWLObjectProperty p : axiom.getObjectPropertiesInSignature()) {
                if (!p.isBuiltIn()) asObject.add(p.getIRI());
            }
            for (OWLDataProperty p : axiom.getDataPropertiesInSignature()) {
                if (!p.isBuiltIn()) asData.add(p.getIRI());
            }
            if (axiom instanceof OWLDeclarationAxiom) {
                OWLEntity e = ((OWLDeclarationAxiom) axiom).getEntity();
                if (e.isOWLObjectProperty()) declaredObject.add(e.getIRI());
                if (e.isOWLDataProperty()) declaredData.add(e.getIRI());
            }
        }
        asObject.retainAll(asData);
        List<Problem> out = new ArrayList<>();
        for (IRI p : asObject) {
            String dataRange = dataRangeOf(axioms, p);
            String classRange = classRangeOf(axioms, p);
            boolean bothDeclared = declaredObject.contains(p) && declaredData.contains(p);
            if (bothDeclared) {
                out.add(new Problem(p, Problem.Cause.DECLARED_BOTH, ""));
            } else if (declaredData.contains(p) && !classRange.isEmpty()) {
                out.add(new Problem(p, Problem.Cause.VALUE_WITH_CLASS_RANGE, classRange));
            } else if (!dataRange.isEmpty()) {
                out.add(new Problem(p, Problem.Cause.LINK_WITH_VALUE_RANGE, dataRange));
            } else if (!classRange.isEmpty()) {
                out.add(new Problem(p, Problem.Cause.VALUE_WITH_CLASS_RANGE, classRange));
            } else {
                out.add(new Problem(p, Problem.Cause.DECLARED_BOTH, ""));
            }
        }
        return out;
    }

    /** The causes in an ontology, as lines for a repair request (empty when there are none). */
    public static String causesForModel(org.semanticweb.owlapi.model.OWLOntology ontology) {
        return ontology == null ? "" : causesForModel(ontology.getAxioms());
    }

    /** The causes as lines for a repair request (empty when there are none). */
    public static String causesForModel(Collection<? extends OWLAxiom> axioms) {
        StringBuilder text = new StringBuilder();
        for (Problem p : explain(axioms)) text.append(p.forModel()).append('\n');
        return text.toString();
    }

    /** The plain sentence for the property {@code iri}, or "" when it is not one of these problems. */
    public static String plainFor(Collection<? extends OWLAxiom> axioms, IRI iri) {
        for (Problem p : explain(axioms)) if (p.property().equals(iri)) return p.plain();
        return "";
    }

    // ------------------------------------------------------------------ the two fixes

    /**
     * "Keep as link": the property stays an object property. Its value-side axioms go; a value-side domain becomes the
     * link's domain when the link has none. A datatype range cannot become a class range, so it is dropped.
     */
    public static Set<OWLAxiom> keepAsLink(Collection<? extends OWLAxiom> axioms, IRI iri, OWLDataFactory df) {
        OWLObjectProperty link = df.getOWLObjectProperty(iri);
        OWLDataProperty value = df.getOWLDataProperty(iri);
        Set<OWLAxiom> out = new LinkedHashSet<>();
        boolean linkHasDomain = false;
        boolean declared = false;
        List<OWLClassExpression> valueDomains = new ArrayList<>();
        for (OWLAxiom a : axioms) {
            if (a instanceof OWLObjectPropertyDomainAxiom && ((OWLObjectPropertyDomainAxiom) a).getProperty().equals(link)) {
                linkHasDomain = true;
            }
            if (a instanceof OWLDeclarationAxiom && ((OWLDeclarationAxiom) a).getEntity().equals(link)) declared = true;
        }
        for (OWLAxiom a : axioms) {
            if (!a.getDataPropertiesInSignature().contains(value)) {
                out.add(a);
                continue;
            }
            if (a instanceof OWLDataPropertyDomainAxiom) {
                valueDomains.add(((OWLDataPropertyDomainAxiom) a).getDomain());
            } else if (a instanceof OWLFunctionalDataPropertyAxiom) {
                out.add(df.getOWLFunctionalObjectPropertyAxiom(link, a.getAnnotations()));
            }
            // Every other value-side axiom (declaration, datatype range, data assertions) is left out.
        }
        if (!linkHasDomain) {
            for (OWLClassExpression d : valueDomains) out.add(df.getOWLObjectPropertyDomainAxiom(link, d));
        }
        if (!declared) out.add(df.getOWLDeclarationAxiom(link));
        return out;
    }

    /**
     * "Keep as value": the property becomes a data property. Its link-side axioms go; a link-side domain becomes the
     * value's domain and "functional" stays functional. Inverses, chains and other link-only characteristics are
     * dropped; a class range cannot become a datatype range, so it is dropped too.
     */
    public static Set<OWLAxiom> keepAsValue(Collection<? extends OWLAxiom> axioms, IRI iri, OWLDataFactory df) {
        OWLObjectProperty link = df.getOWLObjectProperty(iri);
        OWLDataProperty value = df.getOWLDataProperty(iri);
        Set<OWLAxiom> out = new LinkedHashSet<>();
        boolean valueHasDomain = false;
        boolean declared = false;
        List<OWLClassExpression> linkDomains = new ArrayList<>();
        for (OWLAxiom a : axioms) {
            if (a instanceof OWLDataPropertyDomainAxiom && ((OWLDataPropertyDomainAxiom) a).getProperty().equals(value)) {
                valueHasDomain = true;
            }
            if (a instanceof OWLDeclarationAxiom && ((OWLDeclarationAxiom) a).getEntity().equals(value)) declared = true;
        }
        for (OWLAxiom a : axioms) {
            if (!a.getObjectPropertiesInSignature().contains(link)) {
                out.add(a);
                continue;
            }
            if (a instanceof OWLObjectPropertyDomainAxiom) {
                linkDomains.add(((OWLObjectPropertyDomainAxiom) a).getDomain());
            } else if (a instanceof OWLFunctionalObjectPropertyAxiom) {
                out.add(df.getOWLFunctionalDataPropertyAxiom(value, a.getAnnotations()));
            }
            // Every other link-side axiom (declaration, class range, inverse, characteristics, assertions) is left out.
        }
        if (!valueHasDomain) {
            for (OWLClassExpression d : linkDomains) out.add(df.getOWLDataPropertyDomainAxiom(value, d));
        }
        if (!declared) out.add(df.getOWLDeclarationAxiom(value));
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private static String dataRangeOf(Collection<? extends OWLAxiom> axioms, IRI p) {
        for (OWLAxiom a : axioms) {
            if (a.getAxiomType() == AxiomType.DATA_PROPERTY_RANGE) {
                OWLDataPropertyRangeAxiom r = (OWLDataPropertyRangeAxiom) a;
                if (!r.getProperty().isAnonymous() && r.getProperty().asOWLDataProperty().getIRI().equals(p)) {
                    return render(r.getRange());
                }
            }
        }
        return "";
    }

    private static String classRangeOf(Collection<? extends OWLAxiom> axioms, IRI p) {
        for (OWLAxiom a : axioms) {
            if (a.getAxiomType() == AxiomType.OBJECT_PROPERTY_RANGE) {
                OWLObjectPropertyRangeAxiom r = (OWLObjectPropertyRangeAxiom) a;
                if (!r.getProperty().isAnonymous() && r.getProperty().asOWLObjectProperty().getIRI().equals(p)) {
                    OWLClassExpression c = r.getRange();
                    return c.isAnonymous() ? "a class expression" : shortName(c.asOWLClass().getIRI().toString());
                }
            }
        }
        return "";
    }

    private static String render(OWLDataRange range) {
        if (range.isDatatype()) {
            String iri = range.asOWLDatatype().getIRI().toString();
            return iri.startsWith("http://www.w3.org/2001/XMLSchema#") ? "xsd:" + iri.substring(33) : shortName(iri);
        }
        return "a data range";
    }

    static String shortName(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    /** All IRIs the problems are about (for matching a checker's message to its cause). */
    public static Set<IRI> properties(Collection<? extends OWLAxiom> axioms) {
        Set<IRI> out = new LinkedHashSet<>();
        for (Problem p : explain(axioms)) out.add(p.property());
        return Collections.unmodifiableSet(out);
    }
}
