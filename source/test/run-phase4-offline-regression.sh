#!/usr/bin/env bash
# Phase 4 reproducible offline checks; no Protégé, model provider or network.
# DOES NOT replace the exact-runtime build and full Ontogenia ontology tests.
set -euo pipefail
cd "$(dirname "$0")/.."

printf '\n== All Java source syntax (not type-checking) ==\n'
mkdir -p target/syntax-audit
javac --release 11 -d target/syntax-audit test/JavaSyntaxAudit.java
java -cp target/syntax-audit JavaSyntaxAudit src/main/java
java -cp target/syntax-audit JavaSyntaxAudit test

printf '\n== Shell script syntax ==\n'
while IFS= read -r -d '' script; do bash -n "$script"; done \
  < <(find . -path './target' -prune -o -name '*.sh' -print0)
echo 'SHELL SCRIPT SYNTAX: PASS'

for script in \
  test/run-integrated-method-smoke.sh \
  test/run-ollama-context-policy-smoke.sh \
  test/run-neon-gpt-smoke.sh \
  test/run-neon-reliability-smoke.sh \
  test/run-neon-output-recovery-smoke.sh \
  test/run-neon-archive-smoke.sh \
  test/run-neon-integrity-smoke.sh \
  test/run-workflow-navigation-smoke.sh \
  test/run-step2-ui-smoke.sh \
  test/run-controlled-removal-smoke.sh \
  test/run-review-color-smoke.sh \
  test/run-ontogenia-preflight-smoke.sh; do
  printf '\n== %s ==\n' "$script"
  bash "$script"
done

printf '\n== Phase 4 OOPS!/CQ/expert decision checks ==\n'
bash test/run-phase4-oops-cq-smoke.sh

printf '\n== Phase 3 detached reasoner / freshness contracts ==\n'
bash test/run-phase3-reasoner-smoke.sh

printf '\n== Safe installer tests (isolated fake Protégé) ==\n'
python3 test/test_safe_installer.py

echo 'PHASE 4 OFFLINE REGRESSION SUITE PASSED (not full Protégé verification)'
