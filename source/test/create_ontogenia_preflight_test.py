from pathlib import Path
import shutil
import sys
w=Path(sys.argv[1])
src=Path(__file__).resolve().parents[1] / "src/main/java"
for path in [*src.glob('com/example/protege/copilot/model/*.java'),src/'com/example/protege/copilot/llm/Json.java',src/'com/example/protege/copilot/analysis/OntogeniaGenerator.java']:
 dst=w/'src'/path.relative_to(src);dst.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(path,dst)
files={
'org/semanticweb/owlapi/model/OWLOntologyChange.java':'''package org.semanticweb.owlapi.model; public class OWLOntologyChange {}''',
'org/semanticweb/owlapi/model/IRI.java':'''package org.semanticweb.owlapi.model;
public final class IRI { private final String value; public IRI(String value) { this.value=value; }
@Override public String toString() {return value;} }
''',
'org/semanticweb/owlapi/model/OWLEntity.java':'''package org.semanticweb.owlapi.model;
public interface OWLEntity { IRI getIRI(); }
''',
'org/semanticweb/owlapi/model/OWLClass.java':'''package org.semanticweb.owlapi.model;
public interface OWLClass extends OWLEntity { boolean isOWLThing(); boolean isOWLNothing(); }
''',
'org/semanticweb/owlapi/model/OWLOntology.java':'''package org.semanticweb.owlapi.model;
import java.util.Set;
public interface OWLOntology {
 Set<OWLEntity> getSignature(); Set<?> getObjectPropertiesInSignature();
 Set<?> getDataPropertiesInSignature(); Set<OWLClass> getClassesInSignature();
}
''',
'com/example/protege/copilot/analysis/OntogeniaRun.java':'''package com.example.protege.copilot.analysis;
public final class OntogeniaRun {
 public static String namespaceOf(String iri) {int i=Math.max(iri.lastIndexOf('#'),iri.lastIndexOf('/'));return i<0?iri:iri.substring(0,i+1);}
 public static boolean isReservedNamespace(String s) {return s.startsWith("http://www.w3.org/");}
}
''',
'com/example/protege/copilot/analysis/OntologyGenerator.java':'''package com.example.protege.copilot.analysis;
import org.semanticweb.owlapi.model.*;
import java.util.Set;
public final class OntologyGenerator {
 public static OWLOntology loadOffline(String text) { return new OWLOntology() {
  private final OWLClass testClass = new OWLClass() {
   public IRI getIRI() {return new IRI("http://example.org/mock#Test");}
   public boolean isOWLThing() {return false;}
   public boolean isOWLNothing() {return false;}
  };
  public Set<OWLEntity> getSignature() {return Set.of(testClass);}
  public Set<?> getObjectPropertiesInSignature() {return Set.of();}
  public Set<?> getDataPropertiesInSignature() {return Set.of();}
  public Set<OWLClass> getClassesInSignature() {return Set.of(testClass);}
 };}
}
''',
'com/example/protege/copilot/analysis/OntogeniaPreparationSmoke.java':'''package com.example.protege.copilot.analysis;
import com.example.protege.copilot.model.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Actual OntogeniaGenerator source tested with placeholder OWLAPI parser: no RDF/OWL validation here. */
public final class OntogeniaPreparationSmoke {
 static int n;
 static void ok(boolean x,String detail){n++;if(!x)throw new AssertionError(detail);}
 static String read(Path p) throws Exception {return Files.readString(p,StandardCharsets.UTF_8);}
 static CopilotProject project(String story,String cqs,String csv){
  CopilotProject p=new CopilotProject();
  if (!story.isEmpty()) p.addInput(new InputArtifact(InputType.USER_STORIES,"Scenario",story));
  if (!cqs.isEmpty()) p.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS,"Food web",cqs));
  if (csv!=null) p.addInput(new InputArtifact(InputType.DESIGN_PATTERNS,"patterns.csv",csv));
  return p;
 }
 public static void main(String[] args) throws Exception {
  Path fixtures=Path.of(args[0]), ref=Path.of(args[1]);
  String csv=read(fixtures.resolve("ontogenia-patterns.csv"));
  ok(OntogeniaGenerator.PROCEDURE.equals(read(fixtures.resolve("ontogenia-procedure.txt")).replace("\\r\\n","\\n")),"procedure differs");
  List<String> skipped=new ArrayList<>(), warnings=new ArrayList<>();
  var patterns=OntogeniaGenerator.readPatterns(new InputArtifact(InputType.DESIGN_PATTERNS,"patterns.csv",csv), skipped,warnings);
  ok(patterns.size()==7,"expected 7 valid pattern contents");
  ok(skipped.size()==1 && skipped.get(0).contains("Classification"),"skip empty pattern");
  ok(OntogeniaGenerator.patternsJson(patterns).equals(read(ref.resolve("expected-patterns.json"))),"patterns JSON differs from Python reference");
  var empty=OntogeniaGenerator.check(new CopilotProject());
  ok(!empty.ready() && empty.blockers().size()==2,"two required input types (CQs, patterns)");
  var noPatterns=OntogeniaGenerator.check(project("story","What?",null));
  ok(!noPatterns.ready() && noPatterns.blockers().get(0).contains("design pattern"),"patterns gate");
  var noStory=OntogeniaGenerator.check(project("","What?",csv));
  ok(noStory.ready(),"user story is optional");
  var noCqs=OntogeniaGenerator.check(project("story","",csv));
  ok(!noCqs.ready() && noCqs.blockers().get(0).contains("competency question"),"CQ gate");
  var hollow=OntogeniaGenerator.check(project("story","What?","Name,Information,Pattern_owl\\nClassification,Some info,\\n"));
  ok(!hollow.ready(),"empty patterns must block");
  var proj=project("As a zoologist I want to know which animals eat which, so that I can study food webs. Café test.",
      "Which animal eats which other animal?",csv);
  proj.addInput(new InputArtifact(InputType.COMPETENCY_QUESTIONS,"Distribution", "Are there [these animals] in [this country]?\\nWhich animals are endangered?"));
  var readiness=OntogeniaGenerator.check(proj);
  ok(readiness.ready(),"complete inputs ready");
  ok(readiness.cqCount()==3,"3 questions from 2 groups");
  var singles=OntogeniaGenerator.plan(readiness,OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME);
  var grouped=OntogeniaGenerator.plan(readiness,OntogeniaGenerator.Mode.THEMATIC_GROUPS);
  ok(singles.size()==3,"one call per CQ");
  ok(grouped.size()==2,"one call per group");
  ok(OntogeniaGenerator.userPrompt(readiness,OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME,singles.get(0),"ignored")
   .equals(read(ref.resolve("expected-single.txt"))),"single-CQ prompt mismatch");
  String previous="@prefix ex: <http://example.org/awo#> .\\nex:Animal a <http://www.w3.org/2002/07/owl#Class> .";
  ok(OntogeniaGenerator.userPrompt(readiness,OntogeniaGenerator.Mode.THEMATIC_GROUPS,grouped.get(1),previous)
   .equals(read(ref.resolve("expected-grouped.txt"))),"grouped prompt mismatch");
  ok(OntogeniaGenerator.estimateTokensPerCall(readiness,OntogeniaGenerator.Mode.ONE_CQ_AT_A_TIME)>15000,"large prompts estimated");
  ok(OntogeniaGenerator.SYSTEM_PROMPT.contains("design the ontology"),"system prompt");
  System.out.println("ONTOGENIA PREPARATION/REFERENCE SMOKE PASSED ("+n+" assertions; mocked OWL parser)");
 }
}
'''
}
for name,body in files.items():
 p=w/'src'/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
print(w)
