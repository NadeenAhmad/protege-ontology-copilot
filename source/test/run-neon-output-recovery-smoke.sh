#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="target/neon-output-recovery-smoke"
mkdir -p "$OUT"
javac --release 11 -encoding UTF-8 -sourcepath src/main/java \
  -d "$OUT" test/NeonOutputLimitRecoverySmoke.java
java -cp "$OUT" NeonOutputLimitRecoverySmoke
