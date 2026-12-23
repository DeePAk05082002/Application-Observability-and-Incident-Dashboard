#!/usr/bin/env bash
# Scenario A: inject HTTP 503 errors for /api/** on the gateway.
# Usage: scripts/simulate-errors.sh [rate]
#   rate <= 1 is a fraction (0.5 = 50%); rate > 1 is a percentage (50 = 50%).
#   Use 0 to disable error injection.
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
RATE="${1:-0.5}"

echo "Setting gateway error injection rate to ${RATE} ..."
response=$(curl -fsS -X POST "${GATEWAY_URL}/simulate/errors?rate=${RATE}")
echo "Simulation state: ${response}"
cat <<EOF

Expected observations:
  - Gateway 5xx counter rises: app_http_requests_total{service="gateway",status_code="503"}
  - Grafana: http://localhost:${GRAFANA_PORT:-3000}/d/obs-overview (5xx Error Ratio panel)
  - After ~2m of >5% errors, HighErrorRate fires and Alertmanager opens a CRITICAL incident.
  - Generate traffic with: scripts/generate-traffic.sh 40
  - Ingest grouped sample errors with: scripts/ingest-sample-errors.sh
  - Disable with: scripts/simulate-errors.sh 0
EOF
