#!/usr/bin/env bash
# Scenario C: make the gateway treat inventory as unavailable.
# Usage: scripts/simulate-dependency-failure.sh [true|false]
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
ENABLED="${1:-true}"

echo "Setting gateway dependency failure to ${ENABLED} ..."
response=$(curl -fsS -X POST "${GATEWAY_URL}/simulate/dependency-failure?enabled=${ENABLED}")
echo "Simulation state: ${response}"
cat <<EOF

Expected observations:
  - Checkout returns 503 with error_type InventoryUnavailableException
  - app_dependency_calls_total{service="gateway",dependency="inventory",outcome="error"} rises
  - Failed CLIENT span inventory.reserve and error logs with trace_id are visible in Tempo/Loki
  - Generate traffic with: scripts/generate-traffic.sh 20
  - Recover with: scripts/simulate-dependency-failure.sh false
EOF
