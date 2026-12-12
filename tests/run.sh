#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
src=app/src/main/java/com/flatscan/mobile
javac -d "$work" "$src/Geometry.java" "$src/CurveModel.java" "$src/RasterPdf.java" tests/CoreTest.java
java -Djava.awt.headless=true -cp "$work" CoreTest "${1:-$work/test.pdf}"
