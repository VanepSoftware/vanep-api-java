#!/usr/bin/env bash
# PR 2 QA (constitution rule 55): the contract PDF renders from the built jar inside a clean
# JDK container with every system font removed, so the bundled Noto Sans is the only font.
# Usage: render-check.sh <path to the built Spring Boot jar>
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
OUT="$(mktemp -d)"

docker run --rm -v "$JAR:/app/app.jar:ro" -v "$SCRIPT_DIR/RenderCheck.java:/app/RenderCheck.java:ro" \
  -v "$OUT:/out" eclipse-temurin:25-jdk-jammy bash -euo pipefail -c '
    rm -rf /usr/share/fonts /usr/local/share/fonts /etc/fonts
    echo "system_fonts=$(find / -path /proc -prune -o \( -name "*.ttf" -o -name "*.otf" \) -print 2>/dev/null | wc -l)"
    mkdir /tmp/app && cd /tmp/app && jar xf /app/app.jar
    java -cp "BOOT-INF/classes:BOOT-INF/lib/*" /app/RenderCheck.java /out/contract.pdf' | tee "$OUT/result.txt"

fail() { echo "FAIL | $1" >&2; exit 1; }
grep -q '^system_fonts=0$' "$OUT/result.txt" || fail "the container still has system fonts"
grep -q '^accents=true$' "$OUT/result.txt" || fail "the accents were lost"
grep -qE '^fonts=([A-Z]{6}\+NotoSans-(Regular|Bold) ?)+$' "$OUT/result.txt" || fail "a font other than Noto Sans was used"
(( $(sed -n 's/^pages=//p' "$OUT/result.txt") >= 3 )) || fail "fewer than three pages"
echo "PDF written to $OUT/contract.pdf"
