import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import type { ErrorGroupEntity, ServiceSummary } from '../types';
import { formatNumber, formatTimestamp } from '../format';
import { grafanaTraceUrl } from '../grafana';

export function ErrorsPage() {
  const [errors, setErrors] = useState<ErrorGroupEntity[]>([]);
  const [services, setServices] = useState<ServiceSummary[]>([]);
  const [serviceId, setServiceId] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    api.services().then(setServices).catch(() => undefined);
  }, []);

  useEffect(() => {
    setLoading(true);
    api
      .errors({ serviceId: serviceId || undefined })
      .then(setErrors)
      .catch((err: Error) => setError(err.message))
      .finally(() => setLoading(false));
  }, [serviceId]);

  const serviceName = (id?: string | null) =>
    services.find((service) => service.id === id)?.name ?? '—';

  return (
    <section>
      <div className="page-header">
        <div>
          <h1>Grouped Errors</h1>
          <p className="muted">
            Errors are normalized and fingerprinted so repeated failures collapse into one group.
          </p>
        </div>
        <button className="button secondary" onClick={() => window.location.reload()}>Refresh</button>
      </div>

      {error && <div className="alert error">{error}</div>}

      <div className="filters">
        <label>
          Service
          <select value={serviceId} onChange={(event) => setServiceId(event.target.value)}>
            <option value="">all</option>
            {services.map((service) => (
              <option key={service.id} value={service.id}>{service.name}</option>
            ))}
          </select>
        </label>
      </div>

      {loading && <p>Loading error groups…</p>}
      {!loading && errors.length === 0 && <div className="empty">No error groups recorded yet.</div>}

      {!loading && errors.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Service</th>
                <th>Error type</th>
                <th>Normalized message</th>
                <th>Count</th>
                <th>First seen</th>
                <th>Last seen</th>
                <th>Trace</th>
              </tr>
            </thead>
            <tbody>
              {errors.map((group) => (
                <tr key={group.fingerprint}>
                  <td>{serviceName(group.serviceId)}</td>
                  <td>
                    <Link to={`/errors/${encodeURIComponent(group.fingerprint)}`}>{group.errorType}</Link>
                  </td>
                  <td className="message-cell">{group.normalizedMessage}</td>
                  <td>{formatNumber(group.occurrenceCount)}</td>
                  <td>{formatTimestamp(group.firstSeenAt)}</td>
                  <td>{formatTimestamp(group.lastSeenAt)}</td>
                  <td>
                    {group.sampleTraceId ? (
                      <a href={grafanaTraceUrl(group.sampleTraceId)} target="_blank" rel="noreferrer" className="mono">
                        {group.sampleTraceId.slice(0, 12)}… ↗
                      </a>
                    ) : (
                      '—'
                    )}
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
