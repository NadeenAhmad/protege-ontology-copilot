package com.example.protege.copilot.analysis;

import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLAnnotationProperty;
import org.semanticweb.owlapi.model.OWLAxiom;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;
import org.semanticweb.owlapi.model.OWLDataProperty;
import org.semanticweb.owlapi.model.OWLDatatype;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLObjectProperty;
import org.semanticweb.owlapi.model.OWLPropertyExpression;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * RIGOR's deterministic direct mapping, ported rule for rule from RIGOR app.py
 * (direct_mapping_graph_for_table, traverse_schema_fk_order, object_property_name_for_fk,
 * data_property_name, add_annotation, add_*_restriction, add_haskey). No LLM. A fidelity test
 * compares the result with RIGOR's own output for the Chinook and RD schemas.
 *
 * <ul>
 *   <li>table → owl:Class with an English label, a comment and prov:wasDerivedFrom</li>
 *   <li>non-FK column → table-scoped owl:DatatypeProperty (Album_Title) with domain, XSD range</li>
 *   <li>FK column → table-scoped owl:ObjectProperty (Album_hasArtist) with domain and range;
 *       an FK to a table outside the schema is left out, as in RIGOR</li>
 *   <li>every property: Class SubClassOf p only range; primary-key, unique or not-null
 *       columns also: Class SubClassOf p some range; primary keys: HasKey</li>
 * </ul>
 */
public final class RigorDirectMapping {

    public static final String PROV = "http://www.w3.org/ns/prov#";

    private final OWLDataFactory df;
    private final String namespace;
    private final String ontologyIri;

    /**
     * @param namespace   where the mapped entities go, e.g. "http://example.org/ontology#"
     * @param ontologyIri base of the provenance IRIs (RIGOR: ONTOLOGY_IRI/provenance/table/column)
     */
    public RigorDirectMapping(OWLDataFactory df, String namespace, String ontologyIri) {
        this.df = df;
        this.namespace = namespace;
        this.ontologyIri = ontologyIri;
    }

    /** RIGOR traverse_schema_fk_order: referenced (parent) tables before the tables that refer to them. */
    public static List<String> order(RigorSchema schema) {
        Map<String, Set<String>> children = new HashMap<>();
        Map<String, Integer> indegree = new TreeMap<>();
        for (String table : schema.tables().keySet()) indegree.put(table, 0);
        for (RigorSchema.Table child : schema.tables().values()) {
            for (RigorSchema.ForeignKey fk : child.foreignKeys()) {
                String parent = fk.referencesTable();
                if (schema.tables().containsKey(parent) && !parent.equals(child.name())) {
                    if (children.computeIfAbsent(parent, k -> new TreeSet<>()).add(child.name())) {
                        indegree.put(child.name(), indegree.get(child.name()) + 1);
                    }
                }
            }
        }
        List<String> roots = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : indegree.entrySet()) if (entry.getValue() == 0) roots.add(entry.getKey());
        Deque<String> queue = new ArrayDeque<>(roots.isEmpty() ? new TreeSet<>(schema.tables().keySet()) : roots);
        Set<String> seen = new HashSet<>();
        List<String> order = new ArrayList<>();
        while (!queue.isEmpty()) {
            String table = queue.pollFirst();
            if (!seen.add(table)) continue;
            order.add(table);
            for (String child : children.getOrDefault(table, new TreeSet<>())) {
                int degree = indegree.get(child) - 1;
                indegree.put(child, degree);
                if (degree <= 0) queue.addLast(child);
            }
        }
        // Cycles or unresolved components are appended deterministically.
        for (String table : new TreeSet<>(schema.tables().keySet())) if (!seen.contains(table)) order.add(table);
        return order;
    }

    /** All tables, in foreign-key order. */
    public Set<OWLAxiom> all(RigorSchema schema) {
        Set<OWLAxiom> out = new LinkedHashSet<>();
        for (String table : order(schema)) out.addAll(forTable(table, schema));
        return out;
    }

    /** RIGOR DirectMap(clean(r)) for one table. */
    public Set<OWLAxiom> forTable(String tableName, RigorSchema schema) {
        Set<OWLAxiom> out = new LinkedHashSet<>();
        RigorSchema.Table table = schema.tables().get(tableName);
        String className = toClassName(tableName);
        OWLClass cls = df.getOWLClass(iri(className));
        out.add(df.getOWLDeclarationAxiom(cls));
        annotate(out, cls, humanize(className), "Class generated from source table '" + tableName + "'.",
                ontologyIri + "/provenance/" + tableName);
        Map<String, RigorSchema.ForeignKey> fkByColumn = new HashMap<>();
        for (RigorSchema.ForeignKey fk : table.foreignKeys()) fkByColumn.put(fk.column(), fk);
        Set<OWLPropertyExpression> keys = new LinkedHashSet<>();
        for (RigorSchema.Column col : table.columns().values()) {
            boolean existential = col.primaryKey() || col.unique() || Boolean.FALSE.equals(col.nullable());
            RigorSchema.ForeignKey fk = fkByColumn.get(col.name());
            if (fk != null) {
                if (!schema.tables().containsKey(fk.referencesTable())) continue;
                String propName = objectPropertyName(fk, tableName);
                OWLObjectProperty prop = df.getOWLObjectProperty(iri(propName));
                OWLClass range = df.getOWLClass(iri(toClassName(fk.referencesTable())));
                out.add(df.getOWLDeclarationAxiom(range));
                out.add(df.getOWLDeclarationAxiom(prop));
                out.add(df.getOWLObjectPropertyDomainAxiom(prop, cls));
                out.add(df.getOWLObjectPropertyRangeAxiom(prop, range));
                String comment = "Object property generated from foreign key '" + tableName + "." + col.name()
                        + "' referencing '" + fk.referencesTable() + "." + fk.referencesColumn() + "'.";
                if (fk.referencesTable().equals(tableName)) {
                    comment += " This is an explicit recursive self-referential relationship within the "
                            + toClassName(tableName) + " class.";
                }
                annotate(out, prop, humanize(propName), comment,
                        ontologyIri + "/provenance/" + tableName + "/" + col.name());
                out.add(df.getOWLSubClassOfAxiom(cls, df.getOWLObjectAllValuesFrom(prop, range)));
                if (existential) out.add(df.getOWLSubClassOfAxiom(cls, df.getOWLObjectSomeValuesFrom(prop, range)));
                if (col.primaryKey()) keys.add(prop);
            } else {
                String propName = dataPropertyName(tableName, col.name());
                OWLDataProperty prop = df.getOWLDataProperty(iri(propName));
                OWLDatatype range = df.getOWLDatatype(IRI.create(col.xsdType()));
                out.add(df.getOWLDeclarationAxiom(prop));
                out.add(df.getOWLDataPropertyDomainAxiom(prop, cls));
                out.add(df.getOWLDataPropertyRangeAxiom(prop, range));
                String note = col.xsdType().equals(RigorSchema.XSD + "integer")
                        && col.name().matches("(?i).*(stage|score|status|grade|class|category|type)$")
                        ? " This integer-valued property may encode a categorical or ordinal concept; consult "
                          + "source documentation for value meanings." : "";
                annotate(out, prop, humanize(col.name()), "Data property generated from source column '"
                        + tableName + "." + col.name() + "' with range " + xsdPrefixed(col.xsdType()) + "." + note,
                        ontologyIri + "/provenance/" + tableName + "/" + col.name());
                out.add(df.getOWLSubClassOfAxiom(cls, df.getOWLDataAllValuesFrom(prop, range)));
                if (existential) out.add(df.getOWLSubClassOfAxiom(cls, df.getOWLDataSomeValuesFrom(prop, range)));
                if (col.primaryKey()) keys.add(prop);
            }
        }
        if (!keys.isEmpty()) out.add(df.getOWLHasKeyAxiom(cls, keys));
        return out;
    }

    private void annotate(Set<OWLAxiom> out, OWLEntity subject, String label, String comment, String source) {
        out.add(df.getOWLAnnotationAssertionAxiom(subject.getIRI(),
                df.getOWLAnnotation(df.getRDFSLabel(), df.getOWLLiteral(label, "en"))));
        out.add(df.getOWLAnnotationAssertionAxiom(subject.getIRI(),
                df.getOWLAnnotation(df.getRDFSComment(), df.getOWLLiteral(comment, "en"))));
        OWLAnnotationProperty derived = df.getOWLAnnotationProperty(IRI.create(PROV + "wasDerivedFrom"));
        out.add(df.getOWLDeclarationAxiom(derived));
        out.add(df.getOWLAnnotationAssertionAxiom(subject.getIRI(), df.getOWLAnnotation(derived, IRI.create(source))));
    }

    IRI iri(String localName) {
        return IRI.create(namespace + safeLocalName(localName));
    }

    // ---------------------------------------------------------------- RIGOR naming rules

    /** RIGOR safe_local_name. */
    public static String safeLocalName(String name) {
        String s = name.trim().replaceAll("[^A-Za-z0-9_\\-]", "_").replaceAll("_+", "_");
        return s.isEmpty() ? "Unnamed" : s;
    }

    /** RIGOR to_class_name: album_track → AlbumTrack. */
    public static String toClassName(String name) {
        StringBuilder out = new StringBuilder();
        for (String part : name.trim().split("[_\\s\\-]+")) {
            if (!part.isEmpty()) out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.length() == 0 ? "UnnamedClass" : out.toString();
    }

    /** RIGOR humanize_identifier: InvoiceLine → Invoice Line. */
    public static String humanize(String name) {
        String s = name.replaceAll("([a-z])([A-Z])", "$1 $2").replace("_", " ").replace("-", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** RIGOR data_property_name: table-scoped, Album_Title. */
    public static String dataPropertyName(String table, String column) {
        return safeLocalName(table + "_" + column);
    }

    /** RIGOR object_property_name_for_fk: Album_hasArtist, Customer_hasSupportRep, Employee_ReportsTo. */
    public static String objectPropertyName(RigorSchema.ForeignKey fk, String sourceTable) {
        if (sourceTable != null && fk.referencesTable().equals(sourceTable)) {
            return safeLocalName(sourceTable + "_" + fk.column());
        }
        if (fk.column().toLowerCase(java.util.Locale.ROOT).endsWith("id")) {
            String base = fk.column().substring(0, fk.column().length() - 2);
            if (!base.isEmpty()) return safeLocalName(sourceTable + "_has" + toClassName(base));
        }
        return safeLocalName(sourceTable + "_has" + toClassName(fk.referencesTable()));
    }

    /** RIGOR xsd_prefixed, for comments. */
    static String xsdPrefixed(String xsd) {
        String local = xsd.startsWith(RigorSchema.XSD) ? xsd.substring(RigorSchema.XSD.length()) : "string";
        switch (local) {
            case "string": case "integer": case "float": case "boolean": case "date": case "time":
            case "decimal": case "double": case "base64Binary":
                return "xsd:" + local;
            case "dateTime": return "xsd:datetime";
            default: return "xsd:string";
        }
    }
}
