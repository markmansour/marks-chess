#!/bin/bash
# Prepare a fresh Amazon Linux 2023 arm64 instance for jvm-bench.py. Run as root; aws.sh jvm-bench pipes
# it over SSH before uploading anything, since the uploads need rsync.
# Installs rsync, python3, ps (procps-ng) and Amazon Corretto 27.
set -euo pipefail

dnf install -y -q rsync python3 procps-ng java-27-amazon-corretto-headless

# The benchmark must run on Corretto 27; stop if dnf left another JDK first on PATH.
if ! java -version 2>&1 | grep -q 'Corretto-27'; then
  echo "java on PATH is not Corretto 27:" >&2
  java -version >&2
  exit 1
fi

echo "java:   $(java -version 2>&1 | head -1)"
echo "python: $(python3 --version)"
