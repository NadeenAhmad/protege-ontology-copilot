#!/usr/bin/env bash
# Builds the plugin against the exact Protégé runtime (5.6.7 or a later 5.6 release).
# Compiles EVERY Java source file against the jars shipped inside the exact
# Protégé.app that will load this plugin. No standalone OWLAPI-manager smoke test
# is run: those tests do not reproduce Protégé's OSGi runtime and previously
# failed on transitive dependencies even when the plugin JAR itself was valid.
set -euo pipefail
cd "$(dirname "$0")"

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
BUNDLES="$PROTEGE_APP/Contents/bundles"
VERSION="0.9.39"
JAR="target/protege-ontology-copilot-$VERSION.jar"

if [[ ! -d "$BUNDLES" ]]; then
  echo "ERROR: cannot find Protégé bundles at: $BUNDLES" >&2
  echo "Set PROTEGE_APP to your exact Protégé.app, e.g.:" >&2
  echo '  PROTEGE_APP="/path/to/Protege-5.6.7/Protégé.app" ./build.sh' >&2
  exit 1
fi

CP="$BUNDLES/*"

echo "== Exact Protégé runtime =="
echo "$PROTEGE_APP"
echo

echo "== Java =="
javac -version

echo
echo "== Runtime OWLAPI shape =="
javap -classpath "$CP" org.semanticweb.owlapi.model.OWLOntologyID | sed -n '1,4p'

echo
echo "== Clean compiling ALL sources against this exact Protégé runtime =="
rm -rf target
mkdir -p target/classes
# shellcheck disable=SC2046
javac --release 11 -Xlint:all,-serial -encoding UTF-8 \
  -cp "$CP" -d target/classes \
  $(find src/main/java -name '*.java' -print)

echo
echo "== Packaging =="
cp src/main/resources/plugin.xml target/classes/plugin.xml
# Since 0.9.26: the layout of the plugin's own Protégé tab.
cp src/main/resources/viewconfig-copilottab.xml target/classes/viewconfig-copilottab.xml
# Bundle the syntax-only RDFLib probe; no Python dependency is shipped or installed.
mkdir -p target/classes/verification
cp src/main/resources/verification/rdflib_validate.py target/classes/verification/rdflib_validate.py
# The ODP pattern catalogue the Ontogenia pattern search reads (names, intents, paths, checksums).
mkdir -p target/classes/patterns
cp src/main/resources/patterns/odpa-catalogue.tsv target/classes/patterns/odpa-catalogue.tsv
# v0.9.6: common vocabularies for reuse search, usable offline.
mkdir -p target/classes/reuse
cp src/main/resources/reuse/common-vocabularies.tsv target/classes/reuse/common-vocabularies.tsv
# v0.9.24: the logo on the guided tour's welcome card.
mkdir -p target/classes/images
cp src/main/resources/images/ontology-copilot-logo.png src/main/resources/images/ontology-copilot-logo@2x.png target/classes/images/
jar --create --file "$JAR" \
    --manifest src/main/resources/META-INF/MANIFEST.MF \
    -C target/classes .

echo
jar tf "$JAR" | grep -Fxq 'com/example/protege/copilot/verification/VerificationCorrectionPlanner.class' || { echo 'Missing Phase 5 correction planner class in plugin JAR.' >&2; exit 1; }
# Since 0.9.26: the plugin's own tab. Protégé loads OWLWorkspaceViewsTab through this bundle, so the
# manifest must import its package, and the layout file must sit at the jar's root (as DL Query's does).
jar tf "$JAR" | grep -Fxq 'viewconfig-copilottab.xml' || { echo 'Missing viewconfig-copilottab.xml in plugin JAR.' >&2; exit 1; }
unzip -p "$JAR" plugin.xml | grep -Fq 'org.protege.editor.core.application.WorkspaceTab' || { echo 'plugin.xml has no WorkspaceTab.' >&2; exit 1; }
unzip -p "$JAR" plugin.xml | grep -Fq '<defaultViewConfigFileName value="viewconfig-copilottab.xml"/>' || { echo 'The tab does not name its layout file.' >&2; exit 1; }
unzip -p "$JAR" viewconfig-copilottab.xml | grep -Fq 'protege-ontology-copilot-integrated-090.OntologyCopilotIntegratedView090' || { echo 'The tab layout does not place the Copilot view.' >&2; exit 1; }
unzip -p "$JAR" META-INF/MANIFEST.MF | tr -d '\r' | awk 'NR>1 && /^ /{sub(/^ /,""); printf "%s", $0; next} {printf "\n%s", $0}' | grep -Eq '(,|: )org\.protege\.editor\.owl\.ui;' || { echo 'MANIFEST.MF does not import org.protege.editor.owl.ui (needed by the tab).' >&2; exit 1; }
echo "COPILOT TAB PACKAGING CHECK PASSED"

echo "== OSGi Import-Package covers every package the jar links =="
# Tests run on a flat classpath, where a missing import goes unnoticed; inside Protégé's
# OSGi container it is a NoClassDefFoundError. java.* is always visible to bundles.
MISSING_IMPORTS="$(python3 - "$JAR" <<'PYCHECK'
import re, subprocess, sys, zipfile
jar = sys.argv[1]
manifest = zipfile.ZipFile(jar).read('META-INF/MANIFEST.MF').decode('utf-8')
unfolded = re.sub(r'\r?\n ', '', manifest)
header = re.search(r'^Import-Package: (.*)$', unfolded, re.M).group(1)
imported = {part.split(';')[0].strip() for part in re.split(r',(?=(?:[^"]*"[^"]*")*[^"]*$)', header)}
out = subprocess.run(['jdeps', '--ignore-missing-deps', '-verbose:package', jar],
                     capture_output=True, text=True).stdout
used = set()
for line in out.splitlines():
    m = re.match(r'\s+(\S+)\s+->\s+(\S+)', line)
    if m and m.group(1).startswith('com.example.protege.copilot'):
        used.add(m.group(2))
missing = sorted(p for p in used if not p.startswith('java.')
                 and not p.startswith('com.example.protege.copilot') and p not in imported)
print(' '.join(missing))
PYCHECK
)"
if [[ -n "$MISSING_IMPORTS" ]]; then
  echo "ERROR: packages used by the plugin but missing from Import-Package: $MISSING_IMPORTS" >&2
  exit 1
fi
echo "Import-Package covers every linked package."

echo "== Binary compatibility check =="
BYTECODE="$(javap -classpath "$JAR:$CP" -p -c com.example.protege.copilot.ui.ChatPanel)"
if printf '%s\n' "$BYTECODE" | grep -q 'invokeinterface.*OWLOntologyID.getOntologyIRI'; then
  echo "ERROR: ChatPanel still expects OWLOntologyID as an interface." >&2
  exit 1
fi
printf '%s\n' "$BYTECODE" | grep -A2 -B2 'OWLOntologyID.getOntologyIRI' | head -20 || true

echo
echo "== Manifest =="
unzip -p "$JAR" META-INF/MANIFEST.MF | grep -E 'Bundle-SymbolicName|Bundle-Version|owlapi.model|javax.swing.event'

echo
echo "== OOPS XML/OSGi package visibility guard =="
bash test/run-oops-osgi-xml-smoke.sh
echo

echo "== Required plugin contents =="
jar tf "$JAR" | grep -E '^(plugin\.xml|com/example/protege/copilot/OntologyCopilotView\.class|com/example/protege/copilot/CopilotPanel\.class|com/example/protege/copilot/ui/CopilotWorkspace\.class|com/example/protege/copilot/ui/ChangePreviewPanel\.class|com/example/protege/copilot/analysis/DirectEditPlanner\.class|com/example/protege/copilot/analysis/DirectNlOwlGenerator\.class|com/example/protege/copilot/analysis/NeonGptGenerator\.class|com/example/protege/copilot/analysis/MethodRecommender\.class|com/example/protege/copilot/analysis/DraftQualityValidator\.class|com/example/protege/copilot/analysis/ProposalReasonerValidator\.class|com/example/protege/copilot/ui/ProposalGraphPanel\.class)$'

echo
echo "== Phase 2 detached structural verification archive guards =="
for entry in \
  com/example/protege/copilot/verification/VerificationFinding.class \
  com/example/protege/copilot/verification/DetachedOntologySnapshot.class \
  com/example/protege/copilot/verification/Owl2DlProfileVerifier.class \
  com/example/protege/copilot/verification/RdflibSyntaxValidator.class \
  verification/rdflib_validate.py; do
  jar tf "$JAR" | grep -Fxq "$entry" || { echo "ERROR: missing phase 2 entry $entry" >&2; exit 1; }
done
# The jar tool wraps manifest lines at 72 bytes, so join continuation lines before searching (since 0.9.25).
unzip -p "$JAR" META-INF/MANIFEST.MF | tr -d '\r' | awk 'BEGIN{ORS=""} /^ /{sub(/^ /,""); print; next} {if (NR>1) print "\n"; print}' \
  | grep -q 'org.semanticweb.owlapi.profiles'
echo "PHASE 2 VERIFICATION COMPONENTS PACKAGED"
echo

for entry in \
  com/example/protege/copilot/verification/DetachedReasonerVerifier.class \
  com/example/protege/copilot/verification/ReasonerResultFreshness.class \
  com/example/protege/copilot/analysis/ProposalReasonerValidator.class; do
  jar tf "$JAR" | grep -Fxq "$entry" || { echo "ERROR: missing Phase 3 reasoner entry $entry" >&2; exit 1; }
done
echo "PHASE 3 DETACHED REASONER COMPONENTS PACKAGED"
echo

for entry in \
  com/example/protege/copilot/verification/OopsXmlParser.class \
  com/example/protege/copilot/verification/OopsVerificationClient.class \
  com/example/protege/copilot/verification/CqCoverageAssessor.class \
  com/example/protege/copilot/verification/VerificationReviewSession.class; do
  jar tf "$JAR" | grep -Fxq "$entry" || { echo "ERROR: missing Phase 4 OOPS/CQ entry $entry" >&2; exit 1; }
done
echo "PHASE 4 OOPS/CQ COMPONENTS PACKAGED"
echo
for entry in \
  com/example/protege/copilot/ui/VerificationPanel.class \
  com/example/protege/copilot/verification/VerificationApplyPolicy.class \
  com/example/protege/copilot/verification/GeneratedTurtleReviewContext.class \
  com/example/protege/copilot/verification/VerificationCorrectionPlanner.class; do
  jar tf "$JAR" | grep -Fxq "$entry" || { echo "ERROR: missing Phase 6 UI/gate entry $entry" >&2; exit 1; }
done
echo "PHASE 6 VERIFICATION UI / APPLY GATE COMPONENTS PACKAGED"
echo

echo "== Phase 3 regression guards =="
grep -q "Every <child> is a <selected parent>" src/main/java/com/example/protege/copilot/analysis/DirectEditPlanner.java
grep -q "normaliseOperation" src/main/java/com/example/protege/copilot/analysis/DirectEditProposalBuilder.java
grep -q "Protégé.s selected class" src/main/java/com/example/protege/copilot/analysis/DirectEditProposalBuilder.java
grep -q "getImportsClosure" src/main/java/com/example/protege/copilot/analysis/DirectEditProposalBuilder.java
# The top bar shows the version: Protégé keeps a view's old title in saved layouts.
grep -q "VERSION = \"$VERSION\"" src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
echo "PHASE 3 REGRESSION GUARDS PASSED"

echo
echo "== Phase 4 method/recommendation regression test =="
SMOKE_SRC="target/smoke-src/com/example/protege/copilot/analysis"
SMOKE_CLASSES="target/smoke-classes"
mkdir -p "$SMOKE_SRC" "$SMOKE_CLASSES"
cat > "$SMOKE_SRC/Phase4MethodSmoke.java" <<'JAVA'
package com.example.protege.copilot.analysis;

import com.example.protege.copilot.model.CopilotProject;

public final class Phase4MethodSmoke {
    public static void main(String[] args) {
        CopilotProject project = new CopilotProject();
        project.requirements().setDomain("research project management");
        project.requirements().setDescription(
                "Research projects have researchers, grants and project leads.");

        String recommended = MethodRecommender.recommendedMethodName(project);
        // v0.9.15: a domain-only brief recommends NeOn-GPT; Direct NL→OWL is the quick alternative.
        if (!Methodology.NEON_GPT.name().equals(recommended)) {
            throw new AssertionError("Expected NeOn-GPT recommendation, got: " + recommended);
        }
        if (!Methodology.DIRECT_NL_OWL.executable()) {
            throw new AssertionError("Direct NL→OWL must be executable in Phase 4");
        }
        if (!Methodology.NEON_GPT.executable()
                || !Methodology.RIGOR.executable()
                || Methodology.ONTOEXTEND.executable()
                || !Methodology.ONTOGENIA.executable()) {
            throw new AssertionError("NeOn-GPT, Ontogenia and RIGOR-Lite must run; OntoExtend remains planned");
        }
        if (Methodology.DIRECT_NL_OWL.workflowSteps().size() != 4) {
            throw new AssertionError("Expected four Direct NL→OWL workflow steps");
        }
        String system = DirectNlOwlGenerator.systemPrompt();
        String user = DirectNlOwlGenerator.userPrompt(project, "http://example.org/demo#");
        if (!system.contains("Return ONLY Turtle") || !user.contains("research project management")) {
            throw new AssertionError("Direct NL→OWL prompt is missing required content");
        }
        String report = MethodRecommender.recommend(project);
        if (!report.contains("Recommended now: NeOn-GPT")
                || !report.contains("Available in this build")
                || !report.contains("**Direct NL→OWL** (a quick one-call draft)")) {
            throw new AssertionError("Recommendation report does not expose availability correctly");
        }
        System.out.println("PHASE 4 METHOD REGRESSION TEST PASSED");
    }
}
JAVA
javac --release 11 -cp "$JAR:$CP" -d "$SMOKE_CLASSES" "$SMOKE_SRC/Phase4MethodSmoke.java"
java -cp "$SMOKE_CLASSES:$JAR:$CP" com.example.protege.copilot.analysis.Phase4MethodSmoke

echo
echo "== Phase 5 validation/UI guards =="
grep -q "DraftQualityValidator.evaluate" src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java
grep -q "GeneratedProposalBuilder.build" src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java
grep -q "GeneratedDraftStore.saveTurtle" src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java
grep -q "Documents.*OntologyCopilot.*generated" src/main/java/com/example/protege/copilot/analysis/GeneratedDraftStore.java
grep -q "Check with Protégé reasoner" src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
grep -q 'resultTabs.addTab("Graph", graphTab)' src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
grep -q "verifyAppliedChanges" src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
grep -q "getCurrentReasonerFactory" src/main/java/com/example/protege/copilot/analysis/ProposalReasonerValidator.java
echo "PHASE 5 VALIDATION/UI GUARDS PASSED"

echo
echo "== OSGi accessibility-linkage regression guard =="
if grep -R -n 'getAccessibleContext()' src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java; then
  echo "ERROR: direct javax.accessibility call reintroduced into Change Preview." >&2
  exit 1
fi
# Check compiled references, including calls introduced indirectly by Java code.
if jdeps --ignore-missing-deps -verbose:package "$JAR" 2>/dev/null | grep -E -- '-> +javax\.accessibility'; then
  echo "ERROR: compiled plugin directly references javax.accessibility." >&2
  exit 1
fi
echo "OSGi ACCESSIBILITY-LINKAGE CHECK PASSED"
echo

echo "== Review colors UI regression guards =="
grep -q "ADDED_BG" src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java
grep -q "REMOVED_BG" src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java
grep -q "MODIFIED_BG" src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java
grep -q "EXCLUDED_BG" src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java
grep -q "ChangeCheckboxRenderer" src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java
echo "REVIEW COLORS UI REGRESSION GUARDS PASSED"

echo
echo "== Workflow Step 2 navigation regression test =="
bash test/run-workflow-navigation-smoke.sh

echo "== Step 2 settings / per-input content / contextual CQ UI regression test =="
bash test/run-step2-ui-smoke.sh

echo "== NeOn-GPT CQ generation and post-conceptual reuse regression test =="
bash test/run-neon-gpt-smoke.sh
# Guard against re-introducing CQ-input injection into NeOn-GPT.
if grep -q 'request\.providedCqs' src/main/java/com/example/protege/copilot/analysis/NeonGptGenerator.java; then
  echo "ERROR: user CQ inputs were reintroduced into NeOn-GPT." >&2
  exit 1
fi
grep -q 'generatedCompetencyQuestions()' src/main/java/com/example/protege/copilot/analysis/NeonGptGenerator.java
grep -q 'resultTabs.insertTab(CQS_TITLE' src/main/java/com/example/protege/copilot/ui/CopilotWorkspace.java
echo "NEON-GPT CQ GENERATION/UI GUARDS PASSED"

echo "== Provider cutoff / Turtle diagnostic / complete repair input regression test =="
bash test/run-neon-reliability-smoke.sh

echo "== NeOn-GPT durable stage trace / repair archive regression test =="
bash test/run-neon-archive-smoke.sh
bash test/run-neon-integrity-smoke.sh

echo "== Controlled subclass deletion planner/validation smoke test =="
bash test/run-controlled-removal-smoke.sh

echo "== Review colors headless UI smoke test =="
bash test/run-review-color-smoke.sh

echo
echo "== Ontogenia integration guards =="
grep -q "ontogeniaRunner.start()" src/main/java/com/example/protege/copilot/ui/AnalysisPanel.java
grep -q "OntologyGenerator.parseOffline" src/main/java/com/example/protege/copilot/analysis/OntogeniaRun.java
bash test/run-ontogenia-smoke.sh

echo
echo "== Since 0.9.28: OOPS! client (offline: reader, the copy that is sent, Skip, time limit) =="
bash test/run-oops-client-smoke.sh
echo "== Since 0.9.28: one-call repair of critical OOPS! pitfalls (fake model) =="
bash test/run-oops-repair-smoke.sh
echo "== Since 0.9.28: plain causes, Keep as link / value, causes in repair requests =="
bash test/run-draft-problem-smoke.sh

echo "== Review screen: Apply on screen, the Checks tab, Explanation context, step 4 without a draft =="
bash test/run-review-explain-smoke.sh
echo
echo "== v0.9.5 NeOn-GPT run experience (board, plan, checkpoint, report, readiness) =="
bash test/run-neon-run-ux-smoke.sh
echo
echo "== v0.9.7 RIGOR-Lite core: direct mapping identical to RIGOR, validator, DDL, retrieval =="
bash test/run-rigor-lite-core-smoke.sh

echo "BUILD VERIFIED: $JAR"
echo "This JAR was compiled against: $PROTEGE_APP"
