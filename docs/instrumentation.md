# Instrumentation Guide

This guide describes how telemetry is produced in the sample application and how to
extend it to a new service while preserving the dashboard, alert, and incident contracts.

---

## 1. Modules

- `app/common`: shared instrumentation:
  - `com.obs.common.telemetry.TelemetryConfig` — OTel SDK (`Resource` with `service.name`
    and `deployment.environment`), OTLP gRPC span exporter, W3C propagator, servlet filters.
  - `TelemetryFilter` — extracts or creates SERVER spans, injects response `X-Request-Id`,
    puts `trace_id`, `span_id`, `request_id` and service/env in MDC, records route/status
    attributes and logs structured request completion/errors.
  - `HttpMetricsFilter` — `app_http_requests_total`, `http_server_request_duration_seconds`,
    `app_http_active_requests`, `app_errors_total` (5xx) with templated routes.
  - `DependencyMetrics` — outbound call counter/histogram for gateway -> inventory.
  - `StructuredLogger` — JSON log fields outside the core schema (`error_type`, `operation`).
  - `RouteNormalizer` — replaces numeric/UUID/hex path segments with `{id}` when a route
    template is not available (e.g. a filter short-circuits before Spring MVC mapping).
  - `SimulationState` — in-memory failure toggles used by gateway `/simulate/*`.
- `incident-api` uses Micrometer/Actuator Prometheus metrics and JSON logs, but does not
  emit OTLP traces.

### Spring configuration
`app/gateway/src/main/resources/application.yml` and `inventory` expose:

```yaml
app:
  environment: ${APP_ENV:local}
  telemetry:
    tracing-enabled: ${OTEL_TRACING_ENABLED:true}
    otlp-endpoint: ${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4317}
    sample-ratio: ${OTEL_TRACES_SAMPLER_RATIO:1.0}
management:
  endpoints.web.exposure.include: health,info,prometheus
  metrics.tags:
    service: ${spring.application.name}
    env: ${app.environment}
```

Metrics are scraped from `/actuator/prometheus`; traces go via OTLP gRPC to the Collector.

---

## 2. Adding a New Service

1. Add a Spring Boot module or standalone app with Actuator + Micrometer Prometheus and
   Logback JSON logging (`logstash-logback-encoder`).
2. Configure `spring.application.name`, `app.environment`, OTLP endpoint, and metric
   common tags `service` and `env`.
3. Reuse `common` filters (or replicate the contracts below):
   - templated `route` label (never raw IDs),
   - trace/span/request IDs in logs,
   - W3C `traceparent` propagation on outbound calls,
   - ERROR structured logs with `error_type` and `operation` for 5xx/domain failures.
4. Add a Prometheus scrape job in `observability/prometheus/prometheus.yml`.
5. If the service is deployed via Compose, the Collector `docker_stats` `excluded_images`
   regex and `HighMemory` rule service filters must be extended to include it; its
   container label `com.docker.compose.service` becomes the metric `service` label.
6. Promtail already ships all containers in compose project `observability` whose compose
   service is in the regex `(gateway|inventory|incident-api)`; extend that regex and the
   JSON label extraction if new fields are needed.
7. Seed/register the service for incident management (`services` table migration or API
   extension) and optional Grafana dashboard variable coverage.

---

## 3. Simulation Endpoints (gateway, local demo)

| Endpoint | Effect |
|----------|--------|
| `POST /simulate/errors?rate=R` | Set error injection rate. `R <= 1` is a fraction (`0.5` = 50%); `R > 1` is a percent (`50` = 50%); `0` disables. Applies to `/api/**` before routing. |
| `POST /simulate/latency?ms=N` | Delay `/api/**` requests by `N` ms. |
| `POST /simulate/dependency-failure?enabled=true\|false` | Force gateway checkout to fail as if inventory were unavailable. |
| `POST /simulate/reset` | Clear all simulation state. |
| `GET /simulate/state` | Return current `{errorRatePercent, latencyMs, dependencyFailure}`. |

State is in-memory and resets when the gateway container restarts.

---

## 4. Error Grouping

`POST /api/errors/ingest` accepts:

```json
{
  "service": "gateway",
  "errorType": "InventoryUnavailableException",
  "operation": "/api/checkout",
  "message": "Checkout failed orderId=ord-123 reason=inventory unavailable",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "timestamp": "2026-01-01T10:15:30Z"
}
```

`Fingerprinter` normalizes UUIDs, hex IDs, IPs, numbers, timestamps and request IDs to
placeholders, then computes `sha256(service | errorType | operation | normalizedMessage)`
truncated to 16 hex characters. Upserts increment `occurrence_count`, update
`last_seen_at`, and keep a `sample_trace_id` for correlation. Raw logs themselves are not
stored in PostgreSQL; `GET /api/errors/{fingerprint}` returns a log query reference and
trace ID that deep-link into Grafana/Loki/Tempo.

Use `scripts/ingest-sample-errors.sh` to populate example groups during a demo.

---

## 5. Verification Queries

Prometheus:
```promql
sum by (service) (rate(app_http_requests_total[1m]))
sum by (service) (rate(app_http_requests_total{status_code=~"5.."}[1m]))
  / clamp_min(sum by (service) (rate(app_http_requests_total[1m])), 1e-9)
histogram_quantile(0.95, sum by (le, service) (rate(http_server_request_duration_seconds_bucket[5m])))
max by (service) (container_cpu_utilization_ratio)
max by (service) (container_memory_usage_total_bytes)
```

Loki:
```logql
{service="gateway"} | json
{service=~"gateway|inventory"} | json | level="ERROR"
{service="gateway"} |= "<trace_id>"
```

Tempo:
```traceql
{resource.service.name = "gateway"}
```
