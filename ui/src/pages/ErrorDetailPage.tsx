import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api } from '../api';
import type { ErrorGroupDetailResponse } from '../types';
import { formatNumber, formatTimestamp } from '../format';
import { grafanaLogsUrl, grafanaTraceUrl } from '../grafana';

export function ErrorDetailPage() {
  const { fingerprint } = useParams<{ fingerprint: string }>();
  const [detail, setDetail] = useState<ErrorGroupDetailResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!fingerprint) return;
    api
      .error(fingerprint)
      .then(setDetail)
      .catch((err: Error) => setError(err.message));
  }, [fingerprint]);

  if (error) return <div className="alert error">{error}</div>;
  if (!detail) return <p>Loading error group…</p>;

  const { group, serviceName, traceId, logQuery } = detail;
  const effectiveLogQuery = logQuery || `{service="${serviceName ?? 'gateway'}"} |= "ERROR"`;

  return (
    <section>
      <div className="breadcrumbs">
        <Link to="/errors">Errors</Link> / <span className="mono">{group.fingerprint}</span>
      </div>
      <div className="page-header">
        <div>
          <h1>{group.errorType}</h1>
          <p className="muted">{serviceName ?? 'Unknown service'}</p>
        </div>
        <a className="button" href={grafanaLogsUrl(effectiveLogQuery)} target="_blank" rel="noreferrer">
          Open matching logs in Grafana ↗
        </a>
      </div>

      <div className="card">
        <dl className="details-list">
          <dt>Fingerprint</dt>
          <dd className="mono">{group.fingerprint}</dd>
          <dt>Normalized message</dt>
          <dd className="message-cell">{group.normalizedMessage}</dd>
          <dt>Occurrences</dt>
          <dd>{formatNumber(group.occurrenceCount)}</dd>
          <dt>First seen</dt>
          <dd>{formatTimestamp(group.firstSeenAt)}</dd>
          <dt>Last seen</dt>
          <dd>{formatTimestamp(group.lastSeenAt)}</dd>
          <dt>Sample trace</dt>
          <dd>
            {traceId ? (
              <a href={grafanaTraceUrl(traceId)} target="_blank" rel="noreferrer" className="mono">
                {traceId} ↗
              </a>
            ) : (
              'No trace reference stored'
            )}
          </dd>
          <dt>Log query reference</dt>
          <dd className="mono">{effectiveLogQuery}</dd>
        </dl>
      </div>

      <h2 className="section-title">Representative logs</h2>
      <div className="card">
        <p className="muted">
          Raw telemetry is not copied into the incident database. Use the log query and trace link
          above to inspect the original logs and spans in Grafana, Loki and Tempo.
        </p>
        {serviceName && (
          <p>
            Filter logs for service <strong>{serviceName}</strong> in Loki; logs with a matching{' '}
            <span className="mono">trace_id</span> link directly to the trace in Tempo.
          </p>
        )}
      </div>
    </section>
  );
}
