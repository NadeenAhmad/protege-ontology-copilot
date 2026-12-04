#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target/neon-archive-smoke
javac --release 11 -encoding UTF-8 -d target/neon-archive-smoke \
  src/main/java/com/example/protege/copilot/analysis/GeneratedDraftStore.java \
  test/NeonRunArchiveSmoke.java
java -cp target/neon-archive-smoke NeonRunArchiveSmoke
