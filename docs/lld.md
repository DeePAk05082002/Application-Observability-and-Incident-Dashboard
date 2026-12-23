# Low-Level Design (LLD) — Application Observability and Incident Dashboard

> Companion docs: `implementation-plan.md`, `hld.md`, `api.md`.
> Full endpoint reference (all services, schemas, status codes, examples): [`api.md`](api.md).
> Stack: Java 21 + Spring Boot 3.3, PostgreSQL, React (Vite), OpenTelemetry, Collector,
> Prometheus, Alertmanager, Loki, Tempo, Grafana, Docker Compose.
> Status: Implemented · Branch: `dev`

---

## 1. Principles & Conventions

- **Names are contracts.** Metric names, log fields, span attributes, and service
  identities are documented here and used consistently across code, dashboards, alerts.
- **Service identity** on every signal: `service.name` ∈ {`gateway`, `inventory`, `incident-api`}
  (trace spans cover `gateway` and `inventory`), `deployment.environment` = `local`.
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
│   └── src/main/java/com/obs/common/
│       ├── telemetry/
│       │   ├── TelemetryConfig.java         # Resource attrs, OTLP gRPC exporter, propagator, filters
│       │   ├── TelemetryFilter.java         # SERVER spans, W3C extract, MDC trace_id/span_id/request_id, completion log
│       │   ├── HttpMetricsFilter.java       # request counter/histogram/active gauge + app_errors_total
│       │   ├── DependencyMetrics.java       # outbound call counter/histogram
│       │   └── RouteNormalizer.java         # numeric/UUID/hex path segments -> {id}
│       ├── logging/StructuredLogger.java    # JSON log fields error_type/operation
│       └── simulation/SimulationState.java  # error rate, latency, dependencyFailure
├── gateway/
│   └── src/main/java/com/obs/gateway/
│       ├── GatewayApplication.java
│       ├── api/{OrdersController,CheckoutController,HealthController,GlobalExceptionHandler}.java
│       ├── client/{InventoryClient,InventoryUnavailableException}.java  # RestClient + CLIENT span + dependency metrics
│       ├── service/OrderService.java
│       └── simulation/{SimulationController,FailureSimulationFilter}.java
├── inventory/
│   └── src/main/java/com/obs/inventory/
│       ├── InventoryApplication.java
│       ├── api/{InventoryController,HealthController,InventoryExceptionHandler}.java
│       └── repository/StockRepository.java  # stock state + simulated db.query span
└── .../src/test/java/...                    # JUnit 5 tests
```

### 2.2 `incident-api/` (Spring Boot)

```text
incident-api/src/main/java/com/obs/incident/
├── IncidentApiApplication.java
├── api/
│   ├── ServiceController.java, AlertController.java, IncidentController.java,
│   │   ErrorController.java, WebhookController.java, ApiExceptionHandler.java
│   └── dto/  (request/response records, validation)
│   └── error/ (ConflictException, NotFoundException, UnauthorizedException, UnprocessableEntityException)
├── domain/
│   ├── ServiceEntity, AlertEntity, IncidentEntity, IncidentEventEntity,
│   │   ErrorGroupEntity, IncidentLinkEntity
│   ├── IncidentStatus.java  (enum + transition table)
│   └── Severity.java        (INFO, WARNING, CRITICAL)
├── service/
│   ├── IncidentService.java, ServiceOverviewService.java, PrometheusClient.java
│   ├── ErrorGroupService.java, Fingerprinter.java
│   └── AlertWebhookService.java  # dedup/upsert + auto-incident
├── repo/  (JdbcTemplate repositories + JsonSupport)
└── config/WebConfig.java   (CORS for local UI)
```

Flyway migrations: `src/main/resources/db/migration/V1__init.sql`,
`V2__seed_services.sql`.

### 2.3 `ui/` (React + Vite + TypeScript)

```text
ui/
├── Dockerfile, nginx.conf          # vite build -> nginx; /api proxies to incident-api:8082
└── src/
    ├── main.tsx, App.tsx, api.ts, types.ts, format.ts, grafana.ts, styles.css
    ├── components/HealthBadge.tsx
    └── pages/
        ├── ServicesPage.tsx, ServiceDetailPage.tsx
        ├── IncidentsPage.tsx, IncidentDetailPage.tsx
        ├── ErrorsPage.tsx, ErrorDetailPage.tsx
        └── AlertsPage.tsx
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

Application metrics are produced with Micrometer (Prometheus registry) and scraped by
Prometheus from `/actuator/prometheus`. Common tags add `service` and `env` to every
series.

| Prometheus metric | Type | Labels | Notes |
|-------------------|------|--------|-------|
| `app_http_requests_total` | counter | `service, env, method, route, status_code` | `route` is templated/normalized (e.g. `/api/orders/{id}`), never raw path/ID |
| `http_server_request_duration_seconds` | histogram | `service, env, method, route, status_code` | Micrometer percentile/SLO buckets configured in `application.yml` |
| `app_http_active_requests` | gauge | `service, env` | incremented/decremented in filter |
| `app_errors_total` | counter | `service, env, error_type, operation` | records 5xx and simulated failures |
| `app_dependency_calls_total` | counter | `service, env, dependency, outcome` | outcome ∈ `success,error` |
| `app_dependency_duration_seconds` | histogram | `service, env, dependency` | outbound call latency |

Container metrics are produced by the Collector `docker_stats` receiver and scraped
from `otel-collector:8889`; the `service` label comes from
`com.docker.compose.service`:

| Prometheus metric | Type | Labels | Notes |
|-------------------|------|--------|-------|
| `container_cpu_utilization_ratio` | gauge | `service, container_name, ...` | CPU usage ratio (`percent` unit on dashboard) |
| `container_memory_usage_total_bytes` | gauge | `service, container_name, ...` | used by memory panel and `HighMemory` |
| `container_memory_usage_limit_bytes` | gauge | `service, container_name, ...` | compose `mem_limit` (512MiB for app containers) |

`HttpMetricsFilter` wraps every request: resolves the templated route, records counter,
histogram, active gauge, and 5xx error counter; sets `obs.error_type` when available.

### 3.3 Structured log schema (JSON)

Logback emits one JSON object per line (`LogstashEncoder`, `includeContext=false`, with
`service`/`env` custom fields). Example:

```json
{
  "timestamp": "2026-12-22T21:00:18.612Z",
  "level": "ERROR",
  "service": "gateway",
  "env": "local",
  "logger": "com.obs.gateway.service.OrderService",
  "thread": "http-nio-8080-exec-5",
  "message": "Simulated dependency failure: inventory unavailable for order ord-...",
  "trace_id": "92a1e23acf8d2439448151b4586869e2",
  "span_id": "7bdca5a8d7279706",
  "request_id": "20d4e3...",
  "error_type": "InventoryUnavailableException",
  "operation": "checkout"
}
```

- `TelemetryFilter` puts `trace_id`/`span_id` from the active OTel span and
  `request_id` into MDC for the whole request, and logs an INFO completion line
  (`HTTP {method} {route} -> {status} ({ms} ms)`) for non-actuator requests.
- No request bodies, tokens, auth headers, or PII are logged.
- Severity mapping: `ERROR` for 5xx/domain failures; `INFO` for normal lifecycle;
  `DEBUG` off by default.
- Promtail extracts `service`, `env`, `level`, `trace_id`, `span_id`, `request_id`,
  `logger`, `error_type`, `operation` as labels/structured metadata for Loki queries.

### 3.4 Spans

| Span name | Service | Kind | Key attributes |
|-----------|---------|------|----------------|
| `HTTP {method} {route}` | gateway / inventory | SERVER | `http.request.method`, `http.route`, `http.response.status_code`, `service.name`, `deployment.environment` |
| `inventory.reserve` | gateway | CLIENT | `app.operation=reserve`, `app.dependency=inventory`, `http.response.status_code` |
| `db.query` | inventory | INTERNAL | simulated database span |

- W3C `traceparent` is extracted on incoming requests and injected into the
  gateway → inventory call; a single `trace_id` spans all four spans.
- Status = `ERROR` on exception/5xx or failed dependency call; exceptions recorded.
- Collector drops sensitive headers (`authorization`, `cookie`, `x-webhook-token`,
  `set-cookie`) before export to Tempo.
- `incident-api` does not emit OTLP traces; it exposes metrics and JSON logs.

### 3.5 Simulation endpoints (gateway; local-only)

| Endpoint | Effect |
|----------|--------|
| `POST /simulate/errors?rate=R` | Set error injection rate for `/api/**`. `R <= 1` is a fraction (`0.5` = 50%); `R > 1` is a percent (`50` = 50%); `0` disables. |
| `POST /simulate/latency?ms=N` | Add fixed delay (`Thread.sleep`) to `/api/**` requests. |
| `POST /simulate/dependency-failure?enabled=true` | Short-circuit checkout as inventory unavailable; records a failed `inventory.reserve` CLIENT span, `app_dependency_calls_total{outcome="error"}`, error log, HTTP 503. |
| `POST /simulate/reset` | Clear all simulation state. |
| `GET /simulate/state` | Current `{errorRatePercent, latencyMs, dependencyFailure}`. |

State is held in `SimulationState` (in-memory; resets on gateway restart). The
`FailureSimulationFilter` runs after telemetry/metrics filters so faults are observable.

---

## 4. REST API Specification

> This section is a design summary. The authoritative, exhaustive endpoint reference with
> request/response examples for `gateway`, `inventory`, and `incident-api` is
> [`api.md`](api.md).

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
  occurrence_count   BIGINT NOT NULL DEFAULT 1,
  sample_trace_id    TEXT
);

CREATE TABLE incident_links (
  id                BIGSERIAL PRIMARY KEY,
  incident_id       UUID NOT NULL REFERENCES incidents(id) ON DELETE CASCADE,
  trace_id          TEXT,
  log_query         TEXT,
  error_fingerprint TEXT,
  alert_id          UUID REFERENCES alerts(id),
  UNIQUE (incident_id, alert_id)
);

CREATE INDEX idx_alerts_fingerprint ON alerts(fingerprint);
CREATE INDEX idx_alerts_service_status ON alerts(service_id, status);
CREATE INDEX idx_incidents_status_severity ON incidents(status, severity);
CREATE INDEX idx_incidents_service ON incidents(service_id);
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

Group `application-observability`, evaluated every 5s:

| Rule | Condition | For | Severity |
|------|-----------|-----|----------|
| `HighErrorRate` | 5xx ratio over 2m > 5% | 2m | critical |
| `HighLatencyP95` | p95 `http_server_request_duration_seconds` over 5m > 1s | 5m | warning |
| `ServiceDown` | `up{job=~"gateway|inventory"} == 0` (adds `service` label from `job`) | 1m | critical |
| `NoTelemetry` | `sum by (service) (increase(app_http_requests_total[5m])) == 0` | 5m | warning |
| `HighMemory` | `container_memory_usage_total_bytes / container_memory_usage_limit_bytes > 0.8` per service, filtered to app services | 10m | warning |

Annotations include summary/description and a `runbook_url` pointing at the Grafana
dashboard; rule comments reference the runbook sections in `docs/incident-response.md`.
`HighMemory` uses the Collector `docker_stats` metric names and the compose
`mem_limit` (512MiB) so thresholds are meaningful in the local demo.

### 7.2 Alertmanager (`alertmanager.yml`)

- `route`: `group_by: [alertname, service]`, `group_wait: 10s`,
  `group_interval: 30s`, `repeat_interval: 5m`, receiver `incident-webhook`.
- `webhook_configs`: `url: http://incident-api:8082/api/webhooks/alertmanager`,
  `send_resolved: true`, `http_config.authorization` Bearer token `dev-webhook-token`
  (must match `.env` `WEBHOOK_TOKEN`; incident-api also accepts `X-Webhook-Token`).
- `inhibit_rules`: `ServiceDown` inhibits `HighErrorRate|HighLatencyP95|NoTelemetry`
  with equal `service`.

---

## 8. Collector / Storage Configuration

### 8.1 OTel Collector (`observability/otel-collector/config.yaml`)

- `receivers.otlp` (gRPC `:4317`, HTTP `:4318`) for traces.
- `receivers.docker_stats` (Docker socket, API `1.41`, 10s interval) for container
  CPU/memory of `gateway`, `inventory`, `incident-api`; maps
  `com.docker.compose.service` → `service`.
- `processors`: `memory_limiter` (512MiB), `batch` (1024 / 2s), `resource`
  (`deployment.environment=${APP_ENV}`), `attributes` (delete sensitive request/response
  headers).
- `exporters`: `otlp/tempo` → `tempo:4317` (insecure gRPC); `prometheus` on `:8889`
  (scraped by Prometheus job `otel-collector`).
- Pipelines: `traces` (otlp → processors → otlp/tempo) and `metrics`
  (docker_stats → processors → prometheus). Health check extension on `:13133`.

### 8.2 Promtail (`observability/promtail/promtail-config.yaml`)

- Docker service discovery via `/var/run/docker.sock`; keeps containers with
  `com.docker.compose.project=observability` and
  `com.docker.compose.service` ∈ `gateway|inventory|incident-api`.
- JSON pipeline parses each log line and extracts labels `service`, `env`, `level`,
  `compose_service` plus structured metadata (`trace_id`, `span_id`, `request_id`,
  `logger`, `error_type`, `operation`).
- Pushes to `http://loki:3100/loki/api/v1/push`.

### 8.3 Tempo (`tempo.yaml`)
- `local` storage with WAL, retention `72h`, OTLP receiver from Collector, query HTTP
  `:3200`. Readiness checked at `/ready`.

### 8.4 Loki (`loki-config.yaml`)
- filesystem store, single-binary mode, retention `7d` (`retention_enabled: true`),
  TSDB schema v13.
- Labels: `service`, `env`, `level`, `compose_service`, `container`, `stream` (plus
  Promtail detected fields); `trace_id`/`span_id`/`request_id` are structured metadata,
  never Loki labels (avoids cardinality explosion).

### 8.5 Prometheus (`prometheus.yml`)
- `scrape_interval` / `evaluation_interval`: 5s; `external_labels.env=local`.
- Scrape jobs: `gateway:8080`, `inventory:8081`, `incident-api:8082` at
  `/actuator/prometheus`, and `otel-collector:8889` for container metrics.
- `rule_files: [/etc/prometheus/alerts.yml]`;
  `alerting.alertmanagers: [alertmanager:9093]`; retention `15d`.

---

## 9. Grafana Provisioning

Provisioned datasources (`observability/grafana/provisioning/datasources/datasources.yml`):
- `prometheus` (default) → `http://prometheus:9090`
- `loki` → `http://loki:3100` with derived field `trace_id`
  (`"trace_id":"([a-f0-9]+)"`) → Tempo datasource
- `tempo` → `http://tempo:3200` with `tracesToLogsV2` (Loki, trace-ID filter,
  ±5m span window) and node graph enabled.

Dashboard provisioning scans `observability/grafana/dashboards/` every 30s (`allowUiUpdates:
false`). Committed dashboard: **Application Observability — Overview** (uid
`obs-overview`, 13 panels): Services Up, Firing Alerts, Request Rate, p95 Latency,
Request Rate by Service, 5xx Error Ratio, Latency Percentiles (p50/p95/p99), Active
Requests & Dependency Calls, Container CPU Utilization, Container Memory Usage, Loki
Application Logs, Tempo Recent Traces, Alerts (firing/pending).

Template variable `$service` (Prometheus `label_values(app_http_requests_total, service)`,
multi-select, all = `.*`). Browser time range drives all panels.

## 10. React UI Design

Served by nginx at `http://localhost:8088`; `/api/*` is reverse-proxied to
`incident-api:8082`, SPA routes fall back to `index.html`.

Routes (react-router):
- `/` → `ServicesPage`: `/api/services` cards with explicit `HealthBadge`, error rate,
  p95 latency, active alerts/open incidents.
- `/services/:id` → `ServiceDetailPage`: health summary, related alerts/incidents/error
  groups, Grafana deep links.
- `/incidents` → `IncidentsPage`: status/severity/service filters, manual incident
  creation, list with links to detail.
- `/incidents/:id` → `IncidentDetailPage`: status transitions limited to legal next
  states, assignment, resolution summary form, note form, append-only timeline,
  alert links and telemetry link chips (trace → Tempo/Grafana, fingerprint → error
  detail).
- `/errors`, `/errors/:fingerprint` → grouped errors list/detail with count, first/last
  seen, representative log query and trace deep links.
- `/alerts` → alert list with status/severity filters and service names.

Typed API client (`src/api.ts`), shared types (`src/types.ts`), Grafana URL builder
(`src/grafana.ts`, `VITE_GRAFANA_URL` baked at build time, default
`http://localhost:3000`). State is local component state; mutations refetch detail.

---

## 11. Key Sequences

### 11.1 Cross-service traced request
```text
Client -> gateway: POST /api/checkout (no traceparent -> new root trace)
  gateway filter: MDC trace_id/span_id, active++, timer
  gateway -> inventory: POST /inventory/reserve (W3C traceparent propagated)
    inventory server span (child); db.query span; returns 200
  gateway records dependency success + request metrics; logs INFO with trace_id
Trace in Tempo (4 spans): gateway SERVER HTTP POST /api/checkout -> gateway CLIENT inventory.reserve -> inventory SERVER HTTP POST /inventory/reserve -> inventory INTERNAL db.query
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

`.env.example` keys (all have local demo defaults):

| Variable | Default | Used by |
|----------|---------|---------|
| `APP_ENV` | `local` | apps, collector/dashboards environment label |
| `POSTGRES_DB/USER/PASSWORD` | `obs/obs/obs` | postgres, incident-api |
| `POSTGRES_PORT` | `5432` | postgres host port |
| `WEBHOOK_TOKEN` | `dev-webhook-token` | incident-api webhook check; keep in sync with `observability/alertmanager/alertmanager.yml` |
| `GRAFANA_ADMIN_USER/PASSWORD` | `admin/admin` | grafana admin |
| `GATEWAY_PORT`, `INVENTORY_PORT`, `INCIDENT_API_PORT`, `UI_PORT` | `8080/8081/8082/8088` | host ports |
| `GRAFANA_PORT`, `PROMETHEUS_PORT`, `ALERTMANAGER_PORT` | `3000/9090/9093` | host ports |
| `LOKI_PORT`, `TEMPO_PORT` | `3100/3200` | host ports |
| `OTLP_GRPC_PORT`, `OTLP_HTTP_PORT`, `OTEL_METRICS_PORT` | `4317/4318/8889` | collector host ports |

Compose sets internal URLs/labels: `INVENTORY_BASE_URL=http://inventory:8081`,
`OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector:4317`, `PROMETHEUS_URL=http://prometheus:9090`,
`DB_URL=jdbc:postgresql://postgres:5432/obs`, and UI build arg
`VITE_GRAFANA_URL=http://localhost:${GRAFANA_PORT:-3000}`.

Make targets: `make help`, `env`, `build`, `up`, `down`, `restart`, `reset`, `ps`,
`logs`, `test` (`test-app`, `test-incident`), `verify`, `traffic`,
`simulate-errors [RATE=]`, `simulate-latency [DELAY_MS=]`,
`simulate-dependency-failure [ENABLED=]`, `reset-simulation`, `ingest-errors`.

---

## 14. Testing Details

| Layer | Tooling | Cases |
|-------|---------|-------|
| Unit (app) | JUnit 5, Mockito | filter metric names/labels, MDC population, simulation toggle, route templating |
| Unit (API) | JUnit 5, MockMvc | DTO validation, error envelope, 404/409/422 paths, state transitions, fingerprint vectors, webhook dedup (replay creates one row) |
| Integration | Live compose stack | Flyway migrations, alert upsert unique constraint/dedup, timeline ordering, Prometheus series, Loki logs, Tempo spans, webhook pipeline |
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
