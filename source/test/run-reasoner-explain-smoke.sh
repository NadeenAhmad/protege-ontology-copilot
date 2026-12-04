#!/usr/bin/env bash
# v0.9.5: reasoner explanations against real OWLAPI and the HermiT plugin shipped with
# Protégé. Headless; no model is called. Needs ./build.sh's target/classes.
set -euo pipefail
cd "$(dirname "$0")/.."

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
B="$PROTEGE_APP/Contents/bundles"
HERMIT=""
for dir in "$PROTEGE_APP/Contents/plugins" "$PROTEGE_APP/Contents/Java/plugins"; do
  for jar in "$dir"/org.semanticweb.hermit*.jar; do
    [[ -f "$jar" ]] && HERMIT="$jar" && break 2
  done
done
if [[ -z "$HERMIT" ]]; then
  echo "SKIPPED: HermiT plugin not found in $PROTEGE_APP; reasoner explanations not exercised."
  exit 0
fi

CP="target/classes:$B/*"
NESTED=target/test-lib
if [[ ! -d "$NESTED/lib" ]]; then
  mkdir -p "$NESTED"
  (cd "$NESTED" && unzip -qo "$B/owlapi-osgidistribution.jar" 'lib/*.jar' 2>/dev/null || true)
fi
for nested in "$NESTED"/lib/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done
# HermiT keeps its own dependencies (dk.brics.automaton, …) as jars inside its bundle.
HLIB=target/test-lib-hermit
if [[ ! -d "$HLIB" ]]; then
  mkdir -p "$HLIB"
  (cd "$HLIB" && unzip -qo "$HERMIT" '*.jar' 2>/dev/null || true)
fi
CP="$CP:$HERMIT"
for nested in "$HLIB"/*.jar; do
  [[ -e "$nested" ]] && CP="$CP:$nested"
done

OUT=target/reasoner-explain-smoke
mkdir -p "$OUT"
javac --release 11 -nowarn -encoding UTF-8 -cp "$CP" -d "$OUT" test/ReasonerExplainerSmoke.java
java -Djava.awt.headless=true -cp "$OUT:$CP" ReasonerExplainerSmoke \
  2> >(grep -v -E 'SLF4J|StatusLogger|DEBUG|INFO' >&2) | grep -v -E ' (DEBUG|INFO) '
