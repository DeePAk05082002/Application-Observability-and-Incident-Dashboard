# High-Level Design (HLD) — Application Observability and Incident Dashboard

> Companion docs: `implementation-plan.md` (roadmap), `lld.md` (detailed design).
> Status: Draft · Branch: `dev`

---

## 1. Purpose & Scope

This document describes the high-level architecture, component responsibilities, data
flows, and cross-cutting concerns of the observability platform. It answers *what* the
system is made of and *how* the parts fit together; `lld.md` answers *how* each part is
implemented.

**In scope:** telemetry collection (logs/metrics/traces), service health, metrics and
latency tracking, error grouping, alerting, incident lifecycle, correlation, failure
simulation, and local reproducible deployment.

**Out of scope (v1):** multi-tenant auth/RBAC, production HA, real paging integrations,
real production traffic, long-term cold storage.

---

## 2. Context

### Actors

| Actor | Interaction |
|-------|-------------|
| On-call engineer | Views health, alerts, incidents, investigates via UI + Grafana |
| Developer | Instruments services, runs failure scenarios, inspects traces/logs |
| Reviewer | Clones repo, runs `make up`, follows demo walkthrough |

### External/supporting systems (self-hosted in Compose)

OpenTelemetry Collector, Prometheus, Alertmanager, Loki, Tempo, Grafana, PostgreSQL,
cAdvisor, the sample application (`gateway`, `inventory`), the incident API, and the
React UI.

### System context diagram

```text
        +-----------+                          +-------------------+
        |  Browser  |-----> React UI --------->|  Incident API     |
        +-----------+       (8088)      |      |  (8082)           |
             |                          |      +---------+---------+
             |                          v                |
             |                     +---------+           v
             +----> Grafana <----->|  Grafana|     +-----------+
                    (3000)         | queries |     | PostgreSQL|
                       |           +---------+     +-----------+
        +--------------+--------------+--------------+
        v              v              v              ^
   Prometheus        Tempo           Loki             | webhook
     (9090)          (3200)          (3100)      Alertmanager
        ^              ^              ^            (9093)
        | scrape       | OTLP         | logs          ^
        |         +----+--------------+-----+          | rules
        +---------|  OpenTelemetry Collector |---------+
                  |  (4317 gRPC / 4318 HTTP) |
                  +-------------+-------------+
                                ^ OTLP
                    +-----------+-----------+
                    |   Sample application  |
                    |  gateway -> inventory |
                    +-----------------------+
```

---

## 3. Architecture Overview

The system is a 5-layer pipeline with clear component boundaries:

| Layer | Components | Responsibility |
|-------|-----------|----------------|
| 1. Instrumented workloads | `gateway`, `inventory` | Emit OTLP traces/metrics/logs; simulation endpoints |
| 2. Telemetry pipeline | OTel Collector | Receive, process, batch, route telemetry |
| 3. Storage/backends | Prometheus, Loki, Tempo | Store time series, logs, traces (sources of truth) |
| 4. Visualization & alerting | Grafana, Prometheus rules, Alertmanager | Dashboards, rule evaluation, alert routing |
| 5. Application management plane | Incident API, PostgreSQL, React UI | Services registry, alerts, error groups, incidents, timeline |

**Invariant:** the telemetry backends remain the source of truth for raw logs/traces;
the incident plane stores only metadata and *references* (trace IDs, fingerprints, log
query strings), never copies of telemetry payloads.

---

## 4. Component Responsibilities

### 4.1 Sample application (`gateway`, `inventory`)
- `gateway` exposes public endpoints (`/api/orders`, `/api/checkout`, `/healthz`) and
  calls `inventory`; `inventory` calls a simulated/persistent dependency.
- Common module provides: OTel Java agent config, structured JSON logging with MDC
  trace context, request metrics (counter + histogram), simulation filters.
- Failure simulation: error-rate injection, latency injection, dependency failure, and
  health-endpoint disable.

### 4.2 OpenTelemetry Collector
- Receivers: OTLP gRPC/HTTP.
- Processors: `memory_limiter`, `batch`, `resource` (environment enrichment),
  `attributes` (strip sensitive fields).
- Exporters: Prometheus-compatible scrape endpoint (metrics), OTLP → Tempo (traces),
  Loki exporter (logs).
- Decouples app instrumentation from backend specifics.

### 4.3 Prometheus
- Scrapes the collector's Prometheus exporter, app `/actuator/prometheus` fallback, and
  cAdvisor.
- Evaluates alert rules loaded from version-controlled `alerts.yml`.
- Serves PromQL to Grafana.

### 4.4 Alertmanager
- Receives firing/resolved alerts from Prometheus.
- Groups by `(alertname, service)`, inhibits derived alerts, routes to the incident API
  webhook.

### 4.5 Loki / Tempo
- Loki stores indexed, label-based logs (labels: service, env, level; trace_id in
  structured metadata for lookup).
- Tempo stores OTLP traces; Grafana links trace ↔ logs via trace ID.

### 4.6 Grafana
- Provisioned datasources (Prometheus, Loki, Tempo, Alertmanager) and dashboards:
  service health, RED metrics, resource usage, latency percentiles, alert status.
- Provides deep links into logs/traces used by the React UI.

### 4.7 Incident API
- Owns services, alert ingestion (dedup), error groups, incidents, notes, timeline.
- State-machine validation and audit history.
- Computes/maintains error fingerprints from ingested error logs.
- Exposes the REST API consumed by the React UI and Alertmanager webhook.

### 4.8 React UI
- Service health overview → drill-down → related alerts/incidents.
- Incident list, detail, status transitions, notes, timeline.
- Deep links to Grafana panels and trace/log views.

---

## 5. Data Flows

### 5.1 Telemetry ingestion
```text
gateway/inventory --OTLP(gRPC)--> Collector
  metrics --> prometheus exporter endpoint <--scrape-- Prometheus
  traces  --> OTLP --> Tempo
  logs    --> lokiexporter --> Loki
```
Context propagation uses W3C `traceparent`; a single `trace_id` is preserved from
`gateway` → `inventory` → dependency, and stamped on all log lines.

### 5.2 Alert → incident
```text
Prometheus rule evaluates (for: duration)
  --> Alertmanager (group/inhibit/route)
  --> POST /api/webhooks/alertmanager
  --> Incident API dedup on (alert fingerprint, starts_at)
      --> upsert alert row
      --> if severity=critical and no open incident: create incident (status=detected)
      --> append timeline event
```
Resolved notifications close the alert row and append a timeline event; they do not
auto-resolve incidents.

### 5.3 Investigation
```text
UI service overview --> service detail (metrics from API, panels from Grafana)
  --> alert --> incident --> timeline
  --> error group (fingerprint, count, first/last seen)
  --> representative log --> trace_id --> Tempo trace (slow/failed spans highlighted)
  --> note/mitigate/resolve (API) --> timeline preserved
```

---

## 6. Deployment View

Single-host Docker Compose. All configuration is version-controlled and mounted
read-only into containers.

| Service | Port(s) | Notes |
|---------|---------|-------|
| gateway | 8080 | sample app |
| inventory | 8081 | sample app |
| incident-api | 8082 | REST + webhook |
| ui (nginx) | 8088 | serves built React app, proxies `/api` |
| grafana | 3000 | admin creds from `.env` |
| prometheus | 9090 | |
| alertmanager | 9093 | |
| loki | 3100 | |
| tempo | 3200 (HTTP query) | OTLP receiver on 4317 |
| otel-collector | 4317 / 4318 / 8889 | OTLP in / scrape out |
| postgres | 5432 | demo creds from `.env` |
| cadvisor | 8085 (host) | container CPU/mem metrics |

Startup order: Postgres → backends (Loki/Tempo/Prometheus) → Collector → apps → API →
UI/Grafana. Compose healthchecks gate readiness; apps tolerate exporter/backend
downtime (async OTel export).

---

## 7. Data Architecture

| Data | Owner/Store | Retention (demo) |
|------|-------------|------------------|
| Metrics | Prometheus TSDB | 15 days (configurable) |
| Logs | Loki | 7 days |
| Traces | Tempo | 24–72 hours |
| Incidents, alerts, error groups, timeline | PostgreSQL | indefinite (demo) |

- Telemetry retention is a demo configuration; documented as not production-tuned.
- Prometheus labels avoid high cardinality (no request/user IDs).
- Trace IDs are stored as references in Postgres, not full spans.

---

## 8. Cross-Cutting Concerns

### Security
- No secrets in source/logs/traces/screenshots. `.env.example` only; real `.env` ignored.
- Collector `attributes` processor drops auth headers / PII; sample app never logs
  request bodies or sensitive payloads.
- Webhook endpoint restricted to the compose network and/or shared secret header.
- Demo credentials explicitly documented as local-only.

### Reliability
- Telemetry export is asynchronous/batched; a backend or dashboard outage does not
  fail the monitored app.
- Collector has `memory_limiter` + batch; Prometheus scrape retries.
- Incident API is stateless behind Postgres; restarts do not lose data.

### Performance
- Dashboards use bounded time ranges and label filters.
- Histograms used for p50/p95/p99 (averages never used to hide outliers).
- Indexes on incident status/severity/time and error fingerprint.

### Scalability
- New services onboard by adding instrumentation + a scrape target; no redesign.
- Component boundaries (workload → pipeline → storage → visualization → management
  plane) allow independent scaling/replacement (e.g., swap Loki for another backend).
- Collector is the single choke point that can be horizontally scaled if needed.

### Maintainability
- Infrastructure/alert/dashboard config is version-controlled (`observability/`).
- Consistent naming: services, metrics, log fields, span attributes (see LLD).
- Docs: architecture, incident-response, troubleshooting, setup, instrumentation guide.

---

## 9. Key Decisions & Trade-offs

| Decision | Alternative | Why |
|----------|-------------|-----|
| Java 21 + Spring Boot | Go / Node.js (spec) | Accepted override; single backend language, mature OTel Java agent |
| OTel Collector as hub | Direct app→backend exporters | App decoupled from storage; easier swaps |
| Tempo + Loki | Jaeger / Elasticsearch | Grafana-native, lightweight, matches spec |
| PostgreSQL | SQLite | Spec-recommended, production-like, concurrent access |
| Prometheus rules + Alertmanager | App-native evaluation | Required, well-understood; dedup handled at webhook |
| Fingerprinting in incident API | Client-side | Centralized, testable, consistent normalization |
| React UI + Grafana | Single custom UI | Grafana excels at telemetry; React focuses on incidents |
| Webhook appends resolved events only | Auto-close incidents | Preserves operator control; audit-friendly |

---

## 10. NFR Mapping

| NFR | Design realization |
|-----|-------------------|
| Reliability | Async export, collector buffering, stateless API, healthchecks |
| Performance | Histograms, indexed queries, bounded ranges, no high-card labels |
| Scalability | Per-service instrumentation, clear component boundaries |
| Security | No secrets/PII in telemetry, restricted webhook, `.env.example` |
| Maintainability | Git-versioned config, consistent naming, docs + tests |
| Data retention | Per-backend retention config + documented demo policy |

---

## 11. Risks

- OTel Java agent / semconv version drift → pin versions, assert metrics in tests.
- Loki/Tempo resource footprint in Compose → enforce retention, bound queries.
- Alert flapping → `for:` windows + grouping + inhibition.
- Duplicate webhook deliveries → unique constraint + idempotent upsert.
- Scope creep (UI) → minimal UI; Grafana remains primary telemetry surface.

---

## 12. Glossary

- **SLI/SLO** — service-level indicator / objective.
- **RED** — Rate, Errors, Duration.
- **Fingerprint** — stable hash identifying a group of normalized errors.
- **MDC** — SLF4J mapped diagnostic context (carries trace/span/request IDs to logs).
