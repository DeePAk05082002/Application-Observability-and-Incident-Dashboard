import { useEffect, useState } from 'react';
import { api } from '../api';
import type { AlertEntity, ServiceSummary } from '../types';
import { SeverityBadge, StatusBadge } from '../components/HealthBadge';
import { formatTimestamp } from '../format';

export function AlertsPage() {
  const [alerts, setAlerts] = useState<AlertEntity[]>([]);
  const [services, setServices] = useState<ServiceSummary[]>([]);
  const [status, setStatus] = useState('');
  const [severity, setSeverity] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    api.services().then(setServices).catch(() => undefined);
  }, []);

  useEffect(() => {
    setLoading(true);
    api
      .alerts({ status: status || undefined, severity: severity || undefined })
      .then(setAlerts)
      .catch((err: Error) => setError(err.message))
      .finally(() => setLoading(false));
  }, [status, severity]);

  const serviceName = (id?: string | null) =>
    services.find((service) => service.id === id)?.name ?? '—';

  return (
    <section>
      <div className="page-header">
        <div>
          <h1>Alerts</h1>
          <p className="muted">
            Alertmanager deliveries are deduplicated by fingerprint and start time. Critical firing
            alerts automatically open an incident.
          </p>
        </div>
        <button className="button secondary" onClick={() => window.location.reload()}>Refresh</button>
      </div>

      {error && <div className="alert error">{error}</div>}

      <div className="filters">
        <label>
          Status
          <select value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="">all</option>
            <option value="firing">firing</option>
            <option value="resolved">resolved</option>
          </select>
        </label>
        <label>
          Severity
          <select value={severity} onChange={(event) => setSeverity(event.target.value)}>
            <option value="">all</option>
            <option value="CRITICAL">CRITICAL</option>
            <option value="WARNING">WARNING</option>
            <option value="INFO">INFO</option>
          </select>
        </label>
      </div>

      {loading && <p>Loading alerts…</p>}
      {!loading && alerts.length === 0 && <div className="empty">No alerts match the filters.</div>}

      {!loading && alerts.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Alert</th>
                <th>Service</th>
                <th>Severity</th>
                <th>Status</th>
                <th>Starts</th>
                <th>Ends</th>
                <th>Summary</th>
              </tr>
            </thead>
            <tbody>
              {alerts.map((alert) => (
                <tr key={alert.id}>
                  <td>{alert.name}</td>
                  <td>{serviceName(alert.serviceId)}</td>
                  <td><SeverityBadge severity={alert.severity} /></td>
                  <td><StatusBadge status={alert.status} /></td>
                  <td>{formatTimestamp(alert.startsAt)}</td>
                  <td>{formatTimestamp(alert.endsAt)}</td>
                  <td className="message-cell">
                    {String(alert.annotations?.summary ?? alert.annotations?.description ?? '')}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
