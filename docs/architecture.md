# Architecture — Application Observability and Incident Dashboard

> Companion docs: `requirements.md` (baseline + accepted decisions), `hld.md`, `lld.md`,
> `implementation-plan.md`, `instrumentation.md`, `incident-response.md`, `troubleshooting.md`.

---

## 1. System Context

The platform is a locally reproducible observability stack built with Docker Compose.
It demonstrates the complete operational loop:

```text
Application traffic -> telemetry (logs/metrics/traces) -> dashboards
-> alert rules -> Alertmanager webhook -> incident API + Postgres
-> investigation (logs <-> traces <-> error groups) -> recovery -> resolution
```

```text
                       +---------------------------+
   Browser ----------->| React UI (nginx :8088)    |----> Incident API (:8082)
     |                 +---------------------------+             |
     |                                                           v
     +----------------> Grafana (:3000)                     PostgreSQL (:5432)
                          |  |  |
          +---------------+  |  +----------------+
          v                  v                   v
     Prometheus (:9090)   Loki (:3100)        Tempo (:3200)
          ^                  ^                   ^
          | scrape           | push (logs)       | OTLP traces
          |                  |                   |
     gateway (:8080)     Promtail            OTel Collector
     inventory (:8081)   (Docker stdout)     (:4317 gRPC / :4318 HTTP)
     incident-api (:8082)                         ^
          ^                                       | OTLP traces
          |                                       |
     scrape /actuator/prometheus          gateway -> inventory
     + OTel Collector docker_stats             (W3C traceparent)
          ^
          |
     Prometheus rules -> Alertmanager (:9093) -> POST /api/webhooks/alertmanager
```

---

## 2. Components and Responsibilities

| Component | Image / Artifact | Host port(s) | Responsibility |
|-----------|------------------|--------------|----------------|
| gateway | `app/Dockerfile` (`MODULE=gateway`) | 8080 | Public order/checkout API; calls inventory with W3C trace propagation; exposes `/simulate/*`; emits Prometheus metrics + JSON logs + OTLP traces |
| inventory | `app/Dockerfile` (`MODULE=inventory`) | 8081 | Downstream stock reservation service; simulated DB span `db.query`; emits metrics + logs + traces |
| incident-api | `incident-api/Dockerfile` | 8082 | Services, alerts (webhook dedup), error groups, incident state machine, notes, timeline, links; Flyway migrations on PostgreSQL |
| ui | `ui/Dockerfile` (node build + nginx) | 8088 | Service health overview, service detail, incident list/detail with timeline/notes/transitions, error groups, alerts; proxies `/api` to incident-api |
| postgres | `postgres:16-alpine` | 5432 | Durable store for services, alerts, incidents, timeline events, error groups, incident links |
| otel-collector | `otel/opentelemetry-collector-contrib:0.109.0` | 4317, 4318, 8889 | OTLP trace receiver -> batch/redact -> Tempo; `docker_stats` receiver -> Prometheus exporter on 8889 |
| promtail | `grafana/promtail:3.3.2` | — | Ships stdout JSON logs from the compose project's app containers (`gateway`, `inventory`, `incident-api`) to Loki with extracted labels and structured metadata |
| loki | `grafana/loki:3.3.2` | 3100 | Log storage; 7-day retention; labels `service`, `env`, `level`, plus structured metadata `trace_id`, `span_id`, `request_id`, `logger`, `error_type`, `operation` |
| tempo | `grafana/tempo:2.5.0` | 3200 | Trace storage; 72-hour retention; OTLP receiver from Collector |
| prometheus | `prom/prometheus:v2.54.1` | 9090 | Scrapes app `/actuator/prometheus`, incident-api, and collector container metrics; evaluates 5 alert rules; 15-day retention |
| alertmanager | `prom/alertmanager:v0.27.0` | 9093 | Groups/inhibits alerts and delivers firing/resolved webhooks to incident-api with Bearer token |
| grafana | `grafana/grafana:11.2.0` | 3000 | Provisioned Prometheus/Loki/Tempo datasources, trace↔log correlation, overview dashboard `obs-overview` |

Deviations from the original plan, recorded in `requirements.md` and `hld.md`:

- **Java 21 + Spring Boot 3.3.5** instead of Go/Node.js (accepted override).
- Metrics are **scraped directly** from each Java service's Actuator Prometheus endpoint
  (Micrometer registry). The Collector does not proxy application metrics.
- Traces use the **OpenTelemetry Java SDK** (manual spans + OTLP gRPC exporter) rather than
  the Java agent.
- Logs are emitted as structured JSON to stdout and shipped to Loki by **Promtail** via
  the Docker socket, rather than through an OTel `lokiexporter`.
- Container CPU/memory metrics are collected by the Collector's **`docker_stats` receiver**
  (Docker Engine API) and exposed via its Prometheus exporter, instead of cAdvisor. This
  works with both overlay2 and containerd image stores; the compose setup needs read-only
  access to `/var/run/docker.sock` for Promtail and the Collector (local demo only).

---

## 3. Telemetry Contracts

### Service identity
- `service.name`: `gateway`, `inventory`, `incident-api`
- `deployment.environment` / metric `env` label: `local` (from `APP_ENV`)
- Log MDC fields: `trace_id`, `span_id`, `request_id`, `service`, `env`

### Application metrics (Micrometer -> `/actuator/prometheus`)
| Metric | Type | Labels |
|--------|------|--------|
| `app_http_requests_total` | counter | `service`, `env`, `method`, `route`, `status_code` |
| `http_server_request_duration_seconds` | histogram | `service`, `env`, `method`, `route`, `status_code` |
| `app_http_active_requests` | gauge | `service`, `env` |
| `app_errors_total` | counter | `service`, `env`, `error_type`, `operation` |
| `app_dependency_calls_total` | counter | `service`, `env`, `dependency`, `outcome` |
| `app_dependency_duration_seconds` | histogram | `service`, `env`, `dependency` |

`route` is templated (e.g. `/api/orders/{id}`); numeric/UUID path segments are normalized
even when a filter short-circuits before handler mapping, preventing high-cardinality labels.

### Container metrics (Collector `docker_stats` -> Prometheus exporter :8889)
| Metric | Type | Labels | Used by |
|--------|------|--------|---------|
| `container_cpu_utilization_ratio` | gauge | `service`, `container_name`, ... | Grafana CPU panel |
| `container_memory_usage_total_bytes` | gauge | `service`, `container_name`, ... | Grafana memory panel, `HighMemory` |
| `container_memory_usage_limit_bytes` | gauge | `service`, `container_name`, ... | `HighMemory` |

The `service` label is populated from the `com.docker.compose.service` container label.
Only `gateway`, `inventory`, and `incident-api` images are included.

### Logs
JSON schema (Logback `LogstashEncoder`): `timestamp`, `level`, `service`, `env`, `logger`,
`thread`, `message`, `trace_id`, `span_id`, `request_id`, plus structured fields such as
`error_type`, `operation`. No request bodies, tokens or PII are logged.

### Traces
- `HTTP {method} {route}` SERVER spans created/continued by `TelemetryFilter`
  (extracts incoming W3C `traceparent`; generates otherwise).
- `inventory.reserve` CLIENT span in gateway; `traceparent` injected into the inventory call.
- `db.query` INTERNAL span in inventory.
- Collector attributes processor drops `authorization`, `cookie`, `x-webhook-token`, and
  `set-cookie` headers before exporting to Tempo.

---

## 4. Data Flow Details

### Traffic -> telemetry
1. Client calls `gateway` (`/api/orders`, `/api/checkout`).
2. `TelemetryFilter` creates server span, generates/propagates request ID, sets MDC.
3. `HttpMetricsFilter` records request count, latency histogram and active gauge.
4. For checkout, `InventoryClient` opens `inventory.reserve` CLIENT span, injects
   `traceparent`, and calls `inventory`; `inventory` creates its own SERVER span under the
   same trace ID and records a `db.query` span.
5. OTel BatchSpanProcessor exports spans to Collector -> Tempo.
6. Promtail tails Docker logs, parses JSON, extracts labels/metadata, pushes to Loki.
7. Prometheus scrapes application and Collector metrics every 5 seconds.
8. Grafana queries Prometheus/Loki/Tempo; Loki `trace_id` derived field links to Tempo.

### Alert -> incident
1. Prometheus evaluates `observability/prometheus/alerts.yml` every 5 seconds.
2. Firing/resolved alerts go to Alertmanager (grouped by `alertname, service`).
3. Alertmanager sends a webhook with `Authorization: Bearer <WEBHOOK_TOKEN>` (or incident-api
   also accepts `X-Webhook-Token`) to `POST /api/webhooks/alertmanager`.
4. `AlertWebhookService` upserts alert by `(fingerprint, starts_at)`, deduplicates repeated
   deliveries, auto-creates an incident for a CRITICAL firing alert when no open incident
   exists for that service, links alerts to open incidents, and appends timeline events.
   Resolved alerts close the alert row and append an event but never auto-resolve incidents.

### Incident workflow
- Lifecycle: `detected -> acknowledged -> investigating -> {mitigated, resolved}`;
  `mitigated -> resolved`; `resolved` is terminal. Illegal transitions -> HTTP 409.
- `resolved` requires `resolutionSummary` (else 422).
- Every transition and note is an append-only `incident_events` row.
- Telemetry references (`trace_id`, log query, error fingerprint) live in `incident_links`;
  raw logs/traces are never copied into PostgreSQL.

---

## 5. Port Map and Environment

Host ports are configurable in `.env` (see `.env.example`):
`8080` gateway, `8081` inventory, `8082` incident-api, `8088` UI, `3000` Grafana,
`9090` Prometheus, `9093` Alertmanager, `3100` Loki, `3200` Tempo, `5432` PostgreSQL,
`4317/4318/8889` OTel Collector (gRPC/HTTP/Prometheus exporter).

Key runtime environment variables:
- Apps: `APP_ENV`, `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_TRACING_ENABLED`, `INVENTORY_BASE_URL`
- Incident API: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `WEBHOOK_TOKEN`, `PROMETHEUS_URL`
- Grafana: `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD`
- Prometheus/Alertmanager/Loki/Tempo configs are bind-mounted read-only from
  `observability/`.

---

## 6. Reliability and Security Notes

- Telemetry export is asynchronous/batched; Collector or Tempo downtime does not fail the
  monitored app. Prometheus/Alertmanager/incident-api are decoupled via scrape/webhook retries.
- Postgres has a healthcheck; incident-api waits for it (`service_healthy`) before starting.
- Sample apps and incident-api expose health endpoints (`/healthz` or `/actuator/health`)
  used by Compose healthchecks.
- Local demo only: default credentials (`obs`/`obs`, Grafana `admin`/`admin`) and webhook
  token (`dev-webhook-token`) are committed in `.env.example`; no user auth on the UI/API.
  Docker socket mounts (Promtail, Collector) are privileged capabilities not suitable for
  untrusted hosts; change `WEBHOOK_TOKEN` in both `.env` and Alertmanager config if needed.
