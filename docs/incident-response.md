# Incident Response Runbook & Demo Scenarios

This document is the operator runbook for local demos and the end-to-end walkthrough.
All commands assume the repository root and a running stack (`make up`).

---

## 1. Health State Definition

`GET /api/services` computes health explicitly (no opaque colored dots):

| State | Condition |
|-------|-----------|
| `UNAVAILABLE` | Prometheus `up == 0` for the service or a firing `ServiceDown` alert |
| `DEGRADED` | Any firing alert for the service, OR 5xx error ratio > 5%, OR p95 latency > 1s |
| `HEALTHY` | Otherwise |

`errorRate`, `p95LatencySeconds`, `available`, `lastTelemetryAt`, `activeAlerts` and
`openIncidents` are returned alongside the state so the UI can show why.

---

## 2. Alert Rules and Runbooks

Rules are in `observability/prometheus/alerts.yml`. View live rules/alerts at
http://localhost:9090/alerts and Alertmanager at http://localhost:9093.

### HighErrorRate
- **Condition:** 5xx ratio over 2m > 5%, for 2m. **Severity:** critical.
- **What happens:** Alertmanager webhook creates a CRITICAL incident if the service has
  no open incident, otherwise links/appends to the existing incident.
- **Investigate:** Grafana *5xx Error Ratio* panel -> `app_http_requests_total{status_code=~"5.."}`;
  Loki `{service="<svc>"} | json | level="ERROR"`; group errors via `scripts/ingest-sample-errors.sh`
  or `POST /api/errors/ingest`.
- **Recover:** clear fault (`scripts/simulate-errors.sh 0` or fix dependency); confirm 5xx
  ratio normal; Alertmanager sends a resolved notification (closes alert, appends event,
  does not auto-resolve the incident); acknowledge/mitigate/resolve in the UI with a
  resolution summary.

### HighLatencyP95
- **Condition:** p95 request duration > 1s over 5m, for 5m. **Severity:** warning.
- **Investigate:** Grafana *Latency Percentiles* panel; Tempo traces filtered by service
  (slow spans > 1s); Loki request completion logs include status/trace IDs.
- **Recover:** remove injected latency (`scripts/simulate-latency.sh 0`) or resolve the
  downstream bottleneck; watch p95 return below threshold.

### ServiceDown
- **Condition:** `up{job=~"gateway|inventory"} == 0` for 1m. **Severity:** critical.
- **Inhibits:** `HighErrorRate`, `HighLatencyP95`, `NoTelemetry` for the same service.
- **Investigate:** `docker compose ps`, `docker compose logs <service>`, check port/health
  (`/actuator/health`, `/healthz`), recent deploys/config.
- **Recover:** restart the service (`docker compose restart gateway` or `inventory`); verify
  Prometheus target is `UP`; check logs/traces resume.

### NoTelemetry
- **Condition:** no increase in `app_http_requests_total` for 5m. **Severity:** warning.
- **Note:** this also fires during long idle periods without traffic; that is expected in a
  local demo. Generate traffic (`make traffic`) or acknowledge the warning alert.
- **Investigate:** is the service up? Are Prometheus scrape targets healthy? Is traffic
  reaching the gateway? Check `up`, scrape errors on `/targets`, and service logs.

### HighMemory
- **Condition:** container memory usage > 80% of configured limit (512MiB) for 10m.
  **Severity:** warning.
- **Investigate:** Grafana *Container Memory Usage* panel; compare usage vs limit; inspect
  JVM heap/GC logs or recent traffic growth; remember this is the container limit from
  Compose `mem_limit`.
- **Recover:** reduce traffic/leaks or adjust `mem_limit` deliberately; watch memory fall.

---

## 3. Alertmanager -> Incident API Contract

- Endpoint: `POST http://incident-api:8082/api/webhooks/alertmanager`
- Auth: shared token via `Authorization: Bearer <WEBHOOK_TOKEN>` (configured in
  `observability/alertmanager/alertmanager.yml`) or `X-Webhook-Token`.
- Dedup key: `(fingerprint, starts_at)` — repeated deliveries return `200` and increment
  `duplicates` without creating new rows/incidents.
- CRITICAL firing alerts auto-create one incident per service when no open incident exists;
  non-critical firing alerts are stored and attached to an existing open incident if one
  exists.
- Resolved notifications set `ends_at`/status resolved and append a timeline event; they do
  **not** auto-resolve incidents. Resolution requires a human and a resolution summary.
- Result envelope: `{"processed":N,"newAlerts":N,"duplicates":N,"newIncidents":N,"resolvedEvents":N}`.
- Note: if you change `WEBHOOK_TOKEN` in `.env`, update the credentials in
  `observability/alertmanager/alertmanager.yml` (or set incident-api `WEBHOOK_TOKEN` to an
  empty string to disable token checking locally).

---

## 4. Scenarios A–E

### Scenario A: Elevated Error Rate
```bash
make traffic                        # establish baseline traffic
./scripts/simulate-errors.sh 1      # 100% of gateway /api/** return 503
./scripts/generate-traffic.sh 60    # keep requests flowing
./scripts/ingest-sample-errors.sh   # populate grouped errors + trace references
```
Expected proof:
- Metrics: `app_http_requests_total{service="gateway",status_code="503"}` and `app_errors_total{service="gateway"}` increase.
- Grafana: 5xx Error Ratio panel rises; after ~2m `HighErrorRate` fires.
- Alertmanager -> incident-api: alert row (CRITICAL, firing) and auto-created incident for `gateway`.
- UI: Services card shows `DEGRADED`; Incidents list shows the open incident; Errors page shows `SimulatedFailure` / `InventoryUnavailableException` groups normalized across order IDs.
- Evidence to capture: Grafana dashboard, Alertmanager alert, UI incident detail/timeline, error group detail.
```bash
./scripts/simulate-errors.sh 0     # recover; Alertmanager sends resolved notification
./scripts/generate-traffic.sh 20
```
Then open the incident in the UI: acknowledge -> investigate -> add note -> mitigate -> resolve with summary.

### Scenario B: High Latency
```bash
./scripts/simulate-latency.sh 1500
./scripts/generate-traffic.sh 60
```
- Watch p95/p99 in Grafana and slow spans in Tempo.
- `HighLatencyP95` fires after ~5m above 1s (warning, stored in alerts; no critical auto-incident).
- Recover with `./scripts/simulate-latency.sh 0`.

### Scenario C: Downstream Dependency Failure
```bash
./scripts/simulate-dependency-failure.sh true
./scripts/generate-traffic.sh 20
```
- Gateway checkout returns 503; `app_dependency_calls_total{service="gateway",dependency="inventory",outcome="error"}` increases.
- Tempo shows failed `inventory.reserve` CLIENT span (and no downstream server span for that trace
  because the gateway short-circuits before calling inventory in this simulation).
- Loki shows `InventoryUnavailableException` error logs with `trace_id`.
- Recover with `./scripts/simulate-dependency-failure.sh false`.

### Scenario D: Service Unavailable
```bash
docker compose stop gateway
```
- After ~1m `up{job="gateway"} == 0` -> `ServiceDown` critical fires -> incident created.
- React UI service card shows `UNAVAILABLE` (`available=false`).
- `ServiceDown` inhibits derived alerts for gateway.
```bash
docker compose start gateway
```
- Target returns UP; resolved alert webhook closes the alert and adds an event.
- Resolve the incident via UI/API with resolution summary.

### Scenario E: Recovery and Resolution
1. Run Scenario A, then `./scripts/simulate-errors.sh 0` (or `make reset-simulation`).
2. Keep traffic flowing and confirm error ratio returns to normal and resolved alert event appears in the incident timeline.
3. Drive the incident through the UI or API:
```bash
INCIDENT_ID=<id>
curl -s -X PATCH "http://localhost:8082/api/incidents/$INCIDENT_ID" \
  -H 'Content-Type: application/json' \
  -d '{"status":"acknowledged","actor":"on-call"}'
curl -s -X PATCH "http://localhost:8082/api/incidents/$INCIDENT_ID" \
  -H 'Content-Type: application/json' \
  -d '{"status":"investigating","actor":"on-call"}'
curl -s -X POST "http://localhost:8082/api/incidents/$INCIDENT_ID/notes" \
  -H 'Content-Type: application/json' \
  -d '{"message":"Error injection disabled and 5xx ratio back to baseline.","actor":"on-call"}'
curl -s -X PATCH "http://localhost:8082/api/incidents/$INCIDENT_ID" \
  -H 'Content-Type: application/json' \
  -d '{"status":"resolved","resolutionSummary":"Injection disabled; service recovered.","actor":"on-call"}'
```
4. Verify `resolvedAt`, `resolutionSummary`, and full append-only timeline survive service/container restarts (PostgreSQL volume).

---

## 5. Manual Incident Lifecycle (API)

```bash
# List services
curl -s http://localhost:8082/api/services | jq

# Create manual incident
curl -s -X POST http://localhost:8082/api/incidents \
  -H 'Content-Type: application/json' \
  -d '{"title":"Manual investigation","severity":"WARNING","serviceId":"11111111-1111-1111-1111-111111111111","description":"Checkout anomalies"}'

# Timeline
curl -s http://localhost:8082/api/incidents/<id>/timeline | jq

# Illegal transition example (returns 409)
curl -s -X PATCH http://localhost:8082/api/incidents/<id> \
  -H 'Content-Type: application/json' -d '{"status":"resolved"}'
```
