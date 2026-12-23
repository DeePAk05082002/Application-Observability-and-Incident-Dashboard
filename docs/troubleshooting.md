# Troubleshooting Guide

## Quick checks

```bash
docker compose ps
docker compose logs --tail=100 <service>
./scripts/verify-stack.sh
```
Loki and Tempo can take ~30–60 seconds after first start to report ready; `verify-stack.sh`
retries for up to ~25 seconds per endpoint. If they are still not ready, inspect their logs.

---

## Ports already in use

Default host ports are listed in `.env.example`. If a port is taken (e.g. 5432 or 3000),
copy `.env.example` to `.env` and change `POSTGRES_PORT`, `GRAFANA_PORT`, etc. Compose
publishes the configured host port; internal service-to-service URLs are unchanged.

For the Grafana link shown by the UI, rebuild the UI with the matching URL if you change
the Grafana host port:
```bash
docker compose build --build-arg VITE_GRAFANA_URL=http://localhost:<port> ui
# or set it via docker-compose.yml/ui build args
```

---

## `make up` / build problems

- **No `.env`**: `make up` creates one from `.env.example` automatically.
- **Docker build cannot reach Maven/npm registry**: ensure internet access; retry
  `docker compose build`. Maven dependencies are downloaded inside the build container.
- **Maven wrapper fails locally (`./mvnw`)**: requires Java 21 on `PATH` (or `JAVA_HOME`).
  The Docker builds use `maven:3.9.9-eclipse-temurin-21` and do not depend on local Java.
- **compose dependency cycle or invalid config**: run `docker compose config --quiet`.

---

## Application health / startup

- **incident-api restarts or unhealthy**: check Postgres health (`docker compose ps postgres`)
  and logs (`docker compose logs incident-api`). Flyway migrations run at startup; if the
  Postgres volume has an incompatible old schema, reset with `make reset` (deletes data).
- **gateway returns 503 on `/api/checkout`**: normal if `dependency-failure` simulation is
  enabled or SKU is `FAIL`; reset with `make reset-simulation`.
- **Inventory calls failing in compose**: verify `INVENTORY_BASE_URL=http://inventory:8081`
  (set by compose) and that the inventory container is healthy.
- **Healthcheck `wget` fails**: app images include BusyBox `wget`; check `/actuator/health`
  from inside the container with `docker compose exec gateway wget -qO- http://localhost:8080/actuator/health`.

---

## Metrics / Prometheus

- Check targets at http://localhost:9090/targets. All jobs (`gateway`, `inventory`,
  `incident-api`, `otel-collector`) should be `UP`.
- App metrics are exposed on `/actuator/prometheus`. `app_*` series appear only after traffic
  (except active requests gauge); generate traffic with `make traffic`.
- Container metrics require the Collector `docker_stats` receiver:
  - It needs `/var/run/docker.sock` mounted read-only and Docker API version ≥ 1.40
    (`api_version: "1.41"` is configured; old Docker engines can lower it).
  - The collector must run as root in compose (`user: "0:0"`) to read the Docker socket.
  - Only images matching `observability-(gateway|inventory|incident-api)` are included.
  - If `container_cpu_utilization_ratio` is missing, check `docker compose logs otel-collector`
    for "Failed to start component" or Docker API errors.
- Do not add high-cardinality labels (request/user/trace IDs) to Prometheus metrics.

---

## Logs / Loki

- Promtail discovers containers through the Docker socket and filters:
  - compose project label `com.docker.compose.project=observability` (top-level compose `name`)
  - compose service in `gateway|inventory|incident-api`
- Check Promtail targets at http://localhost:9080/targets (not published to host by default;
  inspect logs with `docker compose logs promtail`).
- Query in Grafana Explore with Loki datasource: `{service="gateway"} | json`.
- If logs aren't parsed into labels, verify the app writes JSON with `service`, `env`,
  `level` and that `docker compose logs gateway --tail=1` shows JSON.
- Loki readiness can lag ~30s; `/ready` returns 503 until the ring is active.

---

## Traces / Tempo

- Verify `OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector:4317` on gateway/inventory and
  `OTEL_TRACING_ENABLED=true`.
- Check Collector logs for export errors to `tempo:4317`; check
  http://localhost:3200/ready returns `ready`.
- Query `http://localhost:3200/api/search?tags=service.name%3Dgateway&limit=5` or use
  Grafana Explore with the Tempo datasource.
- If spans show `HTTP GET /actuator/health` noise, that's Prometheus/health probes being
  traced; filter by route or operation in Grafana/Tempo.
- The Collector drops sensitive headers (`authorization`, `cookie`, `x-webhook-token`,
  `set-cookie`); if you need to debug headers, do it before export, not in Tempo.

---

## Grafana

- Default login: `admin` / `admin` (override with `GRAFANA_ADMIN_USER` /
  `GRAFANA_ADMIN_PASSWORD` in `.env`).
- Datasources are provisioned from `observability/grafana/provisioning/datasources`.
  Check http://localhost:3000/connections or:
  ```bash
  curl -u admin:admin http://localhost:3000/api/datasources/uid/prometheus/health
  curl -u admin:admin http://localhost:3000/api/datasources/uid/loki/health
  ```
  Tempo health returns `404 Method not implemented` by design (Tempo has no health endpoint
  for Grafana's datasource health check); querying traces still works.
- Dashboard `Application Observability — Overview` UID `obs-overview` is provisioned from
  `observability/grafana/dashboards/obs-overview.json`.
- If a newly edited dashboard JSON does not appear, wait up to 30s (provisioning update
  interval) or restart Grafana. Dashboard provisioning is read-only from the bind mount;
  use `allowUiUpdates` only for temporary edits.

---

## Alerting / incident API

- **Alerts not firing**: confirm both error injection (`GET http://localhost:8080/simulate/state`)
  and traffic (`make traffic`); rules have `for:` windows (2m error rate, 5m latency, 1m down,
  5m no telemetry, 10m memory). Check http://localhost:9090/alerts and /rules.
- **401 UNAUTHORIZED webhook**: Alertmanager sends `Authorization: Bearer <token>` from
  `observability/alertmanager/alertmanager.yml`; incident-api compares against
  `WEBHOOK_TOKEN` in `.env` (default `dev-webhook-token`). Keep both in sync. You can also
  test manually:
  ```bash
  curl -s -X POST http://localhost:8082/api/webhooks/alertmanager \
    -H 'Content-Type: application/json' \
    -H 'Authorization: Bearer dev-webhook-token' \
    -d '{"alerts":[]}'
  ```
- **Duplicate incidents**: not expected; dedup is on `(fingerprint, starts_at)`, and only one
  open incident per service is auto-created. Check `GET /api/alerts` and logs for webhook
  delivery counts.
- **Incident patch returns 409/422**: 409 = illegal state transition (follow
  `detected -> acknowledged -> investigating -> {mitigated, resolved}`); 422 = resolving
  without `resolutionSummary` or invalid input.
- **Service health shows DEGRADED/UNAVAILABLE unexpectedly**: check Prometheus `up`,
  firing alerts, error rate and p95 directly; values come from `PROMETHEUS_URL`.
  `incident-api` tolerates Prometheus being down (metrics fields become null / health
  falls back to alert state).

---

## UI

- UI is served on http://localhost:8088 and proxies `/api/*` to `incident-api:8082` via nginx.
- If `/api` calls fail, check `docker compose logs ui incident-api` and confirm the UI
  container can resolve `incident-api`.
- Deep links to Grafana use `VITE_GRAFANA_URL` (default `http://localhost:3000`), baked in at
  image build time. The UI HTML/JS is static; restarting incident-api is not required after
  UI changes—rebuild the `ui` image.

---

## Clean reset

```bash
make reset          # docker compose down -v --remove-orphans (deletes Postgres/Loki/Tempo/Grafana data)
make up             # rebuild + start fresh
```
