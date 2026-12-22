# Low-Level Design (LLD) — Application Observability and Incident Dashboard

> Companion docs: `implementation-plan.md`, `hld.md`.
> Stack: Java 21 + Spring Boot 3.3, PostgreSQL, React (Vite), OpenTelemetry, Collector,
> Prometheus, Alertmanager, Loki, Tempo, Grafana, Docker Compose.
> Status: Draft · Branch: `dev`

---

## 1. Principles & Conventions

- **Names are contracts.** Metric names, log fields, span attributes, and service
  identities are documented here and used consistently across code, dashboards, alerts.
- **Service identity** on every signal: `service.name` ∈ {`gateway`, `inventory`},
  `deployment.environment` = `local`.
- **No high-cardinality metric labels** (never user/request/trace IDs).
- **Telemetry references, not payloads,** in PostgreSQL.
- **Append-only timeline** for incident audit history.
- **Typed values** for status/severity enums; invalid input rejected at the edge.

---

## 2. Repository & Module Breakdown

### 2.1 `app/` (Maven multi-module)

```text
app/
├── pom.xml                     # parent, dependencyManagement
├── common/
│   └── src/main/java/.../common/
│       ├── telemetry/
│       │   ├── TelemetryConfig.java         # resource attrs, OTLP endpoints
│       │   ├── HttpMetricsFilter.java       # request counter/histogram/active gauge
│       │   ├── TraceContextFilter.java      # MDC: trace_id/span_id/request_id
│       │   └── DependencyMetrics.java       # outbound call counter/histogram
│       ├── logging/JsonLogEncoder.java      # structured JSON (Logback)
│       └── simulation/
│           ├── SimulationState.java         # AtomicInteger error%, delayMs, flags
│           └── SimulationController.java    # /simulate/* (admin, local only)
├── gateway/
│   └── src/main/java/.../gateway/
│       ├── GatewayApplication.java
│       ├── api/{OrdersController,CheckoutController,HealthController}.java
│       ├── client/InventoryClient.java      # RestClient + OTel + dep metrics
│       └── service/OrderService.java
├── inventory/
│   └── src/main/java/.../inventory/
│       ├── InventoryApplication.java
│       ├── api/{InventoryController,HealthController}.java
│       └── repository/StockRepository.java  # simulated + latency/errors
└── .../src/test/java/...                    # JUnit 5 tests
```

### 2.2 `incident-api/` (Spring Boot)

```text
incident-api/src/main/java/.../incident/
├── IncidentApiApplication.java
├── api/
│   ├── ServiceController.java
│   ├── AlertController.java
│   ├── IncidentController.java
│   ├── ErrorController.java
│   ├── WebhookController.java
│   └── dto/  (request/response records + validation annotations)
├── domain/
│   ├── ServiceEntity, AlertEntity, IncidentEntity, IncidentEventEntity,
│   │   ErrorGroupEntity, IncidentLinkEntity
│   ├── IncidentStatus.java  (enum + transition table)
│   ├── Severity.java        (INFO, WARNING, CRITICAL)
│   └── IncidentService.java # state machine, timeline, links
├── errors/
│   ├── Fingerprinter.java   # normalization + sha256
│   └── ErrorGroupService.java
├── ingest/
│   ├── AlertWebhookService.java  # dedup/upsert + auto-incident
│   └── ErrorLogIngestor.java     # (optional) consume error logs
├── repo/  (Spring Data JDBC / JdbcTemplate repositories)
└── config/{SecurityConfig,WebConfig,CorsConfig}.java
```

### 2.3 `ui/` (React + Vite)

```text
ui/src/
├── main.tsx, App.tsx, router.tsx
├── api/{client.ts, services.ts, incidents.ts, errors.ts, alerts.ts}
├── pages/{ServiceOverview,ServiceDetail,IncidentList,IncidentDetail,ErrorGroupDetail}.tsx
├── components/{ServiceCard,HealthBadge,Timeline,NoteForm,StatusTransition,LinkChips}.tsx
├── types.ts
└── hooks/{useServices,useIncidents,useTimeline}.ts
```

---

## 3. Telemetry Contracts (authoritative)

### 3.1 Resource attributes

| Attribute | Value |
|-----------|-------|
| `service.name` | `gateway` / `inventory` |
| `deployment.environment` | `local` |
| `service.version` | from build (`${git.commit}` or `0.1.0`) |

### 3.2 Metrics

All emitted via OTel Meter API converts to Prometheus names below. Reset/unit noted.

| Prometheus metric | Type | Labels | Notes |
|-------------------|------|--------|-------|
| `app_http_requests_total` | counter | `service, method, route, status_code` | `route` is templated (e.g. `/api/orders/{id}`), never raw path |
| `http_server_request_duration_seconds` | histogram | `service, method, route, status_code` | buckets `[.005,.01,.025,.05,.1,.25,.5,1,2.5,5,10]` |
| `app_http_active_requests` | updowncounter | `service` | incremented/decremented in filter |
| `app_errors_total` | counter | `service, error_type, operation` | domain errors (5xx, dependency failures) |
| `app_dependency_calls_total` | counter | `service, dependency, outcome` | outcome ∈ `success,error,timeout` |
| `app_dependency_duration_seconds` | histogram | `service, dependency` | outbound call latency |
| `container_cpu_usage_seconds_total` | counter | (cadvisor) | resource usage |
| `container_memory_working_set_bytes` | gauge | (cadvisor) | resource usage |

`HttpMetricsFilter` wraps every request: resolves templated route, records counter,
histogram, and active gauge; maps status → `error_type` for 5xx; adds MDC IDs.

### 3.3 Structured log schema (JSON)

```json
{
  "timestamp": "2026-12-22T10:15:30.123Z",
  "level": "ERROR",
  "service": "gateway",
  "env": "local",
  "logger": "c.g.g.service.OrderService",
  "message": "Failed to reserve stock for order 123e4567-e89b-12d3-a456-426614174000",
  "trace_id": "4bf92f3577b34da6a3ce929d0e0e4736",
  "span_id": "00f067aa0ba902b7",
  "request_id": "req-7f3c",
  "error_type": "InventoryUnavailableException",
  "operation": "reserveStock",
  "http_method": "POST",
  "http_route": "/api/checkout",
  "http_status": 503
}
```

- `trace_id`/`span_id` populated from OTel context via MDC (`TraceContextFilter`).
- No request bodies, tokens, auth headers, or PII.
- Severity mapping: `ERROR` for 5xx/domain failures, `WARN` for degraded/timeouts,
  `INFO` for normal lifecycle, `DEBUG` off by default.

### 3.4 Spans

| Span name | Kind | Key attributes |
|-----------|------|----------------|
| `HTTP {method} {route}` | SERVER | `http.request.method`, `http.route`, `http.response.status_code` |
| `inventory.reserve` | INTERNAL | `app.operation=reserve`, `app.dependency=inventory` |
| `HTTP POST` (client) | CLIENT | propagated `traceparent`, `app.dependency=inventory` |
| `db.query` | CLIENT/INTERNAL | `db.system`, `db.operation` |

- Status = `ERROR` on exception/5xx; exception recorded (`recordException`).
- Slow spans surfaced in Tempo/Grafana (> threshold p95 highlight).

### 3.5 Simulation endpoints (gateway; local-only)

| Endpoint | Effect |
|----------|--------|
| `POST /simulate/errors?rate=0.5` | Set error injection percentage (0–100) |
| `POST /simulate/latency?ms=1500` | Add fixed delay to downstream call |
| `POST /simulate/dependency-failure?enabled=true` | Force inventory/dependency failure |
| `POST /simulate/reset` | Clear all simulation state |
| `GET /simulate/state` | Current simulation state |

State held in `SimulationState` (in-memory; documented as demo-only). Implemented as
graceful `Filter`/interceptor so normal paths are unaffected when disabled.

---

## 4. REST API Specification

Base path `/api`. JSON only. Errors use one envelope:

```json
{ "error": { "code": "VALIDATION_ERROR", "message": "status is invalid", "details": {...} } }
```

| Status | Usage |
|--------|-------|
| 200 | OK / idempotent webhook replay |
| 201 | Created (incident, note) |
| 400 | Validation / malformed body |
| 404 | Unknown id/fingerprint |
| 409 | Illegal state transition |
| 422 | Semantically invalid (e.g., resolve without summary) |
| 500 | Unexpected |

### 4.1 Endpoints

#### `GET /api/services`
Returns monitored services with summarized health (health computed from alert state +
recent telemetry; see §4.3).

```json
[{ "id":"...","name":"gateway","environment":"local","health":"degraded",
   "activeAlerts":2,"openIncidents":1,"lastTelemetryAt":"2026-..." }]
```

#### `GET /api/services/{id}`
Detail + `alerts`, `incidents`, `errorGroups` summaries.

#### `GET /api/alerts?status=&severity=&serviceId=`
Returns alert rows with labels/annotations.

#### `GET /api/incidents?status=&severity=&serviceId=`
Returns incident summaries.

#### `POST /api/incidents`
Body: `{ "title","description","severity","serviceId","traceIds":[],"errorFingerprints":[] }`
→ `201` with incident; creates initial `detected` timeline event and links.

#### `GET /api/incidents/{id}`
Returns incident + links + latest events.

#### `PATCH /api/incidents/{id}`
Body (partial): `{ "status","severity","assignedTo","resolutionSummary" }`
- Validates state machine (§6.3). Illegal → `409`.
- `status=resolved` requires non-empty `resolutionSummary` → else `422`.
- Writes timeline event(s); sets `acknowledged_at`/`resolved_at` as applicable.

#### `POST /api/incidents/{id}/notes`
Body `{ "message","actor" }` → `201`, appends `note` event.

#### `GET /api/incidents/{id}/timeline`
Returns events ordered by `created_at, id` ascending.

#### `GET /api/errors?serviceId=&since=&errorType=`
Returns error groups (`fingerprint, serviceId, errorType, normalizedMessage,
occurrenceCount, firstSeenAt, lastSeenAt`).

#### `GET /api/errors/{fingerprint}`
Returns group + representative log query reference + linked trace IDs.

#### `POST /api/webhooks/alertmanager`
Accepts Alertmanager webhook payload. Header `X-Webhook-Token` must match
`WEBHOOK_TOKEN` (or request must originate from compose network). Idempotent; see §6.4.

---

## 5. Database Schema (PostgreSQL, Flyway)

```sql
CREATE TABLE services (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name        TEXT NOT NULL UNIQUE,
  environment TEXT NOT NULL DEFAULT 'local',
  description TEXT,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE alerts (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  fingerprint TEXT NOT NULL,
  name        TEXT NOT NULL,
  service_id  UUID REFERENCES services(id),
  severity    TEXT NOT NULL CHECK (severity IN ('INFO','WARNING','CRITICAL')),
  status      TEXT NOT NULL CHECK (status IN ('firing','resolved','acknowledged')),
  starts_at   TIMESTAMPTZ NOT NULL,
  ends_at     TIMESTAMPTZ,
  labels      JSONB NOT NULL DEFAULT '{}',
  annotations JSONB NOT NULL DEFAULT '{}',
  UNIQUE (fingerprint, starts_at)
);

CREATE TABLE incidents (
  id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  title              TEXT NOT NULL,
  description        TEXT,
  severity           TEXT NOT NULL CHECK (severity IN ('INFO','WARNING','CRITICAL')),
  status             TEXT NOT NULL CHECK (status IN
                       ('detected','acknowledged','investigating','mitigated','resolved')),
  service_id         UUID REFERENCES services(id),
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  acknowledged_at    TIMESTAMPTZ,
  acknowledged_by    TEXT,
  resolved_at        TIMESTAMPTZ,
  assigned_to        TEXT,
  resolution_summary TEXT
);

CREATE TABLE incident_events (
  id          BIGSERIAL PRIMARY KEY,
  incident_id UUID NOT NULL REFERENCES incidents(id) ON DELETE CASCADE,
  event_type  TEXT NOT NULL,             -- created|status_change|note|link|resolution
  message     TEXT NOT NULL,
  actor       TEXT NOT NULL DEFAULT 'system',
  metadata    JSONB NOT NULL DEFAULT '{}',
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE error_groups (
  fingerprint        TEXT PRIMARY KEY,
  service_id         UUID REFERENCES services(id),
  error_type         TEXT NOT NULL,
  normalized_message TEXT NOT NULL,
  first_seen_at      TIMESTAMPTZ NOT NULL,
  last_seen_at       TIMESTAMPTZ NOT NULL,
  occurrence_count   BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE incident_links (
  id                BIGSERIAL PRIMARY KEY,
  incident_id       UUID NOT NULL REFERENCES incidents(id) ON DELETE CASCADE,
  trace_id          TEXT,
  log_query         TEXT,
  error_fingerprint TEXT,
  alert_id          UUID REFERENCES alerts(id)
);

CREATE INDEX idx_alerts_fingerprint ON alerts(fingerprint);
CREATE INDEX idx_incidents_status_severity ON incidents(status, severity);
CREATE INDEX idx_incident_events_incident ON incident_events(incident_id, created_at, id);
CREATE INDEX idx_error_groups_service ON error_groups(service_id);
CREATE INDEX idx_incident_links_incident ON incident_links(incident_id);
```

Seed migration inserts `gateway` and `inventory` service rows.

---

## 6. Domain Logic

### 6.1 Error fingerprinting (`Fingerprinter`)

Input: `service`, `errorType`, `operation`, `rawMessage`.
Normalize message (ordered):
1. UUID → `<uuid>`
2. ISO-8601 timestamp/date → `<ts>`
3. IPv4/IPv6 → `<ip>`
4. hex tokens length ≥ 8 → `<hex>`
5. numeric tokens → `<n>`
6. request/order IDs matching `(req|order|id)[-_][A-Za-z0-9]+` → `<id>`
7. collapse whitespace, trim, lowercase.

```text
fingerprint = hex(sha256(service + "|" + errorType + "|" + operation + "|" + normalized))[0..16]
```

Unit vectors (must be tests):
- `order 123e4567-e89b-12d3-a456-426614174000 failed` and
  `order 999e4567-e89b-12d3-a456-426614174999 failed` → identical fingerprint.
- Different `errorType` or `operation` → different fingerprint.

Upsert: `INSERT ... ON CONFLICT (fingerprint) DO UPDATE SET
last_seen_at=excluded, occurrence_count = error_groups.occurrence_count + 1`
with `first_seen_at = LEAST(...)`.

### 6.2 Alert ingestion / dedup

Parsing Alertmanager payload:
```json
{ "alerts": [ { "status":"firing", "fingerprint":"abc123", "startsAt":"...",
  "endsAt":"...", "labels":{"alertname":"HighErrorRate","service":"gateway",
  "severity":"critical"}, "annotations":{"summary":"...","runbook_url":"..."} } ] }
```

Algorithm (per alert, transactional):
1. Map labels → `name = alertname`, `service = service`, `severity` normalized.
2. `INSERT ... ON CONFLICT (fingerprint, starts_at) DO UPDATE SET status, ends_at,
   labels, annotations RETURNING id, (xmax = 0) AS inserted`.
3. If `inserted` and `status=firing` and `severity=CRITICAL`:
   - find open incident for same `service_id` and alert fingerprint (status != resolved);
   - if none, create incident (`detected`), add link to alert, append `created` event
     with description = annotation summary + runbook.
4. If `status=resolved`: update alert row `resolved`, append `alert_resolved` event to
   any linked open incident; **do not** auto-resolve incident.
5. Duplicate delivery returns `200` with `{ "processed": n, "created": m }` and creates
   no duplicates.

### 6.3 Incident state machine

```java
enum IncidentStatus { DETECTED, ACKNOWLEDGED, INVESTIGATING, MITIGATED, RESOLVED;

  static final Map<IncidentStatus, Set<IncidentStatus>> ALLOWED = Map.of(
    DETECTED,      Set.of(ACKNOWLEDGED),
    ACKNOWLEDGED,  Set.of(INVESTIGATING),
    INVESTIGATING, Set.of(MITIGATED, RESOLVED),
    MITIGATED,     Set.of(RESOLVED),
    RESOLVED,      Set.of()
  );
}
```

Transition side-effects:
| Target | Side-effects |
|--------|--------------|
| ACKNOWLEDGED | set `acknowledged_at=now()`, `acknowledged_by=actor` |
| INVESTIGATING | append event |
| MITIGATED | append event |
| RESOLVED | require `resolutionSummary`; set `resolved_at=now()`; append `resolution` event |

Every transition appends an `incident_events` row with `event_type=status_change`,
`message="detected -> acknowledged"`, `actor`, and metadata `{from,to}`.

### 6.4 Service health computation

Health is explicit and documented:
- **unavailable**: `up{service}=0` (missing scrape) or critical `ServiceDown` firing.
- **degraded**: any firing WARNING/CRITICAL alert for the service, or error rate > 5%,
  or p95 > 1s over last 5m (from Prometheus query in API or pre-aggregated state).
- **healthy**: none of the above and telemetry seen recently.

The API queries Prometheus for the numeric inputs (bounded range) and joins with
incident/alert counts. Thresholds live in one `HealthRules` config class and are
mirrored in docs.

---

## 7. Alert Rules & Routing

### 7.1 Prometheus rules (`observability/prometheus/alerts.yml`)

```yaml
groups:
  - name: app-slo
    rules:
      - alert: HighErrorRate
        expr: |
          sum by (service) (rate(app_http_requests_total{status_code=~"5.."}[5m]))
          / sum by (service) (rate(app_http_requests_total[5m])) > 0.05
        for: 2m
        labels: { severity: critical }
        annotations:
          summary: "High error rate on {{ $labels.service }}"
          description: "5xx ratio > 5% for 2m"
          runbook_url: "docs/incident-response.md#high-error-rate"

      - alert: HighLatencyP95
        expr: |
          histogram_quantile(0.95,
            sum by (le, service) (rate(http_server_request_duration_seconds_bucket[5m]))
          ) > 1
        for: 5m
        labels: { severity: warning }

      - alert: ServiceDown
        expr: up{job=~"gateway|inventory"} == 0
        for: 1m
        labels: { severity: critical }

      - alert: NoTelemetry
        expr: |
          sum by (service) (rate(app_http_requests_total[5m])) == 0
        for: 5m
        labels: { severity: warning }

      - alert: HighMemory
        expr: |
          container_memory_working_set_bytes{name=~".*gateway.*|.*inventory.*"}
          / container_spec_memory_limit_bytes > 0.8
        for: 10m
        labels: { severity: warning }
```

### 7.2 Alertmanager (`alertmanager.yml`)

```yaml
route:
  group_by: [alertname, service]
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
  receiver: incident-webhook
inhibit_rules:
  - source_matchers: [alertname="ServiceDown"]
    target_matchers: [severity=~"warning|critical"]
    equal: [service]
receivers:
  - name: incident-webhook
    webhook_configs:
      - url: http://incident-api:8082/api/webhooks/alertmanager
        send_resolved: true
        http_config:
          headers:
            X-Webhook-Token: ${WEBHOOK_TOKEN}
```

---

## 8. Collector / Storage Configuration

### 8.1 OTel Collector (`observability/otel-collector/config.yaml`)

- `receivers.otlp` (grpc `:4317`, http `:4318`).
- `processors`: `memory_limiter` (limit 256MiB), `batch` (5s / 512), `resource`
  (set `deployment.environment=local`), `attributes` (delete auth/cookie headers).
- `exporters`:
  - `prometheus` on `:8889` (scrape target for Prometheus),
  - `otlp` → `tempo:4317` (traces),
  - `loki` → `http://loki:3100/loki/api/v1/push` with `loki.format=json`,
    `loki.labels=[service, env, level]`.
- `service.pipelines`: traces, metrics, logs each `[otlp] -> processors -> exporter`.

### 8.2 Tempo (`tempo.yaml`)
- `local` storage, retention `48h`, OTLP receiver `4317`, query HTTP `3200`.

### 8.3 Loki (`loki-config.yaml`)
- filesystem store, per-stream rate limit, retention `7d`.
- Labels: `service`, `env`, `level`. `trace_id` kept in log body/structured metadata
  for content-filter queries; never a Loki label (avoids cardinality explosion).

### 8.4 Prometheus (`prometheus.yml`)
- scrape `otel-collector:8889` (metrics), `cadvisor:8080`, self.
- `rule_files: [alerts.yml]`, `alerting.alertmanagers: [alertmanager:9093]`.
- retention `15d`.

---

## 9. Grafana Provisioning

Provisioned datasources: Prometheus (default), Loki, Tempo, Alertmanager. Trace↔log
links: Tempo datasource → Loki `{service="$__span.tags.service.name"}` filter by
`trace_id`.

### Dashboards (JSON committed under `observability/grafana/dashboards/`)

| Dashboard | Panels |
|-----------|--------|
| Service Health | GET `/api/services` table (health, alerts, incidents); request rate; error rate; p50/p95/p99; CPU/mem; last telemetry |
| RED per Service | rate: `sum(rate(app_http_requests_total{service="$service"}[5m]))`; errors: 5xx ratio; duration: `histogram_quantile` p50/p95/p99 |
| Resource | cpu `rate(container_cpu_usage_seconds_total[5m])`; mem working set |
| Logs | Loki explorer filtered by `service`/`level`/`trace_id` |
| Traces | Tempo search + trace view with slow/failed highlight |
| Alerts | Alertmanager firing/resolved table |

Variable: `$service`, `$__range` time-range selector. Panels use `$__rate_interval`.

---

## 10. React UI Design

Routes:
- `/` → ServiceOverviewPage: fetches `/api/services`, renders `ServiceCard` grid with
  `HealthBadge` (explicit color + label + reason tooltip).
- `/services/:id` → ServiceDetailPage: summary + embedded Grafana panels (iframe/link)
  + related alerts/incidents.
- `/incidents` → IncidentListPage (filters status/severity).
- `/incidents/:id` → IncidentDetailPage: header (severity/status/owner), `StatusTransition`
  control (only legal next states enabled), `NoteForm`, `Timeline`, `LinkChips`
  (trace → `grafana/d/tempo` deep link; fingerprint → error detail; alert → Grafana).
- `/errors` and `/errors/:fingerprint` → group metadata, count, first/last seen,
  representative log query link, trace IDs.

State: lightweight hooks (`useFetch`) + typed API client; optimistic-free (refetch after
mutation). No global store required.

---

## 11. Key Sequences

### 11.1 Cross-service traced request
```text
Client -> gateway: POST /api/checkout (no traceparent -> new root trace)
  gateway filter: MDC trace_id/span_id, active++, timer
  gateway -> inventory: POST /inventory/reserve (W3C traceparent propagated)
    inventory server span (child); db.query span; returns 200
  gateway records dependency success + request metrics; logs INFO with trace_id
Trace in Tempo: HTTP POST /api/checkout -> HTTP POST /inventory/reserve -> db.query
```

### 11.2 Failure -> alert -> incident
```text
scripts/simulate-errors.sh POST /simulate/errors?rate=0.5
traffic -> 5xx rise -> app_http_requests_total{status_code="503"} rises
Prometheus HighErrorRate > 5% for 2m -> Alertmanager -> webhook
incident-api: upsert alert (dedup) -> create incident(detected) -> event(created)
UI /incidents shows incident; operator ACK -> INVESTIGATING -> note -> MITIGATED
reset simulation -> metrics recover -> alert resolved webhook -> event(alert_resolved)
operator resolves with summary -> resolved_at set -> timeline preserved
```

---

## 12. Error Handling & Validation

- Bean Validation (`@Valid`) on all request DTOs; custom `@RestControllerAdvice` maps to
  consistent error envelope + status codes.
- State-machine violations → `409 CONFLICT` with allowed transitions in `details`.
- Resolve without summary → `422`.
- Webhook: invalid token → `401`; malformed payload → `400`; per-alert failures logged
  and aggregate errors returned without partial data loss (transaction per alert).
- Fingerprinter: null-safe; unknown error type → `UnknownError` bucket.
- App: simulation failures never crash normal traffic; OTel exporter failures are
  non-fatal (async).

---

## 13. Configuration & Environment

`.env.example` keys:

| Variable | Default | Used by |
|----------|---------|---------|
| `POSTGRES_DB/USER/PASSWORD` | `obs/obs/obs` | postgres, incident-api |
| `INCIDENT_API_PORT` | `8082` | incident-api |
| `WEBHOOK_TOKEN` | `dev-webhook-token` | alertmanager, incident-api |
| `PROMETHEUS_URL` | `http://prometheus:9090` | incident-api health queries |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | `http://otel-collector:4317` | app, incident-api |
| `GRAFANA_ADMIN_USER/PASSWORD` | `admin/admin` | grafana |
| `GRAFANA_PUBLIC_URL` | `http://localhost:3000` | ui deep links |
| `LOKI/RETENTION_*` | demo values | loki/tempo/prometheus |

Make targets: `make up`, `make down`, `make logs`, `make test` (unit), `make e2e`,
`make traffic`, `make simulate-errors|latency|dependency-down|reset`.

---

## 14. Testing Details

| Layer | Tooling | Cases |
|-------|---------|-------|
| Unit (app) | JUnit 5, Mockito | filter metric names/labels, MDC population, simulation toggle, route templating |
| Unit (API) | JUnit 5, MockMvc | DTO validation, error envelope, 404/409/422 paths, state transitions, fingerprint vectors, webhook dedup (replay creates one row) |
| Integration | Testcontainers Postgres / compose | Flyway migrations, alert upsert unique constraint, timeline ordering, Prometheus queryable series |
| E2E | compose + k6/shell | Scenarios A–E; alert fires; trace cross-service; logs↔trace by trace_id; recovery resolves |
| Resilience | compose scripts | restart collector; stop backend; stop service; replay webhook |

---

## 15. Traceability (Requirement → Design)

| FR | Design element |
|----|----------------|
| FR-01 | §3 telemetry contracts, Collector §8 |
| FR-02 | API `/api/services`, health rules §6.4, Grafana Service Health |
| FR-03 | metrics §3.2, RED dashboard §9 |
| FR-04 | log schema §3.3, Loki §8.3 |
| FR-05 | fingerprint §6.1, `/api/errors` |
| FR-06 | spans §3.4, Tempo §8.2 |
| FR-07 | trace_id join keys across §3.3/§3.4/§6.2/§6.3, incident_links |
| FR-08 | alerts.yml §7.1 |
| FR-09 | Prometheus eval + Alertmanager §7.2 |
| FR-10 | webhook algorithm §6.2, `POST /api/incidents` |
| FR-11 | state machine §6.3 |
| FR-12 | incident_events/timeline §5, `/timeline` |
| FR-13 | append-only events §5/§6.3 |
| FR-14 | simulation endpoints §3.5 |
| FR-15 | Compose env §13, Makefile |
