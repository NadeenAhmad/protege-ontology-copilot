package com.example.protege.copilot.analysis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Deterministic structural checks for an LLM-generated ontology draft. */
public final class DraftQualityReport {
    private final int axioms;
    private final int classes;
    private final int objectProperties;
    private final int dataProperties;
    private final int individuals;
    private final int logicalAxioms;
    private final int annotationAssertions;
    private final List<String> warnings;
    private final List<String> blockers;

    DraftQualityReport(int axioms,
                       int classes,
                       int objectProperties,
                       int dataProperties,
                       int individuals,
                       int logicalAxioms,
                       int annotationAssertions,
                       List<String> warnings,
                       List<String> blockers) {
        this.axioms = axioms;
        this.classes = classes;
        this.objectProperties = objectProperties;
        this.dataProperties = dataProperties;
        this.individuals = individuals;
        this.logicalAxioms = logicalAxioms;
        this.annotationAssertions = annotationAssertions;
        this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        this.blockers = Collections.unmodifiableList(new ArrayList<>(blockers));
    }

    public int axioms() { return axioms; }
    public int classes() { return classes; }
    public int objectProperties() { return objectProperties; }
    public int dataProperties() { return dataProperties; }
    public int individuals() { return individuals; }
    public int logicalAxioms() { return logicalAxioms; }
    public int annotationAssertions() { return annotationAssertions; }
    public List<String> warnings() { return warnings; }
    public List<String> blockers() { return blockers; }
    public boolean blocked() { return !blockers.isEmpty(); }
    public boolean hasWarnings() { return !warnings.isEmpty(); }

    public String countsLine() {
        return axioms + " axioms, " + classes + " classes, " + objectProperties
                + " object properties, " + dataProperties + " data properties, "
                + individuals + " individuals";
    }
}
