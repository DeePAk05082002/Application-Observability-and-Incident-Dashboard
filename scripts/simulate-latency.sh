#!/usr/bin/env bash
# Scenario B: add fixed latency (milliseconds) to gateway /api/** requests.
# Usage: scripts/simulate-latency.sh [ms]   (use 0 to disable)
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
DELAY_MS="${1:-1500}"

echo "Setting gateway latency injection to ${DELAY_MS} ms ..."
response=$(curl -fsS -X POST "${GATEWAY_URL}/simulate/latency?ms=${DELAY_MS}")
echo "Simulation state: ${response}"
cat <<EOF

Expected observations:
  - p95/p99 latency rises in Prometheus (http_server_request_duration_seconds histogram)
  - Grafana: http://localhost:${GRAFANA_PORT:-3000}/d/obs-overview (Latency Percentiles panel)
  - After ~5m above 1s, HighLatencyP95 fires (warning).
  - Slow traces appear in Tempo with increased span duration.
  - Generate traffic with: scripts/generate-traffic.sh 20
  - Disable with: scripts/simulate-latency.sh 0
EOF
