# API Reference

Complete HTTP API reference for the three application services in this repository:

| Service | Local base URL | Source |
|---|---|---|
| `gateway` | `http://localhost:8080` | `app/gateway` |
| `inventory` | `http://localhost:8081` | `app/inventory` |
| `incident-api` | `http://localhost:8082` | `incident-api` |

The React UI (`http://localhost:8088`) serves the single-page app and proxies `/api/*`
unchanged to `incident-api:8082`.

> This document covers request/response contracts implemented by the application
> controllers. Third-party observability HTTP APIs (Prometheus, Alertmanager, Loki, Tempo,
> Grafana) are configured in `observability/` and are outside the scope of this reference.

---

## 1. Conventions

### Format and timestamps

- Request and response bodies are JSON (`Content-Type: application/json`) unless noted.
- Timestamps are ISO-8601 instants in UTC, e.g. `2026-12-22T20:48:40.723Z`.
- UUID path/query parameters must be valid UUIDs.
- Enums are case-insensitive on input where noted; responses use the canonical casing shown
  in each section.

### Request correlation

`gateway` and `inventory` accept an optional `X-Request-Id` request header. If omitted, a UUID
is generated. The effective request ID is returned in the `X-Request-Id` response header and
included in structured logs. Incoming W3C `traceparent` is honored for distributed tracing.

### Error envelopes

`gateway` and `inventory` return:

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "human-readable detail"
  }
}
```

`incident-api` returns the same shape with an additional `details` field (`null` unless the
error supplies structured detail):

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Request validation failed",
    "details": {
      "title": "must not be blank"
    }
  }
}
```

Framework-level failures that are not handled by the application advice (for example a
missing required query parameter on `gateway`/`inventory`) return the framework's normal
`400` response.

### Incident lifecycle

Incident status values are stored/returned in uppercase:

```text
DETECTED -> ACKNOWLEDGED -> INVESTIGATING -> MITIGATED -> RESOLVED
                                      \-> RESOLVED
MITIGATED -> RESOLVED
RESOLVED is terminal.
```

All other transitions are rejected with `409 INVALID_STATE_TRANSITION`.

---

## 2. Gateway API (`:8080`)

The gateway exposes seeded/in-memory orders, checkout through `inventory`, and local fault
simulation.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/healthz` | Lightweight liveness response |
| `GET` | `/actuator/health` | Spring Boot health |
| `GET` | `/actuator/info` | Build/info endpoint (empty JSON unless info contributors are added) |
| `GET` | `/actuator/prometheus` | Prometheus scrape endpoint |
| `GET` | `/api/orders` | List all orders |
| `GET` | `/api/orders/{id}` | Fetch one order |
| `POST` | `/api/checkout` | Reserve stock through `inventory` and create a confirmed order |
| `POST` | `/simulate/errors?rate=R` | Set random-error injection rate for `/api/**` |
| `POST` | `/simulate/latency?ms=N` | Set fixed delay for `/api/**` |
| `POST` | `/simulate/dependency-failure?enabled=BOOL` | Simulate inventory outage on checkout |
| `POST` | `/simulate/reset` | Clear all simulation state |
| `GET` | `/simulate/state` | Read current simulation state |

### 2.1 `GET /healthz`

`200 OK`

```json
{ "status": "UP", "service": "gateway" }
```

### 2.2 `GET /api/orders`

Returns all orders currently in gateway memory. Two orders are seeded at startup:

`200 OK`

```json
[
  { "id": "ord-1001", "sku": "sku-001", "quantity": 2, "status": "FULFILLED" },
  { "id": "ord-1002", "sku": "sku-002", "quantity": 1, "status": "PENDING" }
]
```

Checkout-created orders are added with status `CONFIRMED`. This state is in-memory and resets
when `gateway` restarts.

### 2.3 `GET /api/orders/{id}`

Path parameter: `id` — order ID, e.g. `ord-1001`.

`200 OK`

```json
{ "id": "ord-1001", "sku": "sku-001", "quantity": 2, "status": "FULFILLED" }
```

Errors:

| Status | Code | Cause |
|---|---|---|
| `404` | `NOT_FOUND` | Unknown order ID (`Order not found: <id>`) |

### 2.4 `POST /api/checkout`

Creates an order and calls `inventory` `POST /inventory/reserve` with W3C trace headers.

Request body (optional; fields may be omitted):

| Field | Type | Default / rules |
|---|---|---|
| `sku` | string | `sku-001` when omitted or blank |
| `quantity` | integer | `1` when omitted; must be `>= 1` |

```bash
curl -s -X POST http://localhost:8080/api/checkout \
  -H 'Content-Type: application/json' \
  -d '{"sku":"sku-001","quantity":2}'
```

`200 OK`

```json
{
  "orderId": "ord-2f7c3e7d-8e34-4d25-94f2-1d6f4e9c2b10",
  "status": "CONFIRMED",
  "inventory": {
    "sku": "sku-001",
    "quantity": 2,
    "remaining": 498,
    "reserved": true
  }
}
```

Errors:

| Status | Code | Cause |
|---|---|---|
| `400` | `VALIDATION_ERROR` | `quantity < 1`, malformed JSON, or non-numeric `quantity` |
| `503` | `DEPENDENCY_UNAVAILABLE` | Inventory call failed, inventory returned an error (`409`/`500` etc.), or dependency-failure simulation is enabled. Message is `Inventory service returned HTTP <status>`, `Inventory service call failed`, or `Simulated dependency failure: inventory unavailable`. |
| `503` | `SIMULATED_FAILURE` | Random simulation failure intercepted `/api/**` before reaching checkout |

Any downstream inventory error status is wrapped by gateway as `503 DEPENDENCY_UNAVAILABLE`;
the original inventory status is available in the message and in gateway logs/traces.

### 2.5 Simulation endpoints

Simulation affects only `/api/**` requests. Errors and latency run before controller handling,
so simulated faults appear in metrics, logs, and traces.

#### `POST /simulate/errors?rate=R`

Required query parameter `rate` (number):

- `R <= 1` is interpreted as a fraction (`0.5` = 50%).
- `R > 1` is interpreted as a percent (`50` = 50%).
- Values are clamped to `0..100`.
- `0` disables error injection.

Injected errors return:

`503 Service Unavailable`

```json
{ "error": { "code": "SIMULATED_FAILURE", "message": "Simulated failure injected" } }
```

Response (`200 OK`) is the simulation state snapshot:

```json
{ "errorRatePercent": 50.0, "latencyMs": 0, "dependencyFailure": false }
```

#### `POST /simulate/latency?ms=N`

Required query parameter `ms` (integer). Adds a fixed delay of `max(0, N)` milliseconds to
`/api/**` requests. Returns the state snapshot (`200 OK`).

#### `POST /simulate/dependency-failure?enabled=BOOL`

Required query parameter `enabled` (`true`/`false`). When enabled, checkout short-circuits
before calling inventory: it records a failed `inventory.reserve` CLIENT span, increments
`app_dependency_calls_total{outcome="error"}`, logs an error, and returns `503
DEPENDENCY_UNAVAILABLE`. Returns the state snapshot (`200 OK`).

#### `POST /simulate/reset`

Clears error rate, latency, and dependency-failure flags. Returns the state snapshot.

#### `GET /simulate/state`

`200 OK`

```json
{ "errorRatePercent": 0.0, "latencyMs": 0, "dependencyFailure": false }
```

---

## 3. Inventory API (`:8081`)

Inventory keeps stock in memory and simulates a database `db.query` span on each reservation.
Initial stock:

| SKU | Initial stock |
|---|---|
| `sku-001` | `500` |
| `sku-002` | `250` |
| `sku-003` | `100` |

State resets when `inventory` restarts.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/healthz` | Lightweight liveness response |
| `GET` | `/actuator/health` | Spring Boot health |
| `GET` | `/actuator/info` | Build/info endpoint |
| `GET` | `/actuator/prometheus` | Prometheus scrape endpoint |
| `GET` | `/inventory/stock/{sku}` | Read remaining stock |
| `POST` | `/inventory/reserve` | Atomically reserve stock |

### 3.1 `GET /healthz`

`200 OK`

```json
{ "status": "UP", "service": "inventory" }
```

### 3.2 `GET /inventory/stock/{sku}`

Path parameter: `sku` — stock keeping unit.

`200 OK` (unknown SKUs return `0` remaining, not `404`):

```json
{ "sku": "sku-001", "remaining": 500 }
```

### 3.3 `POST /inventory/reserve`

Request body:

| Field | Type | Validation |
|---|---|---|
| `sku` | string | Required, non-blank |
| `quantity` | integer | Required, `>= 1` |

```bash
curl -s -X POST http://localhost:8081/inventory/reserve \
  -H 'Content-Type: application/json' \
  -d '{"sku":"sku-001","quantity":2}'
```

`200 OK`

```json
{ "sku": "sku-001", "quantity": 2, "remaining": 498, "reserved": true }
```

Errors:

| Status | Code | Cause |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Blank/missing `sku`, `quantity < 1`/missing, or malformed JSON |
| `409` | `INSUFFICIENT_STOCK` | Requested quantity exceeds available stock (`Insufficient stock for sku <sku>: requested <n>, available <m>`) |
| `500` | `INVENTORY_FAILURE` | `sku` equals `FAIL` case-insensitively (`Simulated inventory failure for sku FAIL`) |

The `sku=FAIL` check runs before stock lookup, so it returns `500` regardless of stock state.
Unknown SKUs have `0` stock and therefore return `409 INSUFFICIENT_STOCK` for any quantity
`>= 1`.

---

## 4. Incident API (`:8082`)

Base URL: `http://localhost:8082/api` (or `http://localhost:8088/api` through the UI proxy).
Seeded services:

| Service ID | Name |
|---|---|
| `11111111-1111-1111-1111-111111111111` | `gateway` |
| `22222222-2222-2222-2222-222222222222` | `inventory` |

Read endpoints are unauthenticated except `POST /api/webhooks/alertmanager`, which requires
the shared webhook token.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/services` | Service summaries with computed health |
| `GET` | `/api/services/{id}` | Service detail + alerts, incidents, error groups |
| `GET` | `/api/alerts` | List/filter stored alerts |
| `GET` | `/api/incidents` | List/filter incidents |
| `POST` | `/api/incidents` | Manually create an incident |
| `GET` | `/api/incidents/{id}` | Incident detail with links, alerts, events |
| `PATCH` | `/api/incidents/{id}` | Update status/severity/assignment/resolution |
| `POST` | `/api/incidents/{id}/notes` | Append a note |
| `GET` | `/api/incidents/{id}/timeline` | Append-only event timeline |
| `GET` | `/api/errors` | List/filter grouped errors |
| `GET` | `/api/errors/{fingerprint}` | Error group detail + log query |
| `POST` | `/api/errors/ingest` | Ingest an error occurrence |
| `POST` | `/api/webhooks/alertmanager` | Alertmanager alert webhook |
| `GET` | `/actuator/health` | Spring Boot health (includes DB check) |
| `GET` | `/actuator/info` | Build/info endpoint |
| `GET` | `/actuator/prometheus` | Prometheus scrape endpoint |

### 4.1 Shared response types

#### `ServiceSummary`

| Field | Type | Description |
|---|---|---|
| `id` | UUID | Service ID |
| `name` | string | Service name (`gateway`, `inventory`) |
| `environment` | string | Deployment environment |
| `description` | string \| null | Service description |
| `health` | string | `HEALTHY`, `DEGRADED`, or `UNAVAILABLE` |
| `activeAlerts` | integer | Count of alerts currently `firing` for this service |
| `openIncidents` | integer | Count of incidents with status != `resolved` |
| `lastTelemetryAt` | timestamp \| null | Most recent request timestamp observed via Prometheus |
| `errorRate` | number \| null | 5-minute 5xx request ratio (`0.0..1.0`) |
| `p95LatencySeconds` | number \| null | 5-minute p95 HTTP request duration in seconds |
| `available` | boolean | `false` when Prometheus `up < 1`; otherwise `true` |

Health rules implemented by `ServiceOverviewService`:

- `UNAVAILABLE`: `up < 1`, or a firing alert named `ServiceDown`.
- `DEGRADED`: any firing alert, `errorRate > 0.05`, or `p95LatencySeconds > 1.0`.
- `HEALTHY`: none of the above.
- Prometheus query failures degrade gracefully to `null` metric fields.

#### `AlertEntity`

| Field | Type | Description |
|---|---|---|
| `id` | UUID | Alert row ID |
| `fingerprint` | string | Alertmanager fingerprint (or derived fingerprint) |
| `name` | string | Alert name from `labels.alertname` |
| `serviceId` | UUID \| null | Matched service, or `null` if `labels.service` is unknown/absent |
| `severity` | string | `INFO`, `WARNING`, `CRITICAL` |
| `status` | string | `firing`, `resolved`, or `acknowledged` |
| `startsAt` | timestamp | Alert start |
| `endsAt` | timestamp \| null | Alert end |
| `labels` | object | Raw labels map |
| `annotations` | object | Raw annotations map |

#### `IncidentEntity`

| Field | Type | Description |
|---|---|---|
| `id` | UUID | Incident ID |
| `title` | string | Incident title |
| `description` | string \| null | Description |
| `severity` | string | `INFO`, `WARNING`, `CRITICAL` |
| `status` | string | `DETECTED`, `ACKNOWLEDGED`, `INVESTIGATING`, `MITIGATED`, `RESOLVED` |
| `serviceId` | UUID \| null | Owning service |
| `createdAt` | timestamp | Creation time |
| `acknowledgedAt` | timestamp \| null | Set when moved to `ACKNOWLEDGED` |
| `acknowledgedBy` | string \| null | `actor` used for acknowledgement |
| `resolvedAt` | timestamp \| null | Set when moved to `RESOLVED` |
| `assignedTo` | string \| null | Current assignee |
| `resolutionSummary` | string \| null | Resolution text |

#### `IncidentEventEntity`

| Field | Type | Description |
|---|---|---|
| `id` | integer | Monotonic event ID |
| `incidentId` | UUID | Incident ID |
| `eventType` | string | `created`, `link`, `note`, `status_change`, `severity_change`, `assignment`, `resolution`, `resolution_update`, `alert_linked`, `alert_resolved` |
| `message` | string | Human-readable event message |
| `actor` | string | Actor; defaults to `operator` for manual calls and `system` for webhook events |
| `metadata` | object | Event-specific structured data |
| `createdAt` | timestamp | Event creation time |

#### `IncidentDetailResponse`

```json
{
  "incident": { "...IncidentEntity..." },
  "serviceName": "gateway",
  "alerts": [ { "...AlertEntity..." } ],
  "links": [
    {
      "id": 1,
      "incidentId": "c4a8...",
      "traceId": "4bf92f3577b34da6a3ce929d0e0e0001",
      "logQuery": null,
      "errorFingerprint": null,
      "alertId": null
    }
  ],
  "events": [ { "...IncidentEventEntity..." } ]
}
```

`alerts` are alerts linked to the incident; `links` may reference trace IDs, log queries,
error fingerprints, and alert IDs; `events` are ordered oldest first.

#### `ErrorGroupEntity`

| Field | Type | Description |
|---|---|---|
| `fingerprint` | string | 16-char SHA-256 prefix |
| `serviceId` | UUID \| null | Owning service |
| `errorType` | string | Error type supplied at ingest |
| `normalizedMessage` | string | Lower-cased, normalized message |
| `firstSeenAt` | timestamp | Earliest event timestamp seen |
| `lastSeenAt` | timestamp | Latest event timestamp seen |
| `occurrenceCount` | integer | Number of ingested occurrences |
| `sampleTraceId` | string \| null | Sample trace ID |

#### Validation error details

For bean-validation failures, `details` is a map of field name to validation message:

```json
{
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Request validation failed",
    "details": {
      "title": "must not be blank",
      "serviceId": "must not be null"
    }
  }
}
```

### 4.2 Services

#### `GET /api/services`

Returns all services ordered by name, each with computed health and current counts.

`200 OK`

```json
[
  {
    "id": "11111111-1111-1111-1111-111111111111",
    "name": "gateway",
    "environment": "local",
    "description": "Public API gateway service",
    "health": "HEALTHY",
    "activeAlerts": 0,
    "openIncidents": 0,
    "lastTelemetryAt": "2026-12-22T20:55:10Z",
    "errorRate": 0.0,
    "p95LatencySeconds": 0.012,
    "available": true
  },
  {
    "id": "22222222-2222-2222-2222-222222222222",
    "name": "inventory",
    "environment": "local",
    "description": "Inventory downstream service",
    "health": "HEALTHY",
    "activeAlerts": 0,
    "openIncidents": 0,
    "lastTelemetryAt": "2026-12-22T20:55:10Z",
    "errorRate": 0.0,
    "p95LatencySeconds": 0.025,
    "available": true
  }
]
```

#### `GET /api/services/{id}`

Path parameter: `id` — service UUID.

`200 OK`

```json
{
  "service": { "...ServiceSummary..." },
  "alerts": [ { "...AlertEntity..." } ],
  "incidents": [ { "...IncidentEntity..." } ],
  "errorGroups": [ { "...ErrorGroupEntity..." } ]
}
```

- `alerts`: all alerts for the service, newest `startsAt` first.
- `incidents`: all incidents for the service, newest `createdAt` first.
- `errorGroups`: all error groups for the service, newest `lastSeenAt` first.

Errors: `400 VALIDATION_ERROR` for a malformed UUID, `404 NOT_FOUND` for an unknown service.

### 4.3 Alerts

#### `GET /api/alerts`

Optional query parameters:

| Parameter | Type | Semantics |
|---|---|---|
| `status` | string | Exact stored status, case-insensitive (`firing`, `resolved`, `acknowledged`); unknown values simply return no rows |
| `severity` | string | `INFO`, `WARNING`, or `CRITICAL` (case-insensitive); invalid value returns `400 VALIDATION_ERROR` |
| `serviceId` | UUID | Filter by service; malformed UUID returns `400 VALIDATION_ERROR` |

Returns `200 OK` with `AlertEntity[]` ordered by `startsAt` descending.

### 4.4 Incidents

#### `POST /api/incidents`

Manually create an incident. New incidents always start in `DETECTED` and receive a `created`
timeline event; optional trace IDs and error fingerprints create link rows and a `link`
event.

Request body:

| Field | Type | Required | Notes |
|---|---|---|---|
| `title` | string | yes | Non-blank |
| `description` | string | no | |
| `severity` | string | yes | Non-blank; `INFO`, `WARNING`, `CRITICAL` (case-insensitive) |
| `serviceId` | UUID | yes | Must exist |
| `traceIds` | string[] | no | Blank entries ignored; each non-blank entry creates a link |
| `errorFingerprints` | string[] | no | Blank entries ignored; each non-blank entry creates a link |

```bash
curl -s -X POST http://localhost:8082/api/incidents \
  -H 'Content-Type: application/json' \
  -d '{
    "title": "Manual investigation",
    "description": "Checkout latency elevated",
    "severity": "WARNING",
    "serviceId": "11111111-1111-1111-1111-111111111111",
    "traceIds": ["4bf92f3577b34da6a3ce929d0e0e0001"],
    "errorFingerprints": ["5d41402abc4b2a76"]
  }'
```

`201 Created` with `IncidentDetailResponse`.

Errors: `400 VALIDATION_ERROR` (validation/severity), `404 NOT_FOUND` (unknown service).

#### `GET /api/incidents`

Optional query parameters:

| Parameter | Type | Semantics |
|---|---|---|
| `status` | string | Incident status, case-insensitive; invalid value returns `400 VALIDATION_ERROR` |
| `severity` | string | `INFO`, `WARNING`, `CRITICAL` (case-insensitive); invalid value returns `400 VALIDATION_ERROR` |
| `serviceId` | UUID | Filter by service; malformed UUID returns `400 VALIDATION_ERROR` |

Returns `200 OK` with `IncidentEntity[]` ordered by `createdAt` descending.

#### `GET /api/incidents/{id}`

Path parameter: `id` — incident UUID.

`200 OK` with `IncidentDetailResponse`.

Errors: `400 VALIDATION_ERROR` (malformed UUID), `404 NOT_FOUND` (unknown incident).

#### `PATCH /api/incidents/{id}`

Partial update of an incident. All body fields are optional.

Request body (`PatchIncidentRequest`):

| Field | Type | Notes |
|---|---|---|
| `status` | string | Target status; case-insensitive; must be a legal transition |
| `severity` | string | `INFO`, `WARNING`, `CRITICAL`; case-insensitive |
| `assignedTo` | string | Assignee; change appends an `assignment` event |
| `resolutionSummary` | string | Required (non-blank, or already stored) when transitioning to `RESOLVED` |
| `actor` | string | Recorded on timeline events; defaults to `operator` when absent/blank |

Status transition side effects:

| Target | Side effects |
|---|---|
| `ACKNOWLEDGED` | Sets `acknowledgedAt = now`, `acknowledgedBy = actor`, appends `status_change` |
| `INVESTIGATING` | Appends `status_change` |
| `MITIGATED` | Appends `status_change` |
| `RESOLVED` | Requires resolution summary; sets `resolvedAt = now`; appends `status_change` and `resolution` |
| Same status | Treated as no status change; no `status_change` event |

Additional behavior:

- Setting `status` to the same value is a no-op; other fields in the same request still apply.
- Changing `severity` appends a `severity_change` event.
- Changing `assignedTo` appends an `assignment` event.
- Changing `resolutionSummary` without resolving appends a `resolution_update` event.
- `PATCH` returns the full updated `IncidentDetailResponse` (`200 OK`).

```bash
curl -s -X PATCH http://localhost:8082/api/incidents/<INCIDENT_ID> \
  -H 'Content-Type: application/json' \
  -d '{"status":"ACKNOWLEDGED","actor":"on-call"}'
```

Illegal transition (`409 Conflict`):

```json
{
  "error": {
    "code": "INVALID_STATE_TRANSITION",
    "message": "Illegal status transition detected -> resolved",
    "details": {
      "from": "detected",
      "to": "resolved",
      "allowed": ["acknowledged"]
    }
  }
}
```

Resolve without resolution summary (`422 Unprocessable Entity`):

```json
{
  "error": {
    "code": "UNPROCESSABLE_ENTITY",
    "message": "resolutionSummary is required to resolve an incident",
    "details": null
  }
}
```

Other errors: `400 VALIDATION_ERROR` (malformed UUID, invalid status/severity), `404
NOT_FOUND` (unknown incident).

#### `POST /api/incidents/{id}/notes`

Append an investigation note to an incident's timeline.

Request body:

| Field | Type | Required | Notes |
|---|---|---|---|
| `message` | string | yes | Non-blank; trimmed before storing |
| `actor` | string | no | Defaults to `operator` when absent/blank |

`201 Created` with the created `IncidentEventEntity`:

```json
{
  "id": 4,
  "incidentId": "46f1f7d6-8c8b-4e52-9f41-2a3b8f6e1d90",
  "eventType": "note",
  "message": "Checked inventory pod logs; no restarts observed.",
  "actor": "on-call",
  "metadata": {},
  "createdAt": "2026-12-22T21:02:11.123Z"
}
```

Errors: `400 VALIDATION_ERROR` (blank message, malformed UUID), `404 NOT_FOUND` (unknown
incident).

#### `GET /api/incidents/{id}/timeline`

Returns `200 OK` with all `IncidentEventEntity` rows for the incident ordered by
`createdAt` ascending, then `id` ascending.

Errors: `400 VALIDATION_ERROR` (malformed UUID), `404 NOT_FOUND` (unknown incident).

### 4.5 Errors

#### `POST /api/errors/ingest`

Ingests one error occurrence and groups it by deterministic fingerprint. Repeated occurrences
with the same fingerprint increment `occurrenceCount` and update `firstSeenAt`/`lastSeenAt`
instead of creating a new group.

Request body (`IngestErrorRequest`):

| Field | Type | Required | Notes |
|---|---|---|---|
| `service` | string | yes | Non-blank; must match an existing service name (`gateway`/`inventory`) |
| `errorType` | string | yes | Non-blank; part of fingerprint |
| `operation` | string | no | Part of fingerprint; missing behaves as `""` |
| `message` | string | yes | Non-blank; normalized for grouping |
| `traceId` | string | no | Stored as sample trace if non-null |
| `timestamp` | timestamp | no | ISO-8601 instant; defaults to now when absent |

```bash
curl -s -X POST http://localhost:8082/api/errors/ingest \
  -H 'Content-Type: application/json' \
  -d '{
    "service": "gateway",
    "errorType": "InventoryUnavailableException",
    "operation": "/api/checkout",
    "message": "Checkout failed for order ord-1a2b3c4d-0001: inventory unavailable",
    "traceId": "4bf92f3577b34da6a3ce929d0e0e0001"
  }'
```

`201 Created` with `ErrorGroupEntity`:

```json
{
  "fingerprint": "6491bc0ed1ff275c",
  "serviceId": "11111111-1111-1111-1111-111111111111",
  "errorType": "InventoryUnavailableException",
  "normalizedMessage": "checkout failed for order ord-<hex>-<n>: inventory unavailable",
  "firstSeenAt": "2026-12-22T21:03:00Z",
  "lastSeenAt": "2026-12-22T21:03:00Z",
  "occurrenceCount": 1,
  "sampleTraceId": "4bf92f3577b34da6a3ce929d0e0e0001"
}
```

Fingerprint algorithm (`Fingerprinter`):

1. Lowercase and trim the message.
2. Replace dynamic tokens in order: UUIDs → `<uuid>`, dates/timestamps → `<ts>`, IPv4 →
   `<ip>`, `req|request|order|trace|span|id` tokens → `<id>`, hex tokens (8+ chars) →
   `<hex>`, numbers → `<n>`.
3. Collapse whitespace.
4. `sha256(service + "|" + errorType + "|" + operation + "|" + normalizedMessage)` and take
   the first 16 hex characters.

Errors: `400 VALIDATION_ERROR` (missing fields or malformed timestamp), `404 NOT_FOUND`
(unknown service).

#### `GET /api/errors`

Optional query parameters:

| Parameter | Type | Semantics |
|---|---|---|
| `serviceId` | UUID | Filter by service; malformed UUID returns `400 VALIDATION_ERROR` |
| `errorType` | string | Exact error-type match |
| `since` | timestamp | ISO-8601 instant; returns groups with `lastSeenAt >= since`; malformed value returns `400 VALIDATION_ERROR` (`since must be an ISO-8601 instant`) |

Returns `200 OK` with `ErrorGroupEntity[]` ordered by `lastSeenAt` descending.

#### `GET /api/errors/{fingerprint}`

Path parameter: `fingerprint` — error-group fingerprint.

`200 OK` with `ErrorGroupDetailResponse`:

```json
{
  "group": { "...ErrorGroupEntity..." },
  "serviceName": "gateway",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e0001",
  "logQuery": "{service=\"gateway\"} |= \"4bf92f3577b34da6a3ce929d0e0e0001\""
}
```

`logQuery` is a ready-to-run Loki LogQL selector using the service name and sample trace ID;
if no sample trace exists, it selects `ERROR` lines for the service instead.

Errors: `404 NOT_FOUND` (`Error group not found: <fingerprint>`).

### 4.6 Alertmanager webhook

#### `POST /api/webhooks/alertmanager`

Receives Alertmanager alert batches idempotently.

Authentication (when `WEBHOOK_TOKEN` is set and non-blank; default `dev-webhook-token`):

- `X-Webhook-Token: <token>` or
- `Authorization: Bearer <token>`

Missing or mismatched token returns `401 UNAUTHORIZED` with message `Invalid webhook token`.
If `WEBHOOK_TOKEN` is configured blank, the token check is disabled.

Request body (`AlertmanagerPayload`):

```json
{
  "alerts": [
    {
      "status": "firing",
      "fingerprint": "a1b2c3d4e5f6",
      "startsAt": "2026-12-22T20:50:00Z",
      "endsAt": "0001-01-01T00:00:00Z",
      "labels": {
        "alertname": "HighErrorRate",
        "service": "gateway",
        "severity": "critical"
      },
      "annotations": {
        "summary": "5xx error ratio above threshold for gateway"
      }
    }
  ]
}
```

Per-alert handling:

1. `labels.alertname` defaults to `UnknownAlert`; `labels.service` is matched to a service by
   exact name (unmatched/absent → `serviceId = null`).
2. Severity is mapped from `labels.severity`: `critical`/`sev1`/`p1` → `CRITICAL`;
   `info`/`informational` → `INFO`; anything else or missing → `WARNING`.
3. `status` is normalized to `firing` (default for unknown values), `resolved`, or
   `acknowledged`. Only `firing` and `resolved` drive incident behavior.
4. `startsAt` defaults to now. `endsAt` values with epoch seconds `<= 0` (including
   Alertmanager's zero time) are stored as `null`.
5. Missing/blank `fingerprint` is derived from `alertname|service|startsAt` as the first 16
   characters of a name-based UUID.
6. Alerts are upserted on unique key `(fingerprint, startsAt)`. A duplicate delivery updates
   status/end/labels/annotations and increments `duplicates` rather than creating a row.
7. A `firing` alert with a matched service:
   - If an open (non-`RESOLVED`) incident exists for that service, the alert is linked to it
     (appending an `alert_linked` event the first time).
   - Otherwise, if severity is `CRITICAL` and the alert row was newly inserted, an incident
     is auto-created in `DETECTED` with title `[CRITICAL] <alertname> on <service>` and a
     `created` event, then linked to the alert.
   - Non-critical alerts are stored but do not create incidents.
   - Critical alerts for an unmatched service also auto-create an incident with `serviceId`
     `null` when first inserted.
8. A `resolved` alert updates the alert row and appends an `alert_resolved` event at most
   once per open linked incident. It **never auto-resolves** an incident.

Response (`200 OK`, `WebhookResult`):

```json
{
  "processed": 1,
  "newAlerts": 1,
  "duplicates": 0,
  "newIncidents": 1,
  "resolvedEvents": 0
}
```

Replaying a duplicate delivery returns `200 OK` with `duplicates` incremented and
`newAlerts`/`newIncidents` at `0` for the already-seen alert.

Example:

```bash
curl -s -X POST http://localhost:8082/api/webhooks/alertmanager \
  -H 'Content-Type: application/json' \
  -H 'Authorization: Bearer dev-webhook-token' \
  -d '{"alerts":[{"status":"firing","fingerprint":"a1b2c3d4e5f6","startsAt":"2026-12-22T20:50:00Z","labels":{"alertname":"HighErrorRate","service":"gateway","severity":"critical"},"annotations":{"summary":"High 5xx rate"}}]}'
```

Errors:

| Status | Code | Cause |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Malformed JSON |
| `401` | `UNAUTHORIZED` | Missing/invalid token while a token is configured |
| `500` | `INTERNAL_ERROR` | Unexpected server error |

### 4.7 Incident API error response summary

| Status | Code | Typical cause |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Bean validation failure (`details` field map), malformed UUID/JSON/query type, invalid status/severity, invalid `since`, illegal `quantity`-style arguments |
| `401` | `UNAUTHORIZED` | Invalid/missing webhook token |
| `404` | `NOT_FOUND` | Unknown service, incident, or error group |
| `409` | `INVALID_STATE_TRANSITION` | Illegal incident lifecycle transition; `details` contains `from`, `to`, `allowed` |
| `422` | `UNPROCESSABLE_ENTITY` | Resolve attempt without a resolution summary |
| `500` | `INTERNAL_ERROR` | Unexpected server error (`message`: `Unexpected server error`) |

### 4.8 Incident workflow example

```bash
BASE=http://localhost:8082/api
SERVICE=11111111-1111-1111-1111-111111111111

INCIDENT=$(curl -s -X POST "$BASE/incidents" \
  -H 'Content-Type: application/json' \
  -d "{\"title\":\"Checkout failures\",\"severity\":\"CRITICAL\",\"serviceId\":\"$SERVICE\"}" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin)["incident"]["id"])')

curl -s -X PATCH "$BASE/incidents/$INCIDENT" -H 'Content-Type: application/json' \
  -d '{"status":"ACKNOWLEDGED","actor":"on-call"}'

curl -s -X POST "$BASE/incidents/$INCIDENT/notes" -H 'Content-Type: application/json' \
  -d '{"message":"Investigating elevated 5xx rate","actor":"on-call"}'

curl -s -X PATCH "$BASE/incidents/$INCIDENT" -H 'Content-Type: application/json' \
  -d '{"status":"INVESTIGATING","actor":"on-call"}'

curl -s -X PATCH "$BASE/incidents/$INCIDENT" -H 'Content-Type: application/json' \
  -d '{"status":"RESOLVED","actor":"on-call","resolutionSummary":"Rolled back faulty deploy"}'

curl -s "$BASE/incidents/$INCIDENT/timeline"
```

---

## 5. Operational endpoints (all services)

| Service | Endpoint | Response |
|---|---|---|
| `gateway` | `GET /healthz` | `{"status":"UP","service":"gateway"}` |
| `inventory` | `GET /healthz` | `{"status":"UP","service":"inventory"}` |
| any | `GET /actuator/health` | Spring Boot aggregate health (`{"status":"UP",...}`) |
| any | `GET /actuator/info` | Info JSON (`{}` unless contributors are configured) |
| any | `GET /actuator/prometheus` | Prometheus text exposition of application metrics |
| UI (`:8088`) | `GET /healthz` | Plain-text `ok` from nginx |
| UI (`:8088`) | `/api/*` | Reverse proxy to `incident-api:8082` (path preserved) |

All three services enable Spring Boot health probes, so probe groups are available at
`/actuator/health/liveness` and `/actuator/health/readiness` where exposed.
