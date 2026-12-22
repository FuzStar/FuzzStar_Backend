#!/usr/bin/env bash
# Local/CI stability gate: run the full unit test suite 20 consecutive times.
set -euo pipefail
cd "$(dirname "$0")/.."
ROUNDS="${ROUNDS:-20}"
MVN_BIN="${MVN_BIN:-mvn}"
for i in $(seq 1 "$ROUNDS"); do
  echo "=== retest ${i}/${ROUNDS} ==="
  "$MVN_BIN" -B -q test
done
echo "All ${ROUNDS} test rounds passed."
