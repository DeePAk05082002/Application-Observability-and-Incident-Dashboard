# Application Observability and Incident Dashboard

## 1. Project Overview

### Problem Statement

Modern applications are built from multiple services, APIs, databases,
background workers, and third-party integrations. As these systems grow,
diagnosing production issues becomes increasingly difficult. A single
user-facing failure may originate from a slow database query, an
unavailable dependency, an application exception, a resource bottleneck,
or a failure in communication between services.

In many teams, operational information is scattered across separate
tools. Logs may be stored in one system, metrics in another, and
distributed traces in a third. Engineers must manually correlate
timestamps, service names, request identifiers, and error messages to
understand what happened. This fragmented workflow increases
investigation time, makes it harder to identify the root cause, and can
allow incidents to affect users for longer than necessary.

The goal of this project is to design and implement an **Application
Observability and Incident Dashboard**: a platform that collects,
processes, correlates, and visualizes application logs, metrics, and
distributed traces through a unified operational experience. The
platform should help engineers understand the current health of an
application, detect abnormal behavior, investigate failures, and
reconstruct incidents from detection through resolution.

The system will use **OpenTelemetry** to instrument applications and
standardize telemetry collection, **Prometheus** to store and query
metrics, and **Grafana** to provide dashboards and alert visualization.
A backend service written in **Go or Node.js** will provide
application-specific functionality such as service registration,
alert-rule management, error grouping, incident records, and links
between related telemetry.

This is a portfolio-grade project. It should demonstrate practical
knowledge of observability, distributed systems, backend development,
monitoring, alerting, incident response, and production-oriented
engineering practices.

------------------------------------------------------------------------

## 2. Objectives

The platform must provide a unified way to answer the following
operational questions:

1.  **Is the application healthy?** Show the health and availability of
    each monitored service.
2.  **What changed?** Make it possible to identify when errors, latency,
    traffic, or resource usage began to deviate from normal behavior.
3.  **Where is the problem?** Help engineers narrow an issue down to a
    service, endpoint, dependency, or operation.
4.  **What happened during the incident?** Present related alerts,
    errors, logs, traces, and operator actions in a chronological
    timeline.
5.  **How severe is the issue?** Support severity levels and
    configurable alert conditions.
6.  **Has the issue been resolved?** Track incident acknowledgement,
    investigation, mitigation, and resolution.
7.  **Can the issue be reproduced?** Provide controlled failure
    scenarios that demonstrate how the monitoring and incident workflow
    behaves.

------------------------------------------------------------------------

## 3. Scope and Core Requirements

### 3.1 Telemetry Collection and Instrumentation

The platform must collect the three primary observability signals:

-   **Logs:** Timestamped application events, errors, warnings, and
    diagnostic messages.
-   **Metrics:** Numeric measurements such as request count, error
    count, request duration, CPU usage, and memory usage.
-   **Traces:** End-to-end records of requests as they travel through
    one or more services and dependencies.

Requirements:

-   Include at least one sample application instrumented with
    OpenTelemetry.
-   Use consistent service identity fields, including service name and
    environment.
-   Capture useful request context such as HTTP method, route, status
    code, and trace ID where applicable.
-   Ensure errors and failed requests produce enough context to support
    investigation.
-   Configure telemetry export to the appropriate collection and storage
    components.
-   Document how to add instrumentation to another service.

The sample application should expose realistic endpoints and generate
normal as well as failure traffic. It may include multiple
services---for example, an API service and a downstream worker or
dependency---to demonstrate distributed tracing.

### 3.2 Service Health Overview

Provide a dashboard that summarizes the operational state of monitored
services.

For each service, display:

-   Current health state: healthy, degraded, or unavailable.
-   Request rate and traffic trend.
-   Error rate and failed-request count.
-   Average and percentile latency, including p50, p95, and p99 where
    data is available.
-   CPU and memory usage when host or container metrics are collected.
-   Last telemetry received or last successful health check.
-   Active alerts and incidents associated with the service.

The dashboard should allow an engineer to move from an overall system
view to an individual service view. Health status must be based on
explicit, documented conditions rather than an unexplained visual
indicator.

### 3.3 Metrics and Latency Tracking

Use Prometheus to collect and query application and infrastructure
metrics.

At minimum, capture:

-   Total HTTP requests.
-   Requests grouped by service, route, and status code.
-   HTTP error count and error rate.
-   Request duration histogram.
-   Active requests, if supported by the sample application.
-   Process or container CPU and memory usage, where available.

The dashboard must show traffic and latency over selectable time ranges.
It should distinguish average latency from percentile latency so that
slow outlier requests are not hidden by averages.

The project should define service-level indicators (SLIs), such as:

-   Availability: successful requests divided by total eligible
    requests.
-   Error rate: failed requests divided by total requests.
-   Latency: proportion of requests completed within a defined
    threshold.

A small set of service-level objectives (SLOs) should be configured for
the sample application. For example, the project may define a target
availability and a p95 latency objective. These are demonstration
targets, not claims about a real production service.

### 3.4 Centralized Logs and Error Grouping

The platform must make application logs searchable and useful during
troubleshooting.

Requirements:

-   Capture structured logs with timestamps and severity levels.
-   Include service name, environment, request or correlation ID, and
    trace ID when available.
-   Support filtering by service, severity, time range, and error
    category.
-   Group repeated errors using a stable fingerprint based on useful
    attributes such as exception type, normalized message, and affected
    operation.
-   Show the first-seen time, most-recent time, occurrence count, and
    affected service for each error group.
-   Allow an engineer to inspect representative log entries for a group.

Error grouping should avoid treating every request ID or timestamp as a
unique error. Dynamic values should be normalized where practical so
repeated occurrences of the same underlying problem appear together.

The project must document the chosen log storage and querying approach.
Grafana-compatible log storage, such as Loki, may be added to the stack
if centralized log search is required; Prometheus itself should be used
for metrics rather than as a general-purpose log database.

### 3.5 Distributed Tracing and Telemetry Correlation

Use OpenTelemetry instrumentation and trace context propagation to
connect operations across service boundaries.

Requirements:

-   Generate and propagate trace context between the sample services.
-   Record spans for inbound requests, important internal operations,
    and downstream calls.
-   Capture span status, duration, service identity, and relevant
    attributes.
-   Make it possible to open a trace from a log entry or error group
    when a trace ID is available.
-   Make it possible to navigate from a trace to related logs using the
    same trace ID or correlation fields.
-   Highlight slow spans and failed spans during trace inspection.

The system should demonstrate a complete request path, such as:

`Client -> API Service -> Inventory Service -> Database`

The exact architecture may be smaller, but it must include at least one
cross-service trace to prove context propagation works.

### 3.6 Alert Rules and Notifications

Provide configurable alert rules that detect unhealthy application
behavior.

Include demonstration rules for conditions such as:

-   Error rate exceeding a configured threshold.
-   p95 latency exceeding a configured threshold.
-   A monitored service becoming unavailable.
-   No telemetry or metrics being received for a configured period.
-   Resource usage crossing a configured threshold, if resource metrics
    are available.

Each rule should define:

-   Rule name and description.
-   Target service or metric.
-   Evaluation window and threshold.
-   Severity, such as warning, critical, or informational.
-   Duration for which the condition must hold before firing.
-   Expected response or runbook reference.

Use Prometheus alerting capabilities, such as Prometheus alert rules and
Alertmanager, or a clearly documented equivalent. Notifications may be
delivered to a local demonstration channel, webhook, or development log.
External notification integrations are optional.

Alerts should support a lifecycle that distinguishes firing, resolved,
and acknowledged states where the implementation provides those
concepts. Avoid alert storms by using sensible evaluation windows,
grouping, and repeat-notification settings.

### 3.7 Incident Management and Timeline

When an alert indicates a significant problem, the platform should allow
it to be represented as an incident.

An incident record should include:

-   Unique incident ID.
-   Title and concise description.
-   Affected service or services.
-   Severity and current status.
-   Detection and creation timestamps.
-   Acknowledged-by and acknowledged-at details, when available.
-   Related alert IDs, error groups, and trace IDs.
-   Investigation notes and actions taken.
-   Resolution summary and resolved timestamp.

Support a basic incident lifecycle:

`Detected -> Acknowledged -> Investigating -> Mitigated -> Resolved`

The incident timeline must present important events in chronological
order, including alert creation, status changes, notes, linked errors,
and resolution. The timeline should preserve an audit history rather
than silently overwriting previous state.

For the portfolio demonstration, incident creation may be triggered
automatically from a critical alert or manually by an operator. The
chosen behavior must be documented.

### 3.8 Incident Investigation Workflow

An engineer should be able to investigate an incident without manually
searching unrelated tools.

A typical workflow should be:

1.  Open the service-health dashboard and identify a degraded service.
2.  Open the active alert and review the triggering metric and
    evaluation window.
3.  Open the associated incident and inspect its timeline.
4.  Review the error groups that increased during the incident.
5.  Open representative logs and follow their trace IDs.
6.  Inspect the distributed trace to identify the slow or failing
    operation.
7.  Record investigation notes and mitigation actions.
8.  Verify recovery using service health, error rate, and latency
    metrics.
9.  Resolve the incident with a short resolution summary.

The interface should provide direct links between related records
wherever identifiers are available. If automatic correlation is not
possible for a particular record, the limitation should be visible and
documented.

------------------------------------------------------------------------

## 4. Functional Requirements

The completed system must satisfy the following functional requirements.

  -----------------------------------------------------------------------
  ID                      Requirement             Expected behavior
  ----------------------- ----------------------- -----------------------
  FR-01                   Telemetry ingestion     Receive logs, metrics,
                                                  and traces from the
                                                  instrumented sample
                                                  application.

  FR-02                   Service overview        Display the health and
                                                  key operational metrics
                                                  of each monitored
                                                  service.

  FR-03                   Metric visualization    Display request volume,
                                                  error rate, and latency
                                                  over time.

  FR-04                   Log search              Allow logs to be
                                                  filtered by service,
                                                  severity, time range,
                                                  and trace ID.

  FR-05                   Error grouping          Aggregate repeated
                                                  errors into groups with
                                                  counts and
                                                  first/last-seen times.

  FR-06                   Trace inspection        Display distributed
                                                  traces, spans,
                                                  durations, and
                                                  failures.

  FR-07                   Telemetry correlation   Link logs, traces,
                                                  errors, alerts, and
                                                  incidents using shared
                                                  identifiers.

  FR-08                   Alert configuration     Define and maintain
                                                  threshold-based alert
                                                  rules.

  FR-09                   Alert evaluation        Detect when configured
                                                  conditions are met and
                                                  when they recover.

  FR-10                   Incident creation       Create an incident from
                                                  a critical alert or an
                                                  operator action.

  FR-11                   Incident lifecycle      Track acknowledgement,
                                                  investigation,
                                                  mitigation, and
                                                  resolution.

  FR-12                   Incident timeline       Record and display
                                                  incident events in
                                                  chronological order.

  FR-13                   Audit history           Preserve status
                                                  changes, notes, and
                                                  operator actions.

  FR-14                   Failure simulation      Provide controlled ways
                                                  to generate errors,
                                                  latency, and service
                                                  unavailability.

  FR-15                   Reproducible setup      Allow the complete
                                                  demonstration
                                                  environment to be
                                                  started using
                                                  documented steps.
  -----------------------------------------------------------------------

------------------------------------------------------------------------

## 5. Non-Functional Requirements

### Reliability

-   Telemetry collection should tolerate temporary application or
    collector interruptions where supported by the chosen components.
-   A failure in the dashboard should not cause the monitored
    application to fail.
-   The sample application should continue to operate if an optional
    dashboard component is unavailable, subject to the configured
    telemetry exporter behavior.

### Performance

-   Dashboards should remain usable under the expected load of the local
    demonstration environment.
-   Metric queries and log searches should use bounded time ranges and
    appropriate filters.
-   Telemetry processing should avoid unnecessary high-cardinality
    labels, such as unique user IDs or request IDs in Prometheus metric
    labels.

### Scalability

-   Services should be independently instrumentable and identifiable.
-   The design should allow additional services to be added without
    redesigning the entire platform.
-   Telemetry collection, storage, and visualization should have clear
    component boundaries.

### Security

-   Do not include credentials, API keys, or secrets in logs, traces,
    screenshots, or source control.
-   Restrict access to administrative functions where authentication is
    implemented.
-   Avoid collecting sensitive request payloads or personal data in
    telemetry.
-   Document exposed ports and local development credentials.

### Maintainability

-   Store infrastructure and alert configuration as version-controlled
    files wherever practical.
-   Use clear service names, metric names, log fields, and trace
    attributes.
-   Include setup instructions, architecture documentation, and
    troubleshooting notes.
-   Keep the sample application and observability configuration easy to
    run locally.

### Data Retention

-   Define local retention settings for metrics, logs, and traces.
-   Document that retention is a demonstration configuration and may
    need adjustment for production workloads.
-   Ensure old telemetry can be removed or rotated according to the
    configured policy.

------------------------------------------------------------------------

## 6. Proposed Architecture

The implementation should separate the monitored application, telemetry
pipeline, storage, dashboard, and incident-management API.

### 6.1 Main Components

1.  **Sample Application (Go or Node.js)**
    -   Exposes HTTP endpoints.
    -   Generates structured logs and application metrics.
    -   Uses OpenTelemetry SDKs for traces and instrumentation.
    -   Includes controlled failure and latency simulation endpoints.
2.  **OpenTelemetry Collector**
    -   Receives telemetry using OTLP.
    -   Processes and batches telemetry.
    -   Exports traces, metrics, and logs to their configured backends.
    -   Keeps application instrumentation independent of
        backend-specific exporters where possible.
3.  **Prometheus**
    -   Scrapes or receives supported metrics.
    -   Stores time-series metrics.
    -   Evaluates configured alert rules.
4.  **Grafana**
    -   Provides service-health dashboards.
    -   Visualizes request rate, error rate, latency, and resource
        usage.
    -   Displays alert status and, when configured, logs and traces from
        compatible data sources.
5.  **Trace Backend**
    -   Stores and serves distributed traces.
    -   Grafana Tempo is a suitable option for a self-hosted
        demonstration.
6.  **Log Backend**
    -   Stores and indexes searchable application logs.
    -   Grafana Loki is a suitable option for a Grafana-centered
        implementation.
7.  **Incident Management API (Go or Node.js)**
    -   Manages incident records, status transitions, notes, and audit
        events.
    -   Stores application-specific incident data in a database such as
        PostgreSQL or SQLite.
    -   Exposes APIs for the dashboard or a lightweight frontend.
    -   Associates incidents with alert labels, error fingerprints, and
        trace IDs.
8.  **Dashboard / User Interface**
    -   Presents the service overview and incident list.
    -   Provides incident detail pages and investigation links.
    -   May be implemented as a small web frontend or primarily through
        Grafana dashboards, with a separate incident API interface.

### 6.2 High-Level Data Flow

``` text
                    +----------------------+
                    |   Sample Application |
                    |     Go / Node.js     |
                    +----------+-----------+
                               |
                    OpenTelemetry SDK
                               |
                             OTLP
                               |
                    +----------v-----------+
                    | OpenTelemetry        |
                    | Collector            |
                    +---+---------+--------+
                        |         |
             +----------+         +------------------+
             |                                       |
      +------v------+                         +------v------+
      | Metrics     |                         | Traces      |
      | Prometheus  |                         | Tempo       |
      +------+------+\                        +------+------+
             |        \                              |
             |         \                      +-----v------+
      +------v------+   \                     | Logs       |
      | Alert Rules |    +-------------------->| Loki       |
      | Alertmanager|                          +-----+------+
      +------+------+\                               |
             |       \                               |
             |        +------------------------------+
             |                       |
      +------v-----------------------v------+
      |              Grafana                |
      | Dashboards, alerts, logs and traces |
      +------------------+------------------+
                         |
                Links / alert events
                         |
               +---------v----------+
               | Incident Management|
               | API + Database     |
               +--------------------+
```

This diagram is a logical view. The final implementation may use
different exporters or ingestion paths depending on the selected
OpenTelemetry Collector configuration and backend capabilities. The
README must document the actual data flow used.

------------------------------------------------------------------------

## 7. Suggested API Design

If an incident-management backend is implemented, expose a small,
well-defined REST API.

  ----------------------------------------------------------------------------------------
  Method                  Endpoint                                 Purpose
  ----------------------- ---------------------------------------- -----------------------
  GET                     `/api/services`                          List monitored services
                                                                   and their summarized
                                                                   health.

  GET                     `/api/services/{serviceId}`              Get service details and
                                                                   associated incidents.

  GET                     `/api/alerts`                            List active and
                                                                   historical alerts.

  GET                     `/api/incidents`                         List incidents with
                                                                   optional status and
                                                                   severity filters.

  POST                    `/api/incidents`                         Create an incident
                                                                   manually or from an
                                                                   alert event.

  GET                     `/api/incidents/{incidentId}`            Retrieve incident
                                                                   details.

  PATCH                   `/api/incidents/{incidentId}`            Update status,
                                                                   severity, or assigned
                                                                   owner.

  POST                    `/api/incidents/{incidentId}/notes`      Add an investigation
                                                                   note.

  GET                     `/api/incidents/{incidentId}/timeline`   Retrieve the
                                                                   chronological incident
                                                                   timeline.

  GET                     `/api/errors`                            List grouped
                                                                   application errors.

  GET                     `/api/errors/{fingerprint}`              Retrieve an error group
                                                                   and its metadata.
  ----------------------------------------------------------------------------------------

The API should validate input, return consistent error responses, and
use appropriate HTTP status codes. Alert webhooks should be
authenticated or restricted to the local development network. Repeated
webhook deliveries must not create duplicate incidents.

------------------------------------------------------------------------

## 8. Data Model

A simple relational model can support the incident-management
functionality.

### Service

-   `id`
-   `name`
-   `environment`
-   `description`
-   `created_at`
-   `updated_at`

### Alert

-   `id`
-   `fingerprint` or external alert identifier
-   `name`
-   `service_id`
-   `severity`
-   `status`
-   `starts_at`
-   `ends_at`
-   `labels`
-   `annotations`

### Incident

-   `id`
-   `title`
-   `description`
-   `severity`
-   `status`
-   `created_at`
-   `acknowledged_at`
-   `resolved_at`
-   `assigned_to`
-   `resolution_summary`

### Incident Event

-   `id`
-   `incident_id`
-   `event_type`
-   `message`
-   `actor`
-   `metadata`
-   `created_at`

### Error Group

-   `fingerprint`
-   `service_id`
-   `error_type`
-   `normalized_message`
-   `first_seen_at`
-   `last_seen_at`
-   `occurrence_count`

### Telemetry References

Where appropriate, store references rather than copying large telemetry
payloads:

-   `incident_id`
-   `trace_id`
-   `log_query` or log reference
-   `error_fingerprint`
-   `alert_id`

The telemetry backends remain the source of truth for full log and trace
data. The incident database stores metadata and links needed for
investigation.

------------------------------------------------------------------------

## 9. Failure Simulation and Demonstration Scenarios

The repository must include a repeatable way to simulate failures. These
scenarios are essential to proving that the platform works rather than
merely displaying static dashboards.

### Scenario A: Elevated Error Rate

-   Send normal requests to establish baseline traffic.
-   Enable a controlled application mode that returns server errors for
    a configurable percentage of requests.
-   Verify that the error counter and error-rate panel increase.
-   Verify that the configured alert fires after its evaluation period.
-   Confirm that related errors are grouped and can be inspected.

### Scenario B: High Latency

-   Enable a configurable delay in one endpoint or downstream operation.
-   Generate requests while the delay is active.
-   Verify that request-duration histograms and p95/p99 latency change.
-   Confirm that the latency alert fires if the threshold is exceeded.
-   Inspect a trace and identify the slow span.

### Scenario C: Downstream Dependency Failure

-   Make a downstream service or simulated dependency unavailable.
-   Send requests through the API service.
-   Verify that failed spans and application errors are recorded.
-   Follow the trace to identify the failing dependency.
-   Confirm that the service-health view reflects the failure.

### Scenario D: Service Unavailability

-   Stop the sample service or disable its health endpoint.
-   Verify that the service is marked unavailable or that a target-down
    alert fires.
-   Confirm that the alert appears in the dashboard.
-   Restore the service and verify that the alert resolves.

### Scenario E: Recovery and Incident Resolution

-   Trigger one of the critical scenarios.
-   Create or automatically generate an incident.
-   Acknowledge the incident and add investigation notes.
-   Restore normal behavior.
-   Verify that metrics return toward baseline and the alert resolves.
-   Resolve the incident with a summary.
-   Confirm that the incident timeline retains all events.

Every scenario should include commands or steps to reproduce it,
expected dashboard behavior, and screenshots or recorded evidence.

------------------------------------------------------------------------

## 10. User Stories and Acceptance Criteria

### User Story 1: View application health

**As an** on-call engineer, **I want** to see the health of all
monitored services in one place, **so that** I can quickly identify
which component needs attention.

Acceptance criteria: - All configured sample services appear in the
overview. - Each service displays a health state and key metrics. - A
degraded or unavailable service is visually distinguishable. - Selecting
a service opens its detailed metrics and related incidents.

### User Story 2: Investigate an error

**As an** application developer, **I want** repeated errors grouped
together with access to their logs and traces, **so that** I can
identify the underlying cause without manually correlating unrelated
records.

Acceptance criteria: - Repeated instances of the same normalized error
share a fingerprint. - The error group displays occurrence count and
first/last-seen times. - A representative log entry can be opened. - A
trace can be opened when a trace ID is available.

### User Story 3: Detect abnormal latency

**As an** on-call engineer, **I want** to monitor percentile latency and
receive an alert when it exceeds a defined threshold, **so that** I can
investigate performance degradation before it becomes a prolonged
incident.

Acceptance criteria: - The dashboard displays latency over time. - A
configured latency rule evaluates over its documented window. - The
alert fires when the test scenario exceeds the threshold. - The alert
returns to resolved after the condition clears.

### User Story 4: Manage an incident

**As an** incident responder, **I want** to record status changes and
investigation notes, **so that** the team has a reliable history of what
happened and how the issue was resolved.

Acceptance criteria: - An incident can be created from a critical alert
or manually. - The incident supports the documented lifecycle. - Status
changes and notes appear in a chronological timeline. - A resolved
incident includes a resolution summary and timestamp.

### User Story 5: Reproduce an incident

**As a** reviewer or developer, **I want** documented failure
simulations, **so that** I can verify the observability workflow
locally.

Acceptance criteria: - The repository contains repeatable failure
scenarios. - Each scenario describes the expected metrics, logs, traces,
and alerts. - The documented steps work in a clean local environment. -
Screenshots demonstrate the resulting dashboards and incident records.

------------------------------------------------------------------------

## 11. Technology Stack

### Required technologies

  -----------------------------------------------------------------------
  Technology                          Responsibility
  ----------------------------------- -----------------------------------
  Go or Node.js                       Sample application and
                                      incident-management backend

  OpenTelemetry                       Application instrumentation and
                                      telemetry standardization

  OpenTelemetry Collector             Telemetry receiving, processing,
                                      and exporting

  Prometheus                          Metrics storage, querying, and
                                      alert-rule evaluation

  Grafana                             Dashboards and unified telemetry
                                      visualization

  Docker                              Reproducible local environment and
                                      service orchestration
  -----------------------------------------------------------------------

### Recommended supporting technologies

  -----------------------------------------------------------------------
  Technology                          Suggested use
  ----------------------------------- -----------------------------------
  Grafana Loki                        Centralized log storage and
                                      querying

  Grafana Tempo                       Distributed trace storage

  Alertmanager                        Alert grouping, routing, and
                                      notification handling

  PostgreSQL                          Incident records, notes, and audit
                                      events

  Docker Compose                      Starting the complete local
                                      observability stack

  React or a simple server-rendered   Optional incident-management
  UI                                  interface

  k6, hey, or a small load generator  Generating repeatable request
                                      traffic
  -----------------------------------------------------------------------

The supporting technologies are recommendations. Keep the first
implementation focused and avoid adding components that do not
contribute to a demonstrable requirement.

------------------------------------------------------------------------

## 12. Implementation Plan

The expected implementation period is **8--12 weeks**, depending on
experience and the amount of frontend work.

  ------------------------------------------------------------------------
  Phase                                     Duration Deliverables
  --------------------- ---------------------------- ---------------------
  1\. Requirements and                        Week 1 Architecture diagram,
  architecture                                       service boundaries,
                                                     telemetry plan,
                                                     repository structure

  2\. Sample                              Weeks 2--3 Go or Node.js
  application                                        application, health
                                                     endpoint, structured
                                                     logs, OpenTelemetry
                                                     instrumentation

  3\. Telemetry                           Weeks 3--4 OpenTelemetry
  pipeline                                           Collector,
                                                     Prometheus, trace
                                                     backend, log backend

  4\. Dashboards and                      Weeks 5--6 Service-health
  metrics                                            dashboard,
                                                     traffic/error panels,
                                                     latency tracking,
                                                     resource panels

  5\. Alerting and                        Weeks 7--8 Alert rules, alert
  error grouping                                     routing, error
                                                     fingerprints, error
                                                     investigation
                                                     workflow

  6\. Incident                           Weeks 9--10 Incident API,
  management                                         persistence,
                                                     lifecycle, timeline,
                                                     audit records

  7\. Failure testing                   Weeks 11--12 Failure simulations,
  and polish                                         end-to-end
                                                     validation,
                                                     screenshots,
                                                     documentation, demo
  ------------------------------------------------------------------------

A smaller implementation can combine phases and use Grafana as the
primary interface. A more complete implementation can add a dedicated
incident-management UI and stronger alert-to-incident automation.

------------------------------------------------------------------------

## 13. Testing Strategy

Testing must cover both application behavior and the observability
workflow.

### Unit tests

-   Test error fingerprint generation and normalization.
-   Test incident status-transition validation.
-   Test incident creation and timeline event generation.
-   Test API validation and error responses.
-   Test metric and log instrumentation for important code paths.

### Integration tests

-   Verify that the sample application exports telemetry.
-   Verify that Prometheus can query expected metrics.
-   Verify that logs and traces reach their configured backends.
-   Verify that trace context propagates across service boundaries.
-   Verify that an alert webhook is accepted and processed.
-   Verify that duplicate alert deliveries do not create duplicate
    incidents.

### End-to-end tests

-   Generate traffic and confirm dashboard panels populate.
-   Trigger an error-rate or latency condition and confirm the alert
    fires.
-   Open the related error group and trace.
-   Create or inspect the incident and add a timeline note.
-   Restore normal operation and confirm recovery is visible.
-   Resolve the incident and verify that its audit history remains
    available.

### Resilience tests

-   Restart the collector and observe recovery behavior.
-   Temporarily stop a telemetry backend and document the effect.
-   Stop a monitored service and verify that unavailability is detected.
-   Send repeated alert events and verify deduplication behavior.

------------------------------------------------------------------------

## 14. Repository and GitHub Deliverables

The GitHub repository should make it easy for another engineer to
understand, run, and verify the project.

Suggested structure:

``` text
application-observability-dashboard/
├── app/
│   ├── cmd/
│   ├── internal/
│   ├── instrumentation/
│   └── tests/
├── incident-api/
│   ├── handlers/
│   ├── models/
│   ├── services/
│   └── tests/
├── observability/
│   ├── otel-collector/
│   │   └── config.yaml
│   ├── prometheus/
│   │   ├── prometheus.yml
│   │   └── alerts.yml
│   ├── grafana/
│   │   ├── dashboards/
│   │   └── provisioning/
│   ├── loki/
│   └── tempo/
├── dashboards/
│   └── screenshots/
├── scripts/
│   ├── generate-traffic.sh
│   ├── simulate-errors.sh
│   ├── simulate-latency.sh
│   └── simulate-dependency-failure.sh
├── docs/
│   ├── architecture.md
│   ├── incident-response.md
│   └── troubleshooting.md
├── docker-compose.yml
├── .env.example
├── Makefile
└── README.md
```

The exact structure may change with the chosen language and
architecture.

### Mandatory GitHub proof

The repository must include:

1.  **Sample monitored application** --- working source code with
    OpenTelemetry instrumentation.
2.  **Observability configuration** --- collector, Prometheus, trace/log
    backend, and Grafana configuration.
3.  **Alert configuration** --- version-controlled rules with
    explanations of thresholds and evaluation windows.
4.  **Failure simulation** --- scripts or documented commands for
    errors, latency, and service failure.
5.  **Dashboard screenshots** --- service health, latency, error rate,
    logs, traces, and alert state.
6.  **Incident-response notes** --- at least one documented incident
    from detection through resolution.
7.  **Architecture documentation** --- component responsibilities and
    telemetry data flow.
8.  **Setup instructions** --- prerequisites and commands to run the
    complete environment locally.
9.  **Test evidence** --- unit, integration, or end-to-end test results.
10. **Demo walkthrough** --- a short sequence showing how a failure is
    detected and investigated.

Do not commit real secrets, production logs, personal data, or
credentials. Use synthetic traffic and sample data for screenshots.

------------------------------------------------------------------------

## 15. Definition of Done

The project is considered complete when all of the following are true:

-   [ ] The sample application runs locally and exposes a health
    endpoint.
-   [ ] OpenTelemetry instrumentation exports useful logs, metrics, and
    traces.
-   [ ] The collector routes telemetry to the configured backends.
-   [ ] Prometheus stores and exposes the required application metrics.
-   [ ] Grafana displays service health, request rate, error rate, and
    latency.
-   [ ] At least one distributed trace crosses a service boundary.
-   [ ] Logs can be searched and related to traces using trace context.
-   [ ] Repeated errors are grouped using a stable fingerprint.
-   [ ] At least three meaningful alert rules are configured and tested.
-   [ ] A controlled failure causes the expected alert to fire.
-   [ ] An incident can be created, acknowledged, investigated, and
    resolved.
-   [ ] The incident timeline preserves status changes and investigation
    notes.
-   [ ] Duplicate alert delivery is handled safely.
-   [ ] Recovery is visible in the metrics and alert state.
-   [ ] Docker-based setup and teardown instructions work.
-   [ ] README, architecture notes, screenshots, and incident-response
    notes are included.

------------------------------------------------------------------------

## 16. Expected Final Outcome

The final deliverable should be a working, locally reproducible
observability platform---not just a collection of Grafana screenshots.

A reviewer should be able to clone the repository, start the services,
generate traffic, simulate a failure, and follow the complete
operational workflow:

**Application behavior -\> Telemetry collection -\> Metrics/logs/traces
-\> Alert detection -\> Incident creation -\> Investigation -\> Recovery
-\> Resolution**

The project should demonstrate that the developer understands how
observability signals complement one another:

-   Metrics reveal **that** something is wrong.
-   Logs provide details about **what** happened.
-   Traces help explain **where and why** a request became slow or
    failed.
-   Alerts notify the team when defined conditions are met.
-   Incident records preserve **how the team responded and resolved the
    issue**.

A successful implementation will provide strong portfolio evidence of
backend engineering, instrumentation, monitoring, distributed tracing,
alerting, incident management, testing, and operational thinking.

------------------------------------------------------------------------

## 17. Optional Advanced Enhancements

These features are not required for the initial release, but can make
the project more impressive after the core workflow is reliable:

-   **SLO and error-budget dashboard:** Track rolling availability and
    latency objectives.
-   **Alert deduplication and correlation:** Combine related alerts into
    a single incident.
-   **Dependency map:** Visualize service-to-service calls and highlight
    unhealthy dependencies.
-   **Anomaly detection:** Compare current metrics with a simple
    historical baseline.
-   **Runbook links:** Attach troubleshooting steps to alert rules and
    incident types.
-   **Incident ownership:** Assign incidents to responders and track
    ownership changes.
-   **Deployment annotations:** Mark deployments on latency and
    error-rate graphs to help correlate regressions.
-   **Role-based access control:** Separate read-only dashboard users
    from incident operators.
-   **Retention and cost visibility:** Estimate telemetry volume and
    demonstrate sampling or retention trade-offs.
-   **Load testing:** Generate controlled traffic and document how the
    stack behaves as request volume increases.

These enhancements should be added only after the required
telemetry-to-incident workflow is complete.

---

## Addendum: Accepted Project Decisions

This section records implementation decisions agreed during design that
supersede or clarify the baseline requirements above. The original
problem statement is preserved verbatim above.

| Area | Baseline Requirement | Accepted Decision |
|---|---|---|
| Backend language | Go or Node.js (§11) | **Java 21 + Spring Boot 3.3.5** for both the sample application (`gateway`, `inventory`) and `incident-api`. |
| Incident datastore | PostgreSQL or SQLite (§11) | **PostgreSQL 16** (Docker), managed with Flyway migrations. |
| Telemetry pipeline | OpenTelemetry Collector, Prometheus, Grafana, Loki, Tempo | Retained. Application metrics are scraped directly from `/actuator/prometheus`; traces use the OpenTelemetry Java SDK and export via OTLP/gRPC through the Collector to Tempo; structured JSON logs are shipped from stdout to Loki by Promtail; container CPU/memory metrics use the Collector `docker_stats` receiver exposed on its Prometheus exporter. |
| Authentication | Not required for local demo scope | No user authentication. The Alertmanager webhook uses a shared token (default `dev-webhook-token` for local development) accepted as either `Authorization: Bearer` or `X-Webhook-Token`; local Alertmanager config sends Bearer. |
| Error ingestion | Log-derived error grouping | Added `POST /api/errors/ingest` to support explicit error-group ingestion in addition to log-based grouping. |
| Incident schema | Baseline §8 data model | Added `error_groups.sample_trace_id` and a uniqueness constraint on `incident_links (incident_id, alert_id)` for idempotent alert linking. |
| Container metrics | cAdvisor | Replaced cAdvisor with the OTel Collector `docker_stats` receiver (Docker Engine API → Prometheus exporter on `:8889`) so container resource metrics work with both overlay2 and containerd image stores. |
| Webhook lifecycle | Alerts notify and reference incidents | Firing CRITICAL alerts auto-create an incident when no open incident exists; repeated deliveries are deduplicated; resolved alerts append timeline events but do not auto-resolve incidents. |

See `docs/hld.md`, `docs/lld.md`, and `docs/implementation-plan.md` for the
detailed design derived from these requirements.
