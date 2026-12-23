import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api } from '../api';
import type { ServiceDetailResponse } from '../types';
import { HealthBadge, SeverityBadge, StatusBadge } from '../components/HealthBadge';
import { formatNumber, formatPercent, formatSeconds, formatTimestamp, titleCase } from '../format';
import { grafanaDashboardUrl } from '../grafana';

export function ServiceDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [detail, setDetail] = useState<ServiceDetailResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!id) return;
    api
      .service(id)
      .then(setDetail)
      .catch((err: Error) => setError(err.message));
  }, [id]);

  if (error) return <div className="alert error">{error}</div>;
  if (!detail) return <p>Loading service…</p>;

  const { service, alerts, incidents, errorGroups } = detail;

  return (
    <section>
      <div className="breadcrumbs">
        <Link to="/">Services</Link> / <span>{service.name}</span>
      </div>
      <div className="page-header">
        <div>
          <h1>
            {service.name} <HealthBadge health={service.health} />
          </h1>
          <p className="muted">{service.description ?? 'Monitored service'}</p>
        </div>
        <a className="button" href={grafanaDashboardUrl(service.name)} target="_blank" rel="noreferrer">
          Open Grafana dashboard ↗
        </a>
      </div>

      <div className="stat-row">
        <div className="stat-card">
          <span className="metric-label">Active alerts</span>
          <strong>{service.activeAlerts}</strong>
        </div>
        <div className="stat-card">
          <span className="metric-label">Open incidents</span>
          <strong>{service.openIncidents}</strong>
        </div>
        <div className="stat-card">
          <span className="metric-label">5xx error rate</span>
          <strong>{formatPercent(service.errorRate)}</strong>
        </div>
        <div className="stat-card">
          <span className="metric-label">p95 latency</span>
          <strong>{formatSeconds(service.p95LatencySeconds)}</strong>
        </div>
        <div className="stat-card">
          <span className="metric-label">Last telemetry</span>
          <strong className="small-strong">{formatTimestamp(service.lastTelemetryAt)}</strong>
        </div>
      </div>

      <h2 className="section-title">Alerts</h2>
      {alerts.length === 0 ? (
        <div className="empty">No alerts recorded for this service.</div>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Alert</th>
                <th>Severity</th>
                <th>Status</th>
                <th>Started</th>
                <th>Ended</th>
              </tr>
            </thead>
            <tbody>
              {alerts.map((alert) => (
                <tr key={alert.id}>
                  <td>{alert.name}</td>
                  <td><SeverityBadge severity={alert.severity} /></td>
                  <td><StatusBadge status={alert.status} /></td>
                  <td>{formatTimestamp(alert.startsAt)}</td>
                  <td>{formatTimestamp(alert.endsAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <h2 className="section-title">Incidents</h2>
      {incidents.length === 0 ? (
        <div className="empty">No incidents recorded for this service.</div>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Title</th>
                <th>Severity</th>
                <th>Status</th>
                <th>Created</th>
                <th>Assigned to</th>
              </tr>
            </thead>
            <tbody>
              {incidents.map((incident) => (
                <tr key={incident.id}>
                  <td><Link to={`/incidents/${incident.id}`}>{incident.title}</Link></td>
                  <td><SeverityBadge severity={incident.severity} /></td>
                  <td><StatusBadge status={incident.status} /></td>
                  <td>{formatTimestamp(incident.createdAt)}</td>
                  <td>{incident.assignedTo ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <h2 className="section-title">Error Groups</h2>
      {errorGroups.length === 0 ? (
        <div className="empty">No grouped errors for this service.</div>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Error type</th>
                <th>Normalized message</th>
                <th>Occurrences</th>
                <th>Last seen</th>
                <th>Fingerprint</th>
              </tr>
            </thead>
            <tbody>
              {errorGroups.map((group) => (
                <tr key={group.fingerprint}>
                  <td>{group.errorType}</td>
                  <td className="message-cell">{group.normalizedMessage}</td>
                  <td>{formatNumber(group.occurrenceCount)}</td>
                  <td>{formatTimestamp(group.lastSeenAt)}</td>
                  <td>
                    <Link to={`/errors/${encodeURIComponent(group.fingerprint)}`} className="mono">
                      {group.fingerprint}
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <p className="muted small">
        Service ID: <span className="mono">{service.id}</span> · Health state:{' '}
        {titleCase(service.health)} (unavailable if Prometheus up=0 or ServiceDown alert fires;
        degraded if any alert fires, 5xx rate &gt; 5%, or p95 &gt; 1s).
      </p>
    </section>
  );
}
