#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/neon-smoke
# Compile just the domain model + method adapter, with no Protégé dependencies.
# This smoke test must not start OWLAPI or contact an LLM/provider.
javac --release 11 -encoding UTF-8 \
 -sourcepath src/main/java \
 -d target/neon-smoke test/NeonGptStageSmoke.java
java -cp target/neon-smoke NeonGptStageSmoke
