#!/bin/bash
# Run every static-analysis check (Checkstyle, PMD, SpotBugs); any finding fails.
# Reports: target/checkstyle-result.xml, target/pmd.xml, target/spotbugsXml.xml
set -euo pipefail
cd "$(dirname "$0")/.."
exec mvn -B --no-transfer-progress verify -Plint -DskipTests -Djacoco.skip=true "$@"
