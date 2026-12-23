#!/usr/bin/env bash
# Check HTTP reachability of every user-facing component and API health endpoint.
set -euo pipefail

GATEWAY_PORT="${GATEWAY_PORT:-8080}"
INVENTORY_PORT="${INVENTORY_PORT:-8081}"
INCIDENT_API_PORT="${INCIDENT_API_PORT:-8082}"
UI_PORT="${UI_PORT:-8088}"
GRAFANA_PORT="${GRAFANA_PORT:-3000}"
PROMETHEUS_PORT="${PROMETHEUS_PORT:-9090}"
ALERTMANAGER_PORT="${ALERTMANAGER_PORT:-9093}"
LOKI_PORT="${LOKI_PORT:-3100}"
TEMPO_PORT="${TEMPO_PORT:-3200}"

checks=(
  "gateway|http://localhost:${GATEWAY_PORT}/actuator/health"
  "inventory|http://localhost:${INVENTORY_PORT}/actuator/health"
  "incident-api|http://localhost:${INCIDENT_API_PORT}/actuator/health"
  "ui|http://localhost:${UI_PORT}/healthz"
  "grafana|http://localhost:${GRAFANA_PORT}/api/health"
  "prometheus|http://localhost:${PROMETHEUS_PORT}/-/healthy"
  "alertmanager|http://localhost:${ALERTMANAGER_PORT}/-/healthy"
  "loki|http://localhost:${LOKI_PORT}/ready"
  "tempo|http://localhost:${TEMPO_PORT}/ready"
)

failed=0
for check in "${checks[@]}"; do
  name="${check%%|*}"
  url="${check#*|}"
  if body=$(curl -fsS --max-time 20 --retry 12 --retry-delay 2 "${url}" 2>/dev/null); then
    echo "OK   ${name} (${url})"
  else
    echo "FAIL ${name} (${url})"
    failed=1
  fi
done

if [[ "${failed}" -ne 0 ]]; then
  echo "Some components are not ready. Inspect with: docker compose ps && docker compose logs <service>"
  exit 1
fi
echo "All components are healthy."
