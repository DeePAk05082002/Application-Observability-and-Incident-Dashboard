# Implementation Plan — Application Observability and Incident Dashboard

> Source requirement: `application_observability_incident_dashboard_problem_statement.md`
> Status: Draft for review · Branch: `dev`

---

## 1. Goal

Build a locally reproducible, portfolio-grade observability platform that proves the
full operational loop:

```
Application behavior -> Telemetry collection -> Metrics/Logs/Traces
-> Alert detection -> Incident creation -> Investigation -> Recovery -> Resolution
```

The deliverable is a working system, not screenshots. A reviewer must be able to clone
the repo, run one command, generate traffic, trigger a failure, and follow the workflow
end to end.

---

## 2. Locked Decisions

| Area | Decision | Rationale |
|------|----------|-----------|
| Language | **Java 21 + Spring Boot 3.3** for sample app + incident API | Single language across backend; mature OTel Java agent/SDK and Spring ecosystem. **Note: deviates from spec §11 which lists Go or Node.js — accepted override.** |
| Sample services | `gateway` (public API) + `inventory` (downstream) | Gives a real cross-service trace `Client -> gateway -> inventory -> DB` |
| Metrics | Prometheus (scraped from OTel Collector exporter) | Required by spec |
| Logs | Loki (via OTel Collector `lokiexporter`) | Searchable, Grafana-native |
| Traces | Tempo (via OTel Collector `otlp` exporter) | Grafana-native, cheap to run |
| Alerting | Prometheus rules + Alertmanager -> webhook to incident API | Required + dedup story |
| Incident DB | **PostgreSQL** (Docker) | Spec-recommended; production-oriented |
| Incident API | Java 21 + Spring Boot (Web, JDBC, Flyway migrations) | Small, testable, same language as app |
| UI | Grafana for telemetry + **lightweight React (Vite) UI** for services/incidents | Covers US1/US4 without rebuilding Grafana |
| Load gen | k6 script + shell scripts | Repeatable scenarios |
| Orchestration | Docker Compose | Required |

> If a smaller scope is preferred: drop the React UI in v1 and use Grafana + API only.
> The plan below treats UI work as **M6** (recommended, not strictly required).

---

## 3. Architecture

### Components

1. **Sample app** (`app/`)
   - `gateway` service: `/healthz`, `/api/orders`, `/api/checkout`, `/api/simulate/*`.
   - `inventory` service: `/healthz`, `/inventory/reserve`.
   - Structured JSON logs (Logback + SLF4J MDC) with `service`, `env`, `trace_id`, `span_id`, `request_id`.
   - OTel Java agent (auto-instrumentation) + SDK for custom spans/metrics (OTLP/gRPC).
2. **OTel Collector** (`observability/otel-collector/config.yaml`)
   - Receivers: `otlp` (gRPC/HTTP).
   - Processors: `batch`, `memory_limiter`, `resource` (env/service identity), `attributes` (drop sensitive fields).
   - Exporters: `prometheus` (scrape endpoint) or `prometheusremotewrite`; `otlp` -> Tempo; `loki`.
3. **Prometheus** — scrape collector/app + `cadvisor` for container CPU/mem; load `alerts.yml`.
4. **Alertmanager** — route to incident API webhook; grouping + inhibition to avoid storms.
5. **Loki** — log storage/query.
6. **Tempo** — trace storage; Grafana datasource.
7. **Grafana** — provisioned datasources + dashboards (service health, RED metrics, logs, traces, alerts).
8. **Incident API** (`incident-api/`) — REST + Postgres + alert webhook + dedup.
9. **React UI** (`ui/`) — service overview, incident list/detail, timeline, links to Grafana.

### Data flow

```
gateway/inventory --OTLP--> Collector --+--> Prometheus (scrape /metrics)
                                        +--> Tempo (otlp)
                                        +--> Loki (logs)
Prometheus --rules--> Alertmanager --webhook--> Incident API --> Postgres
Grafana <-- datasources (Prom, Tempo, Loki, Alertmanager)
React UI <-- Incident API --> Postgres
```

### Service identity contract (used everywhere)

`service.name`, `deployment.environment`, plus `trace_id` / `span_id` on every log line.
This is the join key for log↔trace↔error↔incident correlation.

---

## 4. Repository Layout

```
.
├── app/                      # Java/Spring Boot sample application (gateway + inventory)
│   ├── gateway/              # Spring Boot module (public API)
│   ├── inventory/            # Spring Boot module (downstream)
│   ├── common/               # shared telemetry/logging/simulation code
│   ├── pom.xml
│   └── src/test/
├── incident-api/
│   ├── src/main/java/.../    # controllers, services, repositories, webhook
│   ├── src/main/resources/db/migration/   # Flyway
│   ├── src/test/
│   └── pom.xml
├── ui/                       # React + Vite (optional phase)
├── observability/
│   ├── otel-collector/config.yaml
│   ├── prometheus/{prometheus.yml,alerts.yml}
│   ├── alertmanager/alertmanager.yml
│   ├── grafana/{provisioning,dashboards}
│   ├── loki/loki-config.yaml
│   └── tempo/tempo.yaml
├── scripts/{generate-traffic.sh,simulate-errors.sh,simulate-latency.sh,simulate-dependency-failure.sh}
├── loadtest/k6.js
├── docs/{architecture.md,incident-response.md,troubleshooting.md,implementation-plan.md}
├── dashboards/screenshots/
├── docker-compose.yml
├── .env.example
├── Makefile
└── README.md
```

---

## 5. Data Model (Postgres)

- **services**: `id, name, environment, description, created_at, updated_at`
- **alerts**: `id, fingerprint, name, service_id, severity, status, starts_at, ends_at, labels(jsonb), annotations(jsonb)`
- **incidents**: `id, title, description, severity, status, service_id, created_at, acknowledged_at, resolved_at, assigned_to, resolution_summary`
- **incident_events**: `id, incident_id, event_type, message, actor, metadata(jsonb), created_at`
- **error_groups**: `fingerprint, service_id, error_type, normalized_message, first_seen_at, last_seen_at, occurrence_count`
- **incident_links**: `incident_id, trace_id, log_query, error_fingerprint, alert_id`

Rules: store references (trace IDs, fingerprints, log queries), never copy full telemetry.
`incident_events` is append-only (audit history).

### Incident state machine

`detected -> acknowledged -> investigating -> mitigated -> resolved`

- Transitions validated in service layer; illegal transitions -> `409`.
- Every transition writes an `incident_events` row.
- `resolved` requires `resolution_summary`.

---

## 6. API Contract

| Method | Endpoint | Notes |
|--------|----------|-------|
| GET | `/api/services` | health summary per service |
| GET | `/api/services/{id}` | details + related incidents |
| GET | `/api/alerts` | active/historical, filters |
| GET | `/api/incidents` | `?status=&severity=` |
| POST | `/api/incidents` | manual create |
| GET | `/api/incidents/{id}` | detail |
| PATCH | `/api/incidents/{id}` | status/severity/owner |
| POST | `/api/incidents/{id}/notes` | investigation note |
| GET | `/api/incidents/{id}/timeline` | chronological events |
| GET | `/api/errors` | grouped errors |
| GET | `/api/errors/{fingerprint}` | group + sample logs |
| POST | `/api/webhooks/alertmanager` | dedup by `(fingerprint, startsAt)` |

Cross-cutting: input validation, consistent `{"error": {...}}`, proper status codes,
request logging with trace context. Webhook restricted to compose network / shared secret.

### Error fingerprint

`sha256(service + error_type + normalized_message + operation)[:16]` where
`normalized_message` strips UUIDs, hex IDs, IPs, numbers, timestamps, request IDs.
Unit-tested against real log samples.

---

## 7. Metrics, SLIs, SLOs, Alerts

### Metrics (OTel semantic conventions where possible)

- `http_server_requests_total{service,method,route,status_code}`
- `http_server_request_duration_seconds` (histogram)
- `http_server_active_requests`
- `app_dependency_calls_total{service,dependency,outcome}`
- `app_dependency_duration_seconds`
- `container_cpu_usage_seconds_total`, `container_memory_working_set_bytes` (cAdvisor)

> No high-cardinality labels (no user/request IDs in Prometheus).

### SLIs / SLOs (demo targets)

- Availability = 2xx/3xx ÷ total eligible requests, target **99% / 30d**
- Latency = p95 < **500 ms**, target **95% of 5-min windows**
- Error budget dashboard panel.

### Alert rules (≥3 required; plan 5)

| Rule | Condition | For | Severity |
|------|-----------|-----|----------|
| HighErrorRate | 5xx ratio > 5% | 2m | critical |
| HighLatencyP95 | p95 > 1s | 5m | warning |
| ServiceDown | `up == 0` | 1m | critical |
| NoTelemetry | no metrics increase | 5m | warning |
| HighMemory | container mem > 80% limit | 10m | warning |

Alertmanager: `group_by: [alertname, service]`, `repeat_interval`, inhibition
`ServiceDown` suppresses derived rules. Each rule documented in `alerts.yml` comments
with runbook link.

---

## 8. Milestones

Each milestone ends with a demoable gate. Durations assume the 8–12 week budget;
they can compress.

### M0 — Foundations (Week 1)
- [ ] Finalize decisions in §2 (language, DB, UI scope).
- [ ] Scaffold repo layout, `Makefile`, `.env.example`, `.gitignore`.
- [ ] `docker-compose.yml` with Prometheus, Grafana, Loki, Tempo, Collector, Alertmanager, Postgres, cAdvisor.
- [ ] `docs/architecture.md` with final diagram + port map.
- **Gate:** `make up` brings the empty stack up; all UIs reachable.

### M1 — Sample app + instrumentation (Weeks 2–3)
- [ ] `gateway` + `inventory` Spring Boot services with realistic endpoints.
- [ ] OTel Java agent (auto-instrumentation) + SDK (manual spans/metrics); resource attrs `service.name`/env.
- [ ] W3C context propagation gateway -> inventory (verify cross-service trace).
- [ ] Structured JSON logs with trace/span/request IDs.
- [ ] `/healthz` on both; simulation endpoints (`/simulate/errors`, `/simulate/latency`, `/simulate/dependency-failure`).
- [ ] Unit tests for handlers + instrumentation.
- **Gate:** traffic produces a 3-hop trace in Tempo and correlated logs in Loki.

### M2 — Telemetry pipeline (Weeks 3–4)
- [ ] Collector receivers/processors/exporters; scrape config.
- [ ] Prometheus scrapes metrics; verify all required series.
- [ ] Loki + Tempo datasources in Grafana; retention configured + documented.
- [ ] Add instrumentation guide to `docs/`.
- **Gate:** metrics/logs/traces all land in backends from a clean start.

### M3 — Dashboards (Weeks 5–6)
- [ ] Grafana: service health overview (state, rate, error rate, p50/p95/p99, CPU/mem, last-seen).
- [ ] Per-service RED + resource panels; time-range selector.
- [ ] Health-state definition documented (explicit thresholds, not a colored dot).
- [ ] Provisioned dashboards committed as JSON.
- **Gate:** panels populate from generated traffic; health state matches rules.

### M4 — Alerting + error grouping (Weeks 7–8)
- [ ] 5 alert rules + Alertmanager routing to webhook.
- [ ] Incident API webhook with dedup `(fingerprint, startsAt)`.
- [ ] Error fingerprinting + grouping; `/api/errors` + representative logs.
- [ ] Alert lifecycle firing/resolved/acknowledged surfaced.
- **Gate:** Scenario A fires HighErrorRate; duplicates do not create duplicate incidents.

### M5 — Incident management (Weeks 9–10)
- [ ] Postgres schema + migrations.
- [ ] All REST endpoints + validation + consistent errors.
- [ ] State machine + append-only timeline/audit.
- [ ] Auto-create incident from critical alert + manual create.
- [ ] Unit + integration tests.
- **Gate:** full incident lifecycle works via API with preserved timeline.

### M6 — UI + correlation (Weeks 10–11)
- [ ] React UI: service overview, incident list, incident detail with timeline.
- [ ] Deep links: error group -> trace; log -> trace; incident -> Grafana panels.
- [ ] Document any correlation gaps visibly.
- **Gate:** US1–US4 satisfied through UI + Grafana.

### M7 — Failure testing, docs, polish (Weeks 11–12)
- [ ] All 5 scenarios (A–E) scripted + reproducible from clean env.
- [ ] k6 load test + resilience tests (collector restart, backend down, service down).
- [ ] Screenshots for every required view; `docs/incident-response.md` walkthrough.
- [ ] `README` setup/teardown, `docs/troubleshooting.md`.
- **Gate:** Definition of Done (§10) fully checked.

---

## 9. Failure Simulation Scenarios

| Scenario | Trigger | Expected proof |
|----------|---------|----------------|
| A Elevated errors | `simulate-errors.sh` toggles error % | error counter/rate up, alert fires, errors grouped |
| B High latency | `simulate-latency.sh` adds delay | p95/p99 up, latency alert fires, slow span visible |
| C Dependency failure | `simulate-dependency-failure.sh` | failed spans, errors, trace points to `inventory`, health degraded |
| D Service unavailable | stop service / disable health | `up==0`, ServiceDown fires, recovery resolves alert |
| E Recovery/resolution | run A then restore | incident lifecycle + timeline preserved |

Each script documents commands, expected dashboards, and evidence location.

---

## 10. Testing Strategy

- **Unit (JUnit 5):** fingerprint normalization, state-machine validation, API validation,
  timeline event generation, webhook dedup, instrumentation on key paths.
- **Integration (compose):** telemetry export, Prometheus queryability, logs/traces in
  backends, context propagation, webhook accepted + deduped.
- **E2E:** traffic -> panels; trigger alert; open error group + trace; incident note;
  recovery; resolve; audit intact.
- **Resilience:** restart collector, stop backend, stop service, repeated webhooks.
- CI target: `make test` (unit) + `make e2e` (compose, optional in CI).

---

## 11. Definition of Done (mapped)

Every checkbox in the requirement's §15 is covered by milestones above:
M1 (app/health/OTel), M2 (collector routing/Prometheus), M3 (Grafana panels),
M1/M2 (cross-service trace), M2/M4 (logs↔traces), M4 (fingerprints/alerts/failure),
M5 (incident lifecycle/timeline/dedup/recovery), M7 (Docker docs, README, screenshots,
incident notes).

---

## 12. Risks & Mitigations

| Risk | Mitigation |
|------|------------|
| OTel Java agent/exporter version churn | Pin agent + SDK versions; assert expected series in integration test |
| Loki/Tempo cardinality + retention | Bounded queries, retention config, no high-card labels |
| Alert flapping / storms | `for:` windows, grouping, inhibition |
| Webhook duplicate incidents | Unique constraint `(fingerprint, starts_at)` |
| Port conflicts locally | Central `.env` port map, documented |
| Scope creep (React UI) | Keep UI minimal (overview + incidents); Grafana remains primary for telemetry |
| Secrets in telemetry | Collector attribute processor drops auth headers/PII; `.env.example` only |

---

## 13. Resolved Decisions

1. Language: **Java 21 + Spring Boot** (override of spec §11; recorded in §2).
2. DB: **PostgreSQL** (Docker).
3. UI: **React UI + Grafana**.
4. Auth: local-network-only for the demo (no auth in v1); revisit in M7 polish if time allows.

Defaults in §2 apply unless changed.
