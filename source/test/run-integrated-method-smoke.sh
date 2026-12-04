#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="target/integrated-method-smoke"
mkdir -p "$OUT"
javac --release 11 -encoding UTF-8 -sourcepath src/main/java -d "$OUT" test/IntegratedMethodSmoke.java
java -cp "$OUT" IntegratedMethodSmoke
