#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="target/neon-integrity-stubs"
mkdir -p "$ROOT/org/semanticweb/owlapi/model" "$ROOT/com/example/protege/copilot/analysis"
cat > "$ROOT/org/semanticweb/owlapi/model/OWLOntology.java" <<'JAVA'
package org.semanticweb.owlapi.model;
import java.util.Set;
public interface OWLOntology {
    Set<OWLClass> getClassesInSignature();
    Set<OWLObjectProperty> getObjectPropertiesInSignature();
    Set<OWLDataProperty> getDataPropertiesInSignature();
    Set<String> getLogicalAxioms();
}
JAVA
cat > "$ROOT/org/semanticweb/owlapi/model/IRI.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public final class IRI {
    private final String s;
    public IRI(String s) { this.s = s; }
    public String toString() { return s; }
}
JAVA
for k in OWLClass OWLObjectProperty OWLDataProperty; do
  case "$k" in
  OWLClass) a=isOWLThing; b=isOWLNothing;;
  OWLObjectProperty) a=isOWLTopObjectProperty; b=isOWLBottomObjectProperty;;
  OWLDataProperty) a=isOWLTopDataProperty; b=isOWLBottomDataProperty;;
  esac
  cat > "$ROOT/org/semanticweb/owlapi/model/$k.java" <<JAVA
package org.semanticweb.owlapi.model;
public final class $k {
    private final IRI iri;
    public $k(String s) { iri = new IRI(s); }
    public IRI getIRI() { return iri; }
    public boolean $a() { return false; }
    public boolean $b() { return false; }
}
JAVA
done
cat > "$ROOT/com/example/protege/copilot/analysis/NeonGptGenerator.java" <<'JAVA'
package com.example.protege.copilot.analysis;
import java.util.List;
public final class NeonGptGenerator {
  public static final class StageRecord {
    private final String name, output;
    public StageRecord(String name, String output) { this.name=name; this.output=output; }
    public String name() { return name; }
    public String output() { return output; }
  }
  public static final class Result {
    private final List<StageRecord> stages;
    public Result(List<StageRecord> stages) { this.stages = stages; }
    public List<StageRecord> stages() { return stages; }
    public String turtle() { return stages.get(stages.size()-1).output(); }
  }
  public static String turtleOnly(String raw) { return raw; }
}
JAVA
cat > "$ROOT/com/example/protege/copilot/analysis/OntologyGenerator.java" <<'JAVA'
package com.example.protege.copilot.analysis;
import org.semanticweb.owlapi.model.*;
import java.util.*;
public final class OntologyGenerator {
  public static final class Result {
    final OWLOntology onto;
    final String text;
    Result(OWLOntology onto, String text) { this.onto=onto; this.text=text; }
    public boolean isParsed() { return onto!=null; }
    public OWLOntology ontology() { return onto; }
    public String turtle() { return text; }
  }
  public static Result parse(String text) {
    if (text.equals("BAD")) return new Result(null, text);
    Set<OWLClass> cs = new HashSet<>();
    Set<OWLObjectProperty> os = new HashSet<>();
    Set<OWLDataProperty> ds = new HashSet<>();
    Set<String> logical = new HashSet<>();
    for (String term : text.split(",")) {
      if (term.startsWith("C:")) cs.add(new OWLClass(term.substring(2)));
      if (term.startsWith("O:")) os.add(new OWLObjectProperty(term.substring(2)));
      if (term.startsWith("D:")) ds.add(new OWLDataProperty(term.substring(2)));
      if (term.startsWith("A:")) logical.add(term.substring(2));
    }
    OWLOntology onto = new OWLOntology() {
      public Set<OWLClass> getClassesInSignature() { return cs; }
      public Set<OWLObjectProperty> getObjectPropertiesInSignature() { return os; }
      public Set<OWLDataProperty> getDataPropertiesInSignature() { return ds; }
      public Set<String> getLogicalAxioms() { return logical; }
    };
    return new Result(onto, text);
  }
}
JAVA
cat > "$ROOT/com/example/protege/copilot/analysis/NeonIntegritySmoke.java" <<'JAVA'
package com.example.protege.copilot.analysis;
import java.util.Arrays;
public final class NeonIntegritySmoke {
    static NeonGptGenerator.StageRecord step(String name, String data) {
        return new NeonGptGenerator.StageRecord(name, data);
    }
    static NeonGptGenerator.Result run(String init,String enrichment,String finalData) {
        return new NeonGptGenerator.Result(Arrays.asList(
            step("OWL implementation (Turtle)",init),
            step("Formal enrichment",enrichment),
            step("Documentation and grounded population",finalData)));
    }
    public static void main(String[] args) {
        String initial="C:Project,C:Researcher,O:hasLeader";
        String complete="C:Project,C:Researcher,O:hasLeader,D:startDate";
        String dropped="C:Project,O:hasLeader";
        NeonDraftIntegrity.Choice broken = NeonDraftIntegrity.choose(run(initial, dropped, "BAD"));
        if (!initial.equals(broken.result().turtle()) || !broken.note().contains("dropped")) {
            throw new AssertionError("Must retain last structurally complete version");
        }
        NeonDraftIntegrity.Choice recovered = NeonDraftIntegrity.choose(run(initial,dropped,complete));
        if (!complete.equals(recovered.result().turtle())) {
            throw new AssertionError("Recovered full model should be accepted");
        }
        String axiomInitial="C:Project,O:hasLeader,A:DomainHasLeadProject";
        String axiomGone="C:Project,O:hasLeader";
        NeonDraftIntegrity.Choice axiomLoss = NeonDraftIntegrity.choose(run(axiomInitial, axiomGone, "BAD"));
        if (!axiomInitial.equals(axiomLoss.result().turtle())
                || !axiomLoss.note().contains("logical axioms")) {
            throw new AssertionError("Must reject loss of domain/range or other logical axioms");
        }
        NeonDraftIntegrity.Choice allBad = NeonDraftIntegrity.choose(run("BAD","BAD","BAD"));
        if (allBad.result().isParsed()) throw new AssertionError("Invalid model must not be accepted");
        // Since 0.9.27: the same in plain words for the review.
        if (!broken.plainNote().contains("could not be read") || !broken.plainNote().contains("left out classes or axioms")
                || !broken.plainNote().endsWith("The draft comes from OWL implementation (Turtle).")) {
            throw new AssertionError("Plain note for a broken run: " + broken.plainNote());
        }
        if (!recovered.plainNote().contains("left out classes or axioms")
                || !recovered.plainNote().endsWith("The draft comes from Documentation and grounded population.")) {
            throw new AssertionError("Plain note for a recovered run: " + recovered.plainNote());
        }
        if (!allBad.plainNote().equals("None of the OWL stages gave Turtle that could be read.")) {
            throw new AssertionError("Plain note when nothing parses: " + allBad.plainNote());
        }
        System.out.println("NEON STRUCTURAL CONTINUITY / FALLBACK PASSED");
    }
}
JAVA
mkdir -p "$ROOT/classes"
javac --release 11 -encoding UTF-8 -d "$ROOT/classes" \
  $(find "$ROOT/org" "$ROOT/com" -name '*.java') \
  src/main/java/com/example/protege/copilot/analysis/NeonDraftIntegrity.java
java -cp "$ROOT/classes" com.example.protege.copilot.analysis.NeonIntegritySmoke
