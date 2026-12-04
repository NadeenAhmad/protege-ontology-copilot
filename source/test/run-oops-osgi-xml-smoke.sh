#!/usr/bin/env bash
# Checks XML package wiring required by OOPS! under Protégé/OSGi.
# This is a bundle-manifest contract, not a substitute for a live OSGi load test.
set -euo pipefail
cd "$(dirname "$0")/.."

python3 - <<'PYTEST'
from pathlib import Path
s = Path('src/main/resources/META-INF/MANIFEST.MF').read_text()
imports = s.split('Import-Package:', 1)[1]
for name in ['javax.xml','javax.xml.parsers','org.w3c.dom','org.xml.sax','org.xml.sax.helpers']:
    assert any(part.strip() == name for part in imports.replace('\n', ' ').split(',')), 'Missing manifest XML import: ' + name
source = Path('src/main/java/com/example/protege/copilot/verification/OopsXmlParser.java').read_text()
assert 'org.w3c.dom.Node;' in source and 'javax.xml.parsers.DocumentBuilderFactory;' in source
assert 'disallow-doctype-decl' in source and 'ACCESS_EXTERNAL_DTD' in source
print('OOPS OSGi XML import/source guard passed (5 required packages)')
PYTEST

if [[ -f target/protege-ontology-copilot-neongpt-ontogenia-merged-0.9.1.jar ]]; then
  jarfile='target/protege-ontology-copilot-neongpt-ontogenia-merged-0.9.1.jar'
  jar tf "$jarfile" | grep -Fxq 'com/example/protege/copilot/verification/OopsXmlParser.class'
  unzip -p "$jarfile" META-INF/MANIFEST.MF | python3 -c '''import sys
s=sys.stdin.read().replace("\r\n ", "")
assert "Import-Package:" in s
for pkg in ("javax.xml", "javax.xml.parsers", "org.w3c.dom", "org.xml.sax", "org.xml.sax.helpers"):
    assert pkg in s, "Built JAR does not import "+pkg
print("Built plugin JAR OOPS XML imports verified")'''
fi
