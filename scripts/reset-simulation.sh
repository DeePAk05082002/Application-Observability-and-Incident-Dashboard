#!/usr/bin/env bash
# Clear all gateway failure-simulation settings (Scenario E recovery step).
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
response=$(curl -fsS -X POST "${GATEWAY_URL}/simulate/reset")
echo "Simulation reset: ${response}"
