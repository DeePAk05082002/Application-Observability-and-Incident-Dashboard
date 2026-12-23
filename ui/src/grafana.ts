const GRAFANA_URL = (import.meta.env.VITE_GRAFANA_URL as string | undefined)?.replace(/\/$/, '')
  || 'http://localhost:3000';

export const grafanaBaseUrl = GRAFANA_URL;

export function grafanaDashboardUrl(service?: string): string {
  const suffix = service ? `?var-service=${encodeURIComponent(service)}` : '';
  return `${GRAFANA_URL}/d/obs-overview${suffix}`;
}

function exploreUrl(pane: Record<string, unknown>): string {
  const panes = encodeURIComponent(JSON.stringify({ a: pane }));
  return `${GRAFANA_URL}/explore?orgId=1&schemaVersion=1&panes=${panes}`;
}

export function grafanaTraceUrl(traceId: string): string {
  return exploreUrl({
    datasource: 'tempo',
    queries: [{ refId: 'A', queryType: 'traceql', query: traceId }],
    range: { from: 'now-1h', to: 'now' },
  });
}

export function grafanaLogsUrl(logQuery: string): string {
  return exploreUrl({
    datasource: 'loki',
    queries: [{ refId: 'A', queryType: 'range', expr: logQuery }],
    range: { from: 'now-1h', to: 'now' },
  });
}
