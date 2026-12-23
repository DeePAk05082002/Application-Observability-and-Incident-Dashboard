# Demo Evidence / Screenshots

Screenshots captured from the running local stack (Docker Compose project `observability`)
after exercising traffic, failure injection, alerts, and incident workflow scenarios.

| File | Shows |
|------|-------|
| `grafana-overview.png` | Grafana dashboard `Application Observability — Overview` (`obs-overview`) with RED metrics, latency percentiles, dependency calls, container CPU/memory, Loki logs, Tempo traces, and alert history. |
| `tempo-trace.png` | Cross-service trace in Grafana Explore/Tempo: `gateway` SERVER `HTTP POST /api/checkout` → `gateway` CLIENT `inventory.reserve` → `inventory` SERVER `HTTP POST /inventory/reserve` → `inventory` INTERNAL `db.query`. |
| `ui-services.png` | React UI service health overview (`http://localhost:8088`). |
| `ui-incident-detail.png` | Incident detail with status, assignment, resolution summary, linked alert, notes, and append-only timeline. |
| `ui-errors.png` | Grouped errors with normalized messages, occurrence counts, and sample trace links. |
| `ui-alerts.png` | Alert history delivered by Alertmanager (deduplicated by fingerprint + start time). |
| `prometheus-rules.png` | Prometheus `application-observability` rule group (HighErrorRate, HighLatencyP95, ServiceDown, NoTelemetry, HighMemory). |

Reproduce with `make up`, `./scripts/generate-traffic.sh`, then follow
`docs/incident-response.md` Scenarios A–E. Re-capture UI screenshots with any browser or
headless Chrome; Grafana screenshots require logging in as `admin`/`admin` (local demo
defaults).
