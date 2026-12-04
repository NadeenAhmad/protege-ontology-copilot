#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="target/ollama-context-policy-smoke"
mkdir -p "$OUT"
javac --release 11 -encoding UTF-8 -sourcepath src/main/java -d "$OUT" test/OllamaContextPolicySmoke.java
java -cp "$OUT" OllamaContextPolicySmoke
