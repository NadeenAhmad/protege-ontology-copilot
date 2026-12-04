#!/usr/bin/env bash
# Phase 2 syntax verifier: must run with Java 11+ and a Python installation with RDFLib.
set -euo pipefail
cd "$(dirname "$0")/.."
PYTHON_BIN="${COPILOT_PYTHON:-python3}"
if ! "$PYTHON_BIN" -I -c 'import rdflib' >/dev/null 2>&1; then
  echo "ERROR: RDFLib is missing in $PYTHON_BIN; install rdflib in your selected Python environment." >&2
  echo "Example: python3 -m pip install rdflib" >&2
  exit 2
fi
mkdir -p target/phase2-test-classes/verification
javac --release 11 -encoding UTF-8 -d target/phase2-test-classes \
  src/main/java/com/example/protege/copilot/verification/RdflibSyntaxValidator.java \
  src/main/java/com/example/protege/copilot/verification/RdflibInstaller.java \
  src/main/java/com/example/protege/copilot/verification/SyntaxErrorLocation.java \
  test/RdflibSyntaxSmoke.java
cp src/main/resources/verification/rdflib_validate.py target/phase2-test-classes/verification/rdflib_validate.py
java -cp target/phase2-test-classes RdflibSyntaxSmoke
COPILOT_PYTHON='/nonexistent/copilot/python' java -cp target/phase2-test-classes RdflibSyntaxSmoke unavailable
mkdir -p target/phase2-owl-doubles
javac --release 11 -d target/phase2-owl-doubles \
  $(find test/phase2-owl-stubs -name '*.java' -print) \
  src/main/java/com/example/protege/copilot/verification/VerificationFinding.java \
  src/main/java/com/example/protege/copilot/verification/DetachedOntologySnapshot.java \
  src/main/java/com/example/protege/copilot/verification/Owl2DlProfileVerifier.java \
  src/main/java/com/example/protege/copilot/verification/AxiomText.java \
  test/Phase2OwlContractSmoke.java
java -cp target/phase2-owl-doubles Phase2OwlContractSmoke
python3 - <<'PYCODE'
from pathlib import Path
p = Path('src/main/java/com/example/protege/copilot/verification')
assert (p/'DetachedOntologySnapshot.java').exists()
assert (p/'Owl2DlProfileVerifier.java').exists()
source = (p/'DetachedOntologySnapshot.java').read_text()
assert 'proposal.selectedOntologyChanges()' in source
assert 'getImportsClosure()' in source
assert 'OWLManager.createOWLOntologyManager().createOntology(union)' in source
assert 'getOntology()' in source
profile = (p/'Owl2DlProfileVerifier.java').read_text()
assert 'new OWL2DLProfile().checkOntology(snapshot)' in profile
assert 'false, true' in profile  # formally non-waivable findings
manifest = Path('src/main/resources/META-INF/MANIFEST.MF').read_text()
assert 'org.semanticweb.owlapi.profiles' in manifest
assert 'RIGOR.executable()' not in source + profile
print('OWL PROFILE/SNAPSHOT SOURCE STRUCTURAL GUARDS PASS — binary runtime not exercised here')
PYCODE
echo 'PHASE 2 RDFLIB + DETACHED/PROFILE CONTRACT REGRESSIONS PASS (OWLAPI runtime needs Protégé)'
