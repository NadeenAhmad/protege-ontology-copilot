#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
export NEON_REPAIR_SMOKE_TMP="$work"
python3 - <<'PY'
from pathlib import Path
import os
root=Path(os.environ['NEON_REPAIR_SMOKE_TMP'])
data={
'org/semanticweb/owlapi/model/OWLOntology.java': '''package org.semanticweb.owlapi.model; public class OWLOntology { public final String text; public OWLOntology(String s){text=s;} }''',
'org/protege/editor/owl/model/OWLModelManager.java': '''package org.protege.editor.owl.model; public class OWLModelManager {}''',
'com/example/protege/copilot/llm/LlmClient.java': '''package com.example.protege.copilot.llm; public interface LlmClient { String complete(String a,String b); }''',
'com/example/protege/copilot/model/ProposedChange.java': '''package com.example.protege.copilot.model; public class ProposedChange {}''',
'com/example/protege/copilot/model/ChangeProposal.java': '''package com.example.protege.copilot.model; import org.semanticweb.owlapi.model.OWLOntology; import java.util.List; public class ChangeProposal {public ChangeProposal(String a,String b,String c,String d,String e,OWLOntology f,List<ProposedChange> g){} }''',
'com/example/protege/copilot/analysis/OntologyGenerator.java': '''package com.example.protege.copilot.analysis; import org.semanticweb.owlapi.model.OWLOntology; public class OntologyGenerator {public static class Result {private final String text; Result(String s){text=s;} public boolean isParsed(){return !text.contains("invalid");} public OWLOntology ontology(){return new OWLOntology(text);} public String turtle(){return text;} public String error(){return "Syntax failed: Encountered invalid at line 4, column 1.";} public boolean neededPrefixRepair(){return false;}} public static Result parse(String s){return new Result(s);} }''',
'com/example/protege/copilot/analysis/NeonGptGenerator.java': '''package com.example.protege.copilot.analysis; public class NeonGptGenerator {public static String turtleOnly(String s){return s;} }''',
'com/example/protege/copilot/analysis/NeonDraftIntegrity.java': '''package com.example.protege.copilot.analysis; import org.semanticweb.owlapi.model.OWLOntology; public class NeonDraftIntegrity {public static boolean retainsStructuralEntities(OWLOntology a,OWLOntology b){return !b.text.contains("drop");} }''',
'com/example/protege/copilot/analysis/DraftQualityValidator.java': '''package com.example.protege.copilot.analysis; import org.semanticweb.owlapi.model.OWLOntology; public class DraftQualityValidator {public static DraftQualityReport evaluate(OWLOntology o,String s,boolean b){return new DraftQualityReport(o.text.contains("qualityfail"));} }''',
'com/example/protege/copilot/analysis/DraftProblemExplainer.java': '''package com.example.protege.copilot.analysis; import org.semanticweb.owlapi.model.OWLOntology; public class DraftProblemExplainer {public static String causesForModel(OWLOntology o){return o.text.contains("pun")?"Cause: mock cause\\n":"";} }''',
'com/example/protege/copilot/analysis/DraftQualityReport.java': '''package com.example.protege.copilot.analysis; import java.util.Collections; import java.util.List; public class DraftQualityReport {private final boolean b; public DraftQualityReport(boolean x){b=x;} public boolean blocked(){return b;} public List<String> blockers(){return Collections.singletonList("structural issue");} }''',
'com/example/protege/copilot/analysis/GeneratedProposalBuilder.java': '''package com.example.protege.copilot.analysis; import java.util.*; import org.semanticweb.owlapi.model.OWLOntology; import com.example.protege.copilot.model.ProposedChange; public class GeneratedProposalBuilder {public static List<ProposedChange> build(OWLOntology x, OWLOntology t){return Collections.emptyList();}}''',
'com/example/protege/copilot/analysis/ProposalReasonerValidator.java': '''package com.example.protege.copilot.analysis; import org.protege.editor.owl.model.OWLModelManager; import com.example.protege.copilot.model.ChangeProposal; public class ProposalReasonerValidator {public enum Status {CONSISTENT,INCONSISTENT,UNSATISFIABLE,UNAVAILABLE,ERROR} public static class Result {public Status status(){return Status.CONSISTENT;} public String message(){return "ok";} public String explanationText(){return "";}} public static Result validate(OWLModelManager m,ChangeProposal p){return new Result();} }''',
'com/example/protege/copilot/verification/DetachedOntologySnapshot.java': '''package com.example.protege.copilot.verification; import org.semanticweb.owlapi.model.OWLOntology; import com.example.protege.copilot.model.ChangeProposal; public class DetachedOntologySnapshot {public static OWLOntology selectedProposal(ChangeProposal p){return new OWLOntology("ok");} }''',
'com/example/protege/copilot/verification/VerificationFinding.java': '''package com.example.protege.copilot.verification; public class VerificationFinding {public String title(){return "bad profile";} public String detail(){return "bad profile detail";} }''',
'com/example/protege/copilot/verification/Owl2DlProfileVerifier.java': '''package com.example.protege.copilot.verification; import org.semanticweb.owlapi.model.OWLOntology; import java.util.*; public class Owl2DlProfileVerifier {public enum Status {PASS,VIOLATIONS,ERROR} public static class Result {private final Status status; Result(Status s){status=s;} public Status status(){return status;} public int violationCount(){return status==Status.PASS?0:1;} public List<VerificationFinding> findings(){return Collections.singletonList(new VerificationFinding());} public String detail(){return "mock profile";} } public static Result check(OWLOntology o){return new Result(o.text.contains("bad")?Status.VIOLATIONS:Status.PASS);} }''',
'com/example/protege/copilot/verification/RdflibSyntaxValidator.java': '''package com.example.protege.copilot.verification; public class RdflibSyntaxValidator {public static final String SETUP_HINT="mock hint"; public enum Status {PASS,INVALID_TURTLE,UNAVAILABLE} public static class Result {private final Status s; Result(Status x){s=x;} public Status status(){return s;} public String detail(){return "mock RDF";} public String diagnostic(){return "Invalid Turtle: at line 2 of <>: bad\\nline=2\\ncolumn=3";} public boolean passed(){return s==Status.PASS;} } public static Result validate(String x){return new Result(x.contains("unavail")?Status.UNAVAILABLE:x.contains("invalid")?Status.INVALID_TURTLE:Status.PASS);} }''',
'NeonAutoRepairSmoke.java': '''import com.example.protege.copilot.analysis.*; import com.example.protege.copilot.llm.LlmClient;
public class NeonAutoRepairSmoke {
 static int assertions=0;
 static void ok(boolean b,String m){assertions++; if(!b) throw new AssertionError(m);}
 static class Model implements LlmClient { final String[] replies; int calls; Model(String... a){replies=a;} public String complete(String sys,String usr){calls++; if(calls>replies.length) throw new IllegalStateException("no more responses"); if(replies[calls-1].equals("throw")) throw new IllegalStateException("provider down"); return replies[calls-1];} }
 static NeonAutoRepair.Outcome run(String initial,Model m){return NeonAutoRepair.run(OntologyGenerator.parse(initial),null,null,"http://example.org/#","scope",m);}
 public static void main(String[] args){
   Model a=new Model(); NeonAutoRepair.Outcome x=run("good",a); ok(x.verified(),"good verified"); ok(x.attempts()==0,"zero attempts");ok(a.calls==0,"zero calls");
   Model b=new Model("good"); x=run("bad",b); ok(x.verified(),"fixed result verified");ok(x.attempts()==1,"one attempt");ok(b.calls==1,"one call");ok(x.draft().turtle().equals("good"),"new output");
   Model c=new Model("invalid response","invalid again");x=run("bad",c);ok(x.exhausted(),"exhausted after two");ok(x.attempts()==2,"two attempted");ok(x.draft().turtle().equals("bad"),"original retained");ok(c.calls==2,"only two calls");
   Model d=new Model("throw","good");x=run("bad",d);ok(x.verified(),"recover provider failure");ok(x.attempts()==2,"two calls after failure");ok(d.calls==2,"provider two calls");
   Model e=new Model("drop good","invalid");x=run("bad",e);ok(x.exhausted(),"drop disallowed");ok(x.draft().turtle().equals("bad"),"drop cannot replace original");
   Model f=new Model("bad","bad");x=run("bad",f);ok(x.exhausted(),"bad twice");ok(f.calls==2,"max two");
   Model g=new Model("good");x=run("invalid",g);ok(x.verified(),"broken parse fixed");ok(x.draft().isParsed(),"reparsed");
   // Repair log: what was wrong, what came back, and which draft was kept.
   Model h=new Model("invalid response","good");x=run("bad",h);ok(x.attemptLog().size()==2,"two attempts logged");
   ok(!x.attemptLog().get(0).accepted() && x.attemptLog().get(1).accepted(),"rejected then accepted");
   ok(x.attemptLog().get(0).outcome().contains("did not parse"),"rejection reason recorded");
   ok(x.repaired() && x.original().turtle().equals("bad"),"original kept for comparison");
   ok(x.initialFindings().contains("OWL 2 DL"),"initial findings recorded");
   ok(!run("good",new Model()).repaired(),"no repair when nothing was wrong");
   x=run("bad",new Model("bad","bad"));ok(!x.repaired() && x.attemptLog().size()==2,"failed repairs keep original");
   ok(x.attemptLog().get(1).outcome().contains("still found problems"),"remaining problems recorded");
   // 0.9.29: RDFLib not installed is a skipped check, not a veto. Before, the fix below was thrown away and the
   // broken original kept.
   Model u=new Model("good unavail");x=run("bad unavail",u);
   ok(x.verified() && x.repaired() && x.draft().turtle().equals("good unavail"),"without RDFLib a repair that fixes everything is kept");
   ok(u.calls==1,"one repair call is enough");
   ok(x.fileCheckSkipped(),"the skipped file check is reported");
   ok(x.attemptLog().get(0).outcome().contains("RDFLib isn't installed"),"the attempt says why the file check didn't run");
   ok(x.summary().contains("mock hint"),"the summary keeps the setup hint");
   x=run("good unavail",new Model());ok(x.verified() && x.attempts()==0 && x.fileCheckSkipped(),"a clean draft without RDFLib needs no repair call");
   x=run("bad unavail",new Model("bad unavail","bad unavail"));ok(!x.repaired() && x.exhausted(),"real problems still keep the original");
   ok(!run("good",new Model()).fileCheckSkipped() && !run("bad",new Model("good")).fileCheckSkipped(),"with RDFLib nothing is skipped");
   // Syntax errors reach the repair prompt with their line and neighbouring lines.
   Model k=new Model("good");String doc="@prefix : <http://x#> .\\n:A a :B ;\\n:C :D .\\ninvalid";
   x=NeonAutoRepair.run(OntologyGenerator.parse(doc),null,null,"http://x#","scope",k);
   ok(x.attemptLog().get(0).diagnosticsSent().contains("Error at line 4, column 1"),"parse location sent to repair: "+x.attemptLog().get(0).diagnosticsSent());
   ok(x.attemptLog().get(0).diagnosticsSent().contains("→ 4 | invalid"),"failing line quoted in repair prompt");
   ok(x.attemptLog().get(0).diagnosticsSent().contains("  2 | :A a :B ;"),"neighbouring lines quoted");
   System.out.println("NEON AUTO-REPAIR: " + assertions + " live Java policy assertions passed");
 }
}'''
}
for rel,content in data.items():
    path=root/rel
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(content)
PY
mkdir -p "$work/out"
javac --release 11 -encoding UTF-8 -d "$work/out" $(find "$work" -name '*.java') \
 src/main/java/com/example/protege/copilot/analysis/NeonAutoRepair.java \
 src/main/java/com/example/protege/copilot/verification/SyntaxErrorLocation.java
java -cp "$work/out" NeonAutoRepairSmoke
