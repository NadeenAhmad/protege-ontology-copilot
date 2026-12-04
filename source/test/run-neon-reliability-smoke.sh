#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="target/neon-reliability-smoke"
mkdir -p "$OUT"
# No Protégé installation, network, provider, API key or OWLAPI required.
javac --release 11 -encoding UTF-8 -sourcepath src/main/java \
  -d "$OUT" test/ProviderCompletionSmoke.java
java -cp "$OUT" com.example.protege.copilot.llm.ProviderCompletionSmoke
javac --release 11 -encoding UTF-8 -sourcepath src/main/java \
  -d "$OUT" test/ClaudeGeminiProviderSmoke.java
java -cp "$OUT" com.example.protege.copilot.llm.ClaudeGeminiProviderSmoke
javac --release 11 -encoding UTF-8 -sourcepath src/main/java \
  -d "$OUT" test/TurtleDiagnosticSmoke.java
java -cp "$OUT" TurtleDiagnosticSmoke
if grep -q '"Declare @prefix : <".*">; and standard' \
  src/main/java/com/example/protege/copilot/analysis/NeonGptGenerator.java; then
  echo 'ERROR: invalid semicolon in Turtle prefix prompt' >&2
  exit 1
fi
grep -q 'ending in a PERIOD' \
  src/main/java/com/example/protege/copilot/analysis/NeonGptGenerator.java
if grep -q 'clip(parserError, 2000)' src/main/java/com/example/protege/copilot/analysis/OntologyGenerator.java; then
  echo 'ERROR: repair prompt still truncates the parser report blindly' >&2
  exit 1
fi
if grep -q 'clip(brokenTurtle, 14000)' src/main/java/com/example/protege/copilot/analysis/OntologyGenerator.java; then
  echo 'ERROR: repair prompt still truncates the raw Turtle silently' >&2
  exit 1
fi
echo 'NEON GENERATION / REPAIR PROMPT GUARDS PASSED'
