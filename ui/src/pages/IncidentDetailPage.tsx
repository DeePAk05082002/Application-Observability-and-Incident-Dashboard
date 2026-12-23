import { FormEvent, useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api } from '../api';
import type { IncidentDetailResponse } from '../types';
import { SeverityBadge, StatusBadge } from '../components/HealthBadge';
import { formatTimestamp, titleCase } from '../format';
import { grafanaLogsUrl, grafanaTraceUrl } from '../grafana';

const NEXT_STATUS: Record<string, string[]> = {
  DETECTED: ['ACKNOWLEDGED'],
  ACKNOWLEDGED: ['INVESTIGATING'],
  INVESTIGATING: ['MITIGATED', 'RESOLVED'],
  MITIGATED: ['RESOLVED'],
  RESOLVED: [],
};

export function IncidentDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [detail, setDetail] = useState<IncidentDetailResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState('');
  const [actor, setActor] = useState('on-call');
  const [assignedTo, setAssignedTo] = useState('');
  const [resolutionSummary, setResolutionSummary] = useState('');

  const load = useCallback(() => {
    if (!id) return;
    api
      .incident(id)
      .then((result) => {
        setDetail(result);
        setAssignedTo(result.incident.assignedTo ?? '');
        setResolutionSummary(result.incident.resolutionSummary ?? '');
      })
      .catch((err: Error) => setError(err.message));
  }, [id]);

  useEffect(load, [load]);

  if (error && !detail) return <div className="alert error">{error}</div>;
  if (!detail) return <p>Loading incident…</p>;

  const { incident, alerts, links, events, serviceName } = detail;
  const allowed = NEXT_STATUS[incident.status] ?? [];
  const isTerminal = incident.status === 'RESOLVED';

  const runAction = async (action: () => Promise<unknown>, successMessage: string) => {
    setBusy(true);
    setError(null);
    setFeedback(null);
    try {
      await action();
      setFeedback(successMessage);
      load();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const transition = (nextStatus: string) => {
    if (nextStatus === 'RESOLVED' && !resolutionSummary.trim()) {
      setError('A resolution summary is required before resolving the incident.');
      return;
    }
    runAction(
      () =>
        api.updateIncident(incident.id, {
          status: nextStatus,
          actor,
          resolutionSummary: nextStatus === 'RESOLVED' ? resolutionSummary.trim() : undefined,
        }),
      `Status updated to ${nextStatus}.`,
    );
  };

  const saveAssignment = (event: FormEvent) => {
    event.preventDefault();
    runAction(
      () => api.updateIncident(incident.id, { assignedTo: assignedTo.trim(), actor }),
      'Assignment updated.',
    );
  };

  const submitNote = (event: FormEvent) => {
    event.preventDefault();
    if (!note.trim()) return;
    runAction(
      async () => {
        await api.addNote(incident.id, { message: note.trim(), actor });
        setNote('');
      },
      'Note added to timeline.',
    );
  };

  return (
    <section>
      <div className="breadcrumbs">
        <Link to="/incidents">Incidents</Link> / <span>{incident.title}</span>
      </div>
      <div className="page-header">
        <div>
          <h1>{incident.title}</h1>
          <div className="badge-row">
            <SeverityBadge severity={incident.severity} />
            <StatusBadge status={incident.status} />
            {serviceName && (
              <Link to={`/services/${incident.serviceId}`} className="pill-link">
                {serviceName}
              </Link>
            )}
          </div>
        </div>
        <button className="button secondary" onClick={load}>Refresh</button>
      </div>

      {error && <div className="alert error">{error}</div>}
      {feedback && <div className="alert success">{feedback}</div>}

      <div className="two-column">
        <div className="card">
          <h2>Details</h2>
          <p>{incident.description || 'No description provided.'}</p>
          <dl className="details-list">
            <dt>Created</dt>
            <dd>{formatTimestamp(incident.createdAt)}</dd>
            <dt>Acknowledged</dt>
            <dd>
              {formatTimestamp(incident.acknowledgedAt)}
              {incident.acknowledgedBy ? ` by ${incident.acknowledgedBy}` : ''}
            </dd>
            <dt>Assigned to</dt>
            <dd>{incident.assignedTo || 'Unassigned'}</dd>
            <dt>Resolved</dt>
            <dd>{formatTimestamp(incident.resolvedAt)}</dd>
            <dt>Resolution summary</dt>
            <dd>{incident.resolutionSummary || '—'}</dd>
            <dt>Incident ID</dt>
            <dd className="mono">{incident.id}</dd>
          </dl>
        </div>

        <div className="card">
          <h2>Respond</h2>
          <label>
            Actor
            <input value={actor} onChange={(event) => setActor(event.target.value)} />
          </label>

          {isTerminal ? (
            <p className="muted">This incident is resolved and its timeline is preserved as an audit record.</p>
          ) : (
            <>
              <div className="action-row">
                {allowed.map((nextStatus) => (
                  <button
                    key={nextStatus}
                    className={nextStatus === 'RESOLVED' ? 'button success' : 'button'}
                    disabled={busy}
                    onClick={() => transition(nextStatus)}
                  >
                    Move to {titleCase(nextStatus)}
                  </button>
                ))}
              </div>

              <label>
                Resolution summary (required to resolve)
                <textarea
                  rows={2}
                  value={resolutionSummary}
                  onChange={(event) => setResolutionSummary(event.target.value)}
                />
              </label>
            </>
          )}

          <form className="inline-form" onSubmit={saveAssignment}>
            <label>
              Assign to
              <input
                value={assignedTo}
                onChange={(event) => setAssignedTo(event.target.value)}
                placeholder="engineer name"
              />
            </label>
            <button className="button secondary" type="submit" disabled={busy}>Save</button>
          </form>

          <form className="note-form" onSubmit={submitNote}>
            <label>
              Investigation note
              <textarea
                rows={3}
                value={note}
                onChange={(event) => setNote(event.target.value)}
                placeholder="What did you check? What did you find?"
              />
            </label>
            <button className="button" type="submit" disabled={busy || !note.trim()}>Add note</button>
          </form>
        </div>
      </div>

      <h2 className="section-title">Telemetry Links & Alerts</h2>
      <div className="card">
        {links.length === 0 && alerts.length === 0 && (
          <p className="muted">No linked telemetry or alerts yet.</p>
        )}
        {links.length > 0 && (
          <div className="link-list">
            {links.map((link) => (
              <div key={link.id} className="link-row">
                {link.traceId && (
                  <a href={grafanaTraceUrl(link.traceId)} target="_blank" rel="noreferrer">
                    Trace <span className="mono">{link.traceId}</span> ↗
                  </a>
                )}
                {link.logQuery && (
                  <a href={grafanaLogsUrl(link.logQuery)} target="_blank" rel="noreferrer">
                    Logs: <span className="mono">{link.logQuery}</span> ↗
                  </a>
                )}
                {link.errorFingerprint && (
                  <Link to={`/errors/${encodeURIComponent(link.errorFingerprint)}`}>
                    Error group <span className="mono">{link.errorFingerprint}</span>
                  </Link>
                )}
              </div>
            ))}
          </div>
        )}
        {alerts.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Alert</th>
                  <th>Severity</th>
                  <th>Status</th>
                  <th>Starts</th>
                  <th>Ends</th>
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
      </div>

      <h2 className="section-title">Timeline</h2>
      <div className="timeline">
        {events.map((event) => (
          <div key={event.id} className="timeline-item">
            <div className="timeline-dot" />
            <div className="timeline-content card">
              <div className="timeline-header">
                <strong>{titleCase(event.eventType)}</strong>
                <span className="muted small">
                  {formatTimestamp(event.createdAt)}
                  {event.actor ? ` · ${event.actor}` : ''}
                </span>
              </div>
              <p>{event.message}</p>
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
