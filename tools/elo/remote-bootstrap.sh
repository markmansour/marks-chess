#!/bin/bash
# Prepare a fresh Ubuntu 24.04 arm64 instance for tournaments. Run as root (aws.sh does this).
# Installs cutechess-cli, Amazon Corretto 27 and Stockfish 19.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

apt-get update -q
apt-get install -y -q rsync curl ca-certificates

# cutechess-cli: Ubuntu package if available, otherwise build from source.
if ! command -v cutechess-cli >/dev/null; then
  if ! apt-get install -y -q cutechess-cli 2>/dev/null && ! apt-get install -y -q cutechess 2>/dev/null; then
    # cutechess 1.3.1 uses Qt 6 only when every component it asks for is present (incl. Svg, Core5Compat).
    apt-get install -y -q git cmake g++ make qt6-base-dev qt6-svg-dev qt6-5compat-dev libgl-dev
    git clone -q --depth 1 --branch v1.3.1 https://github.com/cutechess/cutechess.git /tmp/cutechess
    cmake -S /tmp/cutechess -B /tmp/cutechess/build -DCMAKE_BUILD_TYPE=Release -DWITH_TESTS=OFF > /dev/null
    make -C /tmp/cutechess/build -j"$(nproc)" cli > /dev/null   # target "cli" builds cutechess-cli
    install /tmp/cutechess/build/cutechess-cli /usr/local/bin/
  fi
fi

# Amazon Corretto 27 (matches CI). Install it unless the java on PATH already is Corretto 27: an
# image with another JDK would otherwise silently change the runtime under test.
if ! java -version 2>&1 | grep -q 'Corretto-27'; then
  mkdir -p /opt/java
  curl -fsSL https://corretto.aws/downloads/latest/amazon-corretto-27-aarch64-linux-jdk.tar.gz | tar xz -C /opt/java
  ln -sf /opt/java/amazon-corretto-27*/bin/java /usr/local/bin/java
fi

# Stockfish 19, official arm64 build.
if ! command -v stockfish >/dev/null; then
  mkdir -p /tmp/sf
  curl -fsSL https://github.com/official-stockfish/Stockfish/releases/download/sf_19/stockfish-linux-arm64-universal.tar.gz | tar xz -C /tmp/sf
  install "$(find /tmp/sf -type f -name 'stockfish*' -perm -u+x | head -1)" /usr/local/bin/stockfish
fi

echo "cutechess: $(cutechess-cli --version 2>&1 | head -1)"
echo "java:      $(java -version 2>&1 | head -1)"
echo "stockfish: $(stockfish quit | head -1)"
