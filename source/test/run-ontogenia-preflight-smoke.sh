#!/usr/bin/env bash
# Preparation/prompt parity against real OntogeniaGenerator, with mocked
# OWLAPI types only. NOT an ontology parse or full runner verification.
set -euo pipefail
cd "$(dirname "$0")/.."
if ! python3 -I -c 'import pandas' 2>/dev/null; then
  echo 'SKIP: Ontogenia preflight requires pandas.' >&2
  exit 2
fi
REF="target/ontogenia-preflight-reference"
WORK="target/ontogenia-preflight"
mkdir -p "$REF" "$WORK"
python3 -I test/ontogenia_reference.py test/fixtures "$REF"
python3 test/create_ontogenia_preflight_test.py "$WORK"
mkdir -p "$WORK/classes"
find "$WORK/src" -name '*.java' -print0 | xargs -0 javac --release 11 -encoding UTF-8 -d "$WORK/classes"
java -cp "$WORK/classes" com.example.protege.copilot.analysis.OntogeniaPreparationSmoke test/fixtures "$REF"
