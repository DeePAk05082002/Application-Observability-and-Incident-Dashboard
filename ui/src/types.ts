export interface ServiceSummary {
  id: string;
  name: string;
  environment: string;
  description?: string | null;
  health: 'HEALTHY' | 'DEGRADED' | 'UNAVAILABLE' | string;
  activeAlerts: number;
  openIncidents: number;
  lastTelemetryAt?: string | null;
  errorRate?: number | null;
  p95LatencySeconds?: number | null;
  available?: boolean | null;
}

export interface AlertEntity {
  id: string;
  fingerprint: string;
  name: string;
  serviceId?: string | null;
  severity: string;
  status: string;
  startsAt: string;
  endsAt?: string | null;
  labels: Record<string, unknown>;
  annotations: Record<string, unknown>;
}

export interface IncidentEntity {
  id: string;
  title: string;
  description?: string | null;
  severity: string;
  status: string;
  serviceId?: string | null;
  createdAt: string;
  acknowledgedAt?: string | null;
  acknowledgedBy?: string | null;
  resolvedAt?: string | null;
  assignedTo?: string | null;
  resolutionSummary?: string | null;
}

export interface IncidentEventEntity {
  id: number;
  incidentId: string;
  eventType: string;
  message: string;
  actor?: string | null;
  metadata: Record<string, unknown>;
  createdAt: string;
}

export interface IncidentLinkEntity {
  id: number;
  incidentId: string;
  traceId?: string | null;
  logQuery?: string | null;
  errorFingerprint?: string | null;
  alertId?: string | null;
}

export interface ErrorGroupEntity {
  fingerprint: string;
  serviceId?: string | null;
  errorType: string;
  normalizedMessage: string;
  firstSeenAt: string;
  lastSeenAt: string;
  occurrenceCount: number;
  sampleTraceId?: string | null;
}

export interface ServiceDetailResponse {
  service: ServiceSummary;
  alerts: AlertEntity[];
  incidents: IncidentEntity[];
  errorGroups: ErrorGroupEntity[];
}

export interface IncidentDetailResponse {
  incident: IncidentEntity;
  serviceName?: string | null;
  alerts: AlertEntity[];
  links: IncidentLinkEntity[];
  events: IncidentEventEntity[];
}

export interface ErrorGroupDetailResponse {
  group: ErrorGroupEntity;
  serviceName?: string | null;
  traceId?: string | null;
  logQuery?: string | null;
}

export interface WebhookResult {
  processed: number;
  newAlerts: number;
  duplicates: number;
  newIncidents: number;
  resolvedEvents: number;
}
