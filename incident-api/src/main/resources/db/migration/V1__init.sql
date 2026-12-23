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
  event_type  TEXT NOT NULL,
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
