# Application Observability and Incident Dashboard

A locally reproducible, portfolio-grade observability platform built with **Java 21 + Spring Boot**,
**OpenTelemetry**, **Prometheus**, **Grafana**, **Loki**, **Tempo**, **Alertmanager**,
**PostgreSQL**, and a lightweight **React** UI.

It proves the complete operational loop end to end:

```text
traffic -> telemetry (logs / metrics / traces) -> dashboards & rules
-> alerts -> incident creation -> investigation -> recovery -> resolution
```

> The original problem statement and accepted implementation decisions are in
> [`docs/requirements.md`](docs/requirements.md). Design details:
> [`docs/hld.md`](docs/hld.md), [`docs/lld.md`](docs/lld.md),
> [`docs/architecture.md`](docs/architecture.md), [`docs/implementation-plan.md`](docs/implementation-plan.md).
> Complete HTTP contracts for every service are in [`docs/api.md`](docs/api.md).

---

## Architecture at a glance

```text
Browser -> React UI (:8088) -> Incident API (:8082) -> PostgreSQL (:5432)
Browser -> Grafana (:3000) -> Prometheus (:9090), Loki (:3100), Tempo (:3200)

gateway (:8080) -> inventory (:8081)              [sample app, W3C trace propagation]
   |-> /actuator/prometheus  <-- scraped by Prometheus
   |-> OTLP gRPC :4317       --> OTel Collector --> Tempo
   |-> stdout JSON logs      --> Promtail       --> Loki
   |-> container stats       --> OTel Collector docker_stats --> Prometheus (:8889)

Prometheus rules -> Alertmanager (:9093) -> POST /api/webhooks/alertmanager -> Incident API
```

See [`docs/architecture.md`](docs/architecture.md) for the full component table, ports, and
telemetry contracts.

---

## Features

- **Sample services** `gateway` and `inventory` with realistic endpoints (`/api/orders`,
  `/api/checkout`, `/inventory/reserve`), cross-service W3C tracing, structured JSON logs,
  Prometheus metrics, and failure simulation (`/simulate/errors`, `/simulate/latency`,
  `/simulate/dependency-failure`, `/simulate/reset`).
- **Telemetry pipeline**: OTLP traces via Collector -> Tempo; JSON logs via Promtail -> Loki;
  metrics scraped from Actuator; container CPU/memory via Collector `docker_stats`.
- **Grafana** provisioned with Prometheus/Loki/Tempo datasources, trace↔log correlation,
  and dashboard `obs-overview` (service health/up, RED metrics, latency percentiles,
  dependency calls, container resources, logs, traces, active alerts).
- **Alerting**: 5 Prometheus rules (HighErrorRate, HighLatencyP95, ServiceDown, NoTelemetry,
  HighMemory), Alertmanager grouping/inhibition, webhook delivery with dedup and
  firing/resolved handling.
- **Incident API**: services + computed health states, alerts, error grouping with
  fingerprint normalization, incidents with a validated state machine, append-only
  timeline/audit events, notes, and telemetry links (trace IDs/log queries/fingerprints).
- **React UI**: service health overview/detail, incident list/detail with status transitions,
  assignment, notes and timeline, error group list/detail, alerts, and deep links into
  Grafana/Loki/Tempo.
- **Demo tooling**: traffic and failure-simulation scripts, sample error ingestion,
  health verifier, k6 load test, Makefile targets, runbooks and troubleshooting docs.

---

## Quick start

Prerequisites: **Docker** with Compose v2 (the builds run Maven/npm inside containers; local
Java is only needed for running tests outside Docker).

```bash
cp .env.example .env    # optional: make up creates it automatically
make up                 # build images and start the full stack
./scripts/verify-stack.sh
```

| URL | Component | Credentials |
|-----|-----------|-------------|
| http://localhost:8088 | **React UI** (service health, incidents, errors, alerts) | none (local demo) |
| http://localhost:3000 | Grafana — dashboard `Application Observability — Overview` | `admin` / `admin` |
| http://localhost:9090 | Prometheus (targets, rules, alerts, query UI) | — |
| http://localhost:9093 | Alertmanager | — |
| http://localhost:8080 | Gateway API (`/api/orders`, `/api/checkout`, `/simulate/*`) | — |
| http://localhost:8081 | Inventory API (`/inventory/stock/{sku}`, `/inventory/reserve`) | — |
| http://localhost:8082 | Incident API (`/api/services`, `/api/incidents`, ...) | — |
| http://localhost:3100 | Loki HTTP API | — |
| http://localhost:3200 | Tempo HTTP API | — |

Ports are configurable in `.env` (see `.env.example`). Secrets/defaults are local demo only.

Useful commands:

```bash
make help            # list targets
make ps              # container status
make logs            # follow logs
make test            # unit tests (Maven wrappers, requires Java 21 locally)
make traffic         # generate normal gateway -> inventory traffic
make down            # stop without deleting volumes
make reset           # stop and delete all data volumes
```

---

## Demo walkthrough (Scenario A + recovery)

```bash
make traffic                        # baseline traffic
./scripts/simulate-errors.sh 1      # 100% gateway /api/** -> HTTP 503
./scripts/generate-traffic.sh 60    # keep traffic flowing (for >2 min)
./scripts/ingest-sample-errors.sh   # populate grouped errors + trace references
```

1. Open **Grafana** -> `Application Observability — Overview`: 5xx error ratio rises,
   request rate continues, logs panel shows ERROR JSON logs (click `trace_id` -> Tempo trace).
2. After ~2 minutes, `HighErrorRate` fires (Prometheus `/alerts`, Alertmanager).
3. Alertmanager POSTs to the incident API; a CRITICAL firing alert auto-creates one open
   incident for `gateway`.
4. Open the **UI**: Services shows `gateway` DEGRADED (active alerts/open incidents), Incidents
   shows the new incident, Errors shows normalized `SimulatedFailure` and
   `InventoryUnavailableException` groups (multiple order IDs collapse into one group each).
5. Open the incident: follow trace/log links to Grafana, add an investigation note,
   acknowledge -> investigate -> mitigate -> resolve with a resolution summary. Timeline keeps
   every event as an audit trail.
6. Recover:
   ```bash
   ./scripts/simulate-errors.sh 0
   ./scripts/generate-traffic.sh 20
   ```
   Alertmanager sends a resolved notification; the alert row closes and a timeline event is
   appended (incidents are not auto-resolved).

Other scenarios (latency, dependency failure, service down, recovery) and alert runbooks are
in [`docs/incident-response.md`](docs/incident-response.md).

---

## Incident API quick reference

Base URL `http://localhost:8082/api` (proxied by the UI at `/api`). Errors use
`{"error":{"code":"...","message":"...","details":...}}`.

| Method | Endpoint | Purpose |
|--------|----------|---------|
| GET | `/services`, `/services/{id}` | health summaries / detail with alerts, incidents, error groups |
| GET | `/alerts?status=&severity=&serviceId=` | stored alerts |
| GET/POST | `/incidents`, `/incidents/{id}` | list/filter, manual create, detail |
| PATCH | `/incidents/{id}` | status transition / severity / assignment; resolve requires `resolutionSummary` |
| POST | `/incidents/{id}/notes` | append investigation note |
| GET | `/incidents/{id}/timeline` | chronological append-only events |
| GET | `/errors`, `/errors/{fingerprint}` | grouped errors / detail + trace & log query refs |
| POST | `/errors/ingest` | ingest an error for fingerprint grouping |
| POST | `/webhooks/alertmanager` | Alertmanager webhook (Bearer or `X-Webhook-Token`; dedup + auto-incident) |

Example:

```bash
curl -s http://localhost:8082/api/services
curl -s -X POST http://localhost:8082/api/incidents \
  -H 'Content-Type: application/json' \
  -d '{"title":"Manual investigation","severity":"WARNING","serviceId":"11111111-1111-1111-1111-111111111111"}'
```

See [`docs/api.md`](docs/api.md) for the complete reference covering every endpoint,
request/response schema, status code, examples, and webhook semantics across `gateway`,
`inventory`, and `incident-api`. See [`docs/lld.md`](docs/lld.md) for design rationale and
state-machine rules.

---

## Repository layout

```text
app/                     Java 21 multi-module sample app (common, gateway, inventory) + Dockerfile
incident-api/            Java 21 Spring Boot incident API + Flyway migrations + Dockerfile
ui/                      React + Vite + TypeScript UI (served by nginx) + Dockerfile
observability/
  otel-collector/config.yaml   OTLP -> Tempo traces; docker_stats -> Prometheus exporter
  prometheus/{prometheus.yml,alerts.yml}
  alertmanager/alertmanager.yml
  loki/loki-config.yaml
  tempo/tempo.yaml
  promtail/promtail-config.yaml
  grafana/{provisioning,dashboards/obs-overview.json}
scripts/                 traffic, simulation, error ingestion, stack verification
loadtest/k6.js           k6 load test with availability/latency thresholds
docs/                    requirements, HLD, LLD, API reference, implementation plan, architecture,
                         instrumentation, incident-response runbook, troubleshooting
docker-compose.yml       full local stack
Makefile                 build/test/up/down/traffic/simulation targets
.env.example             local defaults and port map
```

---

## Testing

```bash
# Local (Java 21 required):
make test            # app (common/gateway/inventory) + incident-api JUnit tests

# Live stack checks:
./scripts/verify-stack.sh
./scripts/generate-traffic.sh 10
curl -s 'http://localhost:9090/api/v1/targets'
curl -s -G http://localhost:3100/loki/api/v1/query_range --data-urlencode 'query={service="gateway"}' --data-urlencode 'limit=5'
curl -s 'http://localhost:3200/api/search?tags=service.name%3Dgateway&limit=5'
```

Optional k6 load test (if k6 is installed):
```bash
k6 run loadtest/k6.js
```

---

## Notes and limitations

- **Language override:** the baseline spec suggested Go or Node.js; this implementation uses
  Java 21 + Spring Boot 3.3.5 throughout (recorded in `docs/requirements.md`).
- **No authentication:** local demo only; API/UI are unauthenticated, Alertmanager->incident-api
  uses a shared token. Default credentials/tokens are documented and should not be reused
  beyond local use.
- **Log shipping:** stdout JSON logs are shipped by Promtail (via Docker socket) rather than
  an OTel log exporter; traces are shipped through the Collector.
- **Container metrics:** collected with the Collector `docker_stats` receiver instead of
  cAdvisor so it works with both overlay2 and containerd image stores; requires read-only
  Docker socket access.
- **Error ingestion:** error groups are populated via `POST /api/errors/ingest` (or the
  sample script); raw telemetry remains in Loki/Tempo and only references are stored in
  PostgreSQL.
- **NoTelemetry rule:** intentionally fires when a service has no HTTP traffic for 5 minutes,
  including idle demo periods (warning severity only).
- **Screenshots:** captured demo evidence is in [`dashboards/screenshots/`](dashboards/screenshots/README.md)
  (Grafana overview, Tempo trace, React UI services/incident/errors/alerts, Prometheus rules).
