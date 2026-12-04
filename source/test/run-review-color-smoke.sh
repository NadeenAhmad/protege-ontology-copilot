#!/usr/bin/env bash
# Headless UI test. Intentionally does not create an OWL ontology manager or
# depend on Protégé/Felix; previous standalone OWLAPI manager tests triggered
# Caffeine dependency errors outside the Protégé runtime.
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/stubs/org/semanticweb/owlapi/model" "$TMP/classes"
M="$TMP/stubs/org/semanticweb/owlapi/model"
cat > "$M/OWLOntology.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public interface OWLOntology {
    default java.util.Set<OWLOntology> getImportsClosure() { return java.util.Collections.singleton(this); }
    default java.util.Set<OWLEntity> getSignature() { return java.util.Collections.emptySet(); }
}
JAVA
cat > "$M/OWLOntologyChange.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public class OWLOntologyChange {
    public boolean isAxiomChange() { return false; }
    public OWLAxiom getAxiom() { throw new UnsupportedOperationException(); }
}
JAVA
cat > "$M/AddAxiom.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public class AddAxiom extends OWLOntologyChange {}
JAVA
cat > "$M/OWLAxiom.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public interface OWLAxiom { java.util.Set<OWLEntity> getSignature(); }
JAVA
cat > "$M/OWLDeclarationAxiom.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public interface OWLDeclarationAxiom extends OWLAxiom { OWLEntity getEntity(); }
JAVA
cat > "$M/OWLEntity.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public interface OWLEntity { IRI getIRI(); boolean isBuiltIn(); }
JAVA
cat > "$M/IRI.java" <<'JAVA'
package org.semanticweb.owlapi.model;
public final class IRI {}
JAVA
javac --release 11 -d "$TMP/classes" \
  "$M"/*.java \
  src/main/java/com/example/protege/copilot/model/ProposedChange.java \
  src/main/java/com/example/protege/copilot/model/ChangeProposal.java \
  src/main/java/com/example/protege/copilot/analysis/SelectionDependencies.java \
  src/main/java/com/example/protege/copilot/ui/UiUtils.java \
  src/main/java/com/example/protege/copilot/ui/ChangePreviewPanel.java \
  src/main/java/com/example/protege/copilot/ui/Working.java \
  src/main/java/com/example/protege/copilot/ui/CopilotMark.java \
  test/ReviewColorSmokeTest.java
java -Djava.awt.headless=true -cp "$TMP/classes" \
  com.example.protege.copilot.ui.ReviewColorSmokeTest

# Ensure Change Preview itself does not link to javax.accessibility. Protégé
# 5.6.7's OSGi class loader did not expose that package to the v0.8.2 bundle.
if jdeps --ignore-missing-deps -verbose:package \
  "$TMP/classes/com/example/protege/copilot/ui/ChangePreviewPanel.class" 2>/dev/null \
  | grep -E -- '-> +javax\.accessibility'; then
  echo "ERROR: ChangePreviewPanel directly links to javax.accessibility" >&2
  exit 1
fi
echo "REVIEW UI OSGi LINKAGE GUARD PASSED"
