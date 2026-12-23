import type {
  AlertEntity,
  ErrorGroupDetailResponse,
  ErrorGroupEntity,
  IncidentDetailResponse,
  IncidentEntity,
  IncidentEventEntity,
  ServiceDetailResponse,
  ServiceSummary,
} from './types';

export class ApiError extends Error {
  code?: string;
  status: number;

  constructor(message: string, status: number, code?: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers: HeadersInit = {
    ...(init.body ? { 'Content-Type': 'application/json' } : {}),
    ...(init.headers ?? {}),
  };
  const response = await fetch(`/api${path}`, { ...init, headers });
  if (!response.ok) {
    let message = `Request failed (${response.status})`;
    let code: string | undefined;
    try {
      const body = await response.json();
      if (body?.error?.message) {
        message = body.error.message;
        code = body.error.code;
      }
    } catch {
      // Ignore bodies that are not JSON.
    }
    throw new ApiError(message, response.status, code);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

function query(params: Record<string, string | undefined>): string {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value) search.set(key, value);
  });
  const value = search.toString();
  return value ? `?${value}` : '';
}

export const api = {
  services: () => request<ServiceSummary[]>('/services'),
  service: (id: string) => request<ServiceDetailResponse>(`/services/${id}`),

  alerts: (filters: { status?: string; severity?: string; serviceId?: string } = {}) =>
    request<AlertEntity[]>(`/alerts${query(filters)}`),

  incidents: (filters: { status?: string; severity?: string; serviceId?: string } = {}) =>
    request<IncidentEntity[]>(`/incidents${query(filters)}`),
  incident: (id: string) => request<IncidentDetailResponse>(`/incidents/${id}`),
  createIncident: (payload: {
    title: string;
    description?: string;
    severity: string;
    serviceId: string;
    traceIds?: string[];
    errorFingerprints?: string[];
  }) =>
    request<IncidentDetailResponse>('/incidents', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  updateIncident: (
    id: string,
    payload: {
      status?: string;
      severity?: string;
      assignedTo?: string;
      resolutionSummary?: string;
      actor?: string;
    },
  ) =>
    request<IncidentDetailResponse>(`/incidents/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    }),
  addNote: (id: string, payload: { message: string; actor?: string }) =>
    request<IncidentEventEntity>(`/incidents/${id}/notes`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  timeline: (id: string) => request<IncidentEventEntity[]>(`/incidents/${id}/timeline`),

  errors: (filters: { serviceId?: string; errorType?: string; since?: string } = {}) =>
    request<ErrorGroupEntity[]>(`/errors${query(filters)}`),
  error: (fingerprint: string) =>
    request<ErrorGroupDetailResponse>(`/errors/${encodeURIComponent(fingerprint)}`),
};
