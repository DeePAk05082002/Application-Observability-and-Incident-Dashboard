import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import type { ServiceSummary } from '../types';
import { HealthBadge } from '../components/HealthBadge';
import { formatPercent, formatSeconds, formatTimestamp } from '../format';

export function ServicesPage() {
  const [services, setServices] = useState<ServiceSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    api
      .services()
      .then(setServices)
      .catch((err: Error) => setError(err.message))
      .finally(() => setLoading(false));
  }, []);

  return (
    <section>
      <div className="page-header">
        <div>
          <h1>Service Health</h1>
          <p className="muted">
            Health combines Prometheus availability, firing alerts, 5xx error rate and p95 latency.
          </p>
        </div>
        <button className="button secondary" onClick={() => window.location.reload()}>
          Refresh
        </button>
      </div>

      {error && <div className="alert error">{error}</div>}
      {loading && <p>Loading services…</p>}
      {!loading && !error && services.length === 0 && (
        <div className="empty">No services registered yet.</div>
      )}

      <div className="card-grid">
        {services.map((service) => (
          <Link key={service.id} to={`/services/${service.id}`} className="card service-card">
            <div className="card-title-row">
              <h2>{service.name}</h2>
              <HealthBadge health={service.health} />
            </div>
            <p className="muted small">{service.description ?? 'Monitored service'}</p>
            <div className="metric-grid">
              <div>
                <span className="metric-label">Active alerts</span>
                <strong>{service.activeAlerts}</strong>
              </div>
              <div>
                <span className="metric-label">Open incidents</span>
                <strong>{service.openIncidents}</strong>
              </div>
              <div>
                <span className="metric-label">5xx error rate</span>
                <strong>{formatPercent(service.errorRate)}</strong>
              </div>
              <div>
                <span className="metric-label">p95 latency</span>
                <strong>{formatSeconds(service.p95LatencySeconds)}</strong>
              </div>
            </div>
            <div className="card-footer">
              <span className="muted small">Env: {service.environment}</span>
              <span className="muted small">Last telemetry: {formatTimestamp(service.lastTelemetryAt)}</span>
            </div>
          </Link>
        ))}
      </div>
    </section>
  );
}
