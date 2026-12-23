#!/usr/bin/env bash
# Generate normal checkout traffic through the gateway -> inventory call path.
# Usage: scripts/generate-traffic.sh [count]
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:${GATEWAY_PORT:-8080}}"
COUNT="${1:-30}"

echo "Generating ${COUNT} request rounds against ${GATEWAY_URL} ..."
success=0
failure=0
for i in $(seq 1 "${COUNT}"); do
  curl -s -o /dev/null "${GATEWAY_URL}/api/orders"
  curl -s -o /dev/null "${GATEWAY_URL}/api/orders/ord-1001"

  sku="sku-00$(( (i % 3) + 1 ))"
  status=$(curl -s -o /dev/null -w '%{http_code}' -X POST "${GATEWAY_URL}/api/checkout" \
    -H 'Content-Type: application/json' \
    -d "{\"sku\":\"${sku}\",\"quantity\":$(( (i % 2) + 1 ))}")
  if [[ "${status}" =~ ^2 ]]; then
    success=$((success + 1))
  else
    failure=$((failure + 1))
  fi
  sleep 0.15
done

echo "Checkout results: ${success} succeeded, ${failure} failed."
echo "View dashboards: http://localhost:${GRAFANA_PORT:-3000}/d/obs-overview"
