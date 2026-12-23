#!/usr/bin/env bash
# Ingest several representative errors into the incident API to demonstrate
# fingerprint normalization/grouping. Numbers, UUIDs and timestamps normalize
# to placeholders, so these collapse into error groups per service/operation/type.
set -euo pipefail

INCIDENT_API_URL="${INCIDENT_API_URL:-http://localhost:${INCIDENT_API_PORT:-8082}}"

ingest() {
  local service="$1" error_type="$2" operation="$3" message="$4" trace_id="$5"
  curl -fsS -X POST "${INCIDENT_API_URL}/api/errors/ingest" \
    -H 'Content-Type: application/json' \
    -d "{\"service\":\"${service}\",\"errorType\":\"${error_type}\",\"operation\":\"${operation}\",\"message\":\"${message}\",\"traceId\":\"${trace_id}\"}" >/dev/null
}

trace_base="4bf92f3577b34da6a3ce929d0e0e"
ingest gateway "InventoryUnavailableException" "/api/checkout" \
  "Checkout failed for order ord-1a2b3c4d-0001: inventory unavailable" "${trace_base}0001"
ingest gateway "InventoryUnavailableException" "/api/checkout" \
  "Checkout failed for order ord-1a2b3c4d-0002: inventory unavailable" "${trace_base}0002"
ingest gateway "SimulatedFailure" "/api/orders/{id}" \
  "Simulated failure injected for GET /api/orders/12345" "${trace_base}0003"
ingest gateway "SimulatedFailure" "/api/orders/{id}" \
  "Simulated failure injected for GET /api/orders/98765" "${trace_base}0004"
ingest inventory "IllegalStateException" "reserve" \
  "Simulated inventory failure for sku FAIL at 2026-01-01T10:15:30Z" "${trace_base}0005"

echo "Ingested sample errors into ${INCIDENT_API_URL}."
echo "Inspect grouped errors at http://localhost:${UI_PORT:-8088}/errors or ${INCIDENT_API_URL}/api/errors"
