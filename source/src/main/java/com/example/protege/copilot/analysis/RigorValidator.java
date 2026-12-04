package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationAssertionAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLClassExpression;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLDataPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLDataRange;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLLiteral;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLObjectPropertyDomainAxiom;
import org.semanticweb.owlapi.model.OWLObjectPropertyRangeAxiom;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * RIGOR's deterministic guarantees (RIGOR app.py: validate_graph_against_rigor), checked on an
 * OWLAPI ontology. Errors block a delta; warnings (missing labels or comments) do not.
 *
 * <ul>
 *   <li>no property is both an object and a datatype property;</li>
 *   <li>every property has exactly one domain and one range; datatype ranges are XSD;</li>
 *   <li>an object property whose domain is its range is commented as recursive or self-referential;</li>
 *   <li>every processed table has its class, every non-FK column its datatype property, every FK
 *       its object property, and no FK column is also a datatype property.</li>
 * </ul>
 *
 * One deliberate difference: an FK to a table outside the schema is not required, because the
 * direct mapping (in RIGOR too) leaves it out.
 */
public final class RigorValidator {

    /** What the validation found. */
    public static final class Report {
        private final List<String> errors = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        public boolean ok() { return errors.isEmpty(); }
        public List<String> errors() { return Collections.unmodifiableList(errors); }
        public List<String> warnings() { return Collections.unmodifiableList(warnings); }
    }

    private RigorValidator() { }

    /**
     * @param tables            the tables processed so far (RIGOR validates only those)
     * @param propertyNamespace only properties and classes in this namespace are held to the rules,
     *                          so an existing ontology's own modelling is not judged; null = all
     */
    public static Report validate(OWLOntology ontology, RigorSchema schema, Collection<String> tables,
                                  String namespace, String propertyNamespace) {
        Report report = new Report();
        OWLDataFactory df = ontology.getOWLOntologyManager().getOWLDataFactory();
        Set<IRI> objectProps = new TreeSet<>();
        Set<IRI> dataProps = new TreeSet<>();
        for (OWLObjectProperty p : StableOntologies.sorted(ontology.getObjectPropertiesInSignature())) {
            if (ontology.isDeclared(p) && inScope(p, propertyNamespace)) objectProps.add(p.getIRI());
        }
        for (OWLDataProperty p : StableOntologies.sorted(ontology.getDataPropertiesInSignature())) {
            if (ontology.isDeclared(p) && inScope(p, propertyNamespace)) dataProps.add(p.getIRI());
        }
        for (IRI both : objectProps) {
            if (dataProps.contains(both)) {
                report.errors.add("Property " + both + " is both owl:ObjectProperty and owl:DatatypeProperty");
            }
        }
        for (IRI iri : objectProps) {
            OWLObjectProperty p = df.getOWLObjectProperty(iri);
            Set<OWLObjectPropertyDomainAxiom> domains = ontology.getObjectPropertyDomainAxioms(p);
            Set<OWLObjectPropertyRangeAxiom> ranges = ontology.getObjectPropertyRangeAxioms(p);
            countOne(report, iri, domains.size(), ranges.size());
            if (domains.size() == 1 && ranges.size() == 1) {
                OWLClassExpression domain = domains.iterator().next().getDomain();
                OWLClassExpression range = ranges.iterator().next().getRange();
                if (domain.equals(range)) {
                    String comments = comments(ontology, iri);
                    if (!comments.contains("recursive") && !comments.contains("self")) {
                        report.errors.add("Object property " + iri
                                + " is self-referential without explicit recursive justification");
                    }
                }
            }
        }
        for (IRI iri : dataProps) {
            OWLDataProperty p = df.getOWLDataProperty(iri);
            Set<OWLDataPropertyRangeAxiom> ranges = ontology.getDataPropertyRangeAxioms(p);
            countOne(report, iri, ontology.getDataPropertyDomainAxioms(p).size(), ranges.size());
            if (!ranges.isEmpty()) {
                OWLDataRange range = ranges.iterator().next().getRange();
                if (!range.isDatatype() || !range.asOWLDatatype().getIRI().toString().startsWith(RigorSchema.XSD)) {
                    report.errors.add("Datatype property " + iri + " has non-XSD range " + range);
                }
            }
        }
        RigorDirectMapping names = new RigorDirectMapping(df, namespace, "");
        for (String tableName : tables) {
            RigorSchema.Table table = schema.tables().get(tableName);
            if (table == null) continue;
            OWLClass cls = df.getOWLClass(names.iri(RigorDirectMapping.toClassName(tableName)));
            if (!ontology.isDeclared(cls)) report.errors.add("Missing class for table " + tableName);
            Map<String, RigorSchema.ForeignKey> fks = new HashMap<>();
            for (RigorSchema.ForeignKey fk : table.foreignKeys()) fks.put(fk.column(), fk);
            for (RigorSchema.Column col : table.columns().values()) {
                RigorSchema.ForeignKey fk = fks.get(col.name());
                OWLDataProperty dp = df.getOWLDataProperty(names.iri(RigorDirectMapping.dataPropertyName(tableName, col.name())));
                if (fk != null) {
                    if (!schema.tables().containsKey(fk.referencesTable())) continue;
                    OWLObjectProperty op = df.getOWLObjectProperty(names.iri(RigorDirectMapping.objectPropertyName(fk, tableName)));
                    if (!ontology.isDeclared(op)) {
                        report.errors.add("Missing ObjectProperty for FK " + tableName + "." + col.name() + " -> "
                                + fk.referencesTable() + "." + fk.referencesColumn());
                    }
                    if (ontology.isDeclared(dp)) {
                        report.errors.add("FK column " + tableName + "." + col.name()
                                + " also appears as DatatypeProperty " + dp.getIRI());
                    }
                } else if (!ontology.isDeclared(dp)) {
                    report.errors.add("Missing DatatypeProperty for non-FK column " + tableName + "." + col.name());
                }
            }
        }
        List<OWLEntity> named = new ArrayList<>();
        for (OWLClass c : StableOntologies.sorted(ontology.getClassesInSignature())) if (ontology.isDeclared(c) && inScope(c, propertyNamespace)) named.add(c);
        for (IRI iri : objectProps) named.add(df.getOWLObjectProperty(iri));
        for (IRI iri : dataProps) named.add(df.getOWLDataProperty(iri));
        for (OWLEntity entity : named) {
            if (entity.isBuiltIn()) continue;
            boolean label = false;
            boolean comment = false;
            for (OWLAnnotationAssertionAxiom a : StableOntologies.sorted(ontology.getAnnotationAssertionAxioms(entity.getIRI()))) {
                label |= a.getProperty().isLabel();
                comment |= a.getProperty().isComment();
            }
            if (!label) report.warnings.add("Missing rdfs:label for " + entity.getIRI());
            if (!comment) report.warnings.add("Missing rdfs:comment for " + entity.getIRI());
        }
        return report;
    }

    private static void countOne(Report report, IRI iri, int domains, int ranges) {
        if (domains != 1) report.errors.add("Property " + iri + " has " + domains + " domains, expected exactly 1");
        if (ranges != 1) report.errors.add("Property " + iri + " has " + ranges + " ranges, expected exactly 1");
    }

    private static boolean inScope(OWLEntity entity, String namespace) {
        return namespace == null || entity.getIRI().toString().startsWith(namespace);
    }

    private static String comments(OWLOntology ontology, IRI iri) {
        StringBuilder out = new StringBuilder();
        for (OWLAnnotationAssertionAxiom a : StableOntologies.sorted(ontology.getAnnotationAssertionAxioms(iri))) {
            if (a.getProperty().isComment() && a.getValue() instanceof OWLLiteral) {
                out.append(((OWLLiteral) a.getValue()).getLiteral()).append(' ');
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }
}
